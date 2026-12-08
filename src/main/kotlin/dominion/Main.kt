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
import kotlinx.coroutines.runBlocking
import kotlin.random.Random

private const val USAGE = """
Usage:
  dominion                          play against the bot on a random kingdom
  dominion --cards witch, moat      include these cards; the rest of the 10 are random
  dominion --seed 1234              replay a kingdom and shuffle (works with --cards too)
  dominion --bot balanced           choose the bot you play against: big (the default) or balanced
  dominion demo                     watch two bots play (takes --cards, --seed and --bot too)
  dominion demo --bot big balanced  Alice is Big Money, Bob is balanced (the default for demo)
  dominion --preview                random cards can also be preview cards
  dominion -x BaseSet Intrigue      random cards only from these expansions (see below)
  dominion --colonies               play with Platinum and Colony (--no-colonies: without)
  dominion --symbols emoji          show $ as a coin after the number (+3🪙), Potions as 🧪 (plain: $)
  dominion --colors                 color card names by type (Treasure gold, Victory green, Curse purple,
                                    Reaction blue, Reserve tan, Duration orange, Action gray)

Card names ignore case and spaces, and the start of a name is enough: --cards throne, council.
Random cards come from Base Set, Intrigue, Seaside, Prosperity, Alchemy and Cornucopia & Guilds (the
cards we have so far). The 1st-edition cards (Base set's six, Coppersmith, Great Hall, Saboteur, Scout,
Secret Chamber, Tribute, Seaside's eight, Prosperity's nine) are only used if you name them. Preview
cards (Distant Lands, Snowy Village, Border Village, Band of Misfits, Tunnel) are used if you name them,
or at random with --preview.

Whether to play with Platinum and Colony is random, more likely the more Prosperity cards are in
the kingdom (never with none), unless --colonies or --no-colonies says.

--expansions (or -x) takes any of BaseSet, Intrigue, Seaside, Prosperity, Alchemy, CornucopiaGuilds
and Preview, and random cards come only from the ones named. Without it, they come from all but Preview.

Bots: big buys money, Victory cards near the end, and the odd Smithy or Witch.
      balanced buys money and a mix of Actions, with villages to play them."""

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
	val help: Boolean,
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
)

fun main(args: Array<String>) = runBlocking {
	val options = try {
		parseArgs(args)
	} catch (e: IllegalArgumentException) {
		println(e.message)
		println(USAGE)
		return@runBlocking // plain `return` would mean returning from main, which a lambda can't do
	}
	// Emoji need UTF-8, which Java uses for output only if the console's code page already is (the
	// start script sees to that): when the output goes elsewhere (a pipe, `gradlew run`), it doesn't.
	if (options.symbols == Symbols.EMOJI) System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, Charsets.UTF_8))
	val seed = options.seed ?: Random.nextInt(1_000_000)
	val random = Random(seed) // picks the random kingdom cards, then shuffles: so a seed replays both
	if (options.help) {
		println(USAGE)
		return@runBlocking
	}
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
		watchBots(seed, setup, random, alice, bob, options.symbols, options.colors)
	} else {
		playAgainstBot(seed, setup, random, options.bots.firstOrNull() ?: BotKind.BIG, options.symbols, options.colors)
	}
}

private fun parseArgs(args: Array<String>): Options {
	var demo = false
	var help = false
	var seed: Int? = null
	val cardWords = mutableListOf<String>()
	val bots = mutableListOf<BotKind>()
	val expansionWords = mutableListOf<String>()
	var preview = false
	var colonies: Boolean? = null
	var symbols = Symbols.PLAIN
	var colors = NameColors.OFF
	var i = 0
	while (i < args.size) {
		when (val arg = args[i]) {
			"demo" -> demo = true
			"--help", "-h" -> help = true
			"--preview" -> preview = true
			"--colonies" -> colonies = true
			"--no-colonies" -> colonies = false
			"--symbols" -> symbols = Symbols.named(args.getOrNull(++i))
			"--colors" -> colors = NameColors.ON
			// Like --cards, but the names stop at the next option, which starts with "-".
			"--expansions", "-x" -> {
				val before = expansionWords.size
				while (i + 1 < args.size && !args[i + 1].startsWith("-")) expansionWords += args[++i]
				if (expansionWords.size == before) throw IllegalArgumentException("--expansions needs names: BaseSet, Intrigue, Seaside, Prosperity, Alchemy, CornucopiaGuilds or Preview.")
			}
			"--seed" -> seed = args.getOrNull(++i)?.toIntOrNull() ?: throw IllegalArgumentException("--seed needs a number.")
			// Everything up to the next --option is card names: PowerShell splits `witch,moat` into two arguments.
			"--cards" -> while (i + 1 < args.size && !args[i + 1].startsWith("--")) cardWords += args[++i]
			"--bot" -> {
				val before = bots.size
				while (i + 1 < args.size && !args[i + 1].startsWith("--")) bots += BotKind.named(args[++i])
				if (bots.size == before) throw IllegalArgumentException("--bot needs a name: big or balanced.")
			}
			else -> throw IllegalArgumentException("Unknown option \"$arg\".")
		}
		i += 1
	}
	val cards = parseCardNames(cardWords.joinToString(" "), ALL_KINGDOM_CARDS)
	// Without --expansions, random cards come from the expansions in print (the default: all of them).
	val base = if (expansionWords.isEmpty()) CURRENT_KINGDOM_CARDS
		else parseExpansions(expansionWords.joinToString(" "), EXPANSIONS)
	val pool = if (preview) (base + PREVIEW).distinct() else base
	return Options(demo, help, seed, cards, bots, pool, colonies, symbols, colors)
}

private suspend fun playAgainstBot(seed: Int, setup: Setup, random: Random, bot: BotKind, symbols: Symbols, colors: NameColors) {
	val console = ConsoleDecider(symbols = symbols, colors = colors)
	val game = setup.game(listOf(Seat("You", console), Seat("Bot", bot.make())), random)
	val you = game.players.first()

	println("Dominion: you against the ${bot.title} (seed $seed)")
	println(symbols.render(setup.describe(colors)))
	println("Commands you can type at any prompt: help, cards (what they do), supply, status, quit.")

	try {
		game.playToEnd()
	} catch (e: QuitGame) {
		println("\n${e.message}.")
		return
	}
	console.catchUp(game, you)
	printScores(game, colors)
}

/** Plays one game between two bots and prints what happened. */
private suspend fun watchBots(seed: Int, setup: Setup, random: Random, alice: BotKind, bob: BotKind, symbols: Symbols, colors: NameColors) {
	println("Alice (${alice.title}) against Bob (${bob.title}), seed $seed")
	println(symbols.render(setup.describe(colors)))
	val game = setup.game(listOf(Seat("Alice", alice.make()), Seat("Bob", bob.make())), random)
	game.playToEnd()
	val log = EventFormatter(game)
	collapseRepeats(game.events.mapNotNull(log::describe)).forEach { println(symbols.render(it)) }
	printScores(game, colors)
}

private fun printScores(game: Game, colors: NameColors) {
	println("\nGame over after ${game.turnNumber} turns.")
	for (player in game.players) {
		val cards = game.cardsOf(player)
		val tokens = if (player.vpTokens > 0) " (${player.vpTokens} from VP tokens)" else ""
		println("  ${player.name}: ${game.score(player)} VP$tokens")
		println("    ${cards.size} cards: ${grouped(game, cards, colors)}")
	}
	waitForEnter()
}

/** Keeps the window open when the game was started by double-clicking the .bat file. */
private fun waitForEnter() {
	print("\nPress Enter to exit.")
	System.out.flush()
	readlnOrNull() // null if input has ended (piped input), which is fine: nothing to wait for
}
