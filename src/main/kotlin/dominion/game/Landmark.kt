package dominion.game

/**
 * A landscape card (Rules § I, "Events, Landmarks, …"): there's one of each, beside the kingdom,
 * for every player. An [Event] is bought; a [Landmark] gives VP. They're dealt with the kingdom,
 * shuffled in with its cards ([dominion.cli.buildKingdom]).
 *
 * A `sealed interface` can be implemented only in its own package and module, so these two are
 * all the kinds there are, and a `when` over them needs no `else`, as for a Java sealed interface.
 */
sealed interface Landscape {
	val name: String

	/**
	 * What it changes for the whole game when it's in the game: its "Setup:" (Tax, Aqueduct), and
	 * abilities it gives every player. As for a Kingdom pile ([KingdomPile.inGamesUsingThis]).
	 */
	val inGamesUsingThis: List<GameRule>
}

/**
 * A Landmark (Empires): always in effect, for every player, with nothing to buy (Rules § IV,
 * "Landmarks and Allies"). Some score at the end of the game ([victoryPoints]: Palace); the rest
 * give VP as things happen, from VP put on them at setup ([vpPerPlayer]: Arena) or moved there
 * from Supply piles (Aqueduct), through the abilities they give every player ([inGamesUsingThis]).
 * Its VP are in the game ([Game.vpOn]), since this, like a card definition, is an immutable
 * `object`.
 */
abstract class Landmark(override val name: String) : Landscape {
	/** "Setup: Put 6 VP here per player": the VP it starts with for each player in the game. */
	open val vpPerPlayer: Int get() = 0

	override val inGamesUsingThis: List<GameRule> get() = emptyList()

	/**
	 * "When scoring": the VP it gives the player whose cards these are, which can be fewer than
	 * none (Wall). Inside, `this` is that player's [ScoringScope]. None for one that doesn't score.
	 */
	open fun ScoringScope.victoryPoints(): Int = 0

	override fun toString() = name
}
