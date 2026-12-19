package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Cornucopia and Guilds cards the 2nd edition removed, other than Doctor and Masterpiece
 * (OverpayTest) and Tournament (PilesOutsideSupplyTest). Alice plays them on her turn; Bob and
 * Carol are the other players, in turn order. The top of a deck is the card put there last.
 */
class CornucopiaGuildsFirstEditionTest : CardTest(players = 3) {

	/** Ends Alice's turn and starts Bob's (skipping what nothing here needs). */
	private fun bobsTurn(): Turn = runBlocking {
		turn.cleanUp()
		game.beginTurn(bob).also { it.startOfTurn() }
	}

	// ---- Farming Village ----

	@Test
	fun `Farming Village takes the first Action or Treasure into hand and discards the cards before it`() {
		game.put(alice.deck, Gold, Silver, Curse, Estate) // top: Estate, Curse, Silver
		play(FarmingVillage)
		assertEquals(1 + 2, turn.actions)
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
		assertEquals(setOf<CardDef>(Estate, Curse), alice.discard.defs().toSet())
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs(), "it stops at the first one")
	}

	@Test
	fun `an Action card stops Farming Village too`() {
		game.put(alice.deck, Gold, Smithy, Estate)
		play(FarmingVillage)
		assertEquals(listOf<CardDef>(Smithy), alice.hand.defs())
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	@Test
	fun `Farming Village finding no Action or Treasure discards everything it revealed`() {
		game.put(alice.deck, Estate)
		game.put(alice.discard, Duchy)
		play(FarmingVillage)
		assertTrue(alice.hand.isEmpty())
		assertEquals(setOf<CardDef>(Estate, Duchy), alice.discard.defs().toSet(), "the discard pile was shuffled in and revealed too")
		assertTrue(alice.deck.isEmpty())
	}

	// ---- Fortune Teller ----

	@Test
	fun `Fortune Teller has each other player put their first Victory card or Curse back on top and discard the rest`() {
		game.put(bob.deck, Copper, Estate, Silver, Smithy) // top: Smithy, Silver, Estate
		game.put(carol.deck, Gold, Curse, Copper) // top: Copper, Curse
		play(FortuneTeller)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Copper, Estate), bob.deck.defs(), "the Estate is back on top")
		assertEquals(setOf<CardDef>(Smithy, Silver), bob.discard.defs().toSet())
		assertEquals(listOf<CardDef>(Gold, Curse), carol.deck.defs(), "a Curse stops it too")
		assertEquals(listOf<CardDef>(Copper), carol.discard.defs())
	}

	@Test
	fun `a player with no Victory card or Curse to find discards everything revealed`() {
		game.put(bob.deck, Copper, Silver)
		play(FortuneTeller)
		assertTrue(bob.deck.isEmpty())
		assertEquals(setOf<CardDef>(Copper, Silver), bob.discard.defs().toSet())
	}

	@Test
	fun `Moat keeps Fortune Teller from touching a deck`() {
		game.put(bob.hand, Moat)
		game.put(bob.deck, Estate, Copper)
		bob.script.response(Moat)
		play(FortuneTeller)
		assertEquals(listOf<CardDef>(Estate, Copper), bob.deck.defs())
		assertTrue(bob.discard.isEmpty())
	}

	// ---- Harvest ----

	@Test
	fun `Harvest discards the top 4 cards and gives +$1 per differently named one`() {
		game.put(alice.deck, Gold, Copper, Estate, Copper, Silver) // top: Silver, Copper, Estate, Copper
		play(Harvest)
		assertEquals(3, turn.coins, "Silver, Copper and Estate")
		assertEquals(4, alice.discard.size)
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	@Test
	fun `Harvest with fewer than 4 cards to reveal counts the ones there were`() {
		game.put(alice.deck, Copper)
		game.put(alice.discard, Silver)
		play(Harvest)
		assertEquals(2, turn.coins)
		assertEquals(setOf<CardDef>(Copper, Silver), alice.discard.defs().toSet())
	}

	// ---- Horse Traders ----

	@Test
	fun `Horse Traders gives +1 Buy and +$3, and discards 2 cards`() {
		game.put(alice.hand, Estate, Copper, Curse)
		alice.script.pick(Estate, Curse)
		play(HorseTraders)
		assertEquals(2, turn.buys)
		assertEquals(3, turn.coins)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(setOf<CardDef>(Estate, Curse), alice.discard.defs().toSet())
	}

	@Test
	fun `with 1 card in hand, Horse Traders discards that one and still gives its bonuses`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(HorseTraders)
		assertTrue(alice.hand.isEmpty())
		assertEquals(3, turn.coins)
	}

	@Test
	fun `set aside when Alice plays Militia, Horse Traders comes back with +1 Card at the start of Bob's turn`() {
		val traders = game.put(bob.hand, HorseTraders, Copper, Copper, Copper, Estate).first()
		game.put(bob.deck, Silver)
		bob.script.response(HorseTraders) // set it aside
		bob.script.pick(Estate) // then discard down to 3 from the 4 left
		play(Militia)
		assertEquals(listOf<CardDef>(Copper, Copper, Copper), bob.hand.defs())
		val setAside = game.zoneOf(traders)
		assertTrue(setAside != bob.hand && setAside != bob.discard, "set aside, out of the hand: $setAside")

		bobsTurn()
		assertEquals(setOf<CardDef>(Copper, Silver, HorseTraders), bob.hand.defs().toSet())
		assertEquals(5, bob.hand.size)
	}

	@Test
	fun `a player who keeps Horse Traders in hand discards as usual`() {
		game.put(bob.hand, HorseTraders, Copper, Copper, Copper, Estate)
		bob.script.noResponse()
		bob.script.pick(Estate, Copper)
		play(Militia)
		assertEquals(listOf<CardDef>(HorseTraders, Copper, Copper), bob.hand.defs())
	}

	@Test
	fun `two Horse Traders can both be set aside for one Attack, and each brings a card`() {
		game.put(bob.hand, HorseTraders, HorseTraders)
		game.put(bob.deck, Silver, Gold)
		bob.script.response(HorseTraders)
		bob.script.response(HorseTraders)
		play(Militia)
		assertTrue(bob.hand.isEmpty())

		bobsTurn()
		assertEquals(setOf<CardDef>(HorseTraders, Silver, Gold), bob.hand.defs().toSet())
		assertEquals(4, bob.hand.size)
	}

	@Test
	fun `Horse Traders can be set aside and Moat revealed for the same Attack`() {
		game.put(bob.hand, HorseTraders, Moat, Copper, Copper, Copper, Copper)
		bob.script.response(HorseTraders)
		bob.script.response(Moat)
		play(Militia)
		assertEquals(listOf<CardDef>(Moat, Copper, Copper, Copper, Copper), bob.hand.defs(), "Moat kept Militia away")
	}

	@Test
	fun `a Horse Traders drawn by Diplomat can still be set aside for the same Attack`() {
		game.put(bob.hand, Diplomat, Copper, Copper, Copper, Copper)
		game.put(bob.deck, Estate, HorseTraders) // top: Horse Traders, Estate
		bob.script.response(Diplomat) // reveal it: draw 2, then discard 3
		bob.script.pick(Estate, Copper, Copper)
		bob.script.response(HorseTraders)
		play(Militia)
		assertEquals(listOf<CardDef>(Diplomat, Copper, Copper), bob.hand.defs(), "3 cards left, so Militia takes none")
	}

	@Test
	fun `Horse Traders isn't offered for its owner's own Attack`() {
		game.put(alice.hand, HorseTraders)
		play(Militia)
		assertEquals(listOf<CardDef>(HorseTraders), alice.hand.defs())
	}

	// ---- Taxman ----

	@Test
	fun `Taxman trashes a Treasure, others with 5 cards discard a copy or reveal their hand, and a better Treasure goes onto the deck`() {
		game.put(alice.hand, Silver)
		game.put(bob.hand, Silver, Copper, Copper, Copper, Copper)
		game.put(carol.hand, Copper, Copper, Copper, Copper, Estate)
		alice.script.pick(Silver) // trash
		alice.script.pick(Gold) // gain
		play(Taxman)
		assertEquals(listOf<CardDef>(Silver), game.trash.defs())
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
		assertEquals(5, carol.hand.size)
		assertTrue(game.log.any { it is GameEvent.Revealed && it.player == carol.id && it.wholeHand }, "Carol shows she has no Silver")
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	@Test
	fun `a player with fewer than 5 cards in hand keeps their copy`() {
		game.put(alice.hand, Silver)
		game.put(bob.hand, Silver, Copper, Copper, Copper)
		alice.script.pick(Silver)
		alice.script.pick(Gold)
		play(Taxman)
		assertEquals(4, bob.hand.size)
		assertTrue(game.log.none { it is GameEvent.Revealed && it.player == bob.id })
	}

	@Test
	fun `Taxman trashing nothing does nothing else`() {
		game.put(alice.hand, Silver)
		game.put(bob.hand, Silver, Copper, Copper, Copper, Copper)
		alice.script.pickNothing()
		play(Taxman)
		assertEquals(5, bob.hand.size)
		assertTrue(alice.deck.isEmpty())
	}
}
