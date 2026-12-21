package dominion.cli

import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Player
import dominion.game.ScoreSource

/**
 * The text shown when a game ends: how long it took, a boxed announcement of who won, the scores
 * in two columns, then for each player where their VP came from and their deck. Plain text apart
 * from the card names, which are painted in [colors].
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
		add("  ${player.name.padEnd(nameWidth)}  ${score.toString().padStart(scoreWidth)} VP")
	}

	// Each player's score by source, then their deck.
	for (player in game.players) {
		val cards = game.cardsOf(player)
		val owner = if (player == viewer) "Your" else "${player.name}'s"
		add("")
		add("$owner score:")
		addAll(sourceLines(game.scoreSources(player), colors))
		add("")
		add("$owner deck (${cards.size} cards):")
		add("  ${grouped(game, cards, colors)}")
	}
}

/**
 * A player's VP by source, one line each: how many, what each is worth and what they come to,
 * lined up in columns ("Province   4 x  6 VP =  24 VP"), the biggest first. Card names are
 * painted in [colors].
 */
private fun sourceLines(sources: List<ScoreSource>, colors: NameColors): List<String> {
	if (sources.isEmpty()) return listOf("  (no VP)")
	val sorted = sources.sortedWith(compareByDescending<ScoreSource> { it.total }.thenBy { it.name })
	val nameWidth = sorted.maxOf { it.name.length }
	val countWidth = sorted.maxOf { it.count.toString().length }
	val eachWidth = sorted.maxOf { it.each.toString().length }
	val totalWidth = sorted.maxOf { it.total.toString().length }
	return sorted.map { source ->
		val padded = source.name.padEnd(nameWidth)
		val name = if (source.card != null) colors.paint(source.card, padded) else padded
		"  $name  ${source.count.toString().padStart(countWidth)} x ${source.each.toString().padStart(eachWidth)} VP" +
			" = ${source.total.toString().padStart(totalWidth)} VP"
	}
}

/**
 * Who won: the highest score, and if that's tied, whoever took the fewest turns (extra turns
 * don't count: "Winning the Game" in the rules; nor do those in Fleet's extra round). Players still
 * tied share the win.
 */
internal fun winnersOf(game: Game): List<Player> {
	val turnsTaken = game.log.filterIsInstance<GameEvent.TurnStarted>()
		.filter { !it.extra && !it.inExtraRound }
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
