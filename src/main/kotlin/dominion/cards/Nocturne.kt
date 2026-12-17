package dominion.cards

import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Destination
import dominion.game.GameRule
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Night
import dominion.game.Play
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Zone
import dominion.game.attack
import dominion.game.ofType
import dominion.game.upTo

// Nocturne (2017, with the errata since), added in rounds: see IDEAS.md, "Nocturne". Round 1 is
// the Night phase and the Night cards that need nothing more, with the three Spirits two of them
// gain. Boons, Hexes, States and Heirlooms come in later rounds.

// ---- Night cards gained to your hand ----
// "This is gained to your hand (instead of your discard pile)": only a gain to the discard pile
// goes to the hand instead; a gain that names another place still goes there (Rules § VII, "Gain
// to your hand/deck"). Like Nomad Camp's deck, it's where the card goes, not a when-gain ability.

/** Look at your top 5 cards, discard any number of them, and put the rest back in any order. Gained to your hand. */
object NightWatchman : KingdomCard("Night Watchman", 3), Night {
	override suspend fun Play.effect() {
		val looking = lookAtFromDeck(5)
		discardAll(chooseCards(AnyCard, looking, Purpose.DISCARD))
		putBackInAnyOrder(looking)
	}

	override fun gainedInsteadOfDiscardPile(gainer: Player): Destination = gainer.hand
}

/** +1 Card and +1 Action at the start of your next turn. Gained to your hand. */
object GhostTown : KingdomCard("Ghost Town", 3, CardType.DURATION), Night {
	override suspend fun Play.effect() {
		atStartOfNextTurn {
			plusCards(1)
			plusActions(1)
		}
	}

	override fun gainedInsteadOfDiscardPile(gainer: Player): Destination = gainer.hand
}

/** +2 Cards at the start of your next turn. Gained to your hand. */
object DenOfSin : KingdomCard("Den of Sin", 5, CardType.DURATION), Night {
	override suspend fun Play.effect() {
		atStartOfNextTurn { plusCards(2) }
	}

	override fun gainedInsteadOfDiscardPile(gainer: Player): Destination = gainer.hand
}

/**
 * +$1 at the start of your next turn; until then, other players' Attacks don't affect you, on
 * anyone's turn. Lighthouse's abilities, played at night. Gained to your hand.
 */
object Guardian : KingdomCard("Guardian", 2, CardType.DURATION), Night {
	override suspend fun Play.effect() {
		atStartOfNextTurn { plusCoins(1) }
		untilNextTurn { protectFromAttacks() }
	}

	override fun gainedInsteadOfDiscardPile(gainer: Player): Destination = gainer.hand
}

// ---- The other Night cards ----

/** At the start of your next turn, gain a card costing up to $4 to your hand. */
object Cobbler : KingdomCard("Cobbler", 5, CardType.DURATION), Night {
	override suspend fun Play.effect() {
		atStartOfNextTurn { gainCardCostingUpTo(4, dest = hand) }
	}
}

/**
 * For each card you've gained this turn, you may trash a card from your hand or a Copper you have
 * in play. How many is counted as it's played: what it gains meanwhile doesn't add to it
 * (*Monastery*). Each card is trashed on its own, so a when-trash ability happens before the next
 * is chosen.
 */
object Monastery : KingdomCard("Monastery", 2), Night {
	override suspend fun Play.effect() {
		repeat(gainedThisTurn().size) {
			trash(AnyCard, from = hand + inPlay.filter { it.def == Copper }, optional = true, source = "from your hand, or a Copper you have in play")
				?: return
		}
	}
}

/**
 * Sets aside any number of your non-Duration Treasures in play (the 2022 version), face down, and
 * puts one of them into your hand at the start of each of your turns while any are left: Archive's
 * pattern, from play. It stays in play as long as that, and setting aside none, it leaves this
 * turn. Two Crypts keep a set each.
 */
object Crypt : KingdomCard("Crypt", 5, CardType.DURATION), Night {
	override suspend fun Play.effect() {
		val treasures = chooseCards("Set aside any number of non-Duration Treasures you have in play", inPlay, Purpose.SET_ASIDE) {
			it.isTreasure && !it.isDuration
		}
		if (treasures.isEmpty()) return
		val crypt = newFaceDownZone("set aside with Crypt")
		for (treasure in treasures) setAside(game.track(treasure), crypt)
		atStartOfEachTurnWhileAnyIn(crypt) { takeOneFrom(crypt) }
	}

	/** The last card needs no choosing. */
	private suspend fun PlayerScope.takeOneFrom(crypt: Zone) {
		val card = crypt.singleOrNull() ?: chooseCard(AnyCard, crypt, Purpose.TAKE_INTO_HAND, optional = false, source = crypt.name) ?: return
		putIntoHand(card)
	}
}

/**
 * Each other player with 5 or more cards in hand discards a copy of a card you have in play, Raider
 * included, their choice; with none to discard, they reveal their hand. +$3 at the start of your
 * next turn. What's in play is what's there as each of them chooses.
 */
object Raider : KingdomCard("Raider", 6, CardType.DURATION, CardType.ATTACK), Night {
	override suspend fun Play.effect() {
		attack {
			if (hand.size >= 5) {
				val attackersPlay = attacker.inPlay
				val copy = AnyCard.where("that's a copy of a card ${attacker.player} has in play") { it in attackersPlay }
				if (hand.none { copy.matches(game, it) }) revealHand() else discard(copy, from = hand)
			}
		}
		atStartOfNextTurn { plusCoins(3) }
	}
}

/**
 * Gains by how many cards you've gained this turn before it: none, a Gold; one, a card costing up
 * to $4; two or more, an Imp. Possessed, you've gained none (the possessing player gains them), so
 * it's a Gold for them.
 */
object DevilsWorkshop : KingdomCard("Devil's Workshop", 4), Night {
	override val inGamesUsingThis = listOf(Imp.Pile)

	override suspend fun Play.effect() {
		when (gainedThisTurn().size) {
			0 -> gain(Gold)
			1 -> gainCardCostingUpTo(4)
			else -> gain(Imp)
		}
	}
}

/**
 * Trash a card from your hand, and gain a Spirit costing less than it, from the Spirit piles
 * outside the Supply (*Exorcist*: a "remodel" into a Spirit). The cost is the trashed card's now,
 * in the trash. Trashing nothing (an empty hand), it gains nothing.
 */
object Exorcist : KingdomCard("Exorcist", 4), Night {
	override val inGamesUsingThis = listOf(Imp.Pile, Ghost.Pile, WillOWisp.Pile)

	override suspend fun Play.effect() {
		val trashed = trashFromHand(AnyCard) ?: return
		val spirits = inGamesUsingThis.mapNotNull { game.pile(it)?.top }
		val spirit = chooseCard(SpiritCard costing lessThan(trashed.def), spirits, Purpose.GAIN, optional = false, source = "from the Spirit piles")
			?: return
		gain(spirit)
	}
}

/** "a Spirit": the three cards outside the Supply that Exorcist gains. */
private val SpiritCard = ofType(CardType.SPIRIT)

/** The Nocturne Kingdom cards we have so far. */
val NOCTURNE: List<KingdomPile> = listOf(
	Guardian, Monastery,
	GhostTown, NightWatchman,
	DevilsWorkshop, Exorcist,
	Cobbler, Crypt, DenOfSin,
	Raider,
)

// ---- Spirits ----
// Three piles outside the Supply, each brought by the cards that gain from it: Exorcist brings all
// three, Devil's Workshop the Imps. A card's `Pile` is one rule, so a pile two cards bring is set
// up once. Their costs are printed with a "*", only as a reminder that they're outside the Supply.

/** +2 Cards. You may play an Action card from your hand that you don't have a copy of in play: not another Imp. */
object Imp : CardDef("Imp", 2, CardType.SPIRIT), Action {
	val Pile = GameRule.PileOutsideSupply(Imp, 13)

	override suspend fun Play.effect() {
		plusCards(2)
		val notInPlay = ActionCard.where("that you don't have a copy of in play") { it !in inPlay }
		val action = chooseCard(notInPlay, hand, Purpose.PLAY, optional = true) ?: return
		play(action)
	}
}

/**
 * Reveal cards from your deck until you reveal an Action; discard the rest, and set the Action
 * aside. At the start of your next turn, play it twice, as a throne-room does: a Duration played
 * so keeps Ghost in play as long as it stays (*Ghost*). With no Action found, Ghost sets up
 * nothing, and leaves this turn.
 */
object Ghost : CardDef("Ghost", 4, CardType.DURATION, CardType.SPIRIT), Night {
	val Pile = GameRule.PileOutsideSupply(Ghost, 6)

	override suspend fun Play.effect() {
		val dig = digFor { it.isAction }
		discardAll(dig.others)
		val action = dig.found.singleOrNull() ?: return
		val setAside = setAsideFaceUp(action, "set aside with Ghost")
		atStartOfNextTurn {
			if (game.isTrackable(setAside)) playAsThroneRoom(setAside.card, times = 2)
		}
	}
}

/** +1 Card, +1 Action. Reveal your top card: if it costs $2 or less, put it into your hand, otherwise back. */
object WillOWisp : CardDef("Will-o'-Wisp", 0, CardType.SPIRIT), Action {
	val Pile = GameRule.PileOutsideSupply(WillOWisp, 12)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val top = revealFromDeck(1).firstOrNull() ?: return
		if ((AnyCard costing upTo(2)).matches(game, top)) putIntoHand(top) else putOnDeck(top)
	}
}

/** The cards outside the Supply that Nocturne's cards bring. */
val NOCTURNE_NON_SUPPLY: List<CardDef> = listOf(Imp, Ghost, WillOWisp)
