package dominion.cards

import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.FaceUpZone
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.PlayerScope
import dominion.game.PlayerState
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.Turn
import dominion.game.defs
import dominion.game.isProtectedFromAttacks
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Seaside cards other than Outpost (OutpostTest) and Caravan and Haven (DurationTest). Alice's
 * deck is 20 Coppers, so hand sizes show what was drawn; a test that cares about particular cards
 * puts them on top.
 */
class SeasideTest : CardTest(players = 3, kingdom = listOf(ThroneRoom, BandOfMisfits, Island, TreasureMap, Caravan, Astrolabe)) {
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

    // ---- Lighthouse: an ongoing ability ----

    @Test
    fun `Lighthouse gives +1 Action and +$1 now, and +$1 next turn`() {
        play(Lighthouse)
        assertEquals(2, turn.actions)
        assertEquals(1, turn.coins)
        assertEquals(1, nextTurn().coins)
        assertEquals(listOf<CardDef>(Lighthouse), alice.inPlay.defs())
    }

    @Test
    fun `after Lighthouse, other players' Attacks don't affect Alice, and Moat isn't even offered`() {
        play(Lighthouse)
        game.put(carol.hand, Copper, Copper, Copper, Copper, Estate)
        carol.script.pick(Copper, Estate)
        runBlocking {
            turn.cleanUp()
            game.put(alice.hand, Moat)
            game.beginTurn(bob).play(game.put(bob.hand, Militia).single())
        }
        assertEquals(5 + 1, alice.hand.size, "no discarding, and no question about Moat")
        assertEquals(3, carol.hand.size, "Carol had no Lighthouse")
    }

    @Test
    fun `the protection ends as Alice's next turn starts`() {
        play(Lighthouse)
        assertTrue(game.isProtectedFromAttacks(alice))
        nextTurn()
        assertFalse(game.isProtectedFromAttacks(alice))
    }

    @Test
    fun `a Lighthouse moved out of play protects only for the rest of the turn`() {
        val lighthouse = game.put(alice.hand, Lighthouse).single()
        runBlocking { turn.play(lighthouse) }
        game.move(lighthouse, alice.hand)
        assertTrue(game.isProtectedFromAttacks(alice), "still this turn")
        runBlocking { turn.cleanUp() }
        assertFalse(game.isProtectedFromAttacks(alice), "but not on the other players' turns")
    }

    @Test
    fun `Throne Room + Lighthouse gives +$2 next turn, and both stay in play until then`() {
        game.put(alice.hand, Lighthouse)
        alice.script.pick(Lighthouse)
        play(ThroneRoom)
        assertEquals(2, nextTurn().coins)
        assertEquals(listOf<CardDef>(ThroneRoom, Lighthouse), alice.inPlay.defs())
    }

    // ---- Monkey and Corsair: ongoing abilities that trigger ----

    /** Ends Alice's turn and starts [player]'s (the turns in between don't matter here). */
    private fun turnOf(player: PlayerState): Turn {
        runBlocking { turn.cleanUp() }
        return game.beginTurn(player)
    }

    @Test
    fun `Monkey draws when Carol, on Alice's right, gains a card, but not when Bob does`() = runBlocking {
        play(Monkey)
        assertEquals(0, alice.hand.size)
        turnOf(carol)
        carol.gains(Silver)
        assertEquals(5 + 1, alice.hand.size, "Carol is to Alice's right: the player before her")
        game.beginTurn(bob)
        bob.gains(Silver)
        assertEquals(5 + 1, alice.hand.size)
    }

    @Test
    fun `Monkey works on Alice's own turn too, for a Curse from her own Witch`() {
        play(Monkey)
        play(Witch)
        assertEquals(2 + 1, alice.hand.size, "Witch's 2, and 1 for Carol's Curse (not Bob's)")
    }

    @Test
    fun `Monkey gives +1 Card next turn, and stops drawing as that turn starts`() = runBlocking {
        play(Monkey)
        val next = nextTurn()
        assertEquals(5 + 1, alice.hand.size)
        assertEquals(listOf<CardDef>(Monkey), alice.inPlay.defs())
        next.cleanUp()
        game.beginTurn(carol)
        carol.gains(Silver)
        assertEquals(5, alice.hand.size)
    }

    @Test
    fun `Throne Room + Monkey draws 2 for each gain`() = runBlocking {
        game.put(alice.hand, Monkey)
        alice.script.pick(Monkey)
        play(ThroneRoom)
        turnOf(carol)
        carol.gains(Silver)
        assertEquals(5 + 2, alice.hand.size)
    }

    @Test
    fun `the log says why Alice drew on Carol's turn`() = runBlocking {
        play(Monkey)
        turnOf(carol)
        carol.gains(Silver)
        val log = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }
        assertTrue("  You resolve Monkey" in log, log.toString())
    }

    /** Bob plays [cards] in a turn of his, in order, and returns that turn. */
    private fun bobPlays(vararg cards: CardDef, bobs: Turn = turnOf(bob)): Turn = runBlocking {
        for (card in game.put(bob.hand, *cards)) bobs.play(card)
        bobs
    }

    @Test
    fun `Corsair gives +$2 now and +1 Card next turn`() {
        play(Corsair)
        assertEquals(2, turn.coins)
        nextTurn()
        assertEquals(5 + 1, alice.hand.size)
        assertEquals(listOf<CardDef>(Corsair), alice.inPlay.defs())
    }

    @Test
    fun `after Corsair, Bob trashes the first Silver or Gold he plays, after it makes its $`() {
        play(Corsair)
        val bobs = bobPlays(Copper, Silver, Gold, Silver)
        assertEquals(1 + 2 + 3 + 2, bobs.coins)
        assertEquals(listOf<CardDef>(Copper, Gold, Silver), bob.inPlay.defs())
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
    }

    @Test
    fun `under Corsair, Bob plays a Silver first, stops, and keeps his Gold`() = runBlocking {
        play(Corsair)
        val bobs = turnOf(bob)
        game.put(bob.hand, Gold, Silver, Copper)
        bob.script.pick(Silver, Copper) // in that order: the Silver is the one trashed
        bob.script.pickNothing()        // asked again with the Gold left: stop
        bob.script.pickNothing()        // buy nothing
        bobs.buyPhase()
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
        assertEquals(listOf<CardDef>(Gold), bob.hand.defs())
        assertEquals(3, bobs.coins)
    }

    @Test
    fun `Corsair takes one in each of Bob's turns until Alice's next turn`() = runBlocking {
        play(Corsair)
        bobPlays(Gold).cleanUp()
        bobPlays(Gold, bobs = game.beginTurn(bob)).cleanUp() // another turn of Bob's (an extra one, say)
        assertEquals(listOf<CardDef>(Gold, Gold), game.trash.defs())
        game.beginTurn(alice).startOfTurn()
        bobPlays(Gold, bobs = game.beginTurn(bob))
        assertEquals(2, game.trash.size, "over once Alice's turn starts")
    }

    @Test
    fun `Bob picks the order when his Merchant and Alice's Corsair both trigger on his Silver`() = runBlocking {
        play(Corsair)
        val bobs = turnOf(bob)
        bobs.play(game.put(bob.hand, Merchant).single())
        bob.script.pick(Merchant)
        bobs.play(game.put(bob.hand, Silver).single())
        assertEquals(2 + 1, bobs.coins)
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
    }

    @Test
    fun `a player who blocked Corsair with Moat keeps their Silver`() {
        game.put(bob.hand, Moat)
        bob.script.pick(Moat)
        play(Corsair)
        bobPlays(Silver)
        assertEquals(listOf<CardDef>(Silver), bob.inPlay.defs())
    }

    @Test
    fun `Throne Room + Corsair still takes only the first Silver`() {
        game.put(alice.hand, Corsair)
        alice.script.pick(Corsair)
        play(ThroneRoom)
        bobPlays(Silver, Silver)
        assertEquals(listOf<CardDef>(Silver), game.trash.defs())
        assertEquals(listOf<CardDef>(Silver), bob.inPlay.defs())
    }

    @Test
    fun `a Corsair played after Bob's first Silver this turn takes nothing from that turn`() = runBlocking {
        // As if Alice played it on Bob's turn: Bob's first Silver came before it.
        val bobs = game.beginTurn(bob)
        bobs.play(game.put(bob.hand, Silver).single())
        turn.play(game.put(alice.hand, Corsair).single())
        bobs.play(game.put(bob.hand, Gold).single())
        assertEquals(0, game.trash.size)
    }

    // ---- Blockade: an ongoing ability that lasts while a card is set aside ----

    private fun setAsideBy(player: PlayerState) = game.cardsOf(player).filter { game.zoneOf(it) is FaceUpZone }.defs()

    private fun cursesOf(player: PlayerState) = game.cardsOf(player).count { it.def == Curse }

    @Test
    fun `Blockade sets the gained card aside, and it comes to Alice's hand next turn`() {
        alice.script.pick(Silver)
        play(Blockade)
        assertEquals(listOf<CardDef>(Silver), setAsideBy(alice))
        assertTrue(alice.discard.isEmpty())

        val next = nextTurn()
        assertEquals(5 + 1, alice.hand.size)
        assertTrue(Silver in alice.hand.defs())
        assertEquals(listOf<CardDef>(Blockade), alice.inPlay.defs(), "kept in play until then")
        runBlocking { next.cleanUp() }
        assertTrue(alice.inPlay.isEmpty())

        val log = EventFormatter(game).let { f -> game.events.mapNotNull(f::describe).map { it.trim() } }
        assertTrue("Alice gains Silver, setting it aside" in log, log.toString())
        assertTrue("Alice puts the set-aside Silver into their hand" in log, log.toString())
    }

    @Test
    fun `while it's set aside, others gain a Curse when they gain a copy on their own turn`() = runBlocking {
        alice.script.pick(Silver)
        play(Blockade)
        val bobs = turnOf(bob)
        bob.gains(Silver)
        assertEquals(1, cursesOf(bob))
        bob.gains(Estate)
        assertEquals(1, cursesOf(bob), "only copies of the set-aside card")
        bobs.cleanUp()
        game.beginTurn(carol)
        carol.gains(Silver)
        assertEquals(1, cursesOf(carol))
    }

    @Test
    fun `nothing happens when the copy is gained on Alice's turn or someone else's`() = runBlocking {
        alice.script.pick(Silver)
        play(Blockade)
        PlayerScope(game, bob).gain(Silver)
        assertEquals(0, cursesOf(bob), "Alice's turn")
        turnOf(carol)
        PlayerScope(game, bob).gain(Silver)
        assertEquals(0, cursesOf(bob), "Carol's turn")
    }

    @Test
    fun `once the card is in Alice's hand, gaining a copy is safe`() = runBlocking {
        alice.script.pick(Silver)
        play(Blockade)
        nextTurn().cleanUp()
        game.beginTurn(bob)
        bob.gains(Silver)
        assertEquals(0, cursesOf(bob))
    }

    @Test
    fun `Watchtower moving the gained card stops Blockade, which is discarded this turn`() = runBlocking {
        game.put(alice.hand, Watchtower)
        alice.script.pick(Silver)
        alice.script.pick(Watchtower)
        alice.script.pickNothing() // onto the deck instead of trashing it
        play(Blockade)
        assertEquals(Silver, alice.deck.top?.def)
        turn.cleanUp()
        assertTrue(alice.inPlay.isEmpty())
        game.beginTurn(bob)
        bob.gains(Silver)
        assertEquals(0, cursesOf(bob))
    }

    @Test
    fun `Throne Room + Blockade on the same card means two Curses`() = runBlocking {
        game.put(alice.hand, Blockade)
        alice.script.pick(Blockade)
        alice.script.pick(Silver)
        alice.script.pick(Silver)
        play(ThroneRoom)
        turnOf(bob)
        bob.gains(Silver)
        assertEquals(2, cursesOf(bob))
    }

    @Test
    fun `a player who blocked Blockade with Moat gains no Curse`() = runBlocking {
        game.put(bob.hand, Moat)
        bob.script.pick(Moat)
        alice.script.pick(Silver)
        play(Blockade)
        turnOf(bob)
        bob.gains(Silver)
        assertEquals(0, cursesOf(bob))
    }

    @Test
    fun `Blockading a Curse makes the next Curse gained on Bob's turn take them all`() = runBlocking {
        alice.script.pick(Curse)
        play(Blockade)
        turnOf(bob)
        bob.gains(Curse)
        assertEquals(0, game.supply.pileNamed(Curse.name)!!.size)
        assertEquals(10 * (3 - 1) - 1, cursesOf(bob))
    }

    // ---- Pirate: a Reaction that plays itself, on anyone's turn ----

    @Test
    fun `Pirate gains a Treasure costing up to $6 to the hand next turn`() {
        play(Pirate)
        alice.script.pick(Gold)
        nextTurn()
        assertEquals(5 + 1, alice.hand.size)
        assertTrue(Gold in alice.hand.defs())
    }

    @Test
    fun `when Alice gains a Treasure, Bob may play Pirate on her turn, and it waits for his`() = runBlocking {
        game.put(bob.hand, Pirate)
        bob.script.pick(Pirate)
        alice.gains(Silver)
        assertEquals(listOf<CardDef>(Pirate), bob.inPlay.defs())
        assertEquals(listOf<CardDef>(Pirate), turn.playedBy(bob).defs())
        assertTrue(turn.played.isEmpty(), "Bob's play isn't Alice's")
        assertEquals(1, turn.actions, "no Action used")

        turn.cleanUp()
        assertEquals(listOf<CardDef>(Pirate), bob.inPlay.defs(), "a Duration: it stays")
        bob.script.pick(Gold)
        val bobs = game.beginTurn(bob).also { it.startOfTurn() }
        assertTrue(Gold in bob.hand.defs())
        bobs.cleanUp()
        assertTrue(bob.inPlay.isEmpty())

        val log = EventFormatter(game).let { f -> game.events.mapNotNull(f::describe).map { it.trim() } }
        assertTrue("Bob plays Pirate" in log, log.toString())
    }

    @Test
    fun `Pirate isn't offered for a gain that isn't a Treasure`() = runBlocking {
        game.put(bob.hand, Pirate)
        alice.gains(Estate)
        assertEquals(listOf<CardDef>(Pirate), bob.hand.defs())
    }

    @Test
    fun `several Pirates can react to one gain, and Alice can react to her own`() = runBlocking {
        game.put(alice.hand, Pirate)
        game.put(bob.hand, Pirate, Pirate)
        alice.script.pick(Pirate)
        bob.script.pick(Pirate)
        bob.script.pick(Pirate)
        alice.gains(Silver)
        assertEquals(listOf<CardDef>(Pirate), alice.inPlay.defs())
        assertEquals(listOf<CardDef>(Pirate, Pirate), bob.inPlay.defs())
        assertEquals(1, turn.actions)
    }

    // ---- Sailor: playing a gained Duration ----

    @Test
    fun `Sailor plays a gained Duration from wherever it was gained to`() = runBlocking {
        play(Sailor)
        assertEquals(1 + 1, turn.actions)
        alice.script.yes() // play the Caravan
        alice.gains(Caravan)
        assertEquals(listOf<CardDef>(Sailor, Caravan), alice.inPlay.defs())
        assertEquals(1 + 1 + 1, turn.actions)
        assertEquals(1, alice.hand.size, "Caravan's +1 Card")
    }

    @Test
    fun `Sailor works once per turn, and only for Durations`() = runBlocking {
        play(Sailor)
        alice.gains(Silver) // not asked
        alice.script.yes()
        alice.gains(Caravan)
        alice.gains(Caravan) // not asked again
        assertEquals(listOf<CardDef>(Sailor, Caravan), alice.inPlay.defs())
        assertEquals(listOf<CardDef>(Silver, Caravan), alice.discard.defs())
    }

    @Test
    fun `declining keeps Sailor's offer for the next Duration`() = runBlocking {
        play(Sailor)
        alice.script.no()
        alice.gains(Caravan)
        alice.script.yes()
        alice.gains(Caravan)
        assertEquals(listOf<CardDef>(Sailor, Caravan), alice.inPlay.defs())
        assertEquals(listOf<CardDef>(Caravan), alice.discard.defs())
    }

    @Test
    fun `Sailor can play a gained Astrolabe, a Treasure, in the Action phase`() = runBlocking {
        play(Sailor)
        alice.script.yes()
        alice.gains(Astrolabe)
        assertEquals(1, turn.coins)
        assertEquals(2, turn.buys)
    }

    @Test
    fun `with two Sailors, saying no to one still offers the other`() = runBlocking {
        play(Sailor)
        play(Sailor)
        alice.script.no()
        alice.script.yes()
        alice.gains(Caravan)
        assertEquals(listOf<CardDef>(Sailor, Sailor, Caravan), alice.inPlay.defs())
    }

    @Test
    fun `once Watchtower has trashed a gained Duration, Sailor isn't asked, and still works for the next`() = runBlocking {
        play(Sailor)
        game.put(alice.hand, Watchtower)
        alice.script.pick(Watchtower) // both triggered: Watchtower first
        alice.script.pick(Caravan) // trash it
        alice.gains(Caravan) // Sailor's ability resolves to the extent possible: not at all, so no question
        alice.script.pick(Sailor) // Sailor first this time
        alice.script.yes()
        alice.gains(Caravan)
        assertEquals(listOf<CardDef>(Sailor, Caravan), alice.inPlay.defs())
        assertEquals(listOf<CardDef>(Caravan), game.trash.defs())
    }

    @Test
    fun `Throne Room + Sailor plays two gained Durations, but not one twice`() = runBlocking {
        game.put(alice.hand, Sailor)
        alice.script.pick(Sailor)
        play(ThroneRoom)
        alice.script.yes() // the first Caravan; the second Sailor isn't offered for it again
        alice.gains(Caravan)
        alice.script.yes()
        alice.gains(Caravan)
        assertEquals(listOf<CardDef>(ThroneRoom, Sailor, Caravan, Caravan), alice.inPlay.defs())
    }

    @Test
    fun `next turn Sailor gives +$2 and may trash a card from the hand`() {
        play(Sailor)
        alice.script.pick(Copper)
        val next = nextTurn()
        assertEquals(2, next.coins)
        assertEquals(listOf<CardDef>(Copper), game.trash.defs())
        assertEquals(5 - 1, alice.hand.size)
    }

    // ---- Treasury: at the end of the Buy phase ----

    /**
     * Alice plays Treasury in her Action phase. The Action it gives goes unused: with no Action
     * card in her hand, she isn't asked for another.
     */
    private fun playTreasuryInActionPhase() = runBlocking {
        game.put(alice.hand, Treasury)
        alice.script.pick(Treasury)
        turn.actionPhase()
    }

    @Test
    fun `Treasury goes onto the deck when the Buy phase gained no Victory card, even if the Action phase did`() = runBlocking {
        playTreasuryInActionPhase()
        assertEquals(1, alice.hand.size)
        assertEquals(1, turn.actions)
        assertEquals(1, turn.coins)
        alice.gains(Estate) // in the Action phase: doesn't count

        alice.script.pickNothing() // play no Treasures
        alice.script.pick(Copper) // buy a Copper
        alice.script.yes() // put Treasury onto the deck
        turn.buyPhase()
        assertEquals(Treasury, alice.deck.top?.def)
        assertTrue(alice.inPlay.isEmpty())
        val log = EventFormatter(game, viewer = bob.id).let { f -> game.events.mapNotNull(f::describe) }
        assertTrue("  Alice puts Treasury onto their deck" in log, log.toString())
    }

    @Test
    fun `Treasury isn't offered after buying a Victory card, and is discarded in Clean-up`() = runBlocking {
        playTreasuryInActionPhase()
        alice.script.pick(Copper) // play the drawn Copper, for $2
        alice.script.pick(Estate)
        turn.buyPhase()
        turn.cleanUp()
        assertTrue(Treasury in alice.discard.defs())
    }

    @Test
    fun `Throne Room + Treasury asks once, since the second time it has already moved`() = runBlocking {
        game.put(alice.hand, Treasury)
        alice.script.pick(Treasury)
        play(ThroneRoom)
        alice.script.pickNothing() // play no Treasures
        alice.script.pickNothing() // buy nothing
        alice.script.yes()
        turn.buyPhase()
        assertEquals(Treasury, alice.deck.top?.def)
        assertEquals(listOf<CardDef>(ThroneRoom), alice.inPlay.defs())
    }

    @Test
    fun `two Treasuries each ask, with no question about their order`() = runBlocking {
        play(Treasury)
        play(Treasury)
        alice.script.pickNothing()
        alice.script.pickNothing()
        alice.script.yes()
        alice.script.no()
        turn.buyPhase()
        assertEquals(Treasury, alice.deck.top?.def)
        assertEquals(listOf<CardDef>(Treasury), alice.inPlay.defs())
    }

    // ---- Smugglers: what was gained last turn ----

    /** Carol, on Alice's right, takes a turn in which she gains [cards]; then Alice's next turn begins. */
    private fun carolGainsThenAlicesTurn(vararg cards: CardDef): Turn = runBlocking {
        val carols = turnOf(carol)
        for (card in cards) carol.gains(card)
        carols.cleanUp()
        game.beginTurn(alice)
    }

    private fun Turn.alicePlays(card: CardDef) = runBlocking { play(game.put(alice.hand, card).single()) }

    @Test
    fun `Smugglers gains a copy of something Carol gained last turn`() {
        val next = carolGainsThenAlicesTurn(Province, Gold, Silver)
        alice.script.pick(Gold)
        next.alicePlays(Smugglers)
        assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
    }

    @Test
    fun `Smugglers asks nothing when Carol gained only cards costing over $6`() {
        carolGainsThenAlicesTurn(Province).alicePlays(Smugglers)
        assertTrue(alice.discard.isEmpty())
    }

    @Test
    fun `cards Carol gains on Alice's turn don't count for Smugglers`() {
        val next = carolGainsThenAlicesTurn(Province)
        next.alicePlays(SeaWitch) // Carol and Bob gain Curses now
        next.alicePlays(Smugglers)
        assertEquals(listOf<CardDef>(Curse), carol.discard.defs().filter { it == Curse })
        assertTrue(alice.discard.isEmpty())
    }

    @Test
    fun `Smugglers asks what cards cost now, so after two Bridges a Province costs $6`() {
        val next = carolGainsThenAlicesTurn(Province)
        next.alicePlays(Bridge)
        next.alicePlays(Bridge)
        alice.script.pick(Province)
        next.alicePlays(Smugglers)
        assertEquals(listOf<CardDef>(Province), alice.discard.defs())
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
        assertTrue(game.events.any { it is GameEvent.Revealed && it.player == carol.id && it.wholeHand })
        val log = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }
        assertTrue("  Carol reveals their hand: Estate" in log, log.toString())
    }

    @Test
    fun `a player with no cards in hand reveals an empty hand to Cutpurse`() {
        game.put(carol.hand, Copper)
        play(Cutpurse) // Bob's hand is empty

        val log = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }
        assertTrue("  Bob reveals an empty hand" in log, log.toString())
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
    fun `bots finish games with Monkey, Corsair, Blockade, Pirate, Sailor, Treasury and Smugglers`() = runBlocking {
        for (seed in 1..10) {
            val game = Game(
                listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot()), Seat("C", SimpleBot())),
                kingdom = listOf(Monkey, Corsair, Blockade, Pirate, Sailor, Treasury, Smugglers, Caravan, Moat, Witch),
                random = Random(seed),
            )
            game.playToEnd(turnLimit = 300)
            assertTrue(game.isOver, "seed $seed")
        }
    }

    @Test
    fun `the bot plays Treasure Map only with a second one in hand`() {
        assertEquals(listOf<CardDef>(Smithy), choose(Purpose.PLAY, handOf(TreasureMap, Smithy), 0, 1))
        assertEquals(listOf<CardDef>(TreasureMap), choose(Purpose.PLAY, handOf(TreasureMap, TreasureMap), 0, 1))
    }
}
