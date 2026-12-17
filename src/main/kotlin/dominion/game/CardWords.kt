package dominion.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * The words of cards' own that aren't in their code but in the encyclopedia (`data/encyclopedia.json`,
 * which the build puts in the jar), where the server and every client read the same ones: so far, the
 * labels of a card's choices. See "Cards' own words are in the encyclopedia" in IDEAS.md.
 */

/**
 * An enum of a card's own choices (Minion's `Choice`), whose constants are worded by the card's entry
 * in the encyclopedia, under `options`, rather than in the code: `"COINS": "+{$2}"`. A label can have
 * numbers that the card gives as it asks ([fillWords]).
 */
interface WordedChoice

/**
 * The key of [choice] in its card's `options`: the constant's name ("COINS"), after its enum's name
 * if that isn't `Choice` ("First.COPPER": Count has two). `declaringJavaClass` is the enum's own class,
 * even for a constant with a body of its own, whose class is a subclass of it.
 */
fun wordKey(choice: Enum<*>): String {
	val group = choice.declaringJavaClass.simpleName
	return if (group == "Choice") choice.name else "$group.${choice.name}"
}

/**
 * What [choice]'s enum is declared in (Minion), if that's a card, Event, Landmark, Boon, Hex or State.
 * A Kotlin `object` is a Java class with a static `INSTANCE` field, holding the one instance.
 */
fun ownerOf(choice: Enum<*>): CardShaped? {
	val owner = choice.declaringJavaClass.enclosingClass ?: return null
	return runCatching { owner.getDeclaredField("INSTANCE").get(null) as? CardShaped }.getOrNull()
}

/**
 * A placeholder in a label, for a number the card gives: `{cards}` is the number, `{$coins}` the
 * number as $ (the token `{$3}`), and `{cards:card}` the number with a noun after it, plural unless
 * it's 1 ("1 card", "0 cards"). Its name starts with a small letter, so the amounts' own tokens
 * (`{$2}`, `{P}`, `{VP}`) aren't mistaken for one.
 */
private val PLACEHOLDER = Regex("""\{(\$?)([a-z]\w*)(?::(\w+))?}""")

/** [template] with its placeholders filled from [numbers]: "+{$coins}" with coins 3 is "+{$3}". */
fun fillWords(template: String, numbers: Map<String, Int>): String = PLACEHOLDER.replace(template) { match ->
	val (dollar, name, noun) = match.destructured
	val number = numbers[name] ?: error("No number \"$name\" for \"$template\"")
	when {
		dollar.isNotEmpty() -> "{\$$number}"
		noun.isNotEmpty() -> "$number ${if (number == 1) noun else noun + "s"}"
		else -> "$number"
	}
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

/** The words for cards' choices, read from the encyclopedia in the jar once, when first needed. */
internal object CardWords {
	/** Each entry's `options`, by its name. `by lazy` works the value out on first use, then keeps it. */
	private val options: Map<String, Map<String, String>> by lazy {
		val text = CardWords::class.java.getResourceAsStream("/encyclopedia.json")?.use { it.readBytes().decodeToString() }
			?: error("The encyclopedia isn't in the jar: the build puts data/encyclopedia.json there")
		buildMap {
			for (entry in entriesIn(Json.parseToJsonElement(text))) {
				val name = entry["name"]?.jsonPrimitive?.content ?: continue
				val words = entry["options"]?.jsonObject ?: continue
				put(name, words.mapValues { it.value.jsonPrimitive.content })
			}
		}
	}

	/** Every object with a name in [element], however deep: each set's arrays of entries, and those of its `removed`. */
	private fun entriesIn(element: JsonElement): List<JsonObject> = when (element) {
		is JsonArray -> element.flatMap(::entriesIn)
		is JsonObject -> if ("name" in element) listOf(element) else element.values.flatMap(::entriesIn)
		else -> emptyList()
	}

	/** The label of [choice], with [numbers] filled in, as plain text. */
	fun label(choice: Enum<*>, numbers: Map<String, Int>): String {
		val owner = ownerOf(choice) ?: error("$choice isn't declared in a card")
		val template = options[owner.name]?.get(wordKey(choice))
			?: error("No words for ${owner.name}'s ${wordKey(choice)} in the encyclopedia: write them there")
		return plainText(fillWords(template, numbers))
	}
}
