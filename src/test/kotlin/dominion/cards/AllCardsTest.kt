package dominion.cards

import dominion.game.Boon
import dominion.game.CardDef
import dominion.game.Event
import dominion.game.Hex
import dominion.game.Landmark
import dominion.game.State
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The lists in `AllCards.kt` (and each set's) are written by hand, so these tests check them against
 * what's declared: every `object` in this package that's a card, Event, Landmark, Boon, Hex or State
 * must be in its list. A card left out would be one no player could name, missing from the encyclopedia.
 */
class AllCardsTest {
	@Test
	fun `every card declared is in EVERY_CARD`() = assertAllListed(declared<CardDef>(), EVERY_CARD)

	@Test
	fun `every Event and Landmark declared is listed`() {
		assertAllListed(declared<Event>(), ALL_EVENTS)
		assertAllListed(declared<Landmark>(), ALL_LANDMARKS)
	}

	@Test
	fun `every Boon, Hex and State declared is listed`() {
		assertAllListed(declared<Boon>(), BOONS)
		assertAllListed(declared<Hex>(), HEXES)
		assertAllListed(declared<State>(), STATES)
	}

	@Test
	fun `the scan finds the cards`() {
		val cards = declared<CardDef>()
		assertTrue(Bat in cards && Copper in cards && Necropolis in cards, "the scan should find cards of every kind")
	}

	private fun assertAllListed(declared: List<Any>, listed: List<Any>) {
		val missing = declared - listed.toSet()
		assertEquals(emptyList(), missing.map { it.javaClass.simpleName }, "declared but not listed")
	}

	/**
	 * Every Kotlin `object` in this package that's a [T]. An `object` compiles to a class with a static
	 * `INSTANCE` field holding its one instance (Java's singleton pattern), so the scan reads the
	 * package's class files from the folder the main sources were built into (not the tests'),
	 * loads each class without running its initializer, and takes `INSTANCE` from those that are a [T].
	 *
	 * `inline fun <reified T>` keeps the type argument at runtime, which Java's generics erase:
	 * inside, `T::class.java` is the `Class` of whatever [T] the caller named.
	 */
	private inline fun <reified T : Any> declared(): List<T> {
		val loader = CardDef::class.java.classLoader
		val mainClasses = File(Copper::class.java.protectionDomain.codeSource.location.toURI())
		val classFiles = mainClasses.resolve("dominion/cards").listFiles { file -> file.extension == "class" }.orEmpty()
		return classFiles.map { Class.forName("dominion.cards." + it.nameWithoutExtension, false, loader) }
			.filter { T::class.java.isAssignableFrom(it) }
			.mapNotNull { cls -> cls.declaredFields.find { it.name == "INSTANCE" }?.get(null) as T? }
	}
}
