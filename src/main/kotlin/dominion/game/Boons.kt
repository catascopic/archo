package dominion.game

/**
 * A Boon (Nocturne): an ability a player receives, printed on something card-shaped that isn't a
 * card. There's one of each, in a deck of their own that nobody owns, and nothing that moves,
 * counts or plays cards can reach one (Rules § IV, "Boons and Hexes"). The Fate type brings them
 * into a game ([GameRule.BoonDeck]).
 *
 * Like an [Event], each is an `object`, immutable, whose ability runs in a scope it's handed
 * ([BoonScope]). Unlike an Event, it moves: where each one is, the game keeps ([BoonPlaces]).
 */
abstract class Boon(override val name: String) : CardShaped {
	/**
	 * "Keep this until Clean-up" (The Field's Gift): received from the deck, it stays in front of
	 * its player until the first Clean-up that comes, theirs or not, instead of being discarded.
	 */
	open val keptUntilCleanUp: Boolean get() = false

	/** Whether it gives +$1 (The Field's and Forest's Gifts), which Sacred Grove asks. */
	open val givesCoin: Boolean get() = false

	/** What receiving it does. Inside, `this` is the receiver's [BoonScope]. */
	abstract suspend fun BoonScope.effect()

	override fun toString() = name
}

/**
 * A Hex (Nocturne): a Boon's opposite, an ability a player receives that harms them, from a deck
 * of its own ([HexPlaces]). The Doom type brings them into a game ([GameRule.HexDeck]). Received
 * because of an Attack ("each other player receives the next Hex"), it's part of that Attack, so
 * Moat blocks it; received otherwise (Cursed Village's gain), it isn't one.
 */
abstract class Hex(override val name: String) : CardShaped {
	/** What receiving it does. Inside, `this` is the receiver's [HexScope]. */
	abstract suspend fun HexScope.effect()

	override fun toString() = name
}

/**
 * What a Boon's ability runs inside: the receiver's [PlayerScope], with a way to set up what
 * happens later, as an ability that is no card's, called by the Boon's name. Its bonuses are the
 * receiver's on whoever's turn it is: on someone else's turn, only +Cards does anything.
 */
class BoonScope internal constructor(game: Game, player: Player, val boon: Boon) : PlayerScope(game, player) {
	/**
	 * At the end of this turn, after Clean-up's draw, whoever's turn it is, the receiver does
	 * [effect] (The River's Gift). Inside [effect], use only its receiver, so the kept lambda
	 * doesn't keep this scope (see [Ability]).
	 */
	fun atEndOfThisTurn(effect: suspend TriggerScope.() -> Unit) {
		game.abilities.add(Ability(player, source = null, Lifetime.ThisTurn, AtEndOfTurn(player, effect), turn.number, name = boon.name, asker = boon))
	}
}

/** What a Hex's ability runs inside: the receiver's [PlayerScope], knowing which Hex it is. */
class HexScope internal constructor(game: Game, player: Player, val hex: Hex) : PlayerScope(game, player)

/**
 * A deck of card-shaped things that players receive, Boons or Hexes ([T]), and where each of them
 * is. Each is in exactly one place: the face-down deck, its face-up discard pile (only the top
 * one shows: "players may not look through" it), or in front of a player, from when they take it
 * until it's discarded. When the deck is needed and empty, the discard pile is shuffled into a new
 * one (Rules § IV, "Boons and Hexes").
 *
 * `abstract class CardShapedDeck<T : Any>` is a generic class, like Java's `class Deck<T>`; `: Any`
 * says [T] can't be a nullable type, so `T?` means "a [T] or null". The two kinds ([BoonPlaces],
 * [HexPlaces]) say only what's theirs: the events each move is logged as, and what Boons alone do
 * (keeping one until Clean-up, Druid's set-aside ones).
 *
 * Like the rest of the game's state it holds no reference to the game: what records events, or
 * shuffles, is handed the game.
 */
abstract class CardShapedDeck<T : Any> internal constructor(
	/** Every one in the game, in a fixed order, wherever they are now. */
	val all: List<T>,
	shuffled: List<T>,
) {
	/** The deck, top first. */
	private val deck = ArrayDeque(shuffled)

	/** The discard pile, bottom first, so its top is the last. */
	private val discardPile = mutableListOf<T>()

	/** The ones in front of each player, in the order taken. `protected`, as in Java: this class's and its subclasses'. */
	protected val inFront = mutableMapOf<PlayerId, MutableList<T>>()

	val deckSize: Int get() = deck.size
	val discardSize: Int get() = discardPile.size

	/** The top of the discard pile, which everyone sees, or null if it's empty. */
	val discardTop: T? get() = discardPile.lastOrNull()

	/** The ones in front of [player], in the order they were taken. */
	fun inFrontOf(player: Player): List<T> = inFront[player.id].orEmpty()

	/** The event for [player] taking [item] from the deck. */
	protected abstract fun takenEvent(player: PlayerId, item: T): GameEvent

	/** The event for [player] discarding [item]. */
	protected abstract fun discardedEvent(player: PlayerId, item: T): GameEvent

	/** The event for the discard pile, [count] of them, being shuffled into a new deck. */
	protected abstract fun shuffledEvent(count: Int): GameEvent

	/**
	 * The top of the deck, shuffling the discard pile into a new deck first if it's empty. Null if
	 * both are empty: every one is in front of someone (or set aside).
	 */
	private fun top(game: Game): T? {
		if (deck.isEmpty() && discardPile.isNotEmpty()) {
			deck.addAll(game.shuffled(discardPile))
			discardPile.clear()
			game.record(shuffledEvent(deck.size))
		}
		return deck.firstOrNull()
	}

	/** [player] takes the top one, which goes in front of them. Null if there's none to take. */
	internal fun take(game: Game, player: Player): T? {
		val item = top(game) ?: return null
		deck.removeFirst()
		inFront.getOrPut(player.id) { mutableListOf() } += item
		game.record(takenEvent(player.id, item))
		return item
	}

	/** [player] discards the top one of the deck, face up (Pixie). Null if there's none. */
	internal fun discardTop(game: Game, player: Player): T? {
		val item = top(game) ?: return null
		deck.removeFirst()
		discardPile += item
		game.record(discardedEvent(player.id, item))
		return item
	}

	/** [player] discards [item], which is in front of them. */
	internal fun discard(game: Game, player: Player, item: T) {
		check(inFront[player.id]?.remove(item) == true) { "$item isn't in front of $player" }
		discardPile += item
		game.record(discardedEvent(player.id, item))
	}

	/** Takes the top one off the deck for good (Druid's setup), or null if it's empty. */
	protected fun removeTop(): T? = deck.removeFirstOrNull()

	/** Takes [item] off the deck for good, wherever in it: false if it isn't there. */
	protected fun removeFromDeck(item: T): Boolean = deck.remove(item)

	/**
	 * Puts [items] on top of the deck, the first on top, from the deck or the discard pile. Nothing
	 * in the rules does this: it's for tests, to arrange which come next.
	 */
	internal fun stack(vararg items: T) {
		for (item in items.reversed()) {
			require(deck.remove(item) || discardPile.remove(item)) { "$item isn't in the deck or the discard pile" }
			deck.addFirst(item)
		}
	}
}

/**
 * Where each of a game's Boons is: as in any [CardShapedDeck], or set aside by Druid. A Boon is in
 * front of a player from when they take it until they've received it, or until Clean-up if it
 * says to keep it ([kept]); Blessed Village keeps one there into the next turn, and Fool has three
 * there at once.
 */
class BoonPlaces internal constructor(all: List<Boon>, shuffled: List<Boon>) : CardShapedDeck<Boon>(all, shuffled) {
	/** Druid's Boons, set aside face up at setup, which stay there. */
	val setAside: List<Boon>
		field = mutableListOf<Boon>()

	/** Those of the Boons in front of players that are kept until the next Clean-up. */
	private val kept = mutableSetOf<Boon>()

	override fun takenEvent(player: PlayerId, item: Boon) = GameEvent.BoonTaken(player, item)
	override fun discardedEvent(player: PlayerId, item: Boon) = GameEvent.BoonDiscarded(player, item)
	override fun shuffledEvent(count: Int) = GameEvent.BoonsShuffled(count)

	/**
	 * [player] has received [boon], which they took: it's discarded, unless it says to keep it until
	 * Clean-up, when it stays in front of them till then.
	 */
	internal fun finish(game: Game, player: Player, boon: Boon) {
		require(boon in inFrontOf(player)) { "$boon isn't in front of $player" }
		if (boon.keptUntilCleanUp) kept += boon else discard(game, player, boon)
	}

	/** Discards every Boon kept until Clean-up, whoever has it: the first Clean-up that comes is theirs. */
	internal fun discardKept(game: Game) {
		for ((id, boons) in inFront) {
			for (boon in boons.filter { it in kept }) discard(game, game.player(id), boon)
		}
		kept.clear()
	}

	/**
	 * Druid's setup: [count] Boons are set aside face up for the whole game: the [chosen] ones, and the
	 * top ones of the deck for the rest.
	 */
	internal fun setAside(count: Int, chosen: List<Boon> = emptyList()) {
		for (boon in chosen) {
			check(removeFromDeck(boon)) { "$boon isn't in the deck" }
			setAside += boon
		}
		repeat(count - chosen.size) { setAside += removeTop() ?: return }
	}
}

/**
 * Where each of a game's Hexes is, as in any [CardShapedDeck]. A Hex is in front of the player who
 * took it only while it's being received: by them, or by each other player in turn.
 */
class HexPlaces internal constructor(all: List<Hex>, shuffled: List<Hex>) : CardShapedDeck<Hex>(all, shuffled) {
	override fun takenEvent(player: PlayerId, item: Hex) = GameEvent.HexTaken(player, item)
	override fun discardedEvent(player: PlayerId, item: Hex) = GameEvent.HexDiscarded(player, item)
	override fun shuffledEvent(count: Int) = GameEvent.HexesShuffled(count)
}

// ---- Receiving Boons and Hexes: extensions of PlayerScope ----

/** Where the game's Boons are: there are none in a game without a Fate card, where nothing asks. */
private val PlayerScope.boonPlaces: BoonPlaces get() = game.boons ?: error("There are no Boons in this game")

/**
 * "Receive a Boon": take the top one, receive it, then discard it, or keep it until Clean-up if
 * it says to ([finishWith]). Returns it, or null if there was none to take.
 */
suspend fun PlayerScope.receiveBoon(): Boon? {
	val boon = takeBoon() ?: return null
	receive(boon)
	finishWith(boon)
	return boon
}

/**
 * "Take a Boon": the top one (the discard pile is shuffled into a new deck if it's empty), which
 * stays in front of this player until they [finishWith] it. Null if there's none to take.
 */
fun PlayerScope.takeBoon(): Boon? = boonPlaces.take(game, player)

/** Receives [boon], wherever it is: does what it says. Receiving doesn't move it (Druid's stay set aside). */
suspend fun PlayerScope.receive(boon: Boon) {
	game.record(GameEvent.BoonReceived(player.id, boon))
	game.loggedUnder { game.resolving(boon) { with(boon) { BoonScope(game, player, boon).effect() } } }
}

/** Done receiving [boon], which this player took: it's discarded, unless it says to keep it until Clean-up. */
fun PlayerScope.finishWith(boon: Boon) = boonPlaces.finish(game, player, boon)

/** Discards the top Boon of the deck, face up, and returns it (Pixie). Null if there's none. */
fun PlayerScope.discardTopBoon(): Boon? = boonPlaces.discardTop(game, player)

/** The Boons set aside at setup (Druid's), which stay there. */
val PlayerScope.setAsideBoons: List<Boon> get() = boonPlaces.setAside

/** Where the game's Hexes are: there are none in a game without a Doom card, where nothing asks. */
private val PlayerScope.hexPlaces: HexPlaces get() = game.hexes ?: error("There are no Hexes in this game")

/**
 * "Receive a Hex", not as an Attack (Cursed Village's gain, Leprechaun): take the top one,
 * receive it, then discard it. Returns it, or null if there was none to take.
 */
suspend fun PlayerScope.receiveHex(): Hex? {
	val hex = hexPlaces.take(game, player) ?: return null
	receive(hex)
	hexPlaces.discard(game, player, hex)
	return hex
}

/**
 * "Each other player receives the next Hex", an Attack's: this player takes the top Hex, even if
 * every other player is unaffected (Moat), then each other player the Attack affects receives
 * it in turn, and then this player discards it (Rules § IV, "Boons and Hexes"). Any Reactions
 * were revealed when the Attack was played, before this.
 */
suspend fun PlayerScope.othersReceiveNextHex() {
	val hex = hexPlaces.take(game, player) ?: return
	attack { receive(hex) }
	hexPlaces.discard(game, player, hex)
}

/** Receives [hex], which someone took: does what it says. Receiving doesn't move it. */
suspend fun PlayerScope.receive(hex: Hex) {
	game.record(GameEvent.HexReceived(player.id, hex))
	game.loggedUnder { game.resolving(hex) { with(hex) { HexScope(game, player, hex).effect() } } }
}
