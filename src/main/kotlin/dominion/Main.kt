package dominion

import dominion.bots.BigMoneyBot
import dominion.bots.SimpleBot
import dominion.card.CardDef
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cli.ConsoleDecider
import dominion.cli.EventFormatter
import dominion.cli.QuitGame
import dominion.cli.buildKingdom
import dominion.cli.parseCardNames
import dominion.cli.collapseRepeats
import dominion.cli.grouped
import dominion.game.Decider
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.random.Random

private const val USAGE = """
Usage:
  dominion                          play against the bot on a random kingdom
  dominion --cards witch, moat      include these cards; the rest of the 10 are random
  dominion --seed 1234              replay a kingdom and shuffle (works with --cards too)
  dominion --bot simple             choose the bot you play against: big (the default) or simple
  dominion demo                     watch two bots play (takes --cards, --seed and --bot too)
  dominion demo --bot big simple    Alice is Big Money, Bob is simple (the default for demo)

Card names ignore case and spaces, and the start of a name is enough: --cards throne, council.
Random cards come from Base Set and Intrigue. The 1st-edition cards (Feast, Coppersmith,
Great Hall, Saboteur, Scout, Secret Chamber, Tribute) are only used if you name them.

Bots: big buys money, Victory cards near the end, and the odd Smithy or Witch.
      simple buys money and a mix of Actions, with villages to play them."""

/** The bots that can be named with --bot. */
private enum class BotKind(val title: String, val make: () -> Decider) {
    BIG("Big Money bot", ::BigMoneyBot),
    SIMPLE("SimpleBot", { SimpleBot() });

    companion object {
        fun named(word: String): BotKind = entries.firstOrNull { it.name.equals(word, ignoreCase = true) }
            ?: throw IllegalArgumentException("No bot called \"$word\". Try big or simple.")
    }
}

/** What the command line asked for. */
private class Options(val demo: Boolean, val help: Boolean, val seed: Int?, val cards: List<CardDef>, val bots: List<BotKind>)

fun main(args: Array<String>) = runBlocking {
    val options = try {
        parseArgs(args)
    } catch (e: IllegalArgumentException) {
        println(e.message)
        println(USAGE)
        return@runBlocking // plain `return` would mean returning from main, which a lambda can't do
    }
    val seed = options.seed ?: Random.nextInt(1_000_000)
    when {
        options.help -> println(USAGE)
        options.demo -> {
            // No --bot: Big Money against simple. One name: that bot in both seats.
            val alice = options.bots.getOrElse(0) { BotKind.BIG }
            val bob = options.bots.getOrElse(1) { if (options.bots.isEmpty()) BotKind.SIMPLE else alice }
            watchBots(seed, options.cards, alice, bob)
        }
        else -> playAgainstBot(seed, options.cards, options.bots.firstOrNull() ?: BotKind.BIG)
    }
}

private fun parseArgs(args: Array<String>): Options {
    var demo = false
    var help = false
    var seed: Int? = null
    val cardWords = mutableListOf<String>()
    val bots = mutableListOf<BotKind>()
    var i = 0
    while (i < args.size) {
        when (val arg = args[i]) {
            "demo" -> demo = true
            "--help", "-h" -> help = true
            "--seed" -> seed = args.getOrNull(++i)?.toIntOrNull() ?: throw IllegalArgumentException("--seed needs a number.")
            // Everything up to the next --option is card names: PowerShell splits `witch,moat` into two arguments.
            "--cards" -> while (i + 1 < args.size && !args[i + 1].startsWith("--")) cardWords += args[++i]
            "--bot" -> {
                val before = bots.size
                while (i + 1 < args.size && !args[i + 1].startsWith("--")) bots += BotKind.named(args[++i])
                if (bots.size == before) throw IllegalArgumentException("--bot needs a name: big or simple.")
            }
            else -> throw IllegalArgumentException("Unknown option \"$arg\".")
        }
        i += 1
    }
    val cards = parseCardNames(cardWords.joinToString(" "), ALL_KINGDOM_CARDS)
    return Options(demo, help, seed, cards, bots)
}

private suspend fun playAgainstBot(seed: Int, chosen: List<CardDef>, bot: BotKind) {
    val random = Random(seed)
    val kingdom = buildKingdom(chosen, CURRENT_KINGDOM_CARDS, random)
    val console = ConsoleDecider()
    val game = Game(listOf(Seat("You", console), Seat("Bot", bot.make())), kingdom, random)
    val you = game.players.first()

    println("Dominion: you against the ${bot.title} (seed $seed)")
    println("Kingdom: " + kingdom.joinToString { "${it.name} \$${it.printedCost}" })
    println("Commands you can type at any prompt: help, cards (what they do), supply, status, quit.")

    try {
        game.playToEnd()
    } catch (e: QuitGame) {
        println("\n${e.message}.")
        return
    }
    console.catchUp(game, you)
    printScores(game)
}

/** Plays one game between two bots and prints what happened. */
private suspend fun watchBots(seed: Int, chosen: List<CardDef>, alice: BotKind, bob: BotKind) {
    val random = Random(seed)
    val kingdom = buildKingdom(chosen, CURRENT_KINGDOM_CARDS, random)
    println("Alice (${alice.title}) against Bob (${bob.title}), seed $seed")
    println("Kingdom: " + kingdom.joinToString { "${it.name} \$${it.printedCost}" })
    val game = Game(listOf(Seat("Alice", alice.make()), Seat("Bob", bob.make())), kingdom, random)
    game.playToEnd()
    val log = EventFormatter(game)
    collapseRepeats(game.events.mapNotNull(log::describe)).forEach(::println)
    printScores(game)
}

private fun printScores(game: Game) {
    println("\nGame over after ${game.turnNumber} turns.")
    for (player in game.players) {
        val cards = game.cardsOf(player)
        println("  ${player.name}: ${game.score(player)} VP")
        println("    ${cards.size} cards: ${grouped(game, cards)}")
    }
    waitForEnter()
}

/** Keeps the window open when the game was started by double-clicking the .bat file. */
private fun waitForEnter() {
    print("\nPress Enter to exit.")
    System.out.flush()
    readlnOrNull() // null if input has ended (piped input), which is fine: nothing to wait for
}
