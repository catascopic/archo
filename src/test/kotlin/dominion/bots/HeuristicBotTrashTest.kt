package dominion.bots

import dominion.game.CardDef
import dominion.game.Treasure
import dominion.cards.Astrolabe
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.DistantLands
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Silver
import dominion.cli.buildKingdom
import dominion.cli.chooseExtraPiles
import dominion.game.CardChoice
import dominion.game.CardRule
import dominion.game.Game
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.YesNoChoice
import dominion.game.chosen
import dominion.game.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class HeuristicBotTrashTest {
	private val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom = emptyList(), random = Random(0))
	private val bot = game.players[0]

	/** What the bot trashes when it may trash any of these cards from its hand. */
	private fun trashes() = runBlocking {
		val options = bot.hand.toList()
		HeuristicBot().chooseCards(game, bot, CardChoice("Trash any number", Purpose.TRASH, options, 0, options.size)).chosen().map { it.def }.toSet()
	}

	/** The bot's answer to "do [purpose] to [card]?", for a [card] in its discard pile. */
	private fun confirms(purpose: Purpose, card: CardDef) = runBlocking {
		val instance = game.put(bot.discard, card).single()
		HeuristicBot().confirm(game, bot, YesNoChoice("Do it?", purpose, instance)).chosen()
	}

	@Test
	fun `a yes-no question is judged by what yes does to the card, not by its wording`() {
		assertTrue(confirms(Purpose.TRASH, Curse), "trashing junk: yes")
		assertFalse(confirms(Purpose.TRASH, Gold), "trashing a good card: no")
		assertTrue(confirms(Purpose.TOP_DECK, Gold), "a Gold is worth drawing next")
		assertFalse(confirms(Purpose.TOP_DECK, Estate), "an Estate isn't")
		assertTrue(confirms(Purpose.PLAY, Silver))
	}

	@Test
	fun `with a rule of different names, the bot takes one copy of each, when choosing and when topping up`() = runBlocking {
		val options = game.put(bot.inPlay, Gold, Gold, Silver)
		val gained = HeuristicBot().chooseCards(game, bot, CardChoice("Gain copies", Purpose.GAIN, options, 0, 2, rule = CardRule.DifferentNames)).chosen()
		assertEquals(listOf(Gold, Silver), gained.map { it.def })
		val trashed = HeuristicBot().chooseCards(game, bot, CardChoice("Trash 2", Purpose.TRASH, options, 2, 2, rule = CardRule.DifferentNames)).chosen()
		assertEquals(listOf(Silver, Gold), trashed.map { it.def }, "it must give up 2: the cheapest, but only one Gold")
	}

	@Test
	fun `an optional discard of 2 is only made with 2 cards the bot wants to lose`() = runBlocking {
		val options = game.put(bot.hand, Estate, Copper, Silver)
		val one = HeuristicBot().chooseCards(game, bot, CardChoice("Discard 2", Purpose.DISCARD, options, 2, 2, optional = true)).chosen()
		assertEquals(emptyList(), one, "one Estate isn't enough, and it won't pad with Copper")

		val twoEstates = game.put(bot.hand, Estate)
		val two = HeuristicBot().chooseCards(game, bot, CardChoice("Discard 2", Purpose.DISCARD, options + twoEstates, 2, 2, optional = true)).chosen()
		assertEquals(listOf(Estate, Estate), two.map { it.def })
	}

	@Test
	fun `Treasures with abilities are played first, then Silver, then the rest in hand order`() = runBlocking {
		val options = game.put(bot.hand, Gold, Copper, Astrolabe, Silver)
		val played = HeuristicBot().chooseCards(game, bot, CardChoice("Play Treasures", Purpose.PLAY, options, 0, options.size)).chosen()
		assertEquals(listOf(Astrolabe, Silver, Gold, Copper), played.map { it.def })
	}

	@Test
	fun `Coppers are kept until there's better money`() {
		game.put(bot.hand, Copper, Estate)
		assertEquals(setOf(Estate), trashes(), "Estates go, Coppers stay")

		game.put(bot.discard, Silver, Silver) // $4
		assertTrue(Copper !in trashes())
		game.put(bot.discard, Gold) // $7
		assertTrue(Copper in trashes())
	}

	@Test
	fun `a bot with almost no money buys Copper, until its Treasures make 3 coins`() {
		val rules = listOf(BalancedBuyRules, BigMoneyBuyRules)
		assertTrue(rules.all { it.priority(game, bot, Copper) == 0 }, "the starting deck has \$7")

		game.cardsOf(bot).filter { it.def == Copper }.drop(2).forEach { game.trash(it) } // $2 left
		for (rule in rules) {
			assertTrue(rule.priority(game, bot, Copper) > 0, "$rule buys Copper")
			assertTrue(rule.priority(game, bot, Copper) < rule.priority(game, bot, Silver), "$rule still prefers Silver")
		}

		game.put(bot.discard, Copper) // $3
		assertTrue(rules.all { it.priority(game, bot, Copper) == 0 })
	}

	@Test
	fun `the game where a bot trashed all its money`() = runBlocking {
		// dominion demo --bot balanced --seed 2 --cards distant lands: Alice used to end with 5 cards and no Treasures.
		val random = Random(2)
		val kingdom = buildKingdom(listOf(DistantLands), CURRENT_KINGDOM_CARDS, random)
		// The random cards change as cards are added, so the kingdom may need extra piles (a Bane).
		val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, random)
		val game = Game(listOf(Seat("Alice", HeuristicBot()), Seat("Bob", HeuristicBot())), kingdom, random, extraPiles = extraPiles)
		game.playToEnd(turnLimit = 300)
		for (player in game.players) {
			val money = game.cardsOf(player).sumOf { (it.def as? Treasure)?.coinValue ?: 0 }
			assertTrue(money >= 6, "$player ended with \$$money of Treasures: ${game.cardsOf(player).map { it.def }}")
		}
	}
}
