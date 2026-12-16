package dominion.remote

import dominion.cards.Colony
import dominion.cards.Province
import dominion.cli.inEffect
import dominion.cli.pileSummaryOf
import dominion.cli.pileTokenNotes
import dominion.cli.resultLines
import dominion.cli.summaryOf
import dominion.game.Bonus
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.Cost
import dominion.game.Deck
import dominion.game.FaceDownMat
import dominion.game.FaceDownZone
import dominion.game.FaceUpZone
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.KingdomCard
import dominion.game.LookingAtZone
import dominion.game.NonSupplyPile
import dominion.game.Phase
import dominion.game.Placement
import dominion.game.PlayerId
import dominion.game.PlayerMat
import dominion.game.Sight
import dominion.game.SupplyPile
import dominion.game.Visibility
import dominion.game.Zone
import dominion.game.differentlyNamedCount

/*
 * Turning the game's own objects into messages' plain values: what a player may know of them,
 * and nothing that points back at the game.
 */

internal fun seenCard(card: Card) = SeenCard(card.id, card.def.name)

internal fun costInfo(cost: Cost) = CostInfo(cost.coins, cost.potions, cost.debt)

/** What [def] costs now: $, Potions and Debt. */
internal fun costNow(game: Game, def: CardDef): CostInfo = costInfo(game.costOf(def))

internal fun zoneRef(game: Game, zone: Zone): ZoneRef {
	// `?.let` gives the owner's Player, or null for a zone no one owns.
	val owner = zone.owner?.let(game::player)
	val kind = when {
		zone is SupplyPile -> ZoneKind.SUPPLY
		zone is NonSupplyPile -> ZoneKind.PILE
		zone === game.trash -> ZoneKind.TRASH
		zone is Deck -> ZoneKind.DECK
		zone === owner?.hand -> ZoneKind.HAND
		zone === owner?.discard -> ZoneKind.DISCARD
		zone === owner?.inPlay -> ZoneKind.PLAY
		zone is PlayerMat || zone is FaceDownMat -> ZoneKind.MAT
		isMomentary(game, zone) -> ZoneKind.MOMENTARY
		else -> ZoneKind.SET_ASIDE
	}
	return ZoneRef(kind, zone.name, zone.owner?.index, faceDown = zone is FaceDownZone)
}

/**
 * The first message to the player in seat [you]: who's playing, and every card in the game. It's
 * sent again on a resume, which can be partway through a turn, so the cards are described as they
 * are all game ([CardInfo]), not as this turn has them (Bridge, Inheritance).
 */
internal fun welcome(game: Game, you: PlayerId, cheats: Boolean = false, bots: List<Int> = emptyList(), undo: UndoRule = UndoRule.FREE) = ServerMessage.Welcome(
	protocol = PROTOCOL_VERSION,
	you = you.index,
	players = game.players.map { it.name },
	kingdom = game.kingdom.map { it.name },
	extraPiles = game.extraPiles.entries.associate { (rule, card) -> rule.name to card.name },
	colonies = game.usesColonies,
	shelters = game.usesShelters,
	cards = game.cardsInGame.map {
		CardInfo(it.name, costInfo(it.printedCost), game.lastingTypesOf(it).map { type -> "$type" }, markup(summaryOf(it)))
	},
	piles = game.kingdom.filter { it !is KingdomCard }.map { pile ->
		CardInfo(pile.name, costInfo(pile.printedCost), pile.types.map { "$it" }, markup(pileSummaryOf(pile)))
	},
	events = game.events.map { CardInfo(it.name, costInfo(it.cost), listOf("Event"), markup(summaryOf(it))) },
	landmarks = game.landmarks.map { CardInfo(it.name, null, listOf("Landmark"), markup(summaryOf(it))) },
	cheats = cheats,
	bots = bots,
	undo = undo,
)

/** The last message to the player in seat [you]: the result, as they'd read it in the console. */
internal fun gameOver(game: Game, you: PlayerId) =
	ServerMessage.GameOver(resultLines(game, viewer = game.player(you)).map(::markup), game.players.map(game::score))

/** An event, as [Sight.see] gave it for one player, as data. */
/**
 * The names of the game's cards (and kingdom piles, like Knights) that [texts] mention, each once, in
 * the order they first come up: so a client can color them (a prompt's, an option's), without
 * having to look through the words for names itself. A name counts only as a whole word:
 * "Gold" is in "Gain a Gold" but not in "Goldsmith", and the longest name wins ("Sir Michael", not "Sir").
 *
 * `Regex` is Java's `Pattern`. `joinToString("|")` makes the alternation "Smithy|Copper|…"; `(?<!\w)` and
 * `(?!\w)` are look-behind and look-ahead, which check for a word character without using it up.
 */
internal fun cardsMentioned(game: Game, texts: List<String>): List<String> {
	val names = (game.cardsInGame.map { it.name } + game.kingdom.map { it.name }).distinct().sortedByDescending { it.length }
	if (names.isEmpty()) return emptyList()
	val pattern = Regex(names.joinToString("|", prefix = "(?<!\\w)(?:", postfix = ")(?!\\w)") { Regex.escape(it) })
	// flatMap: each text gives a list of matches, joined into one list. `.value` is the matched text.
	return texts.flatMap { text -> pattern.findAll(text).map { it.value }.toList() }.distinct()
}

internal fun eventData(game: Game, event: GameEvent): EventData = when (event) {
	is GameEvent.TurnStarted -> EventData.TurnStarted(event.player.index, event.turnNumber, event.extra, event.controlledBy?.index)
	is GameEvent.CardMove -> {
		val placement = event.placement
		EventData.Move(
			card = (event as? GameEvent.Moved)?.card?.let(::seenCard),
			from = zoneRef(game, event.from),
			to = zoneRef(game, event.to),
			reason = event.reason.name,
			placement = when (placement) {
				Placement.Top -> "top"
				Placement.Bottom -> "bottom"
				is Placement.Under -> "under"
			},
			cardsAbove = (placement as? Placement.Under)?.cardsAbove,
			fromBottom = event.fromBottom,
			together = event.together,
			fromTop = event.fromTop,
		)
	}
	is GameEvent.Played -> EventData.Played(event.player.index, seenCard(event.card), event.leftIn?.let { zoneRef(game, it) })
	is GameEvent.LaterAbilityResolved -> EventData.LaterAbilityResolved(event.player.index, seenCard(event.card), event.eachTurn)
	is GameEvent.OngoingAbilityResolved -> EventData.OngoingAbilityResolved(event.player.index, seenCard(event.card))
	is GameEvent.MinusTokenChanged -> EventData.MinusTokenChanged(event.player.index, event.token.name, event.on)
	is GameEvent.Bought ->
		EventData.Bought(event.player.index, event.card.name, event.overpaid.takeUnless { it == Cost.ZERO }?.let(::costInfo))
	is GameEvent.EventBought -> EventData.EventBought(event.player.index, event.event.name)
	is GameEvent.Given -> EventData.Given(event.by.index, event.to.index, event.card.name, event.onDeck)
	is GameEvent.PileTokenMoved -> EventData.PileTokenMoved(event.player.index, event.token.name, event.pile, event.token.label)
	is GameEvent.EstateTokenMoved -> EventData.EstateTokenMoved(event.player.index, event.card.name)
	is GameEvent.EmbargoTokenAdded -> EventData.EmbargoTokenAdded(event.player.index, event.pile, event.total)
	is GameEvent.TradeRouteTokenMoved -> EventData.TradeRouteTokenMoved(event.pile, event.total)
	is GameEvent.PirateShipTokenAdded -> EventData.PirateShipTokenAdded(event.player.index, event.total)
	is GameEvent.PhaseStarted -> EventData.PhaseStarted(
		event.player.index,
		when (event.phase) {
			Phase.ACTION -> "action"
			Phase.BUY -> "buy"
			Phase.CLEAN_UP -> "cleanUp"
		},
		event.returning,
	)
	is GameEvent.Drew -> EventData.Drew(event.player.index, event.count)
	is GameEvent.LookedAt -> EventData.LookedAt(event.player.index, event.count)
	is GameEvent.BonusGiven -> EventData.BonusGiven(event.player.index, event.bonus.name.lowercase(), event.amount)
	is GameEvent.OptionsChosen -> EventData.OptionsChosen(event.player.index, event.options.map(::markup), cardsMentioned(game, event.options))
	is GameEvent.CardNamed -> EventData.CardNamed(event.player.index, event.card.name)
	is GameEvent.VpTokensTaken -> EventData.VpTokensTaken(event.player.index, event.amount, event.total, event.from, event.landmark)
	is GameEvent.VpMoved -> EventData.VpMoved(event.player.index, event.pile, event.landmark, event.total)
	is GameEvent.BidMade -> EventData.BidMade(event.player.index, event.amount)
	is GameEvent.TokensAdded -> EventData.TokensAdded(event.player.index, event.token.label, event.amount, event.pile, event.total)
	is GameEvent.CoffersTaken -> EventData.CoffersTaken(event.player.index, event.amount, event.total)
	is GameEvent.CoffersSpent -> EventData.CoffersSpent(event.player.index, event.amount, event.left)
	is GameEvent.DebtTaken -> EventData.DebtTaken(event.player.index, event.amount, event.total, event.from)
	is GameEvent.DebtPaidOff -> EventData.DebtPaidOff(event.player.index, event.amount, event.left)
	is GameEvent.Revealed -> EventData.Revealed(event.player.index, event.cards.map(::seenCard), event.wholeHand)
	is GameEvent.DeckPutIntoDiscardPile -> EventData.DeckPutIntoDiscardPile(event.player.index, event.count)
	is GameEvent.Shuffled -> EventData.Shuffled(event.player.index, event.cardCount)
}

/**
 * The table as [sight]'s viewer sees it now. Which cards they see in each zone is [Sight.seesInto],
 * the same rule the log follows, so the two can't disagree; how many cards a zone holds is open,
 * except for a deck's and a discard pile's, which only their owner is told.
 */
internal fun playerView(game: Game, sight: Sight): PlayerView {
	val viewer = game.player(checkNotNull(sight.viewer) { "A view is for a player" })
	val turn = game.currentTurn
	return PlayerView(
		you = viewer.id.index,
		turn = turn?.let {
			// What +1 Action would give now: nothing, after Snowy Village.
			val actionsIgnored = it.adjustBonus(Bonus.ACTIONS, 1) == 0
			TurnInfo(it.player.id.index, it.number, it.phase.name, it.actions, it.buys, it.coins, it.potions, actionsIgnored)
		},
		players = game.players.map { player ->
			val own = player == viewer
			// Mats, cards set aside, and cards out for the moment (looked at, revealed).
			val others = game.cardsOf(player).mapNotNull(game::zoneOf).distinct()
				.filter { it is PlayerMat || it is FaceDownZone || it is FaceUpZone || isMomentary(game, it) }
				.sortedBy { it.name }
			PlayerInfo(
				seat = player.id.index,
				name = player.name,
				handSize = player.hand.size,
				hand = player.hand.takeIf(sight::seesInto)?.map(::seenCard),
				deckSize = player.deck.size.takeIf { own },
				discardSize = player.discard.size.takeIf { own },
				cards = game.cardsOf(player).map { it.def.name }.takeIf { own },
				discardTop = player.discard.top?.let(::seenCard),
				inPlay = player.inPlay.map(::seenCard),
				zones = others.map { zone ->
					ZoneInfo(zoneRef(game, zone), zone.size, zone.takeIf(sight::seesInto)?.map(::seenCard), faceDown = zone is FaceDownZone)
				},
				vpTokens = player.vpTokens,
				coffers = player.coffers,
				score = game.score(player),
				debt = player.debt,
				tokens = player.extensions.shown().map(::markup),
			)
		},
		supply = game.supply.piles.map { pile ->
			val info = pileInfo(game, pile, pile.extensions.shown() + pileTokenNotes(game, pile) + game.extraPileRulesOf(pile).map { it.name })
			// A pile of different cards that may be looked through (Castles) says what's in it.
			val open = pile.visibility == Visibility.EVERYONE && pile.differentlyNamedCount() > 1
			if (open) info.copy(cards = namesTopFirst(pile)) else info
		},
		otherPiles = game.pilesOutsideSupply.map { pile ->
			pileInfo(game, pile, game.extraPileRulesOf(pile).map { it.name } + "not in the Supply").copy(cards = namesTopFirst(pile))
		},
		trash = game.trash.map(::seenCard),
		shared = game.extensions.shown().map(::markup),
		inEffect = inEffect(game, viewer).map(::markup),
		gameEnd = GameEndInfo(
			provincesLeft = game.supply.pileNamed(Province.name)?.size ?: 0,
			coloniesLeft = game.supply.pileNamed(Colony.name)?.size,
			emptyPiles = game.supply.emptyPileCount,
			emptyPilesToEnd = game.emptyPilesToEnd,
		),
		typesNow = typesNow(game),
		landmarkVp = game.landmarks.associate { it.name to game.vpOn(it) },
	)
}

/** The cards whose types right now aren't what the welcome said ([PlayerView.typesNow]), with their types now. */
private fun typesNow(game: Game): Map<String, List<String>> =
	game.cardsInGame
		.filter { game.typesOf(it) != game.lastingTypesOf(it) }
		.associate { def -> def.name to game.typesOf(def).map { "$it" } }

/** The names of [pile]'s cards, the top one first: a zone lists its cards from the bottom. */
private fun namesTopFirst(pile: Zone): List<String> = pile.reversed().map { it.def.name }

private fun pileInfo(game: Game, pile: Zone, notes: List<String>): PileInfo {
	val top = pile.top
	val types = when (pile) {
		is SupplyPile -> pile.types
		is NonSupplyPile -> pile.types
		else -> null
	}
	return PileInfo(pile.name, top?.let(::seenCard), top?.let { costNow(game, it.def) }, pile.size, notes.map(::markup), types = types?.map { "$it" })
}

/**
 * Whether [zone] holds cards an effect has taken out of a player's usual zones for a moment,
 * while it decides what to do with them: cards being looked at, revealed, or set aside (Library).
 * Not a mat, nor cards set aside for longer (Haven, Blockade), which are zones of their own kinds.
 */
internal fun isMomentary(game: Game, zone: Zone): Boolean {
	val owner = zone.owner?.let(game::player) ?: return false
	// `::class` is the zone's own class, which for a plain Zone is exactly Zone, not a subclass.
	return zone is LookingAtZone || zone::class == Zone::class && zone !== owner.hand && zone !== owner.discard
}
