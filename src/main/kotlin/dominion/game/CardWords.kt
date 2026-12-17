package dominion.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * The words of cards' own that aren't in their code but in the encyclopedia (`data/encyclopedia.json`,
 * which the build puts in the jar), where the server and every client read the same ones: the labels
 * of a card's choices (`options`), and the words it adds to its questions (`words`): a prompt of its
 * own, a suffix, a `where` clause. See "Cards' own words are in the encyclopedia" in IDEAS.md.
 */

/**
 * An enum of a card's own choices (Minion's `Choice`), whose constants are worded by the card's entry
 * in the encyclopedia, under `options`, rather than in the code: `"COINS": "+{$2}"`. A label can have
 * numbers that the card gives as it asks ([fillWords]).
 */
interface WordedChoice

/**
 * Words a card adds to a question, with what fills their placeholders: a [CardWord] alone, or one
 * given values with [with] (Pixie's "to receive {boon} twice", with the Boon).
 */
interface CardText {
	val word: CardWord
	val args: WordArgs
}

/**
 * One of a card's own words for its questions (an enum in the card, `enum class Words : CardWord`),
 * worded by its encyclopedia entry under `words`: `"FOR_ACTION": "for +1 Action"`. It's a [CardText]
 * with nothing to fill in. An interface's property can have a getter of its own, as here, which a class
 * that implements it can keep, as Java's default methods are kept.
 */
interface CardWord : CardText {
	override val word: CardWord get() = this
	override val args: WordArgs get() = WordArgs()
}

/**
 * What fills a text's placeholders, by name: [numbers], [cards] (card-shaped things too, a Boon, by
 * name) and [players], who are worded as the question's player sees them ("you", "your").
 */
data class WordArgs(
	val numbers: Map<String, Int> = emptyMap(),
	val cards: Map<String, String> = emptyMap(),
	val players: Map<String, Player> = emptyMap(),
)

private class Phrase(override val word: CardWord, override val args: WordArgs) : CardText

/**
 * [this] word with values for its placeholders: a number (an `Int`), a card ([CardDef], [Card], or
 * anything [CardShaped]: a Boon), or a player ([Player], or a [PlayerScope]'s). `vararg` takes any
 * number of arguments as an array, like Java's `...` or Python's `*args`; `to` makes each a [Pair].
 */
fun CardWord.with(vararg args: Pair<String, Any>): CardText {
	val numbers = mutableMapOf<String, Int>()
	val cards = mutableMapOf<String, String>()
	val players = mutableMapOf<String, Player>()
	for ((name, value) in args) when (value) {
		is Int -> numbers[name] = value
		is Card -> cards[name] = value.def.name
		is CardShaped -> cards[name] = value.name
		is Player -> players[name] = value
		is PlayerScope -> players[name] = value.player
		else -> error("$value can't fill {$name}: give a number, a card or a player")
	}
	return Phrase(this, WordArgs(numbers, cards, players))
}

/**
 * The key of [word] in its card's `options` or `words`: the constant's name ("COINS"), after its enum's
 * name if that isn't the usual one, [usual] (`Choice` for options, `Words` for words): "First.COPPER", as
 * Count has two kinds of choice. `declaringJavaClass` is the enum's own class, even for a constant with a
 * body of its own, whose class is a subclass of it.
 */
fun wordKey(word: Enum<*>, usual: String = "Choice"): String {
	val group = word.declaringJavaClass.simpleName
	return if (group == usual) word.name else "$group.${word.name}"
}

/** The key of [word] in its card's `words`. */
fun wordKey(word: CardWord): String = wordKey(word as Enum<*>, "Words")

/**
 * What [choice]'s enum is declared in (Minion), if that's a card, Event, Landmark, Boon, Hex or State.
 * A Kotlin `object` is a Java class with a static `INSTANCE` field, holding the one instance.
 */
fun ownerOf(choice: Enum<*>): CardShaped? {
	val owner = choice.declaringJavaClass.enclosingClass ?: return null
	return runCatching { owner.getDeclaredField("INSTANCE").get(null) as? CardShaped }.getOrNull()
}

/** The card (or Event, Boon, ...) whose words [word] is. */
fun ownerOf(word: CardWord): CardShaped = ownerOf(word as Enum<*>) ?: error("$word isn't declared in a card")

/**
 * A placeholder, for a value the card gives ([WordArgs]):
 *  - a number: `{cards}` is the number, `{$coins}` the number as $ (the token `{$3}`), and `{cards:card}`
 *    the number with a noun after it, plural unless it's 1 ("1 card", "0 cards");
 *  - a card: `{card}` is its name;
 *  - a player: `{player}` is their name, or "you" for the player asked, and `{player:possessive}` "Bob's" or "your".
 * A placeholder at the start says "You" rather than "you". Its name starts with a small letter, so the
 * amounts' own tokens (`{$2}`, `{P}`, `{VP}`) aren't mistaken for one.
 */
private val PLACEHOLDER = Regex("""\{(\$?)([a-z]\w*)(?::(\w+))?}""")

/** [template] with its placeholders filled from [numbers]: "+{$coins}" with coins 3 is "+{$3}". */
fun fillWords(template: String, numbers: Map<String, Int>): String = fillWords(template, WordArgs(numbers))

/** [template] with its placeholders filled from [args], as [to] (the player asked) sees them, if anyone. */
fun fillWords(template: String, args: WordArgs, to: Player? = null): String = PLACEHOLDER.replace(template) { match ->
	val (dollar, name, modifier) = match.destructured
	val number = args.numbers[name]
	val card = args.cards[name]
	val player = args.players[name]
	val words = when {
		number != null && dollar.isNotEmpty() -> "{\$$number}"
		number != null && modifier.isNotEmpty() -> "$number ${if (number == 1) modifier else modifier + "s"}"
		number != null -> "$number"
		card != null -> card
		player != null && modifier == "possessive" -> if (player == to) "your" else "${player.name}'s"
		player != null -> if (player == to) "you" else player.name
		else -> error("Nothing fills {$name} in \"$template\"")
	}
	if (match.range.first == 0) words.replaceFirstChar { it.uppercase() } else words
}
/**
 * A token's plain-text form ([plainText]): `{$3}` as `$3`, `{P}` as `P`, `{D8}` as `8D`, `{VP}` as `VP`.
 * The engine words amounts the plain way everywhere ("+$3", for the console and the log files), and
 * `markup` makes tokens of them again where text leaves for a client.
 */
private val TOKEN = Regex("""\{(\$\d*|P|VP|D\d*)}""")

/** [text] with its tokens as plain text: "+{$2}" is "+$2". */
fun plainText(text: String): String = TOKEN.replace(text) { match ->
	val token = match.groupValues[1]
	if (token.startsWith("D") && token.length > 1) "${token.drop(1)}D" else token
}

/** The words for cards' choices and questions, read from the encyclopedia in the jar once, when first needed. */
internal object CardWords {
	/** Each entry's `options` and `words`, by its name. `by lazy` works the value out on first use, then keeps it. */
	private val sections: Map<String, Map<String, Map<String, String>>> by lazy {
		val text = CardWords::class.java.getResourceAsStream("/encyclopedia.json")?.use { it.readBytes().decodeToString() }
			?: error("The encyclopedia isn't in the jar: the build puts data/encyclopedia.json there")
		val entries = entriesIn(Json.parseToJsonElement(text))
		listOf("options", "words").associateWith { section ->
			buildMap {
				for (entry in entries) {
					val name = entry["name"]?.jsonPrimitive?.content ?: continue
					val words = entry[section]?.jsonObject ?: continue
					put(name, words.mapValues { it.value.jsonPrimitive.content })
				}
			}
		}
	}

	/** Every object with a name in [element], however deep: each set's arrays of entries, and those of its `removed`. */
	private fun entriesIn(element: JsonElement): List<JsonObject> = when (element) {
		is JsonArray -> element.flatMap(::entriesIn)
		is JsonObject -> if ("name" in element) listOf(element) else element.values.flatMap(::entriesIn)
		else -> emptyList()
	}

	private fun template(section: String, owner: CardShaped, key: String): String =
		sections.getValue(section)[owner.name]?.get(key)
			?: error("No words for ${owner.name}'s $key in the encyclopedia's $section: write them there")

	/** The label of [choice], with [numbers] filled in, as plain text. */
	fun label(choice: Enum<*>, numbers: Map<String, Int>): String {
		val owner = ownerOf(choice) ?: error("$choice isn't declared in a card")
		return plainText(fillWords(template("options", owner, wordKey(choice)), numbers))
	}

	/** [text] in words, as plain text, as [to] (the player asked) sees it, if anyone. */
	fun say(text: CardText, to: Player? = null): String =
		plainText(fillWords(template("words", ownerOf(text.word), wordKey(text.word)), text.args, to))
}
