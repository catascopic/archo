package dominion.game

import dominion.card.Trigger

/**
 * Something that happened that players may (or must) respond to: an Attack being played, a card
 * being gained, a turn starting. "When you trash" and "when you discard" will join them.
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

    /** [player]'s turn is starting: what Durations set up for it happens now. */
    class TurnStarting(val player: PlayerState) : Occurrence {
        override val firstPlayer: PlayerState get() = player
    }
}

/**
 * An ability a card set up to happen later: for now always at the start of [player]'s next turn
 * (Caravan). "The next time…" Durations (Cage, Search) will need a field saying when.
 *
 * It belongs to the game, not to the card: the card is just where it came from. It happens only
 * if the play that set it up hasn't lost track of the card ([self]), nor of anything else it was
 * made to depend on ([alsoRequire]: a throne-room makes its replays depend on itself). While it's
 * pending, its card stays in play.
 */
class LaterAbility internal constructor(
    val player: PlayerState,
    internal val self: Tracked,
    internal val effect: suspend Play.() -> Unit,
) {
    private val required = mutableListOf(self)

    /** The card that set this up. */
    val card: CardInstance get() = self.card

    /** Makes this happen only if [handle]'s card is still where it was too. */
    fun alsoRequire(handle: Tracked) {
        required += handle
    }

    internal fun isLive(game: Game): Boolean = required.all(game::isTrackable)
}

/**
 * What one play of a card set up for later: just its own abilities, not those of cards it played
 * in turn. A throne-room looks at these to know whether to stay in play (see [Play.playAsThroneRoom]).
 */
class PlayOutcome internal constructor(val laterAbilities: List<LaterAbility>)

/**
 * A reason for [card] to stay in [player]'s play area through Clean-up, for as long as [lasts]
 * says (a throne-room while the Duration it played has abilities to come). Durations themselves
 * need none: a pending [LaterAbility] keeps its own card in play. Later, cards that stay for the
 * rest of the game (Champion) will be holds that always last.
 */
class InPlayHold internal constructor(val player: PlayerState, val card: CardInstance, internal val lasts: () -> Boolean)

internal fun Game.setUp(ability: LaterAbility) {
    laterAbilities += ability
}

internal fun Game.holdInPlay(hold: InPlayHold) {
    inPlayHolds += hold
}

/** Whether [ability] is still to come: not yet resolved, and nothing it depends on lost track of. */
internal fun Game.isPending(ability: LaterAbility): Boolean = ability in laterAbilities && ability.isLive(this)

/**
 * At the end of [player]'s turn: forgets their later abilities that can no longer happen, then
 * their holds that have ended or whose card has left play (in that order, since a throne-room's
 * hold lasts while its Duration's abilities do).
 */
internal fun Game.dropWhatEnded(player: PlayerState) {
    laterAbilities.removeAll { it.player == player && !it.isLive(this) }
    inPlayHolds.removeAll { it.player == player && (it.card !in player.inPlay || !it.lasts()) }
}

/** The cards in [player]'s play area that stay there through Clean-up: Durations, and whatever holds keep. */
internal fun Game.cardsKeptInPlay(player: PlayerState): Set<CardInstance> {
    val durations = laterAbilities.filter { it.player == player }.map { it.card }
    val held = inPlayHolds.filter { it.player == player }.map { it.card }
    return (durations + held).filterTo(HashSet()) { it in player.inPlay }
}

/** Runs [ability] now, once: it's forgotten either way, and does nothing if it was lost track of. */
private suspend fun Game.resolve(ability: LaterAbility) {
    laterAbilities.remove(ability)
    if (!ability.isLive(this)) return
    val turn = currentTurn?.takeIf { it.player == ability.player } ?: error("$ability resolved outside its player's turn")
    record(GameEvent.LaterAbilityResolved(ability.player.id, ability.card))
    ability.effect(Play(turn, ability.card, ability.self))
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
            // Nothing to choose: one response left that must happen, or only one card's (Throne Room + Caravan).
            responses.all { it.mandatory } && responses.distinctBy { it.source }.size == 1 -> responses[0]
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
    val fromCards = candidates.mapNotNull { card ->
        val trigger = card.def as? Trigger ?: return@mapNotNull null
        // `with(trigger) { … }` makes the trigger's member extensions callable on this scope.
        with(trigger) {
            when (occurrence) {
                is Occurrence.AttackPlayed -> onAttackPlayed(occurrence, card)
                is Occurrence.CardGained -> onCardGained(occurrence, card)
                is Occurrence.TurnStarting -> onTurnStarting(occurrence, card)
            }
        }
    }
    return fromCards + laterAbilitiesFor(occurrence)
}

/**
 * This player's abilities set up for [occurrence]: at the start of their turn, every one that can
 * still happen. Each must resolve, and removes itself when it does. (Two from one card, Throne
 * Room + Caravan, are two responses with the same source.)
 */
private fun PlayerScope.laterAbilitiesFor(occurrence: Occurrence): List<Response> {
    if (occurrence !is Occurrence.TurnStarting || occurrence.player != player) return emptyList()
    return game.laterAbilities
        .filter { it.player == player && it.isLive(game) }
        .map { ability -> Response(ability.card, mandatory = true, oncePerOccurrence = false) { game.resolve(ability) } }
}

private suspend fun PlayerScope.chooseResponse(occurrence: Occurrence, responses: List<Response>): Response? {
    val mustChoose = responses.any { it.mandatory }
    val prompt = when (occurrence) {
        is Occurrence.AttackPlayed -> "${occurrence.attack.player} played ${occurrence.attack.card.def}. Reveal a Reaction?"
        is Occurrence.CardGained ->
            if (mustChoose) "You gained ${occurrence.gained.card.def}. Choose which ability resolves next"
            else "You gained ${occurrence.gained.card.def}. Use an ability?"
        is Occurrence.TurnStarting -> "Start of your turn. Choose which ability resolves next"
    }
    val subject = when (occurrence) {
        is Occurrence.AttackPlayed -> occurrence.attack.card
        is Occurrence.CardGained -> occurrence.gained.card
        is Occurrence.TurnStarting -> null
    }
    val sources = responses.map { it.source }.distinct()
    val card = chooseCard(prompt, sources, Purpose.REACT, optional = !mustChoose, subject = subject)
        ?: return null
    return responses.first { it.source == card }
}
