package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.bots.SimpleBot
import dominion.cli.EventFormatter
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Play
import dominion.game.Seat
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Outpost and extra turns. Unlike most card tests these play whole turns through
 * [dominion.game.Game.playTurn], since what matters happens between turns. Alice's deck is all
 * Copper, so the number of cards drawn shows what Clean-up did.
 *
 * Each turn asks its player to play Treasures (if they have any) and to buy a card (Copper and
 * Curse cost $0, so always): the scripts answer `pickNothing()` to those.
 */
class OutpostTest {
    private val game = scriptedGame(players = 2, kingdom = listOf(Outpost, ThroneRoom, Caravan, Village))
    private val alice = game.players[0]
    private val bob = game.players[1]

    init {
        repeat(20) { game.put(alice.deck, Copper) }
    }

    @AfterTest
    fun everyScriptedAnswerWasUsed() {
        for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
    }

    private fun playTurn() = runBlocking { game.playTurn() }

    /** Who took each turn so far, with "+" for an extra turn: "Alice", "Alice+", "Bob". */
    private fun turns(): List<String> =
        game.events.filterIsInstance<GameEvent.TurnStarted>().map { game.player(it.player).name + if (it.extra) "+" else "" }

    /** Everything that happened in turn [n] (counting from 1), up to the start of the next. */
    private fun eventsOf(n: Int): List<GameEvent> {
        val starts = game.events.indices.filter { game.events[it] is GameEvent.TurnStarted }
        return game.events.subList(starts[n - 1], starts.getOrElse(n) { game.events.size })
    }

    private fun drawnIn(n: Int) = eventsOf(n).count { it is GameEvent.Moved && it.reason == MoveReason.DRAW }

    /** Alice's cards discarded from play in turn [n]: in its Clean-up, whoever's turn it was. */
    private fun discardedFromPlayIn(n: Int): List<CardDef> = eventsOf(n)
        .filterIsInstance<GameEvent.Moved>()
        .filter { it.reason == MoveReason.DISCARD && it.from === alice.inPlay }
        .map { it.card.def }

    /** Alice's answers for a turn with only Coppers in hand: play none, buy nothing. */
    private fun aliceJustEndsTurn() {
        alice.script.pickNothing()
        alice.script.pickNothing()
    }

    @Test
    fun `Outpost gives an extra turn with a 3-card hand, and is discarded in its Clean-up`() {
        game.put(alice.hand, Outpost)
        alice.script.pick(Outpost)
        alice.script.pickNothing() // buy nothing; the hand is empty, so no Treasures to play
        aliceJustEndsTurn() // the extra turn

        playTurn()

        assertEquals(listOf("Alice", "Alice+"), turns())
        assertEquals(3, drawnIn(1), "Clean-up drew 3 for the extra turn")
        assertEquals(emptyList(), discardedFromPlayIn(1), "Outpost stayed in play")
        assertEquals(listOf<CardDef>(Outpost), discardedFromPlayIn(2))
        assertEquals(5, drawnIn(2), "a normal Clean-up after the extra turn")
        assertEquals(bob, game.currentPlayer, "then it's Bob's turn")
    }

    @Test
    fun `the log marks the extra turn`() {
        game.put(alice.hand, Outpost)
        alice.script.pick(Outpost)
        alice.script.pickNothing()
        aliceJustEndsTurn()
        playTurn()

        val log = EventFormatter(game)
        assertTrue(game.events.mapNotNull(log::describe).any { it.trim() == "=== Turn 2: Alice (extra turn) ===" })
    }

    @Test
    fun `an Outpost played on the extra turn gives no third turn, and stays in play until Bob's Clean-up`() {
        game.put(alice.hand, Outpost)
        game.put(alice.deck, Outpost) // on top, so it's in the extra turn's hand
        alice.script.pick(Outpost)
        alice.script.pickNothing()
        alice.script.pick(Outpost) // the extra turn
        aliceJustEndsTurn()

        playTurn()
        assertEquals(listOf("Alice", "Alice+"), turns())
        assertEquals(3, drawnIn(2), "it still makes Clean-up draw 3")
        assertEquals(listOf<CardDef>(Outpost), alice.inPlay.defs())

        bob.script.pickNothing()
        playTurn()
        assertEquals(listOf("Alice", "Alice+", "Bob"), turns())
        assertEquals(listOf<CardDef>(Outpost), discardedFromPlayIn(3), "discarded in the next Clean-up, though it's Bob's")
        assertTrue(Outpost in alice.discard.defs(), "into Alice's discard pile")
    }

    @Test
    fun `Throne Room + Outpost gives one extra turn, and both stay in play until the next Clean-up`() {
        game.put(alice.hand, ThroneRoom, Outpost)
        alice.script.pick(ThroneRoom)
        alice.script.pick(Outpost)
        alice.script.pickNothing()
        aliceJustEndsTurn()

        playTurn()
        assertEquals(listOf("Alice", "Alice+"), turns(), "the replay's turn would be a third in a row")
        assertEquals(emptyList(), discardedFromPlayIn(2), "the replay's ability was still to come in that Clean-up")

        bob.script.pickNothing()
        playTurn()
        assertEquals(setOf<CardDef>(ThroneRoom, Outpost), discardedFromPlayIn(3).toSet())
    }

    @Test
    fun `with two Outposts, Alice picks which goes first, and the other is discarded a turn later`() {
        game.put(alice.hand, Village, Outpost, Outpost)
        alice.script.pick(Village)
        alice.script.pick(Outpost)
        alice.script.pick(Outpost)
        aliceJustEndsTurn() // Village drew a Copper
        alice.script.pick(Outpost) // end of turn: which ability first
        aliceJustEndsTurn()

        playTurn()
        assertEquals(listOf("Alice", "Alice+"), turns())
        assertEquals(listOf<CardDef>(Village), discardedFromPlayIn(1))
        assertEquals(listOf<CardDef>(Outpost), discardedFromPlayIn(2))

        bob.script.pickNothing()
        playTurn()
        assertEquals(listOf<CardDef>(Outpost), discardedFromPlayIn(3))
    }

    @Test
    fun `no extra turn once the game has ended`() {
        val provinces = game.supply.pileNamed(Province.name)!!
        for (card in provinces.toList().drop(1)) game.trash(card)
        game.put(alice.hand, Outpost, Gold, Gold, Gold)
        alice.script.pick(Outpost)
        alice.script.pick(Gold, Gold, Gold)
        alice.script.pick(Province) // the last one

        playTurn()
        assertTrue(game.isOver)
        assertEquals(listOf("Alice"), turns())
        assertEquals(3, drawnIn(1), "Clean-up still drew 3")
    }

    @Test
    fun `an Outpost moved out of play still makes Clean-up draw 3, but gives no extra turn`() {
        // The 2025 rule: the extra turn is a later ability, and it stops if Outpost lost track.
        val outpost = game.put(alice.hand, Outpost).single()
        val turn = game.beginTurn(alice)
        runBlocking {
            turn.play(outpost)
            game.move(outpost, alice.hand) // as if something returned it from play
            turn.cleanUp()
            game.betweenTurns(alice)
        }
        assertEquals(emptyList(), turns(), "no extra turn")
        assertEquals(3, alice.hand.size)
    }

    @Test
    fun `start-of-turn abilities happen at the start of the extra turn`() {
        game.put(alice.hand, Caravan, Outpost)
        alice.script.pick(Caravan)
        alice.script.pick(Outpost)
        aliceJustEndsTurn() // Caravan drew a Copper
        aliceJustEndsTurn()

        playTurn()
        assertEquals(1 + 3, drawnIn(1))
        assertEquals(1 + 5, drawnIn(2), "Caravan's +1 Card, then Clean-up")
        assertEquals(setOf<CardDef>(Caravan, Outpost), discardedFromPlayIn(2).toSet())
    }

    // ---- An extra turn with no limit, from a card that isn't a Duration ----

    /**
     * Not a real card: an Action that gives an extra turn with no limit on turns in a row, like the
     * Seize the Day Event. It isn't a Duration, so nothing keeps it in play or stops its turn.
     */
    private object Seizer : CardDef("Seizer", 0), Action {
        override suspend fun Play.effect() = takeExtraTurn(player)
    }

    /** Alice plays Village, Outpost and Seizer, then picks which extra turn to take first. */
    private fun playOutpostAndSeizer(first: CardDef) {
        game.put(alice.hand, Village, Outpost, Seizer)
        alice.script.pick(Village)
        alice.script.pick(Outpost)
        alice.script.pick(Seizer)
        aliceJustEndsTurn() // Village drew a Copper
        alice.script.pick(first)
    }

    @Test
    fun `the limit is the card's own, so taking the unlimited turn last gives three turns in a row`() {
        playOutpostAndSeizer(first = Outpost)
        aliceJustEndsTurn() // Outpost's turn
        aliceJustEndsTurn() // Seizer's turn: a third in a row
        playTurn()
        assertEquals(listOf("Alice", "Alice+", "Alice+"), turns())
    }

    @Test
    fun `taking the unlimited turn first means Outpost's would be the third, so it doesn't happen`() {
        playOutpostAndSeizer(first = Seizer)
        aliceJustEndsTurn() // Seizer's turn
        playTurn()
        assertEquals(listOf("Alice", "Alice+"), turns())
    }

    @Test
    fun `if the game ends during the first extra turn, the other one doesn't happen`() {
        val provinces = game.supply.pileNamed(Province.name)!!
        for (card in provinces.toList().drop(1)) game.trash(card)
        game.put(alice.deck, Gold, Gold, Gold, Copper) // Village draws the Copper; Outpost's 3-card hand is the Golds
        playOutpostAndSeizer(first = Outpost)
        alice.script.pick(Gold, Gold, Gold)
        alice.script.pick(Province) // the last one
        playTurn()
        assertTrue(game.isOver)
        assertEquals(listOf("Alice", "Alice+"), turns(), "Seizer's ability had triggered, but the game ended first")
    }

    @Test
    fun `a card that isn't a Duration is discarded as usual, though its extra turn is still to come`() {
        playOutpostAndSeizer(first = Outpost)
        aliceJustEndsTurn()
        aliceJustEndsTurn()
        playTurn()
        assertEquals(setOf<CardDef>(Village, Seizer), discardedFromPlayIn(1).toSet())
    }
}

class OutpostBotTest {
    @Test
    fun `bots finish games with Outpost, taking extra turns`() = runBlocking {
        var extraTurns = 0
        var games = 0
        for (seed in 1..20) {
            val game = Game(
                listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())),
                kingdom = listOf(Outpost, Village, Smithy, Caravan, Market, Militia, Moat, Cellar, Workshop, Festival),
                random = Random(seed),
            )
            game.playToEnd(turnLimit = 300)
            if (game.isOver) games += 1
            extraTurns += game.events.count { it is GameEvent.TurnStarted && it.extra }
        }
        println("Outpost: $extraTurns extra turns in $games finished games")
        assertEquals(20, games)
        assertTrue(extraTurns > 0)
    }
}
