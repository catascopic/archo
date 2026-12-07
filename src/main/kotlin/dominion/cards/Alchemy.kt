package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Treasure
import dominion.card.Victory
import dominion.game.ActionCard
import dominion.game.CardInstance
import dominion.game.MoveReason
import dominion.game.Occurrence
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.PlayerState
import dominion.game.Purpose
import dominion.game.ScoringScope
import dominion.game.TurnControl
import dominion.game.Zone
import dominion.game.named
import dominion.game.upTo

// Alchemy (2009, with the 2022 versions of Herbalist and Alchemist, and the 2023 Possession): the
// Potion set. A card with a Potion in its cost says so with `potion = true`; Potion itself is a
// basic card (Basic.kt), added to the Supply when any kingdom card has one. Costs compare both
// parts ("Card costs"), so a limit without a Potion never allows a Potion card.

/** Trash a card from your hand; for each type it has, gain a card: Action, a Duchy; Treasure, a Transmute; Victory, a Gold. */
object Transmute : CardDef("Transmute", 0, potion = true), Action {
	override suspend fun Play.effect() {
		val trashed = trashFromHand() ?: return
		if (trashed.isAction) gain(Duchy)
		if (trashed.isTreasure) gain(Transmute)
		if (trashed.isVictory) gain(Gold)
	}
}

/** 1 VP for every 3 Action cards you have, rounded down. */
object Vineyard : CardDef("Vineyard", 0, potion = true), Victory {
	override fun ScoringScope.victoryPoints(card: CardInstance) = cards.count { it.isAction } / 3
}

/** +1 Card, +1 Action. Of your top 4 cards, the Coppers and Potions go into your hand, and the rest back on top in any order. */
object Apothecary : CardDef("Apothecary", 2, potion = true), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val revealed = revealFromDeck(4)
		for (card in revealed.filter { it.def == Copper || it.def == Potion }) putIntoHand(card)
		putBackInAnyOrder(revealed)
	}
}

/**
 * +1 Buy, +$1. Once this turn, when you discard a Treasure from play, you may put it onto your
 * deck instead of leaving it in your discard pile. Each play gives one, so two Herbalists (or one
 * played twice) may save two. A Treasure that stays in play (a Duration) isn't discarded, so it
 * can't be chosen.
 */
object Herbalist : CardDef("Herbalist", 2), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(1)
		thisTurn {
			whenDiscards(player, onlyIf = { treasure, from -> from == inPlay && treasure.card.isTreasure }, movesDiscardedCard = true) { treasure ->
				// "You may put a Silver you discarded onto your deck"
				if (chooseCard(named(treasure.card.def), listOf(treasure.card), Purpose.TOP_DECK, optional = true, source = "you discarded") != null) {
					endThisAbility()
					putOnDeck(treasure)
				}
			}
		}
	}
}

/**
 * +1 Action. Each player, you first, reveals their top card, and you choose whether they discard
 * it or put it back. Then you reveal cards until one that isn't an Action card, and put all of
 * them into your hand: any Actions, and that one card. Moat protects from the first part only.
 */
object ScryingPool : CardDef("Scrying Pool", 2, CardType.ATTACK, potion = true), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		discardOrPutBackTopCard()
		attack { discardOrPutBackTopCard(chooser = attacker) }
		val dig = digFor { !it.isAction }
		for (card in dig.others.toList() + dig.found) putIntoHand(card) // in the order they were revealed
	}
}

/** +2 Actions. You may gain an Action card costing up to $5: not one with a Potion in its cost. */
object University : CardDef("University", 2, potion = true), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		gainCard(ActionCard costing upTo(5), optional = true)
	}
}

/**
 * +2 Cards, +1 Action. At the start of Clean-up this turn, if you have a Potion in play (used or
 * not), you may put this onto your deck. Played twice, it can only go there once.
 */
object Alchemist : CardDef("Alchemist", 3, potion = true), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(1)
		atStartOfCleanUp {
			if (canMoveThis && Potion in inPlay && yesNo("Put Alchemist onto your deck?", card)) moveThis(deck)
		}
	}
}

/** +1 Card, +1 Action. Each other player gains a Curse. */
object Familiar : CardDef("Familiar", 3, CardType.ATTACK, potion = true), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		attack { gain(Curse) }
	}
}

/** +$1 for every 5 cards in your deck and discard pile together, counted when you play it. */
object PhilosophersStone : CardDef("Philosopher's Stone", 3, potion = true), Treasure {
	override val coinValue = 0 // what it makes is worked out as it's played

	override suspend fun Play.effect() {
		plusCoins((deck.size + discardPile.size) / 5)
	}
}

/**
 * Reveals cards until 2 Action cards other than Golem turn up, discards the rest, and plays the
 * two in the order you choose. Playing them isn't optional, and uses no Actions.
 */
object Golem : CardDef("Golem", 4, potion = true), Action {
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
object Apprentice : CardDef("Apprentice", 5), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val trashed = trashFromHand() ?: return
		plusCards(costOf(trashed.def) + 2 * potionsIn(trashed.def))
	}
}

/**
 * The player to your left takes an extra turn after this one, unless the turn before it was
 * theirs too (so two Possessions make one extra turn). You play it for them: see [Possessed].
 */
object Possession : CardDef("Possession", 6, potion = true), Action {
	override suspend fun Play.effect() {
		val possessed = playerToLeft.player
		takeExtraTurn(possessed, control = Possessed(controller = player, possessed)) { taker -> turnsInARow(taker) == 0 }
	}

	/**
	 * The possessed turn. It's still theirs: "you" on their cards is them, and their Attacks hit
	 * you as usual. But you make all their decisions, and:
	 *  - any card they would gain, you gain instead, to your discard pile. They gain nothing at
	 *    all, so none of their when-gain abilities happen, and Ironworks gets no bonus;
	 *  - their cards that are trashed are set aside once when-trash abilities have had their turn
	 *    (they were still trashed), and go to their discard pile at the end of the turn, after
	 *    they draw their new hand.
	 * VP tokens they take stay theirs: only Debt would go to you.
	 */
	private class Possessed(override val controller: PlayerState, possessed: PlayerState) : TurnControl {
		private val setAside = Zone("trashed, set aside by Possession", possessed.id)

		override suspend fun PlayerScope.insteadOfGaining(gain: suspend PlayerScope.() -> Unit) =
			PlayerScope(game, controller).gain()

		override fun PlayerScope.afterTrashing(trashed: List<Occurrence.CardTrashed>) {
			for (each in trashed) {
				// Theirs, and still in the trash: one a when-trash ability moved stays where it went.
				if (each.from.owner == player.id) game.move(each.trashed, setAside, reason = MoveReason.SET_ASIDE)
			}
		}

		override fun PlayerScope.atEndOfTurn() {
			for (card in setAside.toList()) game.move(card, discardPile)
		}
	}
}

val ALCHEMY: List<CardDef> = listOf(
	Transmute, Vineyard, Apothecary, Herbalist, ScryingPool, University,
	Alchemist, Familiar, PhilosophersStone, Golem, Apprentice, Possession,
)
