package dominion.cards

import dominion.bots.HeuristicBot
import dominion.game.AmountChoice
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.Cost
import dominion.game.DebtPayment
import dominion.game.GameEvent
import dominion.game.Option
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.chosen
import dominion.game.defs
import dominion.game.exactly
import dominion.game.lessThan
import dominion.game.put
import dominion.game.script
import dominion.game.upTo
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Debt (Empires): costs with Debt in them, compared part by part; taking Debt by buying such a
 * card; not buying anything while you have Debt; and paying it off with $ at any time on your own
 * turn (2024 rule), at any question or at the questions the engine asks for it. Alice plays on
 * her turn; the Empires cards themselves are in [EmpiresTest].
 *
 * Rules: Debt (§ Empires), and Engineer's and Capital's Card Reference entries.
 */
class DebtTest : CardTest(players = 3, kingdom = listOf(Engineer, CityQuarter, Remodel, Bridge, Workshop, Militia, Village, Smithy)) {

	private fun Player.takesDebt(count: Int) = PlayerScope(game, this).plusDebt(count)

	/** Alice's Buy phase with $[coins] and [buys] Buys, and no Treasures in hand: her script says what she buys. */
	private fun buyPhase(coins: Int, buys: Int = 1) = runBlocking {
		turn.record.coins = coins
		turn.record.buys = buys
		turn.buyPhase()
	}

	// ---- Costs ----

	@Test
	fun `a cost with Debt is compared part by part, so $5 or less allows no Debt`() {
		val engineer = game.costOf(Engineer)
		assertEquals(Cost(0, debt = 4), engineer)
		assertFalse(upTo(5).allows(engineer), "4 Debt is more than none")
		assertTrue(upTo(Cost(2, debt = 4)).allows(engineer))
		assertTrue(exactly(Cost(0, debt = 8)).allows(game.costOf(CityQuarter)))
		assertTrue(lessThan(Cost(0, debt = 8)).allows(engineer))
		assertTrue(lessThan(engineer).allows(game.costOf(Copper)), "the same \$ and less Debt")
		assertFalse(lessThan(engineer).allows(game.costOf(Silver)), "more \$ but less Debt: neither costs less")
		assertFalse(lessThan(game.costOf(Silver)).allows(engineer))
	}

	@Test
	fun `Workshop can't gain a card with Debt in its cost`() {
		alice.script.pick(Silver)
		play(Workshop)
		val offered = alice.script.cardChoices.single().options.defs()
		assertTrue(Silver in offered)
		assertFalse(Engineer in offered)
	}

	@Test
	fun `Remodel keeps the Debt in its limit, so trashing Engineer gains a card up to $2 and 4 Debt`() {
		game.put(alice.hand, Engineer)
		alice.script.pick(Engineer)
		alice.script.pick(Engineer)
		play(Remodel)
		val offered = alice.script.cardChoices.last().options.defs()
		assertTrue(Engineer in offered && Estate in offered)
		assertFalse(Silver in offered, "\$3")
		assertFalse(CityQuarter in offered, "8 Debt")
		assertEquals(listOf<dominion.game.CardDef>(Engineer), alice.discard.defs())
	}

	@Test
	fun `Bridge lowers only the $ of a cost, not its Debt`() {
		play(Bridge)
		assertEquals(Cost(0, debt = 4), game.costOf(Engineer))
		assertEquals(Cost(2), game.costOf(Silver))
	}

	// ---- Taking it, and buying ----

	@Test
	fun `buying a card with Debt in its cost takes the Debt and none of the $`() {
		alice.script.pick(Engineer)
		buyPhase(coins = 3)
		assertTrue(Engineer in alice.discard.defs())
		assertEquals(4, alice.debt)
		assertEquals(3, turn.coins)
		assertTrue(game.log.any { it is GameEvent.DebtTaken && it.amount == 4 && it.total == 4 })
	}

	@Test
	fun `with Debt, Alice is asked to pay it off before she buys, and can buy with the $ left`() {
		alice.takesDebt(2)
		alice.script.option("2")
		alice.script.pick(Silver)
		buyPhase(coins = 5)
		assertEquals(0, alice.debt)
		assertTrue(Silver in alice.discard.defs())
		assertEquals(0, turn.coins)
		assertTrue(game.log.any { it is GameEvent.DebtPaidOff && it.amount == 2 && it.left == 0 })
	}

	@Test
	fun `while she still has Debt she can't buy anything, so she isn't asked`() {
		alice.takesDebt(3)
		alice.script.option("2") // all her $
		buyPhase(coins = 2)
		assertEquals(1, alice.debt)
		assertEquals(0, turn.coins)
		assertTrue(alice.script.cardChoices.isEmpty(), "no buy question")
	}

	@Test
	fun `she can choose to pay off nothing, and then buys nothing`() {
		alice.takesDebt(1)
		alice.script.option("0")
		buyPhase(coins = 4)
		assertEquals(1, alice.debt)
		assertEquals(4, turn.coins)
		assertTrue(alice.script.cardChoices.isEmpty())
	}

	@Test
	fun `with Debt and no $ she isn't asked to pay it off`() {
		alice.takesDebt(2)
		buyPhase(coins = 0)
		assertEquals(2, alice.debt)
	}

	// ---- Paying it off at any time on her turn ----

	@Test
	fun `Debt can be paid off instead of answering any question on her turn, which is asked again`() {
		alice.takesDebt(3)
		turn.record.coins = 2
		alice.script.payOffDebt(2) // at Workshop's question
		alice.script.pick(Silver)
		play(Workshop)
		assertEquals(1, alice.debt)
		assertEquals(0, turn.coins)
		assertTrue(Silver in alice.discard.defs())
	}

	@Test
	fun `paying off more Debt than she has, or has $ for, is refused`() {
		alice.takesDebt(1)
		turn.record.coins = 3
		alice.script.payOffDebt(2)
		assertFailsWith<IllegalArgumentException> { play(Workshop) }
		assertEquals(1, alice.debt)

		alice.takesDebt(4)
		alice.script.payOffDebt(4) // she has 5 Debt but only $3
		assertFailsWith<IllegalArgumentException> { play(Workshop) }
		assertEquals(5, alice.debt)
	}

	@Test
	fun `no one can pay off Debt on another player's turn`() {
		bob.takesDebt(2)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Copper)
		bob.script.payOffDebt(1) // when Militia has him discard
		assertFailsWith<IllegalArgumentException> { play(Militia) }
		assertEquals(2, bob.debt)
	}

	@Test
	fun `the last thing in her turn, she may pay off Debt with the $ she has left`() {
		alice.takesDebt(5)
		turn.record.coins = 3
		alice.script.option("3")
		runBlocking { turn.cleanUp() }
		assertEquals(2, alice.debt)
	}

	// ---- Bots ----

	@Test
	fun `the bot pays off all the Debt it can`() = runBlocking {
		alice.takesDebt(5)
		turn.record.coins = 3
		val choice = AmountChoice("Pay off how much Debt?", (0..3).map { Option("$it", DebtPayment(it)) })
		assertEquals(3, HeuristicBot().chooseAmount(game, alice, choice).chosen())
	}

	@Test
	fun `the bot buys a card with Debt in its cost only if it can pay the Debt off at once`() = runBlocking {
		turn.record.coins = 3
		val engineers = game.supply.topCards.filter { it.def == Engineer || it.def == Estate }
		val answer = HeuristicBot().chooseCards(game, alice, CardChoice("Buy a card", Purpose.BUY, engineers, 0, 1))
		assertFalse(Engineer in answer.chosen().defs(), "4 Debt and \$3")
	}
}
