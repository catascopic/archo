package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cli.chooseExtraPiles
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Abandoning a game ([ClientMessage.Abandon]): its one person ends it for good, but not a game with others in it. */
class AbandonTest {
	private val listener = ServerSocket(0)

	private fun newGame(seats: List<Seat>, random: Random): Game {
		val kingdom = ALL_KINGDOM_CARDS.chunked(10)[3]
		return Game(seats, kingdom, random, extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random))
	}

	private fun client() = TestClient(listener.localPort)

	@Test
	fun `against a bot, abandoning at a question ends the game there, with the result as it is`(): Unit = runBlocking {
		val server = async { GameServer(listener, 1, listOf(Seat("Bot", HeuristicBot())), say = {}).run({ Random(3) }, ::newGame) }
		async(Dispatchers.IO) {
			client().use { ann ->
				ann.hello("Ann")
				val you = ann.skipTo<ServerMessage.Welcome>().you
				var asked = ann.skipTo<ServerMessage.Question>()
				repeat(4) {
					ann.send(randomReply(asked, Random(it)))
					asked = ann.skipTo<ServerMessage.Question>()
				}
				ann.send(ClientMessage.Abandon)
				val over = ann.skipTo<ServerMessage.GameOver>()
				assertEquals(you, over.endedBy)
				assertEquals(2, over.results.size)
				assertEquals(null, ann.receiveOrNullAfterClose(), "the connection is closed after the result")
			}
		}.await()
		assertFalse(server.await().isOver, "stopped where it was, not played out")
	}

	@Test
	fun `with other people, abandoning is refused, and the game goes on`(): Unit = runBlocking {
		val server = async { GameServer(listener, 2, emptyList(), say = {}).run({ Random(4) }, ::newGame, turnLimit = 40) }
		// Everything that waits on a socket is on the IO threads: `runBlocking`'s own thread runs the server's coroutine.
		val annPlays = async(Dispatchers.IO) {
			client().use { ann ->
				ann.hello("Ann")
				val welcome = ann.skipTo<ServerMessage.Welcome>()
				val asked = ann.skipTo<ServerMessage.Question>()
				ann.send(ClientMessage.Abandon)
				// Refused for the question she's asked, which still stands.
				assertEquals(asked.id, assertIs<ServerMessage.Rejected>(ann.receive()).question)
				ann.playRandomly(Random(5), welcome, asked)
			}
		}
		val benPlays = async(Dispatchers.IO) {
			client().use { ben ->
				ben.hello("Ben")
				ben.playRandomly(Random(6))
			}
		}
		assertEquals(null, annPlays.await().result.endedBy)
		benPlays.await()
		assertTrue(server.await().turnNumber > 1)
	}
}
