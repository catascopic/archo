package dominion.remote

import dominion.game.Game
import dominion.game.PLAYER_COUNTS
import dominion.game.PlayerScope
import dominion.game.Seat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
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
		val random = newRandom()
		seats = seat(random)
		say("The game starts: " + seats.joinToString { it.name } + ".")
		var game = newGame(seats, random)
		this@GameRoom.game = game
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
			val undo = nextUndo(playing) ?: break
			// Stopping the game's coroutine ends it where it waits, for the player's reply.
			playing.cancelAndJoin()
			game = replayTo(undo.first, undo.second, newRandom, newGame)
			this@GameRoom.game = game
		}
		over = true
		report()
		for (remote in remotes) remote.decider.finish(game)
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
			// `select` waits for whichever comes first: the game's end, or an undo.
			val undo = select<Pair<Remote, Int>?> {
				playing.onAwait { null }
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
			PlayerScope(game, game.players[remote.seat]).choose(
				listOf("Start the game"),
				prompt = "Cheats are on: set up anything first, like 'give me Village' (or with -d, onto a deck), then Enter to start",
				inLog = false,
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
			val remote = remotes.firstOrNull { it.token == hello.token } ?: return refuse("No one in this game has that token")
			attach(remote, connection)
			return remote
		}
		val name = hello.name?.trim().orEmpty()
		return when {
			everyoneHere.isCompleted -> refuse(if (over) "The game is over" else "The game has started")
			name.isEmpty() -> refuse("Say a name to join, or a token to come back")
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
			remote.decider.ended(ended).forEach(connection::send)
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
			if (remotes.size == remoteSeats) everyoneHere.complete(Unit)
		} else {
			// What the decider sent that hasn't been passed on yet is dropped: the replay covers it.
			while (remote.outgoing.tryReceive().isSuccess) continue
			remote.decider.replay(game)
			waitingOn?.takeIf { it !== remote }?.let { other -> remote.outgoing.send(ServerMessage.Waiting(other.seat)) }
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
		val lobby = ServerMessage.Lobby(remotes.map { it.name } + bots.map { it.name }, waitingFor = remoteSeats - remotes.size)
		for (remote in remotes) remote.connection?.send(lobby)
		report()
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
				remote.decider = newDecider(remote)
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
	)

	/**
	 * [remote] asked to go back to [question]: refused, with the reason, unless they've answered it.
	 * Otherwise [play] does it, between whatever it's doing, since it stops the game's coroutine.
	 */
	private fun undo(remote: Remote, question: Int) {
		val reason = whyNotUndo(remote, question)
		if (reason != null) refuseUndo(remote, reason) else undos.trySend(remote to question)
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
	private fun refuseUndo(remote: Remote, reason: String) {
		val asking = if (game != null) remote.decider.asking else null
		remote.connection?.send(if (asking != null) ServerMessage.Rejected(asking, reason) else ServerMessage.Error(reason))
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
 * How a room is, for a server's list of games: the people in it, whether the game has started,
 * whether it's over, and how many of the people are connected now.
 */
internal data class RoomState(val people: List<String>, val started: Boolean, val over: Boolean, val connected: Int = people.size)
