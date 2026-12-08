package dominion.cli

import dominion.bots.BigMoneyBot
import dominion.cards.BASE_SET
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every game's log is appended to a file in a folder, as the game goes. */
class GameLogTest {
	@Test
	fun `a game's log is written to a new file in the folder, header first and result last`() = runBlocking {
		val folder = createTempDirectory("dominion-log-test").resolve("not-made-yet") // the log makes the folder
		val log = GameLog.start(folder, seed = 42, header = listOf("Test game", "Kingdom: …"))
		val seats = listOf(Seat("Alice", LoggingDecider(BigMoneyBot(), log)), Seat("Bob", LoggingDecider(BigMoneyBot(), log)))
		val game = Game(seats, BASE_SET.take(10), Random(42))

		// Nothing is held back until the end: the header is on disk before the game starts.
		assertEquals("Test game\nKingdom: …\n", log.path.readText())

		game.playToEnd()
		log.finish(game, listOf("Game over."))

		val text = log.path.readText()
		assertTrue(text.startsWith("Test game\nKingdom: …\n"), text.take(80))
		assertContains(text, "=== Turn 1: Alice ===")
		assertContains(text, "Alice plays Copper")
		assertTrue(text.endsWith("Game over.\n"), text.takeLast(80))
		assertContains(log.path.fileName.toString(), "seed42")
	}
}
