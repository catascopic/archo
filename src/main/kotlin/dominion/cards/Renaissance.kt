package dominion.cards

import dominion.game.ANY_NUMBER
import dominion.game.Action
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.Artifact
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardPhrase
import dominion.game.CardType
import dominion.game.Extension
import dominion.game.GainLimit
import dominion.game.GameRule
import dominion.game.KingdomCard
import dominion.game.KingdomPile
import dominion.game.Occurrence
import dominion.game.OngoingScope
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Project
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.Tracked
import dominion.game.Treasure
import dominion.game.TreasureCard
import dominion.game.Trigger
import dominion.game.VictoryCard
import dominion.game.WhenGainOrTrashThis
import dominion.game.WhenGainThis
import dominion.game.WordedChoice
import dominion.game.about
import dominion.game.atLeast
import dominion.game.attack
import dominion.game.between
import dominion.game.has
import dominion.game.inWords
import dominion.game.named
import dominion.game.takeArtifact

// Renaissance (2018, with the errata since), added in rounds: see IDEAS.md, "Renaissance". Every
// card is its current version; the set had no new edition, so there's no 1st-edition section.
// Round 1 is Villagers, and the cards that need only Coffers and Villagers; round 2, cards that
// need little else (Patron, a reveal that other cards answer); round 3, abilities set up for later;
// round 4, Artifacts; round 5, Projects (those the engine's timings cover).

// ---- Coffers and Villagers ----

/**
 * +4 Villagers, and trash this. Played twice by a throne-room, it gives 8 Villagers, though
 * it's trashed the first time (Acting Troupe 1).
 */
object ActingTroupe : KingdomCard("Acting Troupe", 3), Action {
	override suspend fun Play.effect() {
		plusVillagers(4)
		trashSelf()
	}
}

/**
 * $0, +1 Coffers, +1 Buy. When you gain it, you may trash a Copper from your hand: a "you may"
 * that declining the choice answers. Other when-gain abilities can resolve first (Ducat 2).
 */
object Ducat : KingdomCard("Ducat", 2), Treasure, WhenGainThis {
	override val coinValue = 0

	override suspend fun Play.effect() {
		plusCoffers(1)
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		trashFromHand(named(Copper), optional = true)
	}
}

/** +2 Cards. When you gain it, +2 Villagers: on another player's turn too, to spend on yours. */
object Lackeys : KingdomCard("Lackeys", 2), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(2)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) = plusVillagers(2)
}

/**
 * +2 Cards. Trash a card from your hand, then +1 Villager per $1 it costs: its cost once it's
 * trashed, so a cost reduction (Bridge) gives fewer (Recruiter 1). Potions and Debt give none.
 */
object Recruiter : KingdomCard("Recruiter", 5), Action {
	override suspend fun Play.effect() {
		plusCards(2)
		val trashed = trashFromHand(AnyCard) ?: return
		plusVillagers(costOf(trashed.def).coins)
	}
}

/**
 * Gain a card costing up to $4 to your hand. If it's a Treasure, +1 Villager: only if it was
 * gained, so not under Possession, where the other player gains it (Sculptor 2).
 */
object Sculptor : KingdomCard("Sculptor", 5), Action {
	override suspend fun Play.effect() {
		val gained = gainCardCostingUpTo(4, dest = hand) ?: return
		if (game.isType(gained.card, CardType.TREASURE)) plusVillagers(1)
	}
}

/** +2 Cards, +1 Buy. When you gain or trash it, +1 Coffers and +1 Villager. */
object SilkMerchant : KingdomCard("Silk Merchant", 4), Action, WhenGainOrTrashThis {
	override suspend fun Play.effect() {
		plusCards(2)
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenGainOrTrashThis(card: Tracked) {
		plusCoffers(1)
		plusVillagers(1)
	}
}

/** $2, +1 Buy. When you gain it, +2 Coffers, which can be spent at once, in the same Buy phase. */
object Spices : KingdomCard("Spices", 5), Treasure, WhenGainThis {
	override val coinValue = 2

	override suspend fun Play.effect() {
		produceCoins()
		plusBuys(1)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) = plusCoffers(2)
}

/**
 * +2 Coffers. Each other player with 5 or more cards in hand discards a card costing $2 or more,
 * counting $ only and with cost changes, or reveals their hand to show they can't.
 */
object Villain : KingdomCard("Villain", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCoffers(2)
		attack {
			if (hand.size >= 5 && discard(AnyCard costing atLeast(2), from = hand) == null) revealHand()
		}
	}
}

// ---- Cards that need little else ----

/**
 * +2 Cards, +1 Action, and return this to its pile. Played by a throne-room, the second play
 * gives the same, though it was returned the first time: the return just doesn't happen again.
 * When you gain it, you gain another, whose own when-gain doesn't happen (Experiment).
 */
object Experiment : KingdomCard("Experiment", 3), Action, WhenGainThis {
	override suspend fun Play.effect() {
		plusCards(2)
		plusActions(1)
		returnToPile(thisCard)
	}

	override suspend fun PlayerScope.whenGainThis(card: Tracked) {
		gainWithoutItsWhenGain(Experiment)
	}
}

/** +1 Card, +2 Actions. Trash a card from your hand, and gain a Curse if it was a Victory card. */
object Hideout : KingdomCard("Hideout", 4), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
		val trashed = trashFromHand(AnyCard) ?: return
		if (game.isType(trashed, CardType.VICTORY)) gain(Curse)
	}
}

/**
 * Gain a card costing up to $4; then cards cost $1 less for the rest of the turn. That's after
 * the gain, so not for it nor its when-gain abilities; played again, the first play's reduction
 * applies to the second's gain (Inventor).
 */
object Inventor : KingdomCard("Inventor", 4), Action {
	override suspend fun Play.effect() {
		gainCardCostingUpTo(4)
		thisTurn { reduceCosts(1) }
	}
}

/**
 * +2 Actions. Take a card of your choice from your discard pile into your hand; with none there,
 * +1 Card instead (Mountain Village: "if you can't").
 */
object MountainVillage : KingdomCard("Mountain Village", 4), Action {
	override suspend fun Play.effect() {
		plusActions(2)
		val taken = chooseCard(AnyCard, discardPile, Purpose.TAKE_INTO_HAND, optional = false)
		if (taken == null) plusCards(1) else putIntoHand(taken)
	}
}

/**
 * +3 Cards. Each other player gains a Curse, even with none left to gain, and may then trash a
 * Curse from their hand (Old Witch).
 */
object OldWitch : KingdomCard("Old Witch", 5, CardType.ATTACK), Action {
	override suspend fun Play.effect() {
		plusCards(3)
		attack {
			gain(Curse)
			trashFromHand(named(Curse), optional = true)
		}
	}
}

/**
 * +1 Villager, +$2. When an effect makes you reveal it, in any player's Action phase (the start
 * of a turn included), +1 Coffers: once for each Patron revealed. Discarding or trashing it,
 * though everyone sees it, isn't revealing it (Patron).
 */
object Patron : KingdomCard("Patron", 4, CardType.REACTION), Action, Trigger {
	override suspend fun Play.effect() {
		plusVillagers(1)
		plusCoins(2)
	}

	override fun PlayerScope.onCardsRevealed(occurrence: Occurrence.CardsRevealed, card: Card): Response? =
		// You revealing it, and it yours: wherever it is, a zone of yours (a hand, cards set aside to reveal).
		if (occurrence.revealer == player && card in occurrence.revealed && game.ownerOf(card) == player && turn.phase == Phase.ACTION) {
			// Each Patron's +1 Coffers is the same, so which goes first can't matter.
			Response(card, mandatory = true, orderCantMatter = true) { plusCoffers(1) }
		} else {
			null
		}
}

/**
 * +$2. Trash a card from your hand. Then for the rest of the turn, each card you trash gives
 * +$2: not the one this play trashed, which came first, but a second Priest's, yes; more than
 * one Priest, and each gives its +$2 (Priest).
 */
object Priest : KingdomCard("Priest", 4), Action {
	enum class Phrases : CardPhrase { WHEN_YOU_TRASH }

	override suspend fun Play.effect() {
		plusCoins(2)
		trashFromHand(AnyCard)
		thisTurn { whenTrashes(player, about = Phrases.WHEN_YOU_TRASH) { plusCoins(2) } }
	}
}

/** Discard your hand, even an empty one, then +7 Cards (Scholar). */
object Scholar : KingdomCard("Scholar", 5), Action {
	override suspend fun Play.effect() {
		discardAll(hand)
		plusCards(7)
	}
}

/**
 * +1 Card, +1 Action. Reveal the top 3 cards of your deck, put those costing from $2 to $4 into
 * your hand, and the rest back in any order. A card costing $2 to $4 with a Potion or Debt in its
 * cost isn't "from $2 to $4" (Seer: card costs).
 */
object Seer : KingdomCard("Seer", 5), Action {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(1)
		val revealed = revealFromDeck(3)
		putAllIntoHand(revealed.filter { (AnyCard costing between(2, 4)).matches(game, it) })
		putBackInAnyOrder(revealed)
	}
}

// ---- Abilities set up for later ----

/**
 * +$2. Once this turn, when you gain a card, you may set it aside on this, face up, and put it into
 * your hand at the start of your next turn. Only gains after it's played; declining one leaves it
 * for the next. It's a Duration only while it holds a card: with none, it's discarded in
 * Clean-up. Played twice by a throne-room, it may set aside two cards. If it's lost track of
 * (Improve trashed it), a card it sets aside stays aside for the rest of the game (Cargo Ship).
 */
object CargoShip : KingdomCard("Cargo Ship", 3, CardType.DURATION), Action {
	enum class Phrases : CardPhrase { SET_ASIDE_A_GAIN, FOR_NEXT_TURN }

	override suspend fun Play.effect() {
		plusCoins(2)
		val ship = newFaceUpZone(by = CargoShip)
		atStartOfNextTurnIfAnyIn(ship) { putAllIntoHand(ship) }
		thisTurn {
			whenGains(player, about = Phrases.SET_ASIDE_A_GAIN, movesGainedCard = true) { gained ->
				if (mayDo(Purpose.SET_ASIDE, gained.card, suffix = Phrases.FOR_NEXT_TURN) && setAside(gained, ship)) endThisAbility()
			}
		}
	}
}

/**
 * +$2. At the start of Clean-up this turn, you may trash an Action card that Clean-up would
 * discard from play (this Improve too; not a Duration staying, nor a Cargo Ship holding a card),
 * and gain a card costing exactly $1 more. Each play gives one (Improve).
 */
object Improve : KingdomCard("Improve", 3), Action {
	override suspend fun Play.effect() {
		plusCoins(2)
		atStartOfCleanUp {
			val improve = GainLimit(+1, exact = true)
			val trashed = trash(ActionCard, from = wouldDiscardFromPlay, optional = true, thenGain = improve) ?: return@atStartOfCleanUp
			gainCardFor(trashed, improve)
		}
	}
}

/**
 * +1 Action. Trash a card from your hand, and set aside a card from your deck face down per $1 it
 * costs now, after cost reductions, to put into your hand at the start of your next turn. With
 * none set aside (it cost $0, or the deck ran out), it's discarded this turn (Research).
 */
object Research : KingdomCard("Research", 4, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusActions(1)
		val trashed = trashFromHand(AnyCard) ?: return
		val aside = newFaceDownZone(by = Research)
		repeat(costOf(trashed.def).coins) { setAsideFromDeck(aside) }
		if (aside.isEmpty()) return
		atStartOfNextTurn { putAllIntoHand(aside) }
	}
}

/**
 * Choose +$2, or to replay a non-Command Action card you played this turn that's still in play: it
 * mustn't have left play since, even to come back. Replaying a Duration keeps Scepter in play with
 * it, as a throne-room is. With no such Action, it's +$2 without asking (Scepter, 2024).
 */
object Scepter : KingdomCard("Scepter", 5, CardType.COMMAND), Treasure {
	override val coinValue = 0

	override suspend fun Play.effect() {
		val replayable = turn.playedAndStillInPlay(player).filter { it.isAction && !it.isCommand }
		when (if (replayable.isEmpty()) Choice.COINS else choose(Choice.entries)) {
			Choice.COINS -> plusCoins(2)
			Choice.REPLAY -> {
				val action = chooseCard(AnyCard, replayable, Purpose.PLAY, optional = false) ?: return
				playAsThroneRoom(action, times = 1, firstIsReplay = true)
			}
		}
	}

	enum class Choice : WordedChoice { COINS, REPLAY }
}

// ---- Artifacts ----

/**
 * +1 Action. Reveal the top 2 cards of your deck, put one into your hand and discard the other;
 * if both were Actions, take Lantern or Horn. With Lantern, it's 3 revealed, 2 discarded, and all
 * 3 have to be Actions. With fewer to reveal than that (after shuffling), there's no Artifact, and
 * a lone card just goes into your hand (Border Guard).
 */
object BorderGuard : KingdomCard("Border Guard", 2), Action {
	enum class Choice : WordedChoice { LANTERN, HORN }

	override val inGamesUsingThis = listOf(GameRule.IncludeArtifact(Lantern), GameRule.IncludeArtifact(Horn))

	override suspend fun Play.effect() {
		plusActions(1)
		val count = if (has(Lantern)) 3 else 2
		val revealed = revealFromDeck(count)
		val allActions = revealed.size == count && revealed.all { it.isAction }
		val kept = revealed.singleOrNull() ?: chooseCard(AnyCard, revealed, Purpose.TAKE_INTO_HAND, optional = false)
		kept?.let { putIntoHand(it) }
		discardAll(revealed)
		if (allActions) {
			when (choose(Choice.entries)) {
				Choice.LANTERN -> takeArtifact(Lantern)
				Choice.HORN -> takeArtifact(Horn)
			}
		}
	}
}

/** +$2. When you gain or trash it, take the Flag. */
object FlagBearer : KingdomCard("Flag Bearer", 4), Action, WhenGainOrTrashThis {
	override val inGamesUsingThis = listOf(GameRule.IncludeArtifact(Flag))

	override suspend fun Play.effect() {
		plusCoins(2)
	}

	override suspend fun PlayerScope.whenGainOrTrashThis(card: Tracked) {
		takeArtifact(Flag)
	}
}

/**
 * +$3, and one of: trash a Treasure from your hand; gain a Treasure from the trash to your hand
 * (a non-Kingdom one too: Gold, Potion); or take the Key. Either of the first two can be chosen
 * with nothing to do it to.
 */
object Treasurer : KingdomCard("Treasurer", 5), Action {
	enum class Choice : WordedChoice { TRASH, GAIN, KEY }

	override val inGamesUsingThis = listOf(GameRule.IncludeArtifact(Key))

	override suspend fun Play.effect() {
		plusCoins(3)
		when (choose(Choice.entries)) {
			Choice.TRASH -> trashFromHand(TreasureCard)
			Choice.GAIN -> chooseCard(TreasureCard, game.trash, Purpose.GAIN, optional = false)?.let { gain(it, dest = hand) }
			Choice.KEY -> takeArtifact(Key)
		}
	}
}

/**
 * +3 Cards. Then if your discard pile has any cards in it (after the draw, which may have
 * shuffled it into your deck), +1 Coffers, and with 4 or more Coffers, take the Treasure Chest.
 */
object Swashbuckler : KingdomCard("Swashbuckler", 5), Action {
	override val inGamesUsingThis = listOf(GameRule.IncludeArtifact(TreasureChest))

	override suspend fun Play.effect() {
		plusCards(3)
		if (discardPile.isEmpty()) return
		plusCoffers(1)
		if (player.coffers >= 4) takeArtifact(TreasureChest)
	}
}

/** Whoever has it draws one more card when drawing their hand in Clean-up. */
object Flag : Artifact("Flag") {
	override fun OngoingScope.whileHeld() {
		drawExtraInCleanUp(1)
	}
}

/**
 * Once per turn, when whoever has it discards a Border Guard from play, they may put it onto
 * their deck. That works in Clean-up, when Border Guards are usually discarded.
 */
object Horn : Artifact("Horn") {
	enum class Phrases : CardPhrase { ONTO_DECK }

	/** Horn has been used this turn. */
	class Used : Extension

	override fun OngoingScope.whileHeld() {
		whenDiscards(player, about = Phrases.ONTO_DECK, condition = { discarded, from ->
			from == inPlay && discarded.card.def == BorderGuard && turn.extensions.get<Used>() == null
		}, movesDiscardedCard = true) { borderGuard ->
			if (mayPutOnDeck(borderGuard)) turn.extensions.getOrPut(::Used)
		}
	}
}

/** At the start of each of its holder's turns, +$1. */
object Key : Artifact("Key") {
	override fun OngoingScope.whileHeld() {
		atStartOfEachTurn { plusCoins(1) }
	}
}

/**
 * Border Guards its holder plays reveal 3 cards and discard 2, and need all 3 to be Actions to
 * take Horn. Nothing of its own: Border Guard asks who has it (Border Guard).
 */
object Lantern : Artifact("Lantern")

/** At the start of each of its holder's Buy phases, they gain a Gold. */
object TreasureChest : Artifact("Treasure Chest") {
	override fun OngoingScope.whileHeld() {
		atStartOfEachBuyPhase { gain(Gold) }
	}
}

// ---- Projects ----

/** At the start of each of your turns, trash a card from your hand (not optional). */
object Cathedral : Project("Cathedral", 3) {
	override fun OngoingScope.forOwners() {
		atStartOfEachTurn { trashFromHand(1) }
	}
}

/** At the start of each of your turns, +1 Card, then put a card from your hand onto your deck. */
object CityGate : Project("City Gate", 3) {
	override fun OngoingScope.forOwners() {
		atStartOfEachTurn {
			plusCards(1)
			putOnDeckFromHand(1)
		}
	}
}

/** At the end of each of your Buy phases, you may pay $1 for +1 Coffers: once a Buy phase. */
object Pageant : Project("Pageant", 3) {
	enum class Phrases : CardPhrase { PAY }

	override fun OngoingScope.forOwners() {
		atEndOfEachBuyPhase {
			if (turn.coins >= 1 && yesNo(Phrases.PAY.about()) && payCoins(1)) plusCoffers(1)
		}
	}
}

/** Sewers can trash a card that sets off another Sewers, but not its own. */
object Sewers : Project("Sewers", 3) {
	/** The cards Sewers is trashing right now: their trashing doesn't set Sewers off again. */
	class Trashing : Extension {
		val cards = mutableSetOf<Card>()
	}

	override fun OngoingScope.forOwners() {
		whenTrashes(player, condition = { trashed, _ -> game.extensions.get<Trashing>()?.cards?.contains(trashed.card) != true }) {
			val card = chooseCard(AnyCard, hand, Purpose.TRASH, optional = true) ?: return@whenTrashes
			val trashing = game.extensions.getOrPut(::Trashing).cards
			trashing += card
			try {
				trash(card)
			} finally {
				trashing -= card
			}
		}
	}
}

/**
 * At the end of each of your Buy phases, if you gained no cards during it (bought or not), +1
 * Coffers and +1 Villager. With several Buy phases (Villa), each counts only its own gains.
 */
object Exploration : Project("Exploration", 4) {
	override fun OngoingScope.forOwners() {
		atEndOfEachBuyPhase {
			if (gainedThisTurn(Phase.BUY).isEmpty()) {
				plusCoffers(1)
				plusVillagers(1)
			}
		}
	}
}

/** At the start of each of your turns, +1 Buy. */
object Fair : Project("Fair", 4) {
	override fun OngoingScope.forOwners() {
		atStartOfEachTurn { plusBuys(1) }
	}
}

/** At the start of each of your turns, discard any number of Coppers, revealing them, and draw that many cards. */
object Silos : Project("Silos", 4) {
	override fun OngoingScope.forOwners() {
		atStartOfEachTurn {
			val coppers = chooseCards(named(Copper), hand, Purpose.DISCARD, 0, ANY_NUMBER)
			if (!coppers.isEmpty()) {
				reveal(coppers)
				draw(discardAll(coppers).size)
			}
		}
	}
}

/**
 * At the start of each of your turns, add a token here, or remove all of yours for +1 Card each.
 * Each player's tokens are their own; removing none draws nothing.
 */
object SinisterPlot : Project("Sinister Plot", 4) {
	enum class Choice : WordedChoice { ADD, REMOVE }

	enum class Phrases : CardPhrase { TOKENS }

	/** A player's tokens on Sinister Plot. */
	class Tokens : Extension {
		var count = 0

		override fun shown() = listOfNotNull(if (count > 0) Phrases.TOKENS.about(n = count).inWords() else null)
	}

	override fun OngoingScope.forOwners() {
		atStartOfEachTurn {
			val tokens = player.extensions.getOrPut(::Tokens)
			when (choose(Choice.entries)) {
				Choice.ADD -> tokens.count += 1
				Choice.REMOVE -> {
					val removed = tokens.count
					tokens.count = 0
					plusCards(removed)
				}
			}
		}
	}
}

/** When you gain an Action card, on anyone's turn, +1 Villager. */
object Academy : Project("Academy", 5) {
	override fun OngoingScope.forOwners() {
		whenGains(player, condition = { gained -> gained.card.isAction }) { plusVillagers(1) }
	}
}

/** When you gain a Treasure, on anyone's turn, +1 Coffers. */
object Guildhall : Project("Guildhall", 5) {
	override fun OngoingScope.forOwners() {
		whenGains(player, condition = { gained -> gained.card.isTreasure }) { plusCoffers(1) }
	}
}

/**
 * At the start of each of your turns, reveal the top card of your deck, and if it's an Action,
 * play it (not optional; it uses no Action). Otherwise it stays on the deck.
 */
object Piazza : Project("Piazza", 5) {
	override fun OngoingScope.forOwners() {
		atStartOfEachTurn {
			val top = revealFromDeck(1).singleOrNull()
			if (top != null) {
				if (top.isAction) playNow(game.track(top)) else putOnDeck(top)
			}
		}
	}
}

/** When another player gains a Victory card, on anyone's turn, +1 Card. */
object RoadNetwork : Project("Road Network", 5) {
	override fun OngoingScope.forOwners() {
		for (other in game.playersAfter(player)) {
			whenGains(other, condition = { gained -> gained.card.isVictory }, doneBy = player) { plusCards(1) }
		}
	}
}

/** At the start of each of your turns, +1 Action. */
object Barracks : Project("Barracks", 6) {
	override fun OngoingScope.forOwners() {
		atStartOfEachTurn { plusActions(1) }
	}
}

/** At the start of each of your turns, you may discard a Victory card for +2 Cards. */
object CropRotation : Project("Crop Rotation", 6) {
	enum class Phrases : CardPhrase { FOR_CARDS }

	override fun OngoingScope.forOwners() {
		atStartOfEachTurn {
			if (discard(VictoryCard, hand, optional = true, suffix = Phrases.FOR_CARDS) != null) plusCards(2)
		}
	}
}

/**
 * During your turns, cards cost $1 less (not Events or Projects, which nothing changes). A Project's
 * abilities are worked out afresh each time they're looked for, so the reduction is there only
 * while it's its owner's turn.
 */
object Canal : Project("Canal", 7) {
	override fun OngoingScope.forOwners() {
		if (isYourTurn()) reduceCosts(1)
	}
}

/**
 * The first time you play an Action card on each of your turns, it's played again once it has
 * resolved (2022: "replay it afterwards", as Royal Carriage does). It's a throne-room's second play,
 * so it happens even if the first lost track of the card: a Mining Village it trashed is replayed
 * in the trash. The replay is a later play, and so are the cards the first play played.
 */
object Citadel : Project("Citadel", 8) {
	enum class Phrases : CardPhrase { REPLAY }

	override fun OngoingScope.forOwners() {
		afterPlays(player, about = Phrases.REPLAY, condition = { isYourTurn() && isFirstPlayThisTurn(ActionCard) }) { replay() }
	}
}

/**
 * Once on each of your turns, when you gain an Action card, you may play it (2022: any Action
 * gained, not only the first). Declining leaves it for the next one. It's played from wherever it
 * was gained to, and not if something has moved it since.
 */
object Innovation : Project("Innovation", 6) {
	enum class Phrases : CardPhrase { PLAY }

	/** Innovation has played a card this turn. */
	class Used : Extension

	override fun OngoingScope.forOwners() {
		whenGains(player, about = Phrases.PLAY, condition = { gained ->
			isYourTurn() && gained.card.isAction && turn.extensions.get<Used>() == null
		}, movesGainedCard = true) { gained ->
			// Used before it's played: an Action the played card gains isn't played too.
			if (mayDo(Purpose.PLAY, gained.card)) {
				turn.extensions.getOrPut(::Used)
				playNow(gained)
			}
		}
	}
}

/**
 * When you shuffle, you may look through the cards and pick one to go on top of them after. It
 * works for any shuffle of yours: of the discard pile into the deck, and of the deck itself (Inn).
 */
object StarChart : Project("Star Chart", 3) {
	enum class Phrases : CardPhrase { PICK }

	override fun OngoingScope.forOwners() {
		whenShuffling { shuffle ->
			val top = chooseCard(Phrases.PICK.about(), shuffle.cards, Purpose.TOP_DECK, optional = true)
			if (top != null) shuffle.putOnTopAfter(top)
		}
	}
}

/**
 * During your turns, Action cards with +$ in their text are also Treasures, so they can be played
 * in the Buy phase, as Crown is. Every copy is changed, anyone's and anywhere. Which cards have it
 * is [CHANGED], checked against the encyclopedia's texts by a test.
 */
object Capitalism : Project("Capitalism", 5) {
	enum class Phrases : CardPhrase { ALSO_TREASURES }

	/**
	 * The Action cards with a "+$" in their text. `by lazy` makes the set on first use: these
	 * objects are in other files, and making it while this object is made could find one of them
	 * not made yet.
	 */
	val CHANGED: Set<CardDef> by lazy {
		setOf(
		AbandonedMine, Amulet, Artificer, Bard, Baron, Bazaar, Bishop, Bridge, CaravanGuard, CargoShip,
		Catapult, Chancellor, ChariotRace, Charlatan, City, Clerk, Conclave, Conspirator, Corsair,
		Count, Courser, Courtier, Cutpurse, DameSylvia, DeathCart, Duchess, Embargo, Emporium,
		FarmersMarket, Festival, FishingVillage, FlagBearer, Forager, FortuneTeller, Giant, Gladiator,
		Goons, GrandMarket, Haggler, Harvest, Herbalist, Hero, HorseTraders, Improve, Ironmonger,
		Ironworks, Jester, Joust, JunkDealer, Legionary, Lighthouse, Mandarin, Market, Mercenary,
		Merchant, MerchantGuild, MerchantShip, Messenger, Militia, Mill, MiningVillage, Minion, Miser,
		Moneylender, Monument, Mountebank, Mystic, Navigator, NobleBrigand, NomadCamp, Nomads, Oasis,
		OpulentCastle, Patron, Pawn, Peasant, Peddler, PirateShip, Poacher, PoorHouse, Priest, Rogue,
		SacredGrove, Sacrifice, Sailor, Salvager, Scavenger, SecretCave, SecretChamber, Shop, Soldier,
		Souk, SpiceMerchant, Squire, Steward, Storeroom, SwampHag, Swindler, Teacher, Tormentor,
		Tournament, Tracker, TradeRoute, TreasureHunter, Treasurer, Treasury, Tribute, TrustySteed,
		Vassal, Vault, Villa, WineMerchant, Woodcutter,
		)
	}

	override fun OngoingScope.forOwners() {
		if (isYourTurn()) addType(CardType.TREASURE, to = CHANGED, about = Phrases.ALSO_TREASURES)
	}
}

/**
 * After the game would end, there's one more round of turns, for the players with this, from the
 * next player on. See [Game.isOver].
 */
object Fleet : Project("Fleet", 5) {
	override fun OngoingScope.forOwners() {
		takeTurnAfterGameEnds()
	}
}

/** The Renaissance Kingdom cards we have so far. */
val RENAISSANCE: List<KingdomPile> = listOf(
	ActingTroupe, Ducat, Lackeys, Recruiter, Sculptor, SilkMerchant, Spices, Villain,
	Experiment, Hideout, Inventor, MountainVillage, OldWitch, Patron, Priest, Scholar, Seer,
	CargoShip, Improve, Research, Scepter,
	BorderGuard, FlagBearer, Swashbuckler, Treasurer,
)

/** The Projects we have so far, by cost, as the rules list them. */
val RENAISSANCE_PROJECTS: List<Project> = listOf(
	Cathedral, CityGate, Pageant, Sewers, StarChart, Exploration, Fair, Silos, SinisterPlot,
	Academy, Capitalism, Fleet, Guildhall, Piazza, RoadNetwork, Barracks, CropRotation, Innovation,
	Canal, Citadel,
)

/** The Artifacts, in the order the rules list them. */
val ARTIFACTS: List<Artifact> = listOf(Flag, Horn, Key, Lantern, TreasureChest)
