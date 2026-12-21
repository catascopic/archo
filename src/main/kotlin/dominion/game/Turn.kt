package dominion.game

/** The four bonuses printed in bold on cards. */
enum class Bonus { CARDS, ACTIONS, BUYS, COINS }

/** An amount of Debt to pay off, as what a number means, for a bot ([AmountChoice.meaning], [PlayerScope.offerToPayOffDebt]). */
data class DebtPayment(val count: Int)

/** A bid of [amount] Debt, as what a number means, for a bot ([AmountChoice.meaning], [PlayerScope.eachPlayerBids]). */
data class BidOption(val amount: Int)

/** The high bid in [PlayerScope.eachPlayerBids]: [bidder] bid [amount] Debt. */
data class Bid(val bidder: Player, val amount: Int)

/**
 * The phases of a turn. The start of the turn isn't one: it's a moment at the beginning of the
 * Action phase, when start-of-turn abilities happen (Rules § III, "Basic timing rules"), so a turn
 * begins in [ACTION] and its start is the [Occurrence.TurnStarting] occurrences.
 *
 * [NIGHT] comes between Buy and Clean-up, but only in a game with Night cards ([Game.hasNightPhase]):
 * "When Night cards are in the game, players have a Night phase" (Rules § IV, "Night cards").
 */
enum class Phase {
	ACTION, BUY, NIGHT, CLEAN_UP;
}

/**
 * What one turn is and was: its player, its counters, its phase, and who played and gained what
 * in it. Plain data, like [Player]: it holds no reference to the game, so the game can keep
 * every one ([Game.lastTurnOf]) without anything pointing back at it. [Turn] is how the game
 * plays a turn with it.
 */
class TurnRecord internal constructor(
	val player: Player,
	/** Which turn of the game this is, counting from 1, extra turns included. Never reused. */
	val number: Int,
	/**
	 * For an extra turn, the ability that gave it ([AfterTurn]): what abilities set up for that
	 * turn are waiting for ([Lifetime.DuringTurn]). Null for a regular turn.
	 */
	internal val startedBy: Ability? = null,
) {
	// Readable by anyone, changed only through [Turn]: its bonuses, Coffers and phases.
	var actions = 1
		internal set
	var buys = 1
		internal set
	var coins = 0
		internal set

	/** Potions produced this turn and not spent: Alchemy's Potion makes one, and a card with a Potion in its cost needs one to buy. */
	var potions = 0
		internal set

	/**
	 * The phase the turn is in. A phase can come round again in one turn (a Villa gained in the Buy
	 * phase goes back to the Action phase, and another Buy phase follows), so each time it's set
	 * counts as a new phase, numbered: what a gain was in.
	 */
	var phase = Phase.ACTION
		// A setter of its own: `field` is the property's stored value, like a Java field behind a setter.
		internal set(value) {
			field = value
			phaseNumber += 1
			latestOf[value] = phaseNumber
		}

	/** The number of the phase the turn is in: 1 for its first Action phase, then 1 more each phase. */
	private var phaseNumber = 1

	/** The number of the latest time each phase came this turn. */
	private val latestOf = mutableMapOf(Phase.ACTION to 1)

	/**
	 * Who played what, in order: other players can play cards on this turn too (Pirate). Each card
	 * with its handle as it was played, which says whether it has left play since.
	 */
	private val playLog = mutableListOf<Pair<Player, Tracked>>()

	/** The Events bought this turn, each once, in the order first bought (for "once per turn": Alms). */
	val eventsBought: Set<Event>
		field = mutableSetOf<Event>()

	internal fun recordEventBought(event: Event) {
		eventsBought += event
	}

	/** Records a play, and returns its place among the turn's plays, from 0. */
	internal fun recordPlay(player: Player, card: Tracked): Int {
		playLog += player to card
		return playLog.lastIndex
	}

	/**
	 * The place among the turn's plays of [by]'s first play of a card that [matches], as it is
	 * now: an Estate counts as an Action while an Estate token makes it one. Null for none.
	 */
	internal fun firstPlaceOf(by: Player, matches: (Card) -> Boolean): Int? =
		playLog.indexOfFirst { (player, played) -> player == by && matches(played.card) }.takeIf { it >= 0 }

	/** One card gained on this turn: by whom, and in which phase ([phaseNumber]). */
	private class Gain(val player: Player, val card: Card, val phaseNumber: Int)

	/** Every card gained on this turn, by anyone, in order. */
	private val gainLog = mutableListOf<Gain>()

	internal fun recordGain(player: Player, card: Card) {
		gainLog += Gain(player, card, phaseNumber)
	}

	/**
	 * The cards [by] gained on this turn, in order, or only those gained in [inPhase] (Treasury:
	 * "in it", the Buy phase): the latest time it came, if it came more than once (Villa). Each is
	 * the card itself, wherever it is now.
	 */
	fun gainedBy(by: Player, inPhase: Phase? = null): List<Card> {
		val number = inPhase?.let { latestOf[it] ?: return emptyList() }
		return gainLog.filter { it.player == by && (number == null || it.phaseNumber == number) }.map { it.card }
	}

	/** Every card this turn's player played this turn, once per play (Throne Room counts twice). */
	val played: List<Card> get() = playedBy(player)

	/** Every card [by] played this turn, once per play: "this turn" for them too, on someone else's turn. */
	fun playedBy(by: Player): List<Card> = playLog.filter { it.first == by }.map { it.second.card }

	/** The handles of [by]'s plays this turn, in order: see [Turn.playedAndStillInPlay]. */
	internal fun playHandles(by: Player): List<Tracked> = playLog.filter { it.first == by }.map { it.second }

	fun timesPlayed(card: CardDef): Int = played.count { it.def == card }

	/** What cards keep for this turn only (War Chest's names), gone with the turn. See [Extension]. */
	val extensions = Extensions()

	/**
	 * What has used its "once per turn" ability this turn (Innovation, Horn). One use a turn in all,
	 * not one for each player: only one player can use each of these on a turn. Once-per-turn
	 * Events go by [eventsBought] instead, which is also what "once per game" looks back through.
	 */
	val usedThisTurn: MutableSet<CardShaped> = mutableSetOf()

	override fun toString() = "$player's turn $number"
}

/**
 * A turn being played: its [record] plus the game, which is what playing it needs. Like
 * [PlayerScope], it's a short-lived view, made whenever it's needed ([Game.currentTurn]) and not
 * kept by the game, so the game's own state never points back at the game. Two views of one
 * turn share its record, so either can be used.
 *
 * It isn't a scope card code runs in: the player's choices, draws and gains in its phases go
 * through a [PlayerScope] it holds.
 */
class Turn internal constructor(internal val game: Game, internal val record: TurnRecord) {
	val player: Player get() = record.player

	/** This turn's player, for the choosing, drawing, gaining and discarding the phases do. */
	private val you = PlayerScope(game, player)

	// The record's, read here for convenience.
	val number: Int get() = record.number
	val actions: Int get() = record.actions
	val buys: Int get() = record.buys
	val coins: Int get() = record.coins
	val potions: Int get() = record.potions
	val phase: Phase get() = record.phase
	val played: List<Card> get() = record.played

	fun gainedBy(by: Player, inPhase: Phase? = null): List<Card> = record.gainedBy(by, inPhase)

	fun playedBy(by: Player): List<Card> = record.playedBy(by)

	fun timesPlayed(card: CardDef): Int = record.timesPlayed(card)

	val extensions: Extensions get() = record.extensions

	/** See [TurnRecord.usedThisTurn]. */
	val usedThisTurn: MutableSet<CardShaped> get() = record.usedThisTurn

	/**
	 * What +[amount] [bonus] would give this turn's player right now, after the [BonusChange]s in
	 * effect for them ("+4 Actions" after Snowy Village: 0).
	 */
	fun adjustBonus(bonus: Bonus, amount: Int): Int =
		game.modifiers<BonusChange>(owner = player).fold(amount) { soFar, modifier -> modifier.change(bonus, soFar) }

	/**
	 * Every +Cards, +Actions, +Buys and +$ comes through here, with the scope of the player it's for
	 * (a play, an ability outside one, or spending Coffers, which is +$ too), so effects that change
	 * bonuses step in at this one place: Snowy Village through a [BonusChange], and the −$1 token. (Way of the Chameleon, which turns +Cards into +$, will need
	 * changes that can swap the kind of bonus, not just the amount.) Returns the cards a +Cards
	 * drew, and none for the others.
	 */
	internal suspend fun giveBonus(bonus: Bonus, given: Int, from: PlayerScope, inLog: Boolean = true): List<Card> {
		val amount = if (bonus == Bonus.COINS) afterMinusCoinToken(from.player, given) else given
		// Another player's card played on this turn (Pirate as a Reaction): their own pools are
		// empty on someone else's turn and nothing uses them, so only +Cards does anything. And
		// this turn's changes (Snowy Village) are for this turn's player.
		if (from.player != player) return if (bonus == Bonus.CARDS) from.draw(amount) else emptyList()
		val adjusted = adjustBonus(bonus, amount)
		// +Cards is in the log as the draw; a bonus changed to nothing (Actions ignored) isn't one.
		if (inLog && bonus != Bonus.CARDS && adjusted != 0) game.record(GameEvent.BonusGiven(player.id, bonus, adjusted))
		when (bonus) {
			Bonus.CARDS -> return you.draw(adjusted)
			Bonus.ACTIONS -> record.actions += adjusted
			Bonus.BUYS -> record.buys += adjusted
			Bonus.COINS -> record.coins += adjusted
		}
		return emptyList()
	}

	/**
	 * "Double your $" (Fortune): as much again as the turn's player has. Not a bonus, so no
	 * [BonusChange] or −$1 token applies; logged as +$. Like [minusCoins], another player's card
	 * does nothing.
	 */
	internal fun doubleCoins(from: Play) {
		if (from.player != player || record.coins == 0) return
		val added = record.coins
		record.coins += added
		game.record(GameEvent.BonusGiven(player.id, Bonus.COINS, added))
	}

	/**
	 * "−$[amount]" from a card's instructions (Souk): takes $ away from the turn's pool, not just
	 * from what that card gave, but never below $0. It isn't a bonus, so no [BonusChange] applies.
	 * The log shows it as a negative +$. Like a bonus, another player's card takes nothing.
	 */
	internal fun minusCoins(amount: Int, from: Play) {
		if (from.player != player) return
		val lost = minOf(amount, record.coins)
		if (lost <= 0) return
		record.coins -= lost
		game.record(GameEvent.BonusGiven(player.id, Bonus.COINS, -lost))
	}

	/**
	 * What +$[amount] comes to for [who]: $1 less if they have their −$1 token, which then goes
	 * back. Only for +$1 or more, and on anyone's turn ("Getting +$ lets you remove your −$
	 * token", even when the $ itself does nothing).
	 */
	private fun afterMinusCoinToken(who: Player, amount: Int): Int {
		val token = who.extensions.get<MinusCoinToken>()
		if (amount < 1 || token == null || !token.held) return amount
		token.held = false
		game.record(GameEvent.MinusTokenChanged(who.id, MinusToken.COIN, on = false))
		return amount - 1
	}

	/** Takes $[amount] from this turn's pool, to pay for something: paying off Debt. */
	internal fun spend(amount: Int) {
		require(amount <= record.coins) { "$player has only ${record.coins}, not $amount" }
		record.coins -= amount
	}

	/**
	 * A Potion played on this turn makes one Potion to spend, for this turn's player. Like +$, it
	 * does nothing for another player's card played on this turn.
	 */
	internal fun producePotion(from: Play) {
		if (from.player == player) record.potions += 1
	}

	/**
	 * The cards [by] played this turn that are still in play, each once: none of them has left
	 * play since it was played, even to come back (Scepter: "a card you played this turn that's
	 * still in play"). So not a Duration played on an earlier turn, nor a card played without
	 * entering play (Band of Misfits).
	 */
	fun playedAndStillInPlay(by: Player = player): List<Card> =
		record.playHandles(by).filter { game.isTrackable(it) && it.zone === by.inPlay }.map { it.card }.distinct()

	/**
	 * Plays [card]: puts it into [by]'s play area (from wherever it is) and resolves it [times]
	 * times. Every resolution shares one [Tracked] handle, so "trash this" can only work once.
	 * Returns what each play set up for later, for a throne-room to look at.
	 *
	 * [by] is usually this turn's player, but not always: Pirate is played by whoever reacts
	 * with it. Their card is discarded in this turn's Clean-up, unless something keeps it.
	 */
	suspend fun play(card: Card, times: Int = 1, by: Player = player): List<PlayOutcome> {
		require(game.isPlayable(card)) { "${card.def} can't be played" }
		if (game.zoneOf(card) !== by.inPlay) game.move(card, by.inPlay, reason = MoveReason.PLAY)
		return resolve(card, game.track(card), times, leftIn = null, by)
	}

	/**
	 * Plays [card] without moving it: "play a card from the Supply, leaving it there" (Band of
	 * Misfits). It never enters play, so it's lost track of from the start: "trash this" (Feast)
	 * fails, Mining Village doesn't offer to, and Clean-up doesn't discard it. It's still a play,
	 * so it counts for Conspirator, and an Attack still lets others react.
	 */
	suspend fun playLeavingIt(card: Card, by: Player = player): PlayOutcome {
		require(game.isPlayable(card)) { "${card.def} can't be played" }
		return resolve(card, game.lostTrackOf(card), times = 1, leftIn = game.zoneOf(card), by).single()
	}

	/**
	 * Resolves [play]'s card once more, as a throne-room's second play of it does: with the same
	 * handle, wherever the card is now. So if the first play lost track of it (a Mining Village it
	 * trashed), it's played in the trash, and its own instructions can't move it (Citadel).
	 */
	internal suspend fun replay(play: Play): PlayOutcome = resolve(play.card, play.tracked, times = 1, leftIn = null, play.player).single()

	private suspend fun resolve(card: Card, self: Tracked, times: Int, leftIn: Zone?, by: Player): List<PlayOutcome> =
		(1..times).map {
			val play = Play(this, card, self, by, placeInTurn = record.recordPlay(by, self))
			game.record(GameEvent.Played(by.id, card, leftIn))
			// What the play makes happen, Reactions to it too, is logged under it.
			game.loggedUnder {
				// "When you play …, you first get" (Champion): before Reactions and the card's instructions.
				for (first in game.modifiers<PlayBonus>(owner = by)) {
					if (first.which.matches(game, card)) giveBonus(first.bonus, first.amount, play)
				}
				// Reactions happen when an Attack is played, before it does anything. So Moat works
				// against Minion and Replace even though they only sometimes attack.
				if (game.isType(card, CardType.ATTACK)) {
					// Lighthouse: already protected when the Attack is played, so Moat isn't even offered.
					for (other in game.playersAfter(by)) if (game.isProtectedFromAttacks(other)) play.protect(other)
					game.respondTo(Occurrence.AttackPlayed(play))
				}
				val instructions = instructionsFor(play)
				game.resolving(card.def) { play.instructions() }
				game.respondTo(Occurrence.CardPlayed(play))
			}
			PlayOutcome(play.thisCard, play.setUpHere.toList())
		}

	/**
	 * Decides which instructions [play] follows: usually the card's own. Enchantress replaces those
	 * of a player's first Action on their turn ([FirstPlayReplaced]); Highwayman ("does nothing"),
	 * Enlightenment and the Ways will substitute different instructions here too.
	 */
	private fun instructionsFor(play: Play): Instructions {
		replacementFor(play)?.let { return it }
		val playable = play.card.def as? Playable
		if (playable != null) return { with(playable) { effect() } }
		// A card that's an Action only for now has the instructions that make it one: an Estate,
		// while an Estate token is out (Inheritance), plays the card with its player's.
		if (game.isType(play.card, CardType.ACTION)) return { playCardWithEstateToken() }
		// A card that's a Treasure only by a rule (a Curse with Charlatan) has no instructions of
		// its own: it makes its $, as a plain Treasure does.
		return { produceCoins() }
	}

	/**
	 * What replaces [play]'s instructions, if it's the first card some [FirstPlayReplaced] allows
	 * that its player has played on their own turn (this play is already counted). The oldest
	 * such modifier's: several don't replace it more than once.
	 */
	private fun replacementFor(play: Play): Instructions? {
		if (play.player != player) return null
		return game.modifiers<FirstPlayReplaced>()
			.firstOrNull { it.player == player && it.which.matches(game, play.card) && playedBy(player).count { card -> it.which.matches(game, card) } == 1 }
			?.instead
	}

	/**
	 * The turn's phases in order. Gaining a Villa in the Buy phase goes back to the Action phase,
	 * and after that comes another Buy phase: so Action and Buy phases repeat for as long as the
	 * Buy phase ends with the turn back in the Action phase. Then the Night phase, in a game that
	 * has one, and Clean-up.
	 */
	internal suspend fun take() {
		startOfTurn()
		// `do { … } while (…)` runs the body once before checking, as in Java.
		do {
			actionPhase()
			buyPhase()
		} while (record.phase == Phase.ACTION)
		if (game.hasNightPhase) nightPhase()
		cleanUp()
	}

	/**
	 * The start of the turn, at the beginning of its Action phase (the turn is in it from the
	 * first): ends this player's ongoing abilities (Lighthouse's protection), then resolves what
	 * was set up to happen first at the start of this turn (Donate), then what was set up for the
	 * start of this turn (Durations), in the order the player chooses.
	 */
	internal suspend fun startOfTurn() {
		game.record(GameEvent.PhaseStarted(player.id, Phase.ACTION))
		game.abilities.endAtStartOfTurn(player)
		game.respondTo(Occurrence.TurnStartingFirst(player))
		game.respondTo(Occurrence.TurnStarting(player))
	}

	/**
	 * Plays Action cards while there are Actions, or Villagers to spend for them. The turn is
	 * already in its Action phase: from its start, or back from the Buy phase (Villa).
	 *
	 * Villagers can be spent at any time in the Action phase ([Answer.SpendVillagers]), but a
	 * player out of Actions wouldn't otherwise be asked anything to spend them at. So the phase
	 * goes on asking while they have Villagers, and an Action chosen with no Actions left spends
	 * one first, which the prompt warns of. Not after Snowy Village, when a Villager would give no
	 * Action.
	 */
	internal suspend fun actionPhase() {
		while (actions > 0 || villagersWouldGiveAnAction()) {
			// The prompt is a lambda, worded again if the player spends Villagers or Coffers and is asked again.
			val prompt = {
				if (actions > 0) "Play an Action card"
				else "Play an Action card, spending a Villager (you have ${player.villagers})"
			}
			val pick = CardPick(
				AnyCard, you.hand, Purpose.PLAY, max = 1, optional = true, prompt = prompt, step = Step.ActionPhase,
				filter = { game.isType(it, CardType.ACTION) },
			)
			val action = you.chooseCards(pick).singleOrNull() ?: break
			// Spending Villagers instead of answering only adds Actions, so with none now, the loop's
			// check still holds: a Villager gives one.
			if (actions == 0) you.spendVillagers(1)
			record.actions -= 1
			play(action)
		}
	}

	/** Whether this turn's player could spend a Villager now and get an Action for it (not after Snowy Village). */
	private fun villagersWouldGiveAnAction(): Boolean =
		game.villagersSpendableBy(player) > 0 && adjustBonus(Bonus.ACTIONS, 1) > 0

	/**
	 * First what happens at the start of the Buy phase (Arena). Then plays Treasures, then buys;
	 * then whatever was set up for the end of it happens (Treasury).
	 *
	 * Treasures are played one at a time, in the player's order, and the player may stop with
	 * some still in hand (under Corsair, a Gold kept back isn't trashed). So the player is asked
	 * again after each answer, until they choose none or have none left: a Treasure that
	 * reaches the hand meanwhile can be played too. One answer may name several, played in the
	 * order given, so "play them all" is still one answer.
	 *
	 * Buying a card that can be overpaid for asks how much to overpay as it's paid for, before
	 * it's bought: so when-buy abilities that give $ or Coffers come too late for it. Buying one
	 * with Debt in its cost takes that Debt, and then nothing more can be bought until it's paid
	 * off: so before each buy, a player with Debt is offered to pay it off.
	 *
	 * Gaining a Villa goes back to the Action phase at once ([PlayerScope.returnToActionPhase]):
	 * what's resolving then still finishes, but then nothing more is played or bought, and the Buy
	 * phase ends (what's set up for its end happens), to be followed by the Action phase.
	 */
	internal suspend fun buyPhase() {
		enter(Phase.BUY)
		game.respondTo(Occurrence.BuyPhaseStarting(player))
		while (inBuyPhase) {
			val treasures = you.chooseCards("Play Treasures", you.hand, Purpose.PLAY, step = Step.Treasures) { game.isType(it, CardType.TREASURE) }
			if (treasures.isEmpty()) break
			for (treasure in treasures) {
				if (treasure in you.hand && inBuyPhase) play(treasure)
			}
		}
		while (buys > 0 && inBuyPhase) {
			// With Debt nothing can be bought, so there'd be no buy question to pay it off at: the
			// player is asked first how much to pay off.
			if (player.debt > 0) you.offerToPayOffDebt()
			// The prompt is a lambda, worded again if the player spends Coffers and is asked again.
			val prompt = { "Buy a card (you have ${Cost(coins, potions)})" }
			val canAfford = { card: Card ->
				val cost = game.costOf(card.def)
				cost.coins <= coins && cost.potions <= potions && game.canBuy(player, card.def)
			}
			// A game without Events or Projects asks as it always has, a choice of cards; one with them, a choice of any.
			val choice = if (game.events.isEmpty() && game.projects.isEmpty()) {
				you.chooseCards(CardPick(AnyCard, game.supply.topCards, Purpose.BUY, max = 1, prompt = prompt, filter = canAfford, step = Step.Buy)).singleOrNull()
			} else {
				val purchase = you.chooseBuy(
					prompt,
					cards = { game.supply.topCards.filter(canAfford) },
					events = { game.events.filter { it.cost.coins <= coins && game.canBuy(player, it) } },
					projects = { game.projects.filter { it.cost.coins <= coins && game.canBuy(player, it) } },
				)
				when (purchase) {
					is Purchase.OfEvent -> {
						buyEvent(purchase.event)
						continue
					}
					is Purchase.OfProject -> {
						buyProject(purchase.project)
						continue
					}
					is Purchase.OfCard -> purchase.card
					null -> null
				}
			} ?: break
			val overpaid = if (choice.def is Overpay) you.chooseOverpayment(choice) else Cost.ZERO
			val cost = game.costOf(choice.def)
			record.buys -= 1
			record.coins -= cost.coins + overpaid.coins
			record.potions -= cost.potions + overpaid.potions
			game.record(GameEvent.Bought(player.id, choice.def, overpaid))
			game.loggedUnder {
				you.plusDebt(cost.debt)
				game.respondTo(Occurrence.CardBought(player, choice, game.zoneOf(choice) as SupplyPile, cost))
				you.gainBought(choice.def, overpaid)
			}
		}
		game.respondTo(Occurrence.BuyPhaseEnded(player))
	}

	/**
	 * Plays Night cards from the hand, one at a time, as many as the player likes and in their
	 * order, using no Actions (Rules § IV, "Night cards"). One at a time, since each can change
	 * the hand: Devil's Workshop can gain a Night Watchman, which is gained to the hand and can be
	 * played too. Only in a game with Night cards: see [Game.hasNightPhase].
	 */
	internal suspend fun nightPhase() {
		enter(Phase.NIGHT)
		while (true) {
			val night = you.chooseCard(ofType(CardType.NIGHT), you.hand, Purpose.PLAY, optional = true) ?: break
			play(night)
		}
	}

	/**
	 * Buys [event]: a Buy and its cost, then its ability. It isn't a card, so nothing that
	 * responds to buying or gaining a card sees it.
	 */
	private suspend fun buyEvent(event: Event) {
		record.buys -= 1
		record.coins -= event.cost.coins
		record.recordEventBought(event)
		game.record(GameEvent.EventBought(player.id, event))
		game.loggedUnder {
			you.plusDebt(event.cost.debt)
			game.resolving(event) { with(event) { EventScope(this@Turn, event).effect() } }
		}
	}

	/**
	 * Buys [project]: a Buy and its cost, and one of the player's cubes goes on it. Nothing
	 * happens then: its ability works from now on, while the cube is there, which is always.
	 */
	private fun buyProject(project: Project) {
		record.buys -= 1
		record.coins -= project.cost.coins
		game.placeCube(project, player)
		game.record(GameEvent.ProjectBought(player.id, project))
	}

	/**
	 * First what was set up for the start of Clean-up happens (Alchemist). Then discards
	 * everything in play except what abilities with a turn still to come keep there (Durations,
	 * and the throne-rooms that played them); then the hand; then draws 5, unless a
	 * [CleanUpDraw] says otherwise (Outpost: 3). Then what was set up for the end of the turn
	 * happens (Possession's trashed cards come back), and last, the turn's abilities end.
	 *
	 * Every player's play area, not just this one's: another player's card can be in play now
	 * with nothing left to keep it there (an Outpost that didn't give an extra turn stays until
	 * the next Clean-up, usually the next player's). Whoever has the card discards it.
	 *
	 * Last, the player may pay off Debt with $ left over, which they may have had no question to
	 * do at since getting it (Capital's, in this Clean-up).
	 *
	 * Cards in play are discarded one at a time, each with its own trigger window, since the
	 * order can matter for when-discard abilities (Herbalist); the hand all at once. They're
	 * tracked first, so a card that an earlier one's ability moved out of play stays where it went.
	 * For now the order is the order they're in play; the rules let the player choose.
	 */
	internal suspend fun cleanUp() {
		enter(Phase.CLEAN_UP)
		game.respondTo(Occurrence.CleanUpStarting(player))
		for (owner in listOf(player) + game.playersAfter(player)) {
			val staying = game.abilities.keptInPlay(game, owner)
			val leaving = owner.inPlay.filterNot { it in staying }.map(game::track)
			val discarder = PlayerScope(game, owner)
			for (card in leaving) discarder.discard(card)
		}
		game.boons?.discardKept(game)
		you.discardAll(you.hand)
		val draw = game.modifiers<CleanUpDraw>(owner = player).lastOrNull()?.count ?: 5
		you.draw(draw + game.modifiers<CleanUpExtraDraw>(owner = player).sumOf { it.count })
		game.respondTo(Occurrence.TurnEnding(player))
		you.offerToPayOffDebt()
		game.abilities.endOfTurn(game)
	}

	/** Whether the turn is still in its Buy phase: not once a Villa has taken it back to the Action phase. */
	private val inBuyPhase: Boolean get() = record.phase == Phase.BUY

	private fun enter(phase: Phase, returning: Boolean = false) {
		record.phase = phase
		game.record(GameEvent.PhaseStarted(player.id, phase, returning))
	}

	/** From the Buy phase back to the Action phase, at once: see [PlayerScope.returnToActionPhase]. */
	internal fun returnToActionPhase() = enter(Phase.ACTION, returning = true)

	override fun toString() = record.toString()
}
