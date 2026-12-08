package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Trigger
import dominion.card.Victory
import dominion.card.WhenGainThis
import dominion.game.ActionCard
import dominion.game.AnyCard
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
import dominion.game.lessThan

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
		thisTurn { changeBonuses(about = "+Actions give nothing") { bonus, amount -> if (bonus == Bonus.ACTIONS) 0 else amount } }
	}
}

/**
 * Hinterlands. Its "when you gain this" ability is on the card being gained, and isn't optional.
 * It still happens if Watchtower trashed the Border Village first (it was gained all the same),
 * and with a Watchtower in hand the player picks which resolves first.
 */
object BorderVillage : CardDef("Border Village", 6), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		val limit = costOf(BorderVillage)
		gainCard(AnyCard costing lessThan(limit))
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
	override val victoryPointValue = 2

	/** "When you discard this": only this very card, only for whoever discarded it, and not in Clean-up. */
	override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: CardInstance): Response? =
		// Not in anyone's Clean-up, not just yours.
		if (occurrence.discarded.card == card && occurrence.discarder == player && game.currentTurn?.phase != Phase.CLEAN_UP) {
			Response(card) {
				reveal(card)
				gain(Gold)
			}
		} else {
			null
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
		val allowed = (ActionCard costing lessThan(limit)).where("that isn't a Command or Duration") { !it.isCommand && !it.isDuration }
		val choice = chooseCard(
			allowed, game.supply.topCards, Purpose.PLAY, optional = false,
			source = "from the Supply", suffix = "(it stays there)") ?: return
		playLeavingIt(choice)
	}
}

val PREVIEW: List<CardDef> = listOf(DistantLands, SnowyVillage, BorderVillage, BandOfMisfits, Tunnel)
