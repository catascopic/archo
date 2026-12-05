package dominion.cards

import dominion.card.CardDef

/** Every kingdom card we have, including the ones removed in 2nd editions. */
val ALL_KINGDOM_CARDS: List<CardDef> = BASE_SET + Feast + INTRIGUE + INTRIGUE_FIRST_EDITION

/** The kingdom cards in print today: random kingdoms are drawn from these. */
val CURRENT_KINGDOM_CARDS: List<CardDef> = BASE_SET + INTRIGUE
