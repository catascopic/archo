package dominion.cards

import dominion.game.Action
import dominion.game.Bonus
import dominion.game.CardPhrase
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Play

/*
 * Preview: single cards from expansions we haven't implemented yet, each chosen because it
 * needs something the engine doesn't have (a new zone, a new kind of scoring). Building one
 * card proves the mechanism works before we commit to a whole set.
 *
 * They're never picked for random kingdoms, but can be named with --cards. When their set is
 * implemented properly, a card moves from here into that set's file.
 */

/**
 * Menagerie. Its +4 Actions count, and so do Actions already in the pool, but every +Actions
 * after it this turn is ignored: from Villages, Pawn, a second Snowy Village, or this one played
 * again by Throne Room.
 */
object SnowyVillage : KingdomCard("Snowy Village", 3), Action {
	enum class Phrases : CardPhrase { NO_ACTIONS }

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(4)
		plusBuys(1)
		thisTurn { changeBonuses(about = Phrases.NO_ACTIONS) { bonus, amount -> if (bonus == Bonus.ACTIONS) 0 else amount } }
	}
}

val PREVIEW: List<KingdomPile> = listOf(SnowyVillage)
