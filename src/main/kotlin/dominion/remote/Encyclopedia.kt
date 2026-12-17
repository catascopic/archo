package dominion.remote

import dominion.cards.ADVENTURES
import dominion.cards.ADVENTURES_EVENTS
import dominion.cards.ALCHEMY
import dominion.cards.BASE_SET
import dominion.cards.BASE_SET_FIRST_EDITION
import dominion.cards.BASIC_CARDS
import dominion.cards.BOONS
import dominion.cards.HEXES
import dominion.cards.STATES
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
import dominion.cards.NOCTURNE
import dominion.cards.NOCTURNE_NON_SUPPLY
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
import dominion.cli.pileSummaryOf
import dominion.game.Boon
import dominion.game.Hex
import dominion.game.State
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Cost
import dominion.game.Event
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Landmark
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
 * The encyclopedia: a file (`data/encyclopedia.json`) with every card, Event, Landmark, Boon, Hex and State as a client
 * may want to show it, which a client reads itself, so the server needn't send each card's cost,
 * types and text. It is a JSON array with an object for each set, holding the arrays `cards`, `piles`,
 * `events`, `landmarks`, `boons`, `hexes` and `states`, those that it has, and `removed`, with the same arrays for what its 2nd
 * edition removed (only `cards`, so far):
 *
 *     { "set": "Hinterlands",
 *       "cards": [ { "name": "Border Village", "cost": { "coins": 6 }, "types": ["Action"],
 *                    "text": ["+1 Card\n+2 Actions", "When you gain this, gain a cheaper card."] }, ... ],
 *       "removed": { "cards": [ ... ] } }
 *
 * Each entry has:
 *   name           the name; a client makes the card's slug from it, as [slugOf] does
 *   cost           the printed cost, as [CostInfo] writes it; an Event's too, a Landmark, Boon, Hex or State has none
 *   types          the printed types, in the order printed on the card; an Event's is ["Event"], a Boon's ["Boon"] (and so on)
 *   pile           only for a card in a pile of a different name (Sir Michael: "Knights"; the Ruins, Prizes
 *                  and Rewards too), which has an entry of its own in `piles`
 *   text           the card's words, as printed: a string for each part of the card the dividing
 *                  line sets apart (so most have one), with a line break inside one as "\n". Amounts
 *                  are tokens ({$2}, {P}, {D8}, the Debt token {D}) and {VP}, as in the text the
 *                  server sends ([markup]). A Treasure's $ and a Victory card's VP are in it, as
 *                  printed, and not repeated in a field of their own.
 *
 * A `piles` entry has `name`, `cost` and `types` (the Randomizer's, for a kingdom pile of different cards:
 * Knights, Castles, Empires' split piles; the Ruins have types alone, Prizes and Rewards neither) and
 * `text`, which says what's in the pile and starts from the engine's own summary of it.
 *
 * Everything but `text` is made from the card definitions here, so it can't differ from them: a test
 * checks the file, and `dominion encyclopedia` writes it again, leaving each card's `text` alone.
 * The text was imported once from the Dominion Strategy Wiki's list of cards (resources/cards.html,
 * by tools/import_card_text.py) and is the file's own from then on, to edit by hand.
 */

/** One set's cards, in the order the file lists them. */
private class SetContents(
	val name: String,
	val cards: List<KingdomPile> = emptyList(),
	/** Cards with no pile of their own to belong to: what comes with a Kingdom card, or what's basic. */
	val loose: List<CardDef> = emptyList(),
	/** Piles outside the kingdom, which cards belong to (the Ruins). */
	val extraPiles: List<ExtraPile> = emptyList(),
	val firstEdition: List<KingdomPile> = emptyList(),
	val looseFirstEdition: List<CardDef> = emptyList(),
	/** The piles outside the kingdom of what the 2nd edition removed (the Prizes). */
	val removedPiles: List<ExtraPile> = emptyList(),
	val events: List<Event> = emptyList(),
	val landmarks: List<Landmark> = emptyList(),
	val boons: List<Boon> = emptyList(),
	val hexes: List<Hex> = emptyList(),
	val states: List<State> = emptyList(),
)

/** A pile that isn't in the kingdom, but some cards belong to: [types] if all its cards have them, and what it's for. */
private class ExtraPile(val name: String, val types: Set<CardType>?, val summary: String)

private val RUINS_PILE = ExtraPile(
	"Ruins", RUINS.map { it.types }.reduce { common, types -> common intersect types },
	"Ten of each of five Ruins, for each player after the first, shuffled: only the top one can be gained.",
)
private val PRIZES_PILE = ExtraPile("Prizes", null, "Five Prizes, not in the Supply: only Tournament gains them.")
private val REWARDS_PILE = ExtraPile("Rewards", null, "Joust's Rewards, not in the Supply: two of each, one with 2 players.")

/** The piles outside the kingdom that [card] is in, by name. */
private fun extraPileOf(card: CardDef): String? = when (card) {
	in RUINS -> RUINS_PILE.name
	in PRIZES -> PRIZES_PILE.name
	in REWARDS -> REWARDS_PILE.name
	else -> null
}

private val SETS = listOf(
	SetContents("Basic", loose = BASIC_CARDS),
	SetContents("Base", BASE_SET, firstEdition = BASE_SET_FIRST_EDITION),
	SetContents("Intrigue", INTRIGUE, firstEdition = INTRIGUE_FIRST_EDITION),
	SetContents("Seaside", SEASIDE, firstEdition = SEASIDE_FIRST_EDITION),
	SetContents("Prosperity", PROSPERITY, loose = COLONY_CARDS, firstEdition = PROSPERITY_FIRST_EDITION),
	SetContents("Alchemy", ALCHEMY, loose = listOf(Potion)),
	SetContents(
		"Cornucopia & Guilds", CORNUCOPIA_GUILDS, loose = REWARDS, extraPiles = listOf(REWARDS_PILE),
		firstEdition = CORNUCOPIA_GUILDS_FIRST_EDITION, looseFirstEdition = PRIZES, removedPiles = listOf(PRIZES_PILE),
	),
	SetContents("Hinterlands", HINTERLANDS, firstEdition = HINTERLANDS_FIRST_EDITION),
	SetContents("Dark Ages", DARK_AGES, loose = DARK_AGES_NON_SUPPLY + RUINS + SHELTERS, extraPiles = listOf(RUINS_PILE)),
	SetContents("Adventures", ADVENTURES, loose = TRAVELLER_UPGRADES, events = ADVENTURES_EVENTS),
	SetContents("Empires", EMPIRES, events = EMPIRES_EVENTS, landmarks = EMPIRES_LANDMARKS),
	SetContents("Nocturne", NOCTURNE, loose = NOCTURNE_NON_SUPPLY, boons = BOONS, hexes = HEXES, states = STATES),
	SetContents("Preview", PREVIEW),
)

/** The file's names for the arrays of a set (and of its `removed`). */
private const val CARDS = "cards"
private const val EVENTS = "events"
private const val LANDMARKS = "landmarks"
private const val BOONS_ARRAY = "boons"
private const val HEXES_ARRAY = "hexes"
private const val STATES_ARRAY = "states"
private const val PILES = "piles"
private const val REMOVED = "removed"

private val fileJson = Json {
	explicitNulls = false
	encodeDefaults = true
}

/** The keys whose values are written on one line, however long. */
private val ON_ONE_LINE = setOf("cost", "types")

/**
 * The file's text for [element]: indented by two spaces, like pretty-printed JSON, except that the
 * values of [ON_ONE_LINE] (`"cost": { "coins": 2 }`) stay on a line. The library's own pretty printer
 * can't do that, so this writes the text; reading it back is the library's plain JSON parser.
 */
internal fun encyclopediaText(element: JsonElement, indent: String = "", oneLine: Boolean = false): String = when {
	element is JsonObject && element.isEmpty() -> "{}"
	element is JsonArray && element.isEmpty() -> "[]"
	element is JsonObject && oneLine ->
		element.entries.joinToString(", ", "{ ", " }") { (key, value) -> "${JsonPrimitive(key)}: ${encyclopediaText(value, "", true)}" }
	element is JsonArray && oneLine -> element.joinToString(", ", "[", "]") { encyclopediaText(it, "", true) }
	element is JsonObject -> element.entries.joinToString(",\n", "{\n", "\n$indent}") { (key, value) ->
		"$indent  ${JsonPrimitive(key)}: ${encyclopediaText(value, "$indent  ", key in ON_ONE_LINE)}"
	}
	element is JsonArray -> element.joinToString(",\n", "[\n", "\n$indent]") { "$indent  ${encyclopediaText(it, "$indent  ")}" }
	else -> element.toString()
}

/** The cards of [piles], each with the pile's name if it's in a pile of another name (Sir Michael), then the [loose] ones. */
private fun inOrder(piles: List<KingdomPile>, loose: List<CardDef>): List<Pair<CardDef, String?>> =
	piles.flatMap { pile -> pile.kinds.map { it to pile.name.takeIf { name -> name != it.name } } } + loose.map { it to extraPileOf(it) }

/** One card's entry: [texts] has each card's `text`, by name; a card without any has none yet. */
private fun entry(card: CardDef, pile: String?, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", card.name)
	put("cost", fileJson.encodeToJsonElement(costInfo(card.printedCost)))
	put("types", buildJsonArray { CardType.inPrintedOrder(card.types).forEach { add(JsonPrimitive("$it")) } })
	pile?.let { put("pile", it) }
	put("text", textArray(texts[card.name]))
}

private fun entry(event: Event, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", event.name)
	put("cost", fileJson.encodeToJsonElement(costInfo(event.cost)))
	put("types", buildJsonArray { add(JsonPrimitive("Event")) })
	put("text", textArray(texts[event.name]))
}

private fun entry(landmark: Landmark, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", landmark.name)
	put("types", buildJsonArray { add(JsonPrimitive("Landmark")) })
	put("text", textArray(texts[landmark.name]))
}

private fun entry(boon: Boon, texts: Map<String, List<String>>): JsonObject = namedEntry(boon.name, "Boon", texts)

private fun entry(hex: Hex, texts: Map<String, List<String>>): JsonObject = namedEntry(hex.name, "Hex", texts)

private fun entry(state: State, texts: Map<String, List<String>>): JsonObject = namedEntry(state.name, "State", texts)

/** An entry for something card-shaped with no cost: a Boon, Hex or State, whose type is its kind. */
private fun namedEntry(name: String, type: String, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", name)
	put("types", buildJsonArray { add(JsonPrimitive(type)) })
	put("text", textArray(texts[name]))
}

/** A pile of the kingdom that isn't a card of the same name; [summary] is what the text starts as, if the file has none. */
private fun entry(pile: KingdomPile, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", pile.name)
	put("cost", fileJson.encodeToJsonElement(costInfo(pile.printedCost)))
	put("types", buildJsonArray { pile.types.forEach { add(JsonPrimitive("$it")) } })
	put("text", textArray(texts[pile.name] ?: listOf(markup(pileSummaryOf(pile)))))
}

private fun entry(pile: ExtraPile, texts: Map<String, List<String>>): JsonObject = buildJsonObject {
	put("name", pile.name)
	pile.types?.let { types -> put("types", buildJsonArray { CardType.inPrintedOrder(types).forEach { add(JsonPrimitive("$it")) } }) }
	put("text", textArray(texts[pile.name] ?: listOf(pile.summary)))
}

private fun textArray(paragraphs: List<String>?): JsonArray = buildJsonArray { paragraphs.orEmpty().forEach { add(JsonPrimitive(it)) } }

/**
 * The whole encyclopedia, made from the cards, with each card's `text` from [texts] (by name; none
 * for one that isn't there). `Pair<CardDef, String?>` is a card and its pile's name, if it has a
 * pile of another name.
 */
internal fun encyclopedia(texts: Map<String, List<String>>): JsonArray = buildJsonArray {
	for (set in SETS) {
		fun cards(piles: List<KingdomPile>, loose: List<CardDef>) = inOrder(piles, loose).map { (card, pile) -> entry(card, pile, texts) }
		val removed = cards(set.firstEdition, set.looseFirstEdition)
		add(buildJsonObject {
			put("set", set.name)
			val arrays = listOf(
				CARDS to cards(set.cards, set.loose),
				PILES to set.cards.filter { it !is KingdomCard }.map { entry(it, texts) } + set.extraPiles.map { entry(it, texts) },
				EVENTS to set.events.map { entry(it, texts) },
				LANDMARKS to set.landmarks.map { entry(it, texts) },
				BOONS_ARRAY to set.boons.map { entry(it, texts) },
				HEXES_ARRAY to set.hexes.map { entry(it, texts) },
				STATES_ARRAY to set.states.map { entry(it, texts) },
			)
			for ((key, entries) in arrays) if (entries.isNotEmpty()) put(key, JsonArray(entries))
			val removedPiles = set.removedPiles.map { entry(it, texts) }
			if (removed.isNotEmpty() || removedPiles.isNotEmpty()) put(REMOVED, buildJsonObject {
				if (removed.isNotEmpty()) put(CARDS, JsonArray(removed))
				if (removedPiles.isNotEmpty()) put(PILES, JsonArray(removedPiles))
			})
		})
	}
}

/** Every entry in an encyclopedia [file], in the order it lists them: a set's, then those it removed. */
internal fun entriesOf(file: JsonArray): List<JsonObject> = file.flatMap { set -> arraysIn(set.jsonObject) }

private fun arraysIn(set: JsonObject): List<JsonObject> = set.values.flatMap { value ->
	when (value) {
		is JsonArray -> value.map { it.jsonObject }
		is JsonObject -> arraysIn(value)
		else -> emptyList() // the set's name
	}
}

/** The `text` of each entry in an encyclopedia [file], by name: what to keep when it's made again. */
internal fun textsIn(file: JsonArray): Map<String, List<String>> =
	entriesOf(file).associate { it["name"]!!.jsonPrimitive.content to it["text"]!!.jsonArray.map { paragraph -> paragraph.jsonPrimitive.content } }

/**
 * Writes the encyclopedia to [path], keeping the text of each card that's in the file there
 * already. Gives how many entries there are, and how many of them have no text.
 */
fun writeEncyclopedia(path: Path): Pair<Int, Int> {
	val texts = if (Files.exists(path)) textsIn(fileJson.parseToJsonElement(Files.readString(path)).jsonArray) else emptyMap()
	val file = encyclopedia(texts)
	Files.createDirectories(path.toAbsolutePath().parent)
	Files.writeString(path, encyclopediaText(file) + "\n")
	val entries = entriesOf(file)
	return entries.size to entries.count { it["text"]!!.jsonArray.isEmpty() }
}

/** Reads an encyclopedia file. */
internal fun readEncyclopedia(path: Path): JsonArray = fileJson.parseToJsonElement(Files.readString(path)).jsonArray
