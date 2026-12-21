package dominion.remote

import dominion.cards.ADVENTURES
import dominion.cards.ADVENTURES_EVENTS
import dominion.cards.ALCHEMY
import dominion.cards.ARTIFACTS
import dominion.cards.BASE_SET
import dominion.cards.BASE_SET_FIRST_EDITION
import dominion.cards.BASIC_CARDS
import dominion.cards.BOONS
import dominion.cards.HEXES
import dominion.cards.RENAISSANCE_PROJECTS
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
import dominion.cards.RENAISSANCE
import dominion.cards.PREVIEW
import dominion.cards.PRIZES
import dominion.cards.PROMOS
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
import dominion.game.Artifact
import dominion.game.Boon
import dominion.game.Hex
import dominion.game.Project
import dominion.game.State
import dominion.game.CardDef
import dominion.game.CardShaped
import dominion.game.CardPhrase
import dominion.game.WordedChoice
import dominion.game.wordKey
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
import kotlinx.serialization.json.JsonObjectBuilder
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
 * The encyclopedia: a file (`client/dominion/encyclopedia.json`, inside the Python client's package, so the client is complete without the rest) with every card, Event, Landmark, Boon, Hex, State and Artifact as a client
 * may want to show it, which a client reads itself, so the server needn't send each card's cost,
 * types and text. It is a JSON array with an object for each set, holding the arrays `cards`, `piles`,
 * `events`, `landmarks`, `projects`, `boons`, `hexes`, `states` and `artifacts`, those that it has, and `removed`, with the same arrays for what its 2nd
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
 *                  printed, and not repeated in a field of their own. It's rich text, like the
 *                  prompts: a card it names is marked, by hand, as `{card:Gold}` (a name that's also a
 *                  word, as in "Keep this until Clean-up", is left as it is). An Heirloom's line is a
 *                  part of its own, as it's printed below the card's text.
 *   brief          only where it's been written: a short reminder of what the card does, for a client to show
 *                  beside it (the Python client's `info`): up to 3 lines of up to 24 characters each, as shown
 *                  with plain symbols ("$2"), rich text as `text` is, and written by hand to a style of its own
 *                  (IDEAS.md, "Short card texts").
 *
 * A `piles` entry has `name`, `cost` and `types` (the Randomizer's, for a kingdom pile of different cards:
 * Knights, Castles, Empires' split piles; the Ruins have types alone, Prizes and Rewards neither) and
 * `text`, which says what's in the pile and starts from the engine's own summary of it.
 *
 * Everything but `text` and `brief` is made from the card definitions here, so it can't differ from them: a test checks
 * the file, and `dominion encyclopedia` writes it again, leaving each card's words alone.
 * The text was imported once from the Dominion Strategy Wiki's list of cards (resources/cards.html,
 * by tools/import_card_text.py) and is the file's own from then on, to edit by hand.
 *
 * The phrasebook (`src/main/resources/phrasebook.json`, [phrasebook]) is with the server's resources, written by the same command: the words
 * the server words its questions with, which no client reads. It's a JSON object with an entry, by name, for
 * each card, Event, Landmark, Boon, Hex or State that has words of its own, in the encyclopedia's order:
 *
 *     "Hamlet": { "phrases": { "FOR_ACTION": "for +1 Action", "FOR_BUY": "for +1 Buy" } }
 *
 * Each has:
 *   options        only for one with choices of its own ([WordedChoice]: Minion's), the label of each, by its key
 *                  ([wordKey]: "COINS", or "First.COPPER" for an enum not called Choice), in rich text: amounts as
 *                  tokens as in `text`, a card's name as `{card:Gold}`, and a placeholder for the number the card
 *                  gives as it asks ([fillWords]: "+{$n}");
 *   phrases        only for one with phrases of its own for its questions ([CardPhrase]: Hamlet's "for +1 Action"),
 *                  by key as for `options` (an enum not called Phrases is named first), in rich text as in
 *                  `options`, with placeholders for what the card gives as it asks, the same three for every card:
 *                  the number as in `options`, the card ("{card}") and the player ("{player}", "{player|poss}").
 * Only the words are written by hand: the keys are made from the card definitions, as the encyclopedia is, and
 * a key new to the file has none ("") until they're written, which a test asks for.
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
	val artifacts: List<Artifact> = emptyList(),
	val projects: List<Project> = emptyList(),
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
	SetContents("Renaissance", RENAISSANCE, artifacts = ARTIFACTS, projects = RENAISSANCE_PROJECTS),
	SetContents("Promos", PROMOS),
	SetContents("Preview", PREVIEW),
)

/** The file's names for the arrays of a set (and of its `removed`). */
private const val CARDS = "cards"
private const val EVENTS = "events"
private const val LANDMARKS = "landmarks"
private const val PROJECTS = "projects"
private const val BOONS_ARRAY = "boons"
private const val HEXES_ARRAY = "hexes"
private const val STATES_ARRAY = "states"
private const val ARTIFACTS_ARRAY = "artifacts"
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

/**
 * The words kept from the files: each encyclopedia entry's `text` and `brief`, by name, and the phrasebook's
 * `options` and `phrases` (by name, then key). What isn't there, an entry or key new to the file, has none yet.
 */
internal class Words(
	val texts: Map<String, List<String>>,
	val options: Map<String, Map<String, String>> = emptyMap(),
	val phrases: Map<String, Map<String, String>> = emptyMap(),
	val briefs: Map<String, List<String>> = emptyMap(),
)

/** The entry's `brief`, if [words] has one for [name]. */
private fun JsonObjectBuilder.putBrief(name: String, words: Words) {
	words.briefs[name]?.let { put("brief", textArray(it)) }
}

/** One card's entry, with its words from [words]. */
private fun entry(card: CardDef, pile: String?, words: Words): JsonObject = buildJsonObject {
	put("name", card.name)
	put("cost", fileJson.encodeToJsonElement(costInfo(card.printedCost)))
	put("types", buildJsonArray { CardType.inPrintedOrder(card.types).forEach { add(JsonPrimitive("$it")) } })
	pile?.let { put("pile", it) }
	put("text", textArray(words.texts[card.name]))
	putBrief(card.name, words)
}

private fun entry(event: Event, words: Words): JsonObject = buildJsonObject {
	put("name", event.name)
	put("cost", fileJson.encodeToJsonElement(costInfo(event.cost)))
	put("types", buildJsonArray { add(JsonPrimitive("Event")) })
	put("text", textArray(words.texts[event.name]))
	putBrief(event.name, words)
}

private fun entry(project: Project, words: Words): JsonObject = buildJsonObject {
	put("name", project.name)
	put("cost", fileJson.encodeToJsonElement(costInfo(project.cost)))
	put("types", buildJsonArray { add(JsonPrimitive("Project")) })
	put("text", textArray(words.texts[project.name]))
	putBrief(project.name, words)
}

private fun entry(landmark: Landmark, words: Words): JsonObject = buildJsonObject {
	put("name", landmark.name)
	put("types", buildJsonArray { add(JsonPrimitive("Landmark")) })
	put("text", textArray(words.texts[landmark.name]))
	putBrief(landmark.name, words)
}

private fun entry(boon: Boon, words: Words): JsonObject = namedEntry(boon, "Boon", words)

private fun entry(hex: Hex, words: Words): JsonObject = namedEntry(hex, "Hex", words)

private fun entry(state: State, words: Words): JsonObject = namedEntry(state, "State", words)

private fun entry(artifact: Artifact, words: Words): JsonObject = namedEntry(artifact, "Artifact", words)

/** An entry for something card-shaped with no cost: a Boon, Hex, State or Artifact, whose type is its kind. */
private fun namedEntry(thing: CardShaped, type: String, words: Words): JsonObject = buildJsonObject {
	put("name", thing.name)
	put("types", buildJsonArray { add(JsonPrimitive(type)) })
	put("text", textArray(words.texts[thing.name]))
	putBrief(thing.name, words)
}

/**
 * The choices declared in [thing] ([WordedChoice] enums), as the keys of its `options`: each enum's
 * constants in order, the enums by name (Count's First before its Second). `declaredClasses` is
 * Java's list of the classes declared inside a class, and `enumConstants` an enum class's constants.
 */
internal fun optionKeysOf(thing: CardShaped): List<String> =
	keysOf(thing, WordedChoice::class.java) { wordKey(it) }

/** The phrases declared in [thing] ([CardPhrase] enums), as the keys of its `phrases`, in the same way. */
internal fun phraseKeysOf(thing: CardShaped): List<String> =
	keysOf(thing, CardPhrase::class.java) { wordKey(it as CardPhrase) }

private fun keysOf(thing: CardShaped, kind: Class<*>, key: (Enum<*>) -> String): List<String> =
	thing.javaClass.declaredClasses
		.filter { it.isEnum && kind.isAssignableFrom(it) }
		.sortedBy { it.simpleName }
		.flatMap { enum -> enum.enumConstants.map { key(it as Enum<*>) } }

/** A pile of the kingdom that isn't a card of the same name; [summary] is what the text starts as, if the file has none. */
private fun entry(pile: KingdomPile, words: Words): JsonObject = buildJsonObject {
	put("name", pile.name)
	put("cost", fileJson.encodeToJsonElement(costInfo(pile.printedCost)))
	put("types", buildJsonArray { pile.types.forEach { add(JsonPrimitive("$it")) } })
	put("text", textArray(words.texts[pile.name] ?: listOf(markup(pileSummaryOf(pile)))))
	putBrief(pile.name, words)
}

private fun entry(pile: ExtraPile, words: Words): JsonObject = buildJsonObject {
	put("name", pile.name)
	pile.types?.let { types -> put("types", buildJsonArray { CardType.inPrintedOrder(types).forEach { add(JsonPrimitive("$it")) } }) }
	put("text", textArray(words.texts[pile.name] ?: listOf(pile.summary)))
	putBrief(pile.name, words)
}

private fun textArray(paragraphs: List<String>?): JsonArray = buildJsonArray { paragraphs.orEmpty().forEach { add(JsonPrimitive(it)) } }

/**
 * The whole encyclopedia, made from the cards, with each card's words from [words] (none for one
 * that isn't there). `Pair<CardDef, String?>` is a card and its pile's name, if it has a
 * pile of another name.
 */
internal fun encyclopedia(words: Words): JsonArray = buildJsonArray {
	for (set in SETS) {
		fun cards(piles: List<KingdomPile>, loose: List<CardDef>) = inOrder(piles, loose).map { (card, pile) -> entry(card, pile, words) }
		val removed = cards(set.firstEdition, set.looseFirstEdition)
		add(buildJsonObject {
			put("set", set.name)
			val arrays = listOf(
				CARDS to cards(set.cards, set.loose),
				PILES to set.cards.filter { it !is KingdomCard }.map { entry(it, words) } + set.extraPiles.map { entry(it, words) },
				EVENTS to set.events.map { entry(it, words) },
				LANDMARKS to set.landmarks.map { entry(it, words) },
				PROJECTS to set.projects.map { entry(it, words) },
				BOONS_ARRAY to set.boons.map { entry(it, words) },
				HEXES_ARRAY to set.hexes.map { entry(it, words) },
				STATES_ARRAY to set.states.map { entry(it, words) },
				ARTIFACTS_ARRAY to set.artifacts.map { entry(it, words) },
			)
			for ((key, entries) in arrays) if (entries.isNotEmpty()) put(key, JsonArray(entries))
			val removedPiles = set.removedPiles.map { entry(it, words) }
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

/** The `brief` of each entry in an encyclopedia [file] that has one, by name: kept, as the text is. */
internal fun briefsIn(file: JsonArray): Map<String, List<String>> =
	entriesOf(file).mapNotNull { entry -> entry["brief"]?.let { entry["name"]!!.jsonPrimitive.content to it.jsonArray.map { line -> line.jsonPrimitive.content } } }.toMap()

/**
 * Everything that can have words of its own, in the encyclopedia's order: each set's cards (with those its 2nd
 * edition removed), Events, Landmarks, Projects, Boons, Hexes, States and Artifacts.
 */
private fun everythingInOrder(): List<CardShaped> = SETS.flatMap { set ->
	inOrder(set.cards, set.loose).map { it.first } + inOrder(set.firstEdition, set.looseFirstEdition).map { it.first } +
		set.events + set.landmarks + set.projects + set.boons + set.hexes + set.states + set.artifacts
}

/** The phrasebook, made from the cards, with the words from [words]: see the file's description above. */
internal fun phrasebook(words: Words): JsonObject = buildJsonObject {
	for (thing in everythingInOrder()) {
		val sections = listOf(
			"options" to (optionKeysOf(thing) to words.options[thing.name].orEmpty()),
			"phrases" to (phraseKeysOf(thing) to words.phrases[thing.name].orEmpty()),
		).filter { (_, keys) -> keys.first.isNotEmpty() }
		if (sections.isEmpty()) continue
		put(thing.name, buildJsonObject {
			for ((section, keysAndKept) in sections) {
				val (keys, kept) = keysAndKept
				put(section, buildJsonObject { for (key in keys) put(key, kept[key] ?: "") })
			}
		})
	}
}

/** The words of each entry's [section] (`options` or `phrases`) in a phrasebook [file], by name, then key. */
internal fun sectionIn(file: JsonObject, section: String): Map<String, Map<String, String>> =
	file.mapNotNull { (name, entry) ->
		entry.jsonObject[section]?.jsonObject?.let { words -> name to words.mapValues { it.value.jsonPrimitive.content } }
	}.toMap()

/** The words in an encyclopedia [file] and a [phrasebook] file, to keep when they're made again. */
internal fun wordsIn(file: JsonArray, phrasebook: JsonObject): Words =
	Words(textsIn(file), sectionIn(phrasebook, "options"), sectionIn(phrasebook, "phrases"), briefsIn(file))

/** Where the phrasebook is: with the server's resources, which the build puts in the jar. (The encyclopedia is in the Python client's package.) */
internal fun phrasebookPath(): Path = Path.of("src", "main", "resources", "phrasebook.json").toAbsolutePath()

/**
 * Writes the encyclopedia to [path], and the phrasebook with the resources ([phrasebookPath]), keeping the words of
 * each card that's in the files there already. Gives how many entries there are, and how many of them have
 * no text.
 */
fun writeEncyclopedia(path: Path): Pair<Int, Int> {
	val phrasebookPath = phrasebookPath()
	val words = if (Files.exists(path)) {
		val kept = if (Files.exists(phrasebookPath)) readPhrasebook(phrasebookPath) else JsonObject(emptyMap())
		wordsIn(readEncyclopedia(path), kept)
	} else Words(emptyMap())
	val file = encyclopedia(words)
	Files.createDirectories(path.toAbsolutePath().parent)
	Files.writeString(path, encyclopediaText(file) + "\n")
	Files.writeString(phrasebookPath, encyclopediaText(phrasebook(words)) + "\n")
	val entries = entriesOf(file)
	return entries.size to entries.count { it["text"]!!.jsonArray.isEmpty() }
}

/** Reads an encyclopedia file. */
internal fun readEncyclopedia(path: Path): JsonArray = fileJson.parseToJsonElement(Files.readString(path)).jsonArray

/** Reads a phrasebook file. */
internal fun readPhrasebook(path: Path): JsonObject = fileJson.parseToJsonElement(Files.readString(path)).jsonObject
