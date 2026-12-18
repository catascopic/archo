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
 * a number that the card gives as it asks (`{n}`: [fillWords]).
 */
interface WordedChoice

/**
 * Words a card adds to a question, with what fills their placeholders: a [CardWord] alone, or one
 * given values with [about] (Pixie's "to receive {card} twice", with the Boon). They're in the
 * encyclopedia entry of their [owner] (the card, or an Event, a Boon...), under `words`, at [key].
 */
interface CardText {
	val owner: CardShaped
	val key: String
	val args: WordArgs
}

/**
 * One of a card's own words for its questions (an enum in the card, `enum class Words : CardWord`),
 * worded by its encyclopedia entry under `words`: `"FOR_ACTION": "for +1 Action"`. It's a [CardText]
 * with nothing to fill in. An interface's property can have a getter of its own, as here, which a class
 * that implements it can keep, as Java's default methods are kept.
 */
interface CardWord : CardText {
	override val owner: CardShaped get() = ownerOf(this)
	override val key: String get() = wordKey(this)
	override val args: WordArgs get() = WordArgs()
}

/**
 * What fills a text's placeholders. There are three, the same for every card, so no card names its own:
 * [card] (a card's name, or a Boon's, a Way's...), [player] (worded as the question's player sees them:
 * "you", "your") and a number, [n]. No card's words have needed two of one kind.
 */
data class WordArgs(val card: String? = null, val player: Player? = null, val n: Int? = null)

private class FilledWord(word: CardWord, override val args: WordArgs) : CardText {
	override val owner = word.owner
	override val key = word.key
}

/**
 * [this] word with what fills its placeholders: [card], [player] and [n] ([WordArgs]). They're named
 * arguments, so a call says which is which: `Words.WHO_GAINS.about(card = discarded, player = player)`.
 */
fun CardWord.about(card: CardShaped? = null, player: Player? = null, n: Int? = null): CardText =
	FilledWord(this, WordArgs(card?.name, player, n))

/** [this] word about a [Card] (a copy of one, which isn't [CardShaped] as its definition is): see the other [about]. */
fun CardWord.about(card: Card, player: Player? = null, n: Int? = null): CardText = about(card.def, player, n)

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
 *  - the number: `{n}` is the number, `{$n}` the number as $ (the token `{$3}`), and `{n:card}` the
 *    number with a noun after it, plural unless it's 1 ("1 card", "0 cards");
 *  - the card: `{card}` is its name;
 *  - the player: `{player}` is their name, or "you" for the player asked, and `{player:possessive}` "Bob's" or "your".
 * A placeholder at the start says "You" rather than "you". Its name starts with a small letter, so the
 * amounts' own tokens (`{$2}`, `{P}`, `{VP}`) aren't mistaken for one.
 */
private val PLACEHOLDER = Regex("""\{(\$?)([a-z]\w*)(?::(\w+))?}""")

/** [template] with its placeholders filled from [args], as [to] (the player asked) sees them, if anyone. */
fun fillWords(template: String, args: WordArgs, to: Player? = null): String = PLACEHOLDER.replace(template) { match ->
	val (dollar, name, modifier) = match.destructured
	fun missing(): Nothing = error("Nothing fills {$name} in \"$template\"")
	val words = when (name) {
		"n" -> {
			val n = args.n ?: missing()
			when {
				dollar.isNotEmpty() -> "{\$$n}"
				modifier.isNotEmpty() -> "$n ${if (n == 1) modifier else modifier + "s"}"
				else -> "$n"
			}
		}
		"card" -> args.card ?: missing()
		"player" -> {
			val player = args.player ?: missing()
			when {
				modifier == "possessive" -> if (player == to) "your" else "${player.name}'s"
				else -> if (player == to) "you" else player.name
			}
		}
		else -> error("{$name} in \"$template\" isn't a placeholder: they're {card}, {player} and {n}")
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

	/** The label of [choice], with the number [n] filled in, if it has one, as plain text. */
	fun label(choice: Enum<*>, n: Int? = null): String {
		val owner = ownerOf(choice) ?: error("$choice isn't declared in a card")
		return plainText(fillWords(template("options", owner, wordKey(choice)), WordArgs(n = n)))
	}

	/** [text] in words, as plain text, as [to] (the player asked) sees it, if anyone. */
	fun say(text: CardText, to: Player? = null): String =
		plainText(fillWords(template("words", text.owner, text.key), text.args, to))
}
