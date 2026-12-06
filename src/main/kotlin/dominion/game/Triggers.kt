package dominion.game

import dominion.card.Trigger

/**
 * Something that happened that players may (or must) respond to: an Attack being played, a card
 * having been played, gained, trashed or discarded, a turn starting or ending. "When you buy"
 * will join them.
 *
 * Gaining, trashing and discarding each have one route ([PlayerScope.gain], [PlayerScope.trash],
 * [PlayerScope.discard] and their batch forms), which moves the cards and then raises these.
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
     * [play] has just resolved: "after-play" abilities happen now (Corsair). It comes after each
     * play of a card, so Throne Room's two plays are two of these.
     */
    class CardPlayed(val play: Play) : Occurrence {
        override val firstPlayer: PlayerState get() = play.player
    }

    /**
     * [gainer] just gained [gained], which is where it was gained to. On anyone's turn: the
     * gainer's own abilities (Watchtower, Royal Seal, Border Village), and other players' that
     * watch them (Monkey, Pirate).
     */
    class CardGained(val gainer: PlayerState, val gained: Tracked) : Occurrence {
        override val firstPlayer: PlayerState get() = gainer
        override val subjects: List<CardInstance> get() = listOf(gained.card)
    }

    /**
     * [trasher] just trashed a card from [from], and [trashed] is where it went: the trash, so an
     * ability that takes it back (Fortress) loses track if something moved it first. Whoever an
     * effect tells to trash is who trashes, even when it's another player's card (Swindler's
     * victim). [from] says whose card it was: a card trashed from the Supply (Lurker) was nobody's.
     *
     * Several cards trashed by one effect (Chapel) are trashed at once, and their abilities
     * resolve together afterwards, in one window: one of these per card.
     */
    class CardTrashed(val trasher: PlayerState, val trashed: Tracked, val from: Zone) : Occurrence {
        override val firstPlayer: PlayerState get() = trasher
        override val subjects: List<CardInstance> get() = listOf(trashed.card)
    }

    /**
     * [discarder] just discarded a card from [from] (usually their hand; their play area in
     * Clean-up), and [discarded] is where it went: their discard pile. Putting a card into a
     * discard pile some other way (gaining it there) isn't discarding it.
     *
     * Several cards discarded by one effect (Militia, Cellar, the hand in Clean-up) are discarded
     * at once, and their abilities resolve together afterwards, as for [CardTrashed].
     */
    class CardDiscarded(val discarder: PlayerState, val discarded: Tracked, val from: Zone) : Occurrence {
        override val firstPlayer: PlayerState get() = discarder
        override val subjects: List<CardInstance> get() = listOf(discarded.card)
    }

    /** [player]'s Buy phase is ending: what was set up for then happens now (Treasury). */
    class BuyPhaseEnded(val player: PlayerState) : Occurrence {
        override val firstPlayer: PlayerState get() = player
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
        game.record(GameEvent.LaterAbilityResolved(player.id, card))
        resolveAsPlay(game, effect)
    }
}

/**
 * At the end of [player]'s Buy phase this turn (Treasury). Like [StartOfTurnAbility], it runs as
 * a play of its card, with the same handle to it: so if the card has left play since, "this"
 * can't be moved.
 */
class EndOfBuyPhaseAbility internal constructor(
    player: PlayerState,
    self: Tracked,
    fromDuration: Boolean,
    private val effect: suspend Play.() -> Unit,
) : LaterAbility(player, self, fromDuration) {
    override fun isFor(occurrence: Occurrence) = occurrence is Occurrence.BuyPhaseEnded && occurrence.player == player

    override suspend fun happen(game: Game) = resolveAsPlay(game, effect)
}

/** Runs [effect] as a play of this ability's card, in its player's turn. */
private suspend fun LaterAbility.resolveAsPlay(game: Game, effect: suspend Play.() -> Unit) {
    val turn = game.currentTurn?.takeIf { it.player == player } ?: error("$card's ability resolved outside ${player}'s turn")
    // A value of a function type with a receiver is called like an extension function.
    Play(turn, card, self).effect()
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

/** How long an [OngoingAbility] lasts. */
enum class Lifetime {
    /** Until the end of the turn it was set up in, whoever's that is (Merchant). */
    THIS_TURN,

    /**
     * Until [OngoingAbility.player]'s next turn starts, on anyone's turn (Lighthouse, Monkey,
     * Corsair). The rules count it as one of the Duration's later abilities, so it's tied to the
     * card the same way: it keeps it in play, and a throne-room's replay depends on the
     * throne-room. If its play loses track of the card (2025 rule), it still works for the rest
     * of that turn, and is dropped in that turn's Clean-up with other stopped abilities.
     */
    UNTIL_NEXT_TURN,

    /**
     * While a card stays where it is (Blockade: while the gained card is set aside), which the
     * ability requires through [LaterAbility.alsoRequire]. It doesn't end as its owner's turn
     * starts, and it stops the moment that card moves, even mid-turn: Watchtower trashing the
     * card Blockade gained ends it at once. From a Duration, it keeps the Duration in play until
     * then.
     */
    WHILE_CARD_REMAINS,
}

/**
 * An ongoing ability: in effect from the play that set it up for as long as its [lifetime] says
 * (see [Play.thisTurn] and [Play.untilNextTurn]). The subclass says what it does: either it
 * changes how something works while it lasts ([AttackProtection]), or it triggers on each
 * occurrence it's for ([responseTo]: Monkey, Corsair, Merchant).
 *
 * It never resolves by itself, and setting it off doesn't use it up. Only one lasting until the
 * next turn, from a Duration, is tied to its card ([fromDuration]): a this-turn ability doesn't
 * keep anything in play.
 */
sealed class OngoingAbility(player: PlayerState, self: Tracked, fromDuration: Boolean, val lifetime: Lifetime) :
    LaterAbility(player, self, fromDuration) {
    final override fun isFor(occurrence: Occurrence) = false

    final override suspend fun happen(game: Game) = error("$card's ongoing ability doesn't resolve by itself")

    /**
     * Whether it works right now. One lasting while a card remains stops the moment that card
     * (or its Duration) is lost track of. The others work until they're removed, so one whose
     * play lost track of its Duration still works for the rest of the turn.
     */
    internal fun isInEffect(game: Game): Boolean = lifetime != Lifetime.WHILE_CARD_REMAINS || isLive(game)

    /**
     * What [resolver] may or must do because [occurrence] set this off, or null if it didn't.
     * The resolver isn't always [player]: it's whoever does what the ability says (Corsair's
     * victim trashes their Silver; Monkey's owner draws).
     */
    internal open fun responseTo(occurrence: Occurrence, resolver: PlayerState, game: Game): Response? = null

    /**
     * A response that resolves this for [resolver], logged. It's mandatory: an ability that says
     * "you may" asks inside its effect (Sailor), so it can also end itself only if used.
     */
    protected fun response(game: Game, resolver: PlayerState, resolve: suspend () -> Unit) =
        Response(card, mandatory = true, ability = this) {
            game.record(GameEvent.OngoingAbilityResolved(resolver.id, card))
            resolve()
        }
}

/** Attacks other players play don't affect [player] (Lighthouse). */
class AttackProtection internal constructor(player: PlayerState, self: Tracked, fromDuration: Boolean, lifetime: Lifetime) :
    OngoingAbility(player, self, fromDuration, lifetime)

/**
 * When [gainer] gains a card that [onlyIf] picks out, [doneBy] does [effect]: [player] for
 * Monkey's +1 Card, the gainer for Blockade's Curse. Whoever does it resolves it, so that's who
 * the window asks. See [OngoingScope.whenGains].
 */
class WhenGainsAbility internal constructor(
    player: PlayerState,
    self: Tracked,
    fromDuration: Boolean,
    lifetime: Lifetime,
    private val gainer: PlayerState,
    private val onlyIf: (gained: Tracked) -> Boolean,
    private val doneBy: PlayerState,
    private val effect: suspend TriggerScope.(gained: Tracked) -> Unit,
) : OngoingAbility(player, self, fromDuration, lifetime) {
    override fun responseTo(occurrence: Occurrence, resolver: PlayerState, game: Game): Response? {
        if (occurrence !is Occurrence.CardGained || occurrence.gainer != gainer || resolver != doneBy) return null
        if (!onlyIf(occurrence.gained)) return null
        return response(game, doneBy) { TriggerScope(game, doneBy, this).effect(occurrence.gained) }
    }
}

/**
 * After [playedBy] plays a card that [onlyIf] picks out, they do [effect] to that play: Corsair
 * makes its victim trash it, Merchant gives +$1. [onlyIf] is the trigger condition, so plays it
 * doesn't pick out don't set the ability off at all.
 */
class AfterPlaysAbility internal constructor(
    player: PlayerState,
    self: Tracked,
    fromDuration: Boolean,
    lifetime: Lifetime,
    private val playedBy: PlayerState,
    private val onlyIf: Play.() -> Boolean,
    private val effect: suspend Play.() -> Unit,
) : OngoingAbility(player, self, fromDuration, lifetime) {
    override fun responseTo(occurrence: Occurrence, resolver: PlayerState, game: Game): Response? {
        if (occurrence !is Occurrence.CardPlayed || resolver != playedBy) return null
        val play = occurrence.play
        if (play.player != playedBy || !play.onlyIf()) return null
        return response(game, playedBy) { play.effect() }
    }
}

/** Whether an ongoing ability makes [player] unaffected by other players' Attacks right now (Lighthouse). */
internal fun Game.isProtectedFromAttacks(player: PlayerState): Boolean =
    laterAbilities.any { it is AttackProtection && it.player == player && it.isInEffect(this) }

/** At the very start of [player]'s turn, before anything else: what they set up until then ends. */
internal fun Game.endOngoingAbilities(player: PlayerState) {
    laterAbilities.removeAll { it is OngoingAbility && it.lifetime == Lifetime.UNTIL_NEXT_TURN && it.player == player }
}

/** At the very end of a turn: everything set up for this turn ends, whoever set it up. */
internal fun Game.endThisTurnAbilities() {
    laterAbilities.removeAll { it is OngoingAbility && it.lifetime == Lifetime.THIS_TURN || it is EndOfBuyPhaseAbility }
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
    /**
     * What counts as the same ability, for [oncePerOccurrence]: the source card, unless one card
     * has several abilities that each trigger (Throne Room + Monkey: two, each drawing a card).
     */
    internal val ability: Any = source,
    val resolve: suspend () -> Unit,
) {
    /**
     * Whether resolving this before or after a copy's makes no difference: an ongoing ability,
     * or a later one that doesn't keep its card in play. A Duration's own later abilities do
     * keep it there, so which resolves first decides which card stays (two Outposts).
     */
    internal val orderCantMatter: Boolean
        get() = when (ability) {
            is OngoingAbility -> true
            is LaterAbility -> !ability.fromDuration
            else -> false
        }
}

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
internal suspend fun Game.respondTo(occurrence: Occurrence) = respondTo(listOf(occurrence))

/**
 * One trigger window for several [occurrences] that happened at once: the cards one effect
 * trashed or discarded together (Chapel, Militia). All of them have happened before anything
 * responds, so the abilities they set off are concurrent: each player resolves theirs in the
 * order they choose, whichever card set each one off. Once-only abilities resolve once per
 * occurrence, so an ability set off by two of the cards ("when you trash a card": Priest)
 * resolves twice.
 *
 * They're one player's doing, so that player is asked first. See the single-occurrence form
 * for how the window works.
 */
internal suspend fun Game.respondTo(occurrences: List<Occurrence>) {
    if (occurrences.isEmpty()) return
    val first = occurrences.first().firstPlayer
    require(occurrences.all { it.firstPlayer == first }) { "Occurrences in one window must all start with one player" }
    val order = listOf(first) + playersAfter(first)
    // Once-only abilities that have resolved, each with the occurrence that set it off. `to`
    // makes a Pair, which compares by its two halves, so the pair works as a key.
    val used = mutableSetOf<Pair<Occurrence, Any>>()
    var i = 0
    while (i < order.size) {
        val scope = PlayerScope(this, order[i])
        val offers = occurrences.flatMap { occurrence ->
            scope.responsesTo(occurrence)
                .filterNot { it.oncePerOccurrence && (occurrence to it.ability) in used }
                .map { Offer(occurrence, it) }
        }
        val responses = offers.map { it.response }
        val chosen = when {
            offers.isEmpty() -> null
            // Nothing to choose: only responses that must happen, all from one card (Throne Room +
            // Caravan), or from copies of one card whose order can't matter (two Merchants on
            // the first Silver, two Treasuries). Two Outposts are different: which goes first
            // decides which card stays in play, so the player picks.
            responses.all { it.mandatory } && (
                responses.distinctBy { it.source }.size == 1 ||
                    responses.all { it.orderCantMatter } && responses.distinctBy { it.source.def }.size == 1
                ) -> offers[0]
            else -> scope.chooseResponse(occurrences, offers)
        }
        if (chosen == null) {
            i += 1 // this player is done, unless someone after them does something
        } else {
            // A destructuring declaration: names the parts of the Offer in one go.
            val (occurrence, response) = chosen
            if (response.oncePerOccurrence) used += occurrence to response.ability
            response.resolve()
            i = 0
        }
    }
}

/**
 * A response on offer in a window, with the occurrence that set it off. A data class gets
 * `component1()`/`component2()` for free, which is what lets `val (occurrence, response) = …`
 * take it apart.
 */
private data class Offer(val occurrence: Occurrence, val response: Response)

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
                // No card in hand or play reacts to plays yet (Royal Carriage, Citadel will).
                is Occurrence.CardPlayed -> null
                is Occurrence.CardGained -> onCardGained(occurrence, card)
                is Occurrence.CardTrashed -> onCardTrashed(occurrence, card)
                is Occurrence.CardDiscarded -> onCardDiscarded(occurrence, card)
                is Occurrence.TurnStarting -> onTurnStarting(occurrence, card)
                is Occurrence.BuyPhaseEnded -> null
                // No card responds between turns: only abilities set up for then (below).
                is Occurrence.TurnEnded -> null
            }
        }
    }
    return fromCards + laterAbilitiesFor(occurrence) + ongoingAbilitiesFor(occurrence)
}

/**
 * Ongoing abilities [occurrence] sets off for this player to resolve, whoever's they are. Each
 * must resolve, once per occurrence, and stays for the next one. See [OngoingAbility.isInEffect]
 * for which still work after their card was lost track of.
 */
private fun PlayerScope.ongoingAbilitiesFor(occurrence: Occurrence): List<Response> =
    game.laterAbilities.filterIsInstance<OngoingAbility>()
        .filter { it.isInEffect(game) }
        .mapNotNull { it.responseTo(occurrence, player, game) }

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
        .map { ability -> Response(ability.card, mandatory = true, oncePerOccurrence = false, ability = ability) { game.resolve(ability) } }
}

/**
 * Asks this player which of [offers] resolves next, or (if none must) whether to use one at all.
 * [occurrences] are the window's: one, or a batch of the same kind (the cards Chapel trashed).
 */
private suspend fun PlayerScope.chooseResponse(occurrences: List<Occurrence>, offers: List<Offer>): Offer? {
    val mustChoose = offers.any { it.response.mandatory }
    val next = if (mustChoose) "Choose which ability resolves next" else "Use an ability?"
    val occurrence = occurrences.first()
    val prompt = when (occurrence) {
        is Occurrence.AttackPlayed -> "${occurrence.attack.player} played ${occurrence.attack.card.def}. Reveal a Reaction?"
        is Occurrence.CardPlayed -> "You played ${occurrence.play.card.def}. Choose which ability resolves next"
        // Someone else's gain can set off your abilities too (Monkey), and so can their trashing
        // one of your cards (Swindler).
        is Occurrence.CardGained -> "${who(occurrence.gainer)} gained ${occurrence.gained.card.def}. $next"
        is Occurrence.CardTrashed -> "${who(occurrence.trasher)} trashed ${names(occurrences)}. $next"
        is Occurrence.CardDiscarded -> "${who(occurrence.discarder)} discarded ${names(occurrences)}. $next"
        is Occurrence.TurnStarting -> "Start of your turn. Choose which ability resolves next"
        is Occurrence.BuyPhaseEnded -> "End of your Buy phase. Choose which ability resolves next"
        is Occurrence.TurnEnded -> "End of your turn. Choose which ability resolves next"
    }
    // The card the choice is about, for bots: only when there's just the one.
    val subject = occurrences.singleOrNull()?.let {
        when (it) {
            is Occurrence.AttackPlayed -> it.attack.card
            is Occurrence.CardPlayed -> it.play.card
            is Occurrence.CardGained -> it.gained.card
            is Occurrence.CardTrashed -> it.trashed.card
            is Occurrence.CardDiscarded -> it.discarded.card
            is Occurrence.TurnStarting, is Occurrence.TurnEnded, is Occurrence.BuyPhaseEnded -> null
        }
    }
    val sources = offers.map { it.response.source }.distinct()
    val card = chooseCard(prompt, sources, Purpose.REACT, optional = !mustChoose, subject = subject)
        ?: return null
    return offers.first { it.response.source == card }
}

/** "You", or the other player's name, to start a prompt. */
private fun PlayerScope.who(other: PlayerState): String = if (other == player) "You" else other.name

/** The cards a batch of trash or discard occurrences is about, for a prompt: "Copper, Estate". */
private fun names(occurrences: List<Occurrence>): String = occurrences.joinToString { occurrence ->
    when (occurrence) {
        is Occurrence.CardTrashed -> occurrence.trashed.card.def.name
        is Occurrence.CardDiscarded -> occurrence.discarded.card.def.name
        else -> error("$occurrence isn't about a trashed or discarded card")
    }
}
