package dominion.bots

import dominion.game.Action
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cli.chooseExtraPiles
import dominion.game.Answer
import dominion.game.CardChoice
import dominion.game.Card
import dominion.game.Decider
import dominion.game.Game
import dominion.game.Player
import dominion.game.Purpose
import dominion.game.Seat
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Watches a bot without changing what it does: at the start of each Buy phase, counts the Action
 * cards still in hand when it has no Actions left. Those are Actions the bot drew but couldn't
 * play ("terminal collision"); with Actions left, it kept them on purpose (Forager with nothing
 * to trash, Crown for a Treasure).
 * A card stranded again at its next Buy phase counts once: Haunted Woods puts a player's hand
 * back on their deck whenever they buy a card, so one stranded card would otherwise count every turn.
 */
private class Watcher(private val bot: Decider) : Decider by bot {
	var turns = 0
	var turnsWithStrandedActions = 0
	var strandedActions = 0
	private var lastTurn = -1
	private var strandedLastTime = emptySet<Card>()

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> {
		if (choice.purpose == Purpose.BUY && game.turnNumber != lastTurn) {
			lastTurn = game.turnNumber
			val outOfActions = game.currentTurn?.actions == 0
			val strandedNow = if (outOfActions) player.hand.filter { it.def is Action }.toSet() else emptySet()
			val stranded = (strandedNow - strandedLastTime).size
			strandedLastTime = strandedNow
			turns += 1
			strandedActions += stranded
			if (stranded > 0) turnsWithStrandedActions += 1
		}
		return bot.chooseCards(game, player, choice)
	}
}

class BotHealthTest {
	@Test
	fun `bots rarely draw Actions they can't play`() = runBlocking {
		for ((name, make) in listOf("HeuristicBot" to { HeuristicBot() }, "Big Money" to { BigMoneyBot() })) {
			val watchers = mutableListOf<Watcher>()
			var actionsOwned = 0
			var cardsOwned = 0
			for (seed in 1..50) {
				val random = Random(seed)
				val kingdom = CURRENT_KINGDOM_CARDS.shuffled(random).take(10)
				val pair = List(2) { Watcher(make()) }
				watchers += pair
				val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, random)
				val game = Game(listOf(Seat("A", pair[0]), Seat("B", pair[1])), kingdom, random, extraPiles = extraPiles)
				game.playToEnd(turnLimit = 300)
				for (player in game.players) {
					val cards = game.cardsOf(player)
					actionsOwned += cards.count { it.def is Action }
					cardsOwned += cards.size
				}
			}
			val turns = watchers.sumOf { it.turns }
			val stuck = watchers.sumOf { it.turnsWithStrandedActions }
			val report = "$name: Actions stranded on ${100 * stuck / turns}% of turns " +
				"(${"%.2f".format(watchers.sumOf { it.strandedActions }.toDouble() / turns)} per turn); " +
				"final decks ${100 * actionsOwned / cardsOwned}% Actions"
			println(report)
			// HeuristicBot stranded Actions on 26% of turns when it bought two of every Action.
			assertTrue(100 * stuck / turns < 10, report)
		}
	}
}
