package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cli.chooseExtraPiles
import dominion.game.Answer
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.Decider
import dominion.game.Game
import dominion.game.Player
import dominion.game.Seat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Games served over real sockets on this machine, with clients that answer every question at
 * random, as long as the answer fits: which also shows that whatever a client sends, as long as
 * it fits the question, the engine takes it.
 *
 * Each client runs on its own thread (`Dispatchers.IO`), since it waits on its socket, while the
 * server runs in its own lanes, off the test's thread.
 */
class GameServerTest {
	/** What the server said, from its room's lane, read here once the game is over. */
	private val said: MutableList<String> = Collections.synchronizedList(mutableListOf())

	/** A server on a free port (0 asks for any), with [remoteSeats] players to connect and a bot. */
	private val listener = ServerSocket(0)

	private fun server(remoteSeats: Int, bots: List<Seat> = listOf(Seat("Bot", HeuristicBot())), cheats: Boolean = false) =
		GameServer(listener, remoteSeats, bots, say = { said += it }, cheats = cheats)

	private fun newGame(seats: List<Seat>, random: Random): Game {
		val kingdom = ALL_KINGDOM_CARDS.chunked(10)[3]
		return Game(seats, kingdom, random, extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random))
	}

	private fun client() = TestClient(listener.localPort)

	@Test
	fun `two players join, play a game over the network, and get the result`() {
		runBlocking {
			val game = async { server(remoteSeats = 2).run({ Random(1) }, ::newGame, turnLimit = 300) }
			val players = listOf("Ann", "Ben").mapIndexed { i, name ->
				async(Dispatchers.IO) {
					client().use { client ->
						assertEquals(name, client.hello(name).name)
						client.playRandomly(Random(i))
					}
				}
			}
			val (ann, ben) = players.map { it.await() }
			val played = game.await()

			assertTrue(played.isOver, "the game ended by the rules, not the turn limit")
			assertEquals(ann.welcome.players.toSet(), setOf("Ann", "Ben", "Bot"))
			assertEquals(played.players.map { it.name }, ann.welcome.players, "the welcome has the seats in order")
			assertEquals("Ann", ann.welcome.players[ann.welcome.you])
			assertEquals("Ben", ben.welcome.players[ben.welcome.you])
			assertEquals(listOf(ann.welcome.players.indexOf("Bot")), ann.welcome.bots, "the welcome says which seat is the bot's")
			assertEquals(ann.welcome.bots, ben.welcome.bots)
			assertEquals(played.players.map(played::score), ann.result.scores)
			assertEquals(ann.result.scores, ben.result.scores)
			assertEquals(played.kingdom.map { it.name }, ann.welcome.kingdom)
			// Each was told when the game waited for the other: never for the bot, which doesn't keep anyone waiting.
			assertEquals(setOf(ben.welcome.you), ann.waitedFor)
			assertEquals(setOf(ann.welcome.you), ben.waitedFor)
			assertTrue(ann.questions > 0 && ben.questions > 0)
			assertTrue("Ann joined (1 of 2)." in said || "Ann joined (2 of 2)." in said)
		}
	}

	@Test
	fun `a player who reconnects is sent the game again, and carries on`() {
		runBlocking {
			val game = async { server(remoteSeats = 2).run({ Random(2) }, ::newGame, turnLimit = 300) }
			val ben = async(Dispatchers.IO) {
				client().use { client ->
					client.hello("Ben")
					client.playRandomly(Random(5))
				}
			}
			val ann = async(Dispatchers.IO) {
				val first = client()
				val token = first.hello("Ann").token
				// Everything Ann is sent until she's first asked something, which she doesn't answer.
				val welcome = first.skipTo<ServerMessage.Welcome>() // past the lobby
				val events = mutableListOf<SeenEvent>()
				var question: ServerMessage.Question? = null
				while (question == null) {
					when (val message = first.receive()) {
						is ServerMessage.Events -> events += message.events
						is ServerMessage.Question -> question = message
						else -> {}
					}
				}

				// She comes back on a new connection while the old one is still open: the old one is closed.
				val second = client()
				second.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
				assertEquals(ServerMessage.Seated("Ann", token), second.next<ServerMessage.Seated>())
				assertEquals(welcome, second.next<ServerMessage.Welcome>())
				assertEquals(events, second.next<ServerMessage.Events>().events, "everything so far, again")
				assertEquals(question, second.next<ServerMessage.Question>(), "the question waiting, the same")
				assertNull(first.receiveOrNullAfterClose(), "the old connection is closed")
				first.close()

				second.use { it.playRandomly(Random(6), welcome, question) }
			}
			ben.await()
			ann.await()
			game.await()
			assertTrue("Ann reconnected." in said, "$said")
		}
	}

	@Test
	fun `what the server refuses, and the lobby`() {
		runBlocking {
			val game = async { server(remoteSeats = 2).run({ Random(3) }, ::newGame, turnLimit = 300) }
			val ann = async(Dispatchers.IO) {
				val ann = client()
				// A line that isn't a message is answered with an error, and the server still waits for a hello.
				ann.sendLine("this isn't JSON")
				assertTrue(ann.next<ServerMessage.Error>().reason.startsWith("That isn't a message"))
				ann.hello("Ann")
				assertEquals(ServerMessage.Lobby(listOf("Ann", "Bot"), waitingFor = 1), ann.next<ServerMessage.Lobby>())

				fun refused(hello: ClientMessage, reason: String) = client().use { other ->
					other.send(hello)
					assertEquals(ServerMessage.Error(reason), other.next<ServerMessage.Error>())
					assertNull(other.receive(), "a refused connection is closed")
				}
				refused(ClientMessage.Hello(99, name = "Cal"), "This server speaks protocol $PROTOCOL_VERSION, not 99")
				refused(ClientMessage.Hello(PROTOCOL_VERSION, name = " "), "Say a name to join, or a token to come back")
				refused(ClientMessage.Hello(PROTOCOL_VERSION, token = "made up"), "No one in this game has that token")
				refused(ClientMessage.Hello(PROTOCOL_VERSION, name = "ann"), "ann is taken")
				refused(ClientMessage.Hello(PROTOCOL_VERSION, name = "BOT"), "BOT is taken")
				refused(ClientMessage.YesNo(1, yes = true), "Say hello first")

				val cal = client()
				cal.hello("Cal")
				assertEquals(ServerMessage.Lobby(listOf("Ann", "Cal", "Bot"), waitingFor = 0), ann.next<ServerMessage.Lobby>())
				// Cal filled the last place, so the game starts. Hellos after that are refused.
				refused(ClientMessage.Hello(PROTOCOL_VERSION, name = "Dee"), "The game has started")
				val calPlays = async(Dispatchers.IO) { cal.use { it.playRandomly(Random(8)) } }
				ann.use { it.playRandomly(Random(9)) }
				calPlays.await()
			}
			ann.await()
			game.await()
			assertTrue("Cal joined (2 of 2)." in said, "$said")
		}
	}

	@Test
	fun `a player against a bot can undo, back to a question they answered, and play on from there`() {
		runBlocking {
			val game = async { server(remoteSeats = 1).run({ Random(5) }, ::newGame, turnLimit = 300) }
			val ann = async(Dispatchers.IO) {
				client().use { client ->
					client.hello("Ann")
					val random = Random(13)
					val asked = mutableMapOf<Int, ServerMessage.Question>()
					// How many events had come when each question was asked.
					val eventsBefore = mutableMapOf<Int, Int>()
					var events = 0
					var welcome: ServerMessage.Welcome? = null
					// Answers 30 questions, and stops at the 31st.
					while (asked.size < 31) {
						when (val message = client.receive()) {
							is ServerMessage.Welcome -> welcome = message
							is ServerMessage.Events -> events += message.events.size
							is ServerMessage.Question -> {
								asked[message.id] = message
								eventsBefore[message.id] = events
								if (asked.size < 31) client.send(randomReply(message, random))
							}
							null -> fail("The connection closed")
							else -> {}
						}
					}
					val waiting = asked.getValue(31)

					// Refused: a question not answered yet. The question being asked stands.
					client.send(ClientMessage.Undo(99))
					assertEquals(ServerMessage.Rejected(31, "You haven't answered question 99, so there's nothing to go back to"), client.next<ServerMessage.Rejected>())

					client.send(ClientMessage.Undo(10))
					val me = welcome!!.you
					assertEquals(ServerMessage.Undone(10, eventsBefore.getValue(10), by = me), client.next<ServerMessage.Undone>(), "nothing comes before it: the replay isn't sent")
					// `copy` makes a data class's copy with the values named changed.
					val again = client.next<ServerMessage.Question>()
					assertEquals(asked[10]!!.copy(timeline = 1), again, "question 10 again, as it was, after an undo")
					assertTrue(waiting.id != 10)

					// Answered again, and on to the end of the game.
					client.playRandomly(Random(14), welcome, waiting = again)
				}
			}
			assertTrue(ann.await().result.scores.isNotEmpty())
			assertTrue(game.await().isOver)
			assertTrue(said.any { it.startsWith("Ann undid, back to: ") }, "$said")
		}
	}

	@Test
	fun `with cheats on, a player is asked before the first turn, can give anyone a card from its pile, and can undo past it`() {
		runBlocking {
			val game = async { server(remoteSeats = 1, cheats = true).run({ Random(5) }, ::newGame, turnLimit = 300) }
			val ann = async(Dispatchers.IO) {
				client().use { client ->
					client.hello("Ann")
					val welcome = client.skipTo<ServerMessage.Welcome>()
					assertTrue(welcome.cheats)
					val first = client.skipTo<ServerMessage.Question>()
					assertTrue(first.prompt.startsWith("Cheats are on: set up anything first"), first.prompt)
					assertNull(first.view.turn, "before the first turn")
					val me = welcome.you
					val bot = 1 - me
					assertEquals(5, first.view.players[me].handSize, "once the hands are dealt")

					client.send(ClientMessage.Give(first.id, me, "gold"))
					val given = client.next<ServerMessage.Events>().events
					assertEquals(listOf("  You cheat: Gold into your hand"), given.mapNotNull { it.text }, "the cheat, and the move it makes, which has no line")
					val again = client.next<ServerMessage.Question>()
					assertEquals(first.id + 1, again.id, "asked again, with a new number")
					assertEquals(first.prompt, again.prompt)
					val hand = { question: ServerMessage.Question -> question.view.players[me].hand.orEmpty().map { it.name } }
					assertEquals(hand(first) + "Gold", hand(again))
					client.send(ClientMessage.Give(again.id, bot, "Silver", deck = true))
					assertEquals(listOf("  You cheat: Silver onto Bot's deck"), client.next<ServerMessage.Events>().events.mapNotNull { it.text })
					val third = client.next<ServerMessage.Question>()

					// Refused, and the question stands.
					client.send(ClientMessage.Give(third.id, bot, "Platinum"))
					assertTrue(client.next<ServerMessage.Rejected>().reason.startsWith("No pile in this game has Platinum on top"))
					client.send(ClientMessage.Give(third.id, 7, "Gold"))
					assertEquals(ServerMessage.Rejected(third.id, "There's no player in seat 7"), client.next<ServerMessage.Rejected>())

					// Answered, then undone back to it: the replay gives both cards again.
					val random = Random(15)
					client.send(randomReply(third, random))
					client.skipTo<ServerMessage.Question>()
					client.send(ClientMessage.Undo(third.id))
					client.next<ServerMessage.Undone>()
					assertEquals(third.copy(timeline = 1), client.next<ServerMessage.Question>(), "the same question, Gold and all")
					// And undone back to the give itself: the Gold is gone.
					client.send(ClientMessage.Undo(first.id))
					client.next<ServerMessage.Undone>()
					val firstAgain = client.next<ServerMessage.Question>()
					assertEquals(first.copy(timeline = 2), firstAgain)
					client.playRandomly(random, welcome, waiting = firstAgain)
				}
			}
			assertTrue(ann.await().result.scores.isNotEmpty())
			assertTrue(game.await().isOver)
		}
	}

	@Test
	fun `with cheats off, a give is refused`() {
		runBlocking {
			val game = async { server(remoteSeats = 1).run({ Random(5) }, ::newGame, turnLimit = 300) }
			val ann = async(Dispatchers.IO) {
				client().use { client ->
					client.hello("Ann")
					val welcome = client.skipTo<ServerMessage.Welcome>()
					assertFalse(welcome.cheats)
					val first = client.skipTo<ServerMessage.Question>()
					client.send(ClientMessage.Give(first.id, welcome.you, "Gold"))
					assertEquals(ServerMessage.Rejected(first.id, "Cheats are off: the server was started without --cheat"), client.next<ServerMessage.Rejected>())
					client.playRandomly(Random(16), welcome, waiting = first)
				}
			}
			ann.await()
			assertTrue(game.await().isOver)
		}
	}

	@Test
	fun `with other people, a player can undo while someone else decides, and everyone goes back`() {
		runBlocking {
			val game = async { server(remoteSeats = 2).run({ Random(6) }, ::newGame, turnLimit = 300) }
			// Both players on one thread, in step with the game: each question asked shows in both
			// players' messages, as a question for one and a wait for them in the other's.
			val players = async(Dispatchers.IO) {
				client().use { ann ->
					client().use { ben ->
						ann.hello("Ann")
						ben.hello("Ben")
						val annSeat = ann.skipTo<ServerMessage.Welcome>().you
						val benSeat = ben.skipTo<ServerMessage.Welcome>().you
						val random = Random(31)
						val annAnswered = mutableListOf<ServerMessage.Question>()

						/** Answers the next question asked, Ann's or Ben's: gives Ben's without answering it if [holdBens]. */
						fun step(holdBens: Boolean = false): ServerMessage? =
							when (val next = ann.nextAsked()) {
								is ServerMessage.Question -> {
									assertEquals(ServerMessage.Waiting(annSeat), ben.nextAsked())
									ann.send(randomReply(next, random))
									annAnswered += next
									next
								}
								is ServerMessage.Waiting -> {
									assertEquals(benSeat, next.player, "the bot keeps no one waiting")
									val asked = assertIs<ServerMessage.Question>(ben.nextAsked())
									if (!holdBens) ben.send(randomReply(asked, random))
									asked
								}
								else -> {
									assertIs<ServerMessage.GameOver>(ben.nextAsked())
									null
								}
							}

						// Until Ann has answered 3 questions and Ben is being asked one, which he doesn't answer yet.
						var bens: ServerMessage.Question? = null
						while (bens == null) {
							val asked = step(holdBens = annAnswered.size >= 3) ?: fail("The game ended too soon")
							if (annAnswered.size >= 3 && asked !in annAnswered) bens = asked as ServerMessage.Question
						}

						// Ann undoes her last answer, while the game waits for Ben.
						val undone = annAnswered.last()
						ann.send(ClientMessage.Undo(undone.id))
						val toAnn = ann.next<ServerMessage.Undone>()
						assertEquals(undone.id, toAnn.question)
						assertEquals(annSeat, toAnn.by)
						val again = ann.next<ServerMessage.Question>()
						assertEquals(undone.copy(timeline = 1), again, "her question again, as it was")

						// Ben is told too: his question was taken back.
						val toBen = ben.next<ServerMessage.Undone>()
						assertEquals(annSeat, toBen.by)
						assertEquals(toAnn.events, toBen.events, "the same events still stand")
						assertTrue(toBen.question <= bens.id, "the number of his next question: ${toBen.question}, not past the one taken back, ${bens.id}")
						assertEquals(ServerMessage.Waiting(annSeat), ben.next<ServerMessage.Waiting>())

						// His answer to the question taken back is dropped: nothing comes of it, not even a refusal (step fails on one).
						ben.send(randomReply(bens, random))
						// Between questions, a refused undo is an error.
						ben.send(ClientMessage.Undo(999))
						assertEquals(ServerMessage.Error("You haven't answered question 999, so there's nothing to go back to"), ben.next<ServerMessage.Error>())

						ann.send(randomReply(again, random))
						while (step() != null) continue
					}
				}
			}
			players.await()
			assertTrue(game.await().isOver)
			assertTrue(said.any { it.startsWith("Ann undid, back to: ") }, "$said")
		}
	}

	@Test
	fun `two games are played at once, each in its own lane, so one held up doesn't hold up the other`() {
		val other = ServerSocket(0)
		val otherOver = CountDownLatch(1)
		val bot = HeuristicBot()
		// A bot that holds up its game, and the thread it's on, at its first choice of cards (playing
		// its Treasures, or buying), until the other game is over: which it can only be if that game
		// runs on another thread. Whether it was over in time, rather than the wait running out, is kept.
		val otherOverInTime = AtomicReference<Boolean?>(null)
		val slowBot = object : Decider by bot {
			override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> {
				if (otherOverInTime.get() == null) otherOverInTime.set(otherOver.await(10, TimeUnit.SECONDS))
				return bot.chooseCards(game, player, choice)
			}
		}
		val threads: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())
		runBlocking {
			val held = async { server(remoteSeats = 1, bots = listOf(Seat("Bot", slowBot))).run({ Random(20) }, ::newGame, turnLimit = 300) }
			val heldPlayer = async(Dispatchers.IO) { client().use { it.hello("Ann"); it.playRandomly(Random(21)) } }
			val free = async {
				GameServer(other, 1, listOf(Seat("Bot", HeuristicBot())), say = { threads += Thread.currentThread().name })
					.run({ Random(22) }, ::newGame, turnLimit = 300)
			}
			val freePlayer = async(Dispatchers.IO) { TestClient(other.localPort).use { it.hello("Ann"); it.playRandomly(Random(23)) } }
			freePlayer.await()
			assertTrue(free.await().isOver, "the other game was played to its end while this one was held up")
			otherOver.countDown()
			heldPlayer.await()
			assertTrue(held.await().isOver)
			assertEquals(true, otherOverInTime.get(), "the other game was over while this one was held up (null: the bot was never asked)")
			val test = Thread.currentThread().name
			assertTrue(threads.isNotEmpty() && test !in threads, "the room ran off the test's thread: $threads")
		}
	}

	@Test
	fun `a game that fails tells its players, and the server throws what it failed with`() {
		runBlocking {
			// `runCatching` gives a `Result`: the value, or what was thrown instead.
			val failing = async { runCatching { server(remoteSeats = 1).run({ Random(7) }, { _, _ -> error("No game today") }) } }
			val error = async(Dispatchers.IO) {
				client().use { client ->
					client.hello("Ann")
					client.skipTo<ServerMessage.Error>().also { assertNull(client.receiveOrNullAfterClose(), "the connection is closed after it") }
				}
			}
			assertTrue(error.await().reason.startsWith("The game has stopped: something went wrong on the server"), error.await().reason)
			assertEquals("No game today", failing.await().exceptionOrNull()?.message)
			assertTrue(said.any { it.startsWith("The game stopped: ") }, "$said")
		}
	}

	@Test
	fun `a player who leaves before the game starts gives up their place`() {
		runBlocking {
			val game = async { server(remoteSeats = 3, bots = emptyList()).run({ Random(4) }, ::newGame, turnLimit = 300) }
			val players = async(Dispatchers.IO) {
				val cal = client()
				cal.hello("Cal")
				assertEquals(ServerMessage.Lobby(listOf("Cal"), waitingFor = 2), cal.next<ServerMessage.Lobby>())
				val ann = client()
				ann.hello("Ann")
				assertEquals(ServerMessage.Lobby(listOf("Cal", "Ann"), waitingFor = 1), cal.next<ServerMessage.Lobby>())
				// Ann leaves (her socket closes) before the game starts, so her place is open again.
				ann.close()
				assertEquals(ServerMessage.Lobby(listOf("Cal"), waitingFor = 2), cal.next<ServerMessage.Lobby>())
				val ben = client()
				ben.hello("Ben")
				assertEquals(ServerMessage.Lobby(listOf("Cal", "Ben"), waitingFor = 1), cal.next<ServerMessage.Lobby>())
				val dee = client()
				dee.hello("Dee")
				assertEquals(ServerMessage.Lobby(listOf("Cal", "Ben", "Dee"), waitingFor = 0), cal.next<ServerMessage.Lobby>())
				val others = listOf(ben, dee).mapIndexed { i, other -> async(Dispatchers.IO) { other.use { it.playRandomly(Random(10 + i)) } } }
				cal.use { it.playRandomly(Random(12)) }
				others.awaitAll()
			}
			players.await()
			assertEquals(setOf("Cal", "Ben", "Dee"), game.await().players.map { it.name }.toSet())
			assertTrue("Ann left." in said, "$said")
		}
	}
}

/** What a client was sent over a game: the welcome, the result, how many questions it answered, and whose seats it was told the game waited for. */
private class Played(val welcome: ServerMessage.Welcome, val result: ServerMessage.GameOver, val questions: Int, val waitedFor: Set<Int>)

/** A client of the server on this machine, reading and writing lines of JSON on a real socket. */
private class TestClient(port: Int) : AutoCloseable {
	private val socket = Socket("localhost", port).apply { soTimeout = 30_000 } // a hung test fails, rather than waits forever
	private val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
	private val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)

	fun send(message: ClientMessage) = sendLine(protocolJson.encodeToString<ClientMessage>(message))

	fun sendLine(line: String) {
		writer.write(line + "\n")
		writer.flush()
	}

	/** The next message, or null once the server has closed the connection. */
	fun receive(): ServerMessage? = reader.readLine()?.let { protocolJson.decodeFromString<ServerMessage>(it) }

	/** The next message, null once the connection is closed: also if it was closed by the other end mid-read (an exception). */
	fun receiveOrNullAfterClose(): ServerMessage? = try {
		receive()
	} catch (_: java.net.SocketException) {
		null
	}

	/** The next message, which must be an [M]. */
	inline fun <reified M : ServerMessage> next(): M = assertIs<M>(receive())

	/** The next [M], skipping any other messages before it. */
	inline fun <reified M : ServerMessage> skipTo(): M {
		while (true) {
			val message = receive() ?: fail("The connection closed")
			if (message is M) return message
		}
	}

	/**
	 * The next message that says who's being asked something: a question for this client, a wait
	 * for someone else ([ServerMessage.Waiting]), or the end of the game. Fails on a refusal.
	 */
	fun nextAsked(): ServerMessage {
		while (true) {
			when (val message = receive()) {
				is ServerMessage.Question, is ServerMessage.Waiting, is ServerMessage.GameOver -> return message
				is ServerMessage.Rejected -> fail("Rejected: ${message.reason}")
				is ServerMessage.Error -> fail("Error: ${message.reason}")
				null -> fail("The connection closed")
				else -> {}
			}
		}
	}

	/** Joins as [name]. */
	fun hello(name: String): ServerMessage.Seated {
		send(ClientMessage.Hello(PROTOCOL_VERSION, name = name))
		return next()
	}

	/**
	 * Plays to the end of the game, answering each question at random with an answer that fits,
	 * starting with [waiting], if a question was already asked (and [welcome] read). None should be rejected.
	 */
	fun playRandomly(random: Random, welcome: ServerMessage.Welcome? = null, waiting: ServerMessage.Question? = null): Played {
		var welcome = welcome
		var questions = 0
		val waitedFor = mutableSetOf<Int>()
		if (waiting != null) {
			send(randomReply(waiting, random))
			questions++
		}
		while (true) {
			when (val message = receive()) {
				is ServerMessage.Welcome -> welcome = message
				is ServerMessage.Waiting -> waitedFor += message.player
				is ServerMessage.Question -> {
					send(randomReply(message, random))
					questions++
				}
				is ServerMessage.Rejected -> fail("An answer that fits was rejected: ${message.reason}")
				is ServerMessage.GameOver -> {
					assertNull(receive(), "the connection is closed after the result")
					return Played(welcome ?: fail("No welcome"), message, questions, waitedFor)
				}
				null -> fail("The connection closed before the game was over")
				else -> {}
			}
		}
	}

	override fun close() = socket.close()
}
