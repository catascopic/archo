package dominion.cards

import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Promos: Governor and Prince. Rules: each one's Card Reference entry. */
class PromosTest : CardTest(
	players = 3,
	kingdom = listOf(Governor, Prince, Village, Smithy, ThroneRoom, Caravan, MiningVillage, Festival, Market, Workshop),
) {
	private fun cleanUp() = runBlocking { turn.cleanUp() }

	/** Ends [after] (Alice's first turn by default) and starts her next one, skipping the others'. */
	private fun nextTurn(after: Turn = turn): Turn = runBlocking {
		after.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	/** Whether [card] is set aside on a Prince. */
	private fun onPrince(card: Card) = game.zoneOf(card)?.name == "set aside with Prince"

	// ---- Governor ----

	@Test
	fun `Governor's cards give +3 Cards for you and +1 Card for each other player, and +1 Action`() {
		repeat(5) { game.put(alice.deck, Copper) }
		game.put(bob.deck, Copper, Copper)
		game.put(carol.deck, Copper, Copper)
		val actions = turn.actions
		alice.script.option(Governor.Choice.CARDS)
		play(Governor)
		assertEquals(actions + 1, turn.actions)
		assertEquals(3, alice.hand.size)
		assertEquals(1, bob.hand.size)
		assertEquals(1, carol.hand.size)
	}

	@Test
	fun `Governor's Treasures are a Gold for you and a Silver for each other player`() {
		alice.script.option(Governor.Choice.TREASURE)
		play(Governor)
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
		assertEquals(listOf<CardDef>(Silver), carol.discard.defs())
	}

	@Test
	fun `Governor's trashing is for $2 more for you, $1 more for the others, each of whom may decline`() {
		game.put(alice.hand, Estate)
		game.put(bob.hand, Estate)
		game.put(carol.hand, Estate)
		alice.script.option(Governor.Choice.REMODEL)
		alice.script.pick(Estate)
		alice.script.pick(Smithy) // $4
		bob.script.pick(Estate)
		bob.script.pick(Silver) // $3
		carol.script.pickNothing()
		play(Governor)
		assertEquals(listOf<CardDef>(Smithy), alice.discard.defs())
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
		assertEquals(listOf<CardDef>(Estate), carol.hand.defs())
		assertEquals(listOf<CardDef>(Estate, Estate), game.trash.defs())
	}

	// ---- Prince ----

	@Test
	fun `Prince plays the card it set aside at the start of each of your turns, leaving it set aside, and stays in play`() {
		repeat(12) { game.put(alice.deck, Copper) }
		val smithy = game.put(alice.hand, Smithy).single()
		alice.script.pick(Smithy)
		play(Prince)
		assertTrue(onPrince(smithy))
		var now = nextTurn()
		assertEquals(5 + 3, alice.hand.size, "Smithy played at the start of the turn")
		assertEquals(listOf<CardDef>(Prince), alice.inPlay.defs(), "Prince stays in play, and Smithy never enters it")
		assertTrue(onPrince(smithy))
		now = nextTurn(after = now)
		assertEquals(5 + 3, alice.hand.size, "and again the turn after")
		assertEquals(listOf<CardDef>(Prince), alice.inPlay.defs())
	}

	@Test
	fun `Prince offers only non-Duration non-Command Actions costing up to $4, and with none set aside it leaves play`() {
		val hand = game.put(alice.hand, Caravan, Prince, Festival, Copper)
		play(Prince) // nothing it allows, so it asks nothing
		cleanUp()
		assertTrue(Prince !in alice.inPlay.defs())
		assertTrue(hand.none(::onPrince))
	}

	@Test
	fun `Prince may set aside nothing`() {
		game.put(alice.hand, Smithy)
		alice.script.pickNothing()
		play(Prince)
		cleanUp()
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `a card Prince plays can't move itself, so Mining Village isn't offered its trash`() {
		repeat(10) { game.put(alice.deck, Copper) }
		val miningVillage = game.put(alice.hand, MiningVillage).single()
		alice.script.pick(MiningVillage)
		play(Prince)
		val next = nextTurn()
		assertEquals(5 + 1, alice.hand.size)
		assertEquals(1 + 2, next.actions)
		assertTrue(onPrince(miningVillage))
	}

	@Test
	fun `Throne Room and Prince set aside two cards, each played every turn`() {
		repeat(15) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Prince, Smithy, Village)
		alice.script.pick(Prince)
		alice.script.pick(Smithy)
		alice.script.pick(Village)
		play(ThroneRoom)
		val next = nextTurn()
		assertEquals(5 + 3 + 1, alice.hand.size)
		assertEquals(1 + 2, next.actions)
		assertEquals(listOf<CardDef>(ThroneRoom, Prince), alice.inPlay.defs(), "Throne Room stays with the Duration it played")
	}

	@Test
	fun `a Prince that a set-aside Throne Room plays at the start of the turn plays both its cards then, and only the first after`() {
		repeat(30) { game.put(alice.deck, Copper) }
		game.put(alice.hand, ThroneRoom)
		alice.script.pick(ThroneRoom)
		play(Prince)
		runBlocking { turn.cleanUp() }
		// Her next hand, drawn in Clean-up, has a Prince, a Smithy and a Village too.
		game.put(alice.hand, Smithy, Village, Prince)
		alice.script.pick(Prince) // the set-aside Throne Room plays this Prince twice
		alice.script.pick(Smithy)
		alice.script.pick(Village)
		val next = game.beginTurn(alice)
		runBlocking { next.startOfTurn() }
		// The replay's ability, its Throne Room never in play, works this turn only ("Later abilities stopping").
		assertEquals(5 + 3 - 3 + 3 + 1, alice.hand.size, "Smithy and Village both played this turn")
		assertEquals(1 + 2, next.actions)
		runBlocking { next.cleanUp() }
		// Her Throne Room is played again, with no Action in hand, so it asks nothing.
		val after = game.beginTurn(alice)
		runBlocking { after.startOfTurn() }
		assertEquals(5 + 3, alice.hand.size, "only Smithy, the first play's, after that turn")
		assertEquals(1, after.actions)
	}
}
