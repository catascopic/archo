package dominion.cli

import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Player

/**
 * The text shown when a game ends: how long it took, a boxed announcement of who won, the scores
 * in two columns, then each player's deck. Plain text apart from the card names, which are
 * painted in [colors].
 *
 * [viewer], if given, is the player reading it, who is told "You win!" rather than "You wins!".
 */
internal fun resultLines(game: Game, colors: NameColors = NameColors.OFF, viewer: Player? = null): List<String> = buildList {
	add("Game over after ${game.turnNumber} turns.")
	add("")
	addAll(boxed(announcement(winnersOf(game), viewer)))
	add("")

	val scores = game.players.map { it to game.score(it) }
	val nameWidth = game.players.maxOf { it.name.length }
	val scoreWidth = scores.maxOf { it.second.toString().length }
	for ((player, score) in scores) {
		val fromLandmarks = game.scoreFromLandmarks(player)
		val parts = listOfNotNull(
			"${player.vpTokens} from VP tokens".takeIf { player.vpTokens > 0 },
			"$fromLandmarks from Landmarks".takeIf { game.landmarks.isNotEmpty() && fromLandmarks != 0 },
		)
		val breakdown = if (parts.isEmpty()) "" else "  (${parts.joinToString()})"
		add("  ${player.name.padEnd(nameWidth)}  ${score.toString().padStart(scoreWidth)} VP$breakdown")
	}

	for (player in game.players) {
		val cards = game.cardsOf(player)
		add("")
		val owner = if (player == viewer) "Your" else "${player.name}'s"
		add("$owner deck (${cards.size} cards):")
		add("  ${grouped(game, cards, colors)}")
	}
}

/**
 * Who won: the highest score, and if that's tied, whoever took the fewest turns (extra turns
 * don't count: "Winning the Game" in the rules). Players still tied share the win.
 */
internal fun winnersOf(game: Game): List<Player> {
	val turnsTaken = game.log.filterIsInstance<GameEvent.TurnStarted>()
		.filter { !it.extra }
		.groupingBy { it.player }
		.eachCount()
	val best = game.players.maxOf { game.score(it) }
	val tied = game.players.filter { game.score(it) == best }
	val fewest = tied.minOf { turnsTaken[it.id] ?: 0 }
	return tied.filter { (turnsTaken[it.id] ?: 0) == fewest }
}

private fun announcement(winners: List<Player>, viewer: Player?): String {
	fun name(player: Player) = if (player == viewer) "You" else player.name
	return when {
		winners.size == 1 && winners[0] == viewer -> "You win!"
		winners.size == 1 -> "${winners[0].name} wins!"
		else -> winners.joinToString(", ", transform = ::name).let { "It's a tie: $it" }
	}
}

/** [text] centered in a box of ASCII characters, with a little room each side. */
private fun boxed(text: String): List<String> {
	val inner = text.length + 6
	val edge = "+" + "-".repeat(inner) + "+"
	return listOf(edge, "|" + text.padStart((inner + text.length) / 2).padEnd(inner) + "|", edge)
}
