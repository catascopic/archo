package dominion.cards

import dominion.cli.parseCardNames
import dominion.game.Action
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Cost
import dominion.game.Play
import dominion.game.Sight
import dominion.game.SplitPile
import dominion.game.Victory
import dominion.game.Visibility
import dominion.game.defs
import dominion.game.fromPile
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Kingdom piles of differently named cards (Rules § IV, "Split piles"), with stand-in cards. The
 * Knights will be the first real one.
 */
class SplitPileTest {
	@Test
	fun `a split pile is dealt top card first, under its Randomizer's name, and can be looked through`() {
		val game = scriptedGame(kingdom = listOf(Testers))
		val pile = game.supply.pileNamed("Testers")!!
		assertEquals(listOf(TestVictory, TestAction, TestAction), pile.defs().reversed(), "top first")
		assertEquals(Visibility.EVERYONE, pile.visibility)
		assertEquals(setOf(CardType.ACTION), pile.types, "the Randomizer's types, not the top card's")
		assertEquals(pile, game.supply.homePileOf(TestAction), "each card belongs to the pile")
		assertTrue(game.cardsInGame.containsAll(Testers.kinds))
	}

	@Test
	fun `only the card on top of a split pile can be gained`() {
		val game = scriptedGame(kingdom = listOf(Testers))
		assertNotNull(game.supply.pileFor(TestVictory))
		assertNull(game.supply.pileFor(TestAction), "under the Test Victory")
	}

	@Test
	fun `a shuffled split pile shows only its top card`() {
		val game = scriptedGame(kingdom = listOf(ShuffledTesters))
		val pile = game.supply.pileNamed("Shuffled Testers")!!
		assertEquals(Visibility.TOP_CARD, pile.visibility)
		assertFalse(Sight(game.players[1].id).seesInto(pile))
		assertEquals(ShuffledTesters.kinds.toSet(), pile.defs().toSet())
	}

	@Test
	fun `a split pile brings the rules of its cards' types`() {
		val game = scriptedGame(kingdom = listOf(ShuffledTesters))
		assertNotNull(game.supply.pileNamed("Ruins"), "for the Test Looter in it")
	}

	@Test
	fun `Trade Route's setup goes by the pile's type, not its top card's`() {
		val game = scriptedGame(kingdom = listOf(TradeRoute, Testers, VictoryTesters))
		fun hasToken(name: String) = game.supply.pileNamed(name)!!.extensions.get<TradeRoute.Token>()?.onPile == true
		assertFalse(hasToken("Testers"), "an Action pile, with a Victory card on top")
		assertTrue(hasToken("Victory Testers"), "a Victory pile, with an Action card on top")
	}

	@Test
	fun `a split pile is chosen for a kingdom by its own name, not its cards'`() {
		assertEquals(listOf(Testers), parseCardNames("testers", listOf(Testers, Village)))
		assertContains(assertFailsWith<IllegalArgumentException> { parseCardNames("test action", listOf(Testers, Village)) }.message!!, "in the Testers pile")
	}

	@Test
	fun `a card from a pile is named for a pile of one card, and from the pile for a split pile`() {
		assertEquals("Moat", fromPile(Moat).noun())
		assertEquals("card from the Testers pile", fromPile(Testers).noun())
	}
}

/** Young Witch with a split pile as the Bane: any card from it is a Bane card (Rules § IV, "Pile type and cost"). */
class SplitPileBaneTest : CardTest(kingdom = listOf(YoungWitch), extraPiles = mapOf(YoungWitch.Bane to Testers)) {
	@Test
	fun `any card from a split Bane pile can be revealed`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate, Estate)
		game.put(bob.hand, TestAction) // not the card on top of the pile
		alice.script.pick(Estate, Estate)
		bob.script.pick(TestAction)
		play(YoungWitch)
		assertTrue(bob.discard.isEmpty())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
	}
}

private object TestAction : CardDef("Test Action", 2), Action {
	override suspend fun Play.effect() {}
}

private object TestVictory : CardDef("Test Victory", 2), Victory {
	override val victoryPointValue = 1
}

private object TestLooter : CardDef("Test Looter", 2, CardType.LOOTER), Action {
	override suspend fun Play.effect() {}
}

/** An Action pile with a Victory card on top. */
private val Testers = SplitPile("Testers", Cost(2), setOf(CardType.ACTION), listOf(TestVictory, TestAction, TestAction), shuffled = false)

/** A Victory pile with an Action card on top. */
private val VictoryTesters = SplitPile("Victory Testers", Cost(4), setOf(CardType.VICTORY), listOf(TestAction, TestVictory), shuffled = false)

private val ShuffledTesters =
	SplitPile("Shuffled Testers", Cost(3), setOf(CardType.ACTION), listOf(TestAction, TestVictory, TestLooter), shuffled = true)
