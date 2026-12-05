package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.game.CardChoice
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.Zone
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private fun Zone.defs(): List<CardDef> = map { it.def }

/** The trigger window: reacting to an Attack until everyone is done. Alice attacks with Militia. */
class ReactionTest {
    private val game = scriptedGame(players = 3)
    private val alice = game.players[0]
    private val bob = game.players[1]
    private val carol = game.players[2]
    private val turn = game.beginTurn(alice)

    private fun play(card: CardDef) = runBlocking { turn.play(game.put(alice.hand, card).single()) }

    @AfterTest
    fun everyScriptedAnswerWasUsed() {
        for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
    }

    @Test
    fun `a Moat drawn by Diplomat can be revealed to the same Attack`() {
        game.put(bob.deck, Moat, Estate) // Moat on top
        game.put(bob.hand, Diplomat, Copper, Copper, Copper, Copper)
        bob.script.pick(Diplomat)
        bob.script.pick(Estate, Copper, Copper) // draw Moat and Estate, discard 3
        bob.script.pick(Moat)                   // the window comes back to Bob: now he has a Moat

        play(Militia)

        assertEquals(listOf(Diplomat, Copper, Copper, Moat), bob.hand.defs(), "Moat protected Bob from Militia")
    }

    @Test
    fun `the same Diplomat can be revealed again while the hand is still 5 or more`() {
        game.put(bob.deck, Estate, Estate, Estate, Estate)
        game.put(bob.hand, Diplomat, Copper, Copper, Copper, Copper, Copper)
        bob.script.pick(Diplomat)                // 6 cards: draw 2, discard 3, leaves 5
        bob.script.pick(Estate, Estate, Copper)
        bob.script.pick(Diplomat)                // 5 cards: once more, leaves 4
        bob.script.pick(Estate, Estate, Copper)
        bob.script.pick(Copper)                  // Militia: down to 3

        play(Militia)

        assertEquals(listOf(Diplomat, Copper, Copper), bob.hand.defs())
    }

    @Test
    fun `when a later player reacts, earlier players get another chance`() {
        game.put(bob.hand, Moat, Copper, Copper, Copper)
        game.put(carol.deck, Estate, Estate)
        game.put(carol.hand, Diplomat, Copper, Copper, Copper, Copper)
        bob.script.pickNothing()                 // Bob waits...
        carol.script.pick(Diplomat)
        carol.script.pick(Estate, Estate, Copper)
        bob.script.pick(Moat)                    // ...and gets asked again after Carol reacts
        carol.script.pick(Copper)                // Militia: Carol down to 3

        play(Militia)

        assertEquals(4, bob.hand.size, "Bob's Moat protected him")
        assertEquals(listOf(Diplomat, Copper, Copper), carol.hand.defs())
    }

    @Test
    fun `a player isn't asked about their own Attack, or about a Moat that would change nothing`() {
        game.put(alice.hand, Moat)
        game.put(bob.hand, Moat, Moat)
        bob.script.pick(Moat) // the second Moat isn't offered: Bob is already unaffected

        play(Militia)

        assertEquals(2, bob.hand.size)
    }
}

class BotChoiceTest {
    private fun botGame(): Game =
        Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = listOf(Pawn, Smithy, WishingWell), Random(0), startingDeck = emptyList())

    @Test
    fun `the bot takes +1 Action from Pawn when it has another Action to play`() = runBlocking {
        val game = botGame()
        val bot = game.players[0]
        game.put(bot.deck, Copper, Copper, Copper, Copper, Copper)
        game.put(bot.hand, Pawn, Smithy)

        game.playTurn()

        val played = game.events.filterIsInstance<GameEvent.Played>().map { it.card.def }
        assertEquals(listOf(Pawn, Smithy), played.take(2))
    }

    @Test
    fun `the bot doesn't buy cards it plays badly`() = runBlocking {
        val game = botGame()
        val bot = game.players[0]
        val choices = listOfNotNull(game.supply.pileFor(WishingWell)?.top, game.supply.pileFor(Silver)?.top)
        val bought = SimpleBot().chooseCards(game, bot, CardChoice("Buy a card", Purpose.BUY, choices, 0, 1))
        assertEquals(listOf(Silver), bought.map { it.def })
    }

    @Test
    fun `bots reacting with Secret Chamber don't react forever`() = runBlocking<Unit> {
        val game = Game(
            listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())),
            kingdom = listOf(Militia, SecretChamber, Diplomat, Moat), Random(1),
            startingDeck = List(6) { Copper } + listOf(Estate, Militia, SecretChamber, Diplomat),
        )
        game.playToEnd(turnLimit = 300)
        assertTrue(game.isOver)
        val reveals = game.events.filterIsInstance<GameEvent.Revealed>().flatMap { it.cards }.map { it.def }
        assertTrue(SecretChamber in reveals, "the bots should have reacted with Secret Chamber at least once")
    }
}
