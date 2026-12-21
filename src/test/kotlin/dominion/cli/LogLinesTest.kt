package dominion.cli

import dominion.bots.BigMoneyBot
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.Copper
import dominion.cards.Gold
import dominion.cards.Smithy
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Seat
import dominion.game.put
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The game log's lines: one for each event, whole, and the same whenever they're made. */
class LogLinesTest : CardTest(players = 2) {
	private fun linesOf(from: Int) = LogLines(game).let { words -> game.log.drop(from).mapNotNull(words::line) }

	@Test
	fun `a move says which card, from where, to where and why, hidden cards included`() {
		game.put(alice.deck, Gold, Copper, Copper) // a Copper on top
		val start = game.log.size
		play(Smithy)
		val draws = linesOf(start).filter { "[DRAW]" in it }
		assertEquals(3, draws.size)
		// Bob can't see Alice's draw, but the log is nobody's view: the card is named, with its id.
		assertTrue(draws.all { "Alice" in it && "#" in it }, draws.toString())
		assertTrue(draws.any { "Gold#" in it }, draws.toString())
	}

	@Test
	fun `moving a card into play has no line of its own, since the play does`() {
		val start = game.log.size
		play(Smithy)
		val events = game.log.drop(start)
		val moveToPlay = events.filterIsInstance<GameEvent.CardMove>().first { it.reason == MoveReason.PLAY }
		assertNull(LogLines(game).line(moveToPlay))
		assertNotNull(events.filterIsInstance<GameEvent.Played>().firstOrNull()?.let { LogLines(game).line(it) })
	}

	@Test
	fun `a line needs no events before it`() = runBlocking {
		val bots = listOf(Seat("Alice", BigMoneyBot()), Seat("Bob", BigMoneyBot()))
		val played = Game(bots, ALL_KINGDOM_CARDS.take(10), Random(3)).also { it.playToEnd(turnLimit = 12) }
		val words = LogLines(played)
		val all = played.log.map(words::line)
		// Each event worded alone, from a fresh renderer, gives the same line as in order.
		assertEquals(all, played.log.map { LogLines(played).line(it) })
		assertTrue(all.filterNotNull().isNotEmpty())
	}

	@Test
	fun `every event but a move into play has a line, in a game over every card`() = runBlocking {
		val seats = listOf(Seat("Alice", BigMoneyBot()), Seat("Bob", BigMoneyBot()), Seat("Cy", BigMoneyBot()))
		ALL_KINGDOM_CARDS.chunked(10).forEachIndexed { i, kingdom ->
			val random = Random(i)
			val extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random)
			val played = Game(seats, kingdom, random, extraPiles = extraPiles).also { it.playToEnd(turnLimit = 30) }
			val words = LogLines(played)
			val missing = played.log.filter { words.line(it) == null }
			// A turn's end has a line only if someone's cards changed in it.
			assertTrue(
				missing.all { it is GameEvent.CardMove && it.reason == MoveReason.PLAY || it is GameEvent.TurnEnded && it.changes.isEmpty() },
				missing.take(3).toString(),
			)
		}
	}
}
