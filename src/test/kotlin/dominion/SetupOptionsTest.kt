package dominion

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import dominion.cards.Save
import dominion.cards.ThroneRoom
import dominion.cards.YoungWitch
import dominion.cli.buildKingdom
import dominion.game.KingdomPile
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

/** The setup options shown with the seed, so that a game can be set up again from its title. */
class SetupOptionsTest {
	/** A command with only the setup options, to read them as `dominion` and `dominion serve` do. */
	private class SetupOnly : CliktCommand() {
		val setup by SetupOptions()

		override fun run() {}
	}

	private fun read(vararg args: String): SetupOptions = SetupOnly().apply { parse(args.toList()) }.setup

	@Test
	fun `with no setup options, only the seed is shown`() {
		assertEquals("", read().setupWords())
		assertEquals("", read("--seed", "5").setupWords())
		assertEquals("seed 5", seedText(5, ""))
	}

	@Test
	fun `the cards and expansions are shown as typed, a word each, and the setup flags given, in their long forms`() {
		val setup = read("-c", "save", "Lost City", "-x", "adv", "base", "-p", "-N", "--shelters", "--seed", "7")
		assertEquals("--cards save LostCity --expansions adv base --preview --no-colonies --shelters", setup.setupWords())
		assertEquals("seed 7, with --cards save LostCity --expansions adv base --preview --no-colonies --shelters", seedText(7, setup.setupWords()))
	}

	@Test
	fun `--setup takes a word each, and is shown as typed, after the cards`() {
		val setup = read("-c", "save", "--setup", "YoungWitch:Moat", "Obelisk:Throne Room", "-N")
		assertEquals("--cards save --setup YoungWitch:Moat Obelisk:ThroneRoom --no-colonies", setup.setupWords())
		assertEquals(setOf(YoungWitch.Bane), setup.setupChoices().extraPiles.keys)
		// Save is an Event, named with the cards; the choices bring in Young Witch and Throne Room (Obelisk's pile).
		assertEquals(setOf<KingdomPile>(YoungWitch, ThroneRoom), setup.cards().piles.toSet())
		assertEquals(listOf(Save), setup.cards().events)
		assertEquals(setup.setupWords(), read(*setup.setupWords().split(" ").toTypedArray()).setupWords(), "and reads back")
	}

	@Test
	fun `--exact is shown after the cards and choices, and refused with options that need random cards`() {
		val setup = read("-e", "-c", "smithy", "--setup", "Bane:Moat")
		assertEquals("--cards smithy --setup Bane:Moat --exact", setup.setupWords())
		setup.checkExact()
		assertFailsWith<IllegalArgumentException> { read("--exact", "-x", "base").checkExact() }
		assertFailsWith<IllegalArgumentException> { read("--exact", "--landscapes", "1").checkExact() }
		read("-x", "base", "--landscapes", "1").checkExact() // only exact refuses them
	}

	@Test
	fun `the options shown read back as the same options`() {
		val words = read("-c", "save,lostcity", "-x", "adv", "-C", "--no-shelters").setupWords()
		val again = read(*words.split(" ").toTypedArray())
		assertEquals(words, again.setupWords())
		assertEquals(read("-c", "save,lostcity").cards(), again.cards())
	}

	@Test
	fun `with them, a seed deals the same kingdom again, and without them a different one`() {
		// The game this was found with: `-c save`, seed 372704, and later the seed alone.
		fun kingdomOf(setup: SetupOptions) =
			setup.cards().let { buildKingdom(it.piles, it.events, setup.pool().piles, setup.pool().events, Random(372704)) }
		val first = kingdomOf(read("-c", "save"))
		assertEquals(first, kingdomOf(read(*read("-c", "save").setupWords().split(" ").toTypedArray())))
		assertNotEquals(first, kingdomOf(read()))
	}
}
