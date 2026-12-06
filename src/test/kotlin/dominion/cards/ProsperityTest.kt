package dominion.cards

import dominion.bots.BigMoneyBuyRules
import dominion.bots.SimpleBot
import dominion.bots.SimpleBuyRules
import dominion.card.CardDef
import dominion.card.CardType
import dominion.cli.EventFormatter
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.PlayerScope
import dominion.game.Seat
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Prosperity, and the cards its 2nd edition removed. Alice plays them on her turn, as in [BaseSetTest]. */
class ProsperityTest : CardTest(
    players = 2,
    kingdom = listOf(Mint, Watchtower, RoyalSeal, Workshop, Artisan, Replace, Witch, Ironworks),
) {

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
        assertEquals(listOf<CardDef>(Curse), game.trash.defs())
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
        assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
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
        assertEquals(listOf<CardDef>(Estate, Silver), game.trash.defs())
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
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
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

    // ---- Mint: a Treasure's copy, and trashing Treasures in play when gained ----

    @Test
    fun `Mint gains a copy of a Treasure revealed from the hand, which stays there`() {
        game.put(alice.hand, Gold, Estate)
        alice.script.pick(Gold)
        play(Mint)
        assertEquals(listOf<CardDef>(Gold, Estate), alice.hand.defs())
        assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
    }

    @Test
    fun `revealing a Treasure for Mint is optional`() {
        game.put(alice.hand, Silver)
        alice.script.pickNothing()
        play(Mint)
        assertTrue(alice.discard.isEmpty())
    }

    @Test
    fun `with no Treasure in hand, Mint asks nothing`() {
        game.put(alice.hand, Estate, Smithy)
        play(Mint) // the script would fail if asked
        assertTrue(alice.discard.isEmpty())
    }

    @Test
    fun `a Treasure with no copy in the Supply gains nothing`() {
        game.put(alice.hand, Astrolabe) // not in this game
        alice.script.pick(Astrolabe)
        play(Mint)
        assertTrue(alice.discard.isEmpty())
    }

    @Test
    fun `gaining Mint trashes the non-Duration Treasures you have in play`() = runBlocking {
        game.put(alice.inPlay, Copper, Silver, Astrolabe, Smithy)
        alice.gains(Mint)
        assertEquals(listOf<CardDef>(Copper, Silver), game.trash.defs())
        assertEquals(listOf<CardDef>(Astrolabe, Smithy), alice.inPlay.defs(), "a Duration Treasure, and an Action")
    }

    @Test
    fun `only the gainer's Treasures, on anyone's turn`() = runBlocking {
        game.put(alice.inPlay, Silver)
        game.put(bob.inPlay, Silver)
        bob.gains(Mint)
        assertEquals(listOf<CardDef>(Silver), alice.inPlay.defs())
        assertTrue(bob.inPlay.isEmpty())
    }

    @Test
    fun `buying Mint trashes the Treasures that paid for it, but keeps their $`() = runBlocking {
        game.put(alice.hand, Gold, Gold, Silver)
        alice.script.pick(Gold, Gold, Silver)
        alice.script.pick(Mint)
        turn.buyPhase()
        assertEquals(listOf<CardDef>(Gold, Gold, Silver), game.trash.defs())
        assertEquals(8 - 5, turn.coins)
        assertEquals(listOf<CardDef>(Mint), alice.discard.defs())
    }

    @Test
    fun `Mint's ability happens even if Watchtower trashed the Mint first`() = runBlocking {
        game.put(alice.inPlay, Silver)
        game.put(alice.hand, Watchtower)
        alice.script.pick(Watchtower) // both want to resolve: Watchtower first
        alice.script.pick(Mint) // trash the Mint
        alice.gains(Mint) // then Mint's own ability, the only one left, without asking
        assertEquals(listOf<CardDef>(Mint, Silver), game.trash.defs())
    }

    // ---- Charlatan (more in CharlatanTest) ----

    @Test
    fun `without Charlatan in the kingdom, a Curse isn't a Treasure and can't be played`() = runBlocking {
        game.put(alice.hand, Curse)
        alice.script.pickNothing() // buy nothing: the Curse was never offered to play
        turn.buyPhase()
        assertEquals(listOf<CardDef>(Curse), alice.hand.defs())
        assertEquals(listOf(CardType.CURSE), game.typesOf(Curse).toList())
    }

    // ---- Royal Seal, and abilities that have triggered ----

    @Test
    fun `Royal Seal makes $2 and can put a gained card onto the deck`() = runBlocking {
        play(RoyalSeal)
        assertEquals(2, turn.coins)
        alice.script.pick(RoyalSeal)
        alice.gains(Gold)
        assertEquals(Gold, alice.deck.top?.def)
        alice.script.pickNothing()
        alice.gains(Silver)
        assertEquals(Silver, alice.discard.top?.def, "it's optional")
    }

    @Test
    fun `Royal Seal in the hand does nothing`() = runBlocking {
        game.put(alice.hand, RoyalSeal)
        alice.gains(Silver) // the script would fail if asked
        assertEquals(Silver, alice.discard.top?.def)
    }

    @Test
    fun `Royal Seal and Watchtower compete for the same card`() = runBlocking {
        game.put(alice.inPlay, RoyalSeal)
        game.put(alice.hand, Watchtower)
        alice.script.pick(RoyalSeal) // Royal Seal first: Watchtower then can't find the card, so isn't offered
        alice.gains(Silver)
        assertEquals(Silver, alice.deck.top?.def)
    }

    @Test
    fun `once Watchtower has trashed the gained card, Royal Seal has nothing left to do, so isn't offered`() = runBlocking {
        game.put(alice.inPlay, RoyalSeal)
        game.put(alice.hand, Watchtower)
        alice.script.pick(Watchtower)
        alice.script.pick(Silver) // trash it
        alice.gains(Silver) // the script would fail if asked about Royal Seal
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
    }

    @Test
    fun `Royal Seal first puts the Mint onto the deck, then the Mint trashes the Royal Seal`() = runBlocking {
        game.put(alice.inPlay, RoyalSeal, Silver)
        alice.script.pick(RoyalSeal)
        alice.gains(Mint) // then Mint's ability, without asking
        assertEquals(Mint, alice.deck.top?.def)
        assertEquals(listOf<CardDef>(RoyalSeal, Silver), game.trash.defs())
    }

    @Test
    fun `a Royal Seal the Mint trashed first still puts the Mint onto the deck`() = runBlocking {
        // Mint 5: both abilities triggered on the gain, and a triggered ability resolves even if
        // what let it trigger (Royal Seal being in play) has changed by then.
        game.put(alice.inPlay, RoyalSeal, Silver)
        alice.script.pick(Mint) // Mint's ability first: it trashes the Royal Seal
        alice.script.pick(RoyalSeal) // which is still offered, from the trash
        alice.gains(Mint)
        assertEquals(Mint, alice.deck.top?.def)
        assertEquals(listOf<CardDef>(RoyalSeal, Silver), game.trash.defs())
    }
}

class ProsperityBotGameTest {
    @Test
    fun `the bot trashes junk and top-decks good cards with Watchtower`() = runBlocking {
        val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = listOf(Watchtower), Random(0))
        val bot = game.players[0]
        game.put(bot.hand, Watchtower)
        val scope = PlayerScope(game, bot)

        scope.gain(Curse)
        assertEquals(listOf<CardDef>(Curse), game.trash.defs())
        scope.gain(Gold)
        assertEquals(Gold, bot.deck.top?.def)
        scope.gain(Province)
        assertEquals(Province, bot.discard.top?.def, "a Victory card is left alone")
    }

    @Test
    fun `the bot copies its best Treasure with Mint`() = runBlocking {
        val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = listOf(Mint), Random(0))
        val bot = game.players[0]
        val turn = game.beginTurn(bot)
        for (card in bot.hand) game.trash(card)
        val mint = game.put(bot.hand, Mint, Copper, Silver, Gold).first()
        turn.play(mint)
        assertEquals(Gold, bot.discard.top?.def)
    }

    @Test
    fun `the bot buys Mint only when it would trash nothing but Coppers`() = runBlocking {
        val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = listOf(Mint), Random(0))
        val bot = game.players[0]
        val rules = SimpleBuyRules
        game.put(bot.inPlay, Copper, Copper, Copper, Copper, Copper)
        assertTrue(rules.priority(game, bot, Mint) > 0, "trashing Coppers is what Mint is for")
        game.put(bot.inPlay, Silver)
        assertEquals(0, rules.priority(game, bot, Mint), "but not a Silver")
    }

    @Test
    fun `bots can play games with every Prosperity card so far`() = runBlocking<Unit> {
        val prosperity = PROSPERITY + PROSPERITY_FIRST_EDITION
        var cursesPlayed = 0
        for (seed in 1..10) {
            // Half the kingdom from Prosperity, taking turns through the list so every card comes up.
            val ours = List(5) { prosperity[(seed * 5 + it) % prosperity.size] }.distinct()
            val kingdom = ours + CURRENT_KINGDOM_CARDS.shuffled(Random(seed)).take(10 - ours.size)
            val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom, Random(seed))
            game.playToEnd(turnLimit = 300)
            assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
            cursesPlayed += game.events.count { it is GameEvent.Played && it.card.def == Curse }
        }
        assertTrue(cursesPlayed > 0, "with Charlatan in some games, the bots should play some Curses for \$1")
    }

    @Test
    fun `bots play a Curse for $1 with Charlatan, but never buy one`() = runBlocking {
        val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = listOf(Charlatan), Random(0))
        val bot = game.players[0]
        val turn = game.beginTurn(bot)
        for (card in bot.hand) game.trash(card)
        game.put(bot.hand, Curse, Silver)
        turn.buyPhase()
        assertEquals(listOf<CardDef>(Curse, Silver), bot.inPlay.defs().sortedBy { it.name })
        assertEquals(1, game.cardsOf(bot).count { it.def == Curse }, "it bought something else, or nothing")
        assertEquals(0, SimpleBuyRules.priority(game, bot, Curse))
        assertEquals(0, BigMoneyBuyRules.priority(game, bot, Curse))
    }
}

/**
 * Charlatan, with a kingdom of its own: with it in the game, every Curse is also a Treasure
 * that makes $1, wherever it is (the rules' Charlatan entry).
 */
class CharlatanTest : CardTest(
    players = 2,
    kingdom = listOf(Charlatan, Mine, Bandit, Courtier, Moat, Mint, Militia, Workshop),
) {
    @Test
    fun `Charlatan makes $3 and the others gain a Curse`() {
        play(Charlatan)
        assertEquals(3, turn.coins)
        assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
    }

    @Test
    fun `Charlatan still makes $3 when there are no Curses left`() {
        val curses = game.supply.pileNamed(Curse.name)!!
        for (card in curses.toList()) game.trash(card)
        play(Charlatan)
        assertEquals(3, turn.coins)
        assertTrue(bob.discard.isEmpty())
    }

    @Test
    fun `Moat stops Charlatan's Curse`() {
        game.put(bob.hand, Moat)
        bob.script.pick(Moat)
        play(Charlatan)
        assertEquals(3, turn.coins)
        assertTrue(bob.discard.isEmpty())
    }

    @Test
    fun `a Curse is a Treasure and a Curse, in printed order`() {
        assertEquals(listOf(CardType.TREASURE, CardType.CURSE), game.typesOf(Curse).toList())
    }

    @Test
    fun `a Curse can be played in the Buy phase for $1, and is still worth -1 VP`() = runBlocking {
        game.put(alice.hand, Curse)
        alice.script.pick(Curse) // play it
        alice.script.pickNothing() // buy nothing
        turn.buyPhase()
        assertEquals(1, turn.coins)
        assertEquals(listOf<CardDef>(Curse), alice.inPlay.defs())
        assertEquals(-1, game.score(alice))
    }

    @Test
    fun `Mine can trash a Curse from hand for a Treasure costing up to $3`() {
        game.put(alice.hand, Curse)
        alice.script.pick(Curse)
        alice.script.pick(Silver)
        play(Mine)
        assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
        assertEquals(listOf<CardDef>(Curse), game.trash.defs())
    }

    @Test
    fun `Bandit trashes a revealed Curse, a Treasure other than Copper`() {
        game.put(bob.deck, Copper, Curse)
        bob.script.pick(Curse)
        play(Bandit)
        assertEquals(listOf<CardDef>(Curse), game.trash.defs())
        assertEquals(listOf<CardDef>(Copper), bob.discard.defs())
    }

    @Test
    fun `gaining Mint trashes Curses in play too`() = runBlocking {
        game.put(alice.inPlay, Curse, Copper)
        alice.gains(Mint)
        assertEquals(listOf<CardDef>(Curse, Copper), game.trash.defs())
    }

    @Test
    fun `Bank counts Curses in play as Treasures`() {
        game.put(alice.inPlay, Curse, Curse)
        play(Bank)
        assertEquals(3, turn.coins)
    }

    @Test
    fun `Courtier gives two choices for a revealed Curse`() {
        game.put(alice.hand, Curse)
        alice.script.pick(Curse)
        alice.script.options("+\$3", "+1 Buy")
        play(Courtier)
        assertEquals(3, turn.coins)
    }
}
