package dominion.cards

import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Event
import dominion.game.GameRule
import dominion.game.KingdomPile
import dominion.game.Landmark
import dominion.game.Project

/** Every Kingdom pile we have, including the cards removed in 2nd editions and the [PREVIEW] cards. */
val ALL_KINGDOM_CARDS: List<KingdomPile> = buildList {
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
	addAll(ADVENTURES)
	addAll(EMPIRES)
	addAll(NOCTURNE)
	addAll(RENAISSANCE)
	addAll(PROMOS)
	addAll(PREVIEW)
}

/**
 * The cards that aren't Kingdom cards or basic cards: those that come with a Kingdom card, in
 * piles outside the Supply (Joust's Rewards, Tournament's Prizes, Dark Ages' Spoils, Madman and
 * Mercenary, Adventures' Traveller upgrades, Nocturne's Spirits and Wishes) or in it (the Ruins, with a Looter), the Zombies,
 * and what some games start with: the Shelters instead of Estates, the Heirlooms instead of Coppers.
 */
val NON_KINGDOM_CARDS: List<CardDef> = REWARDS + PRIZES + DARK_AGES_NON_SUPPLY + TRAVELLER_UPGRADES + RUINS + SHELTERS + NOCTURNE_NON_SUPPLY

/** The Kingdom piles in print today: random kingdoms are drawn from these. */
val CURRENT_KINGDOM_CARDS: List<KingdomPile> = buildList {
	addAll(BASE_SET)
	addAll(INTRIGUE)
	addAll(SEASIDE)
	addAll(PROSPERITY)
	addAll(ALCHEMY)
	addAll(CORNUCOPIA_GUILDS)
	addAll(HINTERLANDS)
	addAll(DARK_AGES)
	addAll(ADVENTURES)
	addAll(EMPIRES)
	addAll(NOCTURNE)
	addAll(RENAISSANCE)
	addAll(PROMOS)
}

/**
 * The expansions `--sets` can name, each with the cards it puts into random kingdoms. The
 * 1st-edition cards aren't listed: they're only used when named.
 */
val EXPANSIONS: Map<String, List<KingdomPile>> = mapOf(
	"BaseSet" to BASE_SET,
	"Intrigue" to INTRIGUE,
	"Seaside" to SEASIDE,
	"Prosperity" to PROSPERITY,
	"Alchemy" to ALCHEMY,
	"CornucopiaGuilds" to CORNUCOPIA_GUILDS,
	"Hinterlands" to HINTERLANDS,
	"DarkAges" to DARK_AGES,
	"Adventures" to ADVENTURES,
	"Empires" to EMPIRES,
	"Nocturne" to NOCTURNE,
	"Renaissance" to RENAISSANCE,
	"Promos" to PROMOS,
	"Preview" to PREVIEW,
)

/** Every Event we have. They aren't Kingdom piles: setup deals them along with the kingdom. */
val ALL_EVENTS: List<Event> = ADVENTURES_EVENTS + EMPIRES_EVENTS

/** The Events in print today: random games deal from these. */
val CURRENT_EVENTS: List<Event> = ADVENTURES_EVENTS + EMPIRES_EVENTS

/** The Events of each expansion in [EXPANSIONS] that has any, which `--sets` deals from too. */
val EXPANSION_EVENTS: Map<String, List<Event>> = mapOf("Adventures" to ADVENTURES_EVENTS, "Empires" to EMPIRES_EVENTS)

/** Every Landmark we have. Like Events, setup deals them along with the kingdom. */
val ALL_LANDMARKS: List<Landmark> = EMPIRES_LANDMARKS

/** The Landmarks in print today: random games deal from these. */
val CURRENT_LANDMARKS: List<Landmark> = EMPIRES_LANDMARKS

/** The Landmarks of each expansion in [EXPANSIONS] that has any. */
val EXPANSION_LANDMARKS: Map<String, List<Landmark>> = mapOf("Empires" to EMPIRES_LANDMARKS)

/** Every Project we have. Like Events, setup deals them along with the kingdom. */
val ALL_PROJECTS: List<Project> = RENAISSANCE_PROJECTS

/** The Projects in print today: random games deal from these. */
val CURRENT_PROJECTS: List<Project> = RENAISSANCE_PROJECTS

/** The Projects of each expansion in [EXPANSIONS] that has any. */
val EXPANSION_PROJECTS: Map<String, List<Project>> = mapOf("Renaissance" to RENAISSANCE_PROJECTS)

/**
 * What a card type brings to a game where any Kingdom card has it, as [KingdomPile.inGamesUsingThis]
 * does for one pile: "If any Kingdom card has the type Looter, include a Ruins pile" (Rules §
 * "Special setup"). By printed type: what changes a card's types during a game doesn't change
 * its pile's. Fate brings the Boons, and the Will-o'-Wisps for The Swamp's Gift; Doom the Hexes, and
 * the States they give. Later sets add more (Liaison: an Ally).
 */
val RULES_BY_TYPE: Map<CardType, List<GameRule>> = mapOf(
	CardType.LOOTER to listOf(Ruins),
	CardType.FATE to listOf(Boons, WillOWisp.Pile),
	CardType.DOOM to listOf(Hexes, DoomStates),
)

/**
 * What [pile] brings to a game it's in: its own rules ([KingdomPile.inGamesUsingThis]), then
 * those of each of its cards' printed types ([RULES_BY_TYPE]), each once.
 */
fun rulesOf(pile: KingdomPile): List<GameRule> =
	(pile.inGamesUsingThis + pile.kinds.flatMap { it.types }.distinct().flatMap { RULES_BY_TYPE[it].orEmpty() }).distinct()

/**
 * Every card there is: those in the Kingdom piles, the [NON_KINGDOM_CARDS], and the basic cards
 * (Potion included). For naming a card (Wishing Well), which can be any card, in the game or not.
 * `AllCardsTest` checks that every card declared is here.
 */
val EVERY_CARD: List<CardDef> =
	(ALL_KINGDOM_CARDS.flatMap { it.kinds } + NON_KINGDOM_CARDS + BASIC_CARDS + COLONY_CARDS + Potion).distinct()
