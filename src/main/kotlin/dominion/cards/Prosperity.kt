package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.CardQueries
import dominion.game.CardType
import dominion.game.Extension
import dominion.game.GameEvent
import dominion.game.Labeled
import dominion.game.NameFor
import dominion.game.Occurrence
import dominion.game.OngoingScope
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.GainLimit
import dominion.game.GainReaction
import dominion.game.GameRule
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.Trigger
import dominion.game.WhenGainThis
import dominion.game.attack
import dominion.game.differentlyNamedCount
import dominion.game.exactly
import dominion.game.named
import dominion.game.upTo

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
object Charlatan : KingdomCard("Charlatan", 5, CardType.ATTACK), Action {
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
object Mint : KingdomCard("Mint", 5), Action, WhenGainThis {

	override suspend fun Play.effect() {
		val treasure = chooseCard(
			TreasureCard, hand, Purpose.GAIN, optional = true, verb = "Reveal") ?: return
		reveal(treasure)
		gainCopyOf(treasure.def)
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
object Watchtower : KingdomCard("Watchtower", 3), Action, GainReaction {
	override suspend fun Play.effect() {
		// "Draw until", not +Cards: nothing that changes bonuses affects it.
		drawUntil(6)
	}

	override suspend fun PlayerScope.reactToGain(gained: Tracked) {
		if (mayDo(Purpose.TRASH, gained.card)) trash(gained) else putOnDeck(gained)
	}
}

/**
 * $1. Look at the top card of your deck, then trash it, discard it, play it if it's an Action or
 * a Treasure, or put it back. It's set aside while you look. An Action played this way in your Buy phase uses no Action, and
 * its +Actions are no use there, but Treasures it draws can still be played.
 */
object CrystalBall : KingdomCard("Crystal Ball", 5), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		// Set aside while you decide (Rules § III, "Revealing or looking at cards").
		val top = lookAtTopOfDeck() ?: return
		val canPlay = top.isAction || top.isTreasure
		val choices = Choice.entries.filter { it != Choice.PLAY || canPlay }
		when (choose(choices, "You look at your top card, ${top.def}: what do you do with it?", subject = top)) {
			Choice.PLAY -> play(top)
			Choice.TRASH -> trash(top)
			Choice.DISCARD -> discard(top)
			Choice.PUT_BACK -> putOnDeck(top)
		}
	}

	/** What Crystal Ball can do with the card. Each constant carries the words shown for it. */
	enum class Choice(override val label: String) : Labeled {
		PLAY("Play it"),
		TRASH("Trash it"),
		DISCARD("Discard it"),
		PUT_BACK("Put it back"),
	}
}

/**
 * +1 Buy, and for the rest of this turn, each card you gain may go onto your deck. Then you may
 * play a Treasure from your hand twice. The first part comes first, so a card gained by that
 * Treasure can go onto the deck too.
 */
object Tiara : KingdomCard("Tiara", 4), Treasure {
	override val coinValue = 0 // it makes no $ of its own

	override suspend fun Play.effect() {
		plusBuys(1)
		thisTurn {
			whenGains(player, about = "may put each gained card onto the deck", movesGainedCard = true) { gained -> mayPutOnDeck(gained) }
		}
		val treasure = chooseCard(TreasureCard, hand, Purpose.PLAY, optional = true) ?: return
		playAsThroneRoom(treasure, times = 2)
	}
}

/** $1, and for the rest of this turn Actions cost $2 less, wherever they are. Two Quarries: $4 less. */
object Quarry : KingdomCard("Quarry", 4), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		thisTurn { reduceCosts(2, ActionCard) }
	}
}

/**
 * +$1 for each Treasure you have in play when it's played, counting itself, so it's best played
 * last. Treasures still in play from an earlier turn count (Astrolabe), and with Charlatan so do
 * Curses. Played twice (Tiara), it counts each time.
 */
object Bank : KingdomCard("Bank", 7), Treasure {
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
object Peddler : KingdomCard("Peddler", 8), Action {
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
object GrandMarket : KingdomCard("Grand Market", 6), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusBuys(1)
		plusCoins(2)
	}

	override fun PlayerScope.mayBuyThis(): Boolean = Copper !in inPlay
}

/** $1. You may discard a Treasure from your hand; if you do, gain a card costing up to $4. */
object Anvil : KingdomCard("Anvil", 3), Treasure {
	override val coinValue = 1

	/** The gain, told to the player choosing the discard too, so a bot can weigh it. */
	private val upToFour = GainLimit(fixedLimit = 4)

	override suspend fun Play.effect() {
		produceCoins()
		// "Discard to gain" means "if you do": only a discard that happened gains.
		val treasure = discard(TreasureCard, from = hand, optional = true, thenGain = upToFour) ?: return
		gainCardFor(treasure, upToFour)
	}
}

/** +1 Card, +2 Actions, +1 Buy. */
object WorkersVillage : KingdomCard("Worker's Village", 4), Action {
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
object Clerk : KingdomCard("Clerk", 4, CardType.ATTACK, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			if (hand.size >= 5) putOnDeckFromHand(1)
		}
	}

	/** Each Clerk in hand is its own offer, so several can be played, before or after Durations. */
	override fun PlayerScope.onTurnStarting(occurrence: Occurrence.TurnStarting, card: Card): Response? =
		if (occurrence.player == player && card in hand) {
			val inHand = game.track(card)
			Response(card, needs = listOf(inHand)) { playNow(inHand) }
		} else {
			null
		}
}

/**
 * +1 Card, +2 Actions. Counts the empty Supply piles when played: with one or more, +1 Card; with
 * two or more, +1 Buy and +$1 too. Piles that empty later in the turn don't change what it gave.
 */
object City : KingdomCard("City", 5), Action {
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
object Magnate : KingdomCard("Magnate", 5), Action {
	override suspend fun Play.effect() {
		revealHand()
		plusCards(hand.count { it.isTreasure })
	}
}

/**
 * +3 Cards. Each other player reveals their top 3 cards, discards the Actions and Treasures among
 * them, and puts the rest back in the order they choose.
 */
object Rabble : KingdomCard("Rabble", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		attack {
			val revealed = revealFromDeck(3)
			discardAll(revealed.filter { it.isAction || it.isTreasure })
			putBackInAnyOrder(revealed)
		}
	}
}

/**
 * +2 Cards. Discard any number of cards for +$1 each. Then each other player may discard 2 cards
 * to draw 1; one who discards only 1 (all they had) draws nothing. Not an Attack, so Moat can't
 * stop it.
 */
object Vault : KingdomCard("Vault", 5), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		val discarded = discardFromHand(0, ANY_NUMBER)
		plusCoins(discarded.size)
		for (other in others) {
			val theirs = other.discardFromHand(2, optional = true, suffix = "to draw a card")
			if (theirs.size == 2) other.draw(1)
		}
	}
}

/** Trash a card from your hand, and gain a card costing up to $3 more than it. */
object Expand : KingdomCard("Expand", 7), Action {
	override suspend fun Play.effect() {
		val upgrade = GainLimit(+3)
		val trashed = trashFromHand(AnyCard, upgrade) ?: return
		gainCardFor(trashed, upgrade)
	}
}

/**
 * Trash any number of cards from your hand, then gain a card costing exactly their total cost
 * (as they cost once trashed, so cost reductions count). Trashing nothing means gaining a card
 * costing $0. If nothing costs exactly that, nothing is gained.
 */
object Forge : KingdomCard("Forge", 7), Action {
	override suspend fun Play.effect() {
		val trashed = trashFromHand(0, ANY_NUMBER)
		val total = trashed.sumOf { costOf(it.def) }
		gainCard(AnyCard costing exactly(total))
	}
}

/** You may play an Action card from your hand three times. */
object KingsCourt : KingdomCard("King's Court", 7), Action {
	override suspend fun Play.effect() {
		val action = chooseCard(ActionCard, hand, Purpose.PLAY, optional = true) ?: return
		playAsThroneRoom(action, times = 3)
	}
}

/** +$2, +1 VP. */
object Monument : KingdomCard("Monument", 4), Action {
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
object Bishop : KingdomCard("Bishop", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(1)
		plusVp(1)
		val trashed = trashFromHand(AnyCard)
		if (trashed != null) plusVp(costOf(trashed.def) / 2)
		for (other in others) {
			other.trashFromHand(0, 1)
		}
	}
}

/**
 * Trash a card from your hand (if you have one), then choose: +$1, or trash this to reveal your
 * hand for +1 VP per differently named Treasure in it. Trashing this is what pays the VP, so a
 * second play of it (Tiara) can't pay them again, and the hand is revealed after the first trash.
 */
object Investment : KingdomCard("Investment", 4), Treasure {
	override val coinValue = 0 // its +$1 is a choice, not what it makes

	override suspend fun Play.effect() {
		trashFromHand(1)
		when (choose(Choice.entries)) {
			Choice.COINS -> plusCoins(1)
			Choice.VP -> if (trashSelf()) {
				revealHand()
				plusVp(differentTreasuresIn(hand))
			}
		}
	}

	/** The Treasures in [cards], counting each name once. */
	private fun CardQueries.differentTreasuresIn(cards: Iterable<Card>): Int =
		cards.filter { it.isTreasure }.differentlyNamedCount()

	enum class Choice(override val label: String) : Labeled {
		COINS("+\$1"),
		VP("Trash this to reveal your hand for +1 VP per differently named Treasure"),
	}
}

/**
 * $2, +1 Buy, and for the rest of this turn, +1 VP for each Action card you gain (bought or
 * not). Two Collections, or one played twice (Tiara), give +2 VP per Action.
 */
object Collection : KingdomCard("Collection", 5), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
		thisTurn {
			whenGains(player, about = "+1 VP per Action card gained", condition = { it.card.isAction }) { plusVp(1) }
		}
	}
}

/**
 * The player to your left names a card; then gain a card costing up to $5 that hasn't been named
 * for any War Chest this turn. It makes no $. The names add up through the turn, but only block
 * War Chest's gains: the named cards can still be bought or gained other ways.
 */
object WarChest : KingdomCard("War Chest", 5), Treasure {
	override val coinValue = 0 // it gains instead

	class BlockedCards : Extension {
		val named: List<CardDef>
			field = mutableListOf<CardDef>()
		operator fun contains(card: CardDef) = card in named
		operator fun plusAssign(card: CardDef) { named += card }
		override fun shown() = if (named.isEmpty()) null else "cards named for War Chest: ${named.joinToString()}"
	}

	override suspend fun Play.effect() {
		val blocked = turn.extensions.getOrPut(::BlockedCards)
		val affordable = AnyCard costing upTo(5)
		blocked += playerToLeft.nameACard(
			"Name a card $player can't gain with War Chest", NameFor.BLOCK_GAIN, about = player,
			suggestions = game.supply.topCards.map { it.def }.filter { affordable.matches(game, it) && it !in blocked },
		)
		gainCard(affordable.where("that wasn't named for War Chest this turn") { it !in blocked })
	}
}

/**
 * $2, and for the rest of this turn, each time you gain a Victory card you bought, gain a Gold.
 * Only the gain the buy led to counts: not Victory cards gained other ways, nor ones gained
 * before Hoard was played. Played twice (Tiara), two Golds per Victory card.
 */
object Hoard : KingdomCard("Hoard", 6), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		thisTurn {
			whenGains(
				player, about = "a Gold per Victory card bought",
				condition = { it.card.isVictory }, onlyIfBought = true
			) { gain(Gold) }
		}
	}
}

/** The Prosperity cards we have so far. */
val PROSPERITY: List<KingdomPile> = listOf(
	Anvil, Watchtower, Bishop, Clerk, Investment, Monument, Quarry, Tiara, WorkersVillage, Charlatan, City, Collection,
	CrystalBall, Magnate, Mint, Rabble, Vault, WarChest, GrandMarket, Hoard, Bank, Expand, Forge, KingsCourt, Peddler,
)

// ---- 1st edition only ----

/**
 * Makes $2, and as long as it's in play, each card you gain can go onto your deck instead. Being
 * in play is what sets it off: once set off, it still resolves after leaving play (the Mint you
 * gain trashes it first). It's a triggered ability, so it always resolves, and "may" is the
 * question it asks then. It competes with Watchtower for the same gained card: whichever moves
 * the card first leaves the other with nothing to do, so it isn't asked.
 */
object RoyalSeal : KingdomCard("Royal Seal", 5), Treasure {
	override val coinValue = 2

	override fun OngoingScope.whileInPlay() {
		whenGains(player, about = "may put each gained card onto the deck", movesGainedCard = true) { gained -> mayPutOnDeck(gained) }
	}
}

/**
 * $1. Reveal cards from your deck until a Treasure turns up, discard the others, then play the
 * Treasure (in that order). If the deck and discard pile run out first, nothing is played.
 */
object Venture : KingdomCard("Venture", 5), Treasure {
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
object Loan : KingdomCard("Loan", 3), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		val dig = digFor { it.isTreasure }
		for (treasure in dig.found) {
			if (mayDo(Purpose.TRASH, treasure)) trash(treasure) else discard(treasure)
		}
		discardAll(dig)
	}
}

/**
 * Look through your discard pile, and take any number of the Coppers in it into your hand,
 * revealing them. Only cards named Copper: Curses that are Treasures (Charlatan) aren't.
 */
object CountingHouse : KingdomCard("Counting House", 5), Action {
	override suspend fun Play.effect() {
		val coppers = chooseCards(named(Copper), discardPile, Purpose.TAKE_INTO_HAND, 0, ANY_NUMBER)
		reveal(coppers)
		putAllIntoHand(coppers)
	}
}

/**
 * +$2. Each other player may discard a Curse; whoever doesn't gains a Curse and then a Copper,
 * each of them even if the other's pile is empty.
 */
object Mountebank : KingdomCard("Mountebank", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			// Asked of every victim at once; if the Curses run out before one's go, not discarding
			// costs only a Copper, so whoever chose to discard one may think again.
			val curse = chooseOneAhead(
				named(Curse), hand, Purpose.DISCARD, optional = true, suffix = "(or gain a Curse and a Copper)",
				rethink = ifPileRunsOut(Curse) { it != null },
			)
			if (curse == null || !discard(curse)) {
				gain(Curse)
				gain(Copper)
			}
		}
	}
}

/**
 * $3, +1 Buy. The player to your left names a card, and you can't buy it this turn, though you
 * can still gain it other ways. It isn't offered to buy at all.
 */
object Contraband : KingdomCard("Contraband", 5), Treasure {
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
object Talisman : KingdomCard("Talisman", 4), Treasure {
	override val coinValue = 1

	override fun OngoingScope.whileInPlay() {
		whenBuys(
			player,
			about = "gains a copy of each non-Victory card bought for \$4 or less",
			// "$4 or less" has no Potion in it.
			condition = { it.cost <= 4 && potionsIn(it.bought.def) == 0 && !it.bought.isVictory },
		) { purchase -> gainCopyOf(purchase.bought.def) }
	}
}

/**
 * +1 Buy, +$2, and each other player discards down to 3 cards in hand. While it's in play, +1 VP
 * each time you buy a card: from each Goons in play, but only once however many times it was
 * played (Throne Room). Gaining without buying gives nothing.
 */
object Goons : KingdomCard("Goons", 6, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(2)
		attack { discardDownTo(3) }
	}

	override fun OngoingScope.whileInPlay() {
		whenBuys(player, about = "+1 VP per card bought") { plusVp(1) }
	}
}

/**
 * +1 Buy. Trash a card from your hand, then +$1 per Coin token on the Trade Route mat; the +1 Buy
 * and the $ come even with nothing to trash. Setup: a Coin token on each Victory Supply pile.
 * The first time anyone gains a card from that pile, its token moves to the mat, for good: a
 * triggered ability of the gain, which the gainer resolves. Trashing a card from the pile
 * (Lurker) doesn't move it, and nor does gaining a card from the trash.
 */
object TradeRoute : KingdomCard("Trade Route", 3), Action {
	/** Whether a Supply pile still has its Trade Route token: Trade Route's setup puts one on each Victory pile. */
	class Token : Extension {
		var onPile = false
		override fun shown() = if (onPile) "Trade Route token" else null
	}

	/** The Coin tokens on the Trade Route mat, which everyone shares. */
	class Mat : Extension {
		var tokens = 0
		override fun shown() = "Trade Route mat: $tokens Coin token(s)"
	}

	override suspend fun Play.effect() {
		plusBuys(1)
		trashFromHand(1)
		plusCoins(game.extensions.getOrPut(::Mat).tokens)
	}

	override val inGamesUsingThis = listOf(
		GameRule.Setup {
			extensions.getOrPut(::Mat) // there from the start, so it's shown even while empty
			for (pile in supply.piles) {
				// The pile's type, not its top card's: a split pile's are its Randomizer's.
				if (CardType.VICTORY in pile.types) pile.extensions.getOrPut(::Token).onPile = true
			}
		},
		GameRule.GlobalAbilities(
			about = "the first card gained from a pile with a Trade Route token moves it to the mat",
			name = "Trade Route token",
		) {
			// One for every pile setup put a token on, whether the token has moved since or not.
			for (pile in game.supply.piles) {
				val token = pile.extensions.get<Token>() ?: continue
				concerning(pile) {
					whenGains(player, about = "moves the ${pile.name} pile's token to the mat", from = pile, condition = { token.onPile }) {
						token.onPile = false
						val mat = game.extensions.getOrPut(::Mat)
						mat.tokens += 1
						game.record(GameEvent.TradeRouteTokenMoved(pile.name, mat.tokens))
					}
				}
			}
		},
	)
}

/** The Prosperity cards the 2nd edition (2022) removed. */
val PROSPERITY_FIRST_EDITION: List<KingdomPile> =
	listOf(Contraband, CountingHouse, Goons, Loan, Mountebank, RoyalSeal, Talisman, TradeRoute, Venture)
