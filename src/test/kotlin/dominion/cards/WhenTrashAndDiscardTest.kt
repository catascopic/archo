package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.Trigger
import dominion.game.CardInstance
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Occurrence
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Response
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * When-trash and when-discard abilities, and the one route each for trashing and discarding.
 * None of our cards has such an ability yet, so these tests use stand-ins (below), each like a
 * real card. They check that every way of trashing or discarding sets those abilities off, and
 * that cards trashed or discarded by one effect all move before any ability resolves.
 *
 * Rules: Basic timing rules: When-trash abilities, When-discard abilities; Clean-up phase.
 */
class WhenTrashAndDiscardTest : CardTest(players = 2, kingdom = listOf(Fort, Burrow)) {

    // ---- Trashing ----

    @Test
    fun `Chapel trashes its cards at once, then each when-trash ability resolves, in the order the player chooses`() {
        game.put(alice.hand, Fort, Fort, Copper)
        alice.script.pick(Fort, Fort, Copper) // Chapel: trash these
        alice.script.pick(Fort) // which Fort's ability resolves first
        play(Chapel)

        assertEquals(listOf<CardDef>(Fort, Fort), alice.hand.defs())
        assertEquals(listOf<CardDef>(Copper), game.trash.defs())
        val trashMoves = game.events.filterIsInstance<GameEvent.Moved>()
            .filter { it.to === game.trash || it.from === game.trash }
            .map { if (it.to === game.trash) "into the trash" else "out of the trash" }
        assertEquals(List(3) { "into the trash" } + List(2) { "out of the trash" }, trashMoves, "all trashed before either Fort came back")
    }

    @Test
    fun `a card trashing itself sets off when-trash abilities before its effect goes on`() {
        game.put(alice.hand, Marketplace)
        alice.script.pick(Marketplace) // Feast was trashed: discard Marketplace for a Gold
        alice.script.pick(Duchy) // then Feast gains a card costing up to $5
        play(Feast)

        assertEquals(listOf<CardDef>(Feast), game.trash.defs())
        assertEquals(listOf<CardDef>(Marketplace, Gold, Duchy), alice.discard.defs())
    }

    @Test
    fun `trashing a card from the Supply is trashing it, but it wasn't anyone's card`() {
        game.put(alice.hand, Marketplace)
        alice.script.option("Trash an Action card from the Supply")
        alice.script.pick(Fort)
        // No question for Marketplace: the Fort wasn't one of Alice's cards. (Market Square 3)
        play(Lurker)

        assertEquals(listOf<CardDef>(Marketplace, Fort), alice.hand.defs(), "Alice trashed the Fort, so it came to her hand")
        assertTrue(turn.gainedBy(alice).isEmpty(), "which isn't gaining it (Fortress)")
    }

    @Test
    fun `a card another player's Attack makes you trash is one you trashed`() {
        game.put(bob.deck, Fort)
        alice.script.pick(Fort) // Swindler: the card costing $4 that Bob gains instead
        play(Swindler)

        assertEquals(listOf<CardDef>(Fort), bob.hand.defs(), "Bob trashed it, so its ability was his")
        assertEquals(listOf<CardDef>(Fort), bob.discard.defs(), "and Swindler still gave him a card costing the same")
        assertTrue(game.trash.isEmpty())
    }

    @Test
    fun `Watchtower trashing a gained card sets off that card's when-trash ability`() {
        game.put(alice.hand, Watchtower)
        alice.script.pick(Watchtower) // reveal it
        alice.script.pick(Fort) // and trash the gained Fort
        runBlocking { turn.gain(Fort) }

        assertEquals(listOf<CardDef>(Watchtower, Fort), alice.hand.defs())
        assertTrue(game.trash.isEmpty())
    }

    // ---- Discarding ----

    @Test
    fun `discarding down to 3 discards at once, so a Watchtower discarded with a Tunnel is gone before its Gold`() {
        game.put(bob.hand, Burrow, Watchtower, Copper, Copper, Copper)
        bob.script.pick(Burrow, Watchtower) // Militia: discard these two
        bob.script.pick(Burrow) // reveal it for a Gold; Watchtower is no longer in hand to react to that
        play(Militia)

        assertEquals(listOf<CardDef>(Burrow, Watchtower, Gold), bob.discard.defs())
    }

    @Test
    fun `discarding from the deck sets off when-discard abilities`() {
        game.put(bob.deck, Burrow)
        bob.script.pick(Burrow) // Sea Hag discarded it: reveal it for a Gold
        play(SeaHag)

        assertEquals(listOf<CardDef>(Burrow, Gold), bob.discard.defs())
        assertEquals(listOf<CardDef>(Curse), bob.deck.defs(), "then the Curse")
    }

    @Test
    fun `Clean-up discards cards in play one at a time, then the hand at once`() {
        game.put(alice.hand, Burrow) // "other than during Clean-up", so it isn't offered
        play(Pigeon)
        game.put(alice.inPlay, Copper)
        alice.script.pick(Pigeon) // put it onto the deck as it's discarded from play
        runBlocking { turn.cleanUp() }

        val moves = game.events.filterIsInstance<GameEvent.Moved>()
            .filter { it.reason == MoveReason.DISCARD || it.to === alice.deck }
            .map { "${it.card.def} to ${it.to.name}" }
        assertEquals(
            listOf("Pigeon to discard pile", "Pigeon to deck", "Copper to discard pile", "Burrow to discard pile"),
            moves,
            "Pigeon's ability resolved before the Copper was discarded",
        )
        assertTrue(Pigeon in alice.hand.defs(), "drawn again in Clean-up")
    }

    @Test
    fun `gaining a card to the discard pile isn't discarding it`() {
        runBlocking { turn.gain(Burrow) } // nothing to ask: Burrow isn't set off
        assertEquals(listOf<CardDef>(Burrow), alice.discard.defs())
    }

    @Test
    fun `Game's move won't trash or discard a card, since those have routes of their own`() {
        val copper = game.put(alice.hand, Copper).single()
        assertFailsWith<IllegalArgumentException> { game.move(copper, game.trash) }
        assertFailsWith<IllegalArgumentException> { game.move(copper, alice.discard, reason = MoveReason.DISCARD) }
        assertTrue(game.move(copper, alice.discard), "putting it into the discard pile is fine")
    }
}

// ---- Stand-ins for real cards with when-trash and when-discard abilities ----

/** Like Fortress (Dark Ages): when you trash this, it goes into your hand. It was still trashed. */
private object Fort : CardDef("Fort", 4), Action, Trigger {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(2)
    }

    override fun PlayerScope.onCardTrashed(occurrence: Occurrence.CardTrashed, card: CardInstance): Response? {
        if (occurrence.trashed.card != card || occurrence.trasher != player) return null
        return Response(card, mandatory = true) { game.move(occurrence.trashed, hand) }
    }
}

/**
 * Like Market Square (Dark Ages): when one of your cards is trashed, you may discard this from
 * your hand to gain a Gold. Being in your hand is what limits it, so it isn't once only.
 */
private object Marketplace : CardDef("Marketplace", 3), Action, Trigger {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        plusBuys(1)
    }

    override fun PlayerScope.onCardTrashed(occurrence: Occurrence.CardTrashed, card: CardInstance): Response? {
        if (card !in hand || occurrence.from.owner != player.id) return null
        return Response(card, oncePerOccurrence = false) { if (discard(card)) gain(Gold) }
    }
}

/** Like Tunnel (Hinterlands): when you discard this other than during Clean-up, you may reveal it to gain a Gold. */
private object Burrow : CardDef("Burrow", 3), Trigger {
    override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: CardInstance): Response? {
        if (occurrence.discarded.card != card || occurrence.discarder != player) return null
        if (game.currentTurn?.phase == Phase.CLEAN_UP) return null
        return Response(card) {
            reveal(card)
            gain(Gold)
        }
    }
}

/** Like Alchemist (Alchemy) without the Potion: when you discard this from play, you may put it onto your deck. */
private object Pigeon : CardDef("Pigeon", 2), Action, Trigger {
    override suspend fun Play.effect() = plusActions(1)

    override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: CardInstance): Response? {
        if (occurrence.discarded.card != card || occurrence.discarder != player || occurrence.from !== inPlay) return null
        return Response(card) { putOnDeck(occurrence.discarded) }
    }
}
