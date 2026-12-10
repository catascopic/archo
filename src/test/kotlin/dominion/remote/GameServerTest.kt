package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cli.chooseExtraPiles
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import java.net.Socket
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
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

	private fun server(remoteSeats: Int, bots: List<Seat> = listOf(Seat("Bot", HeuristicBot()))) =
		GameServer(listener, remoteSeats, bots, say = { said += it })

	private fun newGame(seats: List<Seat>): Game {
		val random = Random(7)
		val kingdom = ALL_KINGDOM_CARDS.chunked(10)[3]
		return Game(seats, kingdom, random, extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random))
	}

	private fun client() = TestClient(listener.localPort)

	@Test
	fun `two players join, play a game over the network, and get the result`() {
		runBlocking {
			val game = async { server(remoteSeats = 2).run(Random(1), ::newGame, turnLimit = 300) }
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
			val game = async { server(remoteSeats = 2).run(Random(2), ::newGame, turnLimit = 300) }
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
			val game = async { server(remoteSeats = 2).run(Random(3), ::newGame, turnLimit = 300) }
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
	fun `a player who leaves before the game starts gives up their place`() {
		runBlocking {
			val game = async { server(remoteSeats = 3, bots = emptyList()).run(Random(4), ::newGame, turnLimit = 300) }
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
			send(answer(waiting, random))
			questions++
		}
		while (true) {
			when (val message = receive()) {
				is ServerMessage.Welcome -> welcome = message
				is ServerMessage.Waiting -> waitedFor += message.player
				is ServerMessage.Question -> {
					send(answer(message, random))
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

	/** A random answer to [question] that fits it. */
	private fun answer(question: ServerMessage.Question, random: Random): ClientMessage = when (val ask = question.ask) {
		is Ask.Cards -> {
			val most = minOf(ask.max, ask.options.size)
			val count = if (ask.min > most || ask.optional && random.nextInt(4) == 0) 0 else random.nextInt(ask.min, most + 1)
			ClientMessage.Cards(question.id, ask.options.shuffled(random).take(count).map { it.id })
		}
		is Ask.Option -> ClientMessage.Option(question.id, random.nextInt(ask.options.size))
		is Ask.Options -> ClientMessage.Options(question.id, ask.options.indices.shuffled(random).take(ask.count))
		is Ask.YesNo -> ClientMessage.YesNo(question.id, random.nextBoolean())
		is Ask.Amount -> ClientMessage.Option(question.id, random.nextInt(ask.amounts.size))
		is Ask.Name -> ClientMessage.Name(question.id, ask.suggestions.randomOrNull(random) ?: "Copper")
		is Ask.Order -> ClientMessage.Cards(question.id, ask.cards.shuffled(random).map { it.id })
		is Ask.Buy -> when (random.nextInt(3)) {
			0 -> ClientMessage.Buy(question.id, card = ask.cards.randomOrNull(random)?.id)
			1 -> ClientMessage.Buy(question.id, event = ask.events.randomOrNull(random)?.name)
			else -> ClientMessage.Buy(question.id)
		}
	}

	override fun close() = socket.close()
}
