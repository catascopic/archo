package dominion.bots

import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Militia
import dominion.cards.Moat
import dominion.cards.Watchtower
import dominion.cards.Witch
import dominion.game.Game
import dominion.game.Seat
import dominion.game.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * A response window is an option question whose options are offers, so the bot judges each by its card
 * (`wantsToRespond`), as it would a card it holds, not by the option's words.
 */
class HeuristicBotResponseTest {
	private val game = Game(
		listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
		kingdom = listOf(Witch, Militia, Moat, Watchtower),
		random = Random(0),
	)
	private val alice = game.players[0]
	private val bob = game.players[1]

	/** Alice plays [card] from her hand on a turn of her own. */
	private fun alicePlays(card: dominion.game.CardDef) = runBlocking {
		val turn = game.beginTurn(alice)
		turn.play(game.put(alice.hand, card).single())
	}

	@Test
	fun `the bot reveals Moat to an Attack`() {
		game.put(bob.hand, Moat)
		val before = bob.hand.size
		alicePlays(Militia)
		assertEquals(before, bob.hand.size, "Moat blocked Militia: nothing discarded")
	}

	@Test
	fun `the bot reveals Watchtower to trash a Curse it gains`() {
		game.put(bob.hand, Watchtower)
		alicePlays(Witch)
		assertTrue(Curse !in bob.discard && game.trash.any { it.def == Curse }, "the Curse is trashed: ${game.trash.toList()}")
	}
}
