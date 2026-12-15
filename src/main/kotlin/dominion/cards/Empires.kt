package dominion.cards

import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.CardType
import dominion.game.Event
import dominion.game.EventScope
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.WhenDiscardThisFromPlay
import dominion.game.upTo

// Empires (2016, with the errata since), added in rounds: see IDEAS.md, "Empires". Round 1 is
// Debt: the cards and Events with Debt in their costs, and Capital, which gives Debt.

/** +2 Actions. Reveals your hand, then +1 Card per Action card in it. */
object CityQuarter : KingdomCard("City Quarter", 0, debt = 8), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		revealHand()
		plusCards(hand.count { it.isAction })
	}
}

/**
 * Gains a card costing up to $4. Then you may trash it, the Engineer, to gain another. Played
 * twice (Throne Room), only the first play can trash it.
 */
object Engineer : KingdomCard("Engineer", 0, debt = 4), Action {
	override suspend fun Play.effect() {
		gainCardCostingUpTo(4)
		if (canMoveSelf && mayDo(Purpose.TRASH, card) && trashSelf()) gainCardCostingUpTo(4)
	}
}

/**
 * Plays an Action card from the Supply costing up to $5 (no Debt or Potion in its cost), neither a
 * Command nor a Duration, leaving it there: Band of Misfits with a fixed limit, and the same errata.
 */
object Overlord : KingdomCard("Overlord", 0, CardType.COMMAND, debt = 8), Action {
	override suspend fun Play.effect() {
		val allowed = ActionCard costing upTo(5) except CardType.COMMAND except CardType.DURATION
		val choice = chooseCard(allowed, game.supply.topCards, Purpose.PLAY, optional = false) ?: return
		playLeavingIt(choice)
	}
}

/** +5 Cards. Reveals your hand and discards the Coppers in it. */
object RoyalBlacksmith : KingdomCard("Royal Blacksmith", 0, debt = 8), Action {
	override suspend fun Play.effect() {
		plusCards(5)
		revealHand()
		discardAll(hand.filter { it.def == Copper })
	}
}

/**
 * $6 and +1 Buy. When you discard it from play, you take 6 Debt, once per discard however often
 * it was played; and none if it leaves play some other way first (Mint).
 */
object Capital : KingdomCard("Capital", 5), Treasure, WhenDiscardThisFromPlay {
	override val coinValue = 6

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenDiscardThisFromPlay(card: Tracked) {
		plusDebt(6)
	}
}

/** The Empires Kingdom piles implemented so far: round 1 of the plan in IDEAS.md. */
val EMPIRES: List<KingdomPile> = listOf(Capital, CityQuarter, Engineer, Overlord, RoyalBlacksmith)

// ---- Events ----

/**
 * You look through your discard pile and leave up to 5 cards there; the rest are shuffled into
 * your deck, which is shuffled even if none are. Then you gain a Duchy.
 */
object Annex : Event("Annex", 0, debt = 8) {
	override suspend fun EventScope.effect() {
		val left = chooseCards(AnyCard, discardPile, Purpose.LEAVE_IN_DISCARD, max = 5, source = null, suffix = "(the rest are shuffled into your deck)")
		shuffleIntoDeck(discardPile.filter { it !in left })
		gain(Duchy)
	}
}

/** Gains an Estate; if you did, +1 VP per card you've gained this turn, the Estate included. */
object Triumph : Event("Triumph", 0, debt = 5) {
	override suspend fun EventScope.effect() {
		gain(Estate) ?: return
		plusVp(gainedThisTurn().size)
	}
}

/** +1 VP, and gain a Gold. */
object Wedding : Event("Wedding", 4, debt = 3) {
	override suspend fun EventScope.effect() {
		plusVp(1)
		gain(Gold)
	}
}

/** The Empires Events implemented so far. */
val EMPIRES_EVENTS: List<Event> = listOf(Annex, Triumph, Wedding)
