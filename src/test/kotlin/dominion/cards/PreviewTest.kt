package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.Game
import dominion.game.Seat
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Preview cards from later expansions. Alice plays them on her turn, as in [BaseSetTest]. */
class PreviewTest {
    private val game = scriptedGame(players = 2)
    private val alice = game.players[0]
    private val turn = game.beginTurn(alice)

    private fun play(card: CardDef) = runBlocking { turn.play(game.put(alice.hand, card).single()) }

    @AfterTest
    fun everyScriptedAnswerWasUsed() {
        for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
    }

    @Test
    fun `Distant Lands goes to the Tavern mat and is worth 4 there`() {
        play(DistantLands)
        assertEquals(listOf<CardDef>(DistantLands), alice.tavernMat.map { it.def })
        assertTrue(alice.inPlay.isEmpty(), "so Clean-up won't discard it")
        assertEquals(4, game.score(alice))
    }

    @Test
    fun `Distant Lands anywhere else is worth nothing`() {
        game.put(alice.hand, DistantLands)
        game.put(alice.deck, DistantLands)
        game.put(alice.discard, DistantLands)
        assertEquals(0, game.score(alice))
    }

    @Test
    fun `a Distant Lands on the mat still counts as one of your cards`() {
        play(DistantLands)
        game.put(alice.discard, Gardens, Copper, Copper, Copper, Copper, Copper, Copper, Copper, Copper)
        assertEquals(4 + 1, game.score(alice), "Gardens sees 10 cards")
    }

    @Test
    fun `Throne Room plays Distant Lands twice, but it only moves once`() {
        game.put(alice.hand, DistantLands)
        alice.script.pick(DistantLands)
        play(ThroneRoom)
        assertEquals(1, alice.tavernMat.size)
        assertEquals(listOf<CardDef>(ThroneRoom), alice.inPlay.map { it.def })
        assertEquals(4, game.score(alice))
    }

    @Test
    fun `the log shows it going to the mat`() {
        play(DistantLands)
        val log = EventFormatter(game)
        assertTrue(game.events.mapNotNull(log::describe).any { it.trim() == "Alice puts Distant Lands on the Tavern mat" })
    }
}

class PreviewBotGameTest {
    @Test
    fun `bots can play games with Distant Lands, and only played ones score`() = runBlocking<Unit> {
        for (seed in 1..10) {
            val kingdom = listOf(DistantLands) + CURRENT_KINGDOM_CARDS.shuffled(Random(seed)).take(9)
            val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom, Random(seed))
            game.playToEnd(turnLimit = 300)
            assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
            for (player in game.players) {
                val cards = game.cardsOf(player).map { it.def }
                val expected = cards.count { it == Province } * 6 + cards.count { it == Duchy } * 3 +
                    cards.count { it == Estate } - cards.count { it == Curse } +
                    player.tavernMat.count { it.def == DistantLands } * 4 + otherVictoryPoints(game, cards)
                assertEquals(expected, game.score(player), "$player with $cards")
            }
        }
    }

    /** VP from kingdom Victory cards other than Distant Lands, worked out the old way. */
    private fun otherVictoryPoints(game: Game, cards: List<CardDef>) =
        cards.count { it == Gardens } * (cards.size / 10) + cards.count { it == Duke } * cards.count { it == Duchy } +
            cards.count { it == Farm || it == Nobles } * 2 + cards.count { it == Mill || it == GreatHall } * 1
}
