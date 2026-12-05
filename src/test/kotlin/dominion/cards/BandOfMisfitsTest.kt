package dominion.cards

import dominion.card.CardDef
import dominion.bots.SimpleBot
import dominion.cli.EventFormatter
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Seat
import dominion.game.SupplyPile
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Band of Misfits plays a card from the Supply, leaving it there. Alice plays it on her turn. */
class BandOfMisfitsTest {
    private val game = scriptedGame(
        players = 2,
        kingdom = listOf(BandOfMisfits, Smithy, Feast, MiningVillage, Conspirator, Militia, Moat, ThroneRoom, Workshop, Village, Market),
    )
    private val alice = game.players[0]
    private val bob = game.players[1]
    private val turn = game.beginTurn(alice)

    private fun play(card: CardDef) = runBlocking { turn.play(game.put(alice.hand, card).single()) }

    private fun pileSize(card: CardDef) = game.supply.pileNamed(card.name)!!.size

    @AfterTest
    fun everyScriptedAnswerWasUsed() {
        for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
    }

    @Test
    fun `it plays a card from the Supply, which stays on its pile`() {
        game.put(alice.deck, Copper, Copper, Copper)
        val smithies = pileSize(Smithy)
        alice.script.pick(Smithy)

        play(BandOfMisfits)

        assertEquals(3, alice.hand.size, "Smithy's +3 Cards")
        assertEquals(smithies, pileSize(Smithy), "the Smithy never left its pile")
        assertEquals(listOf<CardDef>(BandOfMisfits), alice.inPlay.map { it.def }, "so Clean-up won't discard the Smithy")
        assertEquals(1, turn.actions, "Smithy gives no Actions (the test plays Band of Misfits without spending one)")
        val played = game.events.filterIsInstance<GameEvent.Played>().last()
        assertTrue(played.leftIn is SupplyPile)
        val log = EventFormatter(game)
        assertTrue(game.events.mapNotNull(log::describe).any { it.trim() == "Alice plays Smithy from the Supply, leaving it there" })
    }

    @Test
    fun `only cheaper non-Command Actions can be chosen`() {
        alice.script.pick(Market) // costs $5, the same as Band of Misfits
        assertFailsWith<AssertionError> { play(BandOfMisfits) }
        alice.script.pick(BandOfMisfits) // a Command: it can't play itself
        assertFailsWith<AssertionError> { play(BandOfMisfits) }
        alice.script.pick(Silver) // not an Action
        assertFailsWith<AssertionError> { play(BandOfMisfits) }
    }

    @Test
    fun `a Feast played from the Supply can't trash itself, but still gains`() {
        val feasts = pileSize(Feast)
        alice.script.pick(Feast)
        alice.script.pick(Market)

        play(BandOfMisfits)

        assertEquals(feasts, pileSize(Feast))
        assertTrue(game.trash.isEmpty(), "it lost track of the Feast from the start")
        assertEquals(listOf<CardDef>(Market), alice.discard.map { it.def })
    }

    @Test
    fun `a Mining Village played from the Supply doesn't offer to trash itself`() {
        game.put(alice.deck, Copper)
        alice.script.pick(MiningVillage) // and no yes/no question follows

        play(BandOfMisfits)

        assertEquals(1 + 2, turn.actions)
        assertEquals(0, turn.coins)
        assertTrue(game.trash.isEmpty())
    }

    @Test
    fun `Workshop played from the Supply can gain itself, since gaining moves it`() {
        alice.script.pick(Workshop)
        alice.script.pick(Workshop) // the very card being played: it's on top of the pile

        play(BandOfMisfits)

        assertEquals(listOf<CardDef>(Workshop), alice.discard.map { it.def })
    }

    @Test
    fun `Throne Room plays Band of Misfits twice, choosing a card each time`() {
        game.put(alice.deck, Copper, Copper, Copper, Copper)
        game.put(alice.hand, BandOfMisfits)
        alice.script.pick(BandOfMisfits)
        alice.script.pick(Village)
        alice.script.pick(Smithy)

        play(ThroneRoom)

        assertEquals(1 + 2, turn.actions, "Village's +2 Actions")
        assertEquals(4, alice.hand.size, "Village's +1 Card and Smithy's +3")
        assertEquals(listOf<CardDef>(ThroneRoom, BandOfMisfits), alice.inPlay.map { it.def })
    }

    @Test
    fun `a Throne Room from the Supply plays a card from your hand twice`() {
        game.put(alice.hand, Feast)
        alice.script.pick(ThroneRoom)
        alice.script.pick(Feast)
        alice.script.pick(Market)
        alice.script.pick(Market)

        play(BandOfMisfits)

        assertEquals(listOf<CardDef>(Feast), game.trash.map { it.def }, "the Feast from hand was put into play, so it can trash itself once")
        assertEquals(listOf<CardDef>(Market, Market), alice.discard.map { it.def })
    }

    @Test
    fun `the card it plays counts as a play for Conspirator`() {
        game.put(alice.deck, Copper, Copper)
        play(Village)
        alice.script.pick(Conspirator)

        play(BandOfMisfits) // Village, Band of Misfits, Conspirator: 3 Actions played

        assertEquals(1 + 2 + 1, turn.actions, "Village's +2, then Conspirator's +1")
        assertEquals(2, turn.coins)
    }

    @Test
    fun `an Attack played from the Supply can still be reacted to`() {
        game.put(bob.hand, Moat, Copper, Copper, Copper, Copper)
        alice.script.pick(Militia)
        bob.script.pick(Moat)

        play(BandOfMisfits)

        assertEquals(5, bob.hand.size, "Moat protected Bob")
        assertEquals(2, turn.coins)
    }
}

class BandOfMisfitsBotTest {
    /** Has the bot play Band of Misfits with [inHand] in hand, and returns the Supply card it chose. */
    private fun botPlaysBandOfMisfits(kingdom: List<CardDef>, vararg inHand: CardDef): CardDef = runBlocking {
        val game = Game(listOf(Seat("Bot", SimpleBot()), Seat("Other", SimpleBot())), kingdom, Random(0), startingDeck = emptyList())
        val bot = game.players[0]
        val turn = game.beginTurn(bot)
        game.put(bot.deck, Copper, Copper, Copper, Copper, Copper, Copper, Copper)
        game.put(bot.hand, *inHand)
        turn.play(game.put(bot.hand, BandOfMisfits).single())
        game.events.filterIsInstance<GameEvent.Played>().single { it.leftIn != null }.card.def
    }

    private val kingdom = listOf<CardDef>(BandOfMisfits, Smithy, Village, Lurker, ThroneRoom)

    @Test
    fun `with no Action in hand, the bot plays the strongest terminal`() {
        assertEquals(Smithy, botPlaysBandOfMisfits(kingdom), "not Throne Room, with nothing to play twice")
    }

    @Test
    fun `with an Action in hand, the bot plays a non-terminal so it can play that too`() {
        assertEquals(ThroneRoom, botPlaysBandOfMisfits(kingdom, Smithy), "Throne Room plays the Smithy twice")
        assertEquals(Village, botPlaysBandOfMisfits(kingdom - ThroneRoom, Smithy))
    }
}
