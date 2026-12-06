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
        changeBonusesThisTurn { bonus, amount -> if (bonus == Bonus.ACTIONS) 0 else amount }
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
        val trash = chooseCard(
            "Trash the ${gained.card.def} you gained? (Enter puts it onto your deck instead)",
            listOf(gained.card), Purpose.TRASH, optional = true,
        ) != null
        if (trash) game.trash(gained) else putOnDeck(gained)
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
            val def = it.def
            def is Action && !def.isType(CardType.COMMAND) && !def.isType(CardType.DURATION) && costOf(def) < limit
        } ?: return
        playLeavingIt(choice)
    }
}

/**
 * Seaside. The simplest Duration: a cantrip now and +1 Card at the start of the next turn. It
 * stays in play until then (and a Throne Room that played it stays too).
 */
object Caravan : CardDef("Caravan", 4, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        atStartOfNextTurn { plusCards(1) }
    }
}

/**
 * Seaside. A Duration that sets a card aside face down and puts it into your hand next turn.
 * With nothing to set aside it sets nothing up, so it's discarded this turn. If its ability is
 * stopped (Band of Misfits playing Throne Room on Haven), the card stays set aside for the rest
 * of the game, and still counts as yours.
 */
object Haven : CardDef("Haven", 2, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val card = chooseCard("Set aside a card from your hand face down; it comes back next turn", hand, Purpose.SET_ASIDE, optional = false)
            ?: return
        val setAside = setAsideFaceDown(card, "set aside with Haven")
        atStartOfNextTurn { game.move(setAside, hand) }
    }
}

/** Cards from later expansions, one at a time. */
/**
 * Seaside's extra turn. It sets up two abilities. Clean-up this turn draws 3 cards instead of 5,
 * which always happens. Then an extra turn after this one, which doesn't happen if it would be a
 * third turn in a row (two Outposts, or one played on an extra turn; that limit is the card's
 * own, not a game rule), if the game has ended, or if Outpost has left play (2025 rule). Outpost stays in play until the extra turn's Clean-up;
 * one that gave no extra turn stays until the next Clean-up, usually the next player's.
 */
object Outpost : CardDef("Outpost", 5, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        drawInCleanUp(3)
        takeExtraTurn(player) { turnsInARow(player) < 2 } // but not a third turn in a row
    }
}

val PREVIEW: List<CardDef> = listOf(DistantLands, SnowyVillage, Watchtower, BorderVillage, RoyalSeal, BandOfMisfits, Caravan, Haven, Outpost)
