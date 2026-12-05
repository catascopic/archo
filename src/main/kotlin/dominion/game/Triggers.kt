package dominion.game

import dominion.card.AttackReaction
import dominion.card.GainReaction

/**
 * Something that happened that players may respond to: an Attack being played, or a card being
 * gained. "When you trash" and "at the start of your turn" will join them.
 */
sealed interface Occurrence {
    /** The player whose response comes first. */
    val firstPlayer: PlayerState

    /** [attack] was just played and hasn't done anything yet. Other players may react (Moat). */
    class AttackPlayed(val attack: Play) : Occurrence {
        override val firstPlayer: PlayerState get() = attack.player
    }

    /**
     * [gainer] just gained [gained], which is where it was gained to. Only [gainer] can respond
     * (Watchtower), on anyone's turn: the player doing something resolves the abilities it sets off.
     */
    class CardGained(val gainer: PlayerState, val gained: Tracked) : Occurrence {
        override val firstPlayer: PlayerState get() = gainer
    }
}

/** One thing a player could do in response to an occurrence: reveal this card, then [resolve]. */
private class Response(val card: CardInstance, val resolve: suspend () -> Unit)

/**
 * A trigger window: lets players respond to [occurrence] until all of them are done.
 *
 * Players are asked in turn order, starting with [Occurrence.firstPlayer]. Each is asked what
 * they could do *right now*, so a Moat that Diplomat just drew can be revealed, and the same
 * Diplomat can be revealed again while the hand is still big enough. Whenever anyone responds,
 * everyone gets another chance, starting again from the first player. The window closes when a
 * whole round passes with nobody responding.
 *
 * Responses can set off other occurrences with windows of their own. Those are resolved
 * completely, inside this call, before this window carries on. So the stack of "what's being
 * resolved right now" is simply the call stack.
 */
internal suspend fun Game.respondTo(occurrence: Occurrence) {
    val order = listOf(occurrence.firstPlayer) + playersAfter(occurrence.firstPlayer)
    var i = 0
    while (i < order.size) {
        val scope = PlayerScope(this, order[i])
        val responses = scope.responsesTo(occurrence)
        val chosen = if (responses.isEmpty()) null else scope.chooseResponse(occurrence, responses)
        if (chosen == null) {
            i += 1 // this player is done, unless someone after them does something
        } else {
            chosen.resolve()
            i = 0
        }
    }
}

private fun PlayerScope.responsesTo(occurrence: Occurrence): List<Response> = when (occurrence) {
    is Occurrence.AttackPlayed -> {
        val attack = occurrence.attack
        if (player == attack.player) {
            emptyList() // a player doesn't react to their own Attack
        } else {
            hand.filter { card ->
                val reaction = card.def as? AttackReaction
                // `with(reaction) { … }` makes the reaction's member extensions callable on this scope.
                reaction != null && with(reaction) { this@responsesTo.canReveal(attack) }
            }.map { card ->
                Response(card) {
                    reveal(card)
                    val reaction = card.def as AttackReaction
                    if (with(reaction) { this@responsesTo.reactToAttack(attack) }) attack.protect(player)
                }
            }
        }
    }
    is Occurrence.CardGained -> {
        val gained = occurrence.gained
        if (player != occurrence.gainer) {
            emptyList()
        } else {
            // A Watchtower gained to the hand is in the hand by now, so it can react to its own gain.
            hand.filter { card ->
                val reaction = card.def as? GainReaction
                reaction != null && with(reaction) { this@responsesTo.canReveal(gained) }
            }.map { card ->
                Response(card) {
                    reveal(card)
                    val reaction = card.def as GainReaction
                    with(reaction) { this@responsesTo.reactToGain(gained) }
                }
            }
        }
    }
}

private suspend fun PlayerScope.chooseResponse(occurrence: Occurrence, responses: List<Response>): Response? {
    val (prompt, subject) = when (occurrence) {
        is Occurrence.AttackPlayed ->
            "${occurrence.attack.player} played ${occurrence.attack.card.def}. Reveal a Reaction?" to occurrence.attack.card
        is Occurrence.CardGained ->
            "You gained ${occurrence.gained.card.def}. Reveal a Reaction?" to occurrence.gained.card
    }
    val card = chooseCard(prompt, responses.map { it.card }, Purpose.REACT, optional = true, subject = subject) ?: return null
    return responses.first { it.card == card }
}
