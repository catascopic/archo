package dominion.game

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** The instructions a play follows, as a function that runs with the [Play] as `this`. */
typealias Instructions = suspend Play.() -> Unit

/**
 * One play of a card: the old `Activation`. It's what card effects run inside, so it offers
 * everything from [PlayerScope] plus the turn's counters and handles to the card itself.
 *
 * Its player is whoever played the card, usually but not always [turn]'s player: a Pirate
 * played as a Reaction is its owner's, on someone else's turn. Then +Actions, +Buys and +$ do
 * nothing (see [Turn.giveBonus]), and the counters below are the turn's, not theirs. The bonuses
 * themselves ([plusCards] and the rest) are [PlayerScope]'s, since abilities outside a play give
 * them too (Nomads).
 */
class Play internal constructor(
	val turn: Turn,
	/** The card being played. */
	val card: Card,
	internal val tracked: Tracked,
	player: Player = turn.player,
) : PlayerScope(turn.game, player) {

	/** The abilities this play set up that are tied to its card: its outcome, once it's done. */
	internal val setUpHere = mutableListOf<Ability>()

	// The turn's counters, read-only here: cards change them with the bonus functions ([plusCards] and the rest).
	val actions: Int get() = turn.actions
	val buys: Int get() = turn.buys
	val coins: Int get() = turn.coins

	/** "−$N": takes $ away from what you have this turn, but not below $0 (Souk). See [Turn.minusCoins]. */
	fun minusCoins(amount: Int) = turn.minusCoins(amount, this)

	/**
	 * This Treasure produces its coin value: the printed one, after this turn's changes to what
	 * it makes (Coppersmith). Not the same as [plusCoins], which those changes don't touch.
	 * It isn't logged as a bonus: playing Copper says it already.
	 */
	fun produceCoins() = turn.giveBonus(Bonus.COINS, game.coinValueOf(card), this, inLog = false)

	/** This Treasure produces a Potion (Alchemy's Potion), to spend on a card with a Potion in its cost. */
	fun producePotion() = turn.producePotion(this)

	/** This card as it was when it entered play, for effects that move it later. */
	val thisCard: Tracked get() = tracked

	/** False once this card has moved since it was played, so "trash this" would do nothing. */
	val canMoveSelf: Boolean get() = game.isTrackable(tracked)

	/** Trashes this card, unless it has already moved since it was played (Stop-Moving rule). */
	suspend fun trashSelf(): Boolean = trash(tracked)

	/** Moves this card to [to] (a Reserve to the Tavern mat), unless it has already moved since it was played. */
	fun moveSelf(to: Destination): Boolean = game.move(tracked, to)

	suspend fun play(card: Card, times: Int = 1): List<PlayOutcome> = turn.play(card, times, by = player)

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
	suspend fun playAsThroneRoom(card: Card, times: Int, firstIsReplay: Boolean = false) {
		val outcomes = play(card, times)
		val replays = if (firstIsReplay) outcomes else outcomes.drop(1)
		for (ability in replays.flatMap { it.laterAbilities }) ability.alsoRequire(thisCard)
		for (ability in outcomes.flatMap { it.laterAbilities }) ability.keepInPlay(thisCard)
	}

	/**
	 * Sets up [effect] to happen at the start of this player's next turn (Caravan's +1 Card).
	 * Inside, `this` is a play of this card in that turn, so bonuses work as usual. Until then
	 * the card stays in play. It won't happen if this play has lost track of the card by then
	 * (2025 rule): it was moved out of play, or played without entering it.
	 */
	fun atStartOfNextTurn(effect: suspend Play.() -> Unit): Ability = setUpAbility(Lifetime.Unlimited, AtStartOfTurn(effect))

	/**
	 * Sets up [effect] to happen at the start of each of this player's turns for the rest of the
	 * game (Hireling's +1 Card), this one too if it's being started now. The card stays in play
	 * for good, and so does a throne-room that played it. It stops after the turn this play loses
	 * track of the card, if it ever does (2025 rule).
	 */
	fun atStartOfEachTurn(effect: suspend Play.() -> Unit): Ability = setUpAbility(Lifetime.Unlimited, AtStartOfEachTurn(effect))

	/**
	 * [taker] takes an extra turn after this one: extra turns always come between turns. Each
	 * card says when it doesn't happen, as [condition], checked then rather than now: Outpost and
	 * the other 2023 extra-turn cards give at most a second turn in a row, Possession at most one
	 * extra turn in a row, and Seize the Day has no limit at all. [condition]
	 * is handed the taker, so it needn't use this play's `player`: it's kept until then, and a
	 * lambda keeps whatever it uses (see [Ability]).
	 *
	 * From a Duration (Outpost), it's that Duration's later ability: the card stays in play until
	 * then, and the turn doesn't happen if this play has lost track of it (2025 rule). From any
	 * other card (Possession), neither.
	 *
	 * Returns a handle to the turn, to set up abilities for it with [during] (Possession).
	 */
	fun takeExtraTurn(taker: Player, condition: Game.(taker: Player) -> Boolean = { true }): ExtraTurn =
		ExtraTurn(setUpAbility(Lifetime.Unlimited, AfterTurn(taker, condition)), taker)

	/**
	 * At the end of your Buy phase this turn, [effect] happens, as a play of this card again
	 * (Treasury). If there are several Buy phases (Villa, later), at the end of the first.
	 */
	fun atEndOfBuyPhase(effect: suspend Play.() -> Unit): Ability = setUpAbility(Lifetime.ThisTurn, AtEndOfBuyPhase(effect))

	/**
	 * At the start of Clean-up this turn, before anything is discarded, [effect] happens as a play
	 * of this card again (Alchemist), with the same handle to it, so a card that has left play
	 * can't be moved.
	 */
	fun atStartOfCleanUp(effect: suspend Play.() -> Unit): Ability = setUpAbility(Lifetime.ThisTurn, AtStartOfCleanUp(effect))

	/**
	 * Sets up ongoing abilities that last until your next turn starts, on anyone's turn
	 * (Lighthouse, Monkey, Corsair): inside [setUp], say what they do. From a Duration they're
	 * its later abilities, keeping it in play; see [Lifetime.UntilNextTurn].
	 */
	fun untilNextTurn(setUp: OngoingScope.() -> Unit) = abilitiesLasting(Lifetime.UntilNextTurn).setUp()

	/**
	 * Sets up ongoing abilities that work only during [extraTurn], an extra turn still to come
	 * from [takeExtraTurn] (Possession), and end with it. If the turn never happens, neither do
	 * they. Inside [setUp], `player` is still you, not whoever takes the turn.
	 */
	fun during(extraTurn: ExtraTurn, setUp: OngoingScope.() -> Unit) = abilitiesLasting(Lifetime.DuringTurn(extraTurn)).setUp()

	/**
	 * Sets up ongoing abilities that last for the rest of the game (Champion). From a Duration
	 * they keep it in play for good, unless this play loses track of it, and then they stop after
	 * this turn (2025 rule).
	 */
	fun forRestOfGame(setUp: OngoingScope.() -> Unit) = abilitiesLasting(Lifetime.Unlimited).setUp()

	/** Sets up ongoing abilities that last for the rest of this turn (Merchant, Bridge). */
	fun thisTurn(setUp: OngoingScope.() -> Unit) = abilitiesLasting(Lifetime.ThisTurn).setUp()

	/**
	 * Sets up ongoing abilities that last while [card] stays where it is now, across turns
	 * (Blockade: while the gained card is set aside). See [Lifetime.WhileRemains].
	 */
	fun whileRemains(card: Tracked, setUp: OngoingScope.() -> Unit) = abilitiesLasting(Lifetime.WhileRemains(card)).setUp()

	/** Where this play says abilities that last [lifetime]: each one said is set up ([setUpAbility]). */
	private fun abilitiesLasting(lifetime: Lifetime) =
		OngoingScope(game, player, lifetime) { does, about, _ -> setUpAbility(lifetime, does, about) }

	/**
	 * Sets up an ability of this card that lasts [lifetime] and [does] something. A Duration's
	 * ability that outlasts this turn is tied to it (2025 rule) and keeps it in play until it
	 * ends; it's also part of this play's outcome, for a throne-room to look at. [about] is what
	 * it does in words, where [does] is code (see [Ability.about]).
	 */
	internal fun setUpAbility(lifetime: Lifetime, does: Behavior, about: String? = null): Ability {
		val ability = Ability(player, tracked, lifetime, does, setUpIn = turn.number, about = about)
		if (card.isDuration && lifetime != Lifetime.ThisTurn) {
			ability.alsoRequire(tracked)
			ability.keepInPlay(tracked)
			setUpHere += ability
		}
		game.abilities.add(ability)
		return ability
	}

	/**
	 * Plays [cards] one at a time, in the order the player chooses as they go (Golem: "play them
	 * in either order"). Each is played fully before the next is chosen, and one that has moved
	 * meanwhile isn't played. Copies of one card need no choice.
	 */
	suspend fun playInAnyOrder(cards: List<Card>) {
		val left = cards.map(game::track).toMutableList()
		while (true) {
			left.retainAll { game.isTrackable(it) }
			if (left.isEmpty()) return
			val options = left.map { it.card }
			val next = if (options.distinctBy { it.def }.size == 1) options.first()
				else chooseCard("Play which card first?", options, Purpose.PLAY, optional = false)!!
			left.removeAll { it.card == next }
			play(next)
		}
	}

	/** See [Turn.playLeavingIt]. */
	suspend fun playLeavingIt(card: Card): PlayOutcome = turn.playLeavingIt(card, by = player)

	/** Every card you played this turn, this one included, once per play. */
	val playedThisTurn: List<Card> get() = turn.playedBy(player)

	fun timesPlayed(card: CardDef): Int = playedThisTurn.count { it.def == card }

	/** Players who revealed a Reaction that makes them unaffected by this play. */
	private val unaffected = mutableSetOf<Player>()

	/**
	 * True if [player] is unaffected by this play of an Attack: they revealed a Reaction (Moat)
	 * when it was played, or were protected then (Lighthouse). Each play has its own: a Throne
	 * Room's second play asks again.
	 */
	override fun isUnaffected(player: Player): Boolean = player in unaffected

	internal fun protect(player: Player) {
		unaffected += player
	}
}

/**
 * Applies [effect] to each other player in turn order, except those [PlayerScope.isUnaffected] by
 * it: for a [Play], whoever revealed a Reaction or was protected when it was played; outside a
 * play ("when you buy this, do its attack": Noble Brigand), nobody, as no Attack was played.
 * Inside [effect], `this` is the victim and [AttackScope.attacker] is the scope this was called
 * on. Returns what [effect] gave for each player it affected.
 *
 * A question the effect asks with [PlayerScope.chooseAhead] (Militia's discard) is asked of every
 * victim before any of their answers is carried out, as people at a table answer at once, not
 * waiting for their turn to come round. The answers are then carried out in turn order. So each
 * victim's effect runs up to that question in turn, and waits there; then each finishes in turn,
 * the next starting once the one before is done. An effect with no such question runs to its end
 * in its turn, as if asked one at a time. The next victim starts as soon as the one before has
 * been sent their question, so while one player thinks, the next is asked. Only a person can
 * keep anyone waiting, though: if everyone before the next victim whose go hasn't come yet
 * answers at once ([Decider.answersAtOnce], a bot), they have their goes first, and the next
 * victim is asked at their own go, not ahead.
 *
 * Each victim's effect runs in a coroutine of its own (`async`, which gives back a `Deferred`, a
 * result to `await`, like Java's `Future`), so it can wait partway through. Only one runs at a
 * time: each waits for the one before it to send its question or finish. `coroutineScope` waits
 * for all of them, and if one fails, the attack fails with it.
 *
 * It's an extension, with the caller's type as [A], so that `attacker` has that type: called in a
 * play it's the [Play], for what the attacker sets up (Cauldron's `attacker.thisTurn`). A member
 * of [PlayerScope] couldn't say "whatever type I'm called on".
 */
suspend fun <A : PlayerScope, T> A.attack(effect: suspend AttackScope<A>.() -> T): List<T> {
	val victims = others.filterNot { isUnaffected(it.player) }
	return coroutineScope {
		val results = mutableListOf<T>()
		// The victims started whose go hasn't come yet, in turn order. `ArrayDeque` takes from the front quickly.
		val waiting = ArrayDeque<Victim<T>>()
		// A local function: it can use `waiting` and `results`, like a lambda, and can suspend.
		suspend fun nextGo() {
			val next = waiting.removeFirst()
			next.go.yourGo.complete(Unit)
			results += next.result.await()
		}
		for (victim in victims) {
			// No one before them can keep them waiting: those still to go go first.
			if (waiting.all { game.deciderFor(it.player).answersAtOnce }) while (waiting.isNotEmpty()) nextGo()
			val go = TurnOrderSlot(first = waiting.isEmpty())
			val result = async {
				try {
					AttackScope(game, victim.player, this@attack, go).effect()
				} finally {
					go.asked.complete(Unit) // finished without asking ahead (or failed)
				}
			}
			go.asked.await()
			waiting += Victim(victim.player, go, result)
		}
		while (waiting.isNotEmpty()) nextGo()
		results
	}
}

/** A victim of an [attack] whose effect has started: their [go], and the [result] it will give. */
private class Victim<T>(val player: Player, val go: TurnOrderSlot, val result: Deferred<T>)

/**
 * One victim's part in an [attack]: where their effect waits, between asking its question ahead
 * and carrying out the answer. `CompletableDeferred` is a result that's set by hand, once:
 * waiting on it (`await`) suspends until `complete` is called.
 */
internal class TurnOrderSlot(
	/**
	 * Whether no one before this victim is still to have their go (they're first, or those before
	 * them answered at once and have gone): so their question isn't asked ahead of anyone.
	 */
	val first: Boolean,
) {
	/** Set once the victim's effect is asking its question ahead, or has finished without one. */
	val asked = CompletableDeferred<Unit>()

	/** Set when it's the victim's go: everyone before them in turn order is done. */
	val yourGo = CompletableDeferred<Unit>()
}

/**
 * Where an Attack's effect on one victim runs ([attack]): the victim's own scope, so `hand` and
 * `discardFromHand` are theirs, plus [attacker], the attacking player's scope, for whatever they
 * do (Thief: "trash a Treasure that *you* choose"): the [Play] of the Attack, if it was played.
 *
 * It lasts only while the attack happens. Abilities set up inside it (Corsair's) shouldn't use
 * [attacker] in code that runs later, for the same reason as `this@effect` (see [Ability]).
 */
class AttackScope<out A : PlayerScope> internal constructor(
	game: Game,
	victim: Player,
	val attacker: A,
	private val go: TurnOrderSlot,
) : PlayerScope(game, victim) {
	/**
	 * The first question asked this way is asked before the victim's go, and once it's sent, the
	 * next victim goes on, to be asked theirs while this one thinks. The effect waits with the
	 * answer until it's their go. Then the question is made again from the game as it is:
	 * - the same question, from the same cards, none of which has moved since: the answer stands
	 *   (another victim's discarded Tunnel gaining them a Gold changes nothing);
	 * - the cards to choose from changed, but the answer can still be carried out (a card added
	 *   to the hand, and another taken, the chosen ones still there): the player is asked whether
	 *   to keep it, since they might choose differently now;
	 * - the answer can't be carried out (a chosen card has moved, or the number to choose has
	 *   changed): it's asked again.
	 * Later questions, after the victim's go has come, are asked as usual.
	 */
	override suspend fun chooseAhead(rethink: Rethink<List<Card>>?, pick: () -> CardPick?): List<Card> {
		if (go.asked.isCompleted) return super.chooseAhead(rethink, pick)
		val before = pick()
		val from = before?.from?.map(game::track).orEmpty()
		val alreadyHappened = rethink?.hasHappened?.invoke() == true
		val asked = askAhead { before?.let { chooseCards(it.copy(ahead = !go.first)) }.orEmpty() }
			?: return super.chooseAhead(rethink, pick) // put off: asked now, as if never asked ahead
		val answer = asked.await()
		val now = pick() ?: return emptyList()
		if (before == null) return chooseCards(now)
		val untouched = from.all(game::isTrackable) && now.from.count() == from.size
		val same = untouched && now.min == before.min && now.max == before.max
		val rethinking = rethink != null && !alreadyHappened && rethink.hasHappened() && rethink.worthIt(answer)
		if (same && !rethinking) return answer
		val why = if (same) rethink!!.reason else "the cards you chose from have changed"
		val chosen = from.filter { it.card in answer }
		val stillFits = chosen.all(game::isTrackable) && answer.size in now.min..now.max && answer.all { it in now.from }
		val names = answer.joinToString { it.def.name }.ifEmpty { "none" }
		if (stillFits && yesNo("Since you chose, $why. Keep your choice ($names)?")) return answer
		return chooseCards(now.copy(prompt = { "Since you chose, $why. ${now.promptText()}" }))
	}

	override suspend fun <T> chooseAhead(options: List<T>, prompt: String, label: (T) -> String, rethink: Rethink<T>?): T {
		if (go.asked.isCompleted) return super.chooseAhead(options, prompt, label, rethink)
		val alreadyHappened = rethink?.hasHappened?.invoke() == true
		// Not logged when asked: what they chose is told at their go, in turn order.
		val asked = askAhead { choose(options, prompt, subject = null, inLog = false, label, ahead = !go.first) }
			?: return super.chooseAhead(options, prompt, label, rethink)
		val answer = asked.await()
		val rethinking = rethink != null && !alreadyHappened && rethink.hasHappened() && rethink.worthIt(answer)
		val chosen = if (rethinking && !yesNo("Since you chose, ${rethink!!.reason}. Keep your choice (${label(answer)})?")) {
			choose(options, "Since you chose, ${rethink.reason}. $prompt", subject = null, inLog = false, label, ahead = false)
		} else {
			answer
		}
		game.record(GameEvent.OptionsChosen(player.id, listOf(label(chosen))))
		return chosen
	}

	/**
	 * Asks [ask] ahead of the victim's go, and once their go has come, gives back the question,
	 * answered, to `await` its answer from. Once the question is sent, the next victim goes on, to
	 * be asked theirs while this one thinks. If it hasn't been answered by their go, the decider is
	 * told it's live now ([Decider.questionLive]); if the player put it off till then, it's called
	 * off, and this gives null: the caller asks as it would have without asking ahead.
	 *
	 * `CoroutineStart.UNDISPATCHED` runs the new coroutine at once, up to where it first waits
	 * (for the reply), rather than queueing it: so the question is sent before the next victim
	 * is let go, and the questions go out in turn order. Cancelling it (`cancel`) stops it where
	 * it waits; `coroutineScope` doesn't end until it has.
	 */
	private suspend fun <T> askAhead(ask: suspend () -> T): Deferred<T>? = coroutineScope {
		val asking = async(start = CoroutineStart.UNDISPATCHED) { ask() }
		go.asked.complete(Unit)
		go.yourGo.await()
		if (asking.isActive && game.deciderFor(player).questionLive(game, player)) {
			asking.cancel()
			null
		} else {
			asking
		}
	}
}

/**
 * What can be said inside [Play.untilNextTurn], [Play.thisTurn] and [Play.whileRemains]: the
 * ongoing abilities a play sets up, each lasting for the block's [lifetime]. How long is said
 * once, by the block; what each ability does, by the function called inside it. So the two
 * choices combine freely, and card code reads like the card: `untilNextTurn { protectFromAttacks() }`,
 * `thisTurn { reduceCosts(1) }`.
 *
 * The same words say what a card does while it's in play ([CardDef.whileInPlay]: Royal Seal) and
 * what a game rule gives each player ([GameRule.GlobalAbilities]: Footpad's draw). Only where each
 * ability said goes differs, which is [add]'s business.
 *
 * [player] is whoever played the card ("you"), has it in play, or gets the rule's abilities, and
 * [game] the game, so the block can say whom an ability is about without reaching outside it.
 */
@CardCode
class OngoingScope internal constructor(
	override val game: Game,
	val player: Player,
	val lifetime: Lifetime,
	/** What the abilities said here are about, if a block says so ([concerning]). */
	private val subject: Any? = null,
	/**
	 * Takes each ability said here, with the [subject] it's said for: a play sets it up, and the
	 * game collects a card's or a rule's. Last, so it can be written as a lambda after the call.
	 */
	private val add: (does: Behavior, about: String?, subject: Any?) -> Unit,
) : CardQueries {
	private fun setUp(does: Behavior, about: String? = null) = add(does, about, subject)

	/**
	 * Says the abilities in [block] for [subject]: Embargo's tokens on one pile, `concerning(pile)`.
	 * It matters only where the game works abilities out afresh each time it looks (a rule's, or
	 * a card's while in play): there an ability is told apart from the others by its subject and
	 * its place among that subject's, so the ones for another subject can come and go without
	 * changing it. Without this, its place among all of them would have to stay the same, and
	 * one more Embargo token on an earlier pile would make each later token look new.
	 *
	 * A play's abilities are kept, and so don't need it. Blocks inside blocks combine subjects.
	 */
	fun concerning(subject: Any, block: OngoingScope.() -> Unit) {
		// `to` makes a Pair, so nested subjects stay distinct from either one alone.
		val combined = if (this.subject == null) subject else this.subject to subject
		OngoingScope(game, player, lifetime, combined, add).block()
	}

	// The abilities below whose behavior is a lambda take [about]: what they do, in a few words,
	// for the console's status ("+1 VP per Action card gained"). It's a plain String, so keeping
	// it keeps nothing else. The others can say what they do themselves.

	// ---- Abilities that change how something works (see [Modifier]) ----

	/** Attacks other players play don't affect you (Lighthouse). */
	fun protectFromAttacks() = setUp(AttackProtection)

	/**
	 * When you play a card [which] allows, you first get +[amount] [bonus] (Champion:
	 * `firstGetWhenPlaying(ActionCard, Bonus.ACTIONS)`). See [PlayBonus].
	 */
	fun firstGetWhenPlaying(which: CardSpec, bonus: Bonus, amount: Int = 1) = setUp(PlayBonus(which, bonus, amount))

	/**
	 * Cards cost $[amount] less (Bridge: `reduceCosts(1)`), or only those [which] allows (Quarry:
	 * `reduceCosts(2, ActionCard)`). Only $ changes, never a Potion. [Game.costOf] applies every
	 * reduction, then stops at 0. No card raises other cards' costs (Rules § "Cost reduction" lists
	 * only reductions), so the amount is how much less, and can't be negative.
	 *
	 * [which] is a [CardSpec], not a lambda, so the reduction can say which cards it's for
	 * ("Action cards cost $2 less"). Types are asked of the game, as with any spec.
	 */
	fun reduceCosts(amount: Int, which: CardSpec = AnyCard) {
		require(amount >= 0) { "A cost reduction can't be negative: $amount" }
		setUp(CostChange(amount, which))
	}

	/** You can't buy [card] (Contraband). */
	fun forbidBuying(card: CardDef) = setUp(BuyBan(card))

	/** Changes how much $ Treasures make (Coppersmith), given the $ so far. */
	fun changeCoinValues(about: String, change: (card: Card, value: Int) -> Int) = setUp(CoinValueChange(change), about)

	/**
	 * Changes the bonuses you get (Snowy Village: +Actions become 0). [change] gets each bonus and
	 * its amount so far, and returns the new amount. Bonuses already given aren't touched.
	 */
	fun changeBonuses(about: String, change: (bonus: Bonus, amount: Int) -> Int) = setUp(BonusChange(change), about)

	/**
	 * You make [whom]'s decisions, and gain whatever they would gain, instead of them (Possession).
	 * See [PlayerControl].
	 */
	fun controlPlayer(whom: Player) = setUp(PlayerControl(controlled = whom, controller = player))

	/** Your Clean-up draws [count] cards instead of 5 (Outpost). */
	fun drawInCleanUp(count: Int) = setUp(CleanUpDraw(count))

	/** Your Clean-up draws [count] more cards than it would otherwise (Expedition). */
	fun drawExtraInCleanUp(count: Int) = setUp(CleanUpExtraDraw(count))

	/** You can't buy cards, only Events (Mission's extra turn). */
	fun forbidBuyingCards() = setUp(CardBuyingBan)

	// ---- Abilities that trigger (see [Triggered]) ----

	/**
	 * Whenever [gainer] gains a card that [condition] picks out, [doneBy] does [effect]: by default
	 * you (Monkey's +1 Card), or someone else (Blockade: the gainer gains a Curse). Whoever does
	 * it resolves it, which decides its timing among other abilities. Inside [effect], `this` is
	 * [doneBy], who can also end the ability ([TriggerScope.endThisAbility]: "once this turn"),
	 * and its parameter is the gained card. "You may" is a question inside [effect]. Inside
	 * [condition], `this` is [doneBy]'s scope too, so `game` and `isDuration` come from it rather
	 * than from this block, which the ability would otherwise keep (see [Ability]).
	 *
	 * [condition] says what sets it off, checked as the card is gained: once set off, it resolves
	 * even if that stops being true. Set [movesGainedCard] if [effect] moves the gained card
	 * (Sailor plays it): then once something else has moved it first, there's nothing left to
	 * do, and the player isn't asked. Set [onlyIfBought] for "if you bought it" (Hoard): only the
	 * gain that buying a card leads to sets it off. Give [from] for only cards gained from there
	 * (Trade Route's token: from its pile).
	 */
	fun whenGains(
		gainer: Player,
		about: String,
		condition: PlayerScope.(gained: Tracked) -> Boolean = { true },
		doneBy: Player = player,
		movesGainedCard: Boolean = false,
		onlyIfBought: Boolean = false,
		from: Zone? = null,
		effect: suspend TriggerScope.(gained: Tracked) -> Unit,
	) = setUp(WhenGains(gainer, condition, doneBy, movesGainedCard, onlyIfBought, from, effect), about)

	/**
	 * Whenever [buyer] buys a card that [condition] picks out, they do [effect] (Talisman: gain a
	 * copy; Goons: +1 VP), after buying it and before gaining it. Both are given the purchase:
	 * `bought`, the card still on its `pile`, and `cost`, what it cost when bought, which is what
	 * "when you buy a card costing up to $4" asks. As in [whenGains], `this` in both is [buyer]'s
	 * scope, and "you may" is a question inside [effect].
	 */
	fun whenBuys(
		buyer: Player,
		about: String,
		condition: PlayerScope.(purchase: Occurrence.CardBought) -> Boolean = { true },
		effect: suspend TriggerScope.(purchase: Occurrence.CardBought) -> Unit,
	) = setUp(WhenBuys(buyer, condition, effect), about)

	/**
	 * Whenever [discarder] discards a card that [condition] picks out, given the card and the zone it
	 * was discarded from, they do [effect] to it (Herbalist: a Treasure discarded from play may
	 * go onto the deck). Like [whenGains]: [condition] and [effect] get the discarder's scope as
	 * `this`, so they needn't use anything from the block around them, and [movesDiscardedCard]
	 * means once something else has moved the card, there's nothing to do.
	 */
	fun whenDiscards(
		discarder: Player,
		about: String,
		condition: PlayerScope.(discarded: Tracked, from: Zone) -> Boolean = { _, _ -> true },
		movesDiscardedCard: Boolean = false,
		effect: suspend TriggerScope.(discarded: Tracked) -> Unit,
	) = setUp(WhenDiscards(discarder, condition, movesDiscardedCard, effect), about)

	/**
	 * Whenever a card that [condition] picks out is trashed, by anyone, [doneBy] does [effect] to it
	 * (Possession: the possessed player's cards are set aside). Given the card and the zone it was
	 * trashed from, whose `owner` says whose card it was. Like [whenDiscards]: `this` in both
	 * lambdas is [doneBy]'s scope, and [movesTrashedCard] means that once something else has moved
	 * the card (Fortress, back to the hand), there's nothing to do. It's an ordinary when-trash
	 * ability, so [doneBy] orders it with their own (Fortress's), as they would any two.
	 */
	fun whenTrashed(
		about: String,
		condition: PlayerScope.(trashed: Tracked, from: Zone) -> Boolean,
		doneBy: Player = player,
		movesTrashedCard: Boolean = false,
		effect: suspend TriggerScope.(trashed: Tracked) -> Unit,
	) = setUp(WhenTrashed(condition, doneBy, movesTrashedCard, effect), about)

	/**
	 * At the end of the turn, after Clean-up has drawn the new hand, [doneBy] does [effect]
	 * (Possession). Once. `this` in [effect] is [doneBy]'s scope.
	 */
	fun atEndOfTurn(doneBy: Player = player, about: String, effect: suspend TriggerScope.() -> Unit) =
		setUp(AtEndOfTurn(doneBy, effect), about)

	/**
	 * After [playedBy] plays a card that [condition] picks out, they do [effect] (Corsair: trash it;
	 * Merchant: +$1). Inside both, `this` is that play: the Silver's, not the card that set this
	 * up. For an Attack, set this up inside [Play.attack], so players it doesn't affect (Moat,
	 * Lighthouse) get none.
	 */
	fun afterPlays(playedBy: Player, about: String, condition: Play.() -> Boolean, effect: suspend Play.() -> Unit) =
		setUp(AfterPlays(playedBy, condition, effect), about)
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
class TriggerScope internal constructor(game: Game, player: Player, private val ability: Ability) :
	PlayerScope(game, player) {
	/**
	 * This ability won't trigger again. Others from the same card (a Throne Room's replay) carry on.
	 * Only for one a play set up: a card's ability while in play, or a rule's, isn't kept, so
	 * there's nothing to end, and asking fails rather than doing nothing.
	 */
	fun endThisAbility() {
		check(ability.isKept) { "${ability.name}'s ability is worked out afresh each time, so it can't be ended" }
		game.abilities.remove(ability)
	}
}
