package dominion.game

import kotlin.random.Random

@JvmInline
value class PlayerId(val index: Int)

/**
 * Where a card goes in a zone. A sealed interface is a closed set of cases, like an enum, except
 * that a case can carry data ([Under] knows how deep). `when` over it must cover every case.
 *
 * Card code doesn't use this: it names a [Destination]. Placement is how the engine and the
 * event log say where in the zone that was.
 */
sealed interface Placement {
	data object Top : Placement

	data object Bottom : Placement

	/** Below [cardsAbove] cards: 0 is the top. For "put it anywhere in your deck" (Secret Passage). */
	data class Under(val cardsAbove: Int) : Placement
}

/**
 * Where a card is moved or gained to. Every [Zone] is one, meaning its top (for a hand or the
 * play area, "top" just means "in it"). Only a deck has other places a card can go: its
 * [Deck.onBottom] and [Deck.under], which are [DeckPosition]s.
 *
 * Sealed, so those are the only kinds there are, and the engine's `when` over one is exhaustive.
 */
sealed interface Destination

/** A place in a [deck] other than its top: the bottom (Pearl Diver), or under some cards (Secret Passage). */
class DeckPosition internal constructor(val deck: Deck, internal val placement: Placement) : Destination {
	override fun toString() = when (placement) {
		Placement.Top -> "top of $deck"
		Placement.Bottom -> "bottom of $deck"
		is Placement.Under -> "$deck, under ${placement.cardsAbove} cards"
	}
}

/** The zone a card put at this destination ends up in. */
internal val Destination.zone: Zone
	get() = when (this) {
		is Zone -> this
		is DeckPosition -> deck
	}

/** Where in [zone] the card goes. */
internal val Destination.placement: Placement
	get() = when (this) {
		is Zone -> Placement.Top
		is DeckPosition -> placement
	}

/**
 * Who can see which cards are in a zone (Rules § "Open information to all players" and "… to you
 * only"). How many cards a zone holds is another matter, which the view of the table will say.
 */
enum class Visibility {
	/** Everyone: the trash, the Supply, play, mats and cards set aside face up, revealed cards. */
	EVERYONE,

	/** Only the zone's owner: a hand, cards set aside face down, cards being looked at. */
	OWNER,

	/** Everyone sees the top card, and nobody the rest: a discard pile, a shuffled Supply pile (Ruins). */
	TOP_CARD,

	/** Nobody, the owner included: a deck. */
	NOBODY,
}

/**
 * A place cards can be: a hand, a deck, the trash, a Supply pile, ….
 *
 * Zones are read-only to everything outside the engine. The only way to change what's in one
 * is through [Game]'s primitives, which keep card tracking and the event log correct.
 *
 * Every zone keeps its cards in order: index 0 is the bottom, the last element is the top.
 * Order matters for decks, discard piles and Supply piles; for hands and play it just keeps
 * the display stable.
 */
open class Zone internal constructor(
	val name: String,
	/** The player this zone belongs to, or null for shared zones (trash, Supply). Never changes. */
	val owner: PlayerId?,
	/** Who can see which cards are here. Most zones are open to everyone. */
	val visibility: Visibility = Visibility.EVERYONE,
	/**
	 * Whether a card here reminds its player of the abilities it's the source of, as a physical card kept where it
	 * does what it does would: a hand (a Reaction), play (a Duration), a mat (a Reserve) and cards set aside for a
	 * while. Not a deck or a discard pile, where a card has just moved on (Blessed Village, gained last turn with a
	 * Boon to receive now), nor cards set aside for a moment (Library's). A response window shows an ability whose
	 * card is here as the card, and any other in its own words (see `remindsOf`).
	 */
	val remindsOfAbilities: Boolean = false,
) : Iterable<Card>, Destination {

	protected val cards = ArrayList<Card>()

	val size: Int get() = cards.size

	fun isEmpty() = cards.isEmpty()

	operator fun contains(card: Card) = card in cards

	/** Whether a card named [card] is here: `Copper in inPlay`. */
	operator fun contains(card: CardDef) = cards.any { it.def == card }

	/** A card named [card] here, if there is one (Cutpurse's Copper): for when any of them will do. */
	fun find(card: CardDef): Card? = cards.lastOrNull { it.def == card }

	/** The top card, or null if the zone is empty. */
	val top: Card? get() = cards.lastOrNull()

	/** The bottom card (Pearl Diver), or null if the zone is empty. With one card, it's also the top. */
	val bottom: Card? get() = cards.firstOrNull()

	/** Iterates over a snapshot, so the zone can change while a caller is looping over it. */
	override fun iterator(): Iterator<Card> = cards.toList().iterator()

	/**
	 * Adds [card] and returns the cards that lose track because of it. Each kind of zone decides
	 * its own rule; by default nothing loses track.
	 */
	internal open fun insert(card: Card, placement: Placement): List<Card> {
		cards.add(indexFor(placement), card)
		return emptyList()
	}

	/** The list index a card put at [placement] ends up at (the top is the end of the list). */
	protected fun indexFor(placement: Placement): Int = when (placement) {
		Placement.Top -> cards.size
		Placement.Bottom -> 0
		is Placement.Under -> (cards.size - placement.cardsAbove).coerceIn(0, cards.size)
	}

	internal fun remove(card: Card): Boolean = cards.remove(card)

	internal fun shuffle(random: Random) = cards.shuffle(random)

	override fun toString() = if (owner == null) name else "$name (player ${owner.index})"

	/**
	 * How text names this zone, after [whose], its owner's possessive ("your", "Bob's", "their"):
	 * "your hand", "their Tavern mat". A zone no one owns is "the trash". `open`, so a zone whose
	 * name doesn't read that way says itself: play, a Supply pile. Zones that cards are only set
	 * aside in for a moment ("revealed") aren't named this way: a prompt says "you revealed".
	 */
	open fun describe(whose: String): String = if (owner == null) "the $name" else "$whose $name"
}

/**
 * A player's deck. Unlike other zones, covering a card on top of a deck loses track of it: once
 * another card is put on top, effects can no longer find the one underneath. A card slipped into
 * the middle of the deck covers nothing.
 */
class Deck internal constructor(owner: PlayerId) : Zone("deck", owner, Visibility.NOBODY) {
	/**
	 * The bottom of this deck, as a place to put a card (Pearl Diver). The deck itself is its top.
	 * Not to be confused with [bottom], the card that's there now.
	 */
	val onBottom: Destination = DeckPosition(this, Placement.Bottom)

	/** The place under [cardsAbove] cards of this deck: 0 is the top (Secret Passage). */
	fun under(cardsAbove: Int): Destination = DeckPosition(this, Placement.Under(cardsAbove))

	override fun insert(card: Card, placement: Placement): List<Card> {
		val covered = top?.takeIf { indexFor(placement) == size } // only a card put on top covers one
		super.insert(card, placement)
		return listOfNotNull(covered)
	}
}

/**
 * A public player mat (Tavern mat, Island mat). A separate class so the display can tell a card
 * put on a mat, which everyone sees, from one put back on a deck. See [FaceDownMat] for a private one.
 */
class PlayerMat internal constructor(name: String, owner: PlayerId) : Zone(name, owner, remindsOfAbilities = true)

/**
 * Cards set aside face down (Haven): still their owner's, and the owner may look at them, but
 * nobody else sees which cards they are. A separate class so the display can keep them private.
 */
open class FaceDownZone internal constructor(name: String, owner: PlayerId) : Zone(name, owner, Visibility.OWNER, remindsOfAbilities = true)

/**
 * Cards set aside face up for a while (Blockade's gained card, until it goes to its owner's
 * hand). A separate class so the display shows them to everyone, unlike a zone an effect uses
 * for a moment (Library's).
 */
class FaceUpZone internal constructor(name: String, owner: PlayerId) : Zone(name, owner, remindsOfAbilities = true)

/**
 * Cards a player is looking at, taken from their deck for the moment (Catacombs, Sentry), which
 * only they see. A separate class so the display can tell them from other cards set aside: the
 * log names them, and the status shows them while the player decides what to do with them.
 */
class LookingAtZone internal constructor(owner: PlayerId) : Zone("looking at", owner, Visibility.OWNER)

/** A player mat whose cards are face down (Native Village's): a [FaceDownZone] that lasts all game. */
class FaceDownMat internal constructor(name: String, owner: PlayerId) : FaceDownZone(name, owner)

/**
 * One Supply pile. The pile's [name] is the card it's named after, or the pile's own name for one
 * of several different cards (Ruins; later Knights, Castles, …), so ask for [top] to see what's
 * available. A shuffled pile shows only its top card ([Visibility.TOP_CARD]). Tokens and other
 * things cards put on a pile (Embargo) are in its [extensions].
 *
 * [types] are the pile's own, for rules about a pile's type (Trade Route's Victory piles): its
 * Randomizer's for a Kingdom pile ([KingdomPile]), which a split pile's top card needn't have, or
 * else its cards' (Rules § IV, "Pile type and cost"). As printed: what changes the types of cards
 * during a game doesn't change their pile's.
 */
class SupplyPile internal constructor(
	name: String,
	val types: Set<CardType>,
	visibility: Visibility = Visibility.EVERYONE,
) : Zone(name, null, visibility) {
	/** What cards keep on this pile (Embargo tokens). See [Extension]. */
	val extensions = Extensions()

	/** "Trashes a Duchy from the Supply": text names the Supply, not the pile. */
	override fun describe(whose: String) = THE_SUPPLY
}

/**
 * A pile outside the Supply ([GameRule.PileOutsideSupply]: Joust's Rewards; and
 * Ferryman's pile). Only a card that says to gain from it can, and it never counts as an empty
 * Supply pile. Everyone can see what's in it.
 *
 * [types] are the printed types of the one card it was made of, or null for a pile of several
 * different cards (Rewards). They're kept because a used-up pile has no cards left to ask.
 */
class NonSupplyPile internal constructor(name: String, val types: Set<CardType>? = null) : Zone(name, null) {
	/** "the Spoils pile", as the cards say it ("return this to the Spoils pile"). */
	override fun describe(whose: String) = "the $name pile"
}

/**
 * How [viewer] reads [this] zone's name ([Zone.describe]): "your hand" for their own, "Bob's hand"
 * for another player's, "the trash". With no viewer (a bots-only game's log), by its owner's name.
 */
fun Zone.describe(game: Game, viewer: PlayerId?): String {
	val owner = owner ?: return describe("")
	return describe(if (owner == viewer) "your" else "${game.player(owner).name}'s")
}

/** How text names the Supply: [SupplyPile.describe], [SupplyTopCards.describe]. */
internal const val THE_SUPPLY = "the Supply"
