package dominion.bots

import dominion.game.CardDef
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cards.Chapel
import dominion.cards.Copper
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Knights
import dominion.cards.Market
import dominion.cards.Province
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.Village
import dominion.cards.Witch
import dominion.cli.chooseExtraPiles
import dominion.game.CardChoice
import dominion.game.Decider
import dominion.game.Game
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.chosen
import dominion.game.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class BigMoneyBotTest {
	private val game = Game(
		listOf(Seat("A", BigMoneyBot()), Seat("B", BigMoneyBot())),
		kingdom = listOf(Smithy, Witch, Village, Market),
		random = Random(0),
	)
	private val bot = game.players[0]

	/** What the bot buys when it could afford any of [cards]. */
	private fun buys(vararg cards: CardDef): CardDef? = runBlocking {
		val options = cards.map { game.supply.pileFor(it)!!.top!! }
		BigMoneyBot().chooseCards(game, bot, CardChoice("Buy a card", Purpose.BUY, options, 0, 1)).chosen().singleOrNull()?.def
	}

	private fun leaveProvinces(count: Int) {
		val pile = game.supply.pileNamed(Province.name)!!
		while (pile.size > count) game.trash(pile.top!!)
	}

	@Test
	fun `Silver when Gold is out of reach, and never Copper`() {
		assertEquals(Silver, buys(Copper, Silver, Village, Market))
		assertEquals(null, buys(Copper))
	}

	@Test
	fun `near the end, an Estate beats every listed Action, and every listed Action beats Silver`() {
		leaveProvinces(2)
		fun priority(card: CardDef) = BigMoneyBuyRules.priority(game, bot, card)
		for (card in BigMoneyBuyRules.whitelist.flatMap { it.kinds }) {
			assertTrue(priority(card) < priority(Estate), "$card")
			assertTrue(priority(card) > priority(Silver), "$card")
		}
	}

	@Test
	fun `a listed pile of different cards lists each of them, so whichever Knight is on top`() = runBlocking {
		val game = Game(listOf(Seat("A", BigMoneyBot()), Seat("B", BigMoneyBot())), kingdom = listOf(Knights, Smithy), random = Random(0))
		val knight = game.supply.pileNamed(Knights.name)!!.top!!
		val options = listOf(knight, game.supply.pileFor(Silver)!!.top!!)
		val bought = BigMoneyBot().chooseCards(game, game.players[0], CardChoice("Buy a card", Purpose.BUY, options, 0, 1)).chosen()
		assertEquals(listOf(knight), bought)
	}

	@Test
	fun `only one Chapel, though other listed Actions can still come`() {
		fun priority(card: CardDef) = BigMoneyBuyRules.priority(game, bot, card)
		assertTrue(priority(Chapel) > priority(Silver))
		game.put(bot.deck, Chapel, *Array(15) { Copper }) // a deck big enough for a second Action
		assertEquals(0, priority(Chapel))
		assertTrue(priority(Witch) > priority(Silver))
	}

	@Test
	fun `Gold beats any Action, Province beats Gold`() {
		assertEquals(Gold, buys(Silver, Witch, Gold))
		assertEquals(Province, buys(Gold, Province))
	}

	@Test
	fun `one listed Action in the starting deck, best first`() {
		assertEquals(Witch, buys(Silver, Smithy, Witch))
		assertEquals(Smithy, buys(Silver, Smithy, Village), "Village isn't on the list")
	}

	@Test
	fun `a second Action has to wait until it would be 10 percent of the deck`() {
		game.put(bot.discard, Smithy)
		assertEquals(Silver, buys(Silver, Smithy), "2 Actions in 12 cards is too many")
		game.put(bot.discard, *Array(7) { Silver })
		assertEquals(Silver, buys(Silver, Smithy), "2 Actions in 19 cards is still too many")
		game.put(bot.discard, Silver)
		assertEquals(Smithy, buys(Silver, Smithy), "2 in 20 is 10%")
	}

	@Test
	fun `Victory cards as the Provinces run out`() {
		leaveProvinces(5)
		assertEquals(Duchy, buys(Silver, Duchy, Smithy))
		assertEquals(Gold, buys(Gold, Duchy))
		leaveProvinces(4)
		assertEquals(Duchy, buys(Gold, Duchy))
		leaveProvinces(2)
		assertEquals(Estate, buys(Silver, Estate))
	}

	@Test
	fun `HeuristicBot on its own still uses the balanced rules`() = runBlocking {
		val options = listOf(Silver, Smithy).map { game.supply.pileFor(it)!!.top!! }
		val bought = HeuristicBot().chooseCards(game, bot, CardChoice("Buy a card", Purpose.BUY, options, 0, 1)).chosen()
		assertEquals(listOf(Smithy), bought.map { it.def })
	}

	/** What the bot trashes with a Chapel in play, from a hand of [hand]. */
	private fun chapelTrashes(vararg hand: CardDef): List<CardDef> = runBlocking {
		game.put(bot.inPlay, Chapel)
		val options = game.put(bot.hand, *hand)
		BigMoneyBot().chooseCards(game, bot, CardChoice("Trash up to 4 cards", Purpose.TRASH, options, 0, 4)).chosen().map { it.def }
	}

	@Test
	fun `Chapels beyond the one it wants are trashed, as junk is`() {
		assertEquals(listOf(Chapel, Estate, Chapel), chapelTrashes(Chapel, Silver, Estate, Chapel), "it keeps the one in play")
	}

	@Test
	fun `only the surplus copies go, so the one it wants stays`() = runBlocking {
		// Two Chapels in hand and none elsewhere (trashing with another card, say): one is surplus.
		val options = game.put(bot.hand, Chapel, Chapel, Silver)
		val trashed = BigMoneyBot().chooseCards(game, bot, CardChoice("Trash up to 4 cards", Purpose.TRASH, options, 0, 4)).chosen()
		assertEquals(listOf(Chapel), trashed.map { it.def })
	}
}

class BalancedBuyRulesTest {
	private val game = Game(
		listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
		kingdom = listOf(Smithy, Witch, Village, Market),
		random = Random(0),
	)
	private val bot = game.players[0]

	private fun buys(vararg cards: CardDef): CardDef? = runBlocking {
		val options = cards.map { game.supply.pileFor(it)!!.top!! }
		HeuristicBot().chooseCards(game, bot, CardChoice("Buy a card", Purpose.BUY, options, 0, 1)).chosen().singleOrNull()?.def
	}

	@Test
	fun `a village only once there's a terminal for it to play`() {
		assertEquals(Silver, buys(Silver, Village))
		game.put(bot.discard, Smithy)
		assertEquals(Village, buys(Silver, Village))
	}

	@Test
	fun `a second terminal needs a village or a bigger deck`() {
		game.put(bot.discard, Smithy)
		assertEquals(Silver, buys(Silver, Witch))
		game.put(bot.discard, Village)
		assertEquals(Witch, buys(Silver, Witch))
	}

	@Test
	fun `cantrips always fit, two of each`() {
		game.put(bot.discard, Smithy, Market)
		assertEquals(Market, buys(Silver, Market))
		game.put(bot.discard, Market)
		assertEquals(Silver, buys(Silver, Market))
	}
}

/**
 * Big Money against the balanced bot (HeuristicBot with its default rules) on random kingdoms,
 * each kingdom played twice so both bots get to go first. The bots don't use randomness, so this always gives the same result.
 */
class BotComparisonTest {
	private fun play(seed: Int, first: Pair<String, Decider>, second: Pair<String, Decider>): String? = runBlocking {
		val random = Random(seed)
		val kingdom = CURRENT_KINGDOM_CARDS.shuffled(random).take(10)
		val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, random)
		val game = Game(listOf(Seat(first.first, first.second), Seat(second.first, second.second)), kingdom, random, extraPiles = extraPiles)
		val scores = game.playToEnd(turnLimit = 300).mapKeys { it.key.name }
		val best = scores.values.max()
		scores.filterValues { it == best }.keys.singleOrNull() // null for a tie
	}

	@Test
	fun `Big Money beats the balanced bot most of the time`() {
		val games = 100
		val winners = (1..games / 2).flatMap { seed ->
			listOf(
				play(seed, "big" to BigMoneyBot(), "balanced" to HeuristicBot()),
				play(seed, "balanced" to HeuristicBot(), "big" to BigMoneyBot()),
			)
		}
		val big = winners.count { it == "big" }
		val balanced = winners.count { it == "balanced" }
		println("Big Money won $big, the balanced bot won $balanced, ${games - big - balanced} ties")
		assertTrue(big > balanced, "Big Money won $big, the balanced bot won $balanced")
	}
}
