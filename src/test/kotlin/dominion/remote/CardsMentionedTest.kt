package dominion.remote

import dominion.cards.Coppersmith
import dominion.cards.Smithy
import dominion.game.CardTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which cards a prompt or an option names, so a client can color them. */
class CardsMentionedTest : CardTest(players = 2, kingdom = listOf(Smithy, Coppersmith)) {
	@Test
	fun `the cards in the game that the texts mention, each once, in order`() {
		assertEquals(listOf("Duchy", "Smithy"), cardsMentioned(game, listOf("Gain a Duchy, then play Smithy", "Smithy again")))
		assertEquals(listOf("Silver", "Gold"), cardsMentioned(game, listOf("Gain a Silver", "Gain a Gold")))
	}

	@Test
	fun `a name counts as a whole word, and the longest name wins`() {
		assertEquals(listOf("Coppersmith"), cardsMentioned(game, listOf("Coppersmith")), "not the Copper in it")
		assertEquals(listOf("Smithy"), cardsMentioned(game, listOf("Smithy's draw")), "an apostrophe ends a word")
		assertEquals(emptyList(), cardsMentioned(game, listOf("Smithying")), "nor part of a longer word")
		assertEquals(emptyList(), cardsMentioned(game, listOf("a Village")), "a card that isn't in this game")
	}

	@Test
	fun `a pile an option offers is mentioned by its name`() {
		// What Ferry offers: the Action Supply piles, each by its name.
		assertEquals(listOf("Smithy", "Coppersmith"), cardsMentioned(game, listOf("Move your -\$2 cost token to a pile", "Smithy", "Coppersmith")))
	}
}
