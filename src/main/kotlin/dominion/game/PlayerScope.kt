package dominion.game

import dominion.card.CardDef

/** For "any number of cards": a `max` that never limits the choice. */
const val ANY_NUMBER = Int.MAX_VALUE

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
    suspend fun gain(card: CardDef, dest: Zone = discardPile, placement: Placement = Placement.Top): Tracked? =
        afterGaining(game.gain(player, card, dest, placement))

    /** Gains this particular card from wherever it is (the trash, for Lurker). See the other [gain]. */
    @OptIn(BypassesTriggers::class)
    suspend fun gain(card: CardInstance, dest: Zone = discardPile, placement: Placement = Placement.Top): Tracked? =
        afterGaining(game.gain(player, card, dest, placement))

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

    /**
     * Puts [card] wherever in the deck this player chooses: on top, under any number of cards,
     * or on the bottom (Secret Passage; Stash, when shuffled). With an empty deck there's only
     * one place, so nothing is asked.
     */
    suspend fun putAnywhereInDeck(card: CardInstance): Boolean {
        val places = (0..deck.size).toList() // how many cards go above it
        val cardsAbove = if (deck.isEmpty()) 0 else choose("Where in your deck should ${card.def} go?", places, card) { placeInDeck(it) }
        return game.move(card, deck, Placement.Under(cardsAbove))
    }

    /** Puts [card] on the bottom of the deck (Pearl Diver, putting back the card it looked at). */
    fun putOnBottomOfDeck(card: CardInstance): Boolean = game.move(card, deck, Placement.Bottom)

    /** A name for the place in the deck under [cardsAbove] cards. */
    private fun placeInDeck(cardsAbove: Int): String = when (cardsAbove) {
        0 -> "On top"
        deck.size -> "On the bottom"
        1 -> "Under the top card"
        else -> "Under the top $cardsAbove cards"
    }

    /** Returns [card] to the Supply pile it belongs to (Ambassador). False if it has none. */
    fun returnToSupply(card: CardInstance): Boolean = game.returnToSupply(card)

    /** Whether a copy of [def] could go back to the Supply: it has a pile there, even an empty one. */
    fun canReturnToSupply(def: CardDef): Boolean = game.supply.homePileOf(def) != null

    /**
     * Takes the bottom card of the deck to look at privately (Pearl Diver), shuffling the discard
     * pile to form a deck first if it's empty. Like any card being looked at, it's set aside
     * meanwhile (Rules § III, "Revealing or looking at cards"): it isn't in the deck until card
     * code puts it somewhere, usually back.
     */
    fun lookAtBottomOfDeck(): CardInstance? =
        game.bottomOfDeck(player)?.also { game.move(it, newSetAsideZone("looking at"), reason = MoveReason.PUT) }

    /** Takes the top card of the deck to look at privately (Crystal Ball). See [lookAtFromDeck]. */
    fun lookAtTopOfDeck(): CardInstance? = lookAtFromDeck(1).singleOrNull()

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
    /**
     * Discards between [min] and [max] cards from the hand, as the player chooses (fewer, if the
     * hand is too small), all at once. [max] is [min] unless given, so `discardFromHand(2)` is
     * "discard 2 cards" and `discardFromHand(0, ANY_NUMBER)` is "any number". With [optional] the
     * player may also discard none, even though [min] is above 0: `discardFromHand(2, optional =
     * true)` is "you may discard 2 cards", 0 or 2 and nothing between. Returns the discarded
     * cards. The prompt is worded from the numbers unless [prompt] is given.
     */
    suspend fun discardFromHand(
        min: Int,
        max: Int = min,
        optional: Boolean = false,
        prompt: String = fromHandPrompt("Discard", min, max, optional),
    ): List<CardInstance> = discardAll(chooseCards(prompt, hand, Purpose.DISCARD, min, max, optional))

    /** Sets the top card of the deck aside in [dest] (shuffling first if needed), unseen: Native Village. */
    fun setAsideFromDeck(dest: Zone): CardInstance? =
        game.moveFromDeck(player, 1, dest, MoveReason.SET_ASIDE).singleOrNull()

    /**
     * Puts the whole deck into the discard pile, without looking through it (Chancellor). It
     * isn't discarding, so no when-discard abilities happen. It never shuffles.
     */
    fun putDeckIntoDiscardPile() {
        val cards = deck.toList()
        if (cards.isEmpty()) return
        for (card in cards) game.move(card, discardPile)
        game.record(GameEvent.DeckPutIntoDiscardPile(player.id, cards.size))
    }

    /** Discards the top card of the deck (shuffling first if needed) and returns it. */
    suspend fun discardFromDeck(): CardInstance? = game.topOfDeck(player)?.also { discard(it) }

    /** Trashes the top card of the deck (shuffling first if needed) and returns it (Swindler). */
    suspend fun trashFromDeck(): CardInstance? = game.topOfDeck(player)?.also { trash(it) }

    /** Reveals the top card of the deck into [into], for effects that reveal one at a time (Saboteur). */
    fun revealNextFromDeck(into: Zone): CardInstance? =
        game.moveFromDeck(player, 1, into, MoveReason.PUT).singleOrNull()?.also { reveal(it) }

    /**
     * "Dig for" cards: reveals cards from the deck one at a time until [count] of them pass
     * [filter] (Adventurer: 2 Treasures; Saboteur: 1 costing $3 or more). Every revealed card is
     * set aside, so if the deck runs out, the discard pile is shuffled without them; if that's
     * empty too, the dig stops with what it found. Nothing is done with the cards: the card
     * that dug moves them, both [Dig.found] and [Dig.others], usually in that order.
     */
    fun digFor(count: Int = 1, filter: (CardInstance) -> Boolean): Dig {
        val found = newSetAsideZone("revealed")
        val others = newSetAsideZone("revealed")
        while (found.size < count) {
            val card = revealNextFromDeck(into = others) ?: break
            if (filter(card)) game.move(card, found)
        }
        return Dig(found.toList(), others)
    }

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

    /**
     * Reveals the whole hand (Bureaucrat, Cutpurse, Shanty Town). Unlike [reveal], an empty hand
     * is revealed too: what a hand reveal shows is what isn't in it.
     */
    fun revealHand() {
        game.record(GameEvent.Revealed(player.id, hand.toList(), wholeHand = true))
    }

    private fun takeFromDeck(count: Int, zoneName: String): Zone =
        newSetAsideZone(zoneName).also { game.moveFromDeck(player, count, it, MoveReason.PUT) }

    // ---- Decisions ----

    /**
     * Asks this player to choose between [min] and [max] cards from [from] that pass [filter].
     * If there aren't enough options, they choose as many as they can. With [optional] they may
     * also choose none at all, even though [min] is above 0 ("you may discard 2 cards"); with
     * `min = 0` it changes nothing.
     */
    suspend fun chooseCards(
        prompt: String,
        from: Iterable<CardInstance>,
        purpose: Purpose,
        min: Int = 0,
        max: Int = Int.MAX_VALUE,
        optional: Boolean = false,
        subject: CardInstance? = null,
        thenGain: ThenGain? = null,
        filter: (CardInstance) -> Boolean = { true },
    ): List<CardInstance> {
        val options = from.filter(filter)
        val most = minOf(max, options.size)
        val least = minOf(min, most)
        if (most == 0) return emptyList()
        val mayChooseNone = optional && least > 0
        val choice = CardChoice(prompt, purpose, options, least, most, subject, thenGain, mayChooseNone)
        val chosen = player.decider.chooseCards(game, player, choice)
        require(chosen.size in least..most || mayChooseNone && chosen.isEmpty()) {
            "$player chose ${chosen.size} cards for \"$prompt\"; needed ${if (mayChooseNone) "none, or " else ""}$least to $most"
        }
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
        chooseCards(prompt, from, purpose, min = if (optional) 0 else 1, max = 1, subject = subject, thenGain = thenGain, filter = filter)
            .singleOrNull()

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
        dest: Zone = discardPile,
        placement: Placement = Placement.Top,
        optional: Boolean = false,
        filter: (CardDef) -> Boolean,
    ): Tracked? {
        val choice = chooseFromSupply(prompt, Purpose.GAIN, optional, filter) ?: return null
        return gain(choice, dest, placement)
    }

    /**
     * "Gain a card costing up to $[limit]", the most common gain. The prompt and the filter are
     * both made from [limit], so they can't disagree. The prompt mentions [dest] if it's the hand,
     * and [optional] if it is ("You may gain").
     */
    suspend fun gainCardCostingUpTo(limit: Int, dest: Zone = discardPile, optional: Boolean = false): Tracked? {
        val verb = if (optional) "You may gain" else "Gain"
        return gainCard(
            "$verb a card${toWhere(dest)} ${CostRelation.UP_TO.describe(limit)}",
            dest, optional = optional) {
            costOf(it) <= limit
        }
    }

    /**
     * The gain that follows trashing [trashed] (Remodel, Upgrade, Mine), as [thenGain] describes
     * it: the same value the player was shown when choosing what to trash, so the two can't differ.
     */
    suspend fun gainCardFor(trashed: CardInstance, thenGain: ThenGain, dest: Zone = discardPile): Tracked? {
        val limit = costOf(trashed.def) + thenGain.costChange
        val what = thenGain.description ?: "a card"
        return gainCard("Gain $what${toWhere(dest)} ${thenGain.relation.describe(limit)}", dest) {
            thenGain.allows(trashed.def, it, ::costOf)
        }
    }

    /** " to your hand" for a gain to the hand, for prompts; nothing for the usual discard pile. */
    private fun toWhere(dest: Zone): String = if (dest === hand) " to your hand" else ""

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

    /**
     * Trashes between [min] and [max] cards from the hand, as the player chooses (fewer, if the
     * hand is too small). Trashed all at once, so when-trash abilities resolve after every card is
     * gone. Returns the trashed cards. The prompt is worded from the numbers unless [prompt] is given.
     */
    suspend fun trashFromHand(min: Int, max: Int = min, prompt: String = trashPrompt(min, max)): List<CardInstance> =        trashAll(chooseCards(prompt, hand, Purpose.TRASH, min, max))

    private fun trashPrompt(min: Int, max: Int): String = fromHandPrompt("Trash", min, max)

    /**
     * A prompt worded from the numbers: "Trash 2 cards from your hand", "Discard up to 4 cards
     * from your hand", "You may trash a card from your hand". [verb] is capitalized, like "Trash".
     */
    private fun fromHandPrompt(verb: String, min: Int, max: Int, optional: Boolean = false): String {
        fun cards(n: Int) = if (n == 1) "a card" else "$n cards"
        val what = when {
            min == max -> cards(max)
            max == ANY_NUMBER -> if (min == 0) "any number of cards" else "at least $min cards"
            min == 0 && max == 1 -> cards(1)
            min == 0 -> "up to ${cards(max)}"
            else -> "$min to $max cards"
        }
        val mayChooseNone = optional || (min == 0 && max == 1)
        return (if (mayChooseNone) "You may ${verb.lowercase()} " else "$verb ") + what + " from your hand"
    }

    /**
     * Asks this player to choose one of [options], and returns it. The options can be anything:
     * usually the constants of a card's own `Choice` enum, but also cards or Supply piles. Each is
     * shown as its [label], which by default is its `toString()`. [subject] is the card the
     * choice is about, if any, so a bot can judge it (Crystal Ball's top card).
     */
    suspend fun <T> choose(
        prompt: String,
        options: List<T>,
        subject: CardInstance? = null,
        label: (T) -> String = { it.toString() },
    ): T {
        require(options.isNotEmpty()) { "Nothing to choose from for \"$prompt\"" }
        val choice = OptionChoice(prompt, options.map { Option(label(it), it) }, subject)
        val index = player.decider.chooseOption(game, player, choice)
        require(index in options.indices) { "$player chose option $index of ${options.size} for \"$prompt\"" }
        return options[index]
    }

    suspend fun yesNo(prompt: String, subject: CardInstance? = null): Boolean =
        choose(prompt, listOf(true, false), subject) { if (it) "Yes" else "No" }

    /**
     * "Choose two: …; the choices must be different" (Pawn, Courtier). The player picks [count]
     * different options in one go, since they're chosen before any of them happens. Returns them
     * in the order [options] lists them, which is the order they happen in. If there are only
     * [count] options or fewer, there's nothing to choose, so all of them are returned unasked.
     */
    suspend fun <T> chooseSeveral(
        prompt: String,
        options: List<T>,
        count: Int,
        label: (T) -> String = { it.toString() },
    ): List<T> {
        if (count <= 0) return emptyList()
        if (count >= options.size) return options // no choice to make
        val choice = OptionChoice(prompt, options.map { Option(label(it), it) })
        val chosen = player.decider.chooseOptions(game, player, choice, count)
        require(chosen.size == count && chosen.toSet().size == count && chosen.all { it in options.indices }) {
            "$player chose options $chosen for \"$prompt\"; needed $count different ones of ${options.size}"
        }
        return chosen.sorted().map { options[it] }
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
        discardFromHand(excess, prompt = "Discard down to $handSize cards in hand")
    }

    override fun toString() = player.name
}

/**
 * What [PlayerScope.digFor] turned up: [found], the cards that passed its filter, in the order
 * they were revealed; and [others], set aside where the rest of the revealed cards wait.
 */
class Dig(val found: List<CardInstance>, val others: Zone)
