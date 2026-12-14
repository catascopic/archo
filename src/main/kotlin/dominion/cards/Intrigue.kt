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
import dominion.game.Labeled
import dominion.game.MoveReason
import dominion.game.NameFor
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.ScoringScope
import dominion.game.GainLimit
import dominion.game.Treasure
import dominion.game.Victory
import dominion.game.attack
import dominion.game.exactly
import dominion.game.named
import dominion.game.upTo

// The kingdom cards of Intrigue (2nd edition), then the six removed in the 2nd edition.
// Same conventions as BaseSet.kt: bold bonuses use plusX, costs are read with costOf().
//
// For "choose one" cards, the options are listed in the order the card prints them.

object Baron : KingdomCard("Baron", 4), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		val estate = discard(named(Estate), from = hand, optional = true)
		if (estate != null) plusCoins(4) else gain(Estate)
	}
}

object Bridge : KingdomCard("Bridge", 4), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(1)
		thisTurn { reduceCosts(1) }
	}
}

object Conspirator : KingdomCard("Conspirator", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		// Counts plays, not cards: a card played twice by Throne Room counts twice.
		if (playedThisTurn.count { it.isAction } >= 3) {
			plusCards(1)
			plusActions(1)
		}
	}
}

object Courtier : KingdomCard("Courtier", 5), Action {
	override suspend fun Play.effect() {
		val revealed = reveal(AnyCard, from = hand) ?: return
		for (pick in chooseSeveral(Choice.entries, revealed.types.size, prompt = "Choose one per type of ${revealed.def}")) {
			when (pick) {
				Choice.ACTION -> plusActions(1)
				Choice.BUY -> plusBuys(1)
				Choice.COINS -> plusCoins(3)
				Choice.GOLD -> gain(Gold)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		ACTION("+1 Action"),
		BUY("+1 Buy"),
		COINS("+\$3"),
		GOLD("Gain a Gold"),
	}
}

object Courtyard : KingdomCard("Courtyard", 2), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		putOnDeckFromHand(1)
	}
}

object Diplomat : KingdomCard("Diplomat", 4), Action, AttackReaction {
	override suspend fun Play.effect() {
		plusCards(2)
		if (hand.size <= 5) plusActions(2)
	}

	override fun PlayerScope.canReveal(attack: Play) = hand.size >= 5

	override suspend fun PlayerScope.reactToAttack(attack: Play): Boolean {
		draw(2)
		discardFromHand(3)
		return false // Diplomat doesn't protect you from the Attack
	}
}

object Duke : KingdomCard("Duke", 5), Victory {
	override fun ScoringScope.victoryPoints(card: Card) = count(Duchy)
}

/** Called Harem in older printings. */
object Farm : KingdomCard("Farm", 6), Treasure, Victory {
	override val coinValue = 2

	override val victoryPointValue = 2
}

object Ironworks : KingdomCard("Ironworks", 4), Action {
	override suspend fun Play.effect() {
		val gained = gainCardCostingUpTo(4)?.card ?: return
		// A card with several types gets several bonuses (Farm: +$1 and +1 Card). They depend only
		// on what was gained, so they still come if Watchtower has trashed it since.
		if (gained.isAction) plusActions(1)
		if (gained.isTreasure) plusCoins(1)
		if (gained.isVictory) plusCards(1)
	}
}

object Lurker : KingdomCard("Lurker", 2), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		when (choose(Choice.entries)) {
			Choice.TRASH -> trash(ActionCard, game.supply.topCards)
			Choice.GAIN -> chooseCard(
				ActionCard, game.trash, Purpose.GAIN,
				optional = false)?.let { gain(it) }
		}
	}

	enum class Choice(override val label: String) : Labeled {
		TRASH("Trash an Action card from the Supply"),
		GAIN("Gain an Action card from the trash"),
	}
}

object Masquerade : KingdomCard("Masquerade", 3), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		// Everyone with cards in hand passes one to the next such player, all at once: so every
		// choice is made before any card moves.
		val passers = (listOf<PlayerScope>(this) + others).filter { !it.hand.isEmpty() }
		if (passers.size >= 2) {
			val passes = passers.mapIndexed { i, from ->
				val receiver = passers[(i + 1) % passers.size]
				val card = from.chooseCard(AnyCard, from.hand, Purpose.PASS, optional = false, suffix = "to ${receiver.player}")!!
				card to receiver.hand // `a to b` makes a Pair
			}
			// Passing isn't gaining: the card just moves to another player's hand. Its owner
			// changes with it, because ownership comes from the zone a card is in.
			for ((card, hand) in passes) game.move(card, hand, reason = MoveReason.PASS)
		}
		trashFromHand(0, 1)
	}
}

object Mill : KingdomCard("Mill", 4), Action, Victory {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val discarded = discardFromHand(2, optional = true)
		if (discarded.size == 2) plusCoins(2) // with only 1 card in hand, you can discard it but get nothing
	}

	override val victoryPointValue = 1
}

object MiningVillage : KingdomCard("Mining Village", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		// Only ask if trashing could work: under Throne Room, the second play can't trash it again.
		if (canMoveSelf && mayDo(Purpose.TRASH, card) && trashSelf()) plusCoins(2)
	}
}

object Minion : KingdomCard("Minion", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		when (choose(Choice.entries)) {
			Choice.COINS -> plusCoins(2)
			Choice.ATTACK -> {
				discardAll(hand)
				plusCards(4)
				attack {
					if (hand.size >= 5) {
						discardAll(hand)
						draw(4)
					}
				}
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		COINS("+\$2"),
		ATTACK("Discard your hand, +4 Cards; others with 5+ cards in hand discard theirs and draw 4"),
	}
}

object Nobles : KingdomCard("Nobles", 6), Action, Victory {
	override suspend fun Play.effect() {
		when (choose(Choice.entries)) {
			Choice.CARDS -> plusCards(3)
			Choice.ACTIONS -> plusActions(2)
		}
	}

	override val victoryPointValue = 2

	enum class Choice(override val label: String) : Labeled {
		CARDS("+3 Cards"),
		ACTIONS("+2 Actions"),
	}
}

object Patrol : KingdomCard("Patrol", 5), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		val revealed = revealFromDeck(4)
		putAllIntoHand(revealed.filter { it.isVictory || it.isCurse })
		putBackInAnyOrder(revealed)
	}
}

object Pawn : KingdomCard("Pawn", 2), Action {
	override suspend fun Play.effect() {
		for (pick in chooseSeveral(Choice.entries, 2)) {
			when (pick) {
				Choice.CARD -> plusCards(1)
				Choice.ACTION -> plusActions(1)
				Choice.BUY -> plusBuys(1)
				Choice.COIN -> plusCoins(1)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		CARD("+1 Card"),
		ACTION("+1 Action"),
		BUY("+1 Buy"),
		COIN("+\$1"),
	}
}

object Replace : KingdomCard("Replace", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		val upgrade = GainLimit(+2)
		val trashed = trashFromHand(AnyCard, upgrade) ?: return
		val gained = gainCardFor(trashed, upgrade) ?: return
		val card = gained.card
		// Both can happen: a Farm goes onto your deck *and* gives out Curses. If a when-gain
		// ability (Watchtower) moved the card first, Replace has lost track of it and can't move it.
		if (card.isAction || card.isTreasure) putOnDeck(gained)
		if (card.isVictory) attack { gain(Curse) }
	}
}

object SecretPassage : KingdomCard("Secret Passage", 4), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(1)
		val card = chooseCard(
			"Put a card from your hand anywhere in your deck",
			hand, Purpose.TOP_DECK, optional = false) ?: return
		putAnywhereInDeck(card)
	}
}

object ShantyTown : KingdomCard("Shanty Town", 3), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		revealHand()
		if (hand.none { it.isAction }) plusCards(2)
	}
}

object Steward : KingdomCard("Steward", 3), Action {
	override suspend fun Play.effect() {
		when (choose(Choice.entries)) {
			Choice.CARDS -> plusCards(2)
			Choice.COINS -> plusCoins(2)
			Choice.TRASH -> trashFromHand(2)
		}
	}

	enum class Choice(override val label: String) : Labeled {
		CARDS("+2 Cards"),
		COINS("+\$2"),
		TRASH("Trash 2 cards from your hand"),
	}
}

object Swindler : KingdomCard("Swindler", 3, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			val trashed = trashFromDeck() ?: return@attack // `return@attack` leaves just this lambda
			val sameCost = exactly(costOf(trashed.def), potionsIn(trashed.def)) // the Potion too: Golem for Golem
			val replacement = attacker.chooseFromSupply(
				"Choose a card ${sameCost.description} for $player to gain",
				Purpose.GIVE) {
				sameCost.matches(game, it)
			} ?: return@attack
			gain(replacement)
		}
	}
}

object Torturer : KingdomCard("Torturer", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		attack {
			// Either option can be picked, even one that can't be done (discarding from an empty hand).
			// Asked of every victim at once; if the Curses run out before one's go, a Curse costs
			// them nothing, so whoever chose to discard may think again.
			when (chooseAhead(Choice.entries, rethink = ifPileRunsOut(Curse) { it == Choice.DISCARD })) {
				Choice.DISCARD -> discardFromHand(2)
				Choice.CURSE -> gain(Curse, dest = hand)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		DISCARD("Discard 2 cards"),
		CURSE("Gain a Curse to your hand"),
	}
}

object TradingPost : KingdomCard("Trading Post", 5), Action {
	override suspend fun Play.effect() {
		val trashed = trashFromHand(2)
		if (trashed.size == 2) gain(Silver, dest = hand)
	}
}

object Upgrade : KingdomCard("Upgrade", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val upgrade = GainLimit(+1, exact = true)
		val trashed = trashFromHand(AnyCard, upgrade) ?: return
		gainCardFor(trashed, upgrade)
	}
}

object WishingWell : KingdomCard("Wishing Well", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		// Any card can be named; your own cards are the only useful guesses.
		val named = nameACard("Name a card, hoping it's your top card", NameFor.GUESS,
			suggestions = game.cardsOf(player).map { it.def }.distinct())
		for (card in revealFromDeck(1)) {
			if (card.def == named) putIntoHand(card) else putOnDeck(card)
		}
	}
}

val INTRIGUE: List<KingdomPile> = listOf(
	Baron, Bridge, Conspirator, Courtier, Courtyard, Diplomat, Duke, Farm, Ironworks, Lurker,
	Masquerade, Mill, MiningVillage, Minion, Nobles, Patrol, Pawn, Replace, SecretPassage,
	ShantyTown, Steward, Swindler, Torturer, TradingPost, Upgrade, WishingWell,
)

// ---- 1st edition only ----

object Coppersmith : KingdomCard("Coppersmith", 4), Action {
	override suspend fun Play.effect() {
		thisTurn { changeCoinValues(about = "Copper makes \$1 more") { card, value -> if (card.def == Copper) value + 1 else value } }
	}
}

object GreatHall : KingdomCard("Great Hall", 3), Action, Victory {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
	}

	override val victoryPointValue = 1
}

object Saboteur : KingdomCard("Saboteur", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		attack {
			val dig = digFor { costOf(it.def) >= 3 }
			val target = dig.found.firstOrNull()
			if (target != null) {
				trash(target)
				// $2 less, keeping any Potion in its cost, like Remodel
				gainCard(AnyCard costing upTo(costOf(target.def) - 2, potionsIn(target.def)), optional = true)
			}
			discardAll(dig)
		}
	}
}

object Scout : KingdomCard("Scout", 4), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val revealed = revealFromDeck(4)
		putAllIntoHand(revealed.filter { it.isVictory })
		putBackInAnyOrder(revealed)
	}
}

object SecretChamber : KingdomCard("Secret Chamber", 2), Action, AttackReaction {
	override suspend fun Play.effect() {
		val discarded = discardFromHand(0, ANY_NUMBER)
		plusCoins(discarded.size)
	}

	override suspend fun PlayerScope.reactToAttack(attack: Play): Boolean {
		draw(2)
		putOnDeckFromHand(2)
		return false
	}
}

object Tribute : KingdomCard("Tribute", 5), Action {
	override suspend fun Play.effect() {
		val left = others.firstOrNull() ?: return
		val revealed = left.revealFromDeck(2)
		val differentCards = revealed.distinctBy { it.def } // one of each name
		left.discardAll(revealed)
		for (card in differentCards) {
			if (card.isAction) plusActions(2)
			if (card.isTreasure) plusCoins(2)
			if (card.isVictory) plusCards(2)
		}
	}
}

val INTRIGUE_FIRST_EDITION: List<KingdomPile> = listOf(Coppersmith, GreatHall, Saboteur, Scout, SecretChamber, Tribute)
