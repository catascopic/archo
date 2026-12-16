package dominion.remote

/*
 * The inline markup in the text the server sends (protocol 18): an amount is a token in braces,
 * which a client shows as it likes, with its own symbols, and which can't be mistaken for words.
 *
 *     {$3}   $3, or {$} for the bare $ of "+$ equal to its cost"
 *     {P}    a Potion (one for each: "$4P" is {$4}{P})
 *     {D8}   8 Debt
 *     {D}    the Debt token itself, and {VP} a Victory point: not made by [markup], but in the
 *            encyclopedia's text, which has tokens too
 *
 * Everywhere else the engine writes amounts the plain-text Dominion way ("+$3", "$4P", "8D"), since
 * the console, the log files and the tests read text, so [markup] turns that into tokens once, where
 * text leaves for a client. A client shows a token it doesn't know as it is.
 */

/**
 * A `$`, its number if any, and a `P` for each Potion. `"""…"""` is a raw string, where a backslash
 * is just a backslash, so the regular expression needs no escaping for Kotlin: `\$` is the regex's
 * own escape for a literal `$`. `(?<!\{)` is a look-behind: not after a `{`, so a token already
 * made isn't made again.
 */
private val MONEY = Regex("""(?<!\{)\$(\d*)(P*)""")

/** An amount of Debt in a cost: a number and a `D`, as a word of its own, so "4 Debt" is left as it is. */
private val DEBT = Regex("""\b(\d+)D\b""")

/** [text] with its amounts as tokens: "+$3" as "+{$3}", "$4P" as "{$4}{P}", "$4 3D" as "{$4} {D3}". */
internal fun markup(text: String): String {
	// `replace` with a lambda works out each match's replacement from the match itself; in a Kotlin
	// string `\$` is a plain `$`, since a bare one starts a template.
	val money = MONEY.replace(text) { "{\$${it.groupValues[1]}}" + "{P}".repeat(it.groupValues[2].length) }
	return DEBT.replace(money) { "{D${it.groupValues[1]}}" }
}
