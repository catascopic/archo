package dominion.card

import dominion.game.CardInstance
import dominion.game.Occurrence
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Response
import dominion.game.ScoringScope
import dominion.game.Tracked

/** Dominion's card types, in the order they're printed on a card ("Action–Attack"). */
enum class CardType(private val label: String) {
    ACTION("Action"),
    TREASURE("Treasure"),
    RESERVE("Reserve"), // before Victory: Distant Lands is "Action–Reserve–Victory"
    VICTORY("Victory"),
    CURSE("Curse"),
    ATTACK("Attack"),
    REACTION("Reaction"),
    DURATION("Duration");

    override fun toString() = label
}

/**
 * The immutable definition of a card: its printed name, cost and rules.
 *
 * There is exactly one `CardDef` per card name, usually a Kotlin `object`. The physical copies
 * in a game are [dominion.game.CardInstance]s that point at their definition, so two Silvers
 * share one `CardDef` but are still distinct objects.
 *
 * What a card can *do* comes from the capability interfaces it implements ([Action],
 * [Treasure], [Victory], [AttackReaction], …). A card can combine any of them, the way
 * Dominion's types combine. [types] is derived from those interfaces plus any purely
 * descriptive [extraTypes] (Attack, Curse, …), so the two can never disagree.
 */
abstract class CardDef(
    val name: String,
    /**
     * The cost printed on the card. Rules code should ask `game.costOf(card)` instead, which
     * applies cost changes (Bridge, Highway, …); this is only its starting point.
     */
    val printedCost: Int,
    vararg extraTypes: CardType,
) {
    val types: Set<CardType> by lazy {
        val found = buildSet {
            if (this@CardDef is Action) add(CardType.ACTION)
            if (this@CardDef is Treasure) add(CardType.TREASURE)
            if (this@CardDef is Victory) add(CardType.VICTORY)
            if (this@CardDef is AttackReaction || this@CardDef is GainReaction) add(CardType.REACTION)
            addAll(extraTypes)
        }
        CardType.entries.filterTo(LinkedHashSet()) { it in found }
    }

    fun isType(type: CardType) = type in types

    override fun toString() = name
}

/** A card that does something when played: Actions and Treasures. */
interface Playable {
    /**
     * What happens when this card is played. Inside, `this` is the [Play]: everything the card
     * can do (`plusCards(3)`, `gain(Silver)`, `attack { … }`, …) is available without a prefix.
     */
    suspend fun Play.effect()
}

interface Action : Playable

interface Treasure : Playable {
    /**
     * The $ value printed on the card. It's declared rather than written into [effect] so that
     * other cards can change it (Envious: "Silver and Gold make $1 this turn"; Coppersmith).
     */
    val coinValue: Int

    /** What most Treasures do. Treasures with more to them (Bank, Venture) override this. */
    override suspend fun Play.effect() {
        plusCoins(game.coinValueOf(card))
    }
}

/** Anything worth VP at the end of the game: Victory cards, but also Curses. */
interface Scored {
    /**
     * The VP printed on the card, for cards worth a fixed amount (Estate: 1, Curse: -1). Cards
     * whose worth depends on something else override [victoryPoints] instead.
     */
    val printedVictoryPoints: Int get() = 0

    /**
     * What [card], one copy of this card, is worth to the [ScoringScope.player] who has it. Inside,
     * `this` is the scope: all that player's cards and where they are (Gardens counts them,
     * Distant Lands checks where it is).
     */
    fun ScoringScope.victoryPoints(card: CardInstance): Int = printedVictoryPoints
}

/** A card with the Victory type. */
interface Victory : Scored

/**
 * A card with an ability that responds to something happening: a Reaction in hand (Moat,
 * Watchtower), an ability of a card in play (Royal Seal), or an ability of the card the
 * occurrence is about ("when you gain this": Border Village).
 *
 * The trigger window ([dominion.game.respondTo]) asks each player's cards in hand and in play,
 * and the cards the occurrence is about, for the responses they offer right now. The card
 * decides whether it applies: which occurrence, whose, and where the card has to be.
 */
interface Trigger {
    /**
     * What [card] (one copy of this card) lets this scope's player do about [occurrence] right
     * now, if anything. Called again every time the window asks, so it should reflect the
     * current state: a Moat isn't offered once you're protected, a Watchtower once the gained
     * card has moved.
     */
    fun PlayerScope.responsesTo(occurrence: Occurrence, card: CardInstance): List<Response>
}

/**
 * A Reaction revealed from hand when another player plays an Attack (Moat, Diplomat). This is
 * a convenience: it writes [Trigger.responsesTo] for you from [canReveal] and [reactToAttack].
 */
interface AttackReaction : Trigger {
    /** Whether this can be revealed right now. Diplomat needs a hand of 5 or more cards. */
    fun PlayerScope.canReveal(attack: Play): Boolean = true

    /** Called after the player reveals this card. Return true to be unaffected by [attack]. */
    suspend fun PlayerScope.reactToAttack(attack: Play): Boolean

    override fun PlayerScope.responsesTo(occurrence: Occurrence, card: CardInstance): List<Response> {
        if (occurrence !is Occurrence.AttackPlayed) return emptyList()
        val attack = occurrence.attack
        if (player == attack.player || card !in hand || !canReveal(attack)) return emptyList()
        // A Reaction can be revealed again and again (Secret Chamber), so it isn't once only.
        return listOf(Response(card, oncePerOccurrence = false) {
            reveal(card)
            if (reactToAttack(attack)) attack.protect(player)
        })
    }
}

/**
 * A Reaction revealed from hand when its owner gains a card (Watchtower). A convenience like
 * [AttackReaction]. Inside, `this` is the gaining player's scope.
 */
interface GainReaction : Trigger {
    /**
     * Whether this can be revealed right now. By default, while the gained card is still where
     * it was gained to: once something has moved it, revealing couldn't do anything.
     */
    fun PlayerScope.canReveal(gained: Tracked): Boolean = game.isTrackable(gained)

    /** Called after the player reveals this card. */
    suspend fun PlayerScope.reactToGain(gained: Tracked)

    override fun PlayerScope.responsesTo(occurrence: Occurrence, card: CardInstance): List<Response> {
        if (occurrence !is Occurrence.CardGained) return emptyList()
        // In hand when asked: so a Watchtower gained to the hand can react to its own gain.
        if (player != occurrence.gainer || card !in hand || !canReveal(occurrence.gained)) return emptyList()
        return listOf(Response(card, oncePerOccurrence = false) {
            reveal(card)
            reactToGain(occurrence.gained)
        })
    }
}
