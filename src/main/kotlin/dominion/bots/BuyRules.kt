package dominion.bots

import dominion.cards.Academy
import dominion.cards.Altar
import dominion.cards.Barracks
import dominion.cards.Canal
import dominion.cards.Cathedral
import dominion.cards.Cemetery
import dominion.cards.Changeling
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Cost
import dominion.game.Event
import dominion.game.PileToken
import dominion.game.PileTokens
import dominion.cards.Alms
import dominion.cards.Citadel
import dominion.cards.CityGate
import dominion.cards.Expedition
import dominion.cards.Exploration
import dominion.cards.Fair
import dominion.cards.Ferry
import dominion.cards.Fleet
import dominion.cards.Fortune
import dominion.cards.Guildhall
import dominion.cards.Inheritance
import dominion.cards.Innovation
import dominion.cards.LostArts
import dominion.cards.Pageant
import dominion.cards.Pathfinding
import dominion.cards.Piazza
import dominion.cards.Plan
import dominion.cards.Plunder
import dominion.cards.Rocks
import dominion.cards.Scepter
import dominion.cards.Seaway
import dominion.cards.Sewers
import dominion.cards.SinisterPlot
import dominion.cards.Training
import dominion.game.KingdomPile
import dominion.cards.Anvil
import dominion.cards.Bandit
import dominion.cards.Bank
import dominion.cards.Bridge
import dominion.cards.Catacombs
import dominion.cards.Chapel
import dominion.cards.Charlatan
import dominion.cards.Clerk
import dominion.cards.Colony
import dominion.cards.Copper
import dominion.cards.Collection
import dominion.cards.Contraband
import dominion.cards.Corsair
import dominion.cards.CouncilRoom
import dominion.cards.Counterfeit
import dominion.cards.Courtier
import dominion.cards.CrystalBall
import dominion.cards.Cultist
import dominion.cards.Curse
import dominion.cards.Cutpurse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Footpad
import dominion.cards.Gold
import dominion.cards.Hoard
import dominion.cards.Idol
import dominion.cards.Investment
import dominion.cards.JackOfAllTrades
import dominion.cards.Jester
import dominion.cards.Journeyman
import dominion.cards.Knights
import dominion.cards.Library
import dominion.cards.Lookout
import dominion.cards.Lurker
import dominion.cards.Magnate
import dominion.cards.Marauder
import dominion.cards.Margrave
import dominion.cards.MerchantGuild
import dominion.cards.MerchantShip
import dominion.cards.Militia
import dominion.cards.Mine
import dominion.cards.Mint
import dominion.cards.Monument
import dominion.cards.Outpost
import dominion.cards.Pirate
import dominion.cards.Platinum
import dominion.cards.Possession
import dominion.cards.Potion
import dominion.cards.Province
import dominion.cards.Rabble
import dominion.cards.Remake
import dominion.cards.TreasureMap
import dominion.cards.Spices
import dominion.cards.Rats
import dominion.cards.Rebuild
import dominion.cards.RoyalSeal
import dominion.cards.Scavenger
import dominion.cards.SeaWitch
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.Soothsayer
import dominion.cards.Talisman
import dominion.cards.Tiara
import dominion.cards.Torturer
import dominion.cards.Vault
import dominion.cards.Venture
import dominion.cards.WarChest
import dominion.cards.Wharf
import dominion.cards.Witch
import dominion.cards.WishingWell
import dominion.cards.YoungWitch
import dominion.game.Game
import dominion.game.Player
import dominion.game.Project

/**
 * What a bot wants to gain. [HeuristicBot] makes every other decision itself and asks these rules
 * only which card to buy or gain (and, for Masquerade, which card it minds losing least).
 */
interface BuyRules {
	/** How much [player] wants [card] right now: 0 or less means not at all, higher means more. */
	fun priority(game: Game, player: Player, card: CardDef): Int

	/**
	 * The most copies of [card] these rules want in a deck, if there's a limit (Big Money: one
	 * Chapel); null for none. Copies beyond it, which came some other way (another player's
	 * Jester), are worth trashing.
	 */
	fun mostWanted(card: CardDef): Int? = null

	/** Which of [events] to buy, asked only when no card is worth buying; null for none (Big Money never does). */
	fun eventToBuy(game: Game, player: Player, events: List<Event>): Event? = null

	/**
	 * Which of [projects] to buy instead of [instead], the card it would buy otherwise (null when no card is worth
	 * buying); null for none (Big Money never does).
	 */
	fun projectToBuy(game: Game, player: Player, projects: List<Project>, instead: CardDef?): Project? = null
}

internal fun provincesLeft(game: Game) = game.supply.pileNamed(Province.name)?.size ?: 0

/** The Colonies left, or null in a game without them. */
internal fun coloniesLeft(game: Game): Int? = game.supply.pileNamed(Colony.name)?.size

/**
 * Whether the game is near its end by the piles that end it: [n] or fewer Provinces left, or
 * Colonies in a game with them. (Empty piles don't count here.)
 */
internal fun nearEnd(game: Game, n: Int): Boolean = provincesLeft(game) <= n || (coloniesLeft(game) ?: Int.MAX_VALUE) <= n

/**
 * Whether Province is worth less than usual right now: in a game with Colonies, until the end is
 * near, money (Gold, Platinum) toward Colonies is better than an early Province.
 */
private fun provinceWaits(game: Game): Boolean = coloniesLeft(game) != null && !nearEnd(game, 4)

/**
 * Whether [player]'s Treasures make under $3 in all, as printed: too little to count on buying
 * even a Silver. The bots otherwise never want Copper; this is a safety net for a deck that has
 * trashed or lost its money (Lookout, Bandit, Swindler), so it can climb back. Copper gets the
 * lowest priority that's still a yes, so it's bought only when nothing else is, and only until
 * the deck makes $3 again.
 */
internal fun needsCopper(game: Game, player: Player): Boolean =
	game.cardsOf(player).sumOf { game.baseCoinValueOf(it.def) ?: 0 } < MONEY_WITHOUT_COPPER

/** See [needsCopper]. */
internal const val MONEY_WITHOUT_COPPER = 3

/**
 * Whether [player] has no Potion yet, and the Supply has a card with a Potion in its cost that
 * [wants] picks out: the first Potion is what makes those cards buyable. One is enough for bots
 * that buy few of them.
 */
internal fun wantsFirstPotion(game: Game, player: Player, wants: (CardDef) -> Boolean): Boolean =
	game.cardsOf(player).none { it.def == Potion } && game.supply.topCards.any { game.costOf(it.def).potions > 0 && wants(it.def) }

/** What a Potion in a card's cost is worth in $, for valuing it against other cards. */
private const val POTION_WORTH = 2

/**
 * What [cost] comes to in $, as one number a bot can compare cards by: a Potion counts as $2,
 * about what it's worth (Familiar, $3P, is valued like a $5), and each Debt as $1, which is what
 * paying it off takes.
 */
internal fun worthOf(cost: Cost): Int = cost.coins + POTION_WORTH * cost.potions + cost.debt

/** What [card] costs now, as one number: see [worthOf]. For ordering cards, dearest or cheapest first. */
internal fun Game.priceOf(card: CardDef): Int = worthOf(costOf(card))

/**
 * Money and Victory cards, plus up to two copies of any Action costing $3+ that the deck has
 * room for (see [fitsDeck]).
 */
object BalancedBuyRules : BuyRules {
	/**
	 * With nothing worth buying left: Alms when it gains a card (no Treasures in play); then
	 * Inheritance, while it has 3 Estates or more; then an
	 * Event that puts out a token it hasn't put out yet, once its deck has an Action for the token
	 * to help, the best token first; then Expedition, for a bigger next hand. The others need
	 * judgment this bot doesn't have yet.
	 */
	override fun eventToBuy(game: Game, player: Player, events: List<Event>): Event? {
		if (Alms in events && player.inPlay.none { game.isType(it, CardType.TREASURE) }) return Alms
		// Its Estates become a card it plays: best while it still has most of them.
		if (Inheritance in events && game.cardsOf(player).count { it.def == Estate } >= 3) return Inheritance
		val tokens = player.extensions.get<PileTokens>()
		val hasActions = game.cardsOf(player).any { game.isType(it, CardType.ACTION) }
		val newToken = TOKEN_EVENTS.firstOrNull { (event, token) -> event in events && hasActions && tokens?.pileOf(token) == null }
		return newToken?.first ?: Expedition.takeIf { it in events }
	}

	/**
	 * The Projects that pay off every turn, best first, those that need Actions or junk only while the deck has them.
	 * Bought instead of a Silver or a Gold while the game is far from its end, as they pay off longer then, if they cost
	 * about as much (not Fair for Gold); and with nothing worth buying, any of them, and Fleet near the end. The others
	 * (Capitalism, Star Chart) need judgment this bot doesn't have yet.
	 */
	override fun projectToBuy(game: Game, player: Player, projects: List<Project>, instead: CardDef?): Project? {
		if (instead != null && (instead !in listOf(Silver, Gold) || nearEnd(game, 4))) return null
		val most = instead?.let { game.costOf(it).coins - 1 }
		val cards = game.cardsOf(player)
		val actions = cards.count { game.isType(it, CardType.ACTION) }
		val junk = cards.count { it.def == Curse || it.def == Estate || it.def == Copper }
		val wanted = listOf(
			Barracks to true,
			Canal to true,
			Citadel to (actions >= 3),
			Fair to true,
			Innovation to (actions >= 3),
			Academy to (actions >= 3),
			Piazza to (actions >= 5),
			Guildhall to true,
			SinisterPlot to true,
			Exploration to true,
			Cathedral to (junk >= 6),
			Sewers to (junk >= 6),
			CityGate to (instead == null),
			Pageant to (instead == null),
			Fleet to (instead == null && nearEnd(game, 4)),
		)
		return wanted.firstOrNull { (project, worthIt) ->
			worthIt && project in projects && (most == null || project.cost.coins >= most)
		}?.first
	}

	/** The Events that put out a token, best first: a +1 Card token beats a +1 Action, and so on. */
	private val TOKEN_EVENTS: List<Pair<Event, PileToken>> = listOf(
		Pathfinding to PileToken.PLUS_CARD,
		LostArts to PileToken.PLUS_ACTION,
		Training to PileToken.PLUS_COIN,
		Seaway to PileToken.PLUS_BUY,
		Plan to PileToken.TRASHING,
		Ferry to PileToken.MINUS_COST,
	)

	/**
	 * Cards this bot plays badly, so it never buys or gains them by choice. (It still plays them
	 * if it ends up with one, from Masquerade say.) A smarter bot would need a shorter list.
	 */
	private val avoids = setOf(
		Lurker,      // it can't tell which option helps, so it trashes Supply cards for nothing
		WishingWell, // it guesses only by what its deck has most of
		TreasureMap, // it only works with two in hand at once
		Lookout,     // it must trash a card each time, and once the junk is gone it trashes Golds and Provinces
		Possession,  // it would play the other player's turn as if for them, not for itself
		Rats,        // as for Lookout, and each one gains another: the deck ends up all Rats
		Fortune,     // it only pays to save it for a big hand, and the Debt holds up buying
	)

	/** The Castles are worth having only together, which this bot doesn't plan for. */
	private fun isCastle(game: Game, card: CardDef) = game.isType(card, CardType.CASTLE)

	/** From this printed cost up (a Potion counting as $2), an Action is strong enough that the first one beats Gold. */
	private const val STRONG_ACTION_COST = 6

	override fun priority(game: Game, player: Player, card: CardDef): Int {
		// Cards from the same pile count as copies: a deck with Sir Martin has a Knight already.
		val pile = game.supply.homePileOf(card)
		val copiesOwned = game.cardsOf(player).count { it.def == card || (pile != null && game.supply.homePileOf(it.def) == pile) }
		return when (card) {
			in avoids -> 0
			else if isCastle(game, card) -> 0
			Colony -> 110
			Province if provinceWaits(game) -> 45
			Province -> 100
			Platinum -> 70
			Duchy if nearEnd(game, 4) -> 60
			Cemetery if nearEnd(game, 4) -> 30 // 2 VP for $4, where a Duchy is out of reach
			Bank -> 55 // only at $7, where it usually beats Gold in a deck of money
			Gold -> 50
			Estate if nearEnd(game, 2) -> 20
			Potion if wantsFirstPotion(game, player) { it !in avoids && game.isType(it, CardType.ACTION) } -> 16 // above any $4 or $5 Action
			Mint if mintWouldTrashMoney(game, player) -> 0
			Hoard -> if (copiesOwned == 0) 51 else 9 // one is worth more than a Gold, as it brings Golds while greening; more are Silvers
			else if game.isType(card, CardType.ACTION) -> actionPriority(game, player, card, copiesOwned)
			else if game.isType(card, CardType.NIGHT) -> nightPriority(game, card, copiesOwned)
			Investment if copiesOwned < 2 -> 13 // trashes junk, and later cashes in for VP
			Collection if copiesOwned < 2 -> 13 // a Silver with +1 Buy, and VP for the Actions it buys
			Anvil if copiesOwned < 2 -> 11 // $1, and a Copper discarded for a Silver or a $4 Action
			Venture -> 12 // a Silver that finds another Treasure
			Idol if copiesOwned < 2 -> 12 // $2, and a Boon or a Curse for the others
			Plunder -> 12 // a Silver that scores
			Rocks -> 11 // a Silver that brings another
			Spices -> 12 // a Silver with +1 Buy, and 2 Coffers when gained
			Scepter -> 11 // a Silver, or a second play of a good Action
			RoyalSeal -> 11 // a Silver that can put good gains on the deck
			Tiara, CrystalBall -> 11
			Contraband -> 12 // $3 and +1 Buy, though the others choose what it can't buy
			WarChest -> 11 // gains a $5, though not the one the others name
			Talisman -> 11 // $1, and its copies of cheap cards are mostly Silvers
			Silver -> 10
			Copper if needsCopper(game, player) -> 1
			else -> 0
		}
	}

	/**
	 * Any Action not named above: up to two copies costing $3 or more, if the deck has room for
	 * them ([fitsDeck]). The first of a strong one (Grand Market, Goons, King's Court) beats Gold,
	 * or Bank at $7. A Potion in the cost counts as $2 more, about what it's worth (Familiar,
	 * $3P, is valued like a $5).
	 */
	private fun actionPriority(game: Game, player: Player, card: CardDef, copiesOwned: Int): Int {
		val printed = worthOf(card.printedCost)
		val now = game.priceOf(card)
		return when {
			!fitsDeck(game, player, card) -> 0
			printed >= STRONG_ACTION_COST && copiesOwned == 0 -> 56 + printed - STRONG_ACTION_COST
			now >= 3 && copiesOwned < 2 -> 10 + now
			else -> 0
		}
	}

	/**
	 * A Night card that isn't an Action (Den of Sin): like an Action, up to two copies costing $3 or
	 * more, the first of a strong one (Raider) beating Gold. It needs no Action to play, so it
	 * always fits the deck.
	 */
	private fun nightPriority(game: Game, card: CardDef, copiesOwned: Int): Int {
		val printed = worthOf(card.printedCost)
		val now = game.priceOf(card)
		return when {
			// It trashes itself for a copy of what's in play, which a bot buying it for that already has.
			card == Changeling -> 0
			printed >= STRONG_ACTION_COST && copiesOwned == 0 -> 56 + printed - STRONG_ACTION_COST
			now >= 3 && copiesOwned < 2 -> 10 + now
			else -> 0
		}
	}

	/**
	 * Whether gaining a Mint now would trash money worth keeping. It trashes the Treasures in
	 * play (not Durations), which is what you want only when they're all Coppers (or Curses,
	 * with Charlatan).
	 */
	private fun mintWouldTrashMoney(game: Game, player: Player): Boolean =
		player.inPlay.any {
			game.isType(it, CardType.TREASURE) && it.def != Copper && it.def != Curse && !game.isType(it, CardType.DURATION)
		}

	/**
	 * Whether the deck has room for another of this Action, so the bot doesn't keep drawing
	 * Actions it has no Actions left to play:
	 *  - cantrips (Laboratory) always fit;
	 *  - a terminal (Smithy) fits while there's one per 10 cards, counting the new one, plus one
	 *    per village;
	 *  - a village fits only while there are more terminals than villages to play them with.
	 */
	private fun fitsDeck(game: Game, player: Player, card: CardDef): Boolean {
		val roles = game.cardsOf(player).mapNotNull { actionRole(it.def) }
		return when (actionRole(card)) {
			ActionRole.CANTRIP -> true
			ActionRole.TERMINAL -> roomForAnotherTerminal(game, player)
			ActionRole.VILLAGE -> roles.count { it == ActionRole.VILLAGE } < roles.count { it == ActionRole.TERMINAL }
			null -> false
		}
	}
}

/**
 * "Big Money": treasure first. Province at $8, else Gold, else Silver, with Victory cards near
 * the end. A few Actions that work well in a deck of mostly treasure are bought now and then:
 * one, if it would keep Actions to at most [MAX_ACTION_PERCENT]% of the deck.
 */
object BigMoneyBuyRules : BuyRules {
	/**
	 * Kingdom piles, best first. Terminal draw and attacks, mostly: one in a deck of treasure is
	 * played nearly every shuffle. A pile, not a card, so a pile of different cards can be listed
	 * (Knights): any card from it counts as listed. `internal` so a test can check its band (see
	 * [priority]).
	 */
	internal val whitelist: List<KingdomPile> = listOf(
		Chapel, Wharf, Outpost, Remake, Soothsayer,
		Witch, Torturer, CouncilRoom, Bridge, Bandit,
		Charlatan, Monument, MerchantGuild,
		Margrave, JackOfAllTrades, Altar, Rebuild,
		SeaWitch, Corsair, MerchantShip, Pirate,
		Magnate, Tiara, Vault,
		Footpad, Jester, Journeyman, YoungWitch,
		Catacombs, Counterfeit, Cultist, Knights, Marauder, Scavenger,
		Library, Smithy, Clerk, Militia, Rabble, Cutpurse,
		Mine, Courtier,
	)

	/**
	 * Every card the listed piles hold: a Knight is listed by the Knights pile. (`in whitelist`
	 * would only find cards that are piles themselves, KingdomCards.) `flatMap` makes one list
	 * of each pile's [KingdomPile.kinds].
	 */
	private val listedCards: Set<CardDef> = whitelist.flatMap { it.kinds }.toSet()

	private val onlyOne = setOf(Chapel, Mine, Courtier, Clerk, Remake, Soothsayer)
	// Farm? Nobles? Hunting Grounds?
	// Replace? Trading Post?

	const val MAX_ACTION_PERCENT = 10

	/**
	 * The tiers are 100 apart so the whitelist has a band of its own, 2001 to 2999: its order
	 * only ranks its cards against each other, and however long the list grows, the first card
	 * stays below a late Estate (3000).
	 */
	override fun priority(game: Game, player: Player, card: CardDef): Int {
		return when (card) {
			Colony -> 11000
			Province if provinceWaits(game) -> 4500 // before the plain Province: the first branch that matches wins
			Province -> 10000
			Platinum -> 7000
			Duchy if nearEnd(game, 4) -> 6000
			Bank -> 5500
			// card == Farm && nearEnd(game, 4) -> 5200
			Hoard if game.cardsOf(player).none { it.def == Hoard } -> 5100
			Gold -> 5000
			Duchy if nearEnd(game, 5) -> 4000
			Estate if nearEnd(game, 2) -> 3000
			Potion if wantsFirstPotion(game, player) { it in listedCards } -> 2900 // just above the whitelist, whose Potion cards need it
			in listedCards -> whitelistPriority(game, player, card)
			Silver -> 1000
			Copper if needsCopper(game, player) -> 100
			else -> 0 // never Curse or anything else, nor Copper unless the deck has almost no money
		}
	}

	override fun mostWanted(card: CardDef): Int? = if (card in onlyOne) 1 else null

	/**
	 * A listed card's place in the whitelist's band, by its pile's: higher the nearer the top. 0
	 * if the deck has no room for another Action, or [card] is in [onlyOne] and the deck already
	 * has one.
	 */
	private fun whitelistPriority(game: Game, player: Player, card: CardDef): Int = when {
		!roomForAnotherAction(game, player) -> 0
		card in onlyOne && game.cardsOf(player).any { it.def == card } -> 0
		else -> 2000 + (whitelist.size - whitelist.indexOfFirst { card in it.kinds })
	}

	/** Counting the card about to be gained: so in the 10-card starting deck the first one is allowed (1 of 11). */
	private fun roomForAnotherAction(game: Game, player: Player): Boolean {
		val cards = game.cardsOf(player)
		val actions = cards.count { game.isType(it, CardType.ACTION) }
		return (actions + 1) * 100 <= MAX_ACTION_PERCENT * (cards.size + 1)
	}
}
