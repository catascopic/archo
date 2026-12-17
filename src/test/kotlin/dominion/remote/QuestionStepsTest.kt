package dominion.remote

import dominion.cards.Chancellor
import dominion.cards.Chapel
import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Militia
import dominion.cards.Moat
import dominion.cards.MountainPass
import dominion.cards.Pawn
import dominion.cards.Sentry
import dominion.cards.Silver
import dominion.cards.Spy
import dominion.cards.Village
import dominion.game.AmountChoice
import dominion.game.AmountPurpose
import dominion.game.CardTest
import dominion.game.OrderPurpose
import dominion.game.Step
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The questions the engine asks of its own accord, not a card's (the turn's, a response window's,
 * discarding down): each says which it is, or what it's worded from, so a client can word it.
 */
class QuestionStepsTest : CardTest(players = 2) {
	@Test
	fun `the Action phase's, the Treasures' and the buy question say which they are, with no wording`() = runBlocking {
		game.put(alice.hand, Village)
		alice.script.pickNothing()
		turn.actionPhase()

		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		alice.script.pickNothing() // buys nothing
		turn.buyPhase()

		val choices = alice.script.cardChoices
		assertEquals(listOf(Step.ActionPhase, Step.Treasures, Step.Buy), choices.map { it.step })
		val asks = choices.map { asked(game, it).ask as Ask.Cards }
		assertEquals(listOf("actionPhase", "treasures", "buy"), asks.map { it.step })
		assertTrue(asks.all { it.wording == null && it.reactingTo == null })
	}

	@Test
	fun `trashing or discarding from the hand by number alone sends its wording`() {
		game.put(alice.hand, Copper, Estate)
		alice.script.pickNothing()
		play(Chapel)

		val sent = assertNotNull((asked(game, alice.script.cardChoices.single()).ask as Ask.Cards).wording, "Chapel's question is worded from the numbers")
		assertEquals(0, sent.min)
		assertEquals(4, sent.max, "up to 4, though there are only 2")
		assertEquals(SpecInfo(), sent.allowed)
	}

	@Test
	fun `discarding down says the hand size`() {
		game.put(bob.hand, Copper, Copper, Estate, Estate, Silver)
		bob.script.pick(Estate, Estate)
		play(Militia)

		val sent = assertNotNull((asked(game, bob.script.cardChoices.single()).ask as Ask.Cards).wording)
		assertEquals(3, sent.downTo)
		assertEquals(2, sent.min)
		assertEquals(2, sent.max)
	}

	@Test
	fun `a reaction says what it's a reaction to`() {
		game.put(bob.hand, Moat, Copper, Copper, Copper, Copper)
		bob.script.pick(Moat)
		play(Militia)

		val ask = asked(game, bob.script.cardChoices.single()).ask as Ask.Cards
		assertEquals("react", ask.step)
		assertEquals(ReactingTo("attackPlayed", alice.id.index, listOf("Militia")), ask.reactingTo)
		assertEquals(0, ask.min, "revealing Moat is up to Bob")
	}

	@Test
	fun `Spy's question about a revealed card says which it is`() {
		game.put(alice.deck, Copper, Estate)
		game.put(bob.deck, Gold)
		alice.script.pickNothing() // keeps her own
		alice.script.pick(Gold)    // discards Bob's
		play(Spy)

		val asks = alice.script.cardChoices.map { asked(game, it).ask as Ask.Cards }
		assertEquals(listOf("discardOrPutBack", "discardOrPutBack"), asks.map { it.step })
		assertEquals(listOf("DISCARD", "DISCARD_FOR_OPPONENT"), asks.map { it.purpose })
		assertEquals(bob.id.index, asks[1].zone?.owner, "the revealed card is Bob's")
	}

	@Test
	fun `an option question says whether the card wrote its own prompt`() {
		alice.script.options("+1 Card", "+1 Action")
		play(Pawn)
		game.put(alice.deck, Copper)
		alice.script.yes()
		play(Chancellor)

		val pawn = alice.script.severalChoices.single()
		val chancellor = alice.script.optionChoices.single()
		assertFalse(pawn.ownPrompt, "Pawn's is the plain \"Choose two\"")
		assertFalse((asked(pawn, 2).ask as Ask.Options).ownPrompt)
		assertTrue(chancellor.ownPrompt, "Chancellor asks its own question")
		assertTrue((asked(chancellor).ask as Ask.Option).ownPrompt)
	}

	@Test
	fun `putting cards back in order says so`() {
		game.put(alice.deck, Estate, Silver, Gold, Copper)
		alice.script.pickNothing()
		alice.script.pickNothing()
		alice.script.order(Silver, Gold)
		play(Sentry)

		assertEquals(listOf(OrderPurpose.PUT_BACK), alice.script.orderPurposes)
		assertEquals("putBack", (askedOrder(listOf(), OrderPurpose.PUT_BACK).ask as Ask.Order).purpose)
		assertEquals("topDeck", (askedOrder(listOf(), OrderPurpose.TOP_DECK).ask as Ask.Order).purpose)
	}

	@Test
	fun `a bid says what's asking`() {
		val ask = asked(AmountChoice("?", 0..40, canPass = true, purpose = AmountPurpose.BID, asker = MountainPass)).ask as Ask.Amount
		assertEquals("Mountain Pass", ask.card)
		assertEquals("bid", ask.purpose)
		assertNull((asked(AmountChoice("?", 0..3)).ask as Ask.Amount).card)
	}
}
