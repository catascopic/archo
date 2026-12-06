package dominion.cards

import dominion.bots.SimpleBot
import dominion.game.Game
import dominion.game.Seat
import dominion.game.CardTest
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Like [BaseSetTest]: a three-player game with empty zones, where Alice plays one card. */
class IntrigueTest : CardTest(kingdom = listOf(Village, Smithy, Mill, Farm)) {

    // ---- Costs and values that change for a turn ----

    @Test
    fun `Bridge makes everything cost $1 less this turn, but not below 0`() {
        play(Bridge)
        assertEquals(2, game.costOf(Silver))
        assertEquals(0, game.costOf(Copper))
        assertEquals(2, turn.buys)

        game.beginTurn(bob)
        assertEquals(3, game.costOf(Silver), "the change ends with Alice's turn")
    }

    @Test
    fun `Throne Room on Bridge takes $2 off`() {
        game.put(alice.hand, Bridge)
        alice.script.pick(Bridge)
        play(ThroneRoom)
        assertEquals(6, game.costOf(Province))
    }

    @Test
    fun `Coppersmith makes Coppers worth $2 this turn`() {
        val (copper, silver) = game.put(alice.hand, Copper, Silver)
        play(Coppersmith)
        runBlocking {
            turn.play(copper)
            turn.play(silver)
        }
        assertEquals(4, turn.coins)
    }

    // ---- Reactions ----

    @Test
    fun `Moat is revealed when Minion is played, even if Minion doesn't attack`() {
        game.put(bob.hand, Moat)
        bob.script.pick(Moat)
        alice.script.option("+\$2")

        play(Minion)

        assertEquals(2, turn.coins)
    }

    @Test
    fun `Minion's attack hits other players with 5 or more cards`() {
        game.put(alice.deck, Copper, Copper, Copper, Copper)
        game.put(alice.hand, Estate)
        game.put(bob.deck, Silver, Silver, Silver, Silver)
        game.put(bob.hand, Estate, Estate, Estate, Estate, Estate)
        game.put(carol.hand, Estate, Estate, Estate, Estate)
        alice.script.option("Discard your hand, +4 Cards; others with 5+ cards in hand discard theirs and draw 4")

        play(Minion)

        assertEquals(List(4) { Copper }, alice.hand.defs())
        assertEquals(List(4) { Silver }, bob.hand.defs())
        assertEquals(4, carol.hand.size, "Carol had only 4 cards")
        assertEquals(2, turn.actions)
    }

    @Test
    fun `Diplomat reacts from a hand of 5 by drawing 2 and discarding 3`() {
        game.put(bob.deck, Estate, Estate)
        game.put(bob.hand, Diplomat, Copper, Copper, Copper, Copper)
        bob.script.pick(Diplomat)
        bob.script.pick(Estate, Estate, Copper) // Diplomat's discard; now 4 cards, so it isn't offered again
        bob.script.pick(Copper)                 // then Militia's, down to 3

        play(Militia)

        assertEquals(listOf(Diplomat, Copper, Copper), bob.hand.defs())
    }

    @Test
    fun `Diplomat can't be revealed from a hand of 4`() {
        game.put(bob.hand, Diplomat, Copper, Copper, Copper)
        bob.script.pick(Copper) // Militia's discard; no reveal question first

        play(Militia)

        assertEquals(3, bob.hand.size)
    }

    @Test
    fun `Diplomat gives +2 Actions only if the hand is then 5 cards or fewer`() {
        game.put(alice.deck, Copper, Copper)
        game.put(alice.hand, Estate, Estate, Estate)
        play(Diplomat)
        assertEquals(3, turn.actions)

        game.put(alice.deck, Copper, Copper)
        play(Diplomat)
        assertEquals(3, turn.actions, "7 cards in hand: no more Actions")
    }

    // ---- Moving cards in new ways ----

    @Test
    fun `Masquerade passes cards between hands, which changes who owns them`() {
        game.put(alice.deck, Copper, Copper)
        val gold = game.put(alice.hand, Gold).single()
        game.put(bob.hand, Estate)
        alice.script.pick(Gold)   // to Bob
        bob.script.pick(Estate)   // to Alice: Carol has no cards, so she's skipped
        alice.script.pick(Estate) // Masquerade's trash

        play(Masquerade)

        assertEquals(listOf(Gold), bob.hand.defs())
        assertEquals(bob, game.ownerOf(gold))
        assertEquals(listOf(Estate), game.trash.defs())
        assertEquals(listOf(Copper, Copper), alice.hand.defs())
    }

    @Test
    fun `Lurker trashes an Action from the Supply, and another gains it back from the trash`() {
        alice.script.option("Trash an Action card from the Supply")
        alice.script.pick(Smithy)
        play(Lurker)
        assertEquals(listOf(Smithy), game.trash.defs())

        alice.script.option("Gain an Action card from the trash")
        alice.script.pick(Smithy)
        play(Lurker)
        assertEquals(listOf(Smithy), alice.discard.defs())
        assertTrue(game.trash.isEmpty())
    }

    @Test
    fun `Secret Passage puts a card into the middle of the deck without covering the top card`() {
        game.put(alice.deck, Estate, Estate, Duchy, Copper, Silver) // Silver on top
        val topBefore = game.track(alice.deck.toList()[2]) // the Duchy, on top once Silver and Copper are drawn
        alice.script.pick(Silver)
        alice.script.option("Under the top card")

        play(SecretPassage)

        assertEquals(listOf(Estate, Estate, Silver, Duchy), alice.deck.defs())
        assertTrue(game.isTrackable(topBefore), "the Duchy is still on top, so it hasn't lost track")
    }

    @Test
    fun `Secret Passage can put the card on the bottom`() {
        game.put(alice.deck, Estate, Duchy, Copper, Silver) // Silver and Copper are drawn
        alice.script.pick(Silver)
        alice.script.option("On the bottom")
        play(SecretPassage)
        assertEquals(listOf(Silver, Estate, Duchy), alice.deck.defs())
    }

    @Test
    fun `with an empty deck Secret Passage doesn't ask where`() {
        game.put(alice.deck, Copper, Silver) // both drawn
        game.put(alice.hand, Gold)
        alice.script.pick(Gold)
        play(SecretPassage) // only one place for it: no question
        assertEquals(listOf(Gold), alice.deck.defs())
    }

    @Test
    fun `Swindler trashes the top card and the attacker picks a replacement of the same cost`() {
        game.put(bob.deck, Silver)
        alice.script.pick(Village) // costs $3, like the Silver

        play(Swindler)

        assertEquals(listOf(Silver), game.trash.defs())
        assertEquals(listOf(Village), bob.discard.defs())
        assertEquals(2, turn.coins)
    }

    @Test
    fun `Torturer lets each victim choose`() {
        game.put(bob.hand, Copper, Estate, Estate)
        bob.script.option("Discard 2 cards")
        bob.script.pick(Estate, Estate)
        carol.script.option("Gain a Curse to your hand")

        play(Torturer)

        assertEquals(listOf(Copper), bob.hand.defs())
        assertEquals(listOf(Curse), carol.hand.defs())
    }

    @Test
    fun `Replace gaining a Farm puts it on the deck and gives out Curses`() {
        game.put(alice.hand, Gold)
        alice.script.pick(Gold)
        alice.script.pick(Farm)

        play(Replace)

        assertEquals(Farm, alice.deck.top?.def)
        assertEquals(listOf(Curse), bob.discard.defs())
        assertEquals(listOf(Curse), carol.discard.defs())
    }

    @Test
    fun `Patrol takes Victory cards and Curses, and puts the rest back`() {
        game.put(alice.deck, Silver, Curse, Estate, Gold, Copper, Copper, Copper) // 3 Coppers on top
        alice.script.order(Gold, Silver)

        play(Patrol)

        assertEquals(listOf(Copper, Copper, Copper, Estate, Curse), alice.hand.defs())
        assertEquals(listOf(Silver, Gold), alice.deck.defs())
    }

    @Test
    fun `Wishing Well puts the top card in hand if it was named`() {
        game.put(alice.deck, Gold, Copper)
        alice.script.option("Gold")

        play(WishingWell)

        assertEquals(listOf(Copper, Gold), alice.hand.defs())
    }

    // ---- Choices ----

    @Test
    fun `Pawn's two choices`() {
        game.put(alice.deck, Copper)
        alice.script.options("+\$1", "+1 Card") // chosen together, in any order

        play(Pawn)

        assertEquals(1, alice.hand.size)
        assertEquals(1, turn.coins)
        assertEquals(1, turn.actions)
    }

    @Test
    fun `Courtier gives one choice per type of the revealed card`() {
        game.put(alice.hand, Mill) // Action and Victory: two choices
        alice.script.pick(Mill)
        alice.script.options("Gain a Gold", "+\$3")

        play(Courtier)

        assertEquals(3, turn.coins)
        assertEquals(listOf(Gold), alice.discard.defs())
    }

    @Test
    fun `Steward can trash 2 cards`() {
        game.put(alice.hand, Copper, Estate, Gold)
        alice.script.option("Trash 2 cards from your hand")
        alice.script.pick(Copper, Estate)

        play(Steward)

        assertEquals(listOf(Gold), alice.hand.defs())
    }

    @Test
    fun `Nobles can give +2 Actions`() {
        alice.script.option("+2 Actions")
        play(Nobles)
        assertEquals(3, turn.actions)
    }

    @Test
    fun `Baron discards an Estate for +$4, or gains one`() {
        game.put(alice.hand, Estate)
        alice.script.pick(Estate)
        play(Baron)
        assertEquals(4, turn.coins)

        play(Baron) // no Estate in hand now, so no question
        assertEquals(listOf(Estate, Estate), alice.discard.defs())
        assertEquals(3, turn.buys)
    }

    @Test
    fun `Mill discards 2 cards for +$2`() {
        game.put(alice.deck, Copper)
        game.put(alice.hand, Estate, Estate)
        alice.script.pick(Estate, Estate) // one question: discard 2 cards, or none

        play(Mill)

        assertEquals(2, turn.coins)
        assertEquals(listOf(Copper), alice.hand.defs())
    }

    @Test
    fun `Mill's discard is optional`() {
        game.put(alice.deck, Copper)
        game.put(alice.hand, Estate, Estate)
        alice.script.pickNothing()

        play(Mill)

        assertEquals(0, turn.coins)
        assertEquals(listOf(Copper, Estate, Estate), alice.hand.defs().sortedBy { it.name })
    }

    @Test
    fun `Mill with one card in hand can discard it, but gets nothing`() {
        game.put(alice.hand, Estate)
        alice.script.pick(Estate)

        play(Mill)

        assertEquals(0, turn.coins)
        assertEquals(listOf(Estate), alice.discard.defs())
    }

    @Test
    fun `Mill asks nothing with an empty hand`() {
        play(Mill)
        assertEquals(0, turn.coins)
    }

    @Test
    fun `Mining Village under Throne Room can only be trashed once`() {
        game.put(alice.deck, Copper, Copper)
        game.put(alice.hand, MiningVillage)
        alice.script.pick(MiningVillage)
        alice.script.yes() // first play: trash it for +$2; the second play doesn't ask

        play(ThroneRoom)

        assertEquals(listOf(MiningVillage), game.trash.defs())
        assertEquals(2, turn.coins)
        assertEquals(5, turn.actions)
    }

    @Test
    fun `Conspirator gets its bonus as the third Action played`() {
        game.put(alice.deck, Copper, Copper, Copper)
        play(Village)
        play(Village)
        play(Conspirator)

        assertEquals(3, alice.hand.size)
        assertEquals(6, turn.actions)
        assertEquals(2, turn.coins)
    }

    @Test
    fun `Ironworks gives a bonus for each type of the gained card`() {
        game.put(alice.deck, Copper)
        alice.script.pick(Mill)

        play(Ironworks)

        assertEquals(2, turn.actions)
        assertEquals(listOf(Copper), alice.hand.defs())
    }

    @Test
    fun `Upgrade gains a card costing exactly $1 more`() {
        game.put(alice.hand, Estate)
        alice.script.pick(Estate)
        alice.script.pick(Silver)

        play(Upgrade)

        assertEquals(listOf(Silver), alice.discard.defs())
    }

    @Test
    fun `Trading Post gains a Silver to hand only if it trashed 2 cards`() {
        game.put(alice.hand, Copper, Estate)
        alice.script.pick(Copper, Estate)
        play(TradingPost)
        assertEquals(listOf(Silver), alice.hand.defs())

        alice.script.pick(Silver) // only the Silver left: it's trashed, and there's no new Silver
        play(TradingPost)
        assertTrue(alice.hand.isEmpty())
    }

    @Test
    fun `Shanty Town draws only if there are no Actions in hand`() {
        game.put(alice.deck, Copper, Copper, Copper, Copper)
        play(ShantyTown)
        assertEquals(2, alice.hand.size)

        game.put(alice.hand, Smithy)
        play(ShantyTown)
        assertEquals(3, alice.hand.size)
    }

    @Test
    fun `Duke, Farm, Mill and Nobles score`() {
        game.put(alice.discard, Duke, Duchy, Duchy, Farm, Mill, Nobles)
        assertEquals(2 + 6 + 2 + 1 + 2, game.score(alice))
    }

    // ---- 1st edition ----

    @Test
    fun `Saboteur trashes the first card costing $3 or more`() {
        game.put(bob.deck, Gold, Copper, Estate) // Estate on top
        bob.script.pick(Silver)                  // may gain up to $4

        play(Saboteur)

        assertEquals(listOf(Gold), game.trash.defs())
        assertEquals(setOf(Estate, Copper, Silver), bob.discard.defs().toSet())
    }

    @Test
    fun `Secret Chamber reacts by drawing 2 and putting 2 back`() {
        game.put(bob.deck, Gold, Gold)
        game.put(bob.hand, SecretChamber, Estate, Estate, Copper)
        bob.script.pick(SecretChamber)
        bob.script.pick(Estate, Estate)  // back onto the deck...
        bob.script.order(Estate, Estate) // ...in this order
        bob.script.pickNothing()         // Secret Chamber could be revealed again; Bob is done
        bob.script.pick(Copper)          // Militia: down to 3 from 4

        play(Militia)

        assertEquals(listOf(SecretChamber, Gold, Gold), bob.hand.defs())
        assertEquals(listOf(Estate, Estate), bob.deck.defs())
    }

    @Test
    fun `Tribute rewards each different card revealed`() {
        game.put(bob.deck, Mill, Gold) // Gold on top
        game.put(alice.deck, Copper, Copper)

        play(Tribute)

        assertEquals(2, turn.coins)                // Gold
        assertEquals(3, turn.actions)              // Mill is an Action...
        assertEquals(2, alice.hand.size)           // ...and a Victory card
        assertEquals(setOf(Mill, Gold), bob.discard.defs().toSet())
    }
}

class IntrigueBotGameTest {
    @Test
    fun `bots can play whole games with Intrigue cards`() = runBlocking<Unit> {
        val pool = BASE_SET + INTRIGUE + INTRIGUE_FIRST_EDITION
        for (seed in 1..40) {
            val kingdom = (INTRIGUE + INTRIGUE_FIRST_EDITION).shuffled(Random(seed)).take(6) + BASE_SET.shuffled(Random(seed)).take(4)
            check(kingdom.all { it in pool })
            val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot()), Seat("C", SimpleBot())), kingdom, Random(seed))
            game.playToEnd(turnLimit = 300)
            assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
            assertFalse(game.currentTurn != null, "no turn should be left running")
        }
    }
}
