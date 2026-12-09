package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.AttackReaction
import dominion.game.Card
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.CardType
import dominion.game.Zone
import dominion.game.Play
import dominion.game.ScoringScope
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.GainLimit
import dominion.game.Tracked
import dominion.game.TreasureCard
import dominion.game.Victory
import dominion.game.VictoryCard
import dominion.game.attack
import dominion.game.named

// The kingdom cards of Dominion (2nd edition), and at the end the six the 2nd edition removed.
//
// Inside `effect()`, `this` is the Play, so `plusCards(3)`, `gain(Silver)` and `attack { … }`
// are all methods of the Play (see game/Play.kt, and game/PlayerScope.kt for the ones it
// shares with every player's scope).
//
// Two conventions keep these cards open to modification by other cards:
//  - Bold bonuses ("+2 Cards", "+1 Action", "+$2") use plusCards/plusActions/plusBuys/plusCoins.
//    Plain "draw" wording (Library, Council Room's other players) uses draw().
//  - Costs are read with costOf(card), never from the card directly.

object Artisan : KingdomCard("Artisan", 6), Action {
	override suspend fun Play.effect() {
		gainCardCostingUpTo(5, dest = hand)
		putOnDeckFromHand(1)
	}
}

object Bandit : KingdomCard("Bandit", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		gain(Gold)
		attack {
			val revealed = revealFromDeck(2)
			trash(TreasureCard except Copper, from = revealed)
			discardAll(revealed)
		}
	}
}

object Bureaucrat : KingdomCard("Bureaucrat", 4, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		gain(Silver, dest = deck)
		attack {
			val victoryCard = chooseCard(VictoryCard, hand, Purpose.TOP_DECK, optional = false)
			if (victoryCard != null) {
				reveal(victoryCard)
				putOnDeck(victoryCard)
			} else {
				revealHand() // showing there are no Victory cards
			}
		}
	}
}

object Cellar : KingdomCard("Cellar", 2), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val discarded = discardFromHand(0, ANY_NUMBER)
		plusCards(discarded.size)
	}
}

object Chapel : KingdomCard("Chapel", 2), Action {
	override suspend fun Play.effect() {
		trashFromHand(0, 4)
	}
}

object CouncilRoom : KingdomCard("Council Room", 5), Action {
	override suspend fun Play.effect() {
		plusCards(4)
		plusBuys(1)
		others.forEach { it.draw() }
	}
}

object Festival : KingdomCard("Festival", 5), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		plusBuys(1)
		plusCoins(2)
	}
}

object Gardens : KingdomCard("Gardens", 4), Victory {
	override fun ScoringScope.victoryPoints(card: Card) = cards.size / 10
}

object Harbinger : KingdomCard("Harbinger", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		putOnDeck(AnyCard, from = discardPile, optional = true)
	}
}

object Laboratory : KingdomCard("Laboratory", 5), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(1)
	}
}

object Library : KingdomCard("Library", 5), Action {
	override suspend fun Play.effect() {
		val setAside = newSetAsideZone()
		while (hand.size < 7) {
			val drawn = draw().singleOrNull() ?: break // deck and discard pile are both empty
			if (drawn.isAction && mayDo(Purpose.SET_ASIDE, drawn)) {
				game.move(drawn, setAside)
			}
		}
		discardAll(setAside)
	}
}

object Market : KingdomCard("Market", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusBuys(1)
		plusCoins(1)
	}
}

object Merchant : KingdomCard("Merchant", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		// "The first time you play a Silver this turn, +$1." Inside the block, `this` is the
		// Silver's play, which is yours too, so its plusCoins gives you the +$1. Reaching out
		// to Merchant's own play (`this@effect`) would also work, but the ability is kept until
		// the turn ends, and it would keep that play, and through it the game, along with it.
		thisTurn {
			afterPlays(
				player, about = "+\$1 for the first Silver played",
				condition = { card.def == Silver && timesPlayed(Silver) == 1 }
			) {
				plusCoins(1)
			}
		}
	}
}

object Militia : KingdomCard("Militia", 4, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack { discardDownTo(3) }
	}
}

object Mine : KingdomCard("Mine", 5), Action {
	override suspend fun Play.effect() {
		val upgrade = GainLimit(+3, gains = TreasureCard)
		val treasure = trashFromHand(TreasureCard, upgrade, optional = true) ?: return
		gainCardFor(treasure, upgrade, dest = hand)
	}
}

object Moat : KingdomCard("Moat", 2), Action, AttackReaction {
	override suspend fun Play.effect() {
		plusCards(2)
	}

	/** Revealing Moat again once you're protected would change nothing, so it isn't offered. */
	override fun PlayerScope.canReveal(attack: Play) = !attack.isUnaffected(player)

	override suspend fun PlayerScope.reactToAttack(attack: Play) = true
}

object Moneylender : KingdomCard("Moneylender", 4), Action {
	override suspend fun Play.effect() {
		trashFromHand(named(Copper), optional = true) ?: return
		plusCoins(3)
	}
}

object Poacher : KingdomCard("Poacher", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
		discardFromHand(game.supply.emptyPileCount)
	}
}

object Remodel : KingdomCard("Remodel", 4), Action {
	override suspend fun Play.effect() {
		val upgrade = GainLimit(+2)
		val trashed = trashFromHand(AnyCard, upgrade) ?: return
		gainCardFor(trashed, upgrade)
	}
}

object Sentry : KingdomCard("Sentry", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val looking = lookAtFromDeck(2)
		trashAll(chooseCards(AnyCard, looking, Purpose.TRASH))
		discardAll(chooseCards(AnyCard, looking, Purpose.DISCARD))
		putBackInAnyOrder(looking)
	}
}

object Smithy : KingdomCard("Smithy", 4), Action {
	override suspend fun Play.effect() {
		plusCards(3)
	}
}

object ThroneRoom : KingdomCard("Throne Room", 4), Action {
	override suspend fun Play.effect() {
		val action = chooseCard(ActionCard, hand, Purpose.PLAY, optional = true) ?: return
		playAsThroneRoom(action, times = 2)
	}
}

object Vassal : KingdomCard("Vassal", 3), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		val discarded = discardFromDeck() ?: return
		if (discarded.isAction && mayDo(Purpose.PLAY, discarded)) play(discarded)
	}
}

object Village : KingdomCard("Village", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}
}

object Witch : KingdomCard("Witch", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		attack { gain(Curse) }
	}
}

object Workshop : KingdomCard("Workshop", 3), Action {
	override suspend fun Play.effect() {
		gainCardCostingUpTo(4)
	}
}

val BASE_SET: List<KingdomPile> = listOf(
	Artisan, Bandit, Bureaucrat, Cellar, Chapel, CouncilRoom, Festival, Gardens, Harbinger,
	Laboratory, Library, Market, Merchant, Militia, Mine, Moat, Moneylender, Poacher, Remodel,
	Sentry, Smithy, ThroneRoom, Vassal, Village, Witch, Workshop,
)

// ---- 1st edition only ----

/**
 * Reveals cards from your deck one at a time until 2 Treasures turn up, puts those into your
 * hand and discards the rest. If the deck runs out it shuffles the discard pile, but not the
 * cards already revealed; if both run out, it keeps what it found.
 */
object Adventurer : KingdomCard("Adventurer", 6), Action {
	override suspend fun Play.effect() {
		val dig = digFor(2) { it.isTreasure }
		putAllIntoHand(dig.found)
		discardAll(dig)
	}
}

/**
 * +$2, and you may put your whole deck into your discard pile. That isn't discarding (an
 * erratum to the rulebook's wording), so when-discard abilities don't happen.
 */
object Chancellor : KingdomCard("Chancellor", 3), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		if (!deck.isEmpty() && yesNo("Put your deck into your discard pile?")) putDeckIntoDiscardPile()
	}
}

/** 1st edition only. Kept because Throne Room + Feast is the classic Stop-Moving test. */
object Feast : KingdomCard("Feast", 4), Action {
	override suspend fun Play.effect() {
		trashSelf() // does nothing the second time under Throne Room: the card has already moved
		gainCardCostingUpTo(5)
	}
}

/**
 * +1 Card, +1 Action. You, then each other player in turn order, reveal your top card, and
 * the Spy's player decides for each whether it's discarded or put back. Only the others are
 * attacked: a Moat protects them, but you always reveal yours.
 */
object Spy : KingdomCard("Spy", 4, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		discardOrPutBackTopCard()
		attack { discardOrPutBackTopCard(chooser = attacker) }
	}
}

/**
 * Each other player reveals their top 2 cards and trashes a Treasure among them that you choose.
 * Once everyone has, you may gain any of the trashed cards, one at a time in the order you
 * choose; then they discard the rest of what they revealed. So their revealed cards stay set
 * aside while you gain.
 */
object Thief : KingdomCard("Thief", 4, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		val trashed = mutableListOf<Tracked>()
		val revealedBy = mutableListOf<Pair<PlayerScope, Zone>>()
		attack {
			val revealed = revealFromDeck(2)
			revealedBy += this to revealed
			val target = attacker.chooseCard(
				"Trash one of $player's revealed Treasures",
				revealed, Purpose.TRASH_FOR_OPPONENT, optional = false) {
				it.isTreasure
			}
			if (target != null) trashAndTrack(target)?.let { trashed += it }
		}
		// Only those that haven't moved since: a when-trash ability may have moved one.
		val inTrash = trashed.filter { game.isTrackable(it) }.map { it.card }
		for (card in chooseCards(
			"Gain any of the trashed Treasures",
			inTrash, Purpose.GAIN)) gain(card)
		for ((victim, revealed) in revealedBy) victim.discardAll(revealed)
	}
}

object Woodcutter : KingdomCard("Woodcutter", 3), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(2)
	}
}

/** The Base set cards the 2nd edition (2016) removed. */
val BASE_SET_FIRST_EDITION: List<KingdomPile> = listOf(Adventurer, Chancellor, Feast, Spy, Thief, Woodcutter)

