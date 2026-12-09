package dominion.cli

import dominion.game.Deck
import dominion.game.FaceDownMat
import dominion.game.FaceUpZone
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.PlayerId
import dominion.game.Placement
import dominion.game.PlayerMat
import dominion.game.Sight
import dominion.game.SupplyPile
import dominion.game.Zone

/**
 * Turns the game's event log into lines of text, as one player ([viewer]) would see the game:
 * their own moves read "You play Smithy", everyone else's "Bot plays Smithy". With no viewer,
 * every player is named, and only what's open to everyone is shown, as to someone watching.
 *
 * What the viewer may know is [Sight]'s to say, not this class's: it words the events as the
 * viewer sees them, and a card they didn't see is "a card". Which events get a line is decided
 * from those alone, so whether there's a line can't give a card away either. Draws are left out.
 *
 * Feed it every event, in order: it remembers the previous event and whose turn it is.
 */
class EventFormatter(private val game: Game, private val viewer: PlayerId? = null) {
	private val sight = Sight(viewer)
	private var previous: GameEvent? = null
	private var turnPlayer: PlayerId? = null

	/** Where the card last taken from the bottom of a deck went (Pearl Diver), so where it goes next can be shown. */
	private var lookingAtFromBottom: Zone? = null

	/** One line for [event], or null if it isn't worth showing. */
	fun describe(event: GameEvent): String? = describeSeen(sight.see(event))

	/**
	 * One line for an event as [viewer] sees it, from a [Sight] of the caller's: for one that also
	 * sends what was seen as data (remote play), so the text and the data come from the same
	 * place. Use this or [describe] for every event, not both.
	 */
	fun describeSeen(event: GameEvent): String? {
		val text = when (event) {
			is GameEvent.TurnStarted -> {
				turnPlayer = event.player
				val controlled = event.controlledBy?.let { ", controlled by ${nameOf(it)}" } ?: ""
				"\n=== Turn ${event.turnNumber}: ${nameOf(event.player)}${if (event.extra) " (extra turn$controlled)" else ""} ==="
			}
			is GameEvent.Played ->
				"  ${subject(event.player, "play", "plays")} ${event.card.def}" +
					if (event.leftIn is SupplyPile) " from the Supply, leaving it there" else ""
			is GameEvent.LaterAbilityResolved -> "  ${subject(event.player, "resolve", "resolves")} ${event.card.def} from last turn"
			is GameEvent.OngoingAbilityResolved -> "  ${subject(event.player, "resolve", "resolves")} ${event.card.def}"
			is GameEvent.Bought ->
				"  ${subject(event.player, "buy", "buys")} ${event.card}" + if (event.overpaid.isNone) "" else ", overpaying ${event.overpaid}"
			is GameEvent.EmbargoTokenAdded ->
				"  ${subject(event.player, "put", "puts")} an Embargo token on the ${event.pile} pile (${event.total} there now)"
			is GameEvent.TradeRouteTokenMoved ->
				"  The Trade Route token on the ${event.pile} pile moves to the Trade Route mat (${event.total} there now)"
			is GameEvent.PirateShipTokenAdded ->
				"  ${subject(event.player, "add", "adds")} a Coin token to ${possessive(event.player)} Pirate Ship mat (${event.total} now)"
			is GameEvent.CardNamed -> "  ${subject(event.player, "name", "names")} ${event.card}"
			is GameEvent.VpTokensTaken ->
				"  ${subject(event.player, "take", "takes")} ${event.amount} VP token${if (event.amount == 1) "" else "s"} (${event.total} now)"
			is GameEvent.CoffersTaken ->
				"  ${subject(event.player, "take", "takes")} ${event.amount} Coffers (${event.total} now)"
			is GameEvent.CoffersSpent ->
				"  ${subject(event.player, "spend", "spends")} ${event.amount} Coffers for +\$${event.amount} (${event.left} left)"
			is GameEvent.Revealed -> when {
				!event.wholeHand -> "  ${subject(event.player, "reveal", "reveals")} ${event.cards.joinToString { it.def.name }}"
				event.cards.isEmpty() -> "  ${subject(event.player, "reveal", "reveals")} an empty hand"
				else -> "  ${subject(event.player, "reveal", "reveals")} ${hand(event.player)}: ${event.cards.joinToString { it.def.name }}"
			}
			is GameEvent.DeckPutIntoDiscardPile ->
				game.player(event.player).let { player ->
					"  ${subject(event.player, "put", "puts")} ${zone(player.deck)} (${event.count} card${if (event.count == 1) "" else "s"}) into ${zone(player.discard)}"
				}
			is GameEvent.Shuffled -> "  ${subject(event.player, "shuffle", "shuffles")}"
			is GameEvent.CardMove -> describeMove(event)
		}
		previous = event
		return text
	}

	private fun describeMove(move: GameEvent.CardMove): String? {
		// Trashing from the Supply (Lurker) involves no player's zone: it's the turn player doing it.
		val who = move.to.owner ?: move.from.owner ?: turnPlayer ?: return null
		// `as?` gives null if the move isn't a Moved: an UnseenMove has no card to name.
		val seen = (move as? GameEvent.Moved)?.card?.def
		val card = seen?.name ?: "a card"
		// One card taken from the bottom of a deck: not a whole deck moved card by card (Chancellor).
		val fromBottom = move.fromBottom && move.together == 1
		if (fromBottom) lookingAtFromBottom = move.to
		return when (move.reason) {
			// A bought card is gained right after the Bought event: one line is enough. (Not a
			// Curse an Embargo token gives first.)
			MoveReason.GAIN -> when {
				seen != null && (previous as? GameEvent.Bought)?.card == seen -> null
				move.from === game.trash -> "  ${subject(who, "gain", "gains")} $card from ${zone(move.from)}"
				move.to is FaceUpZone -> "  ${subject(who, "gain", "gains")} $card, setting it aside"
				else -> "  ${subject(who, "gain", "gains")} $card"
			}
			MoveReason.TRASH ->
				"  ${subject(who, "trash", "trashes")} $card" + if (move.from is SupplyPile) " from ${zone(move.from)}" else ""
			// Discards in clean-up aren't interesting; discards forced by an Attack (Militia) are.
			MoveReason.DISCARD -> if (who == turnPlayer) null else "  ${subject(who, "discard", "discards")} $card"
			MoveReason.PASS -> describePass(move, card)
			MoveReason.RETURN -> "  ${subject(who, "return", "returns")} $card to ${zone(move.to)}"
			// Cards put somewhere get a line where it's worth one; which card it was, only if seen.
			MoveReason.PUT -> when {
				move.to is PlayerMat -> "  ${subject(who, "put", "puts")} $card on ${zone(move.to)}"
				// Off the top of a discard pile, where everyone saw it: a card just gained, which
				// Watchtower or Royal Seal puts onto the deck.
				move.fromTop && move.to is Deck -> "  ${subject(who, "put", "puts")} $card onto ${zone(move.to)}"
				// Everyone sees a card taken from the bottom of a deck and where it goes, but only
				// its owner sees which (Pearl Diver).
				move.from is Deck && fromBottom ->
					"  ${subject(who, "look", "looks")} at the bottom card of ${zone(move.from)}" + (seen?.let { ", $it" } ?: "")
				move.from === lookingAtFromBottom && move.to is Deck ->
					if (move.placement == Placement.Bottom) "  ${subject(who, "put", "puts")} it back on the bottom"
					else "  ${subject(who, "put", "puts")} it on top of ${zone(move.to)}"
				// From play, as everyone saw it (Treasury).
				move.from === game.player(who).inPlay && move.to is Deck ->
					"  ${subject(who, "put", "puts")} $card onto ${zone(move.to)}"
				move.from is FaceUpZone && move.to === game.player(who).hand ->
					"  ${subject(who, "put", "puts")} the set-aside $card into ${zone(move.to)}"
				// Taking cards back from a face-down mat: everyone sees how many, only the owner which.
				move.from is FaceDownMat && move.to === game.player(who).hand ->
					"  ${subject(who, "put", "puts")} $card from ${zone(move.from)} into ${zone(move.to)}"
				else -> null
			}
			MoveReason.SET_ASIDE -> when {
				move.to is FaceDownMat -> "  ${subject(who, "put", "puts")} $card on ${zone(move.to)}"
				else -> "  ${subject(who, "set", "sets")} aside $card"
			}
			MoveReason.DRAW, MoveReason.PLAY -> null
		}
	}

	/** A passed card: [card] is its name, or "a card" for anyone but the two players involved. */
	private fun describePass(move: GameEvent.CardMove, card: String): String? {
		val from = move.from.owner ?: return null
		val to = move.to.owner ?: return null
		return when (viewer) {
			from -> "  You pass $card to ${nameOf(to)}"
			to -> "  ${nameOf(from)} passes you $card"
			else -> "  ${nameOf(from)} passes $card to ${nameOf(to)}"
		}
	}

	private fun nameOf(player: PlayerId) = if (player == viewer) "You" else game.player(player).name

	private fun possessive(player: PlayerId) = if (player == viewer) "your" else "their"

	/**
	 * A zone as a line of the log names it: "your hand", "their deck", "the Supply". "Their", not
	 * "Bob's": the line has just named Bob, as its subject.
	 */
	private fun zone(zone: Zone): String = zone.describe(zone.owner?.let(::possessive) ?: "")

	private fun hand(player: PlayerId): String = zone(game.player(player).hand)

	/** "You play" or "Bot plays". */
	private fun subject(player: PlayerId, youVerb: String, theyVerb: String) =
		if (player == viewer) "You $youVerb" else "${game.player(player).name} $theyVerb"
}

/** Merges runs of the same line: three "You play Copper" lines become "You play Copper x3". */
fun collapseRepeats(lines: List<String>): List<String> {
	val result = mutableListOf<String>()
	var count = 0
	for ((i, text) in lines.withIndex()) {
		count += 1
		if (i == lines.lastIndex || lines[i + 1] != text) {
			result += if (count == 1) text else "$text x$count"
			count = 0
		}
	}
	return result
}
