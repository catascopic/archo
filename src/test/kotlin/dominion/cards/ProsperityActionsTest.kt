package dominion.cards

import dominion.card.CardDef
import dominion.game.CardTest
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Prosperity cards that needed nothing new from the engine: Anvil, Worker's Village, Clerk,
 * City, Magnate, Rabble, Vault, Expand, Forge and King's Court. Alice plays them on her turn;
 * Bob and Carol are the other players.
 */
class ProsperityActionsTest : CardTest(
    players = 3,
    kingdom = listOf(Anvil, WorkersVillage, Clerk, City, Magnate, Rabble, Vault, Expand, Forge, KingsCourt),
) {

    /** Ends Alice's turn and starts her next one with [hand] in hand (skipping the others' turns). */
    private fun nextTurnWith(vararg hand: CardDef): Turn = runBlocking {
        turn.cleanUp()
        game.put(alice.hand, *hand)
        game.beginTurn(alice).also { it.startOfTurn() }
    }

    /** Empties the Supply pile of [card]. */
    private fun emptyPile(card: CardDef) {
        val pile = game.supply.pileNamed(card.name)!!
        for (c in pile.toList()) game.trash(c)
    }

    // ---- Anvil ----

    @Test
    fun `Anvil makes $1 and may discard a Treasure to gain a card costing up to $4`() {
        game.put(alice.hand, Copper, Estate)
        alice.script.pick(Copper) // discard it
        alice.script.pick(Silver) // gain it
        play(Anvil)
        assertEquals(1, turn.coins)
        assertEquals(setOf<CardDef>(Copper, Silver), alice.discard.defs().toSet())
    }

    @Test
    fun `Anvil may discard nothing, and gains nothing then`() {
        game.put(alice.hand, Copper)
        alice.script.pickNothing()
        play(Anvil)
        assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
        assertTrue(alice.discard.isEmpty())
    }

    @Test
    fun `with no Treasure in hand, Anvil asks nothing`() {
        game.put(alice.hand, Estate)
        play(Anvil)
        assertEquals(1, turn.coins)
    }

    // ---- Worker's Village ----

    @Test
    fun `Worker's Village gives +1 Card, +2 Actions and +1 Buy`() {
        game.put(alice.deck, Copper)
        val actions = turn.actions
        val buys = turn.buys
        play(WorkersVillage)
        assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
        assertEquals(actions + 2, turn.actions)
        assertEquals(buys + 1, turn.buys)
    }

    // ---- Clerk ----

    @Test
    fun `Clerk gives +$2, and each other player with 5 or more cards puts one onto their deck`() {
        game.put(bob.hand, Copper, Copper, Copper, Copper, Estate)
        game.put(carol.hand, Copper, Copper, Copper, Copper)
        bob.script.pick(Estate)
        play(Clerk)
        assertEquals(2, turn.coins)
        assertEquals(Estate, bob.deck.top?.def)
        assertEquals(4, bob.hand.size)
        assertEquals(4, carol.hand.size, "Carol had only 4")
    }

    @Test
    fun `at the start of Alice's turn she may play Clerk from her hand, using no Action`() {
        alice.script.pick(Clerk)
        game.put(bob.hand, Copper, Copper, Copper, Copper, Estate)
        bob.script.pick(Estate)
        val next = nextTurnWith(Clerk)
        assertEquals(2, next.coins)
        assertEquals(1, next.actions)
        assertEquals(listOf<CardDef>(Clerk), alice.inPlay.defs())
        assertEquals(Estate, bob.deck.top?.def)
    }

    @Test
    fun `Alice may keep Clerk in hand at the start of her turn`() {
        alice.script.pickNothing()
        val next = nextTurnWith(Clerk)
        assertEquals(0, next.coins)
        assertEquals(listOf<CardDef>(Clerk), alice.hand.defs())
    }

    @Test
    fun `each Clerk in hand can be played at the start of the turn`() {
        alice.script.pick(Clerk)
        alice.script.pick(Clerk)
        val next = nextTurnWith(Clerk, Clerk)
        assertEquals(4, next.coins)
        assertTrue(alice.hand.isEmpty())
    }

    @Test
    fun `Clerk played at the start of a turn is still an Attack that Moat blocks`() {
        alice.script.pick(Clerk)
        game.put(bob.hand, Moat, Copper, Copper, Copper, Copper)
        bob.script.pick(Moat) // reveal it
        nextTurnWith(Clerk)
        assertEquals(5, bob.hand.size)
    }

    // ---- City ----

    @Test
    fun `City with no empty Supply piles gives +1 Card and +2 Actions`() {
        game.put(alice.deck, Copper, Copper)
        val actions = turn.actions
        play(City)
        assertEquals(1, alice.hand.size)
        assertEquals(actions + 2, turn.actions)
        assertEquals(0, turn.coins)
    }

    @Test
    fun `City with one empty Supply pile draws one more`() {
        emptyPile(Curse)
        game.put(alice.deck, Copper, Copper)
        val buys = turn.buys
        play(City)
        assertEquals(2, alice.hand.size)
        assertEquals(buys, turn.buys)
    }

    @Test
    fun `City with two empty Supply piles also gives +1 Buy and +$1`() {
        emptyPile(Curse)
        emptyPile(Anvil)
        game.put(alice.deck, Copper, Copper)
        val buys = turn.buys
        play(City)
        assertEquals(2, alice.hand.size)
        assertEquals(buys + 1, turn.buys)
        assertEquals(1, turn.coins)
    }

    // ---- Magnate ----

    @Test
    fun `Magnate reveals the hand and draws a card per Treasure in it`() {
        game.put(alice.hand, Copper, Silver, Estate)
        game.put(alice.deck, Gold, Gold, Gold)
        play(Magnate)
        assertEquals(3 + 2, alice.hand.size)
    }

    // ---- Rabble ----

    @Test
    fun `Rabble makes the others discard revealed Actions and Treasures, and put the rest back in any order`() {
        game.put(alice.deck, Copper, Copper, Copper)
        game.put(bob.deck, Duchy, Estate, Smithy, Copper) // Copper on top
        game.put(carol.deck, Gold, Estate, Duchy, Silver)
        carol.script.order(Estate, Duchy) // Estate on top
        play(Rabble)
        assertEquals(3, alice.hand.size)
        assertEquals(setOf<CardDef>(Copper, Smithy), bob.discard.defs().toSet())
        assertEquals(listOf<CardDef>(Duchy, Estate), bob.deck.defs())
        assertEquals(listOf<CardDef>(Silver), carol.discard.defs())
        assertEquals(listOf<CardDef>(Gold, Duchy, Estate), carol.deck.defs())
    }

    // ---- Vault ----

    @Test
    fun `Vault draws 2 and gives +$1 per card discarded, and each other player may discard 2 to draw 1`() {
        game.put(alice.hand, Estate, Estate)
        game.put(alice.deck, Copper, Copper)
        alice.script.pick(Estate, Estate)
        game.put(bob.hand, Moat, Estate, Duchy) // not an Attack, so Moat isn't offered
        game.put(bob.deck, Gold)
        bob.script.pick(Estate, Duchy)
        game.put(carol.hand, Copper)
        game.put(carol.deck, Gold)
        carol.script.pick(Copper) // all she has: discarded, but she draws nothing
        play(Vault)
        assertEquals(2, turn.coins)
        assertEquals(listOf<CardDef>(Moat, Gold), bob.hand.defs())
        assertTrue(carol.hand.isEmpty())
        assertEquals(listOf<CardDef>(Gold), carol.deck.defs())
    }

    @Test
    fun `the others may decline Vault's offer`() {
        game.put(bob.hand, Copper, Copper)
        bob.script.pickNothing()
        game.put(carol.hand, Copper, Copper)
        carol.script.pickNothing()
        play(Vault)
        assertEquals(2, bob.hand.size)
    }

    // ---- Expand ----

    @Test
    fun `Expand trashes a card and gains one costing up to $3 more`() {
        game.put(alice.hand, Silver)
        alice.script.pick(Silver)
        alice.script.pick(Gold)
        play(Expand)
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
        assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
    }

    // ---- Forge ----

    @Test
    fun `Forge gains a card costing exactly the total cost of the cards it trashed`() {
        game.put(alice.hand, Estate, Silver, Copper)
        alice.script.pick(Estate, Silver)
        alice.script.pick(Vault) // $2 + $3
        play(Forge)
        assertEquals(listOf<CardDef>(Vault), alice.discard.defs())
    }

    @Test
    fun `Forge trashing nothing gains a card costing $0`() {
        game.put(alice.hand, Silver)
        alice.script.pickNothing()
        alice.script.pick(Copper)
        play(Forge)
        assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
    }

    @Test
    fun `Forge totals costs as they are once trashed, so Bridge lowers the total`() {
        play(Bridge) // cards cost $1 less this turn
        game.put(alice.hand, Estate, Silver)
        alice.script.pick(Estate, Silver) // $1 + $2
        alice.script.pick(Clerk) // $4 - $1
        play(Forge)
        assertEquals(listOf<CardDef>(Clerk), alice.discard.defs())
    }

    @Test
    fun `with no card costing exactly the total, Forge gains nothing`() {
        game.put(alice.hand, Gold, Gold, Gold) // $18: nothing costs that
        alice.script.pick(Gold, Gold, Gold)
        play(Forge)
        assertTrue(alice.discard.isEmpty())
    }

    // ---- King's Court ----

    @Test
    fun `King's Court plays an Action three times`() {
        game.put(alice.hand, Smithy)
        repeat(9) { game.put(alice.deck, Copper) }
        alice.script.pick(Smithy)
        play(KingsCourt)
        assertEquals(9, alice.hand.size)
    }

    @Test
    fun `King's Court may play nothing`() {
        game.put(alice.hand, Smithy)
        alice.script.pickNothing()
        play(KingsCourt)
        assertEquals(listOf<CardDef>(Smithy), alice.hand.defs())
    }

    @Test
    fun `King's Court on King's Court plays three more cards, three times each`() {
        game.put(alice.hand, KingsCourt, Village, Village, Village)
        repeat(9) { game.put(alice.deck, Copper) }
        val actions = turn.actions
        alice.script.pick(KingsCourt)
        alice.script.pick(Village)
        alice.script.pick(Village)
        alice.script.pick(Village)
        play(KingsCourt)
        assertEquals(actions + 3 * 3 * 2, turn.actions)
        assertEquals(9, alice.hand.size)
    }

    @Test
    fun `King's Court playing a Duration stays in play with it`() = runBlocking {
        game.put(alice.hand, Caravan)
        repeat(3) { game.put(alice.deck, Copper) }
        alice.script.pick(Caravan)
        play(KingsCourt)
        turn.cleanUp()
        assertEquals(listOf<CardDef>(KingsCourt, Caravan), alice.inPlay.defs())
    }
}
