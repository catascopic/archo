package dominion.remote

import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.ALL_PROJECTS
import dominion.cards.ARTIFACTS
import dominion.cards.BOONS
import dominion.cards.Capitalism
import dominion.cards.EVERY_CARD
import dominion.cards.HEXES
import dominion.cards.Potion
import dominion.cards.STATES
import dominion.game.KingdomCard
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The encyclopedia file for clients (client/dominion/encyclopedia.json): its numbers and names come from the card
 * definitions, so this checks the file against them; its text is its own, so this only checks it's there.
 * When a card is added or changed, `dominion encyclopedia` writes the file again (`gradlew run
 * --args=encyclopedia`), keeping the text of the cards it has.
 */
class EncyclopediaTest {
	private val path = Path.of("client", "dominion", "encyclopedia.json")
	private val file: JsonArray by lazy { readEncyclopedia(path) }
	private val phrasebookFile: JsonObject by lazy { readPhrasebook(phrasebookPath()) }
	private val entries by lazy { entriesOf(file) }
	private fun entry(name: String) = entries.single { it["name"]!!.jsonPrimitive.content == name }

	@Test
	fun `the file says what the card definitions say`() {
		val words = wordsIn(file, phrasebookFile)
		assertEquals(encyclopedia(words), file, "client/dominion/encyclopedia.json is out of date: run `dominion encyclopedia` (gradlew run --args=encyclopedia)")
		assertEquals(phrasebook(words), phrasebookFile, "src/main/resources/phrasebook.json is out of date: run `dominion encyclopedia` (gradlew run --args=encyclopedia)")
	}

	@Test
	fun `every card, Event, Landmark, Boon, Hex, State, Artifact and Project is in it once, with its text`() {
		val inGame = (EVERY_CARD.map { it.name } + ALL_KINGDOM_CARDS.flatMap { it.kinds.map { card -> card.name } } +
			ALL_EVENTS.map { it.name } + ALL_LANDMARKS.map { it.name } + BOONS.map { it.name } + HEXES.map { it.name } + STATES.map { it.name } + ARTIFACTS.map { it.name } + ALL_PROJECTS.map { it.name } + Potion.name +
			ALL_KINGDOM_CARDS.filter { it !is KingdomCard }.map { it.name } + listOf("Ruins", "Prizes", "Rewards")).toSet()
		val names = entries.map { it["name"]!!.jsonPrimitive.content }
		assertEquals(inGame, names.toSet(), "the cards in the game and in the file")
		assertEquals(emptyList(), names.groupBy { it }.filterValues { it.size > 1 }.keys.toList(), "named twice")
		assertEquals(emptyList(), entries.filter { it["text"]!!.jsonArray.isEmpty() }.map { it["name"]!!.jsonPrimitive.content }, "no text")
	}

	@Test
	fun `Capitalism changes the Action cards with +$ in their text, and only those`() {
		val cards = EVERY_CARD.associateBy { it.name }
		val withPlusCoins = entries.filter { entry ->
			"Action" in entry["types"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content } &&
				entry["text"]!!.jsonArray.any { "+{\$" in it.jsonPrimitive.content }
		}.mapNotNull { cards[it["name"]!!.jsonPrimitive.content] }
		assertEquals(withPlusCoins.map { it.name }.sorted(), Capitalism.CHANGED.map { it.name }.sorted())
	}

	@Test
	fun `every choice and phrase of a card's own in the phrasebook has words, with only tokens and placeholders`() {
		// Which cards have them, with which keys, is checked with the rest of the file ("says what the card definitions say").
		val names = entries.map { it["name"]!!.jsonPrimitive.content }.toSet()
		for (section in listOf("options", "phrases")) {
			val sectionWords = sectionIn(phrasebookFile, section)
			assertTrue(sectionWords.isNotEmpty(), section)
			assertEquals(emptyList(), sectionWords.flatMap { (name, words) -> words.filterValues { it.isBlank() }.keys.map { "$name: $it" } }, "no $section yet")
			// What's in braces is an amount's token ({$2}, {P}, {VP}), a card named in the words ({card:Gold}), or one of the
			// three placeholders: the card, the player and the number, n ({card}, {player|poss}, {$n}, {n|card}).
			val braces = Regex("""\{([^}]*)}""")
			val allowed = Regex("""\$\d*|P|VP|D\d*|card(:.+)?|player(\|poss)?|\$?n|n\|[\w ]+""")
			val inBraces = sectionWords.values.flatMap { it.values }.flatMap { braces.findAll(it).map { match -> match.groupValues[1] } }
			assertEquals(emptyList(), inBraces.filterNot(allowed::matches), "only tokens and placeholders in braces in $section")
			val cards = inBraces.filter { it.startsWith("card:") }.map { it.removePrefix("card:") }
			assertEquals(emptyList(), cards.filterNot { it in names }, "a card named in $section is one the encyclopedia has")
		}
	}

	@Test
	fun `the text is rich text, every card it marks is one the encyclopedia has, and an Heirloom is a paragraph of its own`() {
		val names = entries.map { it["name"]!!.jsonPrimitive.content }.toSet()
		val paragraphs = entries.flatMap { entry -> entry["text"]!!.jsonArray.map { it.jsonPrimitive.content } }
		val marked = paragraphs.flatMap { Regex("""\{card:([^}]*)}""").findAll(it).map { match -> match.groupValues[1] } }
		assertTrue(marked.size > 200, "the text marks its cards")
		assertEquals(emptyList(), marked.filterNot { it in names }, "a card marked in the text is one the encyclopedia has")
		assertEquals(emptyList(), paragraphs.filter { "Heirloom:" in it && !it.startsWith("Heirloom:") }, "an Heirloom line is its own paragraph")
		assertEquals(listOf("Heirloom: {card:Goat}"), entry("Pixie")["text"]!!.jsonArray.drop(1).map { it.jsonPrimitive.content })
	}

	@Test
	fun `a card's entry has what a client needs`() {
		assertEquals("""{"name":"Border Village","cost":{"coins":6},"types":["Action"],"text":["+1 Card\n+2 Actions","When you gain this, gain a cheaper card."]}""",
			entry("Border Village").toString())
		assertEquals("Knights", entry("Sir Michael")["pile"]!!.jsonPrimitive.content, "a card in a pile of another name says which")
		assertEquals(listOf("{$1}"), entry("Copper")["text"]!!.jsonArray.map { it.jsonPrimitive.content }, "a Treasure's $ is in its text, as printed")
		assertEquals(null, entry("Copper")["coinValue"])
		assertEquals(listOf("+4 Cards\n+1 Buy\nEach other player draws a card."), entry("Council Room")["text"]!!.jsonArray.map { it.jsonPrimitive.content }, "one string, but for a dividing line")
		assertEquals(2, entry("Moat")["text"]!!.jsonArray.size, "a dividing line starts a new string")
		assertEquals(null, entry("Wall")["cost"], "a Landmark has no cost")
		assertEquals("""{"name":"The Sea's Gift","types":["Boon"],"text":["+1 Card"]}""", entry("The Sea's Gift").toString(), "nor a Boon")
		assertEquals("""{"debt":8}""", entry("City Quarter")["cost"].toString(), "a cost with only Debt")
	}

	@Test
	fun `the file is written with a cost and types on one line, and reads back the same`() {
		val moat = entry("Moat")
		val text = encyclopediaText(moat, "      ")
		assertTrue("""  "cost": { "coins": 2 },""" in text && """  "types": ["Action", "Reaction"],""" in text, text)
		assertEquals(moat, Json.parseToJsonElement(text))
		assertEquals(file, Json.parseToJsonElement(encyclopediaText(file)))
	}

	@Test
	fun `a pile of different cards has an entry, and the cards in it say which`() {
		val knights = entry("Knights")
		assertEquals("""{"coins":5}""", knights["cost"].toString())
		assertEquals(listOf("Action", "Attack", "Knight"), knights["types"]!!.jsonArray.map { it.jsonPrimitive.content })
		assertEquals(listOf("Action", "Ruins"), entry("Ruins")["types"]!!.jsonArray.map { it.jsonPrimitive.content })
		assertEquals(null, entry("Ruins")["cost"], "the Ruins have no cost of their own")
		assertEquals("Ruins", entry("Survivors")["pile"]!!.jsonPrimitive.content)
		assertEquals("Prizes", entry("Princess")["pile"]!!.jsonPrimitive.content)
		assertEquals("Rewards", entry("Coronet")["pile"]!!.jsonPrimitive.content)
		assertEquals("Encampment/Plunder", entry("Plunder")["pile"]!!.jsonPrimitive.content)
		val names = entries.map { it["name"]!!.jsonPrimitive.content }.toSet()
		val missing = entries.mapNotNull { it["pile"]?.jsonPrimitive?.content }.filter { it !in names }
		assertEquals(emptyList(), missing.distinct(), "piles that cards name but have no entry")
	}

	@Test
	fun `a text has only its own tokens and no markup`() {
		// Amounts, and the cards it names (checked against the encyclopedia above).
		val allowed = Regex("""\{(\$\d*|P|D\d*|VP|card:[^}]+)\}""")
		for (entry in entries) for (paragraph in entry["text"]!!.jsonArray.map { it.jsonPrimitive.content }) {
			assertEquals("", paragraph.replace(allowed, "").filter { it == '{' || it == '}' || it == '<' || it == '>' || it == '*' }, "${entry["name"]}: $paragraph")
			assertTrue(paragraph.isNotBlank(), "${entry["name"]} has an empty paragraph")
		}
	}
}
