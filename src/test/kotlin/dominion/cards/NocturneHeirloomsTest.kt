package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.KingdomPile
import dominion.game.Seat
import dominion.game.ScriptedDecider
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Nocturne's round 3: the Kingdom cards with Heirlooms (Shepherd, Secret Cave, Pooka, Cemetery),
 * the Heirlooms themselves, and Wish. Alice plays them on her turn.
 *
 * Rules: "Special setup" (Nocturne), and each card's Card Reference entry.
 */
class NocturneHeirloomsTest : CardTest(
	players = 3,
	kingdom = listOf(Shepherd, SecretCave, Pooka, Cemetery, Village, Smithy, ThroneRoom, Market, Militia, Cellar),
) {
	/** Ends [after] (Alice's first turn by default) and starts her next one, skipping the others'. */
	private fun nextTurn(after: Turn = turn): Turn = runBlocking {
		after.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	// ---- Setup ----

	private fun gameWith(kingdom: List<KingdomPile>, extraPiles: Map<dominion.game.GameRule.ExtraKingdomPile, KingdomPile> = emptyMap()) =
		Game(listOf(Seat("A", ScriptedDecider()), Seat("B", ScriptedDecider())), kingdom, Random(0), extraPiles = extraPiles)

	@Test
	fun `each Heirloom the kingdom brings replaces a Copper in every starting deck`() {
		val game = gameWith(listOf(Shepherd, Pooka, Village))
		for (player in game.players) {
			val start = game.cardsOf(player).map { it.def }
			assertEquals(10, start.size)
			assertEquals(5, start.count { it == Copper })
			assertEquals(3, start.count { it == Estate })
			assertTrue(Pasture in start && CursedGold in start)
		}
		assertTrue(game.cardsInGame.containsAll(listOf(Pasture, CursedGold)))
		assertFalse(gameWith(listOf(Village)).cardsInGame.any { it.isType(CardType.HEIRLOOM) })
	}

	@Test
	fun `a Bane with an Heirloom brings it too, being in the game`() {
		val game = gameWith(listOf(YoungWitch), extraPiles = mapOf(YoungWitch.Bane to SecretCave))
		for (player in game.players) assertEquals(1, game.cardsOf(player).count { it.def == MagicLamp })
		assertEquals(12, game.pile(Wish.Pile)!!.size)
	}

	@Test
	fun `Secret Cave brings the 12 Wishes, and Cemetery the 6 Ghosts`() {
		assertEquals(12, game.pile(Wish.Pile)!!.size)
		assertEquals(6, game.pile(Ghost.Pile)!!.size)
		assertTrue(game.supply.piles.none { it.name == "Wish" || it.name == "Ghost" })
	}

	@Test
	fun `an Heirloom belongs to no pile, so it can't be returned or exchanged`() {
		val pasture = game.put(alice.hand, Pasture).single()
		assertFalse(game.returnToPile(game.track(pasture)))
		assertFalse(game.canExchange(game.track(pasture), Silver))
		assertEquals(listOf<CardDef>(Pasture), alice.hand.defs())
	}

	// ---- Shepherd ----

	@Test
	fun `Shepherd discards the Victory cards chosen, revealed, for +2 Cards each`() {
		repeat(4) { game.put(alice.deck, Silver) }
		game.put(alice.hand, Estate, Pasture, Copper, Cemetery)
		alice.script.pick(Estate, Pasture)
		play(Shepherd)
		assertEquals(setOf<CardDef>(Estate, Pasture, Cemetery), alice.script.cardChoices.single().options.defs().toSet(), "Victory cards only")
		assertEquals(listOf<CardDef>(Estate, Pasture), alice.discard.defs())
		assertEquals(listOf<CardDef>(Estate, Pasture), game.log.filterIsInstance<GameEvent.Revealed>().single().cards.defs())
		assertEquals(2 + 4, alice.hand.size)
		assertEquals(2, turn.actions)
	}

	@Test
	fun `Shepherd discarding nothing draws nothing`() {
		game.put(alice.deck, Silver)
		game.put(alice.hand, Estate)
		alice.script.pickNothing()
		play(Shepherd)
		assertEquals(listOf<CardDef>(Estate), alice.hand.defs())
		assertEquals(2, turn.actions)
	}

	// ---- Secret Cave ----

	@Test
	fun `Secret Cave discarding 3 gives +$3 at the start of the next turn, and stays in play until then`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate, Estate, Curse)
		alice.script.pick(Estate, Estate, Curse)
		play(SecretCave)
		assertEquals(2, turn.actions)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		runBlocking { turn.cleanUp() }
		assertEquals(listOf<CardDef>(SecretCave), alice.inPlay.defs())
		val next = game.beginTurn(alice).also { runBlocking { it.startOfTurn() } }
		assertEquals(3, next.coins)
	}

	@Test
	fun `Secret Cave discarding nothing sets up nothing, and leaves play this turn`() {
		game.put(alice.hand, Estate, Estate, Estate)
		alice.script.pickNothing()
		play(SecretCave)
		val next = nextTurn()
		assertEquals(0, next.coins)
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Secret Cave with fewer than 3 cards to discard discards them for nothing`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(SecretCave)
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
		assertEquals(0, nextTurn().coins)
	}

	@Test
	fun `Throne Room on Secret Cave discarding 3 only once gives +$3 once`() {
		repeat(2) { game.put(alice.deck, Copper) }
		game.put(alice.hand, SecretCave, Estate, Estate, Estate)
		alice.script.pick(SecretCave)
		alice.script.pick(Estate, Estate, Estate)
		alice.script.pickNothing()
		play(ThroneRoom)
		runBlocking { turn.cleanUp() }
		assertEquals(setOf<CardDef>(ThroneRoom, SecretCave), alice.inPlay.defs().toSet())
		assertEquals(3, game.beginTurn(alice).also { runBlocking { it.startOfTurn() } }.coins)
	}

	// ---- Pooka and Cursed Gold ----

	@Test
	fun `Pooka trashes a Treasure other than Cursed Gold for +4 Cards`() {
		repeat(4) { game.put(alice.deck, Silver) }
		game.put(alice.hand, Copper, CursedGold, Estate)
		alice.script.pick(Copper)
		play(Pooka)
		assertEquals(listOf<CardDef>(Copper), alice.script.cardChoices.single().options.defs())
		assertEquals(listOf<CardDef>(Copper), game.trash.defs())
		assertEquals(2 + 4, alice.hand.size)
	}

	@Test
	fun `Pooka trashing nothing draws nothing`() {
		game.put(alice.deck, Silver)
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		play(Pooka)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `Cursed Gold makes $3 and gains a Curse`() {
		play(CursedGold)
		assertEquals(3, turn.coins)
		assertEquals(listOf<CardDef>(Curse), alice.discard.defs())
	}

	@Test
	fun `Cursed Gold makes $3 with no Curse left to gain`() {
		runBlocking { repeat(game.supply.pileNamed(Curse.name)!!.size) { bob.gains(Curse) } }
		play(CursedGold)
		assertEquals(3, turn.coins)
		assertTrue(alice.discard.isEmpty())
	}

	// ---- Cemetery and Haunted Mirror ----

	@Test
	fun `gaining Cemetery trashes up to 4 cards from the hand`() {
		game.put(alice.hand, Copper, Copper, Estate, Estate, Curse)
		alice.script.pick(Estate, Estate, Curse, Copper)
		runBlocking { alice.gains(Cemetery) }
		assertEquals(4, alice.script.cardChoices.single().max)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(4, game.trash.size)
	}

	@Test
	fun `gaining Cemetery may trash nothing, and it's worth 2 VP`() {
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		runBlocking { alice.gains(Cemetery) }
		assertTrue(game.trash.isEmpty())
		assertEquals(2, game.score(alice))
	}

	@Test
	fun `Haunted Mirror trashed lets its trasher discard an Action to gain a Ghost`() {
		repeat(4) { game.put(alice.deck, Silver) }
		game.put(alice.hand, HauntedMirror, Village)
		alice.script.pick(HauntedMirror)
		alice.script.pick(Village)
		play(Pooka)
		assertEquals(listOf<CardDef>(Village, Ghost), alice.discard.defs())
		assertEquals(5, game.pile(Ghost.Pile)!!.size)
		assertEquals(4, alice.hand.size, "Pooka's draw comes after the when-trash")
	}

	@Test
	fun `Haunted Mirror's discard is a may, and needs an Action`() {
		repeat(8) { game.put(alice.deck, Silver) }
		game.put(alice.hand, HauntedMirror, Village)
		alice.script.pick(HauntedMirror)
		alice.script.pickNothing()
		play(Pooka)
		assertEquals(6, game.pile(Ghost.Pile)!!.size)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Haunted Mirror with no Action in hand asks nothing`() {
		game.put(alice.hand, HauntedMirror, Estate)
		alice.script.pick(HauntedMirror)
		play(Pooka)
		assertEquals(1, alice.script.cardChoices.size)
	}

	// ---- Pasture ----

	@Test
	fun `Pasture makes $1 and is worth 1 VP per Estate`() {
		game.put(alice.deck, Estate, Estate, Estate, Pasture)
		assertEquals(3 + 3, game.score(alice))
		play(Pasture)
		assertEquals(1, turn.coins)
	}

	// ---- Magic Lamp and Wish ----

	@Test
	fun `Magic Lamp with 6 cards in play that are the only copies trashes itself for 3 Wishes`() {
		game.put(alice.inPlay, Village, Smithy, Market, Silver, Copper)
		play(MagicLamp)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(MagicLamp), game.trash.defs())
		assertEquals(List(3) { Wish }, alice.discard.defs())
		assertEquals(9, game.pile(Wish.Pile)!!.size)
	}

	@Test
	fun `Magic Lamp with only 5 such cards stays`() {
		game.put(alice.inPlay, Village, Smithy, Market, Copper, Copper, Silver, Silver)
		play(MagicLamp)
		assertEquals(1, turn.coins)
		assertTrue(game.trash.isEmpty())
		assertTrue(MagicLamp in alice.inPlay.defs())
	}

	@Test
	fun `Wish returns to its pile and gains a card costing up to $6 to the hand`() {
		alice.script.pick(Gold)
		play(Wish)
		assertEquals(2, turn.actions)
		assertEquals(13, game.pile(Wish.Pile)!!.size)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		assertTrue(alice.script.cardChoices.single().options.none { it.def == Province })
	}

	@Test
	fun `Throne Room on Wish gives +1 Action twice but gains once`() {
		game.put(alice.hand, Wish)
		alice.script.pick(Wish)
		alice.script.pick(Gold)
		play(ThroneRoom)
		assertEquals(1 + 2, turn.actions)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
	}
}
