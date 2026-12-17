package dominion.cards

import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Destination
import dominion.game.Extension
import dominion.game.GainLimit
import dominion.game.GameRule
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Night
import dominion.game.Play
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.Tracked
import dominion.game.TreasureCard
import dominion.game.WhenDiscardThis
import dominion.game.Purpose
import dominion.game.Zone
import dominion.game.attack
import dominion.game.ofType
import dominion.game.upTo

// Nocturne (2017, with the errata since), added in rounds: see IDEAS.md, "Nocturne". Round 1 is
// the Night phase and the Night cards that need nothing more, with the three Spirits two of them
// gain; round 2 the Actions that need little, Changeling, and Necromancer with its Zombies. Boons,
// Hexes, States and Heirlooms come in later rounds.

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
	override val inGamesUsingThis = listOf(WillOWisp.Pile, Imp.Pile, Ghost.Pile)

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

// ---- Actions that need little (round 2) ----

/** +$2. You may play an Action from your hand you don't have a copy of in play; if you do, +1 Action, after it. */
object Conclave : KingdomCard("Conclave", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		val action = chooseCard(actionWithNoCopyInPlay, hand, Purpose.PLAY, optional = true) ?: return
		play(action)
		plusActions(1)
	}
}

/**
 * +3 Cards, +1 Buy. Then with 8 or more cards in hand, trash this and gain a Treasure from the
 * Supply. The gain doesn't depend on the trashing: played twice by Throne Room, it gains two
 * Treasures, though it's trashed only the first time (*Tragic Hero*).
 */
object TragicHero : KingdomCard("Tragic Hero", 5), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		plusBuys(1)
		if (hand.size >= 8) {
			trashSelf()
			gainCard(TreasureCard)
		}
	}
}

/**
 * +2 Cards. When you discard it other than in Clean-up, on anyone's turn, you may set it aside,
 * and at the end of that turn it goes into your hand (*Faithful Hound*). Once something else has
 * moved it, it can't be set aside.
 */
object FaithfulHound : KingdomCard("Faithful Hound", 2, CardType.REACTION), Action, WhenDiscardThis {
	override val movesThis: Boolean get() = true

	override suspend fun Play.effect() {
		plusCards(2)
	}

	override suspend fun PlayerScope.whenDiscardThis(card: Tracked) {
		val hound = setAsideFaceUp(card.card, "set aside with Faithful Hound")
		atEndOfThisTurn(hound.card, about = "puts Faithful Hound into the hand") { putIntoHand(hound) }
	}
}

/**
 * A Night card: trash this, then gain a copy of a card you have in play, from the Supply (none if
 * its pile has none). In games using it, every player gaining a card costing $3 or more, on
 * anyone's turn, may exchange it for a Changeling (*Changeling*): the card goes back to its pile
 * from wherever it was gained to, and the Changeling comes to their discard pile. The card was
 * still gained, and when-gain abilities still happen; the Changeling wasn't. Only a card that
 * belongs to a pile can go back (not a Zombie or an Heirloom), and only while it hasn't moved.
 * The cost is the card's as it's gained.
 */
object Changeling : KingdomCard("Changeling", 3), Night {
	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "gaining a card costing \$3 or more, you may exchange it for a Changeling") {
			whenGains(
				player, about = "may exchange it for a Changeling", movesGainedCard = true,
				condition = { gained -> gained.card.def != Changeling && costOf(gained.card.def).coins >= 3 && game.canExchange(gained, Changeling) },
			) { gained ->
				if (mayDo(Purpose.EXCHANGE, gained.card, "Exchange ${gained.card.def} for a Changeling?")) exchange(gained, Changeling)
			}
		},
	)

	override suspend fun Play.effect() {
		trashSelf()
		val chosen = chooseCard("Choose a card you have in play: you gain a copy of it", inPlay, Purpose.GAIN, optional = false) ?: return
		gainCopyOf(chosen.def)
	}
}

/**
 * Choose a face-up non-Duration Action in the trash, turn it face down for the rest of the turn,
 * and play it, leaving it in the trash (*Necromancer*). It's face down before it's played, so
 * another Necromancer it leads to can't choose it. Face down, it's still seen by everyone and can
 * still be gained. Setup: the three Zombies go into the trash.
 */
object Necromancer : KingdomCard("Necromancer", 4), Action {
	/**
	 * The cards in the trash turned face down this turn. A turn's extension ends with the turn,
	 * which turns them face up again.
	 */
	class FaceDown : Extension {
		val cards = mutableSetOf<Card>()

		override fun shown(): String? = if (cards.isEmpty()) null else "Face down in the trash: ${cards.joinToString { it.def.name }}"
	}

	override val inGamesUsingThis = listOf(GameRule.Setup { for (zombie in ZOMBIES) createCard(zombie, trash) })

	override suspend fun Play.effect() {
		val faceDown = turn.extensions.getOrPut(::FaceDown)
		val faceUp = game.trash.filter { it !in faceDown.cards }
		val chosen = chooseCard(ActionCard except CardType.DURATION, faceUp, Purpose.PLAY, optional = false, source = "face up in the trash")
			?: return
		faceDown.cards += chosen
		playLeavingIt(chosen)
	}
}

/** The Nocturne Kingdom cards we have so far. */
val NOCTURNE: List<KingdomPile> = listOf(
	FaithfulHound, Guardian, Monastery,
	Changeling, GhostTown, NightWatchman,
	Conclave, DevilsWorkshop, Exorcist, Necromancer,
	Cobbler, Crypt, DenOfSin, TragicHero,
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
		val action = chooseCard(actionWithNoCopyInPlay, hand, Purpose.PLAY, optional = true) ?: return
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

// ---- Zombies ----
// Necromancer's setup puts one of each into the trash, where it plays them. They belong to no pile,
// so nothing can return or exchange one, and a game has only these three.

/** You may trash an Action from your hand; if you do, +3 Cards and +1 Action. */
object ZombieApprentice : CardDef("Zombie Apprentice", 3, CardType.ZOMBIE), Action {
	override suspend fun Play.effect() {
		trashFromHand(ActionCard, optional = true) ?: return
		plusCards(3)
		plusActions(1)
	}
}

/** Trash your top card; you may gain a card costing up to $1 more than it. */
object ZombieMason : CardDef("Zombie Mason", 3, CardType.ZOMBIE), Action {
	override suspend fun Play.effect() {
		val trashed = trashFromDeck() ?: return
		gainCard(GainLimit(+1).specFor(game, trashed.def), optional = true)
	}
}

/** +1 Card, +1 Action. Look at your top card, and discard it or put it back. */
object ZombieSpy : CardDef("Zombie Spy", 3, CardType.ZOMBIE), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val top = lookAtFromDeck(1).firstOrNull() ?: return
		if (mayDo(Purpose.DISCARD, top)) discard(top) else putOnDeck(top)
	}
}

/** The three Zombies, which start in the trash when Necromancer is in the game. */
val ZOMBIES: List<CardDef> = listOf(ZombieApprentice, ZombieMason, ZombieSpy)

/** The cards outside the Supply that Nocturne's cards bring: the Spirits' piles, and the Zombies. */
val NOCTURNE_NON_SUPPLY: List<CardDef> = listOf(Imp, Ghost, WillOWisp) + ZOMBIES
