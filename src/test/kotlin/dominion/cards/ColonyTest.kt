package dominion.cards

import dominion.bots.BigMoneyBot
import dominion.bots.BigMoneyBuyRules
import dominion.bots.HeuristicBot
import dominion.bots.BalancedBuyRules
import dominion.cli.decideColonies
import dominion.game.Game
import dominion.game.Seat
import dominion.game.put
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Platinum and Colony: games "with Colonies", how setup decides on them, and how bots value them. */
class ColonyTest {
	private fun game(players: Int = 2, colonies: Boolean = true) =
		Game(List(players) { Seat("P$it", HeuristicBot()) }, kingdom = listOf(Bank), Random(0), usesColonies = colonies)

	private fun emptyPile(game: Game, name: String) {
		val pile = game.supply.pileNamed(name)!!
		for (card in pile.toList()) game.trash(card)
	}

	@Test
	fun `with Colonies the Supply has 12 Platinum, and 8 Colonies with two players or 12 with more`() {
		assertEquals(12, game().supply.pileNamed(Platinum.name)!!.size)
		assertEquals(8, game().supply.pileNamed(Colony.name)!!.size)
		assertEquals(12, game(players = 3).supply.pileNamed(Colony.name)!!.size)
	}

	@Test
	fun `without Colonies there are no such piles`() {
		val game = game(colonies = false)
		assertNull(game.supply.pileNamed(Platinum.name))
		assertNull(game.supply.pileNamed(Colony.name))
	}

	@Test
	fun `the game ends when the Colonies run out, as well as the Provinces`() {
		val game = game()
		assertFalse(game.isOver)
		emptyPile(game, Colony.name)
		assertTrue(game.isOver)
	}

	@Test
	fun `Platinum makes $5 and Colony is worth 10 VP`() {
		val game = scriptedGame(kingdom = listOf(Bank))
		val alice = game.players[0]
		assertEquals(5, game.baseCoinValueOf(Platinum))
		game.put(alice.deck, Colony)
		assertEquals(10, game.score(alice))
	}

	// ---- Setup ----

	private val prosperity = PROSPERITY + PROSPERITY_FIRST_EDITION

	@Test
	fun `a kingdom with no Prosperity cards never has Colonies, and the random numbers aren't touched`() {
		val random = Random(5)
		assertFalse(decideColonies(BASE_SET.take(10), prosperity, random))
		assertEquals(Random(5).nextInt(), random.nextInt())
	}

	@Test
	fun `an all-Prosperity kingdom always has Colonies, and a mixed one sometimes, in proportion`() {
		assertTrue(decideColonies(PROSPERITY.take(10), prosperity, Random(1)))
		val mixed = PROSPERITY.take(3) + BASE_SET.take(7)
		val withColonies = (1..1000).count { decideColonies(mixed, prosperity, Random(it)) }
		assertTrue(withColonies in 230..370, "$withColonies of 1000, expected about 300")
	}

	// ---- Bots ----

	@Test
	fun `bots want Colony most, and Platinum over Gold`() {
		val game = game()
		val bot = game.players[0]
		for (rules in listOf(BalancedBuyRules, BigMoneyBuyRules)) {
			assertTrue(rules.priority(game, bot, Colony) > rules.priority(game, bot, Province), "$rules")
			assertTrue(rules.priority(game, bot, Platinum) > rules.priority(game, bot, Gold), "$rules")
		}
	}

	@Test
	fun `with Colonies an early Province waits for Gold, but not near the end`() {
		val game = game()
		val bot = game.players[0]
		assertTrue(BalancedBuyRules.priority(game, bot, Gold) > BalancedBuyRules.priority(game, bot, Province))
		val colonies = game.supply.pileNamed(Colony.name)!!
		for (card in colonies.toList().drop(3)) game.trash(card) // 3 Colonies left
		assertTrue(BalancedBuyRules.priority(game, bot, Province) > BalancedBuyRules.priority(game, bot, Gold))
	}

	@Test
	fun `without Colonies Province comes first as always`() {
		val game = game(colonies = false)
		val bot = game.players[0]
		assertTrue(BigMoneyBuyRules.priority(game, bot, Province) > BigMoneyBuyRules.priority(game, bot, Gold))
	}

	@Test
	fun `two Big Money bots finish a game with Colonies, and buy some`() = runBlocking {
		val game = Game(listOf(Seat("A", BigMoneyBot()), Seat("B", BigMoneyBot())), kingdom = listOf(Bank), Random(3), usesColonies = true)
		game.playToEnd(turnLimit = 300)
		assertTrue(game.isOver)
		assertTrue(game.players.any { p -> game.cardsOf(p).any { it.def == Colony } })
	}
}
