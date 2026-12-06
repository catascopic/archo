package dominion.cards

import dominion.card.CardDef

/** Every kingdom card we have, including the ones removed in 2nd editions and the [PREVIEW] cards. */
val ALL_KINGDOM_CARDS: List<CardDef> = BASE_SET + BASE_SET_FIRST_EDITION + INTRIGUE + INTRIGUE_FIRST_EDITION + SEASIDE + SEASIDE_FIRST_EDITION +
    PROSPERITY + PROSPERITY_FIRST_EDITION + PREVIEW

/**
 * The kingdom cards in print today: random kingdoms are drawn from these. Prosperity joins them
 * once it's finished, since a kingdom with its cards may need Platinum and Colony.
 */
val CURRENT_KINGDOM_CARDS: List<CardDef> = BASE_SET + INTRIGUE + SEASIDE
