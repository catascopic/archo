package dominion.game

import kotlin.random.Random

@JvmInline
value class PlayerId(val index: Int)

enum class Placement { TOP, BOTTOM }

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
) : Iterable<CardInstance> {

    protected val cards = ArrayList<CardInstance>()

    val size: Int get() = cards.size

    fun isEmpty() = cards.isEmpty()

    operator fun contains(card: CardInstance) = card in cards

    /** The top card, or null if the zone is empty. */
    val top: CardInstance? get() = cards.lastOrNull()

    /** Iterates over a snapshot, so the zone can change while a caller is looping over it. */
    override fun iterator(): Iterator<CardInstance> = cards.toList().iterator()

    /**
     * Adds [card] and returns the cards that lose track because of it. Each kind of zone decides
     * its own rule; by default nothing loses track.
     */
    internal open fun insert(card: CardInstance, placement: Placement): List<CardInstance> {
        when (placement) {
            Placement.TOP -> cards.add(card)
            Placement.BOTTOM -> cards.add(0, card)
        }
        return emptyList()
    }

    internal fun remove(card: CardInstance): Boolean = cards.remove(card)

    internal fun shuffle(random: Random) = cards.shuffle(random)

    override fun toString() = if (owner == null) name else "$name (player ${owner.index})"
}

/**
 * A player's deck. Unlike other zones, covering a card on top of a deck loses track of it: once
 * another card is put on top, effects can no longer find the one underneath.
 */
class Deck internal constructor(owner: PlayerId) : Zone("deck", owner) {
    override fun insert(card: CardInstance, placement: Placement): List<CardInstance> {
        val covered = if (placement == Placement.TOP) top else null
        super.insert(card, placement)
        return listOfNotNull(covered)
    }
}

/**
 * One Supply pile. The pile's [name] is the card it's named after; split and mixed piles
 * (Knights, Castles, …) can hold several different cards, so ask for [top] to see what's
 * available.
 */
class SupplyPile internal constructor(name: String) : Zone(name, null)
