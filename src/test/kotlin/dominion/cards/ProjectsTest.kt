package dominion.cards

import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.Player
import dominion.game.Project
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.scriptedGame
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Renaissance's Projects: buying them (a cube each, two at most) and what each does for its owners.
 *
 * Rules: "Projects" in the Renaissance rules, and each Project's Card Reference entry.
 */
class ProjectsTest : CardTest(
	players = 3,
	kingdom = listOf(Village, Smithy, Chapel, Workshop),
	projects = RENAISSANCE_PROJECTS,
) {
	/** [player] has a cube on [project], as if they'd bought it. */
	private fun owns(project: Project, player: Player = alice) = game.placeCube(project, player)

	/** The abilities at the start of Alice's turn: [turn] is hers and hasn't started yet. */
	private fun startOfTurn() = runBlocking { turn.startOfTurn() }

	/** Alice's Buy phase with $[coins] and [buys] Buys, and no Treasures in hand: her script says what she buys. */
	private fun buyPhase(coins: Int, buys: Int = 1) = runBlocking {
		turn.record.coins = coins
		turn.record.buys = buys
		turn.buyPhase()
	}

	/** Ends Alice's turn and starts [player]'s. */
	private fun turnOf(player: Player): Turn {
		runBlocking { turn.cleanUp() }
		return game.beginTurn(player)
	}

	// ---- Buying ----

	@Test
	fun `buying a Project takes a Buy and its cost, and puts a cube on it`() {
		alice.script.buy(Fair)
		alice.script.pickNothing()
		buyPhase(coins = 5, buys = 2)
		assertEquals(listOf(Fair), game.projectsOf(alice))
		assertEquals(listOf(alice), game.ownersOf(Fair))
		assertEquals(1, turn.coins)
		assertEquals(1, turn.buys)
		assertTrue(game.log.any { it is GameEvent.ProjectBought && it.project == Fair })
	}

	@Test
	fun `a Project is offered only if it can be afforded, and not to one who owns it`() {
		owns(Fair)
		alice.script.pickNothing()
		buyPhase(coins = 4)
		val offered = alice.script.buyChoices.single().projects
		assertFalse(Fair in offered)
		assertTrue(Silos in offered && Cathedral in offered)
		assertFalse(Academy in offered || Canal in offered)
	}

	@Test
	fun `a player can have only 2 Projects`() {
		owns(Fair)
		owns(Barracks)
		alice.script.pickNothing()
		buyPhase(coins = 7)
		assertTrue(alice.script.buyChoices.single().projects.isEmpty())
	}

	@Test
	fun `no Project can be bought with Debt`() {
		alice.debt = 1
		assertFalse(game.canBuy(alice, Cathedral))
	}

	@Test
	fun `several players can own the same Project, each getting its ability`() {
		owns(Barracks)
		owns(Barracks, bob)
		assertEquals(listOf(alice, bob), game.ownersOf(Barracks))
		val bobs = turnOf(bob)
		runBlocking { bobs.startOfTurn() }
		assertEquals(2, bobs.actions)
	}

	// ---- Each Project ----

	@Test
	fun `Cathedral trashes a card from the hand at the start of the turn, not optionally`() {
		owns(Cathedral)
		game.put(alice.hand, Copper, Estate)
		alice.script.pick(Estate)
		startOfTurn()
		assertEquals(listOf(Copper), alice.hand.defs())
		assertEquals(listOf(Estate), game.trash.defs())
	}

	@Test
	fun `City Gate draws a card and then puts one from the hand onto the deck`() {
		owns(CityGate)
		game.put(alice.deck, Gold)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		startOfTurn()
		assertEquals(listOf(Gold), alice.hand.defs())
		assertEquals(listOf(Estate), alice.deck.defs())
	}

	@Test
	fun `Pageant pays $1 for +1 Coffers at the end of the Buy phase`() {
		owns(Pageant)
		alice.script.pickNothing()
		alice.script.yes()
		buyPhase(coins = 2)
		assertEquals(1, alice.coffers)
		assertEquals(1, turn.coins)
	}

	@Test
	fun `Pageant isn't asked with no $ left`() {
		owns(Pageant)
		alice.script.pickNothing()
		buyPhase(coins = 0)
		assertEquals(0, alice.coffers)
	}

	@Test
	fun `Exploration gives +1 Coffers and +1 Villager after a Buy phase with no gains`() {
		owns(Exploration)
		alice.script.pickNothing()
		buyPhase(coins = 3)
		assertEquals(1, alice.coffers)
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `Exploration gives nothing after a Buy phase with a card gained`() {
		owns(Exploration)
		alice.script.pick(Silver)
		buyPhase(coins = 3)
		assertEquals(0, alice.coffers)
		assertEquals(0, alice.villagers)
	}

	@Test
	fun `Exploration counts a Project bought as no gain`() {
		owns(Exploration)
		alice.script.buy(Cathedral)
		buyPhase(coins = 3)
		assertEquals(1, alice.coffers)
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `Fair gives +1 Buy and Barracks +1 Action at the start of the turn`() {
		owns(Fair)
		owns(Barracks)
		alice.script.option("Fair") // which goes first: the rules let the player choose, though here it can't matter
		startOfTurn()
		assertEquals(2, turn.buys)
		assertEquals(2, turn.actions)
	}

	@Test
	fun `Silos discards the Coppers chosen and draws as many`() {
		owns(Silos)
		game.put(alice.deck, Gold, Gold, Gold)
		game.put(alice.hand, Copper, Copper, Copper, Estate)
		alice.script.pick(Copper, Copper)
		startOfTurn()
		assertEquals(listOf(Copper, Estate, Gold, Gold), alice.hand.defs().sortedBy { it.name })
		assertEquals(listOf(Copper, Copper), alice.discard.defs())
	}

	@Test
	fun `Silos may discard no Coppers`() {
		owns(Silos)
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		startOfTurn()
		assertEquals(listOf(Copper), alice.hand.defs())
	}

	@Test
	fun `Sinister Plot keeps each player's tokens, and removing them draws a card each`() {
		owns(SinisterPlot)
		game.put(alice.deck, Silver, Silver, Silver)
		alice.script.option(SinisterPlot.Choice.ADD)
		startOfTurn()
		alice.script.option(SinisterPlot.Choice.ADD)
		startOfTurn()
		assertTrue(alice.hand.isEmpty())
		alice.script.option(SinisterPlot.Choice.REMOVE)
		startOfTurn()
		assertEquals(listOf(Silver, Silver), alice.hand.defs())
		// Her tokens are gone, so removing them again draws nothing.
		alice.script.option(SinisterPlot.Choice.REMOVE)
		startOfTurn()
		assertEquals(2, alice.hand.size)
	}

	@Test
	fun `Academy gives +1 Villager for each Action card gained, on anyone's turn`() = runBlocking {
		owns(Academy)
		alice.gains(Village)
		alice.gains(Silver)
		turnOf(bob)
		alice.gains(Smithy)
		assertEquals(2, alice.villagers)
	}

	@Test
	fun `Guildhall gives +1 Coffers for each Treasure gained`() = runBlocking {
		owns(Guildhall)
		alice.gains(Silver)
		alice.gains(Village)
		assertEquals(1, alice.coffers)
	}

	@Test
	fun `Piazza plays an Action on top of the deck, using no Action`() {
		owns(Piazza)
		game.put(alice.deck, Copper, Smithy)
		startOfTurn()
		assertEquals(listOf(Smithy), alice.inPlay.defs())
		assertEquals(listOf(Copper), alice.hand.defs())
		assertEquals(1, turn.actions)
	}

	@Test
	fun `Piazza leaves a card that isn't an Action on the deck`() {
		owns(Piazza)
		game.put(alice.deck, Copper, Estate)
		startOfTurn()
		assertEquals(listOf(Copper, Estate), alice.deck.defs())
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Road Network draws a card when another player gains a Victory card, but not for its owner's`() = runBlocking {
		owns(RoadNetwork)
		game.put(alice.deck, Gold, Gold)
		bob.gains(Estate)
		bob.gains(Silver)
		alice.gains(Estate)
		assertEquals(listOf(Gold), alice.hand.defs())
	}

	@Test
	fun `Crop Rotation may discard a Victory card for +2 Cards`() {
		owns(CropRotation)
		game.put(alice.deck, Gold, Gold)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		startOfTurn()
		assertEquals(listOf(Gold, Gold), alice.hand.defs())
		assertEquals(listOf(Estate), alice.discard.defs())
	}

	@Test
	fun `Crop Rotation may be declined`() {
		owns(CropRotation)
		game.put(alice.deck, Gold)
		game.put(alice.hand, Estate)
		alice.script.pickNothing()
		startOfTurn()
		assertEquals(listOf(Estate), alice.hand.defs())
	}

	@Test
	fun `Sewers lets you trash a card from hand when you trash one, but not again for its own`() {
		owns(Sewers)
		game.put(alice.hand, Copper, Estate, Curse)
		alice.script.pick(Curse) // Chapel
		alice.script.pick(Estate) // Sewers, for the Curse; nothing more for the Estate
		play(Chapel)
		assertEquals(listOf(Copper), alice.hand.defs())
		assertEquals(listOf(Curse, Estate), game.trash.defs())
	}

	@Test
	fun `Sewers can be declined`() {
		owns(Sewers)
		game.put(alice.hand, Copper, Curse)
		alice.script.pick(Curse)
		alice.script.pickNothing()
		play(Chapel)
		assertEquals(listOf(Copper), alice.hand.defs())
	}

	@Test
	fun `Canal changes no cost when no turn is being played, as after the game`() {
		val between = scriptedGame(projects = listOf(Canal))
		between.placeCube(Canal, between.players[0])
		assertEquals(4, between.costOf(Smithy).coins)
	}

	@Test
	fun `Canal makes cards cost $1 less during its owner's turns only`() {
		owns(Canal)
		assertEquals(3, game.costOf(Smithy).coins)
		assertEquals(5, game.costOf(Gold).coins)
		assertEquals(0, game.costOf(Copper).coins)
		turnOf(bob)
		assertEquals(4, game.costOf(Smithy).coins)
	}

	@Test
	fun `Canal doesn't change a Project's cost`() {
		owns(Canal)
		alice.script.pickNothing()
		buyPhase(coins = 6)
		assertFalse(Canal in alice.script.buyChoices.single().projects) // $7, still
	}
}
