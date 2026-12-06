package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.PlayerScope
import dominion.game.Seat
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Prosperity's Treasures that do something when played: Crystal Ball, Tiara, Quarry and Bank, and
 * the 1st edition's Venture and Loan. Alice plays them on her turn. `game.put(alice.deck, …)`
 * puts each card on top of the one before, so the last one named is the top card.
 */
class ProsperityTreasuresTest : CardTest(
    players = 2,
    kingdom = listOf(CrystalBall, Tiara, Quarry, Bank, Venture, Loan, Smithy, Merchant, Laboratory, Tunnel),
) {

    // ---- Crystal Ball ----

    @Test
    fun `Crystal Ball makes $1 and can play a Treasure from the top of the deck`() {
        game.put(alice.deck, Gold)
        alice.script.option("Play it")
        play(CrystalBall)
        assertEquals(4, turn.coins)
        assertEquals(listOf<CardDef>(CrystalBall, Gold), alice.inPlay.defs())
    }

    @Test
    fun `an Action Crystal Ball plays in the Buy phase uses no Action, and Treasures it draws can be played`() = runBlocking {
        game.put(alice.hand, CrystalBall)
        game.put(alice.deck, Copper, Copper, Gold, Smithy)
        val actions = turn.actions
        alice.script.pick(CrystalBall)
        alice.script.option("Play it") // Smithy, drawing Gold, Copper, Copper
        alice.script.pick(Gold, Copper, Copper)
        alice.script.pickNothing() // buy nothing
        turn.buyPhase()
        assertEquals(1 + 3 + 1 + 1, turn.coins)
        assertEquals(actions, turn.actions)
    }

    @Test
    fun `Crystal Ball can trash, discard or leave the card`() {
        game.put(alice.deck, Estate, Estate, Estate)
        alice.script.option("Trash it")
        alice.script.option("Discard it")
        alice.script.option("Put it back")
        play(CrystalBall)
        play(CrystalBall)
        play(CrystalBall)
        assertEquals(listOf<CardDef>(Estate), game.trash.defs())
        assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
        assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
    }

    @Test
    fun `the card Crystal Ball looks at is set aside while its player decides, then put back`() {
        game.put(alice.deck, Gold)
        alice.script.option("Put it back")
        play(CrystalBall)
        val moves = game.events.filterIsInstance<GameEvent.Moved>().filter { it.card.def == Gold }
        assertEquals(listOf(alice.deck, moves[0].to), moves.map { it.from })
        assertEquals(listOf(moves[0].to, alice.deck), moves.map { it.to })
        assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
    }

    @Test
    fun `Crystal Ball offers to play only an Action or a Treasure`() {
        game.put(alice.deck, Estate)
        alice.script.option("Play it") // not offered, so the script fails
        assertFailsWith<AssertionError> { play(CrystalBall) }
    }

    @Test
    fun `with no cards to look at, Crystal Ball just makes $1`() {
        play(CrystalBall)
        assertEquals(1, turn.coins)
    }

    // ---- Tiara ----

    @Test
    fun `Tiara gives +1 Buy and may play a Treasure from hand twice`() {
        game.put(alice.hand, Gold)
        val buys = turn.buys
        alice.script.pick(Gold)
        play(Tiara)
        assertEquals(6, turn.coins)
        assertEquals(buys + 1, turn.buys)
    }

    @Test
    fun `after Tiara, each card gained this turn may go onto the deck`() = runBlocking {
        play(Tiara) // nothing in hand to play twice, so no question
        alice.script.pick(Silver) // onto the deck
        alice.gains(Silver)
        alice.script.pickNothing() // leave it
        alice.gains(Gold)
        assertEquals(Silver, alice.deck.top?.def)
        assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
    }

    @Test
    fun `Tiara + Tiara plays two more Treasures twice, and a gain is asked about only until it moves`() = runBlocking {
        game.put(alice.hand, Tiara, Gold, Silver)
        val buys = turn.buys
        alice.script.pick(Tiara) // the first plays the second twice
        alice.script.pick(Gold) // its first play: Gold twice
        alice.script.pick(Silver) // its second: Silver twice
        play(Tiara)
        assertEquals(6 + 4, turn.coins)
        assertEquals(buys + 3, turn.buys)
        // Three abilities trigger on the gain, but once one has moved the card the others can't.
        alice.script.pick(Silver)
        alice.gains(Silver)
        assertEquals(Silver, alice.deck.top?.def)
    }

    @Test
    fun `Tiara playing a Duration Treasure twice stays in play with it`() = runBlocking {
        game.put(alice.hand, Astrolabe)
        alice.script.pick(Astrolabe)
        play(Tiara)
        turn.cleanUp()
        assertEquals(listOf<CardDef>(Tiara, Astrolabe), alice.inPlay.defs())
    }

    @Test
    fun `Merchant gives +$1 only for the first play of a Silver Tiara plays twice`() {
        play(Merchant)
        game.put(alice.hand, Silver)
        alice.script.pick(Silver)
        play(Tiara)
        assertEquals(2 + 2 + 1, turn.coins)
    }

    // ---- Quarry ----

    @Test
    fun `Quarry makes $1, and Actions cost $2 less this turn, but never below $0`() = runBlocking {
        play(Quarry)
        assertEquals(1, turn.coins)
        assertEquals(2, game.costOf(Smithy))
        assertEquals(0, game.costOf(Moat))
        assertEquals(3, game.costOf(Silver), "not an Action")
        turn.cleanUp()
        assertEquals(4, game.costOf(Smithy), "only this turn")
    }

    @Test
    fun `Tiara + Quarry makes Actions cost $4 less`() {
        game.put(alice.hand, Quarry)
        alice.script.pick(Quarry)
        play(Tiara)
        assertEquals(1, game.costOf(Laboratory))
    }

    // ---- Bank ----

    @Test
    fun `Bank makes $1 per Treasure in play, counting itself`() {
        game.put(alice.inPlay, Copper, Silver, Smithy)
        play(Bank)
        assertEquals(3, turn.coins)
    }

    @Test
    fun `Bank played twice by Tiara counts each time`() {
        game.put(alice.inPlay, Copper)
        game.put(alice.hand, Bank)
        alice.script.pick(Bank)
        play(Tiara) // in play: Copper, Tiara, Bank
        assertEquals(3 + 3, turn.coins)
    }

    // ---- Venture (1st edition) ----

    @Test
    fun `Venture discards cards until a Treasure, then plays it`() {
        game.put(alice.deck, Gold, Smithy, Estate)
        play(Venture)
        assertEquals(1 + 3, turn.coins)
        assertEquals(listOf<CardDef>(Venture, Gold), alice.inPlay.defs())
        assertEquals(setOf<CardDef>(Estate, Smithy), alice.discard.defs().toSet())
    }

    @Test
    fun `Venture finding a Venture plays it, which digs again`() {
        game.put(alice.deck, Gold, Venture)
        play(Venture)
        assertEquals(1 + 1 + 3, turn.coins)
    }

    @Test
    fun `Venture with no Treasure to find discards everything and plays nothing`() {
        game.put(alice.deck, Estate, Smithy)
        play(Venture)
        assertEquals(1, turn.coins)
        assertEquals(listOf<CardDef>(Venture), alice.inPlay.defs())
        assertEquals(2, alice.discard.size)
    }

    @Test
    fun `Venture discards first, then plays, so a discarded Tunnel gains its Gold before the Treasure is played`() {
        game.put(alice.deck, Copper, Tunnel)
        alice.script.pick(Tunnel) // reveal it for a Gold
        play(Venture)
        val gold = game.events.indexOfFirst { it is GameEvent.Moved && it.reason == MoveReason.GAIN && it.card.def == Gold }
        val copper = game.events.indexOfFirst { it is GameEvent.Played && it.card.def == Copper }
        assertTrue(gold in 0 until copper, "gained Gold at $gold, played Copper at $copper")
        assertEquals(2, turn.coins)
    }

    // ---- Loan (1st edition) ----

    @Test
    fun `Loan may trash the Treasure it finds, and discards the rest`() {
        game.put(alice.deck, Copper, Estate)
        alice.script.pick(Copper) // trash it
        play(Loan)
        assertEquals(1, turn.coins)
        assertEquals(listOf<CardDef>(Copper), game.trash.defs())
        assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
    }

    @Test
    fun `Loan's Treasure can be discarded instead`() {
        game.put(alice.deck, Copper)
        alice.script.pickNothing() // discard it
        play(Loan)
        assertTrue(game.trash.isEmpty())
        assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
    }
}

/** How [SimpleBot] plays these Treasures, in games of its own. */
class ProsperityTreasuresBotTest {
    private fun botGame(vararg kingdom: CardDef) =
        Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom.toList(), Random(0))

    /** The $ the bot made this turn: what's left, plus what it spent on buying. */
    private fun Game.coinsMade(turn: Turn) =
        turn.coins + events.filterIsInstance<GameEvent.Bought>().sumOf { costOf(it.card) }

    /** Starts [bot]'s turn with exactly [hand] in hand and [deck] as the deck (last is the top). */
    private fun Game.setUp(hand: List<CardDef>, deck: List<CardDef> = emptyList()) = players[0].let { bot ->
        for (card in bot.hand) trash(card)
        for (card in bot.deck) trash(card)
        put(bot.deck, *deck.toTypedArray())
        put(bot.hand, *hand.toTypedArray())
        beginTurn(bot)
    }

    @Test
    fun `the bot plays Bank after its other Treasures`() = runBlocking {
        val game = botGame(Bank)
        val turn = game.setUp(hand = listOf(Bank, Gold, Copper))
        turn.buyPhase()
        assertEquals(3 + 1 + 3, game.coinsMade(turn))
    }

    @Test
    fun `the bot plays its best Treasure twice with Tiara`() = runBlocking {
        val game = botGame(Tiara)
        val turn = game.setUp(hand = listOf(Tiara, Copper, Gold))
        turn.buyPhase()
        assertEquals(6 + 1, game.coinsMade(turn))
    }

    @Test
    fun `the bot's Crystal Ball plays money, trashes a Curse, and discards a Victory card`() = runBlocking {
        val game = botGame(CrystalBall)
        val bot = game.players[0]
        val turn = game.setUp(hand = listOf(CrystalBall, CrystalBall, CrystalBall), deck = listOf(Province, Curse, Gold))
        turn.buyPhase()
        assertEquals(3 + 3, game.coinsMade(turn))
        assertEquals(listOf<CardDef>(Curse), game.trash.defs().filter { it == Curse })
        assertEquals(Province, bot.discard.defs().firstOrNull { it == Province })
    }

    @Test
    fun `after Tiara the bot puts a good gain onto its deck, but not a Victory card`() = runBlocking {
        val game = botGame(Tiara)
        val bot = game.players[0]
        val turn = game.setUp(hand = listOf(Tiara))
        turn.buyPhase() // plays Tiara; buys nothing with $0
        PlayerScope(game, bot).gain(Gold)
        assertEquals(Gold, bot.deck.top?.def)
        PlayerScope(game, bot).gain(Province)
        assertEquals(Province, bot.discard.top?.def)
    }
}
