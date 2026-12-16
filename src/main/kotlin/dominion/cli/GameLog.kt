package dominion.cli

import dominion.game.AmountChoice
import dominion.game.Answer
import dominion.game.BuyChoice
import dominion.game.Cost
import dominion.game.PaymentChoice
import dominion.game.Purchase
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.CardDef
import dominion.game.Decider
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.OptionChoice
import dominion.game.Player
import dominion.game.YesNoChoice
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * A text file that a game's log is appended to as the game goes: the same lines the console
 * prints (public information only), in plain text, with a header and the result.
 *
 * Every write opens the file, appends and closes it, so what's been played is on disk even if the
 * program is stopped. If the file can't be written, the game goes on without a log: one warning
 * on the error stream, and no more writes.
 *
 * Nothing in the engine knows about this. [LoggingDecider] calls [catchUp] before each question,
 * and the console calls [finish] at the end, so the log is as current as the console is.
 *
 * An undo plays the game again from the start, as a new [Game]: the log keeps to the game it
 * started with until [undone] says the new one has caught up, so the replay isn't written twice.
 */
class GameLog private constructor(private val file: Path, private val viewerSeat: Int?) {
	private var formatter: EventFormatter? = null
	private var written = 0
	private var failed = false

	/** The game being logged: the first one [catchUp] is given, and after an undo, the one [undone] is. */
	private var game: Game? = null

	/** Where the log is being written. */
	val path: Path get() = file

	/** Writes the events that have happened since the last call. Not for a game being replayed for an undo: see [undone]. */
	fun catchUp(game: Game) {
		if (this.game == null) this.game = game
		if (game !== this.game) return
		// `?.let { … }` runs the block only if the value isn't null: no viewer means everyone is named.
		val log = formatter ?: EventFormatter(game, viewerSeat?.let { game.players[it].id }).also { formatter = it }
		val lines = buildList {
			while (written < game.log.size) log.describe(game.log[written++])?.let(::add)
		}
		if (lines.isNotEmpty()) append(joinBonuses(lines).joinToString("\n", postfix = "\n"))
	}

	/**
	 * An undo has gone back to an earlier point, and [game], played again up to there, goes on from
	 * it: writes [note] (who undid, and back to what), and logs [game] from now on. What it has
	 * replayed is already written.
	 */
	fun undone(game: Game, note: String) {
		append("$note\n")
		this.game = game
		val log = EventFormatter(game, viewerSeat?.let { game.players[it].id })
		// Seen again from the start, since the formatter keeps track as it goes, without writing it.
		for (event in game.log) log.describe(event)
		formatter = log
		written = game.log.size
	}

	/** Writes [note] as it is: for a game that stopped without a result. */
	fun note(note: String) = append("$note\n")

	/** The last events, then [lines] (the result), and the log is complete. */
	fun finish(game: Game, lines: List<String>) {
		catchUp(game)
		append(lines.joinToString("\n", prefix = "\n", postfix = "\n"))
	}

	private fun append(text: String) {
		if (failed) return
		try {
			Files.writeString(file, text, Charsets.UTF_8, CREATE, APPEND)
		} catch (e: IOException) {
			failed = true
			System.err.println("Can't write the game log to $file (${e.message}). Playing on without it.")
		}
	}

	companion object {
		/**
		 * Starts a log in [directory] (made if it isn't there), in a file named for the time and
		 * [seed], beginning with [header]. [viewerSeat] is the seat of the person the log is written
		 * for ("You play Smithy"), or null for a game nobody is playing in.
		 */
		fun start(directory: Path, seed: Int, header: List<String>, viewerSeat: Int? = null): GameLog {
			val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"))
			val log = GameLog(directory.resolve("game_${stamp}_seed$seed.log"), viewerSeat)
			try {
				Files.createDirectories(directory)
			} catch (e: IOException) {
				log.failed = true
				System.err.println("Can't make the log folder $directory (${e.message}). Playing on without a log.")
			}
			log.append(header.joinToString("\n", postfix = "\n"))
			return log
		}
	}
}

/**
 * A [Decider] that has [log] catch up on the game before each question and then lets [inner]
 * answer it. Put around every player's decider, since all of them see the same game: whoever
 * is asked first brings the log up to date.
 */
class LoggingDecider(private val inner: Decider, private val log: GameLog) : Decider {
	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> {
		log.catchUp(game)
		return inner.chooseCards(game, player, choice)
	}

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> {
		log.catchUp(game)
		return inner.chooseOption(game, player, choice)
	}

	override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>> {
		log.catchUp(game)
		return inner.chooseOptions(game, player, choice, count)
	}

	override suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef> {
		log.catchUp(game)
		return inner.nameCard(game, player, choice)
	}

	override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>): Answer<List<Card>> {
		log.catchUp(game)
		return inner.orderCards(game, player, prompt, cards)
	}

	override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int?> {
		log.catchUp(game)
		return inner.chooseAmount(game, player, choice)
	}

	override suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice): Answer<Cost> {
		log.catchUp(game)
		return inner.choosePayment(game, player, choice)
	}

	// These have default bodies in Decider that ask another question; the inner decider may override them (bots do).
	override suspend fun confirm(game: Game, player: Player, choice: YesNoChoice): Answer<Boolean> {
		log.catchUp(game)
		return inner.confirm(game, player, choice)
	}

	override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> {
		log.catchUp(game)
		return inner.chooseBuy(game, player, choice)
	}
}
