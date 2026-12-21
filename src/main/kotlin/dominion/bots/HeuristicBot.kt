package dominion.bots

import dominion.cards.Altar
import dominion.cards.BlessedVillage
import dominion.cards.BorderGuard
import dominion.cards.Hideout
import dominion.cards.Lantern
import dominion.cards.Pixie
import dominion.cards.Priest
import dominion.cards.Research
import dominion.cards.Scepter
import dominion.cards.SinisterPlot
import dominion.cards.TheEarthsGift
import dominion.cards.TheFieldsGift
import dominion.cards.TheForestsGift
import dominion.cards.TheMountainsGift
import dominion.cards.TheRiversGift
import dominion.cards.TheSeasGift
import dominion.cards.TheSkysGift
import dominion.cards.TheSwampsGift
import dominion.cards.TheWindsGift
import dominion.game.OrderPurpose
import dominion.game.AmountChoice
import dominion.game.AttackReaction
import dominion.game.BidOption
import dominion.game.Boon
import dominion.game.BuyChoice
import dominion.game.Cost
import dominion.game.PaymentChoice
import dominion.game.Purchase
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Phase
import dominion.game.GainReaction
import dominion.cards.Apprentice
import dominion.cards.BagOfGold
import dominion.cards.Bank
import dominion.cards.Bishop
import dominion.cards.Amulet
import dominion.cards.CaravanGuard
import dominion.cards.Catacombs
import dominion.cards.CoinOfTheRealm
import dominion.cards.Duplicate
import dominion.cards.Guide
import dominion.cards.Teacher
import dominion.cards.Ratcatcher
import dominion.cards.RoyalCarriage
import dominion.cards.Transmogrify
import dominion.cards.Treasurer
import dominion.cards.WildHunt
import dominion.cards.WineMerchant
import dominion.cards.Miser
import dominion.cards.Storyteller
import dominion.cards.Clerk
import dominion.cards.Copper
import dominion.cards.Coronet
import dominion.cards.Courser
import dominion.cards.Crown
import dominion.cards.CrystalBall
import dominion.cards.Curse
import dominion.cards.CursedGold
import dominion.cards.DeathCart
import dominion.cards.DevilsWorkshop
import dominion.cards.Exorcist
import dominion.cards.FaithfulHound
import dominion.cards.Monastery
import dominion.cards.Demesne
import dominion.cards.Diadem
import dominion.cards.Develop
import dominion.cards.Doctor
import dominion.cards.GuardDog
import dominion.cards.HorseTraders
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Followers
import dominion.cards.Forager
import dominion.cards.Gold
import dominion.cards.GrandMarket
import dominion.cards.Graverobber
import dominion.cards.HornOfPlenty
import dominion.cards.Housecarl
import dominion.cards.Hovel
import dominion.cards.HugeTurnip
import dominion.cards.Investment
import dominion.cards.Jester
import dominion.cards.JunkDealer
import dominion.cards.Lurker
import dominion.cards.NativeVillage
import dominion.cards.Oracle
import dominion.cards.OvergrownEstate
import dominion.cards.PRIZES
import dominion.cards.PearlDiver
import dominion.cards.PirateShip
import dominion.cards.Princess
import dominion.cards.Province
import dominion.cards.REWARDS
import dominion.cards.Rats
import dominion.cards.Remake
import dominion.cards.Renown
import dominion.cards.Silver
import dominion.cards.SnowyVillage
import dominion.cards.Squire
import dominion.cards.Stonemason
import dominion.cards.Survivors
import dominion.cards.TradeRoute
import dominion.cards.Trader
import dominion.cards.Transmute
import dominion.cards.TreasureMap
import dominion.cards.TrustySteed
import dominion.cards.Tunnel
import dominion.cards.Urchin
import dominion.game.ActionCard
import dominion.game.Answer
import dominion.game.AnyCard
import dominion.game.Bonus
import dominion.game.CardChoice
import dominion.game.Card
import dominion.game.CommonToken
import dominion.game.CommonTokensOnPile
import dominion.game.Decider
import dominion.game.DebtPayment
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.NameFor
import dominion.game.GameEvent
import dominion.game.Offer
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.Player
import dominion.game.Purpose
import dominion.game.Step
import dominion.game.SupplyPile
import dominion.game.PileForToken
import dominion.game.EstateToken
import dominion.game.Playable
import dominion.game.PileToken
import dominion.game.PileTokens
import dominion.game.PlayerScope
import dominion.game.YesNoChoice
import dominion.game.GainLimit
import dominion.game.between
import dominion.game.differentlyNamedCount
import dominion.game.exactly
import dominion.game.actionSupplyPiles
import dominion.game.tokensOn

/**
 * A bot that plays by rules of thumb: one for each kind of choice, and [buyRules] for what to
 * buy or gain. It makes legal, mostly sensible choices, which is enough to play whole games
 * while the engine is being built. Every bot is this one with its own buy rules: by default
 * [BalancedBuyRules], money plus up to two of each Action the deck has room for (`--bot
 * balanced`); [BigMoneyBot] uses [BigMoneyBuyRules].
 */
class HeuristicBot(private val buyRules: BuyRules = BalancedBuyRules) : Decider {
	// The Decider's methods. Each answers its question, except that before buying, the bot may
	// spend Coffers first ([coffersForBuy]); the rules of thumb are in the functions they call.

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> {
		if (choice.purpose == Purpose.BUY) coffersForBuy(game, player, choice)?.let { return Answer.SpendCoffers(it) }
		return Answer.Chosen(pickCards(game, player, choice))
	}

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> =
		Answer.Chosen(pickOption(game, player, choice))

	override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int?> =
		Answer.Chosen(pickAmount(game, player, choice))

	override suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice): Answer<Cost> =
		Answer.Chosen(choice.subject?.let { overpayment(game, player, it, choice.most) } ?: Cost.ZERO)

	/**
	 * In a game with Events or Projects: a card as it buys any, unless [buyRules] would rather have a Project instead;
	 * and with no card worth buying, an Event or Project if [buyRules] wants one.
	 */
	override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> {
		val card = if (choice.cards.isEmpty()) null else {
			val asCards = CardChoice(choice.prompt, Purpose.BUY, choice.cards, 0, 1)
			coffersForBuy(game, player, asCards)?.let { return Answer.SpendCoffers(it) }
			pickCards(game, player, asCards).singleOrNull()
		}
		if (choice.projects.isNotEmpty()) {
			buyRules.projectToBuy(game, player, choice.projects, instead = card?.def)?.let { return Answer.Chosen(Purchase.OfProject(it)) }
		}
		if (card != null) return Answer.Chosen(Purchase.OfCard(card))
		buyRules.eventToBuy(game, player, choice.events)?.let { return Answer.Chosen(Purchase.OfEvent(it)) }
		return Answer.Chosen(null)
	}

	/**
	 * A yes/no question about a card, judged by what yes does to it: a card goes onto the deck if
	 * it's worth drawing next and is discarded if it isn't, is trashed only if it's junk, and is
	 * played or set aside always (Sailor, Vassal, Library: an Action it can't play now).
	 */
	override suspend fun confirm(game: Game, player: Player, choice: YesNoChoice): Answer<Boolean> =
		Answer.Chosen(when (choice.purpose) {
			Purpose.TOP_DECK -> worthTopDecking(game, player, choice.card)
			// Pixie: given up only for a Boon worth having twice, which it has just discarded.
			Purpose.TRASH if choice.card.def == Pixie -> game.boons?.discardTop in BOONS_WORTH_A_PIXIE
			Purpose.TRASH -> isJunk(game, player, choice.card.def) || surplus(game, player, choice.card.def) > 0
			// The top card of its deck (Jack of All Trades): discarded unless it's worth drawing.
			Purpose.DISCARD -> !worthTopDecking(game, player, choice.card)
			// A card just gained (Cargo Ship): kept for the next hand if it's worth drawing.
			Purpose.SET_ASIDE if choice.card !in player.hand -> worthTopDecking(game, player, choice.card)
			// Changeling: what it chose to gain is what it wants, not a Changeling.
			Purpose.EXCHANGE -> false
			else -> true
		})

	override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>> =
		Answer.Chosen(pickOptions(game, player, choice, count))

	override suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef> =
		Answer.Chosen(pickName(game, choice))

	override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>, purpose: OrderPurpose): Answer<List<Card>> =
		Answer.Chosen(cards.sortedByDescending { game.priceOf(it.def) })

	/** Whether buying [card] would leave $ enough to pay off the Debt in its cost straight away (none needs nothing). */
	private fun paysOffAtOnce(game: Game, card: CardDef): Boolean {
		val cost = game.costOf(card)
		return cost.debt == 0 || cost.debt <= (game.currentTurn?.coins ?: 0) - cost.coins
	}

	/**
	 * Before buying: how many Coffers to spend to afford a card it wants more than any it can
	 * afford already, or null to buy without spending. Just what that card needs, so the rest
	 * stay for later turns. But all of them once the game will end after this turn (the
	 * Provinces or enough piles are gone): then any left over are worth nothing.
	 */
	private fun coffersForBuy(game: Game, player: Player, choice: CardChoice): Int? {
		val spendable = game.coffersSpendableBy(player)
		val turn = game.currentTurn ?: return null
		if (spendable == 0) return null
		if (game.isOver) return spendable
		val bestNow = choice.options.maxOfOrNull { gainPriority(game, player, it.def) } ?: 0
		val target = game.supply.topCards.map { it.def }
			.filter { game.costOf(it).coins in turn.coins + 1..turn.coins + spendable }
			.filter { game.costOf(it).potions <= turn.potions && game.canBuy(player, it) }
			.maxByOrNull { gainPriority(game, player, it) } ?: return null
		if (gainPriority(game, player, target) <= maxOf(bestNow, 0)) return null
		return game.costOf(target).coins - turn.coins
	}

	private fun pickCards(game: Game, player: Player, choice: CardChoice): List<Card> {
		val options = choice.options
		val preferred: List<Card> = when (choice.purpose) {
			Purpose.PLAY -> when {
				// Treasures to play, but not a lone Action-Treasure in the Action phase (Crown), which is an Action there.
				options.all { game.isType(it, CardType.TREASURE) } &&
					(game.currentTurn?.phase == Phase.BUY || options.any { !game.isType(it, CardType.ACTION) }) -> {
					val playable = treasuresToPlay(game, player, options)
					// Only one may be played (Tiara, or the last Treasure in hand): the one that makes the most.
					// At most as many as it may play (Storyteller: 3).
					if (choice.max == 1) listOfNotNull(playable.maxByOrNull { game.baseCoinValueOf(it.def) ?: 0 }) else playable.take(choice.max)
				}
				options.all { game.zoneOf(it) is SupplyPile } -> // Band of Misfits
					listOfNotNull(options.maxByOrNull { supplyPlayPriority(game, player, it.def) })
				// Judged by what each plays: an Estate that's an Action (Inheritance), as the card it plays.
				else -> options.mapNotNull { card -> playedAs(game, player, card)?.let { card to it } }
					.filter { (_, played) -> worthPlaying(game, player, played) }
					.maxByOrNull { (_, played) -> playPriority(game, played) }
					.let { listOfNotNull(it?.first) }
			}
			// A Reward (Joust) or Prize (Tournament), or Tournament's Duchy instead.
			Purpose.GAIN if options.any { it.def in REWARDS || it.def in PRIZES } ->
				listOfNotNull(options.maxByOrNull { prizePriority(game, it.def) })
			// Gaining several at once (Thief): every one it wants, the best first.
			Purpose.GAIN if choice.max > 1 ->
				options.filter { gainPriority(game, player, it.def) > 0 }.sortedByDescending { gainPriority(game, player, it.def) }
			// A card with Debt in its cost only if it can pay the Debt off at once, so it never has
			// Debt stopping it from buying: Debt is $ it has to have, one way or the other.
			Purpose.BUY ->
				listOfNotNull(options.filter { gainPriority(game, player, it.def) > 0 && paysOffAtOnce(game, it.def) }.maxByOrNull { gainPriority(game, player, it.def) })
			// A copy of a card it has (Changeling, Mint): several only when it may (the copies of differently named cards an Event gives).
			Purpose.GAIN_COPY if choice.max > 1 ->
				options.filter { gainPriority(game, player, it.def) > 0 }.distinctBy { it.def }.sortedByDescending { gainPriority(game, player, it.def) }.take(choice.max)
			Purpose.GAIN, Purpose.GAIN_COPY ->
				listOfNotNull(options.filter { gainPriority(game, player, it.def) > 0 }.maxByOrNull { gainPriority(game, player, it.def) })
			// Death Cart: trash junk (a Ruins) for the $5 if there is some, else the Death Cart itself.
			Purpose.TRASH if options.any { it.def == DeathCart && it in player.inPlay } ->
				listOf(junkAndSurplus(game, player, options).firstOrNull() ?: options.first { it.def == DeathCart && it in player.inPlay })
			Purpose.TRASH -> when (val thenGain = choice.thenGain) {
				null -> junkAndSurplus(game, player, options)
				else -> bestTrade(game, player, choice, thenGain)
			}
			Purpose.DISCARD -> {
				val thenGain = choice.thenGain
				when {
					thenGain != null -> discardForGain(game, player, choice, thenGain)
					// In its own Buy phase an Action that isn't a Treasure too can't be played any more,
					// so it's as dead as a Victory card (Arena pays VP for one).
					else -> options.filter { game.isType(it, CardType.VICTORY) || it.def == Curse || isDeadInBuyPhase(game, player, it) }
				}
			}
			// From its discard pile, when it must (Herald's overpay): the best ones, to draw next.
			Purpose.TOP_DECK if choice.min > 0 && options.all { it in player.discard } -> options.sortedByDescending { game.priceOf(it.def) }
			// When it may put none back (Harbinger, Tiara's gains), only a card worth drawing next turn.
			Purpose.TOP_DECK -> {
				val worthIt = if (choice.min == 0) options.filter { worthTopDecking(game, player, it) } else options
				listOfNotNull(worthIt.maxByOrNull { game.priceOf(it.def) })
			}
			// Any number from the discard pile (Inn): every Action, to shuffle them back into the deck.
			Purpose.REVEAL if choice.max > 1 -> options
			Purpose.REVEAL -> listOfNotNull(options.maxByOrNull { game.typesOf(it).size }) // Courtier: more types, more choices
			Purpose.PASS -> listOfNotNull(options.minByOrNull { if (it.def == Curse) -1 else game.priceOf(it.def) })
			Purpose.GIVE -> listOfNotNull(options.minWithOrNull(compareBy({ gainPriority(game, player, it.def) }, { game.priceOf(it.def) })))
			// Crypt, from play: every Treasure better than Copper, for one more of them in each next hand.
			Purpose.SET_ASIDE if choice.max > 1 && options.all { it in player.inPlay } ->
				options.filter { (game.baseCoinValueOf(it.def) ?: 0) > 1 }
			Purpose.SET_ASIDE -> listOfNotNull(options.maxByOrNull { setAsidePriority(game, player, it.def) })
			// Inheritance: a card worth playing whenever an Estate turns up, a non-terminal above all.
			Purpose.INHERIT -> listOfNotNull(options.maxByOrNull { (if (it.def in NON_TERMINALS) 100 else 0) + it.def.printedCost.coins })
			Purpose.REMOVE_FROM_DECK -> listOfNotNull(options.maxByOrNull { removePriority(game, player, it.def) })
			// Ambassador: junk only, the worst first. With nothing to spare it must still reveal
			// one, and [fitToLimits] picks the cheapest.
			Purpose.RETURN_TO_SUPPLY -> options.filter { isJunk(game, player, it.def) }.sortedByDescending { returnPriority(it.def) }
			Purpose.TRASH_FOR_OPPONENT -> listOfNotNull(options.maxByOrNull { game.priceOf(it.def) })
			// Spy: they lose a card worth drawing; junk stays on top for them to draw. Advisor: the best one.
			Purpose.DISCARD_FOR_OPPONENT -> options.filterNot { game.isType(it, CardType.VICTORY) || it.def == Curse || it.def == Copper }
				.sortedByDescending { game.priceOf(it.def) }
			// Counting House: every Copper. Archive: one, the best, and junk and Victory cards last.
			Purpose.TAKE_INTO_HAND -> options.sortedByDescending {
				if (isJunk(game, player, it.def) || game.isType(it, CardType.VICTORY) && !game.isType(it, CardType.ACTION)) -1
				else game.priceOf(it.def)
			}
			// Annex: what it doesn't want to draw soon stays out of the deck.
			Purpose.LEAVE_IN_DISCARD -> options.filter {
				isJunk(game, player, it.def) || game.isType(it, CardType.VICTORY) && !game.isType(it, CardType.ACTION)
			}
			Purpose.EXCHANGE -> emptyList()
		}
		return fitToLimits(game, preferred, choice)
	}

	/**
	 * Each option carries the value the card chose it by, so for the cards the bot knows, it
	 * compares values: `CrystalBall.Choice.TRASH`, a Supply pile. For the rest it picks the option
	 * whose wording sounds best ([optionScore]), the crudest part of the bot. It says yes to
	 * everything except trashing its own cards (Mining Village).
	 */
	private fun pickOption(game: Game, player: Player, choice: OptionChoice): Int {
		if (choice.step is Step.React) return pickResponse(game, player, choice)
		val values = choice.options.map { it.value }
		val subject = choice.subject
		if (values == listOf(true, false)) return 0 // a plain yes/no, not about a card (Chancellor): yes
		// Pearl Diver: only a card worth drawing goes from the bottom to the top.
		if (PearlDiver.Choice.TOP in values && subject != null) {
			val worthDrawing = game.isType(subject, CardType.ACTION) ||
				game.isType(subject, CardType.TREASURE) && subject.def != Copper && subject.def != Curse
			return values.indexOf(if (worthDrawing) PearlDiver.Choice.TOP else PearlDiver.Choice.BOTTOM)
		}
		// Sinister Plot: draw once there are 2 tokens to take.
		if (SinisterPlot.Choice.REMOVE in values) {
			val tokens = player.extensions.get<SinisterPlot.Tokens>()?.count ?: 0
			return values.indexOf(if (tokens >= 2) SinisterPlot.Choice.REMOVE else SinisterPlot.Choice.ADD)
		}
		// Border Guard: Lantern first, then Horn.
		if (BorderGuard.Choice.LANTERN in values) {
			return values.indexOf(if (game.holderOf(Lantern) == player) BorderGuard.Choice.HORN else BorderGuard.Choice.LANTERN)
		}
		// Treasurer: a Treasure better than Copper from the trash; else trash a junk Treasure; else the Key.
		if (Treasurer.Choice.KEY in values) {
			val worthGaining = game.trash.any { game.isType(it, CardType.TREASURE) && it.def != Copper && !isJunk(game, player, it.def) }
			val junk = player.hand.any { game.isType(it, CardType.TREASURE) && isJunk(game, player, it.def) }
			val pick = when {
				worthGaining -> Treasurer.Choice.GAIN
				junk -> Treasurer.Choice.TRASH
				else -> Treasurer.Choice.KEY
			}
			return values.indexOf(pick)
		}
		// Scepter: replaying an Action costing $4 or more beats +$2.
		if (Scepter.Choice.REPLAY in values) {
			val replayable = game.currentTurn?.playedAndStillInPlay(player).orEmpty().filter { game.isType(it, CardType.ACTION) }
			val worthIt = replayable.any { game.priceOf(it.def) >= 4 }
			return values.indexOf(if (worthIt) Scepter.Choice.REPLAY else Scepter.Choice.COINS)
		}
		// Wild Hunt: the Estate once there are 3 VP or more on the pile to take with it, else the draw.
		if (WildHunt.Choice.ESTATE in values) {
			val vp = game.supply.homePileOf(WildHunt)?.extensions?.get<CommonTokensOnPile>()?.count(CommonToken.VP) ?: 0
			return values.indexOf(if (vp >= 3) WildHunt.Choice.ESTATE else WildHunt.Choice.DRAW)
		}
		// Doctor's overpay: trash junk, discard Victory cards, else put it back.
		if (Doctor.Choice.TRASH in values && subject != null) {
			val pick = when {
				isJunk(game, player, subject.def) -> Doctor.Choice.TRASH
				game.isType(subject, CardType.VICTORY) -> Doctor.Choice.DISCARD
				else -> Doctor.Choice.PUT_BACK
			}
			return values.indexOf(pick)
		}
		// Oracle: the revealed cards are discarded or put back together. Its own are put back if
		// they're all worth drawing; another player's, only if neither is.
		if (Oracle.Choice.DISCARD in values && subject != null) {
			val revealed = game.zoneOf(subject)?.toList() ?: listOf(subject)
			val own = game.zoneOf(subject)?.owner == player.id
			val putBack = if (own) revealed.all { worthTopDecking(game, player, it) } else revealed.none { worthTopDecking(game, player, it) }
			return values.indexOf(if (putBack) Oracle.Choice.PUT_BACK else Oracle.Choice.DISCARD)
		}
		// Catacombs: keep the cards it looked at if they're all worth drawing, else draw 3 others.
		if (Catacombs.Choice.TAKE in values && subject != null) {
			val keep = allWorthDrawing(game, subject)
			return values.indexOf(if (keep) Catacombs.Choice.TAKE else Catacombs.Choice.DISCARD)
		}
		// Survivors: put the two cards back if they're both worth drawing, else discard them.
		if (Survivors.Choice.PUT_BACK in values && subject != null) {
			val keep = allWorthDrawing(game, subject)
			return values.indexOf(if (keep) Survivors.Choice.PUT_BACK else Survivors.Choice.DISCARD)
		}
		// Amulet: trash junk from the hand if there is some, else the $1.
		if (Amulet.Choice.TRASH in values) {
			val junk = player.hand.any { isJunk(game, player, it.def) }
			return values.indexOf(if (junk) Amulet.Choice.TRASH else Amulet.Choice.COINS)
		}
		// Miser: stash Coppers until the mat has 2, then take the $ (and when there's no Copper to stash).
		if (Miser.Choice.COINS in values) {
			val onMat = player.tavernMat.count { it.def == Copper }
			val stash = onMat < 2 && Copper in player.hand
			return values.indexOf(if (stash) Miser.Choice.COPPER else Miser.Choice.COINS)
		}
		// Graverobber: take a card from the trash it would buy, else remodel an Action.
		if (Graverobber.Choice.GAIN in values) {
			val wanted = game.trash.any { (AnyCard costing between(3, 6)).matches(game, it) && gainPriority(game, player, it.def) > 0 }
			val canRemodel = player.hand.any { game.isType(it, CardType.ACTION) }
			return values.indexOf(if (wanted || !canRemodel) Graverobber.Choice.GAIN else Graverobber.Choice.REMODEL)
		}
		// Squire: +2 Actions only when they let it play more Actions; otherwise the Silver.
		if (Squire.Choice.SILVER in values) {
			return values.indexOf(if (actionScore(game, player) >= 6) Squire.Choice.ACTIONS else Squire.Choice.SILVER)
		}
		// Crystal Ball: trash junk, play what can be played, discard Victory cards, else put it back.
		if (CrystalBall.Choice.TRASH in values && subject != null) {
			val pick = when {
				isJunk(game, player, subject.def) -> CrystalBall.Choice.TRASH
				CrystalBall.Choice.PLAY in values -> CrystalBall.Choice.PLAY
				game.isType(subject, CardType.VICTORY) -> CrystalBall.Choice.DISCARD
				else -> CrystalBall.Choice.PUT_BACK
			}
			return values.indexOf(pick)
		}
		// Investment: cash it in for VP once that's worth losing a Treasure for, or near the end.
		if (Investment.Choice.VP in values) {
			return values.indexOf(if (cashesInInvestment(game, player)) Investment.Choice.VP else Investment.Choice.COINS)
		}
		// Jester: take a copy it would buy itself; otherwise the other player gets it, which helps them less.
		if (Jester.Choice.YOU_GAIN in values && subject != null) {
			val wantsIt = gainPriority(game, player, subject.def) > 0
			return values.indexOf(if (wantsIt) Jester.Choice.YOU_GAIN else Jester.Choice.THEY_GAIN)
		}
		// A pile for one of its Adventures tokens (Pathfinding, Teacher): the one it has most cards
		// from, which the token helps most, and among those the one it wants most to buy.
		if (values.all { it is PileForToken }) {
			fun score(pile: SupplyPile): Int {
				val owned = game.cardsOf(player).count { game.supply.homePileOf(it.def) === pile }
				val wanted = pile.top?.let { gainPriority(game, player, it.def) }?.coerceAtLeast(0) ?: 0
				return owned * 1000 + wanted
			}
			return values.indices.maxBy { score((values[it] as PileForToken).pile) }
		}
		// Teacher: which token to move. One not out yet, the best first; with all out, the +1 Card.
		if (values.all { it is PileToken }) {
			val tokens = player.extensions.get<PileTokens>()
			val next = TEACHER_TOKENS.firstOrNull { it in values && tokens?.pileOf(it) == null } ?: PileToken.PLUS_CARD
			return values.indexOf(next).coerceAtLeast(0)
		}
		// Embargo: the Curse pile, where a token can't hurt the bot. Embargoing well needs to
		// know what the others want.
		if (values.all { it is SupplyPile }) return values.indexOfFirst { (it as SupplyPile).name == Curse.name }.coerceAtLeast(0)
		val actionScore = actionScore(game, player)
		return values.indices.maxBy { optionScore(game, choice.options[it], actionScore, player) } // the first of any ties
	}

	/** A number for [choice], by what the numbers mean ([AmountChoice.meaning]); the least, for one it doesn't know. */
	private fun pickAmount(game: Game, player: Player, choice: AmountChoice): Int? {
		val range = choice.range
		val subject = choice.subject
		return when (choice.meaning(range.first)) {
			// Spending Coffers for a better gain (Butcher), each number the gain it allows: spend just
			// enough to gain the best card it wants (`maxBy` keeps the first of any that tie, the one
			// spending fewest), or none if there's no such card.
			is GainLimit -> {
				fun bestGain(limit: GainLimit): Int = game.supply.topCards
					.filter { subject != null && limit.allows(game, subject.def, it.def) }
					.maxOfOrNull { gainPriority(game, player, it.def) }?.coerceAtLeast(0) ?: 0
				range.maxBy { bestGain(choice.meaning(it) as GainLimit) }
			}
			// Paying off Debt: all it can, since $ left at the end of the turn is lost, and with Debt it can't buy.
			is DebtPayment -> range.last
			// Mountain Pass: +8 VP is worth a little more than a Duchy, so the least it may bid, up to 6 Debt.
			is BidOption -> range.firstOrNull { it <= MOST_BID } ?: if (choice.canPass) null else range.first
			else -> range.first
		}
	}

	/**
	 * How much to overpay for [card], up to [most]. Stonemason: the amount that gains 2 of the
	 * best Action it wants, if any. Anything else: all the $ left, but only on the last Buy, so
	 * that the other Buys keep theirs; never a Potion.
	 */
	private fun overpayment(game: Game, player: Player, card: Card, most: Cost): Cost {
		if (card.def == Stonemason) {
			fun bestAction(amount: Cost): Int = game.supply.topCards
				.filter { (ActionCard costing exactly(amount)).matches(game, it.def) }
				.maxOfOrNull { gainPriority(game, player, it.def) }?.coerceAtLeast(0) ?: 0
			val amounts = (0..most.potions).flatMap { potions -> (0..most.coins).map { coins -> Cost(coins, potions) } }
			return amounts.maxBy { bestAction(it) } // the first of any ties: none, if nothing's wanted
		}
		val lastBuy = (game.currentTurn?.buys ?: 1) <= 1
		return if (lastBuy) Cost(most.coins) else Cost.ZERO
	}

	/** The [count] best-sounding options, by the same scores as [pickOption]. */
	private fun pickOptions(game: Game, player: Player, choice: OptionChoice, count: Int): List<Int> {
		val actionScore = actionScore(game, player)
		return choice.options.indices.sortedByDescending { optionScore(game, choice.options[it], actionScore, player) }.take(count) // stable: ties keep card order
	}

	private fun optionScore(game: Game, option: Option, actionScore: Int, player: Player): Int {
		// Native Village: take the mat's cards back once there are a few, else keep stashing.
		if (option.value == NativeVillage.Choice.TAKE) {
			// `get`, not `getOrPut`: looking shouldn't make a mat. No mat yet means nothing on it.
			val onMat = player.extensions.get<NativeVillage.Mat>()?.cards?.size ?: 0
			return if (onMat >= 3) 7 else -1
		}
		// Pirate Ship: raid until the mat makes $3, then take the money.
		if (option.value == PirateShip.Choice.RAID) return if (player.extensions.getOrPut(PirateShip::Mat).tokens < 3) 5 else -1
		// Druid: the Boon it likes best.
		(option.value as? Boon)?.let { return boonScore(it) }
		// Blessed Village: a Boon of +Actions, +Buy, $ or cards is wasted outside its own Action phase, so it waits.
		if (option.value == BlessedVillage.Choice.NEXT_TURN) {
			val boon = game.boons?.inFrontOf(player)?.lastOrNull()
			val inOwnActionPhase = game.currentTurn?.let { it.player == player && it.phase == Phase.ACTION } == true
			return if (boon in BOONS_FOR_THE_ACTION_PHASE && !inOwnActionPhase) 2 else 0
		}
		if (option.value == BlessedVillage.Choice.NOW) return 1
		return labelScore(option.label, actionScore)
	}

	/** How much the bot likes receiving [boon], for Druid's choice: gains and money first. */
	private fun boonScore(boon: Boon): Int = when (boon) {
		TheMountainsGift -> 6
		TheFieldsGift, TheForestsGift -> 5
		TheSeasGift, TheRiversGift -> 4
		TheSkysGift, TheEarthsGift, TheSwampsGift -> 3
		else -> 1
	}

	/** How good an option sounds, from its wording ("+2 Actions", "Gain a Gold"). */
	private fun labelScore(option: String, actionScore: Int) = when {
		"Action" in option && "+" in option -> actionScore
		"Gold" in option -> 5
		"+$" in option -> 4
		"Card" in option && "+" in option -> 3
		"Buy" in option -> 1
		else -> 0
	}

	/**
	 * What an option giving +Actions is worth right now: the best choice when the bot is out of
	 * Actions with Action cards still to play (Pawn, Nobles); worthless once +Actions are being
	 * ignored (after Snowy Village); otherwise middling.
	 */
	private fun actionScore(game: Game, player: Player): Int {
		val turn = game.currentTurn?.takeIf { it.player == player } ?: return 2
		return when {
			turn.adjustBonus(Bonus.ACTIONS, 1) == 0 -> -1
			turn.actions == 0 && player.hand.any { game.isType(it, CardType.ACTION) } -> 6
			else -> 2
		}
	}

	/**
	 * The cards this player has revealed since the last card was played. Reacting to an Attack
	 * can go on as long as players like (Secret Chamber can be revealed again and again), so the
	 * bot reveals each Reaction once per Attack.
	 */
	private fun revealedSinceLastPlay(game: Game, player: Player): Set<Card> =
		game.log.asReversed()
			.takeWhile { it !is GameEvent.Played }
			.filterIsInstance<GameEvent.Revealed>()
			.filter { it.player == player.id }
			.flatMapTo(HashSet()) { it.cards }

	/**
	 * For its own top card (Wishing Well), the card it has most of in its deck: what it has that
	 * isn't in its hand, in play or in its discard pile. To block another player (War Chest,
	 * Contraband), what this bot would want most in their place; for a buy, only among the cards
	 * they could afford with their $ so far plus $1 per card in hand, a guess at their Treasures.
	 */
	private fun pickName(game: Game, choice: NameChoice): CardDef {
		val about = choice.about
		val named = when (choice.why) {
			NameFor.GUESS -> {
				val seen = (about.hand + about.inPlay + about.discard).toSet()
				game.cardsOf(about).filterNot { it in seen }.groupingBy { it.def }.eachCount().maxByOrNull { it.value }?.key
			}
			NameFor.BLOCK_GAIN -> choice.suggestions.maxByOrNull { gainPriority(game, about, it) }
			// Journeyman: what it would least like to draw, of what's still in its deck: the junk it has most of.
			// Doctor: the junk it has most of still in its deck.
			NameFor.TRASH -> {
				val seen = (about.hand + about.inPlay + about.discard).toSet()
				game.cardsOf(about).filterNot { it in seen }.filter { isJunk(game, about, it.def) }
					.groupingBy { it.def }.eachCount().maxByOrNull { it.value }?.key ?: Curse
			}
			NameFor.SKIP -> {
				val seen = (about.hand + about.inPlay + about.discard).toSet()
				game.cardsOf(about).filterNot { it in seen }
					.filter { isJunk(game, about, it.def) || it.def == Copper || isOnlyVictory(game, it.def) }
					.groupingBy { it.def }.eachCount().maxByOrNull { it.value }?.key ?: Copper
			}
			// Rebuild: the best Victory card it has, so the others are rebuilt into it.
			NameFor.SPARE -> game.cardsOf(about).filter { game.isType(it, CardType.VICTORY) }
				.maxByOrNull { game.priceOf(it.def) }?.def ?: Province
			NameFor.BLOCK_BUY -> {
				val budget = (game.currentTurn?.coins ?: 0) + about.hand.size + about.coffers
				choice.suggestions.filter { game.costOf(it).coins <= budget }.maxByOrNull { gainPriority(game, about, it) }
			}
		}
		return named ?: choice.suggestions.firstOrNull() ?: Copper
	}

	/**
	 * Trims to [CardChoice.max], or tops up to [CardChoice.min] with the cheapest remaining
	 * options. If choosing nothing is allowed ([CardChoice.optional]) and the bot doesn't like
	 * enough cards, it chooses nothing rather than topping up. Either way it skips a card that
	 * would break the choice's [CardChoice.rule] (a second Gold, for Pilgrimage).
	 */
	private fun fitToLimits(game: Game, preferred: List<Card>, choice: CardChoice): List<Card> {
		val chosen = mutableListOf<Card>()
		fun takeFrom(cards: List<Card>, upTo: Int) {
			for (card in cards) if (chosen.size < upTo && card !in chosen && choice.keepsRule(chosen + card)) chosen += card
		}
		takeFrom(preferred, choice.max)
		if (chosen.size < choice.min) {
			if (choice.optional) return emptyList()
			val rest = choice.options.filterNot { it in chosen }
			val fill = if (choice.purpose in TAKES_THE_BEST) {
				rest.sortedByDescending { game.priceOf(it.def) } // must gain something (or take it from another player): the best
			} else {
				rest.sortedBy { game.priceOf(it.def) } // must give something up: give up the least
			}
			takeFrom(fill, choice.min)
		}
		return chosen
	}

	/**
	 * Cards that give +Actions first, so there are Actions left for the rest; Snowy Village last
	 * of those, since every +Actions after it is ignored; then everything else. Within each
	 * group, the more expensive card first.
	 */
	private fun playPriority(game: Game, card: CardDef): Int {
		val group = when {
			// Night cards, played in their own phase: Devil's Workshop first, while it can still
			// gain a Gold; Monastery last, once the others have gained what they gain.
			card == DevilsWorkshop -> 200
			card == Monastery -> -100
			card == SnowyVillage -> 50
			// Last of the non-terminals: it pays the $ the hand has made for cards, so the
			// others come first, to draw more Treasures for it and leave Actions for what it draws.
			card == Storyteller -> 60
			card in NON_TERMINALS -> 100
			else -> 0
		}
		return group + game.priceOf(card)
	}

	/**
	 * Which Supply card to play without taking it (Band of Misfits). +Actions only help with an
	 * Action left in hand to spend them on; Throne Room needs one too. Otherwise the more
	 * expensive card, which is usually the stronger one. Lurker is never worth it: the bot can't
	 * tell which of its options helps.
	 */
	private fun supplyPlayPriority(game: Game, player: Player, card: CardDef): Int {
		val actionsInHand = player.hand.any { game.isType(it, CardType.ACTION) }
		return when {
			card == Lurker -> -100
			card in THRONE_ROOMS && !actionsInHand -> -50
			card in NON_TERMINALS && actionsInHand -> 100
			else -> 0
		} + worthOf(card.printedCost)
	}

	/**
	 * The order the bot plays its Treasures in, lowest first. `sortedBy` is stable: Treasures
	 * with the same number keep their order in hand.
	 *  - Treasures with abilities first: later ones reveal, draw or gain (Venture, Loan), and
	 *    what they find can then be played too.
	 *  - Then Silver, then the rest of the plain money (Copper and Gold, in hand order): under
	 *    Corsair the first Silver or Gold played is trashed, and a Silver is the cheaper loss.
	 *  - Treasures that count what was played before them (Bank, Horn of Plenty; later Fortune) last.
	 * A heuristic for now: see "Revisit: playing around Corsair" in IDEAS.md.
	 */
	private fun treasureOrder(card: CardDef): Int = when (card) {
		Silver -> 1
		Copper, Gold -> 2
		Bank, HornOfPlenty -> 4
		else -> 0
	}

	/**
	 * The Treasures to play now, in [treasureOrder]: all of them, except that Coppers stay in hand
	 * when that lets it buy a Grand Market it wants more than anything the Coppers would buy.
	 * The engine asks again until the bot plays nothing, and it holds the Coppers back each time.
	 * Investment stays in hand too unless it's worth playing ([investmentWorthPlaying]).
	 * The $ is counted as printed, so Treasures that do more than make $ (Venture, Bank) are guesses.
	 */
	private fun treasuresToPlay(game: Game, player: Player, options: List<Card>): List<Card> {
		val all = options
			.filter { it.def != Investment || investmentWorthPlaying(game, player) }
			.filter { it.def != CursedGold || cursedGoldWorthPlaying(game, player, options) }
			.sortedBy { treasureOrder(it.def) }
		val coppers = options.filter { it.def == Copper }
		return if (coppers.isNotEmpty() && holdsCoppersFor(game, player, options)) all - coppers.toSet() else all
	}

	/**
	 * Investment must trash a card from the hand, so like the Actions in [MUST_TRASH] it's worth
	 * playing only with junk to trash, or else to cash it in for VP.
	 */
	private fun investmentWorthPlaying(game: Game, player: Player): Boolean =
		hasJunkToTrash(game, player, Investment) || cashesInInvestment(game, player)

	/**
	 * Cursed Gold gains a Curse, so it's worth playing only if its $3 buys a card the bot wants more
	 * than any the rest of its money buys. Out of its own turn (no buying), it plays it.
	 */
	private fun cursedGoldWorthPlaying(game: Game, player: Player, treasures: List<Card>): Boolean {
		val turn = game.currentTurn?.takeIf { it.player == player } ?: return true
		val without = turn.coins + treasures.filter { it.def != CursedGold }.sumOf { game.baseCoinValueOf(it.def) ?: 0 }
		fun bestFor(coins: Int): Int = game.supply.topCards.map { it.def }
			.filter { game.costOf(it).coins <= coins && game.costOf(it).potions <= turn.potions && game.canBuy(player, it) }
			.maxOfOrNull { gainPriority(game, player, it) } ?: 0
		return bestFor(without + (game.baseCoinValueOf(CursedGold) ?: 0)) > bestFor(without)
	}

	/** Investment's VP are worth losing it for at 3 or more, or 1 or more near the end. */
	private fun cashesInInvestment(game: Game, player: Player): Boolean {
		val vp = player.hand.filter { game.isType(it, CardType.TREASURE) }.differentlyNamedCount()
		return vp >= 3 || vp >= 1 && nearEnd(game, 3)
	}

	private fun holdsCoppersFor(game: Game, player: Player, treasures: List<Card>): Boolean {
		val turn = game.currentTurn?.takeIf { it.player == player } ?: return false
		if (player.inPlay.any { it.def == Copper }) return false // too late
		val grandMarket = game.supply.topCards.firstOrNull { it.def == GrandMarket }?.def ?: return false
		val withoutCoppers = turn.coins + treasures.filter { it.def != Copper }.sumOf { game.baseCoinValueOf(it.def) ?: 0 }
		val withCoppers = withoutCoppers + treasures.count { it.def == Copper }
		if (game.costOf(grandMarket).coins > withoutCoppers) return false
		val bestOtherwise = game.supply.topCards
			.filter { it.def != grandMarket && game.costOf(it.def).coins <= withCoppers && game.canBuy(player, it.def) }
			.maxOfOrNull { gainPriority(game, player, it.def) } ?: 0
		return gainPriority(game, player, grandMarket) > bestOtherwise
	}

	/**
	 * For giving up a card to gain one, without losing it (Anvil's discard): its cheapest Treasure,
	 * if that makes at most $1 this turn and the gain is worth having. A bigger loss of $ now is
	 * worth more than a card costing $4.
	 */
	private fun discardForGain(game: Game, player: Player, choice: CardChoice, thenGain: GainLimit): List<Card> {
		val cheapest = choice.options.minByOrNull { game.baseCoinValueOf(it.def) ?: 0 } ?: return emptyList()
		if ((game.baseCoinValueOf(cheapest.def) ?: 0) > 1) return emptyList()
		val gain = game.supply.topCards
			.filter { thenGain.allows(game, cheapest.def, it.def) }
			.maxOfOrNull { gainPriority(game, player, it.def) } ?: 0
		return if (gain > 0) listOf(cheapest) else emptyList()
	}

	/**
	 * Treasure Map does nothing useful without a second one in hand. A card that must trash a card
	 * from the hand (Bishop, Trade Route, Apprentice) is worth it only with junk there to trash: otherwise it
	 * trashes the deck's money, and bots that always played one thinned their decks down to a few
	 * cards that could never buy a Province.
	 */
	/**
	 * The card playing [card] plays: itself, or for an Estate that's an Action now (Inheritance),
	 * the card with [player]'s Estate token; null if that's nothing (they have no Estate token).
	 */
	private fun playedAs(game: Game, player: Player, card: Card): CardDef? =
		if (card.def is Playable || !game.isType(card, CardType.ACTION)) card.def
		else player.extensions.get<EstateToken>()?.card?.def

	private fun worthPlaying(game: Game, player: Player, card: CardDef): Boolean = when (card) {
		TreasureMap -> player.hand.count { it.def == TreasureMap } >= 2
		// With no Action to play twice, it's better kept for the Buy phase, to play a Treasure twice.
		Crown -> player.hand.count { game.isType(it, CardType.ACTION) } >= 2
		in MUST_TRASH -> hasJunkToTrash(game, player, card)
		// It trashes only as many cards as were gained this turn.
		Monastery -> player.hand.any { isJunk(game, player, it.def) } && game.currentTurn?.gainedBy(player)?.isNotEmpty() == true
		else -> true
	}

	/** Whether the hand holds junk for [trasher] (in hand or not) to trash, other than [trasher] itself. */
	private fun hasJunkToTrash(game: Game, player: Player, trasher: CardDef): Boolean =
		player.hand.any { it.def != trasher && isJunk(game, player, it.def) }

	private fun gainPriority(game: Game, player: Player, card: CardDef) = buyRules.priority(game, player, card)

	/**
	 * What to take out of the deck for good, keeping it (Island): a Victory card first, since it
	 * keeps its VP; then a Curse; then other junk; otherwise the cheapest card.
	 */
	private fun removePriority(game: Game, player: Player, card: CardDef): Int = when {
		game.isType(card, CardType.VICTORY) && !game.isType(card, CardType.ACTION) -> 300
		card == Curse -> 200
		isJunk(game, player, card) -> 100
		else -> -game.priceOf(card)
	}

	/**
	 * Which Reward (Joust) or Prize (Tournament) to gain, or a Duchy (Tournament lets it gain one
	 * instead): the strongest first, by rough consensus; Demesne and Duchy only near the end, when
	 * their VP count.
	 */
	private fun prizePriority(game: Game, card: CardDef): Int = when (card) {
		Duchy -> if (nearEnd(game, 3)) 10 else 0
		Demesne -> if (nearEnd(game, 4)) 9 else 3
		Followers -> 8
		TrustySteed, Courser -> 7
		BagOfGold, HugeTurnip -> 6
		Coronet -> 5
		Diadem, Housecarl -> 4
		Princess, Renown -> 2
		else -> 1
	}

	/**
	 * What to set aside for next turn (Haven). Best is an Action there's no Action left to play
	 * this turn (the one it would play last); then a card that's no use either turn (Victory,
	 * Curse), which at least doesn't cost anything now; then the cheapest Treasure.
	 */
	private fun setAsidePriority(game: Game, player: Player, card: CardDef): Int {
		val actionsLeft = game.currentTurn?.takeIf { it.player == player }?.actions ?: 0
		val actionsInHand = player.hand.count { game.isType(it, CardType.ACTION) }
		return when {
			game.isType(card, CardType.ACTION) && actionsInHand > actionsLeft -> 300 - playPriority(game, card)
			game.isType(card, CardType.VICTORY) || card == Curse -> 100
			game.isType(card, CardType.TREASURE) -> 50 - (game.baseCoinValueOf(card) ?: 0)
			else -> 0
		}
	}

	/**
	 * For a trash that turns into a gain (Remodel, Upgrade, Mine): the card whose trade is best,
	 * if any trade helps. When the choice is compulsory, the least bad one, cheapest on a tie.
	 */
	private fun bestTrade(game: Game, player: Player, choice: CardChoice, thenGain: GainLimit): List<Card> {
		val best = choice.options.maxWithOrNull(
			compareBy<Card> { tradeValue(game, player, it.def, thenGain) }.thenByDescending { game.priceOf(it.def) },
		) ?: return emptyList()
		val helps = tradeValue(game, player, best.def, thenGain) > 0
		return if (helps || choice.min > 0) listOf(best) else emptyList()
	}

	/**
	 * What trading [card] by [thenGain] is worth: the best card it lets the bot gain, minus what
	 * [card] is worth keeping, both by [buyRules]. Junk is worth less than nothing to keep. So late
	 * on, Remodel turns Gold (50) into a Province (100); early, an Estate into a Silver or an Action.
	 */
	private fun tradeValue(game: Game, player: Player, card: CardDef, thenGain: GainLimit): Int {
		val gain = game.supply.topCards
			.filter { thenGain.allows(game, card, it.def) }
			.maxOfOrNull { gainPriority(game, player, it.def) } ?: 0
		val keep = if (isJunk(game, player, card)) JUNK_KEEP_VALUE else gainPriority(game, player, card)
		return gain - keep
	}

	/**
	 * Whether to use [source]'s response to an occurrence about [subject]:
	 *  - an Attack Reaction once per Attack (Secret Chamber could otherwise be revealed forever);
	 *  - Horse Traders whenever it can: a card and Horse Traders back next turn, for one fewer card
	 *    in hand now;
	 *  - the gained card's own ability ("when you gain this": Border Village) always;
	 *  - a Watchtower for a gained card it will want to trash (a Curse), or one worth drawing
	 *    next turn (Gold, an Action). Its next question, "trash it?", asks [isJunk] again;
	 *  - Tunnel always: a free Gold. It needs its own rule because when it's discarded along with
	 *    other cards (Militia), the choice is about all of them, so there's no single [subject];
	 *  - a Reserve card when calling it helps ([wantsToCall]).
	 * The engine stops offering a response that could no longer move the card, so these need
	 * no once-only rule.
	 */
	/**
	 * In a response window, the first response it wants ([wantsToRespond], by its card; one that isn't a card's, an
	 * Embargo token's, always), else none where it may choose none, else the first: when every response must happen,
	 * their order doesn't matter to it. Each option's value is its offer (null for "None").
	 */
	private fun pickResponse(game: Game, player: Player, choice: OptionChoice): Int {
		val values = choice.options.map { it.value }
		val wanted = values.indexOfFirst { offer ->
			offer is Offer && offer.response.source.let { it == null || wantsToRespond(game, player, it, choice.subject) }
		}
		return if (wanted >= 0) wanted else values.indexOf(null).takeIf { it >= 0 } ?: 0
	}

	private fun wantsToRespond(game: Game, player: Player, source: Card, subject: Card?): Boolean {
		if (source.def is AttackReaction) return source !in revealedSinceLastPlay(game, player)
		if (source.def == HorseTraders) return true
		// Clerk, Guard Dog and Caravan Guard: always worth playing. Faithful Hound: always worth having back in hand.
		if (source == subject || source.def == Tunnel || source.def == Clerk || source.def == GuardDog || source.def == CaravanGuard || source.def == FaithfulHound) return true
		// Urchin into a Mercenary, a terminal: only if the deck has room for one more.
		if (source.def == Urchin) return roomForAnotherTerminal(game, player)
		if (source.def in RESERVES) return wantsToCall(game, player, source.def, subject)
		val gained = subject ?: return false
		return when {
			source.def is GainReaction -> isJunk(game, player, gained.def) || worthTopDecking(game, player, gained)
			// Exchanging for a Silver: only junk, which a Silver beats.
			source.def == Trader -> isJunk(game, player, gained.def)
			else -> true
		}
	}

	/**
	 * Whether to call [reserve] from the Tavern mat now (Wine Merchant's is discarding it, which
	 * always helps: it comes back to be played again). [subject] is the card played (Coin of the
	 * Realm, Royal Carriage) or gained (Duplicate).
	 */
	private fun wantsToCall(game: Game, player: Player, reserve: CardDef, subject: Card?): Boolean = when (reserve) {
		// +2 Actions, only with no Action left and one in hand worth playing.
		CoinOfTheRealm -> (game.currentTurn?.actions ?: 1) == 0 && player.hand.any { game.isType(it, CardType.ACTION) && worthPlaying(game, player, it.def) }
		// Replaying is worth it for a card costing $4 or more; cheaper ones are kept for a better one.
		RoyalCarriage -> subject != null && game.priceOf(subject.def) >= 4
		Duplicate -> subject != null && subject.def != Copper && !isJunk(game, player, subject.def)
		// A new hand when this one has no Action and little money.
		Guide -> player.hand.none { game.isType(it, CardType.ACTION) } && player.hand.sumOf { game.baseCoinValueOf(it.def) ?: 0 } < 4
		Ratcatcher, Transmogrify -> hasJunkToTrash(game, player, reserve)
		// A token onto a pile without its tokens, if one of them has cards it owns for the token to help.
		Teacher -> PlayerScope(game, player).let { you ->
			you.actionSupplyPiles.any { pile -> you.tokensOn(pile).isEmpty() && game.cardsOf(player).any { game.supply.homePileOf(it.def) === pile } }
		}
		else -> true
	}

	/** Whether [card] is worth drawing next turn, rather than where it is: an Action or real money, not in hand. */
	private fun worthTopDecking(game: Game, player: Player, card: Card): Boolean =
		game.zoneOf(card) != player.hand &&
			((game.isType(card, CardType.TREASURE) && card.def != Copper) || game.isType(card, CardType.ACTION)) &&
			!isJunk(game, player, card.def)

	/** Which junk to return to the Supply first: what hurts most to keep, and to be given. */
	private fun returnPriority(card: CardDef): Int = when (card) {
		Curse -> 3
		Estate -> 2
		else -> 1
	}

	/** A Victory card that does nothing when it's drawn (Estate, Duchy; not Mill or Nobles). */
	private fun isOnlyVictory(game: Game, card: CardDef): Boolean =
		game.isType(card, CardType.VICTORY) && !game.isType(card, CardType.ACTION) && !game.isType(card, CardType.TREASURE)

	/**
	 * Of [options], what the bot is happy to trash: its junk, and copies of a card beyond the most
	 * its [buyRules] want ([surplus]: Big Money's second Chapel). Only that many copies, so it
	 * keeps the ones it wants. The filter counts down as it goes: `getOrPut` reads a card's
	 * count, making it the first time.
	 */
	private fun junkAndSurplus(game: Game, player: Player, options: List<Card>): List<Card> {
		val spare = mutableMapOf<CardDef, Int>()
		return options.filter { card ->
			if (isJunk(game, player, card.def)) return@filter true
			val left = spare.getOrPut(card.def) { surplus(game, player, card.def) }
			spare[card.def] = left - 1
			left > 0
		}
	}

	/** How many copies of [card] the player has beyond the most its [buyRules] want: 0 if none, or no limit. */
	private fun surplus(game: Game, player: Player, card: CardDef): Int {
		val most = buyRules.mostWanted(card) ?: return 0
		return maxOf(0, game.cardsOf(player).count { it.def == card } - most)
	}

	/**
	 * Whether the cards being looked at, [one] and those with it (Catacombs' 3, Survivors' 2), are
	 * all worth drawing: Actions, and Treasures better than Copper. Ruins are Actions, but junk.
	 */
	private fun allWorthDrawing(game: Game, one: Card): Boolean {
		val looked = game.zoneOf(one)?.toList() ?: listOf(one)
		return looked.all {
			game.isType(it, CardType.ACTION) && !game.isType(it, CardType.RUINS) ||
				game.isType(it, CardType.TREASURE) && it.def != Copper
		}
	}

	/** Cards the bot is happy to trash when it has the choice. */
	private fun isJunk(game: Game, player: Player, card: CardDef): Boolean = when (card) {
		Curse, Hovel, OvergrownEstate -> true
		Estate -> !nearEnd(game, 4)
		// Copper is only junk once there's better money to replace it. Without this check the bot
		// trashed every Copper it drew, and since it never buys Copper it could end up with no
		// money at all and never buy anything again.
		Copper -> betterMoney(player, game) >= MONEY_TO_KEEP
		else if game.isType(card, CardType.RUINS) -> true
		else -> false
	}

	/** Whether [card] is an Action in [player]'s hand in their own Buy phase that can't be played now: not a Treasure too (Crown). */
	private fun isDeadInBuyPhase(game: Game, player: Player, card: Card): Boolean {
		val turn = game.currentTurn ?: return false
		return turn.player == player && turn.phase == Phase.BUY && card in player.hand &&
			game.isType(card, CardType.ACTION) && !game.isType(card, CardType.TREASURE)
	}

	/** The $ the player's Treasures other than Copper (and Curse) make, as printed (Silver 2, Gold 3, Farm 2). */
	private fun betterMoney(player: Player, game: Game): Int =
		game.cardsOf(player).sumOf { card ->
			if (card.def == Copper || card.def == Curse) 0 else game.baseCoinValueOf(card.def) ?: 0
		}

	private companion object {
		/** Choices where, made to choose more than it likes, the bot takes the most expensive card rather than the cheapest. */
		val TAKES_THE_BEST = setOf(Purpose.GAIN, Purpose.GAIN_COPY, Purpose.BUY, Purpose.DISCARD_FOR_OPPONENT, Purpose.TRASH_FOR_OPPONENT)

		/** Actions that must trash a card from the hand, if there's one. */
		/** The Reserve cards that can be called (or, Wine Merchant, discarded from the mat). */
		val RESERVES: Set<CardDef> = setOf(CoinOfTheRealm, RoyalCarriage, Duplicate, Guide, Ratcatcher, Transmogrify, WineMerchant, Teacher)

		/** The tokens Teacher moves, in the order the bot puts them out. */
		val TEACHER_TOKENS: List<PileToken> = listOf(PileToken.PLUS_CARD, PileToken.PLUS_ACTION, PileToken.PLUS_COIN, PileToken.PLUS_BUY)

		/** The Boons Pixie trashes itself to receive twice: two Silvers, or twice the money. */
		val BOONS_WORTH_A_PIXIE: Set<Boon> = setOf(TheMountainsGift, TheFieldsGift, TheForestsGift)

		/** The Boons that are worth more received in the bot's own Action phase than in its Buy phase. */
		val BOONS_FOR_THE_ACTION_PHASE: Set<Boon> = setOf(TheFieldsGift, TheForestsGift, TheSeasGift, TheWindsGift)

		val MUST_TRASH: Set<CardDef> = setOf(Bishop, TradeRoute, Apprentice, Transmute, Develop, Trader, Altar, Forager, JunkDealer, Rats, Exorcist, Remake, Hideout, Priest, Research)

		/** Enough non-Copper money to trash Coppers: two Golds, or three Silvers. */
		const val MONEY_TO_KEEP = 6

		/** What keeping a junk card is worth in a trade: less than nothing, so trashing it alone helps. */
		const val JUNK_KEEP_VALUE = -5

		/** The most Debt it bids for Mountain Pass's +8 VP. */
		const val MOST_BID = 6
	}
}
