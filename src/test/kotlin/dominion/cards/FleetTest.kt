package dominion.cards

import dominion.cli.winnersOf
import dominion.game.GameEvent
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Fleet: the extra round of turns after the game would end. These play whole turns through
 * [dominion.game.Game.playTurn], as OutpostTest does. Every deck starts empty, so a turn asks only
 * what the test gives its player cards for, and the buy (answered `pickNothing()`).
 *
 * Rules: Fleet's Card Reference entry, and "Game end".
 */
class FleetTest {
	private val game = scriptedGame(players = 3, kingdom = listOf(Outpost, Village), projects = listOf(Fleet))
	private val alice = game.players[0]
	private val bob = game.players[1]
	private val carol = game.players[2]

	@AfterTest
	fun everyScriptedAnswerWasUsed() {
		for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
	}

	private fun playTurn() = runBlocking { game.playTurn() }

	/** Who took each turn so far: "+" for an extra turn, "*" for one in the extra round. */
	private fun turns(): List<String> = game.log.filterIsInstance<GameEvent.TurnStarted>()
		.map { game.player(it.player).name + (if (it.extra) "+" else "") + (if (it.inExtraRound) "*" else "") }

	/** Leaves one Province, and has Alice buy it on her turn, which would end the game. */
	private fun aliceBuysTheLastProvince() {
		val provinces = game.supply.pileNamed(Province.name)!!
		for (card in provinces.toList().drop(1)) game.trash(card)
		game.put(alice.hand, Gold, Gold, Gold)
		alice.script.pick(Gold, Gold, Gold)
		alice.script.pick(Province)
	}

	@Test
	fun `the players with Fleet have one more turn each, from the next player, and then the game is over`() {
		game.placeCube(Fleet, alice)
		game.placeCube(Fleet, carol)
		aliceBuysTheLastProvince()
		carol.script.pickNothing()
		alice.script.pickNothing() // her Golds, drawn again
		alice.script.pickNothing()
		while (!game.isOver) playTurn()
		assertEquals(listOf("Alice", "Carol*", "Alice*"), turns())
		assertEquals(listOf(carol.id, alice.id), game.log.filterIsInstance<GameEvent.ExtraRoundStarted>().single().players)
	}

	@Test
	fun `without Fleet the game ends when it would`() {
		aliceBuysTheLastProvince()
		playTurn()
		assertTrue(game.isOver)
		assertFalse(game.log.any { it is GameEvent.ExtraRoundStarted })
	}

	@Test
	fun `an extra turn already due is taken before the extra round`() {
		game.placeCube(Fleet, carol)
		game.put(alice.hand, Outpost)
		alice.script.pick(Outpost)
		aliceBuysTheLastProvince()
		alice.script.pickNothing() // Outpost's turn: her Golds, maybe
		alice.script.pickNothing()
		carol.script.pickNothing()
		while (!game.isOver) playTurn()
		assertEquals(listOf("Alice", "Alice+", "Carol*"), turns())
	}

	@Test
	fun `an extra turn set up in the extra round's last turn isn't taken`() {
		game.placeCube(Fleet, carol)
		aliceBuysTheLastProvince()
		game.put(carol.hand, Outpost)
		carol.script.pick(Outpost)
		carol.script.pickNothing()
		while (!game.isOver) playTurn()
		assertEquals(listOf("Alice", "Carol*"), turns())
		assertEquals(listOf(Outpost), carol.inPlay.defs() + carol.discard.defs())
	}

	@Test
	fun `turns in the extra round don't count for ties`() {
		game.placeCube(Fleet, carol)
		for (player in game.players) player.script.pickNothing()
		repeat(3) { playTurn() }
		aliceBuysTheLastProvince()
		carol.script.pickNothing()
		while (!game.isOver) playTurn()
		assertEquals(listOf("Alice", "Bob", "Carol", "Alice", "Carol*"), turns())
		// With Alice's Province gone, all have 0 VP. Bob and Carol took one regular turn each, Alice two.
		for (card in game.cardsOf(alice)) game.trash(card)
		assertEquals(listOf(bob, carol), winnersOf(game))
	}
}
