package dominion.game

import dominion.card.Trigger

/**
 * Something that happened that players may (or must) respond to: an Attack being played, or a
 * card being gained. "When you trash", "when you discard" and "at the start of your turn" will
 * join them.
 */
sealed interface Occurrence {
    /** The player whose responses come first. */
    val firstPlayer: PlayerState

    /**
     * Cards the occurrence is about, asked for responses wherever they are, in addition to every
     * player's hand and play area: the gained card, for "when you gain this" (Border Village).
     */
    val subjects: List<CardInstance> get() = emptyList()

    /** [attack] was just played and hasn't done anything yet. Other players may react (Moat). */
    class AttackPlayed(val attack: Play) : Occurrence {
        override val firstPlayer: PlayerState get() = attack.player
    }

    /**
     * [gainer] just gained [gained], which is where it was gained to. The responses so far are
     * all [gainer]'s (Watchtower, Royal Seal, Border Village), on anyone's turn: the player doing
     * something resolves the abilities it sets off.
     */
    class CardGained(val gainer: PlayerState, val gained: Tracked) : Occurrence {
        override val firstPlayer: PlayerState get() = gainer
        override val subjects: List<CardInstance> get() = listOf(gained.card)
    }
}

/**
 * One thing a player could do about an occurrence. [source] is the card it comes from, and what
 * the player picks to choose it: a Reaction in hand, a card in play, or the card the occurrence
 * is about.
 */
class Response(
    val source: CardInstance,
    /**
     * Must resolve before the window closes ("when you gain this, gain a card": Border Village).
     * Optional responses ("you may reveal": Moat) can be declined.
     */
    val mandatory: Boolean = false,
    /**
     * Resolves at most once per occurrence, as triggered abilities do. A Reaction revealed from
     * hand can be revealed again (Secret Chamber), so it sets this to false; whatever stops it
     * repeating forever is up to the card (Moat isn't offered once you're protected).
     */
    val oncePerOccurrence: Boolean = true,
    val resolve: suspend () -> Unit,
)

/**
 * A trigger window: lets players respond to [occurrence] until all of them are done.
 *
 * Players are asked in turn order, starting with [Occurrence.firstPlayer]. Each is asked what
 * they could do *right now*, so a Moat that Diplomat just drew can be revealed, and the same
 * Diplomat can be revealed again while the hand is still big enough. A player with several
 * responses chooses which resolves first, then is asked again; one with a mandatory response
 * left can't stop until it has resolved. Whenever anyone responds, everyone gets another chance,
 * starting again from the first player. The window closes when a whole round passes with nobody
 * responding.
 *
 * Responses can set off other occurrences with windows of their own (Border Village's gain).
 * Those are resolved completely, inside this call, before this window carries on. So the stack
 * of "what's being resolved right now" is simply the call stack.
 */
internal suspend fun Game.respondTo(occurrence: Occurrence) {
    val order = listOf(occurrence.firstPlayer) + playersAfter(occurrence.firstPlayer)
    val used = mutableSetOf<CardInstance>() // sources of once-only responses that have resolved
    var i = 0
    while (i < order.size) {
        val scope = PlayerScope(this, order[i])
        val responses = scope.responsesTo(occurrence).filterNot { it.oncePerOccurrence && it.source in used }
        val chosen = when {
            responses.isEmpty() -> null
            responses.size == 1 && responses[0].mandatory -> responses[0] // nothing to choose
            else -> scope.chooseResponse(occurrence, responses)
        }
        if (chosen == null) {
            i += 1 // this player is done, unless someone after them does something
        } else {
            if (chosen.oncePerOccurrence) used += chosen.source
            chosen.resolve()
            i = 0
        }
    }
}

/**
 * Every response this player could make right now: one at most from each card in their hand,
 * their play area, and the occurrence's own cards. This is the one place that looks at which
 * kind of occurrence it is; cards just override the method for the kinds they care about.
 */
private fun PlayerScope.responsesTo(occurrence: Occurrence): List<Response> {
    val candidates = LinkedHashSet<CardInstance>().apply {
        addAll(hand)
        addAll(inPlay)
        addAll(occurrence.subjects)
    }
    return candidates.mapNotNull { card ->
        val trigger = card.def as? Trigger ?: return@mapNotNull null
        // `with(trigger) { … }` makes the trigger's member extensions callable on this scope.
        with(trigger) {
            when (occurrence) {
                is Occurrence.AttackPlayed -> onAttackPlayed(occurrence, card)
                is Occurrence.CardGained -> onCardGained(occurrence, card)
            }
        }
    }
}

private suspend fun PlayerScope.chooseResponse(occurrence: Occurrence, responses: List<Response>): Response? {
    val mustChoose = responses.any { it.mandatory }
    val prompt = when (occurrence) {
        is Occurrence.AttackPlayed -> "${occurrence.attack.player} played ${occurrence.attack.card.def}. Reveal a Reaction?"
        is Occurrence.CardGained ->
            if (mustChoose) "You gained ${occurrence.gained.card.def}. Choose which ability resolves next"
            else "You gained ${occurrence.gained.card.def}. Use an ability?"
    }
    val subject = when (occurrence) {
        is Occurrence.AttackPlayed -> occurrence.attack.card
        is Occurrence.CardGained -> occurrence.gained.card
    }
    val card = chooseCard(prompt, responses.map { it.source }, Purpose.REACT, optional = !mustChoose, subject = subject)
        ?: return null
    return responses.first { it.source == card }
}
