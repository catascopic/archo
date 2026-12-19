package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.PlayerScope
import dominion.game.defs
import dominion.game.isProtectedFromAttacks
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Hinterlands cards the 2nd edition removed. Alice plays them on her turn; Bob and Carol are
 * the others, in turn order. In `game.put(deck, …)` the last card is on top. Duchess is in the
 * kingdom, so gaining a Duchy offers one.
 */
class HinterlandsFirstEditionTest : CardTest(
	players = 3,
	kingdom = HINTERLANDS_FIRST_EDITION + Moat,
) {
	/** Alice's Buy phase: she plays [treasures] from her hand, then buys [card] with her one Buy. */
	private suspend fun buyWith(card: CardDef, vararg treasures: CardDef) {
		game.put(alice.hand, *treasures)
		alice.script.pick(*treasures)
		alice.script.pick(card)
		turn.buyPhase()
	}

	/** Who gained a [card], in order. */
	private fun gainersOf(card: CardDef) = game.log.filterIsInstance<GameEvent.Moved>()
		.filter { it.reason == MoveReason.GAIN && it.card.def == card }
		.map { it.to.owner }

	// ---- Cache ----

	@Test
	fun `gaining Cache gains two Coppers`() = runBlocking {
		alice.gains(Cache)
		assertEquals(listOf<CardDef>(Cache, Copper, Copper), alice.discard.defs())
	}

	// ---- Duchess ----

	@Test
	fun `with Duchess, each player looks at their top card and may discard it`() {
		game.put(alice.deck, Estate)
		game.put(bob.deck, Gold)
		alice.script.yes() // discard her Estate
		bob.script.no() // keep his Gold; Carol has no deck, so she isn't asked
		play(Duchess)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
		assertEquals(listOf<CardDef>(Gold), bob.deck.defs())
	}

	@Test
	fun `in games with Duchess, gaining a Duchy lets you gain a Duchess`() = runBlocking {
		alice.script.pick(Duchess)
		alice.gains(Duchy)
		assertEquals(listOf<CardDef>(Duchy, Duchess), alice.discard.defs())
	}

	@Test
	fun `the Duchess is optional, and offered on another player's turn too`() = runBlocking {
		alice.script.pickNothing()
		alice.gains(Duchy)
		bob.script.pick(Duchess)
		bob.gains(Duchy)
		assertEquals(listOf<CardDef>(Duchy), alice.discard.defs())
		assertEquals(listOf<CardDef>(Duchy, Duchess), bob.discard.defs())
	}

	// ---- Embassy ----

	@Test
	fun `Embassy draws 5 and discards 3`() {
		repeat(5) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Estate)
		alice.script.pick(Estate, Copper, Copper)
		play(Embassy)
		assertEquals(3, alice.hand.size)
		assertEquals(3, alice.discard.size)
	}

	@Test
	fun `gaining Embassy gives each other player a Silver`() = runBlocking {
		alice.gains(Embassy)
		assertEquals(listOf(bob.id, carol.id), gainersOf(Silver))
		assertEquals(listOf<CardDef>(Embassy), alice.discard.defs())
	}

	@Test
	fun `Embassy gained on another player's turn gives the current player their Silver first`() = runBlocking {
		bob.gains(Embassy) // on Alice's turn
		assertEquals(listOf(alice.id, carol.id), gainersOf(Silver), "Alice first, then Carol; not Carol first")
	}

	// ---- Ill-Gotten Gains ----

	@Test
	fun `Ill-Gotten Gains makes $1 and may gain a Copper to the hand`() {
		alice.script.pick(Copper)
		play(IllGottenGains)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `the Copper is optional`() {
		alice.script.pickNothing()
		play(IllGottenGains)
		assertTrue(alice.hand.isEmpty())
	}

	@Test
	fun `gaining Ill-Gotten Gains curses the others, and Moat can't be revealed`() = runBlocking {
		game.put(bob.hand, Moat) // not offered: no Attack was played
		alice.gains(IllGottenGains)
		assertEquals(listOf(bob.id, carol.id), gainersOf(Curse))
	}

	// ---- Mandarin ----

	@Test
	fun `Mandarin gives +$3 and puts a card from the hand onto the deck`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(Mandarin)
		assertEquals(3, turn.coins)
		assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
	}

	@Test
	fun `gaining Mandarin puts the Treasures in play onto the deck in any order, keeping their $`() = runBlocking {
		game.put(alice.inPlay, Silver, Gold, Copper, Village)
		alice.script.order(Gold, Silver, Copper) // Gold on top
		val coins = turn.coins
		alice.gains(Mandarin)
		assertEquals(listOf<CardDef>(Copper, Silver, Gold), alice.deck.defs(), "bottom to top")
		assertEquals(listOf<CardDef>(Village), alice.inPlay.defs())
		assertEquals(coins, turn.coins)
	}

	// ---- Noble Brigand ----

	@Test
	fun `Noble Brigand trashes a Silver or Gold Alice picks, and she gains them, and no Treasure means a Copper`() {
		game.put(bob.deck, Estate, Silver)
		game.put(carol.deck, Estate, Estate)
		alice.script.pick(Silver) // Bob's; Carol has none, so she isn't asked
		play(NobleBrigand)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
		assertTrue(game.trash.isEmpty())
		assertEquals(listOf<CardDef>(Estate), bob.discard.defs())
		assertEquals(listOf<CardDef>(Estate, Estate, Copper), carol.discard.defs())
		assertEquals(listOf("Choose a Silver or Gold Bob revealed for Bob to trash"), alice.script.prompts)
	}

	@Test
	fun `a revealed Copper means no Copper is gained, though nothing is trashed`() {
		game.put(bob.deck, Copper, Estate)
		play(NobleBrigand) // Carol has no deck: she reveals no Treasure, so she gains a Copper
		assertEquals(listOf<CardDef>(Copper, Estate).toSet(), bob.discard.defs().toSet())
		assertEquals(listOf<CardDef>(Copper), carol.discard.defs())
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Moat protects from a played Noble Brigand`() {
		game.put(bob.hand, Moat)
		game.put(bob.deck, Estate, Gold)
		game.put(carol.deck, Estate, Silver)
		bob.script.response(Moat)
		alice.script.pick(Silver) // Carol's
		play(NobleBrigand)
		assertEquals(listOf<CardDef>(Estate, Gold), bob.deck.defs(), "untouched")
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	@Test
	fun `buying Noble Brigand does its attack before gaining it, and Moat can't be revealed`() = runBlocking {
		game.put(bob.hand, Moat)
		game.put(bob.deck, Estate, Gold)
		game.put(carol.deck, Silver, Gold)
		game.put(alice.hand, Silver, Silver)
		alice.script.pick(Silver, Silver)
		alice.script.pick(NobleBrigand)
		alice.script.pick(Gold) // Bob's
		alice.script.pick(Silver) // Carol's
		turn.buyPhase()
		assertEquals(listOf<CardDef>(Gold, Silver, NobleBrigand), alice.discard.defs())
		assertEquals(listOf<CardDef>(Gold), carol.discard.defs())
	}

	@Test
	fun `Lighthouse doesn't protect from the attack of buying Noble Brigand, as no Attack was played`() = runBlocking {
		turn.cleanUp()
		val carols = game.beginTurn(carol)
		carols.play(game.put(carol.hand, Lighthouse).single())
		carols.cleanUp()
		val alices = game.beginTurn(alice)
		assertTrue(game.isProtectedFromAttacks(carol), "from Attacks played until her next turn")
		game.put(carol.deck, Estate, Gold)
		game.put(alice.hand, Silver, Silver)
		alice.script.pick(Silver, Silver)
		alice.script.pick(NobleBrigand)
		alice.script.pick(Gold) // Carol's
		alices.buyPhase()
		assertEquals(listOf<CardDef>(Estate), carol.discard.defs())
		assertEquals(listOf<CardDef>(Gold, NobleBrigand), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper), bob.discard.defs(), "Bob had no deck, so no Treasure")
	}

	// ---- Nomad Camp ----

	@Test
	fun `Nomad Camp gives +1 Buy and +$2`() {
		play(NomadCamp)
		assertEquals(2, turn.buys)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Nomad Camp is gained onto the deck, bought or not`() = runBlocking {
		alice.gains(NomadCamp)
		buyWith(NomadCamp, Silver, Silver)
		assertEquals(listOf<CardDef>(NomadCamp, NomadCamp), alice.deck.defs())
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `a gain that names the hand still puts Nomad Camp there`() = runBlocking {
		PlayerScope(game, alice).gain(NomadCamp, alice.hand)
		assertEquals(listOf<CardDef>(NomadCamp), alice.hand.defs())
	}

	// ---- Oracle ----

	@Test
	fun `Oracle lets Alice choose for everyone, and then she draws 2`() {
		game.put(alice.deck, Copper, Gold, Silver)
		game.put(bob.deck, Estate, Gold)
		alice.script.option(Oracle.Choice.PUT_BACK) // her own
		alice.script.order(Gold, Silver)
		alice.script.option(Oracle.Choice.DISCARD) // Bob's; Carol has no deck
		play(Oracle)
		assertEquals(setOf(Gold, Silver), alice.hand.defs().toSet())
		assertEquals(listOf<CardDef>(Copper), alice.deck.defs())
		assertEquals(setOf(Estate, Gold), bob.discard.defs().toSet())
	}

	@Test
	fun `cards Oracle puts back are ordered by their owner, and Moat protects`() {
		game.put(alice.deck, Copper, Copper)
		game.put(bob.deck, Estate, Gold)
		game.put(carol.hand, Moat)
		game.put(carol.deck, Gold, Gold)
		alice.script.option(Oracle.Choice.DISCARD) // her own Coppers
		alice.script.option(Oracle.Choice.PUT_BACK) // Bob's
		bob.script.order(Estate, Gold) // Bob puts the Estate on top
		carol.script.response(Moat)
		play(Oracle)
		assertEquals(listOf<CardDef>(Gold, Estate), bob.deck.defs(), "bottom to top")
		assertEquals(listOf<CardDef>(Gold, Gold), carol.deck.defs())
		assertEquals(listOf<CardDef>(Copper, Copper), alice.hand.defs(), "her discard pile was shuffled to draw them")
	}

	// ---- Silk Road ----

	@Test
	fun `Silk Road is worth 1 VP per 4 Victory cards, counting itself`() {
		game.put(alice.deck, SilkRoad, SilkRoad, Duchy, Estate, Estate, Estate, Estate, Estate)
		assertEquals(2 + 2 + 3 + 5, game.score(alice))
	}
}
