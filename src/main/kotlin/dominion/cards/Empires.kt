package dominion.cards

import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.CardType
import dominion.game.Event
import dominion.game.EventScope
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Labeled
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.VictoryCard
import dominion.game.WhenDiscardThisFromPlay
import dominion.game.WhenGainThis
import dominion.game.Zone
import dominion.game.attack
import dominion.game.exactly
import dominion.game.named
import dominion.game.upTo

// Empires (2016, with the errata since), added in rounds: see IDEAS.md, "Empires". Round 1 is
// Debt: the cards and Events with Debt in their costs, and Capital, which gives Debt. Round 2 is
// the cards and Events that need little new.

/**
 * +1 Action. Sets aside your top 3 cards face down, where you can see them, and puts one into
 * your hand now and one at the start of each of your turns while any are left: so with 3, it
 * stays in play for two more turns, and with fewer, less.
 */
object Archive : KingdomCard("Archive", 5, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val archive = newFaceDownZone("set aside with Archive")
		repeat(3) { setAsideFromDeck(archive) }
		takeOneFrom(archive)
		atStartOfEachTurnWhileAnyIn(archive) { takeOneFrom(archive) }
	}

	/** The last card needs no choosing. */
	private suspend fun PlayerScope.takeOneFrom(archive: Zone) {
		val card = archive.singleOrNull() ?: chooseCard(AnyCard, archive, Purpose.TAKE_INTO_HAND, optional = false, source = archive.name) ?: return
		putIntoHand(card)
	}
}

/**
 * +1 Action, +1 Card, which you reveal; the player to your left reveals their top card and puts it
 * back. If yours costs more than theirs (every part of its cost at least theirs, and one more),
 * +$1 and +1 VP. Nothing if either of you had no card (or the −1 Card token took your draw).
 */
object ChariotRace : KingdomCard("Chariot Race", 3), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val mine = plusCards(1).singleOrNull()?.also { reveal(it) }
		val left = playerToLeft
		val theirs = left.revealFromDeck(1).top?.also { left.putOnDeck(it) }
		if (mine != null && theirs != null && lessThan(mine.def).allows(costOf(theirs.def))) {
			plusCoins(1)
			plusVp(1)
		}
	}
}

/**
 * Choose one: +1 Buy and +$2; or, the next time you gain a card this turn, you may also gain a
 * card from the Supply with the same cost (as it is then) and a different name (2022).
 */
object Charm : KingdomCard("Charm", 5), Treasure {
	override val coinValue = 0

	override suspend fun Play.effect() {
		when (choose(Choice.entries)) {
			Choice.BUY_AND_COINS -> {
				plusBuys(1)
				plusCoins(2)
			}
			Choice.GAIN_ANOTHER -> thisTurn {
				whenGains(player, about = "the next card gained brings another with the same cost", nextTimeOnly = true) { gained ->
					gainCard(AnyCard costing exactly(costOf(gained.card.def)) except gained.card.def, optional = true)
				}
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		BUY_AND_COINS("+1 Buy and +\$2"),
		GAIN_ANOTHER("The next time you gain a card this turn, you may gain a different one with the same cost"),
	}
}

/**
 * An Action and a Treasure. In your Buy phase, you may play a Treasure from your hand twice;
 * otherwise (the Action phase, or played by a throne-room there), an Action.
 */
object Crown : KingdomCard("Crown", 5), Action, Treasure {
	override val coinValue = 0

	override suspend fun Play.effect() {
		val kind = if (turn.phase == Phase.BUY) TreasureCard else ActionCard
		val card = chooseCard(kind, hand, Purpose.PLAY, optional = true, suffix = "twice") ?: return
		playAsThroneRoom(card, times = 2)
	}
}

/**
 * Until your next turn, the first Action card each other player it affects plays on their own
 * turn gives them +1 Card and +1 Action instead of doing what it says. At the start of your next
 * turn, +2 Cards.
 */
object Enchantress : KingdomCard("Enchantress", 3, CardType.ATTACK, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		attack {
			val victim = player
			attacker.untilNextTurn {
				replaceFirstPlay(victim, ActionCard, about = "$victim's first Action on their turn gives +1 Card and +1 Action instead") {
					plusCards(1)
					plusActions(1)
				}
			}
		}
		atStartOfNextTurn { plusCards(2) }
	}
}

/** +3 Cards, +1 Action, then discard 2 cards. When you gain it, +1 Buy (on your own turn). */
object Forum : KingdomCard("Forum", 5), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(3)
		plusActions(1)
		discardFromHand(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		plusBuys(1)
	}
}

/** +1 Card, +1 Action. For the rest of this turn, +1 VP for each Victory card you gain (2022). */
object Groundskeeper : KingdomCard("Groundskeeper", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		thisTurn {
			whenGains(player, about = "+1 VP per Victory card gained", condition = { it.card.isVictory }) { plusVp(1) }
		}
	}
}

/**
 * +$3. You may reveal a Gold from your hand; if you do, each other player it affects discards
 * down to 2 cards in hand, then draws a card.
 */
object Legionary : KingdomCard("Legionary", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(3)
		reveal(named(Gold), hand, optional = true) ?: return
		attack {
			discardDownTo(2)
			draw(1)
		}
	}
}

/**
 * Trash a card from your hand. For each of its types, as it is once trashed: an Action gives +2
 * Cards and +2 Actions, a Treasure +$2, a Victory card +2 VP.
 */
object Sacrifice : KingdomCard("Sacrifice", 4), Action {
	override suspend fun Play.effect() {
		val trashed = trash(AnyCard, hand) ?: return
		if (trashed.isAction) {
			plusCards(2)
			plusActions(2)
		}
		if (trashed.isTreasure) plusCoins(2)
		if (trashed.isVictory) plusVp(2)
	}
}

/** +2 Actions. Reveals your hand, then +1 Card per Action card in it. */
object CityQuarter : KingdomCard("City Quarter", 0, debt = 8), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		revealHand()
		plusCards(hand.count { it.isAction })
	}
}

/**
 * Gains a card costing up to $4. Then you may trash it, the Engineer, to gain another. Played
 * twice (Throne Room), only the first play can trash it.
 */
object Engineer : KingdomCard("Engineer", 0, debt = 4), Action {
	override suspend fun Play.effect() {
		gainCardCostingUpTo(4)
		if (canMoveSelf && mayDo(Purpose.TRASH, card) && trashSelf()) gainCardCostingUpTo(4)
	}
}

/**
 * Plays an Action card from the Supply costing up to $5 (no Debt or Potion in its cost), neither a
 * Command nor a Duration, leaving it there: Band of Misfits with a fixed limit, and the same errata.
 */
object Overlord : KingdomCard("Overlord", 0, CardType.COMMAND, debt = 8), Action {
	override suspend fun Play.effect() {
		val allowed = ActionCard costing upTo(5) except CardType.COMMAND except CardType.DURATION
		val choice = chooseCard(allowed, game.supply.topCards, Purpose.PLAY, optional = false) ?: return
		playLeavingIt(choice)
	}
}

/** +5 Cards. Reveals your hand and discards the Coppers in it. */
object RoyalBlacksmith : KingdomCard("Royal Blacksmith", 0, debt = 8), Action {
	override suspend fun Play.effect() {
		plusCards(5)
		revealHand()
		discardAll(hand.filter { it.def == Copper })
	}
}

/**
 * $6 and +1 Buy. When you discard it from play, you take 6 Debt, once per discard however often
 * it was played; and none if it leaves play some other way first (Mint).
 */
object Capital : KingdomCard("Capital", 5), Treasure, WhenDiscardThisFromPlay {
	override val coinValue = 6

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenDiscardThisFromPlay(card: Tracked) {
		plusDebt(6)
	}
}

/** The Empires Kingdom piles implemented so far: rounds 1 and 2 of the plan in IDEAS.md. */
val EMPIRES: List<KingdomPile> = listOf(
	Archive, Capital, ChariotRace, Charm, CityQuarter, Crown, Enchantress, Engineer, Forum, Groundskeeper, Legionary,
	Overlord, RoyalBlacksmith, Sacrifice,
)

// ---- Events ----

/** You may trash an Action card from your hand; if you do, gain an Action card costing up to $6. */
object Advance : Event("Advance", 0) {
	override suspend fun EventScope.effect() {
		trash(ActionCard, hand, optional = true) ?: return
		gainCard(ActionCard costing upTo(6))
	}
}

/**
 * You look through your discard pile and leave up to 5 cards there; the rest are shuffled into
 * your deck, which is shuffled even if none are. Then you gain a Duchy.
 */
object Annex : Event("Annex", 0, debt = 8) {
	override suspend fun EventScope.effect() {
		val left = chooseCards(AnyCard, discardPile, Purpose.LEAVE_IN_DISCARD, max = 5, source = null, suffix = "(the rest are shuffled into your deck)")
		shuffleIntoDeck(discardPile.filter { it !in left })
		gain(Duchy)
	}
}

/** Gains 2 Coppers, then a non-Victory card costing up to $5 (even with no Coppers left). */
object Banquet : Event("Banquet", 3) {
	override suspend fun EventScope.effect() {
		repeat(2) { gain(Copper) }
		gainCard(AnyCard costing upTo(5) except CardType.VICTORY)
	}
}

/** Gains 2 Silvers, then +1 VP per Silver you've gained this turn, these included. */
object Conquest : Event("Conquest", 6) {
	override suspend fun EventScope.effect() {
		repeat(2) { gain(Silver) }
		plusVp(gainedThisTurn().count { it.def == Silver })
	}
}

/** +1 Buy, and gain a Silver: so buying it leaves as many Buys as before. */
object Delve : Event("Delve", 2) {
	override suspend fun EventScope.effect() {
		plusBuys(1)
		gain(Silver)
	}
}

/** Gains a Province; if you did, +9 VP. */
object Dominate : Event("Dominate", 14) {
	override suspend fun EventScope.effect() {
		gain(Province) ?: return
		plusVp(9)
	}
}

/**
 * Gains a Curse; if you did, trash a card from your hand, and +1 VP per $1 it costs once it's
 * trashed (2025).
 */
object Ritual : Event("Ritual", 4) {
	override suspend fun EventScope.effect() {
		gain(Curse) ?: return
		val trashed = trash(AnyCard, hand) ?: return
		plusVp(costOf(trashed.def).coins)
	}
}

/** +1 VP, and trash a Victory card from the top of a Supply pile. */
object SaltTheEarth : Event("Salt the Earth", 4) {
	override suspend fun EventScope.effect() {
		plusVp(1)
		trash(VictoryCard, game.supply.topCards)
	}
}

/** If your deck and discard pile are both empty, gain 3 Golds. */
object Windfall : Event("Windfall", 5) {
	override suspend fun EventScope.effect() {
		if (deck.isEmpty() && discardPile.isEmpty()) repeat(3) { gain(Gold) }
	}
}

/** Gains an Estate; if you did, +1 VP per card you've gained this turn, the Estate included. */
object Triumph : Event("Triumph", 0, debt = 5) {
	override suspend fun EventScope.effect() {
		gain(Estate) ?: return
		plusVp(gainedThisTurn().size)
	}
}

/** +1 VP, and gain a Gold. */
object Wedding : Event("Wedding", 4, debt = 3) {
	override suspend fun EventScope.effect() {
		plusVp(1)
		gain(Gold)
	}
}

/** The Empires Events implemented so far. */
val EMPIRES_EVENTS: List<Event> = listOf(
	Advance, Annex, Banquet, Conquest, Delve, Dominate, Ritual, SaltTheEarth, Triumph, Wedding, Windfall,
)
