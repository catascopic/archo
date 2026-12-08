package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.EventFormatter
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.Seat
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Trade Route (Prosperity, 1st edition): its setup puts a token on each Victory Supply pile, and
 * the first gain from each pile moves that token to the shared mat. Alice plays it on her turn.
 */
class TradeRouteTest : CardTest(
	players = 2,
	kingdom = listOf(TradeRoute, Gardens, GreatHall, Lurker, Watchtower, Workshop),
) {
	private fun log() = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }
	private fun tokenOf(card: CardDef) = game.supply.pileNamed(card.name)!!.extensions.get<TradeRoute.Token>()
	private fun hasToken(card: CardDef) = tokenOf(card)?.onPile == true
	private val mat get() = game.extensions.getOrPut(TradeRoute::Mat).tokens

	@Test
	fun `setup puts a token on each Victory Supply pile, Action-Victory ones included`() {
		for (card in listOf(Estate, Duchy, Province, Gardens, GreatHall)) assertTrue(hasToken(card), "$card")
		for (card in listOf(Copper, Curse, Workshop, TradeRoute)) assertFalse(hasToken(card), "$card")
		assertEquals(0, mat)
	}

	@Test
	fun `looking for abilities puts no token on the other piles`() = runBlocking {
		alice.gains(Silver) // a gain's window works out the rule's abilities
		for (card in listOf(Copper, Silver, Curse, Workshop, TradeRoute)) assertNull(tokenOf(card), "$card")
	}

	@Test
	fun `with an empty mat Trade Route gives +1 Buy and $0, and still trashes`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		val buys = turn.buys
		play(TradeRoute)
		assertEquals(buys + 1, turn.buys)
		assertEquals(0, turn.coins)
		assertEquals(listOf<CardDef>(Copper), game.trash.defs())
	}

	@Test
	fun `the first gain from a Victory pile moves its token to the mat, by anyone, once`() = runBlocking {
		alice.gains(Estate)
		assertEquals(1, mat)
		assertFalse(hasToken(Estate))
		assertTrue("  The Trade Route token on the Estate pile moves to the Trade Route mat (1 there now)" in log(), log().toString())
		alice.gains(Estate)
		assertEquals(1, mat, "it's moved only once")
		bob.gains(Duchy)
		assertEquals(2, mat)
	}

	@Test
	fun `Trade Route gives +$1 per token on the mat, counted after trashing`() = runBlocking {
		alice.gains(Estate)
		alice.gains(Province)
		play(TradeRoute) // nothing to trash
		assertEquals(2, turn.coins)
	}

	@Test
	fun `trashing a card from a Victory pile doesn't move its token, nor does gaining it from the trash`() {
		alice.script.option("Trash an Action card from the Supply")
		alice.script.pick(GreatHall)
		play(Lurker)
		assertTrue(hasToken(GreatHall))
		alice.script.option("Gain an Action card from the trash")
		alice.script.pick(GreatHall)
		play(Lurker)
		assertTrue(hasToken(GreatHall))
		assertEquals(0, mat)
	}

	@Test
	fun `the token moves even if Watchtower trashes the gained card first, and Alice picks the order`() = runBlocking {
		game.put(alice.hand, Watchtower)
		alice.script.option("Watchtower")
		alice.script.yes() // trash it
		alice.gains(Estate)
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(1, mat)
	}
}

class TradeRouteBotTest {
	@Test
	fun `bots can play a game with Trade Route, and the mat fills up`() = runBlocking {
		val kingdom = listOf(TradeRoute, Gardens, GreatHall, Smithy, Village, Market, Moat, Cellar, Workshop, Militia)
		val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom, Random(1))
		game.playToEnd(turnLimit = 300)
		assertTrue(game.isOver)
		assertTrue(game.extensions.getOrPut(TradeRoute::Mat).tokens >= 1)
	}
}
