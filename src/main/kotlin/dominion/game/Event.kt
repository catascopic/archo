package dominion.game

/**
 * An Event (Adventures, later Empires and Menagerie): bought in the Buy phase instead of a card,
 * with a Buy and $, for what it does then: its [effect] ability. It isn't a card, though it's
 * printed on one: there are no copies, no pile, and nothing can gain, move or play it. Rules §
 * IV, "Events and Projects".
 *
 * Not to be confused with a [GameEvent], an entry in the game's log ([Game.log]).
 *
 * Like a [CardDef], each is an `object`, immutable, and its ability runs in a scope it's handed
 * ([EventScope]), so nothing here points back at the game.
 */
abstract class Event(
	override val name: String,
	/** The $ in its cost. */
	coins: Int,
	/** How often it may be bought, if the Event says ("Once per turn"). */
	val limit: Limit = Limit.NONE,
	/** The Debt in its cost (Empires: Annex costs 8 Debt, Wedding $4 and 3 Debt). */
	debt: Int = 0,
) : Landscape {
	/**
	 * What it costs. Nothing changes an Event's cost (not Bridge: it changes what cards cost), so
	 * this is what's paid. Never a Potion.
	 */
	val cost: Cost = Cost(coins, debt = debt)

	/**
	 * How often an Event may be bought: as often as there are Buys, or once per turn (Alms), or
	 * once per game by each player (Menagerie's Seize the Day). An `enum class` is like Java's
	 * enum: these three objects are all there are.
	 */
	enum class Limit { NONE, ONCE_PER_TURN, ONCE_PER_GAME }

	/** What buying it does. Inside, `this` is the buyer's [EventScope]. */
	abstract suspend fun EventScope.effect()

	override val inGamesUsingThis: List<GameRule> get() = emptyList()

	override fun toString() = name
}

/**
 * What an Event's ability runs inside: the buyer's [PlayerScope], plus the turn's counters and
 * ways to set up abilities that last, as a [Play] has, for abilities that are no card's. Each is
 * called by [event]'s name, which is how the status shows it ("This turn: … (Travelling Fair)").
 */
class EventScope internal constructor(
	override val turn: Turn,
	val event: Event,
) : PlayerScope(turn.game, turn.player) {

	// The turn's counters, read-only here, as in a play.
	val buys: Int get() = turn.buys
	val coins: Int get() = turn.coins

	/** Sets up ongoing abilities that last for the rest of this turn (Travelling Fair, Expedition). */
	fun thisTurn(setUp: OngoingScope.() -> Unit) = abilitiesLasting(Lifetime.ThisTurn).setUp()

	/**
	 * Sets up ongoing abilities that work only during [extraTurn], from [takeExtraTurn] (Mission:
	 * no cards can be bought then). See [Play.during].
	 */
	fun during(extraTurn: ExtraTurn, setUp: OngoingScope.() -> Unit) = abilitiesLasting(Lifetime.DuringTurn(extraTurn)).setUp()

	/**
	 * At the start of your next turn, you do [effect]; with [first], before anything else that
	 * happens then, Durations included (Donate). Inside [effect], use only its receiver, so the
	 * kept lambda doesn't keep this scope (see [Ability]).
	 */
	fun atStartOfNextTurn(first: Boolean = false, effect: suspend TriggerScope.() -> Unit) {
		setUp(Lifetime.Unlimited, AtStartOfNextTurn(first, effect))
	}

	/** [taker] takes an extra turn after this one, if [condition] still holds then (Mission). See [Play.takeExtraTurn]. */
	fun takeExtraTurn(taker: Player, condition: Game.(taker: Player) -> Boolean = { true }): ExtraTurn =
		ExtraTurn(setUp(Lifetime.Unlimited, AfterTurn(taker, condition)), taker)

	private fun abilitiesLasting(lifetime: Lifetime) =
		OngoingScope(game, player, lifetime) { does, about, _ -> setUp(lifetime, does, about) }

	private fun setUp(lifetime: Lifetime, does: Behavior, about: CardText? = null): Ability =
		Ability(player, source = null, lifetime, does, setUpIn = turn.number, about = about, name = event.name, asker = event)
			.also { game.abilities.add(it) }
}

/** What the Buy phase offers: [cards] from the Supply, and [events] and [projects] that can be bought now. See [Decider.chooseBuy]. */
data class BuyChoice(val prompt: String, val cards: List<Card>, val events: List<Event>, val projects: List<Project> = emptyList()) {
	/** Whether there's nothing to buy. */
	val isEmpty: Boolean get() = cards.isEmpty() && events.isEmpty() && projects.isEmpty()
}

/**
 * What a player buys: a card, an Event or a Project. A `sealed interface` lists every kind there is, like a
 * Java sealed interface, so a `when` over it needs no `else`.
 */
sealed interface Purchase {
	data class OfCard(val card: Card) : Purchase

	data class OfEvent(val event: Event) : Purchase

	data class OfProject(val project: Project) : Purchase
}
