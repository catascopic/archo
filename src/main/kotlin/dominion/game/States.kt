package dominion.game

/**
 * A State (Nocturne): card-shaped, not a card, held in front of a player, whose ability applies to
 * them while they have it (Rules § IV, "States and Artifacts"). Most come from a common pool,
 * which never runs out; one of a kind ([unique]: Lost in the Woods) is taken from whoever has it.
 * Some are the two sides of one card (Deluded and Envious, Miserable and Twice Miserable): each
 * side is a State here, and flipping one over swaps it for the other ([PlayerScope.flipState]).
 *
 * Like a Landmark, each is an immutable `object`: who holds which, the game keeps, in each
 * player's [HeldStates]. Its abilities are worked out from that each time the game looks
 * ([Game.abilitiesInEffect]), as a pile token's are, so they work exactly while it's held.
 */
abstract class State(val name: String) {
	/** Whether there's only one, taken from whoever has it (Lost in the Woods), rather than from the pool. */
	open val unique: Boolean get() = false

	/** What it's worth when scoring, to whoever has it then (Miserable: −2). */
	open val victoryPoints: Int get() = 0

	/**
	 * The abilities it gives whoever has it, said as a play's are: inside, `this` is an
	 * [OngoingScope] whose player is the holder. The lambdas said here are kept only while they
	 * work, but should still use only their own receiver (see [Ability]).
	 */
	open fun OngoingScope.whileHeld() {}

	override fun toString() = name
}

/** The States [held] by one player, in the order taken: a player [Extension]. */
class HeldStates : Extension {
	val held: List<State>
		field = mutableListOf<State>()

	internal fun add(state: State) {
		held += state
	}

	internal fun remove(state: State): Boolean = held.remove(state)

	internal fun replace(old: State, new: State) {
		held[held.indexOf(old)] = new
	}
}
