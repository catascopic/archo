package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.GainReaction
import dominion.card.Treasure
import dominion.card.Trigger
import dominion.card.Victory
import dominion.game.Bonus
import dominion.game.CardInstance
import dominion.game.Occurrence
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.ScoringScope
import dominion.game.Tracked

/*
 * Preview: single cards from expansions we haven't implemented yet, each chosen because it
 * needs something the engine doesn't have (a new zone, a new kind of scoring). Building one
 * card proves the mechanism works before we commit to a whole set.
 *
 * They're never picked for random kingdoms, but can be named with --cards. When their set is
 * implemented properly, a card moves from here into that set's file.
 */

/** Adventures. A Reserve that never gets called: it only scores if it's been played to the mat. */
object DistantLands : CardDef("Distant Lands", 5, CardType.RESERVE), Action, Victory {
    override suspend fun Play.effect() {
        moveThis(tavernMat) // does nothing if it has already left play (Stop-Moving rule)
    }

    override fun ScoringScope.victoryPoints(card: CardInstance) = if (zoneOf(card) == tavernMat) 4 else 0
}

/**
 * Menagerie. Its +4 Actions count, and so do Actions already in the pool, but every +Actions
 * after it this turn is ignored: from Villages, Pawn, a second Snowy Village, or this one played
 * again by Throne Room.
 */
object SnowyVillage : CardDef("Snowy Village", 3), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(4)
        plusBuys(1)
        thisTurn { changeBonuses { bonus, amount -> if (bonus == Bonus.ACTIONS) 0 else amount } }
    }
}

/**
 * Prosperity. The first "when you gain" Reaction: it can be revealed whenever its owner gains a
 * card, on anyone's turn (a Curse from Witch), to trash the card or put it onto their deck.
 * Moving the card makes everything else lose track of it, so Replace can't then move it.
 */
object Watchtower : CardDef("Watchtower", 3), Action, GainReaction {
    override suspend fun Play.effect() {
        // "Draw until", not +Cards: nothing that changes bonuses affects it.
        while (hand.size < 6 && draw(1).isNotEmpty()) Unit
    }

    override suspend fun PlayerScope.reactToGain(gained: Tracked) {
        val trashIt = chooseCard(
            "Trash the ${gained.card.def} you gained? (Enter puts it onto your deck instead)",
            listOf(gained.card), Purpose.TRASH, optional = true,
        ) != null
        if (trashIt) trash(gained) else putOnDeck(gained)
    }
}

/**
 * Hinterlands. Its "when you gain this" ability is on the card being gained, and isn't optional.
 * It still happens if Watchtower trashed the Border Village first (it was gained all the same),
 * and with a Watchtower in hand the player picks which resolves first.
 */
object BorderVillage : CardDef("Border Village", 6), Action, Trigger {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(2)
    }

    /** "When you gain this": only when this very card is the one gained, wherever it is now. */
    override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: CardInstance): Response? {
        if (occurrence.gained.card != card || player != occurrence.gainer) return null
        return Response(card, mandatory = true) {
            val limit = costOf(BorderVillage)
            gainCard("Gain a card costing less than \$$limit") { costOf(it) < limit }
        }
    }
}

/**
 * Prosperity. A Treasure whose ability works while it's in play: when you gain a card, you may
 * put it onto your deck. It competes with Watchtower for the same gained card; whichever moves
 * it first makes the other lose track.
 */
object RoyalSeal : CardDef("Royal Seal", 5), Treasure, Trigger {
    override val coinValue = 2

    /** "While this is in play, when you gain a card": only from the play area, and only while the card can still be moved. */
    override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: CardInstance): Response? {
        if (player != occurrence.gainer || card !in inPlay || !game.isTrackable(occurrence.gained)) return null
        return Response(card) { putOnDeck(occurrence.gained) }
    }
}

/**
 * Hinterlands. The first card with a when-discard ability. A Victory card worth 2 VP that you
 * may reveal for a Gold when you discard it, but not in a Clean-up phase. Since only another card
 * can make you discard it, that's on anyone's turn (Militia), and from wherever it's discarded:
 * your hand, your deck (Sea Hag), or cards an Attack revealed (Bandit). Discarded along with other
 * cards, it goes at the same time as them, so a Watchtower discarded with it has left your hand
 * before the Gold comes. Revealing it for any other reason (Bureaucrat) gains nothing, and nor
 * does putting it into your discard pile without discarding it (gaining it there).
 *
 * It's a Reaction, but not one to an Attack or a gain, so [CardDef.types] can't work that out
 * from the interfaces: it's given as an extra type, as for Pirate.
 */
object Tunnel : CardDef("Tunnel", 3, CardType.REACTION), Victory, Trigger {
    override val printedVictoryPoints = 2

    /** "When you discard this": only this very card, only for whoever discarded it, and not in Clean-up. */
    override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: CardInstance): Response? {
        if (occurrence.discarded.card != card || occurrence.discarder != player) return null
        if (game.currentTurn?.phase == Phase.CLEAN_UP) return null // anyone's Clean-up, not just yours
        return Response(card) {
            reveal(card)
            gain(Gold)
        }
    }
}

/**
 * Dark Ages, current version. Plays a cheaper Action card from the Supply without taking it, so
 * the card stays on its pile: anything it does to "this" fails (Feast can't trash itself, Mining
 * Village can't be trashed for $). It's a Command and can't play Commands, so it can't play
 * itself or loop. Since 2025 it can't play Durations either.
 */
object BandOfMisfits : CardDef("Band of Misfits", 5, CardType.COMMAND), Action {
    override suspend fun Play.effect() {
        val limit = costOf(BandOfMisfits)
        val choice = chooseCard(
            "Play an Action card from the Supply costing less than \$$limit (it stays there)",
            game.supply.topCards,
            Purpose.PLAY, optional = false,
        ) {
            it.isAction && !it.isCommand && !it.isDuration && costOf(it.def) < limit
        } ?: return
        playLeavingIt(choice)
    }
}

val PREVIEW: List<CardDef> = listOf(DistantLands, SnowyVillage, Watchtower, BorderVillage, RoyalSeal, BandOfMisfits, Tunnel)
