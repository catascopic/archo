package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Player
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Adventures, round 1: the cards that need little new (IDEAS.md, "Adventures"). Alice plays the
 * cards; Bob and Carol are the others.
 *
 * Rules: each card's Card Reference entry.
 */
class AdventuresTest : CardTest(players = 3, kingdom = ADVENTURES + listOf(ThroneRoom, Workshop, Bridge, Watchtower, Village)) {
	/** Ends Alice's turn and starts her next one (skipping the others', which nothing here needs). */
	private fun nextTurn(): Turn = runBlocking {
		turn.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	/** Ends Alice's turn and starts [player]'s. */
	private fun turnOf(player: Player): Turn {
		runBlocking { turn.cleanUp() }
		return game.beginTurn(player)
	}

	/** A Buy phase of [turn] with $[coins] and nothing in hand: its player buys [buys] in order, then stops. */
	private fun buy(turn: Turn, coins: Int, vararg buys: CardDef) = runBlocking {
		turn.record.coins = coins
		turn.record.buys = buys.size
		for (card in buys) turn.player.script.pick(card)
		turn.buyPhase()
	}

	private fun journeyFaceUp(player: Player) = player.extensions.getOrPut(::JourneyToken).faceUp

	// ---- Treasure Trove, Magpie, Lost City, Port ----

	@Test
	fun `Treasure Trove makes $2 and gains a Gold and a Copper, and the Copper even with no Golds left`() {
		play(TreasureTrove)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Gold, Copper), alice.discard.defs())
		val golds = game.supply.pileFor(Gold)!!
		while (!golds.isEmpty()) game.trash(golds.top!!)
		play(TreasureTrove)
		assertEquals(listOf<CardDef>(Gold, Copper, Copper), alice.discard.defs())
	}

	@Test
	fun `Magpie puts a revealed Treasure into the hand`() {
		game.put(alice.deck, Silver, Copper) // Copper drawn, Silver revealed
		play(Magpie)
		assertEquals(listOf<CardDef>(Copper, Silver), alice.hand.defs())
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Magpie leaves a revealed Victory card on the deck and gains a Magpie`() {
		game.put(alice.deck, Estate, Copper)
		play(Magpie)
		assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
		assertEquals(listOf<CardDef>(Magpie), alice.discard.defs())
	}

	@Test
	fun `Magpie leaves a revealed card that's neither on the deck, and gains nothing`() {
		game.put(alice.deck, Curse, Copper)
		play(Magpie)
		assertEquals(listOf<CardDef>(Curse), alice.deck.defs())
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Magpie gains one Magpie for a card that's both an Action and a Victory card`() {
		game.put(alice.deck, Mill, Copper)
		play(Magpie)
		assertEquals(listOf<CardDef>(Mill), alice.deck.defs())
		assertEquals(listOf<CardDef>(Magpie), alice.discard.defs())
	}

	@Test
	fun `gaining Lost City makes each other player draw a card`() = runBlocking {
		game.put(bob.deck, Silver)
		game.put(carol.deck, Gold)
		alice.gains(LostCity)
		assertEquals(listOf<CardDef>(Silver), bob.hand.defs())
		assertEquals(listOf<CardDef>(Gold), carol.hand.defs())
		assertTrue(alice.hand.isEmpty())
	}

	@Test
	fun `gaining a Port gains a second one, which doesn't bring a third`() = runBlocking {
		alice.gains(Port)
		assertEquals(listOf<CardDef>(Port, Port), alice.discard.defs())
	}

	@Test
	fun `a bought Port brings another too`() {
		buy(turn, 4, Port)
		assertEquals(listOf<CardDef>(Port, Port), alice.discard.defs())
	}

	// ---- Raze ----

	@Test
	fun `Raze trashing itself looks at 2 cards, puts one into the hand and discards the other`() {
		game.put(alice.deck, Estate, Gold, Copper) // Copper on top
		alice.script.pick(Raze)
		alice.script.pick(Gold)
		play(Raze)
		assertTrue(Raze in game.trash)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
		assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
		assertEquals(1 + 1, turn.actions, "Raze's +1 Action, even though it trashed itself")
	}

	@Test
	fun `Raze looks at fewer cards under a cost reduction`() {
		play(Bridge)
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		alice.script.pick(Copper)
		play(Raze)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(5 - 1, alice.discard.size, "a Gold costs \$5 under Bridge: 5 cards looked at, 1 kept")
	}

	@Test
	fun `Raze played again by Throne Room after trashing itself can't trash itself, and choosing none does nothing`() {
		game.put(alice.deck, Silver, Copper)
		game.put(alice.hand, Raze, Estate)
		alice.script.pick(Raze) // for Throne Room
		alice.script.pick(Raze) // the first play trashes Raze
		alice.script.pick(Copper) // of the 2 looked at
		alice.script.pickNothing() // the second: not the Estate
		play(ThroneRoom)
		assertEquals(listOf<CardDef>(Estate, Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	// ---- Artificer, Miser, Storyteller ----

	@Test
	fun `Artificer discards cards and gains a card costing exactly that many $ onto the deck`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate, Estate, Curse)
		alice.script.pick(Estate, Estate, Curse)
		alice.script.pick(Silver)
		play(Artificer)
		assertEquals(Silver, alice.deck.top?.def)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(1, turn.coins)
	}

	@Test
	fun `Artificer discarding nothing may gain a card costing $0, or nothing`() {
		game.put(alice.hand, Estate)
		alice.script.pickNothing()
		alice.script.pick(Copper)
		play(Artificer)
		assertEquals(Copper, alice.deck.top?.def)
		alice.script.pickNothing()
		alice.script.pickNothing()
		play(Artificer) // draws that Copper, discards nothing, and gains nothing
		assertTrue(alice.deck.isEmpty())
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Miser puts a Copper on the Tavern mat, then pays $1 for each Copper there`() {
		game.put(alice.hand, Copper, Copper)
		game.put(alice.tavernMat, DistantLands)
		alice.script.option("Put a Copper from your hand onto your Tavern mat")
		play(Miser)
		alice.script.option("Put a Copper from your hand onto your Tavern mat")
		play(Miser)
		alice.script.option("+\$2 (+\$1 per Copper on your Tavern mat)")
		play(Miser)
		assertEquals(2, turn.coins, "only the Coppers count, not Distant Lands")
		assertTrue(alice.hand.isEmpty())
	}

	@Test
	fun `Miser with no Copper in hand puts nothing on the mat`() {
		game.put(alice.hand, Silver)
		alice.script.option("Put a Copper from your hand onto your Tavern mat")
		play(Miser)
		assertTrue(alice.tavernMat.isEmpty())
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
	}

	@Test
	fun `Storyteller plays up to 3 Treasures, then draws 1, then pays all its $ for a card each`() {
		repeat(10) { game.put(alice.deck, Estate) }
		game.put(alice.hand, Gold, Silver, Copper, Copper)
		alice.script.pick(Gold, Silver, Copper)
		play(Storyteller)
		assertEquals(0, turn.coins)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs().filter { it == Copper })
		assertEquals(1 + 6, alice.hand.count { it.def == Estate }, "+1 Card, then 6 for the \$6 paid")
		assertEquals(1 + 1, turn.actions)
	}

	// ---- Amulet, Dungeon, Gear ----

	@Test
	fun `Amulet chooses now and again at the start of the next turn`() {
		game.put(alice.hand, Estate)
		alice.script.option("Trash a card from your hand")
		alice.script.pick(Estate)
		play(Amulet)
		assertTrue(Estate in game.trash)
		alice.script.option("Gain a Silver")
		nextTurn()
		assertTrue(Silver in alice.discard)
		assertEquals(listOf<CardDef>(Amulet), alice.inPlay.defs(), "until this turn's Clean-up")
	}

	@Test
	fun `Dungeon draws 2 and discards 2, now and next turn`() {
		repeat(10) { game.put(alice.deck, Copper) }
		game.put(alice.deck, Gold, Estate)
		game.put(alice.hand, Copper, Copper)
		alice.script.pick(Copper, Copper)
		play(Dungeon)
		assertEquals(listOf<CardDef>(Estate, Gold), alice.hand.defs())
		alice.script.pick(Copper, Copper)
		nextTurn()
		assertEquals(5, alice.hand.size)
		assertEquals(listOf<CardDef>(Dungeon), alice.inPlay.defs())
	}

	@Test
	fun `Gear sets aside up to 2 cards face down and gives them back next turn`() {
		repeat(10) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Gold, Province)
		alice.script.pick(Gold, Province)
		play(Gear)
		assertEquals(2, alice.hand.size)
		nextTurn()
		assertTrue(Gold in alice.hand && Province in alice.hand)
		assertEquals(listOf<CardDef>(Gear), alice.inPlay.defs())
	}

	@Test
	fun `Gear setting nothing aside is discarded this turn`() {
		repeat(10) { game.put(alice.deck, Copper) }
		alice.script.pickNothing()
		play(Gear)
		runBlocking { turn.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	// ---- Haunted Woods, Swamp Hag ----

	@Test
	fun `under Haunted Woods, gaining a bought card puts the hand onto the deck in any order`() {
		play(HauntedWoods)
		val bobs = turnOf(bob)
		game.put(bob.hand, Estate, Duchy)
		bob.script.pick(Silver)
		bob.script.order(Duchy, Estate)
		bobs.record.coins = 3
		runBlocking { bobs.buyPhase() }
		assertTrue(bob.hand.isEmpty())
		assertEquals(listOf<CardDef>(Estate, Duchy), bob.deck.defs().takeLast(2), "Duchy on top")
	}

	@Test
	fun `under Haunted Woods, a card gained without buying it does nothing`() = runBlocking {
		play(HauntedWoods)
		turnOf(bob)
		game.put(bob.hand, Estate)
		bob.gains(Silver)
		assertEquals(listOf<CardDef>(Estate), bob.hand.defs())
	}

	@Test
	fun `Haunted Woods draws 3 next turn, and then no longer affects anyone`() = runBlocking {
		repeat(10) { game.put(alice.deck, Copper) }
		play(HauntedWoods)
		val next = nextTurn()
		assertEquals(5 + 3, alice.hand.size)
		next.cleanUp()
		val bobs = game.beginTurn(bob)
		game.put(bob.hand, Estate)
		buy(bobs, 3, Silver)
		assertEquals(listOf<CardDef>(Estate), bob.hand.defs())
	}

	@Test
	fun `under two Swamp Hags, gaining a bought card gains two Curses, and a card not bought none`() = runBlocking {
		play(SwampHag)
		play(SwampHag)
		val bobs = turnOf(bob)
		buy(bobs, 3, Silver)
		assertEquals(2, bob.discard.count { it.def == Curse })
		carol.gains(Silver)
		assertFalse(carol.discard.any { it.def == Curse })
	}

	@Test
	fun `Swamp Hag gives +$3 at the start of the next turn`() {
		repeat(10) { game.put(alice.deck, Copper) }
		play(SwampHag)
		assertEquals(3, nextTurn().coins)
	}

	// ---- Messenger ----

	@Test
	fun `Messenger may put the deck into the discard pile`() {
		game.put(alice.deck, Gold, Gold)
		alice.script.option("Yes")
		play(Messenger)
		assertTrue(alice.deck.isEmpty())
		assertEquals(2, alice.discard.size)
		assertEquals(2, turn.coins)
		assertEquals(1 + 1, turn.buys)
	}

	@Test
	fun `Messenger, the first card gained in the Buy phase, gains a card and gives everyone else a copy`() {
		turn.record.coins = 4
		alice.script.pick(Messenger)
		alice.script.pick(Silver)
		runBlocking { turn.buyPhase() }
		assertEquals(listOf<CardDef>(Messenger, Silver), alice.discard.defs())
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
		assertEquals(listOf<CardDef>(Silver), carol.discard.defs())
	}

	@Test
	fun `Messenger isn't the first card gained in the Buy phase after another buy, so it does nothing`() {
		buy(turn, 6, Copper, Messenger)
		assertEquals(listOf<CardDef>(Copper, Messenger), alice.discard.defs())
		assertTrue(bob.discard.isEmpty())
	}

	@Test
	fun `Messenger gained in the Action phase does nothing`() {
		alice.script.pick(Messenger)
		play(Workshop)
		assertEquals(listOf<CardDef>(Messenger), alice.discard.defs())
		assertTrue(bob.discard.isEmpty())
	}

	// ---- Giant and Ranger: the Journey token ----

	@Test
	fun `the Journey token starts face up, so the first Giant turns it face down for +$1 and no attack`() {
		game.put(bob.deck, Gold)
		play(Giant)
		assertEquals(1, turn.coins)
		assertFalse(journeyFaceUp(alice))
		assertEquals(listOf<CardDef>(Gold), bob.deck.defs())
	}

	@Test
	fun `Giant turned face up gives +$5, trashes cards costing $3 to $6, and gives a Curse for the rest`() {
		alice.extensions.getOrPut(::JourneyToken).turnOver() // face down, so Giant turns it face up
		game.put(bob.deck, Gold)
		game.put(carol.deck, Province)
		play(Giant)
		assertEquals(5, turn.coins)
		assertTrue(Gold in game.trash)
		assertEquals(listOf<CardDef>(Province, Curse), carol.discard.defs())
	}

	@Test
	fun `Giant gives a Curse to a player with no cards to reveal`() {
		alice.extensions.getOrPut(::JourneyToken).turnOver()
		game.put(carol.deck, Silver)
		play(Giant)
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertTrue(Silver in game.trash)
	}

	@Test
	fun `Ranger draws 5 only when it turns the token face up, which Giant shares`() {
		repeat(10) { game.put(alice.deck, Copper) }
		play(Ranger)
		assertEquals(0, alice.hand.size, "face down now")
		assertEquals(1 + 1, turn.buys)
		play(Ranger)
		assertEquals(5, alice.hand.size)
		play(Giant)
		assertEquals(1, turn.coins, "Giant turned it face down")
	}
}
