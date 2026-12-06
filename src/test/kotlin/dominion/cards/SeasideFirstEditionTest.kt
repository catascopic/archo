package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The eight Seaside cards the 2nd edition removed. Alice plays; Bob and Carol are the others, in turn order. */
class SeasideFirstEditionTest : CardTest(players = 3, kingdom = listOf(Ambassador, Embargo, ThroneRoom, Moat)) {
    private fun pile(card: CardDef) = game.supply.pileNamed(card.name)!!

    private fun log() = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }

    // ---- Ambassador ----

    @Test
    fun `Ambassador returns 2 Estates, then Bob and Carol each gain one`() {
        game.put(alice.hand, Estate, Estate, Copper)
        alice.script.pick(Estate) // reveal
        alice.script.pick(Estate, Estate) // return both
        play(Ambassador)
        assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
        assertEquals(listOf<CardDef>(Estate), bob.discard.defs())
        assertEquals(listOf<CardDef>(Estate), carol.discard.defs())
        assertEquals(12 + 2 - 2, pile(Estate).size)
        assertTrue("  You return Estate to the Supply" in log(), log().toString())
    }

    @Test
    fun `returning no copies still gives the others one`() {
        game.put(alice.hand, Estate)
        alice.script.pick(Estate)
        alice.script.pickNothing()
        play(Ambassador)
        assertEquals(listOf<CardDef>(Estate), alice.hand.defs())
        assertEquals(listOf<CardDef>(Estate), bob.discard.defs())
    }

    @Test
    fun `a player who revealed Moat gains no copy, but Alice still returns hers`() {
        game.put(bob.hand, Moat)
        bob.script.pick(Moat)
        game.put(alice.hand, Curse)
        alice.script.pick(Curse)
        alice.script.pick(Curse)
        play(Ambassador)
        assertTrue(alice.hand.isEmpty())
        assertTrue(bob.discard.isEmpty())
        assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
    }

    // ---- Embargo ----

    @Test
    fun `Embargo trashes itself for a token, and buying from that pile gains a Curse first`() = runBlocking {
        alice.script.option(Estate.name)
        play(Embargo)
        assertEquals(2, turn.coins)
        assertEquals(listOf<CardDef>(Embargo), game.trash.defs())
        assertEquals(1, game.supply.embargoTokensOn(pile(Estate)))

        alice.script.pick(Estate)
        turn.buyPhase()
        assertEquals(listOf<CardDef>(Curse, Estate), alice.discard.defs())
        assertTrue("  You gain Curse" in log(), log().toString())
    }

    @Test
    fun `gaining from an Embargoed pile without buying gives no Curse`() = runBlocking {
        alice.script.option(Estate.name)
        play(Embargo)
        alice.gains(Estate)
        assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
    }

    @Test
    fun `Throne Room + Embargo gives +$4 but only one token`() {
        game.put(alice.hand, Embargo)
        alice.script.pick(Embargo)
        alice.script.option(Estate.name)
        play(ThroneRoom)
        assertEquals(4, turn.coins)
        assertEquals(1, game.supply.embargoTokensOn(pile(Estate)))
    }

    @Test
    fun `buying the last Curse from an Embargoed Curse pile gains it from the token, and the buy gains nothing`() = runBlocking {
        repeat(pile(Curse).size - 1) { game.gain(carol, Curse) }
        alice.script.option(Curse.name)
        play(Embargo)
        alice.script.pick(Curse)
        turn.buyPhase()
        assertEquals(listOf<CardDef>(Curse), alice.discard.defs())
        assertTrue(pile(Curse).isEmpty())
    }

    // ---- Explorer ----

    @Test
    fun `Explorer revealing a Province gains a Gold to the hand`() {
        game.put(alice.hand, Province)
        alice.script.pick(Province)
        play(Explorer)
        assertEquals(listOf<CardDef>(Province, Gold), alice.hand.defs())
    }

    @Test
    fun `Explorer without revealing a Province gains a Silver to the hand`() {
        game.put(alice.hand, Province)
        alice.script.pickNothing()
        play(Explorer)
        assertEquals(listOf<CardDef>(Province, Silver), alice.hand.defs())
    }

    // ---- Ghost Ship ----

    @Test
    fun `Ghost Ship makes others with 4 or more cards put cards back until they have 3`() {
        game.put(alice.deck, Copper, Copper)
        game.put(bob.hand, Copper, Estate, Silver, Gold, Duchy)
        game.put(carol.hand, Copper, Copper, Copper)
        bob.script.pick(Estate, Duchy)
        bob.script.order(Estate, Duchy) // Estate on top
        play(GhostShip)
        assertEquals(2, alice.hand.size)
        assertEquals(listOf<CardDef>(Copper, Silver, Gold), bob.hand.defs())
        assertEquals(listOf<CardDef>(Duchy, Estate), bob.deck.defs())
        assertEquals(3, carol.hand.size)
    }

    // ---- Navigator ----

    @Test
    fun `Navigator can discard all 5 cards it looks at`() {
        game.put(alice.deck, Silver, Copper, Estate, Estate, Copper, Copper)
        alice.script.option("Discard them all")
        play(Navigator)
        assertEquals(2, turn.coins)
        assertEquals(5, alice.discard.size)
        assertEquals(listOf<CardDef>(Silver), alice.deck.defs())
    }

    @Test
    fun `Navigator can put them back in any order, and looks at fewer if that's all there is`() {
        game.put(alice.deck, Copper, Gold)
        alice.script.option("Put them back in any order")
        alice.script.order(Copper, Gold) // Copper on top
        play(Navigator)
        assertEquals(listOf<CardDef>(Gold, Copper), alice.deck.defs())
        assertTrue(alice.discard.isEmpty())
    }

    // ---- Pearl Diver ----

    @Test
    fun `Pearl Diver can put the bottom card of the deck on top`() {
        game.put(alice.deck, Gold, Copper, Copper, Copper)
        alice.script.yes()
        play(PearlDiver)
        assertEquals(2, turn.actions)
        assertEquals(1, alice.hand.size)
        assertEquals(listOf<CardDef>(Copper, Copper, Gold), alice.deck.defs())
        assertTrue("  You put the bottom card of your deck on top" in log(), log().toString())
    }

    @Test
    fun `Pearl Diver asks nothing when the bottom card is also the top`() {
        game.put(alice.deck, Estate, Copper)
        play(PearlDiver)
        assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
    }

    @Test
    fun `with an empty deck, Pearl Diver shuffles the discard pile to look at the bottom`() {
        game.put(alice.deck, Copper)
        game.put(alice.discard, Gold, Silver)
        alice.script.no()
        play(PearlDiver)
        assertEquals(2, alice.deck.size)
        assertTrue(alice.discard.isEmpty())
        assertTrue(game.events.any { it is GameEvent.Shuffled })
    }

    // ---- Pirate Ship ----

    private val raid = "Raid: each other player reveals their top 2 cards and trashes a Treasure you choose"

    @Test
    fun `Pirate Ship's raid trashes a Treasure Alice chooses and adds one token`() {
        game.put(bob.deck, Copper, Gold)
        game.put(carol.deck, Silver, Estate)
        alice.script.option(raid)
        alice.script.pick(Gold) // from Bob's Gold and Copper
        alice.script.pick(Silver) // Carol's only Treasure: still a question, as it's Alice's
        play(PirateShip)
        assertEquals(listOf<CardDef>(Gold, Silver), game.trash.defs())
        assertEquals(listOf<CardDef>(Copper), bob.discard.defs())
        assertEquals(listOf<CardDef>(Estate), carol.discard.defs())
        assertEquals(1, alice.pirateShipTokens, "one token, though two players trashed")
    }

    @Test
    fun `a raid that trashes nothing adds no token`() {
        game.put(bob.deck, Estate)
        alice.script.option(raid)
        play(PirateShip)
        assertEquals(0, alice.pirateShipTokens)
    }

    @Test
    fun `Throne Room + Pirate Ship can raid, then take +$1 for the token just added`() {
        game.put(bob.deck, Copper)
        game.put(alice.hand, PirateShip)
        alice.script.pick(PirateShip)
        alice.script.option(raid)
        alice.script.pick(Copper)
        alice.script.option("+\$1")
        play(ThroneRoom)
        assertEquals(1, turn.coins)
    }

    // ---- Sea Hag ----

    @Test
    fun `Sea Hag makes others discard their top card, then gain a Curse onto their deck`() {
        game.put(bob.deck, Copper, Gold)
        play(SeaHag)
        assertEquals(listOf<CardDef>(Gold), bob.discard.defs())
        assertEquals(listOf<CardDef>(Copper, Curse), bob.deck.defs())
        assertEquals(listOf<CardDef>(Curse), carol.deck.defs(), "an empty deck still gets the Curse")
    }

    @Test
    fun `with no Curses left, Sea Hag still makes them discard`() {
        repeat(pile(Curse).size) { game.gain(carol, Curse) }
        game.put(bob.deck, Gold)
        play(SeaHag)
        assertEquals(listOf<CardDef>(Gold), bob.discard.defs())
        assertTrue(bob.deck.isEmpty())
    }

    // ---- Bots ----

    @Test
    fun `bots finish games with the removed Seaside cards`() = runBlocking {
        for (seed in 1..10) {
            val game = Game(
                listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot()), Seat("C", SimpleBot())),
                kingdom = listOf(Ambassador, Embargo, Explorer, GhostShip, Navigator, PearlDiver, PirateShip, SeaHag, Moat, Smithy),
                random = Random(seed),
            )
            game.playToEnd(turnLimit = 300)
            assertTrue(game.isOver, "seed $seed")
        }
    }

    @Test
    fun `bots finish games with Ghost Ship, Pirate Ship and Sea Hag, which they skip when Explorer is there`() = runBlocking {
        for (seed in 1..10) {
            val game = Game(
                listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot()), Seat("C", SimpleBot())),
                kingdom = listOf(GhostShip, PirateShip, SeaHag, Moat, Village),
                random = Random(seed),
            )
            game.playToEnd(turnLimit = 300)
            assertTrue(game.isOver, "seed $seed")
        }
    }
}

/** The bot's choices for these cards, asked directly: it never buys Embargo or Pearl Diver ($2) itself. */
class SeasideFirstEditionBotTest {
    private val game = Game(listOf(Seat("Bot", SimpleBot()), Seat("Other", SimpleBot())), kingdom = listOf(Embargo, PirateShip), Random(0), startingDeck = emptyList())
    private val bot = game.players[0]

    private fun choose(purpose: Purpose, options: List<CardDef>, min: Int = 1, max: Int = 1) = runBlocking {
        val cards = game.put(game.players[1].hand, *options.toTypedArray())
        SimpleBot().chooseCards(game, bot, CardChoice("?", purpose, cards, min, max)).defs()
    }

    private fun option(prompt: String, options: List<String>) = runBlocking { SimpleBot().chooseOption(game, bot, prompt, options) }

    @Test
    fun `with Ambassador the bot returns its worst junk, or its cheapest card if it has none`() {
        assertEquals(listOf<CardDef>(Curse), choose(Purpose.RETURN, listOf(Copper, Estate, Curse)))
        assertEquals(listOf<CardDef>(Silver), choose(Purpose.RETURN, listOf(Gold, Silver)))
        assertEquals(listOf<CardDef>(), choose(Purpose.RETURN, listOf(Gold), min = 0, max = 2))
    }

    @Test
    fun `with Pirate Ship the bot trashes the other player's best Treasure`() {
        assertEquals(listOf<CardDef>(Gold), choose(Purpose.TRASH_THEIRS, listOf(Copper, Gold)))
    }

    @Test
    fun `the bot raids with Pirate Ship until it has 3 tokens`() {
        val options = listOf("+\$0", "Raid: each other player reveals their top 2 cards and trashes a Treasure you choose")
        assertEquals(1, option("Choose one", options))
        bot.pirateShipTokens = 3
        assertEquals(0, option("Choose one", listOf("+\$3", options[1])))
    }

    @Test
    fun `the bot Embargoes the Curse pile`() {
        val piles = game.supply.piles.map { it.name }
        assertEquals(piles.indexOf("Curse"), option("Add an Embargo token to a Supply pile", piles))
    }

    @Test
    fun `with Pearl Diver the bot moves only a card worth drawing to the top`() {
        game.put(bot.deck, Estate, Copper)
        assertEquals(1, option("Put the bottom card of your deck, Estate, on top?", listOf("Yes", "No")))
        for (card in bot.deck) game.discard(card)
        game.put(bot.deck, Gold, Copper)
        assertEquals(0, option("Put the bottom card of your deck, Gold, on top?", listOf("Yes", "No")))
    }
}
