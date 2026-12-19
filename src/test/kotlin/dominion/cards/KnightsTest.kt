package dominion.cards

import dominion.bots.BalancedBuyRules
import dominion.bots.HeuristicBot
import dominion.cli.chooseExtraPiles
import dominion.cli.parseCardNames
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Seat
import dominion.game.Sight
import dominion.game.SupplyPile
import dominion.game.Visibility
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The ten Knights, in their shuffled pile. Alice plays them on her turn; Bob and Carol are attacked. */
class KnightsTest : CardTest(
	players = 3,
	kingdom = listOf(Knights, ThroneRoom, BandOfMisfits, Chapel, Squire, Moat, Village),
) {
	private val pile: SupplyPile get() = game.supply.pileNamed("Knights")!!

	/** Puts another [knight] on top of the Knights pile, so it's the one that can be gained or played from there. */
	private fun onTop(knight: CardDef) = game.put(pile, knight)

	// ---- The pile ----

	@Test
	fun `the Knights pile has one of each Knight, shuffled, and only its top card is seen`() {
		assertEquals(KNIGHTS.toSet(), pile.defs().toSet())
		assertEquals(10, pile.size)
		assertEquals(Visibility.TOP_CARD, pile.visibility)
		assertFalse(Sight(bob.id).seesInto(pile))
		assertEquals(setOf(CardType.ACTION, CardType.ATTACK, CardType.KNIGHT), pile.types)
		assertTrue(game.cardsInGame.containsAll(KNIGHTS))
	}

	@Test
	fun `each Knight is an Action-Attack-Knight, and Sir Martin costs $4`() {
		for (knight in KNIGHTS) {
			assertTrue(knight.isType(CardType.ACTION) && knight.isType(CardType.ATTACK) && knight.isType(CardType.KNIGHT), knight.name)
			assertEquals(if (knight == SirMartin) 4 else 5, knight.printedCost.coins, knight.name)
		}
		assertTrue(DameJosephine.isType(CardType.VICTORY))
	}

	@Test
	fun `the Knights are chosen for a kingdom as a pile, and one Knight's name says so`() {
		assertEquals(listOf(Knights), parseCardNames(listOf("knights"), ALL_KINGDOM_CARDS))
		val error = assertFailsWith<IllegalArgumentException> { parseCardNames(listOf("witch", "sirmartin"), ALL_KINGDOM_CARDS) }
		assertContains(error.message!!, "Sir Martin can't be chosen on its own: it's in the Knights pile, so choose \"Knights\".")
	}

	@Test
	fun `Squire trashed can gain the Knight on top of the pile`() {
		onTop(SirMartin)
		game.put(alice.hand, Squire)
		alice.script.pick(Squire) // Chapel
		alice.script.pick(SirMartin)
		play(Chapel)
		assertEquals(listOf(SirMartin), alice.discard.defs())
	}

	// ---- The attack they share ----

	@Test
	fun `each other player reveals 2 cards, trashes one costing $3 to $6 of their choice, and discards the rest`() {
		game.put(bob.deck, Copper, Gold, Silver)
		game.put(carol.deck, Estate, Copper)
		bob.script.pick(Silver)
		play(DameSylvia)
		assertEquals(2, turn.coins)
		assertEquals(listOf(Silver), game.trash.defs())
		assertEquals(listOf(Gold), bob.discard.defs())
		assertEquals(listOf(Copper), bob.deck.defs())
		assertEquals(setOf(Estate, Copper), carol.discard.defs().toSet(), "nothing in range: Carol just discards")
		assertEquals(listOf(DameSylvia), alice.inPlay.defs())
	}

	@Test
	fun `if the attack trashes a Knight, the Knight played is trashed too, once`() {
		game.put(bob.deck, Copper, SirMartin)
		game.put(carol.deck, Copper, DameMolly)
		bob.script.pick(SirMartin)
		carol.script.pick(DameMolly)
		play(DameSylvia)
		assertEquals(listOf(SirMartin, DameMolly, DameSylvia), game.trash.defs())
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Dame Anna trashing a Knight from her player's hand doesn't trash her`() {
		game.put(alice.hand, SirDestry, Copper)
		alice.script.pick(SirDestry, Copper)
		play(DameAnna)
		assertEquals(listOf(SirDestry, Copper), game.trash.defs())
		assertEquals(listOf(DameAnna), alice.inPlay.defs())
	}

	@Test
	fun `Dame Anna may trash nothing`() {
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		play(DameAnna)
		assertEquals(listOf(Copper), alice.hand.defs())
	}

	@Test
	fun `Throne Room on a Knight attacks twice, though only the first play can trash it`() {
		game.put(alice.hand, DameSylvia)
		game.put(bob.deck, Copper, SirBailey, Copper, SirMartin) // the last one is on top
		alice.script.pick(DameSylvia) // Throne Room
		bob.script.pick(SirMartin) // the first attack: Dame Sylvia is trashed
		bob.script.pick(SirBailey) // the second: she's already gone
		play(ThroneRoom)
		assertEquals(4, turn.coins, "both plays give +\$2")
		assertEquals(listOf(SirMartin, DameSylvia, SirBailey), game.trash.defs())
	}

	@Test
	fun `a Knight played by Band of Misfits does everything but trash the Supply's copy`() {
		onTop(SirMartin)
		game.put(bob.deck, Copper, DameNatalie)
		alice.script.pick(SirMartin) // from the Supply
		bob.script.pick(DameNatalie)
		play(BandOfMisfits)
		assertEquals(3, turn.buys, "Sir Martin's +2 Buys")
		assertEquals(listOf(DameNatalie), game.trash.defs(), "Sir Martin stays on the pile, and Band of Misfits in play")
		assertEquals(SirMartin, pile.top!!.def)
		assertEquals(listOf(BandOfMisfits), alice.inPlay.defs())
	}

	// ---- What each does of its own ----

	@Test
	fun `Dame Josephine is worth 2 VP`() {
		game.put(alice.discard, DameJosephine)
		assertEquals(2, game.score(alice))
	}

	@Test
	fun `Dame Molly gives +2 Actions, Sir Bailey +1 Card and +1 Action, Sir Destry +2 Cards`() {
		game.put(alice.deck, Copper, Copper, Copper)
		play(DameMolly)
		assertEquals(3, turn.actions)
		play(SirBailey)
		assertEquals(4, turn.actions)
		assertEquals(1, alice.hand.size)
		play(SirDestry)
		assertEquals(3, alice.hand.size)
	}

	@Test
	fun `Dame Natalie may gain a card costing up to $3`() {
		alice.script.pick(Silver)
		play(DameNatalie)
		assertEquals(listOf(Silver), alice.discard.defs())
	}

	@Test
	fun `Sir Michael has the others discard down to 3, all before anyone reveals, and one Moat covers both`() {
		game.put(bob.hand, Copper, Copper, Estate, Estate, Silver)
		game.put(bob.deck, Copper, Copper)
		game.put(carol.hand, Moat, Copper, Copper, Copper)
		carol.script.response(Moat)
		bob.script.pick(Estate, Estate)
		play(SirMichael)
		assertEquals(listOf(Estate, Estate, Copper, Copper), bob.discard.defs())
		assertEquals(4, carol.hand.size)
	}

	@Test
	fun `Sir Michael's discarding all comes before any revealing`() {
		game.put(bob.hand, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate)
		game.put(bob.deck, Copper, Copper)
		game.put(carol.deck, Copper, Copper)
		bob.script.pick(Estate)
		carol.script.pick(Estate)
		play(SirMichael)
		val carolDiscards = game.log.indexOfFirst { it is GameEvent.Moved && it.reason == MoveReason.DISCARD && it.from === carol.hand }
		val bobReveals = game.log.indexOfFirst { it is GameEvent.Revealed && it.player == bob.id }
		assertTrue(carolDiscards in 0..<bobReveals, "Carol discards at $carolDiscards, Bob reveals at $bobReveals")
	}

	@Test
	fun `Sir Vander trashed by another Knight's attack gains its victim a Gold`() {
		game.put(bob.deck, Copper, SirVander)
		bob.script.pick(SirVander)
		play(DameSylvia)
		assertEquals(listOf(Gold), bob.discard.defs().filter { it == Gold })
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Sir Vander trashed by its own attack gains its player a Gold`() {
		game.put(bob.deck, Copper, SirBailey)
		bob.script.pick(SirBailey)
		play(SirVander)
		assertEquals(listOf(Gold), alice.discard.defs())
	}

	// ---- Bots ----

	@Test
	fun `bots play games with the Knights`() = runBlocking<Unit> {
		for (seed in 1..8) {
			val kingdom = listOf(Knights) + (CURRENT_KINGDOM_CARDS - Knights).shuffled(Random(seed)).take(9)
			val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, Random(seed))
			val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom, Random(seed), extraPiles = extraPiles)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
		}
	}

	@Test
	fun `the balanced bot counts any Knight as a copy of the one on the pile`() {
		game.put(alice.discard, *Array(30) { Copper }) // room for a terminal or two
		val withNone = BalancedBuyRules.priority(game, alice, SirDestry)
		assertTrue(withNone > 0)
		game.put(alice.discard, DameMolly, SirBailey)
		assertTrue(BalancedBuyRules.priority(game, alice, SirDestry) < withNone, "two Knights already: the most it buys of a pile")
	}
}
