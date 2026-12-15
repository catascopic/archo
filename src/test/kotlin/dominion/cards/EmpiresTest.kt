package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Event
import dominion.game.GameEvent
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Empires cards and Events so far (round 1: those with Debt in their costs, and Capital).
 * Alice plays them on her turn. How Debt itself works is in [DebtTest].
 *
 * Rules: each card's Card Reference entry.
 */
class EmpiresTest : CardTest(
	players = 3,
	kingdom = listOf(Capital, CityQuarter, Engineer, Overlord, RoyalBlacksmith, Village, Smithy, ThroneRoom, Mint, Market, BandOfMisfits, Caravan),
	events = EMPIRES_EVENTS,
) {
	private fun pileSize(card: CardDef) = game.supply.pileNamed(card.name)!!.size

	private fun emptyPile(card: CardDef) {
		val pile = game.supply.pileNamed(card.name)!!
		while (!pile.isEmpty()) game.trash(pile.top!!)
	}

	/** Alice's Buy phase with $[coins] and [buys] Buys, and no Treasures in hand: her script says what she buys. */
	private fun buyPhase(coins: Int, buys: Int = 1) = runBlocking {
		turn.record.coins = coins
		turn.record.buys = buys
		turn.buyPhase()
	}

	private fun cleanUp() = runBlocking { turn.cleanUp() }

	/** The Events Alice was offered at her last buy question. */
	private fun lastOffered(): List<Event> = alice.script.buyChoices.last().events

	// ---- City Quarter ----

	@Test
	fun `City Quarter gives +2 Actions and draws a card per Action card in the hand it reveals`() {
		game.put(alice.hand, Village, Smithy, Copper)
		game.put(alice.deck, Gold, Gold, Gold)
		play(CityQuarter)
		assertEquals(3, turn.actions, "the test plays it without spending an Action")
		assertEquals(5, alice.hand.size, "two Actions: two cards")
		assertTrue(game.log.any { it is GameEvent.Revealed && it.wholeHand })
	}

	@Test
	fun `City Quarter with no Actions in hand draws nothing`() {
		game.put(alice.hand, Copper, Estate)
		game.put(alice.deck, Gold)
		play(CityQuarter)
		assertEquals(2, alice.hand.size)
	}

	// ---- Engineer ----

	@Test
	fun `Engineer gains a card costing up to $4, then may trash itself to gain another`() {
		alice.script.pick(Silver)
		alice.script.yes()
		alice.script.pick(Village)
		play(Engineer)
		assertEquals(listOf<CardDef>(Silver, Village), alice.discard.defs())
		assertEquals(listOf<CardDef>(Engineer), game.trash.defs())
	}

	@Test
	fun `Engineer kept gains only the one card`() {
		alice.script.pick(Silver)
		alice.script.no()
		play(Engineer)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
		assertEquals(listOf<CardDef>(Engineer), alice.inPlay.defs())
	}

	@Test
	fun `Engineer played twice can be trashed only by the first play, but each play gains`() {
		game.put(alice.hand, Engineer)
		alice.script.pick(Engineer) // for Throne Room
		alice.script.pick(Silver)
		alice.script.yes()
		alice.script.pick(Village)
		alice.script.pick(Silver) // the second play: no question about trashing
		play(ThroneRoom)
		assertEquals(listOf<CardDef>(Silver, Village, Silver), alice.discard.defs())
		assertEquals(listOf<CardDef>(Engineer), game.trash.defs())
	}

	@Test
	fun `Engineer can't gain a card with Debt in its cost, or one costing over $4`() {
		alice.script.pick(Silver)
		alice.script.no()
		play(Engineer)
		val offered = alice.script.cardChoices.first().options.defs()
		assertTrue(Village in offered && Silver in offered)
		assertFalse(Engineer in offered || CityQuarter in offered || Market in offered)
	}

	// ---- Royal Blacksmith ----

	@Test
	fun `Royal Blacksmith draws 5 cards, then discards the Coppers in hand, drawn or not`() {
		game.put(alice.hand, Copper)
		game.put(alice.deck, Estate, Copper, Silver, Copper, Gold, Province)
		play(RoyalBlacksmith)
		assertEquals(setOf<CardDef>(Province, Gold, Silver), alice.hand.defs().toSet())
		assertEquals(listOf<CardDef>(Copper, Copper, Copper), alice.discard.defs())
		assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
	}

	// ---- Overlord ----

	@Test
	fun `Overlord plays an Action from the Supply, which stays on its pile`() {
		game.put(alice.deck, Copper)
		val villages = pileSize(Village)
		alice.script.pick(Village)
		play(Overlord)
		assertEquals(1, alice.hand.size)
		assertEquals(3, turn.actions, "Village's +2 Actions")
		assertEquals(villages, pileSize(Village))
		assertEquals(listOf<CardDef>(Overlord), alice.inPlay.defs())
	}

	@Test
	fun `Overlord offers Actions costing up to $5 with no Debt, other than Commands and Durations`() {
		alice.script.pick(Market)
		play(Overlord)
		val offered = alice.script.cardChoices.first().options.defs()
		assertTrue(Market in offered && Village in offered && ThroneRoom in offered)
		assertFalse(Engineer in offered, "4 Debt")
		assertFalse(Overlord in offered || BandOfMisfits in offered, "Commands")
		assertFalse(Caravan in offered, "a Duration")
	}

	// ---- Capital ----

	@Test
	fun `Capital gives $6 and +1 Buy, then 6 Debt when it's discarded from play, which the $ left can pay off`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper) // for Clean-up to draw
		play(Capital)
		assertEquals(6, turn.coins)
		assertEquals(2, turn.buys)
		turn.record.coins = 4
		alice.script.option("4")
		cleanUp()
		assertTrue(Capital in alice.discard.defs())
		assertTrue(game.log.any { it is GameEvent.DebtTaken && it.amount == 6 })
		assertEquals(2, alice.debt)
	}

	@Test
	fun `Capital's Debt with no $ left stays, and she isn't asked`() {
		play(Capital)
		turn.record.coins = 0
		cleanUp()
		assertEquals(6, alice.debt)
	}

	@Test
	fun `Capital that leaves play before Clean-up gives no Debt`() {
		play(Capital)
		alice.script.pick(Mint) // gaining Mint trashes the Treasures in play
		alice.script.pickNothing()
		runBlocking { turn.buyPhase() }
		cleanUp()
		assertTrue(Capital in game.trash.defs())
		assertEquals(0, alice.debt)
	}

	// ---- Events ----

	@Test
	fun `Wedding costs $4 and 3 Debt, and gives +1 VP and a Gold`() {
		alice.script.buy(Wedding)
		buyPhase(coins = 4)
		assertEquals(1, alice.vpTokens)
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
		assertEquals(3, alice.debt)
		assertEquals(0, turn.coins)
	}

	@Test
	fun `Wedding gives the VP even with no Gold left`() {
		emptyPile(Gold)
		alice.script.buy(Wedding)
		buyPhase(coins = 4)
		assertEquals(1, alice.vpTokens)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Events with only Debt in their costs can be bought with no $, but Wedding needs its $4`() {
		alice.script.pickNothing()
		buyPhase(coins = 3)
		assertEquals(listOf<Event>(Annex, Triumph), lastOffered())
	}

	@Test
	fun `after buying an Event with Debt, nothing more can be bought until it's paid off`() {
		alice.script.buy(Wedding)
		buyPhase(coins = 4, buys = 2)
		assertEquals(1, alice.script.buyChoices.size)
		assertEquals(1, turn.buys)
	}

	@Test
	fun `Triumph gains an Estate and gives +1 VP per card gained this turn, the Estate included`() {
		runBlocking { alice.gains(Silver) }
		alice.script.buy(Triumph)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Silver, Estate), alice.discard.defs())
		assertEquals(2, alice.vpTokens)
		assertEquals(5, alice.debt)
	}

	@Test
	fun `Triumph with no Estate to gain gives no VP`() {
		runBlocking { alice.gains(Silver) }
		emptyPile(Estate)
		alice.script.buy(Triumph)
		buyPhase(coins = 0)
		assertEquals(0, alice.vpTokens)
		assertEquals(5, alice.debt)
	}

	@Test
	fun `Annex leaves up to 5 chosen cards in the discard pile, shuffles the rest into the deck, and gains a Duchy`() {
		game.put(alice.discard, Copper, Copper, Estate, Estate, Silver, Gold, Curse)
		game.put(alice.deck, Province)
		alice.script.buy(Annex)
		alice.script.pick(Estate, Estate, Curse)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Estate, Estate, Curse, Duchy), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Copper, Gold, Province, Silver), alice.deck.defs().sortedBy { it.name })
		assertEquals(8, alice.debt)
	}

	@Test
	fun `Annex leaving none shuffles every card in, even with 5 or fewer in the discard pile`() {
		game.put(alice.discard, Copper, Estate)
		alice.script.buy(Annex)
		alice.script.pickNothing()
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Copper, Estate), alice.deck.defs().sortedBy { it.name })
		assertEquals(listOf<CardDef>(Duchy), alice.discard.defs())
	}

	@Test
	fun `Annex with an empty discard pile still shuffles the deck and gains the Duchy`() {
		game.put(alice.deck, Copper, Estate)
		alice.script.buy(Annex)
		buyPhase(coins = 0)
		assertTrue(game.log.any { it is GameEvent.Shuffled })
		assertEquals(listOf<CardDef>(Duchy), alice.discard.defs())
	}
}
