package dominion.cards

import dominion.game.Action
import dominion.game.AnyCard
import dominion.game.CardType
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.WhenGainOrTrashThis
import dominion.game.WhenGainThis
import dominion.game.atLeast
import dominion.game.attack
import dominion.game.named

// Renaissance (2018, with the errata since), added in rounds: see IDEAS.md, "Renaissance". Every
// card is its current version; the set had no new edition, so there's no 1st-edition section.
// Round 1 is Villagers, and the cards that need only Coffers and Villagers.

// ---- Coffers and Villagers ----

/**
 * +4 Villagers, and trash this. Played twice by a throne-room, it gives 8 Villagers, though
 * it's trashed the first time (Acting Troupe 1).
 */
object ActingTroupe : KingdomCard("Acting Troupe", 3), Action {
	override suspend fun Play.effect() {
		plusVillagers(4)
		trashSelf()
	}
}

/**
 * $0, +1 Coffers, +1 Buy. When you gain it, you may trash a Copper from your hand: a "you may"
 * that declining the choice answers. Other when-gain abilities can resolve first (Ducat 2).
 */
object Ducat : KingdomCard("Ducat", 2), Treasure, WhenGainThis {
	override val coinValue = 0

	override suspend fun Play.effect() {
		plusCoffers(1)
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		trashFromHand(named(Copper), optional = true)
	}
}

/** +2 Cards. When you gain it, +2 Villagers: on another player's turn too, to spend on yours. */
object Lackeys : KingdomCard("Lackeys", 2), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) = plusVillagers(2)
}

/**
 * +2 Cards. Trash a card from your hand, then +1 Villager per $1 it costs: its cost once it's
 * trashed, so a cost reduction (Bridge) gives fewer (Recruiter 1). Potions and Debt give none.
 */
object Recruiter : KingdomCard("Recruiter", 5), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		val trashed = trashFromHand(AnyCard) ?: return
		plusVillagers(costOf(trashed.def).coins)
	}
}

/**
 * Gain a card costing up to $4 to your hand. If it's a Treasure, +1 Villager: only if it was
 * gained, so not under Possession, where the other player gains it (Sculptor 2).
 */
object Sculptor : KingdomCard("Sculptor", 5), Action {
	override suspend fun Play.effect() {
		val gained = gainCardCostingUpTo(4, dest = hand) ?: return
		if (game.isType(gained.card, CardType.TREASURE)) plusVillagers(1)
	}
}

/** +2 Cards, +1 Buy. When you gain or trash it, +1 Coffers and +1 Villager. */
object SilkMerchant : KingdomCard("Silk Merchant", 4), Action, WhenGainOrTrashThis {
	override suspend fun Play.effect() {
		plusCards(2)
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenGainOrTrashThis(card: Tracked) {
		plusCoffers(1)
		plusVillagers(1)
	}
}

/** $2, +1 Buy. When you gain it, +2 Coffers, which can be spent at once, in the same Buy phase. */
object Spices : KingdomCard("Spices", 5), Treasure, WhenGainThis {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) = plusCoffers(2)
}

/**
 * +2 Coffers. Each other player with 5 or more cards in hand discards a card costing $2 or more,
 * counting $ only and with cost changes, or reveals their hand to show they can't.
 */
object Villain : KingdomCard("Villain", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoffers(2)
		attack {
			if (hand.size >= 5 && discard(AnyCard costing atLeast(2), from = hand) == null) revealHand()
		}
	}
}

/** The Renaissance Kingdom cards we have so far. */
val RENAISSANCE: List<KingdomPile> = listOf(
	ActingTroupe, Ducat, Lackeys, Recruiter, Sculptor, SilkMerchant, Spices, Villain,
)
