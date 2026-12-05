package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Victory
import dominion.game.CardInstance
import dominion.game.Play
import dominion.game.ScoringScope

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

/** Cards from later expansions, one at a time. */
val PREVIEW: List<CardDef> = listOf(DistantLands)
