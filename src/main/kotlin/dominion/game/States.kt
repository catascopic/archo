package dominion.game

/**
 * A State (Nocturne): card-shaped, not a card, held in front of a player, whose ability applies to
 * them while they have it (Rules § IV, "States and Artifacts"). Most come from a common pool,
 * which never runs out; one of a kind ([unique]: Lost in the Woods) is taken from whoever has it.
 * Some are the two sides of one card (Deluded and Envious, Miserable and Twice Miserable): each
 * side is a State here, and flipping one over swaps it for the other ([PlayerScope.flipState]).
 *
 * Like a Landmark, each is an immutable `object`: who holds which, the game keeps, in each
 * player's [Player.states]. Its abilities are worked out from that each time the game looks
 * ([Game.abilitiesInEffect]), as a pile token's are, so they work exactly while it's held.
 */
abstract class State(override val name: String) : CardShaped {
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

// ---- Taking, returning and flipping States: extensions of PlayerScope ----

/** The States this player has. */
val PlayerScope.states: List<State> get() = player.states

/** Whether this player has [state]. */
fun PlayerScope.has(state: State): Boolean = state in player.states

/**
 * Takes [state]: from the pool, or for one of a kind (Lost in the Woods) from whoever has it.
 * Nothing if this player has it already.
 */
fun PlayerScope.takeState(state: State) {
	if (has(state)) return
	val from = if (state.unique) game.holderOf(state) else null
	from?.removeState(state)
	player.addState(state)
	game.record(GameEvent.StateTaken(player.id, state, from?.id))
}

/** Returns [state], if this player has it, to the pool (Deluded, Envious). Whether they had it. */
fun PlayerScope.returnState(state: State): Boolean {
	if (!player.removeState(state)) return false
	game.record(GameEvent.StateReturned(player.id, state))
	return true
}

/** Flips this player's [state] over, to its other side [to] (Miserable to Twice Miserable). */
fun PlayerScope.flipState(state: State, to: State) {
	require(has(state)) { "$player doesn't have $state" }
	player.replaceState(state, to)
	game.record(GameEvent.StateFlipped(player.id, state, to))
}
