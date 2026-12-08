package dominion.cli

/**
 * How the console prints amounts of $ and Potions, chosen with `--symbols`.
 *
 * Everything else writes them the plain-text Dominion way, "+$3" and "$4P": the engine, card code,
 * card summaries, the log and the tests. The console rewrites them as it prints, so the symbols are
 * only a display choice, and no code that makes text needs to know about them.
 */
enum class Symbols {
	/** As written: "+$3", "$4P". */
	PLAIN,

	/** The number first, then a coin, then a test tube for each Potion: "+3🪙", "4🪙🧪". */
	EMOJI;

	/** [text] with its amounts in these symbols. A `$` with no number ("+$ equal to its cost") is just the coin. */
	fun render(text: String): String = when (this) {
		PLAIN -> text
		// `replace` with a lambda works out each match's replacement from the match itself.
		// `groupValues[1]` is what the first pair of brackets in the pattern matched: the digits.
		EMOJI -> MONEY.replace(text) { "${it.groupValues[1]}🪙" + "🧪".repeat(it.groupValues[2].length) }
	}

	companion object {
		/**
		 * A `$`, its number if any, and a `P` for each Potion. `"""…"""` is a raw string, where a
		 * backslash is just a backslash, so the regular expression needs no escaping for Kotlin:
		 * `\$` is the regex's own escape for a literal `$`.
		 */
		private val MONEY = Regex("""\$(\d*)(P*)""")

		/** The symbols named on the command line: `plain` or `emoji`, ignoring case. */
		fun named(word: String?): Symbols = entries.firstOrNull { it.name.equals(word, ignoreCase = true) }
			?: throw IllegalArgumentException("--symbols needs plain or emoji.")
	}
}
