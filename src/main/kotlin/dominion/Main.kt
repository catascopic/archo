package dominion

import dominion.bots.BigMoneyBot
import dominion.bots.HeuristicBot
import dominion.game.CardDef
import dominion.game.GameRule
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cards.EXPANSIONS
import dominion.cards.PREVIEW
import dominion.cards.PROSPERITY
import dominion.cards.PROSPERITY_FIRST_EDITION
import dominion.cli.ConsoleDecider
import dominion.cli.EventFormatter
import dominion.cli.GameLog
import dominion.cli.LoggingDecider
import dominion.cli.NameColors
import dominion.cli.QuitGame
import dominion.cli.Symbols
import dominion.cli.buildKingdom
import dominion.cli.chooseExtraPiles
import dominion.cli.decideColonies
import dominion.cli.parseCardNames
import dominion.cli.parseExpansions
import dominion.cli.collapseRepeats
import dominion.cli.grouped
import dominion.game.Decider
import dominion.game.Game
import dominion.game.Seat
import dominion.game.costText
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import java.nio.file.Path
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.varargValues
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.enum
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import kotlinx.coroutines.runBlocking
import kotlin.random.Random

/**
 * The explanation printed after the option list by `--help`. A raw string (`"""`) can span lines;
 * Clikt re-wraps each paragraph (separated by a blank line) to the width of the console.
 */
private const val HELP_EPILOG = """Card names ignore case and spaces, and the start of a name is enough: --cards throne council.
Random cards come from Base Set, Intrigue, Seaside, Prosperity, Alchemy and Cornucopia & Guilds (the
cards we have so far). The 1st-edition cards (Base set's six, Coppersmith, Great Hall, Saboteur, Scout,
Secret Chamber, Tribute, Seaside's eight, Prosperity's nine) are only used if you name them. Preview
cards (Distant Lands, Snowy Village, Border Village, Band of Misfits, Tunnel) are used if you name them,
or at random with --preview.

Whether to play with Platinum and Colony is random, more likely the more Prosperity cards are in
the kingdom (never with none), unless --colonies or --no-colonies says.

--expansions takes any of BaseSet, Intrigue, Seaside, Prosperity, Alchemy, CornucopiaGuilds and
Preview, and random cards come only from the ones named. Without it, they come from all but Preview.

Bots: big buys money, Victory cards near the end, and the odd Smithy or Witch.
balanced buys money and a mix of Actions, with villages to play them.

Examples:

dominion --cards witch moat --seed 1234

dominion demo --bot big balanced"""

/** The bots that can be named with --bot. */
private enum class BotKind(val title: String, val make: () -> Decider) {
	BIG("Big Money bot", ::BigMoneyBot),
	BALANCED("Balanced bot", { HeuristicBot() });

	companion object {
		fun named(word: String): BotKind = entries.firstOrNull { it.name.equals(word, ignoreCase = true) }
			?: throw IllegalArgumentException("No bot called \"$word\". Try big or balanced.")
	}
}

/** The kingdom, whether the game is with Colonies, and the extra piles its cards asked for (Young Witch's Bane). */
private class Setup(val kingdom: List<CardDef>, val colonies: Boolean, val extraPiles: Map<GameRule.ExtraKingdomPile, CardDef>) {
	/** What's printed before the game, the Kingdom's names in [colors]. */
	fun describe(colors: NameColors) = "Kingdom: " + kingdom.joinToString { "${colors.paint(it)} ${costText(it.printedCost, if (it.potion) 1 else 0)}" } +
		extraPiles.entries.joinToString("") { (pile, card) -> "\n$pile: $card" } +
		if (colonies) "\nWith Platinum and Colony." else ""

	fun game(seats: List<Seat>, random: Random) = Game(seats, kingdom, random, usesColonies = colonies, extraPiles = extraPiles)
}

/** What the command line asked for. [pool] is where random kingdom cards come from. */
private class Options(
	val demo: Boolean,
	val seed: Int?,
	val cards: List<CardDef>,
	val bots: List<BotKind>,
	val pool: List<CardDef>,
	/** Whether to play with Colonies, if the command line said; null leaves it to chance. */
	val colonies: Boolean?,
	/** How amounts of $ and Potions are printed. */
	val symbols: Symbols,
	/** Whether card names are colored. */
	val colors: NameColors,
	/** The folder every game's log file is written to. */
	val logDir: Path,
)

/**
 * The command line, read by Clikt. Each `val … by option(…)` declares one option: Clikt fills it in
 * from the arguments before [run] is called, and makes `--help` and the error messages from the
 * declarations. `by` hands the property over to a delegate, which here does the reading.
 */
private class DominionCommand : CliktCommand() {
	override fun help(context: Context) = "Play Dominion against a bot on a random kingdom, or watch two bots play."

	override fun helpEpilog(context: Context) = HELP_EPILOG

	/** The word `demo`, as in `dominion demo`; the same as --demo. Put it before options that take several values. */
	private val demoWord by argument("demo", help = "Write demo to watch two bots play (or use --demo).").choice("demo").optional()

	private val demoFlag by option("-d", "--demo", help = "Watch two bots play (takes --cards, --seed and --bot too).").flag()

	private val seed by option("-s", "--seed", help = "Replay a kingdom and shuffle.").int()

	// `varargValues` takes every word up to the next option: PowerShell splits `witch,moat` into two words.
	private val cardWords by option("-c", "--cards", help = "Cards to include, by name; the rest of the 10 are random.")
		.varargValues().default(emptyList())

	private val botWords by option("-b", "--bot", help = "The bot you play against: big (the default) or balanced. With demo, two bots: Alice's and Bob's.")
		.varargValues().default(emptyList())

	private val expansionWords by option("-x", "--expansions", help = "Random cards only from these expansions: BaseSet, Intrigue, Seaside, Prosperity, Alchemy, CornucopiaGuilds, Preview.")
		.varargValues().default(emptyList())

	private val preview by option("-p", "--preview", help = "Random cards can also be preview cards.").flag()

	private val withColonies by option("-C", "--colonies", help = "Play with Platinum and Colony.").flag()

	private val withoutColonies by option("-N", "--no-colonies", help = "Play without Platinum and Colony.").flag()

	private val symbols by option("-y", "--symbols", help = "How to show \$ and Potions: plain (+\$3, the default) or emoji (+3🪙, 🧪).")
		.enum<Symbols>(ignoreCase = true) { it.name.lowercase() }.default(Symbols.PLAIN)

	private val colors by option("-k", "--colors", help = "Color card names by type (Treasure gold, Victory green, Curse purple, Reaction blue, Reserve tan, Duration orange, Action gray).").flag()

	private val logDir by option("-l", "--log-dir", help = "The folder each game's log is saved to (default: dominion-logs in your home folder).")
		.path(canBeFile = false)

	override fun run() {
		val options = try {
			options()
		} catch (e: IllegalArgumentException) {
			// The message of a bad card name, bot or expansion, shown as Clikt shows its own usage errors.
			throw UsageError(e.message ?: "Bad arguments.")
		}
		runBlocking { play(options) }
	}

	private fun options(): Options {
		if (withColonies && withoutColonies) throw UsageError("--colonies and --no-colonies can't both be given.")
		val cards = parseCardNames(cardWords.joinToString(" "), ALL_KINGDOM_CARDS)
		val bots = botWords.map(BotKind::named)
		// Without --expansions, random cards come from the expansions in print (the default: all of them).
		val base = if (expansionWords.isEmpty()) CURRENT_KINGDOM_CARDS
			else parseExpansions(expansionWords.joinToString(" "), EXPANSIONS)
		val pool = if (preview) (base + PREVIEW).distinct() else base
		val colonies = if (withColonies) true else if (withoutColonies) false else null
		return Options(
			demo = demoFlag || demoWord != null, seed = seed, cards = cards, bots = bots, pool = pool,
			colonies = colonies, symbols = symbols, colors = if (colors) NameColors.ON else NameColors.OFF,
			// System.getProperty reads a Java system property; "user.home" is the user's home folder.
			logDir = logDir ?: Path.of(System.getProperty("user.home"), "dominion-logs"),
		)
	}
}

fun main(args: Array<String>) = DominionCommand().main(args)

private suspend fun play(options: Options) {
	// Emoji need UTF-8, which Java uses for output only if the console's code page already is (the
	// start script sees to that): when the output goes elsewhere (a pipe, `gradlew run`), it doesn't.
	if (options.symbols == Symbols.EMOJI) System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8))
	val seed = options.seed ?: Random.nextInt(1_000_000)
	val random = Random(seed) // picks the random kingdom cards, then shuffles: so a seed replays both
	val kingdom = buildKingdom(options.cards, options.pool, random)
	val colonies = options.colonies ?: decideColonies(kingdom, PROSPERITY + PROSPERITY_FIRST_EDITION, random)
	// From the same pool as the random kingdom cards; if none there will do, from every card.
	val extraPiles = try {
		chooseExtraPiles(kingdom, options.pool, random)
	} catch (_: IllegalArgumentException) {
		chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random)
	}
	val setup = Setup(kingdom, colonies, extraPiles)
	if (options.demo) {
		// No --bot: Big Money against balanced. One name: that bot in both seats.
		val alice = options.bots.getOrElse(0) { BotKind.BIG }
		val bob = options.bots.getOrElse(1) { if (options.bots.isEmpty()) BotKind.BALANCED else alice }
		watchBots(seed, setup, random, alice, bob, options.symbols, options.colors, options.logDir)
	} else {
		playAgainstBot(seed, setup, random, options.bots.firstOrNull() ?: BotKind.BIG, options.symbols, options.colors, options.logDir)
	}
}

private suspend fun playAgainstBot(seed: Int, setup: Setup, random: Random, bot: BotKind, symbols: Symbols, colors: NameColors, logDir: Path) {
	val title = "Dominion: you against the ${bot.title} (seed $seed)"
	// Every game is logged, as the person playing it saw it (seat 0: "You play Smithy").
	val log = GameLog.start(logDir, seed, listOf(title, setup.describe(NameColors.OFF)), viewerSeat = 0)
	val console = ConsoleDecider(symbols = symbols, colors = colors)
	val game = setup.game(listOf(Seat("You", LoggingDecider(console, log)), Seat("Bot", LoggingDecider(bot.make(), log))), random)
	val you = game.players.first()

	println(title)
	println(symbols.render(setup.describe(colors)))
	println("Commands you can type at any prompt: help, cards (what they do), supply, status, quit.")

	try {
		game.playToEnd()
	} catch (e: QuitGame) {
		log.finish(game, listOf("The player left the game."))
		println("\n${e.message}.")
		return
	}
	log.finish(game, scoreLines(game, NameColors.OFF))
	console.catchUp(game, you)
	printScores(game, colors)
}

/** Plays one game between two bots and prints what happened. */
private suspend fun watchBots(seed: Int, setup: Setup, random: Random, alice: BotKind, bob: BotKind, symbols: Symbols, colors: NameColors, logDir: Path) {
	val title = "Alice (${alice.title}) against Bob (${bob.title}), seed $seed"
	val log = GameLog.start(logDir, seed, listOf(title, setup.describe(NameColors.OFF)))
	println(title)
	println(symbols.render(setup.describe(colors)))
	val game = setup.game(listOf(Seat("Alice", LoggingDecider(alice.make(), log)), Seat("Bob", LoggingDecider(bob.make(), log))), random)
	game.playToEnd()
	log.finish(game, scoreLines(game, NameColors.OFF))
	val formatter = EventFormatter(game)
	collapseRepeats(game.events.mapNotNull(formatter::describe)).forEach { println(symbols.render(it)) }
	printScores(game, colors)
}

/** The result of a finished game: the turns it took, then each player's score and cards, the names in [colors]. */
private fun scoreLines(game: Game, colors: NameColors): List<String> = buildList {
	add("Game over after ${game.turnNumber} turns.")
	for (player in game.players) {
		val cards = game.cardsOf(player)
		val tokens = if (player.vpTokens > 0) " (${player.vpTokens} from VP tokens)" else ""
		add("  ${player.name}: ${game.score(player)} VP$tokens")
		add("    ${cards.size} cards: ${grouped(game, cards, colors)}")
	}
}

private fun printScores(game: Game, colors: NameColors) {
	println()
	scoreLines(game, colors).forEach(::println)
	waitForEnter()
}

/** Keeps the window open when the game was started by double-clicking the .bat file. */
private fun waitForEnter() {
	print("\nPress Enter to exit.")
	System.out.flush()
	readlnOrNull() // null if input has ended (piped input), which is fine: nothing to wait for
}
