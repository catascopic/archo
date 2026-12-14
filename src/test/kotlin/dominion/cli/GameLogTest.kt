package dominion.cli

import dominion.bots.BigMoneyBot
import dominion.bots.HeuristicBot
import dominion.cards.BASE_SET
import dominion.game.Decider
import dominion.game.Game
import dominion.game.Player
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.io.path.createTempDirectory
import kotlin.io.path.readText
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

	@Test
	fun `the logging decider passes on what it doesn't do itself, like a question going live`() = runBlocking {
		val log = GameLog.start(createTempDirectory("dominion-log-test"), seed = 1, header = listOf("Test game"))
		// A person who put off their question: what `dominion serve` wraps a remote player's decider in.
		val person = object : Decider by HeuristicBot() {
			override val answersAtOnce = false
			override suspend fun questionLive(game: Game, player: Player) = true
		}
		val logging = LoggingDecider(person, log)
		val game = Game(listOf(Seat("Alice", logging), Seat("Bob", BigMoneyBot())), BASE_SET.take(10), Random(1))

		assertFalse(logging.answersAtOnce)
		assertTrue(logging.questionLive(game, game.players[0]), "told the question went live, it says it was put off")
	}

	@Test
	fun `after an undo, the log notes it and goes on from there, without the replay written again`() = runBlocking {
		val log = GameLog.start(createTempDirectory("dominion-log-test"), seed = 7, header = listOf("Test game"))
		fun newGame() = Game(listOf(Seat("Alice", LoggingDecider(BigMoneyBot(), log)), Seat("Bob", LoggingDecider(BigMoneyBot(), log))), BASE_SET.take(10), Random(7))
		newGame().playToEnd(turnLimit = 8)
		val before = log.path.readText()

		// The undo plays the game again, up to the point gone back to: none of that is written.
		val again = newGame()
		again.playToEnd(turnLimit = 4)
		assertEquals(before, log.path.readText())

		log.undone(again, "(Alice undid, back to: Buy a card)")
		assertEquals(before + "(Alice undid, back to: Buy a card)\n", log.path.readText())

		// From there on, the game is written as it goes. Played the same, it's what was written after that point the first time.
		again.playToEnd(turnLimit = 8)
		val after = log.path.readText().substringAfter("(Alice undid, back to: Buy a card)\n")
		assertTrue(after.isNotEmpty())
		assertTrue("=== Turn 1:" !in after, after.take(200))
		assertTrue(before.endsWith(after), after.take(200))
	}
}
