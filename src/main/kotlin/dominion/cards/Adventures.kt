package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.AnyCard
import dominion.game.CardType
import dominion.game.Extension
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Labeled
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.TreasureCard
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.WhenGainThis
import dominion.game.attack
import dominion.game.between
import dominion.game.exactly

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
		for (other in others) other.draw(1)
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
		if (!deck.isEmpty() && yesNo("Put your deck into your discard pile?")) putDeckIntoDiscardPile()
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		if (isYourTurn(inPhase = Phase.BUY) && gainedThisTurn(Phase.BUY).first() == card.card) {
			val gained = gainCardCostingUpTo(4) ?: return
			for (other in others) other.gain(gained.card.def)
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
 * +1 Card, +2 Actions. When you gain this, gain another Port: that one's own when-gain doesn't
 * trigger, so it doesn't bring a third.
 */
object Port : KingdomCard("Port", 4), Action, WhenGainThis {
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
		val looking = lookAtFromDeck(costOf(trashed.def))
		val kept = chooseCard(AnyCard, looking, Purpose.TAKE_INTO_HAND, optional = false) ?: return
		putIntoHand(kept)
		discardAll(looking)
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

/** $2. When played, gains a Gold and then a Copper; with no Golds left, still the Copper. */
object TreasureTrove : KingdomCard("Treasure Trove", 5), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		gain(Gold)
		gain(Copper)
	}
}

/** The Adventures Kingdom piles implemented so far: round 1 of the plan in IDEAS.md. */
val ADVENTURES: List<KingdomPile> = listOf(
	Amulet, Artificer, Dungeon, Gear, Giant, HauntedWoods, LostCity, Magpie, Messenger, Miser, Port, Ranger, Raze,
	Storyteller, SwampHag, TreasureTrove,
)
