package dominion.game

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * The words of cards' own that aren't in their code but in the phrasebook (`src/main/resources/phrasebook.json`, which
 * the build puts in the jar, where the server reads it): the labels of a card's choices (`options`), and
 * the phrases it adds to its questions (`phrases`): a prompt of its own, a suffix, a `where` clause. The
 * server words every question itself, in rich text (below), so no client reads the phrasebook.
 */

/**
 * An enum of a card's own choices (Minion's `Choice`), whose constants are worded by the card's entry
 * in the phrasebook, under `options`, rather than in the code: `"COINS": "+{$2}"`. A label can have
 * a number that the card gives as it asks (`{n}`: [fillWords]).
 */
interface WordedChoice

/**
 * Words a card adds to a question, with what fills their placeholders: a [CardPhrase] alone, or one
 * given values with [about] (Pixie's "to receive {card} twice", with the Boon). They're in the
 * phrasebook entry of their [owner] (the card, or an Event, a Boon...), under `phrases`, at [key].
 */
interface CardText {
	val owner: CardShaped
	val key: String
	val args: WordArgs
}

/**
 * One of a card's own phrases for its questions (an enum in the card, `enum class Phrases : CardPhrase`),
 * worded by its phrasebook entry under `phrases`: `"FOR_ACTION": "for +1 Action"`. It's a [CardText]
 * with nothing to fill in. An interface's property can have a getter of its own, as here, which a class
 * that implements it can keep, as Java's default methods are kept.
 */
interface CardPhrase : CardText {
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

private class FilledWord(word: CardPhrase, override val args: WordArgs) : CardText {
	override val owner = word.owner
	override val key = word.key
}

/**
 * [this] word with what fills its placeholders: [card], [player] and [n] ([WordArgs]). They're named
 * arguments, so a call says which is which: `Phrases.WHO_GAINS.about(card = discarded, player = player)`.
 */
fun CardPhrase.about(card: CardShaped? = null, player: Player? = null, n: Int? = null): CardText =
	FilledWord(this, WordArgs(card?.name, player, n))

/** [this] word about a Supply [pile], by its name, which fills `{card}` (Obelisk's chosen pile): see the other [about]. */
fun CardPhrase.about(pile: SupplyPile, player: Player? = null, n: Int? = null): CardText = FilledWord(this, WordArgs(pile.name, player, n))

/** [this] word about a [Card] (a copy of one, which isn't [CardShaped] as its definition is): see the other [about]. */
fun CardPhrase.about(card: Card, player: Player? = null, n: Int? = null): CardText = about(card.def, player, n)

/**
 * The key of [word] in its card's `options` or `phrases`: the constant's name ("COINS"), after its enum's
 * name if that isn't the usual one, [usual] (`Choice` for options, `Phrases` for phrases): "First.COPPER", as
 * Count has two kinds of choice. `declaringJavaClass` is the enum's own class, even for a constant with a
 * body of its own, whose class is a subclass of it.
 */
fun wordKey(word: Enum<*>, usual: String = "Choice"): String {
	val group = word.declaringJavaClass.simpleName
	return if (group == usual) word.name else "$group.${word.name}"
}

/** The key of [word] in its card's `phrases`. */
fun wordKey(word: CardPhrase): String = wordKey(word as Enum<*>, "Phrases")

/**
 * What [choice]'s enum is declared in (Minion), if that's a card, Event, Landmark, Boon, Hex or State.
 * A Kotlin `object` is a Java class with a static `INSTANCE` field, holding the one instance.
 */
fun ownerOf(choice: Enum<*>): CardShaped? {
	val owner = choice.declaringJavaClass.enclosingClass ?: return null
	return runCatching { owner.getDeclaredField("INSTANCE").get(null) as? CardShaped }.getOrNull()
}

/** The card (or Event, Boon, ...) whose words [word] is. */
fun ownerOf(word: CardPhrase): CardShaped = ownerOf(word as Enum<*>) ?: error("$word isn't declared in a card")

/*
 * Rich text: what the server sends a client to show (prompts, option labels), plain text but for tokens in
 * braces, which say what's there for the client to show its own way:
 *  - an amount: `{$3}`, `{P}`, `{D8}`, `{VP}` ("1{VP}"), made from the engine's plain "$3" where text leaves for a
 *    client (`markup`), so the engine's own words keep them plain;
 *  - a thing, by kind and value: `{card:Gold}` (a card's name, or a Boon's, an Event's, a pile's...) and
 *    `{player:1}` (a player, by seat).
 * A player filled into a card's words (the phrasebook's `{player}`) is always a token, even the player a question
 * is for, which a client shows its own way: so "{player:1} gains a Curse" reads the same to everyone, with no verb
 * to agree with a "you". The engine's own prompts, whose grammar is in Kotlin, still say "you" and "your" to the
 * player asked ([calledBy], [possessiveFor]): "from your hand", "Bob revealed".
 */

/** A card (or a Boon, an Event, a pile...) by [name], in rich text: `{card:Gold}`. */
fun cardToken(name: String) = "{card:$name}"

/** [card] in rich text: `{card:Gold}`. */
val CardShaped.token: String get() = cardToken(name)

/** [card] in rich text, by its name. */
val Card.token: String get() = def.token

/** [player] in rich text, by seat: `{player:1}`. */
val Player.token: String get() = "{player:${id.index}}"

/** Whose, in rich text: `{player:1}'s`. */
val Player.possessive: String get() = "$token's"

/** [this] player in the engine's own prompt to [asked]: "you" to them, otherwise their token. Not for a card's words. */
fun Player.calledBy(asked: Player): String = if (this == asked) "you" else token

/** Whose, in the engine's own prompt to [asked]: "your" to them, otherwise `{player:1}'s`. Not for a card's words. */
fun Player.possessiveFor(asked: Player): String = if (this == asked) "your" else possessive

/**
 * A placeholder in a card's words (in the phrasebook), filled with what the card gives ([WordArgs]). There are
 * three, the same for every card, with a form after a `|`:
 *  - the number: `{n}` is the number, `{$n}` the number as $ (the token `{$3}`), and `{n|card}` the number with a
 *    noun after it, plural unless it's 1 ("1 card", "0 cards"; "{n|Coin token}", "2 Coin tokens");
 *  - the card: `{card}` is its name, as a token (`{card:Gold}`);
 *  - the player: `{player}` is their token (`{player:1}`), and `{player|poss}` `{player:1}'s`.
 * A card's name written into the words is
 * already a token, `{card:Gold}`, which has a value and so isn't a placeholder; nor are the amounts' tokens.
 */
private val PLACEHOLDER = Regex("""\{(\$?)([a-z]+)(?:\|([\w ]+))?}""")

/** [template] with its placeholders filled from [args], in rich text. */
fun fillWords(template: String, args: WordArgs): String = PLACEHOLDER.replace(template) { match ->
	val (dollar, name, form) = match.destructured
	fun missing(): Nothing = error("Nothing fills {$name} in \"$template\"")
	when (name) {
		"n" -> {
			val n = args.n ?: missing()
			when {
				dollar.isNotEmpty() -> "{\$$n}"
				form.isNotEmpty() -> "$n ${if (n == 1) form else form + "s"}"
				else -> "$n"
			}
		}
		"card" -> cardToken(args.card ?: missing())
		"player" -> {
			val player = args.player ?: missing()
			if (form == "poss") player.possessive else player.token
		}
		else -> error("{$name} in \"$template\" isn't a placeholder: they're {card}, {player} and {n}")
	}
}

/** A thing's token in rich text: `{card:Gold}`, `{player:1}`. */
private val THING = Regex("""\{(card|player):([^}]*)}""")

/** [text] (rich text) with its things' tokens as plain words: a card's name, and a player's ([nameOf] their seat). */
fun readable(text: String, nameOf: (Int) -> String): String = THING.replace(text) { match ->
	val (kind, value) = match.destructured
	if (kind == "card") value else value.toIntOrNull()?.let(nameOf) ?: value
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

/** The phrasebook: the words for cards' choices and questions, read from the jar once, when first needed. */
internal object Phrasebook {
	/** Each entry's `options` and `phrases`, by its name. `by lazy` works the value out on first use, then keeps it. */
	private val sections: Map<String, Map<String, Map<String, String>>> by lazy {
		val text = Phrasebook::class.java.getResourceAsStream("/phrasebook.json")?.use { it.readBytes().decodeToString() }
			?: error("The phrasebook isn't in the jar: the build puts src/main/resources/phrasebook.json there")
		val entries = Json.parseToJsonElement(text).jsonObject
		listOf("options", "phrases").associateWith { section ->
			entries.mapNotNull { (name, entry) ->
				entry.jsonObject[section]?.jsonObject?.let { words -> name to words.mapValues { it.value.jsonPrimitive.content } }
			}.toMap()
		}
	}

	private fun template(section: String, owner: CardShaped, key: String): String =
		sections.getValue(section)[owner.name]?.get(key)
			?: error("No words for ${owner.name}'s $key in the phrasebook's $section: write them there")

	/** The label of [choice], with the number [n] filled in, if it has one, in rich text (amounts plain). */
	fun label(choice: Enum<*>, n: Int? = null): String {
		val owner = ownerOf(choice) ?: error("$choice isn't declared in a card")
		return plainText(fillWords(template("options", owner, wordKey(choice)), WordArgs(n = n)))
	}

	/** [text] in words, in rich text (amounts plain). */
	fun say(text: CardText): String =
		plainText(fillWords(template("phrases", text.owner, text.key), text.args))
}

/** [this] in words, in rich text (amounts plain), from the phrasebook: what card code shows (an Extension's lines). */
fun CardText.inWords(): String = Phrasebook.say(this)
