package dominion

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.main
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.optional
import com.github.ajalt.clikt.parameters.groups.OptionGroup
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.varargValues
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.enum
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import com.github.ajalt.clikt.parameters.types.restrictTo
import dominion.bots.BigMoneyBot
import dominion.bots.HeuristicBot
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
import dominion.game.Event
import dominion.cli.parseExpansionEvents
import dominion.cli.parseKingdomNames
import dominion.cli.KingdomNames
import dominion.cards.EXPANSION_EVENTS
import dominion.cards.CURRENT_EVENTS
import dominion.cards.ALL_EVENTS
import dominion.cli.chooseExtraPiles
import dominion.cli.collapseRepeats
import dominion.cli.decideColonies
import dominion.cli.decideShelters
import dominion.cli.joinBonuses
import dominion.cli.parseExpansions
import dominion.cli.resultLines
import dominion.game.Decider
import dominion.game.Game
import dominion.game.GameRule
import dominion.game.KingdomPile
import dominion.game.Player
import dominion.game.Seat
import dominion.game.costText
import dominion.remote.GameServer
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.PrintStream
import java.net.ServerSocket
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.system.exitProcess
import kotlinx.coroutines.runBlocking

/**
 * The explanation printed after the option list by `--help`. A raw string (`"""`) can span lines;
 * Clikt re-wraps each paragraph (separated by a blank line) to the width of the console.
 */
private const val HELP_EPILOG = """Card names ignore case and spaces, and the start of a name is enough: --cards throne council.
Random cards come from Base Set, Intrigue, Seaside, Prosperity, Alchemy, Cornucopia & Guilds and
Hinterlands and Dark Ages (the cards we have so far). The 1st-edition cards (Base set's six, Coppersmith, Great Hall,
Saboteur, Scout, Secret Chamber, Tribute, Seaside's eight, Prosperity's nine) are only used if you name
them. Preview cards (Distant Lands, Snowy Village) are used if you name them, or at
random with --preview.

Whether to play with Platinum and Colony is random, more likely the more Prosperity cards are in
the kingdom (never with none), unless --colonies or --no-colonies says. So is whether to start with
Shelters instead of Estates, by the Dark Ages cards, unless --shelters or --no-shelters says.

--expansions takes any of BaseSet, Intrigue, Seaside, Prosperity, Alchemy, CornucopiaGuilds,
Hinterlands, DarkAges and Preview, and random cards come only from the ones named. Without it, they come from
all but Preview.

Bots: big buys money, Victory cards near the end, and the odd Smithy or Witch.
balanced buys money and a mix of Actions, with villages to play them.

To host a game for players who connect from elsewhere, see dominion serve --help.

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

/** The kingdom, its Events, whether the game is with Colonies and with Shelters, and the extra piles its cards asked for (Young Witch's Bane). */
private class Setup(
	val kingdom: List<KingdomPile>,
	val events: List<Event>,
	val colonies: Boolean,
	val shelters: Boolean,
	val extraPiles: Map<GameRule.ExtraKingdomPile, KingdomPile>,
) {
	/** What's printed before the game, the Kingdom's names in [colors]. */
	fun describe(colors: NameColors) = "Kingdom: " + kingdom.joinToString { "${colors.paint(it.types, it.name)} ${costText(it.printedCost, if (it.potion) 1 else 0)}" } +
		(if (events.isEmpty()) "" else "\nEvents: " + events.joinToString { "${colors.paint(it)} ${costText(it.cost, 0)}" }) +
		extraPiles.entries.joinToString("") { (pile, card) -> "\n$pile: ${colors.paint(card.types, card.name)}" } +
		(if (colonies) "\nWith Platinum and Colony." else "") +
		if (shelters) "\nWith Shelters." else ""

	fun game(seats: List<Seat>, random: Random) =
		Game(seats, kingdom, random, usesColonies = colonies, usesShelters = shelters, extraPiles = extraPiles, events = events)
}

/**
 * The kingdom and Events for [cards] and the rest at random from [pool], whether it's with
 * Colonies and with Shelters (if [colonies] or [shelters] doesn't say, by chance), and the extra
 * piles its cards ask for, chosen with [random].
 */
private fun setUp(cards: KingdomNames, pool: Pool, colonies: Boolean?, shelters: Boolean?, random: Random): Setup {
	val dealt = buildKingdom(cards.piles, cards.events, pool.piles, pool.events, random)
	val kingdom = dealt.piles
	val withColonies = colonies ?: decideColonies(kingdom, PROSPERITY + PROSPERITY_FIRST_EDITION, random)
	val withShelters = shelters ?: decideShelters(kingdom, random)
	// From the same pool as the random kingdom cards; if none there will do, from every card.
	val extraPiles = try {
		chooseExtraPiles(kingdom, pool.piles, random)
	} catch (_: IllegalArgumentException) {
		chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random)
	}
	return Setup(kingdom, dealt.events, withColonies, withShelters, extraPiles)
}

/** Where random kingdom cards ([piles]) and Events come from. */
internal class Pool(val piles: List<KingdomPile>, val events: List<Event>)

/**
 * The options that say how to set the game up, which `dominion` and `dominion serve` share. An
 * `OptionGroup` declares options as a command does, and a command takes them all in with
 * `by SetupOptions()`. Internal, not private, for its tests.
 */
internal class SetupOptions : OptionGroup() {
	val seed by option("-s", "--seed", help = "Replay a kingdom and shuffle.").int()

	// `varargValues` takes every word up to the next option: PowerShell splits `witch,moat` into two words.
	val cardWords by option("-c", "--cards", help = "Cards and Events to include, by name; the rest of the 10 cards are random, and a random game can have up to 2 Events.")
		.varargValues().default(emptyList())

	val expansionWords by option("-x", "--expansions", help = "Random cards (and Events) only from these expansions: ${EXPANSIONS.keys.joinToString()}.")
		.varargValues().default(emptyList())

	val preview by option("-p", "--preview", help = "Random cards can also be preview cards.").flag()

	val withColonies by option("-C", "--colonies", help = "Play with Platinum and Colony.").flag()

	val withoutColonies by option("-N", "--no-colonies", help = "Play without Platinum and Colony.").flag()

	val withShelters by option("--shelters", help = "Start with Shelters instead of Estates.").flag()

	val withoutShelters by option("--no-shelters", help = "Start with Estates, not Shelters.").flag()

	val logDir by option("-l", "--log-dir", help = "The folder each game's log is saved to (default: dominion-logs in your home folder).")
		.path(canBeFile = false)

	/** The cards and Events named with --cards. */
	fun cards(): KingdomNames = parseKingdomNames(cardWords.joinToString(" "), ALL_KINGDOM_CARDS, ALL_EVENTS)

	/** Where random kingdom cards and Events come from. */
	fun pool(): Pool {
		// Without --expansions, random cards come from the expansions in print (the default: all of them).
		val text = expansionWords.joinToString(" ")
		val base = if (expansionWords.isEmpty()) CURRENT_KINGDOM_CARDS else parseExpansions(text, EXPANSIONS)
		val events = if (expansionWords.isEmpty()) CURRENT_EVENTS else parseExpansionEvents(text, EXPANSIONS, EXPANSION_EVENTS)
		return Pool(if (preview) (base + PREVIEW).distinct() else base, events)
	}

	/**
	 * The options given that decide the setup, besides the seed, as they'd be typed again: "--cards
	 * save --expansions adv base". A seed deals the same kingdom only with these the same too,
	 * since naming a card or choosing expansions changes what the seed shuffles. Names are as
	 * they were typed, which read back the same. Empty if none was given.
	 */
	fun setupWords(): String = listOfNotNull(
		// `takeIf` gives its receiver if the condition holds, and null if not; `listOfNotNull` leaves the nulls out.
		cardWords.takeIf { it.isNotEmpty() }?.let { "--cards " + it.joinToString(" ") },
		expansionWords.takeIf { it.isNotEmpty() }?.let { "--expansions " + it.joinToString(" ") },
		"--preview".takeIf { preview },
		"--colonies".takeIf { withColonies },
		"--no-colonies".takeIf { withoutColonies },
		"--shelters".takeIf { withShelters },
		"--no-shelters".takeIf { withoutShelters },
	).joinToString(" ")

	/** Whether to play with Colonies, if the command line said; null leaves it to chance. */
	fun colonies(): Boolean? {
		if (withColonies && withoutColonies) throw UsageError("--colonies and --no-colonies can't both be given.")
		return if (withColonies) true else if (withoutColonies) false else null
	}

	/** Whether to start with Shelters, if the command line said; null leaves it to chance. */
	fun shelters(): Boolean? {
		if (withShelters && withoutShelters) throw UsageError("--shelters and --no-shelters can't both be given.")
		return if (withShelters) true else if (withoutShelters) false else null
	}

	// System.getProperty reads a Java system property; "user.home" is the user's home folder.
	fun logDir(): Path = logDir ?: Path.of(System.getProperty("user.home"), "dominion-logs")
}

/** What the command line asked for. [pool] is where random kingdom cards come from. */
private class Options(
	val demo: Boolean,
	val seed: Int?,
	val cards: KingdomNames,
	val bots: List<BotKind>,
	val pool: Pool,
	/** Whether to play with Colonies, if the command line said; null leaves it to chance. */
	val colonies: Boolean?,
	/** Whether to start with Shelters, if the command line said; null leaves it to chance. */
	val shelters: Boolean?,
	/** How amounts of $ and Potions are printed. */
	val symbols: Symbols,
	/** Whether card names are colored. */
	val colors: NameColors,
	/** The folder every game's log file is written to. */
	val logDir: Path,
	/** What the human player is called in the scores. */
	val name: String,
	/** The setup options given besides the seed ([SetupOptions.setupWords]), for the title. */
	val setupWords: String,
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

	private val setup by SetupOptions()

	private val botWords by option("-b", "--bot", help = "The bot you play against: big (the default) or balanced. With demo, two bots: Alice's and Bob's.")
		.varargValues().default(emptyList())

	private val symbols by option("-y", "--symbols", help = "How to show \$ and Potions: plain (+\$3, the default) or emoji (+3🪙, 🧪).")
		.enum<Symbols>(ignoreCase = true) { it.name.lowercase() }.default(Symbols.PLAIN)

	private val colors by option("-k", "--colors", help = "Color card names by type (Treasure gold, Victory green, Curse purple, Reaction blue, Reserve tan, Duration orange, Action gray).").flag()

	private val name by option("-n", "--name", help = "Your name in the scores (default: You). Games with bots only.")
		.default("You")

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
		val colonies = setup.colonies()
		if (name.isBlank()) throw UsageError("--name can't be empty.")
		return Options(
			demo = demoFlag || demoWord != null, seed = setup.seed, cards = setup.cards(), bots = botWords.map(BotKind::named),
			pool = setup.pool(), colonies = colonies, shelters = setup.shelters(), symbols = symbols, colors = if (colors) NameColors.ON else NameColors.OFF,
			logDir = setup.logDir(), name = name.trim(), setupWords = setup.setupWords(),
		)
	}
}

/** `dominion serve`: hosts a game that players join from elsewhere, with `dominion`'s setup options. */
private class ServeCommand : CliktCommand(name = "dominion serve") {
	override fun help(context: Context) =
		"Host a game for players who connect from elsewhere, with bots in any other seats. Each player connects to the port, says hello with a name, and is seated; once they're all here, the game starts."

	private val setup by SetupOptions()

	private val players by option("-P", "--players", help = "How many players connect (default 2).")
		.int().restrictTo(1..6).default(2)

	private val botWords by option("-b", "--bot", help = "Bots to play too, one word each: big or balanced.")
		.varargValues().default(emptyList())

	private val port by option("-o", "--port", help = "The port players connect to (default 7777; 0 for any free one, which is printed).")
		.int().restrictTo(0..65535).default(7777)

	private val colors by option(
		"-k", "--colors",
		help = "Color card names by type in the kingdom printed here, as the console does (for the Python client's local game, which shows it). The log stays plain.",
	).flag()

	private val cheat by option(
		"--cheat",
		help = "Let players cheat, for testing: 'give me Gold' puts a card from its pile into a hand. Everyone is told cheats are on, and every cheat is in the log.",
	).flag()

	private val stopWhenInputCloses by option(
		"--stop-when-input-closes",
		help = "Stop the server when its standard input closes: for a program that starts it and should take it down when it ends (the Python client's local game).",
	).flag()

	override fun run() {
		if (stopWhenInputCloses) stopWhenInputCloses()
		val cards = readingWords { setup.cards() }
		val pool = readingWords { setup.pool() }
		val bots = readingWords { botWords.map(BotKind::named) }
		val colonies = setup.colonies()
		val shelters = setup.shelters()
		if (players + bots.size !in 2..6) throw UsageError("Dominion is for 2 to 6 players, not ${players + bots.size}.")
		val listener = try {
			ServerSocket(port)
		} catch (e: IOException) {
			// `CliktError` makes Clikt print the message and exit, as it does for its own errors.
			throw CliktError("Can't take connections on port $port: ${e.message}")
		}
		val seed = setup.seed ?: newSeed()
		// The random numbers the game is played with, made from the seed: they pick the random kingdom
		// cards, then seat the players and shuffle. Made again for each undo, which plays the game
		// again from the start, so they're the same: the setup is done again, which uses the same numbers.
		val newRandom = { Random(seed).also { setUp(cards, pool, colonies, shelters, it) } }
		val gameSetup = setUp(cards, pool, colonies, shelters, Random(seed))
		runBlocking { serve(listener, seed, gameSetup, newRandom, bots) }
	}

	/** Waits for the players and plays the game, logging it as someone watching would see it. */
	private suspend fun serve(listener: ServerSocket, seed: Int, gameSetup: Setup, newRandom: () -> Random, bots: List<BotKind>) {
		val title = "Dominion: a game for ${counted(players, "player")} from elsewhere" + (if (bots.isEmpty()) "" else " and ${counted(bots.size, "bot")}") +
			" (${seedText(seed, setup.setupWords())})" + if (cheat) ", with cheats on" else ""
		val log = GameLog.start(setup.logDir(), seed, listOf(title, gameSetup.describe(NameColors.OFF)))
		println(title)
		println(gameSetup.describe(if (colors) NameColors.ON else NameColors.OFF))
		val botSeats = bots.mapIndexed { i, bot -> Seat(if (bots.size == 1) "Bot" else "Bot ${i + 1}", bot.make()) }
		println("Waiting for ${counted(players, "player")} on port ${listener.localPort}.")
		// `use` closes the listener when the block ends, however it ends.
		val game = listener.use {
			val server = GameServer(it, players, botSeats, undone = { game, player, prompt -> log.undone(game, "($player undid, back to: $prompt)") }, cheats = cheat)
			server.run(newRandom, { seats, random ->
				gameSetup.game(seats.map { seat -> Seat(seat.name, LoggingDecider(seat.decider, log)) }, random)
			})
		}
		log.finish(game, resultLines(game))
		println()
		resultLines(game).forEach(::println)
	}
}

/**
 * Ends the program when standard input closes, whatever the game is doing. A program that started
 * this one holds its input open and closes it when it ends (or when it dies, since the operating
 * system closes it then), so the server goes with it. `thread` (kotlin.concurrent) starts a thread
 * running the lambda, as `new Thread(() -> …).start()` would in Java; a daemon thread doesn't keep
 * the program running on its own.
 */
private fun stopWhenInputCloses() {
	thread(isDaemon = true, name = "stop when input closes") {
		while (System.`in`.read() != -1) {
			// Anything written to the input is ignored: only its end matters.
		}
		exitProcess(0)
	}
}

/**
 * "seed 372704", or with the other options that decided the setup ([SetupOptions.setupWords]):
 * "seed 372704, with --cards save". It's in each game's title and log, so the game can be set up
 * again from them.
 */
internal fun seedText(seed: Int, setupWords: String) = if (setupWords.isEmpty()) "seed $seed" else "seed $seed, with $setupWords"

/**
 * A seed for a game the command line gave none for: any 32-bit number, negative ones included, so
 * that any of `Random`'s starting points can come up. A negative one is typed back as `--seed -5`.
 */
private fun newSeed() = Random.nextInt()

/** "1 player", "2 players". */
private fun counted(count: Int, noun: String) = if (count == 1) "1 $noun" else "$count ${noun}s"

/** Runs [read], reporting a bad name in what it reads (an IllegalArgumentException) as Clikt reports its own usage errors. */
private inline fun <T> readingWords(read: () -> T): T = try {
	read()
} catch (e: IllegalArgumentException) {
	throw UsageError(e.message ?: "Bad arguments.")
}

/** `dominion serve …` is the server; anything else is a game at this console. */
fun main(args: Array<String>) {
	if (args.firstOrNull() == "serve") ServeCommand().main(args.drop(1))
	else DominionCommand().main(args)
}

private suspend fun play(options: Options) {
	// Emoji need UTF-8, which Java uses for output only if the console's code page already is (the
	// start script sees to that): when the output goes elsewhere (a pipe, `gradlew run`), it doesn't.
	if (options.symbols == Symbols.EMOJI) System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8))
	val seed = options.seed ?: newSeed()
	val random = Random(seed) // picks the random kingdom cards, then shuffles: so a seed replays both
	val setup = setUp(options.cards, options.pool, options.colonies, options.shelters, random)
	val seedText = seedText(seed, options.setupWords)
	if (options.demo) {
		// No --bot: Big Money against balanced. One name: that bot in both seats.
		val alice = options.bots.getOrElse(0) { BotKind.BIG }
		val bob = options.bots.getOrElse(1) { if (options.bots.isEmpty()) BotKind.BALANCED else alice }
		watchBots(seed, seedText, setup, random, alice, bob, options.symbols, options.colors, options.logDir)
	} else {
		playAgainstBot(seed, seedText, setup, random, options.bots.firstOrNull() ?: BotKind.BIG, options.symbols, options.colors, options.logDir, options.name)
	}
}

private suspend fun playAgainstBot(seed: Int, seedText: String, setup: Setup, random: Random, bot: BotKind, symbols: Symbols, colors: NameColors, logDir: Path, name: String) {
	val title = "Dominion: you against the ${bot.title} ($seedText)"
	// Every game is logged, as the person playing it saw it (seat 0: "You play Smithy").
	val log = GameLog.start(logDir, seed, listOf(title, setup.describe(NameColors.OFF)), viewerSeat = 0)
	val console = ConsoleDecider(symbols = symbols, colors = colors)
	val game = setup.game(listOf(Seat(name, LoggingDecider(console, log)), Seat("Bot", LoggingDecider(bot.make(), log))), random)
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
	log.finish(game, resultLines(game, NameColors.OFF, you))
	console.catchUp(game, you)
	printScores(game, colors, you)
}

/** Plays one game between two bots and prints what happened. */
private suspend fun watchBots(seed: Int, seedText: String, setup: Setup, random: Random, alice: BotKind, bob: BotKind, symbols: Symbols, colors: NameColors, logDir: Path) {
	val title = "Alice (${alice.title}) against Bob (${bob.title}), $seedText"
	val log = GameLog.start(logDir, seed, listOf(title, setup.describe(NameColors.OFF)))
	println(title)
	println(symbols.render(setup.describe(colors)))
	val game = setup.game(listOf(Seat("Alice", LoggingDecider(alice.make(), log)), Seat("Bob", LoggingDecider(bob.make(), log))), random)
	game.playToEnd()
	log.finish(game, resultLines(game))
	val formatter = EventFormatter(game)
	collapseRepeats(joinBonuses(game.log.mapNotNull(formatter::describe))).forEach { println(symbols.render(it)) }
	printScores(game, colors)
}

private fun printScores(game: Game, colors: NameColors, viewer: Player? = null) {
	println()
	resultLines(game, colors, viewer).forEach(::println)
	waitForEnter()
}

/** Keeps the window open when the game was started by double-clicking the .bat file. */
private fun waitForEnter() {
	print("\nPress Enter to exit.")
	System.out.flush()
	readlnOrNull() // null if input has ended (piped input), which is fine: nothing to wait for
}
