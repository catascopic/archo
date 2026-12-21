package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Villagers: taking them, spending them for +1 Action at any question in your own Action phase,
 * and the Action phase going on while there are Villagers, spending one for each Action played
 * with none left. Alice plays on her turn.
 *
 * Rules: Coffers and Villagers (§ IV); Snowy Village 3; Possession 8.
 */
class VillagersTest : CardTest(players = 3) {

	private fun Player.takesVillagers(count: Int) = PlayerScope(game, this).plusVillagers(count)

	// ---- Spending them at a question ----

	@Test
	fun `Villagers can be spent at any question in your Action phase, for +1 Action each, and the question is asked again`() {
		alice.takesVillagers(3)
		game.put(alice.hand, Estate)
		alice.script.spendVillagers(2) // at Cellar's question
		alice.script.pickNothing() // which is asked again
		play(Cellar)
		assertEquals(1 + 1 + 2, turn.actions, "the turn's 1, Cellar's +1 and 2 Villagers")
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `Villagers can't be spent in the Buy phase`() {
		alice.takesVillagers(1)
		game.put(alice.hand, Copper)
		alice.script.spendVillagers(1) // when asked to play Treasures
		assertFailsWith<IllegalArgumentException> { runBlocking { turn.buyPhase() } }
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `no one can spend Villagers on another player's turn`() {
		bob.takesVillagers(1)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Copper)
		bob.script.spendVillagers(1) // when Militia has him discard
		assertFailsWith<IllegalArgumentException> { play(Militia) }
		assertEquals(1, bob.villagers)
	}

	@Test
	fun `spending more Villagers than you have is refused`() {
		alice.takesVillagers(1)
		game.put(alice.hand, Estate)
		alice.script.spendVillagers(2)
		assertFailsWith<IllegalArgumentException> { play(Cellar) }
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `the log shows Villagers taken and spent`() {
		alice.takesVillagers(2)
		alice.script.spendVillagers(2)
		alice.script.pickNothing()
		game.put(alice.hand, Estate)
		play(Cellar)
		assertContains(game.log, GameEvent.VillagersTaken(alice.id, 2, 2))
		assertContains(game.log, GameEvent.VillagersSpent(alice.id, 2, 0))
	}

	// ---- The Action phase ----

	@Test
	fun `out of Actions, the Action phase goes on while there are Villagers, each Action played spending one`() {
		alice.takesVillagers(2)
		game.put(alice.hand, Smithy, Moat, Moat)
		alice.script.pick(Smithy) // with the turn's Action
		alice.script.pick(Moat) // a Villager
		alice.script.pick(Moat) // the other
		runBlocking { turn.actionPhase() }
		assertEquals(listOf<CardDef>(Smithy, Moat, Moat), alice.inPlay.defs())
		assertEquals(0, alice.villagers)
		assertEquals(0, turn.actions)
		assertEquals(2, game.log.count { it is GameEvent.VillagersSpent }, "one at a time, as each is played")
	}

	@Test
	fun `a Villager is spent only for an Action played with none left`() {
		alice.takesVillagers(1)
		game.put(alice.hand, Village, Smithy)
		alice.script.pick(Village)
		alice.script.pick(Smithy) // with one of Village's Actions
		runBlocking { turn.actionPhase() }
		assertEquals(1, alice.villagers)
		assertEquals(1, turn.actions)
	}

	@Test
	fun `stopping with Villagers left keeps them`() {
		alice.takesVillagers(1)
		game.put(alice.hand, Smithy, Moat)
		alice.script.pick(Smithy)
		alice.script.pickNothing() // asked with no Actions left, plays nothing
		runBlocking { turn.actionPhase() }
		assertEquals(1, alice.villagers)
		assertEquals(listOf<CardDef>(Moat), alice.hand.defs())
	}

	@Test
	fun `with no Action card in hand, Villagers don't make the Action phase ask anything`() {
		alice.takesVillagers(2)
		turn.record.actions = 0
		game.put(alice.hand, Copper, Estate)
		runBlocking { turn.actionPhase() }
		assertTrue(alice.script.cardChoices.isEmpty())
		assertEquals(2, alice.villagers)
	}

	@Test
	fun `after Snowy Village a Villager gives no Action, so the Action phase doesn't go on for them`() {
		play(SnowyVillage)
		turn.record.actions = 0
		alice.takesVillagers(2)
		game.put(alice.hand, Smithy)
		runBlocking { turn.actionPhase() }
		assertTrue(alice.script.cardChoices.isEmpty(), "nothing could pay for the Smithy")
		assertEquals(2, alice.villagers)
	}

	@Test
	fun `after Snowy Village, Villagers can still be spent, for nothing`() {
		alice.takesVillagers(1)
		game.put(alice.hand, Estate)
		play(SnowyVillage) // +4 Actions, then no more
		alice.script.spendVillagers(1)
		alice.script.pickNothing()
		play(Cellar)
		assertEquals(1 + 4, turn.actions, "the turn's 1 and Snowy Village's 4; Cellar's and the Villager's ignored")
		assertEquals(0, alice.villagers)
	}
}

/**
 * Villagers under Possession: the possessing player spends the possessed player's, never their own
 * (Possession 8), and the Action phase goes on for the possessed player's Villagers.
 */
class VillagersPossessionTest {
	private val game = scriptedGame(players = 2, kingdom = listOf(Possession))
	private val alice = game.players[0]
	private val bob = game.players[1]

	init {
		repeat(20) { game.put(alice.deck, Copper) }
		repeat(20) { game.put(bob.deck, Copper) }
	}

	@AfterTest
	fun everyScriptedAnswerWasUsed() {
		for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
	}

	@Test
	fun `on the possessed turn, an Action played with none left spends Bob's Villager, not Alice's`() {
		PlayerScope(game, alice).plusVillagers(1)
		PlayerScope(game, bob).plusVillagers(1)
		game.put(alice.hand, Possession)
		alice.script.pick(Possession) // her own turn: her Villager is left, with no Action to play
		alice.script.pickNothing() // and buys nothing
		game.put(bob.hand, Moat, Moat)
		alice.script.pick(Moat) // Bob's possessed turn: with his Action
		alice.script.pick(Moat) // with his Villager
		alice.script.pickNothing() // plays none of his Treasures
		alice.script.pickNothing() // buys nothing

		runBlocking { game.playTurn() }

		assertEquals(0, bob.villagers)
		assertEquals(1, alice.villagers)
	}
}
