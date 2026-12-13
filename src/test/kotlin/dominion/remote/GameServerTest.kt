package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.Militia
import dominion.cli.chooseExtraPiles
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.ServerSocket
import java.net.Socket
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
 * server runs in the test's own coroutine, as `runBlocking` gives.
 */
class GameServerTest {
	private val said = mutableListOf<String>()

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
					assertEquals(ServerMessage.Undone(10, eventsBefore.getValue(10)), client.next<ServerMessage.Undone>(), "nothing comes before it: the replay isn't sent")
					assertEquals(asked[10], client.next<ServerMessage.Question>(), "question 10 again, as it was")
					assertTrue(waiting.id != 10)

					// Answered again, and on to the end of the game.
					client.playRandomly(Random(14), welcome, waiting = asked.getValue(10))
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
					assertEquals(third, client.next<ServerMessage.Question>(), "the same question, Gold and all")
					// And undone back to the give itself: the Gold is gone.
					client.send(ClientMessage.Undo(first.id))
					client.next<ServerMessage.Undone>()
					assertEquals(first, client.next<ServerMessage.Question>())
					client.playRandomly(random, welcome, waiting = first)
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
	fun `undo is refused in a game with other people in it`() {
		runBlocking {
			val game = async { server(remoteSeats = 2).run({ Random(6) }, ::newGame, turnLimit = 300) }
			val players = listOf("Ann", "Ben").mapIndexed { i, name ->
				async(Dispatchers.IO) {
					client().use { client ->
						client.hello(name)
						val welcome = client.skipTo<ServerMessage.Welcome>()
						val first = client.skipTo<ServerMessage.Question>()
						client.send(randomReply(first, Random(i)))
						val second = client.skipTo<ServerMessage.Question>()
						client.send(ClientMessage.Undo(first.id))
						val refused = client.skipTo<ServerMessage.Rejected>()
						assertEquals(ServerMessage.Rejected(second.id, "Undo is only for a game against bots, with no one else to take moves back from"), refused)
						client.playRandomly(Random(20 + i), welcome, waiting = second)
					}
				}
			}
			players.awaitAll()
			assertTrue(game.await().isOver)
		}
	}

	@Test
	fun `while an Attack's victims decide at once, the others are told everyone still deciding`() {
		// Three people with nothing but Militia, for one turn: the first player plays it, and both others are asked to discard.
		val militiaGame = { seats: List<Seat>, random: Random -> Game(seats, listOf(Militia), random, startingDeck = List(5) { Militia }) }
		val secondVictimAsked = CompletableDeferred<Unit>()
		runBlocking {
			val game = async { server(remoteSeats = 3, bots = emptyList()).run({ Random(7) }, militiaGame, turnLimit = 1) }
			val players = listOf("Ann", "Ben", "Cal").mapIndexed { i, name ->
				async(Dispatchers.IO) {
					client().use { client ->
						client.hello(name)
						val random = Random(30 + i)
						val welcome = client.skipTo<ServerMessage.Welcome>()
						val told = mutableListOf<List<Int>>()
						while (true) {
							when (val message = client.receive()) {
								is ServerMessage.Waiting -> told += message.players
								is ServerMessage.Question -> {
									val ask = message.ask
									val reply = when {
										ask is Ask.Cards && ask.purpose == "PLAY" -> ClientMessage.Cards(message.id, listOf(ask.options.first { it.name == "Militia" }.id))
										message.ahead -> randomReply(message, random).also { secondVictimAsked.complete(Unit) }
										message.prompt.startsWith("Discard down to") -> {
											// The first victim decides only once the second has been asked too.
											withTimeout(10_000) { secondVictimAsked.await() }
											randomReply(message, random)
										}
										else -> randomReply(message, random)
									}
									client.send(reply)
								}
								is ServerMessage.GameOver -> break
								null -> fail("The connection closed before the game was over")
								else -> {}
							}
						}
						welcome.you to told
					}
				}
			}
			val told = players.awaitAll().toMap()
			val played = game.await()
			val (attacker, first, second) = played.players.map { it.id.index }

			assertTrue(secondVictimAsked.isCompleted, "the second victim was asked ahead")
			for ((seat, waits) in told) assertTrue(waits.none { seat in it }, "seat $seat was never told it was keeping itself waiting: $waits")
			val whileDiscarding = told.getValue(attacker).dropWhile { it != listOf(first) }
			// The second answers at once, ahead; the first, holding back, is then the one still deciding.
			assertEquals(listOf(listOf(first), listOf(first, second), listOf(first)), whileDiscarding.take(3), "the attacker saw the first victim deciding, then both, then the first alone")
			assertTrue(listOf(first) in told.getValue(second), "the second victim, done ahead, was told the first is still deciding")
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
				is ServerMessage.Waiting -> waitedFor += message.players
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
