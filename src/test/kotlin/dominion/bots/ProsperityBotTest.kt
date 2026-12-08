package dominion.bots

import dominion.game.CardDef
import dominion.cards.Anvil
import dominion.cards.Bank
import dominion.cards.Bishop
import dominion.cards.Collection
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Estate
import dominion.cards.Expand
import dominion.cards.Gold
import dominion.cards.Goons
import dominion.cards.GrandMarket
import dominion.cards.Hoard
import dominion.cards.Investment
import dominion.cards.KingsCourt
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.Village
import dominion.game.CardChoice
import dominion.game.Game
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.Turn
import dominion.game.chosen
import dominion.game.defs
import dominion.game.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** How the bots buy and play the Prosperity cards they used to leave alone or misplay. */
class ProsperityBotTest {
	private val game = Game(
		listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
		kingdom = listOf(Anvil, Bishop, Collection, Expand, Goons, GrandMarket, Hoard, Investment, KingsCourt, Bank),
		Random(0),
	)
	private val bot = game.players[0]

	/** The bot's turn, with an empty hand to fill. */
	private fun turn(): Turn {
		val turn = game.beginTurn(bot)
		for (card in bot.hand.toList()) game.trash(card)
		return turn
	}

	private fun priority(card: CardDef) = BalancedBuyRules.priority(game, bot, card)

	// ---- Buying ----

	@Test
	fun `the first of a strong Action beats Gold at $6 and Bank at $7, but not the second`() {
		for (card in listOf(GrandMarket, Goons)) assertTrue(priority(card) > priority(Gold), "$card")
		for (card in listOf(KingsCourt, Expand)) assertTrue(priority(card) > priority(Bank), "$card")
		game.put(bot.deck, GrandMarket)
		assertTrue(priority(GrandMarket) < priority(Gold))
	}

	@Test
	fun `the first Hoard beats Gold, for both rule sets`() {
		assertTrue(priority(Hoard) > priority(Gold))
		assertTrue(BigMoneyBuyRules.priority(game, bot, Hoard) > BigMoneyBuyRules.priority(game, bot, Gold))
		game.put(bot.deck, Hoard)
		assertTrue(priority(Hoard) < priority(Gold))
	}

	@Test
	fun `Investment, Collection and Anvil are bought over Silver`() {
		for (card in listOf(Investment, Collection, Anvil)) assertTrue(priority(card) > priority(Silver), "$card")
	}

	// ---- Anvil ----

	@Test
	fun `Anvil discards a Copper to gain a card`() = runBlocking {
		val turn = turn()
		val anvil = game.put(bot.hand, Anvil, Copper, Silver).first()
		turn.play(anvil)
		assertEquals(listOf<CardDef>(Silver), bot.hand.defs())
		assertEquals(2, bot.discard.size, "the Copper and what it gained")
		assertTrue(Copper in bot.discard.defs())
	}

	@Test
	fun `Anvil keeps a Silver or better, since $2 now is worth more than a $4 card`() = runBlocking {
		val turn = turn()
		val anvil = game.put(bot.hand, Anvil, Silver, Gold).first()
		turn.play(anvil)
		assertEquals(listOf<CardDef>(Silver, Gold), bot.hand.defs())
		assertTrue(bot.discard.isEmpty())
	}

	// ---- Grand Market ----

	@Test
	fun `the bot keeps its Coppers in hand to buy a Grand Market`() = runBlocking {
		game.put(bot.deck, KingsCourt, Expand, Goons) // so nothing else ranks with Grand Market: the $7 buys only a Bank
		val turn = turn()
		game.put(bot.hand, Gold, Gold, Copper)
		turn.buyPhase()
		assertEquals(listOf<CardDef>(Copper), bot.hand.defs())
		assertEquals(listOf<CardDef>(GrandMarket), bot.discard.defs())
	}

	@Test
	fun `but plays them when they buy something better`() = runBlocking {
		val turn = turn()
		game.put(bot.hand, Gold, Gold, Copper, Copper)
		turn.buyPhase()
		assertTrue(bot.hand.isEmpty())
		assertFalse(GrandMarket in bot.discard.defs())
	}

	// ---- Cards that must trash ----

	@Test
	fun `Bishop is played only with junk in hand to trash`() = runBlocking {
		for (card in bot.hand.toList()) game.trash(card)
		val bishop = game.put(bot.hand, Bishop).first()
		val choice = CardChoice("Play an Action", Purpose.PLAY, listOf(bishop), 0, 1)
		game.put(bot.hand, Silver, Gold)
		assertTrue(HeuristicBot().chooseCards(game, bot, choice).chosen().isEmpty(), "it would trash the Silver")
		game.put(bot.hand, Curse)
		assertEquals(listOf(bishop), HeuristicBot().chooseCards(game, bot, choice).chosen())
	}

	@Test
	fun `Investment stays in hand with no junk to trash, and trashes an Estate when there is one`() = runBlocking {
		var turn = turn()
		game.put(bot.hand, Investment, Silver) // two Treasures: too few to cash it in
		turn.buyPhase()
		assertEquals(listOf<CardDef>(Investment), bot.hand.defs())
		assertTrue(game.trash.defs().none { it == Silver }, "${game.trash.defs()}")

		turn = turn()
		val trashedBefore = game.trash.size
		game.put(bot.hand, Investment, Silver, Estate)
		turn.buyPhase()
		assertEquals(listOf<CardDef>(Estate), game.trash.defs().drop(trashedBefore))
	}

	@Test
	fun `bots play whole games with these cards`() = runBlocking<Unit> {
		for (seed in 1..6) {
			val kingdom = listOf(Anvil, Bishop, Collection, Expand, Goons, GrandMarket, Hoard, Investment, Smithy, Village)
			val players = listOf(Seat("A", HeuristicBot()), Seat("B", BigMoneyBot()))
			val game = Game(players, kingdom, Random(seed), usesColonies = seed % 2 == 0)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "seed $seed")
		}
	}
}
