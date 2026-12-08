package dominion.game

import dominion.card.Trigger

/**
 * Something that happened that players may (or must) respond to: an Attack being played, a card
 * having been played, bought, gained, trashed or discarded, a turn starting or ending.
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
	 * [buyer] just bought [bought], paying [cost] for it, and hasn't gained it yet: it's still on
	 * top of [pile]. When-buy abilities happen now (Talisman, Goons, Embargo tokens). Then the
	 * buyer gains a card from [pile], if there's one left with the same name: an ability that
	 * gained one first (Talisman's copy) may have taken the last.
	 *
	 * [cost] is what it cost when bought, which is what "when you buy a card costing up to $4"
	 * asks, even if its cost changes before the ability resolves.
	 */
	class CardBought(val buyer: PlayerState, val bought: CardInstance, val pile: SupplyPile, val cost: Int) : Occurrence {
		override val firstPlayer: PlayerState get() = buyer
		override val subjects: List<CardInstance> get() = listOf(bought)
	}

	/**
	 * [gainer] just gained [gained], which is where it was gained to. On anyone's turn: the
	 * gainer's own abilities (Watchtower, Royal Seal, Border Village), and other players' that
	 * watch them (Monkey, Pirate). [from] is where it was gained from: a Supply pile (Trade
	 * Route's tokens move from it), or the trash (Lurker). [bought]: this is the gain that buying
	 * it led to, for "when you gain a card, if you bought it" (Hoard). A copy gained on when-buy
	 * (Talisman) wasn't. [overpaid]: what the buyer paid beyond its cost, for its overpay ability.
	 */
	class CardGained(
		val gainer: PlayerState,
		val gained: Tracked,
		val from: Zone,
		val bought: Boolean = false,
		val overpaid: Overpayment = Overpayment.NONE,
	) : Occurrence {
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

	/** [player]'s Clean-up is starting, before anything is discarded: what was set up for then happens now (Alchemist). */
	class CleanUpStarting(val player: PlayerState) : Occurrence {
		override val firstPlayer: PlayerState get() = player
	}

	/**
	 * [player]'s turn is ending: Clean-up has drawn the new hand, and the turn's abilities haven't
	 * ended yet. What was set up for the end of the turn happens now (Possession's set-aside
	 * cards). Not [TurnEnded], which comes after, between turns.
	 */
	class TurnEnding(val player: PlayerState) : Occurrence {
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
 * One thing a player could do about an occurrence. [source] is the card it comes from, and what
 * the player picks to choose it: a Reaction in hand, a card in play, or the card the occurrence
 * is about. Or null, for an ability that isn't a card's (an Embargo token): then [ability] must
 * be given, and [label] says what it is, if its `toString()` doesn't (Footpad's rule).
 */
class Response(
	val source: CardInstance?,
	/**
	 * Must resolve before the window closes ("when you gain this, gain a card": Border Village).
	 * Optional responses ("you may reveal": Moat) can be declined.
	 */
	val mandatory: Boolean = false,
	/**
	 * Resolves at most once per occurrence, as triggered abilities do, and once it has triggered
	 * it stays on offer until it resolves (see [respondTo]). A Reaction revealed from hand can be
	 * revealed again (Secret Chamber), so it sets this to false: then it's offered only while its
	 * card offers it, and whatever stops it repeating forever is up to the card (Moat isn't
	 * offered once you're protected).
	 */
	val oncePerOccurrence: Boolean = true,
	/**
	 * Cards it needs to find where they were, or it couldn't do anything: Royal Seal needs the
	 * gained card, to put it onto the deck. Once any of them has been lost track of (Watchtower
	 * trashed it first), it isn't offered anymore. A triggered ability resolves to the extent
	 * possible, and for this one that's not at all.
	 */
	val needs: List<Tracked> = emptyList(),
	/**
	 * What counts as the same ability, for [oncePerOccurrence]: the source card, unless one card
	 * has several abilities that each trigger (Throne Room + Monkey: two [Ability]s, each drawing
	 * a card).
	 */
	internal val ability: Any = source ?: error("A response that isn't a card's needs an ability key"),
	/**
	 * What the player picks to choose this: its card's name, or for one that isn't a card's, its
	 * [ability] key's `toString()` unless given here ("Embargo token on Estate").
	 */
	val label: String = source?.def?.name ?: ability.toString(),
	/**
	 * Resolving this before or after a copy's (from another copy of its card) makes no
	 * difference, so the player isn't asked to order them (two Goons: +1 VP each).
	 */
	orderCantMatter: Boolean = false,
	val resolve: suspend () -> Unit,
) {

	/** Whether resolving this before or after a copy's makes no difference: declared, or see [Ability.orderCantMatter]. */
	internal val orderCantMatter: Boolean = orderCantMatter || (ability as? Ability)?.orderCantMatter ?: false

	/**
	 * Whether resolving this could still do anything: everything it [needs] is where it was, and
	 * if it's an [Ability]'s, the ability hasn't ended. A once-only ability ends as it resolves,
	 * and it can resolve in a window opened while this one was (an extra turn's ending, taken
	 * while the turn before it is still ending), so a response kept from earlier mustn't resolve
	 * it again.
	 */
	internal fun canResolve(game: Game): Boolean =
		// `game::isTrackable` is a function reference: isTrackable, called on that game.
		needs.all(game::isTrackable) && (ability as? Ability)?.let { it in game.abilities } != false
}

/**
 * A trigger window: lets players respond to [occurrence] until all of them are done.
 *
 * Players are asked in turn order, starting with [Occurrence.firstPlayer]. A player with several
 * responses chooses which resolves first, then is asked again; one with a mandatory response
 * left can't stop until it has resolved. Whenever anyone responds, everyone gets another chance,
 * starting again from the first player. The window closes when a whole round passes with nobody
 * responding.
 *
 * What triggers is worked out again every time, so abilities can join while the window is open:
 * a Moat that Diplomat just drew can be revealed, a Watchtower gained to the hand can react to
 * its own gain. And once an ability has triggered, it stays triggered until it resolves, even if
 * what let it trigger has changed in the meantime ("Resolve all triggered abilities"): a Royal
 * Seal that the Mint trashed still puts that Mint onto the deck. It resolves to the extent
 * possible, so one that couldn't do anything any more isn't offered ([Response.canResolve]).
 * A Reaction in hand is different: being there is what lets it respond, so it's offered only
 * while it is, and the same Diplomat can be revealed again while the hand is still big enough.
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
	// Once-only abilities that have triggered and not resolved yet, each player's in the order
	// they triggered. Each keeps the latest response offered for it, so when its card stops
	// offering one (a Royal Seal that left play), the last one stands.
	val triggered = order.associateWith { LinkedHashMap<Pair<Occurrence, Any>, Offer>() }
	var i = 0
	while (i < order.size) {
		// Everyone's abilities trigger as things happen, not only when it's their go to resolve.
		val now = order.associateWith { offersNow(it, occurrences, used) }
		for ((player, offers) in now) {
			for (offer in offers.filter { it.response.oncePerOccurrence }) triggered.getValue(player)[offer.key] = offer
		}
		val scope = PlayerScope(this, order[i])
		val current = now.getValue(scope.player)
		val earlier = triggered.getValue(scope.player).values.filter { offer -> current.none { it.key == offer.key } }
		val offers = (current + earlier).filter { it.response.canResolve(this) }
		val responses = offers.map { it.response }
		val chosen = when {
			offers.isEmpty() -> null
			// Nothing to choose: only responses that must happen, all from one card (Throne Room +
			// Caravan), or from copies of one card whose order can't matter (two Merchants on
			// the first Silver, two Treasuries). Two Outposts are different: which goes first
			// decides which card stays in play, so the player picks.
			responses.all { it.mandatory } && (
				responses.distinctBy { it.source ?: it.label }.size == 1 ||
					responses.all { it.orderCantMatter } && responses.distinctBy { it.source?.def ?: it.label }.size == 1
				) -> offers[0]
			else -> scope.chooseResponse(occurrences, offers)
		}
		if (chosen == null) {
			i += 1 // this player is done, unless someone after them does something
		} else {
			if (chosen.response.oncePerOccurrence) {
				used += chosen.key
				triggered.getValue(scope.player).remove(chosen.key)
			}
			chosen.response.resolve()
			i = 0
		}
	}
}

/**
 * A response on offer in a window, with the occurrence that set it off. A data class compares by
 * its properties, so two offers of the same response for the same occurrence are equal.
 */
private data class Offer(val occurrence: Occurrence, val response: Response) {
	/** Which ability this is, set off by which occurrence: what "once per occurrence" counts. */
	val key: Pair<Occurrence, Any> get() = occurrence to response.ability
}

/** What [player] could respond with right now, to any of [occurrences], leaving out once-only abilities [used] already. */
private fun Game.offersNow(player: PlayerState, occurrences: List<Occurrence>, used: Set<Pair<Occurrence, Any>>): List<Offer> {
	val scope = PlayerScope(this, player)
	return occurrences
		.flatMap { occurrence -> scope.responsesTo(occurrence).map { Offer(occurrence, it) } }
		.filterNot { it.response.oncePerOccurrence && it.key in used }
}

/**
 * Every response this player could make right now: one at most from each card in their hand,
 * their play area, and the occurrence's own cards; and one from each ability in effect that the
 * occurrence sets off for them. This is the one place that looks at which kind of occurrence it
 * is for cards; they just override the method for the kinds they care about.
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
				is Occurrence.CardBought -> onCardBought(occurrence, card)
				is Occurrence.CardGained -> onCardGained(occurrence, card)
				is Occurrence.CardTrashed -> onCardTrashed(occurrence, card)
				is Occurrence.CardDiscarded -> onCardDiscarded(occurrence, card)
				is Occurrence.TurnStarting -> onTurnStarting(occurrence, card)
				is Occurrence.BuyPhaseEnded, is Occurrence.CleanUpStarting, is Occurrence.TurnEnding -> null
				// No card responds between turns: only abilities set up for then (Outpost's).
				is Occurrence.TurnEnded -> null
			}
		}
	}
	// Abilities set up earlier, whoever's they are, that the occurrence sets off for this player
	// to resolve. Each must resolve, once per occurrence. (Two from one card, Throne Room +
	// Caravan, are two responses with the same source.)
	val fromAbilities = game.abilities.inEffect(game).mapNotNull { it.responseTo(occurrence, player, game) }
	// Abilities the kingdom's cards give things that aren't cards (Embargo tokens).
	val fromRules = game.gameTriggers.flatMap { with(it) { responsesTo(occurrence) } }
	return fromCards + fromAbilities + fromRules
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
		is Occurrence.CardBought -> "${who(occurrence.buyer)} bought ${occurrence.bought.def}. $next"
		// Someone else's gain can set off your abilities too (Monkey), and so can their trashing
		// one of your cards (Swindler).
		is Occurrence.CardGained -> "${who(occurrence.gainer)} gained ${occurrence.gained.card.def}. $next"
		is Occurrence.CardTrashed -> "${who(occurrence.trasher)} trashed ${names(occurrences)}. $next"
		is Occurrence.CardDiscarded -> "${who(occurrence.discarder)} discarded ${names(occurrences)}. $next"
		is Occurrence.TurnStarting -> "Start of your turn. $next"
		is Occurrence.BuyPhaseEnded -> "End of your Buy phase. Choose which ability resolves next"
		is Occurrence.CleanUpStarting -> "Start of your Clean-up. Choose which ability resolves next"
		is Occurrence.TurnEnding -> "End of your turn. Choose which ability resolves next"
		is Occurrence.TurnEnded -> "End of your turn. Choose which ability resolves next"
	}
	// The card the choice is about, for bots: only when there's just the one.
	val subject = occurrences.singleOrNull()?.let {
		when (it) {
			is Occurrence.AttackPlayed -> it.attack.card
			is Occurrence.CardPlayed -> it.play.card
			is Occurrence.CardBought -> it.bought
			is Occurrence.CardGained -> it.gained.card
			is Occurrence.CardTrashed -> it.trashed.card
			is Occurrence.CardDiscarded -> it.discarded.card
			is Occurrence.TurnStarting, is Occurrence.TurnEnding, is Occurrence.TurnEnded,
			is Occurrence.BuyPhaseEnded, is Occurrence.CleanUpStarting -> null
		}
	}
	val sources = offers.map { it.response.source }.distinct()
	if (sources.any { it == null }) {
		// Something that isn't a card is among them (an Embargo token), so they're named rather
		// than picked from the cards. One option for each distinct thing, with "None" if allowed.
		val options: List<Offer?> = offers.distinctBy { it.response.source ?: it.response.label } +
			if (mustChoose) emptyList() else listOf(null)
		return choose(options, prompt, subject) { it?.response?.label ?: "None" }
	}
	val card = chooseCard(prompt, sources.filterNotNull(), Purpose.REACT, optional = !mustChoose, subject = subject)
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
