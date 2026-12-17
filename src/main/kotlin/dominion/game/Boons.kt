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
abstract class Boon(val name: String) {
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
		game.abilities.add(Ability(player, source = null, Lifetime.ThisTurn, AtEndOfTurn(player, effect), turn.number, name = boon.name))
	}
}

/**
 * Where each of a game's Boons is. Each is in exactly one place: the face-down deck, its face-up
 * discard pile (only the top one shows: "players may not look through" it), set aside by Druid,
 * or in front of a player. A Boon is in front of a player from when they take it until they've
 * received it, or until Clean-up if it says to keep it ([kept]); Blessed Village keeps one there
 * into the next turn.
 *
 * Like the rest of the game's state it holds no reference to the game: what records events, or
 * shuffles, is handed the game.
 */
class BoonPlaces internal constructor(
	/** Every Boon in the game, in a fixed order, wherever they are now. */
	val all: List<Boon>,
	shuffled: List<Boon>,
) {
	/** The deck, top first. */
	private val deck = ArrayDeque(shuffled)

	/** The discard pile, bottom first, so its top is the last. */
	private val discardPile = mutableListOf<Boon>()

	/** Druid's Boons, set aside face up at setup, which stay there. */
	val setAside: List<Boon>
		field = mutableListOf<Boon>()

	/** The Boons in front of each player: taken and not yet received, or kept until Clean-up. */
	private val inFront = mutableMapOf<PlayerId, MutableList<Boon>>()

	/** Those of the Boons in front of players that are kept until the next Clean-up. */
	private val kept = mutableSetOf<Boon>()

	val deckSize: Int get() = deck.size
	val discardSize: Int get() = discardPile.size

	/** The top of the discard pile, which everyone sees, or null if it's empty. */
	val discardTop: Boon? get() = discardPile.lastOrNull()

	/** The Boons in front of [player], in the order they were taken. */
	fun inFrontOf(player: Player): List<Boon> = inFront[player.id].orEmpty()

	/**
	 * The top of the deck, shuffling the discard pile into a new deck first if it's empty. Null if
	 * both are empty: every Boon is in front of someone or set aside.
	 */
	private fun top(game: Game): Boon? {
		if (deck.isEmpty() && discardPile.isNotEmpty()) {
			deck.addAll(game.shuffled(discardPile))
			discardPile.clear()
			game.record(GameEvent.BoonsShuffled(deck.size))
		}
		return deck.firstOrNull()
	}

	/** [player] takes the top Boon, which goes in front of them. Null if there's none to take. */
	internal fun take(game: Game, player: Player): Boon? {
		val boon = top(game) ?: return null
		deck.removeFirst()
		inFront.getOrPut(player.id) { mutableListOf() } += boon
		game.record(GameEvent.BoonTaken(player.id, boon))
		return boon
	}

	/** [player] discards the top Boon of the deck, face up (Pixie). Null if there's none. */
	internal fun discardTop(game: Game, player: Player): Boon? {
		val boon = top(game) ?: return null
		deck.removeFirst()
		discardPile += boon
		game.record(GameEvent.BoonDiscarded(player.id, boon))
		return boon
	}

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

	private fun discard(game: Game, player: Player, boon: Boon) {
		inFront.getValue(player.id) -= boon
		discardPile += boon
		game.record(GameEvent.BoonDiscarded(player.id, boon))
	}

	/**
	 * Puts [boons] on top of the deck, the first on top, from the deck or the discard pile. Nothing
	 * in the rules does this: it's for tests, to arrange which Boons come next.
	 */
	internal fun stack(vararg boons: Boon) {
		for (boon in boons.reversed()) {
			require(deck.remove(boon) || discardPile.remove(boon)) { "$boon isn't in the Boon deck or discard pile" }
			deck.addFirst(boon)
		}
	}

	/** Druid's setup: the top [count] Boons are set aside face up for the whole game. */
	internal fun setAside(count: Int) {
		repeat(minOf(count, deck.size)) { setAside += deck.removeFirst() }
	}
}
