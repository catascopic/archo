package dominion.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readLines
import kotlin.io.path.writeLines
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Games a [GameHub] saves as they're played, and brings back when a hub starts again in the same
 * folder: played again from the saved replies up to the question they were waiting on, for the
 * people to come back to with their tokens.
 */
class SavedGamesTest {
	private val dir: Path = Files.createTempDirectory("dominion-saves")

	@AfterTest
	fun cleanUp() {
		dir.toFile().deleteRecursively()
	}

	/** Runs a hub saving in [dir] while [test] runs, given its port, then stops it, as stopping the server does. */
	private fun <T> withHub(test: suspend CoroutineScope.(port: Int) -> T): T = runBlocking {
		val listener = ServerSocket(0)
		val hub = launch(Dispatchers.Default) { GameHub(listener, say = {}, turnLimit = 300, saveDir = dir).run() }
		try {
			test(listener.localPort)
		} finally {
			hub.cancelAndJoin()
		}
	}

	private fun saved() = dir.listDirectoryEntries().map { it.name }

	private fun againstABot(seed: Int) = GameSettings(seed = seed, bots = listOf("big"))

	/** Comes back to a game with [token], and checks it's seated as [name]. */
	private fun TestClient.comeBack(token: String, name: String) {
		send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
		assertEquals(ServerMessage.Seated(name, token), next<ServerMessage.Seated>())
	}

	@Test
	fun `a game comes back after the hub stops, at the question it was waiting on, and goes on to its end`() {
		lateinit var token: String
		lateinit var welcome: ServerMessage.Welcome
		lateinit var waiting: ServerMessage.Question
		withHub { port ->
			TestClient(port).use { ann ->
				ann.menu("Ann")
				ann.send(ClientMessage.CreateGame(againstABot(31)))
				token = ann.skipTo<ServerMessage.Seated>().token
				welcome = ann.skipTo<ServerMessage.Welcome>()
				waiting = ann.answer(15, Random(1))
			}
		}
		assertEquals(1, saved().size, "kept when the hub stops")

		withHub { port ->
			TestClient(port).use { ann ->
				ann.comeBack(token, "Ann")
				assertEquals(welcome, ann.next<ServerMessage.Welcome>())
				assertEquals(waiting, ann.skipTo<ServerMessage.Question>(), "the same question, with the table as it was")
				assertTrue(ann.playRandomly(Random(2), welcome, waiting).result.scores.isNotEmpty())
			}
		}
		assertEquals(emptyList(), saved(), "gone once the game is over")
	}

	@Test
	fun `what an undo took back stays taken back`() {
		lateinit var token: String
		lateinit var waiting: ServerMessage.Question
		withHub { port ->
			TestClient(port).use { ann ->
				ann.menu("Ann")
				ann.send(ClientMessage.CreateGame(againstABot(32)))
				token = ann.skipTo<ServerMessage.Seated>().token
				val asked = ann.answer(10, Random(3))
				val back = asked.id - 5
				ann.send(ClientMessage.Undo(back))
				ann.skipTo<ServerMessage.Undone>()
				// The question gone back to is asked again, and answered, with two more.
				waiting = ann.answer(3, Random(4))
				assertEquals(1, waiting.timeline)
			}
		}
		withHub { port ->
			TestClient(port).use { ann ->
				ann.comeBack(token, "Ann")
				// Played again from the start: the first timeline again.
				assertEquals(waiting.copy(timeline = 0), ann.skipTo<ServerMessage.Question>())
			}
		}
	}

	@Test
	fun `a game for two people comes back for both, each in their seat`() {
		val tokens = mutableMapOf<String, String>()
		lateinit var waiting: ServerMessage.Question
		withHub { port ->
			val ann = TestClient(port)
			ann.menu("Ann")
			ann.send(ClientMessage.CreateGame(GameSettings(seed = 33, players = 2)))
			tokens["Ann"] = ann.skipTo<ServerMessage.Seated>().token
			val ben = TestClient(port)
			val game = ben.menu("Ben").single().id
			ben.send(ClientMessage.JoinGame(game))
			tokens["Ben"] = ben.skipTo<ServerMessage.Seated>().token
			// Both answer at random, until 30 replies are in: whoever is asked next stops there.
			val replies = AtomicInteger()
			val players = listOf(ann, ben).mapIndexed { i, client ->
				async(Dispatchers.IO) { client.answerUntil(replies, 30, Random(i)) }
			}
			// The first to stop has the question; the other is left waiting for its answer.
			while (players.none { it.isCompleted }) Thread.sleep(20)
			waiting = players.first { it.isCompleted }.await() ?: fail("No question")
			ann.close()
			ben.close()
			players.forEach { it.join() }
		}
		withHub { port ->
			val (ann, ben) = listOf("Ann", "Ben").map { name -> TestClient(port).also { it.comeBack(tokens.getValue(name), name) } }
			val welcomes = listOf(ann, ben).map { it.next<ServerMessage.Welcome>() }
			assertEquals(listOf("Ann", "Ben"), welcomes.map { it.players[it.you] }, "each in their seat")
			val asked = listOf(ann, ben).first { welcomes[listOf(ann, ben).indexOf(it)].you == waiting.player }
			assertEquals(waiting, asked.skipTo<ServerMessage.Question>())
			val played = listOf(ann, ben).mapIndexed { i, client ->
				async(Dispatchers.IO) { client.use { it.playRandomly(Random(10 + i), welcomes[i], if (client === asked) waiting else null) } }
			}
			assertEquals(played[0].await().result.scores, played[1].await().result.scores)
		}
		assertEquals(emptyList(), saved())
	}

	@Test
	fun `a game the same settings no longer deal is set aside, not brought back`() {
		lateinit var token: String
		withHub { port ->
			TestClient(port).use { ann ->
				ann.menu("Ann")
				ann.send(ClientMessage.CreateGame(againstABot(34)))
				token = ann.skipTo<ServerMessage.Seated>().token
				ann.answer(2, Random(5))
			}
		}
		// As if the server's cards had changed since: the kingdom saved isn't the one dealt now.
		val file = dir.listDirectoryEntries().single()
		val lines = file.readLines()
		val header = protocolJson.decodeFromString<SavedLine>(lines.first()) as SavedLine.Header
		file.writeLines(listOf(protocolJson.encodeToString<SavedLine>(header.copy(setup = "Kingdom: something else"))) + lines.drop(1))

		withHub { port ->
			TestClient(port).use { ann ->
				ann.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
				ann.next<ServerMessage.Error>()
			}
			TestClient(port).use { cy -> assertEquals(emptyList(), cy.menu("Cy")) }
		}
		assertEquals(1, saved().size, "kept, to look into")
		assertTrue(saved().single() != file.name, "but not where it would be read again")
	}

	@Test
	fun `a game its one person abandons is over at once, leaves nothing saved, and its token gives only the result`() {
		lateinit var token: String
		withHub { port ->
			TestClient(port).use { ann ->
				ann.menu("Ann")
				ann.send(ClientMessage.CreateGame(againstABot(36)))
				token = ann.skipTo<ServerMessage.Seated>().token
				val you = ann.skipTo<ServerMessage.Welcome>().you
				ann.answer(5, Random(6))
				ann.send(ClientMessage.Abandon)
				assertEquals(you, ann.skipTo<ServerMessage.GameOver>().endedBy)
			}
			assertEquals(emptyList(), saved(), "gone at once")
			TestClient(port).use { ann ->
				ann.comeBack(token, "Ann")
				assertEquals(you(ann), ann.skipTo<ServerMessage.GameOver>().endedBy, "the result, with who ended it")
				assertEquals(null, ann.receiveOrNullAfterClose(), "and nothing more: the game is over")
			}
			TestClient(port).use { cy -> assertEquals(emptyList(), cy.menu("Cy"), "not on the list") }
		}
	}

	/** Ann's seat, from the welcome she's sent again on coming back. */
	private fun you(ann: TestClient) = ann.skipTo<ServerMessage.Welcome>().you

	@Test
	fun `a game dropped before it starts leaves nothing saved`() {
		withHub { port ->
			TestClient(port).use { ann ->
				ann.menu("Ann")
				ann.send(ClientMessage.CreateGame(GameSettings(seed = 35, players = 2)))
				ann.skipTo<ServerMessage.Seated>()
			}
			TestClient(port).use { cy -> if (cy.menu("Cy").isNotEmpty()) cy.gamesUntil { it.isEmpty() } }
		}
		assertEquals(emptyList(), saved())
	}

	@Test
	fun `a save file is read as its replies, less those an undo took back, and a last line cut short is left out`() {
		val file = dir.resolve("game-1.json")
		val header = SavedLine.Header(1, "Ann", againstABot(1), "Kingdom: ...", listOf(SavedPerson("Ann", "1.a"), SavedPerson("Ben", "1.b")))
		val lines: List<SavedLine> = listOf(
			header,
			SavedLine.Taken(0, ClientMessage.Option(1, 0)),
			SavedLine.Taken(1, ClientMessage.Option(1, 1)),
			SavedLine.Taken(0, ClientMessage.Option(2, 0)),
			SavedLine.Undone(1),
			SavedLine.Taken(1, ClientMessage.YesNo(1, true, timeline = 1)),
		)
		file.writeLines(lines.map { protocolJson.encodeToString<SavedLine>(it) } + """{"type":"reply","person":0,"rep""")
		val saved = SavedGame.read(file)
		assertEquals(header, saved.header)
		assertEquals(listOf(ClientMessage.Option(1, 0)), saved.repliesOf(0))
		assertEquals(listOf(ClientMessage.YesNo(1, true, timeline = 1)), saved.repliesOf(1))
	}
}

/** Answers the next [count] questions at random, and gives the one after, unanswered. */
private fun TestClient.answer(count: Int, random: Random): ServerMessage.Question {
	var answered = 0
	while (true) {
		when (val message = receive()) {
			is ServerMessage.Question -> if (answered == count) return message else {
				send(randomReply(message, random))
				answered++
			}
			is ServerMessage.GameOver -> fail("The game ended")
			null -> fail("The connection closed")
			else -> {}
		}
	}
}

/**
 * Answers questions at random, counting every player's replies in [replies], until there are
 * [most]: gives the question it stops at, or null once its connection is closed.
 */
private fun TestClient.answerUntil(replies: AtomicInteger, most: Int, random: Random): ServerMessage.Question? {
	while (true) {
		val message = receiveOrNullAfterClose() ?: return null
		if (message is ServerMessage.Question) {
			if (replies.getAndIncrement() >= most) return message
			send(randomReply(message, random))
		}
	}
}
