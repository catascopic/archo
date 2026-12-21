package dominion.bots

import dominion.cards.Barracks
import dominion.cards.Festival
import dominion.cards.Fleet
import dominion.cards.Market
import dominion.cards.Pageant
import dominion.cards.RENAISSANCE_PROJECTS
import dominion.cards.SinisterPlot
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.ThroneRoom
import dominion.cards.Village
import dominion.game.BuyChoice
import dominion.game.Decider
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Purchase
import dominion.game.Seat
import dominion.game.chosen
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Which Projects the bots buy: the balanced bot buys one early in place of a Silver or Gold; Big Money never does. */
class ProjectBotTest {
	private val game = Game(
		listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
		kingdom = listOf(Village), // nothing at $4, so $4 would buy a Silver
		Random(0),
		projects = listOf(Pageant, SinisterPlot, Barracks),
	)
	private val bot = game.players[0]

	init {
		game.beginTurn(bot)
	}

	/** What [decider] buys with $[coins], offered the Supply's cards it can afford and the Projects. */
	private fun buys(coins: Int, decider: Decider = HeuristicBot()): Purchase? = runBlocking {
		val cards = game.supply.topCards.filter { game.costOf(it.def).let { cost -> cost.coins <= coins && cost.potions == 0 } }
		val projects = game.projects.filter { it.cost.coins <= coins }
		decider.chooseBuy(game, bot, BuyChoice("Buy", cards, emptyList(), projects)).chosen()
	}

	@Test
	fun `the balanced bot buys a Project early instead of a Silver or Gold`() {
		assertEquals(Purchase.OfProject(SinisterPlot), buys(4))
		assertEquals(Purchase.OfProject(Barracks), buys(6))
	}

	@Test
	fun `the balanced bot doesn't buy a weak Project instead of a card`() {
		assertEquals(Silver, (buys(3) as Purchase.OfCard).card.def) // not Pageant
	}

	@Test
	fun `Big Money buys no Projects`() {
		assertNull(buys(6, BigMoneyBot()) as? Purchase.OfProject)
	}

	@Test
	fun `bot games with every Project in them finish, Fleet's extra round included`() {
		for (seed in 0..5) {
			val game = Game(
				listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot()), Seat("C", HeuristicBot())),
				kingdom = listOf(Village, Smithy, Market, Festival, ThroneRoom),
				Random(seed),
				projects = RENAISSANCE_PROJECTS,
			)
			// Fleet for one of them, as the bots buy it only late.
			game.placeCube(Fleet, game.players[seed % 3])
			runBlocking { game.playToEnd(turnLimit = 300) }
			assertTrue(game.isOver, "seed $seed")
			assertTrue(game.log.any { it is GameEvent.ExtraRoundStarted }, "seed $seed")
		}
	}
}
