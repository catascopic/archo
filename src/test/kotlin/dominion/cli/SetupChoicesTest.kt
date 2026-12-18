package dominion.cli

import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.Ferryman
import dominion.cards.Fortress
import dominion.cards.Knights
import dominion.cards.Moat
import dominion.cards.Obelisk
import dominion.cards.ThroneRoom
import dominion.cards.YoungWitch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * `--setup`: the choices setup makes at random, named instead, as `Card:Choice` words. What they
 * name, and what comes into the game with them, as [parseSetupChoices] reads it.
 */
class SetupChoicesTest {
	private fun parse(vararg words: String) = parseSetupChoices(words.toList(), ALL_KINGDOM_CARDS, ALL_EVENTS, ALL_LANDMARKS)

	@Test
	fun `a card is named with the pile it chooses, and is in the game too`() {
		val choices = parse("YoungWitch:Moat")
		assertEquals(mapOf(YoungWitch.Bane to Moat), choices.extraPiles)
		assertEquals(listOf(YoungWitch), choices.implied.piles)
		assertTrue(choices.implied.landmarks.isEmpty())
	}

	@Test
	fun `what's chosen can be named instead of the card, and either by the start of its name`() {
		for (key in listOf("Bane", "bane", "young", "Young Witch", "youngwitch")) {
			assertEquals(mapOf(YoungWitch.Bane to Moat), parse("$key:moat").extraPiles, key)
		}
		assertEquals(listOf(YoungWitch), parse("bane:moat").implied.piles, "naming a Bane brings Young Witch")
		assertEquals(mapOf(Ferryman.FerrymanPile to Fortress), parse("Ferrymans pile:Fortress").extraPiles)
	}

	@Test
	fun `a pile for Ferryman is named like a Bane, and the words can be run together with commas`() {
		val choices = parse("Ferryman:Fortress,YoungWitch:Moat")
		assertEquals(mapOf(Ferryman.FerrymanPile to Fortress, YoungWitch.Bane to Moat), choices.extraPiles)
		assertEquals(listOf(Ferryman, YoungWitch), choices.implied.piles)
	}

	@Test
	fun `Obelisk's pile is named by name, and both Obelisk and the pile come into the game`() {
		val choices = parse("Obelisk:ThroneRoom")
		assertEquals(mapOf(Obelisk.Pile to "Throne Room"), choices.pileChoices)
		assertEquals(listOf(ThroneRoom), choices.implied.piles)
		assertEquals(listOf(Obelisk), choices.implied.landmarks)
		assertEquals(mapOf(Obelisk.Pile to "Knights"), parse("obelisk:knights").pileChoices)
		assertEquals(listOf(Knights), parse("obelisk:knights").implied.piles)
	}

	@Test
	fun `Obelisk's pile can be the Ruins, which no card brings into the game`() {
		val choices = parse("Obelisk:Ruins")
		assertEquals(mapOf(Obelisk.Pile to "Ruins"), choices.pileChoices)
		assertTrue(choices.implied.piles.isEmpty())
	}

	@Test
	fun `Obelisk's pile needs no card of its own if it's the Bane, which is in the Supply already`() {
		val choices = parse("YoungWitch:Moat", "Obelisk:Moat")
		assertEquals(listOf(YoungWitch), choices.implied.piles)
		assertEquals(mapOf(Obelisk.Pile to "Moat"), choices.pileChoices)
	}

	@Test
	fun `but a pile for Ferryman is outside the Supply, so Obelisk's pile has to be in the kingdom too`() {
		assertEquals(listOf(Ferryman, Fortress), parse("Ferryman:Fortress", "Obelisk:Fortress").implied.piles)
	}

	@Test
	fun `a comma goes on with the card before it, so Druid's 3 Boons are one word`() {
		val together = parse("Druid:TheSkysGift,TheSunsGift,TheFlamesGift")
		assertEquals(parse("Druid:TheSkysGift", "Druid:TheSunsGift", "Druid:TheFlamesGift").boonChoices, together.boonChoices)
		assertEquals(listOf("The Sky's Gift", "The Sun's Gift", "The Flame's Gift"), together.boonChoices.values.single())
		val mixed = parse("Bane:Moat,Druid:Sky,Sun")
		assertEquals(mapOf(YoungWitch.Bane to Moat), mixed.extraPiles)
		assertEquals(listOf("The Sky's Gift", "The Sun's Gift"), mixed.boonChoices.values.single())
		assertFailsWith<IllegalArgumentException> { parse("Moat") }
	}

	@Test
	fun `a word that isn't Card colon Choice, or names nothing with a choice, is refused`() {
		for (word in listOf("YoungWitch", "YoungWitch:", ":Moat", "YoungWitch:Moat:Moat", "Smithy:Moat", "Nothing:Moat", "YoungWitch:Nothing")) {
			assertFailsWith<IllegalArgumentException>(word) { parse(word) }
		}
	}

	@Test
	fun `a choice named twice is refused, in whatever words`() {
		assertFailsWith<IllegalArgumentException> { parse("YoungWitch:Moat", "YoungWitch:Chapel") }
		assertFailsWith<IllegalArgumentException> { parse("YoungWitch:Moat", "Bane:Chapel") }
	}

	@Test
	fun `with nothing named, there are no choices and nothing comes into the game`() {
		val choices = parseSetupChoices(emptyList(), ALL_KINGDOM_CARDS, ALL_EVENTS, ALL_LANDMARKS)
		assertTrue(choices.extraPiles.isEmpty() && choices.pileChoices.isEmpty())
		assertEquals(KingdomNames(emptyList(), emptyList()), choices.implied)
	}
}
