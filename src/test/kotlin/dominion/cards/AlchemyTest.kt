package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Cost
import dominion.game.CostRelation
import dominion.game.CostRelation.EXACTLY
import dominion.game.CostRelation.LESS
import dominion.game.CostRelation.UP_TO
import dominion.game.GainLimit
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import dominion.game.upTo
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Alchemy: Potion costs, the Potion card, and the twelve kingdom cards except Possession (which
 * has [PossessionTest]). Alice plays the cards; Bob and Carol are the others.
 *
 * Rules: "Card costs", "Potions", and each card's Card Reference entry.
 */
class AlchemyTest : CardTest(
	players = 3,
	kingdom = ALCHEMY + listOf(ThroneRoom, Remodel, Swindler, Saboteur, Talisman, Bridge, Mill, Smithy, Village),
) {
	/** Alice's Buy phase, with nothing in hand: she buys [buys] in order, then stops if she has buys left. */
	private fun buy(vararg buys: CardDef) = runBlocking {
		for (card in buys) alice.script.pick(card)
		if (turn.buys > buys.size) alice.script.pickNothing()
		turn.buyPhase()
	}

	private fun cleanUp() = runBlocking { turn.cleanUp() }

	// ---- Costs ----

	@Test
	fun `costs compare part by part, so a Potion card is neither cheaper nor dearer than a $ card it can't match`() {
		fun allows(relation: CostRelation, cost: Int, potions: Int, limit: Int, limitPotions: Int) =
			relation.allows(Cost(cost, potions), Cost(limit, limitPotions))
		assertTrue(allows(UP_TO, 4, 1, 6, 1), "Golem is up to \$6P")
		assertFalse(allows(UP_TO, 4, 1, 6, 0), "but not up to \$6")
		assertTrue(allows(EXACTLY, 4, 1, 4, 1))
		assertFalse(allows(EXACTLY, 4, 1, 4, 0), "Golem doesn't cost exactly \$4")
		assertFalse(allows(LESS, 4, 1, 6, 0), "Golem doesn't cost less than Gold…")
		assertFalse(allows(LESS, 6, 0, 4, 1), "…nor Gold less than Golem")
		assertTrue(allows(LESS, 4, 0, 4, 1), "the same \$ without the Potion is less")
		assertTrue(allows(LESS, 3, 1, 4, 1))
		assertFalse(allows(LESS, 4, 1, 4, 1))
		assertEquals("costing up to \$6P", upTo(Cost(6, potions = 1)).description)
	}

	@Test
	fun `a cheaper card isn't one costing $1 less, so trashing Golem allows a $4 card`() {
		val cheaper = GainLimit.cheaper() // Stonemason's
		assertTrue(cheaper.allows(game, Golem, Smithy), "\$4 is cheaper than \$4P")
		assertTrue(cheaper.allows(game, Golem, Familiar), "and so is \$3P")
		assertFalse(cheaper.allows(game, Golem, Golem))
		assertFalse(GainLimit(-1).allows(game, Golem, Smithy), "\$1 less is up to \$3P, which \$4 isn't")
	}

	@Test
	fun `a kingdom with a Potion card adds 16 Potions, after the other basic Treasures`() {
		val names = game.supply.piles.map { it.name }
		assertEquals(16, game.supply.pileNamed("Potion")?.size)
		assertEquals(names.indexOf("Gold") + 1, names.indexOf("Potion"))
		assertNull(scriptedGame(kingdom = listOf(Herbalist, Apprentice, Smithy)).supply.pileNamed("Potion"), "Herbalist and Apprentice cost no Potion")
	}

	@Test
	fun `buying a Potion card takes a Potion as well as the $`() {
		play(Potion)
		play(Gold)
		buy(Familiar)
		assertEquals(listOf<CardDef>(Familiar), alice.discard.defs())
		assertEquals(0, turn.coins)
		assertEquals(0, turn.potions)
	}

	@Test
	fun `without a Potion, a Potion card can't be bought, however much $ there is`() {
		play(Gold)
		play(Gold)
		alice.script.pick(Familiar)
		assertFailsWith<AssertionError> { runBlocking { turn.buyPhase() } }
	}

	@Test
	fun `a Potion is spent by the buy, so a second Potion card needs a second Potion`() {
		play(Herbalist) // +1 Buy, +$1
		play(Potion)
		play(Gold)
		play(Gold)
		alice.script.pick(Familiar)
		alice.script.pick(Familiar)
		assertFailsWith<AssertionError> { runBlocking { turn.buyPhase() } }
		assertEquals(listOf<CardDef>(Familiar), alice.discard.defs())
	}

	// ---- Older cards that compare costs ----

	@Test
	fun `Remodel keeps the Potion in its limit, so trashing Golem can gain Possession`() {
		game.put(alice.hand, Golem)
		alice.script.pick(Golem)
		alice.script.pick(Possession) // $6P: up to $4P + $2
		play(Remodel)
		assertEquals(listOf<CardDef>(Possession), alice.discard.defs())
	}

	@Test
	fun `Swindler's replacement costs the same, Potion included`() {
		game.put(bob.deck, Golem)
		alice.script.pick(Golem) // the only other card costing $4P
		play(Swindler)
		assertEquals(listOf<CardDef>(Golem), bob.discard.defs())
	}

	@Test
	fun `Swindler can't replace a $3 card with a $3P one`() {
		game.put(bob.deck, Silver)
		alice.script.pick(Familiar)
		assertFailsWith<AssertionError> { play(Swindler) }
	}

	@Test
	fun `Saboteur's gain keeps the trashed card's Potion`() {
		game.put(bob.deck, Golem)
		bob.script.pick(Apothecary) // up to $2P
		play(Saboteur)
		assertEquals(listOf<CardDef>(Apothecary), bob.discard.defs())
	}

	@Test
	fun `Talisman doesn't copy a card with a Potion in its cost, which isn't $4 or less`() {
		play(Talisman)
		play(Potion)
		play(Gold)
		buy(Familiar)
		assertEquals(listOf<CardDef>(Familiar), alice.discard.defs())
	}

	// ---- Transmute ----

	@Test
	fun `Transmute gains one card for each type the trashed card has, in the card's order`() {
		game.put(alice.hand, Mill)
		alice.script.pick(Mill) // Action and Victory
		play(Transmute)
		assertEquals(listOf<CardDef>(Duchy, Gold), alice.discard.defs())
	}

	@Test
	fun `Transmute turns a Treasure into a Transmute, and a Curse into nothing`() {
		game.put(alice.hand, Copper, Curse)
		alice.script.pick(Copper)
		alice.script.pick(Curse)
		play(Transmute)
		play(Transmute)
		assertEquals(listOf<CardDef>(Transmute), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Curse), game.trash.defs())
	}

	// ---- Vineyard ----

	@Test
	fun `Vineyard is worth 1 VP per 3 Action cards, counting Action-Victory cards`() {
		game.put(alice.deck, Vineyard, Mill, Smithy, Smithy, Smithy, Smithy, Smithy, Estate)
		assertEquals(2 + 1 + 1, game.score(alice), "Vineyard 2 (6 Actions), Mill 1, Estate 1")
	}

	// ---- Apothecary ----

	@Test
	fun `Apothecary draws, then takes the Coppers and Potions of the next 4 and puts the rest back`() {
		game.put(alice.deck, Gold, Duchy, Silver, Potion, Copper, Estate) // Estate on top, drawn first
		alice.script.order(Silver, Duchy) // Silver back on top
		play(Apothecary)
		assertEquals(listOf<CardDef>(Estate, Copper, Potion), alice.hand.defs())
		assertEquals(listOf<CardDef>(Gold, Duchy, Silver), alice.deck.defs(), "bottom to top")
	}

	// ---- Herbalist ----

	@Test
	fun `Herbalist puts one Treasure discarded from play onto the deck, so it's drawn next`() {
		game.put(alice.deck, Estate, Estate, Estate, Estate, Estate)
		play(Herbalist)
		play(Gold)
		play(Silver)
		play(Copper)
		alice.script.yes() // asked as Gold is discarded; then the ability is used up
		cleanUp()
		assertTrue(Gold in alice.hand)
		assertEquals(setOf<CardDef>(Herbalist, Silver, Copper), alice.discard.defs().toSet())
	}

	@Test
	fun `Herbalist asks again for the next Treasure if the first is left`() {
		game.put(alice.deck, Estate, Estate, Estate, Estate, Estate)
		play(Herbalist)
		play(Gold)
		play(Silver)
		play(Copper)
		alice.script.no() // not the Gold
		alice.script.yes() // the Silver; Copper isn't asked about
		cleanUp()
		assertTrue(Silver in alice.hand)
		assertFalse(Gold in alice.hand)
	}

	@Test
	fun `Herbalist played twice puts two Treasures onto the deck`() {
		game.put(alice.deck, Estate, Estate, Estate, Estate, Estate)
		game.put(alice.hand, Herbalist)
		alice.script.pick(Herbalist)
		play(ThroneRoom)
		play(Gold)
		play(Silver)
		alice.script.yes() // the Gold
		alice.script.yes() // the Silver
		cleanUp()
		assertTrue(Gold in alice.hand && Silver in alice.hand)
	}

	// ---- Scrying Pool ----

	@Test
	fun `Scrying Pool discards or keeps everyone's top card as Alice chooses, then she takes Actions up to a non-Action`() {
		game.put(alice.deck, Gold, Copper, Smithy, Village, Estate) // Estate on top
		game.put(bob.deck, Gold)
		game.put(carol.deck, Copper)
		alice.script.pick(Estate) // discard her own Estate
		alice.script.pick(Gold) // discard Bob's Gold
		alice.script.pickNothing() // leave Carol's Copper
		play(ScryingPool)
		assertEquals(listOf<CardDef>(Village, Smithy, Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
		assertEquals(listOf<CardDef>(Gold), bob.discard.defs())
		assertEquals(listOf<CardDef>(Copper), carol.deck.defs())
	}

	@Test
	fun `Scrying Pool's own top card, put back, is the first card of the dig`() {
		game.put(alice.deck, Silver, Smithy) // Smithy on top
		alice.script.pickNothing() // keep the Smithy
		play(ScryingPool)
		assertEquals(listOf<CardDef>(Smithy, Silver), alice.hand.defs())
	}

	// ---- University ----

	@Test
	fun `University gains an Action card costing up to $5`() {
		alice.script.pick(Smithy)
		play(University)
		assertEquals(1 + 2, turn.actions)
		assertEquals(listOf<CardDef>(Smithy), alice.discard.defs())
	}

	@Test
	fun `University can't gain a card with a Potion in its cost`() {
		alice.script.pick(Apothecary)
		assertFailsWith<AssertionError> { play(University) }
	}

	// ---- Alchemist ----

	@Test
	fun `Alchemist may go onto the deck at the start of Clean-up if a Potion is in play, and is drawn again`() {
		game.put(alice.deck, Estate, Estate, Estate, Estate, Estate, Estate, Estate)
		play(Alchemist)
		play(Potion)
		alice.script.yes()
		cleanUp()
		assertTrue(Alchemist in alice.hand)
	}

	@Test
	fun `without a Potion in play, Alchemist isn't asked about`() {
		game.put(alice.deck, Estate, Estate, Estate, Estate, Estate, Estate, Estate)
		play(Alchemist)
		cleanUp()
		assertTrue(Alchemist in alice.discard)
	}

	@Test
	fun `Alchemist played twice can only go onto the deck once`() {
		repeat(9) { game.put(alice.deck, Estate) }
		game.put(alice.hand, Alchemist)
		alice.script.pick(Alchemist)
		play(ThroneRoom)
		play(Potion)
		alice.script.yes() // the second ability can't move it any more, so it doesn't ask
		cleanUp()
		assertTrue(Alchemist in alice.hand)
	}

	// ---- Familiar ----

	@Test
	fun `Familiar draws and gives each other player a Curse`() {
		game.put(alice.deck, Silver)
		play(Familiar)
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
	}

	// ---- Philosopher's Stone ----

	@Test
	fun `Philosopher's Stone makes $1 per 5 cards in the deck and discard pile together`() {
		repeat(7) { game.put(alice.deck, Copper) }
		repeat(4) { game.put(alice.discard, Estate) }
		play(PhilosophersStone)
		assertEquals(2, turn.coins, "11 cards")
	}

	// ---- Golem ----

	@Test
	fun `Golem digs past Golems for 2 Actions, discards the rest, and plays them in the order chosen`() {
		game.put(alice.deck, Gold, Gold, Gold, Gold, Smithy, Copper, Village, Golem, Estate) // Estate on top
		alice.script.pick(Village) // first
		play(Golem)
		assertEquals(listOf<CardDef>(Golem, Village, Smithy), alice.inPlay.defs())
		assertEquals(setOf<CardDef>(Estate, Golem, Copper), alice.discard.defs().toSet())
		assertEquals(listOf<CardDef>(Gold, Gold, Gold, Gold), alice.hand.defs())
		assertEquals(1 + 2, turn.actions, "Village's +2 Actions; Golem's plays used none")
	}

	@Test
	fun `Golem with only one Action to find plays it, and two copies of a card need no choice`() {
		game.put(alice.deck, Silver, Village, Copper)
		play(Golem)
		assertEquals(listOf<CardDef>(Golem, Village), alice.inPlay.defs())

		game.put(alice.deck, Silver, Silver, Village, Village)
		play(Golem)
		assertEquals(listOf<CardDef>(Golem, Village, Golem, Village, Village), alice.inPlay.defs())
	}

	// ---- Apprentice ----

	@Test
	fun `Apprentice draws a card per $1 of the trashed card's cost, and 2 more for a Potion`() {
		repeat(20) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Gold, Golem)
		alice.script.pick(Gold)
		play(Apprentice)
		assertEquals(6 + 1, alice.hand.size, "6 drawn, and the Golem")
		alice.script.pick(Golem)
		play(Apprentice)
		assertEquals(6 + 4 + 2, alice.hand.size, "4 + 2 more")
	}

	@Test
	fun `Apprentice checks the cost after trashing, so a cost reduction draws fewer`() {
		repeat(20) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Gold)
		play(Bridge) // cards cost $1 less this turn
		alice.script.pick(Gold)
		play(Apprentice)
		assertEquals(5, alice.hand.size)
	}

	@Test
	fun `a Potion played on someone else's turn makes nothing to spend`() {
		val potion = game.put(bob.hand, Potion).single()
		runBlocking { turn.play(potion, by = bob) }
		assertEquals(0, turn.potions)
	}
}
