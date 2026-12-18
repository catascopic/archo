package dominion.game

import kotlin.reflect.KClass
import kotlin.reflect.cast

/**
 * A kind of data a card keeps in the game, beyond what the engine itself tracks: War Chest's
 * names this turn ([dominion.cards.WarChest.BlockedCards]), Embargo tokens on a pile. Each kind is
 * a class of its own, nested in its card, and the class is also its key: a bag of them
 * ([Extensions]) holds at most one of each.
 *
 * Its values must be plain data (cards, card definitions, numbers, ids), never a scope or a
 * [Turn]: nothing in the game may point back at it (see `assertNothingPointsBack`).
 */
interface Extension {
	/**
	 * What players see of it (the status and the Supply listing), a line each, in rich text (`{card:Gold}`): card
	 * code's in its own words (`Phrases.X.about(...).inWords()`). By default nothing, for data players don't see.
	 */
	fun shown(): List<String> = emptyList()
}

/**
 * The data cards keep in one place: a turn's ([TurnRecord.extensions], which ends with the turn),
 * a player's ([Player.extensions]), a Supply pile's ([SupplyPile.extensions]), or the whole
 * game's ([Game.extensions]). Read and written by type: `turn.extensions.getOrPut(::BlockedCards)`
 * in War Chest, `turn.extensions.getOrPut(WarChest::BlockedCards)` outside it.
 */
class Extensions internal constructor() {
	private val values = LinkedHashMap<KClass<out Extension>, Extension>() // in the order first used, for [shown]

	/**
	 * The [T] in this bag, made with [create] the first time it's asked for. [create] is usually
	 * the class's constructor, as a function reference (`Embargo::Tokens`), which also tells Kotlin
	 * what [T] is.
	 *
	 * `reified` keeps [T] known at runtime, which a type parameter usually isn't, so `T::class`
	 * (Kotlin's `.class`) can be the key. Only an `inline` function can have one: its body is
	 * copied into each call, where [T] is known. That's also why the lookup it calls must be
	 * reachable from other code (`@PublishedApi`), though it's internal; and `noinline` keeps
	 * [create] a value that can be passed on, rather than copied in too.
	 */
	inline fun <reified T : Extension> getOrPut(noinline create: () -> T): T = getOrPut(T::class, create)

	/**
	 * See the other [getOrPut]. `cast` checks the value really is a [T], so no unchecked cast is
	 * needed: a value is only ever stored under its own class.
	 */
	@PublishedApi
	internal fun <T : Extension> getOrPut(type: KClass<T>, create: () -> T): T = type.cast(values.getOrPut(type, create))

	/**
	 * The [T] in this bag, or null if nothing has put one there: for reading without adding one
	 * (whether a pile has Embargo tokens, while working out abilities). `get<Embargo.Tokens>()`:
	 * with no constructor to pass, the type goes in the angle brackets.
	 */
	inline fun <reified T : Extension> get(): T? = get(T::class)

	/** See the other [get]. `?.let` casts only when there's a value. */
	@PublishedApi
	internal fun <T : Extension> get(type: KClass<T>): T? = values[type]?.let(type::cast)

	/** What players can see of this bag: what each value shows, in the order they were first used. */
	fun shown(): List<String> = values.values.flatMap { it.shown() }

	override fun toString() = values.values.toString()
}
