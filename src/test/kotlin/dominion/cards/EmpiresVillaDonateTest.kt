package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.Phase
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Villa, which goes back to the Action phase when gained in the Buy phase (Empires, round 6).
 * Most tests play Alice's whole turn, since the point is which phases come after which.
 *
 * Rules: Villa; Cavalry 3–6, 9–11 (which Villa works like); Treasury.
 */
class VillaTest : CardTest(players = 2, kingdom = listOf(Villa, Treasury, Market, Workshop, Watchtower, Smithy)) {
	private fun takeTurn() = runBlocking { turn.take() }

	/** The phases Alice's turn went through, in order, with "back to ACTION" for a return. */
	private fun phases(): List<String> = game.log.filterIsInstance<GameEvent.PhaseStarted>()
		.map { if (it.returning) "back to ${it.phase}" else "${it.phase}" }

	@Test
	fun `buying a Villa puts it in hand and goes back to the Action phase, to play it, and then a second Buy phase`() {
		game.put(alice.hand, Gold, Copper)
		alice.script.pick(Gold, Copper) // $4
		alice.script.pick(Villa) // bought with the only Buy
		alice.script.pick(Villa) // back in the Action phase: play it, with the Action it gave
		alice.script.pick(Copper) // its +1 Buy and +$1 buy a Copper
		takeTurn()
		assertEquals(listOf("ACTION", "BUY", "back to ACTION", "BUY", "CLEAN_UP"), phases())
		assertEquals(listOf<CardDef>(Villa, Copper), turn.gainedBy(alice).defs())
	}

	@Test
	fun `gained in the Action phase, a Villa goes into the hand with +1 Action, and the phase stays`() {
		turn.record.phase = Phase.ACTION
		alice.script.pick(Villa)
		play(Workshop)
		assertEquals(listOf<CardDef>(Villa), alice.hand.defs())
		assertEquals(2, turn.actions)
		assertEquals(Phase.ACTION, turn.phase)
	}

	@Test
	fun `gained on someone else's turn, a Villa goes into that player's hand, and nothing else happens`() {
		turn.record.phase = Phase.BUY
		runBlocking { bob.gains(Villa) }
		assertEquals(listOf<CardDef>(Villa), bob.hand.defs())
		assertEquals(1, turn.actions)
		assertEquals(Phase.BUY, turn.phase)
	}

	@Test
	fun `moved first by Watchtower, a Villa stays on the deck, but still gives +1 Action and goes back to the Action phase`() {
		turn.record.phase = Phase.BUY
		game.put(alice.hand, Watchtower)
		alice.script.response(Watchtower) // both want to resolve: Watchtower first
		alice.script.no() // onto the deck
		runBlocking { alice.gains(Villa) }
		assertEquals(listOf<CardDef>(Villa), alice.deck.defs())
		assertEquals(2, turn.actions)
		assertEquals(Phase.ACTION, turn.phase)
	}

	@Test
	fun `end-of-Buy-phase abilities happen at the end of each Buy phase, and "in it" means that one`() {
		game.put(alice.hand, Treasury, Market, Gold, Gold)
		alice.script.pick(Treasury) // +1 Action, +$1
		alice.script.pick(Market) // +1 Action, +1 Buy, +$1
		alice.script.pick(Gold, Gold) // $8, 2 Buys
		alice.script.pick(Estate) // a Victory card in this Buy phase: Treasury isn't offered at its end
		alice.script.pick(Villa) // back to the Action phase, $2 left
		alice.script.pick(Villa) // +1 Buy, +$1
		alice.script.pick(Silver) // no Victory card in this Buy phase...
		alice.script.yes() // ...so Treasury may go onto the deck at its end
		takeTurn()
		val treasuryWent = game.log.filterIsInstance<GameEvent.Moved>().filter { it.card.def == Treasury }.map { it.to }
		assertTrue(alice.deck in treasuryWent, "onto the deck (and Clean-up drew it again)")
	}
}

/** Start-of-Buy-phase abilities happen again in the Buy phase after a Villa's return. Rules: Cavalry 4. */
class VillaArenaTest : CardTest(players = 2, kingdom = listOf(Villa, Smithy), landmarks = listOf(Arena)) {
	@Test
	fun `Arena asks at the start of each Buy phase`() {
		game.put(alice.hand, Gold, Gold, Smithy)
		alice.script.pickNothing() // don't play the Smithy
		alice.script.pickNothing() // Arena: discard nothing
		alice.script.pick(Gold, Gold)
		alice.script.pick(Villa) // $2 left, back to the Action phase
		alice.script.pick(Villa) // $3
		alice.script.pickNothing() // still don't play the Smithy
		alice.script.pick(Smithy) // Arena again: discard it for 2 VP
		alice.script.pickNothing() // buy nothing more
		runBlocking { turn.take() }
		assertEquals(2, alice.vpTokens)
	}
}

/**
 * Donate (its current version): at the start of the turn after it's bought, before any other
 * start-of-turn ability. Rules: Donate.
 */
class DonateTest : CardTest(players = 2, kingdom = listOf(Caravan), events = listOf(Donate)) {
	@Test
	fun `Donate puts deck and discard pile into the hand, trashes what's chosen, shuffles the rest in and draws 5, before a Duration's draw`() {
		game.put(alice.discard, Curse)
		game.put(alice.deck, Estate, Estate, Copper, Copper, Copper, Copper, Copper, Copper)
		play(Caravan) // draws a Copper now, and 1 card at the start of the next turn
		alice.script.pickNothing() // keep the Copper: with $ left, Clean-up would offer to pay off Debt
		alice.script.buy(Donate)
		runBlocking {
			turn.buyPhase()
			turn.cleanUp()
		}
		assertEquals(8, alice.debt)
		alice.script.pick(Estate, Estate, Curse) // Donate: trash these, from all 9 of Alice's cards
		val next = game.beginTurn(alice)
		runBlocking { next.startOfTurn() }
		assertEquals(listOf<CardDef>(Curse, Estate, Estate), game.trash.defs().sortedBy { it.name })
		assertEquals(6, alice.hand.size, "Donate's 5, then Caravan's 1: Caravan first would have drawn 1 that Donate put back")
		assertTrue(alice.deck.isEmpty())
	}

	@Test
	fun `Donate can trash nothing`() {
		game.put(alice.deck, Copper, Copper, Copper)
		alice.script.buy(Donate)
		runBlocking {
			turn.buyPhase()
			turn.cleanUp()
		}
		alice.script.pickNothing()
		runBlocking { game.beginTurn(alice).startOfTurn() }
		assertEquals(3, alice.hand.size)
		assertTrue(game.trash.isEmpty())
	}
}

