package dominion

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import dominion.cli.buildKingdom
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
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
	fun `the cards and expansions are shown as typed, and the setup flags given, in their long forms`() {
		val setup = read("-c", "save", "lost", "city", "-x", "adv", "base", "-p", "-N", "--shelters", "--seed", "7")
		assertEquals("--cards save lost city --expansions adv base --preview --no-colonies --shelters", setup.setupWords())
		assertEquals("seed 7, with --cards save lost city --expansions adv base --preview --no-colonies --shelters", seedText(7, setup.setupWords()))
	}

	@Test
	fun `the options shown read back as the same options`() {
		val words = read("-c", "save,", "lost", "city", "-x", "adv", "-C", "--no-shelters").setupWords()
		val again = read(*words.split(" ").toTypedArray())
		assertEquals(words, again.setupWords())
		assertEquals(read("-c", "save,", "lost", "city").cards(), again.cards())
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
