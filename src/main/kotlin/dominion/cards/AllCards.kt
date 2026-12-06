package dominion.cards

import dominion.card.CardDef

/** Every kingdom card we have, including the ones removed in 2nd editions and the [PREVIEW] cards. */
val ALL_KINGDOM_CARDS: List<CardDef> = buildList {
	addAll(BASE_SET)
	addAll(BASE_SET_FIRST_EDITION)
	addAll(INTRIGUE)
	addAll(INTRIGUE_FIRST_EDITION)
	addAll(SEASIDE)
	addAll(SEASIDE_FIRST_EDITION)
	addAll(PROSPERITY)
	addAll(PROSPERITY_FIRST_EDITION)
	addAll(PREVIEW)
}

/**
 * The kingdom cards in print today: random kingdoms are drawn from these. Prosperity joins them
 * once it's finished, since a kingdom with its cards may need Platinum and Colony.
 */
val CURRENT_KINGDOM_CARDS: List<CardDef> = buildList {
	addAll(BASE_SET)
	addAll(INTRIGUE)
	addAll(SEASIDE)
}

/**
 * The expansions `--expansions` can name, each with the cards it puts into random kingdoms. The
 * 1st-edition cards aren't listed: they're only used when named.
 */
val EXPANSIONS: Map<String, List<CardDef>> = mapOf(
	"BaseSet" to BASE_SET,
	"Intrigue" to INTRIGUE,
	"Seaside" to SEASIDE,
	"Prosperity" to PROSPERITY,
	"Preview" to PREVIEW,
)
