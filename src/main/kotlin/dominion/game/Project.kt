package dominion.game

/**
 * A Project (Renaissance): a landscape card bought in the Buy phase instead of a card, with a Buy
 * and $, as an Event is (Rules § IV, "Events and Projects"). Buying it puts one of the buyer's
 * cubes on it, which stays there for the rest of the game, and its ability works for every
 * player with a cube on it: its owners. Each player has 2 cubes ([CUBES_PER_PLAYER]), and can't
 * buy the same Project twice. Nothing changes a Project's cost (not Bridge).
 *
 * Like an Event, each is an immutable `object`. Who has a cube on which, the game keeps
 * ([Game.ownersOf]), and the abilities are worked out from that each time the game looks
 * ([Game.abilitiesInEffect]), as a State's are.
 */
abstract class Project(override val name: String, coins: Int) : Landscape {
	/** What it costs: only ever $. */
	val cost: Cost = Cost(coins)

	/**
	 * The abilities it gives each of its owners, said as a State's are ([State.whileHeld]):
	 * inside, `this` is an [OngoingScope] whose player is the owner. They're worked out afresh
	 * each time the game looks, so one can be said only sometimes (Canal: `if (isYourTurn())`);
	 * a trigger said only sometimes goes after the others of its kind ([SameAbility]).
	 */
	open fun OngoingScope.forOwners() {}

	override val inGamesUsingThis: List<GameRule> get() = emptyList()

	override fun toString() = name

	companion object {
		/** How many Projects each player can buy in a game: they have 2 cubes, and never get one back. */
		const val CUBES_PER_PLAYER = 2
	}
}
