package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.GainLimit
import dominion.game.GameRule
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Labeled
import dominion.game.NameFor
import dominion.game.Occurrence
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.ScoringScope
import dominion.game.SplitPile
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.Trigger
import dominion.game.Victory
import dominion.game.VictoryCard
import dominion.game.WhenGainThis
import dominion.game.WhenTrashThis
import dominion.game.attack
import dominion.game.between
import dominion.game.differentlyNamedCount
import dominion.game.named
import dominion.game.notOfType
import dominion.game.ofType
import dominion.game.upTo

// Dark Ages (2012), as the cards read now: it has had errata but no new edition (see "Card
// versions" in IDEAS.md). Done in rounds, by what each part needs from the engine: see IDEAS.md.
// Band of Misfits came first, as a preview.

/** Trash a card from your hand, then gain a card costing up to $5: the gain happens with an empty hand too. */
object Altar : KingdomCard("Altar", 6), Action {
	override suspend fun Play.effect() {
		trashFromHand(1)
		gainCard(AnyCard costing upTo(5))
	}
}

/** Gain a card costing up to $4 onto your deck. */
object Armory : KingdomCard("Armory", 4), Action {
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
object BandOfMisfits : KingdomCard("Band of Misfits", 5, CardType.COMMAND), Action {
	override suspend fun Play.effect() {
		val allowed = ActionCard costing lessThan(BandOfMisfits) except CardType.COMMAND except CardType.DURATION
		val choice = chooseCard(allowed, game.supply.topCards, Purpose.PLAY, optional = false) ?: return
		playLeavingIt(choice)
	}
}

/** +1 Card, +2 Actions. Gain a Spoils, from the Spoils pile outside the Supply. */
object BanditCamp : KingdomCard("Bandit Camp", 5), Action {
	override val inGamesUsingThis = listOf(Spoils.Pile)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		gain(Spoils)
	}
}

/**
 * Gain 3 Coppers to your hand. When another player plays an Attack, you may first discard this
 * from your hand to gain 2 Silvers, the first onto your deck. That doesn't protect you from it.
 * Several Beggars can each be discarded for the same Attack.
 */
object Beggar : KingdomCard("Beggar", 2, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		repeat(3) { gain(Copper, hand) }
	}

	override fun PlayerScope.onAttackPlayed(occurrence: Occurrence.AttackPlayed, card: Card): Response? =
		if (occurrence.attack.player != player && card in hand) {
			Response(card) {
				if (discard(card)) {
					gain(Silver, deck)
					gain(Silver)
				}
			}
		} else {
			null
		}
}

/**
 * Look at your top 3 cards, then either put them into your hand, or discard them and +3 Cards.
 * When you trash this, gain a cheaper card.
 */
object Catacombs : KingdomCard("Catacombs", 5), Action, WhenTrashThis {
	override suspend fun Play.effect() {
		val looking = lookAtFromDeck(3)
		when (choose(Choice.entries, subject = looking.top)) {
			Choice.TAKE -> putAllIntoHand(looking.toList())
			Choice.DISCARD -> {
				discardAll(looking)
				plusCards(3)
			}
		}
	}

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		gainCard(AnyCard costing lessThan(Catacombs))
	}

	enum class Choice(override val label: String) : Labeled {
		TAKE("Put them into your hand"),
		DISCARD("Discard them, +3 Cards"),
	}
}

/**
 * Two choices, one after the other. First: discard 2 cards, put a card from your hand onto your
 * deck, or gain a Copper. Then: +$3, trash your hand, or gain a Duchy. Each happens as far as it
 * can: with one card in hand, "discard 2" discards it, and the second choice still comes.
 */
object Count : KingdomCard("Count", 5), Action {
	override suspend fun Play.effect() {
		when (choose(First.entries)) {
			First.DISCARD -> discardFromHand(2)
			First.TOP_DECK -> putOnDeckFromHand(1)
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
 * $1, +1 Buy. You may play a non-Duration Treasure from your hand twice, then trash it: unless it
 * left play when played, which loses track of it. It makes its $ both times anyway.
 */
object Counterfeit : KingdomCard("Counterfeit", 5), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
		val treasure = chooseCard(TreasureCard except CardType.DURATION, hand, Purpose.PLAY, optional = true) ?: return
		trash(play(treasure, times = 2).first().played)
	}
}

/**
 * +2 Cards. Each other player gains a Ruins, in turn order. Then you may play a Cultist from your
 * hand, which uses no Action: an Attack of its own, so a Moat must be revealed again. When you
 * trash this, +3 Cards.
 */
object Cultist : KingdomCard("Cultist", 5, CardType.ATTACK, CardType.LOOTER), Action, WhenTrashThis {
	override suspend fun Play.effect() {
		plusCards(2)
		attack { gainFrom(Ruins) }
		chooseCard(named(Cultist), hand, Purpose.PLAY, optional = true)?.let { play(it) }
	}

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		plusCards(3)
	}
}

/**
 * Current (2019) version. You may trash this or an Action card from your hand, for +$5: no $ if
 * you trash neither. "This" only while it's still where it was played, so not after Throne Room's
 * first play trashed it, nor when Band of Misfits plays it from the Supply. When you gain it,
 * gain 2 Ruins, one at a time.
 */
object DeathCart : KingdomCard("Death Cart", 4, CardType.LOOTER), Action, WhenGainThis {
	override suspend fun Play.effect() {
		val itself = listOfNotNull(card.takeIf { canMoveSelf })
		if (trash(ActionCard, from = hand + itself, optional = true, suffix = "for +\$5") != null) plusCoins(5)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		repeat(2) { gainFrom(Ruins) }
	}
}

/** 1 VP per 3 Silvers you have. When you trash this, gain 3 Silvers. */
object Feodum : KingdomCard("Feodum", 4), Victory, WhenTrashThis {
	override fun ScoringScope.victoryPoints(card: Card) = cards.count { it.def == Silver } / 3

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		repeat(3) { gain(Silver) }
	}
}

/**
 * +1 Action, +1 Buy. Trash a card from your hand, then +$1 per differently named Treasure in the
 * trash, counted after trashing: a Treasure just trashed counts.
 */
object Forager : KingdomCard("Forager", 3), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		plusBuys(1)
		trashFromHand(1)
		plusCoins(game.trash.filter { it.isTreasure }.differentlyNamedCount())
	}
}

/**
 * +1 Card, +2 Actions. When you trash this, put it into your hand: it was still trashed, and
 * isn't gained. If something has moved it out of the trash first, it stays where it is.
 */
object Fortress : KingdomCard("Fortress", 4), Action, WhenTrashThis {
	override val movesThis = true

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		putIntoHand(card)
	}
}

/**
 * Either gain a card costing from $3 to $6 from the trash onto your deck, or trash an Action card
 * from your hand and gain a card (of any type) costing up to $3 more than it.
 */
object Graverobber : KingdomCard("Graverobber", 5), Action {
	override suspend fun Play.effect() {
		when (choose(Choice.entries)) {
			Choice.GAIN -> chooseCard(AnyCard costing between(3, 6), game.trash, Purpose.GAIN, optional = false)
				?.let { gain(it, deck) }
			Choice.REMODEL -> {
				val trashed = trashFromHand(ActionCard, upgrade) ?: return
				gainCardFor(trashed, upgrade)
			}
		}
	}

	private val upgrade = GainLimit(+3)

	enum class Choice(override val label: String) : Labeled {
		GAIN("Gain a card costing from \$3 to \$6 from the trash, onto your deck"),
		REMODEL("Trash an Action card from your hand, and gain a card costing up to \$3 more"),
	}
}

/**
 * Current (2022) version. Look through your discard pile: you may trash a non-Treasure from it or
 * from your hand. Gain a card costing up to $3. At the end of your Buy phase this turn, if you
 * gained no cards in that Buy phase, exchange this for a Madman: it goes back to its pile, and a
 * Madman comes to your discard pile, neither gained nor trashed. Not if it has left play, or was
 * played without entering it (Band of Misfits). Throne Room on it exchanges it once.
 */
object Hermit : KingdomCard("Hermit", 3), Action {
	override val inGamesUsingThis = listOf(Madman.Pile)

	override suspend fun Play.effect() {
		trash(notOfType(CardType.TREASURE), from = discardPile + hand, optional = true, source = "from your discard pile or hand")
		gainCard(AnyCard costing upTo(3))
		atEndOfBuyPhase {
			if (gainedThisTurn(Phase.BUY).isEmpty()) exchange(thisCard, Madman)
		}
	}
}

/** +4 Cards. When you trash this, gain a Duchy or 3 Estates. */
object HuntingGrounds : KingdomCard("Hunting Grounds", 6), Action, WhenTrashThis {
	override suspend fun Play.effect() {
		plusCards(4)
	}

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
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
 * +1 Card, +1 Action. Reveal the top card of your deck, and you may discard it. Either way, for
 * each of its types: Action, +1 Action; Treasure, +$1; Victory, +1 Card (all that apply). The
 * card comes after the choice, so a Victory card put back is the card drawn.
 */
object Ironmonger : KingdomCard("Ironmonger", 4), Action {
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
object JunkDealer : KingdomCard("Junk Dealer", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
		trashFromHand(1)
	}
}

/** Gain a Spoils. Each other player gains a Ruins, in turn order, even if there was no Spoils for you. */
object Marauder : KingdomCard("Marauder", 4, CardType.ATTACK, CardType.LOOTER), Action {
	override val inGamesUsingThis = listOf(Spoils.Pile)

	override suspend fun Play.effect() {
		gain(Spoils)
		attack { gainFrom(Ruins) }
	}
}

/**
 * +1 Card, +1 Action, +1 Buy. When one of your cards is trashed, on anyone's turn, you may discard
 * this from your hand to gain a Gold. Being in your hand is what limits it, so it isn't once
 * only: one drawn by a when-trash ability (Rats) can be discarded too, even for the same card.
 */
object MarketSquare : KingdomCard("Market Square", 3, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusBuys(1)
	}

	override fun PlayerScope.onCardTrashed(occurrence: Occurrence.CardTrashed, card: Card): Response? =
		if (card in hand && occurrence.from.owner == player.id) {
			Response(card, oncePerOccurrence = false) { if (discard(card)) gain(Gold) }
		} else {
			null
		}
}

/**
 * +1 Action, +$2. Name a card, then reveal your top card: if you named it, it goes into your
 * hand; if not, back on top. Any card can be named.
 */
object Mystic : KingdomCard("Mystic", 5), Action {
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
 * Current (2019) version. Trash this. Only if you did: gain 2 Spoils, and each other player with
 * 5 or more cards in hand reveals it and discards a card you choose. So Throne Room on it works
 * once, and played without entering play (Band of Misfits) it does nothing. Moat can be revealed
 * when it's played, whether or not the trashing then works.
 */
object Pillage : KingdomCard("Pillage", 5, CardType.ATTACK), Action {
	override val inGamesUsingThis = listOf(Spoils.Pile)

	override suspend fun Play.effect() {
		if (!trashSelf()) return
		repeat(2) { gain(Spoils) }
		attack {
			if (hand.size >= 5) {
				revealHand()
				attacker.chooseCard("Choose a card for $player to discard", hand, Purpose.DISCARD_FOR_OPPONENT, optional = false)
					?.let { discard(it) }
			}
		}
	}
}

/**
 * +$4. Reveal your hand, then -$1 per Treasure in it, but never below $0: $ you had before
 * playing it can be lost too.
 */
object PoorHouse : KingdomCard("Poor House", 1), Action {
	override suspend fun Play.effect() {
		plusCoins(4)
		revealHand()
		minusCoins(hand.count { it.isTreasure })
	}
}

/**
 * You may play a non-Duration Action card from your hand twice. Then trash it, unless it left
 * play when played, and gain an Action card costing exactly $1 more than it, trashed or not.
 */
object Procession : KingdomCard("Procession", 4), Action {
	override suspend fun Play.effect() {
		val action = chooseCard(ActionCard except CardType.DURATION, hand, Purpose.PLAY, optional = true) ?: return
		trash(play(action, times = 2).first().played)
		gainCardFor(action, GainLimit(+1, exact = true, gains = ActionCard))
	}
}

/**
 * +1 Card, +1 Action. Gain a Rats, then trash a card from your hand that isn't a Rats; with only
 * Rats in hand, reveal them instead. When you trash this, +1 Card. Its pile has 20 cards.
 */
object Rats : KingdomCard("Rats", 4), Action, WhenTrashThis {
	override val pileSize = 20

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		gain(Rats)
		when {
			hand.any { it.def != Rats } -> trashFromHand(AnyCard except Rats)
			!hand.isEmpty() -> revealHand()
		}
	}

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		plusCards(1)
	}
}

/**
 * +1 Action. Name a card (any name), then reveal cards from your deck until a Victory card you
 * didn't name turns up. Discard the others, then trash the Victory card and gain a Victory card
 * costing up to $3 more than it (in that order). With none found, everything revealed is discarded.
 */
object Rebuild : KingdomCard("Rebuild", 5), Action {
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
 * +$2. If there's a card costing from $3 to $6 in the trash, gain one of them. Only if there
 * isn't, each other player reveals their top 2 cards, trashes one costing from $3 to $6 (their
 * choice), and discards the rest. Moat can be revealed either way: it's an Attack when played.
 */
object Rogue : KingdomCard("Rogue", 5, CardType.ATTACK), Action {
	private val worthTaking = AnyCard costing between(3, 6)

	override suspend fun Play.effect() {
		plusCoins(2)
		if (game.trash.any { worthTaking.matches(game, it) }) {
			chooseCard(worthTaking, game.trash, Purpose.GAIN, optional = false)?.let { gain(it) }
		} else {
			attack {
				val revealed = revealFromDeck(2)
				trash(worthTaking, from = revealed)
				discardAll(revealed)
			}
		}
	}
}

/**
 * +1 Action. Reveal cards from your deck until one costing $3 or more turns up: it goes into
 * your hand, and the others are discarded.
 */
object Sage : KingdomCard("Sage", 3), Action {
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
object Scavenger : KingdomCard("Scavenger", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		if (!deck.isEmpty() && yesNo("Put your deck into your discard pile?")) putDeckIntoDiscardPile()
		putOnDeck(AnyCard, from = discardPile)
	}
}

/** +$1. Choose one: +2 Actions, +2 Buys, or gain a Silver. When you trash this, gain an Attack card. */
object Squire : KingdomCard("Squire", 2), Action, WhenTrashThis {
	override suspend fun Play.effect() {
		plusCoins(1)
		when (choose(Choice.entries)) {
			Choice.ACTIONS -> plusActions(2)
			Choice.BUYS -> plusBuys(2)
			Choice.SILVER -> gain(Silver)
		}
	}

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		gainCard(ofType(CardType.ATTACK))
	}

	enum class Choice(override val label: String) : Labeled {
		ACTIONS("+2 Actions"),
		BUYS("+2 Buys"),
		SILVER("Gain a Silver"),
	}
}

/**
 * +1 Buy. Discard any number of cards and draw as many (drawing isn't +Cards). Then discard any
 * number of cards for +$1 each: zero both times is fine.
 */
object Storeroom : KingdomCard("Storeroom", 3), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		val discarded = discardFromHand(0, ANY_NUMBER)
		draw(discarded.size)
		val forCoins = discardFromHand(0, ANY_NUMBER, suffix = "for +\$1 each")
		plusCoins(forCoins.size)
	}
}

/**
 * +1 Card, +1 Action. Each other player discards down to 4 cards in hand. When you play another
 * Attack card with this in play, you may first trash this, to gain a Mercenary: before that
 * Attack does anything. Not when Throne Room plays this same Urchin again, and only if it's
 * still in play.
 */
object Urchin : KingdomCard("Urchin", 3, CardType.ATTACK), Action, Trigger {
	override val inGamesUsingThis = listOf(Mercenary.Pile)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		attack { discardDownTo(4) }
	}

	override fun PlayerScope.onAttackPlayed(occurrence: Occurrence.AttackPlayed, card: Card): Response? =
		if (occurrence.attack.player == player && occurrence.attack.card != card && card in inPlay) {
			val here = game.track(card)
			Response(card, needs = listOf(here)) { if (trash(here)) gain(Mercenary) }
		} else {
			null
		}
}

/**
 * +1 Card, +1 Action. Reveal your top card: if it's a Curse, Ruins, Shelter or Victory card, it
 * goes into your hand; otherwise back on top.
 */
object Vagrant : KingdomCard("Vagrant", 2), Action {
	private val takes = setOf(CardType.CURSE, CardType.RUINS, CardType.SHELTER, CardType.VICTORY)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		for (card in revealFromDeck(1)) {
			if (game.typesOf(card).any { it in takes }) putIntoHand(card) else putOnDeck(card)
		}
	}
}

/**
 * +1 Card, +2 Actions. Reveal your top 3 cards: put the Action cards back in the order you
 * choose, then discard the rest.
 */
object WanderingMinstrel : KingdomCard("Wandering Minstrel", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		val revealed = revealFromDeck(3)
		putOnDeckInOrder(revealed.filter { it.isAction }, "Put the Action cards back in any order")
		discardAll(revealed)
	}
}

// ---- Knights ----
// Ten different Knights in one shuffled Kingdom pile, chosen by its own name ([Knights]). Before
// [DARK_AGES], which names that pile: a file's top-level values are set in the order they're
// written, so one used before its line would still be null.

/**
 * A Knight. Each does its own thing, then what all ten do ([knightAbility]), which its
 * `effect` says, as its card does.
 *
 * Knights are Kingdom cards in the rules' sense, but they aren't [KingdomCard]s: they're in the
 * Knights pile, not piles of their own.
 *
 * `abstract class` is a class that can't be made as it is, only extended: each Knight is an
 * `object` that extends it. `protected` members can be used only by it and the classes
 * extending it, so only a Knight can call [knightAbility].
 */
abstract class Knight(name: String, cost: Int = 5) : CardDef(name, cost, CardType.ATTACK, CardType.KNIGHT), Action {
	/**
	 * What every Knight does: each other player reveals their top 2 cards, trashes one of them
	 * costing from $3 to $6 (their choice), and discards the rest; then if a Knight was trashed
	 * by this, this Knight is trashed too, if it's still in play (only the first of Throne Room's
	 * two plays can, and Band of Misfits can't trash the Supply's).
	 */
	protected suspend fun Play.knightAbility() {
		val trashed = attack {
			val revealed = revealFromDeck(2)
			val trashed = trash(AnyCard costing between(3, 6), from = revealed)
			discardAll(revealed)
			trashed
		}
		// Whether a trashed card is a Knight is asked as it is now, in the trash.
		if (trashed.any { it != null && it.isType(CardType.KNIGHT) }) trashSelf()
	}
}

/** You may trash up to 2 cards from your hand (a Knight among them doesn't trash this). */
object DameAnna : Knight("Dame Anna") {
	override suspend fun Play.effect() {
		trashFromHand(0, 2)
		knightAbility()
	}
}

/** Worth 2 VP. */
object DameJosephine : Knight("Dame Josephine"), Victory {
	override val victoryPointValue = 2

	override suspend fun Play.effect() {
		knightAbility()
	}
}

/** +2 Actions. */
object DameMolly : Knight("Dame Molly") {
	override suspend fun Play.effect() {
		plusActions(2)
		knightAbility()
	}
}

/** You may gain a card costing up to $3. */
object DameNatalie : Knight("Dame Natalie") {
	override suspend fun Play.effect() {
		gainCard(AnyCard costing upTo(3), optional = true)
		knightAbility()
	}
}

/** +$2. */
object DameSylvia : Knight("Dame Sylvia") {
	override suspend fun Play.effect() {
		plusCoins(2)
		knightAbility()
	}
}

/** +1 Card, +1 Action. */
object SirBailey : Knight("Sir Bailey") {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		knightAbility()
	}
}

/** +2 Cards. */
object SirDestry : Knight("Sir Destry") {
	override suspend fun Play.effect() {
		plusCards(2)
		knightAbility()
	}
}

/** Costs $4, not $5. +2 Buys. */
object SirMartin : Knight("Sir Martin", 4) {
	override suspend fun Play.effect() {
		plusBuys(2)
		knightAbility()
	}
}

/**
 * Each other player discards down to 3 cards in hand, all of them before any reveals for the
 * Knight's ability. One Attack: a Moat revealed for it counts for both.
 */
object SirMichael : Knight("Sir Michael") {
	override suspend fun Play.effect() {
		attack { discardDownTo(3) }
		knightAbility()
	}
}

/** When you trash this, gain a Gold: whoever trashes it, the victim of another Knight included. */
object SirVander : Knight("Sir Vander"), WhenTrashThis {
	override suspend fun Play.effect() {
		knightAbility()
	}

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		gain(Gold)
	}
}

/** The ten Knights, one of each in the Knights pile. */
val KNIGHTS: List<CardDef> =
	listOf(DameAnna, DameJosephine, DameMolly, DameNatalie, DameSylvia, SirBailey, SirDestry, SirMartin, SirMichael, SirVander)

/**
 * The Knights pile: the ten Knights, shuffled, of which only the top one is seen. As its
 * Randomizer says, it's a $5 Action–Attack–Knight pile, though Sir Martin costs $4 and Dame
 * Josephine is a Victory card too.
 */
val Knights = SplitPile("Knights", 5, setOf(CardType.ACTION, CardType.ATTACK, CardType.KNIGHT), KNIGHTS, shuffled = true)

val DARK_AGES: List<KingdomPile> = listOf(
	Altar, Armory, BandOfMisfits, BanditCamp, Beggar, Catacombs, Count, Counterfeit, Cultist,
	DeathCart, Feodum, Forager, Fortress, Graverobber, Hermit, HuntingGrounds, Ironmonger, JunkDealer,
	Knights, Marauder, MarketSquare, Mystic, Pillage, PoorHouse, Procession, Rats, Rebuild, Rogue, Sage,
	Scavenger, Squire, Storeroom, Urchin, Vagrant, WanderingMinstrel,
)

// ---- Cards from piles outside the Supply ----
// Each is in the game with the card that names it, as a non-Supply pile: they cost $0, and
// "return this" puts one back on its pile.

/** +2 Actions. Return this to the Madman pile; only if you did, +1 Card per card in your hand. */
object Madman : CardDef("Madman", 0), Action {
	val Pile = GameRule.PileOutsideSupply(Madman, 10)

	override suspend fun Play.effect() {
		plusActions(2)
		if (returnToPile(thisCard)) plusCards(hand.size)
	}
}

/**
 * You may trash 2 cards from your hand. Only if you trashed 2: +2 Cards, +$2, and each other
 * player discards down to 3 cards in hand. Trashing just 1 (all you have) does nothing more.
 */
object Mercenary : CardDef("Mercenary", 0, CardType.ATTACK), Action {
	val Pile = GameRule.PileOutsideSupply(Mercenary, 10)

	override suspend fun Play.effect() {
		val chosen = chooseCards(AnyCard, hand, Purpose.TRASH, min = 2, max = 2, optional = true)
		if (trashAll(chosen).size < 2) return
		plusCards(2)
		plusCoins(2)
		attack { discardDownTo(3) }
	}
}

/**
 * $3. When you play this, return it to the Spoils pile: played twice (Counterfeit), it makes $3
 * both times, and goes back once.
 */
object Spoils : CardDef("Spoils", 0), Treasure {
	val Pile = GameRule.PileOutsideSupply(Spoils, 15)

	override val coinValue = 3

	override suspend fun Play.effect() {
		produceCoins()
		returnToPile(thisCard)
	}
}

/** The cards in Dark Ages' piles outside the Supply. */
val DARK_AGES_NON_SUPPLY: List<CardDef> = listOf(Madman, Mercenary, Spoils)

// ---- Ruins ----
// In a game with a Looter, the Supply has a Ruins pile ([Ruins]): dealt from 10 of each of
// these, shuffled, and only its top card seen.

/** +$1. */
object AbandonedMine : CardDef("Abandoned Mine", 0, CardType.RUINS), Action {
	override suspend fun Play.effect() {
		plusCoins(1)
	}
}

/** +1 Card. */
object RuinedLibrary : CardDef("Ruined Library", 0, CardType.RUINS), Action {
	override suspend fun Play.effect() {
		plusCards(1)
	}
}

/** +1 Buy. */
object RuinedMarket : CardDef("Ruined Market", 0, CardType.RUINS), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
	}
}

/** +1 Action. */
object RuinedVillage : CardDef("Ruined Village", 0, CardType.RUINS), Action {
	override suspend fun Play.effect() {
		plusActions(1)
	}
}

/**
 * Looks at the top 2 cards of your deck (shuffling if needed, as for drawing), then either
 * discards both or puts them back in any order.
 */
object Survivors : CardDef("Survivors", 0, CardType.RUINS), Action {
	override suspend fun Play.effect() {
		val looking = lookAtFromDeck(2)
		if (!looking.isEmpty()) {
			when (choose(Choice.entries, "You look at ${looking.joinToString { it.def.name }}", subject = looking.top)) {
				Choice.DISCARD -> discardAll(looking)
				Choice.PUT_BACK -> putBackInAnyOrder(looking)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		DISCARD("Discard them"),
		PUT_BACK("Put them back in any order"),
	}
}

/** The five Ruins. */
val RUINS: List<CardDef> = listOf(AbandonedMine, RuinedLibrary, RuinedMarket, RuinedVillage, Survivors)

/**
 * The Ruins pile, in the Supply in a game where a Kingdom card is a Looter (Cultist, Death Cart,
 * Marauder): the type brings it, through [RULES_BY_TYPE]. As many Ruins as there are Curses (10
 * for each player after the first), dealt from 10 of each, shuffled.
 */
val Ruins = GameRule.ShuffledSupplyPile("Ruins", RUINS, copiesOfEach = 10) { players -> 10 * (players - 1) }

// ---- Shelters ----
// In a game with Shelters ([Game.usesShelters]), each player starts with these three instead of
// 3 Estates. They belong to no pile, so they can't be returned to one or exchanged.

/**
 * Current (2022) version. When you gain a Victory card, you may trash this from your hand: on
 * anyone's turn, however you gained it, bought or not. Once for each Victory card gained.
 */
object Hovel : CardDef("Hovel", 1, CardType.REACTION, CardType.SHELTER), Trigger {
	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? =
		if (card in hand && occurrence.gainer == player && game.isType(occurrence.gained.card, CardType.VICTORY)) {
			val here = game.track(card)
			Response(card, needs = listOf(here)) { trash(here) }
		} else {
			null
		}
}

/** +2 Actions. */
object Necropolis : CardDef("Necropolis", 1, CardType.SHELTER), Action {
	override suspend fun Play.effect() {
		plusActions(2)
	}
}

/**
 * A Victory card worth 0 VP. When you trash it, +1 Card: for whoever trashes it, as with every
 * when-trash ability. Swindler's victim trashes their own card, so it's they who draw.
 */
object OvergrownEstate : CardDef("Overgrown Estate", 1, CardType.SHELTER), Victory, WhenTrashThis {
	override val victoryPointValue = 0

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		plusCards(1)
	}
}

/** Each player's three Shelters, which replace the starting Estates in a game with Shelters. */
val SHELTERS: List<CardDef> = listOf(Hovel, Necropolis, OvergrownEstate)
