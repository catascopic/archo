package dominion.cards

import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardSpec
import dominion.game.CardType
import dominion.game.GainLimit
import dominion.game.GameRule
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Labeled
import dominion.game.NameFor
import dominion.game.Occurrence
import dominion.game.Overpay
import dominion.game.Overpayment
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.ScoringScope
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.Trigger
import dominion.game.Victory
import dominion.game.WhenGainThis
import dominion.game.attack
import dominion.game.differentlyNamedCount
import dominion.game.exactly
import dominion.game.fromPile
import dominion.game.named
import dominion.game.ofType
import dominion.game.oneOfEachName
import dominion.game.upTo

// Cornucopia & Guilds (2nd edition, 2024): the two small sets, combined into one. Cornucopia is
// about variety, rewarding differently named cards; Guilds about Coffers and overpaying.
// All of it, with the 1st edition's cards. It was done in rounds, by what each part needed from
// the engine (counting differently named cards, playing a set-aside card at the start of the next
// turn, Coffers, overpaying, piles of their own): see IDEAS.md.

/** +1 Action, +1 Buy, +1 Coffers. */
object CandlestickMaker : KingdomCard("Candlestick Maker", 2), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		plusBuys(1)
		plusCoffers(1)
	}
}

/**
 * +1 Card, +1 Action, +1 Buy. Overpay: +1 Card per $1 overpaid at the end of this turn, after
 * Clean-up has drawn the new hand.
 */
object Farrier : KingdomCard("Farrier", 2), Action, Overpay {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenOverpaid(card: Tracked, overpaid: Overpayment) {
		val cards = overpaid.coins
		if (cards > 0) atEndOfThisTurn(card.card, about = "+$cards ${if (cards == 1) "Card" else "Cards"}") { draw(cards) }
	}
}

/** +1 Card, +1 Action. You may discard a card for +1 Action, then you may discard a card for +1 Buy. */
object Hamlet : KingdomCard("Hamlet", 2), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		// "Discard a card for +1 Action" is "if you do": no card discarded, no bonus.
		if (discard(AnyCard, from = hand, optional = true, suffix = "for +1 Action") != null) plusActions(1)
		if (discard(AnyCard, from = hand, optional = true, suffix = "for +1 Buy") != null) plusBuys(1)
	}
}

/**
 * Trash a card from your hand, then gain 2 cards each costing less than it, one at a time (they
 * can differ). Overpay: gain 2 Action cards each costing exactly what was overpaid, a Potion
 * included, also one at a time. Costs are as they are when each card is gained.
 */
object Stonemason : KingdomCard("Stonemason", 2), Action, Overpay {
	override suspend fun Play.effect() {
		val cheaper = GainLimit.cheaper()
		val trashed = trashFromHand(AnyCard, cheaper) ?: return
		repeat(2) { gainCardFor(trashed, cheaper) }
	}

	override suspend fun PlayerScope.whenOverpaid(card: Tracked, overpaid: Overpayment) {
		repeat(2) { gainCard(ActionCard costing exactly(overpaid.coins, overpaid.potions)) }
	}
}

/**
 * +1 Card. You may trash a card from your hand. Overpay: play this once per $1 overpaid, moving
 * it into play (in the Buy phase, if it was bought then, too late to play Treasures it draws).
 * If something has moved it first (Watchtower), it can't play itself.
 */
object Infirmary : KingdomCard("Infirmary", 3), Action, Overpay {
	override val overpayMovesThis = true

	override suspend fun Play.effect() {
		plusCards(1)
		trashFromHand(0, 1)
	}

	override suspend fun PlayerScope.whenOverpaid(card: Tracked, overpaid: Overpayment) {
		if (overpaid.coins > 0) playNow(card, times = overpaid.coins)
	}
}

/**
 * +1 Action. Reveal your hand: if no two cards in it share a name, +3 Cards, otherwise +1 Card.
 * An empty hand has no two the same, so it draws 3.
 */
object Menagerie : KingdomCard("Menagerie", 3), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		revealHand()
		plusCards(if (hand.differentlyNamedCount() == hand.size) 3 else 1)
	}
}

/**
 * +1 Card, +$1. You may play an Action card from your hand that you don't have a copy of in play,
 * using no Action. Shop itself is in play, so it can't play another Shop. What's in play is
 * checked as you choose: cards that have left play don't count.
 */
object Shop : KingdomCard("Shop", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusCoins(1)
		val notInPlay = ActionCard.where("that you don't have a copy of in play") { it !in inPlay }
		val action = chooseCard(notInPlay, hand, Purpose.PLAY, optional = true) ?: return
		play(action)
	}
}

/**
 * +1 Action. Reveal your top 3 cards; the player to your left picks one of them, which you discard,
 * and the rest go into your hand. With fewer than 3 cards to reveal, they still pick one.
 */
object Advisor : KingdomCard("Advisor", 4), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val revealed = revealFromDeck(3)
		val chosen = playerToLeft.chooseCard(AnyCard, revealed, Purpose.DISCARD_FOR_OPPONENT, optional = false)
		if (chosen != null) discard(chosen)
		putAllIntoHand(revealed)
	}
}

/**
 * +1 Card, +2 Actions. When you gain it, on anyone's turn, you may set aside an Action or Treasure
 * from your hand (it may be this Farmhands, gained to your hand), and play it at the start of your
 * next turn, using no Action, in place of your Action phase. Other when-gain abilities can go
 * first. A Duration played then stays out until the turn after, like any other.
 */
object Farmhands : KingdomCard("Farmhands", 4), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		val chosen = chooseCard(ActionCard or TreasureCard, hand, Purpose.SET_ASIDE, optional = true) ?: return
		playAtStartOfNextTurn(chosen)
	}
}

/**
 * +1 Card, +1 Action. Reveal your top card: if it's an Action, play it (not optional); otherwise
 * it stays there. Overpay: per $1 overpaid, put a card from your discard pile onto your deck,
 * any card (this Herald is there by then), in any order: as many as there are, if fewer.
 */
object Herald : KingdomCard("Herald", 4), Action, Overpay {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val top = revealFromDeck(1).singleOrNull() ?: return
		if (top.isAction) play(top) else putOnDeck(top)
	}

	override suspend fun PlayerScope.whenOverpaid(card: Tracked, overpaid: Overpayment) {
		val chosen = chooseCards(AnyCard, discardPile, Purpose.TOP_DECK, min = overpaid.coins, max = overpaid.coins)
		putOnDeckInOrder(chosen)
	}
}

/** +1 Card, +2 Actions. You may discard a Treasure for +1 Coffers: no Treasure discarded, no Coffers. */
object Plaza : KingdomCard("Plaza", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		if (discard(TreasureCard, from = hand, optional = true) != null) plusCoffers(1)
	}
}

/**
 * Do this twice: trash a card from your hand, then gain a card costing exactly $1 more than it.
 * One card at a time, gain included, so when-trash and when-gain abilities from the first come
 * before the second card is chosen.
 */
object Remake : KingdomCard("Remake", 4), Action {
	override suspend fun Play.effect() {
		val upgrade = GainLimit(+1, exact = true)
		// `repeat(2) { … }` runs the block twice; `return@repeat` ends only this time through,
		// as `continue` would in a loop: with nothing to trash, there's nothing to gain.
		repeat(2) {
			val trashed = trashFromHand(AnyCard, upgrade) ?: return@repeat
			gainCardFor(trashed, upgrade)
		}
	}
}

/**
 * +2 Cards, then discard 2 cards. Each other player gains a Curse unless they reveal a Bane from
 * their hand. Setup: an extra Kingdom pile costing $2 or $3 goes into the Supply, and its cards
 * are the Banes. Reactions to the Attack come first, so a Bane that's a Reaction (Moat) must
 * still be in hand when the Curse comes, to be revealed again.
 */
object YoungWitch : KingdomCard("Young Witch", 4, CardType.ATTACK), Action {
	/**
	 * The Bane pile, chosen at setup. Declared before [inGamesUsingThis], which uses it: an
	 * object's properties are set in the order they're written, and one used before it's set
	 * would still be null.
	 */
	val Bane = GameRule.ExtraKingdomPile("Bane", inSupply = true) { it.printedCostIn(2..3) }

	override val inGamesUsingThis = listOf(Bane)

	override suspend fun Play.effect() {
		plusCards(2)
		discardFromHand(2)
		// Game's setup requires a Bane in every game with Young Witch, so there's always one.
		val bane = checkNotNull(game.cardChosenFor(Bane)) { "A game with Young Witch has no Bane" }
		attack {
			// Asked of every victim at once; if the Curses run out before one's go, not revealing
			// costs nothing, so whoever chose to reveal may think again.
			val revealed = chooseOneAhead(
				fromPile(bane), hand, Purpose.REVEAL, optional = true, suffix = "(the Bane), or gain a Curse",
				rethink = ifPileRunsOut(Curse) { it != null },
			)
			if (revealed != null) reveal(revealed) else gain(Curse)
		}
	}
}

/** +1 Card, +1 Action, +1 Coffers. In games using it, every player starts with 1 Coffers. */
object Baker : KingdomCard("Baker", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoffers(1)
	}

	override val inGamesUsingThis = listOf(
		GameRule.Setup { players.forEach { PlayerScope(this, it).plusCoffers(1) } },
	)
}

/**
 * +2 Coffers. You may trash a card from your hand, and if you do, spend any number of Coffers
 * (none, or more than the 2 just taken) and gain a card costing up to $1 more than it per Coffers
 * spent. Those Coffers still give +$1 each, as spending them always does. With none spent, the
 * gain is still up to the trashed card's cost.
 */
object Butcher : KingdomCard("Butcher", 5), Action {
	override suspend fun Play.effect() {
		plusCoffers(2)
		val trashed = trashFromHand(AnyCard, GainLimit(+spendableCoffers), optional = true) ?: return
		val spent = spendAnyCoffers(subject = trashed) { GainLimit(+it) }
		gainCardFor(trashed, GainLimit(+spent))
	}
}

/** Reveal your top 4 cards. Put one of each differently named card among them into your hand, and discard the rest. */
object Carnival : KingdomCard("Carnival", 5), Action {
	override suspend fun Play.effect() {
		val revealed = revealFromDeck(4)
		putAllIntoHand(revealed.oneOfEachName())
		discardAll(revealed)
	}
}

/**
 * +2 Cards, +1 Action, then discard a card. Setup: an unused Kingdom pile costing $3 or $4 is put
 * outside the Supply. When you gain a Ferryman, you gain one of those. Only Ferryman gains from
 * that pile, and it never counts as an empty Supply pile.
 */
object Ferryman : KingdomCard("Ferryman", 5), Action, WhenGainThis {
	/** Ferryman's pile, chosen at setup. Before [inGamesUsingThis], as for [YoungWitch.Bane]. */
	val FerrymanPile = GameRule.ExtraKingdomPile("Ferryman's pile", inSupply = false) { it.printedCostIn(3..4) }

	override val inGamesUsingThis = listOf(FerrymanPile)

	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(1)
		discardFromHand(1)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		val pile = checkNotNull(game.pile(FerrymanPile)) { "A game with Ferryman has no Ferryman pile" }
		gainFrom(pile)
	}
}

/**
 * +2 Coffers. Each other player discards down to 3 cards in hand. In games using it, whenever
 * anyone gains a card in an Action phase, theirs or anyone else's, they draw a card: one per card
 * gained, whether or not anyone has a Footpad. The start of a turn counts as its Action phase. A
 * draw can take the gained card itself, if it was gained onto the deck.
 */
object Footpad : KingdomCard("Footpad", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoffers(2)
		attack { discardDownTo(3) }
	}

	const val FOOTPAD_EFFECT = "anyone who gains a card in an Action phase draws a card"

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = FOOTPAD_EFFECT) {
			whenGains(
				player, about = "draws a card",
				condition = { game.currentTurn?.phase?.isActionPhase == true }
			) { draw(1) }
		},
	)
}

/**
 * Makes no $. Gain a card costing up to $1 per differently named card you have in play, counting
 * this, as it's played (so it's best played last). If that gained card is a Victory card, trash
 * this, even if something has moved the gained card since. If nothing was gained, nothing is
 * trashed. Played twice (Tiara), it counts again, without itself if the first gain trashed it.
 */
object HornOfPlenty : KingdomCard("Horn of Plenty", 5), Treasure {
	override val coinValue = 0 // it gains instead

	override suspend fun Play.effect() {
		val gained = gainCard(AnyCard costing upTo(inPlay.differentlyNamedCount())) ?: return
		if (gained.card.isVictory) trashSelf()
	}
}

/**
 * +1 Card, +1 Action. Reveal your hand, then reveal cards from your deck until one turns up that
 * isn't a copy of a card in your hand. Put that one into your hand and discard the rest.
 */
object HuntingParty : KingdomCard("Hunting Party", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		revealHand()
		val dig = digFor { it.def !in hand }
		putAllIntoHand(dig.found)
		discardAll(dig)
	}
}

/**
 * +$2. Each other player discards their top card. A Victory card gives them a Curse; anything else,
 * you choose whether they gain a copy or you do (Potion cards included). If that card's pile is
 * empty, or it has none, nobody gains a copy and you aren't asked.
 */
object Jester : KingdomCard("Jester", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			val discarded = discardFromDeck() ?: return@attack
			if (discarded.isVictory) {
				gain(Curse)
			} else if (game.supply.pileFor(discarded.def) != null) {
				// Not logged as a choice: the gain right after says who it was, in words that don't need "they" explained.
				val whoGains = attacker.choose(Choice.entries, "$player discarded ${discarded.def}: who gains a copy?", subject = discarded, inLog = false)
				when (whoGains) {
					Choice.THEY_GAIN -> gainCopyOf(discarded.def)
					Choice.YOU_GAIN -> attacker.gainCopyOf(discarded.def)
				}
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		THEY_GAIN("They gain a copy"),
		YOU_GAIN("You gain a copy"),
	}
}

/**
 * +1 Card, +1 Action, +$1. You may set aside a Province from your hand to gain any Reward you
 * like, to your hand; the Province is discarded in Clean-up. Setup: the Reward pile, outside the
 * Supply, with one of each Reward in a 2-player game and two of each otherwise. With no Rewards
 * left, the Province can still be set aside, for nothing.
 */
object Joust : KingdomCard("Joust", 5), Action {
	/** The Reward pile. Before [inGamesUsingThis], as for [YoungWitch.Bane]. */
	val Rewards = GameRule.PileOutsideSupply("Rewards") { players -> REWARDS.flatMap { reward -> List(if (players == 2) 1 else 2) { reward } } }

	override val inGamesUsingThis = listOf(Rewards)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
		val province = chooseCard(named(Province), hand, Purpose.SET_ASIDE, optional = true) ?: return
		val provinceAside = setAsideFaceUp(province, "set aside with Joust")
		atStartOfCleanUp { discard(provinceAside) }
		val rewards = checkNotNull(game.pile(Rewards)) { "A game with Joust has no Rewards" }
		val reward = chooseCard(
			ofType(CardType.REWARD), rewards.oneOfEachName(), Purpose.GAIN,
			optional = false, suffix = "to your hand", source = null
		)?: return
		gain(reward, dest = hand)
	}
}

/**
 * Name a card, then reveal cards from your deck until 3 turn up that aren't named that. Put those
 * 3 into your hand and discard the rest. It isn't drawing, so nothing that changes draws applies.
 */
object Journeyman : KingdomCard("Journeyman", 5), Action {
	override suspend fun Play.effect() {
		val named = nameACard("Name a card for Journeyman to skip", NameFor.SKIP)
		val dig = digFor(3) { it.def != named }
		putAllIntoHand(dig.found)
		discardAll(dig)
	}
}

/**
 * +1 Buy, +$1. At the end of your Buy phase this turn, +1 Coffers for each card you gained in that
 * Buy phase: bought or not, and before it was played too. Too late to spend them on a buy. Played
 * twice (Throne Room), it gives them twice.
 */
object MerchantGuild : KingdomCard("Merchant Guild", 5), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(1)
		atEndOfBuyPhase { plusCoffers(gainedThisTurn(Phase.BUY).size) }
	}
}

/**
 * Gain a Gold. Each other player gains a Curse, and if they did, draws a card: one at a time, each
 * finishing before the next. Gaining a Curse that Watchtower then trashes still counts; none left,
 * or Possession taking it, doesn't. The others gain their Curses even if there's no Gold.
 */
object Soothsayer : KingdomCard("Soothsayer", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		gain(Gold)
		attack {
			if (gain(Curse) != null) draw(1)
		}
	}
}

/** Worth 2 VP for every 5 differently named cards you have, rounded down, counting itself. */
object Fairgrounds : KingdomCard("Fairgrounds", 6), Victory {
	override fun ScoringScope.victoryPoints(card: Card) = 2 * (cards.differentlyNamedCount() / 5)
}

/** The Cornucopia & Guilds cards we have so far. */
val CORNUCOPIA_GUILDS: List<KingdomPile> = listOf(
	CandlestickMaker, Farrier, Hamlet, Stonemason, Infirmary, Menagerie, Shop, Advisor, Farmhands, Herald, Plaza, Remake,
	YoungWitch, Baker, Butcher, Carnival, Ferryman, Footpad, HornOfPlenty, HuntingParty, Jester, Joust, Journeyman,
	MerchantGuild, Soothsayer, Fairgrounds,
)

// ---- Rewards ----
// Not Kingdom cards: Joust's Reward pile, outside the Supply. Each costs $0, and isn't in the
// Supply ("$0*").

/** A non-Reward card of [spec]'s kind, for Coronet. */
private fun nonReward(spec: CardSpec) = spec except CardType.REWARD

/**
 * An Action and a Treasure, in any phase. You may play a non-Reward Action from your hand twice;
 * then you may play a non-Reward Treasure from your hand twice. Coronet makes no $ of its own.
 */
object Coronet : CardDef("Coronet", 0, CardType.REWARD), Action, Treasure {
	override val coinValue = 0

	override suspend fun Play.effect() {
		chooseCard(nonReward(ActionCard), hand, Purpose.PLAY, optional = true)
			?.let { playAsThroneRoom(it, times = 2) }
		chooseCard(nonReward(TreasureCard), hand, Purpose.PLAY, optional = true)
			?.let { playAsThroneRoom(it, times = 2) }
	}
}

/** Choose two different ones, done in this order: +2 Cards; +2 Actions; +$2; gain 4 Silvers. */
object Courser : CardDef("Courser", 0, CardType.REWARD), Action {
	override suspend fun Play.effect() {
		for (pick in chooseSeveral(Choice.entries, 2)) {
			when (pick) {
				Choice.CARDS -> plusCards(2)
				Choice.ACTIONS -> plusActions(2)
				Choice.COINS -> plusCoins(2)
				Choice.SILVERS -> repeat(4) { gain(Silver) }
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		CARDS("+2 Cards"),
		ACTIONS("+2 Actions"),
		COINS("+\$2"),
		SILVERS("Gain 4 Silvers"),
	}
}

/** +2 Actions, +2 Buys, gain a Gold. Worth 1 VP per Gold you have. */
object Demesne : CardDef("Demesne", 0, CardType.REWARD), Action, Victory {
	override suspend fun Play.effect() {
		plusActions(2)
		plusBuys(2)
		gain(Gold)
	}

	override fun ScoringScope.victoryPoints(card: Card) = count(Gold)
}

/** +1 Card per differently named Action card you have in play, this one included. */
object Housecarl : CardDef("Housecarl", 0, CardType.REWARD), Action {
	override suspend fun Play.effect() {
		plusCards(inPlay.filter { it.isAction }.differentlyNamedCount())
	}
}

/** A Treasure: +2 Coffers, then +$1 per Coffers you have, those 2 included. */
object HugeTurnip : CardDef("Huge Turnip", 0, CardType.REWARD), Treasure {
	override val coinValue = 0

	override suspend fun Play.effect() {
		plusCoffers(2)
		plusCoins(player.coffers)
	}
}

/** +1 Buy. This turn, cards cost $2 less (each Renown played lowers them again). */
object Renown : CardDef("Renown", 0, CardType.REWARD), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		thisTurn { reduceCosts(2) }
	}
}

/** Joust's Rewards, one of each. */
val REWARDS: List<CardDef> = listOf(Coronet, Courser, Demesne, Housecarl, HugeTurnip, Renown)

// ---- 1st edition only ----
// Their overpay abilities follow the 2022 rules, as when-gain abilities, like the 2nd edition's.

/**
 * Name a card. Reveal your top 3 cards, trash the ones with that name (all at once), and put the
 * rest back in any order. Overpay: per $1 overpaid, look at your top card and trash it, discard
 * it or put it back: one at a time, so a card put back is looked at again.
 */
object Doctor : KingdomCard("Doctor", 3), Action, Overpay {
	override suspend fun Play.effect() {
		val named = nameACard("Name a card for Doctor to trash", NameFor.TRASH)
		val revealed = revealFromDeck(3)
		trashAll(revealed.filter { it.def == named })
		putBackInAnyOrder(revealed)
	}

	override suspend fun PlayerScope.whenOverpaid(card: Tracked, overpaid: Overpayment) {
		repeat(overpaid.coins) {
			val top = lookAtTopOfDeck() ?: return
			when (choose(Choice.entries, "You look at your top card, ${top.def}: what do you do with it?", subject = top)) {
				Choice.TRASH -> trash(top)
				Choice.DISCARD -> discard(top)
				Choice.PUT_BACK -> putOnDeck(top)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		TRASH("Trash it"),
		DISCARD("Discard it"),
		PUT_BACK("Put it back"),
	}
}

/**
 * +1 Action. Each player, you first, may reveal a Province from their hand. If you do, you
 * discard it and gain any Prize or a Duchy onto your deck. Then, if no one else did, +1 Card
 * (the card you gained, if any) and +$1. Everyone reveals before you choose what to gain.
 * Setup: the Prize pile, outside the Supply, one of each Prize.
 */
object Tournament : KingdomCard("Tournament", 4), Action {
	/** The Prize pile. Before [inGamesUsingThis], as for [YoungWitch.Bane]. */
	val Prizes = GameRule.PileOutsideSupply("Prizes") { PRIZES }

	override val inGamesUsingThis = listOf(Prizes)

	override suspend fun Play.effect() {
		plusActions(1)
		val revealedProvince = reveal(named(Province), from = hand, optional = true)
		// `count`, not `any`: `any` would stop asking at the first player who reveals one.
		val othersRevealing = others.count { it.reveal(named(Province), from = it.hand, optional = true) != null }
		if (revealedProvince != null) {
			discard(revealedProvince)
			val prizes = game.pile(Prizes)?.oneOfEachName().orEmpty()
			val duchy = listOfNotNull(game.supply.pileFor(Duchy)?.top)
			chooseCard(
				"Gain a Prize or a Duchy onto your deck", 
				prizes + duchy, Purpose.GAIN, optional = false
			)?.let { gain(it, dest = deck) }
		}
		if (othersRevealing == 0) {
			plusCards(1)
			plusCoins(1)
		}
	}
}

/** $1. Overpay: gain a Silver per $1 overpaid. */
object Masterpiece : KingdomCard("Masterpiece", 3), Treasure, Overpay {
	override val coinValue = 1

	override suspend fun PlayerScope.whenOverpaid(card: Tracked, overpaid: Overpayment) {
		repeat(overpaid.coins) { gain(Silver) }
	}
}

/**
 * +2 Actions. Reveal cards from your deck until an Action or a Treasure turns up: put it into your
 * hand and discard the rest. It isn't drawing, so nothing that changes draws applies (Farming
 * Village 2).
 */
object FarmingVillage : KingdomCard("Farming Village", 4), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		val dig = digFor { it.isAction || it.isTreasure }
		putAllIntoHand(dig.found)
		discardAll(dig)
	}
}

/**
 * +$2. Each other player reveals cards from their deck until a Victory card or a Curse turns up,
 * puts it back on top and discards the rest. One who finds neither discards everything revealed.
 */
object FortuneTeller : KingdomCard("Fortune Teller", 3, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			val dig = digFor { it.isVictory || it.isCurse }
			for (card in dig.found) putOnDeck(card)
			discardAll(dig)
		}
	}
}

/**
 * Reveal your top 4 cards and discard them, then +$1 for each differently named card among them.
 * With fewer than 4 to reveal (after shuffling), it counts the ones there were.
 */
object Harvest : KingdomCard("Harvest", 5), Action {
	override suspend fun Play.effect() {
		val revealed = revealFromDeck(4)
		val names = revealed.differentlyNamedCount()
		discardAll(revealed)
		plusCoins(names)
	}
}

/**
 * +1 Buy, +$3. Discard 2 cards (just 1 if that's all you have). When another player plays an
 * Attack, you may first set this aside from your hand: then at the start of your next turn, +1
 * Card and it comes back to your hand. Setting it aside isn't revealing it, and several can be.
 */
object HorseTraders : KingdomCard("Horse Traders", 4, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(3)
		discardFromHand(2)
	}

	override fun PlayerScope.onAttackPlayed(occurrence: Occurrence.AttackPlayed, card: Card): Response? {
		if (player == occurrence.attack.player || card !in hand) return null
		return Response(card) {
			val setAside = setAsideFaceUp(card, "set aside with Horse Traders")
			atStartOfNextTurn(setAside) {
				plusCards(1)
				moveSelf(hand)
			}
		}
	}
}

/**
 * You may trash a Treasure from your hand. Each other player with 5 or more cards in hand then
 * discards a copy of it, or reveals their hand to show they have none. You gain a Treasure costing
 * up to $3 more than it onto your deck. Trashing nothing, nothing else happens.
 */
object Taxman : KingdomCard("Taxman", 4, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		val upgrade = GainLimit(+3, gains = TreasureCard)
		val treasure = trashFromHand(TreasureCard, upgrade, optional = true) ?: return
		attack {
			if (hand.size >= 5) {
				val copy = hand.find(treasure.def)
				if (copy != null) discard(copy) else revealHand()
			}
		}
		gainCardFor(treasure, upgrade, dest = deck)
	}
}

/** The Cornucopia and Guilds cards the 2nd edition (2024) removed. */
val CORNUCOPIA_GUILDS_FIRST_EDITION: List<KingdomPile> =
	listOf(Doctor, FarmingVillage, FortuneTeller, Harvest, HorseTraders, Masterpiece, Taxman, Tournament)

// ---- Prizes (1st edition) ----
// Not Kingdom cards: Tournament's Prize pile, outside the Supply, one of each. Each costs $0,
// and isn't in the Supply ("$0*").

/** +1 Action. Gain a Gold onto your deck. */
object BagOfGold : CardDef("Bag of Gold", 0, CardType.PRIZE), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		gain(Gold, dest = deck)
	}
}

/** $2, and +$1 per Action you have left to use (Actions, not Action cards). */
object Diadem : CardDef("Diadem", 0, CardType.PRIZE), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		plusCoins(actions)
	}
}

/** +2 Cards. Gain an Estate. Each other player gains a Curse, then discards down to 3 cards in hand. */
object Followers : CardDef("Followers", 0, CardType.ATTACK, CardType.PRIZE), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		gain(Estate)
		attack {
			gain(Curse)
			discardDownTo(3)
		}
	}
}

/** +1 Buy. This turn, cards cost $2 less (the 2022 version: playing it, not having it in play). */
object Princess : CardDef("Princess", 0, CardType.PRIZE), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		thisTurn { reduceCosts(2) }
	}
}

/**
 * Choose two different ones, done in this order: +2 Cards; +2 Actions; +$2; gain 4 Silvers and
 * put your deck into your discard pile (which isn't discarding it).
 */
object TrustySteed : CardDef("Trusty Steed", 0, CardType.PRIZE), Action {
	override suspend fun Play.effect() {
		for (pick in chooseSeveral(Choice.entries, 2)) {
			when (pick) {
				Choice.CARDS -> plusCards(2)
				Choice.ACTIONS -> plusActions(2)
				Choice.COINS -> plusCoins(2)
				Choice.SILVERS -> {
					repeat(4) { gain(Silver) }
					putDeckIntoDiscardPile()
				}
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		CARDS("+2 Cards"),
		ACTIONS("+2 Actions"),
		COINS("+\$2"),
		SILVERS("Gain 4 Silvers and put your deck into your discard pile"),
	}
}

/** Tournament's Prizes, one of each. */
val PRIZES: List<CardDef> = listOf(BagOfGold, Diadem, Followers, Princess, TrustySteed)
