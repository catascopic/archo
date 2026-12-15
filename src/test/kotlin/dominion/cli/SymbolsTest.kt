package dominion.cli

import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.BASIC_CARDS
import dominion.cards.COLONY_CARDS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** The console's `--symbols`: amounts written "+$3", "$4P" and "8D" everywhere are rewritten as they're printed. */
class SymbolsTest {
	@Test
	fun `plain leaves the text as it is`() {
		assertEquals("+\$3, costing up to \$4P", Symbols.PLAIN.render("+\$3, costing up to \$4P"))
	}

	@Test
	fun `emoji puts the coin after the number, and a test tube per Potion`() {
		assertEquals("+3🪙", Symbols.EMOJI.render("+\$3"))
		assertEquals("Gain a card costing up to 4🪙🧪", Symbols.EMOJI.render("Gain a card costing up to \$4P"))
		assertEquals("Transmute 0🪙🧪 | Gold 6🪙 (12 left)", Symbols.EMOJI.render("Transmute \$0P | Gold \$6 (12 left)"))
		assertEquals("Spend 2 Coffers for +2🪙", Symbols.EMOJI.render("Spend 2 Coffers for +\$2"))
	}

	@Test
	fun `emoji writes Debt as its number and a stop sign, but leaves the word Debt alone`() {
		assertEquals("City Quarter 8🛑 | Wedding 4🪙 3🛑", Symbols.EMOJI.render("City Quarter 8D | Wedding \$4 3D"))
		assertEquals("Alice takes 4 Debt (4 now)", Symbols.EMOJI.render("Alice takes 4 Debt (4 now)"))
		assertEquals("8D", Symbols.PLAIN.render("8D"))
	}

	@Test
	fun `a $ with no number is just the coin`() {
		assertEquals("+🪙 equal to its cost", Symbols.EMOJI.render("+\$ equal to its cost"))
	}

	@Test
	fun `every card summary renders with no $ left over`() {
		for (card in ALL_KINGDOM_CARDS.flatMap { it.kinds } + BASIC_CARDS + COLONY_CARDS) {
			assertFalse('$' in Symbols.EMOJI.render(summaryOf(card)), "${card.name}'s summary")
		}
	}
}
