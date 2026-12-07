package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.GainReaction
import dominion.card.GameRule
import dominion.card.Treasure
import dominion.card.Trigger
import dominion.card.WhenGainThis
import dominion.game.ANY_NUMBER
import dominion.game.CardInstance
import dominion.game.CardQueries
import dominion.game.Extension
import dominion.game.GameEvent
import dominion.game.NameFor
import dominion.game.Occurrence
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.SupplyPile
import dominion.game.ThenGain
import dominion.game.Tracked

// Prosperity (2nd edition, 2022): the big-money set. So far the cards that needed the engine to
// change first: Mint, Watchtower and Royal Seal (1st edition) for the trigger window's rules, and
// Charlatan for types that depend on the game; then the Treasures that do things when played,
// the cards with their own cost or buy rule (Peddler, Grand Market), the cards that needed
// nothing new (Anvil, Clerk, City, King's Court…), and the VP token cards (Monument, Bishop,
// Investment, Collection), War Chest, which has a card named, and Hoard, which needs to know
// whether a gain was bought.
// What the rest of the set needs from the engine is in IDEAS.md.
//
// Then the cards the 2nd edition removed, in their last printed versions.

/**
 * +$3, and each other player gains a Curse, even when there are none left to gain. In a game with
 * Charlatan in the kingdom, every Curse is also a Treasure that makes $1, for the whole game and
 * wherever it is: it can be played in the Buy phase, and anything that looks for a Treasure finds
 * it (Mine in hand, Bandit when revealed, Mint in play). It's still a Curse worth -1 VP.
 */
object Charlatan : CardDef("Charlatan", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(3)
		attack { gain(Curse) }
	}

	override val inGamesUsingThis = listOf(GameRule.AlsoTreasure(Curse, coins = 1))
}

/**
 * You may reveal a Treasure from your hand to gain a copy of it; the Treasure stays in your hand.
 * Gaining a Mint, whether you bought it or not, trashes every Treasure you have in play that isn't
 * also a Duration, all at once. The $ they made stays in your pool. It happens even if the Mint
 * itself has been moved first (Watchtower), since you gained it all the same.
 */
object Mint : CardDef("Mint", 5), Action, WhenGainThis {

	override suspend fun Play.effect() {
		val treasure = chooseCard(
			"You may reveal a Treasure to gain a copy of it",
			hand, Purpose.GAIN, optional = true) {
			it.isTreasure
		} ?: return
		reveal(treasure)
		gain(treasure.def)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		trashAll(inPlay.filter { it.isTreasure && !it.isDuration })
	}
}

/**
 * The first "when you gain" Reaction: it can be revealed whenever its owner gains a card, on
 * anyone's turn (a Curse from Witch), to trash the card or put it onto their deck. Moving the
 * card makes everything else lose track of it, so Replace can't then move it.
 */
object Watchtower : CardDef("Watchtower", 3), Action, GainReaction {
	override suspend fun Play.effect() {
		// "Draw until", not +Cards: nothing that changes bonuses affects it.
		while (hand.size < 6) {
			if (draw(1).isEmpty()) break // nothing left to draw
		}
	}

	override suspend fun PlayerScope.reactToGain(gained: Tracked) {
		val trashIt = chooseCard(
			"Trash the ${gained.card.def} you gained? (Enter puts it onto your deck instead)",
			listOf(gained.card), Purpose.TRASH, optional = true,
		) != null
		if (trashIt) trash(gained) else putOnDeck(gained)
	}
}

/**
 * $1. Look at the top card of your deck, then trash it, discard it, play it if it's an Action or
 * a Treasure, or put it back. It's set aside while you look. An Action played this way in your Buy phase uses no Action, and
 * its +Actions are no use there, but Treasures it draws can still be played.
 */
object CrystalBall : CardDef("Crystal Ball", 5), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		// Set aside while you decide (Rules § III, "Revealing or looking at cards").
		val top = lookAtTopOfDeck() ?: return
		val canPlay = top.isAction || top.isTreasure
		val choices = Choice.entries.filter { it != Choice.PLAY || canPlay }
		when (choose(
			"You look at your top card, ${top.def}: what do you do with it?",
			choices, subject = top)) {
			Choice.PLAY -> play(top)
			Choice.TRASH -> trash(top)
			Choice.DISCARD -> discard(top)
			Choice.PUT_BACK -> putOnDeck(top)
		}
	}

	/** What Crystal Ball can do with the card. Each constant carries the words shown for it. */
	enum class Choice(private val label: String) {
		PLAY("Play it"),
		TRASH("Trash it"),
		DISCARD("Discard it"),
		PUT_BACK("Put it back");

		override fun toString() = label
	}
}

/**
 * +1 Buy, and for the rest of this turn, each card you gain may go onto your deck. Then you may
 * play a Treasure from your hand twice. The first part comes first, so a card gained by that
 * Treasure can go onto the deck too.
 */
object Tiara : CardDef("Tiara", 4), Treasure {
	override val coinValue = 0 // it makes no $ of its own

	override suspend fun Play.effect() {
		plusBuys(1)
		thisTurn {
			whenGains(player, movesGainedCard = true) { gained ->
				val onDeck = chooseCard(
					"You may put the ${gained.card.def} you gained onto your deck",
					listOf(gained.card), Purpose.TOP_DECK, optional = true,
				)
				if (onDeck != null) putOnDeck(gained)
			}
		}
		val treasure = chooseCard("You may play a Treasure from your hand twice", hand, Purpose.PLAY, optional = true) {
			it.isTreasure
		} ?: return
		playAsThroneRoom(treasure, times = 2)
	}
}

/** $1, and for the rest of this turn Actions cost $2 less, wherever they are. Two Quarries: $4 less. */
object Quarry : CardDef("Quarry", 4), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		thisTurn { changeCosts { card, cost -> if (card.isAction) cost - 2 else cost } }
	}
}

/**
 * +$1 for each Treasure you have in play when it's played, counting itself, so it's best played
 * last. Treasures still in play from an earlier turn count (Astrolabe), and with Charlatan so do
 * Curses. Played twice (Tiara), it counts each time.
 */
object Bank : CardDef("Bank", 7), Treasure {
	override val coinValue = 0 // what it makes is worked out as it's played

	override suspend fun Play.effect() {
		plusCoins(inPlay.count { it.isTreasure })
	}
}

/**
 * +1 Card, +1 Action, +$1. During anyone's Buy phase it costs $2 less for each Action card that
 * player has in play, for everyone (a Remodel played then sees the lower cost too). At any other
 * time it costs $8.
 */
object Peddler : CardDef("Peddler", 8), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
	}

	override fun CardQueries.ownCost(): Int {
		val turn = game.currentTurn?.takeIf { it.phase == Phase.BUY } ?: return printedCost
		return printedCost - 2 * turn.player.inPlay.count { it.isAction }
	}
}

/**
 * +1 Card, +1 Action, +1 Buy, +$2. It can't be bought while you have a Copper in play, though it
 * can still be gained other ways. A Copper that has left play (Mint trashed it) doesn't count.
 */
object GrandMarket : CardDef("Grand Market", 6), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusBuys(1)
		plusCoins(2)
	}

	override fun PlayerScope.mayBuyThis(): Boolean = inPlay.none { it.def == Copper }
}

/** $1. You may discard a Treasure from your hand; if you do, gain a card costing up to $4. */
object Anvil : CardDef("Anvil", 3), Treasure {
	override val coinValue = 1

	/** The gain, told to the player choosing the discard too, so a bot can weigh it. */
	private val upToFour = ThenGain(fixedLimit = 4)

	override suspend fun Play.effect() {
		produceCoins()
		val treasure = chooseCard(
			"You may discard a Treasure to gain a card costing up to \$4",
			hand, Purpose.DISCARD, optional = true, thenGain = upToFour) { it.isTreasure } ?: return
		// "Discard to gain" means "if you do": only a discard that happened gains.
		if (discard(treasure)) gainCardFor(treasure, upToFour)
	}
}

/** +1 Card, +2 Actions, +1 Buy. */
object WorkersVillage : CardDef("Worker's Village", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		plusBuys(1)
	}
}

/**
 * +$2. Each other player with 5 or more cards in hand puts one of them onto their deck. Also, at
 * the start of your turn you may play it from your hand, using no Action. That's a Reaction that
 * plays itself, but only on your own turn; it's still an Attack, so the others may react to it.
 */
object Clerk : CardDef("Clerk", 4, CardType.ATTACK, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			if (hand.size < 5) return@attack
			chooseCard("Put a card from your hand onto your deck",
				hand, Purpose.TOP_DECK, optional = false
			)?.let { putOnDeck(it) }
		}
	}

	/** Each Clerk in hand is its own offer, so several can be played, before or after Durations. */
	override fun PlayerScope.onTurnStarting(occurrence: Occurrence.TurnStarting, card: CardInstance): Response? {
		if (occurrence.player != player || card !in hand) return null
		val inHand = game.track(card)
		return Response(card, needs = listOf(inHand)) { playNow(inHand) }
	}
}

/**
 * +1 Card, +2 Actions. Counts the empty Supply piles when played: with one or more, +1 Card; with
 * two or more, +1 Buy and +$1 too. Piles that empty later in the turn don't change what it gave.
 */
object City : CardDef("City", 5), Action {
	override suspend fun Play.effect() {
		val emptyPiles = game.supply.emptyPileCount
		plusCards(1)
		plusActions(2)
		if (emptyPiles >= 1) plusCards(1)
		if (emptyPiles >= 2) {
			plusBuys(1)
			plusCoins(1)
		}
	}
}

/** Reveal your hand, then +1 Card per Treasure in it. */
object Magnate : CardDef("Magnate", 5), Action {
	override suspend fun Play.effect() {
		revealHand()
		plusCards(hand.count { it.isTreasure })
	}
}

/**
 * +3 Cards. Each other player reveals their top 3 cards, discards the Actions and Treasures among
 * them, and puts the rest back in the order they choose.
 */
object Rabble : CardDef("Rabble", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		attack {
			val revealed = revealFromDeck(3)
			discardAll(revealed.filter { it.isAction || it.isTreasure })
			putOnDeckInOrder("Put the rest back in any order", revealed.toList())
		}
	}
}

/**
 * +2 Cards. Discard any number of cards for +$1 each. Then each other player may discard 2 cards
 * to draw 1; one who discards only 1 (all they had) draws nothing. Not an Attack, so Moat can't
 * stop it.
 */
object Vault : CardDef("Vault", 5), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		val discarded = discardFromHand(
			0, ANY_NUMBER,
			prompt = "Discard any number of cards for +\$1 each")
		plusCoins(discarded.size)
		for (other in others) {
			val theirs = other.discardFromHand(
				2, optional = true,
				prompt = "You may discard 2 cards to draw a card")
			if (theirs.size == 2) other.draw(1)
		}
	}
}

/** Trash a card from your hand, and gain a card costing up to $3 more than it. */
object Expand : CardDef("Expand", 7), Action {
	override suspend fun Play.effect() {
		val upgrade = ThenGain(+3)
		val trashed = trashFromHand(upgrade) ?: return
		gainCardFor(trashed, upgrade)
	}
}

/**
 * Trash any number of cards from your hand, then gain a card costing exactly their total cost
 * (as they cost once trashed, so cost reductions count). Trashing nothing means gaining a card
 * costing $0. If nothing costs exactly that, nothing is gained.
 */
object Forge : CardDef("Forge", 7), Action {
	override suspend fun Play.effect() {
		val trashed = trashFromHand(
			0, ANY_NUMBER,
			prompt = "Trash any number of cards from your hand")
		val total = trashed.sumOf { costOf(it.def) }
		gainCard("Gain a card costing exactly \$$total") { costOf(it) == total }
	}
}

/** You may play an Action card from your hand three times. */
object KingsCourt : CardDef("King's Court", 7), Action {
	override suspend fun Play.effect() {
		val action = chooseCard(
			"You may play an Action card from your hand three times",
			hand, Purpose.PLAY, optional = true) { it.isAction } ?: return
		playAsThroneRoom(action, times = 3)
	}
}

/** +$2, +1 VP. */
object Monument : CardDef("Monument", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		plusVp(1)
	}
}

/**
 * +$1, +1 VP. Trash a card from your hand, and +1 VP per $2 it costs, rounded down, as it costs
 * once trashed (so cost reductions mean fewer VP). The +$1 and the first VP come even with
 * nothing to trash. Then each other player may trash a card from their hand; not an Attack.
 */
object Bishop : CardDef("Bishop", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(1)
		plusVp(1)
		val trashed = trashFromHand()
		if (trashed != null) plusVp(costOf(trashed.def) / 2)
		for (other in others) {
			other.trashFromHand(0, 1, prompt = "You may trash a card from your hand")
		}
	}
}

/**
 * Trash a card from your hand (if you have one), then choose: +$1, or trash this to reveal your
 * hand for +1 VP per differently named Treasure in it. Trashing this is what pays the VP, so a
 * second play of it (Tiara) can't pay them again, and the hand is revealed after the first trash.
 */
object Investment : CardDef("Investment", 4), Treasure {
	override val coinValue = 0 // its +$1 is a choice, not what it makes

	override suspend fun Play.effect() {
		trashFromHand()
		when (choose("Investment: choose one", Choice.entries)) {
			Choice.COINS -> plusCoins(1)
			Choice.VP -> if (trashThis()) {
				revealHand()
				plusVp(differentTreasuresIn(hand))
			}
		}
	}

	/** The Treasures in [cards], counting each name once. */
	private fun CardQueries.differentTreasuresIn(cards: Iterable<CardInstance>): Int =
		cards.filter { it.isTreasure }.distinctBy { it.def.name }.size

	enum class Choice(private val label: String) {
		COINS("+\$1"),
		VP("Trash this to reveal your hand for +1 VP per differently named Treasure");

		override fun toString() = label
	}
}

/**
 * $2, +1 Buy, and for the rest of this turn, +1 VP for each Action card you gain (bought or
 * not). Two Collections, or one played twice (Tiara), give +2 VP per Action.
 */
object Collection : CardDef("Collection", 5), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
		thisTurn {
			whenGains(player, onlyIf = { it.card.isAction }) { plusVp(1) }
		}
	}
}

/**
 * The player to your left names a card; then gain a card costing up to $5 that hasn't been named
 * for any War Chest this turn. It makes no $. The names add up through the turn, but only block
 * War Chest's gains: the named cards can still be bought or gained other ways.
 */
object WarChest : CardDef("War Chest", 5), Treasure {
	override val coinValue = 0 // it gains instead

	/** The cards named for War Chests this turn, by every War Chest played in it. */
	val namedThisTurn = Extension("cards named for War Chest") { mutableListOf<CardDef>() }

	override suspend fun Play.effect() {
		val named = turn.extensions[namedThisTurn]
		named += playerToLeft.nameACard(
			"Name a card $player can't gain with War Chest", NameFor.BLOCK_GAIN, about = player,
			suggestions = game.supply.topCards.map { it.def }.filter { costOf(it) <= 5 && it !in named },
		)
		gainCard("Gain a card costing up to \$5 that wasn't named for War Chest this turn") {
			costOf(it) <= 5 && it !in named
		}
	}
}

/**
 * $2, and for the rest of this turn, each time you gain a Victory card you bought, gain a Gold.
 * Only the gain the buy led to counts: not Victory cards gained other ways, nor ones gained
 * before Hoard was played. Played twice (Tiara), two Golds per Victory card.
 */
object Hoard : CardDef("Hoard", 6), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		thisTurn {
			whenGains(player, onlyIf = { it.card.isVictory }, onlyIfBought = true) { gain(Gold) }
		}
	}
}

/** The Prosperity cards we have so far. */
val PROSPERITY: List<CardDef> = listOf(
	Anvil, Watchtower, Bishop, Clerk, Investment, Monument, Quarry, Tiara, WorkersVillage, Charlatan, City, Collection,
	CrystalBall, Magnate, Mint, Rabble, Vault, WarChest, GrandMarket, Hoard, Bank, Expand, Forge, KingsCourt, Peddler,
)

// ---- 1st edition only ----

/**
 * Makes $2, and as long as it's in play, each card you gain can go onto your deck instead. Being
 * in play is what sets it off: once set off, it still resolves after leaving play (the Mint you
 * gain trashes it first). It competes with Watchtower for the same gained card: whichever moves
 * the card first leaves the other with nothing to do, so it isn't offered.
 */
object RoyalSeal : CardDef("Royal Seal", 5), Treasure, Trigger {
	override val coinValue = 2

	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: CardInstance): Response? {
		if (player != occurrence.gainer || card !in inPlay) return null
		val gained = occurrence.gained
		return Response(card, needs = listOf(gained)) { putOnDeck(gained) }
	}
}

/**
 * $1. Reveal cards from your deck until a Treasure turns up, discard the others, then play the
 * Treasure (in that order). If the deck and discard pile run out first, nothing is played.
 */
object Venture : CardDef("Venture", 5), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		val dig = digFor { it.isTreasure }
		discardAll(dig.others)
		for (treasure in dig.found) play(treasure)
	}
}

/**
 * $1. Reveal cards from your deck until a Treasure turns up, discard or trash that Treasure, then
 * discard the others (in that order).
 */
object Loan : CardDef("Loan", 3), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		val dig = digFor { it.isTreasure }
		for (treasure in dig.found) {
			val trashIt = chooseCard(
				"Trash the ${treasure.def}? (Enter discards it)",
				listOf(treasure), Purpose.TRASH, optional = true,
			) != null
			if (trashIt) trash(treasure) else discard(treasure)
		}
		discardAll(dig.others)
	}
}

/**
 * Look through your discard pile, and take any number of the Coppers in it into your hand,
 * revealing them. Only cards named Copper: Curses that are Treasures (Charlatan) aren't.
 */
object CountingHouse : CardDef("Counting House", 5), Action {
	override suspend fun Play.effect() {
		val coppers = chooseCards(
			"Take any number of Coppers from your discard pile into your hand",
			discardPile, Purpose.TAKE_INTO_HAND, 0, ANY_NUMBER) { it.def == Copper }
		reveal(coppers)
		for (copper in coppers) game.move(copper, hand)
	}
}

/**
 * +$2. Each other player may discard a Curse; whoever doesn't gains a Curse and then a Copper,
 * each of them even if the other's pile is empty.
 */
object Mountebank : CardDef("Mountebank", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			val curse = chooseCard(
				"You may discard a Curse (or gain a Curse and a Copper)",
				hand, Purpose.DISCARD, optional = true) { it.def == Curse }
			if (curse != null && discard(curse)) return@attack
			gain(Curse)
			gain(Copper)
		}
	}
}

/**
 * $3, +1 Buy. The player to your left names a card, and you can't buy it this turn, though you
 * can still gain it other ways. It isn't offered to buy at all.
 */
object Contraband : CardDef("Contraband", 5), Treasure {
	override val coinValue = 3

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
		val named = playerToLeft.nameACard(
			"Name a card $player can't buy this turn", NameFor.BLOCK_BUY, about = player,
			suggestions = game.supply.topCards.map { it.def },
		)
		thisTurn { forbidBuying(named) }
	}
}

/**
 * $1. While it's in play, each time you buy a card that isn't a Victory card and cost $4 or less
 * when you bought it, gain a copy of it, before gaining the one you bought (which may then be
 * gone). Only buying counts, and each Talisman in play gains one; playing one twice (Tiara)
 * doesn't make two.
 */
object Talisman : CardDef("Talisman", 4), Treasure, Trigger {
	override val coinValue = 1

	override fun PlayerScope.onCardBought(occurrence: Occurrence.CardBought, card: CardInstance): Response? {
		if (occurrence.buyer != player || card !in inPlay) return null
		val bought = occurrence.bought
		if (occurrence.cost > 4 || bought.isVictory) return null
		return Response(card, mandatory = true, orderCantMatter = true) { gain(bought.def) }
	}
}

/**
 * +1 Buy, +$2, and each other player discards down to 3 cards in hand. While it's in play, +1 VP
 * each time you buy a card: from each Goons in play, but only once however many times it was
 * played (Throne Room). Gaining without buying gives nothing.
 */
object Goons : CardDef("Goons", 6, CardType.ATTACK), Action, Trigger {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(2)
		attack { discardDownTo(3) }
	}

	override fun PlayerScope.onCardBought(occurrence: Occurrence.CardBought, card: CardInstance): Response? {
		if (occurrence.buyer != player || card !in inPlay) return null
		return Response(card, mandatory = true, orderCantMatter = true) { plusVp(1) }
	}
}

/**
 * +1 Buy. Trash a card from your hand, then +$1 per Coin token on the Trade Route mat; the +1 Buy
 * and the $ come even with nothing to trash. Setup: a Coin token on each Victory Supply pile.
 * The first time anyone gains a card from that pile, its token moves to the mat, for good: a
 * triggered ability of the gain, which the gainer resolves. Trashing a card from the pile
 * (Lurker) doesn't move it, and nor does gaining a card from the trash.
 */
object TradeRoute : CardDef("Trade Route", 3), Action {
	/** Whether a Supply pile still has its Trade Route token. */
	val tokenOnPile = Extension<Boolean>("Trade Route token", show = { if (it) "Trade Route token" else null }) { false }

	/** The Coin tokens on the Trade Route mat, which everyone shares. */
	val mat = Extension<Int>("Trade Route mat", show = { "Trade Route mat: $it Coin token(s)" }) { 0 }

	override suspend fun Play.effect() {
		plusBuys(1)
		trashFromHand()
		plusCoins(game.extensions[mat])
	}

	override val inGamesUsingThis = listOf(
		GameRule.Setup {
			extensions[mat] // there from the start, so it's shown even while empty
			for (pile in supply.piles) {
				if (pile.top?.let { isType(it, CardType.VICTORY) } == true) pile.extensions[tokenOnPile] = true
			}
		},
		GameRule.Responds { occurrence ->
			if (occurrence !is Occurrence.CardGained || occurrence.gainer != player) return@Responds emptyList()
			val pile = occurrence.from as? SupplyPile
			if (pile == null || !pile.extensions[tokenOnPile]) return@Responds emptyList()
			listOf(Response(null, mandatory = true, ability = tokenOnPile to pile, label = "Trade Route token on ${pile.name}") {
				pile.extensions[tokenOnPile] = false
				game.extensions[mat] += 1
				game.record(GameEvent.TradeRouteTokenMoved(pile.name, game.extensions[mat]))
			})
		},
	)
}

/** The Prosperity cards the 2nd edition (2022) removed. */
val PROSPERITY_FIRST_EDITION: List<CardDef> =
	listOf(Contraband, CountingHouse, Goons, Loan, Mountebank, RoyalSeal, Talisman, TradeRoute, Venture)
