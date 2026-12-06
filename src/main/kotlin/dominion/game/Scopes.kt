package dominion.game

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Playable
import dominion.card.Treasure
import dominion.cards.Curse

/**
 * Everything that can be done to or by one player: their zones, the primitives applied to
 * them, and their decisions. Card code runs with one of these as `this`: a [Play] for the
 * player whose card it is, or a plain `PlayerScope` for each victim inside [Play.attack].
 *
 * It's a short-lived view (game + player), not stored state, so creating one is free.
 */
@CardCode
open class PlayerScope internal constructor(override val game: Game, val player: PlayerState) : CardQueries {

    val hand: Zone get() = player.hand
    val deck: Deck get() = player.deck
    val discardPile: Zone get() = player.discard
    val inPlay: Zone get() = player.inPlay
    val tavernMat: Zone get() = player.tavernMat

    /** The other players, in turn order starting from the one on this player's left. */
    val others: List<PlayerScope> get() = game.playersAfter(player).map { PlayerScope(game, it) }

    // ---- Moving cards ----

    fun draw(count: Int = 1): List<CardInstance> = game.draw(player, count)

    // Gaining, trashing and discarding set off abilities ("when you gain / trash / discard…"),
    // so each has one route, here: it moves the cards, then opens a trigger window. Every other
    // way of doing them (Play.trashThis, discardFromDeck, Clean-up) comes through these. Game's
    // own gain, trash and discard only move cards; see [BypassesTriggers].
    //
    // They're `suspend` because a window may ask players things. Kotlin only lets a suspend
    // function be called from another one (or from an inline lambda inside one, like `forEach`),
    // which is why the callers of these are suspend too.

    /**
     * Gains a [card] from the Supply, then lets when-gain abilities respond (Watchtower).
     *
     * Returns the gained card as it was the moment it was gained, or null if there was none to
     * gain. If a when-gain ability has moved it since, the handle has lost track of it, so an
     * effect that goes on to move "the gained card" (Replace) correctly does nothing.
     */
    // `@OptIn` is this function's consent to call Game's fenced-off gain; see [BypassesTriggers].
    @OptIn(BypassesTriggers::class)
    suspend fun gain(card: CardDef, to: Zone = discardPile, placement: Placement = Placement.Top): Tracked? =
        afterGaining(game.gain(player, card, to, placement))

    /** Gains this particular card from wherever it is (the trash, for Lurker). See the other [gain]. */
    @OptIn(BypassesTriggers::class)
    suspend fun gain(card: CardInstance, to: Zone = discardPile, placement: Placement = Placement.Top): Tracked? =
        afterGaining(game.gain(player, card, to, placement))

    private suspend fun afterGaining(gained: CardInstance?): Tracked? {
        val tracked = game.track(gained ?: return null)
        game.currentTurn?.recordGain(player, tracked.card)
        game.respondTo(Occurrence.CardGained(player, tracked))
        return tracked
    }

    /**
     * Trashes [card], then lets when-trash abilities respond (Fortress). This player is the one
     * who trashes it, even when another player's card says to (Swindler). False if it couldn't
     * be moved.
     */
    suspend fun trash(card: CardInstance): Boolean = trash(game.track(card))

    /** Trashes a tracked card, unless it has moved since it was tracked (Watchtower's "that card"). */
    suspend fun trash(card: Tracked): Boolean = trashAtOnce(listOf(card)).isNotEmpty()

    /**
     * Trashes [cards] at once (Chapel), then lets when-trash abilities respond to all of them, in
     * one window. Returns the cards trashed.
     */
    suspend fun trashAll(cards: Iterable<CardInstance>): List<CardInstance> = trashAtOnce(cards.map(game::track))

    /** The one route for trashing: every card moves before anything responds. */
    @OptIn(BypassesTriggers::class)
    private suspend fun trashAtOnce(cards: List<Tracked>): List<CardInstance> {
        val trashed = cards.mapNotNull { card ->
            if (!game.trash(card)) return@mapNotNull null // lost track of, so it stays where it is
            Occurrence.CardTrashed(player, game.track(card.card), from = card.zone)
        }
        game.respondTo(trashed)
        return trashed.map { it.trashed.card }
    }

    /** Discards [card] (from the hand, unless it says otherwise), then lets when-discard abilities respond (Tunnel). */
    suspend fun discard(card: CardInstance): Boolean = discard(game.track(card))

    /** Discards a tracked card, unless it has moved since it was tracked. */
    suspend fun discard(card: Tracked): Boolean = discardAtOnce(listOf(card)).isNotEmpty()

    /**
     * Discards [cards] at once (Cellar, Militia, the hand in Clean-up), then lets when-discard
     * abilities respond to all of them, in one window. So a Watchtower discarded along with a
     * Tunnel has left the hand before Tunnel's Gold is gained. Returns the cards discarded.
     */
    suspend fun discardAll(cards: Iterable<CardInstance>): List<CardInstance> = discardAtOnce(cards.map(game::track))

    /** The one route for discarding: every card moves before anything responds. */
    @OptIn(BypassesTriggers::class)
    private suspend fun discardAtOnce(cards: List<Tracked>): List<CardInstance> {
        val discarded = cards.mapNotNull { card ->
            require(card.zone.owner == player.id) { "$player can't discard $card: it isn't theirs" }
            if (!game.discard(card)) return@mapNotNull null
            Occurrence.CardDiscarded(player, game.track(card.card), from = card.zone)
        }
        game.respondTo(discarded)
        return discarded.map { it.discarded.card }
    }

    fun putOnDeck(card: CardInstance): Boolean = game.move(card, deck)

    /** Returns [card] to the Supply pile it belongs to (Ambassador). False if it has none. */
    fun returnToSupply(card: CardInstance): Boolean = game.returnToSupply(card)

    /** Whether a copy of [def] could go back to the Supply: it has a pile there, even an empty one. */
    fun canReturnToSupply(def: CardDef): Boolean = game.supply.homePileOf(def) != null

    /** Looks at the bottom card of the deck without moving it (Pearl Diver). See [Game.bottomOfDeck]. */
    fun lookAtBottomOfDeck(): CardInstance? = game.bottomOfDeck(player)

    /** Puts an Embargo token on [pile] (Embargo). See [Supply.embargoTokensOn]. */
    fun addEmbargoToken(pile: SupplyPile) {
        val total = game.supply.addEmbargoToken(pile)
        game.record(GameEvent.EmbargoTokenAdded(player.id, pile.name, total))
    }

    /** Puts a Coin token on this player's Pirate Ship mat. */
    fun addPirateShipToken() {
        player.pirateShipTokens += 1
        game.record(GameEvent.PirateShipTokenAdded(player.id, player.pirateShipTokens))
    }

    /** Puts a tracked card on the deck, unless it has moved since it was tracked. */
    fun putOnDeck(card: Tracked): Boolean = game.move(card, deck)

    /**
     * Discards [count] cards from the hand, as the player chooses (all of them if there are
     * fewer). Returns the discarded cards.
     */
    suspend fun discardFromHand(count: Int): List<CardInstance> =
        chooseCards("Discard $count cards", hand, Purpose.DISCARD, count, count).also { discardAll(it) }

    /** Sets the top card of the deck aside in [to] (shuffling first if needed), unseen: Native Village. */
    fun setAsideFromDeck(to: Zone): CardInstance? =
        game.moveFromDeck(player, 1, to, MoveReason.SET_ASIDE).singleOrNull()

    /** Discards the top card of the deck (shuffling first if needed) and returns it. */
    suspend fun discardFromDeck(): CardInstance? = game.topOfDeck(player)?.also { discard(it) }

    /** Trashes the top card of the deck (shuffling first if needed) and returns it (Swindler). */
    suspend fun trashFromDeck(): CardInstance? = game.topOfDeck(player)?.also { trash(it) }

    /** Reveals the top card of the deck into [into], for effects that reveal one at a time (Saboteur). */
    fun revealNextFromDeck(into: Zone): CardInstance? =
        game.moveFromDeck(player, 1, into, MoveReason.PUT).singleOrNull()?.also { reveal(it) }

    /** Reveals up to [count] cards from the top of the deck, setting them aside while they're handled. */
    fun revealFromDeck(count: Int): Zone =
        takeFromDeck(count, "revealed").also { reveal(it.toList()) }

    /** Takes up to [count] cards from the top of the deck to look at privately. */
    fun lookAtFromDeck(count: Int): Zone = takeFromDeck(count, "looking at")

    /**
     * Plays [card] right now, outside the usual plays in your Action and Buy phases, on whoever's
     * turn it is: Pirate reacting to a gain, Sailor playing a gained Duration. It goes into your
     * play area and uses no Action. Does nothing and returns false if [card] has been lost track
     * of (Sailor can't play a gained card that Watchtower moved, nor play one card twice).
     */
    suspend fun playNow(card: Tracked): Boolean {
        val turn = game.currentTurn ?: return false
        if (!game.isTrackable(card)) return false
        turn.play(card.card, by = player)
        return true
    }

    /** A fresh zone for cards an effect sets aside (Library). */
    fun newSetAsideZone(name: String = "set aside"): Zone = Zone(name, player.id)

    /** A fresh zone for cards set aside face up across turns (Blockade), shown to everyone. */
    fun newFaceUpZone(name: String): FaceUpZone = FaceUpZone(name, player.id)

    /**
     * Sets [card] aside face down in a zone of its own called [name] (Haven): still this player's
     * card, but only they know which it is. Returns a handle for getting it back later.
     */
    fun setAsideFaceDown(card: CardInstance, name: String): Tracked {
        val zone = FaceDownZone(name, player.id)
        game.move(card, zone, reason = MoveReason.SET_ASIDE)
        return game.track(card)
    }

    /** What [card] costs right now (see [Game.costOf]). */
    fun costOf(card: CardDef): Int = game.costOf(card)

    fun reveal(card: CardInstance) = reveal(listOf(card))

    fun reveal(cards: List<CardInstance>) {
        if (cards.isNotEmpty()) game.record(GameEvent.Revealed(player.id, cards))
    }

    private fun takeFromDeck(count: Int, zoneName: String): Zone =
        newSetAsideZone(zoneName).also { game.moveFromDeck(player, count, it, MoveReason.PUT) }

    // ---- Decisions ----

    /**
     * Asks this player to choose between [min] and [max] cards from [from] that pass [filter].
     * If there aren't enough options, they choose as many as they can.
     */
    suspend fun chooseCards(
        prompt: String,
        from: Iterable<CardInstance>,
        purpose: Purpose,
        min: Int = 0,
        max: Int = Int.MAX_VALUE,
        subject: CardInstance? = null,
        thenGain: ThenGain? = null,
        filter: (CardInstance) -> Boolean = { true },
    ): List<CardInstance> {
        val options = from.filter(filter)
        val most = minOf(max, options.size)
        val least = minOf(min, most)
        if (most == 0) return emptyList()
        val chosen = player.decider.chooseCards(game, player, CardChoice(prompt, purpose, options, least, most, subject, thenGain))
        require(chosen.size in least..most) { "$player chose ${chosen.size} cards for \"$prompt\"; needed $least to $most" }
        require(chosen.toSet().size == chosen.size && options.containsAll(chosen)) {
            "$player chose cards that weren't options for \"$prompt\": $chosen"
        }
        return chosen
    }

    /** Asks for one card. Returns null if [optional] and the player declines, or if there's nothing to choose. */
    suspend fun chooseCard(
        prompt: String,
        from: Iterable<CardInstance>,
        purpose: Purpose,
        optional: Boolean,
        subject: CardInstance? = null,
        thenGain: ThenGain? = null,
        filter: (CardInstance) -> Boolean = { true },
    ): CardInstance? =
        chooseCards(prompt, from, purpose, min = if (optional) 0 else 1, max = 1, subject, thenGain, filter).singleOrNull()

    /** Asks the player to choose a card from the Supply that passes [filter], without gaining it. */
    suspend fun chooseFromSupply(
        prompt: String,
        purpose: Purpose,
        optional: Boolean = false,
        filter: (CardDef) -> Boolean,
    ): CardDef? {
        val available = game.supply.topCards
        return chooseCard(prompt, available, purpose, optional) { filter(it.def) }?.def
    }

    /** Asks the player to choose a card from the Supply that passes [filter], and gains it. */
    suspend fun gainCard(
        prompt: String,
        to: Zone = discardPile,
        placement: Placement = Placement.Top,
        optional: Boolean = false,
        filter: (CardDef) -> Boolean,
    ): Tracked? {
        val choice = chooseFromSupply(prompt, Purpose.GAIN, optional, filter) ?: return null
        return gain(choice, to, placement)
    }

    /**
     * "Gain a card costing up to $[limit]", the most common gain. The prompt and the filter are
     * both made from [limit], so they can't disagree. The prompt mentions [to] if it's the hand,
     * and [optional] if it is ("You may gain").
     */
    suspend fun gainCardCostingUpTo(limit: Int, to: Zone = discardPile, optional: Boolean = false): Tracked? {
        val verb = if (optional) "You may gain" else "Gain"
        return gainCard("$verb a card${toWhere(to)} ${CostRelation.UP_TO.describe(limit)}", to, optional = optional) {
            costOf(it) <= limit
        }
    }

    /**
     * The gain that follows trashing [trashed] (Remodel, Upgrade, Mine), as [thenGain] describes
     * it: the same value the player was shown when choosing what to trash, so the two can't differ.
     */
    suspend fun gainCardFor(trashed: CardInstance, thenGain: ThenGain, to: Zone = discardPile): Tracked? {
        val limit = costOf(trashed.def) + thenGain.costChange
        val what = thenGain.description ?: "a card"
        return gainCard("Gain $what${toWhere(to)} ${thenGain.relation.describe(limit)}", to) {
            thenGain.allows(trashed.def, it, ::costOf)
        }
    }

    /** " to your hand" for a gain to the hand, for prompts; nothing for the usual discard pile. */
    private fun toWhere(to: Zone): String = if (to === hand) " to your hand" else ""

    /**
     * "Trash a card from your hand", when it isn't optional: the start of Remodel and its kind.
     * [thenGain] tells the player what the card will turn into. Returns the trashed card, or null
     * with an empty hand.
     */
    suspend fun trashFromHand(thenGain: ThenGain? = null): CardInstance? {
        val card = chooseCard("Trash a card from your hand", hand, Purpose.TRASH, optional = false, thenGain = thenGain) ?: return null
        trash(card)
        return card
    }

    suspend fun chooseOption(prompt: String, options: List<String>): Int {
        val index = player.decider.chooseOption(game, player, prompt, options)
        require(index in options.indices) { "$player chose option $index of ${options.size} for \"$prompt\"" }
        return index
    }

    suspend fun yesNo(prompt: String): Boolean = chooseOption(prompt, listOf("Yes", "No")) == 0

    /**
     * "Choose two: …; the choices must be different" (Pawn, Courtier). The player picks [count]
     * different options in one go, since they're chosen before any of them happens. Returns
     * their indexes in the order the card lists them, which is the order they happen in.
     */
    suspend fun chooseOptions(prompt: String, options: List<String>, count: Int): List<Int> {
        if (count <= 0) return emptyList()
        if (count >= options.size) return options.indices.toList() // no choice to make
        val chosen = player.decider.chooseOptions(game, player, prompt, options, count)
        require(chosen.size == count && chosen.toSet().size == count && chosen.all { it in options.indices }) {
            "$player chose options $chosen for \"$prompt\"; needed $count different ones of ${options.size}"
        }
        return chosen.sorted()
    }

    /** Puts [cards] onto the deck in an order the player chooses. */
    suspend fun putOnDeckInOrder(prompt: String, cards: List<CardInstance>) {
        val order = if (cards.size <= 1) cards else player.decider.orderCards(game, player, prompt, cards)
        require(order.size == cards.size && order.toSet() == cards.toSet()) { "$player's order isn't a rearrangement of $cards" }
        for (card in order.asReversed()) putOnDeck(card) // last one put down ends up on top
    }

    // ---- Common effects ----

    suspend fun discardDownTo(handSize: Int) {
        val excess = hand.size - handSize
        if (excess <= 0) return
        discardAll(chooseCards("Discard down to $handSize cards in hand", hand, Purpose.DISCARD, excess, excess))
    }

    override fun toString() = player.name
}

/** The instructions a play follows, as a function that runs with the [Play] as `this`. */
typealias Instructions = suspend Play.() -> Unit

/** The four bonuses printed in bold on cards. */
enum class Bonus { CARDS, ACTIONS, BUYS, COINS }

/** The parts of a turn. [START] is the start of the turn, before the Action phase. */
enum class Phase { START, ACTION, BUY, CLEAN_UP }

/** One player's turn: the per-turn counters and the record of what was played. */
class Turn internal constructor(game: Game, player: PlayerState) : PlayerScope(game, player) {
    // Readable by anyone, changed only through [giveBonus] and the turn's own phases.
    var actions = 1
        private set
    var buys = 1
        private set
    var coins = 0
        private set

    /** The phase the turn is in. */
    var phase = Phase.START
        private set

    /** Who played what, in order: other players can play cards on this turn too (Pirate). */
    private val playLog = mutableListOf<Pair<PlayerState, CardInstance>>()

    /** One card gained on this turn: by whom, and in which phase. */
    private class Gain(val player: PlayerState, val card: CardInstance, val phase: Phase)

    /** Every card gained on this turn, by anyone, in order. */
    private val gainLog = mutableListOf<Gain>()

    internal fun recordGain(player: PlayerState, card: CardInstance) {
        gainLog += Gain(player, card, phase)
    }

    /**
     * The cards [by] gained on this turn, in order, or only those gained in [inPhase] (Treasury:
     * this Buy phase). Each is the card itself, wherever it is now.
     */
    fun gainedBy(by: PlayerState, inPhase: Phase? = null): List<CardInstance> =
        gainLog.filter { it.player == by && (inPhase == null || it.phase == inPhase) }.map { it.card }
    private val costChanges = mutableListOf<(CardDef, Int) -> Int>()
    private val coinValueChanges = mutableListOf<(CardInstance, Int) -> Int>()
    private val bonusChanges = mutableListOf<(Bonus, Int) -> Int>()

    /** Every card this turn's player played this turn, once per play (Throne Room counts twice). */
    val played: List<CardInstance> get() = playedBy(player)

    /** Every card [by] played this turn, once per play: "this turn" for them too, on someone else's turn. */
    fun playedBy(by: PlayerState): List<CardInstance> = playLog.filter { it.first == by }.map { it.second }

    fun timesPlayed(card: CardDef): Int = played.count { it.def == card }

    /**
     * Changes what cards cost for the rest of this turn (Bridge). [change] gets a card and its cost
     * so far, and returns the new cost. [Game.costOf] applies every change, then rounds up to 0.
     */
    fun changeCostsThisTurn(change: (card: CardDef, cost: Int) -> Int) {
        costChanges += change
    }

    /** Changes how much $ Treasures make for the rest of this turn (Coppersmith). */
    fun changeCoinValuesThisTurn(change: (card: CardInstance, value: Int) -> Int) {
        coinValueChanges += change
    }

    /**
     * Changes the bonuses cards give for the rest of this turn (Snowy Village: +Actions become 0).
     * [change] gets each bonus and its amount so far, and returns the new amount. Bonuses already
     * given aren't touched: effects are immediate, so this only affects later ones.
     */
    fun changeBonusesThisTurn(change: (bonus: Bonus, amount: Int) -> Int) {
        bonusChanges += change
    }

    /** What +[amount] [bonus] would give right now, after this turn's changes ("+4 Actions" after Snowy Village: 0). */
    fun adjustBonus(bonus: Bonus, amount: Int): Int = bonusChanges.fold(amount) { soFar, change -> change(bonus, soFar) }

    // `fold` threads a value through a list: start with the cost, apply each change in turn.
    internal fun adjustCost(card: CardDef, cost: Int): Int = costChanges.fold(cost) { soFar, change -> change(card, soFar) }

    internal fun adjustCoinValue(card: CardInstance, value: Int): Int =
        coinValueChanges.fold(value) { soFar, change -> change(card, soFar) }

    /**
     * Every +Cards, +Actions, +Buys and +$ from a card's instructions comes through here, with the
     * play that gave it, so effects that change bonuses step in at this one place: Snowy Village
     * through [changeBonusesThisTurn]. (Way of the Chameleon, which turns +Cards into +$, will
     * need changes that can swap the kind of bonus, not just the amount.)
     */
    internal fun giveBonus(bonus: Bonus, amount: Int, from: Play) {
        // Another player's card played on this turn (Pirate as a Reaction): their own pools are
        // empty on someone else's turn and nothing uses them, so only +Cards does anything. And
        // this turn's changes (Snowy Village) are for this turn's player.
        if (from.player != player) {
            if (bonus == Bonus.CARDS) from.draw(amount)
            return
        }
        val adjusted = adjustBonus(bonus, amount)
        when (bonus) {
            Bonus.CARDS -> draw(adjusted)
            Bonus.ACTIONS -> actions += adjusted
            Bonus.BUYS -> buys += adjusted
            Bonus.COINS -> coins += adjusted
        }
    }

    /**
     * Plays [card]: puts it into [by]'s play area (from wherever it is) and resolves it [times]
     * times. Every resolution shares one [Tracked] handle, so "trash this" can only work once.
     * Returns what each play set up for later, for a throne-room to look at.
     *
     * [by] is usually this turn's player, but not always: Pirate is played by whoever reacts
     * with it. Their card is discarded in this turn's Clean-up, unless something keeps it.
     */
    suspend fun play(card: CardInstance, times: Int = 1, by: PlayerState = player): List<PlayOutcome> {
        require(card.def is Playable) { "${card.def} can't be played" }
        if (game.zoneOf(card) !== by.inPlay) game.move(card, by.inPlay, reason = MoveReason.PLAY)
        return resolve(card, game.track(card), times, leftIn = null, by)
    }

    /**
     * Plays [card] without moving it: "play a card from the Supply, leaving it there" (Band of
     * Misfits). It never enters play, so it's lost track of from the start: "trash this" (Feast)
     * fails, Mining Village doesn't offer to, and Clean-up doesn't discard it. It's still a play,
     * so it counts for Conspirator, and an Attack still lets others react.
     */
    suspend fun playLeavingIt(card: CardInstance, by: PlayerState = player): PlayOutcome {
        require(card.def is Playable) { "${card.def} can't be played" }
        return resolve(card, game.lostTrackOf(card), times = 1, leftIn = game.zoneOf(card), by).single()
    }

    private suspend fun resolve(card: CardInstance, self: Tracked, times: Int, leftIn: Zone?, by: PlayerState): List<PlayOutcome> =
        (1..times).map {
            val play = Play(this, card, self, by)
            playLog += by to card
            game.record(GameEvent.Played(by.id, card, leftIn))
            // Reactions happen when an Attack is played, before it does anything. So Moat works
            // against Minion and Replace even though they only sometimes attack.
            if (card.def.isType(CardType.ATTACK)) {
                // Lighthouse: already protected when the Attack is played, so Moat isn't even offered.
                for (other in game.playersAfter(by)) if (game.isProtectedFromAttacks(other)) play.protect(other)
                game.respondTo(Occurrence.AttackPlayed(play))
            }
            val instructions = instructionsFor(play)
            play.instructions()
            game.respondTo(Occurrence.CardPlayed(play))
            PlayOutcome(play.setUpHere.toList())
        }

    /**
     * Decides which instructions [play] follows. For now that's always the card's own. This is
     * where Enchantress, Highwayman ("does nothing"), Enlightenment and the Ways will substitute
     * different instructions.
     */
    private fun instructionsFor(play: Play): Instructions {
        val playable = play.card.def as Playable
        return { with(playable) { effect() } }
    }

    internal suspend fun take() {
        startOfTurn()
        actionPhase()
        buyPhase()
        cleanUp()
    }

    /**
     * Ends this player's ongoing abilities (Lighthouse's protection), then resolves what was set
     * up for the start of this turn (Durations), in the order the player chooses.
     */
    internal suspend fun startOfTurn() {
        phase = Phase.START
        game.endOngoingAbilities(player)
        game.respondTo(Occurrence.TurnStarting(player))
    }

    internal suspend fun actionPhase() {
        phase = Phase.ACTION
        while (actions > 0) {
            val action = chooseCard("Play an Action card", hand, Purpose.PLAY, optional = true) { it.def is Action }
                ?: break
            actions -= 1
            play(action)
        }
    }

    /** Plays Treasures, then buys; then whatever was set up for the end of it happens (Treasury). */
    internal suspend fun buyPhase() {
        phase = Phase.BUY
        val treasures = chooseCards("Play Treasures", hand, Purpose.PLAY) { it.def is Treasure }
        for (treasure in treasures) {
            if (treasure in hand) play(treasure)
        }
        while (buys > 0) {
            val available = game.supply.topCards
            val choice = chooseCard("Buy a card (you have \$$coins)", available, Purpose.BUY, optional = true) {
                costOf(it.def) <= coins
            } ?: break
            buys -= 1
            coins -= costOf(choice.def)
            game.record(GameEvent.Bought(player.id, choice.def))
            whenBuying(choice)
            gain(choice.def)
        }
        game.respondTo(Occurrence.BuyPhaseEnded(player))
    }

    /**
     * When-buy abilities, which happen after a card is bought and before it's gained. The only
     * ones so far are Embargo tokens on [bought]'s pile: a Curse each, so buying the last Curse
     * from an Embargoed Curse pile gains it from the token, and the buy then gains nothing.
     * A when-buy occurrence with a window will be needed when cards have when-buy abilities
     * (Haggler, Hoard) and the player orders them with the tokens'.
     */
    private suspend fun whenBuying(bought: CardInstance) {
        val pile = game.zoneOf(bought) as? SupplyPile ?: return
        repeat(game.supply.embargoTokensOn(pile)) { gain(Curse) }
    }

    /** How many cards Clean-up draws: 5, unless something changed it this turn (Outpost: 3). */
    private var cleanUpDraw = 5

    internal fun drawInCleanUp(count: Int) {
        cleanUpDraw = count
    }

    /**
     * Discards everything in play except Durations with abilities still to come, and the
     * throne-rooms that played them; then the hand; then draws 5 (or [drawInCleanUp]'s number).
     * A later ability whose card was lost track of is dropped first, so its card (if still in
     * play) is discarded too.
     *
     * Every player's play area, not just this one's: another player's card can be in play now
     * with nothing left to keep it there (an Outpost that didn't give an extra turn stays until
     * the next Clean-up, usually the next player's). Whoever has the card discards it.
     *
     * Cards in play are discarded one at a time, each with its own trigger window, since the
     * order can matter for when-discard abilities (Alchemist); the hand all at once. They're
     * tracked first, so a card that an earlier one's ability moved out of play stays where it went.
     * For now the order is the order they're in play; the rules let the player choose.
     */
    internal suspend fun cleanUp() {
        phase = Phase.CLEAN_UP
        game.dropWhatEnded()
        for (owner in listOf(player) + game.playersAfter(player)) {
            val staying = game.cardsKeptInPlay(owner)
            val leaving = owner.inPlay.filterNot { it in staying }.map(game::track)
            val discarder = PlayerScope(game, owner)
            for (card in leaving) discarder.discard(card)
        }
        discardAll(hand)
        draw(cleanUpDraw)
        game.endThisTurnAbilities()
    }
}

/**
 * One play of a card: the old `Activation`. It's what card effects run inside, so it offers
 * everything from [PlayerScope] plus the turn's counters and handles to the card itself.
 *
 * Its player is whoever played the card, usually but not always [turn]'s player: a Pirate
 * played as a Reaction is its owner's, on someone else's turn. Then +Actions, +Buys and +$ do
 * nothing (see [Turn.giveBonus]), and the counters below are the turn's, not theirs.
 */
class Play internal constructor(
    val turn: Turn,
    /** The card being played. */
    val card: CardInstance,
    internal val self: Tracked,
    player: PlayerState = turn.player,
) : PlayerScope(turn.game, player) {

    /** What this play has set up for later: its outcome, once it's done. */
    internal val setUpHere = mutableListOf<LaterAbility>()

    // The turn's counters, read-only here: cards change them with the bonus functions below.
    val actions: Int get() = turn.actions
    val buys: Int get() = turn.buys
    val coins: Int get() = turn.coins

    /** "+N Cards". Not the same as [draw]: only bonuses can be changed by other cards. */
    fun plusCards(amount: Int) = turn.giveBonus(Bonus.CARDS, amount, this)

    /** "+N Actions". */
    fun plusActions(amount: Int) = turn.giveBonus(Bonus.ACTIONS, amount, this)

    /** "+N Buys". */
    fun plusBuys(amount: Int) = turn.giveBonus(Bonus.BUYS, amount, this)

    /** "+$N". */
    fun plusCoins(amount: Int) = turn.giveBonus(Bonus.COINS, amount, this)

    /**
     * This Treasure produces its coin value: the printed one, after this turn's changes to what
     * it makes (Coppersmith). Not the same as [plusCoins], which those changes don't touch.
     */
    fun produceCoins() = plusCoins(game.coinValueOf(card))

    /** This card as it was when it entered play, for effects that move it later. */
    val thisCard: Tracked get() = self

    /** False once this card has moved since it was played, so "trash this" would do nothing. */
    val canMoveThis: Boolean get() = game.isTrackable(self)

    /** Trashes this card, unless it has already moved since it was played (Stop-Moving rule). */
    suspend fun trashThis(): Boolean = trash(self)

    /** Moves this card to [to] (a Reserve to the Tavern mat), unless it has already moved since it was played. */
    fun moveThis(to: Zone): Boolean = game.move(self, to)

    suspend fun play(card: CardInstance, times: Int = 1): List<PlayOutcome> = turn.play(card, times, by = player)

    /**
     * Plays [card] [times] times as a throne-room does (Throne Room; later King's Court, and Royal
     * Carriage with `times = 1` and [firstIsReplay], since it replays a card already played).
     * The rules for a throne-room that plays a Duration:
     *  - it stays in play as long as anything those plays set up is still to come, even if only
     *    one of them set anything up;
     *  - what a replay sets up needs the throne-room still in play too (2025 rule), so Band of
     *    Misfits playing Throne Room on Caravan draws 1 card next turn, not 2.
     * Only the throne-room that played the Duration directly: the outcomes are just [card]'s own.
     */
    suspend fun playAsThroneRoom(card: CardInstance, times: Int, firstIsReplay: Boolean = false) {
        val outcomes = play(card, times)
        val replays = if (firstIsReplay) outcomes else outcomes.drop(1)
        for (ability in replays.flatMap { it.laterAbilities }) ability.alsoRequire(thisCard)
        val setUp = outcomes.flatMap { it.laterAbilities }
        if (setUp.isNotEmpty()) {
            game.holdInPlay(InPlayHold(player, this.card) { setUp.any(game::isPending) })
        }
    }

    /**
     * Sets up [effect] to happen at the start of this player's next turn (Caravan's +1 Card).
     * Inside, `this` is a play of this card in that turn, so bonuses work as usual. Until then
     * the card stays in play. It won't happen if this play has lost track of the card by then
     * (2025 rule): it was moved out of play, or played without entering it.
     */
    fun atStartOfNextTurn(effect: suspend Play.() -> Unit): StartOfTurnAbility =
        StartOfTurnAbility(player, self, card.isDuration, effect).also { setUpLater(it) }

    /**
     * [taker] takes an extra turn after this one: extra turns always come between turns. Each
     * card says when it doesn't happen, as [onlyIf], checked then rather than now: Outpost and
     * the other 2023 extra-turn cards give at most a second turn in a row, Possession at most one
     * extra turn in a row, and Seize the Day has no limit at all.
     *
     * From a Duration (Outpost), it's that Duration's later ability: the card stays in play until
     * then, and the turn doesn't happen if this play has lost track of it (2025 rule). From any
     * other card (Possession), neither.
     */
    fun takeExtraTurn(taker: PlayerState, onlyIf: Game.() -> Boolean = { true }) =
        setUpLater(AfterTurnAbility(player, self, card.isDuration, taker, onlyIf))

    /**
     * At the end of your Buy phase this turn, [effect] happens, as a play of this card again
     * (Treasury). If there are several Buy phases (Villa, later), at the end of the first.
     */
    fun atEndOfBuyPhase(effect: suspend Play.() -> Unit): EndOfBuyPhaseAbility =
        EndOfBuyPhaseAbility(player, self, fromDuration = false, effect).also { setUpLater(it) }

    /**
     * Sets up ongoing abilities that last until your next turn starts, on anyone's turn
     * (Lighthouse, Monkey, Corsair): inside [setUp], say what they do. From a Duration they're
     * its later abilities, keeping it in play; see [Lifetime.UNTIL_NEXT_TURN].
     */
    fun untilNextTurn(setUp: OngoingScope.() -> Unit) = OngoingScope(this, Lifetime.UNTIL_NEXT_TURN).setUp()

    /** Sets up ongoing abilities that last for the rest of this turn (Merchant). */
    fun thisTurn(setUp: OngoingScope.() -> Unit) = OngoingScope(this, Lifetime.THIS_TURN).setUp()

    /**
     * Sets up ongoing abilities that last while [card] stays where it is now, across turns
     * (Blockade: while the gained card is set aside). See [Lifetime.WHILE_CARD_REMAINS].
     */
    fun whileRemains(card: Tracked, setUp: OngoingScope.() -> Unit) =
        OngoingScope(this, Lifetime.WHILE_CARD_REMAINS, requiring = card).setUp()

    internal fun setUpLater(ability: LaterAbility) {
        game.setUp(ability)
        if (ability.fromDuration) setUpHere += ability
    }

    /** Clean-up this turn draws [count] cards instead of 5 (Outpost). */
    fun drawInCleanUp(count: Int) = turn.drawInCleanUp(count)

    /** See [Turn.playLeavingIt]. */
    suspend fun playLeavingIt(card: CardInstance): PlayOutcome = turn.playLeavingIt(card, by = player)

    /** Every card you played this turn, this one included, once per play. */
    val playedThisTurn: List<CardInstance> get() = turn.playedBy(player)

    /** Every card you gained this turn, or only in [inPhase]. See [Turn.gainedBy]. */
    fun gainedThisTurn(inPhase: Phase? = null): List<CardInstance> = turn.gainedBy(player, inPhase)

    fun timesPlayed(card: CardDef): Int = playedThisTurn.count { it.def == card }

    /** See [Turn.changeCostsThisTurn]. */
    fun changeCostsThisTurn(change: (card: CardDef, cost: Int) -> Int) = turn.changeCostsThisTurn(change)

    /** See [Turn.changeBonusesThisTurn]. */
    fun changeBonusesThisTurn(change: (bonus: Bonus, amount: Int) -> Int) = turn.changeBonusesThisTurn(change)

    /** See [Turn.changeCoinValuesThisTurn]. */
    fun changeCoinValuesThisTurn(change: (card: CardInstance, value: Int) -> Int) = turn.changeCoinValuesThisTurn(change)

    /** Players who revealed a Reaction that makes them unaffected by this play. */
    private val unaffected = mutableSetOf<PlayerState>()

    /** True if [player] revealed something (Moat) that makes this Attack not affect them. */
    fun isUnaffected(player: PlayerState): Boolean = player in unaffected

    internal fun protect(player: PlayerState) {
        unaffected += player
    }

    /**
     * Applies [effect] to each other player in turn order, except those who revealed a Reaction
     * that made them unaffected when this card was played. Inside [effect], `this` is the victim.
     */
    suspend fun attack(effect: suspend PlayerScope.() -> Unit) {
        for (victim in others) {
            if (victim.player !in unaffected) victim.effect()
        }
    }
}


/**
 * What can be said inside [Play.untilNextTurn] and [Play.thisTurn]: the ongoing abilities a play
 * sets up, each lasting for the block's [lifetime]. How long is said once, by the block; what
 * each ability does, by the function called inside it. So the two choices combine freely, and
 * card code reads like the card: `untilNextTurn { protectFromAttacks() }`.
 *
 * [player] is whoever played the card ("you"), and [game] the game, so the block can say whom
 * an ability is about without reaching outside it.
 */
@CardCode
class OngoingScope internal constructor(
    private val play: Play,
    val lifetime: Lifetime,
    /** For [Lifetime.WHILE_CARD_REMAINS]: the card every ability here needs to stay put. */
    private val requiring: Tracked? = null,
) : CardQueries {
    override val game: Game get() = play.game
    val player: PlayerState get() = play.player

    /** Tied to the card only if it's a Duration's and lasts beyond this turn. */
    private val fromDuration = play.card.isDuration && lifetime != Lifetime.THIS_TURN

    private fun setUp(ability: OngoingAbility) {
        requiring?.let { ability.alsoRequire(it) }
        play.setUpLater(ability)
    }

    /** Attacks other players play don't affect you (Lighthouse). */
    fun protectFromAttacks() = setUp(AttackProtection(player, play.self, fromDuration, lifetime))

    /**
     * Whenever [gainer] gains a card that [onlyIf] picks out, [doneBy] does [effect]: by default
     * you (Monkey's +1 Card), or someone else (Blockade: the gainer gains a Curse). Whoever does
     * it resolves it, which decides its timing among other abilities. Inside [effect], `this` is
     * [doneBy], who can also end the ability ([TriggerScope.endThisAbility]: "once this turn"),
     * and its parameter is the gained card. "You may" is a question inside [effect].
     */
    fun whenGains(
        gainer: PlayerState,
        onlyIf: (gained: Tracked) -> Boolean = { true },
        doneBy: PlayerState = player,
        effect: suspend TriggerScope.(gained: Tracked) -> Unit,
    ) = setUp(WhenGainsAbility(player, play.self, fromDuration, lifetime, gainer, onlyIf, doneBy, effect))

    /**
     * After [playedBy] plays a card that [onlyIf] picks out, they do [effect] (Corsair: trash it;
     * Merchant: +$1). Inside both, `this` is that play: the Silver's, not the card that set this
     * up. For an Attack, set this up inside [Play.attack], so players it doesn't affect (Moat,
     * Lighthouse) get none.
     */
    fun afterPlays(playedBy: PlayerState, onlyIf: Play.() -> Boolean, effect: suspend Play.() -> Unit) =
        setUp(AfterPlaysAbility(player, play.self, fromDuration, lifetime, playedBy, onlyIf, effect))
}

/**
 * Marks the scopes card code runs in. Where blocks nest (an `attack { }` inside a card's effect),
 * Kotlin then lets unqualified names reach only the innermost scope, so `player` can't silently
 * mean the attacker when you meant the victim. To use an outer one, name it: `this@effect`.
 */
@DslMarker
annotation class CardCode

/**
 * Where a triggered ongoing ability's effect runs: the player doing it, plus a way to end the
 * ability from inside. "Once this turn" (Sailor) ends it when it's used, and "the next time"
 * Durations (Cage, Search) will end theirs the first time they trigger. Ending it first, before
 * doing anything else, means nothing the effect sets off can trigger it again.
 */
class TriggerScope internal constructor(game: Game, player: PlayerState, private val ability: OngoingAbility) :
    PlayerScope(game, player) {
    /** This ability won't trigger again. Others from the same card (a Throne Room's replay) carry on. */
    fun endThisAbility() {
        game.laterAbilities.remove(ability)
    }
}
