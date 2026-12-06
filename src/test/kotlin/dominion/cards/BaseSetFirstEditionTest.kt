package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Base set cards the 2nd edition removed (Feast's tests are with the Base set's). Alice
 * plays; Bob and Carol are the others, in turn order. In `game.put(deck, …)` the last card is
 * on top.
 */
class BaseSetFirstEditionTest : CardTest(players = 3, kingdom = listOf(Moat, Tunnel)) {
    private fun log() = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }

    // ---- Adventurer ----

    @Test
    fun `Adventurer reveals until 2 Treasures, takes them and discards the rest`() {
        game.put(alice.deck, Gold, Copper, Estate, Silver, Smithy)

        play(Adventurer)

        assertEquals(setOf(Silver, Copper), alice.hand.defs().toSet())
        assertEquals(setOf(Smithy, Estate), alice.discard.defs().toSet())
        assertEquals(listOf<CardDef>(Gold), alice.deck.defs(), "stops at the second Treasure")
    }

    @Test
    fun `Adventurer shuffles without the cards it revealed, and keeps one Treasure if that's all there is`() {
        game.put(alice.deck, Estate)
        game.put(alice.discard, Copper)

        play(Adventurer)

        assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
        assertEquals(listOf<CardDef>(Estate), alice.discard.defs(), "the revealed Estate wasn't shuffled in")
        assertTrue(alice.deck.isEmpty())
    }

    // ---- Chancellor ----

    @Test
    fun `Chancellor gives +$2 and may put the deck into the discard pile`() {
        game.put(alice.deck, Copper, Gold)
        alice.script.yes()

        play(Chancellor)

        assertEquals(2, turn.coins)
        assertTrue(alice.deck.isEmpty())
        assertEquals(setOf(Copper, Gold), alice.discard.defs().toSet())
        assertTrue("  You put your deck (2 cards) into your discard pile" in log(), log().toString())
    }

    @Test
    fun `declining Chancellor leaves the deck`() {
        game.put(alice.deck, Copper)
        alice.script.no()
        play(Chancellor)
        assertEquals(listOf<CardDef>(Copper), alice.deck.defs())
    }

    @Test
    fun `with no deck Chancellor doesn't ask`() {
        game.put(alice.discard, Copper)
        play(Chancellor) // no question: there's nothing to put
        assertEquals(2, turn.coins)
    }

    @Test
    fun `Chancellor's deck isn't discarded, so a Tunnel in it gives no Gold`() {
        game.put(alice.deck, Tunnel, Copper)
        alice.script.yes()

        play(Chancellor) // Tunnel would ask to be revealed if this were discarding

        assertEquals(setOf(Tunnel, Copper), alice.discard.defs().toSet())
    }

    // ---- Spy ----

    @Test
    fun `Spy reveals Alice's top card and then each other player's, and Alice decides each`() {
        game.put(alice.deck, Estate, Copper) // Copper is drawn, Estate revealed
        game.put(bob.deck, Gold)
        game.put(carol.deck, Copper)
        alice.script.pick(Estate)    // discard her own Estate
        alice.script.pick(Gold)      // discard Bob's Gold
        alice.script.pickNothing()   // put Carol's Copper back

        play(Spy)

        assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
        assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
        assertEquals(listOf<CardDef>(Gold), bob.discard.defs())
        assertEquals(listOf<CardDef>(Copper), carol.deck.defs())
        assertTrue(carol.discard.isEmpty())
    }

    @Test
    fun `Moat protects Bob from Spy, but Alice still reveals her own card`() {
        game.put(alice.deck, Estate, Copper)
        game.put(bob.hand, Moat)
        game.put(bob.deck, Gold)
        game.put(carol.deck, Silver)
        bob.script.pick(Moat)
        alice.script.pickNothing() // her Estate goes back
        alice.script.pick(Silver)  // Carol's Silver is discarded

        play(Spy)

        assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
        assertEquals(listOf<CardDef>(Gold), bob.deck.defs(), "Bob revealed nothing")
        assertEquals(listOf<CardDef>(Silver), carol.discard.defs())
    }

    // ---- Thief ----

    @Test
    fun `Thief trashes a Treasure Alice picks from each, then she gains the ones she wants`() {
        game.put(bob.deck, Estate, Gold)
        game.put(carol.deck, Copper, Silver)
        alice.script.pick(Gold)   // Bob's
        alice.script.pick(Silver) // Carol's
        alice.script.pick(Gold)   // gain the Gold, leave the Silver

        play(Thief)

        assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
        assertEquals(listOf<CardDef>(Estate), bob.discard.defs())
        assertEquals(listOf<CardDef>(Copper), carol.discard.defs())
    }

    @Test
    fun `the others discard their revealed cards only after Alice has gained`() {
        game.put(bob.deck, Estate, Gold)
        alice.script.pick(Gold)
        alice.script.pick(Gold)

        play(Thief)

        val moves = game.events.filterIsInstance<GameEvent.Moved>()
        val gained = moves.indexOfFirst { it.reason == MoveReason.GAIN && it.card.def == Gold }
        val discarded = moves.indexOfFirst { it.reason == MoveReason.DISCARD && it.card.def == Estate }
        assertTrue(gained in 0..<discarded, "gain at $gained, discard at $discarded")
    }

    @Test
    fun `Thief finding no Treasures asks nothing, and Moat protects`() {
        game.put(bob.hand, Moat)
        game.put(bob.deck, Silver, Gold)
        game.put(carol.deck, Estate, Estate)
        bob.script.pick(Moat)

        play(Thief)

        assertTrue(game.trash.isEmpty())
        assertEquals(listOf<CardDef>(Silver, Gold), bob.deck.defs())
        assertEquals(listOf<CardDef>(Estate, Estate), carol.discard.defs())
    }

    // ---- Woodcutter ----

    @Test
    fun `Woodcutter gives +1 Buy and +$2`() {
        play(Woodcutter)
        assertEquals(2, turn.buys)
        assertEquals(2, turn.coins)
    }
}

/** How SimpleBot answers the questions these cards ask. */
class BaseSetFirstEditionBotTest {
    private val game = Game(listOf(Seat("Bot", SimpleBot()), Seat("Other", SimpleBot())), kingdom = emptyList(), Random(0), startingDeck = emptyList())
    private val bot = game.players[0]

    private fun choose(purpose: Purpose, options: List<CardDef>, min: Int = 0, max: Int = 1) = runBlocking {
        val cards = game.put(game.players[1].hand, *options.toTypedArray())
        SimpleBot().chooseCards(game, bot, CardChoice("?", purpose, cards, min, max)).defs()
    }

    @Test
    fun `with Spy the bot discards its own junk and the other player's good cards`() {
        assertEquals(listOf<CardDef>(Estate), choose(Purpose.DISCARD, listOf(Estate)))
        assertEquals(listOf<CardDef>(), choose(Purpose.DISCARD, listOf(Gold)))
        assertEquals(listOf<CardDef>(Gold), choose(Purpose.DISCARD_FOR_OPPONENT, listOf(Gold)))
        assertEquals(listOf<CardDef>(), choose(Purpose.DISCARD_FOR_OPPONENT, listOf(Copper)))
    }

    @Test
    fun `with Thief the bot gains every trashed Treasure it would buy, the best first`() {
        game.put(bot.discard, Gold) // enough money that it doesn't want Copper
        assertEquals(listOf<CardDef>(Gold, Silver), choose(Purpose.GAIN, listOf(Silver, Copper, Gold), max = 3))
    }
}
