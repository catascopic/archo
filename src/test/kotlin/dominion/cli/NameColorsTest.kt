package dominion.cli

import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.Curse
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Hovel
import dominion.cards.Moat
import dominion.cards.Necropolis
import dominion.cards.OvergrownEstate
import dominion.cards.Province
import dominion.cards.RUINS
import dominion.cards.RuinedVillage
import dominion.cards.SHELTERS
import dominion.cards.Survivors
import dominion.game.CardType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The console's `--colors`: card names in lists are wrapped in their type's color. */
class NameColorsTest {
	private val reset = "\u001B[0m"

	@Test
	fun `off leaves the name as it is`() {
		assertEquals("Moat", NameColors.OFF.paint(Moat))
		assertEquals("Moat   ", NameColors.OFF.paint(Moat, "Moat   "))
	}

	@Test
	fun `on wraps the text in the card's color`() {
		assertEquals("${NameKind.REACTION.escape}Moat$reset", NameColors.ON.paint(Moat))
		assertEquals("${NameKind.CURSE.escape}Curse  $reset", NameColors.ON.paint(Curse, "Curse  "))
	}

	@Test
	fun `the first type in the priority order wins`() {
		assertEquals(NameKind.TREASURE, NameKind.of(Gold))
		assertEquals(NameKind.VICTORY, NameKind.of(Province))
		assertEquals(NameKind.VICTORY, NameKind.of(Estate))
		assertEquals(NameKind.CURSE, NameKind.of(Curse))
		// Victory beats Action (Nobles), Reaction beats Action (Moat), Duration beats Action (Wharf).
		val byName = ALL_KINGDOM_CARDS.flatMap { it.kinds }.associateBy { it.name }
		assertEquals(NameKind.VICTORY, NameKind.of(byName.getValue("Nobles")))
		assertEquals(NameKind.REACTION, NameKind.of(Moat))
		assertEquals(NameKind.DURATION, NameKind.of(byName.getValue("Wharf")))
	}

	@Test
	fun `shelters are red and ruins are brown`() {
		assertEquals(NameKind.SHELTER, NameKind.of(Necropolis))
		assertEquals(NameKind.SHELTER, NameKind.of(Hovel)) // Shelter beats Reaction
		assertEquals(NameKind.SHELTER, NameKind.of(OvergrownEstate)) // and Victory
		assertEquals(NameKind.RUINS, NameKind.of(RuinedVillage))
		assertEquals(NameKind.RUINS, NameKind.of(Survivors))
	}

	@Test
	fun `every card has the color of its highest-priority type`() {
		val order = listOf(
			CardType.TREASURE to NameKind.TREASURE,
			CardType.SHELTER to NameKind.SHELTER,
			CardType.VICTORY to NameKind.VICTORY,
			CardType.CURSE to NameKind.CURSE,
			CardType.RUINS to NameKind.RUINS,
			CardType.REACTION to NameKind.REACTION,
			CardType.RESERVE to NameKind.RESERVE,
			CardType.NIGHT to NameKind.NIGHT,
			CardType.DURATION to NameKind.DURATION,
		)
		assertTrue(ALL_KINGDOM_CARDS.flatMap { it.kinds }.any { it.isType(CardType.NIGHT) }, "there are Night cards for this to check")
		for (card in ALL_KINGDOM_CARDS.flatMap { it.kinds } + SHELTERS + RUINS) {
			val expected = order.firstOrNull { (type, _) -> card.isType(type) }?.second ?: NameKind.ACTION
			assertEquals(expected, NameKind.of(card), card.name)
		}
	}
}
