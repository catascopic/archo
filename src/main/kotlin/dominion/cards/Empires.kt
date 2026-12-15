package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardRule
import dominion.game.CardType
import dominion.game.CommonToken
import dominion.game.CommonTokensOnPile
import dominion.game.Cost
import dominion.game.Event
import dominion.game.EventScope
import dominion.game.Extension
import dominion.game.GameRule
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Labeled
import dominion.game.Landmark
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.ScoringScope
import dominion.game.SplitPile
import dominion.game.SupplyPile
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.Victory
import dominion.game.VictoryCard
import dominion.game.WhenDiscardThisFromPlay
import dominion.game.WhenGainOrTrashThis
import dominion.game.WhenGainThis
import dominion.game.WhenTrashThis
import dominion.game.Zone
import dominion.game.attack
import dominion.game.differentlyNamedCount
import dominion.game.exactly
import dominion.game.named
import dominion.game.ofType
import dominion.game.upTo

// Empires (2016, with the errata since), added in rounds: see IDEAS.md, "Empires". Round 1 is
// Debt: the cards and Events with Debt in their costs, and Capital, which gives Debt. Round 2 is
// the cards and Events that need little new; round 3 the split piles and Castles; round 4 the
// cards that put tokens on piles; round 5 the Landmarks; round 6 Villa and Donate, which change
// how a turn runs. That's all of it.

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
		val theirs = playerToLeft.revealFromDeck(1).top?.also { playerToLeft.putOnDeck(it) }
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

// ---- Tokens on piles (round 4) ----

/**
 * +1 Buy. With 4 or more VP on its pile, takes them and trashes itself (or just takes them, if it
 * has left play); otherwise adds 1 VP there, then +$1 per VP on the pile. Its pile being empty
 * changes nothing.
 */
object FarmersMarket : KingdomCard("Farmers' Market", 3, CardType.GATHERING), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		val pile = pileOf(FarmersMarket)
		if (tokensOn(pile, CommonToken.VP) >= 4) {
			takeTokens(CommonToken.VP, from = pile)
			trashSelf()
		} else {
			addTokens(1, CommonToken.VP, to = pile)
			plusCoins(tokensOn(pile, CommonToken.VP))
		}
	}
}

/**
 * +1 VP. Trash 1 to 3 differently named cards from your hand, then add 1 VP to the Temple pile.
 * Gaining a Temple takes the VP from its pile.
 */
object Temple : KingdomCard("Temple", 4, CardType.GATHERING), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusVp(1)
		trashAll(
			chooseCards(
				"Trash from 1 to 3 differently named cards from your hand", hand, Purpose.TRASH,
				min = 1, max = 3, rule = CardRule.DifferentNames,
			)
		)
		addTokens(1, CommonToken.VP, to = pileOf(Temple))
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		takeTokens(CommonToken.VP, from = pileOf(Temple))
	}
}

/**
 * Either +3 Cards and 1 VP added to its pile, or gain an Estate and, if you do, take the VP from
 * its pile.
 */
object WildHunt : KingdomCard("Wild Hunt", 5, CardType.GATHERING), Action {
	override suspend fun Play.effect() {
		when (choose(Choice.entries)) {
			Choice.DRAW -> {
				plusCards(3)
				addTokens(1, CommonToken.VP, to = pileOf(WildHunt))
			}
			Choice.ESTATE -> if (gain(Estate) != null) takeTokens(CommonToken.VP, from = pileOf(WildHunt))
		}
	}

	enum class Choice(override val label: String) : Labeled {
		DRAW("+3 Cards and add 1 VP to the Wild Hunt pile"),
		ESTATE("Gain an Estate and take the VP from the Wild Hunt pile"),
	}
}

// ---- Split piles (round 3) ----
//
// Five of a cheaper card on five of a dearer one, the pile known by both names. Its cost and
// types are the Randomizer's, which are the cheaper card's (Rules § IV, "Split piles").

/** A pile of 5 [top] on 5 [bottom], with [top]'s cost and types. */
private fun splitPile(top: CardDef, bottom: CardDef) =
	SplitPile("${top.name}/${bottom.name}", top.printedCost, top.types) { List(5) { top } + List(5) { bottom } }

/**
 * +2 Cards, +2 Actions. Unless you reveal a Gold or Plunder from your hand, it's set aside, and
 * goes back on top of its pile at the start of Clean-up. The +2 Actions come either way.
 */
object Encampment : CardDef("Encampment", 2), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(2)
		if (reveal(named(Gold) or named(Plunder), hand, optional = true) != null) return
		val aside = setAsideSelf("set aside with Encampment") ?: return
		atStartOfCleanUp { returnToPile(aside) }
	}
}

/** $2 and +1 VP. */
object Plunder : CardDef("Plunder", 5), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		plusVp(1)
	}
}

val EncampmentPlunder = splitPile(Encampment, Plunder)

/** +1 Card, +1 Action. Reveals your top card: one costing $5 or more goes into your hand, otherwise back. */
object Patrician : CardDef("Patrician", 2), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val top = revealFromDeck(1).top ?: return
		if (costOf(top.def).coins >= 5) putIntoHand(top) else putOnDeck(top)
	}
}

/** +1 Card, +1 Action, +$1. When you gain it with 5 or more Action cards in play, +2 VP. */
object Emporium : CardDef("Emporium", 5), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		if (inPlay.count { it.isAction } >= 5) plusVp(2)
	}
}

val PatricianEmporium = splitPile(Patrician, Emporium)

/** +1 Card, +1 Action. You may reveal a Copper from your discard pile and put it into your hand. */
object Settlers : CardDef("Settlers", 2), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val copper = reveal(named(Copper), discardPile, optional = true) ?: return
		putIntoHand(copper)
	}
}

/** +1 Card, +3 Actions. You may reveal a Settlers from your discard pile and put it into your hand. */
object BustlingVillage : CardDef("Bustling Village", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(3)
		val settlers = reveal(named(Settlers), discardPile, optional = true) ?: return
		putIntoHand(settlers)
	}
}

val SettlersBustlingVillage = splitPile(Settlers, BustlingVillage)

/**
 * +$1. Trash a card from your hand. If it cost $3 or more, each other player gains a Curse; if
 * it's a Treasure, each other player discards down to 3. Both: all the Curses first.
 */
object Catapult : CardDef("Catapult", 3, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(1)
		val trashed = trash(AnyCard, hand) ?: return
		if (costOf(trashed.def).coins >= 3) attack { gain(Curse) }
		if (trashed.isTreasure) attack { discardDownTo(3) }
	}
}

/**
 * $1. When you gain or trash it, gain a Silver: onto your deck in your own Buy phase, otherwise
 * into your hand (on another player's turn too).
 */
object Rocks : CardDef("Rocks", 4), Treasure, WhenGainOrTrashThis {
	override val coinValue = 1

	override suspend fun Play.effect() = produceCoins()

	override suspend fun PlayerScope.whenGainOrTrashThis(card: Tracked) {
		gain(Silver, dest = if (isYourTurn(Phase.BUY)) deck else hand)
	}
}

val CatapultRocks = splitPile(Catapult, Rocks)

/**
 * +$2. You reveal a card from your hand, and the player to your left may reveal a copy from
 * theirs. If they don't (or either of you had none), +$1 and trash a Gladiator from the top of
 * its pile, if one's there.
 */
object Gladiator : CardDef("Gladiator", 3), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		val mine = reveal(AnyCard, hand)
		if (mine != null && playerToLeft.reveal(named(mine.def), playerToLeft.hand, optional = true) != null) return
		plusCoins(1)
		onTopOfItsPile(Gladiator)?.let { trash(it) }
	}
}

/**
 * +1 Buy, and doubles your $ the first time one is played in a turn. When you gain it, gain a
 * Gold for each Gladiator you have in play.
 */
object Fortune : CardDef("Fortune", 8, debt = 8), Treasure, WhenGainThis {
	override val coinValue = 0

	/** Whether a Fortune has doubled the $ this turn: "if you haven't yet this turn". */
	class Doubled : Extension {
		var yet = false
	}

	override suspend fun Play.effect() {
		plusBuys(1)
		val doubled = turn.extensions.getOrPut(::Doubled)
		if (doubled.yet) return
		doubled.yet = true
		doubleCoins()
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		repeat(inPlay.count { it.def == Gladiator }) { gain(Gold) }
	}
}

val GladiatorFortune = splitPile(Gladiator, Fortune)

// ---- Castles (round 3) ----

/** $1. Worth 1 VP per Castle you have, itself included. */
object HumbleCastle : CardDef("Humble Castle", 3, CardType.CASTLE), Treasure, Victory {
	override val coinValue = 1

	override suspend fun Play.effect() = produceCoins()

	override fun ScoringScope.victoryPoints(card: Card) = cards.count { it.isCastle }
}

/** 1 VP. When you gain or trash it, +1 VP and gain a Silver. */
object CrumblingCastle : CardDef("Crumbling Castle", 4, CardType.CASTLE), Victory, WhenGainOrTrashThis {
	override val victoryPointValue = 1

	override suspend fun PlayerScope.whenGainOrTrashThis(card: Tracked) {
		plusVp(1)
		gain(Silver)
	}
}

/**
 * Trash it, or a Castle from your hand; if you do, gain a Castle. 2 VP. Once it has left play
 * (Throne Room's second play), you may still choose it, which trashes nothing and gains nothing.
 */
object SmallCastle : CardDef("Small Castle", 5, CardType.CASTLE), Action, Victory {
	override val victoryPointValue = 2

	override suspend fun Play.effect() {
		val itself = listOfNotNull(card.takeIf { canMoveSelf })
		trash(ofType(CardType.CASTLE), hand + itself, optional = !canMoveSelf, source = null) ?: return
		gainCard(ofType(CardType.CASTLE))
	}
}

/**
 * 2 VP. When you gain it on your own turn, gain a Gold, and each other player with 5 or more
 * cards in hand puts 2 of them onto their deck. Not an Attack, so Moat doesn't help.
 */
object HauntedCastle : CardDef("Haunted Castle", 6, CardType.CASTLE), Victory, WhenGainThis {
	override val victoryPointValue = 2

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		if (!isYourTurn()) return
		gain(Gold)
		for (player in others) {
			if (player.hand.size >= 5) player.putOnDeckFromHand(2)
		}
	}
}

/** Discard any number of Victory cards, revealing them: +$2 each. 3 VP. */
object OpulentCastle : CardDef("Opulent Castle", 7, CardType.CASTLE), Action, Victory {
	override val victoryPointValue = 3

	override suspend fun Play.effect() {
		val chosen = chooseCards(VictoryCard, hand, Purpose.DISCARD)
		reveal(chosen)
		plusCoins(2 * discardAll(chosen).size)
	}
}

/** 4 VP. When you gain it, gain a Duchy or 3 Estates. */
object SprawlingCastle : CardDef("Sprawling Castle", 8, CardType.CASTLE), Victory, WhenGainThis {
	override val victoryPointValue = 4

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		when (choose(Choice.entries)) {
			Choice.DUCHY -> gain(Duchy)
			Choice.ESTATES -> repeat(3) { gain(Estate) }
		}
	}

	enum class Choice(override val label: String) : Labeled {
		DUCHY("Gain a Duchy"),
		ESTATES("Gain 3 Estates"),
	}
}

/**
 * 5 VP. When you gain it, reveal your hand: +1 VP per Victory card in it and in play, anyone's
 * play area included.
 */
object GrandCastle : CardDef("Grand Castle", 9, CardType.CASTLE), Victory, WhenGainThis {
	override val victoryPointValue = 5

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		revealHand()
		plusVp(hand.count { it.isVictory } + game.players.sumOf { everyone -> everyone.inPlay.count { it.isVictory } })
	}
}

/** Worth 2 VP per Castle you have, itself included. */
object KingsCastle : CardDef("King's Castle", 10, CardType.CASTLE), Victory {
	override fun ScoringScope.victoryPoints(card: Card) = 2 * cards.count { it.isCastle }
}

/**
 * The Castles, cheapest on top: 12 in all, two each of Humble, Small, Opulent and King's Castle,
 * or one of each with 2 players. A Victory pile costing $3, as its Randomizer says.
 */
val Castles = SplitPile("Castles", Cost(3), setOf(CardType.VICTORY, CardType.CASTLE)) { players ->
	val copies = if (players == 2) 1 else 2
	List(copies) { HumbleCastle } + CrumblingCastle + List(copies) { SmallCastle } + HauntedCastle +
		List(copies) { OpulentCastle } + SprawlingCastle + GrandCastle + List(copies) { KingsCastle }
}

// ---- Round 6: back to the Action phase ----

/**
 * +2 Actions, +1 Buy, +$1. When you gain it, it goes into your hand and you get +1 Action, and in
 * your Buy phase you go back to your Action phase, to play it. Something else may move it first
 * (Watchtower): then it stays there, but the rest still happens. Gained on another player's turn,
 * the +1 Action does nothing. Rules: Villa; Cavalry 3–6, 9–11, which it works like.
 */
object Villa : KingdomCard("Villa", 4), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusActions(2)
		plusBuys(1)
		plusCoins(1)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		putIntoHand(card)
		plusActions(1)
		if (isYourTurn(Phase.BUY)) returnToActionPhase()
	}
}

/** The Empires Kingdom piles: all 24. */
val EMPIRES: List<KingdomPile> = listOf(
	Archive, Capital, Castles, CatapultRocks, ChariotRace, Charm, CityQuarter, Crown, EncampmentPlunder, Enchantress,
	Engineer, FarmersMarket, Forum, GladiatorFortune, Groundskeeper, Legionary, Overlord, PatricianEmporium,
	RoyalBlacksmith, Sacrifice, SettlersBustlingVillage, Temple, Villa, WildHunt,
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

/**
 * Adds 2 Debt to a Supply pile. Setup: 1 Debt on each Supply pile. Whoever gains a card in their
 * own Buy phase takes the Debt from the pile it belongs to, wherever they gained it from (the
 * trash too), bought or not.
 */
object Tax : Event("Tax", 2) {
	override suspend fun EventScope.effect() {
		val pile = choose(game.supply.piles, "Add 2 Debt to a Supply pile") { it.name }
		addTokens(2, CommonToken.DEBT, to = pile)
	}

	override val inGamesUsingThis = listOf(
		GameRule.Setup {
			for (pile in supply.piles) pile.extensions.getOrPut(::CommonTokensOnPile).add(CommonToken.DEBT, 1)
		},
		GameRule.GlobalAbilities(about = "gaining a card in your Buy phase takes the Debt from its pile", name = "Tax") {
			whenGains(
				player, about = "takes the Debt from its pile",
				condition = { gained -> isYourTurn(Phase.BUY) && tokensOn(pileOf(gained.card.def), CommonToken.DEBT) > 0 },
			) { gained -> takeTokens(CommonToken.DEBT, from = pileOf(gained.card.def)) }
		},
	)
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

/**
 * At the start of your next turn, before anything else then (Durations included): your deck and
 * discard pile go into your hand, you trash any number of cards from it, then shuffle your whole
 * hand into your deck and draw 5. The current version (2022), which happens then rather than after
 * the turn. Rules: Donate.
 */
object Donate : Event("Donate", 0, debt = 8) {
	override suspend fun EventScope.effect() {
		atStartOfNextTurn(first = true) {
			putAllIntoHand(deck + discardPile)
			trashFromHand(0, ANY_NUMBER)
			shuffleIntoDeck(hand)
			draw(5)
		}
	}
}

/** The Empires Events: all 13. */
val EMPIRES_EVENTS: List<Event> = listOf(
	Advance, Annex, Banquet, Conquest, Delve, Dominate, Donate, Ritual, SaltTheEarth, Tax, Triumph, Wedding, Windfall,
)

// ---- Landmarks (round 5) ----
//
// Each is an `object`, like a card. Those that give VP as things happen do it through the
// abilities they give every player (`GameRule.GlobalAbilities`), taking the VP put on them at
// setup (`vpPerPlayer`) or moved there from piles. Those that score do it in `victoryPoints`, with
// the player's cards in a `ScoringScope`, as Gardens does.

/**
 * Gaining a Treasure moves 1 VP from its pile to here, and gaining a Victory card takes the VP here
 * (a card of both does both, in the order its gainer chooses). Setup: 8 VP on the Silver and Gold
 * piles. Its pile is the pile the card belongs to, wherever it was gained from.
 */
object Aqueduct : Landmark("Aqueduct") {
	override val inGamesUsingThis = listOf(
		GameRule.Setup {
			for (pile in listOfNotNull(supply.pileNamed(Silver.name), supply.pileNamed(Gold.name))) {
				pile.extensions.getOrPut(::CommonTokensOnPile).add(CommonToken.VP, 8)
			}
		},
		GameRule.GlobalAbilities(about = "gaining a Treasure moves 1 VP from its pile here; gaining a Victory card takes the VP here") {
			whenGains(
				player, about = "moves 1 VP from its pile to Aqueduct",
				condition = { gained -> gained.card.isTreasure && tokensOn(pileOf(gained.card.def), CommonToken.VP) > 0 },
			) { gained -> moveVp(from = pileOf(gained.card.def), to = Aqueduct) }
			whenGains(
				player, about = "takes the VP from Aqueduct",
				condition = { gained -> gained.card.isVictory && vpOn(Aqueduct) > 0 },
			) { takeVp(from = Aqueduct) }
		},
	)
}

/**
 * At the start of your Buy phase you may discard an Action card, for 2 VP from here, if any are
 * left: you may discard one even with none left. Setup: 6 VP per player.
 */
object Arena : Landmark("Arena") {
	override val vpPerPlayer = 6

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "at the start of your Buy phase, you may discard an Action card to take 2 VP from Arena") {
			atStartOfEachBuyPhase(about = "may discard an Action card to take 2 VP from Arena") {
				if (discard(ActionCard, hand, optional = true, suffix = "to take 2 VP from Arena") != null) takeVp(2, from = Arena)
			}
		},
	)
}

/** When scoring, −2 VP per Silver and per Gold. */
object BanditFort : Landmark("Bandit Fort") {
	override fun ScoringScope.victoryPoints() = -2 * (count(Silver) + count(Gold))
}

/**
 * Gaining a card in your Buy phase takes 2 VP from here, if you have $2 or more left when it
 * resolves (so after anything the gain gives $ for). Setup: 6 VP per player.
 */
object Basilica : Landmark("Basilica") {
	override val vpPerPlayer = 6

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "gaining a card in your Buy phase with \$2 or more takes 2 VP from Basilica") {
			whenGains(
				player, about = "takes 2 VP from Basilica, with \$2 or more",
				condition = { isYourTurn(Phase.BUY) && vpOn(Basilica) > 0 },
			) { if (turn.coins >= 2) takeVp(2, from = Basilica) }
		},
	)
}

/** Ending your turn without having gained a card takes 2 VP from here. Setup: 6 VP per player. */
object Baths : Landmark("Baths") {
	override val vpPerPlayer = 6

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "ending your turn without having gained a card takes 2 VP from Baths") {
			atEndOfEachTurn(about = "takes 2 VP from Baths, having gained no card") {
				if (gainedThisTurn().isEmpty()) takeVp(2, from = Baths)
			}
		},
	)
}

/** Gaining a Victory card, on any turn, takes 2 VP from here. Setup: 6 VP per player. */
object Battlefield : Landmark("Battlefield") {
	override val vpPerPlayer = 6

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "gaining a Victory card takes 2 VP from Battlefield") {
			whenGains(
				player, about = "takes 2 VP from Battlefield",
				condition = { gained -> gained.card.isVictory && vpOn(Battlefield) > 0 },
			) { takeVp(2, from = Battlefield) }
		},
	)
}

/**
 * Gaining an Action card in your Buy phase takes 2 VP from here, if you have a copy of it in play
 * when it resolves (the card itself counts, if it got there). Setup: 6 VP per player.
 */
object Colonnade : Landmark("Colonnade") {
	override val vpPerPlayer = 6

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "gaining an Action card in your Buy phase, with a copy in play, takes 2 VP from Colonnade") {
			whenGains(
				player, about = "takes 2 VP from Colonnade, with a copy in play",
				condition = { gained -> isYourTurn(Phase.BUY) && gained.card.isAction && vpOn(Colonnade) > 0 },
			) { gained -> if (inPlay.any { it.def == gained.card.def }) takeVp(2, from = Colonnade) }
		},
	)
}

/**
 * Gaining an Action card moves 1 VP from its pile to here, and gaining a Curse in your Buy phase
 * takes the VP here. Setup: 2 VP on each Action Supply pile that isn't a Gathering pile (the
 * Ruins too).
 */
object DefiledShrine : Landmark("Defiled Shrine") {
	override val inGamesUsingThis = listOf(
		GameRule.Setup {
			for (pile in supply.piles) {
				if (CardType.ACTION in pile.types && CardType.GATHERING !in pile.types) {
					pile.extensions.getOrPut(::CommonTokensOnPile).add(CommonToken.VP, 2)
				}
			}
		},
		GameRule.GlobalAbilities(about = "gaining an Action moves 1 VP from its pile here; gaining a Curse in your Buy phase takes the VP here") {
			whenGains(
				player, about = "moves 1 VP from its pile to Defiled Shrine",
				condition = { gained -> gained.card.isAction && tokensOn(pileOf(gained.card.def), CommonToken.VP) > 0 },
			) { gained -> moveVp(from = pileOf(gained.card.def), to = DefiledShrine) }
			whenGains(
				player, about = "takes the VP from Defiled Shrine",
				condition = { gained -> gained.card.isCurse && isYourTurn(Phase.BUY) && vpOn(DefiledShrine) > 0 },
			) { takeVp(from = DefiledShrine) }
		},
	)
}

/** When scoring, 15 VP with 10 or more Coppers. */
object Fountain : Landmark("Fountain") {
	override fun ScoringScope.victoryPoints() = if (count(Copper) >= 10) 15 else 0
}

/**
 * When scoring, 5 VP for each differently named Treasure you have at least as many copies of as
 * each other player: tied players all score it.
 */
object Keep : Landmark("Keep") {
	override fun ScoringScope.victoryPoints(): Int {
		val treasures = cards.filter { it.isTreasure }.map { it.def }.distinct()
		return 5 * treasures.count { treasure -> otherPlayers.all { count(treasure, it) <= count(treasure) } }
	}
}

/**
 * Gaining your 2nd card in one of your turns takes 2 VP from here: once a turn, and never on
 * someone else's turn. Setup: 6 VP per player.
 */
object Labyrinth : Landmark("Labyrinth") {
	override val vpPerPlayer = 6

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "gaining your 2nd card in a turn of yours takes 2 VP from Labyrinth") {
			whenGains(
				player, about = "takes 2 VP from Labyrinth",
				condition = { isYourTurn() && gainedThisTurn().size == 2 && vpOn(Labyrinth) > 0 },
			) { takeVp(2, from = Labyrinth) }
		},
	)
}

/**
 * The first player to gain a Province in the game starts an auction, right then: each player bids
 * once, up to 40 Debt, starting from the player to their left and ending with them, each more than
 * the last bid or passing. The high bidder gets +8 VP and takes the Debt they bid. Only once in
 * the game, whoever gains the first Province.
 */
object MountainPass : Landmark("Mountain Pass") {
	/** A Province has been gained: Mountain Pass has had its one chance. */
	class Used : Extension

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "the first player to gain a Province has everyone bid Debt for +8 VP") {
			whenGains(
				player, about = "everyone bids up to 40 Debt for +8 VP",
				condition = { gained -> gained.card.def == Province && game.extensions.get<Used>() == null },
			) {
				game.extensions.getOrPut(::Used)
				val high = eachPlayerBids(40, prize = "+8 VP (Mountain Pass)") ?: return@whenGains
				val winner = scopeOf(high.bidder)
				winner.plusVp(8)
				winner.plusDebt(high.amount)
			}
		},
	)
}

/** When scoring, 2 VP per differently named card you have. */
object Museum : Landmark("Museum") {
	override fun ScoringScope.victoryPoints() = 2 * cards.differentlyNamedCount()
}

/**
 * When scoring, 2 VP per card you have from the pile chosen at setup, at random among the Action
 * Supply piles (the Ruins too): both halves of a split pile count.
 */
object Obelisk : Landmark("Obelisk") {
	/** The pile chosen at setup, shown with the Supply. */
	class ChosenPile : Extension {
		var pile: SupplyPile? = null

		override fun shown() = pile?.let { "Obelisk: the ${it.name} pile" }
	}

	override val inGamesUsingThis = listOf(
		GameRule.Setup {
			extensions.getOrPut(::ChosenPile).pile = atRandom(supply.piles.filter { CardType.ACTION in it.types })
		},
	)

	override fun ScoringScope.victoryPoints(): Int {
		val chosen = game.extensions.get<ChosenPile>()?.pile ?: return 0
		return 2 * cards.count { pileOf(it.def) === chosen }
	}
}

/** When scoring, 4 VP per differently named Action card you have 3 or more copies of. */
object Orchard : Landmark("Orchard") {
	override fun ScoringScope.victoryPoints() = 4 * cards.filter { it.isAction }.groupingBy { it.def }.eachCount().count { it.value >= 3 }
}

/** When scoring, 3 VP per set of Copper, Silver and Gold you have. */
object Palace : Landmark("Palace") {
	override fun ScoringScope.victoryPoints() = 3 * minOf(count(Copper), count(Silver), count(Gold))
}

/** Trashing a card, from anywhere and on any turn, gives +1 VP: one for each card trashed. */
object Tomb : Landmark("Tomb") {
	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "trashing a card gives +1 VP") {
			whenTrashes(player, about = "+1 VP") { plusVp(1) }
		},
	)
}

/** When scoring, 1 VP per non-Victory card you have whose Supply pile is empty. */
object Tower : Landmark("Tower") {
	override fun ScoringScope.victoryPoints() = cards.count { !it.isVictory && pileOf(it.def)?.isEmpty() == true }
}

/**
 * When scoring, 3 VP per copy of the Action card you have the 2nd most copies of (by name; with a
 * tie, either of the tied ones, which have the same number).
 */
object TriumphalArch : Landmark("Triumphal Arch") {
	override fun ScoringScope.victoryPoints(): Int {
		val copies = cards.filter { it.isAction }.groupingBy { it.def }.eachCount().values.sortedDescending()
		return 3 * (copies.getOrNull(1) ?: 0)
	}
}

/** When scoring, −1 VP per card you have after the first 15. */
object Wall : Landmark("Wall") {
	override fun ScoringScope.victoryPoints() = -maxOf(0, cards.size - 15)
}

/** When scoring, −3 VP per card you have exactly one copy of. */
object WolfDen : Landmark("Wolf Den") {
	override fun ScoringScope.victoryPoints() = -3 * cards.groupingBy { it.def }.eachCount().count { it.value == 1 }
}

/** The Empires Landmarks: all 21. */
val EMPIRES_LANDMARKS: List<Landmark> = listOf(
	Aqueduct, Arena, BanditFort, Basilica, Baths, Battlefield, Colonnade, DefiledShrine, Fountain, Keep, Labyrinth,
	MountainPass, Museum, Obelisk, Orchard, Palace, Tomb, Tower, TriumphalArch, Wall, WolfDen,
)
