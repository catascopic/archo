package dominion.remote

import dominion.game.Game
import dominion.game.PLAYER_COUNTS
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.PlayerScope
import dominion.game.Seat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * One game for players who connect from elsewhere. The server that takes the connections hands
 * each one here once it has said hello ([talkTo]): [remoteSeats] players say a name, and once
 * they're all here, they're seated with the [bots] in a random order and the game is played. A
 * player whose connection drops can come back with the token they were given, and the game, which
 * was simply waiting, carries on.
 *
 * A player can undo ([ClientMessage.Undo]): go back to a question they answered, and answer it
 * again, also while the game waits for someone else. The game is played again from the start, with
 * the same seed and setup, answering from everyone's replies from before the one undone, without
 * sending anything; the bots decide as they did. Everyone is told ([ServerMessage.Undone]), and
 * then [undone], with the game as it is now, the player's name and the question's prompt (for the
 * log). Undoing takes back the other people's moves since then too: it's for friends playing
 * together, who can say why.
 *
 * Unless [undoRule] is free, enough of the other people have to allow an undo first: they're
 * asked ([ServerMessage.UndoRequest]), while the game goes on, and it's decided as soon as it can
 * be: done once enough allow it, refused ([ServerMessage.UndoRefused]) once too many refuse for
 * it to pass, or once [undoTimeout] has gone by. People who aren't connected can't say, until they
 * come back. One request at a time: see [UndoRequest].
 *
 * A game can be saved as it goes ([record]: who plays, each reply, each undo), and a saved game
 * brought back ([restored]): its people are in the room from the start, with their tokens but no
 * connections, and the game is played again from their replies up to where it was, as for an
 * undo, waiting for them to come back.
 *
 * Everything here runs one thing at a time, in the room's own [lane], so the room needs no locks,
 * while other rooms run beside it: [run] and [talkTo] move onto the lane, wherever they're called
 * from. A game that fails ends, telling its players, and [run] throws. `internal`: the class can be used anywhere in this module (the program and its tests),
 * but not outside it, a little like Java's package-private, but for the whole module. It has to be,
 * since [talkTo] takes a [Connection], which is internal too.
 */
internal class GameRoom(
	private val remoteSeats: Int,
	private val bots: List<Seat>,
	/** Where to say who comes and goes: the host's console. */
	private val say: (String) -> Unit = ::println,
	/** Runs when an undo has gone back to a question ([ClientMessage.Undo]): with the game now, who undid, and the question's prompt. */
	private val undone: (game: Game, player: String, prompt: String) -> Unit = { _, _, _ -> },
	/** Whether players may cheat, for testing ([ClientMessage.Give]): everyone is told so in the welcome. */
	private val cheats: Boolean = false,
	/** What each player's token starts with: on a server with several games, which game it's for. */
	private val tokenPrefix: String = "",
	/** Runs, in the room's lane, whenever who's here changes, the game starts, or it ends: for a server's list of games. */
	private val changed: (RoomState) -> Unit = {},
	/** Where the game is saved as it goes, if it is. */
	private val record: GameRecord? = null,
	/** A saved game to bring back, which has the people: then no one joins. */
	private val restored: SavedGame? = null,
	/** Who has to allow an undo. */
	private val undoRule: UndoRule = UndoRule.FREE,
	/** How long an undo request waits to be decided, before it's refused. */
	private val undoTimeout: Duration = 30.seconds,
	/**
	 * If there is one, the first player to join, the creator, chooses the kingdom, from when they
	 * join: they send [ClientMessage.Start] to play what's dealt, or [ClientMessage.Reroll] for
	 * another, while others join. The game starts once the kingdom is settled and everyone is here,
	 * whichever comes last. The lobby shows the kingdom. Without it, the game starts as soon as it's full.
	 */
	private val dealing: Dealing? = null,
) {
	init {
		require(remoteSeats >= 1) { "A server needs a player to connect" }
		require(remoteSeats + bots.size in PLAYER_COUNTS) { "Dominion is for 2 to 6 players" }
	}

	/**
	 * Where everything in the room runs: one coroutine at a time, on the threads of
	 * `Dispatchers.Default`, which all the rooms share (as many as the machine has cores). It's like
	 * a single-thread executor in Java, but without a thread of its own: it borrows the shared ones,
	 * not always the same one, and coroutines make sure each step sees what the step before it did.
	 * Reading and writing sockets, which hold up a thread while they wait, move off it, onto
	 * `Dispatchers.IO`, and back.
	 */
	private val lane = Dispatchers.Default.limitedParallelism(1, "game room")

	/** The players who've said hello, in the order they did. */
	private val remotes = mutableListOf<Remote>()

	/**
	 * Completed when the last player arrives. A `CompletableDeferred` is a value one coroutine
	 * waits for (`await`) and another supplies (`complete`).
	 */
	private val everyoneHere = CompletableDeferred<Unit>()

	// A second `init`: the blocks and the properties' initial values run in the order they're
	// written, so this one, after [remotes] and [everyoneHere], can use them.
	init {
		if (restored != null) {
			require(restored.header.people.size == remoteSeats) { "The saved game has ${restored.header.people.size} people, not $remoteSeats" }
			restored.header.people.forEach { remotes += Remote(it.name, it.token) }
			everyoneHere.complete(Unit)
		}
	}

	/** Whether the creator has settled on the kingdom dealt ([ClientMessage.Start]), in a game whose kingdom is chosen. */
	private var kingdomSettled = false

	/** The game, once it has started. */
	private var game: Game? = null

	/** Who the game last waited for, so a player who comes back can be told. */
	private var waitingOn: Remote? = null

	private var over = false

	/** The game, once it's over and everyone has been sent the result: not if it failed. */
	private var result: Game? = null

	/** Who sits where, once the game has started: the remote players' seats have their deciders. */
	private var seats: List<Seat> = emptyList()

	/** The bots' seats, once the game has started: told to each player in the welcome. */
	private var botSeats: List<Int> = emptyList()

	/** The questions players have asked to go back to, in the order asked, for the game to do: see [play]. */
	private val undos = Channel<Pair<Remote, Int>>(Channel.UNLIMITED)

	/**
	 * The timeline being played: 0 at first, and one more with each undo, which plays the game
	 * again. Its deciders are told, so they can drop replies to questions from an earlier one.
	 */
	private var timeline = 0

	/** Numbers every reply taken in the game being played, everyone's: shared by its deciders. */
	private var order = ReplyOrder()

	/** Completed when the game's one person ends it ([end]), who's [endedBy]. */
	private val ending = CompletableDeferred<Unit>()
	private var endedBy: Remote? = null

	/** Who ended the game before its end, if anyone did ([ClientMessage.Abandon]): for the log, once [run] has returned. */
	val endedByName: String? get() = endedBy?.name

	/** The undo waiting for the others to allow it, if one is. */
	private var request: UndoRequest? = null

	/** How many undo requests there have been: each one's number. */
	private var requests = 0

	/** Where [play] runs, for what it starts that has to end with it: an undo request's time limit. */
	private var playScope: CoroutineScope? = null

	/**
	 * Waits for the players, plays the game, and returns it once it's over and everyone has been
	 * sent the result. [newRandom] makes the random numbers the game is played with, which first
	 * seat the players; [newGame] makes the game from the seats in order, with what's left of them.
	 * An undo plays the game again from the start, so [newRandom] must give the same numbers each
	 * time: a `Random` made from the game's seed, say. If the game fails, the players are told,
	 * and this throws what it failed with.
	 */
	suspend fun run(newRandom: () -> Random, newGame: (List<Seat>, Random) -> Game, turnLimit: Int = 1000): Game = withContext(lane) {
		try {
			// `coroutineScope` returns only once every coroutine launched inside it has finished: so
			// once everything sent to the players has been passed on to their connections.
			coroutineScope { play(newRandom, newGame, turnLimit) }
		} catch (e: Exception) {
			// A coroutine that's stopped from outside (cancelled) throws a `CancellationException`
			// where it waits: that's not the game failing.
			if (e !is CancellationException) failed(e)
			throw e
		}
	}

	/** The game has stopped with [e], which is a bug: the host is told, and the players, whose connections are closed once they've been told. */
	private fun failed(e: Exception) {
		over = true
		say("The game stopped: $e")
		val error = ServerMessage.Error("The game has stopped: something went wrong on the server ($e)")
		for (remote in remotes) remote.connection?.run {
			// `run` calls the block with the connection as `this`, if there is one (`?.`).
			send(error)
			close()
		}
		report()
	}

	/** Whether no one is in the room, and the game hasn't started: so no one will start it. */
	suspend fun abandoned(): Boolean = withContext(lane) { !everyoneHere.isCompleted && remotes.isEmpty() }

	/** Tells [changed] how the room is now. */
	private fun report() = changed(
		RoomState(remotes.map { it.name }, started = everyoneHere.isCompleted, over = over, connected = remotes.count { it.connection != null }),
	)

	/**
	 * Plays the game to its end, in a coroutine of its own, so that an undo can stop it, wherever it
	 * is, and start it again from the beginning: see [replayTo].
	 */
	private suspend fun CoroutineScope.play(newRandom: () -> Random, newGame: (List<Seat>, Random) -> Game, turnLimit: Int): Game {
		everyoneHere.await()
		report()
		if (restored == null) record?.started(remotes.map { SavedPerson(it.name, it.token) })
		val random = newRandom()
		seats = seat(random)
		say("The game starts: " + seats.joinToString { it.name } + ".")
		var game = newGame(seats, random)
		this@GameRoom.game = game
		playScope = this
		val pumps = remotes.map { remote -> launch { pump(remote) } }
		for (remote in remotes) remote.decider.start(game)
		while (true) {
			val now = game
			// `async` starts a coroutine that gives a value (a `Deferred`), here once the game is over.
			// Started `UNDISPATCHED`, it runs here and now until it first waits, rather than once this
			// coroutine does: so a replay has given every reply again, and the deciders know them,
			// before the next undo is checked against them.
			val playing = async(start = CoroutineStart.UNDISPATCHED) {
				// Every game played here starts from the beginning, a replay too, so it's asked again then.
				if (cheats) setUpWithCheats(now)
				now.playToEnd(turnLimit)
			}
			val undo = nextUndo(playing)
			if (undo == null) {
				// Over, or ended by its player: then the game stops where it waits for them.
				if (endedBy != null) playing.cancelAndJoin()
				break
			}
			// Stopping the game's coroutine ends it where it waits, for the player's reply.
			playing.cancelAndJoin()
			game = replayTo(undo.first, undo.second, newRandom, newGame)
			this@GameRoom.game = game
		}
		over = true
		// An undo still being decided goes with the game: there's nothing left to undo.
		request?.timeLimit?.cancel()
		request = null
		report()
		val endedBy = endedBy?.seat
		for (remote in remotes) remote.decider.finish(game, endedBy)
		result = game
		// Closing a channel ends the `for` loop reading it once what's in it has been read.
		for (remote in remotes) remote.outgoing.close()
		pumps.joinAll()
		return game
	}

	/**
	 * The next undo asked for that can be done, or null once the game being [playing] is over. Each
	 * was checked when it came ([undo]), and is checked again now, against the game as it is: an
	 * undo just done can have taken back the question another goes back to.
	 */
	private suspend fun nextUndo(playing: Deferred<*>): Pair<Remote, Int>? {
		while (true) {
			// `select` waits for whichever comes first: the game's end, its player ending it, or an undo.
			val undo = select<Pair<Remote, Int>?> {
				playing.onAwait { null }
				ending.onAwait { null }
				undos.onReceive { it }
			} ?: return null
			// A destructuring declaration: a `Pair`'s two values, each in a name of its own.
			val (remote, question) = undo
			val reason = whyNotUndo(remote, question) ?: return undo
			refuseUndo(remote, reason)
		}
	}

	/**
	 * With cheats on, each person is asked, once the hands are dealt and before the first turn,
	 * whether to set anything up: a question with one option, at which they can `give` cards (into
	 * their opening hand, before any Action phase has gone by) until they go on. Bots aren't asked:
	 * they don't cheat. It's a question like any other, so an undo can go back to it.
	 */
	private suspend fun setUpWithCheats(game: Game) {
		for (remote in remotes.sortedBy { it.seat }) {
			val prompt = "Cheats are on: set up anything first, like 'give me Village' (or with -d, onto a deck), then Enter to start"
			PlayerScope(game, game.players[remote.seat]).choose(
				listOf("Start the game"), OptionChoice(prompt, listOf(Option("Start the game", "Start the game"))), inLog = false,
			)
		}
	}

	/**
	 * Takes [connection], which said [hello], into the room: as a new player, or one coming back.
	 * Then reads what it sends, passing replies on to its player's decider, until it ends, and gives
	 * true. If it's refused (with the reason, [ServerMessage.Error]), gives false at once, leaving
	 * the connection open, for the server to say what's next. The server that took the connection
	 * has checked the hello's protocol.
	 */
	suspend fun talkTo(connection: Connection, hello: ClientMessage.Hello): Boolean = withContext(lane) {
		// `return@withContext` returns from the lambda given to `withContext`, which is its value:
		// a plain `return` would mean the whole function, which a lambda can't do here.
		val remote = admit(connection, hello) ?: return@withContext false
		while (true) {
			val message = connection.receive() ?: break
			when {
				// A connection that's been replaced by a newer one is no longer listened to.
				remote.connection !== connection -> break
				message is ClientMessage.Undo -> undo(remote, message.question)
				message is ClientMessage.Abandon -> end(remote)
				message is ClientMessage.UndoVote -> vote(remote, message)
				message is ClientMessage.Reroll -> chooseKingdom(remote, connection) { reroll() }
				message is ClientMessage.Start -> chooseKingdom(remote, connection) { start() }
				message !is ClientMessage.Reply -> connection.send(ServerMessage.Error("You already have a place"))
				game == null -> connection.send(ServerMessage.Error("The game hasn't started"))
				else -> remote.incoming.send(message)
			}
		}
		closed(connection, remote)
		true
	}

	/** Gives [connection] a place in the game, or a place it had back, or refuses it, with a reason, and gives null. */
	private suspend fun admit(connection: Connection, hello: ClientMessage.Hello): Remote? {
		// A function declared inside another: it can use the outer one's parameters (`connection`).
		fun refuse(reason: String): Remote? {
			connection.send(ServerMessage.Error(reason))
			return null
		}
		if (hello.token != null) {
			val remote = remotes.firstOrNull { it.token == hello.token }
			if (remote == null) {
				connection.send(ServerMessage.Error("No one in this game has that token", tokenRefused = true))
				return null
			}
			attach(remote, connection)
			return remote
		}
		val name = hello.name?.trim().orEmpty()
		return when {
			everyoneHere.isCompleted -> refuse(if (over) "The game is over" else "The game has started")
			remotes.size >= remoteSeats -> refuse("The game is full: its creator is choosing the kingdom")
			name.isEmpty() -> refuse("Say a name to join, or a token to come back")
			name.length > MAX_NAME_LENGTH -> refuse(nameTooLong)
			(remotes.map { it.name } + bots.map { it.name }).any { it.equals(name, ignoreCase = true) } -> refuse("$name is taken")
			else -> Remote(name, token = tokenPrefix + UUID.randomUUID()).also { remote ->
				remotes += remote
				say("$name joined (${remotes.size} of $remoteSeats).")
				attach(remote, connection)
			}
		}
	}

	/**
	 * Makes [connection] [remote]'s, closing the one it replaces, if any, and brings it up to date.
	 * Once the game is over, it's sent the game and the result, and closed: the game is done with it.
	 */
	private suspend fun attach(remote: Remote, connection: Connection) {
		val ended = result
		if (ended != null) {
			connection.send(ServerMessage.Seated(remote.name, remote.token))
			remote.decider.ended(ended, endedBy?.seat).forEach(connection::send)
			connection.close()
			return
		}
		val old = remote.connection
		if (old != null) {
			old.close()
			say("${remote.name} reconnected.")
		} else if (game != null) {
			say("${remote.name} is back.")
		}
		remote.connection = connection
		connection.send(ServerMessage.Seated(remote.name, remote.token))
		val game = game
		if (game == null) {
			sendLobby()
			startIfReady()
		} else {
			// What the decider sent that hasn't been passed on yet is dropped: the replay covers it.
			while (remote.outgoing.tryReceive().isSuccess) continue
			remote.decider.replay(game)
			waitingOn?.takeIf { it !== remote }?.let { other -> remote.outgoing.send(ServerMessage.Waiting(other.seat)) }
			// An undo being decided: they can say now.
			request?.let { remote.outgoing.send(it.messageFor(remote)) }
			report()
		}
	}

	/** [connection] has ended. If it was still [remote]'s, they've left the game, or before it starts, the lobby. */
	private fun closed(connection: Connection, remote: Remote) {
		connection.close()
		if (remote.connection !== connection) return
		remote.connection = null
		if (!everyoneHere.isCompleted) {
			remotes -= remote
			say("${remote.name} left.")
			sendLobby()
		} else if (!over) {
			say("${remote.name} lost the connection. The game waits for them to come back.")
			report()
		}
	}

	private fun sendLobby() {
		val lobby = ServerMessage.Lobby(
			remotes.map { it.name } + bots.map { it.name }, waitingFor = remoteSeats - remotes.size,
			setup = dealing?.info(), creator = if (dealing == null) null else remotes.firstOrNull()?.name, settled = kingdomSettled,
		)
		for (remote in remotes) remote.connection?.send(lobby)
		report()
	}

	/**
	 * [remote] chose the kingdom ([ClientMessage.Reroll] or [ClientMessage.Start], which [choose]
	 * does): refused, with the reason, unless it's the creator of a game whose kingdom is chosen,
	 * before it has started.
	 */
	private fun chooseKingdom(remote: Remote, connection: Connection, choose: () -> String?) {
		val reason = when {
			dealing == null -> "The kingdom of this game isn't chosen: it starts when it's full"
			everyoneHere.isCompleted -> "The game has started"
			kingdomSettled -> "The kingdom is settled: the game starts once everyone is here"
			remote !== remotes.firstOrNull() -> "Only the game's creator, ${remotes.first().name}, chooses the kingdom"
			else -> choose()
		}
		if (reason != null) connection.send(ServerMessage.Error(reason))
	}

	/** Deals another kingdom, and shows it to everyone here; gives why not, if it can't. */
	private fun reroll(): String? {
		val checked = checkNotNull(dealing)
		checked.reroll()?.let { return it }
		say("The creator dealt another kingdom (seed ${checked.prepared.seed}).")
		sendLobby()
		return null
	}

	/** Settles on the kingdom dealt, which starts the game if everyone is here; else they're told, and it starts once they are. */
	private fun start(): String? {
		kingdomSettled = true
		if (!startIfReady()) sendLobby()
		return null
	}

	/** Starts the game if everyone is here and there's no kingdom still to be chosen: gives whether it does. */
	private fun startIfReady(): Boolean {
		val ready = remotes.size == remoteSeats && (dealing == null || kingdomSettled)
		if (ready) everyoneHere.complete(Unit)
		return ready
	}

	/** Puts everyone in a random order, and makes each remote player's decider, for their seat. */
	private fun seat(random: Random): List<Seat> {
		// `order[seat]` is who sits there: an index into the remote players, then the bots.
		val order = seatOrder(random)
		botSeats = order.indices.filter { seat -> order[seat] >= remotes.size }
		return order.mapIndexed { seat, who ->
			if (who < remotes.size) {
				val remote = remotes[who]
				remote.seat = seat
				// A game brought back is played again from the saved replies, as for an undo.
				remote.decider = newDecider(remote, restored?.repliesOf(who).orEmpty())
				Seat(remote.name, remote.decider)
			} else {
				bots[who - remotes.size]
			}
		}
	}

	private fun seatOrder(random: Random) = (0 until remotes.size + bots.size).shuffled(random)

	/**
	 * A decider for [remote]'s seat, in the game about to be played, which answers [replaying] first
	 * without asking: for [remote]'s own undo if [undoing], or someone else's if [rewound].
	 */
	private fun newDecider(
		remote: Remote, replaying: List<ClientMessage.Reply> = emptyList(), undoing: Boolean = false, rewound: Boolean = false,
	) = RemoteDecider(
		remote.seat, remote.outgoing, remote.incoming, beforeAsking = { game -> waitingFor(remote, game) },
		replaying = replaying, undoing = undoing, rewound = rewound, undone = { game, prompt -> undid(remote, game, prompt) },
		cheats = cheats, bots = botSeats, timeline = timeline, order = order,
		taken = { reply -> record?.taken(remotes.indexOf(remote), reply) }, undoRule = undoRule,
	)

	/**
	 * [remote] asked to go back to [question]: refused, with the reason, unless they've answered it.
	 * Otherwise [play] does it, between whatever it's doing, since it stops the game's coroutine;
	 * unless others have to allow it first ([undoRule]): then they're asked.
	 */
	private fun undo(remote: Remote, question: Int) {
		val reason = whyNotUndo(remote, question) ?: if (request != null) "Someone has already asked to undo: wait until that's decided" else null
		when {
			reason != null -> refuseUndo(remote, reason)
			undoRule.needed(remotes.size) <= 1 -> undos.trySend(remote to question)
			else -> ask(remote, question)
		}
	}

	/** Asks everyone else whether [remote] may go back to [question], telling [remote] too, and starts the time limit. */
	private fun ask(remote: Remote, question: Int) {
		val asked = UndoRequest(++requests, remote, question, undoRule.needed(remotes.size))
		request = asked
		say("${remote.name} asks to undo, back to turn ${asked.turn}.")
		for (each in remotes) each.outgoing.trySend(asked.messageFor(each))
		asked.timeLimit = playScope?.launch {
			delay(undoTimeout)
			if (request === asked) decide(asked, allowed = false)
		}
	}

	/** [remote] allows or refuses an undo: see [ClientMessage.UndoVote]. Decides it as soon as the votes do. */
	private fun vote(remote: Remote, vote: ClientMessage.UndoVote) {
		val asked = request?.takeIf { it.id == vote.request } ?: return
		if (remote === asked.by || remote in asked.allowed || remote in asked.refused) return
		if (vote.allow) asked.allowed += remote else asked.refused += remote
		when {
			asked.allowed.size >= asked.needed -> decide(asked, allowed = true)
			// Even if everyone who hasn't said allowed it, it wouldn't pass.
			remotes.size - asked.refused.size < asked.needed -> decide(asked, allowed = false)
		}
	}

	/** Undo request [asked] is decided: done, by [play] as any undo is, if [allowed]; otherwise everyone is told it's refused. */
	private fun decide(asked: UndoRequest, allowed: Boolean) {
		request = null
		asked.timeLimit?.cancel()
		if (allowed) {
			undos.trySend(asked.by to asked.question)
		} else {
			say("${asked.by.name}'s undo is refused" + if (asked.refused.isEmpty()) ": not enough allowed it in time." else ".")
			val refused = ServerMessage.UndoRefused(asked.id, asked.refused.map { it.seat })
			for (each in remotes) each.outgoing.trySend(refused)
		}
	}

	/** Why [remote] can't go back to [question] now, or null if they can. */
	private fun whyNotUndo(remote: Remote, question: Int): String? = when {
		game == null -> "The game hasn't started"
		over -> "The game is over"
		remote.decider.placeOf(question) == null -> "You haven't answered question $question, so there's nothing to go back to"
		else -> null
	}

	/**
	 * Tells [remote] their undo is refused, and why: for the question they're being asked, which
	 * still stands (a client that asked from it asks it again), or, between questions, as an error.
	 */
	/**
	 * [remote] ends the game for good ([ClientMessage.Abandon]): [play] stops it, between whatever it's
	 * doing, and sends everyone the game as it is. Refused, with the reason, as an undo is, unless
	 * they're the only person in it.
	 */
	private fun end(remote: Remote) {
		val reason = when {
			game == null -> "The game hasn't started"
			over || ending.isCompleted -> "The game is over"
			remotes.size > 1 -> "Only a game against bots can be ended: the others would be left with nothing. Quit to leave it, and come back with your token"
			else -> null
		}
		if (reason != null) return refuseUndo(remote, reason)
		say("${remote.name} ended the game.")
		endedBy = remote
		ending.complete(Unit)
	}

	private fun refuseUndo(remote: Remote, reason: String) {
		val asking = if (game != null) remote.decider.asking else null
		remote.connection?.send(if (asking != null) ServerMessage.Rejected(asking, markup(reason)) else ServerMessage.Error(markup(reason)))
	}

	/**
	 * Plays the game again from the start, up to [question], which [remote] answers again. Each
	 * person's decider replays their replies from before [remote]'s to [question], sending them
	 * nothing, and the bots decide as they did. The seating is done again with the same numbers, so
	 * they come out where they were. Gives the new game, waiting on [question] in its own time, once
	 * [play] starts it.
	 */
	private fun replayTo(remote: Remote, question: Int, newRandom: () -> Random, newGame: (List<Seat>, Random) -> Game): Game {
		val random = newRandom()
		seatOrder(random)
		val place = checkNotNull(remote.decider.placeOf(question)) { "Undo to question $question, which ${remote.name} didn't answer" }
		record?.undone(place)
		// A request made since this undo was allowed was for a question in the game before it: it lapses.
		request?.let { decide(it, allowed = false) }
		timeline++
		order = ReplyOrder()
		for (each in remotes) {
			val replies = each.decider.repliesBefore(place)
			each.decider = if (each === remote) newDecider(each, replies, undoing = true) else newDecider(each, replies, rewound = true)
		}
		seats = seats.mapIndexed { seat, old -> remotes.firstOrNull { it.seat == seat }?.let { Seat(it.name, it.decider) } ?: old }
		return newGame(seats, random)
	}

	/**
	 * [remote]'s undo is done: the game has been played again up to the question they went back to.
	 * Everyone else is told, then the host, and [undone].
	 */
	private suspend fun undid(remote: Remote, game: Game, prompt: String) {
		for (other in remotes) if (other !== remote) other.decider.undoneBy(game, remote.seat)
		say("${remote.name} undid, back to: $prompt")
		undone(game, remote.name, prompt)
	}

	/** [remote] is about to be asked something: everyone else is brought up to date, and told the game is waiting for them. */
	private suspend fun waitingFor(remote: Remote, game: Game) {
		waitingOn = remote
		for (other in remotes) if (other !== remote) other.decider.waitingFor(game, remote.seat)
	}

	/**
	 * Passes what [remote]'s decider sends on to their connection, dropping it while they have
	 * none: [RemoteDecider.replay] makes up for that when they come back.
	 */
	private suspend fun pump(remote: Remote) {
		for (message in remote.outgoing) remote.connection?.send(message)
		remote.connection?.close()
	}
}

/**
 * A player who plays from elsewhere: their name, the token that gives their place back, their
 * connection while they have one, and the channels to and from their decider.
 */
private class Remote(val name: String, val token: String) {
	var connection: Connection? = null

	/** Their seat, once the game has started. */
	var seat = -1
	val outgoing = Channel<ServerMessage>(Channel.UNLIMITED)
	val incoming = Channel<ClientMessage>(Channel.UNLIMITED)

	/**
	 * Made when the game starts, when their seat is known. `lateinit` lets a property that can't be
	 * null be set after the object is made: reading it before then throws.
	 */
	lateinit var decider: RemoteDecider
}

/**
 * An undo waiting for the others to allow it ([GameRoom]'s `undoRule`): its number, who asks, the
 * question they'd go back to, how many have to allow it (the one asking counts as allowing), who
 * has said what, and the coroutine that refuses it once its time is up.
 */
private class UndoRequest(val id: Int, val by: Remote, val question: Int, val needed: Int) {
	val allowed = mutableSetOf(by)
	val refused = mutableSetOf<Remote>()
	var timeLimit: Job? = null

	/** The turn it goes back to. */
	val turn = by.decider.turnOf(question) ?: 0

	/** What [to] is told of it: how much of their own it would take back, and how many more have to allow it. */
	fun messageFor(to: Remote): ServerMessage.UndoRequest {
		val place = checkNotNull(by.decider.placeOf(question)) { "An undo request for a question ${by.name} didn't answer" }
		return ServerMessage.UndoRequest(id, by.seat, turn, to.decider.repliesFrom(place), needed - allowed.size)
	}
}

/**
 * How a room is, for a server's list of games: the people in it, whether the game has started,
 * whether it's over, and how many of the people are connected now.
 */
internal data class RoomState(val people: List<String>, val started: Boolean, val over: Boolean, val connected: Int = people.size)
