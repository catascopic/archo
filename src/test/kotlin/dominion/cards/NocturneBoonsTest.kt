package dominion.cards

import dominion.game.Boon
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.PlayerScope
import dominion.game.ScriptedDecider
import dominion.game.Seat
import dominion.game.Sight
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.remote.playerView
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import dominion.game.discardTopBoon
import dominion.game.takeBoon

/**
 * Nocturne's round 4: the Boon deck, the twelve Boons, and the Fate cards that need nothing more.
 * Alice plays them on her turn. The deck is stacked for each test (`stack`), since it's shuffled.
 *
 * Rules: Boons and Hexes (§ IV), "Special setup" (Nocturne), and each card's Card Reference entry.
 */
class NocturneBoonsTest : CardTest(
	players = 3,
	kingdom = listOf(Bard, BlessedVillage, Pixie, Tracker, SacredGrove, Idol, Moat, ThroneRoom, Village, Smithy),
) {
	private val boons get() = game.boons!!

	/** Ends [after] (Alice's first turn by default) and starts her next one, skipping the others'. */
	private fun nextTurn(after: Turn = turn): Turn = runBlocking {
		after.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	/** Alice receives a Boon from Bard, with [boon] on top of the deck. */
	private fun bardWith(boon: Boon) {
		boons.stack(boon)
		play(Bard)
	}

	private fun boonEvents() = game.log.filter {
		it is GameEvent.BoonTaken || it is GameEvent.BoonReceived || it is GameEvent.BoonDiscarded || it is GameEvent.BoonsShuffled
	}

	// ---- The Boon deck ----

	@Test
	fun `a Fate card brings the 12 Boons and the Will-o'-Wisps`() {
		assertEquals(BOONS.toSet(), boons.all.toSet())
		assertEquals(12, boons.deckSize)
		assertEquals(12, game.pile(WillOWisp.Pile)!!.size)
		val noFate = Game(listOf(Seat("A", ScriptedDecider()), Seat("B", ScriptedDecider())), listOf(Village), Random(0))
		assertNull(noFate.boons)
	}

	@Test
	fun `receiving a Boon takes it, does it, and discards it`() {
		game.put(alice.deck, Copper)
		bardWith(TheSeasGift)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(
			listOf(GameEvent.BoonTaken(alice.id, TheSeasGift), GameEvent.BoonReceived(alice.id, TheSeasGift), GameEvent.BoonDiscarded(alice.id, TheSeasGift)),
			boonEvents(),
		)
		assertEquals(TheSeasGift, boons.discardTop)
		assertEquals(11, boons.deckSize)
	}

	@Test
	fun `a Boon kept until Clean-up stays in front of its player until then`() {
		bardWith(TheFieldsGift)
		assertEquals(2 + 1, turn.coins)
		assertEquals(2, turn.actions)
		assertEquals(listOf<Boon>(TheFieldsGift), boons.inFrontOf(alice))
		runBlocking { turn.cleanUp() }
		assertTrue(boons.inFrontOf(alice).isEmpty())
		assertEquals(TheFieldsGift, boons.discardTop)
	}

	@Test
	fun `a Boon kept by a player on someone else's turn is discarded in that turn's Clean-up`() {
		boons.stack(TheFieldsGift)
		bob.script.option(BlessedVillage.Choice.NOW)
		runBlocking { bob.gains(BlessedVillage) } // on Alice's turn
		assertEquals(listOf<Boon>(TheFieldsGift), boons.inFrontOf(bob))
		runBlocking { turn.cleanUp() }
		assertTrue(boons.inFrontOf(bob).isEmpty())
		assertEquals(TheFieldsGift, boons.discardTop)
	}

	@Test
	fun `with the deck empty, the discard pile is shuffled into a new one`() {
		val scope = PlayerScope(game, alice)
		repeat(12) { scope.discardTopBoon() }
		assertEquals(0, boons.deckSize)
		val taken = scope.takeBoon()
		assertTrue(taken in BOONS)
		assertEquals(GameEvent.BoonsShuffled(12), game.log.filterIsInstance<GameEvent.BoonsShuffled>().single())
		assertEquals(11, boons.deckSize)
		assertEquals(0, boons.discardSize)
	}

	@Test
	fun `everyone sees where the Boons are, and which each player has in front of them`() {
		bardWith(TheForestsGift)
		val view = playerView(game, Sight(bob.id))
		assertEquals(11, view.boons!!.deckSize)
		assertEquals(listOf(TheForestsGift.name), view.players[alice.id.index].boons)
	}

	// ---- The Boons ----

	@Test
	fun `The Earth's Gift discards a Treasure to gain a card costing up to $4`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		alice.script.pick(Silver)
		bardWith(TheEarthsGift)
		assertEquals(listOf<CardDef>(Copper, Silver), alice.discard.defs())
		assertTrue(alice.script.cardChoices.last().options.none { it.def == Gold })
	}

	@Test
	fun `The Flame's Gift may trash a card from the hand`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		bardWith(TheFlamesGift)
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
	}

	@Test
	fun `The Forest's Gift gives +1 Buy and +$1`() {
		bardWith(TheForestsGift)
		assertEquals(2, turn.buys)
		assertEquals(3, turn.coins)
	}

	@Test
	fun `The Moon's Gift may put a card from the discard pile onto the deck`() {
		game.put(alice.discard, Estate, Gold)
		alice.script.pick(Gold)
		bardWith(TheMoonsGift)
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	@Test
	fun `The Mountain's Gift gains a Silver, and The Swamp's Gift a Will-o'-Wisp`() {
		bardWith(TheMountainsGift)
		bardWith(TheSwampsGift)
		assertEquals(listOf<CardDef>(Silver, WillOWisp), alice.discard.defs())
		assertEquals(11, game.pile(WillOWisp.Pile)!!.size)
	}

	@Test
	fun `The River's Gift draws a card at the end of the turn, after Clean-up's draw`() {
		repeat(7) { game.put(alice.deck, Copper) }
		bardWith(TheRiversGift)
		assertTrue(alice.hand.isEmpty())
		runBlocking { turn.cleanUp() }
		assertEquals(6, alice.hand.size)
		assertTrue(boons.inFrontOf(alice).isEmpty(), "kept until Clean-up, then discarded")
	}

	@Test
	fun `The Sky's Gift discarding 3 gains a Gold`() {
		game.put(alice.hand, Estate, Estate, Curse)
		alice.script.pick(Estate, Estate, Curse)
		bardWith(TheSkysGift)
		assertEquals(Gold, alice.discard.last().def)
	}

	@Test
	fun `The Sky's Gift with fewer than 3 cards discards them for nothing`() {
		game.put(alice.hand, Estate, Estate)
		alice.script.pick(Estate, Estate)
		bardWith(TheSkysGift)
		assertEquals(listOf<CardDef>(Estate, Estate), alice.discard.defs())
	}

	@Test
	fun `The Sun's Gift looks at the top 4, discards any, and puts the rest back in any order`() {
		game.put(alice.deck, Copper, Gold, Estate, Curse, Silver)
		alice.script.pick(Estate, Curse)
		alice.script.order(Silver, Gold)
		bardWith(TheSunsGift)
		assertEquals(listOf<CardDef>(Estate, Curse), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Gold, Silver), alice.deck.defs())
	}

	@Test
	fun `The Wind's Gift draws 2 and discards 2`() {
		game.put(alice.deck, Copper, Gold)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate, Copper)
		bardWith(TheWindsGift)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
	}

	// ---- Blessed Village ----

	@Test
	fun `Blessed Village's Boon can be received as it's gained`() {
		game.put(alice.deck, Copper)
		boons.stack(TheSeasGift)
		alice.script.option(BlessedVillage.Choice.NOW)
		runBlocking { alice.gains(BlessedVillage) }
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertTrue(boons.inFrontOf(alice).isEmpty())
	}

	@Test
	fun `Blessed Village's Boon received next turn stays in front of its player until then`() {
		repeat(6) { game.put(alice.deck, Copper) }
		boons.stack(TheSeasGift)
		alice.script.option(BlessedVillage.Choice.NEXT_TURN)
		runBlocking { alice.gains(BlessedVillage) }
		assertEquals(listOf<Boon>(TheSeasGift), boons.inFrontOf(alice))
		nextTurn()
		assertEquals(6, alice.hand.size, "5 from Clean-up, and The Sea's Gift's card")
		assertTrue(boons.inFrontOf(alice).isEmpty())
		assertEquals(TheSeasGift, boons.discardTop)
	}

	@Test
	fun `a Boon to keep, received from Blessed Village next turn, is kept until that turn's Clean-up`() {
		boons.stack(TheFieldsGift)
		alice.script.option(BlessedVillage.Choice.NEXT_TURN)
		runBlocking { alice.gains(BlessedVillage) }
		val next = nextTurn()
		assertEquals(2, next.actions)
		assertEquals(listOf<Boon>(TheFieldsGift), boons.inFrontOf(alice))
		runBlocking { next.cleanUp() }
		assertTrue(boons.inFrontOf(alice).isEmpty())
	}

	@Test
	fun `next turn, the Boon's ability is offered as itself, not as the Blessed Village gone to the discard pile, beside a Duration in play as its card`() {
		repeat(8) { game.put(alice.deck, Copper) }
		boons.stack(TheSeasGift)
		val caravan = { alice.inPlay.single { it.def == Caravan } }
		play(Caravan)
		alice.script.option(BlessedVillage.Choice.NEXT_TURN)
		runBlocking { alice.gains(BlessedVillage) }
		alice.script.option("Caravan")
		nextTurn()
		val choice = alice.script.optionChoices.last()
		assertEquals(listOf(caravan(), null), choice.options.map { it.shownAs }, "the Duration is its card, in play; the Boon's ability isn't a card")
		assertTrue(boons.inFrontOf(alice).isEmpty(), "both resolved")
		assertEquals(5 + 1 + 1, alice.hand.size, "Clean-up's 5, Caravan's card and The Sea's Gift's")
	}

	// ---- Pixie, Tracker and their Heirlooms ----

	@Test
	fun `Pixie discards the top Boon, and trashing itself receives it twice`() {
		repeat(3) { game.put(alice.deck, Copper) }
		boons.stack(TheSeasGift)
		alice.script.yes()
		play(Pixie)
		assertEquals(3, alice.hand.size)
		assertEquals(listOf<CardDef>(Pixie), game.trash.defs())
		assertEquals(TheSeasGift, boons.discardTop, "received where it lies")
		assertEquals(2, turn.actions)
	}

	@Test
	fun `Pixie not trashed gives only +1 Card and +1 Action`() {
		game.put(alice.deck, Copper, Copper)
		boons.stack(TheSeasGift)
		alice.script.no()
		play(Pixie)
		assertEquals(1, alice.hand.size)
		assertEquals(TheSeasGift, boons.discardTop)
		assertTrue(game.log.none { it is GameEvent.BoonReceived })
	}

	@Test
	fun `Throne Room on Pixie trashes it once, so receives a Boon twice, not four times`() {
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Pixie)
		boons.stack(TheSeasGift, TheMountainsGift)
		alice.script.pick(Pixie)
		alice.script.yes()
		play(ThroneRoom)
		assertEquals(2 + 2, alice.hand.size, "+1 Card twice, and The Sea's Gift twice")
		assertEquals(2, boons.discardSize, "the second play discards the next Boon too")
		assertTrue(alice.discard.none { it.def == Silver }, "The Mountain's Gift was only discarded")
	}

	@Test
	fun `Tracker lets the cards gained this turn, the Boon's too, go onto the deck`() {
		boons.stack(TheMountainsGift)
		alice.script.yes()
		play(Tracker)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(Silver), alice.deck.defs())
		alice.script.no()
		runBlocking { alice.gains(Gold) }
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
	}

	@Test
	fun `Pixie and Tracker bring Goat and Pouch into the starting decks`() {
		val game = Game(listOf(Seat("A", ScriptedDecider()), Seat("B", ScriptedDecider())), listOf(Pixie, Tracker), Random(0))
		for (player in game.players) {
			val start = game.cardsOf(player).map { it.def }
			assertEquals(5, start.count { it == Copper })
			assertTrue(Goat in start && Pouch in start)
		}
	}

	@Test
	fun `Goat may trash a card, and Pouch gives +1 Buy`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(Goat)
		play(Pouch)
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(2, turn.coins)
		assertEquals(2, turn.buys)
	}

	// ---- Sacred Grove ----

	@Test
	fun `Sacred Grove's Boon may be received by each other player too`() {
		game.put(alice.deck, Copper)
		game.put(bob.deck, Copper)
		game.put(carol.deck, Copper)
		boons.stack(TheSeasGift)
		bob.script.yes()
		carol.script.no()
		play(SacredGrove)
		assertEquals(3, turn.coins)
		assertEquals(2, turn.buys)
		assertEquals(listOf(1, 1, 0), listOf(alice, bob, carol).map { it.hand.size })
		assertEquals(TheSeasGift, boons.discardTop, "discarded once everyone has received it")
	}

	@Test
	fun `Sacred Grove's Boon that gives +$1 is Alice's alone`() {
		boons.stack(TheFieldsGift)
		play(SacredGrove)
		assertEquals(4, turn.coins)
	}

	@Test
	fun `another player receiving The River's Gift from Sacred Grove draws at the end of Alice's turn`() {
		repeat(5) { game.put(alice.deck, Copper) }
		repeat(2) { game.put(bob.deck, Copper) }
		boons.stack(TheRiversGift)
		bob.script.yes()
		carol.script.no()
		play(SacredGrove)
		assertEquals(listOf<Boon>(TheRiversGift), boons.inFrontOf(alice), "kept in front of Alice, who took it")
		runBlocking { turn.cleanUp() }
		assertEquals(1, bob.hand.size)
		assertTrue(boons.inFrontOf(alice).isEmpty())
		assertEquals(1, boons.discardSize, "discarded once")
	}

	// ---- Idol ----

	@Test
	fun `an odd Idol in play receives a Boon`() {
		boons.stack(TheMountainsGift)
		play(Idol)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	@Test
	fun `an even Idol attacks, and Moat can be revealed against it`() {
		game.put(alice.inPlay, Idol)
		game.put(bob.hand, Moat)
		bob.script.response(Moat)
		play(Idol)
		assertTrue(bob.discard.isEmpty())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
		assertTrue(game.log.none { it is GameEvent.BoonTaken })
	}
}

/** Druid, whose setup sets 3 Boons aside, in a game of its own. */
class DruidTest : CardTest(players = 2, kingdom = listOf(Druid, Village)) {
	@Test
	fun `Druid's setup sets aside the top 3 Boons, and it receives one of them, which stays there`() {
		val boons = game.boons!!
		assertEquals(3, boons.setAside.size)
		assertEquals(9, boons.deckSize)
		val setAside = boons.setAside.toList()
		val chosen = setAside.first()
		// With every zone empty, no Boon has anything to ask.
		alice.script.option(chosen.name)
		play(Druid)
		assertEquals(2, turn.buys)
		assertEquals(GameEvent.BoonReceived(alice.id, chosen), game.log.filterIsInstance<GameEvent.BoonReceived>().single())
		assertEquals(setAside, boons.setAside)
		assertTrue(boons.inFrontOf(alice).isEmpty(), "never in front of her, so not kept even if it says so")
	}
}
