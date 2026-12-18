package dominion.cards

import dominion.game.KingdomPile
import dominion.game.scriptedGame
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/**
 * Obelisk's pile, when the game is told which it is rather than leaving it to chance (the default,
 * tested with the Landmarks): `Game`'s `pileChoices`. Rules: Obelisk's Card Reference entry; Setup.
 */
class ObeliskPileTest {
	private val kingdom = listOf(Village, Smithy, Gardens, CatapultRocks, Marauder, Knights)

	/** A game with Obelisk, and [named] chosen as its pile if it's not null. */
	private fun gameWith(named: String?, cards: List<KingdomPile> = kingdom) =
		scriptedGame(kingdom = cards, landmarks = listOf(Obelisk), pileChoices = listOfNotNull(named?.let { Obelisk.Pile to it }).toMap())

	private fun chosenIn(named: String) = assertNotNull(gameWith(named).extensions.get<Obelisk.ChosenPile>()?.pile).name

	@Test
	fun `a named pile is the one chosen, whichever it is`() {
		for (name in listOf("Village", "Smithy", "Catapult/Rocks", "Knights", "Marauder")) {
			assertEquals(name, chosenIn(name))
		}
	}

	@Test
	fun `the Ruins can be named, in a game with a Looter`() {
		assertEquals("Ruins", chosenIn("Ruins"))
	}

	@Test
	fun `the Ruins can't be named in a game without a Looter, which has no such pile`() {
		assertFailsWith<IllegalArgumentException> { gameWith("Ruins", listOf(Village, Smithy)) }
	}

	@Test
	fun `a pile that isn't an Action pile can't be named`() {
		assertFailsWith<IllegalArgumentException> { gameWith("Gardens") }
		assertFailsWith<IllegalArgumentException> { gameWith("Copper") }
	}

	@Test
	fun `a pile that isn't in the Supply can't be named`() {
		assertFailsWith<IllegalArgumentException> { gameWith("Moat") }
	}

	@Test
	fun `a pile can't be named for a game without Obelisk`() {
		assertFailsWith<IllegalArgumentException> {
			scriptedGame(kingdom = kingdom, pileChoices = mapOf(Obelisk.Pile to "Village"))
		}
	}

	@Test
	fun `with no pile named, one is still chosen at random from the Action piles`() {
		val chosen = assertNotNull(gameWith(null).extensions.get<Obelisk.ChosenPile>()?.pile)
		assertEquals(true, chosen.name in setOf("Village", "Smithy", "Catapult/Rocks", "Knights", "Marauder", "Ruins"))
	}
}
