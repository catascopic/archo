package dominion.remote

import dominion.cards.ADVENTURES
import dominion.cards.ADVENTURES_EVENTS
import dominion.cards.ALCHEMY
import dominion.cards.BASE_SET
import dominion.cards.BASE_SET_FIRST_EDITION
import dominion.cards.BASIC_CARDS
import dominion.cards.COLONY_CARDS
import dominion.cards.CORNUCOPIA_GUILDS
import dominion.cards.CORNUCOPIA_GUILDS_FIRST_EDITION
import dominion.cards.DARK_AGES
import dominion.cards.DARK_AGES_NON_SUPPLY
import dominion.cards.EMPIRES
import dominion.cards.EMPIRES_EVENTS
import dominion.cards.EMPIRES_LANDMARKS
import dominion.cards.HINTERLANDS
import dominion.cards.HINTERLANDS_FIRST_EDITION
import dominion.cards.INTRIGUE
import dominion.cards.INTRIGUE_FIRST_EDITION
import dominion.cards.PREVIEW
import dominion.cards.PRIZES
import dominion.cards.PROSPERITY
import dominion.cards.PROSPERITY_FIRST_EDITION
import dominion.cards.Potion
import dominion.cards.REWARDS
import dominion.cards.RUINS
import dominion.cards.SEASIDE
import dominion.cards.SEASIDE_FIRST_EDITION
import dominion.cards.SHELTERS
import dominion.cards.TRAVELLER_UPGRADES
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Cost
import dominion.game.Event
import dominion.game.KingdomPile
import dominion.game.Landmark
import dominion.game.Scored
import dominion.game.Treasure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.nio.file.Files
import java.nio.file.Path

/*
 * The encyclopedia: a file (`data/encyclopedia.json`) with every card, Event and Landmark as a client
 * may want to show it, which a client reads itself, so the server needn't send each card's cost,
 * types and text. It is one JSON object with a key for each set (named as `--expansions` names them),
 * holding the arrays `cards`, `firstEdition` (the cards its 2nd edition removed), `events` and
 * `landmarks`, those that it has:
 *
 *     "Hinterlands": { "cards": [ { "name": "Border Village", "slug": "border_village",
 *         "cost": { "coins": 6 }, "types": ["Action"],
 *         "text": ["+1 Card\n+2 Actions", "When you gain this, gain a cheaper card."] } ], … }
 *
 * Each entry has:
 *   name, slug     the name, and the key made from it ([slugOf])
 *   cost           the printed cost, as [CostInfo] writes it; an Event's too, a Landmark has none
 *   types          the printed types, in the order printed on the card; an Event's is ["Event"]
 *   pile           only for a card in a pile of a different name (Sir Michael: "Knights")
 *   coinValue      only for a Treasure with $ of its own: what it's worth in play before its effect
 *   victoryPoints  only for a card worth a fixed number of VP (Estate 1, Curse -1)
 *   text           the card's words, a string for each paragraph (a dividing line, and a new
 *                  paragraph, start a new string; a line break inside one is "\n"), with amounts in
 *                  tokens ({$2}, {P}, {D8}) and {VP}, as in the text the server sends ([markup])
 *
 * Everything but `text` is made from the card definitions here, so it can't differ from them: a test
 * checks the file, and `dominion encyclopedia` writes it again, leaving each card's `text` alone.
 * The text was imported once from the Dominion Strategy Wiki's list of cards (resources/cards.html,
 * by tools/import_card_text.py) and is the file's own from then on, to edit by hand.
 */

/** One set's cards, in the order the file lists them. */
private class SetContents(
	val key: String,
	val cards: List<KingdomPile> = emptyList(),
	/** Cards with no pile of their own to belong to: what comes with a Kingdom card, or what's basic. */
	val loose: List<CardDef> = emptyList(),
	val firstEdition: List<KingdomPile> = emptyList(),
	val looseFirstEdition: List<CardDef> = emptyList(),
	val events: List<Event> = emptyList(),
	val landmarks: List<Landmark> = emptyList(),
)

private val SETS = listOf(
	SetContents("Basic", loose = BASIC_CARDS),
	SetContents("BaseSet", BASE_SET, firstEdition = BASE_SET_FIRST_EDITION),
	SetContents("Intrigue", INTRIGUE, firstEdition = INTRIGUE_FIRST_EDITION),
	SetContents("Seaside", SEASIDE, firstEdition = SEASIDE_FIRST_EDITION),
	SetContents("Prosperity", PROSPERITY, loose = COLONY_CARDS, firstEdition = PROSPERITY_FIRST_EDITION),
	SetContents("Alchemy", ALCHEMY, loose = listOf(Potion)),
	SetContents(
		"CornucopiaGuilds", CORNUCOPIA_GUILDS, loose = REWARDS,
		firstEdition = CORNUCOPIA_GUILDS_FIRST_EDITION, looseFirstEdition = PRIZES,
	),
	SetContents("Hinterlands", HINTERLANDS, firstEdition = HINTERLANDS_FIRST_EDITION),
	SetContents("DarkAges", DARK_AGES, loose = DARK_AGES_NON_SUPPLY + RUINS + SHELTERS),
	SetContents("Adventures", ADVENTURES, loose = TRAVELLER_UPGRADES, events = ADVENTURES_EVENTS),
	SetContents("Empires", EMPIRES, events = EMPIRES_EVENTS, landmarks = EMPIRES_LANDMARKS),
	SetContents("Preview", PREVIEW),
)

/** The file's name for its arrays: what [SetContents] has, as the file calls it. */
private const val CARDS = "cards"
private const val FIRST_EDITION = "firstEdition"
private const val EVENTS = "events"
private const val LANDMARKS = "landmarks"

private val fileJson = Json {
	prettyPrint = true
	prettyPrintIndent = "  "
	explicitNulls = false
	encodeDefaults = true
}

/** The cards of [piles], each with the pile's name if it's in a pile of another name (Sir Michael), then the [loose] ones. */
private fun inOrder(piles: List<KingdomPile>, loose: List<CardDef>): List<Pair<CardDef, String?>> =
	piles.flatMap { pile -> pile.kinds.map { it to pile.name.takeIf { name -> name != it.name } } } + loose.map { it to null }

/** One card's entry: [texts] has each card's `text`, by name; a card without any has none yet. */
private fun entry(card: CardDef, pile: String?, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", card.name)
	put("slug", slugOf(card.name))
	put("cost", fileJson.encodeToJsonElement(costInfo(card.printedCost)))
	put("types", buildJsonArray { CardType.inPrintedOrder(card.types).forEach { add(JsonPrimitive("$it")) } })
	pile?.let { put("pile", it) }
	(card as? Treasure)?.coinValue?.takeIf { it != 0 }?.let { put("coinValue", it) }
	(card as? Scored)?.victoryPoints?.takeIf { it != 0 }?.let { put("victoryPoints", it) }
	put("text", textArray(texts[card.name]))
}

private fun entry(event: Event, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", event.name)
	put("slug", slugOf(event.name))
	put("cost", fileJson.encodeToJsonElement(costInfo(event.cost)))
	put("types", buildJsonArray { add(JsonPrimitive("Event")) })
	put("text", textArray(texts[event.name]))
}

private fun entry(landmark: Landmark, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", landmark.name)
	put("slug", slugOf(landmark.name))
	put("types", buildJsonArray { add(JsonPrimitive("Landmark")) })
	put("text", textArray(texts[landmark.name]))
}

private fun textArray(paragraphs: List<String>?): JsonArray = buildJsonArray { paragraphs.orEmpty().forEach { add(JsonPrimitive(it)) } }

/**
 * The whole encyclopedia, made from the cards, with each card's `text` from [texts] (by name; none
 * for one that isn't there). `Pair<CardDef, String?>` is a card and its pile's name, if it has a
 * pile of another name.
 */
internal fun encyclopedia(texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	for (set in SETS) {
		val sections = listOf(
			CARDS to inOrder(set.cards, set.loose).map { (card, pile) -> entry(card, pile, texts) },
			FIRST_EDITION to inOrder(set.firstEdition, set.looseFirstEdition).map { (card, pile) -> entry(card, pile, texts) },
			EVENTS to set.events.map { entry(it, texts) },
			LANDMARKS to set.landmarks.map { entry(it, texts) },
		).filter { it.second.isNotEmpty() }
		put(set.key, buildJsonObject { for ((section, entries) in sections) put(section, JsonArray(entries)) })
	}
}

/** Every entry in an encyclopedia [file], in the order it lists them. */
internal fun entriesOf(file: JsonObject): List<JsonObject> =
	file.values.flatMap { set -> set.jsonObject.values.flatMap { entries -> entries.jsonArray.map { it.jsonObject } } }

/** The `text` of each entry in an encyclopedia [file], by name: what to keep when it's made again. */
internal fun textsIn(file: JsonObject): Map<String, List<String>> =
	entriesOf(file).associate { it["name"]!!.jsonPrimitive.content to it["text"]!!.jsonArray.map { paragraph -> paragraph.jsonPrimitive.content } }

/**
 * Writes the encyclopedia to [path], keeping the text of each card that's in the file there
 * already. Gives how many entries there are, and how many of them have no text.
 */
fun writeEncyclopedia(path: Path): Pair<Int, Int> {
	val texts = if (Files.exists(path)) textsIn(fileJson.parseToJsonElement(Files.readString(path)).jsonObject) else emptyMap()
	val file = encyclopedia(texts)
	Files.createDirectories(path.toAbsolutePath().parent)
	Files.writeString(path, fileJson.encodeToString(JsonElement.serializer(), file) + "\n")
	val entries = entriesOf(file)
	return entries.size to entries.count { it["text"]!!.jsonArray.isEmpty() }
}

/** Reads an encyclopedia file. */
internal fun readEncyclopedia(path: Path): JsonObject = fileJson.parseToJsonElement(Files.readString(path)).jsonObject
