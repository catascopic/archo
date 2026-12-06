package dominion.game

import dominion.card.CardDef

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
        game.currentTurn?.state?.recordGain(player, tracked.card)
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
