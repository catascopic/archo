package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.GainLimit
import dominion.game.Labeled
import dominion.game.NameFor
import dominion.game.Play
import dominion.game.Purpose
import dominion.game.VictoryCard
import dominion.game.differentlyNamedCount
import dominion.game.upTo

// Dark Ages (2012), as the cards read now: it has had errata but no new edition (see "Card
// versions" in IDEAS.md). Done in rounds, by what each part needs from the engine: see IDEAS.md.
// Band of Misfits came first, as a preview.

/** Trash a card from your hand, then gain a card costing up to $5: the gain happens with an empty hand too. */
object Altar : CardDef("Altar", 6), Action {
	override suspend fun Play.effect() {
		trashFromHand()
		gainCard(AnyCard costing upTo(5))
	}
}

/** Gain a card costing up to $4 onto your deck. */
object Armory : CardDef("Armory", 4), Action {
	override suspend fun Play.effect() {
		gainCard(AnyCard costing upTo(4), dest = deck)
	}
}

/**
 * Current version. Plays a cheaper Action card from the Supply without taking it, so the card
 * stays on its pile: anything it does to "this" fails (Feast can't trash itself, Mining Village
 * can't be trashed for $). It's a Command and can't play Commands, so it can't play itself or
 * loop. Since 2025 it can't play Durations either.
 */
object BandOfMisfits : CardDef("Band of Misfits", 5, CardType.COMMAND), Action {
	override suspend fun Play.effect() {
		val allowed = (ActionCard costing lessThan(BandOfMisfits)).where("that isn't a Command or Duration") { !it.isCommand && !it.isDuration }
		val choice = chooseCard(allowed, game.supply.topCards, Purpose.PLAY, optional = false) ?: return
		playLeavingIt(choice)
	}
}

/**
 * Two choices, one after the other. First: discard 2 cards, put a card from your hand onto your
 * deck, or gain a Copper. Then: +$3, trash your hand, or gain a Duchy. Each happens as far as it
 * can: with one card in hand, "discard 2" discards it, and the second choice still comes.
 */
object Count : CardDef("Count", 5), Action {
	override suspend fun Play.effect() {
		when (choose(First.entries)) {
			First.DISCARD -> discardFromHand(2)
			First.TOP_DECK -> putOnDeckFromHand()
			First.COPPER -> gain(Copper)
		}
		when (choose(Second.entries)) {
			Second.COINS -> plusCoins(3)
			Second.TRASH_HAND -> trashAll(hand.toList())
			Second.DUCHY -> gain(Duchy)
		}
	}

	enum class First(override val label: String) : Labeled {
		DISCARD("Discard 2 cards"),
		TOP_DECK("Put a card from your hand onto your deck"),
		COPPER("Gain a Copper"),
	}

	enum class Second(override val label: String) : Labeled {
		COINS("+\$3"),
		TRASH_HAND("Trash your hand"),
		DUCHY("Gain a Duchy"),
	}
}

/**
 * +1 Action, +1 Buy. Trash a card from your hand, then +$1 per differently named Treasure in the
 * trash, counted after trashing: a Treasure just trashed counts.
 */
object Forager : CardDef("Forager", 3), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		plusBuys(1)
		trashFromHand()
		plusCoins(game.trash.filter { it.isTreasure }.differentlyNamedCount())
	}
}

/**
 * +1 Card, +1 Action. Reveal the top card of your deck, and you may discard it. Either way, for
 * each of its types: Action, +1 Action; Treasure, +$1; Victory, +1 Card (all that apply). The
 * card comes after the choice, so a Victory card put back is the card drawn.
 */
object Ironmonger : CardDef("Ironmonger", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val top = revealFromDeck(1).firstOrNull() ?: return
		if (mayDo(Purpose.DISCARD, top)) discard(top) else putOnDeck(top)
		if (top.isAction) plusActions(1)
		if (top.isTreasure) plusCoins(1)
		if (top.isVictory) plusCards(1)
	}
}

/** +1 Card, +1 Action, +$1. Trash a card from your hand: the bonuses come with an empty hand too. */
object JunkDealer : CardDef("Junk Dealer", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
		trashFromHand()
	}
}

/**
 * +1 Action, +$2. Name a card, then reveal your top card: if you named it, it goes into your
 * hand; if not, back on top. Any card can be named.
 */
object Mystic : CardDef("Mystic", 5), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		plusCoins(2)
		// As for Wishing Well: any card can be named, and your own cards are the only useful guesses.
		val named = nameACard("Name a card, hoping it's your top card", NameFor.GUESS,
			suggestions = game.cardsOf(player).map { it.def }.distinct())
		for (card in revealFromDeck(1)) {
			if (card.def == named) putIntoHand(card) else putOnDeck(card)
		}
	}
}

/**
 * +$4. Reveal your hand, then -$1 per Treasure in it, but never below $0: $ you had before
 * playing it can be lost too.
 */
object PoorHouse : CardDef("Poor House", 1), Action {
	override suspend fun Play.effect() {
		plusCoins(4)
		revealHand()
		minusCoins(hand.count { it.isTreasure })
	}
}

/**
 * +1 Action. Name a card (any name), then reveal cards from your deck until a Victory card you
 * didn't name turns up. Discard the others, then trash the Victory card and gain a Victory card
 * costing up to $3 more than it (in that order). With none found, everything revealed is discarded.
 */
object Rebuild : CardDef("Rebuild", 5), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val named = nameACard("Name a card for Rebuild to leave alone", NameFor.SPARE)
		val dig = digFor { it.isVictory && it.def != named }
		discardAll(dig.others)
		val victory = dig.found.singleOrNull() ?: return
		trash(victory)
		gainCardFor(victory, GainLimit(+3, gains = VictoryCard))
	}
}

/**
 * +1 Action. Reveal cards from your deck until one costing $3 or more turns up: it goes into
 * your hand, and the others are discarded.
 */
object Sage : CardDef("Sage", 3), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val dig = digFor { costOf(it.def) >= 3 }
		putAllIntoHand(dig.found)
		discardAll(dig)
	}
}

/**
 * +$2. You may put your deck into your discard pile, without looking at it (it isn't discarding,
 * so Tunnel doesn't react). Then put a card from your discard pile onto your deck: that isn't
 * optional.
 */
object Scavenger : CardDef("Scavenger", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		if (!deck.isEmpty() && yesNo("Put your deck into your discard pile?")) putDeckIntoDiscardPile()
		putOnDeck(AnyCard, from = discardPile)
	}
}

/**
 * +1 Buy. Discard any number of cards and draw as many (drawing isn't +Cards). Then discard any
 * number of cards for +$1 each: zero both times is fine.
 */
object Storeroom : CardDef("Storeroom", 3), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		val discarded = discardFromHand(0, ANY_NUMBER)
		draw(discarded.size)
		val forCoins = discardFromHand(0, ANY_NUMBER, suffix = "for +\$1 each")
		plusCoins(forCoins.size)
	}
}

/**
 * +1 Card, +1 Action. Reveal your top card: if it's a Curse, Ruins, Shelter or Victory card, it
 * goes into your hand; otherwise back on top.
 */
object Vagrant : CardDef("Vagrant", 2), Action {
	private val takes = listOf(CardType.CURSE, CardType.RUINS, CardType.SHELTER, CardType.VICTORY)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		for (card in revealFromDeck(1)) {
			if (takes.any { game.isType(card, it) }) putIntoHand(card) else putOnDeck(card)
		}
	}
}

/**
 * +1 Card, +2 Actions. Reveal your top 3 cards: put the Action cards back in the order you
 * choose, then discard the rest.
 */
object WanderingMinstrel : CardDef("Wandering Minstrel", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		val revealed = revealFromDeck(3).toList()
		putOnDeckInOrder(revealed.filter { it.isAction }, "Put the Action cards back in any order")
		discardAll(revealed.filterNot { it.isAction })
	}
}

val DARK_AGES: List<CardDef> = listOf(
	Altar, Armory, BandOfMisfits, Count, Forager, Ironmonger, JunkDealer, Mystic, PoorHouse,
	Rebuild, Sage, Scavenger, Storeroom, Vagrant, WanderingMinstrel,
)
