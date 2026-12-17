package dominion.bots

import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Inheritance
import dominion.cards.Laboratory
import dominion.cards.Smithy
import dominion.cards.Village
import dominion.game.CardChoice
import dominion.game.Game
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.chosen
import dominion.game.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import dominion.game.moveEstateToken

/** How the bots choose the card for Inheritance, and play their Estates once they have. */
class InheritanceBotTest {
	private val game = Game(
		listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
		kingdom = listOf(Village, Smithy, Laboratory),
		Random(0),
		events = listOf(Inheritance),
	)
	private val bot = game.players[0]

	init {
		game.beginTurn(bot)
		for (card in bot.hand.toList()) game.trash(card)
	}

	@Test
	fun `the bot sets aside a non-terminal for its Estates`() = runBlocking {
		val choice = CardChoice("Set aside", Purpose.INHERIT, listOf(game.supply.pileNamed("Smithy")!!.top!!, game.supply.pileNamed("Village")!!.top!!), 1, 1)
		assertEquals(Village, HeuristicBot().chooseCards(game, bot, choice).chosen().single().def)
	}

	@Test
	fun `the bot plays an Estate as the card it plays`() = runBlocking {
		val estate = game.put(bot.hand, Estate).single()
		val copper = game.put(bot.hand, Copper).single()
		val play = CardChoice("Play an Action", Purpose.PLAY, listOf(estate), 0, 1)
		assertTrue(game.isPlayable(estate).not(), "no Estate token out yet")

		PlayerScope(game, bot).moveEstateToken(game.supply.pileNamed("Laboratory")!!.top!!)
		assertEquals(listOf(estate), HeuristicBot().chooseCards(game, bot, play).chosen())
		assertTrue(copper in bot.hand)
	}
}
