package dominion.cards

import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.GameRule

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
	addAll(ALCHEMY)
	addAll(CORNUCOPIA_GUILDS)
	addAll(CORNUCOPIA_GUILDS_FIRST_EDITION)
	addAll(HINTERLANDS)
	addAll(HINTERLANDS_FIRST_EDITION)
	addAll(DARK_AGES)
	addAll(PREVIEW)
}

/**
 * The cards that aren't Kingdom cards or basic cards: those that come with a Kingdom card, in
 * piles outside the Supply (Joust's Rewards, Tournament's Prizes, Dark Ages' Spoils, Madman and
 * Mercenary) or in it (the Ruins, with a Looter), and the Shelters, which some games start with
 * instead of Estates.
 */
val NON_KINGDOM_CARDS: List<CardDef> = REWARDS + PRIZES + DARK_AGES_NON_SUPPLY + RUINS + SHELTERS

/** The kingdom cards in print today: random kingdoms are drawn from these. */
val CURRENT_KINGDOM_CARDS: List<CardDef> = buildList {
	addAll(BASE_SET)
	addAll(INTRIGUE)
	addAll(SEASIDE)
	addAll(PROSPERITY)
	addAll(ALCHEMY)
	addAll(CORNUCOPIA_GUILDS)
	addAll(HINTERLANDS)
	addAll(DARK_AGES)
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
	"Alchemy" to ALCHEMY,
	"CornucopiaGuilds" to CORNUCOPIA_GUILDS,
	"Hinterlands" to HINTERLANDS,
	"DarkAges" to DARK_AGES,
	"Preview" to PREVIEW,
)

/**
 * What a card type brings to a game where any Kingdom card has it, as [CardDef.inGamesUsingThis]
 * does for one card: "If any Kingdom card has the type Looter, include a Ruins pile" (Rules §
 * "Special setup"). By printed type: what changes a card's types during a game doesn't change
 * its pile's. Later sets add more (Fate: the Boons; Doom: the Hexes; Liaison: an Ally).
 */
val RULES_BY_TYPE: Map<CardType, List<GameRule>> = mapOf(
	CardType.LOOTER to listOf(Ruins),
)
