package dominion.game

import dominion.card.Action
import dominion.card.AttackReaction
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Playable
import dominion.card.Treasure

/**
 * Everything that can be done to or by one player: their zones, the primitives applied to
 * them, and their decisions. Card code runs with one of these as `this`: a [Play] for the
 * player whose card it is, or a plain `PlayerScope` for each victim inside [Play.attack].
 *
 * It's a short-lived view (game + player), not stored state, so creating one is free.
 */
open class PlayerScope internal constructor(val game: Game, val player: PlayerState) {

    val hand: Zone get() = player.hand
    val deck: Deck get() = player.deck
    val discardPile: Zone get() = player.discard
    val inPlay: Zone get() = player.inPlay

    /** The other players, in turn order starting from the one on this player's left. */
    val others: List<PlayerScope> get() = game.playersAfter(player).map { PlayerScope(game, it) }

    // ---- Moving cards ----

    fun draw(count: Int = 1): List<CardInstance> = game.draw(player, count)

    fun gain(card: CardDef, to: Zone = discardPile, placement: Placement = Placement.Top): CardInstance? =
        game.gain(player, card, to, placement)

    /** Gains this particular card from wherever it is (the trash, for Lurker). */
    fun gain(card: CardInstance, to: Zone = discardPile, placement: Placement = Placement.Top): CardInstance? =
        game.gain(player, card, to, placement)

    fun trash(card: CardInstance): Boolean = game.trash(card)

    fun discard(card: CardInstance): Boolean = game.discard(card)

    fun discardAll(cards: Iterable<CardInstance>) = cards.forEach { game.discard(it) }

    fun putOnDeck(card: CardInstance): Boolean = game.move(card, deck)

    /** Discards the top card of the deck (shuffling first if needed) and returns it. */
    fun discardFromDeck(): CardInstance? =
        game.moveFromDeck(player, 1, discardPile, MoveReason.DISCARD).singleOrNull()

    /** Trashes the top card of the deck (shuffling first if needed) and returns it (Swindler). */
    fun trashFromDeck(): CardInstance? =
        game.moveFromDeck(player, 1, game.trash, MoveReason.TRASH).singleOrNull()

    /** Reveals the top card of the deck into [into], for effects that reveal one at a time (Saboteur). */
    fun revealNextFromDeck(into: Zone): CardInstance? =
        game.moveFromDeck(player, 1, into, MoveReason.PUT).singleOrNull()?.also { reveal(it) }

    /** Reveals up to [count] cards from the top of the deck, setting them aside while they're handled. */
    fun revealFromDeck(count: Int): Zone =
        takeFromDeck(count, "revealed").also { reveal(it.toList()) }

    /** Takes up to [count] cards from the top of the deck to look at privately. */
    fun lookAtFromDeck(count: Int): Zone = takeFromDeck(count, "looking at")

    /** A fresh zone for cards an effect sets aside (Library). */
    fun newSetAsideZone(name: String = "set aside"): Zone = Zone(name, player.id)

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
        filter: (CardInstance) -> Boolean = { true },
    ): List<CardInstance> {
        val options = from.filter(filter)
        val most = minOf(max, options.size)
        val least = minOf(min, most)
        if (most == 0) return emptyList()
        val chosen = player.decider.chooseCards(game, player, CardChoice(prompt, purpose, options, least, most))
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
        filter: (CardInstance) -> Boolean = { true },
    ): CardInstance? = chooseCards(prompt, from, purpose, min = if (optional) 0 else 1, max = 1, filter).singleOrNull()

    /** Asks the player to choose a card from the Supply that passes [filter], without gaining it. */
    suspend fun chooseFromSupply(
        prompt: String,
        purpose: Purpose,
        optional: Boolean = false,
        filter: (CardDef) -> Boolean,
    ): CardDef? {
        val available = game.supply.piles.mapNotNull { it.top }
        return chooseCard(prompt, available, purpose, optional) { filter(it.def) }?.def
    }

    /** Asks the player to choose a card from the Supply that passes [filter], and gains it. */
    suspend fun gainCard(
        prompt: String,
        to: Zone = discardPile,
        placement: Placement = Placement.Top,
        optional: Boolean = false,
        filter: (CardDef) -> Boolean,
    ): CardInstance? {
        val choice = chooseFromSupply(prompt, Purpose.GAIN, optional, filter) ?: return null
        return gain(choice, to, placement)
    }

    suspend fun chooseOption(prompt: String, options: List<String>): Int {
        val index = player.decider.chooseOption(game, player, prompt, options)
        require(index in options.indices) { "$player chose option $index of ${options.size} for \"$prompt\"" }
        return index
    }

    suspend fun yesNo(prompt: String): Boolean = chooseOption(prompt, listOf("Yes", "No")) == 0

    /**
     * "Choose two: …; the choices must be different" (Pawn, Courtier). Asks for [count] different
     * options one at a time, and returns their indexes in the order the card lists them, which is
     * the order they happen in.
     */
    suspend fun chooseOptions(prompt: String, options: List<String>, count: Int): List<Int> {
        val remaining = options.indices.toMutableList()
        val chosen = mutableListOf<Int>()
        repeat(minOf(count, options.size)) { i ->
            val pick = if (remaining.size == 1) 0 else chooseOption("$prompt (${i + 1} of $count)", remaining.map { options[it] })
            chosen += remaining.removeAt(pick)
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

    /**
     * Gives this player the chance to reveal Reactions (Moat, Diplomat) against [attack], which
     * has just been played. Returns true if they end up unaffected.
     */
    internal suspend fun isUnaffectedBy(attack: Play): Boolean {
        var unaffected = false
        for (card in hand.filter { it.def is AttackReaction }) {
            val reaction = card.def as AttackReaction
            // `with(reaction) { … }` makes the reaction's member extensions callable on this scope.
            val canReveal = card in hand && with(reaction) { this@PlayerScope.canReveal(attack) }
            if (!canReveal || !yesNo("${attack.player} played ${attack.card.def}. Reveal ${card.def}?")) continue
            reveal(card)
            if (with(reaction) { this@PlayerScope.reactToAttack(attack) }) unaffected = true
        }
        return unaffected
    }

    override fun toString() = player.name
}

/** The instructions a play follows, as a function that runs with the [Play] as `this`. */
typealias Instructions = suspend Play.() -> Unit

/** The four bonuses printed in bold on cards. */
enum class Bonus { CARDS, ACTIONS, BUYS, COINS }

/** One player's turn: the per-turn counters and the record of what was played. */
class Turn internal constructor(game: Game, player: PlayerState) : PlayerScope(game, player) {
    // Readable by anyone, changed only through [giveBonus] and the turn's own phases.
    var actions = 1
        private set
    var buys = 1
        private set
    var coins = 0
        private set

    private val playLog = mutableListOf<CardInstance>()
    private val afterPlayHooks = mutableListOf<suspend (Play) -> Unit>()
    private val costChanges = mutableListOf<(CardDef, Int) -> Int>()
    private val coinValueChanges = mutableListOf<(CardInstance, Int) -> Int>()

    /** Every card played this turn, once per time it was played (Throne Room counts twice). */
    val played: List<CardInstance> get() = playLog

    fun timesPlayed(card: CardDef): Int = playLog.count { it.def == card }

    /** Runs [hook] after every card played for the rest of this turn, passing it that play (Merchant). */
    fun afterEachPlay(hook: suspend (Play) -> Unit) {
        afterPlayHooks += hook
    }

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

    // `fold` threads a value through a list: start with the cost, apply each change in turn.
    internal fun adjustCost(card: CardDef, cost: Int): Int = costChanges.fold(cost) { soFar, change -> change(card, soFar) }

    internal fun adjustCoinValue(card: CardInstance, value: Int): Int =
        coinValueChanges.fold(value) { soFar, change -> change(card, soFar) }

    /**
     * Every +Cards, +Actions, +Buys and +$ from a card's instructions comes through here, with the
     * play that gave it. Effects that change bonuses (Snowy Village: "ignore any further
     * +Actions"; Way of the Chameleon: +Cards and +$ swap) will step in at this one place.
     */
    internal fun giveBonus(bonus: Bonus, amount: Int, @Suppress("unused") from: Play) {
        when (bonus) {
            Bonus.CARDS -> draw(amount)
            Bonus.ACTIONS -> actions += amount
            Bonus.BUYS -> buys += amount
            Bonus.COINS -> coins += amount
        }
    }

    /**
     * Plays [card]: puts it into play (from wherever it is) and resolves it [times] times.
     * Every resolution shares one [Tracked] handle, so "trash this" can only work once.
     */
    suspend fun play(card: CardInstance, times: Int = 1) {
        require(card.def is Playable) { "${card.def} can't be played" }
        if (game.zoneOf(card) !== inPlay) game.move(card, inPlay, reason = MoveReason.PLAY)
        val self = game.track(card)
        repeat(times) {
            val play = Play(this, card, self)
            playLog += card
            game.record(GameEvent.Played(player.id, card))
            // Reactions happen when an Attack is played, before it does anything. So Moat works
            // against Minion and Replace even though they only sometimes attack.
            if (card.def.isType(CardType.ATTACK)) play.offerReactions()
            val instructions = instructionsFor(play)
            play.instructions()
            for (hook in afterPlayHooks.toList()) hook(play)
        }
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
        actionPhase()
        buyPhase()
        cleanUp()
    }

    private suspend fun actionPhase() {
        while (actions > 0) {
            val action = chooseCard("Play an Action card", hand, Purpose.PLAY, optional = true) { it.def is Action }
                ?: break
            actions -= 1
            play(action)
        }
    }

    private suspend fun buyPhase() {
        val treasures = chooseCards("Play Treasures", hand, Purpose.PLAY) { it.def is Treasure }
        for (treasure in treasures) {
            if (treasure in hand) play(treasure)
        }
        while (buys > 0) {
            val available = game.supply.piles.mapNotNull { it.top }
            val choice = chooseCard("Buy a card (you have \$$coins)", available, Purpose.BUY, optional = true) {
                costOf(it.def) <= coins
            } ?: break
            buys -= 1
            coins -= costOf(choice.def)
            game.record(GameEvent.Bought(player.id, choice.def))
            gain(choice.def)
        }
    }

    private fun cleanUp() {
        discardAll(inPlay)
        discardAll(hand)
        draw(5)
    }
}

/**
 * One play of a card: the old `Activation`. It's what card effects run inside, so it offers
 * everything from [PlayerScope] plus the turn's counters and handles to the card itself.
 */
class Play internal constructor(
    val turn: Turn,
    /** The card being played. */
    val card: CardInstance,
    private val self: Tracked,
) : PlayerScope(turn.game, turn.player) {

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

    /** This card as it was when it entered play, for effects that move it later. */
    val thisCard: Tracked get() = self

    /** False once this card has moved since it was played, so "trash this" would do nothing. */
    val canMoveThis: Boolean get() = game.isTrackable(self)

    /** Trashes this card, unless it has already moved since it was played (Stop-Moving rule). */
    fun trashThis(): Boolean = game.trash(self)

    suspend fun play(card: CardInstance, times: Int = 1) = turn.play(card, times)

    fun timesPlayed(card: CardDef): Int = turn.timesPlayed(card)

    /**
     * Runs [hook] after each later play this turn, passing it that play. Bonuses inside the hook
     * still come from *this* card (Merchant's +$1 is Merchant's, not the Silver's).
     */
    fun afterEachPlay(hook: suspend (Play) -> Unit) = turn.afterEachPlay(hook)

    /** See [Turn.changeCostsThisTurn]. */
    fun changeCostsThisTurn(change: (card: CardDef, cost: Int) -> Int) = turn.changeCostsThisTurn(change)

    /** See [Turn.changeCoinValuesThisTurn]. */
    fun changeCoinValuesThisTurn(change: (card: CardInstance, value: Int) -> Int) = turn.changeCoinValuesThisTurn(change)

    /** Players who revealed a Reaction that makes them unaffected by this play. */
    private val unaffected = mutableSetOf<PlayerState>()

    internal suspend fun offerReactions() {
        for (other in others) if (other.isUnaffectedBy(this)) unaffected += other.player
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
