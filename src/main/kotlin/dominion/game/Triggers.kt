package dominion.game

import dominion.card.Trigger

/**
 * Something that happened that players may (or must) respond to: an Attack being played, a card
 * being gained, a turn starting or ending. "When you trash" and "when you discard" will join them.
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

    /**
     * [player]'s turn just ended, and the next hasn't started: what was set up for between turns
     * happens now (Outpost's extra turn). [player] counts as the current player.
     */
    class TurnEnded(val player: PlayerState) : Occurrence {
        override val firstPlayer: PlayerState get() = player
    }
}

/**
 * An ability a card set up to happen later. Each subclass says when: [StartOfTurnAbility]
 * (Caravan) or [AfterTurnAbility] (Outpost). "The next time…" Durations (Cage, Search) will be
 * another.
 *
 * It belongs to the game, not to the card: the card is just where it came from. [player] is who
 * resolves it, not necessarily who it affects (Possession will give someone else an extra turn).
 *
 * A Duration's own abilities ([fromDuration]) are tied to it (2025 rule): they happen only if the
 * play that set them up hasn't lost track of the card ([self]), nor of anything else they were
 * made to depend on ([alsoRequire]: a throne-room makes its replays depend on itself), and while
 * they're pending the card stays in play. Other cards' abilities (Possession's extra turn) aren't:
 * nothing stops them, and the card is discarded as usual.
 */
sealed class LaterAbility(val player: PlayerState, internal val self: Tracked, val fromDuration: Boolean) {
    private val required = if (fromDuration) mutableListOf(self) else mutableListOf()

    /** The card that set this up. */
    val card: CardInstance get() = self.card

    /** Makes this happen only if [handle]'s card is still where it was too. */
    fun alsoRequire(handle: Tracked) {
        required += handle
    }

    internal fun isLive(game: Game): Boolean = required.all(game::isTrackable)

    /** Whether [occurrence] is when this happens. */
    internal abstract fun isFor(occurrence: Occurrence): Boolean

    /** Does what was set up. Called once, and only while [isLive]. */
    internal abstract suspend fun happen(game: Game)
}

/**
 * At the start of [player]'s next turn (Caravan's +1 Card). It runs as a play of its card in
 * that turn, so bonuses work as usual.
 */
class StartOfTurnAbility internal constructor(
    player: PlayerState,
    self: Tracked,
    fromDuration: Boolean,
    private val effect: suspend Play.() -> Unit,
) : LaterAbility(player, self, fromDuration) {
    override fun isFor(occurrence: Occurrence) = occurrence is Occurrence.TurnStarting && occurrence.player == player

    override suspend fun happen(game: Game) {
        val turn = game.currentTurn?.takeIf { it.player == player } ?: error("$card's ability resolved outside ${player}'s turn")
        game.record(GameEvent.LaterAbilityResolved(player.id, card))
        // A value of a function type with a receiver is called like an extension function.
        Play(turn, card, self).effect()
    }
}

/**
 * Right after the turn it was set up in, whoever's turn that was. Every after-turn ability in
 * today's cards is an extra turn (see [Play.takeExtraTurn]), so that's all this does: [taker]
 * takes one, if [onlyIf] still holds now that the turn has ended.
 */
class AfterTurnAbility internal constructor(
    player: PlayerState,
    self: Tracked,
    fromDuration: Boolean,
    private val taker: PlayerState,
    private val onlyIf: Game.() -> Boolean,
) : LaterAbility(player, self, fromDuration) {
    override fun isFor(occurrence: Occurrence) = occurrence is Occurrence.TurnEnded

    override suspend fun happen(game: Game) {
        if (game.onlyIf()) game.takeTurn(taker, extra = true)
    }
}

/**
 * What one play of a Duration set up for later: just its own abilities, not those of cards it
 * played in turn, and only those tied to it ([LaterAbility.fromDuration]). A throne-room looks at
 * these to know whether to stay in play (see [Play.playAsThroneRoom]).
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
 * In Clean-up: forgets later abilities that can no longer happen, then holds that have ended or
 * whose card has left play (in that order, since a throne-room's hold lasts while its Duration's
 * abilities do). Everyone's, not just the turn player's: Clean-up discards other players' cards
 * in play too. A lost-track ability can never happen again, so dropping it early changes nothing.
 */
internal fun Game.dropWhatEnded() {
    laterAbilities.removeAll { !it.isLive(this) }
    inPlayHolds.removeAll { it.card !in it.player.inPlay || !it.lasts() }
}

/** The cards in [player]'s play area that stay there through Clean-up: Durations, and whatever holds keep. */
internal fun Game.cardsKeptInPlay(player: PlayerState): Set<CardInstance> {
    val durations = laterAbilities.filter { it.player == player && it.fromDuration }.map { it.card }
    val held = inPlayHolds.filter { it.player == player }.map { it.card }
    return (durations + held).filterTo(HashSet()) { it in player.inPlay }
}

/** Runs [ability] now, once: it's forgotten either way, and does nothing if it was lost track of. */
private suspend fun Game.resolve(ability: LaterAbility) {
    laterAbilities.remove(ability)
    if (ability.isLive(this)) ability.happen(this)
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
                // No card responds between turns: only abilities set up for then (below).
                is Occurrence.TurnEnded -> null
            }
        }
    }
    return fromCards + laterAbilitiesFor(occurrence)
}

/**
 * This player's abilities set up for [occurrence], every one that can still happen. Each must
 * resolve, and removes itself when it does. (Two from one card, Throne Room + Caravan, are two
 * responses with the same source.)
 */
private fun PlayerScope.laterAbilitiesFor(occurrence: Occurrence): List<Response> {
    // The game ends at the end of a turn, and then nothing set up for between turns happens:
    // no extra turn. Checked on every pass, since the game can end during an extra turn.
    if (occurrence is Occurrence.TurnEnded && game.isOver) return emptyList()
    return game.laterAbilities
        .filter { it.player == player && it.isFor(occurrence) && it.isLive(game) }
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
        is Occurrence.TurnEnded -> "End of your turn. Choose which ability resolves next"
    }
    val subject = when (occurrence) {
        is Occurrence.AttackPlayed -> occurrence.attack.card
        is Occurrence.CardGained -> occurrence.gained.card
        is Occurrence.TurnStarting, is Occurrence.TurnEnded -> null
    }
    val sources = responses.map { it.source }.distinct()
    val card = chooseCard(prompt, sources, Purpose.REACT, optional = !mustChoose, subject = subject)
        ?: return null
    return responses.first { it.source == card }
}
