package dominion.cli

import dominion.game.readable
import dominion.game.Bonus
import dominion.game.CardDef
import dominion.game.CommonToken
import dominion.game.Cost
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MinusToken
import dominion.game.MoveReason
import dominion.game.NonSupplyPile
import dominion.game.Phase
import dominion.game.Placement
import dominion.game.PlayerId
import dominion.game.SupplyPile
import dominion.game.Zone

/**
 * The game log's file, a line for each event as the game recorded it: everyone's names, every card
 * named with its id ("Copper#12"), and nothing hidden, so a log shows what happened to each card,
 * not only what a player saw. (What a player sees of it is [dominion.game.Sight]'s, and the
 * clients word that themselves from the events' data.)
 *
 * Each line is made from its event alone: this remembers nothing, so any event can be worded
 * without the ones before it, and a log written as the game goes is the same as one written after.
 * The only event without a line is a card moving into play ([MoveReason.PLAY]), which [GameEvent.Played]
 * has said already.
 */
class LogLines(private val game: Game) {
	/**
	 * The line for the log's event at [index], as [line] words it, marked to show where it is in the log's tree
	 * ([treeMarks]); null if it has none.
	 */
	fun lineAt(index: Int): String? {
		val event = game.log[index]
		val text = line(event) ?: return null
		return if (text.startsWith(INDENT)) treeMarks(game.logDepths[index]) + text.removePrefix(INDENT) else text
	}

	/** Each kind of card in [cards] once, after [sign], with a count for copies: "+Silver x2". `groupingBy` and `eachCount` count them, in the order each first comes. */
	private fun counted(sign: String, cards: List<CardDef>): List<String> =
		cards.groupingBy { it }.eachCount().map { (card, count) -> "$sign$card" + if (count > 1) " x$count" else "" }

	/** The line for [event], or null if it has none (see above). */
	fun line(event: GameEvent): String? = when (event) {
		is GameEvent.TurnStarted -> {
			val controlled = event.controlledBy?.let { ", controlled by ${name(it)}" } ?: ""
			val kind = when {
				event.extra -> " (extra turn$controlled)"
				event.inExtraRound -> " (extra round)"
				else -> ""
			}
			"\n=== Turn ${event.turnNumber}: ${name(event.player)}$kind ==="
		}
		is GameEvent.TurnEnded -> event.changes.takeIf { it.isNotEmpty() }?.joinToString("; ", prefix = "  Cards changed: ") { changed ->
			val cards = counted("+", changed.gained) + counted("-", changed.lost) +
				changed.unseenGained.map { from -> "+a card" + (from?.let { " from ${name(it)}" } ?: "") } +
				changed.unseenLost.map { to -> "-a card" + (to?.let { " to ${name(it)}" } ?: "") }
			"${name(changed.player)} ${cards.joinToString(", ")}"
		}
		// A sealed interface inside a sealed interface: this one case is both of its kinds, and the `when` needs no more.
		is GameEvent.CardMove -> move(event)
		is GameEvent.Played ->
			"  ${name(event.player)} plays ${event.card}" + if (event.leftIn is SupplyPile) " from the Supply, leaving it there" else ""
		is GameEvent.LaterAbilityResolved ->
			"  ${name(event.player)} resolves ${event.card} ${if (event.eachTurn) "(each turn)" else "from last turn"}"
		is GameEvent.OngoingAbilityResolved -> "  ${name(event.player)} resolves ${event.card}"
		is GameEvent.MinusTokenChanged -> {
			val token = if (event.token == MinusToken.COIN) "-\$1 token" else "-1 Card token"
			"  ${name(event.player)}'s $token is ${if (event.on) "on" else "off"}"
		}
		is GameEvent.Bought ->
			"  ${name(event.player)} buys ${event.card}" + if (event.overpaid == Cost.ZERO) "" else ", overpaying ${event.overpaid}"
		is GameEvent.EventBought -> "  ${name(event.player)} buys the Event ${event.event}"
		is GameEvent.ProjectBought -> "  ${name(event.player)} buys the Project ${event.project}"
		is GameEvent.Given ->
			"  ${name(event.by)} cheats: ${event.card} ${if (event.onDeck) "onto" else "into"} ${name(event.to)}'s ${if (event.onDeck) "deck" else "hand"}"
		is GameEvent.EndedByCheat -> "  ${name(event.by)} cheats: the game ends with this turn"
		is GameEvent.PileTokenMoved -> "  ${name(event.player)} puts the ${event.token.label} on the ${event.pile} pile"
		is GameEvent.EstateTokenMoved -> "  ${name(event.player)} puts the Estate token on ${event.card}"
		is GameEvent.EmbargoTokenAdded ->
			"  ${name(event.player)} puts an Embargo token on the ${event.pile} pile (${event.total} there now)"
		is GameEvent.TradeRouteTokenMoved ->
			"  The Trade Route token on the ${event.pile} pile moves to the Trade Route mat (${event.total} there now)"
		is GameEvent.PirateShipTokenAdded ->
			"  ${name(event.player)} adds a Coin token to their Pirate Ship mat (${event.total} now)"
		is GameEvent.PhaseStarted -> when {
			event.returning -> "  ${name(event.player)} returns to the Action phase"
			else -> "  ${name(event.player)}: ${phase(event.phase)} phase"
		}
		is GameEvent.Drew -> "  ${name(event.player)} draws ${count(event.count, "card")}"
		is GameEvent.LookedAt -> "  ${name(event.player)} looks at ${count(event.count, "card")}"
		is GameEvent.BonusGiven -> "  ${name(event.player)} gets ${bonus(event.bonus, event.amount)}"
		is GameEvent.OptionsChosen -> "  ${name(event.player)} chooses: ${event.options.joinToString(" and ") { readable(it) { seat -> game.players[seat].name } }}"
		is GameEvent.CardNamed -> "  ${name(event.player)} names ${event.card}"
		is GameEvent.VpTokensTaken ->
			"  ${name(event.player)} takes ${count(event.amount, "VP token")}" +
				"${event.from?.let { " from the $it pile" }.orEmpty()}${event.landmark?.let { " from $it" }.orEmpty()} (${event.total} now)"
		is GameEvent.VpMoved ->
			"  ${name(event.player)} moves 1 VP token from the ${event.pile} pile to ${event.landmark} (${event.total} there now)"
		is GameEvent.BidMade -> "  ${name(event.player)} " + (event.amount?.let { "bids $it Debt" } ?: "passes")
		is GameEvent.TokensAdded -> {
			val tokens = if (event.token == CommonToken.VP) count(event.amount, "VP token") else "${event.amount} ${event.token.label}"
			"  ${name(event.player)} adds $tokens to the ${event.pile} pile (${event.total} there now)"
		}
		is GameEvent.CoffersTaken -> "  ${name(event.player)} takes ${event.amount} Coffers (${event.total} now)"
		is GameEvent.CoffersSpent -> "  ${name(event.player)} spends ${event.amount} Coffers for +\$${event.amount} (${event.left} left)"
		is GameEvent.VillagersTaken -> "  ${name(event.player)} takes ${event.amount} Villagers (${event.total} now)"
		is GameEvent.VillagersSpent -> "  ${name(event.player)} spends ${event.amount} Villagers for +${event.amount} Actions (${event.left} left)"
		is GameEvent.DebtTaken ->
			"  ${name(event.player)} takes ${event.amount} Debt${event.from?.let { " from the $it pile" }.orEmpty()} (${event.total} now)"
		is GameEvent.DebtPaidOff -> "  ${name(event.player)} pays off ${event.amount} Debt for \$${event.amount} (${event.left} left)"
		is GameEvent.Revealed -> when {
			!event.wholeHand -> "  ${name(event.player)} reveals ${event.cards.joinToString()}"
			event.cards.isEmpty() -> "  ${name(event.player)} reveals an empty hand"
			else -> "  ${name(event.player)} reveals their hand: ${event.cards.joinToString()}"
		}
		is GameEvent.DeckPutIntoDiscardPile ->
			"  ${name(event.player)} puts their deck (${count(event.count, "card")}) into their discard pile"
		is GameEvent.Shuffled ->
			"  ${name(event.player)} shuffles (${count(event.cardCount, "card")}" + (if (event.keptOnTop > 0) ", ${event.keptOnTop} kept on top" else "") + ")"
		is GameEvent.ExtraRoundStarted -> "The game would end: an extra round of turns, for ${event.players.joinToString(", ") { name(it) }}"
		is GameEvent.BoonTaken -> "  ${name(event.player)} takes ${event.boon}"
		is GameEvent.BoonReceived -> "  ${name(event.player)} receives ${event.boon}"
		is GameEvent.BoonDiscarded -> "  ${name(event.player)} discards ${event.boon}"
		is GameEvent.BoonsShuffled -> "  The Boons are shuffled (${count(event.count, "Boon")})"
		is GameEvent.HexTaken -> "  ${name(event.player)} takes ${event.hex}"
		is GameEvent.HexReceived -> "  ${name(event.player)} receives ${event.hex}"
		is GameEvent.HexDiscarded -> "  ${name(event.player)} discards ${event.hex}"
		is GameEvent.HexesShuffled -> "  The Hexes are shuffled (${event.count} Hex${if (event.count == 1) "" else "es"})"
		is GameEvent.StateTaken -> "  ${name(event.player)} takes ${event.state}" + (event.from?.let { " from ${name(it)}" } ?: "")
		is GameEvent.StateFlipped -> "  ${name(event.player)} flips ${event.state} over to ${event.to}"
		is GameEvent.StateReturned -> "  ${name(event.player)} returns ${event.state}"
		is GameEvent.ArtifactTaken -> "  ${name(event.player)} takes ${event.artifact}" + (event.from?.let { " from ${name(it)}" } ?: "")
	}

	/**
	 * A card moved: which, from where to where, and why, with how it went if that wasn't the plain
	 * way (onto the bottom of a deck, with others at once). `$card` is "Copper#12", the card and its
	 * id, as `toString` makes it; for the move of a card nobody saw ([GameEvent.UnseenMove], which
	 * the game never records) it's "a card".
	 */
	private fun move(move: GameEvent.CardMove): String? {
		if (move.reason == MoveReason.PLAY) return null
		val card = (move as? GameEvent.Moved)?.card?.toString() ?: "a card"
		val how = buildList {
			when (val placement = move.placement) {
				Placement.Top -> {}
				Placement.Bottom -> add("onto the bottom")
				is Placement.Under -> add("under ${placement.cardsAbove} cards")
			}
			if (move.fromBottom) add("from the bottom")
			if (move.together > 1) add("${move.together} at once")
		}
		val extra = if (how.isEmpty()) "" else " (${how.joinToString()})"
		return "  $card: ${zone(move.from)} -> ${zone(move.to)} [${move.reason}]$extra"
	}

	private fun name(player: PlayerId): String = game.player(player).name

	/** "Alice's hand", "the trash", "the Smithy pile": a zone by whose it is, and what it's called. */
	private fun zone(zone: Zone): String {
		val owner = zone.owner
		return when {
			owner == null -> if (zone is SupplyPile || zone is NonSupplyPile) "the ${zone.name} pile" else "the ${zone.name}"
			// Play's own name, "in play", doesn't read after a name.
			zone === game.player(owner).inPlay -> "${name(owner)}'s play"
			else -> "${name(owner)}'s ${zone.name}"
		}
	}

	private fun phase(phase: Phase): String = when (phase) {
		Phase.ACTION -> "Action"
		Phase.BUY -> "Buy"
		Phase.NIGHT -> "Night"
		Phase.CLEAN_UP -> "Clean-up"
	}

	/** "1 card", "5 cards". */
	private fun count(amount: Int, thing: String) = "$amount $thing${if (amount == 1) "" else "s"}"

	/** "+2 Actions", "+1 Buy", "+$3". */
	private fun bonus(bonus: Bonus, amount: Int): String = when (bonus) {
		Bonus.ACTIONS -> "+${count(amount, "Action")}"
		Bonus.BUYS -> "+${count(amount, "Buy")}"
		Bonus.COINS -> if (amount < 0) "-\$${-amount}" else "+\$$amount" // Souk takes $ away
		Bonus.CARDS -> "+${count(amount, "Card")}"
	}
}

/** What every line but a turn's heading starts with, before [LogLines.lineAt] marks it. */
private const val INDENT = "  "

/**
 * What a log line starts with to show where it is in the log's tree: ". " for each level it's under, nothing at the
 * top. "Alice plays Militia", ". Bob plays Caravan Guard", ". . Bob draws a card", ". Alice gets +$2".
 * The same as the Python client's (`events.tree_marks`).
 */
fun treeMarks(depth: Int): String = ". ".repeat(depth)
