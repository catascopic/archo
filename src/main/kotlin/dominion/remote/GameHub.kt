package dominion.remote

import dominion.cli.GameLog
import dominion.cli.LoggingDecider
import dominion.cli.NameColors
import dominion.cli.resultLines
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/**
 * Hosts any number of games at once, over plain TCP, as [GameServer] hosts one (IDEAS.md, "Many
 * games on one server"). A client says hello with a name, and is sent the games there are
 * ([ServerMessage.Games], kept up to date while it chooses); then it creates one with its settings
 * ([ClientMessage.CreateGame]) or joins one ([ClientMessage.JoinGame]), and from there it's in
 * that game's [GameRoom], as with `dominion serve`. Each player's token starts with their game's
 * number, so a hello with a token goes straight back to it.
 *
 * The hub runs in a lane of its own, and each game in its room's: so the hub's list of games
 * needs no locks, and the games run side by side. Each game runs under a supervisor: one that
 * fails ends alone, its players told, and the rest go on. Each game is logged to a file in
 * [logDir], if there is one, as `serve` logs its game.
 *
 * How long a game lasts: one that hasn't started is dropped once no one is left in it (its
 * creator left). One that has is ended, and dropped, once everyone in it has been gone for
 * [abandonAfter]. One that's over leaves the list, but stays for [keepAfterOver], so a player who
 * lost the connection near the end can come back with their token for the result. At most
 * [maxGames] are being played or waiting for players at once: past that, creating one is refused.
 *
 * Games are saved in [saveDir], if there is one, as they're played ([SaveFile]), and the ones
 * saved there are brought back when the hub starts: each is played again from its replies up to
 * where it was, and its people come back with their tokens, as after a dropped connection. A game
 * the same settings no longer deal the same way (the server's cards changed since) can't be, nor
 * one that fails: its file is set aside. A game's file is deleted once it's over, or dropped or
 * ended as above; stopping the hub keeps it.
 *
 * [newGame] makes each game, from its setup, seats and random numbers: tests give one that fails.
 * A [Duration] is an amount of time, like Java's `java.time.Duration`; `30.minutes` makes one,
 * with an extension property on `Int` (from `kotlin.time.Duration.Companion`).
 */
class GameHub(
	private val listener: ServerSocket,
	private val logDir: Path? = null,
	/** Where to say what's going on: the host's console. */
	private val say: (String) -> Unit = ::println,
	private val newSeed: () -> Int = Random::nextInt,
	private val turnLimit: Int = 1000,
	private val newGame: (PreparedGame, List<Seat>, Random) -> Game = { prepared, seats, random -> prepared.game(seats, random) },
	private val maxGames: Int = 50,
	private val abandonAfter: Duration = 30.minutes,
	private val keepAfterOver: Duration = 10.minutes,
	private val saveDir: Path? = null,
) {
	private val lane = Dispatchers.Default.limitedParallelism(1, "game hub")

	private val door = Door(listener)

	/** The games, by number, in the order they were created. */
	private val games = linkedMapOf<Int, Hosted>()

	private var lastId = 0

	/** The connections choosing a game, which are sent the list whenever it changes. */
	private val choosing = mutableSetOf<Connection>()

	/** What the rooms say about themselves ([GameRoom]'s `changed`), from their lanes, for the hub's. */
	private val changes = Channel<Pair<Int, RoomState>>(Channel.UNLIMITED)

	/**
	 * Where the games run: [run]'s supervisor scope. `lateinit` lets it be set after the hub is made,
	 * as it can only be once [run] has started.
	 */
	private lateinit var scope: CoroutineScope

	/**
	 * Takes connections and hosts games until it's cancelled, which ends every game and connection.
	 * It never returns otherwise: its type, `Nothing`, says so, as for a function that always throws.
	 */
	suspend fun run(): Nothing = withContext(lane) {
		// In a `supervisorScope`, a coroutine that fails doesn't take the others with it, as it would
		// in a `coroutineScope`: so one game's failure stays its own.
		supervisorScope {
			scope = this
			bringBackSaved()
			launch { door.open(scope) { connection -> greet(connection) } }
			launch { for ((id, state) in changes) changed(id, state) }
			try {
				awaitCancellation()
			} finally {
				// The connections' coroutines can't end while they wait on a socket: closing them lets them.
				door.close()
			}
		}
	}

	/** Reads [connection]'s hello: a token goes to its game; a name chooses a game. */
	private suspend fun greet(connection: Connection) {
		val hello = connection.receiveHello() ?: return
		val token = hello.token
		if (token != null) {
			val hosted = gameOf(token)
			if (hosted == null) connection.send(noSuchToken)
			else hosted.room.talkTo(connection, hello)
		} else if (hello.name.isNullOrBlank()) {
			connection.send(ServerMessage.Error("Say a name, to create or join a game, or a token to come back to one"))
		} else if (hello.name.trim().length > MAX_NAME_LENGTH) {
			connection.send(ServerMessage.Error(nameTooLong))
		} else {
			choose(connection, hello)
		}
	}

	/**
	 * [connection] chooses a game, as [hello]'s name: it's sent the games, and can create one or
	 * join one, until it's in one. Refused (settings that can't make a game, a name taken there, a
	 * game that has started), it's told why, sent the games again, and chooses again: so a client
	 * can show its menu whenever it's sent the games and isn't waiting for an answer. A hello with a
	 * token takes them back to a game they left, as it does at the start of a connection.
	 */
	private suspend fun choose(connection: Connection, hello: ClientMessage.Hello) {
		choosing += connection
		try {
			connection.send(list())
			while (true) {
				val message = connection.receive() ?: return
				// Out of the list while it goes into a game, so it isn't sent the list just before it's seated.
				choosing -= connection
				var greeting = hello // what the room is told
				val hosted = when (message) {
					is ClientMessage.Hello -> gameOf(message.token.orEmpty()).also { game ->
						greeting = message
						if (game == null) connection.send(noSuchToken)
					}
					is ClientMessage.CreateGame -> create(connection, message.settings, hello.name.orEmpty())
					is ClientMessage.JoinGame -> games[message.game].also { game ->
						if (game == null) connection.send(ServerMessage.Error("There's no game ${message.game} here"))
					}
					else -> {
						connection.send(ServerMessage.Error("Create a game or join one first"))
						null
					}
				}
				if (hosted != null && hosted.room.talkTo(connection, greeting)) return
				// Refused, and told why. A game it just created that turned it away (its name is a bot's)
				// may have no one in it, so it would never be dropped as everyone left: it's dropped now.
				if (hosted != null && message is ClientMessage.CreateGame && hosted.room.abandoned()) hosted.end()
				choosing += connection
				connection.send(list())
			}
		} finally {
			choosing -= connection
		}
	}

	/** The game [token] is for: a token starts with its game's number. */
	private fun gameOf(token: String): Hosted? = games[token.substringBefore('.').toIntOrNull()]

	/** A new game with [settings], created by [by]; or null, if they can't make one, once [connection] has been told why. */
	private fun create(connection: Connection, settings: GameSettings, by: String): Hosted? {
		if (games.values.count { !it.state.over } >= maxGames) {
			connection.send(ServerMessage.Error("This server has as many games as it takes ($maxGames): join one, or try again later"))
			return null
		}
		val prepared = try {
			settings.prepare(newSeed)
		} catch (e: BadSettings) {
			connection.send(ServerMessage.Error(e.message ?: "Those settings can't make a game"))
			return null
		}
		val id = ++lastId
		// The header is written when the game starts, with the kingdom then dealt: a creator may have had another dealt.
		lateinit var hosted: Hosted
		val save = saveDir?.let { dir ->
			SaveFile(dir.resolve("game-$id.json"), { people ->
				val dealt = hosted.dealing.prepared
				SavedLine.Header(id, by, settings.copy(seed = dealt.seed), dealt.setup.describe(NameColors.OFF), people)
			}, say)
		}
		hosted = host(id, by, prepared, save, restored = null)
		say("Game $id created by $by. " + prepared.setup.describe(NameColors.OFF).lines().first())
		sendList()
		return hosted
	}

	/**
	 * Hosts game [id], created by [by], from [prepared]: its room, its log, and the coroutine that
	 * plays it. Saved to [save], if there's one; and [restored], if it's a saved game brought back.
	 */
	private fun host(id: Int, by: String, prepared: PreparedGame, save: SaveFile?, restored: SavedGame?): Hosted {
		val settings = prepared.settings
		val dealing = Dealing(prepared, newSeed)
		val bots = prepared.botSeats()
		val room = GameRoom(
			settings.players, bots,
			say = { say("Game $id: $it") },
			undone = { game, player, prompt -> games[id]?.log?.undone(game, "($player undid, back to: $prompt)") },
			cheats = settings.cheats,
			tokenPrefix = "$id.",
			changed = { state -> changes.trySend(id to state) },
			record = save,
			restored = restored,
			undoRule = settings.undo,
			// Only a new game's creator chooses its kingdom: one brought back has its people, and played already.
			dealing = dealing.takeIf { settings.reroll && restored == null },
		)
		val hosted = Hosted(id, by, dealing, room, bots.map { it.name }, save, restored != null)
		games[id] = hosted
		hosted.job = scope.launch { play(hosted) }
		return hosted
	}

	/** Starts [hosted]'s log, once its game starts and so its kingdom is known: its seed names the file. */
	private fun startLog(hosted: Hosted): GameLog? {
		val prepared = hosted.prepared
		val settings = prepared.settings
		val title = "Dominion: game ${hosted.id}, created by ${hosted.by} (seed ${prepared.seed}" +
			settings.setupWords().let { if (it.isEmpty()) ")" else ", with $it)" } + (if (settings.cheats) ", with cheats on" else "") +
			if (hosted.broughtBack) ", brought back from where it was saved" else ""
		return logDir?.let { GameLog.start(it, prepared.seed, listOf(title, prepared.setup.describe(NameColors.OFF))) }.also { hosted.log = it }
	}

	/** Brings back the games saved in [saveDir], if any: see [GameHub]. */
	private fun bringBackSaved() {
		val dir = saveDir?.takeIf { Files.isDirectory(it) } ?: return
		// `use` closes the stream of the folder's files once done, like Java's try-with-resources.
		val files = Files.list(dir).use { paths -> paths.filter { it.fileName.toString().matches(SAVE_FILE) }.toList() }
		for (path in files.sorted()) {
			val saved = try {
				SavedGame.read(path)
			} catch (e: Exception) {
				say("Can't bring back the game saved in $path: ${e.message}")
				SaveFile.setAside(path, "unreadable")
				continue
			}
			val header = saved.header
			val prepared = try {
				header.settings.prepare(newSeed)
			} catch (e: BadSettings) {
				null
			}
			if (prepared == null || prepared.setup.describe(NameColors.OFF) != header.setup) {
				say("Can't bring back game ${header.id}: its settings no longer deal the same game (the server's cards have changed).")
				SaveFile.setAside(path, "changed")
				continue
			}
			val save = SaveFile(path, { error("A game brought back has its header") }, say)
			host(header.id, header.by, prepared, save, saved)
			lastId = maxOf(lastId, header.id)
			say("Game ${header.id} is brought back, with ${saved.replies.size} replies, for ${header.people.joinToString { it.name }}.")
		}
	}

	/**
	 * Plays [hosted]'s game to its end, logging it to [log], keeps it for [keepAfterOver], and then
	 * drops it. Stopped (cancelled) before then, it's dropped at once.
	 */
	private suspend fun play(hosted: Hosted) {
		var finished = false
		var failed = false
		try {
			// Read when the game starts, not before: until then its creator may have another kingdom dealt (see [Dealing]).
			val game = hosted.room.run({ hosted.prepared.newRandom() }, { seats, random ->
				// Made on the first call, which is the start; an undo plays the game again, with the same log.
				val log = hosted.log ?: startLog(hosted)
				val logged = if (log == null) seats else seats.map { Seat(it.name, LoggingDecider(it.decider, log)) }
				newGame(hosted.prepared, logged, random)
			}, turnLimit)
			finished = true
			hosted.save?.delete()
			hosted.room.endedByName?.let { hosted.log?.note("\n$it ended the game.") }
			hosted.log?.finish(game, resultLines(game))
			say("Game ${hosted.id} is over.")
			delay(keepAfterOver)
		} catch (e: CancellationException) {
			if (hosted.abandoned) hosted.log?.note("\nThe game was ended: everyone had been gone for $abandonAfter.")
			throw e
		} catch (e: Exception) {
			// The room has told its players, and the host. Caught here, so the hub goes on.
			failed = true
			hosted.log?.note("\nThe game stopped: $e")
		} finally {
			// Its save file: set aside if it failed, gone if it's over or was ended, and kept if the hub is stopping.
			when {
				failed -> hosted.save?.setAside("failed")
				finished || hosted.ending -> hosted.save?.delete()
			}
			hosted.abandoning?.cancel()
			games.remove(hosted.id)
			sendList()
		}
	}

	/**
	 * [id]'s room has changed: the list is sent again, and a game no one is waiting in any more is
	 * dropped. A game being played that everyone has left is ended once they've been gone for
	 * [abandonAfter], unless someone comes back first.
	 */
	private fun changed(id: Int, state: RoomState) {
		val hosted = games[id] ?: return
		hosted.state = state
		if (!state.started && state.people.isEmpty()) {
			say("Game $id is dropped: everyone left before it started.")
			hosted.end()
			return
		}
		val everyoneGone = state.started && !state.over && state.connected == 0
		if (everyoneGone && hosted.abandoning == null) {
			hosted.abandoning = scope.launch {
				delay(abandonAfter)
				say("Game $id is ended: everyone has been gone for $abandonAfter.")
				hosted.abandoned = true
				hosted.end()
			}
		} else if (!everyoneGone) {
			hosted.abandoning?.cancel()
			hosted.abandoning = null
		}
		sendList()
	}

	/** The games to choose from: not those that are over, which are kept only for their players to come back to. */
	private fun list() = ServerMessage.Games(games.values.filter { !it.state.over }.map { it.summary() })

	/** Sends the games to every connection choosing one. */
	private fun sendList() {
		val list = list()
		for (connection in choosing) connection.send(list)
	}
}

private val noSuchToken = ServerMessage.Error("No game here has that token: it may be over", tokenRefused = true)

/** The name of a save file: `game-` and the game's number. */
private val SAVE_FILE = Regex("""game-\d+\.json""")

/**
 * A game on the hub: its number, its setup, its room, its bots' names, how the room was last, the
 * coroutine it's played in, and, while everyone in it is gone, the one that will end it.
 */
private class Hosted(
	val id: Int, val by: String, val dealing: Dealing, val room: GameRoom, val bots: List<String>, val save: SaveFile?,
	/** Whether it's a saved game brought back, said in its log. */
	val broughtBack: Boolean,
) {
	/** The setup it has now: before it starts, its creator can have another dealt ([Dealing]). */
	val prepared: PreparedGame get() = dealing.prepared

	/** Its log, started when the game does, once its kingdom is settled. */
	var log: GameLog? = null
	var state = RoomState(emptyList(), started = false, over = false)
	lateinit var job: Job
	var abandoning: Job? = null

	/** Whether it was ended because everyone had gone. */
	var abandoned = false

	/** Whether it's being ended for good (dropped, or abandoned), rather than stopped with the hub: then its save file goes. */
	var ending = false

	/** Ends the game for good: see [ending]. */
	fun end() {
		ending = true
		job.cancel()
	}

	fun summary() = GameSummary(
		id = id,
		kingdom = prepared.setup.kingdom.map { it.name },
		events = prepared.setup.events.map { it.name },
		landmarks = prepared.setup.landmarks.map { it.name },
		projects = prepared.setup.projects.map { it.name },
		people = state.people,
		seats = prepared.settings.players,
		bots = bots,
		started = state.started,
		cheats = prepared.settings.cheats,
		undo = prepared.settings.undo,
	)
}
