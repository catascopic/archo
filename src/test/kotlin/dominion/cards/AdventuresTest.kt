package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.MinusCardToken
import dominion.game.MinusCoinToken
import dominion.game.MinusToken
import dominion.game.MoveReason
import dominion.game.Player
import dominion.game.PlayerScope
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
 * Adventures, rounds 1 to 4 (IDEAS.md, "Adventures"). Alice plays the cards; Bob and Carol are
 * the others.
 *
 * Rules: each card's Card Reference entry.
 */
class AdventuresTest : CardTest(players = 3, kingdom = ADVENTURES + listOf(ThroneRoom, Workshop, Bridge, Watchtower, Village, Farmhands, Militia, Island, Caravan)) {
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
	fun `Port has a pile of 12`() {
		assertEquals(12, game.supply.pileNamed(Port.name)!!.size)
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

	// ---- Hireling: for the rest of the game ----

	@Test
	fun `Hireling draws a card at the start of each later turn, and stays in play`() {
		repeat(30) { game.put(alice.deck, Copper) }
		play(Hireling)
		assertEquals(0, alice.hand.size, "nothing this turn")
		nextTurn()
		assertEquals(5 + 1, alice.hand.size)
		nextTurn()
		assertEquals(5 + 1, alice.hand.size)
		assertEquals(listOf<CardDef>(Hireling), alice.inPlay.defs())
	}

	@Test
	fun `Throne Room on Hireling gives +2 Cards each turn, and stays in play with it`() {
		repeat(30) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Hireling)
		alice.script.pick(Hireling)
		play(ThroneRoom)
		nextTurn()
		assertEquals(5 + 2, alice.hand.size)
		nextTurn()
		assertEquals(5 + 2, alice.hand.size)
		assertEquals(listOf<CardDef>(ThroneRoom, Hireling), alice.inPlay.defs())
	}

	@Test
	fun `Hireling played at the start of a turn draws that turn already`() {
		repeat(30) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Hireling)
		alice.script.pick(Hireling) // set aside with Farmhands
		runBlocking { alice.gains(Farmhands) }
		nextTurn()
		assertEquals(listOf<CardDef>(Hireling), alice.inPlay.defs())
		assertEquals(5 + 1, alice.hand.size)
		assertTrue(game.log.any { it is GameEvent.LaterAbilityResolved && it.player == alice.id && it.card.def == Hireling && it.eachTurn })
	}

	@Test
	fun `a Hireling moved out of play draws no more`() {
		repeat(30) { game.put(alice.deck, Copper) }
		val hireling = game.put(alice.hand, Hireling).single()
		runBlocking { turn.play(hireling) }
		game.move(hireling, alice.hand) // as if something returned it from play
		nextTurn()
		assertEquals(5, alice.hand.size)
		assertTrue(alice.inPlay.isEmpty())
	}

	// ---- Caravan Guard: a Reaction that plays itself ----

	@Test
	fun `Caravan Guard gives +1 Card, +1 Action, then +$1 next turn, and is discarded in that turn's Clean-up`() {
		repeat(30) { game.put(alice.deck, Copper) }
		play(CaravanGuard)
		assertEquals(1, alice.hand.size)
		assertEquals(1 + 1, turn.actions)
		val next = nextTurn()
		assertEquals(1, next.coins)
		assertEquals(listOf<CardDef>(CaravanGuard), alice.inPlay.defs())
		nextTurn()
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Bob may play Caravan Guard against Alice's Attack, keeps it through her Clean-up, and gets the $1 on his turn`() = runBlocking {
		repeat(10) { game.put(bob.deck, Copper) }
		game.put(bob.hand, CaravanGuard, Estate, Estate, Estate, Estate)
		bob.script.pick(CaravanGuard) // play it: it draws a Copper
		bob.script.pick(Estate, Estate) // then Militia: down to 3, from 5
		val actions = turn.actions
		play(Militia)
		assertEquals(actions, turn.actions, "its +1 Action is Bob's, and does nothing on Alice's turn")
		assertEquals(3, bob.hand.size)
		turn.cleanUp()
		assertEquals(listOf<CardDef>(CaravanGuard), bob.inPlay.defs(), "kept for its +\$1")
		val bobs = game.beginTurn(bob).also { it.startOfTurn() }
		assertEquals(1, bobs.coins)
		bobs.cleanUp()
		assertTrue(bob.inPlay.isEmpty())
		assertTrue(CaravanGuard in bob.discard.defs())
	}

	@Test
	fun `a Caravan Guard drawn by another can be played against the same Attack, and neither against your own`() {
		game.put(bob.deck, Copper, CaravanGuard)
		game.put(bob.hand, CaravanGuard, Estate, Estate, Estate)
		game.put(alice.hand, CaravanGuard)
		bob.script.pick(CaravanGuard) // play it: it draws the other
		bob.script.pick(CaravanGuard) // play that one too: it draws the Copper
		bob.script.pick(Estate) // Militia: down to 3, from 4
		play(Militia) // Alice isn't asked about her own
		assertEquals(listOf<CardDef>(CaravanGuard, CaravanGuard), bob.inPlay.defs())
		assertEquals(listOf<CardDef>(CaravanGuard), alice.hand.defs())
	}

	// ---- Reserve cards: calling ----

	@Test
	fun `Coin of the Realm makes $1 and goes to the Tavern mat instead of staying in play`() {
		play(CoinOfTheRealm)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(CoinOfTheRealm), alice.tavernMat.defs())
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `after an Action, each Coin of the Realm may be called for +2 Actions and no $, and is discarded in Clean-up`() = runBlocking {
		game.put(alice.tavernMat, CoinOfTheRealm, CoinOfTheRealm)
		alice.script.pick(CoinOfTheRealm)
		alice.script.pick(CoinOfTheRealm)
		val actions = turn.actions
		play(Village)
		assertEquals(actions + 2 + 2 + 2, turn.actions)
		assertEquals(0, turn.coins)
		assertEquals(listOf<CardDef>(Village, CoinOfTheRealm, CoinOfTheRealm), alice.inPlay.defs())
		turn.cleanUp()
		assertTrue(alice.inPlay.isEmpty() && alice.tavernMat.isEmpty())
	}

	@Test
	fun `Coin of the Realm isn't offered after a Treasure, and declining leaves it on the mat`() {
		game.put(alice.tavernMat, CoinOfTheRealm)
		play(Silver) // not asked
		alice.script.pickNothing()
		play(Village)
		assertEquals(listOf<CardDef>(CoinOfTheRealm), alice.tavernMat.defs())
	}

	@Test
	fun `Royal Carriage goes to the mat without replaying itself, and called after an Action replays it`() {
		repeat(5) { game.put(alice.deck, Copper) }
		val actions = turn.actions
		play(RoyalCarriage) // not asked: it isn't in play to replay
		assertEquals(listOf<CardDef>(RoyalCarriage), alice.tavernMat.defs())
		alice.script.pick(RoyalCarriage)
		play(Village)
		assertEquals(2, alice.hand.size, "Village's card, twice")
		assertEquals(actions + 1 + 2 + 2, turn.actions)
		assertEquals(listOf<CardDef>(Village, RoyalCarriage), alice.inPlay.defs())
	}

	@Test
	fun `Royal Carriage isn't offered for an Action that left play`() {
		game.put(alice.tavernMat, RoyalCarriage)
		play(Island) // puts itself on the Island mat: not asked
		assertEquals(listOf<CardDef>(RoyalCarriage), alice.tavernMat.defs())
	}

	@Test
	fun `Royal Carriage replaying a Duration stays in play with it until the Duration is done`() {
		repeat(20) { game.put(alice.deck, Copper) }
		game.put(alice.tavernMat, RoyalCarriage)
		alice.script.pick(RoyalCarriage)
		play(Caravan)
		nextTurn()
		assertEquals(5 + 2, alice.hand.size)
		assertEquals(listOf<CardDef>(Caravan, RoyalCarriage), alice.inPlay.defs())
		nextTurn()
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Duplicate gains a copy of a card costing up to $6, and two give two`() = runBlocking {
		game.put(alice.tavernMat, Duplicate, Duplicate)
		alice.script.pick(Duplicate)
		alice.script.pick(Duplicate) // for the first copy, which is a gain too
		alice.gains(Gold)
		assertEquals(listOf<CardDef>(Gold, Gold, Gold), alice.discard.defs())
		assertEquals(listOf<CardDef>(Duplicate, Duplicate), alice.inPlay.defs())
	}

	@Test
	fun `Duplicate isn't offered for a card costing more than $6`() = runBlocking {
		game.put(alice.tavernMat, Duplicate)
		alice.gains(Province) // not asked
		assertEquals(listOf<CardDef>(Duplicate), alice.tavernMat.defs())
	}

	@Test
	fun `Bob may call Duplicate on Alice's turn, and it's discarded in her Clean-up`() = runBlocking {
		game.put(bob.tavernMat, Duplicate)
		bob.script.pick(Duplicate)
		bob.gains(Silver)
		assertEquals(listOf<CardDef>(Silver, Silver), bob.discard.defs())
		turn.cleanUp()
		assertTrue(bob.inPlay.isEmpty())
		assertTrue(Duplicate in bob.discard.defs())
	}

	@Test
	fun `Guide called at the start of the turn discards the hand and draws 5, and calling it isn't playing it`() {
		repeat(5) { game.put(alice.deck, Copper) }
		repeat(6) { game.put(alice.deck, Estate) } // one for Guide's +1 Card, then the next hand
		play(Guide)
		alice.script.pick(Guide)
		val next = nextTurn()
		assertEquals(List<CardDef>(5) { Copper }, alice.hand.defs())
		assertEquals(listOf<CardDef>(Guide), alice.inPlay.defs())
		assertTrue(next.played.isEmpty(), "calling isn't playing")
		assertEquals(1, next.actions, "and uses no Action")
		assertTrue(game.log.any { it is GameEvent.Moved && it.reason == MoveReason.CALL && it.card.def == Guide })
	}

	@Test
	fun `a Reserve played at the start of a turn can be called in that same start of turn`() {
		repeat(20) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Guide)
		alice.script.pick(Guide) // Farmhands sets it aside, to be played next turn
		runBlocking { alice.gains(Farmhands) }
		alice.script.pick(Guide) // played to the mat, then called
		nextTurn()
		assertEquals(listOf<CardDef>(Guide), alice.inPlay.defs())
		assertEquals(5, alice.hand.size)
	}

	@Test
	fun `Ratcatcher called at the start of the turn trashes a card from the hand`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Curse, Copper) // the last is drawn by Ratcatcher
		play(Ratcatcher)
		alice.script.pick(Ratcatcher)
		alice.script.pick(Curse)
		nextTurn()
		assertEquals(listOf<CardDef>(Curse), game.trash.defs())
		assertEquals(4, alice.hand.size)
	}

	@Test
	fun `Transmogrify called at the start of the turn trashes a card and gains one costing up to $1 more, to the hand`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Estate)
		play(Transmogrify)
		alice.script.pick(Transmogrify)
		alice.script.pick(Estate)
		alice.script.pick(Silver)
		nextTurn()
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertTrue(Silver in alice.hand.defs())
	}

	@Test
	fun `Wine Merchant gives +1 Buy and +$4, and with $2 unspent may be discarded from the mat as the Buy phase ends`() = runBlocking {
		play(WineMerchant)
		assertEquals(4, turn.coins)
		assertEquals(1 + 1, turn.buys)
		assertEquals(listOf<CardDef>(WineMerchant), alice.tavernMat.defs())
		alice.script.pickNothing() // buys nothing
		alice.script.pick(WineMerchant)
		turn.buyPhase()
		assertTrue(alice.tavernMat.isEmpty())
		assertEquals(listOf<CardDef>(WineMerchant), alice.discard.defs())
	}

	@Test
	fun `Wine Merchant stays on the mat with less than $2 unspent`() = runBlocking {
		game.put(alice.tavernMat, WineMerchant)
		turn.record.coins = 1
		alice.script.pickNothing() // buys nothing; not asked about Wine Merchant
		turn.buyPhase()
		assertEquals(listOf<CardDef>(WineMerchant), alice.tavernMat.defs())
	}

	// ---- Distant Lands ----

	@Test
	fun `Distant Lands goes to the Tavern mat and is worth 4 there`() {
		play(DistantLands)
		assertEquals(listOf<CardDef>(DistantLands), alice.tavernMat.defs())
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
	fun `the score is listed by source, with copies worth the same together, VP tokens, and nothing worth nothing`() {
		game.put(alice.tavernMat, DistantLands)
		game.put(alice.hand, DistantLands) // off the mat: worth nothing, so it's no source
		game.put(alice.discard, Estate, Estate, Curse, Copper)
		alice.vpTokens = 3
		val sources = game.scoreSources(alice)
		assertEquals(
			setOf(Triple("VP tokens", 3, 1), Triple("Distant Lands", 1, 4), Triple("Estate", 2, 1), Triple("Curse", 1, -1)),
			sources.map { Triple(it.name, it.count, it.each) }.toSet(),
		)
		assertEquals(game.score(alice), sources.sumOf { it.total })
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
		assertEquals(listOf<CardDef>(ThroneRoom), alice.inPlay.defs())
		assertEquals(4, game.score(alice))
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

	// ---- Round 4: Travellers, Bridge Troll, Relic, the −$1 and −1 Card tokens ----

	private fun outside(card: CardDef) = game.pilesOutsideSupply.single { it.name == card.name }

	private fun minusCoinTokenHeld(player: Player) = player.extensions.get<MinusCoinToken>()?.held == true

	private fun minusCardTokenOnDeck(player: Player) = player.extensions.get<MinusCardToken>()?.onDeck == true

	/** Ends [turn] and starts Alice's next: for a third turn, since [nextTurn] always ends the first. */
	private fun nextTurnAfter(turn: Turn): Turn = runBlocking {
		turn.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	/** Plays [card] from [player]'s hand in [turn], a turn after Alice's first. */
	private fun play(turn: Turn, card: CardDef, player: Player = alice) = runBlocking { turn.play(game.put(player.hand, card).single()) }

	@Test
	fun `Page and Peasant bring their lines' piles outside the Supply, 5 cards each`() {
		for (upgrade in listOf(TreasureHunter, Warrior, Hero, Champion, Soldier, Fugitive, Disciple, Teacher)) {
			assertEquals(5, outside(upgrade).size, "$upgrade")
			assertTrue(game.supply.pileFor(upgrade) == null, "$upgrade isn't in the Supply")
		}
	}

	@Test
	fun `Page discarded from play in Clean-up is exchanged for a Treasure Hunter, which isn't a gain`() = runBlocking {
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Watchtower) // a gain would offer it
		play(Page)
		val pages = game.supply.pileFor(Page)!!.size
		alice.script.pick(Page)
		turn.cleanUp()
		assertEquals(listOf<CardDef>(TreasureHunter, Watchtower, Copper), alice.discard.defs(), "then the hand, with Page's Copper")
		assertEquals(pages + 1, game.supply.pileFor(Page)!!.size, "back on its pile")
		assertEquals(4, outside(TreasureHunter).size)
		assertTrue(turn.gainedBy(alice).isEmpty())
	}

	@Test
	fun `a Traveller can be kept, and isn't offered from the hand or once its upgrade has run out`() = runBlocking {
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Peasant) // discarded from the hand: not asked
		play(Peasant)
		play(Page)
		alice.script.pickNothing() // keeps the Peasant
		repeat(5) { alice.gains(TreasureHunter) } // the Treasure Hunters run out: the Page isn't asked
		turn.cleanUp()
		assertEquals(2, alice.discard.defs().count { it == Peasant })
		assertTrue(Page in alice.discard.defs())
	}

	@Test
	fun `Treasure Hunter gains a Silver per card the player to the right gained on their last turn`() {
		val carols = turnOf(carol) // Carol is to Alice's right
		buy(carols, coins = 8, Silver, Estate)
		runBlocking { PlayerScope(game, carol).gain(Curse) } // gained outside the Buy phase counts too
		runBlocking { carols.cleanUp() }
		val next = game.beginTurn(alice)
		val coins = next.coins
		val actions = next.actions
		play(next, TreasureHunter)
		assertEquals(listOf<CardDef>(Silver, Silver, Silver), alice.discard.defs())
		assertEquals(coins + 1, next.coins)
		assertEquals(actions + 1, next.actions)
	}

	@Test
	fun `Treasure Hunter gains nothing when the player to the right hasn't had a turn`() {
		play(TreasureHunter)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Warrior makes each other player discard a card per Traveller in play, trashing those costing $3 or $4`() {
		repeat(2) { game.put(alice.deck, Copper) }
		game.put(alice.inPlay, Page)
		game.put(bob.deck, Copper, Silver) // Silver on top
		game.put(carol.deck, Gold, Village)
		play(Warrior)
		assertEquals(2, alice.hand.size)
		assertEquals(listOf<CardDef>(Copper), bob.discard.defs())
		assertEquals(listOf<CardDef>(Gold), carol.discard.defs())
		assertTrue(Silver in game.trash && Village in game.trash)
	}

	@Test
	fun `Hero gives $2 and gains a Treasure of any cost`() {
		alice.script.pick(Gold)
		play(Hero)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
	}

	@Test
	fun `Champion gives +1 Action before each later Action, not itself, and stays in play for good`() {
		repeat(20) { game.put(alice.deck, Copper) }
		val actions = turn.actions
		play(Champion)
		assertEquals(actions + 1, turn.actions)
		play(Village)
		assertEquals(actions + 1 + 1 + 2, turn.actions)
		val next = nextTurnAfter(nextTurn())
		val now = next.actions
		play(next, Village)
		assertEquals(now + 1 + 2, next.actions)
		assertTrue(Champion in alice.inPlay.defs())
	}

	@Test
	fun `Champion's +1 Action comes before Snowy Village, which stops the rest`() {
		val actions = turn.actions
		play(Champion)
		play(SnowyVillage)
		play(Village)
		assertEquals(actions + 1 + 1 + 4, turn.actions)
	}

	@Test
	fun `Champion played twice by Throne Room gives +1 Action for its second play, and +2 after`() {
		repeat(20) { game.put(alice.deck, Copper) }
		val actions = turn.actions
		game.put(alice.hand, Champion)
		alice.script.pick(Champion)
		play(ThroneRoom)
		assertEquals(actions + 1 + 1 + 1, turn.actions)
		play(Village)
		assertEquals(actions + 3 + 2 + 2, turn.actions)
		nextTurn()
		assertEquals(listOf<CardDef>(ThroneRoom, Champion), alice.inPlay.defs())
	}

	@Test
	fun `Champion keeps other players' Attacks off you for the rest of the game`() {
		repeat(20) { game.put(alice.deck, Copper) }
		play(Champion)
		val bobs = turnOf(bob)
		play(bobs, Militia, player = bob) // Alice isn't asked to discard
		assertEquals(5, alice.hand.size)
	}

	@Test
	fun `Soldier gives $2 and $1 per other Attack in play, and makes those with 4 or more cards discard one`() {
		game.put(alice.inPlay, Militia)
		game.put(bob.hand, Copper, Copper, Estate, Copper)
		game.put(carol.hand, Copper, Copper, Copper)
		bob.script.pick(Estate)
		play(Soldier)
		assertEquals(3, turn.coins)
		assertEquals(listOf<CardDef>(Estate), bob.discard.defs())
		assertEquals(3, carol.hand.size)
	}

	@Test
	fun `Fugitive draws 2, gives +1 Action, then discards a card`() {
		game.put(alice.deck, Estate, Copper)
		val actions = turn.actions
		alice.script.pick(Estate)
		play(Fugitive)
		assertEquals(actions + 1, turn.actions)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
	}

	@Test
	fun `Disciple plays an Action twice and gains a copy of it`() {
		game.put(alice.deck, Copper, Copper)
		val actions = turn.actions
		alice.script.pick(Village)
		game.put(alice.hand, Village)
		play(Disciple)
		assertEquals(actions + 4, turn.actions)
		assertEquals(listOf<CardDef>(Village), alice.discard.defs())
	}

	@Test
	fun `Disciple gains no copy of a card from outside the Supply`() {
		game.put(alice.hand, Soldier)
		alice.script.pick(Soldier)
		play(Disciple)
		assertEquals(4, turn.coins, "played twice")
		assertTrue(alice.discard.isEmpty())
		assertEquals(5, outside(Soldier).size)
	}

	@Test
	fun `Bridge Troll gives the others their -$1 token, and +1 Buy and $1 off costs this turn and next`() {
		repeat(20) { game.put(alice.deck, Copper) }
		val buys = turn.buys
		play(BridgeTroll)
		assertTrue(minusCoinTokenHeld(bob) && minusCoinTokenHeld(carol))
		assertEquals(buys + 1, turn.buys)
		assertEquals(2, game.costOf(Village).coins)
		val next = nextTurn()
		assertEquals(1 + 1, next.buys)
		assertEquals(2, game.costOf(Village).coins)
		nextTurnAfter(next)
		assertEquals(3, game.costOf(Village).coins)
	}

	@Test
	fun `the -$1 token takes $1 off the next +$, once, and taking it again while held does nothing`() {
		val bobs = turnOf(bob)
		val them = PlayerScope(game, bob)
		them.takeMinusCoinToken()
		them.takeMinusCoinToken()
		play(bobs, Peasant, player = bob)
		assertEquals(0, bobs.coins)
		assertFalse(minusCoinTokenHeld(bob))
		play(bobs, Peasant, player = bob)
		assertEquals(1, bobs.coins)
		assertTrue(GameEvent.MinusTokenChanged(bob.id, MinusToken.COIN, on = false) in game.log)
	}

	@Test
	fun `the -$1 token comes off a Treasure's $ too, and stays through +$0`() {
		val bobs = turnOf(bob)
		PlayerScope(game, bob).takeMinusCoinToken()
		play(bobs, Champion, player = bob) // no +$
		assertTrue(minusCoinTokenHeld(bob))
		play(bobs, Silver, player = bob)
		assertEquals(1, bobs.coins)
		assertFalse(minusCoinTokenHeld(bob))
	}

	@Test
	fun `Relic makes $2 and puts each other player's -1 Card token on their deck`() {
		play(Relic)
		assertEquals(2, turn.coins)
		assertTrue(minusCardTokenOnDeck(bob) && minusCardTokenOnDeck(carol))
		assertTrue(GameEvent.MinusTokenChanged(bob.id, MinusToken.CARD, on = true) in game.log)
	}

	@Test
	fun `the -1 Card token is removed in place of the first card drawn`() {
		game.put(alice.deck, Silver, Gold) // Gold on top
		PlayerScope(game, alice).putMinusCardTokenOnDeck()
		PlayerScope(game, alice).putMinusCardTokenOnDeck() // already there: nothing more
		play(Page) // +1 Card: just the token
		assertTrue(alice.hand.isEmpty())
		assertFalse(minusCardTokenOnDeck(alice))
		play(Page)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
	}

	@Test
	fun `the -1 Card token goes even with no cards to draw, and without a shuffle`() {
		game.put(alice.discard, Copper, Copper)
		PlayerScope(game, alice).putMinusCardTokenOnDeck()
		play(Page)
		assertFalse(minusCardTokenOnDeck(alice))
		assertTrue(alice.hand.isEmpty())
		assertEquals(2, alice.discard.size, "not shuffled")
	}

	@Test
	fun `the -1 Card token makes the Clean-up hand one card short`() = runBlocking {
		repeat(10) { game.put(alice.deck, Copper) }
		PlayerScope(game, alice).putMinusCardTokenOnDeck()
		turn.cleanUp()
		assertEquals(4, alice.hand.size)
	}

	@Test
	fun `the -1 Card token costs a draw-until card one draw, and it still draws up to its number`() {
		repeat(10) { game.put(alice.deck, Copper) }
		PlayerScope(game, alice).putMinusCardTokenOnDeck()
		play(Library)
		assertEquals(7, alice.hand.size)
		assertFalse(minusCardTokenOnDeck(alice))
		assertEquals(3, alice.deck.size)
	}

	@Test
	fun `a draw-until card with the hand full already leaves the -1 Card token`() {
		repeat(7) { game.put(alice.hand, Copper) }
		game.put(alice.deck, Copper)
		PlayerScope(game, alice).putMinusCardTokenOnDeck()
		play(Watchtower)
		assertTrue(minusCardTokenOnDeck(alice))
		assertEquals(1, alice.deck.size)
	}
}
