package dominion.cards

import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Scored
import dominion.card.Treasure
import dominion.card.Victory
import dominion.game.Play

// The Basic cards, present in every game.

object Copper : CardDef("Copper", 0), Treasure {
	override val coinValue = 1
}

object Silver : CardDef("Silver", 3), Treasure {
	override val coinValue = 2
}

object Gold : CardDef("Gold", 6), Treasure {
	override val coinValue = 3
}

object Estate : CardDef("Estate", 2), Victory {
	override val victoryPointValue = 1
}

object Duchy : CardDef("Duchy", 5), Victory {
	override val victoryPointValue = 3
}

object Province : CardDef("Province", 8), Victory {
	override val victoryPointValue = 6
}

object Curse : CardDef("Curse", 0, CardType.CURSE), Scored {
	override val victoryPointValue = -1
}

val BASIC_CARDS: List<CardDef> = listOf(Copper, Silver, Gold, Estate, Duchy, Province, Curse)

// Prosperity's basic cards, in the Supply only in games "with Colonies" (see [Game.usesColonies]).

object Platinum : CardDef("Platinum", 9), Treasure {
	override val coinValue = 5
}

object Colony : CardDef("Colony", 11), Victory {
	override val victoryPointValue = 10
}

/** The basic cards a game with Colonies adds. */
val COLONY_CARDS: List<CardDef> = listOf(Platinum, Colony)

// Alchemy's basic card, in the Supply only in games with a card that has a Potion in its cost.

/** Makes a Potion to spend on a card with a Potion in its cost, instead of $. */
object Potion : CardDef("Potion", 4), Treasure {
	override val coinValue = 0

	override suspend fun Play.effect() {
		producePotion()
	}
}
