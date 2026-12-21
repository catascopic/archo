package dominion.remote

import dominion.bots.HeuristicBot
import dominion.game.Seat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * `client/recommended-kingdoms.txt` lists the Recommended Kingdoms as the line that creates a game
 * of each at a server's menu, `new -x -c ...` (`tools/recommended_kingdoms.py` makes it). These check
 * that each line does:
 * that it's a game of exactly the cards, Events and Landmarks it names, and that setup is
 * refused for the one recommendation that's against the rules.
 */
class RecommendedKingdomsTest {
	/** One command of the file: the words of its options, and what's in the file's section for it. */
	private class Command(val line: String, val section: String) {
		/** The words after an option, up to the next one: `-c a b c --setup x` has `a b c` after `-c`. */
		fun after(option: String): List<String> {
			val words = line.split(" ")
			val start = words.indexOf(option)
			if (start < 0) return emptyList()
			return words.drop(start + 1).takeWhile { !it.startsWith("-") }
		}

		fun has(option: String) = option in line.split(" ")

		fun settings() = GameSettings(
			bots = listOf("big"), cards = after("-c"), setup = after("--setup"), exact = has("-x"),
			colonies = if (has("--colonies")) true else null, shelters = if (has("--shelters")) true else null,
		)
	}

	/**
	 * Every command in the file, with the heading of the section it's in: a heading is the line above one
	 * of dashes. A command is a line of its own, indented, so the example in "Playing one" isn't one.
	 */
	private fun commands(): List<Command> {
		var section = ""
		var previous = ""
		val found = mutableListOf<Command>()
		for (line in File("client/recommended-kingdoms.txt").readLines()) {
			when {
				line.isNotEmpty() && line.all { it == '-' } -> section = previous
				line.startsWith("    new -x -c ") -> found += Command(line.removePrefix("    new "), section)
			}
			previous = line
		}
		return found
	}

	private val illegalSection = "Kingdoms that can't be set up"

	@Test
	fun `every recommended kingdom is set up exactly as it's named`() {
		val playable = commands().filter { it.section != illegalSection }
		assertTrue(playable.size > 100, "the file lists the recommended kingdoms: ${playable.size}")
		// Every kingdom is checked, and what's wrong with each reported together.
		val problems = mutableListOf<String>()
		for (command in playable) {
			try {
				check(command)
			} catch (e: Exception) {
				problems += "${command.line}\n    ${e.message}"
			} catch (e: AssertionError) {
				problems += "${command.line}\n    ${e.message}"
			}
		}
		assertTrue(problems.isEmpty(), "${problems.size} of ${playable.size} kingdoms:\n" + problems.joinToString("\n"))
	}

	private fun check(command: Command) {
		val settings = command.settings()
		val prepared = settings.prepare()
		val named = settings.kingdomNames()
		assertEquals(named.piles.toSet(), prepared.setup.kingdom.toSet(), "the cards")
		assertEquals(10, prepared.setup.kingdom.size, "10 cards")
		assertEquals(named.events, prepared.setup.events, "the Events")
		assertEquals(named.landmarks, prepared.setup.landmarks, "the Landmarks")
		assertEquals(command.has("--colonies"), prepared.setup.colonies, "Colonies")
		assertEquals(command.has("--shelters"), prepared.setup.shelters, "Shelters")
		// Building the game makes the choices setup was told (Obelisk's pile) and checks them.
		val game = prepared.game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), prepared.newRandom())
		// What was chosen is what the game has: the Bane and Ferryman's pile, and the Boons Druid set aside.
		fun oneWord(name: String) = name.filter { it.isLetterOrDigit() }
		// Druid:A,B,C is three choices for Druid.
		var card = ""
		val choices = command.after("--setup").flatMap { it.split(",") }.map { piece ->
			if (':' in piece) card = piece.substringBefore(':')
			card to piece.substringAfter(':')
		}
		assertEquals(
			choices.filter { (card, _) -> card != "Druid" && card != "Obelisk" }.map { it.second }.toSet(),
			prepared.setup.extraPiles.values.map { oneWord(it.name) }.toSet(),
			"the extra piles",
		)
		val druids = choices.filter { (card, _) -> card == "Druid" }.map { it.second }.toSet()
		if (druids.isNotEmpty()) assertEquals(druids, game.boons!!.setAside.map { oneWord(it.name) }.toSet(), "Druid's Boons")
	}

	@Test
	fun `no two recommended kingdoms are the same command`() {
		val lines = commands().map { it.line }
		assertEquals(lines.size, lines.toSet().size)
	}

	@Test
	fun `the recommendation of Farrier for Ferryman is refused, as Farrier costs 2 and the pile costs 3 or 4`() {
		val illegal = commands().filter { it.section == illegalSection }
		assertEquals(1, illegal.size, "the one recommendation against the rules")
		assertTrue("Ferryman:Farrier" in illegal.single().after("--setup"))
		assertFailsWith<BadSettings> { illegal.single().settings().prepare() }
	}

	@Test
	fun `any other pile makes that kingdom legal`() {
		// The kingdom of the refused recommendation, with Guard Dog (which costs 3) for Ferryman.
		val illegal = commands().single { it.section == illegalSection }
		val settings = illegal.settings()
		assertFalse(settings.setup == listOf("Ferryman:GuardDog"))
		settings.copy(setup = listOf("Ferryman:GuardDog")).prepare()
	}
}
