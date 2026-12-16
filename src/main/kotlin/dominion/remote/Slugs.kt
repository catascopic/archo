package dominion.remote

/**
 * A card's slug: its name as a stable, plain key for a client to look things up by, such as the
 * file name of its art, or its own text (protocol 20). Lowercase letters and digits, with `_`
 * between words: "Council Room" is `council_room`, "King's Castle" is `kings_castle`, "Ill-Gotten
 * Gains" is `ill_gotten_gains`. Cards, Events and Landmarks all have one, made from the name.
 * It names a card in the welcome (each [CardInfo]), and a card in a view or a question carries it
 * too, so a client needn't look the name up.
 *
 * A name that's changed (an erratum) would change its slug, so a client that keeps art by slug
 * would lose it; if that happens, the card keeps its old name here. None has, so far.
 */
fun slugOf(name: String): String =
	// `replace` with a regex replaces each run of anything that isn't a letter or digit with one `_`;
	// the apostrophes go first, so "King's" is one word, not two.
	name.lowercase().replace(Regex("""['’]"""), "").replace(Regex("""[^a-z0-9]+"""), "_").trim('_')
