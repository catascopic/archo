package dominion.remote

import dominion.cards.WarChest
import dominion.cards.Locusts
import dominion.cards.DeathCart
import dominion.game.with
import dominion.cards.Copper
import dominion.cards.Gold
import dominion.cards.Knights
import dominion.cards.Mine
import dominion.cards.Silver
import dominion.game.ActionCard
import dominion.game.AnyCard
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.TreasureCard
import dominion.game.between
import dominion.game.fromPile
import dominion.game.lessThan
import dominion.game.named
import dominion.game.notOfType
import dominion.game.put
import dominion.game.script
import dominion.game.upTo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * What a question's prompt is worded from, which a client with its own words can use instead of the
 * prompt the server words: which cards (the spec), how many, what for, and what the card adds.
 */
class WordingTest : CardTest(players = 2) {
	private fun wording(choice: CardChoice) = (asked(game, choice).ask as Ask.Cards).wording

	@Test
	fun `a spec is sent as the kind of card, then each qualifier`() {
		assertEquals(SpecInfo(), specInfo(AnyCard))
		assertEquals(SpecInfo(types = listOf("Treasure"), except = listOf("Copper")), specInfo(TreasureCard except Copper))
		assertEquals(SpecInfo(types = listOf("Action", "Treasure")), specInfo(ActionCard or TreasureCard))
		assertEquals(SpecInfo(notType = "Victory"), specInfo(notOfType(CardType.VICTORY)))
		assertEquals(SpecInfo(names = listOf("Silver", "Gold")), specInfo(named(Silver) or named(Gold)))
		assertEquals(SpecInfo(names = listOf("Copper")), specInfo(named(Copper)))
		assertEquals(SpecInfo(pile = "Knights"), specInfo(fromPile(Knights)))
		assertEquals(SpecInfo(types = listOf("Action"), exceptTypes = listOf("Command", "Duration")), specInfo(ActionCard except CardType.COMMAND except CardType.DURATION))
		assertEquals(SpecInfo(costs = listOf(CostConstraint("upTo", CostInfo(4)))), specInfo(AnyCard costing upTo(4)))
		assertEquals(SpecInfo(costs = listOf(CostConstraint("lessThan", CostInfo(5)))), specInfo(AnyCard costing lessThan(5)))
		assertEquals(SpecInfo(costs = listOf(CostConstraint("between", low = 3, high = 6))), specInfo(AnyCard costing between(3, 6)))
		assertEquals(SpecInfo(where = listOf(Phrase("War Chest", "NOT_NAMED"))), specInfo(AnyCard.where(WarChest.Words.NOT_NAMED) { true }))
		assertEquals(SpecInfo(types = listOf("Action"), noCopyInPlay = true), specInfo(ActionCard.withNoCopyIn(alice.inPlay)))
	}

	@Test
	fun `a choice the engine words says what it was worded from, and one a card words itself doesn't`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		alice.script.pick(Silver)
		play(Mine)

		val (trash, gain) = alice.script.cardChoices
		val trashed = assertNotNull(wording(trash))
		assertEquals(SpecInfo(types = listOf("Treasure")), trashed.allowed)
		assertEquals(0, trashed.min, "you may trash a Treasure")
		assertEquals(1, trashed.max)
		assertNull(trashed.to)

		val gained = assertNotNull(wording(gain))
		assertEquals(listOf("Treasure"), gained.allowed.types)
		assertEquals("upTo", gained.allowed.costs.single().relation)
		assertEquals(CostInfo(3), gained.allowed.costs.single().limit, "Copper's \$0 and Mine's \$3 more")
		assertEquals("hand", gained.to, "Mine gains into the hand")

		val own = CardChoice("Buy a card (you have \$3)", dominion.game.Purpose.BUY, trash.options, 0, 1)
		assertNull(wording(own), "the prompt is the card's own words")
	}

	@Test
	fun `a card's own words in the wording are sent as phrases, with what fills them`() {
		val where = Locusts.Words.SHARING.with("card" to Gold)
		val choice = CardChoice("?", dominion.game.Purpose.TRASH, emptyList(), 0, 1, wording = dominion.game.CardWording(AnyCard.where(where) { true }, 0, 1, suffix = DeathCart.Words.FOR_COINS))
		val sent = assertNotNull(wording(choice))
		assertEquals(Phrase("Death Cart", "FOR_COINS"), sent.suffix)
		assertEquals(listOf(Phrase("Locusts", "SHARING", cards = mapOf("card" to "Gold"))), sent.allowed.where)
	}

	@Test
	fun `a question's cards in more than one Supply pile are still in one zone`() {
		val ask = asked(game, CardChoice("?", dominion.game.Purpose.TRASH, game.supply.topCards.take(2), 0, 1)).ask as Ask.Cards
		assertEquals(ZoneKind.SUPPLY, ask.zone?.kind)
		assertNull(ask.options.first().zone)
	}

	@Test
	fun `any number is left out, not sent as a huge one`() {
		val choice = CardChoice("Discard any number", dominion.game.Purpose.DISCARD, emptyList(), 0, 0, wording = dominion.game.CardWording(AnyCard, 0, dominion.game.ANY_NUMBER))
		val sent = assertNotNull(wording(choice))
		assertNull(sent.max)
		assertEquals(0, sent.min)
	}

	@Test
	fun `amount and payment questions say what they are for`() {
		val coffers = asked(dominion.game.AmountChoice("?", 0..3, purpose = dominion.game.AmountPurpose.SPEND_COFFERS)).ask as Ask.Amount
		assertEquals("spendCoffers", coffers.purpose)
		val debt = asked(dominion.game.AmountChoice("?", 0..3, purpose = dominion.game.AmountPurpose.PAY_DEBT)).ask as Ask.Amount
		assertEquals("payDebt", debt.purpose)
		val bid = asked(dominion.game.AmountChoice("?", 3..9, canPass = true, purpose = dominion.game.AmountPurpose.BID, highBid = dominion.game.Bid(bob, 2))).ask as Ask.Amount
		assertEquals(Triple("bid", 2, bob.id.index), Triple(bid.purpose, bid.highBid, bid.highBidder))
		assertEquals("other", (asked(dominion.game.AmountChoice("?", 0..1)).ask as Ask.Amount).purpose)
		val overpay = asked(dominion.game.PaymentChoice("?", dominion.game.Cost(2))).ask as Ask.Payment
		assertEquals("overpay", overpay.purpose)
	}
}
