package dominion.remote

import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Jester
import dominion.cards.Militia
import dominion.cards.Moat
import dominion.cards.Silver
import dominion.cards.Spy
import dominion.game.AnyCard
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.named
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The prompt the server words for each question, in rich text: a card as `{card:Gold}` and another player as
 * `{player:1}`, for a client to color or name; the player asked is "you". The words themselves aren't checked
 * (they're the server's to change), only what's marked in them. A test script's own `prompts` are read as plain
 * words, so these look at the choices asked.
 */
class WordingTest : CardTest(players = 2) {
	@Test
	fun `a card in an engine prompt is a token, with the article its name takes`() {
		alice.script.pick(Estate)
		runBlocking { dominion.game.PlayerScope(game, alice).gainCard(named(Estate)) }
		val prompt = alice.script.cardChoices.single().prompt
		assertTrue("an {card:Estate}" in prompt, prompt)
	}

	@Test
	fun `another player is a token, and the player asked is you`() {
		game.put(bob.deck, Copper)
		game.put(alice.deck, Silver, Estate) // Estate to draw, Silver revealed
		alice.script.pickNothing() // her own revealed card: put it back
		alice.script.pickNothing() // Bob's: put it back
		play(Spy)
		val (own, bobs) = alice.script.cardChoices.map { it.prompt }
		assertTrue("your" in own && "{player:" !in own, own)
		assertTrue("{player:${bob.id.index}}'s" in bobs, bobs)
	}

	@Test
	fun `a reaction prompt names who played what by tokens`() {
		game.put(bob.hand, Moat)
		bob.script.response(Moat) // which blocks the attack
		play(Militia)
		val prompt = bob.script.optionChoices.first().prompt
		assertTrue("{player:${alice.id.index}}" in prompt && "{card:Militia}" in prompt, prompt)
	}

	@Test
	fun `a card's own phrase fills its placeholders with tokens`() {
		game.put(bob.deck, Gold)
		alice.script.option(Jester.Choice.YOU_GAIN)
		play(Jester)
		val prompt = alice.script.optionChoices.single().prompt
		assertTrue("{card:Gold}" in prompt, prompt)
		assertFalse(Regex("""\{(card|player|n)}""").containsMatchIn(prompt), "no placeholder left: $prompt")
	}

	@Test
	fun `option labels that are cards are tokens`() {
		val label = dominion.game.labelOf(Gold)
		assertEquals("{card:Gold}", label)
	}

	@Test
	fun `a question's cards in more than one Supply pile are still in one zone`() {
		val ask = asked(game, CardChoice("?", dominion.game.Purpose.TRASH, game.supply.topCards.take(2), 0, 1)).ask as Ask.Cards
		assertEquals(ZoneKind.SUPPLY, ask.zone?.kind)
		assertNull(ask.options.first().zone)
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
