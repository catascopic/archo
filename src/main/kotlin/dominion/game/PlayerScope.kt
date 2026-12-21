package dominion.game

/** For "any number of cards": a `max` that never limits the choice. */
const val ANY_NUMBER = Int.MAX_VALUE

/** The name of the zone cards wait in while revealed, which a prompt can then name. */
private const val REVEALED = "revealed"

/**
 * Everything that can be done to or by one player: their zones, the primitives applied to
 * them, and their decisions. Card code runs with one of these as `this`: a [Play] for the
 * player whose card it is, or a plain `PlayerScope` for each victim inside [Play.attack].
 *
 * It's a short-lived view (game + player), not stored state, so creating one is free.
 */
@CardCode
open class PlayerScope internal constructor(override val game: Game, val player: Player) : CardQueries {

	val hand: Zone get() = player.hand
	val deck: Deck get() = player.deck
	val discardPile: Zone get() = player.discard
	val inPlay: Zone get() = player.inPlay
	val tavernMat: Zone get() = player.tavernMat

	/**
	 * Whether an Attack this player does right now leaves [player] unaffected. Outside a play
	 * (Noble Brigand's "when you buy this, do its attack") no Attack was played, so nothing could
	 * have made them: Moat and Lighthouse only work against a played one. A [Play] overrides it.
	 */
	open fun isUnaffected(player: Player): Boolean = false

	/** The other players, in turn order starting from the one on this player's left. */
	val others: List<PlayerScope> get() = game.playersAfter(player).map { PlayerScope(game, it) }

	/**
	 * The other players in turn order starting with the current player, not with this one's left
	 * (Embassy, Ill-Gotten Gains: "each other player gains"). It matters for an ability of this
	 * player's on someone else's turn: then the current player goes first (Embassy erratum).
	 */
	val othersFromCurrentPlayer: List<PlayerScope>
		get() {
			val current = game.currentPlayer
			return (listOf(current) + game.playersAfter(current)).filter { it != player }.map { PlayerScope(game, it) }
		}

	// ---- Bonuses ----

	/**
	 * "+N Cards", from a play or from an ability outside one. Not the same as [draw]: only bonuses
	 * can be changed by other cards. Returns the cards drawn, for "+1 Card, revealing it" (Chariot
	 * Race): none if the −1 Card token took the draw's place, or there was nothing to draw.
	 */
	suspend fun plusCards(amount: Int): List<Card> = turn.giveBonus(Bonus.CARDS, amount, this)

	/** "+N Actions". */
	suspend fun plusActions(amount: Int) = giveBonus(Bonus.ACTIONS, amount)

	/** "+N Buys". */
	suspend fun plusBuys(amount: Int) = giveBonus(Bonus.BUYS, amount)

	/** "+$N", from a play or from an ability outside one (Nomads, when gained or trashed). */
	suspend fun plusCoins(amount: Int) = giveBonus(Bonus.COINS, amount)

	/**
	 * On whoever's turn it is, for this player: on another player's turn, only +Cards does
	 * anything (see [Turn.giveBonus]).
	 */
	private suspend fun giveBonus(bonus: Bonus, amount: Int, inLog: Boolean = true) {
		turn.giveBonus(bonus, amount, this, inLog)
	}

	/**
	 * The turn being played, whoever's it is. Card code always runs during one: between turns
	 * nothing happens but extra turns starting (every after-turn ability in today's cards is an
	 * extra turn; Donate's and Mountain Pass's errata moved theirs into a turn), and nothing is
	 * played before the first turn or after the game ends. So this fails outside a turn, rather
	 * than every use deciding what "this turn" means then. [Game.currentTurn] is still null between
	 * turns, for what the game works out at any moment (costs, the table view, the bots).
	 * `open` so that [Play] and [EventScope], which are given their turn, can say it instead.
	 */
	open val turn: Turn get() = game.currentTurn ?: error("No turn is being played: card code runs only during one")

	/** Whether it's anyone's Clean-up phase now ("other than in Clean-up": Tunnel, Weaver, Trail). */
	val isCleanUp: Boolean get() = turn.phase == Phase.CLEAN_UP

	/**
	 * Whether it's this player's own turn, and with [inPhase], that phase of it ("in your Buy
	 * phase": Messenger).
	 */
	fun isYourTurn(inPhase: Phase? = null): Boolean = turn.player == player && (inPhase == null || turn.phase == inPhase)

	/**
	 * Your Buy phase ends, and you return to your Action phase (Villa), keeping the Actions, Buys
	 * and $ you have: it's the Action phase from now on, though what's resolving still finishes.
	 * Then the Buy phase ends, so what's set up for its end happens (Treasury), and after the
	 * Action phase comes another Buy phase. Start-of-turn abilities don't happen again, but
	 * start-of-Buy-phase ones do (Arena). Only in your own Buy phase: check [isYourTurn] first.
	 * Rules: Cavalry 3–4.
	 */
	fun returnToActionPhase() {
		check(isYourTurn(Phase.BUY)) { "$player can only return to their Action phase from their own Buy phase" }
		turn.returnToActionPhase()
	}

	/**
	 * Every card this player gained this turn, whoever's turn it is, or only in [inPhase]. See
	 * [Turn.gainedBy].
	 */
	fun gainedThisTurn(inPhase: Phase? = null): List<Card> = turn.gainedBy(player, inPhase)

	/**
	 * [other]'s scope, for an ability this player resolves that another player carries out
	 * (Cauldron: you resolve it, and the victim gains the Curse).
	 */
	fun scopeOf(other: Player): PlayerScope = PlayerScope(game, other)

	// ---- Moving cards ----

	suspend fun draw(count: Int = 1): List<Card> = game.draw(player, count)

	/**
	 * "Draw until you have [handSize] cards in hand" (Library, Watchtower, Jack of All Trades), until
	 * the hand has [handSize] or there's nothing left to draw. With [eachDrawn], one card at a
	 * time, each handed to it before the next (Library sets Actions aside); without, together, as
	 * one draw. A −1 Card token on the deck takes one draw and the drawing goes on; with the hand
	 * full already, it's left there.
	 *
	 * `(suspend (Card) -> Unit)?` is a function type that may be null: the parentheses make the `?`
	 * apply to the whole type, not to its Unit result.
	 */
	suspend fun drawUntil(handSize: Int, eachDrawn: (suspend (Card) -> Unit)? = null) {
		while (hand.size < handSize) {
			val drawn = draw(if (eachDrawn == null) handSize - hand.size else 1)
			if (eachDrawn != null) for (card in drawn) eachDrawn(card)
			if (drawn.isEmpty() && deck.isEmpty() && discardPile.isEmpty()) return
		}
	}

	// Gaining, trashing and discarding set off abilities ("when you gain / trash / discard…"),
	// so each has one route, here: it moves the cards, then opens a trigger window. Every other
	// way of doing them (Play.trashThis, discardFromDeck, Clean-up) comes through these. Game's
	// own gain, trash and discard only move cards; see [BypassesTriggers].
	//
	// They're `suspend` because a window may ask players things. Kotlin only lets a suspend
	// function be called from another one (or from an inline lambda inside one, like `forEach`),
	// which is why the callers of these are suspend too.

	/**
	 * Gains a [card] from the Supply, then lets when-gain abilities respond (Watchtower). A card
	 * gained by name can come from a pile outside the Supply too (Spoils): see [Game.pileToGainFrom].
	 *
	 * Returns the gained card as it was the moment it was gained, or null if there was none to
	 * gain. If a when-gain ability has moved it since, the handle has lost track of it, so an
	 * effect that goes on to move "the gained card" (Replace) correctly does nothing.
	 */
	// `@OptIn` is this function's consent to call Game's fenced-off gain; see [BypassesTriggers].
	@OptIn(BypassesTriggers::class)
	suspend fun gain(card: CardDef, dest: Destination = discardPile): Tracked? {
		if (controllerGains { gain(card) }) return null
		val from = game.pileToGainFrom(card) ?: return null
		return afterGaining(game.gain(player, card, dest), from)
	}

	/**
	 * "Gain a copy of it" (Disciple, Duplicate, Jester, Messenger): only from the Supply, and only
	 * if its pile's top card has that name (Rules § "Gain a copy"). So not a Spoils or a Traveller
	 * upgrade from outside the Supply, and not a Knight from under a different one. Null if
	 * there's none to gain. See [gain].
	 */
	suspend fun gainCopyOf(card: CardDef, dest: Destination = discardPile): Tracked? {
		val top = game.supply.pileFor(card)?.top ?: return null
		return gain(top, dest)
	}

	/**
	 * Gains [card] as [gain] does, except that its own when-gain ability doesn't trigger this time:
	 * Port's "gain another Port (that doesn't come with another)". Other when-gain abilities, the
	 * player's own included (Watchtower), still do.
	 */
	@OptIn(BypassesTriggers::class)
	suspend fun gainWithoutItsWhenGain(card: CardDef, dest: Destination = discardPile): Tracked? {
		if (controllerGains { gainWithoutItsWhenGain(card) }) return null
		val from = game.pileToGainFrom(card) ?: return null
		return afterGaining(game.gain(player, card, dest), from, itsWhenGainTriggers = false)
	}

	/** Gains this particular card from wherever it is (the trash, for Lurker). See the other [gain]. */
	@OptIn(BypassesTriggers::class)
	suspend fun gain(card: Card, dest: Destination = discardPile): Tracked? {
		if (controllerGains { gain(card) }) return null
		val from = game.zoneOf(card) ?: return null
		return afterGaining(game.gain(player, card, dest), from)
	}

	/**
	 * Gains a tracked card, unless it has moved since it was tracked: "gain the trashed cards"
	 * (Noble Brigand) after a when-trash ability may have moved one. See the other [gain].
	 */
	suspend fun gain(card: Tracked, dest: Destination = discardPile): Tracked? =
		if (game.isTrackable(card)) gain(card.card, dest) else null

	/**
	 * Gains the top card of [pile], a pile outside the Supply that a card says to gain from
	 * (Ferryman's). Null if it's empty. See the other [gain].
	 */
	suspend fun gainFrom(pile: Zone, dest: Destination = discardPile): Tracked? {
		val top = pile.top ?: return null
		return gain(top, dest)
	}

	/**
	 * Gains the top card of the pile [rule] made: "gains a Ruins" (Marauder), whichever Ruins is
	 * on top. Null if it's empty, or no card in this game asks for it. See the other [gain].
	 */
	suspend fun gainFrom(rule: GameRule, dest: Destination = discardPile): Tracked? =
		game.pile(rule)?.let { gainFrom(it, dest) }

	/**
	 * Gains a [card] because it was just bought: a gain like any other, except that it counts as
	 * bought (Hoard), and carries what was [overpaid] for it, for its overpay ability.
	 */
	@OptIn(BypassesTriggers::class)
	internal suspend fun gainBought(card: CardDef, overpaid: Cost = Cost.ZERO): Tracked? {
		if (controllerGains { gain(card) }) return null
		val from = game.supply.pileFor(card) ?: return null
		return afterGaining(game.gain(player, card), from, bought = true, overpaid)
	}

	/**
	 * Possession's "you gain it instead", the one gain rule kept here rather than in a card: while
	 * someone controls this player ([Game.controllerOf]), they gain whatever this player would,
	 * to their own discard pile, and this returns true. This player gains nothing at all, so none
	 * of their when-gain abilities happen, and an effect about "the gained card" (Ironworks) finds
	 * none. [gain] is the gain, done by the controller.
	 */
	private suspend fun controllerGains(gain: suspend PlayerScope.() -> Unit): Boolean {
		val controller = game.controllerOf(player) ?: return false
		PlayerScope(game, controller).gain()
		return true
	}

	private suspend fun afterGaining(
		gained: Card?,
		from: Zone,
		bought: Boolean = false,
		overpaid: Cost = Cost.ZERO,
		itsWhenGainTriggers: Boolean = true,
	): Tracked? {
		val tracked = game.track(gained ?: return null)
		turn.record.recordGain(player, tracked.card)
		game.respondTo(Occurrence.CardGained(player, tracked, from, bought, overpaid, itsWhenGainTriggers))
		return tracked
	}

	/**
	 * Trashes [card], then lets when-trash abilities respond (Fortress). This player is the one
	 * who trashes it, even when another player's card says to (Swindler). False if it couldn't
	 * be moved.
	 */
	suspend fun trash(card: Card): Boolean = trash(game.track(card))

	/** Trashes a tracked card, unless it has moved since it was tracked (Watchtower's "that card"). */
	suspend fun trash(card: Tracked): Boolean = trashAtOnce(listOf(card)).isNotEmpty()

	/**
	 * Trashes [card] as [trash] does, and returns it tracked in the trash, or null if it wasn't
	 * trashed. A later "gain the trashed card" (Noble Brigand) then finds it only if no when-trash
	 * ability has moved it since: see [gain] of a [Tracked].
	 */
	suspend fun trashAndTrack(card: Card): Tracked? = trashAtOnce(listOf(game.track(card))).singleOrNull()

	/**
	 * Trashes [cards] at once (Chapel), then lets when-trash abilities respond to all of them, in
	 * one window. Returns the cards trashed.
	 */
	suspend fun trashAll(cards: Iterable<Card>): List<Card> = trashAtOnce(cards.map(game::track)).map { it.card }

	/** The one route for trashing: every card moves before anything responds. */
	@OptIn(BypassesTriggers::class)
	private suspend fun trashAtOnce(cards: List<Tracked>): List<Tracked> {
		val trashed = cards.mapNotNull { card ->
			if (!game.trash(card, together = cards.size)) return@mapNotNull null // lost track of, so it stays where it is
			Occurrence.CardTrashed(player, game.track(card.card), from = card.zone)
		}
		game.respondTo(trashed)
		return trashed.map { it.trashed }
	}

	/** Discards [card] (from the hand, unless it says otherwise), then lets when-discard abilities respond (Tunnel). */
	suspend fun discard(card: Card): Boolean = discard(game.track(card))

	/** Discards a tracked card, unless it has moved since it was tracked. */
	suspend fun discard(card: Tracked): Boolean = discardAtOnce(listOf(card)).isNotEmpty()

	/**
	 * Discards [cards] at once (Cellar, Militia, the hand in Clean-up), then lets when-discard
	 * abilities respond to all of them, in one window. So a Watchtower discarded along with a
	 * Tunnel has left the hand before Tunnel's Gold is gained. Returns the cards discarded.
	 */
	suspend fun discardAll(cards: Iterable<Card>): List<Card> = discardAtOnce(cards.map(game::track))

	/** The one route for discarding: every card moves before anything responds. */
	@OptIn(BypassesTriggers::class)
	private suspend fun discardAtOnce(cards: List<Tracked>): List<Card> {
		// The last that will move is the one left on top: one lost track of stays where it is.
		val last = cards.indexOfLast(game::isTrackable)
		val discarded = cards.mapIndexedNotNull { i, card ->
			require(card.zone.owner == player.id) { "$player can't discard $card: it isn't theirs" }
			if (!game.discard(card, together = cards.size, lastOfGroup = i == last)) return@mapIndexedNotNull null
			Occurrence.CardDiscarded(player, game.track(card.card), from = card.zone)
		}
		game.respondTo(discarded)
		return discarded.map { it.discarded.card }
	}

	fun putOnDeck(card: Card): Boolean = game.move(card, deck)

	/** Puts [card] into the discard pile, which isn't discarding it: no when-discard abilities happen. */
	fun putIntoDiscardPile(card: Card): Boolean = game.move(card, discardPile)

	/** Sets a tracked card aside in [zone], unless it has moved since it was tracked (Possession's trashed cards). */
	fun setAside(card: Tracked, zone: Zone): Boolean = game.move(card, zone, reason = MoveReason.SET_ASIDE)

	/** Puts [card] into the hand: not drawing it, so nothing that changes draws applies (Patrol, Sea Chart). */
	fun putIntoHand(card: Card): Boolean = game.move(card, hand)

	/** Puts a tracked card into the hand, unless it has moved since it was tracked (Haven's card, next turn). */
	fun putIntoHand(card: Tracked): Boolean = game.move(card, hand)

	/**
	 * Puts [cards] into the hand together (Adventurer's Treasures, Native Village's mat, Donate's
	 * deck and discard pile): one move of them all ([Game.moveAll]). Nothing responds to it, unlike
	 * [discardAll]. Returns the cards put there.
	 */
	fun putAllIntoHand(cards: Iterable<Card>): List<Card> = game.moveAll(cards, hand)

	/**
	 * Puts [card] wherever in the deck this player chooses: on top, under any number of cards,
	 * or on the bottom (Secret Passage; Stash, when shuffled). With an empty deck there's only
	 * one place, so nothing is asked. It's asked as "how many cards above it?", an [AmountChoice]
	 * from 0 (on top) to the deck's size (on the bottom), rather than a list of every place.
	 */
	suspend fun putAnywhereInDeck(card: Card): Boolean {
		val cardsAbove = if (deck.isEmpty()) 0 else chooseCardsAbove(card)
		return game.move(card, deck.under(cardsAbove))
	}

	/** How many cards of the deck should go above [card], which is about to be put into it: from none, on top, to all of them. */
	private suspend fun chooseCardsAbove(card: Card): Int {
		val prompt = "Put ${card.token} under how many cards of your deck? (0 is on top, ${deck.size} is the bottom)"
		val choice = AmountChoice(prompt, 0..deck.size, subject = card, purpose = AmountPurpose.DECK_PLACE)
		while (true) {
			when (val answer = game.deciderFor(player).chooseAmount(game, player, choice)) {
				is Answer.Instead -> doInstead(answer)
				is Answer.Chosen -> {
					val count = answer.value
					require(count != null && choice.allows(count)) { "$player can't put $card under $count cards for \"$prompt\"" }
					return count
				}
			}
		}
	}

	/** Shuffles [cards] into the deck: they go in, then the whole deck is shuffled, even with none (Inn). */
	suspend fun shuffleIntoDeck(cards: Iterable<Card>) = game.shuffleIntoDeck(player, cards.toList())

	/** Puts [card] on the bottom of the deck (Pearl Diver, putting back the card it looked at). */
	fun putOnBottomOfDeck(card: Card): Boolean = game.move(card, deck.onBottom)

	/** Returns [card] to the Supply pile it belongs to (Ambassador). False if it has none. */
	fun returnToSupply(card: Card): Boolean = game.returnToSupply(card)

	/** "Return this to its pile" (Spoils, Madman), unless it has moved since it was tracked. See [Game.returnToPile]. */
	fun returnToPile(card: Tracked): Boolean = game.returnToPile(card)

	/**
	 * The card on top of the pile [card] belongs to, if it's a [card] (Gladiator: "trash a
	 * Gladiator from its pile"): in a split pile, another card may be on top.
	 */
	fun onTopOfItsPile(card: CardDef): Card? = game.homePileOf(card)?.top?.takeIf { it.def == card }

	/**
	 * Exchanges [card] for a [other] (Trader): [card] goes back to its pile and a [other] comes
	 * to this player's discard pile, neither gained nor lost. See [Game.exchange].
	 */
	fun exchange(card: Tracked, other: CardDef): Boolean = game.exchange(player, card, other)

	/** Whether [exchange] could happen now. */
	fun canExchange(card: Tracked, other: CardDef): Boolean = game.canExchange(card, other)

	/** Whether a copy of [def] could go back to the Supply: it has a pile there, even an empty one. */
	fun canReturnToSupply(def: CardDef): Boolean = game.supply.homePileOf(def) != null

	/**
	 * Takes the bottom card of the deck to look at privately (Pearl Diver), shuffling the discard
	 * pile to form a deck first if it's empty. Like any card being looked at, it's set aside
	 * meanwhile (Rules § III, "Revealing or looking at cards"): it isn't in the deck until card
	 * code puts it somewhere, usually back.
	 */
	suspend fun lookAtBottomOfDeck(): Card? =
		game.bottomOfDeck(player)?.also { game.move(it, newLookingAtZone(), reason = MoveReason.PUT) }

	/** Takes the top card of the deck to look at privately (Crystal Ball). See [lookAtFromDeck]. */
	suspend fun lookAtTopOfDeck(): Card? = lookAtFromDeck(1).singleOrNull()

	/**
	 * "+N VP": takes N Victory point tokens (Monument, Bishop). They count towards the score at
	 * the end of the game, and nothing takes them away. [from] is the pile they were on, if any
	 * (Temple's), for the log. On a turn someone else controls (Possession), that player takes them
	 * instead, as with Debt: "you get any tokens they would get".
	 */
	fun plusVp(amount: Int, from: SupplyPile? = null) = takeVpTokens(amount, pile = from?.name)

	/** [plusVp], with where the VP were, for the log: a Supply pile's name, or a Landmark's. */
	private fun takeVpTokens(amount: Int, pile: String? = null, landmark: Landmark? = null) {
		if (amount <= 0) return
		val taker = game.controllerOf(player) ?: player
		taker.vpTokens += amount
		game.record(GameEvent.VpTokensTaken(taker.id, amount, taker.vpTokens, pile, landmark?.name))
	}

	/** The VP on [landmark] now (Arena's, from its setup on). */
	fun vpOn(landmark: Landmark): Int = game.vpOn(landmark)

	/**
	 * "Take 2 VP from here": takes [amount] VP from [from] as +VP, or all there are if fewer, or
	 * with no [amount] all of them (Aqueduct: "take the VP from this"). Returns how many.
	 */
	fun takeVp(amount: Int? = null, from: Landmark): Int {
		val taken = game.takeVp(from, amount ?: Int.MAX_VALUE)
		takeVpTokens(taken, landmark = from)
		return taken
	}

	/**
	 * "Move 1 VP from its pile to this" (Aqueduct): if [from] has any VP, moves one of them to [to].
	 * On no pile, or one with no VP, nothing moves. Returns whether one did.
	 */
	fun moveVp(from: SupplyPile?, to: Landmark): Boolean {
		val onPile = from?.extensions?.get<CommonTokensOnPile>() ?: return false
		if (onPile.count(CommonToken.VP) == 0) return false
		onPile.add(CommonToken.VP, -1)
		game.addVp(to, 1)
		game.record(GameEvent.VpMoved(player.id, from.name, to.name, game.vpOn(to)))
		return true
	}

	/**
	 * "Each player bids once, up to [most] Debt, ending with you" (Mountain Pass): from the player
	 * to this one's left round to this one, each bids more Debt than the highest bid so far, or
	 * passes. The first bid can be none. [asker] is what's asking (Mountain Pass), which the
	 * question names as what the bid is for. Returns the high bid, or null if everyone passed.
	 */
	suspend fun eachPlayerBids(most: Int, asker: CardShaped): Bid? {
		var high: Bid? = null
		for (bidder in game.playersAfter(player) + player) {
			val lowest = high?.let { it.amount + 1 } ?: 0
			if (lowest > most) break
			val amount = scopeOf(bidder).chooseBid(lowest..most, high, asker)
			game.record(GameEvent.BidMade(bidder.id, amount))
			if (amount != null) high = Bid(bidder, amount)
		}
		return high
	}

	/** This player's bid, from [allowed], or null to pass. See [eachPlayerBids]. */
	private suspend fun chooseBid(allowed: IntRange, high: Bid?, asker: CardShaped): Int? {
		val highest = high?.let { "the high bid is ${it.amount} Debt, by ${it.bidder.calledBy(player)}" }
			?: "no one has bid yet"
		val prompt = "Bid Debt for ${asker.token}? ($highest)"
		val choice = AmountChoice(prompt, allowed, canPass = true, meaning = ::BidOption, purpose = AmountPurpose.BID, highBid = high, asker = asker)
		while (true) {
			when (val answer = game.deciderFor(player).chooseAmount(game, player, choice)) {
				is Answer.Instead -> doInstead(answer)
				is Answer.Chosen -> {
					require(choice.allows(answer.value)) { "$player can't bid ${answer.value} for \"$prompt\"" }
					return answer.value
				}
			}
		}
	}

	/** The Supply pile [card] belongs to, empty or not ("the Temple pile"), or null if it has none in this game. */
	fun pileOf(card: CardDef): SupplyPile? = game.supply.homePileOf(card)

	/** How many [token]s are on [pile]: none on no pile. */
	fun tokensOn(pile: SupplyPile?, token: CommonToken): Int = pile?.extensions?.get<CommonTokensOnPile>()?.count(token) ?: 0

	/**
	 * "Add 1 VP to the Temple pile": puts [amount] [token]s on [to], from the common pool. On no
	 * pile (a card whose pile isn't in the game) it does nothing.
	 */
	fun addTokens(amount: Int, token: CommonToken, to: SupplyPile?) {
		if (to == null || amount <= 0) return
		val tokens = to.extensions.getOrPut(::CommonTokensOnPile)
		tokens.add(token, amount)
		game.record(GameEvent.TokensAdded(player.id, token, amount, to.name, tokens.count(token)))
	}

	/**
	 * "Take the VP from the pile": takes every [token] on [from], VP tokens as +VP and Debt tokens
	 * as +Debt ([plusVp], [plusDebt]). Returns how many.
	 */
	suspend fun takeTokens(token: CommonToken, from: SupplyPile?): Int {
		val taken = from?.extensions?.get<CommonTokensOnPile>()?.takeAll(token) ?: 0
		when (token) {
			CommonToken.VP -> plusVp(taken, from)
			CommonToken.DEBT -> plusDebt(taken, from)
		}
		return taken
	}

	/** How many Coffers this player could spend right now: all of them on their own turn, otherwise none. */
	val spendableCoffers: Int get() = game.coffersSpendableBy(player)

	/** "+N Coffers": puts N tokens on this player's Coffers mat, to spend for +$1 each on a turn of theirs. */
	fun plusCoffers(amount: Int) {
		if (amount <= 0) return
		player.coffers += amount
		game.record(GameEvent.CoffersTaken(player.id, amount, player.coffers))
	}

	/** How many Villagers this player could spend right now: all of them in their own Action phase, otherwise none. */
	val spendableVillagers: Int get() = game.villagersSpendableBy(player)

	/**
	 * "+N Villagers": puts N tokens on this player's Villagers mat, to spend for +1 Action each in
	 * an Action phase of theirs. Like Coffers, they're the player's own, even on a turn someone else
	 * controls (Possession), who can have them spent but doesn't take them.
	 */
	fun plusVillagers(amount: Int) {
		if (amount <= 0) return
		player.villagers += amount
		game.record(GameEvent.VillagersTaken(player.id, amount, player.villagers))
	}

	/**
	 * "+N Debt": takes N Debt tokens (Capital; buying a card or Event with Debt in its cost; from a
	 * pile with Tax, [from] being that pile, for the log). While
	 * they have any, they can't buy anything, until they pay it off. On a turn someone else controls
	 * (Possession), that player takes them instead: "any Debt they would get, you get instead".
	 */
	suspend fun plusDebt(amount: Int, from: SupplyPile? = null) {
		if (amount <= 0) return
		val taker = game.controllerOf(player) ?: player
		taker.debt += amount
		game.record(GameEvent.DebtTaken(taker.id, amount, taker.debt, from?.name))
	}

	/** How much Debt this player could pay off right now (see [Game.debtPayableBy]). */
	val payableDebt: Int get() = game.debtPayableBy(player)

	/** Does what this player's decider did instead of answering a question, which is then asked again. */
	private suspend fun doInstead(answer: Answer.Instead) = when (answer) {
		is Answer.SpendCoffers -> spendCoffers(answer.count)
		is Answer.SpendVillagers -> spendVillagers(answer.count)
		is Answer.PayOffDebt -> payOffDebt(answer.count)
		is Answer.Give -> give(answer)
		is Answer.EndGame -> game.endByCheat(answer.by)
	}

	/**
	 * Pays $[count] to pay off that much Debt: a decider's [Answer.PayOffDebt], or the end of the
	 * turn's question ([offerToPayOffDebt]). Only on this player's own turn, and no more than they
	 * have Debt and $ for ([Game.debtPayableBy]), so asking for more is a bug in the decider. It
	 * doesn't use a Buy.
	 */
	private fun payOffDebt(count: Int) {
		require(count in 1..payableDebt) { "$player can't pay off $count Debt now (they may pay off $payableDebt)" }
		player.debt -= count
		turn.spend(count)
		game.record(GameEvent.DebtPaidOff(player.id, count, player.debt))
	}

	/**
	 * Offers to pay off Debt with the $ this player has, where they may have no other question to
	 * do it at, though they may at any time in their turn: before each buy, since with Debt
	 * nothing can be bought, and as the last thing in their turn, since Capital's Debt comes in
	 * Clean-up and $ lasts all turn. Not asked without Debt and $ for it. Its options are
	 * from none up, each a [DebtPayment] to a bot.
	 */
	internal suspend fun offerToPayOffDebt() {
		while (true) {
			val most = payableDebt
			if (most == 0) return
			val prompt = "Pay off how much Debt? (you have ${player.debt} Debt and ${Cost(turn.coins)})"
			val choice = AmountChoice(prompt, 0..most, meaning = ::DebtPayment, purpose = AmountPurpose.PAY_DEBT)
			when (val answer = game.deciderFor(player).chooseAmount(game, player, choice)) {
				is Answer.Instead -> doInstead(answer)
				is Answer.Chosen -> {
					val count = answer.value
					require(count != null && choice.allows(count)) { "$player can't pay off $count Debt for \"$prompt\"" }
					if (count > 0) payOffDebt(count)
					return
				}
			}
		}
	}

	/**
	 * A cheat, for testing: [gift]'s card, the top card of a pile, goes into a player's hand. It's
	 * logged as given, so no one takes it for a gain, which it isn't.
	 */
	private fun give(gift: Answer.Give) {
		val pile = game.zoneOf(gift.card)
		require((pile is SupplyPile || pile is NonSupplyPile) && pile.top === gift.card) {
			"Only the top card of a pile can be given, which ${gift.card} isn't"
		}
		game.record(GameEvent.Given(gift.by, gift.to, gift.card.def, gift.onDeck))
		val to = game.player(gift.to)
		game.move(gift.card, if (gift.onDeck) to.deck else to.hand)
	}

	/**
	 * Spends [count] Coffers tokens for +$[count]: a decider's [Answer.SpendCoffers], or a card's
	 * own question ([spendAnyCoffers]). Only on this player's own turn and no more than they have
	 * ([Game.coffersSpendableBy]), so asking for more is a bug in the decider.
	 */
	private suspend fun spendCoffers(count: Int) {
		require(count in 1..game.coffersSpendableBy(player)) {
			"$player can't spend $count Coffers now (they may spend ${game.coffersSpendableBy(player)})"
		}
		player.coffers -= count
		giveBonus(Bonus.COINS, count, inLog = false) // logged as the spending, just below
		game.record(GameEvent.CoffersSpent(player.id, count, player.coffers))
	}

	/**
	 * Spends [count] Villager tokens for +1 Action each: a decider's [Answer.SpendVillagers], or the
	 * Action phase's when an Action is played with none left ([Turn.actionPhase]). Only in this
	 * player's own Action phase and no more than they have ([Game.villagersSpendableBy]), so asking
	 * for more is a bug in the decider. It's +Actions, so after Snowy Village it gives nothing
	 * (Snowy Village 3), though the tokens are still spent.
	 */
	internal suspend fun spendVillagers(count: Int) {
		require(count in 1..game.villagersSpendableBy(player)) {
			"$player can't spend $count Villagers now (they may spend ${game.villagersSpendableBy(player)})"
		}
		player.villagers -= count
		game.record(GameEvent.VillagersSpent(player.id, count, player.villagers))
		giveBonus(Bonus.ACTIONS, count, inLog = false) // the spending is its log entry, just above
	}

	/**
	 * "Spend any number of Coffers" for a better gain (Butcher): asks how many, from none to all
	 * this player may spend now, spends them, and returns how many. Each still gives +$1, as
	 * spending always does. [thenGain] is what the gain that follows allows for each number,
	 * measured from [subject] (Butcher's trashed card): what each number means to a bot, which
	 * reads the limits to judge them. If the player spends some the usual way instead, it's asked
	 * again for what's left, and those don't count for the card. Not asked when none can be spent.
	 */
	suspend fun spendAnyCoffers(subject: Card, thenGain: (coffers: Int) -> GainLimit): Int {
		while (true) {
			val most = game.coffersSpendableBy(player)
			if (most == 0) return 0
			val prompt = "Spend how many Coffers?"
			val choice = AmountChoice(prompt, 0..most, subject = subject, meaning = thenGain, purpose = AmountPurpose.SPEND_COFFERS)
			when (val answer = game.deciderFor(player).chooseAmount(game, player, choice)) {
				is Answer.Instead -> doInstead(answer)
				is Answer.Chosen -> {
					val count = answer.value
					require(count != null && choice.allows(count)) { "$player can't spend $count Coffers for \"$prompt\"" }
					if (count > 0) spendCoffers(count)
					return count
				}
			}
		}
	}

	/** Puts a tracked card on the deck, unless it has moved since it was tracked. */
	fun putOnDeck(card: Tracked): Boolean = game.move(card, deck)

	/**
	 * Discards between [min] and [max] cards from the hand, as the player chooses (fewer, if the
	 * hand is too small), all at once. [max] is [min] unless given, so `discardFromHand(2)` is
	 * "discard 2 cards" and `discardFromHand(0, ANY_NUMBER)` is "any number". With [optional] the
	 * player may also discard none, even though [min] is above 0: `discardFromHand(2, optional =
	 * true)` is "you may discard 2 cards", 0 or 2 and nothing between. Returns the discarded
	 * cards. The prompt is worded from the numbers, with [suffix] after them, in the card's own words,
	 * for what the discarding is for ("for +$1 each": Storeroom's).
	 */
	suspend fun discardFromHand(
		min: Int,
		max: Int = min,
		optional: Boolean = false,
		suffix: CardText? = null,
	): List<Card> = discardAll(chooseCards(CardPick(AnyCard, hand, Purpose.DISCARD, min, max, optional, suffix = suffix, source = sourceOf(hand))))

	/** Sets the top card of the deck aside in [dest] (shuffling first if needed), unseen: Native Village. */
	suspend fun setAsideFromDeck(dest: Zone): Card? =
		game.moveFromDeck(player, 1, dest, MoveReason.SET_ASIDE).singleOrNull()

	/**
	 * Puts the whole deck into the discard pile, without looking through it (Chancellor). It
	 * isn't discarding, so no when-discard abilities happen. It never shuffles.
	 */
	fun putDeckIntoDiscardPile() {
		val moved = game.moveAll(deck, discardPile)
		if (moved.isNotEmpty()) game.record(GameEvent.DeckPutIntoDiscardPile(player.id, moved.size))
	}

	/** Discards the top card of the deck (shuffling first if needed) and returns it. */
	suspend fun discardFromDeck(): Card? = game.topOfDeck(player)?.also { discard(it) }

	/** Trashes the top card of the deck (shuffling first if needed) and returns it (Swindler). */
	suspend fun trashFromDeck(): Card? = game.topOfDeck(player)?.also { trash(it) }

	/** Reveals the top card of the deck into [into], for effects that reveal one at a time (Saboteur). */
	suspend fun revealNextFromDeck(into: Zone): Card? =
		game.moveFromDeck(player, 1, into, MoveReason.PUT).singleOrNull()?.also { reveal(it) }

	/**
	 * "Dig for" cards: reveals cards from the deck one at a time until [count] of them pass
	 * [filter] (Adventurer: 2 Treasures; Saboteur: 1 costing $3 or more). Every revealed card is
	 * set aside, so if the deck runs out, the discard pile is shuffled without them; if that's
	 * empty too, the dig stops with what it found. Nothing is done with the cards: the card
	 * that dug moves them, usually [Dig.found] first and then whatever is left (`discardAll(dig)`).
	 */
	suspend fun digFor(count: Int = 1, filter: (Card) -> Boolean): Dig {
		val revealed = newSetAsideZone(REVEALED)
		val found = mutableListOf<Card>()
		while (found.size < count) {
			val card = revealNextFromDeck(into = revealed) ?: break
			if (filter(card)) found += card
		}
		return Dig(found, revealed)
	}

	/**
	 * Reveals the top card of the deck (shuffling first if needed), and [chooser] decides whether
	 * this player discards it or puts it back (Spy, Scrying Pool): this player, or the one whose
	 * Attack it is.
	 */
	suspend fun discardOrPutBackTopCard(chooser: PlayerScope = this) {
		val revealed = revealFromDeck(1)
		val own = chooser.player == player
		val toDiscard = chooser.chooseCard(
			"Discard ${player.possessiveFor(chooser.player)} revealed card? (Enter puts it back)",
			revealed, if (own) Purpose.DISCARD else Purpose.DISCARD_FOR_OPPONENT, optional = true, step = Step.DiscardOrPutBack)
		if (toDiscard != null) discard(toDiscard)
		for (card in revealed.toList()) putOnDeck(card)
	}

	/** Reveals up to [count] cards from the top of the deck, setting them aside while they're handled. */
	suspend fun revealFromDeck(count: Int): Zone {
		val revealed = newSetAsideZone(REVEALED)
		game.moveFromDeck(player, count, revealed, MoveReason.PUT)
		reveal(revealed.toList())
		return revealed
	}

	/**
	 * Takes up to [count] cards from the top of the deck to look at privately. Everyone is told
	 * how many ([GameEvent.LookedAt]); only this player sees which.
	 */
	suspend fun lookAtFromDeck(count: Int): Zone = newLookingAtZone().also { looking ->
		val moved = game.moveFromDeck(player, count, looking, MoveReason.PUT)
		if (moved.isNotEmpty()) game.record(GameEvent.LookedAt(player.id, moved.size))
	}

	/**
	 * Plays [card] right now, outside the usual plays in your Action and Buy phases, on whoever's
	 * turn it is: Pirate reacting to a gain, Sailor playing a gained Duration. It goes into your
	 * play area and uses no Action. Does nothing and returns false if [card] has been lost track
	 * of (Sailor can't play a gained card that Watchtower moved, nor play one card twice).
	 */
	suspend fun playNow(card: Tracked, times: Int = 1): Boolean {
		if (!game.isTrackable(card)) return false
		turn.play(card.card, times, by = player)
		return true
	}

	/**
	 * "You may pay $[amount] for …" (Pageant): takes it from the turn's money pool, if it's this
	 * player's turn and the pool has that much. Whether it was paid.
	 */
	fun payCoins(amount: Int): Boolean {
		if (!isYourTurn() || turn.coins < amount) return false
		turn.spend(amount)
		return true
	}

	/** "Takes their −$1 token" (Bridge Troll's victims): see [MinusCoinToken]. Nothing if they have it already. */
	fun takeMinusCoinToken() {
		val token = player.extensions.getOrPut(::MinusCoinToken)
		if (token.held) return
		token.held = true
		game.record(GameEvent.MinusTokenChanged(player.id, MinusToken.COIN, on = true))
	}

	/**
	 * "Puts their −1 Card token on their deck" (Relic's victims): see [MinusCardToken]. Nothing if
	 * it's there already. Returns whether it was put there now (Borrow: "if it isn't, put it there and +$1").
	 */
	fun putMinusCardTokenOnDeck(): Boolean {
		val token = player.extensions.getOrPut(::MinusCardToken)
		if (token.onDeck) return false
		token.onDeck = true
		game.record(GameEvent.MinusTokenChanged(player.id, MinusToken.CARD, on = true))
		return true
	}

	/**
	 * "You may call this, to …" (Reserve cards): a response, while [card] is on this player's
	 * Tavern mat, that moves it into play and then does [then]. Calling isn't playing (Rules §
	 * "Reserve cards"): it uses no Action, isn't counted as a play, and sets off nothing that a
	 * play does. [then] runs as a play of the card all the same, in whoever's turn it is (Duplicate
	 * on another player's), so bonuses work as usual and it has a handle to the card in play. The
	 * card is discarded in that turn's Clean-up, unless what [then] sets up keeps it (Royal
	 * Carriage replaying a Duration). Null if the card isn't on the mat. [alsoNeeds]: other cards
	 * it needs where they are, or it isn't offered (Royal Carriage: the card it would replay).
	 */
	fun mayCall(card: Card, alsoNeeds: List<Tracked> = emptyList(), then: suspend Play.() -> Unit): Response? {
		if (card !in tavernMat) return null
		val onMat = game.track(card)
		return Response(card, needs = listOf(onMat) + alsoNeeds) {
			if (game.move(onMat, inPlay, reason = MoveReason.CALL)) Play(turn, card, game.track(card), player).then()
		}
	}

	/**
	 * Sets [card] aside face up, to be played at the start of this player's next turn (Farmhands,
	 * when gained): then it's played as [playNow] plays a card, using no Action, in the Action
	 * phase's place, so a Treasure can be played there too. It's an ability no play set up, so
	 * nothing ties it to the card that set this up. Returns false, and sets nothing up, if [card]
	 * couldn't be moved.
	 */
	fun playAtStartOfNextTurn(card: Card): Boolean {
		val zone = newFaceUpZone("set aside to play next turn")
		if (!game.move(card, zone, reason = MoveReason.SET_ASIDE)) return false
		val setUpIn = turn.number
		game.abilities.add(Ability(player, game.track(card), Lifetime.Unlimited, PlayAtStartOfTurn, setUpIn))
		return true
	}

	/**
	 * At the start of this player's next turn, [effect] happens as a play of [card], which was set
	 * aside until then, for an ability no play set up (Horse Traders, set aside as a Reaction on
	 * someone else's turn). So "+1 Card" there is +Cards, and "this" is [card] where it was set
	 * aside: if something has moved it, it can't be moved again, but the rest still happens. Inside
	 * [effect], use only its receiver, so the kept lambda doesn't keep this scope (see [Ability]).
	 */
	fun atStartOfNextTurn(card: Tracked, effect: suspend Play.() -> Unit) {
		val setUpIn = turn.number
		game.abilities.add(Ability(player, card, Lifetime.Unlimited, AtStartOfTurn(effect), setUpIn))
	}

	/**
	 * At the end of this turn, after Clean-up's draw, this player does [effect] (Farrier's
	 * overpay). It's an ability no play set up, about [card], which the log names when it
	 * happens. Inside [effect], `this` is this player's [TriggerScope]: use only that, so the
	 * kept lambda doesn't keep this scope (see [Ability]). [about] says what it does, for the
	 * status ([Ability.about]).
	 */
	fun atEndOfThisTurn(card: Card, about: CardText? = null, effect: suspend TriggerScope.() -> Unit) {
		game.abilities.add(Ability(player, game.track(card), Lifetime.ThisTurn, AtEndOfTurn(player, effect), turn.number, about))
	}

	/**
	 * Sets up abilities that last for the rest of this turn, for an ability no card's play set up:
	 * a State's (Envious: Silver and Gold make $1), called [name], which the status shows them by.
	 * As in a play's `thisTurn`, inside [setUp] `this` is an [OngoingScope].
	 */
	fun thisTurn(name: String, setUp: OngoingScope.() -> Unit) {
		val setUpIn = turn.number
		OngoingScope(game, player, Lifetime.ThisTurn) { does, about, _ ->
			game.abilities.add(Ability(player, source = null, Lifetime.ThisTurn, does, setUpIn, about, name))
		}.setUp()
	}

	/**
	 * At the start of this player's next turn, they do [effect] (Blessed Village's Boon, when its
	 * gainer chooses then). Like [atEndOfThisTurn], an ability no play set up, about [card], which
	 * the log names when it happens; it needs nothing of the card, wherever it is by then. Inside
	 * [effect], use only its receiver (see [Ability]).
	 */
	fun atStartOfNextTurn(card: Card, about: CardText? = null, effect: suspend TriggerScope.() -> Unit) {
		game.abilities.add(Ability(player, game.track(card), Lifetime.Unlimited, AtStartOfNextTurn(first = false, effect), turn.number, about))
	}

	/**
	 * How much to overpay for [card], which is being bought ([Overpay]): from
	 * nothing up to all the $ and Potions left beyond its cost. Not asked when nothing is left
	 * over, nor while someone else controls this player (Possession), since then they gain
	 * nothing and the overpay ability can't happen. Spending Coffers here is allowed, and then
	 * it's asked again, with more to spare.
	 */
	internal suspend fun chooseOverpayment(card: Card): Cost {
		if (game.controllerOf(player) != null) return Cost.ZERO
		while (true) {
			val cost = costOf(card.def)
			val spareCoins = turn.coins - cost.coins
			val sparePotions = turn.potions - cost.potions
			// Coffers not yet spent count too: they can be spent at this question.
			if (spareCoins == 0 && sparePotions == 0 && spendableCoffers == 0) return Cost.ZERO
			val prompt = "Overpay for ${card.token}? (it costs $cost; you have ${Cost(turn.coins, turn.potions)})"
			val choice = PaymentChoice(prompt, most = Cost(spareCoins, sparePotions), subject = card)
			when (val answer = game.deciderFor(player).choosePayment(game, player, choice)) {
				is Answer.Instead -> doInstead(answer)
				is Answer.Chosen -> {
					require(choice.allows(answer.value)) { "$player can't overpay ${answer.value} for \"$prompt\"" }
					return answer.value
				}
			}
		}
	}

	/**
	 * A fresh zone for cards an effect sets aside (Library). They're face up, as set-aside cards
	 * are unless a card says otherwise, so everyone sees them.
	 */
	fun newSetAsideZone(name: String = "set aside"): Zone = Zone(name, player.id)

	/** A fresh zone for cards this player is looking at, which only they see (Pearl Diver, Sentry). */
	private fun newLookingAtZone(): Zone = LookingAtZone(player.id)

	/**
	 * A fresh zone for cards set aside face down across turns, several together, [by] a card (Archive): only
	 * this player sees which. For one card, [setAsideFaceDown] makes its own.
	 */
	fun newFaceDownZone(by: CardShaped): Zone = FaceDownZone(setAsideWith(by), player.id)

	/**
	 * What a zone of cards set aside by a card is called: "set aside with Ghost". A client shows it as the zone's name
	 * ("Set aside with Ghost: Blessed Village"), so cards set aside by different cards are told apart.
	 */
	private fun setAsideWith(by: CardShaped) = "set aside with ${by.name}"

	/** A fresh zone for cards set aside face up across turns [by] a card (Blockade), shown to everyone. */
	fun newFaceUpZone(by: CardShaped): FaceUpZone = newFaceUpZone(setAsideWith(by))

	/** A fresh face-up zone the engine names itself (Farmhands' "set aside to play next turn"). */
	internal fun newFaceUpZone(name: String): FaceUpZone = FaceUpZone(name, player.id)

	/**
	 * Sets [card] aside face down in a zone of its own, [by] a card (Haven): still this player's
	 * card, but only they know which it is. Returns a handle for getting it back later.
	 */
	fun setAsideFaceDown(card: Card, by: CardShaped): Tracked {
		val zone = FaceDownZone(setAsideWith(by), player.id)
		game.move(card, zone, reason = MoveReason.SET_ASIDE)
		return game.track(card)
	}

	/**
	 * Sets [card] aside face up in a zone of its own, [by] a card, for everyone to see (Joust's
	 * Province). Returns a handle to it there: one taken before the move would have lost track of
	 * it, since moving a card is what loses track.
	 */
	fun setAsideFaceUp(card: Card, by: CardShaped): Tracked = setAsideFaceUp(card, setAsideWith(by))

	/** The same, in a zone the engine names itself (the Estate token's "set aside with the Estate token"). */
	internal fun setAsideFaceUp(card: Card, name: String): Tracked {
		game.move(card, newFaceUpZone(name), reason = MoveReason.SET_ASIDE)
		return game.track(card)
	}

	/**
	 * The cards in your play area that Clean-up would discard from play this turn: those no ability
	 * with a turn still to come keeps there (Improve). A Duration that's staying isn't one, nor a
	 * throne-room staying with it.
	 */
	val wouldDiscardFromPlay: List<Card> get() = game.abilities.keptInPlay(game, player).let { kept -> inPlay.filterNot { it in kept } }

	/**
	 * "An Action card you don't have a copy of in play" (Shop, Conclave, Imp), judged by name as the
	 * play area is when the spec is checked. A card being played is in play already, so it never
	 * allows another of itself.
	 */
	val actionWithNoCopyInPlay: CardSpec get() = ActionCard.withNoCopyIn(inPlay)

	/**
	 * What [card] costs right now (see [Game.costOf]): all of it, $, Potion and Debt. "+$1 per $1
	 * it costs" (Salvager) reads its `coins`.
	 */
	fun costOf(card: CardDef): Cost = game.costOf(card)

	/**
	 * "Costing less than [card]", or "cheaper": its cost now, Potion and Debt included, so card
	 * code needn't think about them (a card cheaper than a $3P card may cost $3 without a Potion).
	 */
	fun lessThan(card: CardDef): CostLimit = lessThan(costOf(card))

	suspend fun reveal(card: Card) = reveal(listOf(card))

	/**
	 * The one route for revealing: records it, then lets abilities that answer a reveal respond
	 * (Patron), in one window for all the cards, wherever they are.
	 */
	suspend fun reveal(cards: List<Card>) {
		if (cards.isEmpty()) return
		game.record(GameEvent.Revealed(player.id, cards))
		game.respondTo(Occurrence.CardsRevealed(player, cards))
	}

	/**
	 * Reveals the whole hand (Bureaucrat, Cutpurse, Shanty Town). Unlike [reveal], an empty hand
	 * is revealed too: what a hand reveal shows is what isn't in it.
	 */
	suspend fun revealHand() {
		val cards = hand.toList()
		game.record(GameEvent.Revealed(player.id, cards, wholeHand = true))
		if (cards.isNotEmpty()) game.respondTo(Occurrence.CardsRevealed(player, cards))
	}

	// ---- Decisions ----

	/**
	 * Asks this player to choose between [min] and [max] cards from [from] that pass [filter].
	 * If there aren't enough options, they choose as many as they can. With [optional] they may
	 * also choose none at all, even though [min] is above 0 ("you may discard 2 cards"); with
	 * `min = 0` it changes nothing. [rule] is what the cards chosen together must also be
	 * ([CardRule.DifferentNames]); it can lower how many can be chosen. [step] is for the engine's own
	 * questions ([Step]), which a client words itself.
	 */
	internal suspend fun chooseCards(
		prompt: String,
		from: Iterable<Card>,
		purpose: Purpose,
		min: Int = 0,
		max: Int = Int.MAX_VALUE,
		optional: Boolean = false,
		subject: Card? = null,
		thenGain: GainLimit? = null,
		rule: CardRule? = null,
		step: Step? = null,
		filter: (Card) -> Boolean = { true },
	): List<Card> = chooseCards(CardPick(AnyCard, from, purpose, min, max, optional, subject, thenGain, prompt = { prompt }, rule = rule, filter = filter, step = step))

	/** Asks for cards, with a prompt in the card's own [words] (Tournament's "gain a Prize or a Duchy onto your deck"). */
	suspend fun chooseCards(
		words: CardText,
		from: Iterable<Card>,
		purpose: Purpose,
		min: Int = 0,
		max: Int = Int.MAX_VALUE,
		optional: Boolean = false,
		rule: CardRule? = null,
		filter: (Card) -> Boolean = { true },
	): List<Card> = chooseCards(CardPick(AnyCard, from, purpose, min, max, optional, words = words, rule = rule, filter = filter))

	/**
	 * Asks the question [pick] describes: the one place a choice of cards is asked, which every
	 * other way of choosing cards comes to. Its options are made afresh each time it's asked, as
	 * it is again after the player spends Coffers: that can make more cards affordable.
	 */
	internal suspend fun chooseCards(pick: CardPick): List<Card> {
		while (true) {
			val options = pick.from.filter { pick.what.matches(game, it) && pick.filter(it) }
			val most = minOf(pick.max, pick.rule?.mostOf(options) ?: options.size)
			val least = minOf(pick.min, most)
			if (most == 0) return emptyList()
			val mayChooseNone = pick.optional && least > 0
			val text = pick.promptText()
			val choice = CardChoice(text, pick.purpose, options, least, most, pick.subject, pick.thenGain, mayChooseNone, pick.rule, pick.step)
			val chosen = when (val answer = game.deciderFor(player).chooseCards(game, player, choice)) {
				is Answer.Chosen -> answer.value
				is Answer.Instead -> {
					doInstead(answer)
					continue
				}
			}
			require(chosen.size in least..most || mayChooseNone && chosen.isEmpty()) {
				"$player chose ${chosen.size} cards for \"$text\"; needed ${if (mayChooseNone) "none, or " else ""}$least to $most"
			}
			require(chosen.toSet().size == chosen.size && options.containsAll(chosen)) {
				"$player chose cards that weren't options for \"$text\": $chosen"
			}
			require(choice.keepsRule(chosen)) { "$player's choice for \"$text\" breaks its rule: ${pick.rule?.problemWith(chosen)}" }
			return chosen
		}
	}

	/**
	 * The Buy phase's question in a game with Events or Projects: a card from [cards], an Event
	 * from [events] or a Project from [projects], or nothing, which ends the buying. Each is made
	 * afresh each time it's asked, as it is again after the player spends Coffers. Null if there's
	 * nothing to buy, or they stop.
	 */
	internal suspend fun chooseBuy(prompt: () -> String, cards: () -> List<Card>, events: () -> List<Event>, projects: () -> List<Project>): Purchase? {
		while (true) {
			val choice = BuyChoice(prompt(), cards(), events(), projects())
			if (choice.isEmpty) return null
			val purchase = when (val answer = game.deciderFor(player).chooseBuy(game, player, choice)) {
				is Answer.Chosen -> answer.value
				is Answer.Instead -> {
					doInstead(answer)
					continue
				}
			}
			require(
				when (purchase) {
					null -> true
					is Purchase.OfCard -> purchase.card in choice.cards
					is Purchase.OfEvent -> purchase.event in choice.events
					is Purchase.OfProject -> purchase.project in choice.projects
				},
			) { "$player chose $purchase, which wasn't an option for \"${choice.prompt}\"" }
			return purchase
		}
	}

	/**
	 * Asks [pick] as a choice of one card, or of none if it's optional. `copy` is a data class's:
	 * the same pick with the numbers changed.
	 */
	private suspend fun chooseOne(pick: CardPick): Card? =
		chooseCards(pick.copy(min = if (pick.optional) 0 else 1, max = 1)).singleOrNull()

	/**
	 * Asks this player's decider [question] until it answers it, spending Coffers each time
	 * that's its answer instead. [question] is asked afresh each time, so it can make the
	 * question again from what's true now.
	 *
	 * `inline` copies the function's body, lambda included, into each place that calls it, so the
	 * lambda can call `suspend` functions (the decider's) without being a `suspend` lambda itself.
	 */
	private suspend inline fun <T> ask(question: (Decider) -> Answer<T>): T {
		while (true) {
			when (val answer = question(game.deciderFor(player))) {
				is Answer.Chosen -> return answer.value
				is Answer.Instead -> doInstead(answer)
			}
		}
	}

	/**
	 * Asks for one card. Returns null if [optional] and the player declines, or if there's nothing
	 * to choose. [step] is for the engine's own questions ([Step]), which a client words itself.
	 */
	internal suspend fun chooseCard(
		prompt: String,
		from: Iterable<Card>,
		purpose: Purpose,
		optional: Boolean,
		subject: Card? = null,
		thenGain: GainLimit? = null,
		step: Step? = null,
		filter: (Card) -> Boolean = { true },
	): Card? =
		chooseOne(CardPick(AnyCard, from, purpose, optional = optional, subject = subject, thenGain = thenGain, prompt = { prompt }, filter = filter, step = step))

	/**
	 * Asks for one card, with a prompt in the card's own [words], where nothing general says what the
	 * question is.
	 */
	suspend fun chooseCard(
		words: CardText,
		from: Iterable<Card>,
		purpose: Purpose,
		optional: Boolean,
		subject: Card? = null,
		filter: (Card) -> Boolean = { true },
	): Card? = chooseOne(CardPick(AnyCard, from, purpose, optional = optional, subject = subject, words = words, filter = filter))

	/**
	 * Asks this player to choose between [min] and [max] cards from [from] that [what] allows, with
	 * the prompt worded from the choice: the verb from [purpose], the numbers, [what], and where the
	 * cards are if that's the hand, discard pile or trash. [suffix] adds what the card says after
	 * that, in its own words (Hamlet's "for +1 Action"). [into], for [chooseCard], is where the card will go, if
	 * the purpose doesn't say: "onto your Island mat", or another player's hand, "to Bob" (Masquerade). [source] names where the cards are when that isn't
	 * one of those ("from the Supply"), or null to say nothing. [doneBy] is the player who'll do
	 * [purpose] with the card, if not this one nor the cards' owner (Swindler's victim, for [Purpose.GIVE]).
	 */
	suspend fun chooseCards(
		what: CardSpec,
		from: Iterable<Card>,
		purpose: Purpose,
		min: Int = 0,
		max: Int = ANY_NUMBER,
		optional: Boolean = false,
		subject: Card? = null,
		thenGain: GainLimit? = null,
		suffix: CardText? = null,
		source: String? = sourceOf(from, what),
		rule: CardRule? = null,
	): List<Card> = chooseCards(CardPick(what, from, purpose, min, max, optional, subject, thenGain, suffix, source, rule = rule, doneBy = otherOwnerOf(from)))

	/** Asks for one card that [what] allows, with a prompt worded from the choice ([chooseCards]). */
	suspend fun chooseCard(
		what: CardSpec,
		from: Iterable<Card>,
		purpose: Purpose,
		optional: Boolean,
		subject: Card? = null,
		thenGain: GainLimit? = null,
		suffix: CardText? = null,
		source: String? = sourceOf(from, what),
		doneBy: Player? = null,
		into: Destination? = null,
	): Card? = chooseOne(
		CardPick(
			what, from, purpose, optional = optional, subject = subject, thenGain = thenGain, suffix = suffix, source = source,
			doneBy = doneBy?.calledBy(player) ?: otherOwnerOf(from), after = into?.let(::toWhere),
		),
	)

	/**
	 * Asks for a card from [from] and puts it anywhere in the deck, choosing where ([putAnywhereInDeck]): Secret
	 * Passage. Returns the card, or null if there was none to choose.
	 */
	suspend fun putACardAnywhereInDeck(from: Zone = hand): Card? {
		val pick = CardPick(AnyCard, from, Purpose.TOP_DECK, source = sourceOf(from), after = "anywhere in ${deck.phrase}")
		val card = chooseOne(pick) ?: return null
		putAnywhereInDeck(card)
		return card
	}

	/**
	 * Where [from] is, for a prompt: "from your hand", "from Bob's hand", or for cards set aside by
	 * [revealFromDeck], "you revealed" or "Bob revealed", and by [lookAtFromDeck], "you're looking
	 * at". Nothing for zones a prompt needn't name. Cards picked out of a zone (the Action cards face
	 * up in the trash: Necromancer) are from the zone they're all in, as a question sent says; of those, only the
	 * ones [what] allows count. Cards from several of this player's zones are "from your discard pile or your hand".
	 */
	private fun sourceOf(from: Iterable<Card>, what: CardSpec = AnyCard): String? {
		if (from is SupplyTopCards) return "from ${from.describe()}"
		if (from !is Zone) {
			// Where the cards [what] allows are: those the question offers (Death Cart's Action cards, not the rest of the hand).
			val zones = from.filter { what.matches(game, it) }.mapNotNull { game.zoneOf(it) }.distinct()
			// From several of this player's own zones (Hermit: discard pile or hand; Raze: hand or itself, in play).
			if (zones.size > 1 && zones.all { it.owner == player.id }) {
				return zones.map { if (it === inPlay) "your cards in play" else it.phrase }.joinToString(" or ", prefix = "from ")
			}
			return zones.singleOrNull()?.let(::sourceOf)
		}
		// `?.let(game::player)`: the zone's owner, if it has one. `game::player` is a function reference.
		val owner = from.owner?.let(game::player)
		return when {
			from === game.trash -> "from ${from.phrase}"
			owner == null -> null
			from === owner.hand || from === owner.discard -> "from ${from.phrase}"
			from === owner.inPlay && owner == player -> "you have in play"
			from.name == REVEALED -> "${owner.calledBy(player)} revealed"
			from is LookingAtZone && owner == player -> "you're looking at"
			else -> null
		}
	}

	/**
	 * The name of the player whose cards [from] are, if they aren't this player's: who'll do what
	 * this player chooses for them ([Purpose.DISCARD_FOR_OPPONENT], Pillage).
	 */
	private fun otherOwnerOf(from: Iterable<Card>): String? =
		(from as? Zone)?.owner?.takeIf { it != player.id }?.let { game.player(it).token }

	/** Asks the player to choose a card from the Supply that passes [filter], without gaining it. */
	internal suspend fun chooseFromSupply(
		prompt: String,
		purpose: Purpose,
		optional: Boolean = false,
		filter: (CardDef) -> Boolean,
	): CardDef? {
		val available = game.supply.topCards
		return chooseCard(prompt, available, purpose, optional) { filter(it.def) }?.def
	}

	/**
	 * Asks the player to choose a card that [what] allows, and gains it to [dest]: from the Supply, or from [from],
	 * where the card says to gain from somewhere else (Joust's Rewards; Tournament's Prizes and the Duchy pile).
	 * The prompt is worded from [what] and [dest]: "Gain a Treasure costing up to $6 to your hand".
	 */
	suspend fun gainCard(
		what: CardSpec,
		dest: Destination = discardPile,
		optional: Boolean = false,
		from: Iterable<Card>? = null,
	): Tracked? {
		val prompt = choicePrompt(Purpose.GAIN, what, 1, 1, optional, after = toWhere(dest))
		if (from == null) {
			val choice = chooseFromSupply(prompt, Purpose.GAIN, optional) { what.matches(game, it) } ?: return null
			return gain(choice, dest)
		}
		val choice = chooseCard(prompt, from, Purpose.GAIN, optional) { what.matches(game, it) } ?: return null
		return gain(choice, dest)
	}

	/** "Gain a card costing up to $[limit]", the most common gain. */
	suspend fun gainCardCostingUpTo(limit: Int, dest: Destination = discardPile, optional: Boolean = false): Tracked? =
		gainCard(AnyCard costing upTo(limit), dest, optional = optional)

	/**
	 * The gain that follows trashing [trashed] (Remodel, Upgrade, Mine), or giving it up another way
	 * (Anvil's discard), as [thenGain] describes it: the same value the player was shown when
	 * choosing the card, so the two can't differ.
	 */
	suspend fun gainCardFor(trashed: Card, thenGain: GainLimit, dest: Destination = discardPile): Tracked? =
		gainCard(thenGain.specFor(game, trashed.def), dest)

	/** Whether the Supply has a card [gainCardFor] could gain now, for giving up [given] (Develop: is there one to order?). */
	fun canGainFor(given: Card, thenGain: GainLimit): Boolean =
		game.supply.topCards.any { thenGain.allows(game, given.def, it.def) }

	/** "to your hand" or "onto your deck" for a gain's prompt; nothing for the usual discard pile. */
	private fun toWhere(dest: Destination): String? {
		// Whose zone it is, if it's a player's: `?.let` goes on only if there's an owner.
		val owner = (dest as? Zone)?.owner?.let(game::player)
		return when {
			dest === hand -> "to ${hand.phrase}"
			dest === deck -> "onto ${deck.phrase}"
			dest === deck.onBottom -> "to the bottom of ${deck.phrase}"
			// Another player's hand: "Pass a card from your hand to Bob" (Masquerade).
			owner != null && dest === owner.hand -> "to ${owner.calledBy(player)}"
			dest is PlayerMat -> "onto ${dest.phrase}"
			else -> null
		}
	}

	/**
	 * How this player reads a zone's name: "your hand", "the trash" ([Zone.describe]). An
	 * extension declared inside a class: `zone.phrase` works only in here, where [game] and
	 * [player] are at hand.
	 */
	private val Zone.phrase: String get() = owner?.let { describe(game.player(it).possessiveFor(player)) } ?: describe("")

	// ---- Choosing a card and doing something with it ----
	//
	// "Trash a Treasure other than Copper", "you may discard an Estate": one card that [what]
	// allows is chosen from [from], with the prompt worded from the choice (see [chooseCards]),
	// and then trashed, discarded, put onto the deck or revealed. With [optional] the player may
	// choose none. Each returns the card, or null if none was chosen or it couldn't be moved, so
	// `if (discard(…) != null)` is "if you do".

	/** Trashes a card that [what] allows from [from]. [thenGain] tells the player what it will turn into (Remodel). */
	suspend fun trash(
		what: CardSpec,
		from: Iterable<Card>,
		optional: Boolean = false,
		thenGain: GainLimit? = null,
		suffix: CardText? = null,
		source: String? = sourceOf(from, what),
	): Card? =
		chooseOne(CardPick(what, from, Purpose.TRASH, optional = optional, thenGain = thenGain, suffix = suffix, source = source))
			?.takeIf { trash(it) }

	/** Discards a card that [what] allows from [from] (Baron's Estate). [thenGain] as for [trash] (Anvil). */
	suspend fun discard(
		what: CardSpec,
		from: Iterable<Card>,
		optional: Boolean = false,
		thenGain: GainLimit? = null,
		suffix: CardText? = null,
		source: String? = sourceOf(from, what),
	): Card? =
		chooseOne(CardPick(what, from, Purpose.DISCARD, optional = optional, thenGain = thenGain, suffix = suffix, source = source))
			?.takeIf { discard(it) }

	/** Puts a card that [what] allows from [from] onto the deck (Harbinger, from the discard pile). */
	suspend fun putOnDeck(
		what: CardSpec,
		from: Iterable<Card>,
		optional: Boolean = false,
		suffix: CardText? = null,
		source: String? = sourceOf(from, what),
	): Card? =
		chooseOne(CardPick(what, from, Purpose.TOP_DECK, optional = optional, suffix = suffix, source = source))
			?.takeIf { putOnDeck(it) }

	/** Reveals a card that [what] allows from [from], which stays where it is (Explorer's Province). */
	suspend fun reveal(
		what: CardSpec,
		from: Iterable<Card>,
		optional: Boolean = false,
		suffix: CardText? = null,
		source: String? = sourceOf(from, what),
	): Card? =
		chooseOne(CardPick(what, from, Purpose.REVEAL, optional = optional, suffix = suffix, source = source))
			?.also { reveal(it) }

	/**
	 * "Trash a card from your hand": the start of Remodel and its kind. [what] narrows the card
	 * ("Trash a Treasure", Mine), and [thenGain] tells the player what it will turn into. With
	 * [optional] the player may trash nothing. Returns the trashed card, or null if none was chosen.
	 *
	 * Which to use for trashing from the hand: this one when the card says what kind of card, or
	 * goes on to use the trashed card (`trashFromHand(AnyCard, upgrade)`,
	 * `val trashed = trashFromHand(AnyCard) ?: return`). The one taking counts when the card only
	 * says how many: `trashFromHand(1)` for "trash a card" with nothing more about it,
	 * `trashFromHand(0, 1)` for "you may". The general [trash] of a spec is for other zones,
	 * not the hand alone (`from = revealed`, `from = hand + itself`).
	 */
	suspend fun trashFromHand(
		what: CardSpec,
		thenGain: GainLimit? = null,
		optional: Boolean = false,
		suffix: CardText? = null,
	): Card? = trash(what, from = hand, optional, thenGain, suffix)

	/**
	 * "Put [count] cards from your hand onto your deck" (Artisan, Ghost Ship): chosen
	 * together, then put there in the order the player chooses. Returns them.
	 */
	suspend fun putOnDeckFromHand(count: Int): List<Card> {
		val chosen = chooseCards(AnyCard, hand, Purpose.TOP_DECK, min = count, max = count)
		putOnDeckInOrder(chosen)
		return chosen
	}

	/**
	 * Trashes between [min] and [max] cards from the hand, as the player chooses (fewer, if the
	 * hand is too small). Trashed all at once, so when-trash abilities resolve after every card is
	 * gone. Returns the trashed cards. The prompt is worded from the numbers.
	 *
	 * For cards that say only how many: `trashFromHand(0, 4)` (Chapel), `trashFromHand(1)` for
	 * "trash a card", `trashFromHand(0, 1)` for "you may trash a card". When the card names a kind
	 * of card or uses the trashed card afterwards, use the other `trashFromHand`, of a spec.
	 */
	suspend fun trashFromHand(min: Int, max: Int = min): List<Card> =
		trashAll(chooseCards(CardPick(AnyCard, hand, Purpose.TRASH, min, max, source = sourceOf(hand))))

	/**
	 * Asks this player to choose one of [options], and returns it. The options can be anything:
	 * usually the constants of a card's own `Choice` enum, but also cards or Supply piles. Each is
	 * shown as its [label]: by default a card's choice as the encyclopedia words it, with the number [n]
	 * filled in ([labelOf]: Pirate Ship's "+$3" is "+{$n}" with n 3), anything else by its `toString()`. [subject] is the card the
	 * choice is about, if any, so a bot can judge it (Crystal Ball's top card). The prompt is
	 * "Choose one" unless the card has something to say, in its own [words] (what Crystal Ball's top card is).
	 * The choice goes into the log ([GameEvent.OptionsChosen]) unless [inLog] is false: for one
	 * the other players mustn't see made.
	 */
	suspend fun <T> choose(
		options: List<T>,
		words: CardText? = null,
		subject: Card? = null,
		inLog: Boolean = true,
		asker: CardShaped? = null,
		n: Int? = null,
		label: (T) -> String = { labelOf(it, n) },
	): T = choose(
		options,
		OptionChoice(
			words?.let { Phrasebook.say(it) } ?: "Choose one", options.map { Option(label(it), it) }, subject, asker,
		),
		inLog,
	)

	/** Asks [choice], whose options are [options] in order, and returns the one chosen. See the other [choose]. */
	internal suspend fun <T> choose(options: List<T>, choice: OptionChoice, inLog: Boolean): T {
		require(options.isNotEmpty()) { "Nothing to choose from for \"${choice.prompt}\"" }
		val index = ask { it.chooseOption(game, player, choice) }
		require(index in options.indices) { "$player chose option $index of ${options.size} for \"${choice.prompt}\"" }
		if (inLog) game.record(GameEvent.OptionsChosen(player.id, listOf(choice.labels[index]), listOf(options[index])))
		return options[index]
	}

	/**
	 * Asks this player to name a card, which goes into the log. [about] is the player the name
	 * affects, and [why] says how, for a bot's sake. [suggestions] are the cards worth naming,
	 * by default every card in the game, but any card may be named.
	 */
	suspend fun nameACard(
		why: NameFor,
		asker: CardShaped,
		about: Player = player,
		suggestions: List<CardDef> = game.cardsInGame,
	): CardDef {
		val prompt = when (why) {
			NameFor.SKIP -> "Name a card for ${asker.token} to skip"
			NameFor.TRASH -> "Name a card for ${asker.token} to trash"
			NameFor.SPARE -> "Name a card for ${asker.token} to leave alone"
			NameFor.GUESS -> "Name a card, hoping it's your top card"
			NameFor.BLOCK_GAIN -> "Name a card ${about.calledBy(player)} can't gain with ${asker.token}"
			NameFor.BLOCK_BUY -> "Name a card ${about.calledBy(player)} can't buy this turn"
		}
		val named = ask { it.nameCard(game, player, NameChoice(prompt, why, about, suggestions, asker)) }
		game.record(GameEvent.CardNamed(player.id, named))
		return named
	}

	/** The player to this one's left, who is next in turn order (or this player, playing alone). */
	val playerToLeft: PlayerScope get() = others.firstOrNull() ?: this

	/**
	 * "You may [purpose] [card]": a yes/no question that says what yes does, and to which card, so
	 * a bot can judge it without reading the prompt (Mining Village: `mayDo(TRASH, card)`). Only
	 * asks; the card code does the rest. The prompt is worded from the two ("Trash Mining
	 * Village?"), with what the card adds after it, in its own words, [suffix] (Pixie's "to receive
	 * {boon} twice"). A question that isn't about doing something to one card is a [yesNo].
	 */
	suspend fun mayDo(purpose: Purpose, card: Card, suffix: CardText? = null): Boolean {
		val prompt = yesNoPrompt(purpose, card.def, suffix?.let { Phrasebook.say(it) })
		return ask { it.confirm(game, player, YesNoChoice(prompt, purpose, card)) }
	}

	/**
	 * You may put [card] onto your deck (Herbalist's Treasure, Tiara's gained card, Treasury and
	 * Alchemist themselves). Not asked if it has moved since it was tracked, since then it can't
	 * go. True if it went.
	 */
	suspend fun mayPutOnDeck(card: Tracked): Boolean =
		game.isTrackable(card) && mayDo(Purpose.TOP_DECK, card.card) && putOnDeck(card)

	/** A yes or no that isn't about doing something to a card, in the card's own [words] (Sacred Grove's "Receive {boon}?"). */
	suspend fun yesNo(words: CardText, subject: Card? = null): Boolean =
		choose(listOf(true, false), words, subject, inLog = false, asker = words.owner) { if (it) "Yes" else "No" }

	/** "You may put your deck into your discard pile" (Chancellor, Messenger, Scavenger): if they do, it goes. Not asked with no deck. */
	suspend fun mayPutDeckIntoDiscardPile() {
		if (deck.isEmpty()) return
		val choice = OptionChoice(
			"Put your deck into your discard pile?", listOf(Option("Yes", true), Option("No", false)),
			asker = game.asker, step = Step.PutDeckIntoDiscardPile,
		)
		if (choose(listOf(true, false), choice, inLog = false)) putDeckIntoDiscardPile()
	}

	/**
	 * "Choose two: …; the choices must be different" (Pawn, Courtier). The player picks [count]
	 * different options in one go, since they're chosen before any of them happens. Returns them
	 * in the order [options] lists them, which is the order they happen in. If there are only
	 * [count] options or fewer, there's nothing to choose, so all of them are returned unasked.
	 * The prompt is "Choose two" (for 2) unless the card says something else, in its own [words] (Courtier).
	 */
	suspend fun <T> chooseSeveral(
		options: List<T>,
		count: Int,
		words: CardText? = null,
		label: (T) -> String = { labelOf(it) },
	): List<T> {
		if (count <= 0) return emptyList()
		if (count >= options.size) return options // no choice to make
		val prompt = words?.let { Phrasebook.say(it) } ?: "Choose ${inWords(count)}"
		val choice = OptionChoice(prompt, options.map { Option(label(it), it) })
		val chosen = ask { it.chooseOptions(game, player, choice, count) }
		require(chosen.size == count && chosen.toSet().size == count && chosen.all { it in options.indices }) {
			"$player chose options $chosen for \"${choice.prompt}\"; needed $count different ones of ${options.size}"
		}
		game.record(GameEvent.OptionsChosen(player.id, chosen.sorted().map { choice.labels[it] }, chosen.sorted().map { options[it] }))
		return chosen.sorted().map { options[it] }
	}

	/**
	 * Puts [cards] onto the deck in an order the player chooses. Not asked when there's nothing to
	 * choose: one card, or cards that are all the same (copies of one card can't be told apart, so
	 * every order is the same deck).
	 */
	suspend fun putOnDeckInOrder(cards: List<Card>) =
		putOnDeckInOrder(cards, "Put them onto your deck in any order", OrderPurpose.TOP_DECK)

	private suspend fun putOnDeckInOrder(cards: List<Card>, prompt: String, purpose: OrderPurpose) {
		val order = if (cards.map { it.def }.distinct().size <= 1) cards else ask { it.orderCards(game, player, prompt, cards, purpose) }
		require(order.size == cards.size && order.toSet() == cards.toSet()) { "$player's order isn't a rearrangement of $cards" }
		// One move of all of them, the last put down ending up on top: the log tells it as one.
		game.moveAll(order.asReversed(), deck)
	}

	/** Puts [cards] that were revealed or looked at back onto the deck, in the order the player chooses (Sentry's "the rest"). */
	suspend fun putBackInAnyOrder(cards: Iterable<Card>) =
		putOnDeckInOrder(cards.toList(), "Put them back onto your deck in any order", OrderPurpose.PUT_BACK)

	/** A small count as a word, for prompts ("Choose two"); larger ones as digits. */
	private fun inWords(count: Int): String =
		listOf("none", "one", "two", "three", "four", "five", "six").getOrNull(count) ?: count.toString()

	// ---- Common effects ----

	suspend fun discardDownTo(handSize: Int) {
		val excess = hand.size - handSize
		if (excess <= 0) return
		discardAll(chooseCards(CardPick(AnyCard, hand, Purpose.DISCARD, excess, excess, prompt = { "Discard down to $handSize cards in hand" })))
	}

	override fun toString() = player.name
}

/**
 * What [PlayerScope.digFor] turned up: [found], the cards that passed its filter, in the order
 * they were revealed. All the revealed cards wait set aside together, and a [Dig] is itself
 * the ones still there, in the order they were revealed: so after moving [found], `discardAll(dig)`
 * discards the rest, and anything the card couldn't move too.
 *
 * `: Iterable<Card>` is what lets a [Dig] go in a `for` loop, or anywhere a collection
 * of cards is expected; [iterator] is the one function that interface asks for.
 */
class Dig(val found: List<Card>, private val revealed: Zone) : Iterable<Card> {
	/** The revealed cards still set aside that didn't pass the filter, for a card that moves them first (Venture). */
	val others: List<Card> get() = revealed.filter { it !in found }

	/** A copy, so cards can be moved away while it's gone through. */
	override fun iterator(): Iterator<Card> = revealed.toList().iterator()
}

/**
 * A choice of cards before it's asked: which cards ([what] in [from], passing [filter]), how many
 * ([min] to [max]; with [optional], also none), what else they must be together ([rule]), what
 * for ([purpose]), and the words of its prompt. Every way of choosing cards (the verbs, `trash`, `discard`, `putOnDeck` and the rest, and
 * `chooseCards` itself) makes one and hands it to [PlayerScope.chooseCards], the one place a
 * choice of cards is asked. So each passes its parameters on once, as one value, rather than
 * down through every layer.
 *
 * The prompt is worded from the rest ([choicePrompt]): the purpose's verb (or [verb]), the
 * numbers, [what], [source] ("from your hand") and [suffix] ("twice"). Or it's [prompt], the
 * card's own words, read afresh each time the question is asked: the Buy phase's "(you have $5)"
 * changes when Coffers are spent.
 *
 * A `data class` gets `copy`, which makes a changed copy: `pick.copy(max = 1)`.
 */
internal data class CardPick(
	val what: CardSpec,
	val from: Iterable<Card>,
	val purpose: Purpose,
	val min: Int = 0,
	val max: Int = ANY_NUMBER,
	val optional: Boolean = false,
	val subject: Card? = null,
	val thenGain: GainLimit? = null,
	/** What the card adds after the prompt, in its own words ("for +1 Action"). */
	val suffix: CardText? = null,
	val source: String? = null,
	/** Where the cards go, in the engine's words, if the purpose doesn't say: "onto your Island mat", "to Bob". */
	val after: String? = null,
	/** The engine's own prompt, worded as it's asked; see [words] for a card's. */
	val prompt: (() -> String)? = null,
	val rule: CardRule? = null,
	val filter: (Card) -> Boolean = { true },
	/** Who'll do [purpose] to the cards chosen, if it's another player: see [choicePrompt]. */
	val doneBy: String? = null,
	/** Which of the engine's own questions this is, when it is one: see [Step]. */
	val step: Step? = null,
	/** The card's own words for the whole prompt, where nothing general says what the question is. */
	val words: CardText? = null,
) {
	/** The prompt as it reads now. `?.invoke()` calls a lambda that may be null. */
	fun promptText(): String = words?.let { Phrasebook.say(it) } ?: prompt?.invoke()
		?: choicePrompt(purpose, what, min, max, optional, source, after, suffix = suffix?.let { Phrasebook.say(it) }, doneBy = doneBy, rule = rule)
}
