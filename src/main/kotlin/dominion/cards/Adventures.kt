package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Bonus
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardRule
import dominion.game.CardType
import dominion.game.GainLimit
import dominion.game.GameRule
import dominion.game.Occurrence
import dominion.game.Response
import dominion.game.ScoringScope
import dominion.game.Traveller
import dominion.game.Trigger
import dominion.game.Victory
import dominion.game.upTo
import dominion.game.Extension
import dominion.game.ofType
import dominion.game.named
import dominion.game.EventScope
import dominion.game.Event
import dominion.game.Event.Limit
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Labeled
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.PileToken
import dominion.game.PlaysItselfOnAttack
import dominion.game.Purpose
import dominion.game.TreasureCard
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.WhenGainThis
import dominion.game.attack
import dominion.game.between
import dominion.game.exactly
import dominion.game.actionSupplyPiles
import dominion.game.moveEstateToken
import dominion.game.moveToken
import dominion.game.tokensOn

// Adventures (2015, with the errata since): Durations, Reserves and Travellers, and the Events
// and tokens the later rounds add. See IDEAS.md, "Adventures", for the rounds.

/**
 * A player's Journey token: face up or face down. It starts face up, and Giant and Ranger turn
 * it over each time they're played, whatever turned it last. Kept with the player, and shown
 * in their status once it's been used.
 */
class JourneyToken : Extension {
	var faceUp = true
		private set

	/** Turns the token over, and says whether it's face up now. */
	fun turnOver(): Boolean {
		faceUp = !faceUp
		return faceUp
	}

	override fun shown() = "Journey token: face ${if (faceUp) "up" else "down"}"
}

/** Turns this player's Journey token over, and says whether it's face up now. */
private fun PlayerScope.turnJourneyTokenOver(): Boolean = player.extensions.getOrPut(::JourneyToken).turnOver()

/**
 * Now and at the start of your next turn, one of three: +$1, trash a card from your hand, or
 * gain a Silver. Each time is a choice of its own.
 */
object Amulet : KingdomCard("Amulet", 3, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		amulet()
		atStartOfNextTurn { amulet() }
	}

	private suspend fun Play.amulet() {
		when (choose(Choice.entries)) {
			Choice.COINS -> plusCoins(1)
			Choice.TRASH -> trashFromHand(1)
			Choice.SILVER -> gain(Silver)
		}
	}

	enum class Choice(override val label: String) : Labeled {
		COINS("+\$1"),
		TRASH("Trash a card from your hand"),
		SILVER("Gain a Silver"),
	}
}

/**
 * +1 Card, +1 Action, +$1. Discards any number of cards, then may gain a card costing exactly
 * $1 per card discarded, onto the deck: none discarded allows a card costing $0 (Copper).
 */
object Artificer : KingdomCard("Artificer", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
		val discarded = discardFromHand(0, ANY_NUMBER)
		gainCard(AnyCard costing exactly(discarded.size), dest = deck, optional = true)
	}
}

/**
 * Each other player it affects takes their −$1 token. +1 Buy, and cards cost $1 less this turn;
 * at the start of your next turn, the same again.
 */
object BridgeTroll : KingdomCard("Bridge Troll", 5, CardType.ATTACK, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		attack { takeMinusCoinToken() }
		plusBuys(1)
		thisTurn { reduceCosts(1) }
		atStartOfNextTurn {
			plusBuys(1)
			thisTurn { reduceCosts(1) }
		}
	}
}

/**
 * +1 Card, +1 Action, and +$1 at the start of your next turn. When another player plays an Attack,
 * you may first play it from your hand: then the +1 Action is wasted (it's not your turn), the
 * +$1 comes on your next turn, and it stays in play until that turn's Clean-up.
 */
object CaravanGuard : KingdomCard("Caravan Guard", 3, CardType.DURATION, CardType.REACTION), Action, PlaysItselfOnAttack {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		atStartOfNextTurn { plusCoins(1) }
	}
}

/** $1, and onto your Tavern mat. Called after you play an Action card: +2 Actions, and no $. */
object CoinOfTheRealm : KingdomCard("Coin of the Realm", 2, CardType.RESERVE), Treasure, Trigger {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onCardPlayed(occurrence: Occurrence.CardPlayed, card: Card): Response? =
		if (occurrence.play.player == player && occurrence.play.card.isAction) mayCall(card) { plusActions(2) } else null
}

/** Onto your Tavern mat. Worth 4 VP if it's on your Tavern mat at the end of the game, otherwise 0. It's never called. */
object DistantLands : KingdomCard("Distant Lands", 5, CardType.RESERVE), Action, Victory {
	override suspend fun Play.effect() {
		moveSelf(tavernMat)
	}

	override fun ScoringScope.worth(card: Card) = if (zoneOf(card) == tavernMat) 4 else 0
}

/** +1 Action. Now and at the start of your next turn: +2 Cards, then discard 2 cards. */
object Dungeon : KingdomCard("Dungeon", 3, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		drawThenDiscard()
		atStartOfNextTurn { drawThenDiscard() }
	}

	private suspend fun Play.drawThenDiscard() {
		plusCards(2)
		discardFromHand(2)
	}
}

/**
 * Onto your Tavern mat. Called when you gain a card costing up to $6 (as it costs then), on
 * anyone's turn: gain a copy of it. Several can be called for one gain.
 */
object Duplicate : KingdomCard("Duplicate", 4, CardType.RESERVE), Action, Trigger {
	override suspend fun Play.effect() {
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? {
		val gained = occurrence.gained.card
		return if (occurrence.gainer == player && (AnyCard costing upTo(6)).matches(game, gained)) mayCall(card) { gainCopyOf(gained.def) } else null
	}
}

/**
 * +2 Cards. Sets aside up to 2 cards from your hand face down, and puts them into your hand at
 * the start of your next turn. With none set aside, nothing is set up, so it's discarded this turn.
 */
object Gear : KingdomCard("Gear", 3, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		val chosen = chooseCards(AnyCard, hand, Purpose.SET_ASIDE, max = 2, suffix = "face down, to take back next turn")
		if (chosen.isEmpty()) return
		val setAside = chosen.map { setAsideFaceDown(it, "set aside with Gear") }
		atStartOfNextTurn { for (card in setAside) putIntoHand(card) }
	}
}

/**
 * At the start of each of your turns for the rest of the game, +1 Card, starting this turn if
 * it's played at the start of it. It stays in play for good, and so does a throne-room that
 * played it: each play adds its own +1 Card.
 */
object Hireling : KingdomCard("Hireling", 6, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		atStartOfEachTurn { plusCards(1) }
	}
}

/**
 * Turns your Journey token over. Face down: +$1. Face up: +$5, and each other player it affects
 * reveals their top card, trashes it if it costs $3 to $6, and otherwise discards it and gains
 * a Curse. One with no card to reveal, even after shuffling, gains a Curse.
 */
object Giant : KingdomCard("Giant", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		if (!turnJourneyTokenOver()) {
			plusCoins(1)
			return
		}
		plusCoins(5)
		attack {
			val top = revealFromDeck(1).top
			when {
				top == null -> gain(Curse)
				(AnyCard costing between(3, 6)).matches(game, top) -> trash(top)
				else -> {
					discard(top)
					gain(Curse)
				}
			}
		}
	}
}

/**
 * +1 Card, +1 Action, and onto your Tavern mat. Called at the start of your turn: discard your
 * hand (even an empty one) and draw 5 cards.
 */
object Guide : KingdomCard("Guide", 3, CardType.RESERVE), Action, Trigger {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onTurnStarting(occurrence: Occurrence.TurnStarting, card: Card): Response? =
		if (occurrence.player == player) {
			mayCall(card) {
				discardAll(hand)
				draw(5)
			}
		} else {
			null
		}
}

/**
 * At the start of your next turn, +3 Cards. Until then, each other player it affects, whenever
 * they gain a card they bought, puts their whole hand onto their deck in any order: after
 * gaining it, so a card gained to their hand goes too.
 */
object HauntedWoods : KingdomCard("Haunted Woods", 5, CardType.ATTACK, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		atStartOfNextTurn { plusCards(3) }
		attack {
			val victim = player
			attacker.untilNextTurn {
				whenGains(
					victim, about = "$victim puts their hand onto their deck on gaining a card they bought",
					doneBy = victim, onlyIfBought = true,
				) {
					if (!hand.isEmpty()) putOnDeckInOrder(hand.toList(), "Put your hand onto your deck in any order")
				}
			}
		}
	}
}

/** +2 Cards, +2 Actions. When you gain this, each other player draws a card. */
object LostCity : KingdomCard("Lost City", 5), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		for (player in others) player.draw(1)
	}
}

/**
 * +1 Card, +1 Action. Reveals the top card of your deck: a Treasure goes into your hand; an
 * Action or Victory card gains you a Magpie. A card that's both does both. One that's neither,
 * or isn't a Treasure, goes back on top first.
 */
object Magpie : KingdomCard("Magpie", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val top = revealFromDeck(1).top ?: return
		if (game.isType(top, CardType.TREASURE)) putIntoHand(top) else putOnDeck(top)
		if (game.isType(top, CardType.ACTION) || game.isType(top, CardType.VICTORY)) gain(Magpie)
	}
}

/**
 * +1 Buy, +$2, and you may put your deck into your discard pile. When it's the first card you
 * gain in your Buy phase, gain a card costing up to $4, and each other player gains a copy of
 * it. Only in your own Buy phase: a Messenger gained on another player's turn does nothing. If
 * you gained nothing (none left, or Possession took it), nobody gains a copy.
 */
object Messenger : KingdomCard("Messenger", 4), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(2)
		if (!deck.isEmpty() && yesNo("Put your deck into your discard pile?", Messenger)) putDeckIntoDiscardPile()
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		if (isYourTurn(inPhase = Phase.BUY) && gainedThisTurn(Phase.BUY).first() == card.card) {
			val gained = gainCardCostingUpTo(4) ?: return
			for (player in others) player.gainCopyOf(gained.card.def)
		}
	}
}

/**
 * Either puts a Copper from your hand onto your Tavern mat (nothing, with none in hand), or
 * gives +$1 per Copper on your Tavern mat. The option says how much that is now.
 */
object Miser : KingdomCard("Miser", 4), Action {
	override suspend fun Play.effect() {
		val onMat = tavernMat.count { it.def == Copper }
		val label = {
			choice: Choice ->
			if (choice == Choice.COINS) "+\$$onMat (+\$1 per Copper on your Tavern mat)"
			else choice.label
		}
		when (choose(Choice.entries, label = label)) {
			Choice.COPPER -> hand.find(Copper)?.let { game.move(it, tavernMat) }
			Choice.COINS -> plusCoins(onMat)
		}
	}

	enum class Choice(override val label: String) : Labeled {
		COPPER("Put a Copper from your hand onto your Tavern mat"),
		COINS("+\$1 per Copper on your Tavern mat"),
	}
}

/**
 * +1 Card, +1 Action. Discarded from play, it may be exchanged for a Treasure Hunter, the first
 * step of its line: Treasure Hunter, Warrior, Hero, Champion. A game with Page has those four
 * piles, 5 cards each, outside the Supply.
 */
object Page : KingdomCard("Page", 2, CardType.TRAVELLER), Action, Traveller {
	override val upgrade = TreasureHunter
	override val inGamesUsingThis = listOf(TreasureHunter.Pile, Warrior.Pile, Hero.Pile, Champion.Pile)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
	}
}

/**
 * +1 Buy, +$1. Discarded from play, it may be exchanged for a Soldier, the first step of its
 * line: Soldier, Fugitive, Disciple, Teacher. A game with Peasant has those piles, 5 cards each,
 * outside the Supply.
 */
object Peasant : KingdomCard("Peasant", 2, CardType.TRAVELLER), Action, Traveller {
	override val upgrade = Soldier
	override val inGamesUsingThis = listOf(Soldier.Pile, Fugitive.Pile, Disciple.Pile, Teacher.Pile)

	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(1)
	}
}

/**
 * +1 Card, +2 Actions. When you gain this, gain another Port: that one's own when-gain doesn't
 * trigger, so it doesn't bring a third. Its pile has 12 cards (Rules § I, "Special setup").
 */
object Port : KingdomCard("Port", 4), Action, WhenGainThis {
	override val pileSize = 12

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		gainWithoutItsWhenGain(Port)
	}
}

/** +1 Buy. Turns your Journey token over; then if it's face up, +5 Cards. */
object Ranger : KingdomCard("Ranger", 4), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		if (turnJourneyTokenOver()) plusCards(5)
	}
}

/** +1 Card, +1 Action, and onto your Tavern mat. Called at the start of your turn: trash a card from your hand. */
object Ratcatcher : KingdomCard("Ratcatcher", 2, CardType.RESERVE), Action, Trigger {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onTurnStarting(occurrence: Occurrence.TurnStarting, card: Card): Response? =
		if (occurrence.player == player) mayCall(card) { trashFromHand(1) } else null
}

/**
 * +1 Action. Trashes this or a card from your hand, then looks at one card from the top of your
 * deck per $1 the trashed card costs (now, after any cost reduction), puts one of them into your
 * hand and discards the rest. Played when it can't move itself (Throne Room's second play), it
 * offers only cards from your hand, and choosing none is choosing Raze: nothing happens.
 */
object Raze : KingdomCard("Raze", 2), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val options = listOfNotNull(card.takeIf { canMoveSelf }) + hand.toList()
		val source = if (canMoveSelf) "(this Raze or one from your hand)" else "from your hand"
		val trashed = chooseCard(AnyCard, options, Purpose.TRASH, optional = !canMoveSelf, source = source)
			?: return
		if (!trash(trashed)) return
		val looking = lookAtFromDeck(costOf(trashed.def).coins)
		val kept = chooseCard(AnyCard, looking, Purpose.TAKE_INTO_HAND, optional = false) ?: return
		putIntoHand(kept)
		discardAll(looking)
	}
}

/** $2. Each other player it affects puts their −1 Card token on their deck. */
object Relic : KingdomCard("Relic", 5, CardType.ATTACK), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		attack { putMinusCardTokenOnDeck() }
	}
}

/**
 * +1 Action, and onto your Tavern mat. Called after you play an Action card that's still in
 * play: replay it, as a throne-room does, so it stays in play with a Duration it replays. Not
 * after calling a card, nor after a Duration's ability from an earlier turn: those aren't plays.
 */
object RoyalCarriage : KingdomCard("Royal Carriage", 5, CardType.RESERVE), Action, Trigger {
	override suspend fun Play.effect() {
		plusActions(1)
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onCardPlayed(occurrence: Occurrence.CardPlayed, card: Card): Response? {
		val played = occurrence.play
		val stillInPlay = game.isTrackable(played.thisCard)
		return if (played.player == player && played.card.isAction && stillInPlay) {
			mayCall(card, alsoNeeds = listOf(played.thisCard)) { playAsThroneRoom(played.card, times = 1, firstIsReplay = true) }
		} else {
			null
		}
	}
}

/**
 * +1 Action. Plays up to 3 Treasures from your hand (ones they play themselves, like
 * Counterfeit's, come on top). Then +1 Card, and pays all your $ for +1 Card per $1. Potions
 * aren't $, so they stay.
 */
object Storyteller : KingdomCard("Storyteller", 5), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		for (treasure in chooseCards(TreasureCard, hand, Purpose.PLAY, max = 3)) {
			if (treasure in hand) play(treasure)
		}
		plusCards(1)
		val paid = coins
		minusCoins(paid)
		plusCards(paid)
	}
}

/**
 * At the start of your next turn, +$3. Until then, each other player it affects gains a Curse
 * whenever they gain a card they bought. Two Swamp Hags mean two Curses.
 */
object SwampHag : KingdomCard("Swamp Hag", 5, CardType.ATTACK, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		atStartOfNextTurn { plusCoins(3) }
		attack {
			val victim = player
			attacker.untilNextTurn {
				whenGains(victim, about = "$victim gains a Curse on gaining a card they bought", doneBy = victim, onlyIfBought = true) {
					gain(Curse)
				}
			}
		}
	}
}

/**
 * +1 Action, and onto your Tavern mat. Called at the start of your turn: trash a card from your
 * hand, and gain a card costing up to $1 more than it, to your hand.
 */
object Transmogrify : KingdomCard("Transmogrify", 4, CardType.RESERVE), Action, Trigger {
	private val upgrade = GainLimit(+1)

	override suspend fun Play.effect() {
		plusActions(1)
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onTurnStarting(occurrence: Occurrence.TurnStarting, card: Card): Response? =
		if (occurrence.player == player) {
			mayCall(card) {
				val trashed = trashFromHand(AnyCard, upgrade) ?: return@mayCall
				gainCardFor(trashed, upgrade, dest = hand)
			}
		} else {
			null
		}
}

/** $2. When played, gains a Gold and then a Copper; with no Golds left, still the Copper. */
object TreasureTrove : KingdomCard("Treasure Trove", 5), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		gain(Gold)
		gain(Copper)
	}
}

/**
 * +1 Buy, +$4, and onto your Tavern mat. At the end of your Buy phase, with $2 or more unspent,
 * you may discard it from the mat. It's never called.
 */
object WineMerchant : KingdomCard("Wine Merchant", 5, CardType.RESERVE), Action, Trigger {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(4)
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onBuyPhaseEnded(occurrence: Occurrence.BuyPhaseEnded, card: Card): Response? {
		val unspent = turn.coins
		return if (occurrence.player == player && card in tavernMat && unspent >= 2) {
			val onMat = game.track(card)
			Response(card, needs = listOf(onMat)) { discard(onMat) }
		} else {
			null
		}
	}
}

// ---- Traveller upgrades: outside the Supply, in piles of 5 that Page and Peasant bring ----
//
// Each is exchanged for the next card in its line when discarded from play ([Traveller]). Their
// costs are printed with a "*", which only says they aren't in the Supply.

/**
 * +1 Action, +$1. Gains a Silver for each card the player to your right gained on their last
 * turn: the whole turn, from before it ended, not anything gained since.
 */
object TreasureHunter : CardDef("Treasure Hunter", 3, CardType.TRAVELLER), Action, Traveller {
	val Pile = GameRule.PileOutsideSupply(TreasureHunter, 5)
	override val upgrade = Warrior

	override suspend fun Play.effect() {
		plusActions(1)
		plusCoins(1)
		val right = game.playerToTheRightOf(player)
		val theyGained = game.lastTurnOf(right)?.gainedBy(right).orEmpty()
		repeat(theyGained.size) { gain(Silver) }
	}
}

/**
 * +2 Cards. For each Traveller you have in play, this one included, each other player it affects
 * discards their top card, and trashes it if it costs $3 or $4. One card at a time, so they
 * reshuffle as they need to; a card that leaves their discard pile as it's discarded (a
 * Reaction to being discarded) isn't trashed.
 */
object Warrior : CardDef("Warrior", 4, CardType.ATTACK, CardType.TRAVELLER), Action, Traveller {
	val Pile = GameRule.PileOutsideSupply(Warrior, 5)
	override val upgrade = Hero

	override suspend fun Play.effect() {
		plusCards(2)
		val travellers = inPlay.count { game.isType(it, CardType.TRAVELLER) }
		attack {
			repeat(travellers) {
				val top = discardFromDeck() ?: return@attack
				if (top in discardPile && (AnyCard costing between(3, 4)).matches(game, top)) trash(top)
			}
		}
	}
}

/** +$2. Gain a Treasure card, of any cost. */
object Hero : CardDef("Hero", 5, CardType.TRAVELLER), Action, Traveller {
	val Pile = GameRule.PileOutsideSupply(Hero, 5)
	override val upgrade = Champion

	override suspend fun Play.effect() {
		plusCoins(2)
		gainCard(TreasureCard)
	}
}

/**
 * +1 Action. For the rest of the game, other players' Attacks don't affect you, and each time
 * you play an Action card you first get +1 Action. It stays in play for good; played twice, it
 * gives +2 Actions. Not for itself as it's first played, since that comes before it's set up.
 */
object Champion : CardDef("Champion", 6, CardType.DURATION), Action {
	val Pile = GameRule.PileOutsideSupply(Champion, 5)

	override suspend fun Play.effect() {
		plusActions(1)
		forRestOfGame {
			protectFromAttacks()
			firstGetWhenPlaying(ActionCard, Bonus.ACTIONS)
		}
	}
}

/**
 * +$2, then +$1 more for each other Attack you have in play. Each other player it affects with 4
 * or more cards in hand discards a card.
 */
object Soldier : CardDef("Soldier", 3, CardType.ATTACK, CardType.TRAVELLER), Action, Traveller {
	val Pile = GameRule.PileOutsideSupply(Soldier, 5)
	override val upgrade = Fugitive

	override suspend fun Play.effect() {
		plusCoins(2)
		plusCoins(inPlay.count { it != card && game.isType(it, CardType.ATTACK) })
		attack { if (hand.size >= 4) discardFromHand(1) }
	}
}

/** +2 Cards, +1 Action, then discard a card. */
object Fugitive : CardDef("Fugitive", 4, CardType.TRAVELLER), Action, Traveller {
	val Pile = GameRule.PileOutsideSupply(Fugitive, 5)
	override val upgrade = Disciple

	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(1)
		discardFromHand(1)
	}
}

/**
 * You may play an Action card from your hand twice, then gain a copy of it (from the Supply
 * only). Discarded from play, it may be exchanged for a Teacher.
 */
object Disciple : CardDef("Disciple", 5, CardType.TRAVELLER), Action, Traveller {
	val Pile = GameRule.PileOutsideSupply(Disciple, 5)
	override val upgrade = Teacher

	override suspend fun Play.effect() {
		val action = chooseCard(ActionCard, hand, Purpose.PLAY, optional = true) ?: return
		playAsThroneRoom(action, times = 2)
		gainCopyOf(action.def)
	}
}

/**
 * Onto your Tavern mat. Called at the start of your turn: you move your +1 Card, +1 Action, +1
 * Buy or +$1 token to an Action Supply pile you have none of your tokens on (others' don't
 * count). The last of Peasant's line, and not a Traveller itself.
 */
object Teacher : CardDef("Teacher", 6, CardType.RESERVE), Action, Trigger {
	val Pile = GameRule.PileOutsideSupply(Teacher, 5)

	override suspend fun Play.effect() {
		moveSelf(tavernMat)
	}

	override fun PlayerScope.onTurnStarting(occurrence: Occurrence.TurnStarting, card: Card): Response? =
		if (occurrence.player == player) {
			mayCall(card) {
				val token = choose(PileToken.PLUS, "Move which token to an Action Supply pile with none of your tokens?")
				moveToken(token, actionSupplyPiles.filter { tokensOn(it).isEmpty() })
			}
		} else {
			null
		}
}

/** The Traveller upgrades, in their piles outside the Supply. */
val TRAVELLER_UPGRADES: List<CardDef> = listOf(TreasureHunter, Warrior, Hero, Champion, Soldier, Fugitive, Disciple, Teacher)

/** The Adventures Kingdom piles implemented so far: rounds 1 to 4 of the plan in IDEAS.md. */
val ADVENTURES: List<KingdomPile> = listOf(
	Amulet, Artificer, BridgeTroll, CaravanGuard, CoinOfTheRealm, DistantLands, Dungeon, Duplicate, Gear, Giant, Guide,
	HauntedWoods, Hireling, LostCity, Magpie, Messenger, Miser, Page, Peasant, Port, Ranger, Ratcatcher, Raze, Relic,
	RoyalCarriage, Storyteller, SwampHag, Transmogrify, TreasureTrove, WineMerchant,
)

// ---- Events: bought instead of a card, for what buying them does ([Event]) ----

/** Once per turn. With no Treasures in play, gains a card costing up to $4. */
object Alms : Event("Alms", 0, Limit.ONCE_PER_TURN) {
	override suspend fun EventScope.effect() {
		if (inPlay.none { game.isType(it, CardType.TREASURE) }) gainCardCostingUpTo(4)
	}
}

/** You take your −$1 token, then gain two cards costing up to $4, one after the other, even if you had the token already. */
object Ball : Event("Ball", 5) {
	override suspend fun EventScope.effect() {
		takeMinusCoinToken()
		repeat(2) { gainCardCostingUpTo(4) }
	}
}

/** Trashes up to two Coppers you have in play (only Coppers, since 2022). */
object Bonfire : Event("Bonfire", 3) {
	override suspend fun EventScope.effect() {
		trashAll(chooseCards(named(Copper), inPlay, Purpose.TRASH, max = 2))
	}
}

/** Once per turn. +1 Buy, and if your −1 Card token isn't on your deck, you put it there and get +$1. */
object Borrow : Event("Borrow", 0, Limit.ONCE_PER_TURN) {
	override suspend fun EventScope.effect() {
		plusBuys(1)
		if (putMinusCardTokenOnDeck()) plusCoins(1)
	}
}

/** This turn's Clean-up draws 2 more cards. Bought twice, 4 more. */
object Expedition : Event("Expedition", 3) {
	override suspend fun EventScope.effect() {
		thisTurn { drawExtraInCleanUp(2) }
	}
}

/**
 * You take an extra turn after this one, but not a third turn in a row (2023 wording, as Outpost).
 * In it you can't buy cards, though you can buy Events and gain cards other ways.
 */
object Mission : Event("Mission", 4) {
	override suspend fun EventScope.effect() {
		val extraTurn = takeExtraTurn(player) { taker -> turnsInARow(taker) < 2 }
		during(extraTurn) { forbidBuyingCards() }
	}
}

/**
 * Once per turn. Turns your Journey token over; then if it's face up, you choose up to 3
 * differently named cards you have in play, and gain a copy of each, from the Supply, in the
 * order you named them. All are chosen before any is gained, and it's a copy of the card named:
 * one that has left play since (Mandarin put it on the deck) is still gained (Pilgrimage 4).
 */
object Pilgrimage : Event("Pilgrimage", 4, Limit.ONCE_PER_TURN) {
	override suspend fun EventScope.effect() {
		if (!turnJourneyTokenOver()) return
		val chosen = chooseCards(
			"Choose up to 3 differently named cards you have in play: you gain a copy of each, in the order you name them",
			inPlay, Purpose.GAIN, max = 3, rule = CardRule.DifferentNames,
		)
		for (card in chosen) gainCopyOf(card.def)
	}
}

/**
 * You may discard an Attack, two Curses or six cards from your hand. You discard what you can of
 * the one you choose, and gain a Gold only if that was all of it.
 */
object Quest : Event("Quest", 0) {
	enum class Choice(override val label: String) : Labeled {
		ATTACK("Discard an Attack"),
		CURSES("Discard 2 Curses"),
		SIX_CARDS("Discard 6 cards"),
		NOTHING("Discard nothing"),
	}

	override suspend fun EventScope.effect() {
		val discarded = when (choose(Choice.entries, "Quest: discard for a Gold?")) {
			Choice.ATTACK -> discardAll(chooseCards(ofType(CardType.ATTACK), hand, Purpose.DISCARD, min = 1, max = 1)).size == 1
			Choice.CURSES -> discardAll(hand.filter { it.def == Curse }.take(2)).size == 2
			Choice.SIX_CARDS -> discardAll(chooseCards(AnyCard, hand, Purpose.DISCARD, min = 6, max = 6)).size == 6
			Choice.NOTHING -> false
		}
		if (discarded) gain(Gold)
	}
}

/**
 * Gains a Silver per Silver you have in play, and each other player puts their −1 Card token on
 * their deck. Not an Attack, so nothing reacts to it, and Champion and Lighthouse don't stop it.
 */
object Raid : Event("Raid", 5) {
	override suspend fun EventScope.effect() {
		repeat(inPlay.count { it.def == Silver }) { gain(Silver) }
		for (player in others) player.putMinusCardTokenOnDeck()
	}
}

/**
 * Once per turn. +1 Buy. Sets a card from your hand aside face down, and puts it into your hand
 * at the end of the turn, after Clean-up has drawn.
 */
object Save : Event("Save", 1, Limit.ONCE_PER_TURN) {
	override suspend fun EventScope.effect() {
		plusBuys(1)
		val card = chooseCard(AnyCard, hand, Purpose.SET_ASIDE, optional = false) ?: return
		val saved = setAsideFaceDown(card, "set aside with Save")
		thisTurn { atEndOfTurn(about = "puts the card set aside into the hand") { putIntoHand(saved) } }
	}
}

/** +1 Buy. Looks at your top 5 cards, discards 3 of them (all, with 3 or fewer), and puts the rest back in any order. */
object ScoutingParty : Event("Scouting Party", 2) {
	override suspend fun EventScope.effect() {
		plusBuys(1)
		val looking = lookAtFromDeck(5)
		discardAll(chooseCards(AnyCard, looking, Purpose.DISCARD, min = 3, max = 3))
		putBackInAnyOrder(looking)
	}
}

/** Trashes up to 2 cards from your hand, all at once, then gains a Silver per card trashed. */
object Trade : Event("Trade", 5) {
	override suspend fun EventScope.effect() {
		repeat(trashFromHand(0, 2).size) { gain(Silver) }
	}
}

/** +2 Buys. When you gain a card this turn, you may put it onto your deck. */
object TravellingFair : Event("Travelling Fair", 2) {
	override suspend fun EventScope.effect() {
		plusBuys(2)
		thisTurn { whenGains(player, about = "may put each gained card onto the deck", movesGainedCard = true) { gained -> mayPutOnDeck(gained) } }
	}
}

// Events that move a token onto a Supply pile ([PileToken]), from round 6.

/** Moves your −$2 cost token to an Action Supply pile: cards from it cost $2 less on your turns. */
object Ferry : Event("Ferry", 3) {
	override suspend fun EventScope.effect() {
		moveToken(PileToken.MINUS_COST)
	}
}

/** Moves your +1 Action token to an Action Supply pile: playing a card from it gives +1 Action first. */
object LostArts : Event("Lost Arts", 6) {
	override suspend fun EventScope.effect() {
		moveToken(PileToken.PLUS_ACTION)
	}
}

/** Moves your +1 Card token to an Action Supply pile: playing a card from it gives +1 Card first. */
object Pathfinding : Event("Pathfinding", 8) {
	override suspend fun EventScope.effect() {
		moveToken(PileToken.PLUS_CARD)
	}
}

/**
 * Moves your Trashing token to an Action Supply pile: when you gain a card from it, from
 * anywhere and on anyone's turn, you may trash a card from your hand (2022 wording).
 */
object Plan : Event("Plan", 3) {
	override suspend fun EventScope.effect() {
		moveToken(PileToken.TRASHING)
	}
}

/**
 * Gains an Action card costing up to $4, then moves your +1 Buy token to its pile: only if a card
 * was gained, and to its pile whatever it costs later.
 */
object Seaway : Event("Seaway", 5) {
	override suspend fun EventScope.effect() {
		val gained = gainCard(ActionCard costing upTo(4)) ?: return
		game.supply.homePileOf(gained.card.def)?.let { moveToken(PileToken.PLUS_BUY, to = it) }
	}
}

/** Moves your +$1 token to an Action Supply pile: playing a card from it gives +$1 first. */
object Training : Event("Training", 6) {
	override suspend fun EventScope.effect() {
		moveToken(PileToken.PLUS_COIN)
	}
}

/**
 * Once per game: sets aside an Action from the Supply costing up to $4, neither a Command nor a
 * Duration, with your Estate token on it. On your turns, every Estate is also a Command Action
 * that plays that card, leaving it there ([dominion.game.EstateToken]).
 */
object Inheritance : Event("Inheritance", 7, Limit.ONCE_PER_GAME) {
	override suspend fun EventScope.effect() {
		val allowed = ActionCard costing upTo(4) except CardType.COMMAND except CardType.DURATION
		val card = chooseCard(allowed, game.supply.topCards, Purpose.INHERIT, optional = false) ?: return
		moveEstateToken(card)
	}
}

/** The Adventures Events implemented so far: rounds 5 to 7 of the plan in IDEAS.md. */
val ADVENTURES_EVENTS: List<Event> = listOf(
	Alms, Ball, Bonfire, Borrow, Expedition, Ferry, Inheritance, LostArts, Mission, Pathfinding, Pilgrimage, Plan, Quest, Raid, Save,
	ScoutingParty, Seaway, Trade, Training, TravellingFair,
)
