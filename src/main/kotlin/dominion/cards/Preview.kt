package dominion.cards

import dominion.game.Action
import dominion.game.Bonus
import dominion.game.Card
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.CardType
import dominion.game.Play
import dominion.game.ScoringScope
import dominion.game.Victory

/*
 * Preview: single cards from expansions we haven't implemented yet, each chosen because it
 * needs something the engine doesn't have (a new zone, a new kind of scoring). Building one
 * card proves the mechanism works before we commit to a whole set.
 *
 * They're never picked for random kingdoms, but can be named with --cards. When their set is
 * implemented properly, a card moves from here into that set's file.
 */

/** Adventures. A Reserve that never gets called: it only scores if it's been played to the mat. */
object DistantLands : KingdomCard("Distant Lands", 5, CardType.RESERVE), Action, Victory {
	override suspend fun Play.effect() {
		moveSelf(tavernMat) // does nothing if it has already left play (Stop-Moving rule)
	}

	override fun ScoringScope.victoryPoints(card: Card) = if (zoneOf(card) == tavernMat) 4 else 0
}

/**
 * Menagerie. Its +4 Actions count, and so do Actions already in the pool, but every +Actions
 * after it this turn is ignored: from Villages, Pawn, a second Snowy Village, or this one played
 * again by Throne Room.
 */
object SnowyVillage : KingdomCard("Snowy Village", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(4)
		plusBuys(1)
		thisTurn { changeBonuses(about = "+Actions give nothing") { bonus, amount -> if (bonus == Bonus.ACTIONS) 0 else amount } }
	}
}

val PREVIEW: List<KingdomPile> = listOf(DistantLands, SnowyVillage)
