package dominion.cards

import dominion.bots.HeuristicBot
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Phase
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.Seat
import dominion.game.Turn
import dominion.game.defs
import dominion.game.isProtectedFromAttacks
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Nocturne cards so far (round 1: the Night phase, the Night cards that need only it, and the
 * Spirits). Alice plays them on her turn.
 *
 * Rules: Night cards (§ IV), and each card's Card Reference entry.
 */
class NocturneTest : CardTest(
	players = 3,
	kingdom = listOf(
		Cobbler, Crypt, DenOfSin, DevilsWorkshop, Exorcist, GhostTown, Guardian, Monastery, NightWatchman, Raider,
		Caravan, Village, Smithy, Militia, Astrolabe,
	),
) {
	/** Ends [after] (Alice's first turn by default) and starts her next one, skipping the others'. */
	private fun nextTurn(after: Turn = turn): Turn = runBlocking {
		after.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	private fun phasesIn(log: List<GameEvent>): List<Phase> = log.filterIsInstance<GameEvent.PhaseStarted>().map { it.phase }

	/** [player] gains [card] outside any play, on Alice's turn. */
	private fun Player.gainsNow(card: CardDef) = runBlocking { gains(card) }

	// ---- The Night phase ----

	@Test
	fun `a turn in a game with Night cards has a Night phase between Buy and Clean-up`() {
		alice.script.pickNothing() // buys nothing
		runBlocking { turn.take() }
		assertEquals(listOf(Phase.ACTION, Phase.BUY, Phase.NIGHT, Phase.CLEAN_UP), phasesIn(game.log))
	}

	@Test
	fun `a turn in a game without Night cards has no Night phase`() {
		val game = scriptedGame(kingdom = listOf(Village, Smithy))
		assertFalse(game.hasNightPhase)
		game.players[0].script.pickNothing()
		runBlocking { game.beginTurn(game.players[0]).take() }
		assertEquals(listOf(Phase.ACTION, Phase.BUY, Phase.CLEAN_UP), phasesIn(game.log))
	}

	@Test
	fun `the Night phase plays Night cards one at a time, as many as the player likes, using no Actions`() {
		game.put(alice.hand, Monastery, GhostTown, Village, Copper)
		alice.script.pick(GhostTown)
		alice.script.pick(Monastery)
		runBlocking { turn.nightPhase() }
		assertEquals(listOf<CardDef>(GhostTown, Monastery), alice.inPlay.defs())
		assertEquals(1, turn.actions)
		assertEquals(listOf<CardDef>(Village, Copper), alice.hand.defs(), "nothing else is offered, so nothing more is asked")
		val offered = alice.script.cardChoices.first().options.defs()
		assertEquals(listOf<CardDef>(Monastery, GhostTown), offered, "only Night cards")
	}

	@Test
	fun `the player may stop with Night cards still in hand`() {
		game.put(alice.hand, Monastery)
		alice.script.pickNothing()
		runBlocking { turn.nightPhase() }
		assertEquals(listOf<CardDef>(Monastery), alice.hand.defs())
	}

	@Test
	fun `a Night card isn't offered in the Action phase`() {
		game.put(alice.hand, GhostTown, Monastery)
		runBlocking { turn.actionPhase() }
		assertTrue(alice.script.cardChoices.isEmpty(), "no Action to play, so no question")
	}

	@Test
	fun `a Night card gained to the hand in the Night phase can be played then`() {
		game.put(alice.hand, DevilsWorkshop)
		alice.gainsNow(Silver)
		alice.script.pick(DevilsWorkshop)
		alice.script.pick(NightWatchman) // one card gained this turn: a card costing up to $4
		alice.script.pick(NightWatchman) // and it's in hand to play
		alice.script.pickNothing() // it looks at the Silver, shuffled into the deck, and keeps it
		runBlocking { turn.nightPhase() }
		assertEquals(listOf<CardDef>(DevilsWorkshop, NightWatchman), alice.inPlay.defs())
	}

	// ---- Gained to your hand ----

	@Test
	fun `Night Watchman, Ghost Town, Den of Sin and Guardian are gained to the hand`() {
		for (card in listOf(NightWatchman, GhostTown, DenOfSin, Guardian)) alice.gainsNow(card)
		assertEquals(listOf<CardDef>(NightWatchman, GhostTown, DenOfSin, Guardian), alice.hand.defs())
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `a gain that names another place still puts them there`() {
		runBlocking { PlayerScope(game, alice).gain(DenOfSin, dest = alice.deck) }
		assertEquals(listOf<CardDef>(DenOfSin), alice.deck.defs())
	}

	@Test
	fun `bought, they're gained to the hand too`() {
		alice.script.pick(GhostTown)
		runBlocking {
			turn.record.coins = 3
			turn.buyPhase()
		}
		assertEquals(listOf<CardDef>(GhostTown), alice.hand.defs())
	}

	// ---- Night Watchman ----

	@Test
	fun `Night Watchman discards any of the top 5 and puts the rest back in the order chosen`() {
		game.put(alice.deck, Copper, Gold, Estate, Curse, Silver, Province)
		alice.script.pick(Estate, Curse)
		alice.script.order(Silver, Gold, Province) // the first named goes on top
		play(NightWatchman)
		assertEquals(listOf<CardDef>(Estate, Curse), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Province, Gold, Silver), alice.deck.defs())
	}

	// ---- The Night Durations ----

	@Test
	fun `Ghost Town gives +1 Card and +1 Action at the start of the next turn`() {
		repeat(6) { game.put(alice.deck, Copper) }
		play(GhostTown)
		val next = nextTurn()
		assertEquals(6, alice.hand.size)
		assertEquals(2, next.actions)
		assertEquals(listOf<CardDef>(GhostTown), alice.inPlay.defs())
		runBlocking { next.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Den of Sin draws 2 at the start of the next turn`() {
		repeat(7) { game.put(alice.deck, Copper) }
		play(DenOfSin)
		nextTurn()
		assertEquals(7, alice.hand.size)
	}

	@Test
	fun `Guardian protects from other players' Attacks until the next turn, then gives +$1`() {
		play(Guardian)
		game.put(carol.hand, Copper, Copper, Copper, Copper, Estate)
		carol.script.pick(Copper, Estate)
		val bobsTurn = runBlocking {
			turn.cleanUp()
			game.put(alice.hand, Copper, Copper, Copper, Copper, Copper)
			game.beginTurn(bob).also { it.play(game.put(bob.hand, Militia).single()) }
		}
		assertEquals(5, alice.hand.size, "no discarding")
		assertEquals(3, carol.hand.size, "Carol had no Guardian")
		runBlocking { bobsTurn.cleanUp() }
		val next = game.beginTurn(alice).also { runBlocking { it.startOfTurn() } }
		assertEquals(1, next.coins)
		assertFalse(game.isProtectedFromAttacks(alice))
	}

	@Test
	fun `Cobbler gains a card costing up to $4 to the hand at the start of the next turn`() {
		play(Cobbler)
		alice.script.pick(Smithy)
		nextTurn()
		assertEquals(listOf<CardDef>(Smithy), alice.hand.defs())
	}

	// ---- Monastery ----

	@Test
	fun `Monastery trashes a card from the hand or a Copper in play for each card gained this turn`() {
		game.put(alice.inPlay, Copper, Silver)
		game.put(alice.hand, Estate, Curse)
		alice.gainsNow(Silver)
		alice.gainsNow(Silver)
		alice.script.pick(Estate)
		alice.script.pick(Copper)
		play(Monastery)
		assertEquals(listOf<CardDef>(Estate, Copper), game.trash.defs())
		assertEquals(listOf<CardDef>(Curse), alice.hand.defs())
		val offered = alice.script.cardChoices.first().options.defs()
		assertEquals(listOf<CardDef>(Estate, Curse, Copper), offered, "the hand, and Coppers in play: not the Silver")
	}

	@Test
	fun `Monastery may stop early, and with nothing gained does nothing`() {
		game.put(alice.hand, Estate, Curse)
		play(Monastery)
		assertTrue(game.trash.isEmpty(), "nothing gained: not even a question")
		alice.gainsNow(Silver)
		alice.gainsNow(Silver)
		alice.script.pickNothing()
		play(Monastery)
		assertTrue(game.trash.isEmpty())
	}

	@Test
	fun `Monastery trashes no more cards than were gained`() {
		game.put(alice.hand, Estate, Curse, Copper)
		alice.gainsNow(Silver)
		alice.script.pick(Estate)
		play(Monastery)
		assertEquals(listOf<CardDef>(Curse, Copper), alice.hand.defs(), "one gain, one card")
	}

	// ---- Crypt ----

	@Test
	fun `Crypt sets aside Treasures from play and puts one into the hand each turn while any are left`() {
		game.put(alice.inPlay, Copper, Silver, Gold)
		alice.script.pick(Silver, Gold)
		play(Crypt)
		assertEquals(listOf<CardDef>(Copper, Crypt), alice.inPlay.defs())
		alice.script.pick(Gold)
		val second = nextTurn()
		assertTrue(Gold in alice.hand)
		assertFalse(Silver in alice.hand)
		assertEquals(listOf<CardDef>(Crypt), alice.inPlay.defs(), "still a Treasure set aside")
		val third = nextTurn(after = second)
		assertTrue(Silver in alice.hand, "the last one, without a choice")
		runBlocking { third.cleanUp() }
		assertTrue(alice.inPlay.isEmpty(), "discarded the turn the last one was taken")
	}

	@Test
	fun `Crypt doesn't offer Durations, and setting aside none leaves this turn`() {
		game.put(alice.inPlay, Astrolabe, Copper)
		alice.script.pickNothing()
		play(Crypt)
		assertEquals(listOf<CardDef>(Copper), alice.script.cardChoices.single().options.defs(), "not the Astrolabe")
		runBlocking { turn.cleanUp() }
		assertFalse(Crypt in alice.inPlay)
	}

	// ---- Raider ----

	@Test
	fun `Raider has others with 5 or more cards discard a copy of a card Alice has in play, and gives +$3 next turn`() {
		game.put(alice.inPlay, Silver)
		game.put(bob.hand, Copper, Copper, Estate, Silver, Raider)
		game.put(carol.hand, Silver, Silver, Silver, Silver)
		bob.script.pick(Raider)
		play(Raider)
		assertEquals(listOf<CardDef>(Raider), bob.discard.defs(), "Raider itself counts")
		assertEquals(listOf<CardDef>(Silver, Raider), bob.script.cardChoices.single().options.defs())
		assertEquals(4, carol.hand.size, "fewer than 5 cards: untouched")
		assertEquals(3, nextTurn().coins)
	}

	@Test
	fun `a player with no copy to discard reveals their hand`() {
		game.put(bob.hand, Copper, Copper, Estate, Estate, Duchy)
		play(Raider)
		assertEquals(5, bob.hand.size)
		assertTrue(game.log.any { it is GameEvent.Revealed && it.player == bob.id && it.wholeHand })
	}

	// ---- Devil's Workshop ----

	@Test
	fun `Devil's Workshop gains a Gold with no cards gained this turn`() {
		play(DevilsWorkshop)
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
	}

	@Test
	fun `Devil's Workshop gains a card costing up to $4 with one gained, and an Imp with two`() {
		alice.gainsNow(Copper)
		alice.script.pick(Smithy)
		play(DevilsWorkshop)
		assertEquals(listOf<CardDef>(Copper, Smithy), alice.discard.defs())
		play(DevilsWorkshop)
		assertEquals(listOf<CardDef>(Copper, Smithy, Imp), alice.discard.defs())
	}

	// ---- Exorcist and the Spirits ----

	@Test
	fun `Exorcist trashes a card and gains a cheaper Spirit, from outside the Supply`() {
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		alice.script.pick(Imp)
		play(Exorcist)
		assertEquals(listOf<CardDef>(Silver), game.trash.defs())
		assertEquals(listOf<CardDef>(Imp), alice.discard.defs())
		assertEquals(listOf<CardDef>(WillOWisp, Imp), alice.script.cardChoices.last().options.defs(), "Ghost costs \$4, not less than \$3")
	}

	@Test
	fun `Exorcist trashing a $0 card gains nothing, since no Spirit costs less`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		play(Exorcist)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `the Spirit piles are outside the Supply, and Exorcist brings all three`() {
		val names = game.pilesOutsideSupply.map { it.name }
		assertEquals(listOf("Imp", "Will-o'-Wisp", "Ghost"), names, "Imp once, though Devil's Workshop brings it too")
		assertEquals(listOf(13, 12, 6), game.pilesOutsideSupply.map { it.size })
		assertTrue(game.supply.piles.none { it.name == "Imp" })
	}

	@Test
	fun `Imp draws 2 and may play an Action that isn't a copy of a card in play`() {
		game.put(alice.inPlay, Smithy)
		game.put(alice.deck, Smithy, Village)
		alice.script.pick(Village)
		play(Imp)
		assertEquals(listOf<CardDef>(Village), alice.script.cardChoices.single().options.defs(), "not the Smithy")
		assertEquals(listOf<CardDef>(Smithy, Imp, Village), alice.inPlay.defs())
	}

	@Test
	fun `Will-o'-Wisp puts a top card costing $2 or less into the hand, and leaves a dearer one`() {
		game.put(alice.deck, Estate, Copper, Silver)
		play(WillOWisp)
		assertEquals(listOf<CardDef>(Silver, Copper), alice.hand.defs(), "drew the Silver, and the Copper costs \$0")
		game.put(alice.deck, Gold)
		play(WillOWisp)
		assertEquals(listOf<CardDef>(Silver, Copper, Gold, Estate), alice.hand.defs(), "drew the Gold, and an Estate costs \$2")
		game.put(alice.deck, Gold, Silver)
		play(WillOWisp)
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs(), "a Gold costs \$6: back on top")
		assertEquals(4, turn.actions, "+1 Action each time")
	}

	@Test
	fun `Ghost sets aside the first Action it reveals and plays it twice at the start of the next turn`() {
		repeat(5) { game.put(alice.deck, Copper) }
		game.put(alice.deck, Smithy, Estate, Copper)
		play(Ghost)
		assertEquals(listOf<CardDef>(Copper, Estate), alice.discard.defs())
		assertFalse(Smithy in alice.deck)
		repeat(6) { game.put(alice.deck, Silver) }
		val next = nextTurn()
		assertEquals(5 + 6, alice.hand.size, "the new hand, and two plays of Smithy")
		assertEquals(listOf<CardDef>(Ghost, Smithy), alice.inPlay.defs())
		assertEquals(1, next.actions, "playing it uses no Action")
		runBlocking { next.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Ghost finding no Action discards what it revealed and leaves play this turn`() {
		game.put(alice.deck, Copper, Estate)
		play(Ghost)
		assertEquals(listOf<CardDef>(Estate, Copper), alice.discard.defs())
		runBlocking { turn.cleanUp() }
		assertFalse(Ghost in alice.inPlay)
	}

	@Test
	fun `Ghost playing a Duration stays in play as long as the Duration does`() {
		game.put(alice.deck, Caravan)
		play(Ghost)
		repeat(10) { game.put(alice.deck, Copper) }
		val second = nextTurn()
		assertEquals(listOf<CardDef>(Ghost, Caravan), alice.inPlay.defs())
		assertEquals(3, second.actions, "Caravan's +1 Action twice")
		// Played at the start of this turn, its "at the start of your next turn" isn't this turn's.
		assertEquals(5 + 2, alice.hand.size, "Caravan's +1 Card twice, and no more")
		val third = nextTurn(after = second)
		assertEquals(5 + 2, alice.hand.size, "Caravan's next-turn card, from each play")
		assertEquals(listOf<CardDef>(Ghost, Caravan), alice.inPlay.defs())
		runBlocking { third.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	// ---- More abilities triggering at the start of a turn (More concurrent abilities can trigger) ----

	@Test
	fun `a Clerk that Den of Sin draws at the start of the turn can be played then`() {
		play(DenOfSin)
		game.put(alice.deck, Copper, Clerk)
		repeat(5) { game.put(alice.deck, Copper) }
		alice.script.response(Clerk)
		val next = nextTurn()
		assertEquals(listOf<CardDef>(DenOfSin, Clerk), alice.inPlay.defs())
		assertEquals(2, next.coins)
		assertEquals(1, next.actions, "playing it uses no Action")
	}

	@Test
	fun `Hireling played by Ghost at the start of the turn draws that turn already, once for each play`() {
		game.put(alice.deck, Hireling)
		play(Ghost)
		repeat(10) { game.put(alice.deck, Copper) }
		nextTurn()
		assertEquals(5 + 2, alice.hand.size)
		nextTurn()
		assertEquals(5 + 2, alice.hand.size, "and the turns after")
	}

	@Test
	fun `a Reserve played by Ghost at the start of the turn can be called that turn`() {
		game.put(alice.deck, Ratcatcher)
		play(Ghost)
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.deck, Estate)
		alice.script.response(Ratcatcher) // call it
		alice.script.pick(Estate)
		nextTurn()
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertFalse(Ratcatcher in alice.tavernMat)
	}

	@Test
	fun `Night cards and Spirits have their printed types`() {
		assertEquals(setOf(CardType.NIGHT, CardType.DURATION, CardType.ATTACK), Raider.types)
		assertEquals(listOf(CardType.NIGHT, CardType.DURATION, CardType.SPIRIT), Ghost.types.toList(), "in printed order")
		assertEquals(listOf(CardType.ACTION, CardType.SPIRIT), Imp.types.toList())
	}
}

/** Whole games of bots with the Nocturne cards so far: they buy and play the Night cards, and finish. */
class NocturneBotGameTest {
	@Test
	fun `bots can play whole games with the Nocturne cards, and play Night cards in them`() = runBlocking<Unit> {
		var nightPlays = 0
		for (seed in 1..10) {
			val bots = List(3) { Seat(listOf("A", "B", "C")[it], HeuristicBot()) }
			val game = Game(bots, NOCTURNE, Random(seed))
			assertTrue(game.hasNightPhase)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game $seed didn't finish in 300 turns")
			nightPlays += game.log.count { it is GameEvent.Played && it.card.def.isType(CardType.NIGHT) }
		}
		assertTrue(nightPlays > 100, "Night cards played $nightPlays times in 10 games")
	}
}
