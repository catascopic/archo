package dominion.cli

import dominion.bots.BigMoneyBot
import dominion.cards.BASE_SET
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The text at the end of a game: who won in a box, the scores in columns, then the decks. */
class GameResultTest {
	private fun finishedGame(): Game = runBlocking {
		val game = Game(listOf(Seat("Alice", BigMoneyBot()), Seat("Bob", BigMoneyBot())), BASE_SET.take(10), Random(7))
		game.playToEnd()
		game
	}

	@Test
	fun `the result names the winner in a box, then lists scores in columns and then decks`() {
		val game = finishedGame()
		val winner = winnersOf(game).single()
		val lines = resultLines(game)

		assertEquals("Game over after ${game.turnNumber} turns.", lines[0])
		assertTrue(lines[2].startsWith("+-") && lines[2].endsWith("-+"), lines[2])
		assertContains(lines[3], "${winner.name} wins!")
		assertEquals(lines[2], lines[4])

		val scoreRows = lines.filter { it.endsWith(" VP") }
		assertEquals(2, scoreRows.size)
		// Names are left-justified and scores right-justified, so "VP" lines up.
		assertEquals(1, scoreRows.map { it.length }.toSet().size, scoreRows.toString())

		val firstDeck = lines.indexOfFirst { it.contains("'s deck (") }
		assertTrue(firstDeck > lines.indexOf(scoreRows.last()), "decks come after the scores")
	}

	@Test
	fun `the player reading the result is told they won`() {
		val game = finishedGame()
		val winner = winnersOf(game).single()
		assertContains(resultLines(game, viewer = winner)[3], "You win!")
	}
}
