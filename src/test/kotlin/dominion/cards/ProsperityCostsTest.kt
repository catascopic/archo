package dominion.cards

import dominion.card.CardDef
import dominion.game.CardTest
import dominion.game.Phase
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Prosperity cards with their own cost (Peddler) or buy rule (Grand Market). Alice's turn. */
class ProsperityCostsTest : CardTest(
    players = 2,
    kingdom = listOf(Peddler, GrandMarket, Village, Smithy, Bridge, Mint, Workshop, Market),
) {

    // ---- Peddler ----

    @Test
    fun `Peddler gives +1 Card, +1 Action and +$1`() {
        game.put(alice.deck, Copper)
        val actions = turn.actions
        play(Peddler)
        assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
        assertEquals(actions + 1, turn.actions)
        assertEquals(1, turn.coins)
    }

    @Test
    fun `outside a Buy phase Peddler costs $8, whatever is in play`() {
        game.put(alice.inPlay, Village, Smithy)
        assertEquals(8, game.costOf(Peddler))
    }

    @Test
    fun `in a Buy phase Peddler costs $2 less per Action card in play`() {
        game.put(alice.inPlay, Village, Smithy, Gold)
        turn.state.phase = Phase.BUY
        assertEquals(8 - 2 * 2, game.costOf(Peddler))
    }

    @Test
    fun `Peddler never costs less than $0`() {
        game.put(alice.inPlay, Village, Village, Village, Village, Village)
        turn.state.phase = Phase.BUY
        assertEquals(0, game.costOf(Peddler))
    }

    @Test
    fun `only the Actions of the player whose Buy phase it is count`() {
        game.put(bob.inPlay, Village, Village, Village)
        turn.state.phase = Phase.BUY
        assertEquals(8, game.costOf(Peddler))
    }

    @Test
    fun `Bridge's reduction adds to Peddler's own`() {
        play(Bridge) // in play, and cards cost $1 less this turn
        turn.state.phase = Phase.BUY
        assertEquals(8 - 2 - 1, game.costOf(Peddler))
    }

    @Test
    fun `Peddler can be bought at its lower cost`() = runBlocking {
        game.put(alice.inPlay, Village, Smithy)
        game.put(alice.hand, Silver, Silver)
        alice.script.pick(Silver, Silver)
        alice.script.pick(Peddler)
        turn.buyPhase()
        assertEquals(0, turn.coins)
        assertEquals(listOf<CardDef>(Peddler), alice.discard.defs())
    }

    // ---- Grand Market ----

    @Test
    fun `Grand Market gives +1 Card, +1 Action, +1 Buy and +$2`() {
        game.put(alice.deck, Copper)
        val buys = turn.buys
        play(GrandMarket)
        assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
        assertEquals(buys + 1, turn.buys)
        assertEquals(2, turn.coins)
    }

    @Test
    fun `Grand Market can't be bought with a Copper in play`() {
        game.put(alice.inPlay, Silver)
        assertTrue(game.canBuy(alice, GrandMarket))
        game.put(alice.inPlay, Copper)
        assertFalse(game.canBuy(alice, GrandMarket))
        assertTrue(game.canBuy(bob, GrandMarket), "only your own Coppers count")
    }

    @Test
    fun `with a Copper played, Grand Market isn't offered to buy`() {
        game.put(alice.hand, Copper, Gold, Gold)
        alice.script.pick(Copper, Gold, Gold)
        alice.script.pick(GrandMarket) // not an option, so the script fails
        assertFailsWith<AssertionError> { runBlocking { turn.buyPhase() } }
    }

    @Test
    fun `without a Copper in play, Grand Market can be bought`() = runBlocking {
        game.put(alice.hand, Gold, Gold)
        alice.script.pick(Gold, Gold)
        alice.script.pick(GrandMarket)
        turn.buyPhase()
        assertEquals(listOf<CardDef>(GrandMarket), alice.discard.defs())
    }

    @Test
    fun `a Copper in play doesn't stop Grand Market being gained`() = runBlocking {
        game.put(alice.inPlay, Copper)
        alice.gains(GrandMarket)
        assertEquals(listOf<CardDef>(GrandMarket), alice.discard.defs())
    }

    @Test
    fun `a Copper that Mint trashed from play no longer counts`() = runBlocking {
        game.put(alice.inPlay, Copper)
        alice.gains(Mint)
        assertTrue(game.canBuy(alice, GrandMarket))
    }
}
