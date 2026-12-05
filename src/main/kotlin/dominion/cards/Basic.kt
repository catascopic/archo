package dominion.cards

import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Scored
import dominion.card.Treasure
import dominion.card.Victory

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
    override val printedVictoryPoints = 1
}

object Duchy : CardDef("Duchy", 5), Victory {
    override val printedVictoryPoints = 3
}

object Province : CardDef("Province", 8), Victory {
    override val printedVictoryPoints = 6
}

object Curse : CardDef("Curse", 0, CardType.CURSE), Scored {
    override val printedVictoryPoints = -1
}

val BASIC_CARDS: List<CardDef> = listOf(Copper, Silver, Gold, Estate, Duchy, Province, Curse)
