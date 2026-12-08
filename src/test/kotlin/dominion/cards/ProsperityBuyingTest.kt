package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The cards with abilities on buying: the 1st edition's Talisman and Goons (when you buy a card,
 * while in play), and Hoard (when you gain a Victory card you bought). Alice plays them and then
 * buys in her Buy phase; Bob and Carol are the others.
 */
class ProsperityBuyingTest : CardTest(
	players = 3,
	kingdom = listOf(Talisman, Goons, Hoard, Embargo, Bridge, ThroneRoom, Tiara, Laboratory, Watchtower, Moat),
) {
	/** Alice's Buy phase, with nothing in hand: she buys [buys] in order, then stops. */
	private fun buy(vararg buys: CardDef) = runBlocking {
		for (card in buys) alice.script.pick(card)
		if (turn.buys > buys.size) alice.script.pickNothing()
		turn.buyPhase()
	}

	private fun gold(n: Int) = repeat(n) { play(Gold) }

	// ---- Talisman ----

	@Test
	fun `Talisman gains a copy of a non-Victory card costing up to $4 that's bought, first`() {
		play(Talisman)
		gold(1)
		buy(Silver)
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs())
		val gains = game.events.filterIsInstance<GameEvent.Moved>().filter { it.reason == MoveReason.GAIN }
		assertEquals(2, gains.size)
	}

	@Test
	fun `Talisman doesn't copy a Victory card, a card costing more than $4, or a gain that isn't a buy`() = runBlocking {
		play(Talisman)
		play(Bridge) // +1 Buy
		gold(2)
		buy(Estate, Gold)
		assertEquals(listOf<CardDef>(Estate, Gold), alice.discard.defs())
		alice.gains(Silver)
		assertEquals(listOf<CardDef>(Estate, Gold, Silver), alice.discard.defs())
	}

	@Test
	fun `Talisman goes by the cost when bought, so Bridge brings a $5 card down to it`() {
		play(Talisman)
		play(Bridge)
		gold(1)
		buy(Laboratory)
		assertEquals(listOf<CardDef>(Laboratory, Laboratory), alice.discard.defs())
	}

	@Test
	fun `each Talisman in play gains a copy, and a copy can take the last card`() {
		val silvers = game.supply.pileNamed(Silver.name)!!
		for (c in silvers.toList().drop(2)) game.trash(c) // two Silvers left
		play(Talisman)
		play(Talisman)
		gold(1)
		buy(Silver)
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs(), "the copies took both; the buy gained nothing")
		assertTrue(silvers.isEmpty())
	}

	@Test
	fun `a Talisman in hand does nothing`() {
		game.put(alice.hand, Talisman)
		alice.script.pickNothing() // play no Treasures
		gold(1)
		buy(Silver)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	@Test
	fun `with an Embargo token too, Alice chooses the order`() {
		game.supply.pileNamed(Silver.name)!!.extensions.getOrPut(Embargo::Tokens).count = 1
		play(Talisman)
		gold(1)
		alice.script.pick(Silver)
		alice.script.option("Embargo token on Silver") // its Curse first, then Talisman's Silver
		runBlocking { turn.buyPhase() }
		assertEquals(listOf<CardDef>(Curse, Silver, Silver), alice.discard.defs())
	}

	@Test
	fun `several Embargo tokens resolve without asking`() {
		game.supply.pileNamed(Silver.name)!!.extensions.getOrPut(Embargo::Tokens).count = 2
		gold(1)
		buy(Silver)
		assertEquals(listOf<CardDef>(Curse, Curse, Silver), alice.discard.defs())
	}

	// ---- Goons ----

	@Test
	fun `Goons gives +1 Buy and +$2, and the others discard down to 3`() {
		game.put(bob.hand, Copper, Copper, Estate, Estate, Silver)
		bob.script.pick(Estate, Estate)
		val buys = turn.buys
		play(Goons)
		assertEquals(buys + 1, turn.buys)
		assertEquals(2, turn.coins)
		assertEquals(3, bob.hand.size)
	}

	@Test
	fun `while Goons is in play, +1 VP for each card bought, but not for other gains`() = runBlocking {
		play(Goons)
		buy(Copper, Copper)
		assertEquals(2, alice.vpTokens)
		alice.gains(Silver)
		assertEquals(2, alice.vpTokens)
	}

	@Test
	fun `Throne Room + Goons is still one Goons in play, so +1 VP per buy`() {
		game.put(alice.hand, Goons)
		alice.script.pick(Goons)
		play(ThroneRoom)
		buy(Copper)
		assertEquals(1, alice.vpTokens)
	}

	@Test
	fun `two Goons give +2 VP per buy`() {
		play(Goons)
		play(Goons)
		buy(Copper) // not asked which Goons goes first: it can't matter
		assertEquals(2, alice.vpTokens)
	}

	// ---- Hoard ----

	@Test
	fun `Hoard makes $2 and gains a Gold when Alice buys a Victory card`() {
		play(Hoard)
		assertEquals(2, turn.coins)
		buy(Estate)
		assertEquals(listOf<CardDef>(Estate, Gold), alice.discard.defs())
	}

	@Test
	fun `Hoard gives nothing for a card that isn't a Victory card, or one gained without buying`() = runBlocking {
		play(Hoard)
		buy(Copper)
		alice.gains(Estate)
		assertEquals(listOf<CardDef>(Copper, Estate), alice.discard.defs())
	}

	@Test
	fun `a bought Estate that Watchtower trashes still gets Hoard's Gold`() {
		game.put(alice.hand, Watchtower)
		play(Hoard)
		alice.script.pick(Estate)
		alice.script.pick(Watchtower) // first, of Watchtower and Hoard's ability
		alice.script.yes() // trash it
		alice.script.pickNothing() // don't reveal Watchtower for the Gold
		runBlocking { turn.buyPhase() }
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
	}
}
