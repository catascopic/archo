package dominion.cli

/**
 * How the console prints amounts of $, Potions and Debt, chosen with `--symbols`.
 *
 * Everything else writes them the plain-text Dominion way, "+$3", "$4P" and "8D": the engine, card code,
 * card summaries, the log and the tests. The console rewrites them as it prints, so the symbols are
 * only a display choice, and no code that makes text needs to know about them.
 */
enum class Symbols {
	/** As written: "+$3", "$4P", "$4 3D". */
	PLAIN,

	/**
	 * The number first, then a coin, then a test tube for each Potion: "+3🪙", "4🪙🧪". Debt is its
	 * number and a stop sign, which looks most like the Debt token: "4🪙 3🛑".
	 */
	EMOJI;

	/** [text] with its amounts in these symbols. A `$` with no number ("+$ equal to its cost") is just the coin. */
	fun render(text: String): String = when (this) {
		PLAIN -> text
		// `replace` with a lambda works out each match's replacement from the match itself.
		// `groupValues[1]` is what the first pair of brackets in the pattern matched: the digits.
		EMOJI -> MONEY.replace(text) { "${it.groupValues[1]}🪙" + "🧪".repeat(it.groupValues[2].length) }
			.replace(DEBT, "\$1🛑") // `\$` is a plain $ here, not the start of a string template
	}

	companion object {
		/**
		 * A `$`, its number if any, and a `P` for each Potion. `"""…"""` is a raw string, where a
		 * backslash is just a backslash, so the regular expression needs no escaping for Kotlin:
		 * `\$` is the regex's own escape for a literal `$`.
		 */
		private val MONEY = Regex("""\$(\d*)(P*)""")

		/**
		 * An amount of Debt in a cost: a number and a `D`, as a word of its own (`\b` is a word's
		 * edge), so "4 Debt" in the log is left as it is. In the replacement, `$1` is the number.
		 */
		private val DEBT = Regex("""\b(\d+)D\b""")

		/** The symbols named on the command line: `plain` or `emoji`, ignoring case. */
		fun named(word: String?): Symbols = entries.firstOrNull { it.name.equals(word, ignoreCase = true) }
			?: throw IllegalArgumentException("--symbols needs plain or emoji.")
	}
}
