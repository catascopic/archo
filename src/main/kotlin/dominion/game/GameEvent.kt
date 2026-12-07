package dominion.game

import dominion.card.CardDef

/** Why a card moved, for the game log. Triggers don't key off this: see [Occurrence]. */
enum class MoveReason { DRAW, GAIN, TRASH, DISCARD, PLAY, PASS, PUT, SET_ASIDE, RETURN }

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
	) : GameEvent

	/**
	 * [card] moved from [from] to [to]. Where in a deck is public, though which card often isn't:
	 * [fromBottom] says it was taken from under the rest of a deck (Pearl Diver), and [placement]
	 * where in [to] it went.
	 */
	data class Moved(
		val card: CardInstance,
		val from: Zone,
		val to: Zone,
		val reason: MoveReason,
		val placement: Placement = Placement.Top,
		val fromBottom: Boolean = false,
	) : GameEvent

	/** [leftIn] is where the card was played from and stayed (the Supply, for Band of Misfits); null if it was put into play. */
	data class Played(val player: PlayerId, val card: CardInstance, val leftIn: Zone? = null) : GameEvent

	/** An ability [card] set up earlier happened now (Caravan's +1 Card at the start of the next turn). */
	data class LaterAbilityResolved(val player: PlayerId, val card: CardInstance) : GameEvent

	/**
	 * Something set off [card]'s ongoing ability, and [player] is resolving it: Monkey's owner
	 * drawing, or Corsair's victim about to trash a Silver. Logged because a draw isn't.
	 */
	data class OngoingAbilityResolved(val player: PlayerId, val card: CardInstance) : GameEvent

	/** [player] bought [card], paying [overpaid] more than it cost ([dominion.card.Overpay]). */
	data class Bought(val player: PlayerId, val card: CardDef, val overpaid: Overpayment = Overpayment.NONE) : GameEvent

	/** [player] put an Embargo token on the Supply pile named [pile], which now has [total]. */
	data class EmbargoTokenAdded(val player: PlayerId, val pile: String, val total: Int) : GameEvent

	/** The Trade Route token on the Supply pile named [pile] moved to the Trade Route mat, which now has [total]. */
	data class TradeRouteTokenMoved(val pile: String, val total: Int) : GameEvent

	/** [player] put a Coin token on their Pirate Ship mat, which now has [total]. */
	data class PirateShipTokenAdded(val player: PlayerId, val total: Int) : GameEvent

	/** [player] named [card] (Wishing Well, War Chest, Contraband). */
	data class CardNamed(val player: PlayerId, val card: CardDef) : GameEvent

	/** [player] took [amount] VP tokens, and now has [total]. */
	data class VpTokensTaken(val player: PlayerId, val amount: Int, val total: Int) : GameEvent

	/** [player] took [amount] Coffers tokens, and now has [total]. */
	data class CoffersTaken(val player: PlayerId, val amount: Int, val total: Int) : GameEvent

	/** [player] spent [amount] Coffers tokens for +$[amount], and has [left]. */
	data class CoffersSpent(val player: PlayerId, val amount: Int, val left: Int) : GameEvent

	/**
	 * [player] revealed [cards]. [wholeHand]: they revealed their hand, so [cards] is all of it,
	 * and may be empty (Bureaucrat's victim with no Victory card, Shanty Town).
	 */
	data class Revealed(val player: PlayerId, val cards: List<CardInstance>, val wholeHand: Boolean = false) : GameEvent

	/** [player] put their whole deck, [count] cards, into their discard pile (Chancellor), unseen. */
	data class DeckPutIntoDiscardPile(val player: PlayerId, val count: Int) : GameEvent

	data class Shuffled(val player: PlayerId, val cardCount: Int) : GameEvent
}
