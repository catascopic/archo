package dominion.remote

import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.EVERY_CARD
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The slug: a card's name as a plain key, the same for every card, Event and Landmark, and different for each. */
class SlugsTest {
	@Test
	fun `a slug is the name in lowercase, with underscores between words`() {
		assertEquals("council_room", slugOf("Council Room"))
		assertEquals("kings_castle", slugOf("King's Castle"), "an apostrophe isn't a word break")
		assertEquals("kings_castle", slugOf("King’s Castle"), "nor is the curly one")
		assertEquals("ill_gotten_gains", slugOf("Ill-Gotten Gains"))
		assertEquals("copper", slugOf("Copper"))
	}

	@Test
	fun `every card, Event, Landmark and pile has a slug of plain characters, and no two share one`() {
		val names = (EVERY_CARD.map { it.name } + ALL_KINGDOM_CARDS.map { it.name } + ALL_EVENTS.map { it.name } + ALL_LANDMARKS.map { it.name }).distinct()
		val bySlug = names.groupBy(::slugOf)
		assertEquals(emptyMap(), bySlug.filterValues { it.size > 1 }, "names with the same slug")
		for (slug in bySlug.keys) assertTrue(Regex("[a-z0-9]+(_[a-z0-9]+)*").matches(slug), "'$slug' isn't a plain slug")
	}

	@Test
	fun `a card in a message carries its slug`() {
		assertEquals("""{"id":3,"name":"Council Room","slug":"council_room"}""", protocolJson.encodeToString(SeenCard(3, "Council Room")))
	}
}
