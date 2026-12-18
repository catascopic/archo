package dominion.cards

import dominion.game.Action
import dominion.game.between
import dominion.game.Phase
import dominion.game.OngoingScope
import dominion.game.State
import dominion.game.HexScope
import dominion.game.Hex
import dominion.game.Boon
import dominion.game.BoonScope
import dominion.game.WordedChoice
import dominion.game.CardPhrase
import dominion.game.about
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
import dominion.game.ScoringScope
import dominion.game.Treasure
import dominion.game.Victory
import dominion.game.VictoryCard
import dominion.game.WhenGainThis
import dominion.game.WhenTrashThis
import dominion.game.Zone
import dominion.game.attack
import dominion.game.inWords
import dominion.game.ofType
import dominion.game.upTo
import dominion.game.discardTopBoon
import dominion.game.finishWith
import dominion.game.flipState
import dominion.game.has
import dominion.game.othersReceiveNextHex
import dominion.game.receive
import dominion.game.receiveBoon
import dominion.game.receiveHex
import dominion.game.returnState
import dominion.game.setAsideBoons
import dominion.game.takeBoon
import dominion.game.takeState

// Nocturne (2017, with the errata since), added in rounds: see IDEAS.md, "Nocturne". Round 1 is
// the Night phase and the Night cards that need nothing more, with the three Spirits two of them
// gain; round 2 the Actions that need little, Changeling, and Necromancer with its Zombies; round 3
// the Kingdom cards with Heirlooms that need no Boons or Hexes; round 4 the Boons, and the Fate
// cards that need nothing more; round 5 the Hexes and States, the Doom cards, and Fool.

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
			trash(AnyCard, from = hand + inPlay.filter { it.def == Copper }, optional = true)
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
		val treasures = chooseCards(TreasureCard except CardType.DURATION, inPlay, Purpose.SET_ASIDE)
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
	enum class Phrases : CardPhrase { COPY }

	override suspend fun Play.effect() {
		attack {
			if (hand.size >= 5) {
				val attackersPlay = attacker.inPlay
				val copy = AnyCard.where(Phrases.COPY.about(player = attacker.player)) { it in attackersPlay }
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
		val spirit = chooseCard(SpiritCard costing lessThan(trashed.def), spirits, Purpose.GAIN, optional = false)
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
	enum class Phrases : CardPhrase { INTO_HAND }

	override val movesThis: Boolean get() = true

	override suspend fun Play.effect() {
		plusCards(2)
	}

	override suspend fun PlayerScope.whenDiscardThis(card: Tracked) {
		val hound = setAsideFaceUp(card.card, "set aside with Faithful Hound")
		atEndOfThisTurn(hound.card, about = Phrases.INTO_HAND) { putIntoHand(hound) }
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
	enum class Phrases : CardPhrase { RULE }

	override val inGamesUsingThis = listOf(
		GameRule.GlobalAbilities(about = Phrases.RULE) {
			whenGains(
				player, movesGainedCard = true,
				condition = { gained -> gained.card.def != Changeling && costOf(gained.card.def).coins >= 3 && game.canExchange(gained, Changeling) },
			) { gained ->
				if (mayDo(Purpose.EXCHANGE, gained.card)) exchange(gained, Changeling)
			}
		},
	)

	override suspend fun Play.effect() {
		trashSelf()
		val chosen = chooseCard(AnyCard, inPlay, Purpose.GAIN_COPY, optional = false) ?: return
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
	enum class Phrases : CardPhrase { FACE_DOWN }

	/**
	 * The cards in the trash turned face down this turn. A turn's extension ends with the turn,
	 * which turns them face up again.
	 */
	class FaceDown : Extension {
		val cards = mutableSetOf<Card>()

		override fun shown() = cards.map { Phrases.FACE_DOWN.about(card = it).inWords() }
	}

	override val inGamesUsingThis = listOf(GameRule.Setup { for (zombie in ZOMBIES) createCard(zombie, trash) })

	override suspend fun Play.effect() {
		val faceDown = turn.extensions.getOrPut(::FaceDown)
		val faceUp = game.trash.filter { it !in faceDown.cards }
		// Only the cards face up are offered, which says enough.
		val chosen = chooseCard(ActionCard except CardType.DURATION, faceUp, Purpose.PLAY, optional = false)
			?: return
		faceDown.cards += chosen
		playLeavingIt(chosen)
	}
}

// ---- Kingdom cards with Heirlooms (round 3) ----
// Each brings its Heirloom into every starting deck, instead of a Copper (`GameRule.Heirloom`), and
// with it any pile the Heirloom gains from: Magic Lamp's Wishes, Haunted Mirror's Ghosts.

/** +1 Action. Discard any number of Victory cards, revealing them, for +2 Cards each. Heirloom: Pasture. */
object Shepherd : KingdomCard("Shepherd", 4), Action {
	override val inGamesUsingThis = listOf(GameRule.Heirloom(Pasture))

	override suspend fun Play.effect() {
		plusActions(1)
		val victoryCards = chooseCards(VictoryCard, hand, Purpose.DISCARD)
		reveal(victoryCards)
		plusCards(2 * discardAll(victoryCards).size)
	}
}

/**
 * +1 Card, +1 Action. You may discard 3 cards; only if you discarded 3 (not all of a smaller hand),
 * +$3 at the start of your next turn. Setting up nothing, it leaves play this turn (*Secret Cave*).
 * Heirloom: Magic Lamp.
 */
object SecretCave : KingdomCard("Secret Cave", 3, CardType.DURATION), Action {
	override val inGamesUsingThis = listOf(GameRule.Heirloom(MagicLamp), Wish.Pile)

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		if (discardFromHand(3, optional = true).size == 3) atStartOfNextTurn { plusCoins(3) }
	}
}

/**
 * You may trash a Treasure from your hand, other than Cursed Gold, for +4 Cards. Heirloom: Cursed
 * Gold.
 */
object Pooka : KingdomCard("Pooka", 5), Action {
	override val inGamesUsingThis = listOf(GameRule.Heirloom(CursedGold))

	override suspend fun Play.effect() {
		trashFromHand(TreasureCard except CursedGold, optional = true) ?: return
		plusCards(4)
	}
}

/**
 * 2 VP. When you gain it, trash up to 4 cards from your hand, all at once (*Cemetery*). Heirloom:
 * Haunted Mirror.
 */
object Cemetery : KingdomCard("Cemetery", 4), Victory, WhenGainThis {
	override val inGamesUsingThis = listOf(GameRule.Heirloom(HauntedMirror), Ghost.Pile)

	override val victoryPoints = 2

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		trashFromHand(0, 4)
	}
}

// ---- Fate cards (round 4) ----
// The Fate type brings the Boon deck into the game, and with it the Will-o'-Wisps for The Swamp's
// Gift: see `RULES_BY_TYPE`.

/** +$2. Receive a Boon. */
object Bard : KingdomCard("Bard", 4, CardType.FATE), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		receiveBoon()
	}
}

/**
 * +1 Card, +2 Actions. When you gain it, take a Boon, and receive it now or at the start of your
 * next turn; till then it stays in front of you (*Blessed Village*). Received then, a Boon kept
 * until Clean-up stays till that turn's.
 */
object BlessedVillage : KingdomCard("Blessed Village", 4, CardType.FATE), Action, WhenGainThis {
	enum class Phrases : CardPhrase { TOOK, RECEIVES }

	enum class Choice : WordedChoice {
		NOW,
		NEXT_TURN,
	}

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		val boon = takeBoon() ?: return
		when (choose(Choice.entries, Phrases.TOOK.about(card = boon))) {
			Choice.NOW -> {
				receive(boon)
				finishWith(boon)
			}
			Choice.NEXT_TURN -> atStartOfNextTurn(card.card, about = Phrases.RECEIVES.about(card = boon)) {
				receive(boon)
				finishWith(boon)
			}
		}
	}
}

/**
 * +1 Buy. Receive one of the three Boons set aside at setup, which stays there: it's never in
 * front of you, so one that says to keep it until Clean-up isn't kept (*Druid*).
 */
object Druid : KingdomCard("Druid", 2, CardType.FATE), Action {
	enum class Phrases : CardPhrase { PROMPT }

	val SetAside = GameRule.BoonsSetAside("Druid's Boons", 3)

	override val inGamesUsingThis = listOf(SetAside, GameRule.Setup { boons?.setAside(SetAside.count, boonsChosenFor(SetAside)) })

	override suspend fun Play.effect() {
		plusBuys(1)
		if (setAsideBoons.isEmpty()) return
		receive(choose(setAsideBoons, Phrases.PROMPT))
	}
}

/**
 * +1 Card, +1 Action. Discard the top Boon; you may trash this to receive that Boon twice, where
 * it lies in the discard pile. Only if it was trashed: played again by Throne Room, it can't be
 * (*Pixie*). Heirloom: Goat.
 */
object Pixie : KingdomCard("Pixie", 2, CardType.FATE), Action {
	enum class Phrases : CardPhrase { TWICE }

	override val inGamesUsingThis = listOf(GameRule.Heirloom(Goat))

	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val boon = discardTopBoon() ?: return
		if (canMoveSelf && mayDo(Purpose.TRASH, card, Phrases.TWICE.about(card = boon)) && trashSelf()) repeat(2) { receive(boon) }
	}
}

/**
 * +$1. For the rest of this turn, when you gain a card, you may put it onto your deck: the Boon's
 * gain too, since it's received after (*Tracker*, the 2022 version). Receive a Boon. Heirloom: Pouch.
 */
object Tracker : KingdomCard("Tracker", 2, CardType.FATE), Action {
	enum class Phrases : CardPhrase { ONTO_DECK }

	override val inGamesUsingThis = listOf(GameRule.Heirloom(Pouch))

	override suspend fun Play.effect() {
		plusCoins(1)
		thisTurn { whenGains(player, about = Phrases.ONTO_DECK, movesGainedCard = true) { gained -> mayPutOnDeck(gained) } }
		receiveBoon()
	}
}

/**
 * +1 Buy, +$3. Receive a Boon; unless it gives +$1 (The Field's and Forest's Gifts), each other
 * player, in turn order, may receive it too, before it's discarded (*Sacred Grove*).
 */
object SacredGrove : KingdomCard("Sacred Grove", 5, CardType.FATE), Action {
	enum class Phrases : CardPhrase { RECEIVE }

	override suspend fun Play.effect() {
		plusBuys(1)
		plusCoins(3)
		val boon = takeBoon() ?: return
		receive(boon)
		if (!boon.givesCoin) {
			for (other in others) if (other.yesNo(Phrases.RECEIVE.about(card = boon))) other.receive(boon)
		}
		finishWith(boon)
	}
}

/**
 * $2. With an odd number of Idols in play, this one included, receive a Boon; otherwise each
 * other player gains a Curse. It's an Attack either way, so Moat can be revealed when it's played
 * (*Idol*).
 */
object Idol : KingdomCard("Idol", 5, CardType.ATTACK, CardType.FATE), Treasure {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		if (inPlay.count { it.def == Idol } % 2 == 1) receiveBoon() else attack { gain(Curse) }
	}
}

/**
 * If you aren't the player with Lost in the Woods: take it, take 3 Boons, and receive them in the
 * order you choose, each kept or discarded as it says once received. With it, nothing: a second
 * Fool, or Throne Room's second play, does nothing (*Fool*). Heirloom: Lucky Coin.
 */
object Fool : KingdomCard("Fool", 3, CardType.FATE), Action {
	enum class Phrases : CardPhrase { NEXT }

	override val inGamesUsingThis = listOf(GameRule.Heirloom(LuckyCoin), GameRule.States(listOf(LostInTheWoods)))

	override suspend fun Play.effect() {
		if (has(LostInTheWoods)) return
		takeState(LostInTheWoods)
		// `mapNotNull` keeps what isn't null: fewer than 3 if the Boons run out.
		val taken = (1..3).mapNotNull { takeBoon() }.toMutableList()
		while (taken.isNotEmpty()) {
			val boon = taken.singleOrNull() ?: choose(taken, Phrases.NEXT)
			taken -= boon
			receive(boon)
			finishWith(boon)
		}
	}
}

// ---- Doom cards (round 5) ----
// The Doom type brings the Hex deck into the game, and the States its Hexes give: see `RULES_BY_TYPE`.

/**
 * +2 Actions; draw until you have 6 cards in hand. When you gain it, receive a Hex: not an
 * Attack, so nothing blocks it (*Cursed Village*).
 */
object CursedVillage : KingdomCard("Cursed Village", 5, CardType.DOOM), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusActions(2)
		drawUntil(6)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		receiveHex()
	}
}

/**
 * Gain a Gold. Then, with exactly 7 cards in play, this one included, gain a Wish; otherwise
 * receive a Hex, not as an Attack (*Leprechaun*).
 */
object Leprechaun : KingdomCard("Leprechaun", 3, CardType.DOOM), Action {
	override val inGamesUsingThis = listOf(Wish.Pile)

	override suspend fun Play.effect() {
		gain(Gold)
		if (inPlay.size == 7) gain(Wish) else receiveHex()
	}
}

/** +1 Buy. Each other player receives the next Hex. When you gain it, gain a Gold. */
object Skulk : KingdomCard("Skulk", 4, CardType.ATTACK, CardType.DOOM), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusBuys(1)
		othersReceiveNextHex()
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		gain(Gold)
	}
}

/**
 * +$2. With no cards in play but this one, gain an Imp; otherwise each other player receives the
 * next Hex. An Attack either way, so Moat can be revealed (*Tormentor*).
 */
object Tormentor : KingdomCard("Tormentor", 5, CardType.ATTACK, CardType.DOOM), Action {
	override val inGamesUsingThis = listOf(Imp.Pile)

	override suspend fun Play.effect() {
		plusCoins(2)
		if (inPlay.all { it == card }) gain(Imp) else othersReceiveNextHex()
	}
}

/**
 * Each other player receives the next Hex. Gain a card costing up to $5 other than a Vampire.
 * Exchange this for a Bat, if it can be (*Vampire*).
 */
object Vampire : KingdomCard("Vampire", 5, CardType.ATTACK, CardType.DOOM), Night {
	override val inGamesUsingThis = listOf(Bat.Pile)

	override suspend fun Play.effect() {
		othersReceiveNextHex()
		gainCard(AnyCard costing upTo(5) except Vampire)
		exchange(thisCard, Bat)
	}
}

/**
 * In your Night phase, each other player receives the next Hex; otherwise, +3 Cards. An Action, a
 * Night card and an Attack in any phase, so Moat can be revealed either way (*Werewolf*).
 */
object Werewolf : KingdomCard("Werewolf", 5, CardType.ATTACK, CardType.DOOM), Action, Night {
	override suspend fun Play.effect() {
		if (isYourTurn(Phase.NIGHT)) othersReceiveNextHex() else plusCards(3)
	}
}

/** The Nocturne Kingdom cards we have so far: all of them. */
val NOCTURNE: List<KingdomPile> = listOf(
	Druid, FaithfulHound, Guardian, Monastery, Pixie, Tracker,
	Changeling, Fool, GhostTown, Leprechaun, NightWatchman, SecretCave,
	Bard, BlessedVillage, Cemetery, Conclave, DevilsWorkshop, Exorcist, Necromancer, Shepherd, Skulk,
	Cobbler, Crypt, CursedVillage, DenOfSin, Idol, Pooka, SacredGrove, Tormentor, TragicHero, Vampire, Werewolf,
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

// ---- Wish ----

/**
 * +1 Action. Return this to its pile; only if it went, gain a card costing up to $6 to your hand
 * (*Wish*). Played again by a throne-room, it's back in its pile, so the second play gains nothing.
 */
object Wish : CardDef("Wish", 0), Action {
	val Pile = GameRule.PileOutsideSupply(Wish, 12)

	override suspend fun Play.effect() {
		plusActions(1)
		if (returnToPile(thisCard)) gainCardCostingUpTo(6, dest = hand)
	}
}

// ---- Heirlooms ----
// Cards that start in every deck instead of a Copper when their Kingdom card is in the game. They
// belong to no pile, so returning or exchanging one does nothing, as for a Shelter.

/** A Treasure worth $1, and 1 VP for each Estate you have. */
object Pasture : CardDef("Pasture", 2, CardType.HEIRLOOM), Treasure, Victory {
	override val coinValue = 1

	override fun ScoringScope.worth(card: Card) = count(Estate)
}

/**
 * $1. Then if 6 or more cards you have in play are the only copy of theirs there, this one
 * included, trash it, and only if it was trashed, gain 3 Wishes (*Magic Lamp*). Played twice, it
 * makes $1 both times but is trashed at most once.
 */
object MagicLamp : CardDef("Magic Lamp", 0, CardType.HEIRLOOM), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		val onlyCopies = inPlay.groupingBy { it.def }.eachCount().count { (_, copies) -> copies == 1 }
		if (onlyCopies >= 6 && trashSelf()) repeat(3) { gain(Wish) }
	}
}

/** $3. Gain a Curse: the $3 comes even with no Curse left to gain (*Cursed Gold*). */
object CursedGold : CardDef("Cursed Gold", 4, CardType.HEIRLOOM), Treasure {
	override val coinValue = 3

	override suspend fun Play.effect() {
		produceCoins()
		gain(Curse)
	}
}

/**
 * $1. When you trash it, you may discard an Action card, and if you do, gain a Ghost: once, and
 * from the Ghost pile, which Cemetery brings into the game with this. Discarding one with no Ghost
 * left gains nothing.
 */
object HauntedMirror : CardDef("Haunted Mirror", 0, CardType.HEIRLOOM), Treasure, WhenTrashThis {
	enum class Phrases : CardPhrase { FOR_GHOST }

	override val coinValue = 1

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) {
		val action = chooseCard(ActionCard, hand, Purpose.DISCARD, optional = true, suffix = Phrases.FOR_GHOST) ?: return
		if (discard(action)) gain(Ghost)
	}
}

/** $1. You may trash a card from your hand. */
object Goat : CardDef("Goat", 2, CardType.HEIRLOOM), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		trashFromHand(0, 1)
	}
}

/** $1, +1 Buy. */
object Pouch : CardDef("Pouch", 2, CardType.HEIRLOOM), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
	}
}

/** $1. Gain a Silver, even with none left to gain: the $1 comes anyway. */
object LuckyCoin : CardDef("Lucky Coin", 4, CardType.HEIRLOOM), Treasure {
	override val coinValue = 1

	override suspend fun Play.effect() {
		produceCoins()
		gain(Silver)
	}
}

/** The Heirlooms, which start in the decks of the players in a game with the Kingdom cards that bring them. */
val HEIRLOOMS: List<CardDef> = listOf(Pasture, MagicLamp, CursedGold, HauntedMirror, Goat, Pouch, LuckyCoin)

// ---- Boons ----
// Received, not played: each is an ability in a [BoonScope], whose bonuses are the receiver's on
// whoever's turn it is. Three say to keep them until Clean-up; the rest are discarded as soon as
// they've been received.

/** You may discard a Treasure, to gain a card costing up to $4: Anvil's discard. */
object TheEarthsGift : Boon("The Earth's Gift") {
	private val upToFour = GainLimit(fixedLimit = 4)

	override suspend fun BoonScope.effect() {
		val treasure = discard(TreasureCard, from = hand, optional = true, thenGain = upToFour) ?: return
		gainCardFor(treasure, upToFour)
	}
}

/** +1 Action, +$1. Kept until Clean-up. */
object TheFieldsGift : Boon("The Field's Gift") {
	override val keptUntilCleanUp = true
	override val givesCoin = true

	override suspend fun BoonScope.effect() {
		plusActions(1)
		plusCoins(1)
	}
}

/** You may trash a card from your hand. */
object TheFlamesGift : Boon("The Flame's Gift") {
	override suspend fun BoonScope.effect() {
		trashFromHand(0, 1)
	}
}

/** +1 Buy, +$1. Kept until Clean-up. */
object TheForestsGift : Boon("The Forest's Gift") {
	override val keptUntilCleanUp = true
	override val givesCoin = true

	override suspend fun BoonScope.effect() {
		plusBuys(1)
		plusCoins(1)
	}
}

/** Look through your discard pile; you may put a card from it onto your deck. */
object TheMoonsGift : Boon("The Moon's Gift") {
	override suspend fun BoonScope.effect() {
		putOnDeck(AnyCard, from = discardPile, optional = true)
	}
}

/** Gain a Silver. */
object TheMountainsGift : Boon("The Mountain's Gift") {
	override suspend fun BoonScope.effect() {
		gain(Silver)
	}
}

/**
 * +1 Card at the end of this turn, after Clean-up's draw, whoever's turn it is (*The River's
 * Gift*). Kept until Clean-up.
 */
object TheRiversGift : Boon("The River's Gift") {
	override val keptUntilCleanUp = true

	override suspend fun BoonScope.effect() {
		atEndOfThisTurn { plusCards(1) }
	}
}

/** +1 Card. */
object TheSeasGift : Boon("The Sea's Gift") {
	override suspend fun BoonScope.effect() {
		plusCards(1)
	}
}

/** You may discard 3 cards, to gain a Gold: only if 3 were discarded, not all of a smaller hand (*The Sky's Gift*). */
object TheSkysGift : Boon("The Sky's Gift") {
	enum class Phrases : CardPhrase { FOR_GOLD }

	override suspend fun BoonScope.effect() {
		if (discardFromHand(3, optional = true, suffix = Phrases.FOR_GOLD).size == 3) gain(Gold)
	}
}

/** Look at your top 4 cards; discard any of them, and put the rest back in any order. */
object TheSunsGift : Boon("The Sun's Gift") {
	override suspend fun BoonScope.effect() {
		val looking = lookAtFromDeck(4)
		discardAll(chooseCards(AnyCard, looking, Purpose.DISCARD))
		putBackInAnyOrder(looking)
	}
}

/** Gain a Will-o'-Wisp, from its pile outside the Supply. */
object TheSwampsGift : Boon("The Swamp's Gift") {
	override suspend fun BoonScope.effect() {
		gain(WillOWisp)
	}
}

/** +2 Cards, then discard 2 cards. */
object TheWindsGift : Boon("The Wind's Gift") {
	override suspend fun BoonScope.effect() {
		plusCards(2)
		discardFromHand(2)
	}
}

/** The twelve Boons, in the order they're listed in the rules. */
val BOONS: List<Boon> = listOf(
	TheEarthsGift, TheFieldsGift, TheFlamesGift, TheForestsGift, TheMoonsGift, TheMountainsGift,
	TheRiversGift, TheSeasGift, TheSkysGift, TheSunsGift, TheSwampsGift, TheWindsGift,
)

/** The Boon deck, which the Fate type brings into a game (see `RULES_BY_TYPE`). */
val Boons = GameRule.BoonDeck(BOONS)

// ---- Hexes ----
// Received, as Boons are, each an ability in a [HexScope]; all are discarded once received. Those
// that give a State take it from the pool.

/**
 * Put your deck into your discard pile (not discarding, so nothing triggers on it). Look through
 * it and put 2 Coppers from it onto your deck; with fewer, put what there is and reveal the
 * discard pile (*Bad Omens*).
 */
object BadOmens : Hex("Bad Omens") {
	override suspend fun HexScope.effect() {
		putDeckIntoDiscardPile()
		val coppers = discardPile.filter { it.def == Copper }.take(2)
		for (copper in coppers) putOnDeck(copper)
		if (coppers.size < 2 && !discardPile.isEmpty()) reveal(discardPile.toList())
	}
}

/** If you have neither Deluded nor Envious, take Deluded. */
object Delusion : Hex("Delusion") {
	override suspend fun HexScope.effect() {
		if (!has(Deluded) && !has(Envious)) takeState(Deluded)
	}
}

/** If you have neither Deluded nor Envious, take Envious. */
object Envy : Hex("Envy") {
	override suspend fun HexScope.effect() {
		if (!has(Deluded) && !has(Envious)) takeState(Envious)
	}
}

/** Reveal your top 3 cards; discard the Actions, and shuffle the rest into your deck, even if that's none. */
object Famine : Hex("Famine") {
	override suspend fun HexScope.effect() {
		val revealed = revealFromDeck(3)
		discardAll(revealed.filter { it.isAction })
		shuffleIntoDeck(revealed.toList())
	}
}

/** With 5 or more cards in hand, discard an Action or a Treasure, or reveal a hand with neither. */
object Fear : Hex("Fear") {
	override suspend fun HexScope.effect() {
		if (hand.size < 5) return
		val actionOrTreasure = ActionCard or TreasureCard
		if (hand.none { actionOrTreasure.matches(game, it) }) revealHand() else discard(actionOrTreasure, from = hand)
	}
}

/** Gain a Copper onto your deck. */
object Greed : Hex("Greed") {
	override suspend fun HexScope.effect() {
		gain(Copper, dest = deck)
	}
}

/** With 4 or more cards in hand, put one of them onto your deck. */
object Haunting : Hex("Haunting") {
	override suspend fun HexScope.effect() {
		if (hand.size >= 4) putOnDeck(AnyCard, from = hand)
	}
}

/**
 * Trash your top card. A Copper or an Estate (by name): gain a Curse. Anything else: gain a card
 * costing less than it that shares a type with it (*Locusts*: a "remodel").
 */
object Locusts : Hex("Locusts") {
	enum class Phrases : CardPhrase { SHARING }

	override suspend fun HexScope.effect() {
		val trashed = trashFromDeck() ?: return
		if (trashed.def == Copper || trashed.def == Estate) {
			gain(Curse)
			return
		}
		val types = game.typesOf(trashed.def)
		val sharing = AnyCard.where(Phrases.SHARING.about(card = trashed)) { other -> game.typesOf(other).any { it in types } }
		gainCard(sharing costing lessThan(trashed.def))
	}
}

/** Your first Misery: take Miserable. After that, flip it over to Twice Miserable; with that, nothing more. */
object Misery : Hex("Misery") {
	override suspend fun HexScope.effect() {
		when {
			has(TwiceMiserable) -> {}
			has(Miserable) -> flipState(Miserable, TwiceMiserable)
			else -> takeState(Miserable)
		}
	}
}

/** Gain a Curse to your hand. */
object Plague : Hex("Plague") {
	override suspend fun HexScope.effect() {
		gain(Curse, dest = hand)
	}
}

/** Discard down to 3 cards in hand. */
object Poverty : Hex("Poverty") {
	override suspend fun HexScope.effect() {
		discardDownTo(3)
	}
}

/** Reveal cards from your deck until one costing $3 or $4; trash it, and discard the rest. */
object War : Hex("War") {
	override suspend fun HexScope.effect() {
		val dig = digFor { (AnyCard costing between(3, 4)).matches(game, it) }
		for (found in dig.found) trash(found)
		discardAll(dig.others)
	}
}

/** The twelve Hexes, in the order they're listed in the rules. */
val HEXES: List<Hex> = listOf(BadOmens, Delusion, Envy, Famine, Fear, Greed, Haunting, Locusts, Misery, Plague, Poverty, War)

/** The Hex deck, which the Doom type brings into a game (see `RULES_BY_TYPE`). */
val Hexes = GameRule.HexDeck(HEXES)

// ---- States ----
// Held in front of a player; their abilities work while they have them (see [State.whileHeld]).

/**
 * At the start of each of your turns, you may discard a card to receive a Boon. Only one: Fool
 * takes it from whoever has it.
 */
object LostInTheWoods : State("Lost in the Woods") {
	enum class Phrases : CardPhrase { FOR_BOON }

	override val unique = true

	override fun OngoingScope.whileHeld() {
		atStartOfEachTurn {
			if (discardFromHand(1, optional = true, suffix = Phrases.FOR_BOON).isNotEmpty()) receiveBoon()
		}
	}
}

/**
 * At the start of your Buy phase, return this; you can't buy Actions for the rest of the turn. So
 * taken in your Action phase, it's this turn; otherwise your next (*Deluded*). The other side of
 * Envious.
 */
object Deluded : State("Deluded") {
	override fun OngoingScope.whileHeld() {
		atStartOfEachBuyPhase {
			returnState(Deluded)
			thisTurn(Deluded.name) { forbidBuyingCards(ActionCard) }
		}
	}
}

/**
 * At the start of your Buy phase, return this; Silver and Gold make $1 for the rest of the turn
 * (*Envious*). The other side of Deluded.
 */
object Envious : State("Envious") {
	enum class Phrases : CardPhrase { SILVER_AND_GOLD }

	override fun OngoingScope.whileHeld() {
		atStartOfEachBuyPhase {
			returnState(Envious)
			thisTurn(Envious.name) {
				changeCoinValues(Phrases.SILVER_AND_GOLD) { card, value -> if (card.def == Silver || card.def == Gold) 1 else value }
			}
		}
	}
}

/** −2 VP. Flipped over by a second Misery, it's Twice Miserable. */
object Miserable : State("Miserable") {
	override val victoryPoints = -2
}

/** −4 VP. The other side of Miserable. */
object TwiceMiserable : State("Twice Miserable") {
	override val victoryPoints = -4
}

/** The States in the pool that the Hexes give, which the Doom type brings (see `RULES_BY_TYPE`). */
val DoomStates = GameRule.States(listOf(Deluded, Envious, Miserable, TwiceMiserable))

/** Nocturne's States, all five. */
val STATES: List<State> = listOf(LostInTheWoods, Deluded, Envious, Miserable, TwiceMiserable)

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

// ---- Bat ----

/** Trash up to 2 cards from your hand; if you trashed any, exchange this for a Vampire. */
object Bat : CardDef("Bat", 2), Night {
	val Pile = GameRule.PileOutsideSupply(Bat, 10)

	override suspend fun Play.effect() {
		if (trashFromHand(0, 2).isNotEmpty()) exchange(thisCard, Vampire)
	}
}

/** The cards outside the Supply that Nocturne's cards bring: the Spirits' piles, Wishes, Bats, the Zombies, and the Heirlooms. */
val NOCTURNE_NON_SUPPLY: List<CardDef> = listOf(Imp, Ghost, WillOWisp, Wish, Bat) + ZOMBIES + HEIRLOOMS
