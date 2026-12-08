package dominion.game

import dominion.card.CardDef

/**
 * One physical copy of a card. Immutable, but not interchangeable: two Silvers are two different
 * `CardInstance`s with the same [def]. Equality is identity.
 *
 * Where a card is, and whether effects can still find it, is kept by [Game], not here.
 */
class CardInstance internal constructor(
	/** Unique within a game; stable for logs and clients. */
	val id: Int,
	val def: CardDef,
) {
	override fun toString() = "${def.name}#$id"
}

/**
 * One card of each name among these, the first of each: "one of each differently named card"
 * (Carnival). Copies of a card are cards with the same name (Rules § "Copy of a card /
 * Differently named cards"), so this goes by name, which later split piles (Knights) will need:
 * there "Knight" is a type, and each Knight has its own name.
 */
fun Iterable<CardInstance>.oneOfEachName(): List<CardInstance> = distinctBy { it.def.name }

/** How many differently named cards are among these (Menagerie, Horn of Plenty, Fairgrounds). */
fun Iterable<CardInstance>.differentlyNamedCount(): Int = oneOfEachName().size

/**
 * One continuous stay of a card in a zone. [Game] creates a new [Location] whenever a card stops
 * being trackable where it is: when it moves, when it's covered on top of a deck, or when its
 * deck is shuffled. So comparing positions by identity answers "is this still where I left it?".
 */
class Location internal constructor(val zone: Zone)

/**
 * A handle to a card as it was at one moment. An effect that wants to move a card *later*
 * (Feast's "trash this", Watchtower's "that card") holds a `Tracked`, and the move only happens
 * if the card hasn't lost track since. This is Dominion's Stop-Moving rule.
 */
class Tracked internal constructor(
	val card: CardInstance,
	internal val location: Location,
) {
	val zone: Zone get() = location.zone

	override fun toString() = "$card in $zone"
}
