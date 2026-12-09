package dominion.bots

import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cards.Doctor
import dominion.cards.Journeyman
import dominion.cards.WishingWell
import dominion.cli.EventFormatter
import dominion.cli.chooseExtraPiles
import dominion.game.Game
import dominion.game.KingdomPile
import dominion.game.Seat
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking

/**
 * A seed decides the whole game: two bot games with the same seed and kingdom play out the same,
 * word for word. Nothing may depend on an order that isn't fixed, like a `HashMap`'s of cards.
 */
class ReplayTest {
	/** Every line of a bot game's log, as its first player reads it. */
	private fun logOf(seed: Int, kingdom: List<KingdomPile>): List<String> = runBlocking {
		val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, Random(seed))
		val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom, Random(seed), extraPiles = extraPiles)
		game.playToEnd(turnLimit = 300)
		val formatter = EventFormatter(game, viewer = game.players[0].id)
		game.events.mapNotNull(formatter::describe)
	}

	@Test
	fun `bot games with the same seed play out the same`() {
		for (seed in 1..6) {
			// Cards that name a card: the bots look through every card a player has to choose.
			val naming = listOf(WishingWell, Journeyman, Doctor)
			val kingdom = naming + (CURRENT_KINGDOM_CARDS - naming.toSet()).shuffled(Random(seed)).take(7)
			assertEquals(logOf(seed, kingdom), logOf(seed, kingdom), "seed $seed, kingdom $kingdom")
		}
	}
}
