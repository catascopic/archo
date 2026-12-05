package dominion

import dominion.bots.SimpleBot
import dominion.cards.BASE_SET
import dominion.cards.INTRIGUE
import dominion.cards.Cellar
import dominion.cards.Market
import dominion.cards.Merchant
import dominion.cards.Militia
import dominion.cards.Moat
import dominion.cards.Remodel
import dominion.cards.Smithy
import dominion.cards.ThroneRoom
import dominion.cards.Village
import dominion.cards.Witch
import dominion.cli.ConsoleDecider
import dominion.cli.EventFormatter
import dominion.cli.QuitGame
import dominion.cli.collapseRepeats
import dominion.cli.grouped
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.random.Random

/**
 * `dominion`              play against the bot on a random kingdom from Base Set and Intrigue
 * `dominion --seed 1234`  replay a particular kingdom and shuffle
 * `dominion demo`         watch two bots play
 */
fun main(args: Array<String>) = runBlocking {
    if ("demo" in args) {
        watchBots()
    } else {
        val seed = args.indexOf("--seed").takeIf { it >= 0 }?.let { args.getOrNull(it + 1)?.toIntOrNull() }
        playAgainstBot(seed ?: Random.nextInt(1_000_000))
    }
}

private suspend fun playAgainstBot(seed: Int) {
    val random = Random(seed)
    val kingdom = (BASE_SET + INTRIGUE).shuffled(random).take(10).sortedWith(compareBy({ it.printedCost }, { it.name }))
    val console = ConsoleDecider()
    val game = Game(listOf(Seat("You", console), Seat("Bot", SimpleBot())), kingdom, random)
    val you = game.players.first()

    println("Dominion: you against SimpleBot (seed $seed)")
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
private suspend fun watchBots() {
    val game = Game(
        seats = listOf(Seat("Alice", SimpleBot()), Seat("Bob", SimpleBot())),
        kingdom = listOf(Cellar, Moat, Merchant, Village, Militia, Remodel, Smithy, ThroneRoom, Market, Witch),
        random = Random(42),
    )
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
