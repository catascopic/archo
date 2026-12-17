package dominion.game

import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Smithy
import dominion.cards.Talisman
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The `give` cheat, for testing ([Answer.Give]): instead of answering a question, a player puts
 * the top card of a pile into someone's hand, and the question is asked again.
 */
class CheatTest : CardTest(players = 2, kingdom = listOf(Smithy, Talisman)) {
	private fun topOf(name: String) = checkNotNull(game.supply.pileNamed(name)?.top)

	@Test
	fun `a given card goes from its pile into the hand, and the question is asked again, offering it`() {
		turn.record.coins = 0
		val gold = topOf("Gold")
		val goldsBefore = game.supply.pileNamed("Gold")!!.size
		game.put(alice.hand, Copper)
		alice.script.give(alice, alice, gold) // at "Play Treasures"
		alice.script.pick(Copper, Gold) // asked again, the Gold is among them
		alice.script.pickNothing() // buy nothing
		runBlocking { turn.buyPhase() }
		assertEquals(4, turn.coins)
		assertEquals(goldsBefore - 1, game.supply.pileNamed("Gold")!!.size)
	}

	@Test
	fun `it isn't a gain, so nothing happens on gaining it, and it's logged as a cheat`() {
		game.put(alice.inPlay, Talisman) // on gaining a non-Victory card costing $4 or less, gain another
		val smithy = topOf("Smithy")
		alice.script.give(alice, bob, smithy) // at the buy, her only question
		alice.script.pickNothing() // which is asked again
		runBlocking { turn.buyPhase() }
		assertTrue(smithy in bob.hand)
		assertEquals(0, game.cardsOf(alice).count { it.def == Smithy }, "Talisman did nothing")
		assertTrue(game.log.none { it is GameEvent.CardMove && it.reason == MoveReason.GAIN })
		assertTrue(GameEvent.Given(alice.id, bob.id, Smithy) in game.log, "in everyone's log, whoever it was given to")
	}

	@Test
	fun `a card can be given onto a deck instead, for the next hand`() {
		val gold = topOf("Gold")
		game.put(bob.deck, Copper)
		alice.script.give(alice, bob, gold, onDeck = true)
		alice.script.pickNothing()
		runBlocking { turn.buyPhase() }
		assertEquals(gold, bob.deck.top)
		assertTrue(GameEvent.Given(alice.id, bob.id, Gold, onDeck = true) in game.log)
	}

	@Test
	fun `ending the game makes it over, as when a pile runs out, and the turn goes on`() {
		assertFalse(game.isOver)
		alice.script.endGame(alice) // at the buy, her only question
		alice.script.pickNothing() // which is asked again
		runBlocking { turn.buyPhase() }
		assertTrue(game.isOver)
		assertTrue(GameEvent.EndedByCheat(alice.id) in game.log, "in everyone's log")
	}

	@Test
	fun `only the top card of a pile can be given`() {
		val estate = game.put(alice.hand, Estate).single()
		alice.script.give(alice, alice, estate)
		assertFailsWith<IllegalArgumentException> { runBlocking { turn.buyPhase() } }
	}
}
