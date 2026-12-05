package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.card.Treasure
import dominion.cli.EventFormatter
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.PlayerScope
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
    private val game = scriptedGame(players = 2, kingdom = listOf(Watchtower, Workshop, Artisan, Replace, Witch, Ironworks))
    private val alice = game.players[0]
    private val bob = game.players[1]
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

    // ---- Snowy Village ----

    @Test
    fun `Snowy Village gives its own +4 Actions, then ignores the rest`() {
        game.put(alice.deck, Copper, Copper, Copper)
        play(SnowyVillage)
        assertEquals(1 + 4, turn.actions)
        assertEquals(2, turn.buys)
        assertEquals(1, alice.hand.size)

        play(Village)
        assertEquals(5, turn.actions, "Village's +2 Actions are ignored")
        assertEquals(2, alice.hand.size, "but its +1 Card isn't")

        play(SnowyVillage)
        assertEquals(5, turn.actions, "so are a second Snowy Village's")
        assertEquals(3, turn.buys)
    }

    @Test
    fun `Actions already in the pool are kept`() {
        game.put(alice.deck, Copper, Copper)
        play(Village)
        assertEquals(3, turn.actions)
        play(SnowyVillage)
        assertEquals(7, turn.actions)
    }

    @Test
    fun `Throne Room on Snowy Village gets the +4 Actions once`() {
        game.put(alice.deck, Copper, Copper)
        game.put(alice.hand, SnowyVillage)
        alice.script.pick(SnowyVillage)
        play(ThroneRoom)
        assertEquals(5, turn.actions)
        assertEquals(3, turn.buys)
        assertEquals(2, alice.hand.size)
    }

    @Test
    fun `Pawn's +1 Action is ignored too`() {
        game.put(alice.deck, Copper)
        play(SnowyVillage)
        alice.script.options("+1 Action", "+1 Buy")
        play(Pawn)
        assertEquals(5, turn.actions)
        assertEquals(3, turn.buys)
    }

    @Test
    fun `next turn, +Actions count again`() = runBlocking {
        game.put(alice.deck, Copper, Copper)
        play(SnowyVillage)
        val nextTurn = game.beginTurn(alice)
        nextTurn.play(game.put(alice.hand, Village).single())
        assertEquals(3, nextTurn.actions)
    }

    // ---- Watchtower ----

    @Test
    fun `Watchtower draws until 6 cards in hand`() {
        game.put(alice.deck, *Array(8) { Copper })
        game.put(alice.hand, Estate, Estate)
        play(Watchtower)
        assertEquals(6, alice.hand.size)
    }

    @Test
    fun `Watchtower trashes a Curse gained on someone else's turn`() {
        game.put(alice.deck, Copper, Copper)
        game.put(bob.hand, Watchtower)
        bob.script.pick(Watchtower) // reveal it
        bob.script.pick(Curse) // trash the Curse
        play(Witch)
        assertEquals(listOf<CardDef>(Curse), game.trash.map { it.def })
        assertTrue(bob.discard.isEmpty())
    }

    @Test
    fun `Watchtower puts a gained card onto the deck, and the log says so`() {
        game.put(alice.hand, Watchtower)
        alice.script.pick(Silver) // Workshop's gain
        alice.script.pick(Watchtower)
        alice.script.pickNothing() // don't trash: onto the deck
        play(Workshop)
        assertEquals(Silver, alice.deck.top?.def)
        assertTrue(alice.discard.isEmpty())
        val log = EventFormatter(game)
        assertTrue(game.events.mapNotNull(log::describe).any { it.trim() == "Alice puts Silver onto their deck" })
    }

    @Test
    fun `revealing Watchtower is optional`() {
        game.put(alice.hand, Watchtower)
        alice.script.pick(Silver)
        alice.script.pickNothing() // don't reveal
        play(Workshop)
        assertEquals(listOf<CardDef>(Silver), alice.discard.map { it.def })
    }

    @Test
    fun `a second Watchtower isn't offered once the first has moved the card`() {
        game.put(alice.hand, Watchtower, Watchtower)
        alice.script.pick(Silver)
        alice.script.pick(Watchtower)
        alice.script.pickNothing()
        play(Workshop) // the script would fail if asked about the second Watchtower
        assertEquals(Silver, alice.deck.top?.def)
    }

    @Test
    fun `after Watchtower trashes the gained card, Replace has lost track of it`() {
        game.put(alice.hand, Watchtower, Estate)
        alice.script.pick(Estate) // Replace trashes the Estate...
        alice.script.pick(Silver) // ...and gains a Silver, which would go onto the deck
        alice.script.pick(Watchtower)
        alice.script.pick(Silver) // but Watchtower trashes it first
        play(Replace)
        assertEquals(listOf<CardDef>(Estate, Silver), game.trash.map { it.def })
        assertTrue(alice.deck.isEmpty(), "Replace couldn't pull the Silver back out of the trash")
    }

    @Test
    fun `Ironworks still gives +$1 for a Silver that Watchtower trashed`() {
        game.put(alice.hand, Watchtower)
        alice.script.pick(Silver)
        alice.script.pick(Watchtower)
        alice.script.pick(Silver)
        play(Ironworks)
        assertEquals(1, turn.coins)
        assertEquals(listOf<CardDef>(Silver), game.trash.map { it.def })
    }

    @Test
    fun `a Watchtower gained to the hand can react to its own gain`() {
        alice.script.pick(Watchtower) // Artisan gains it to the hand
        alice.script.pick(Watchtower) // reveal that same Watchtower
        alice.script.pickNothing() // onto the deck
        play(Artisan) // then Artisan has no card in hand to put on the deck, so it doesn't ask
        assertEquals(Watchtower, alice.deck.top?.def)
        assertTrue(alice.hand.isEmpty())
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
    fun `the bot plays Snowy Village after its other villages`() = runBlocking {
        val game = Game(
            listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())),
            kingdom = listOf(SnowyVillage, Village, Smithy), Random(0), startingDeck = emptyList(),
        )
        val bot = game.players[0]
        game.put(bot.deck, *Array(10) { Copper })
        game.put(bot.hand, SnowyVillage, Smithy, Village)

        game.playTurn()

        val played = game.events.filterIsInstance<GameEvent.Played>().map { it.card.def }.filter { it !is Treasure }
        assertEquals(listOf(Village, SnowyVillage, Smithy), played)
    }

    @Test
    fun `the bot trashes junk and top-decks good cards with Watchtower`() = runBlocking {
        val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = listOf(Watchtower), Random(0))
        val bot = game.players[0]
        game.put(bot.hand, Watchtower)
        val scope = PlayerScope(game, bot)

        scope.gain(Curse)
        assertEquals(listOf<CardDef>(Curse), game.trash.map { it.def })
        scope.gain(Gold)
        assertEquals(Gold, bot.deck.top?.def)
        scope.gain(Province)
        assertEquals(Province, bot.discard.top?.def, "a Victory card is left alone")
    }

    @Test
    fun `bots can play games with Snowy Village and Watchtower`() = runBlocking<Unit> {
        for (seed in 1..10) {
            val kingdom = listOf(SnowyVillage, Watchtower) + CURRENT_KINGDOM_CARDS.shuffled(Random(seed)).take(8)
            val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom, Random(seed))
            game.playToEnd(turnLimit = 300)
            assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
        }
    }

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
