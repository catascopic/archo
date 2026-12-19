package dominion.game

import dominion.cards.CaravanGuard
import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Militia
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.ThroneRoom
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** How deep each event is in the log's tree ([Game.logDepths]): what happens because of an event is one level under it. */
class LogDepthTest : CardTest(players = 2) {
	/** The depth of each event recorded from [start] on that [keep] picks, in order. */
	private fun depthsOf(start: Int, keep: (GameEvent) -> Boolean): List<Int> =
		(start until game.log.size).filter { keep(game.log[it]) }.map { game.logDepths[it] }

	private fun playedBy(player: Player, card: CardDef) = { event: GameEvent -> event is GameEvent.Played && event.player == player.id && event.card.def == card }

	@Test
	fun `a Reaction to a play and the play's own instructions are both under it, and the Reaction's under the Reaction`() {
		repeat(3) { game.put(bob.deck, Copper) }
		game.put(bob.hand, CaravanGuard, Estate, Estate, Estate, Estate)
		bob.script.response(CaravanGuard) // play it against Militia: it draws a Copper
		bob.script.pick(Estate, Estate) // then down to 3
		val start = game.log.size
		play(Militia)
		assertEquals(listOf(0), depthsOf(start, playedBy(alice, Militia)))
		assertEquals(listOf(1), depthsOf(start, playedBy(bob, CaravanGuard)))
		assertEquals(listOf(2), depthsOf(start) { it is GameEvent.Drew && it.player == bob.id }, "Caravan Guard's draw")
		assertEquals(listOf(1), depthsOf(start) { it is GameEvent.BonusGiven && it.player == alice.id }, "Militia's +$2")
		assertEquals(listOf(1, 1), depthsOf(start) { it is GameEvent.CardMove && it.reason == MoveReason.DISCARD }, "Bob's discards, for Militia")
	}

	@Test
	fun `a card played by another card is under it, and what it does under that`() {
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Smithy)
		alice.script.pick(Smithy)
		val start = game.log.size
		play(ThroneRoom)
		assertEquals(listOf(0), depthsOf(start, playedBy(alice, ThroneRoom)))
		assertEquals(listOf(1, 1), depthsOf(start, playedBy(alice, Smithy)), "played twice")
		assertEquals(listOf(2, 2), depthsOf(start) { it is GameEvent.Drew })
	}

	@Test
	fun `a bought card's gain is under the buy, and the next play is at the top again`() {
		game.put(alice.hand, Gold)
		alice.script.pick(Gold) // play it
		alice.script.pick(Silver) // buy a Silver
		val start = game.log.size
		runBlocking { turn.buyPhase() }
		assertEquals(listOf(0), depthsOf(start, playedBy(alice, Gold)))
		assertEquals(listOf(0), depthsOf(start) { it is GameEvent.Bought })
		assertEquals(listOf(1), depthsOf(start) { it is GameEvent.CardMove && it.reason == MoveReason.GAIN })
	}
}
