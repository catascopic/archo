package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.GameRule
import dominion.card.Treasure
import dominion.card.Victory
import dominion.card.WhenGainThis
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.CardInstance
import dominion.game.CostRelation
import dominion.game.Labeled
import dominion.game.NameFor
import dominion.game.Occurrence
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.ScoringScope
import dominion.game.ThenGain
import dominion.game.Tracked
import dominion.game.TreasureCard
import dominion.game.costText
import dominion.game.differentlyNamedCount
import dominion.game.oneOfEachName
import dominion.game.upTo

// Cornucopia & Guilds (2nd edition, 2024): the two small sets, combined into one. Cornucopia is
// about variety, rewarding differently named cards; Guilds about Coffers and overpaying.
// So far the cards that needed only a little from the engine (counting differently named cards,
// playing a set-aside card at the start of the next turn), and the Coffers cards. The rest of the
// set, and what each part needs, is in IDEAS.md.

/** +1 Action, +1 Buy, +1 Coffers. */
object CandlestickMaker : CardDef("Candlestick Maker", 2), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		plusBuys(1)
		plusCoffers(1)
	}
}

/** +1 Card, +1 Action. You may discard a card for +1 Action, then you may discard a card for +1 Buy. */
object Hamlet : CardDef("Hamlet", 2), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		// "Discard a card for +1 Action" is "if you do": no card discarded, no bonus.
		if (discard(AnyCard, from = hand, optional = true, suffix = "for +1 Action") != null) plusActions(1)
		if (discard(AnyCard, from = hand, optional = true, suffix = "for +1 Buy") != null) plusBuys(1)
	}
}

/**
 * +1 Action. Reveal your hand: if no two cards in it share a name, +3 Cards, otherwise +1 Card.
 * An empty hand has no two the same, so it draws 3.
 */
object Menagerie : CardDef("Menagerie", 3), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		revealHand()
		plusCards(if (hand.differentlyNamedCount() == hand.size) 3 else 1)
	}
}

/**
 * +1 Card, +$1. You may play an Action card from your hand that you don't have a copy of in play,
 * using no Action. Shop itself is in play, so it can't play another Shop. What's in play is
 * checked as you choose: cards that have left play don't count.
 */
object Shop : CardDef("Shop", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusCoins(1)
		val notInPlay = ActionCard.where("that you don't have a copy of in play") { it !in inPlay }
		val action = chooseCard(notInPlay, hand, Purpose.PLAY, optional = true) ?: return
		play(action)
	}
}

/**
 * +1 Action. Reveal your top 3 cards; the player to your left picks one of them, which you discard,
 * and the rest go into your hand. With fewer than 3 cards to reveal, they still pick one.
 */
object Advisor : CardDef("Advisor", 4), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val revealed = revealFromDeck(3)
		val chosen = playerToLeft.chooseCard(
			"Choose a card $player revealed for them to discard", revealed, Purpose.DISCARD_FOR_OPPONENT, optional = false)
		if (chosen != null) discard(chosen)
		for (card in revealed) putIntoHand(card)
	}
}

/**
 * +1 Card, +2 Actions. When you gain it, on anyone's turn, you may set aside an Action or Treasure
 * from your hand (it may be this Farmhands, gained to your hand), and play it at the start of your
 * next turn, using no Action, in place of your Action phase. Other when-gain abilities can go
 * first. A Duration played then stays out until the turn after, like any other.
 */
object Farmhands : CardDef("Farmhands", 4), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		val chosen = chooseCard(
			ActionCard or TreasureCard, hand, Purpose.SET_ASIDE, optional = true,
			suffix = "to play at the start of your next turn") ?: return
		playAtStartOfNextTurn(chosen)
	}
}

/** +1 Card, +2 Actions. You may discard a Treasure for +1 Coffers: no Treasure discarded, no Coffers. */
object Plaza : CardDef("Plaza", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		if (discard(TreasureCard, from = hand, optional = true, suffix = "for +1 Coffers") != null) plusCoffers(1)
	}
}

/**
 * Do this twice: trash a card from your hand, then gain a card costing exactly $1 more than it.
 * One card at a time, gain included, so when-trash and when-gain abilities from the first come
 * before the second card is chosen.
 */
object Remake : CardDef("Remake", 4), Action {
	override suspend fun Play.effect() {
		val upgrade = ThenGain(+1, CostRelation.EXACTLY)
		// `repeat(2) { … }` runs the block twice; `return@repeat` ends only this time through,
		// as `continue` would in a loop: with nothing to trash, there's nothing to gain.
		repeat(2) {
			val trashed = trashFromHand(thenGain = upgrade) ?: return@repeat
			gainCardFor(trashed, upgrade)
		}
	}
}

/** +1 Card, +1 Action, +1 Coffers. In games using it, every player starts with 1 Coffers. */
object Baker : CardDef("Baker", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoffers(1)
	}

	override val inGamesUsingThis = listOf(
		GameRule.Setup { for (each in players) PlayerScope(this, each).plusCoffers(1) },
	)
}

/**
 * +2 Coffers. You may trash a card from your hand, and if you do, spend any number of Coffers
 * (none, or more than the 2 just taken) and gain a card costing up to $1 more than it per Coffers
 * spent. Those Coffers still give +$1 each, as spending them always does. With none spent, the
 * gain is still up to the trashed card's cost.
 */
object Butcher : CardDef("Butcher", 5), Action {
	override suspend fun Play.effect() {
		plusCoffers(2)
		val trashed = trashFromHand(thenGain = ThenGain(+spendableCoffers), optional = true) ?: return
		val spent = spendAnyCoffers("Spend Coffers: gain a card costing up to \$1 more than ${trashed.def} per Coffers", subject = trashed) {
			Spend(it, "Spend $it (gain a card costing up to ${costText(costOf(trashed.def) + it, potionsIn(trashed.def))})")
		}
		gainCardFor(trashed, ThenGain(+spent))
	}

	/** One answer to "how many Coffers?": the number, and its wording. */
	data class Spend(val coffers: Int, override val label: String) : Labeled
}

/** Reveal your top 4 cards. Put one of each differently named card among them into your hand, and discard the rest. */
object Carnival : CardDef("Carnival", 5), Action {
	override suspend fun Play.effect() {
		val revealed = revealFromDeck(4)
		for (card in revealed.oneOfEachName()) putIntoHand(card)
		discardAll(revealed)
	}
}

/**
 * +2 Coffers. Each other player discards down to 3 cards in hand. In games using it, whenever
 * anyone gains a card in an Action phase, theirs or anyone else's, they draw a card: one per card
 * gained, whether or not anyone has a Footpad. The start of a turn counts as its Action phase. A
 * draw can take the gained card itself, if it was gained onto the deck.
 */
object Footpad : CardDef("Footpad", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoffers(2)
		attack { discardDownTo(3) }
	}

	override val inGamesUsingThis = listOf(
		GameRule.Responds { occurrence ->
			val inActionPhase = game.currentTurn?.phase?.isActionPhase == true
			if (occurrence !is Occurrence.CardGained || occurrence.gainer != player || !inActionPhase) return@Responds emptyList()
			listOf(Response(null, mandatory = true, ability = Footpad, label = "Footpad") { draw(1) })
		},
	)
}

/**
 * Makes no $. Gain a card costing up to $1 per differently named card you have in play, counting
 * this, as it's played (so it's best played last). If that gained card is a Victory card, trash
 * this, even if something has moved the gained card since. If nothing was gained, nothing is
 * trashed. Played twice (Tiara), it counts again, without itself if the first gain trashed it.
 */
object HornOfPlenty : CardDef("Horn of Plenty", 5), Treasure {
	override val coinValue = 0 // it gains instead

	override suspend fun Play.effect() {
		val gained = gainCard(AnyCard costing upTo(inPlay.differentlyNamedCount())) ?: return
		if (gained.card.isVictory) trashThis()
	}
}

/**
 * +1 Card, +1 Action. Reveal your hand, then reveal cards from your deck until one turns up that
 * isn't a copy of a card in your hand. Put that one into your hand and discard the rest.
 */
object HuntingParty : CardDef("Hunting Party", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		revealHand()
		val dig = digFor { it.def !in hand }
		for (card in dig.found) putIntoHand(card)
		discardAll(dig.others)
	}
}

/**
 * +$2. Each other player discards their top card. A Victory card gives them a Curse; anything else,
 * you choose whether they gain a copy or you do (Potion cards included). If that card's pile is
 * empty, or it has none, nobody gains a copy and you aren't asked.
 */
object Jester : CardDef("Jester", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			val discarded = discardFromDeck() ?: return@attack
			if (discarded.isVictory) {
				gain(Curse)
				return@attack
			}
			if (game.supply.pileFor(discarded.def) == null) return@attack
			val who = attacker.choose("$player discarded ${discarded.def}: who gains a copy?", Choice.entries, subject = discarded)
			when (who) {
				Choice.THEY_GAIN -> gain(discarded.def)
				Choice.YOU_GAIN -> attacker.gain(discarded.def)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		THEY_GAIN("They gain a copy"),
		YOU_GAIN("You gain a copy"),
	}
}

/**
 * Name a card, then reveal cards from your deck until 3 turn up that aren't named that. Put those
 * 3 into your hand and discard the rest. It isn't drawing, so nothing that changes draws applies.
 */
object Journeyman : CardDef("Journeyman", 5), Action {
	override suspend fun Play.effect() {
		val named = nameACard("Name a card for Journeyman to skip", NameFor.SKIP)
		val dig = digFor(3) { it.def != named }
		for (card in dig.found) putIntoHand(card)
		discardAll(dig.others)
	}
}

/**
 * +1 Buy, +$1. At the end of your Buy phase this turn, +1 Coffers for each card you gained in that
 * Buy phase: bought or not, and before it was played too. Too late to spend them on a buy. Played
 * twice (Throne Room), it gives them twice.
 */
object MerchantGuild : CardDef("Merchant Guild", 5), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(1)
		atEndOfBuyPhase { plusCoffers(gainedThisTurn(Phase.BUY).size) }
	}
}

/**
 * Gain a Gold. Each other player gains a Curse, and if they did, draws a card: one at a time, each
 * finishing before the next. Gaining a Curse that Watchtower then trashes still counts; none left,
 * or Possession taking it, doesn't. The others gain their Curses even if there's no Gold.
 */
object Soothsayer : CardDef("Soothsayer", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		gain(Gold)
		attack {
			if (gain(Curse) != null) draw(1)
		}
	}
}

/** Worth 2 VP for every 5 differently named cards you have, rounded down, counting itself. */
object Fairgrounds : CardDef("Fairgrounds", 6), Victory {
	override fun ScoringScope.victoryPoints(card: CardInstance) = 2 * (cards.differentlyNamedCount() / 5)
}

/** The Cornucopia & Guilds cards we have so far. */
val CORNUCOPIA_GUILDS: List<CardDef> = listOf(
	CandlestickMaker, Hamlet, Menagerie, Shop, Advisor, Farmhands, Plaza, Remake, Baker, Butcher, Carnival, Footpad,
	HornOfPlenty, HuntingParty, Jester, Journeyman, MerchantGuild, Soothsayer, Fairgrounds,
)
