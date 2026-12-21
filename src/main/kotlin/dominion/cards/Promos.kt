package dominion.cards

import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.CardPhrase
import dominion.game.CardType
import dominion.game.GainLimit
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.WordedChoice
import dominion.game.upTo

/*
 * Promos: cards sold on their own, outside any expansion, each as it reads now. They're in random
 * kingdoms as any set's cards are, and `--sets promos` deals only from them.
 */

/**
 * +1 Action, and one of three things for everyone, you getting more: cards (you 3, the others 1),
 * a Treasure (you a Gold, the others a Silver), or a trash from the hand for a card costing exactly
 * more ($2 more for you, $1 for the others), which each player may decline. You go first, then
 * the others in turn order, so what you do can change what they have (Rules: Governor).
 */
object Governor : KingdomCard("Governor", 5), Action {
	enum class Choice : WordedChoice { CARDS, TREASURE, REMODEL }

	override suspend fun Play.effect() {
		plusActions(1)
		when (choose(Choice.entries)) {
			Choice.CARDS -> {
				plusCards(3)
				others.forEach { it.plusCards(1) }
			}
			Choice.TREASURE -> {
				gain(Gold)
				others.forEach { it.gain(Silver) }
			}
			Choice.REMODEL -> {
				mayTrashForOneCostingMore(2)
				others.forEach { it.mayTrashForOneCostingMore(1) }
			}
		}
	}

	/** "May trash a card from your hand and gain a card costing exactly $[more] more." */
	private suspend fun PlayerScope.mayTrashForOneCostingMore(more: Int) {
		val exactlyMore = GainLimit(+more, exact = true)
		val trashed = trashFromHand(AnyCard, exactlyMore, optional = true) ?: return
		gainCardFor(trashed, exactlyMore)
	}
}

/**
 * You may set aside on it an Action from your hand costing up to $4, not a Duration or a Command,
 * which it plays at the start of each of your turns for the rest of the game, leaving it set aside:
 * the card never enters play. Prince stays in play as long as the card is set aside; with none set
 * aside, it leaves in this turn's Clean-up. Throne Room and Prince set aside two cards, each played
 * every turn. A Prince played at the start of your turn plays its card that turn too.
 */
object Prince : KingdomCard("Prince", 8, CardType.DURATION, CardType.COMMAND), Action {
	enum class Phrases : CardPhrase { EACH_TURN }

	override suspend fun Play.effect() {
		val allowed = ActionCard costing upTo(4) except CardType.DURATION except CardType.COMMAND
		val chosen = chooseCard(allowed, hand, Purpose.SET_ASIDE, optional = true, suffix = Phrases.EACH_TURN) ?: return
		val onPrince = newFaceUpZone(by = Prince)
		if (!setAside(game.track(chosen), onPrince)) return
		atStartOfEachTurnWhileAnyIn(onPrince) { playLeavingIt(onPrince.single()) }
	}
}

val PROMOS: List<KingdomPile> = listOf(Governor, Prince)
