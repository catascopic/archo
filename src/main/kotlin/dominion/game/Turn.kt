package dominion.game

import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Playable
import dominion.cards.Curse

/** The four bonuses printed in bold on cards. */
enum class Bonus { CARDS, ACTIONS, BUYS, COINS }

/** The parts of a turn. [START] is the start of the turn, before the Action phase. */
enum class Phase { START, ACTION, BUY, CLEAN_UP }

/**
 * Someone else playing a turn for its player. Only Possession does this, so what it changes is
 * Possession's own code (cards/Alchemy.kt); the engine only sends the turn's decisions to
 * [controller] ([Game.deciderFor]) and calls the rest at the moments the card says something
 * happens. Each is called with the turn's player's scope as `this`, and one object serves one
 * turn, so it can keep what it needs between them.
 *
 * `suspend fun PlayerScope.insteadOfGaining(...)` is a member *and* an extension: it belongs to
 * a [TurnControl] and is called on a [PlayerScope]. The engine calls it inside `with(control)`.
 */
interface TurnControl {
	/** Who makes every decision of the turn's player. */
	val controller: PlayerState

	/**
	 * The turn's player would gain a card, and won't: nothing of their gain happens, so no
	 * when-gain ability of theirs, and an effect about "the gained card" (Ironworks) finds none.
	 * [gain] is the gain itself, for whoever this has gain it instead.
	 */
	suspend fun PlayerScope.insteadOfGaining(gain: suspend PlayerScope.() -> Unit)

	/** Cards were trashed, by anyone, and when-trash abilities have had their turn. */
	fun PlayerScope.afterTrashing(trashed: List<Occurrence.CardTrashed>)

	/** The very end of the turn, after Clean-up's draw. */
	fun PlayerScope.atEndOfTurn()
}

/**
 * What one turn is and was: its player, its counters, its phase, and who played and gained what
 * in it. Plain data, like [PlayerState]: it holds no reference to the game, so the game can keep
 * every one ([Game.lastTurnOf]) without anything pointing back at it. [Turn] is how the game
 * plays a turn with it.
 */
class TurnState internal constructor(
	val player: PlayerState,
	/** Which turn of the game this is, counting from 1, extra turns included. Never reused. */
	val number: Int,
	/** Someone else playing this turn for its player (Possession), or null. See [TurnControl]. */
	val control: TurnControl? = null,
) {
	// Readable by anyone, changed only through [Turn.giveBonus] and the turn's own phases.
	var actions = 1
		internal set
	var buys = 1
		internal set
	var coins = 0
		internal set

	/** Potions produced this turn and not spent: Alchemy's Potion makes one, and a card with a Potion in its cost needs one to buy. */
	var potions = 0
		internal set

	/** The phase the turn is in. */
	var phase = Phase.START
		internal set

	/** Who played what, in order: other players can play cards on this turn too (Pirate). */
	private val playLog = mutableListOf<Pair<PlayerState, CardInstance>>()

	internal fun recordPlay(player: PlayerState, card: CardInstance) {
		playLog += player to card
	}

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

	/** Every card this turn's player played this turn, once per play (Throne Room counts twice). */
	val played: List<CardInstance> get() = playedBy(player)

	/** Every card [by] played this turn, once per play: "this turn" for them too, on someone else's turn. */
	fun playedBy(by: PlayerState): List<CardInstance> = playLog.filter { it.first == by }.map { it.second }

	fun timesPlayed(card: CardDef): Int = played.count { it.def == card }

	/** What cards keep for this turn only (War Chest's names), gone with the turn. See [Extension]. */
	val extensions = Extensions()

	override fun toString() = "$player's turn $number"
}

/**
 * A turn being played: its [state] plus the game, which is what playing it needs. Like
 * [PlayerScope], it's a short-lived view, made whenever it's needed ([Game.currentTurn]) and not
 * kept by the game, so the game's own state never points back at the game. Two views of one
 * turn share its state, so either can be used.
 *
 * It isn't a scope card code runs in: the player's choices, draws and gains in its phases go
 * through a [PlayerScope] it holds.
 */
class Turn internal constructor(internal val game: Game, internal val state: TurnState) {
	val player: PlayerState get() = state.player

	/** This turn's player, for the choosing, drawing, gaining and discarding the phases do. */
	private val you = PlayerScope(game, player)

	// The state's, read here for convenience.
	val actions: Int get() = state.actions
	val buys: Int get() = state.buys
	val coins: Int get() = state.coins
	val potions: Int get() = state.potions
	val phase: Phase get() = state.phase
	val played: List<CardInstance> get() = state.played

	fun gainedBy(by: PlayerState, inPhase: Phase? = null): List<CardInstance> = state.gainedBy(by, inPhase)

	fun playedBy(by: PlayerState): List<CardInstance> = state.playedBy(by)

	fun timesPlayed(card: CardDef): Int = state.timesPlayed(card)

	val extensions: Extensions get() = state.extensions

	/**
	 * What +[amount] [bonus] would give this turn's player right now, after the [BonusChange]s in
	 * effect for them ("+4 Actions" after Snowy Village: 0).
	 */
	fun adjustBonus(bonus: Bonus, amount: Int): Int =
		game.modifiers<BonusChange>(owner = player).fold(amount) { soFar, modifier -> modifier.change(bonus, soFar) }

	/**
	 * Every +Cards, +Actions, +Buys and +$ from a card's instructions comes through here, with the
	 * play that gave it, so effects that change bonuses step in at this one place: Snowy Village
	 * through a [BonusChange]. (Way of the Chameleon, which turns +Cards into +$, will need
	 * changes that can swap the kind of bonus, not just the amount.)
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
			Bonus.CARDS -> you.draw(adjusted)
			Bonus.ACTIONS -> state.actions += adjusted
			Bonus.BUYS -> state.buys += adjusted
			Bonus.COINS -> state.coins += adjusted
		}
	}

	/**
	 * A Potion played on this turn makes one Potion to spend, for this turn's player. Like +$, it
	 * does nothing for another player's card played on this turn.
	 */
	internal fun producePotion(from: Play) {
		if (from.player == player) state.potions += 1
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
	suspend fun playLeavingIt(card: CardInstance, by: PlayerState = player): PlayOutcome {
		require(game.isPlayable(card)) { "${card.def} can't be played" }
		return resolve(card, game.lostTrackOf(card), times = 1, leftIn = game.zoneOf(card), by).single()
	}

	private suspend fun resolve(card: CardInstance, self: Tracked, times: Int, leftIn: Zone?, by: PlayerState): List<PlayOutcome> =
		(1..times).map {
			val play = Play(this, card, self, by)
			state.recordPlay(by, card)
			game.record(GameEvent.Played(by.id, card, leftIn))
			// Reactions happen when an Attack is played, before it does anything. So Moat works
			// against Minion and Replace even though they only sometimes attack.
			if (game.isType(card, CardType.ATTACK)) {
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
		// A card that's a Treasure only by a rule (a Curse with Charlatan) has no instructions of
		// its own: it makes its $, as a plain Treasure does.
		val playable = play.card.def as? Playable ?: return { produceCoins() }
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
		state.phase = Phase.START
		game.abilities.endAtStartOfTurn(player)
		game.respondTo(Occurrence.TurnStarting(player))
	}

	internal suspend fun actionPhase() {
		state.phase = Phase.ACTION
		while (actions > 0) {
			val action = you.chooseCard("Play an Action card", you.hand, Purpose.PLAY, optional = true) { game.isType(it, CardType.ACTION) }
				?: break
			state.actions -= 1
			play(action)
		}
	}

	/**
	 * Plays Treasures, then buys; then whatever was set up for the end of it happens (Treasury).
	 *
	 * Treasures are played one at a time, in the player's order, and the player may stop with
	 * some still in hand (under Corsair, a Gold kept back isn't trashed). So the player is asked
	 * again after each answer, until they choose none or have none left: a Treasure that
	 * reaches the hand meanwhile can be played too. One answer may name several, played in the
	 * order given, so "play them all" is still one answer.
	 */
	internal suspend fun buyPhase() {
		state.phase = Phase.BUY
		while (true) {
			val treasures = you.chooseCards("Play Treasures", you.hand, Purpose.PLAY) { game.isType(it, CardType.TREASURE) }
			if (treasures.isEmpty()) break
			for (treasure in treasures) {
				if (treasure in you.hand) play(treasure)
			}
		}
		while (buys > 0) {
			val available = game.supply.topCards
			val choice = you.chooseCard("Buy a card (you have ${costText(coins, potions)})", available, Purpose.BUY, optional = true) {
				game.costOf(it.def) <= coins && game.potionsIn(it.def) <= potions && game.canBuy(player, it.def)
			} ?: break
			val cost = game.costOf(choice.def)
			state.buys -= 1
			state.coins -= cost
			state.potions -= game.potionsIn(choice.def)
			game.record(GameEvent.Bought(player.id, choice.def))
			game.respondTo(Occurrence.CardBought(player, choice, game.zoneOf(choice) as SupplyPile, cost))
			you.gainBought(choice.def)
		}
		game.respondTo(Occurrence.BuyPhaseEnded(player))
	}

	/**
	 * First what was set up for the start of Clean-up happens (Alchemist). Then discards
	 * everything in play except what abilities with a turn still to come keep there (Durations,
	 * and the throne-rooms that played them); then the hand; then draws 5, unless a
	 * [CleanUpDraw] says otherwise (Outpost: 3). On a turn someone else controls, its
	 * [TurnControl.atEndOfTurn] (Possession). Last, the turn's abilities end.
	 *
	 * Every player's play area, not just this one's: another player's card can be in play now
	 * with nothing left to keep it there (an Outpost that didn't give an extra turn stays until
	 * the next Clean-up, usually the next player's). Whoever has the card discards it.
	 *
	 * Cards in play are discarded one at a time, each with its own trigger window, since the
	 * order can matter for when-discard abilities (Herbalist); the hand all at once. They're
	 * tracked first, so a card that an earlier one's ability moved out of play stays where it went.
	 * For now the order is the order they're in play; the rules let the player choose.
	 */
	internal suspend fun cleanUp() {
		state.phase = Phase.CLEAN_UP
		game.respondTo(Occurrence.CleanUpStarting(player))
		for (owner in listOf(player) + game.playersAfter(player)) {
			val staying = game.abilities.keptInPlay(game, owner)
			val leaving = owner.inPlay.filterNot { it in staying }.map(game::track)
			val discarder = PlayerScope(game, owner)
			for (card in leaving) discarder.discard(card)
		}
		you.discardAll(you.hand)
		you.draw(game.modifiers<CleanUpDraw>(owner = player).lastOrNull()?.count ?: 5)
		state.control?.let { control -> with(control) { you.atEndOfTurn() } } // Possession, after the new hand
		game.abilities.endOfTurn(game)
	}

	override fun toString() = state.toString()
}
