package dominion.game

/**
 * A kind of data a card keeps in the game, beyond what the engine itself tracks: War Chest's
 * names this turn. The key object itself is what identifies the data, so only code that can see
 * a card's key can reach its data: a card declares its own key as a `val` on itself (private,
 * unless tests or bots need to read it). [initial] makes the value the first time it's asked for.
 *
 * [show] describes the value for players to see (the console's status and Supply listing), or
 * returns null to show nothing (no tokens); leave it out for data players don't see.
 *
 * Values must be plain data (cards, card definitions, numbers, ids), never a scope or a [Turn]:
 * nothing in the game may point back at it (see `assertNothingPointsBack`).
 */
class Extension<T>(
	private val name: String,
	internal val show: ((T) -> String?)? = null,
	internal val initial: () -> T,
) {
	override fun toString() = name
}

/**
 * The data cards keep in one place: a turn's ([TurnState.extensions], which ends with the turn),
 * a player's ([PlayerState.extensions]), a Supply pile's ([SupplyPile.extensions]), or the whole
 * game's ([Game.extensions]). Read and written by key: `turn.extensions[namedThisTurn] += card`.
 */
class Extensions internal constructor() {
	private val values = LinkedHashMap<Extension<*>, Any?>() // in the order first used, for [shown]

	/** The value for [key], made with its [Extension.initial] if there isn't one yet. */
	@Suppress("UNCHECKED_CAST") // only [set] and [get] store values, and each stores a T under an Extension<T>
	operator fun <T> get(key: Extension<T>): T = values.getOrPut(key) { key.initial() } as T

	/** Replaces the value for [key], for data that's replaced rather than changed (a count). */
	operator fun <T> set(key: Extension<T>, value: T) {
		values[key] = value
	}

	/** What players can see of this bag: each value whose key has a [Extension.show], in the order they were first used. */
	fun shown(): List<String> = values.entries.mapNotNull { (key, value) -> describe(key, value) }

	@Suppress("UNCHECKED_CAST") // as in [get]
	private fun <T> describe(key: Extension<T>, value: Any?): String? = key.show?.invoke(value as T)

	override fun toString() = values.toString()
}
