package dominion.game

/** Why a card moved, for the game log. Triggers don't key off this: see [Occurrence]. */
/** Why a card moved. EXCHANGE: taken from its pile for a card returned to its own (Trader), which isn't gaining it. */
/** Why a card moved. [CALL]: from the Tavern mat into play, calling a Reserve card (not playing it). */
enum class MoveReason { DRAW, GAIN, TRASH, DISCARD, PLAY, PASS, PUT, SET_ASIDE, RETURN, EXCHANGE, CALL }

/**
 * Something that happened: the game log, used by tests, the demo and later by clients. It's only
 * a record. What players can respond to ("when you gain…", "when another player plays an
 * Attack…") is an [Occurrence], which the routes that play, gain, trash and discard cards raise.
 */
sealed interface GameEvent {
	/** [extra]: an extra turn (Outpost's), which doesn't count for the tie-breaker. */
	data class TurnStarted(
		val player: PlayerId,
		val turnNumber: Int,
		val extra: Boolean = false,
		/** Who controls it, if not [player] (Possession). */
		val controlledBy: PlayerId? = null,
		/** A turn in the extra round after the game would have ended (Fleet): not an extra turn, but not counted for ties either. */
		val inExtraRound: Boolean = false,
	) : GameEvent

	/**
	 * The game would have ended, but [players] have a turn in an extra round first (Fleet's owners),
	 * in this order: the next player's turn first.
	 */
	data class ExtraRoundStarted(val players: List<PlayerId>) : GameEvent

	/**
	 * [player]'s turn is over (before what happens between turns: Outpost's extra turn is a turn of
	 * its own), with how the cards each player has changed in it ([changes]): only those whose
	 * changed. The game records every card truly; [Sight] takes out of it what a viewer didn't see.
	 */
	data class TurnEnded(val player: PlayerId, val changes: List<CardsChanged>) : GameEvent

	/**
	 * A card moved: [Moved] says which, [UnseenMove] is the same move for a viewer who couldn't
	 * see which card it was ([Sight]). A `sealed interface` inside a sealed interface makes a
	 * family within the family: `is GameEvent.CardMove` matches both, and a `when` that handles
	 * `CardMove` needs neither of them separately.
	 */
	sealed interface CardMove : GameEvent {
		val from: Zone
		val to: Zone
		val reason: MoveReason

		/** Where in [to] it went. Where in a deck is public, though which card often isn't. */
		val placement: Placement

		/** It was taken from under the rest of a deck (Pearl Diver). */
		val fromBottom: Boolean

		/**
		 * It was the top card of a pile only whose top card everyone sees (a discard pile), so
		 * everyone saw which card it was: a gained card Watchtower then moves.
		 */
		val fromTop: Boolean

		/**
		 * How many cards were moved at once, this one included. Several cards discarded at once
		 * show only how many (Rules § "Discarding cards"), though one discarded alone is seen.
		 */
		val together: Int
	}

	/** [card] moved from [from] to [to]. The game records every move as one of these. */
	data class Moved(
		val card: Card,
		override val from: Zone,
		override val to: Zone,
		override val reason: MoveReason,
		override val placement: Placement = Placement.Top,
		override val fromBottom: Boolean = false,
		override val fromTop: Boolean = false,
		override val together: Int = 1,
		/**
		 * It was the last of the [together] cards moved at once (so, for cards put onto a discard pile,
		 * the one left on top, which everyone sees: [Sight]). A card moved alone is its own last.
		 * (A default can use the parameters before it: here, [together].)
		 */
		val lastOfGroup: Boolean = together == 1,
	) : CardMove

	/**
	 * A card moved where the viewer couldn't see which card it was: what one player knows of a
	 * [Moved] ("Bob discards a card"). The game never records these; [Sight] makes them.
	 */
	data class UnseenMove(
		override val from: Zone,
		override val to: Zone,
		override val reason: MoveReason,
		override val placement: Placement,
		override val fromBottom: Boolean,
		override val fromTop: Boolean,
		override val together: Int,
	) : CardMove

	/** [leftIn] is where the card was played from and stayed (the Supply, for Band of Misfits); null if it was put into play. */
	data class Played(val player: PlayerId, val card: Card, val leftIn: Zone? = null) : GameEvent

	/**
	 * [player]'s −$1 token or −1 Card token ([token]) came into effect ([on]: Bridge Troll had them
	 * take it, Relic had them put it on their deck), or did its work and went back (not [on]).
	 */
	data class MinusTokenChanged(val player: PlayerId, val token: MinusToken, val on: Boolean) : GameEvent

	/**
	 * An ability [card] set up earlier happened now (Caravan's +1 Card at the start of the next
	 * turn). [eachTurn]: it happens at the start of every turn (Hireling), not once.
	 */
	data class LaterAbilityResolved(val player: PlayerId, val card: Card, val eachTurn: Boolean = false) : GameEvent

	/**
	 * Something set off [card]'s ongoing ability, and [player] is resolving it: Monkey's owner
	 * drawing, or Corsair's victim about to trash a Silver. Logged because a draw isn't.
	 */
	data class OngoingAbilityResolved(val player: PlayerId, val card: Card) : GameEvent

	/** [player] bought [card], paying [overpaid] more than it cost ([Overpay]). */
	data class Bought(val player: PlayerId, val card: CardDef, val overpaid: Cost = Cost.ZERO) : GameEvent

	/** A cheat, for testing ([Answer.Give]): [by] put [card], from its pile, into [to]'s hand, or [onDeck], on top of their deck. */
	data class Given(val by: PlayerId, val to: PlayerId, val card: CardDef, val onDeck: Boolean = false) : GameEvent

	/** A cheat, for testing ([Answer.EndGame]): [by] ended the game, which is over when this turn is. */
	data class EndedByCheat(val by: PlayerId) : GameEvent

	/** [player] bought the Event [event]. */
	data class EventBought(val player: PlayerId, val event: Event) : GameEvent

	/** [player] bought [project], putting one of their cubes on it (Renaissance). */
	data class ProjectBought(val player: PlayerId, val project: Project) : GameEvent

	/** [player] put their [token] on the Supply pile named [pile], moving it from where it was, if anywhere. */
	data class PileTokenMoved(val player: PlayerId, val token: PileToken, val pile: String) : GameEvent

	/** [player] put their Estate token on [card], which they set aside (Inheritance). */
	data class EstateTokenMoved(val player: PlayerId, val card: CardDef) : GameEvent

	/** [player] put an Embargo token on the Supply pile named [pile], which now has [total]. */
	data class EmbargoTokenAdded(val player: PlayerId, val pile: String, val total: Int) : GameEvent

	/** The Trade Route token on the Supply pile named [pile] moved to the Trade Route mat, which now has [total]. */
	data class TradeRouteTokenMoved(val pile: String, val total: Int) : GameEvent

	/** [player] put a Coin token on their Pirate Ship mat, which now has [total]. */
	data class PirateShipTokenAdded(val player: PlayerId, val total: Int) : GameEvent

	/**
	 * [player] chose [options], by their labels, from options a card offered ("+1 Card", "+1 Action":
	 * Pawn). Recorded only for choices everyone sees being made: not whether to reveal a Reaction
	 * (to choose none would give away holding one), and not a plain yes or no, whose effect, if
	 * any, is in the log already (Chancellor).
	 */
	data class OptionsChosen(val player: PlayerId, val options: List<String>, val values: List<Any?> = emptyList()) : GameEvent

	/** [player] named [card] (Wishing Well, War Chest, Contraband). */
	data class CardNamed(val player: PlayerId, val card: CardDef) : GameEvent

	/** [player] took [amount] VP tokens, and now has [total]: from the [from] pile, if from one (Temple). */
	data class VpTokensTaken(
		val player: PlayerId,
		val amount: Int,
		val total: Int,
		val from: String? = null,
		/** The Landmark they were on (Arena), if they were on one rather than a pile. */
		val landmark: String? = null,
	) : GameEvent

	/** [player] moved 1 VP from the [pile] pile to the Landmark [landmark], which now has [total] (Aqueduct). */
	data class VpMoved(val player: PlayerId, val pile: String, val landmark: String, val total: Int) : GameEvent

	/** [player] bid [amount] Debt, or passed with none (Mountain Pass). */
	data class BidMade(val player: PlayerId, val amount: Int?) : GameEvent

	/** [player] added [amount] [token]s to the [pile] pile, which now has [total] of them (Farmers' Market, Tax). */
	data class TokensAdded(val player: PlayerId, val token: CommonToken, val amount: Int, val pile: String, val total: Int) : GameEvent

	/** [player] took [amount] Coffers tokens, and now has [total]. */
	data class CoffersTaken(val player: PlayerId, val amount: Int, val total: Int) : GameEvent

	/** [player] spent [amount] Coffers tokens for +$[amount], and has [left]. */
	data class CoffersSpent(val player: PlayerId, val amount: Int, val left: Int) : GameEvent

	/** [player] took [amount] Villager tokens, and now has [total]. */
	data class VillagersTaken(val player: PlayerId, val amount: Int, val total: Int) : GameEvent

	/** [player] spent [amount] Villager tokens for +[amount] Actions, and has [left]. */
	data class VillagersSpent(val player: PlayerId, val amount: Int, val left: Int) : GameEvent

	/**
	 * [player] took [amount] Debt tokens, and now has [total] (Empires: bought a card with Debt in
	 * its cost, Capital): from the [from] pile, if from one (Tax).
	 */
	data class DebtTaken(val player: PlayerId, val amount: Int, val total: Int, val from: String? = null) : GameEvent

	/** [player] paid $[amount] to pay off that much Debt, and has [left]. */
	data class DebtPaidOff(val player: PlayerId, val amount: Int, val left: Int) : GameEvent

	/**
	 * [player] revealed [cards]. [wholeHand]: they revealed their hand, so [cards] is all of it,
	 * and may be empty (Bureaucrat's victim with no Victory card, Shanty Town).
	 */
	data class Revealed(val player: PlayerId, val cards: List<Card>, val wholeHand: Boolean = false) : GameEvent

	/**
	 * [player]'s turn moved on to [phase]: the Action phase, the Buy phase, the Night phase (in a
	 * game with Night cards) or Clean-up (the turn's
	 * start is [TurnStarted]). [returning]: back to the Action phase from the Buy phase (Villa).
	 */
	data class PhaseStarted(val player: PlayerId, val phase: Phase, val returning: Boolean = false) : GameEvent

	/**
	 * [player] drew [count] cards, one draw ("+3 Cards"), after the moves that drew them. How many
	 * is open to everyone; which cards were drawn is in those moves, for whoever saw them.
	 */
	data class Drew(val player: PlayerId, val count: Int) : GameEvent

	/**
	 * [player] took [count] cards from the top of their deck to look at (Catacombs, Sentry), after
	 * the moves that took them. How many is open to everyone; which cards, only to [player], in
	 * those moves. Not a card looked at from the bottom of the deck (Pearl Diver), which its move
	 * says on its own.
	 */
	data class LookedAt(val player: PlayerId, val count: Int) : GameEvent

	/**
	 * [player] got [amount] of a bonus from a card: +Actions, +Buys or +$, after this turn's
	 * changes to it. Not +Cards, which is a [Drew], and not the $ a Treasure makes by its value
	 * (Copper's $1), which goes without saying. A negative [amount] of $ is $ taken away (Souk's
	 * "−$1 per card in your hand").
	 */
	data class BonusGiven(val player: PlayerId, val bonus: Bonus, val amount: Int) : GameEvent

	/** [player] put their whole deck, [count] cards, into their discard pile (Chancellor), unseen. */
	data class DeckPutIntoDiscardPile(val player: PlayerId, val count: Int) : GameEvent

	data class Shuffled(val player: PlayerId, val cardCount: Int, val keptOnTop: Int = 0) : GameEvent

	/** [player] took [boon] from the Boon deck: it's in front of them until they've received it. */
	data class BoonTaken(val player: PlayerId, val boon: Boon) : GameEvent

	/** [player] received [boon]: what it does follows. */
	data class BoonReceived(val player: PlayerId, val boon: Boon) : GameEvent

	/** [player] discarded [boon] to the Boon discard pile, from in front of them, or from the deck (Pixie). */
	data class BoonDiscarded(val player: PlayerId, val boon: Boon) : GameEvent

	/** The Boon discard pile was shuffled into a new Boon deck of [count]. */
	data class BoonsShuffled(val count: Int) : GameEvent

	/** [player] took [hex] from the Hex deck: it's in front of them while it's received, by them or by the others. */
	data class HexTaken(val player: PlayerId, val hex: Hex) : GameEvent

	/** [player] received [hex]: what it says happens to them next. */
	data class HexReceived(val player: PlayerId, val hex: Hex) : GameEvent

	/** [player] discarded [hex] to the Hex discard pile, from in front of them. */
	data class HexDiscarded(val player: PlayerId, val hex: Hex) : GameEvent

	/** The Hex discard pile was shuffled into a new Hex deck of [count]. */
	data class HexesShuffled(val count: Int) : GameEvent

	/** [player] took [state], from the pool, or from [from] if another player had it (Lost in the Woods). */
	data class StateTaken(val player: PlayerId, val state: State, val from: PlayerId? = null) : GameEvent

	/** [player] flipped their State [state] over, to [to] (Miserable to Twice Miserable). */
	data class StateFlipped(val player: PlayerId, val state: State, val to: State) : GameEvent

	/** [player] returned [state] to the pool (Deluded, Envious). */
	data class StateReturned(val player: PlayerId, val state: State) : GameEvent

	/** [player] took [artifact] (Renaissance): from the player [from], if anyone had it. */
	data class ArtifactTaken(val player: PlayerId, val artifact: Artifact, val from: PlayerId? = null) : GameEvent
}

/**
 * How the cards [player] has (wherever they are) changed over a turn: the cards they have now and
 * didn't at its start ([gained]: not only gained, but given to them, as Masquerade passes), and those
 * they had and don't now ([lost]: trashed, passed, returned), as kinds of card, so a card that left
 * and came back (Fortress, trashed and back in hand) isn't in either. For a viewer who didn't see
 * which card some moves were ([Sight]), those are [unseenGained] and [unseenLost] instead: for each,
 * the player it came from or went to, or null for nobody's (the Supply).
 */
data class CardsChanged(
	val player: PlayerId,
	val gained: List<CardDef>,
	val lost: List<CardDef>,
	val unseenGained: List<PlayerId?> = emptyList(),
	val unseenLost: List<PlayerId?> = emptyList(),
) {
	val isEmpty: Boolean get() = gained.isEmpty() && lost.isEmpty() && unseenGained.isEmpty() && unseenLost.isEmpty()
}
