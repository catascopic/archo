package dominion.cards

import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Destination
import dominion.game.GainLimit
import dominion.game.GameRule
import dominion.game.Labeled
import dominion.game.Occurrence
import dominion.game.Play
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.ScoringScope
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.Trigger
import dominion.game.Victory
import dominion.game.WhenDiscardThis
import dominion.game.WhenGainThis
import dominion.game.WhenTrashThis
import dominion.game.isProtectedFromAttacks
import dominion.game.named
import dominion.game.notOfType
import dominion.game.upTo

// Hinterlands (2nd edition, 2022): cards that do something when they're gained, bought or
// discarded, rather than only when played. Done in rounds, by what each part needs from the engine:
// see IDEAS.md. Border Village and Tunnel came first, as previews.

/**
 * Reveal your hand: +1 Card per Victory card in it. The first time you play a Crossroads this
 * turn, +3 Actions too: played again by Throne Room, the second play gives none, and nor does a
 * second Crossroads.
 */
object Crossroads : CardDef("Crossroads", 2), Action {
	override suspend fun Play.effect() {
		revealHand()
		plusCards(hand.count { it.isVictory })
		if (timesPlayed(Crossroads) == 1) plusActions(3)
	}
}

/**
 * A Treasure that makes $1 if it's the first Fool's Gold you played this turn, and $4 otherwise
 * (played twice by Tiara, the second play makes $4). When another player gains a Province, on
 * anyone's turn, you may trash it from your hand to gain a Gold onto your deck; with several in
 * hand, each may. Trashing it any other way gains nothing.
 *
 * Its Reaction isn't to an Attack or to its owner's own gain, so [CardDef.types] can't work out
 * the Reaction type from the interfaces: it's given outright, as for Tunnel.
 */
object FoolsGold : CardDef("Fool's Gold", 2, CardType.REACTION), Treasure, Trigger {
	override val coinValue = 0 // what it makes is worked out as it's played

	override suspend fun Play.effect() {
		plusCoins(if (timesPlayed(FoolsGold) == 1) 1 else 4)
	}

	/** "When another player gains a Province": the Province is the card gained, even if something has moved it since. */
	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? =
		if (occurrence.gainer != player && card in hand && occurrence.gained.card.def == Province) {
			// A Reaction from hand, like Watchtower: offered only while it's in the hand.
			Response(card, oncePerOccurrence = false) {
				if (trash(card)) gain(Gold, deck)
			}
		} else {
			null
		}
}

/**
 * Trash a card from your hand. Gain a card costing exactly $1 more than it and one costing exactly
 * $1 less, both onto your deck, one at a time, in the order you choose (so the second is on top).
 * Costs are checked as each is gained. Trashing a $0 card gains only the one costing $1.
 */
object Develop : CardDef("Develop", 3), Action {
	private val more = GainLimit(+1, exact = true)
	private val less = GainLimit(-1, exact = true)

	override suspend fun Play.effect() {
		val trashed = trashFromHand(thenGain = more) ?: return
		// The order is asked only when both can be gained: otherwise it can't matter.
		val bothPossible = canGainFor(trashed, more) && canGainFor(trashed, less)
		val choice = if (bothPossible) choose(Choice.entries) else Choice.MORE_FIRST
		choice.order.forEach { limit ->
			gainCardFor(trashed, limit, deck)
		}
	}

	/** Which card to gain first: each holds its two gains, in the order they happen. */
	enum class Choice(override val label: String, val order: List<GainLimit>) : Labeled {
		MORE_FIRST("The one costing \$1 more first", listOf(more, less)),
		LESS_FIRST("The one costing \$1 less first", listOf(less, more)),
	}
}

/**
 * +2 Cards, then +2 more if you have 5 or fewer cards in hand. When another player plays an
 * Attack, you may play it from your hand first, before the Attack does anything: a Reaction that
 * plays itself, using no Action, discarded in that turn's Clean-up. Several can be played against
 * one Attack, one drawn by another included. It doesn't protect you.
 */
object GuardDog : CardDef("Guard Dog", 3, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		plusCards(2)
		if (hand.size <= 5) plusCards(2)
	}

	/** "You may play this from your hand": so it needs to be still there when it resolves, as Pirate does. */
	override fun PlayerScope.onAttackPlayed(occurrence: Occurrence.AttackPlayed, card: Card): Response? =
		if (occurrence.attack.player != player && card in hand) {
			val inHand = game.track(card)
			Response(card, needs = listOf(inHand)) { playNow(inHand) }
		} else {
			null
		}
}

/** +1 Card, +1 Action, +$1. Discard a card: the bonuses come even with no card left to discard. */
object Oasis : CardDef("Oasis", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
		discardFromHand(1)
	}
}

/**
 * +1 Card, +1 Action. Once this turn, when you discard an Action card from play, you may put it
 * onto your deck instead: this Scheme too. Each play gives one, so Throne Room's two plays may save
 * two. A Duration that stays in play isn't discarded, so it can't be chosen.
 */
object Scheme : CardDef("Scheme", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		thisTurn {
			whenDiscards(player, about = "may put an Action card discarded from play onto the deck, once", condition = {
				action, from -> from == inPlay && action.card.isAction
			}, movesDiscardedCard = true) { action ->
				if (mayPutOnDeck(action)) endThisAbility()
			}
		}
	}
}

/**
 * A Victory card worth 2 VP that you may reveal for a Gold when you discard it, but not in a
 * Clean-up phase. Since only another card can make you discard it, that's on anyone's turn
 * (Militia), and from wherever it's discarded: your hand, your deck (Sea Hag), or cards an Attack
 * revealed (Bandit). Discarded along with other cards, it goes at the same time as them, so a
 * Watchtower discarded with it has left your hand before the Gold comes. Revealing it for any
 * other reason (Bureaucrat) gains nothing, and nor does putting it into your discard pile without
 * discarding it (gaining it there).
 *
 * It's a Reaction, but not one to an Attack or a gain, so [CardDef.types] can't work that out
 * from the interfaces: it's given as an extra type, as for Pirate.
 */
object Tunnel : CardDef("Tunnel", 3, CardType.REACTION), Victory, WhenDiscardThis {
	override val victoryPointValue = 2

	override suspend fun PlayerScope.whenDiscardThis(card: Tracked) {
		reveal(card.card)
		gain(Gold)
	}
}

/**
 * Gain a Silver. Look at your top card: you may discard it, or else it goes back. Draw until you
 * have 5 cards in hand (drawing, not +Cards). Then you may trash a non-Treasure from your hand.
 * One step at a time, so the Silver's when-gain abilities come before the look.
 */
object JackOfAllTrades : CardDef("Jack of All Trades", 4), Action {
	override suspend fun Play.effect() {
		gain(Silver)
		val top = lookAtTopOfDeck()
		if (top != null) {
			if (mayDo(Purpose.DISCARD, top)) discard(top) else putOnDeck(top)
		}
		if (hand.size < 5) draw(5 - hand.size)
		trash(notOfType(CardType.TREASURE), from = hand, optional = true)
	}
}

/**
 * +1 Buy, +$2. When you gain or trash it, +$2: even in Clean-up, and on another player's turn,
 * where it does nothing (your pools are empty then). Gained in your Buy phase, the $ can be spent.
 */
object Nomads : CardDef("Nomads", 4), Action, WhenGainThis, WhenTrashThis {
	// Neither ability moves it, or is a "you may". Kotlin asks for both, though the defaults agree,
	// since each interface declares them separately.
	override val movesThis = false
	override val optional = false

	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) = plusCoins(2)

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) = plusCoins(2)
}

/**
 * You may trash a Treasure from your hand. If you do, choose one: +2 Cards and +1 Action; or +1
 * Buy and +$2. No Treasure trashed, no choice.
 */
object SpiceMerchant : CardDef("Spice Merchant", 4), Action {
	override suspend fun Play.effect() {
		trashFromHand(TreasureCard, optional = true) ?: return
		when (choose(Choice.entries)) {
			Choice.CARDS -> {
				plusCards(2)
				plusActions(1)
			}
			Choice.COINS -> {
				plusBuys(1)
				plusCoins(2)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		CARDS("+2 Cards, +1 Action"),
		COINS("+1 Buy, +\$2"),
	}
}

/**
 * Trash a card from your hand (not optional), then gain a Silver per $1 it costs, as it costs
 * after being trashed (Highway makes it fewer); Potions give none. When you gain a card, on anyone's
 * turn, you may reveal it from your hand to exchange the gained card for a Silver: the card goes
 * back to its pile from wherever it is, and the Silver comes to your discard pile. That isn't
 * gaining the Silver, and the card was still gained. Only while the gained card hasn't moved and
 * belongs to a pile, and there's a Silver left. A Trader gained to your hand can exchange itself.
 */
object Trader : CardDef("Trader", 4, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		val trashed = trashFromHand() ?: return
		repeat(costOf(trashed.def)) { gain(Silver) }
	}

	/** A Reaction from hand, like Watchtower: offered only while it's in the hand and the exchange could happen. */
	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? =
		if (occurrence.gainer == player && card in hand && canExchange(occurrence.gained, Silver)) {
			Response(card, oncePerOccurrence = false) {
				reveal(card)
				exchange(occurrence.gained, Silver)
			}
		} else {
			null
		}
}

/**
 * +1 Card, +1 Action. When you gain, trash or discard it, other than in Clean-up, you may play it,
 * from wherever it went (from the trash too: it was still trashed), on anyone's turn, using no
 * Action. Once something else has moved it, it can't be played: so a Trail that Watchtower
 * trashes as it's gained is played once at most, though both abilities trigger.
 *
 * It's the only card whose gain and trash abilities leave out Clean-up, so rather than the
 * when-this conveniences it answers the three occurrences itself, all the same way.
 */
object Trail : CardDef("Trail", 4, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
	}

	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? =
		mayPlay(card, occurrence.gained, occurrence.gainer)

	override fun PlayerScope.onCardTrashed(occurrence: Occurrence.CardTrashed, card: Card): Response? =
		mayPlay(card, occurrence.trashed, occurrence.trasher)

	override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: Card): Response? =
		mayPlay(card, occurrence.discarded, occurrence.discarder)

	/**
	 * "When you gain, trash or discard this, other than in Clean-up, you may play it": a response
	 * the player may decline, which needs the card where it went, since playing it moves it.
	 */
	private fun PlayerScope.mayPlay(card: Card, moved: Tracked, by: Player): Response? =
		if (moved.card == card && by == player && !isCleanUp) {
			Response(card, needs = listOf(moved)) { playNow(moved) }
		} else {
			null
		}
}

/**
 * Gain two Silvers, or a card costing up to $4. When you discard it other than in Clean-up, you
 * may play it, from where it was discarded to, on anyone's turn, using no Action.
 */
object Weaver : CardDef("Weaver", 4, CardType.REACTION), Action, WhenDiscardThis {
	override val movesThis = true

	override suspend fun Play.effect() {
		when (choose(Choice.entries)) {
			Choice.SILVERS -> repeat(2) { gain(Silver) }
			Choice.CARD -> gainCard(AnyCard costing upTo(4))
		}
	}

	override suspend fun PlayerScope.whenDiscardThis(card: Tracked) {
		playNow(card)
	}

	enum class Choice(override val label: String) : Labeled {
		SILVERS("Gain two Silvers"),
		CARD("Gain a card costing up to \$4"),
	}
}

/**
 * Gain a card costing less than this; each other player discards down to 3. When you gain it, if
 * you have an Action card in play then, it's played: not optional, using no Action, on anyone's
 * turn. "Then" is as the ability resolves, so an Action played by an earlier when-gain ability
 * counts. Once something else has moved it (Watchtower), it can't be played.
 */
object Berserker : CardDef("Berserker", 5, CardType.ATTACK), Action, WhenGainThis {
	override val movesThis = true

	override suspend fun Play.effect() {
		gainCard(AnyCard costing lessThan(Berserker))
		attack { discardDownTo(3) }
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		if (inPlay.any { it.isAction }) playNow(card)
	}
}

/**
 * +1 Card, +1 Action. Look at your top 4 cards: discard any number of them, and put the rest back
 * in any order. They're set aside meanwhile, so a when-discard ability that draws can't draw them.
 */
object Cartographer : CardDef("Cartographer", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val looking = lookAtFromDeck(4)
		discardAll(chooseCards(AnyCard, looking, Purpose.DISCARD))
		putBackInAnyOrder(looking)
	}
}

/**
 * A Treasure-Attack: $2, +1 Buy. This turn, the third time you gain an Action card (counting those
 * gained before it was played), each other player gains a Curse. Only if that third gain comes
 * after it's played: one gained before means no Curses this turn. Played twice (Tiara), two Curses
 * each. Players a Reaction protected when it was played (Moat) get none, since who it affects is
 * settled then, as for Corsair. You resolve it, not the victims: so each victim's Curse comes
 * before any ability of theirs that your gain set off (Monkey can't draw them a Watchtower first).
 */
object Cauldron : CardDef("Cauldron", 5, CardType.ATTACK), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
		attack {
			// Inside the block below, `player` is the Cauldron's player, so the victim gets a name first.
			val victim = player
			attacker.thisTurn {
				whenGains(player, about = "the third Action card gained this turn gives $victim a Curse", condition = { gained ->
					gained.card.isAction && game.currentTurn?.gainedBy(player).orEmpty().count { it.isAction } == 3
				}) {
					scopeOf(victim).gain(Curse)
				}
			}
		}
	}
}

/**
 * +$2. This turn, when you gain a card you bought, gain a cheaper non-Victory card. Its cost is
 * the bought card's when this resolves, so another when-gain ability that changes it first counts.
 * Throne Room makes it two cards per buy. Cards gained before it was played give none.
 */
object Haggler : CardDef("Haggler", 5), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		thisTurn {
			whenGains(player, about = "a card bought gains a cheaper non-Victory card", onlyIfBought = true) { bought ->
				gainCard(notOfType(CardType.VICTORY) costing lessThan(bought.card.def))
			}
		}
	}
}

/** +1 Card, +1 Action. This turn, cards cost $1 less: Throne Room makes it $2. */
object Highway : CardDef("Highway", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		thisTurn { reduceCosts(1) }
	}
}

/**
 * +2 Cards, +2 Actions, then discard 2 cards. When you gain it, reveal any number of Action cards
 * from your discard pile (this Inn too, if it's there) and shuffle them into your deck. The deck
 * is shuffled even with none, and an Inn shuffled in is lost track of (Watchtower can't move it).
 */
object Inn : CardDef("Inn", 5), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(2)
		discardFromHand(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		val actions = chooseCards(ActionCard, discardPile, Purpose.REVEAL)
		reveal(actions)
		shuffleIntoDeck(actions)
	}
}

/** +3 Cards, +1 Buy. Each other player draws a card, then discards down to 3 cards in hand. */
object Margrave : CardDef("Margrave", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		plusBuys(1)
		attack {
			draw(1)
			discardDownTo(3)
		}
	}
}

/**
 * +1 Buy, +$7, then −$1 per card in your hand. The $ taken away comes from all you have this turn,
 * not just from Souk's $7, but never below $0. When you gain it, you may trash up to 2 cards from
 * your hand.
 */
object Souk : CardDef("Souk", 5), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(7)
		minusCoins(hand.size)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		trashFromHand(0, 2)
	}
}

/** You may discard a Treasure, for +3 Cards and +1 Action. */
object Stables : CardDef("Stables", 5), Action {
	override suspend fun Play.effect() {
		if (discard(TreasureCard, from = hand, optional = true) != null) {
			plusCards(3)
			plusActions(1)
		}
	}
}

/**
 * +1 Card, +1 Action. You may discard a card, to gain an Action card costing as much as it or less
 * (a copy of it, if it's an Action). The discard comes first, even if there's nothing to gain.
 */
object Wheelwright : CardDef("Wheelwright", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val sameOrLess = GainLimit(gains = ActionCard)
		val discarded = discard(AnyCard, from = hand, optional = true, thenGain = sameOrLess) ?: return
		gainCardFor(discarded, sameOrLess)
	}
}

/**
 * +4 Cards. Discard 2 cards, revealing them: if both are Action cards, each other player gains a
 * Curse. Whether they are is seen as they're revealed, before they're discarded, so a discarded
 * card that leaves the discard pile (Trail, later) still counts. With fewer than 2 to discard,
 * there's no "both".
 */
object WitchsHut : CardDef("Witch's Hut", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(4)
		val chosen = chooseCards(AnyCard, hand, Purpose.DISCARD, min = 2, max = 2)
		reveal(chosen)
		val bothActions = chosen.size == 2 && chosen.all { it.isAction }
		discardAll(chosen)
		if (bothActions) attack { gain(Curse) }
	}
}

/**
 * +1 Card, +2 Actions. When you gain it, gain a cheaper card. That isn't optional, and it happens
 * even if Watchtower trashed the Border Village first (it was gained all the same); with a
 * Watchtower in hand the player picks which resolves first.
 */
object BorderVillage : CardDef("Border Village", 6), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		gainCard(AnyCard costing lessThan(BorderVillage))
	}
}

/**
 * 2 VP. When you gain it, trash a card from your hand and gain a card costing exactly $2 more than
 * it, other than a Farmland. Not optional: with a card in hand, one is trashed.
 */
object Farmland : CardDef("Farmland", 6), Victory, WhenGainThis {
	override val victoryPointValue = 2

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		val upgrade = GainLimit(+2, exact = true, gains = AnyCard except Farmland)
		val trashed = trashFromHand(thenGain = upgrade) ?: return
		gainCardFor(trashed, upgrade)
	}
}

val HINTERLANDS: List<CardDef> = listOf(
	Crossroads, FoolsGold, Develop, GuardDog, Oasis, Scheme, Tunnel, JackOfAllTrades, Nomads,
	SpiceMerchant, Trader, Trail, Weaver, Berserker, Cartographer, Cauldron, Haggler, Highway, Inn, Margrave, Souk, Stables,
	Wheelwright, WitchsHut, BorderVillage, Farmland,
)

// ---- 1st edition only ----

/** $3. When you gain it, gain two Coppers. */
object Cache : CardDef("Cache", 5), Treasure, WhenGainThis {
	override val coinValue = 3

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		gain(Copper)
		gain(Copper)
	}
}

/**
 * +$2. Each player, you first, looks at the top card of their deck and may discard it: each for
 * themselves, and it isn't an Attack. In games using it, whenever someone gains a Duchy, they may
 * gain a Duchess, on anyone's turn.
 */
object Duchess : CardDef("Duchess", 2), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		for (each in listOf(this) + others) {
			val top = each.lookAtTopOfDeck() ?: continue
			if (each.mayDo(Purpose.DISCARD, top)) each.discard(top) else each.putOnDeck(top)
		}
	}

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = "when you gain a Duchy, you may gain a Duchess") {
			whenGains(player, about = "may gain a Duchess with each Duchy", condition = { it.card.def == Duchy }) {
				gainCard(named(Duchess), optional = true)
			}
		},
	)
}

/**
 * +5 Cards, then discard 3. When you gain it, each other player gains a Silver, starting with the
 * current player (Embassy erratum): on another player's turn, that's them, not your left.
 */
object Embassy : CardDef("Embassy", 5), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(5)
		discardFromHand(3)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		for (other in othersFromCurrentPlayer) other.gain(Silver)
	}
}

/**
 * $1, and you may gain a Copper to your hand, to play this turn. When you gain it, each other
 * player gains a Curse, starting with the current player, as for Embassy. Gaining it isn't
 * playing an Attack, so Moat can't be revealed.
 */
object IllGottenGains : CardDef("Ill-Gotten Gains", 5), Treasure, WhenGainThis {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		gainCard(named(Copper), dest = hand, optional = true)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		for (other in othersFromCurrentPlayer) other.gain(Curse)
	}
}

/**
 * +$3, and put a card from your hand onto your deck. When you gain it, put every Treasure you
 * have in play onto your deck, in the order you choose: their $ stays spent.
 */
object Mandarin : CardDef("Mandarin", 5), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCoins(3)
		putOnDeckFromHand()
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		putOnDeckInOrder(inPlay.filter { it.isTreasure })
	}
}

/**
 * +$1. Each other player reveals their top 2 cards, trashes a Silver or Gold among them that you
 * choose, discards the rest, and gains a Copper if neither was a Treasure; then you gain the
 * trashed cards that are still in the trash. When you buy it, the same attack happens, before
 * you gain it. Buying isn't playing an Attack, so Moat can't be revealed then, but Lighthouse
 * still protects: it's an Attack's effect either way.
 */
object NobleBrigand : CardDef("Noble Brigand", 4, CardType.ATTACK), Action, Trigger {
	override suspend fun Play.effect() {
		plusCoins(1)
		val trashed = mutableListOf<Card>()
		attack { robbedBy(attacker)?.let { trashed += it } }
		gainTrashed(trashed)
	}

	override fun PlayerScope.onCardBought(occurrence: Occurrence.CardBought, card: Card): Response? =
		if (occurrence.bought == card && occurrence.buyer == player) {
			Response(card, mandatory = true) {
				val victims = others.filterNot { game.isProtectedFromAttacks(it.player) }
				gainTrashed(victims.mapNotNull { it.robbedBy(this) })
			}
		} else {
			null
		}

	/** The attack on this player, [robber] choosing: returns the card trashed, if one was. */
	private suspend fun PlayerScope.robbedBy(robber: PlayerScope): Card? {
		val revealed = revealFromDeck(2)
		val anyTreasure = revealed.any { it.isTreasure }
		val target = robber.chooseCard(
			"Trash one of $player's revealed Silvers and Golds",
			revealed, Purpose.TRASH_FOR_OPPONENT, optional = false,
		) { it.def == Silver || it.def == Gold }
		val trashed = target?.takeIf { trash(it) }
		discardAll(revealed.toList())
		if (!anyTreasure) gain(Copper)
		return trashed
	}

	/** Gains the [trashed] cards still in the trash: a when-trash ability may have moved one. */
	private suspend fun PlayerScope.gainTrashed(trashed: List<Card>) {
		for (card in trashed) if (game.zoneOf(card) === game.trash) gain(card)
	}
}

/** +1 Buy, +$2. It's gained onto your deck instead of your discard pile; a gain to your hand still goes there. */
object NomadCamp : CardDef("Nomad Camp", 4), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(2)
	}

	override fun gainedInsteadOfDiscardPile(gainer: Player): Destination = gainer.deck
}

/**
 * Each player, you first, reveals their top 2 cards, and you choose whether they're discarded or
 * put back, both together; put back, their owner chooses the order. Then +2 Cards, so you draw
 * what you put back. Only the others are attacked: Moat protects them.
 */
object Oracle : CardDef("Oracle", 3, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		discardOrPutBack(this)
		attack { discardOrPutBack(attacker) }
		plusCards(2)
	}

	private suspend fun PlayerScope.discardOrPutBack(chooser: PlayerScope) {
		val revealed = revealFromDeck(2).toList()
		if (revealed.isEmpty()) return
		val whose = if (chooser.player == player) "your" else "$player's"
		when (chooser.choose(Choice.entries, "Discard $whose revealed cards, or put them back?", subject = revealed.first())) {
			Choice.DISCARD -> discardAll(revealed)
			Choice.PUT_BACK -> putOnDeckInOrder(revealed)
		}
	}

	enum class Choice(override val label: String) : Labeled {
		DISCARD("Discard them"),
		PUT_BACK("Put them back"),
	}
}

/** 1 VP for every 4 Victory cards you have, counting the Silk Roads themselves (rounded down). */
object SilkRoad : CardDef("Silk Road", 4), Victory {
	override fun ScoringScope.victoryPoints(card: Card) = cards.count { it.isVictory } / 4
}

val HINTERLANDS_FIRST_EDITION: List<CardDef> =
	listOf(Cache, Duchess, Embassy, IllGottenGains, Mandarin, NobleBrigand, NomadCamp, Oracle, SilkRoad)
