package dominion.cards

import dominion.game.Action
import dominion.game.AnyCard
import dominion.game.ActionCard
import dominion.game.Card
import dominion.game.CardPhrase
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.CardType
import dominion.game.Play
import dominion.game.ScoringScope
import dominion.game.Treasure
import dominion.game.Victory
import dominion.game.about
import dominion.game.attack
import dominion.game.upTo

// Alchemy (2009, with the 2022 versions of Herbalist and Alchemist, and the 2023 Possession): the
// Potion set. A card with a Potion in its cost says so with `potion = true`; Potion itself is a
// basic card (Basic.kt), added to the Supply when any kingdom card has one. Costs compare both
// parts ("Card costs"), so a limit without a Potion never allows a Potion card.

/** Trash a card from your hand; for each type it has, gain a card: Action, a Duchy; Treasure, a Transmute; Victory, a Gold. */
object Transmute : KingdomCard("Transmute", 0, potion = true), Action {
	override suspend fun Play.effect() {
		val trashed = trashFromHand(AnyCard) ?: return
		if (trashed.isAction) gain(Duchy)
		if (trashed.isTreasure) gain(Transmute)
		if (trashed.isVictory) gain(Gold)
	}
}

/** 1 VP for every 3 Action cards you have, rounded down. */
object Vineyard : KingdomCard("Vineyard", 0, potion = true), Victory {
	override fun ScoringScope.worth(card: Card) = cards.count { it.isAction } / 3
}

/** +1 Card, +1 Action. Of your top 4 cards, the Coppers and Potions go into your hand, and the rest back on top in any order. */
object Apothecary : KingdomCard("Apothecary", 2, potion = true), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val revealed = revealFromDeck(4)
		putAllIntoHand(revealed.filter { it.def == Copper || it.def == Potion })
		putBackInAnyOrder(revealed)
	}
}

/**
 * +1 Buy, +$1. Once this turn, when you discard a Treasure from play, you may put it onto your
 * deck instead of leaving it in your discard pile. Each play gives one, so two Herbalists (or one
 * played twice) may save two. A Treasure that stays in play (a Duration) isn't discarded, so it
 * can't be chosen.
 */
object Herbalist : KingdomCard("Herbalist", 2), Action {
	enum class Phrases : CardPhrase { ONTO_DECK }

	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(1)
		thisTurn {
			whenDiscards(player, about = Phrases.ONTO_DECK, condition = {
				treasure, from -> from == inPlay && treasure.card.isTreasure
			}, movesDiscardedCard = true) { treasure ->
				if (mayPutOnDeck(treasure)) endThisAbility()
			}
		}
	}
}

/**
 * +1 Action. Each player, you first, reveals their top card, and you choose whether they discard
 * it or put it back. Then you reveal cards until one that isn't an Action card, and put all of
 * them into your hand: any Actions, and that one card. Moat protects from the first part only.
 */
object ScryingPool : KingdomCard("Scrying Pool", 2, CardType.ATTACK, potion = true), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		discardOrPutBackTopCard()
		attack { discardOrPutBackTopCard(chooser = attacker) }
		val dig = digFor { !it.isAction }
		putAllIntoHand(dig) // all of them, in the order they were revealed
	}
}

/** +2 Actions. You may gain an Action card costing up to $5: not one with a Potion in its cost. */
object University : KingdomCard("University", 2, potion = true), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		gainCard(ActionCard costing upTo(5), optional = true)
	}
}

/**
 * +2 Cards, +1 Action. At the start of Clean-up this turn, if you have a Potion in play (used or
 * not), you may put this onto your deck. Played twice, it can only go there once.
 */
object Alchemist : KingdomCard("Alchemist", 3, potion = true), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(1)
		atStartOfCleanUp {
			if (Potion in inPlay) mayPutOnDeck(thisCard)
		}
	}
}

/** +1 Card, +1 Action. Each other player gains a Curse. */
object Familiar : KingdomCard("Familiar", 3, CardType.ATTACK, potion = true), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		attack { gain(Curse) }
	}
}

/** +$1 for every 5 cards in your deck and discard pile together, counted when you play it. */
object PhilosophersStone : KingdomCard("Philosopher's Stone", 3, potion = true), Treasure {
	override val coinValue = 0 // what it makes is worked out as it's played

	override suspend fun Play.effect() {
		plusCoins((deck.size + discardPile.size) / 5)
	}
}

/**
 * Reveals cards until 2 Action cards other than Golem turn up, discards the rest, and plays the
 * two in the order you choose. Playing them isn't optional, and uses no Actions.
 */
object Golem : KingdomCard("Golem", 4, potion = true), Action {
	override suspend fun Play.effect() {
		val dig = digFor(2) { it.isAction && it.def != Golem }
		discardAll(dig.others)
		playInAnyOrder(dig.found)
	}
}

/**
 * +1 Action. Trash a card from your hand, then +1 Card per $1 it costs, and +2 Cards more if it
 * has a Potion in its cost. Its cost is checked once it's in the trash, so cost changes count.
 */
object Apprentice : KingdomCard("Apprentice", 5), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val trashed = trashFromHand(AnyCard) ?: return
		val cost = costOf(trashed.def)
		plusCards(cost.coins + 2 * cost.potions)
	}
}

/**
 * The player to your left takes an extra turn after this one, unless the turn before it was
 * theirs too (so two Possessions make one extra turn). It's still their turn: "you" on their
 * cards is them, and their Attacks hit you as usual. But during it:
 *  - you make all their decisions, and any card they would gain, you gain instead, to your
 *    discard pile. They gain nothing at all, so none of their when-gain abilities happen, and
 *    Ironworks gets no bonus. (The gaining part is in [dominion.game.PlayerScope.gain].)
 *  - their cards that are trashed are set aside (they were still trashed), by a when-trash
 *    ability of theirs, ordered with their others: you may let Fortress go back to their hand
 *    first. They go to their discard pile at the end of the turn, after their new hand.
 * VP tokens they take stay theirs: only Debt would go to you.
 */
object Possession : KingdomCard("Possession", 6, potion = true), Action {
	enum class Phrases : CardPhrase { SET_ASIDE, RETURNED }

	override suspend fun Play.effect() {
		val possessed = playerToLeft.player
		val setAsideCards = playerToLeft.newSetAsideZone("trashed, set aside by Possession")
		val extraTurn = takeExtraTurn(possessed) { taker -> turnsInARow(taker) == 0 }
		during(extraTurn) {
			controlPlayer(possessed)
			whenTrashed(
				about = Phrases.SET_ASIDE.about(player = possessed),
				condition = { _, from -> from.owner == possessed.id }, doneBy = possessed, movesTrashedCard = true,
			) { trashed ->
				setAside(trashed, setAsideCards)
			}
			atEndOfTurn(doneBy = possessed, about = Phrases.RETURNED.about(player = possessed)) {
				for (card in setAsideCards.toList()) putIntoDiscardPile(card)
			}
		}
	}
}

val ALCHEMY: List<KingdomPile> = listOf(
	Transmute, Vineyard, Apothecary, Herbalist, ScryingPool, University,
	Alchemist, Familiar, PhilosophersStone, Golem, Apprentice, Possession,
)
