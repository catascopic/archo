package dominion.bots

import dominion.card.Treasure
import dominion.cards.Astrolabe
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cards.Copper
import dominion.cards.DistantLands
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Silver
import dominion.cli.buildKingdom
import dominion.game.CardChoice
import dominion.game.Game
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.put
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SimpleBotTrashTest {
    private val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = emptyList(), random = Random(0))
    private val bot = game.players[0]

    /** What the bot trashes when it may trash any of these cards from its hand. */
    private fun trashes() = runBlocking {
        val options = bot.hand.toList()
        SimpleBot().chooseCards(game, bot, CardChoice("Trash any number", Purpose.TRASH, options, 0, options.size)).map { it.def }.toSet()
    }

    @Test
    fun `an optional discard of 2 is only made with 2 cards the bot wants to lose`() = runBlocking {
        val options = game.put(bot.hand, Estate, Copper, Silver)
        val one = SimpleBot().chooseCards(game, bot, CardChoice("Discard 2", Purpose.DISCARD, options, 2, 2, optional = true))
        assertEquals(emptyList(), one, "one Estate isn't enough, and it won't pad with Copper")

        val twoEstates = game.put(bot.hand, Estate)
        val two = SimpleBot().chooseCards(game, bot, CardChoice("Discard 2", Purpose.DISCARD, options + twoEstates, 2, 2, optional = true))
        assertEquals(listOf(Estate, Estate), two.map { it.def })
    }

    @Test
    fun `Treasures with abilities are played first, then Silver, then the rest in hand order`() = runBlocking {
        val options = game.put(bot.hand, Gold, Copper, Astrolabe, Silver)
        val played = SimpleBot().chooseCards(game, bot, CardChoice("Play Treasures", Purpose.PLAY, options, 0, options.size))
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
        val rules = listOf(SimpleBuyRules, BigMoneyBuyRules)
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
        // dominion demo --bot simple --seed 2 --cards distant lands: Alice used to end with 5 cards and no Treasures.
        val random = Random(2)
        val kingdom = buildKingdom(listOf(DistantLands), CURRENT_KINGDOM_CARDS, random)
        val game = Game(listOf(Seat("Alice", SimpleBot()), Seat("Bob", SimpleBot())), kingdom, random)
        game.playToEnd(turnLimit = 300)
        for (player in game.players) {
            val money = game.cardsOf(player).sumOf { (it.def as? Treasure)?.coinValue ?: 0 }
            assertTrue(money >= 6, "$player ended with \$$money of Treasures: ${game.cardsOf(player).map { it.def }}")
        }
    }
}
