package dominion.remote

import dominion.cards.EVERY_CARD
import dominion.cli.summaryOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The tokens that stand for $, Potions and Debt in the text sent to a client. */
class MarkupTest {
	@Test
	fun `an amount of dollars is a token`() {
		assertEquals("+{\$3}", markup("+\$3"))
		assertEquals("Gain a card costing up to {\$4}.", markup("Gain a card costing up to \$4."))
		assertEquals("+{\$} equal to its cost", markup("+\$ equal to its cost"), "the bare \$ is a token too")
	}

	@Test
	fun `each Potion is a token of its own, after the dollars`() {
		assertEquals("{\$4}{P}", markup("\$4P"))
		assertEquals("{\$0}{P}{P}", markup("\$0PP"))
	}

	@Test
	fun `Debt is a token, and the plain word is left alone`() {
		assertEquals("{D8}", markup("8D"))
		assertEquals("{\$4} {D3}", markup("\$4 3D"))
		assertEquals("Take 4 Debt", markup("Take 4 Debt"))
	}

	@Test
	fun `text that is already marked up isn't marked up again`() {
		val once = markup("Costs \$4P or 3D, and gives +\$2")
		assertEquals("Costs {\$4}{P} or {D3}, and gives +{\$2}", once)
		assertEquals(once, markup(once))
	}

	@Test
	fun `no card's summary is sent with a dollar sign left in it`() {
		for (card in EVERY_CARD) {
			val sent = markup(summaryOf(card))
			assertFalse(Regex("""(?<!\{)\$""").containsMatchIn(sent), "${card.name}: $sent")
		}
	}
}
