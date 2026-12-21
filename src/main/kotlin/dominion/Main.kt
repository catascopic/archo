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
import dominion.cards.EXPANSIONS
import dominion.cli.LogLines
import dominion.cli.GameLog
import dominion.cli.LoggingDecider
import dominion.cli.NameColors
import dominion.cli.Symbols
import dominion.cli.KingdomNames
import dominion.cli.LandscapeLimits
import dominion.cli.SetupChoices
import dominion.cli.resultLines
import dominion.game.Game
import dominion.game.Seat
import dominion.remote.BotKind
import dominion.remote.DEFAULT_PORT
import dominion.remote.GameHub
import dominion.remote.GameServer
import dominion.remote.GameSettings
import dominion.remote.UndoRule
import dominion.remote.Pool
import dominion.remote.Dealing
import dominion.remote.PreparedGame
import dominion.remote.PublicAddress
import dominion.remote.Setup
import dominion.remote.setUp
import dominion.remote.writeEncyclopedia
import dominion.remote.writePromptSamples
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.IOException
import java.io.PrintStream
import java.net.ServerSocket
import java.nio.file.Path
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.runBlocking

/**
 * The explanation printed after the option list by `--help`. A raw string (`"""`) can span lines;
 * Clikt re-wraps each paragraph (separated by a blank line) to the width of the console.
 */
/** What `dominion` says when asked to play: playing is the Python client's. */
private const val PLAY_WITH_PYTHON = """To play, use the Python client: in the client folder, python -m dominion_local.local plays a game against a bot on this machine (or play, in console.bat's console).
dominion demo watches two bots play; dominion serve and dominion hub host games for the client to join."""

private const val HELP_EPILOG = """Card names ignore case and spaces, and the start of a name is enough: --cards throne council.
Random cards come from Base Set, Intrigue, Seaside, Prosperity, Alchemy, Cornucopia & Guilds and
Hinterlands and Dark Ages (the cards we have so far). The 1st-edition cards (Base set's six, Coppersmith, Great Hall,
Saboteur, Scout, Secret Chamber, Tribute, Seaside's eight, Prosperity's nine) are only used if you name
them. Preview cards (Distant Lands, Snowy Village) are used if you name them, or at
random with --preview.

Whether to play with Platinum and Colony is random, more likely the more Prosperity cards are in
the kingdom (never with none), unless --colonies or --no-colonies says. So is whether to start with
Shelters instead of Estates, by the Dark Ages cards, unless --shelters or --no-shelters says.

A random game deals up to 2 landscape cards (Events, Landmarks and Projects) along with the kingdom.
--events, --landmarks, --projects and --landscapes (all of them together) set how many, each a number or
a range: --events 1 is exactly 1, --events 0..2 anywhere from 0 to 2, --landmarks ..1 at most 1,
--landscapes 1.. at least 1. Ones you name with --cards count. With --landscapes, its range is final;
without it, the limit is 2, or what --events, --landmarks and --projects ask for if that's more.

Young Witch's Bane, Ferryman's pile and Obelisk's pile are random too; --setup chooses them, a word each,
as Card:Choice: --setup YoungWitch:Moat Ferryman:Fortress Obelisk:ThroneRoom (Bane:Moat is the same as
YoungWitch:Moat). The card is in the game too, and so is Obelisk's pile, unless it's the Bane.

--exact leaves nothing to chance, for a recommended kingdom: name all 10 cards (--cards and --setup), and
each pile above that the cards in the game choose, or it's an error. Only the landscape cards you name
are used, and Colonies and Shelters only with --colonies and --shelters. It can't be dealt again (--reroll), and
--sets, --preview and the counts of landscape cards would do nothing, so they're refused.

--sets takes any of BaseSet, Intrigue, Seaside, Prosperity, Alchemy, CornucopiaGuilds,
Hinterlands, DarkAges and Preview, and random cards come only from the ones named. Without it, they come from
all but Preview.

Bots: big buys money, Victory cards near the end, and the odd Smithy or Witch.
balanced buys money and a mix of Actions, with villages to play them.

To play, use the Python client, in the client folder: python -m dominion_local.local plays against
a bot on this machine. To host a game for players who connect from elsewhere, see dominion serve
--help; to host any number of games, which they create and join, dominion hub --help.

Examples:

dominion demo --cards witch moat --seed 1234

dominion demo --bot big balanced"""

/**
 * The options that say how to set the game up, which `dominion demo` and `dominion serve` share. An
 * `OptionGroup` declares options as a command does, and a command takes them all in with
 * `by SetupOptions()`. Internal, not private, for its tests.
 */
internal class SetupOptions : OptionGroup() {
	val seed by option("--seed", help = "Replay a kingdom and shuffle.").int()

	// `varargValues` takes every word up to the next option, each a name: PowerShell splits `witch,moat` into two words.
	val cardWords by option("-c", "--cards", help = "Cards, Events, Landmarks and Projects to include, a word each (throneroom, or \"Throne Room\" in quotes; the start of a name is enough if it's the only one); the rest of the 10 cards are random, and a random game can have up to 2 Events and Landmarks.")
		.varargValues().default(emptyList())

	// Each is Card:Choice, with no spaces: YoungWitch:Moat (or Bane:Moat), Ferryman:Fortress, Obelisk:ThroneRoom.
	val choiceWords by option("--setup", metavar = "CARD:CHOICE", help = "Choices setup makes at random, made instead, a word each: YoungWitch:Moat (or Bane:Moat) for Young Witch's Bane, Ferryman:Fortress for Ferryman's pile, Obelisk:ThroneRoom for Obelisk's pile, Druid:TheSkysGift (three times, once for each Boon) for the Boons Druid sets aside. The cards that have the choice, and Obelisk's pile, are in the game too.")
		.varargValues().default(emptyList())

	val exact by option("-x", "--exact", help = "Leave nothing to chance: all 10 cards are named (--cards, --setup), and so are Young Witch's Bane, Ferryman's pile, Obelisk's pile and Druid's 3 Boons if they're in the game. Only the Events and Landmarks you name are used, and Colonies and Shelters only if --colonies and --shelters say. For a recommended kingdom.")
		.flag()

	val expansionWords by option("-s", "--sets", help = "Random cards (and landscape cards) only from these sets (expansions): ${EXPANSIONS.keys.joinToString()}.")
		.varargValues().default(emptyList())

	val preview by option("-p", "--preview", help = "Random cards can also be preview cards.").flag()

	val withColonies by option("-C", "--colonies", help = "Play with Platinum and Colony.").flag()

	val withoutColonies by option("-N", "--no-colonies", help = "Play without Platinum and Colony.").flag()

	val withShelters by option("--shelters", help = "Start with Shelters instead of Estates.").flag()

	val withoutShelters by option("--no-shelters", help = "Start with Estates, not Shelters.").flag()

	// Each is a number or a range, kept as typed: "2" (exactly 2), "0..2", "..1" (at most 1), "1.." (at least 1).
	val eventCount by option("--events", metavar = "N", help = "How many Events a random game has: a number, or a range (0..2, ..1, 1..). Events you name count.")

	val landmarkCount by option("--landmarks", metavar = "N", help = "How many Landmarks a random game has: a number, or a range (0..2, ..1, 1..).")

	val projectCount by option("--projects", metavar = "N", help = "How many Projects a random game has: a number, or a range (0..2, ..1, 1..).")

	val landscapeCount by option(
		"--landscapes", metavar = "N",
		help = "How many Events, Landmarks and Projects together: a number, or a range. Without it, up to 2 (more only if the others ask).",
	)

	val logDir by option("-l", "--log-dir", help = "The folder each game's log is saved to (default: dominion-logs in your home folder).")
		.path(canBeFile = false)

	/**
	 * These options as [GameSettings], with the rest of a game's settings, which only `dominion serve`
	 * has options for: [players] who connect, [bots], [cheats] and who has to allow an [undo].
	 */
	fun settings(
		players: Int = 1, bots: List<String> = emptyList(), cheats: Boolean = false, undo: UndoRule = UndoRule.FREE, reroll: Boolean = false,
	) = GameSettings(
		cards = cardWords, expansions = expansionWords, preview = preview, colonies = colonies(), shelters = shelters(),
		seed = seed, players = players, bots = bots, cheats = cheats, undo = undo, reroll = reroll,
		events = eventCount, landmarks = landmarkCount, landscapes = landscapeCount, projects = projectCount, setup = choiceWords, exact = exact,
	)

	/** Refuses --exact with what asks for random cards ([GameSettings.checkExact]). */
	fun checkExact() = settings().checkExact()

	/** The choices named with --setup ([GameSettings.setupChoices]). */
	fun setupChoices(): SetupChoices = settings().setupChoices()

	/** The limits on landscape cards given, checked against the cards named and the pool ([GameSettings.checkedLandscapeLimits]). */
	fun landscapeLimits(): LandscapeLimits = settings().checkedLandscapeLimits()

	/** The cards and landscapes named with --cards. */
	fun cards(): KingdomNames = settings().kingdomNames()

	/** Where random kingdom cards and landscapes come from. */
	fun pool(): Pool = settings().pool()

	/** The options given that decide the setup, besides the seed, as they'd be typed again: see [GameSettings.setupWords]. */
	fun setupWords(): String = settings().setupWords()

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
	/** The setup options given besides the seed ([SetupOptions.setupWords]), for the title. */
	val setupWords: String,
	/** How many landscape cards were asked for (--events, --landmarks, --projects, --landscapes). */
	val limits: LandscapeLimits,
	/** The choices named with --setup. */
	val choices: SetupChoices,
	/** Whether --exact was given: nothing is left to chance. */
	val exact: Boolean,
)

/**
 * The command line, read by Clikt. Each `val … by option(…)` declares one option: Clikt fills it in
 * from the arguments before [run] is called, and makes `--help` and the error messages from the
 * declarations. `by` hands the property over to a delegate, which here does the reading.
 */
private class DominionCommand : CliktCommand() {
	override fun help(context: Context) = "Watch two bots play Dominion on a random kingdom. To play, use the Python client (see below)."

	override fun helpEpilog(context: Context) = HELP_EPILOG

	/** The word `demo`, as in `dominion demo`; the same as --demo. Put it before options that take several values. */
	private val demoWord by argument("demo", help = "Write demo to watch two bots play (or use --demo).").choice("demo").optional()

	private val demoFlag by option("-d", "--demo", help = "Watch two bots play (takes --cards, --seed and --bot too).").flag()

	private val setup by SetupOptions()

	private val botWords by option("-b", "--bot", help = "The two bots, Alice's and Bob's: big or balanced (default: big against balanced; one name: that bot in both seats).")
		.varargValues().default(emptyList())

	private val symbols by option("-y", "--symbols", help = "How to show \$, Potions and Debt: plain (+\$3, the default) or emoji (+3🪙, 🧪, 🛑).")
		.enum<Symbols>(ignoreCase = true) { it.name.lowercase() }.default(Symbols.PLAIN)

	private val colors by option("-k", "--colors", help = "Color card names by type (Treasure gold, Victory green, Curse purple, Reaction blue, Reserve tan, Duration orange, Action gray).").flag()

	override fun run() {
		val options = try {
			options()
		} catch (e: IllegalArgumentException) {
			// The message of a bad card name, bot or expansion, shown as Clikt shows its own usage errors.
			throw UsageError(e.message ?: "Bad arguments.")
		}
		// `CliktError` makes Clikt print the message and exit, with a status that says it didn't run.
		if (!options.demo) throw CliktError(PLAY_WITH_PYTHON)
		runBlocking { watch(options) }
	}

	private fun options(): Options {
		val colonies = setup.colonies()
		setup.checkExact()
		return Options(
			demo = demoFlag || demoWord != null, seed = setup.seed, cards = setup.cards(), bots = botWords.map(BotKind::named),
			pool = setup.pool(), colonies = colonies, shelters = setup.shelters(), symbols = symbols, colors = if (colors) NameColors.ON else NameColors.OFF,
			logDir = setup.logDir(), setupWords = setup.setupWords(), limits = setup.landscapeLimits(), choices = setup.setupChoices(),
			exact = setup.exact,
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

	private val port by option("-o", "--port", help = "The port players connect to (default $DEFAULT_PORT; 0 for any free one, which is printed).")
		.int().restrictTo(0..65535).default(DEFAULT_PORT)

	private val colors by option(
		"-k", "--colors",
		help = "Color card names by type in the kingdom printed here, as the console does (for the Python client's local game, which shows it). The log stays plain.",
	).flag()

	private val symbols by option(
		"-y", "--symbols",
		help = "How to show \$, Potions and Debt in the kingdom printed here: plain (the default) or emoji (for the Python client's local game, which shows it). The log stays plain.",
	).enum<Symbols>(ignoreCase = true) { it.name.lowercase() }.default(Symbols.PLAIN)

	private val cheat by option(
		"--cheat",
		help = "Let players cheat, for testing: 'give me Gold' puts a card from its pile into a hand. Everyone is told cheats are on, and every cheat is in the log.",
	).flag()

	// `enum<UndoRule>()` takes an entry's name, any case ("majority"), and `--help` lists them.
	private val undo by option(
		"-u", "--undo",
		help = "Who has to allow an undo: nobody (free, the default), more than half the people (majority), or everyone (unanimous).",
	).enum<UndoRule> { it.name.lowercase() }.default(UndoRule.FREE)

	private val reroll by option(
		"--reroll",
		help = "Let the first player to join choose the kingdom: once everyone is here, they play it or have another dealt, and the game starts when they say so. Not with --seed.",
	).flag()

	private val stopWhenInputCloses by option(
		"--stop-when-input-closes",
		help = "Stop the server when its standard input closes: for a program that starts it and should take it down when it ends (the Python client's local game).",
	).flag()

	override fun run() {
		if (stopWhenInputCloses) stopWhenInputCloses()
		// Settings that can't make a game (a bad card name) are a usage error here; a server holding
		// several games will send the reason back instead.
		val game = readingWords { setup.settings(players, botWords, cheat, undo, reroll).prepare(::newSeed) }
		if (reroll && game.settings.seed != null) throw CliktError("--reroll deals another kingdom, which a --seed fixes: use one or the other.")
		val listener = try {
			ServerSocket(port)
		} catch (e: IOException) {
			// `CliktError` makes Clikt print the message and exit, as it does for its own errors.
			throw CliktError("Can't take connections on port $port: ${e.message}")
		}
		runBlocking { serve(listener, game) }
	}

	/** Waits for the players and plays the game, logging it as someone watching would see it. */
	private suspend fun serve(listener: ServerSocket, first: PreparedGame) {
		val settings = first.settings
		val bots = settings.bots.size
		// With --reroll the kingdom isn't settled until the game starts, so the log is started then (its seed names the file).
		val dealing = Dealing(first, ::newSeed)
		fun titleOf(prepared: PreparedGame) = "Dominion: a game for ${counted(settings.players, "player")} from elsewhere" +
			(if (bots == 0) "" else " and ${counted(bots, "bot")}") +
			" (${seedText(prepared.seed, settings.setupWords())})" + if (settings.cheats) ", with cheats on" else ""
		var log: GameLog? = null
		println(titleOf(first))
		if (symbols == Symbols.EMOJI) System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8))
		println(symbols.render(first.setup.describe(if (colors) NameColors.ON else NameColors.OFF)))
		println("Waiting for ${counted(settings.players, "player")} on port ${listener.localPort}.")
		// `use` closes the listener when the block ends, however it ends.
		val game = listener.use {
			val server = GameServer(
				it, settings.players, first.botSeats(), undone = { game, player, prompt -> log?.undone(game, "($player undid, back to: $prompt)") },
				cheats = settings.cheats, undoRule = settings.undo, dealing = dealing.takeIf { settings.reroll },
			)
			// The game plays what was dealt when it starts, which isn't `first` if its creator had another dealt.
			server.run({ dealing.prepared.newRandom() }, { seats, random ->
				val prepared = dealing.prepared
				val started = log ?: GameLog.start(setup.logDir(), prepared.seed, listOf(titleOf(prepared), prepared.setup.describe(NameColors.OFF))).also { log = it }
				prepared.game(seats.map { seat -> Seat(seat.name, LoggingDecider(seat.decider, started)) }, random)
			})
		}
		val finished = checkNotNull(log) { "The game was played, so its log was started" }
		finished.finish(game, resultLines(game))
		println()
		resultLines(game).forEach(::println)
	}
}

/** `dominion hub`: hosts any number of games, which players create and join when they connect. */
private class HubCommand : CliktCommand(name = "dominion hub") {
	override fun help(context: Context) =
		"Host games for players who connect from elsewhere: each player connects to the port, says hello with a name, and creates a game (against bots, or for others to join) or joins one. Runs until stopped (Ctrl+C)."

	private val port by option("-o", "--port", help = "The port players connect to (default $DEFAULT_PORT; 0 for any free one, which is printed).")
		.int().restrictTo(0..65535).default(DEFAULT_PORT)

	private val logDir by option("-l", "--log-dir", help = "The folder each game's log is saved to (default: dominion-logs in your home folder).")
		.path(canBeFile = false)

	private val saveDir by option(
		"--save-dir",
		help = "The folder games are saved to as they're played, and brought back from when the hub starts again (default: dominion-saves in your home folder).",
	).path(canBeFile = false)

	private val maxGames by option("-g", "--max-games", help = "How many games can be played, or wait for players, at once (default 50).")
		.int().restrictTo(min = 1).default(50)

	private val abandonAfter by option(
		"-a", "--abandon-after",
		help = "Minutes a game waits once everyone in it has lost the connection, before it's ended (default 30).",
	).int().restrictTo(min = 1).default(30)

	private val showAddress by option(
		"--show-address",
		help = "Also print this machine's public address, for players to join at: it's asked of a public service (api.ipify.org). For a hub behind a router, the port has to be forwarded to this machine.",
	).flag()

	override fun run() {
		val listener = try {
			ServerSocket(port)
		} catch (e: IOException) {
			throw CliktError("Can't take connections on port $port: ${e.message}")
		}
		println("Hosting games on port ${listener.localPort}.")
		// Looked up beside the hub, which takes connections meanwhile; a slow or failed lookup only prints later, or says so.
		if (showAddress) thread(isDaemon = true, name = "public address") {
			val address = PublicAddress.lookUp()
			println(
				if (address == null) "Couldn't find this machine's public address (api.ipify.org didn't answer)."
				else "Players join at ${PublicAddress.joinAddress(address, listener.localPort)}",
			)
		}
		val home = System.getProperty("user.home")
		val logs = logDir ?: Path.of(home, "dominion-logs")
		val saves = saveDir ?: Path.of(home, "dominion-saves")
		runBlocking { GameHub(listener, logs, maxGames = maxGames, abandonAfter = abandonAfter.minutes, saveDir = saves).run() }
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

/**
 * `dominion serve …` hosts one game, `dominion hub …` any number; `dominion demo …` watches two bots play;
 * `dominion encyclopedia [FILE]` writes the encyclopedia of cards for clients ([writeEncyclopedia]) again;
 * `dominion prompt-samples [FILE]` the questions as the server sends them, for the client's tests to check ([writePromptSamples]).
 */
fun main(args: Array<String>) {
	when (args.firstOrNull()) {
		"serve" -> ServeCommand().main(args.drop(1))
		"hub" -> HubCommand().main(args.drop(1))
		"encyclopedia" -> {
			val (entries, withoutText) = writeEncyclopedia(Path.of(args.getOrElse(1) { "client/dominion/encyclopedia.json" }))
			println("Wrote $entries entries, $withoutText of them without text.")
		}
		"prompt-samples" -> {
			val written = writePromptSamples(Path.of(args.getOrElse(1) { "client/tests/prompt-samples.jsonl" }))
			println("Wrote $written questions.")
		}
		else -> DominionCommand().main(args)
	}
}

/** Sets up the game the options say, and has two bots play it. */
private suspend fun watch(options: Options) {
	// Emoji need UTF-8, which Java uses for output only if the console's code page already is (the
	// start script sees to that): when the output goes elsewhere (a pipe, `gradlew run`), it doesn't.
	if (options.symbols == Symbols.EMOJI) System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8))
	val seed = options.seed ?: newSeed()
	val random = Random(seed) // picks the random kingdom cards, then shuffles: so a seed replays both
	// A choice that can't be made (a kingdom not all named with --exact) is for the command line to say, not a crash.
	val setup = readingWords {
		setUp(
			options.cards, options.pool, options.colonies, options.shelters, random, options.limits,
			options.choices.extraPiles, options.choices.pileChoices, options.choices.boonChoices, options.exact,
		)
	}
	val seedText = seedText(seed, options.setupWords)
	// No --bot: Big Money against balanced. One name: that bot in both seats.
	val alice = options.bots.getOrElse(0) { BotKind.BIG }
	val bob = options.bots.getOrElse(1) { if (options.bots.isEmpty()) BotKind.BALANCED else alice }
	watchBots(seed, seedText, setup, random, alice, bob, options.symbols, options.colors, options.logDir)
}

/** Plays one game between two bots and prints what happened. */
private suspend fun watchBots(seed: Int, seedText: String, setup: Setup, random: Random, alice: BotKind, bob: BotKind, symbols: Symbols, colors: NameColors, logDir: Path) {
	val title = "Alice (${alice.title}) against Bob (${bob.title}), $seedText"
	val log = GameLog.start(logDir, seed, listOf(title, setup.describe(NameColors.OFF)))
	println(title)
	println(symbols.render(setup.describe(colors)))
	// The game checks Obelisk's pile, which only it can (a pile that isn't in the Supply).
	val game = readingWords { setup.game(listOf(Seat("Alice", LoggingDecider(alice.make(), log)), Seat("Bob", LoggingDecider(bob.make(), log))), random) }
	game.playToEnd()
	log.finish(game, resultLines(game))
	// The same lines as the log file's, every move included.
	val words = LogLines(game)
	game.log.indices.mapNotNull(words::lineAt).forEach { println(symbols.render(it)) }
	printScores(game, colors)
}

private fun printScores(game: Game, colors: NameColors) {
	println()
	resultLines(game, colors).forEach(::println)
	waitForEnter()
}

/** Keeps the window open when the game was started by double-clicking the .bat file. */
private fun waitForEnter() {
	print("\nPress Enter to exit.")
	System.out.flush()
	readlnOrNull() // null if input has ended (piped input), which is fine: nothing to wait for
}
