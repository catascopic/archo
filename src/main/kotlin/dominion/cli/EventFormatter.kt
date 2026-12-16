package dominion.cli

import dominion.game.Bonus
import dominion.game.CommonToken
import dominion.game.Cost
import dominion.game.Deck
import dominion.game.FaceDownMat
import dominion.game.FaceUpZone
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.LookingAtZone
import dominion.game.MinusToken
import dominion.game.MoveReason
import dominion.game.Phase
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
 * from those alone, so whether there's a line can't give a card away either. What every turn
 * does anyway is left out: Clean-up's discards and draw, and the hands drawn before the first turn.
 *
 * Feed it every event, in order: it remembers the previous event, whose turn it is and its phase,
 * and the cards drawn since the last [GameEvent.Drew], which words them (and the same for cards
 * looked at, and [GameEvent.LookedAt]).
 */
class EventFormatter(private val game: Game, private val viewer: PlayerId? = null) {
	private val sight = Sight(viewer)
	private var previous: GameEvent? = null
	private var turnPlayer: PlayerId? = null
	private var inCleanUp = false

	/** The cards of the draw being made, as the viewer saw them: a name, or null for a card they didn't see. */
	private val drawing = mutableListOf<String?>()

	/** The same for the cards being taken from a deck to look at. */
	private val lookingAt = mutableListOf<String?>()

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
				inCleanUp = false
				val controlled = event.controlledBy?.let { ", controlled by ${nameOf(it)}" } ?: ""
				"\n=== Turn ${event.turnNumber}: ${nameOf(event.player)}${if (event.extra) " (extra turn$controlled)" else ""} ==="
			}
			is GameEvent.Played ->
				"  ${subject(event.player, "play", "plays")} ${event.card.def}" +
					if (event.leftIn is SupplyPile) " from the Supply, leaving it there" else ""
			is GameEvent.LaterAbilityResolved ->
				"  ${subject(event.player, "resolve", "resolves")} ${event.card.def} ${if (event.eachTurn) "(each turn)" else "from last turn"}"
			is GameEvent.OngoingAbilityResolved -> "  ${subject(event.player, "resolve", "resolves")} ${event.card.def}"
			is GameEvent.MinusTokenChanged -> when (event.token) {
				MinusToken.COIN ->
					if (event.on) "  ${subject(event.player, "take", "takes")} ${their(event.player)} -\$1 token"
					else "  ${subject(event.player, "return", "returns")} ${their(event.player)} -\$1 token, getting \$1 less"
				MinusToken.CARD ->
					if (event.on) "  ${subject(event.player, "put", "puts")} ${their(event.player)} -1 Card token on ${their(event.player)} deck"
					else "  ${subject(event.player, "remove", "removes")} ${their(event.player)} -1 Card token, drawing one card fewer"
			}
			is GameEvent.Bought ->
				"  ${subject(event.player, "buy", "buys")} ${event.card}" + if (event.overpaid == Cost.ZERO) "" else ", overpaying ${event.overpaid}"
			is GameEvent.EventBought -> "  ${subject(event.player, "buy", "buys")} the Event ${event.event}"
			// "Max cheats: Gold into their hand", "You cheat: Chapel onto Bot's deck".
			is GameEvent.Given -> {
				val whose = when (event.to) {
					viewer, event.by -> possessive(event.to)
					else -> "${game.player(event.to).name}'s"
				}
				"  ${subject(event.by, "cheat", "cheats")}: ${event.card} ${if (event.onDeck) "onto $whose deck" else "into $whose hand"}"
			}
			is GameEvent.PileTokenMoved ->
				"  ${subject(event.player, "put", "puts")} ${their(event.player)} ${event.token.label} on the ${event.pile} pile"
			is GameEvent.EstateTokenMoved -> "  ${subject(event.player, "put", "puts")} ${their(event.player)} Estate token on ${event.card}"
			is GameEvent.EmbargoTokenAdded ->
				"  ${subject(event.player, "put", "puts")} an Embargo token on the ${event.pile} pile (${event.total} there now)"
			is GameEvent.TradeRouteTokenMoved ->
				"  The Trade Route token on the ${event.pile} pile moves to the Trade Route mat (${event.total} there now)"
			is GameEvent.PirateShipTokenAdded ->
				"  ${subject(event.player, "add", "adds")} a Coin token to ${possessive(event.player)} Pirate Ship mat (${event.total} now)"
			is GameEvent.PhaseStarted -> {
				inCleanUp = event.phase == Phase.CLEAN_UP
				if (event.returning) "  ${subject(event.player, "return", "returns")} to ${possessive(event.player)} Action phase" else null
			}
			is GameEvent.Drew -> describeDraw(event.player)
			is GameEvent.LookedAt -> describeLook(event.player)
			is GameEvent.BonusGiven -> "  ${subject(event.player, "get", "gets")} ${bonus(event.bonus, event.amount)}"
			is GameEvent.OptionsChosen -> "  ${subject(event.player, "choose", "chooses")}: ${event.options.joinToString(" and ")}"
			is GameEvent.CardNamed -> "  ${subject(event.player, "name", "names")} ${event.card}"
			is GameEvent.VpTokensTaken ->
				"  ${subject(event.player, "take", "takes")} ${event.amount} VP token${if (event.amount == 1) "" else "s"}" +
					"${fromPile(event.from)}${event.landmark?.let { " from $it" }.orEmpty()} (${event.total} now)"
			is GameEvent.VpMoved ->
				"  ${subject(event.player, "move", "moves")} 1 VP token from the ${event.pile} pile to ${event.landmark} (${event.total} there now)"
			is GameEvent.BidMade ->
				"  ${subject(event.player, if (event.amount == null) "pass" else "bid", if (event.amount == null) "passes" else "bids")}" +
					event.amount?.let { " $it Debt" }.orEmpty()
			is GameEvent.TokensAdded -> {
				val tokens = if (event.token == CommonToken.VP) "VP token${if (event.amount == 1) "" else "s"}" else event.token.label
				"  ${subject(event.player, "add", "adds")} ${event.amount} $tokens to the ${event.pile} pile (${event.total} there now)"
			}
			is GameEvent.CoffersTaken ->
				"  ${subject(event.player, "take", "takes")} ${event.amount} Coffers (${event.total} now)"
			is GameEvent.CoffersSpent ->
				"  ${subject(event.player, "spend", "spends")} ${event.amount} Coffers for +\$${event.amount} (${event.left} left)"
			is GameEvent.DebtTaken ->
				"  ${subject(event.player, "take", "takes")} ${event.amount} Debt${fromPile(event.from)} (${event.total} now)"
			is GameEvent.DebtPaidOff ->
				"  ${subject(event.player, "pay", "pays")} off ${event.amount} Debt for \$${event.amount} (${event.left} left)"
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
			// A bought card is gained right after the Bought event: one line is enough, unless
			// someone else gains it (Possession's controller). (Not a Curse an Embargo token gives first.)
			MoveReason.GAIN -> when {
				seen != null && (previous as? GameEvent.Bought)?.card == seen ->
					if ((previous as GameEvent.Bought).player == who) null else "  ${subject(who, "gain", "gains")} it instead"
				move.from === game.trash -> "  ${subject(who, "gain", "gains")} $card from ${zone(move.from)}"
				move.to is FaceUpZone -> "  ${subject(who, "gain", "gains")} $card, setting it aside"
				else -> "  ${subject(who, "gain", "gains")} $card"
			}
			MoveReason.TRASH ->
				"  ${subject(who, "trash", "trashes")} $card" + if (move.from is SupplyPile) " from ${zone(move.from)}" else ""
			// Every turn ends by discarding everything: those aren't worth a line.
			MoveReason.DISCARD -> if (inCleanUp) null else "  ${subject(who, "discard", "discards")} $card"
			MoveReason.PASS -> describePass(move, card)
			MoveReason.RETURN -> "  ${subject(who, "return", "returns")} $card to ${zone(move.to)}"
			MoveReason.EXCHANGE -> "  ${subject(who, "take", "takes")} $card in exchange"
			MoveReason.CALL -> "  ${subject(who, "call", "calls")} $card"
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
				// Worded with the others looked at, at the LookedAt that follows them.
				move.to is LookingAtZone -> {
					lookingAt += seen?.name
					null
				}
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
			// Worded with the others of the same draw, at the Drew that follows them.
			MoveReason.DRAW -> {
				drawing += seen?.name
				null
			}
			MoveReason.PLAY -> null
		}
	}

	/**
	 * The cards just drawn: by name if the viewer saw them all ("You draw Copper, Silver"), or
	 * how many ("Bob draws 2 cards"). Not the next hand drawn in Clean-up, nor the first.
	 */
	private fun describeDraw(player: PlayerId): String? {
		val cards = drawing.toList()
		drawing.clear()
		if (inCleanUp || turnPlayer == null) return null
		// `all { it != null }` reads as "every one has a name"; `filterNotNull` gives them as non-null strings.
		val what = if (cards.all { it != null }) cards.filterNotNull().joinToString() else counted(cards.size)
		return "  ${subject(player, "draw", "draws")} $what"
	}

	/**
	 * The cards just taken from a deck to look at: by name for the one looking ("You look at
	 * Gold, Estate"), else how many ("Bob looks at the top 2 cards of their deck").
	 */
	private fun describeLook(player: PlayerId): String {
		val cards = lookingAt.toList()
		lookingAt.clear()
		if (cards.all { it != null }) return "  ${subject(player, "look", "looks")} at ${cards.filterNotNull().joinToString()}"
		val top = if (cards.size == 1) "the top card" else "the top ${cards.size} cards"
		return "  ${subject(player, "look", "looks")} at $top of ${zone(game.player(player).deck)}"
	}

	private fun counted(cards: Int) = if (cards == 1) "a card" else "$cards cards"

	/** " from the Temple pile", for tokens taken from a pile; nothing for those from the common pool. */
	private fun fromPile(pile: String?) = pile?.let { " from the $it pile" }.orEmpty()

	/** "+2 Actions", "+1 Buy", "+$3". */
	private fun bonus(bonus: Bonus, amount: Int): String = when (bonus) {
		Bonus.ACTIONS -> "+$amount Action${if (amount == 1) "" else "s"}"
		Bonus.BUYS -> "+$amount Buy${if (amount == 1) "" else "s"}"
		Bonus.COINS -> if (amount < 0) "-\$${-amount}" else "+\$$amount" // Souk takes $ away
		Bonus.CARDS -> "+$amount Card${if (amount == 1) "" else "s"}"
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

	/** "your" or "their", after [subject]: "You take your", "Bob takes their". */
	private fun their(player: PlayerId) = if (player == viewer) "your" else "their"

	/** "You play" or "Bot plays". */
	private fun subject(player: PlayerId, youVerb: String, theyVerb: String) =
		if (player == viewer) "You $youVerb" else "${game.player(player).name} $theyVerb"
}

/**
 * Joins the bonuses one player gets in a row into one line: "Bob gets +2 Actions", "Bob gets +1
 * Buy" and "Bob gets +\$2" become "Bob gets +2 Actions, +1 Buy, +\$2" (Festival).
 */
fun joinBonuses(lines: List<String>): List<String> {
	val result = mutableListOf<String>()
	for (line in lines) {
		val subject = bonusSubject(line)
		val last = result.lastOrNull()
		if (subject != null && last != null && bonusSubject(last) == subject) result[result.lastIndex] = "$last, ${line.removePrefix(subject)}"
		else result += line
	}
	return result
}

/** A bonus line's start, "  Bob gets " or "  You get ", or null if it isn't one. */
private fun bonusSubject(line: String): String? = BONUS_LINE.matchEntire(line)?.groupValues?.get(1)

private val BONUS_LINE = Regex("""(  (?:You get|.+ gets) )\+.*""")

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
