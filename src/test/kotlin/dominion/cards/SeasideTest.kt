package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.PlayerState
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Seaside cards other than Outpost (OutpostTest) and Caravan and Haven (DurationTest). Alice's
 * deck is 20 Coppers, so hand sizes show what was drawn; a test that cares about particular cards
 * puts them on top.
 */
class SeasideTest : CardTest(players = 3, kingdom = listOf(ThroneRoom, BandOfMisfits, Island, TreasureMap)) {
    init {
        repeat(20) { game.put(alice.deck, Copper) }
    }

    /** Ends Alice's turn and starts her next one (skipping the others', which nothing here needs). */
    private fun nextTurn(): Turn = runBlocking {
        turn.cleanUp()
        game.beginTurn(alice).also { it.startOfTurn() }
    }

    // ---- Durations ----

    @Test
    fun `Fishing Village gives +1 Action and +$1 again next turn`() {
        play(FishingVillage)
        assertEquals(1 + 2, turn.actions)
        assertEquals(1, turn.coins)

        val next = nextTurn()
        assertEquals(1 + 1, next.actions)
        assertEquals(1, next.coins)
        assertEquals(listOf<CardDef>(FishingVillage), alice.inPlay.defs())
    }

    @Test
    fun `Merchant Ship gives +$2 now and next turn`() {
        play(MerchantShip)
        assertEquals(2, turn.coins)
        assertEquals(2, nextTurn().coins)
    }

    @Test
    fun `Wharf gives +2 Cards and +1 Buy now and next turn`() {
        play(Wharf)
        assertEquals(2, alice.hand.size)
        assertEquals(2, turn.buys)

        val next = nextTurn()
        assertEquals(5 + 2, alice.hand.size)
        assertEquals(2, next.buys)
    }

    @Test
    fun `Astrolabe is a Treasure that stays in play and gives $1 and +1 Buy again next turn`() {
        play(Astrolabe)
        assertEquals(1, turn.coins)
        assertEquals(2, turn.buys)

        val next = nextTurn()
        assertEquals(1, next.coins)
        assertEquals(2, next.buys)
        assertEquals(listOf<CardDef>(Astrolabe), alice.inPlay.defs())
    }

    @Test
    fun `Tide Pools draws 3 now and discards 2 at the start of next turn`() {
        play(TidePools)
        assertEquals(3, alice.hand.size)
        assertEquals(2, turn.actions)

        alice.script.pick(Copper, Copper)
        nextTurn()
        assertEquals(5 - 2, alice.hand.size)
    }

    @Test
    fun `Sea Witch curses the others now, and draws 2 then discards 2 next turn`() {
        play(SeaWitch)
        assertEquals(2, alice.hand.size)
        assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
        assertEquals(listOf<CardDef>(Curse), carol.discard.defs())

        alice.script.pick(Copper, Copper)
        nextTurn()
        assertEquals(5 + 2 - 2, alice.hand.size)
    }

    @Test
    fun `Tactician discards the hand for +5 Cards, +1 Action and +1 Buy next turn`() {
        game.put(alice.hand, Copper, Estate)
        play(Tactician)
        assertTrue(alice.hand.isEmpty())
        assertEquals(listOf<CardDef>(Copper, Estate), alice.discard.defs())

        val next = nextTurn()
        assertEquals(5 + 5, alice.hand.size)
        assertEquals(2, next.actions)
        assertEquals(2, next.buys)
    }

    @Test
    fun `Tactician with an empty hand sets nothing up and is discarded this turn`() {
        play(Tactician)
        nextTurn()
        assertTrue(alice.inPlay.isEmpty())
        assertEquals(5, alice.hand.size)
    }

    @Test
    fun `Throne Room + Tactician gives the bonus once, since the second play discards nothing`() {
        game.put(alice.hand, Tactician, Copper)
        alice.script.pick(Tactician)
        play(ThroneRoom)

        nextTurn()
        assertEquals(5 + 5, alice.hand.size)
        assertEquals(listOf<CardDef>(ThroneRoom, Tactician), alice.inPlay.defs(), "one play set something up, so both stay")
    }

    // ---- Other Actions ----

    @Test
    fun `Bazaar gives +1 Card, +2 Actions and +$1`() {
        play(Bazaar)
        assertEquals(1, alice.hand.size)
        assertEquals(3, turn.actions)
        assertEquals(1, turn.coins)
    }

    @Test
    fun `Warehouse draws 3, then discards 3`() {
        alice.script.pick(Copper, Copper, Copper)
        play(Warehouse)
        assertTrue(alice.hand.isEmpty())
        assertEquals(3, alice.discard.size)
        assertEquals(2, turn.actions)
    }

    @Test
    fun `Lookout trashes one, discards one, and puts the last back`() {
        game.put(alice.deck, Gold, Estate, Silver)
        alice.script.pick(Estate)
        alice.script.pick(Silver)
        play(Lookout)

        assertEquals(listOf<CardDef>(Estate), game.trash.defs())
        assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
        assertEquals(Gold, alice.deck.top?.def)
        assertEquals(2, turn.actions)
    }

    @Test
    fun `Lookout with one card to look at must trash it`() {
        for (card in alice.deck) game.trash(card)
        game.put(alice.deck, Gold)
        alice.script.pick(Gold)
        play(Lookout)
        assertEquals(Gold, game.trash.top?.def)
    }

    @Test
    fun `Salvager gives +$ equal to the trashed card's cost`() {
        game.put(alice.hand, Gold)
        alice.script.pick(Gold)
        play(Salvager)
        assertEquals(6, turn.coins)
        assertEquals(2, turn.buys)
    }

    @Test
    fun `Cutpurse makes the others discard a Copper, or reveal a hand without one`() {
        game.put(bob.hand, Copper, Estate)
        game.put(carol.hand, Estate)
        play(Cutpurse) // no questions: one Copper is as good as another

        assertEquals(2, turn.coins)
        assertEquals(listOf<CardDef>(Copper), bob.discard.defs())
        assertEquals(listOf<CardDef>(Estate), carol.hand.defs())
        assertTrue(game.events.any { it is GameEvent.Revealed && it.player == carol.id })
    }

    @Test
    fun `Sea Chart takes the revealed card if a copy is in play, else leaves it on the deck`() {
        game.put(alice.inPlay, Silver)
        game.put(alice.deck, Gold, Silver, Copper) // draw the Copper, reveal the Silver
        play(SeaChart)
        assertEquals(listOf<CardDef>(Copper, Silver), alice.hand.defs())

        play(SeaChart) // draws the Gold, reveals a Copper: none in play
        assertEquals(Copper, alice.deck.top?.def)
        assertEquals(3, alice.hand.size)
    }

    @Test
    fun `Treasure Map with another in hand trashes both and gains 4 Golds onto the deck`() {
        game.put(alice.hand, TreasureMap)
        play(TreasureMap)
        assertEquals(listOf<CardDef>(TreasureMap, TreasureMap), game.trash.defs())
        assertEquals(List(4) { Gold }, alice.deck.toList().takeLast(4).defs())
    }

    @Test
    fun `Treasure Map alone just trashes itself`() {
        play(TreasureMap)
        assertEquals(listOf<CardDef>(TreasureMap), game.trash.defs())
        assertTrue(Gold !in game.cardsOf(alice).defs())
    }

    @Test
    fun `Throne Room + Treasure Map gains Golds only once, even with more Treasure Maps in hand`() {
        // The second play can't trash the Treasure Map again, so it hasn't trashed "those two".
        game.put(alice.hand, TreasureMap, TreasureMap, TreasureMap)
        alice.script.pick(TreasureMap)
        play(ThroneRoom)
        assertEquals(3, game.trash.count { it.def == TreasureMap })
        assertEquals(4, game.cardsOf(alice).count { it.def == Gold })
    }

    // ---- Mats ----

    @Test
    fun `Native Village stashes the top card face down, then puts everything into the hand`() {
        game.put(alice.deck, Gold)
        alice.script.option("Put your top card face down on your Native Village mat")
        play(NativeVillage)
        assertEquals(listOf<CardDef>(Gold), alice.nativeVillageMat.defs())
        assertTrue(Gold in game.cardsOf(alice).defs(), "still Alice's")
        assertEquals(3, turn.actions)

        alice.script.option("Put the 1 card(s) on your Native Village mat into your hand")
        play(NativeVillage)
        assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
        assertTrue(alice.nativeVillageMat.isEmpty())
    }

    @Test
    fun `only Alice sees what she puts on her Native Village mat`() {
        game.put(alice.deck, Gold)
        alice.script.option("Put your top card face down on your Native Village mat")
        play(NativeVillage)
        fun lines(viewer: PlayerState?) = EventFormatter(game, viewer?.id).let { log -> game.events.mapNotNull(log::describe).map { it.trim() } }
        assertTrue("You put Gold on your Native Village mat" in lines(alice))
        assertTrue("Alice puts a card on their Native Village mat" in lines(bob))
    }

    @Test
    fun `Island puts itself and a card on the Island mat, where both still score`() {
        game.put(alice.hand, Estate)
        alice.script.pick(Estate)
        play(Island)
        assertEquals(listOf<CardDef>(Island, Estate), alice.islandMat.defs())
        assertEquals(2 + 1, game.score(alice))
    }

    @Test
    fun `Throne Room + Island moves Island once but takes two cards from the hand`() {
        game.put(alice.hand, Island, Estate, Duchy)
        alice.script.pick(Island)
        alice.script.pick(Estate)
        alice.script.pick(Duchy)
        play(ThroneRoom)
        assertEquals(listOf<CardDef>(Island, Estate, Duchy), alice.islandMat.defs())
    }

    @Test
    fun `Island played from the Supply by Band of Misfits stays there, but still takes a card`() {
        val pile = game.supply.pileNamed(Island.name)!!
        val before = pile.size
        game.put(alice.hand, Estate)
        alice.script.pick(Island)
        alice.script.pick(Estate)
        play(BandOfMisfits)
        assertEquals(before, pile.size)
        assertEquals(listOf<CardDef>(Estate), alice.islandMat.defs())
    }
}

class SeasideBotTest {
    private val game = Game(
        listOf(Seat("Bot", SimpleBot()), Seat("Other", SimpleBot())),
        kingdom = listOf(Island, NativeVillage, TreasureMap, Smithy),
        random = Random(0),
    )
    private val bot = game.players[0]

    /** Starts the bot's turn with exactly [cards] in hand, and returns them. */
    private fun handOf(vararg cards: CardDef) = run {
        game.beginTurn(bot)
        for (card in bot.hand) game.trash(card)
        game.put(bot.hand, *cards)
    }

    private fun choose(purpose: Purpose, options: List<dominion.game.CardInstance>, min: Int, max: Int) = runBlocking {
        SimpleBot().chooseCards(game, bot, CardChoice("?", purpose, options, min, max)).defs()
    }

    @Test
    fun `the bot puts a Victory card on its Island mat`() {
        assertEquals(listOf<CardDef>(Estate), choose(Purpose.REMOVE_FROM_DECK, handOf(Gold, Copper, Estate), 1, 1))
    }

    @Test
    fun `the bot stashes with Native Village until the mat has 3 cards`() = runBlocking {
        val options = listOf(
            "Put your top card face down on your Native Village mat",
            "Put the 0 card(s) on your Native Village mat into your hand",
        )
        assertEquals(0, SimpleBot().chooseOption(game, bot, "Choose one", options))
        game.put(bot.nativeVillageMat, Silver, Silver, Gold)
        assertEquals(1, SimpleBot().chooseOption(game, bot, "Choose one", options))
    }

    @Test
    fun `the bot plays Treasure Map only with a second one in hand`() {
        assertEquals(listOf<CardDef>(Smithy), choose(Purpose.PLAY, handOf(TreasureMap, Smithy), 0, 1))
        assertEquals(listOf<CardDef>(TreasureMap), choose(Purpose.PLAY, handOf(TreasureMap, TreasureMap), 0, 1))
    }
}
