package dominion.cards

import dominion.game.Action
import dominion.game.AnyCard
import dominion.game.Card
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.CardType
import dominion.game.Extension
import dominion.game.FaceDownMat
import dominion.game.GameEvent
import dominion.game.GameRule
import dominion.game.Labeled
import dominion.game.Occurrence
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerId
import dominion.game.PlayerMat
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.Trigger
import dominion.game.Victory
import dominion.game.attack
import dominion.game.named
import dominion.game.upTo

// Seaside (2nd edition, 2022): the Duration set. A Duration's abilities for later are set up with
// atStartOfNextTurn, takeExtraTurn, untilNextTurn { } or whileRemains { }; the engine keeps the
// card in play until they've happened or ended.
//
//
// Then the eight cards the 2nd edition removed, in their last printed versions.

object Astrolabe : KingdomCard("Astrolabe", 3, CardType.DURATION), Treasure {
	override val coinValue = 1

	/**
	 * A Treasure that's also a Duration, doing the same thing now and next turn. Both halves
	 * produce its coin value, so a change to what Astrolabe makes would apply to whichever half
	 * happens while that change lasts.
	 */
	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
		atStartOfNextTurn {
			produceCoins()
			plusBuys(1)
		}
	}
}

/**
 * Gains a card costing up to $4 straight to a face-up set-aside area, and puts it into your hand
 * at the start of your next turn. While it's set aside, each other player it affects gains a
 * Curse whenever they gain a copy of it on their own turn (not on yours, nor a third player's).
 * Unlike other until-next-turn abilities, it lasts until the card goes to your hand, which may be
 * after other start-of-turn abilities. Two Blockades on the same card mean two Curses. If the
 * gained card is moved (Watchtower), both abilities stop and Blockade is discarded this turn.
 */
object Blockade : KingdomCard("Blockade", 4, CardType.ATTACK, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		val gained = gainCardCostingUpTo(4, dest = newFaceUpZone("set aside with Blockade")) ?: return
		atStartOfNextTurn { putIntoHand(gained) }.alsoRequire(gained)
		attack {
			val victim = player
			attacker.whileRemains(gained) {
				val copy = gained.card.def
				whenGains(
					victim, about = "$victim gains a Curse on gaining a $copy on their own turn",
					condition = { it.card.def == copy && game.isTurnOf(victim) }, doneBy = victim,
				) { gain(Curse) }
			}
		}
	}
}

object Bazaar : KingdomCard("Bazaar", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		plusCoins(1)
	}
}

/**
 * The simplest Duration: a cantrip now and +1 Card at the start of the next turn. It stays in
 * play until then (and a Throne Room that played it stays too).
 */
object Caravan : KingdomCard("Caravan", 4, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		atStartOfNextTurn { plusCards(1) }
	}
}

/**
 * +$2 now and +1 Card next turn; until then, each other player it affects trashes the first
 * Silver or Gold they play in each turn, after it has made its $. "First" counts plays from
 * before Corsair: a player who already played a Silver this turn loses nothing more this turn.
 * Two Corsairs still take only that one card: the second has lost track of it. Moat and
 * Lighthouse protect for the whole time, since who's affected is settled when it's played.
 */
object Corsair : KingdomCard("Corsair", 5, CardType.ATTACK, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		atStartOfNextTurn { plusCards(1) }
		attack {
			// Corsair's own play sets the ability up. Inside its block, `player` would be Corsair's
			// player, so the victim gets a name first.
			val victim = player
			attacker.untilNextTurn {
				afterPlays(
					victim, about = "$victim trashes the first Silver or Gold they play in a turn",
					condition = { isFirstSilverOrGoldThisTurn() }
				) {
					trashSelf()
				}
			}
		}
	}

	private val silverAndGold = setOf(Silver, Gold)

	/** Counting only the victim's own plays this turn, whoever's turn it is. */
	private fun Play.isFirstSilverOrGoldThisTurn() =
		card.def in silverAndGold && playedThisTurn.count { it.def in silverAndGold } == 1
}

/** Each other player discards a Copper. There's nothing to choose between Coppers, so nobody is asked. */
object Cutpurse : KingdomCard("Cutpurse", 4, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		attack {
			val copper = hand.find(Copper)
			if (copper != null) discard(copper) else revealHand()
		}
	}
}

object FishingVillage : KingdomCard("Fishing Village", 3, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		plusCoins(1)
		atStartOfNextTurn {
			plusActions(1)
			plusCoins(1)
		}
	}
}

/**
 * A Duration that sets a card aside face down and puts it into your hand next turn. With nothing
 * to set aside it sets nothing up, so it's discarded this turn. If its ability is stopped (Band of
 * Misfits playing Throne Room on Haven), the card stays set aside for the rest of the game, and
 * still counts as yours.
 */
object Haven : KingdomCard("Haven", 2, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val card = chooseCard(AnyCard, hand, Purpose.SET_ASIDE, optional = false)
			?: return
		val setAside = setAsideFaceDown(card, "set aside with Haven")
		atStartOfNextTurn { putIntoHand(setAside) }
	}
}

/**
 * Puts itself and a card from your hand on your Island mat (public) for the rest of the game,
 * where both still count as yours: Island's 2 VP, and a Victory card's too. Played without
 * entering play (Band of Misfits), or a second time by Throne Room, it can't move itself but
 * still takes a card from your hand.
 */
object Island : KingdomCard("Island", 4), Action, Victory {
	override val victoryPointValue = 2

	/**
	 * A player's Island mat, made the first time they play an Island. The cards on it are still
	 * theirs, found and scored wherever the mat is kept (`Game.cardsOf`).
	 */
	class Mat(owner: PlayerId) : Extension {
		val cards = PlayerMat("Island mat", owner)
	}

	override suspend fun Play.effect() {
		// A lambda rather than `::Mat`, since the mat needs to know whose it is.
		val mat = player.extensions.getOrPut { Mat(player.id) }.cards
		moveSelf(mat)
		val card = chooseCard(AnyCard, hand, Purpose.REMOVE_FROM_DECK, optional = false, verb = "Put", suffix = "on your Island mat")
			?: return
		game.move(card, mat)
	}
}

/**
 * +$1 now and next turn, and until then other players' Attacks don't affect you, on anyone's
 * turn. The protection ends as your next turn starts, so it doesn't cover that turn. If Lighthouse
 * leaves play, it lasts only until the end of the current turn (2025 rule).
 */
object Lighthouse : KingdomCard("Lighthouse", 2, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		plusCoins(1)
		atStartOfNextTurn { plusCoins(1) }
		untilNextTurn { protectFromAttacks() }
	}
}

/**
 * Look at the top 3 cards: trash one, discard one, put the other back, in that order. With fewer
 * than 3 to look at, do as much as you can: with 1, trash it.
 */
object Lookout : KingdomCard("Lookout", 3), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val looking = lookAtFromDeck(3)
		trash(AnyCard, from = looking)
		discard(AnyCard, from = looking)
		looking.top?.let { putOnDeck(it) }
	}
}

/**
 * +1 Card next turn, and until then +1 Card each time the player to your right gains a card, on
 * anyone's turn (your own Witch giving them a Curse counts). Throne Room + Monkey draws 2 each
 * time. With two players, the player to your right is your opponent.
 */
object Monkey : KingdomCard("Monkey", 3, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		untilNextTurn {
			val right = game.playerToTheRightOf(player)
			whenGains(right, about = "+1 Card each time $right gains a card") { draw(1) }
		}
		atStartOfNextTurn { plusCards(1) }
	}
}

object MerchantShip : KingdomCard("Merchant Ship", 5, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		atStartOfNextTurn { plusCoins(2) }
	}
}

/**
 * Either put the top card of your deck face down on your Native Village mat, or put every card
 * from the mat into your hand. Only you may look at the mat. You choose before seeing the card.
 */
object NativeVillage : KingdomCard("Native Village", 2), Action {
	/** A player's Native Village mat, made the first time they play a Native Village. Face down: only they see its cards. */
	class Mat(owner: PlayerId) : Extension {
		val cards = FaceDownMat("Native Village mat", owner)
	}

	override suspend fun Play.effect() {
		plusActions(2)
		val mat = player.extensions.getOrPut { Mat(player.id) }.cards
		// The words depend on the mat, so they're given here rather than in the enum.
		val choice = choose(Choice.entries) {
			when (it) {
				Choice.STASH -> "Put your top card face down on your Native Village mat"
				Choice.TAKE -> "Put the ${mat.size} card(s) on your Native Village mat into your hand"
			}
		}
		when (choice) {
			Choice.STASH -> setAsideFromDeck(mat)
			Choice.TAKE -> putAllIntoHand(mat)
		}
	}

	enum class Choice { STASH, TAKE }
}

/**
 * Seaside's extra turn. It sets up two abilities. Clean-up this turn draws 3 cards instead of 5,
 * which always happens. Then an extra turn after this one, which doesn't happen if it would be a
 * third turn in a row (two Outposts, or one played on an extra turn; that limit is the card's
 * own, not a game rule), if the game has ended, or if Outpost has left play (2025 rule).
 * Outpost stays in play until the extra turn's Clean-up; one that gave no extra turn stays until
 * the next Clean-up, usually the next player's.
 */
object Outpost : KingdomCard("Outpost", 5, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		thisTurn { drawInCleanUp(3) }
		takeExtraTurn(player) { taker -> turnsInARow(taker) < 2 } // but not a third turn in a row
	}
}

/**
 * A Duration and a Reaction. Played, it gains you a Treasure costing up to $6 to your hand at the
 * start of your next turn. And whenever anyone gains a Treasure, on anyone's turn, you may play
 * it from your hand: it uses no Action, and played on another player's turn it waits in your play
 * area until your turn. Several Pirates can react to one gain.
 */
object Pirate : KingdomCard("Pirate", 5, CardType.DURATION, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		atStartOfNextTurn {
			gainCard(TreasureCard costing upTo(6), dest = hand)
		}
	}

	/** "You may play this from your hand": so it needs to be still there when it resolves. */
	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? =
		if (card in hand && occurrence.gained.card.isTreasure) {
			val inHand = game.track(card)
			Response(card, needs = listOf(inHand)) { playNow(inHand) }
		} else {
			null
		}
}

/**
 * +1 Action now; +$2 next turn, and you may trash a card from your hand then. Meanwhile, once
 * this turn, when you gain a Duration you may play it, wherever it was gained to and in whatever
 * phase (bought in your Buy phase, it's played then). Declining keeps the offer for the next
 * Duration. Throne Room + Sailor can play two gained Durations, but not one twice.
 */
object Sailor : KingdomCard("Sailor", 4, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		thisTurn {
			// Playing it moves it, so once something else has moved it, Sailor isn't asked.
			whenGains(
				player, about = "may play a gained Duration card, once",
				condition = { it.card.isDuration }, movesGainedCard = true
			) { gained ->
				if (mayDo(Purpose.PLAY, gained.card)) {
					endThisAbility() // first, so whatever the Duration does can't trigger it again
					playNow(gained)
				}
			}
		}
		atStartOfNextTurn {
			plusCoins(2)
			trashFromHand(0, 1)
		}
	}
}

/** +$ equal to the trashed card's cost, as it is when trashed. */
object Salvager : KingdomCard("Salvager", 4), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		val trashed = trashFromHand(AnyCard) ?: return
		plusCoins(costOf(trashed.def))
	}
}

/**
 * Reveal the top card; if you have a copy of it in play, it goes into your hand, otherwise it
 * stays on your deck. The Sea Chart itself counts: revealing another Sea Chart takes it.
 */
object SeaChart : KingdomCard("Sea Chart", 3), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val card = revealFromDeck(1).top ?: return
		if (card.def in inPlay) putIntoHand(card) else putOnDeck(card)
	}
}

object SeaWitch : KingdomCard("Sea Witch", 5, CardType.ATTACK, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		attack { gain(Curse) }
		atStartOfNextTurn {
			plusCards(2)
			discardFromHand(2)
		}
	}
}

/**
 * Discards your hand for a big next turn. It must discard at least one card to set that up, so
 * with an empty hand it does nothing and is discarded this turn, and Throne Room + Tactician
 * gives the bonus only once.
 */
object Tactician : KingdomCard("Tactician", 5, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		if (!hand.isEmpty()) {
			discardAll(hand)
			atStartOfNextTurn {
				plusCards(5)
				plusActions(1)
				plusBuys(1)
			}
		}
	}
}

object TidePools : KingdomCard("Tide Pools", 4, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		plusActions(1)
		atStartOfNextTurn { discardFromHand(2) }
	}
}

/**
 * Trash this and a Treasure Map from your hand; the 4 Golds come only if both of *those* were
 * trashed. So a Treasure Map played a second time by Throne Room, or without entering play (Band
 * of Misfits), can't trash itself and gains nothing, even if it trashes another from your hand.
 */
object TreasureMap : KingdomCard("Treasure Map", 4), Action {
	override suspend fun Play.effect() {
		val trashedSelf = trashSelf()
		val other = hand.find(TreasureMap) // all alike: nothing to choose
		val trashedOther = other != null && trash(other)
		if (trashedSelf && trashedOther) repeat(4) { gain(Gold, dest = deck) }
	}
}

object Warehouse : KingdomCard("Warehouse", 3), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		plusActions(1)
		discardFromHand(3)
	}
}

object Wharf : KingdomCard("Wharf", 5, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		plusBuys(1)
		atStartOfNextTurn {
			plusCards(2)
			plusBuys(1)
		}
	}
}

/**
 * Gains a copy of a card costing up to $6 that the player to your right gained on their last
 * turn, however they gained it. What it costs is asked now, not when they gained it. Their
 * gains this turn (Pirate's, Blockade's Curses) don't count: those are on your turn.
 */
object Smugglers : KingdomCard("Smugglers", 3), Action {
	override suspend fun Play.effect() {
		val right = game.playerToTheRightOf(player)
		val theyGained = game.lastTurnOf(right)?.gainedBy(right).orEmpty().map { it.def }.toSet()
		gainCard((AnyCard costing upTo(6)).where("that $right gained on their last turn") { it in theyGained })
	}
}

/**
 * At the end of your Buy phase, if you didn't gain a Victory card *in that phase*, you may put
 * this onto your deck (2022 wording; Victory cards gained in your Action phase don't stop it). Not
 * if it has left play since, or was played without entering it (Band of Misfits). Throne Room
 * gives two chances, and the second finds it already gone.
 */
object Treasury : KingdomCard("Treasury", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		plusCoins(1)
		atEndOfBuyPhase {
			if (gainedThisTurn(Phase.BUY).none { it.isVictory }) mayPutOnDeck(thisCard)
		}
	}
}

/** The Seaside cards we have so far. */
val SEASIDE: List<KingdomPile> = listOf(
	Haven, Lighthouse, NativeVillage,
	Astrolabe, FishingVillage, Lookout, Monkey, SeaChart, Smugglers, Warehouse,
	Blockade, Caravan, Cutpurse, Island, Sailor, Salvager, TidePools, TreasureMap,
	Bazaar, Corsair, MerchantShip, Outpost, Pirate, SeaWitch, Tactician, Treasury, Wharf,
)

// ---- 1st edition only ----

/**
 * Reveals a card from your hand and returns up to 2 copies of it from your hand to its Supply
 * pile (the revealed one can be one of them), then each other player gains a copy from that
 * pile, in turn order, even if you returned none. Reactions (Moat) come before the reveal. A card
 * with no Supply pile can be revealed, but nothing goes back and nobody gains.
 */
object Ambassador : KingdomCard("Ambassador", 3, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		val revealed = chooseCard(
			"Reveal a card from your hand", 
			hand, Purpose.RETURN_TO_SUPPLY, optional = false
		)?: return
		reveal(revealed)
		val returning = chooseCards(
			"Return up to 2 copies of ${revealed.def} from your hand to the Supply", 
			hand, Purpose.RETURN_TO_SUPPLY, max = 2
		) {
			it.def == revealed.def && canReturnToSupply(it.def)
		}
		returning.forEach { returnToSupply(it) }
		attack { gain(revealed.def) }
	}
}

/**
 * +$2, and if it trashed itself, an Embargo token on any Supply pile, even an empty one (2019
 * version). So played without entering play (Band of Misfits), or a second time by Throne Room,
 * it gives +$2 and no token. The tokens stay all game, and each is its own when-buy ability:
 * whoever buys a card from the pile gains a Curse per token, before gaining the card. So buying
 * the last Curse from an Embargoed Curse pile gains it from the token, and the buy gains nothing.
 */
object Embargo : KingdomCard("Embargo", 2), Action {
	/** The Embargo tokens on a Supply pile. */
	class Tokens : Extension {
		var count = 0
		override fun shown() = if (count > 0) "$count Embargo token${if (count > 1) "s" else ""}" else null
	}

	override suspend fun Play.effect() {
		plusCoins(2)
		if (trashSelf()) {
			val pile = choose(game.supply.piles, "Add an Embargo token to a Supply pile") { it.name }
			val tokens = pile.extensions.getOrPut(::Tokens)
			tokens.count += 1
			game.record(GameEvent.EmbargoTokenAdded(player.id, pile.name, tokens.count))
		}
	}

	override val inGamesUsingThis = listOf(
		// Each token is its own when-buy ability, for whoever buys from its pile.
		GameRule.GlobalAbilities(about = "buying a card gains a Curse per Embargo token on its pile", name = "Embargo token") {
			for (pile in game.supply.piles) {
				concerning(pile) {
					repeat(pile.extensions.get<Tokens>()?.count ?: 0) {
						whenBuys(player, about = "gains a Curse", condition = { purchase -> purchase.pile == pile }) { gain(Curse) }
					}
				}
			}
		},
	)
}

/** Revealing a Province from your hand gains a Gold to your hand; otherwise a Silver to your hand. */
object Explorer : KingdomCard("Explorer", 5), Action {
	override suspend fun Play.effect() {
		val province = reveal(named(Province), from = hand, optional = true)
		if (province != null) gain(Gold, dest = hand) else gain(Silver, dest = hand)
	}
}

/**
 * +2 Cards. Each other player with 4 or more cards in hand puts cards from it onto their deck
 * until they have 3. They choose which, and the order.
 */
object GhostShip : KingdomCard("Ghost Ship", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		attack {
			if (hand.size > 3) putOnDeckFromHand(hand.size - 3)
		}
	}
}

/**
 * +$2. Looks at the top 5 cards of your deck (shuffling if needed, as for drawing), then either
 * discards all of them or puts them back in any order. Fewer than 5 if that's all there is.
 */
object Navigator : KingdomCard("Navigator", 4), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		val looking = lookAtFromDeck(5)
		if (!looking.isEmpty()) {
			val cards = looking.joinToString { it.def.name }
			when (choose(Choice.entries, "You look at $cards")) {
				Choice.PUT_BACK -> putBackInAnyOrder(looking)
				Choice.DISCARD -> discardAll(looking)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		PUT_BACK("Put them back in any order"),
		DISCARD("Discard them all"),
	}
}

/**
 * +1 Card, +1 Action. Looks at the bottom card of your deck and may put it on top; otherwise it
 * goes back on the bottom. It's set aside while you look. With an empty deck, the discard pile is
 * shuffled first; if it was the only card, top and bottom are the same place, so nothing is asked.
 */
object PearlDiver : KingdomCard("Pearl Diver", 2), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val bottom = lookAtBottomOfDeck() ?: return
		if (deck.isEmpty()) {
			putOnDeck(bottom)
		} else {
			when (choose(Choice.entries, "You look at the bottom card of your deck, ${bottom.def}", subject = bottom)) {
				Choice.TOP -> putOnDeck(bottom)
				Choice.BOTTOM -> putOnBottomOfDeck(bottom)
			}
		}
	}

	enum class Choice(override val label: String) : Labeled {
		TOP("Put it on top"),
		BOTTOM("Put it back on the bottom"),
	}
}

/**
 * Choose one: +$1 per Coin token on your Pirate Ship mat; or each other player reveals their top
 * 2 cards, trashes one of those Treasures that *you* choose, and discards the rest, and then if
 * anyone trashed one you add one token (just one, however many did). Reactions come before the
 * choice. The +$ is counted when chosen, so Throne Room's second play sees a token the first added.
 */
object PirateShip : KingdomCard("Pirate Ship", 4, CardType.ATTACK), Action {
	/** The Coin tokens on a player's Pirate Ship mat. They're never spent. */
	class Mat : Extension {
		var tokens = 0
		override fun shown() = if (tokens > 0) "Pirate Ship mat: $tokens Coin token(s)" else null
	}

	override suspend fun Play.effect() {
		val mat = player.extensions.getOrPut(::Mat)
		val tokens = mat.tokens
		val choice = choose(Choice.entries) {
			when (it) {
				Choice.COINS -> "+\$$tokens"
				Choice.RAID -> "Raid: each other player reveals their top 2 cards and trashes a Treasure you choose"
			}
		}
		when (choice) {
			Choice.COINS -> plusCoins(tokens)
			Choice.RAID -> {
				var anyTrashed = false
				attack {
					val revealed = revealFromDeck(2)
					val target = attacker.chooseCard("Trash one of $player's revealed Treasures", revealed, Purpose.TRASH_FOR_OPPONENT, optional = false) {
						it.isTreasure
					}
					if (target != null && trash(target)) anyTrashed = true
					discardAll(revealed)
				}
				if (anyTrashed) {
					mat.tokens += 1
					game.record(GameEvent.PirateShipTokenAdded(player.id, mat.tokens))
				}
			}
		}
	}

	enum class Choice { COINS, RAID }
}

/**
 * Each other player discards their top card, then gains a Curse onto their deck. They discard
 * even when the Curses have run out.
 */
object SeaHag : KingdomCard("Sea Hag", 4, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		attack {
			discardFromDeck()
			gain(Curse, dest = deck)
		}
	}
}

/** The Seaside cards the 2nd edition (2022) removed. */
val SEASIDE_FIRST_EDITION: List<KingdomPile> = listOf(Ambassador, Embargo, Explorer, GhostShip, Navigator, PearlDiver, PirateShip, SeaHag)
