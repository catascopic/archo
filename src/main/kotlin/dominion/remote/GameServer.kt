package dominion.remote

import dominion.game.Game
import dominion.game.PlayerScope
import dominion.game.Seat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import kotlin.random.Random

/**
 * Hosts one game for players who connect from elsewhere, over plain TCP: each message is one line
 * of JSON (see IDEAS.md, "Remote play: the protocol"). [remoteSeats] players connect on
 * [listener] and say hello with a name; once they're all here, they're seated with the [bots] in
 * a random order and the game is played. A player whose connection drops can come back with the
 * token they were given, and the game, which was simply waiting, carries on.
 *
 * In a game with one player and bots, the player can undo ([ClientMessage.Undo]): go back to a
 * question they answered, and answer it again. The game is played again from the start, with the
 * same seed and setup, answering from their replies up to that question, without sending them
 * anything; the bots decide as they did. Then [undone] is told, with the game as it is now, the
 * player's name and the question's prompt (for the log).
 *
 * Everything here runs in the coroutine that calls [run], one thing at a time, so the players and
 * connections need no locks: only reading and writing sockets, which hold up their thread while
 * they wait, are moved onto threads for that (`Dispatchers.IO`). So call [run] from a coroutine on
 * a single thread, as `runBlocking` gives.
 */
class GameServer(
	private val listener: ServerSocket,
	private val remoteSeats: Int,
	private val bots: List<Seat>,
	/** Where to say who comes and goes: the host's console. */
	private val say: (String) -> Unit = ::println,
	/** Runs when an undo has gone back to a question ([ClientMessage.Undo]): with the game now, who undid, and the question's prompt. */
	private val undone: (game: Game, player: String, prompt: String) -> Unit = { _, _, _ -> },
	/** Whether players may cheat, for testing ([ClientMessage.Give]): everyone is told so in the welcome. */
	private val cheats: Boolean = false,
) {
	init {
		require(remoteSeats >= 1) { "A server needs a player to connect" }
		require(remoteSeats + bots.size in 2..6) { "Dominion is for 2 to 6 players" }
	}

	/** The players who've said hello, in the order they did. */
	private val remotes = mutableListOf<Remote>()

	/** Every connection open, seated or not, so they can all be closed at the end. */
	private val connections = mutableSetOf<Connection>()

	/**
	 * Completed when the last player arrives. A `CompletableDeferred` is a value one coroutine
	 * waits for (`await`) and another supplies (`complete`).
	 */
	private val everyoneHere = CompletableDeferred<Unit>()

	/** The game, once it has started. */
	private var game: Game? = null

	/**
	 * Who the game is waiting for, in the order they were asked: more than one when they're asked
	 * at once (an Attack's victims). Kept so the others can be told, a player who comes back too.
	 * Once everyone's answered, the last one asked stays, until someone else is: as the game
	 * goes on without asking anyone (bots playing), it was them it last waited for.
	 */
	private val waitingOn = mutableListOf<Remote>()

	/** Whether everyone in [waitingOn] has answered. */
	private var allAnswered = true

	private var over = false

	/** Who sits where, once the game has started: the remote players' seats have their deciders. */
	private var seats: List<Seat> = emptyList()

	/** The questions players have asked to go back to, in the order asked, for the game to do: see [play]. */
	private val undos = Channel<Pair<Remote, Int>>(Channel.UNLIMITED)

	/**
	 * Waits for the players, plays the game, and returns it once it's over and everyone has been
	 * sent the result. [newRandom] makes the random numbers the game is played with, which first
	 * seat the players; [newGame] makes the game from the seats in order, with what's left of them.
	 * An undo plays the game again from the start, so [newRandom] must give the same numbers each
	 * time: a `Random` made from the game's seed, say.
	 */
	suspend fun run(newRandom: () -> Random, newGame: (List<Seat>, Random) -> Game, turnLimit: Int = 1000): Game = coroutineScope {
		// `coroutineScope` returns only once every coroutine launched inside it has finished, so
		// every connection is done with when this returns.
		launch { acceptConnections() }
		try {
			play(newRandom, newGame, turnLimit)
		} finally {
			// Whether the game ended or failed, stop taking connections and end the ones open. Their
			// coroutines can't finish while they're waiting on a socket, so this lets them.
			listener.close()
			connections.toList().forEach(Connection::close)
		}
	}

	/**
	 * Plays the game to its end, in a coroutine of its own, so that an undo can stop it, wherever it
	 * is, and start it again from the beginning: see [replayTo].
	 */
	private suspend fun CoroutineScope.play(newRandom: () -> Random, newGame: (List<Seat>, Random) -> Game, turnLimit: Int): Game {
		everyoneHere.await()
		val random = newRandom()
		seats = seat(random)
		say("The game starts: " + seats.joinToString { it.name } + ".")
		var game = newGame(seats, random)
		this@GameServer.game = game
		val pumps = remotes.map { remote -> launch { pump(remote) } }
		for (remote in remotes) remote.decider.start(game)
		while (true) {
			val now = game
			// `async` starts a coroutine that gives a value (a `Deferred`), here once the game is over.
			val playing = async {
				// Every game played here starts from the beginning, a replay too, so it's asked again then.
				if (cheats) setUpWithCheats(now)
				now.playToEnd(turnLimit)
			}
			// `select` waits for whichever comes first: the game's end, or an undo.
			val undo = select<Pair<Remote, Int>?> {
				playing.onAwait { null }
				undos.onReceive { it }
			} ?: break
			// Stopping the game's coroutine ends it where it waits, for the player's reply.
			playing.cancelAndJoin()
			waitingOn.clear()
			allAnswered = true
			game = replayTo(undo.first, undo.second, newRandom, newGame)
			this@GameServer.game = game
		}
		over = true
		for (remote in remotes) remote.decider.finish(game)
		// Closing a channel ends the `for` loop reading it once what's in it has been read.
		for (remote in remotes) remote.outgoing.close()
		pumps.joinAll()
		return game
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
	 * Takes each connection as it comes, until [listener] is closed. An extension of
	 * `CoroutineScope`, so the coroutines it launches belong to the scope it's called in: [run]'s.
	 */
	private suspend fun CoroutineScope.acceptConnections() {
		while (true) {
			// `accept` waits for the next connection; closing the listener ends the wait with an exception.
			val socket = try {
				withContext(Dispatchers.IO) { listener.accept() }
			} catch (_: IOException) {
				return
			}
			val connection = Connection(socket)
			connections += connection
			launch { connection.writeAll() }
			launch { talkTo(connection) }
		}
	}

	/** Reads what [connection] sends: a hello first, then replies, passed on to its player's decider. */
	private suspend fun talkTo(connection: Connection) {
		val remote = when (val hello = connection.receive()) {
			null -> null
			is ClientMessage.Hello -> admit(connection, hello)
			else -> {
				connection.send(ServerMessage.Error("Say hello first"))
				null
			}
		}
		if (remote != null) {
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
		}
		closed(connection, remote)
	}

	/** Gives [connection] a place in the game, or a place it had back, or refuses it, with a reason, and gives null. */
	private suspend fun admit(connection: Connection, hello: ClientMessage.Hello): Remote? {
		// A function declared inside another: it can use the outer one's parameters (`connection`).
		fun refuse(reason: String): Remote? {
			connection.send(ServerMessage.Error(reason))
			return null
		}
		if (hello.protocol != PROTOCOL_VERSION) return refuse("This server speaks protocol $PROTOCOL_VERSION, not ${hello.protocol}")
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
			else -> Remote(name, token = UUID.randomUUID().toString()).also { remote ->
				remotes += remote
				say("$name joined (${remotes.size} of $remoteSeats).")
				attach(remote, connection)
			}
		}
	}

	/** Makes [connection] [remote]'s, closing the one it replaces, if any, and brings it up to date. */
	private suspend fun attach(remote: Remote, connection: Connection) {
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
			val others = waitingOn.filter { it !== remote }.map { it.seat }
			if (others.isNotEmpty() && remote !in waitingOn) remote.outgoing.send(ServerMessage.Waiting(others))
		}
	}

	/** [connection] has ended. If it was [remote]'s, they've left the game, or before it starts, the lobby. */
	private fun closed(connection: Connection, remote: Remote?) {
		connection.close()
		connections -= connection
		if (remote == null || remote.connection !== connection) return
		remote.connection = null
		if (!everyoneHere.isCompleted) {
			remotes -= remote
			say("${remote.name} left.")
			sendLobby()
		} else if (!over) {
			say("${remote.name} lost the connection. The game waits for them to come back.")
		}
	}

	private fun sendLobby() {
		val lobby = ServerMessage.Lobby(remotes.map { it.name } + bots.map { it.name }, waitingFor = remoteSeats - remotes.size)
		for (remote in remotes) remote.connection?.send(lobby)
	}

	/** Puts everyone in a random order, and makes each remote player's decider, for their seat. */
	private fun seat(random: Random): List<Seat> {
		// `order[seat]` is who sits there: an index into the remote players, then the bots.
		val order = seatOrder(random)
		return order.mapIndexed { seat, who ->
			if (who < remotes.size) {
				val remote = remotes[who]
				remote.seat = seat
				remote.decider = RemoteDecider(
					seat, remote.outgoing, remote.incoming,
					beforeAsking = { game -> waitingFor(remote, game) }, answered = { game -> answeredBy(remote, game) }, cheats = cheats,
				)
				Seat(remote.name, remote.decider)
			} else {
				bots[who - remotes.size]
			}
		}
	}

	private fun seatOrder(random: Random) = (0 until remotes.size + bots.size).shuffled(random)

	/**
	 * [remote] asked to go back to [question]: refused, with the reason, unless they're the only
	 * player who isn't a bot and they've answered it. Otherwise [play] does it, between whatever it's
	 * doing, since it stops the game's coroutine.
	 */
	private fun undo(remote: Remote, question: Int) {
		val reason = when {
			game == null -> "The game hasn't started"
			over -> "The game is over"
			remoteSeats > 1 -> "Undo is only for a game against bots, with no one else to take moves back from"
			remote.decider.replies.none { it.question == question } -> "You haven't answered question $question, so there's nothing to go back to"
			else -> null
		}
		// Refused, the question being asked still stands: a client that asked from it asks it again.
		val asking = if (game != null) remote.decider.asking else null
		if (reason != null) remote.connection?.send(ServerMessage.Rejected(asking ?: question, reason))
		else undos.trySend(remote to question)
	}

	/**
	 * Plays the game again from the start, up to [question], which [remote] answers again: their
	 * decider replays their replies before it, sending them nothing, and the bots decide as they
	 * did. The seating is done again with the same numbers, so they come out where they were.
	 * Gives the new game, waiting on [question] in its own time, once [play] starts it.
	 */
	private fun replayTo(remote: Remote, question: Int, newRandom: () -> Random, newGame: (List<Seat>, Random) -> Game): Game {
		val random = newRandom()
		seatOrder(random)
		val replies = remote.decider.replies.takeWhile { it.question < question }
		remote.decider = RemoteDecider(
			remote.seat, remote.outgoing, remote.incoming,
			beforeAsking = { game -> waitingFor(remote, game) }, answered = { game -> answeredBy(remote, game) },
			replaying = replies, undoing = true,
			undone = { game, prompt ->
				say("${remote.name} undid, back to: $prompt")
				undone(game, remote.name, prompt)
			},
			cheats = cheats,
		)
		seats = seats.mapIndexed { seat, it -> if (seat == remote.seat) Seat(remote.name, remote.decider) else it }
		return newGame(seats, random)
	}

	/**
	 * [remote] is about to be asked something: everyone not deciding anything is brought up to
	 * date, and told who the game is waiting for. Asked once everyone else has answered, they're
	 * the only one it waits for now.
	 */
	private suspend fun waitingFor(remote: Remote, game: Game) {
		if (allAnswered) waitingOn.clear()
		allAnswered = false
		waitingOn += remote
		tellWhoIsDeciding(game)
	}

	/** [remote] has answered: if others are still deciding, everyone not deciding is told who, [remote] included. */
	private suspend fun answeredBy(remote: Remote, game: Game) {
		val stillDeciding = waitingOn.filter { it !== remote }
		if (stillDeciding.isEmpty()) {
			allAnswered = true
			return
		}
		waitingOn.remove(remote)
		tellWhoIsDeciding(game)
	}

	/**
	 * Tells everyone who isn't deciding anything who the game is waiting for. Those who are
	 * deciding aren't told: what they see is their question, and they're told once they've answered.
	 */
	private suspend fun tellWhoIsDeciding(game: Game) {
		val seats = waitingOn.map { it.seat }
		for (other in remotes) if (other !in waitingOn) other.decider.waitingFor(game, seats)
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
 * One client's connection. Messages to it are queued, and written in order by [writeAll], so
 * sending never waits; [receive] reads what it sends, a line at a time.
 */
private class Connection(private val socket: Socket) {
	private val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
	private val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
	private val queue = Channel<ServerMessage>(Channel.UNLIMITED)

	init {
		socket.tcpNoDelay = true // send each small message at once, rather than waiting to fill a packet
	}

	/** Queues [message]; once the connection is closed, it's dropped. */
	fun send(message: ServerMessage) {
		queue.trySend(message)
	}

	/** Writes the queued messages, one line each, until [close]: then closes the socket, which ends [receive]. */
	suspend fun writeAll() {
		try {
			for (message in queue) withContext(Dispatchers.IO) {
				writer.write(protocolJson.encodeToString<ServerMessage>(message))
				writer.write("\n")
				writer.flush()
			}
		} catch (_: IOException) {
			// The other end has gone: there's no one to write to.
		} finally {
			// Also when the coroutine is cancelled, which ends the `for` loop with an exception.
			queue.close()
			socket.close()
		}
	}

	/**
	 * The next message from the client, or null once the connection has ended. A line that isn't a
	 * message is answered with an error and skipped.
	 */
	suspend fun receive(): ClientMessage? {
		while (true) {
			val line = try {
				withContext(Dispatchers.IO) { reader.readLine() }
			} catch (_: IOException) {
				null
			} ?: return null
			if (line.isBlank()) continue
			try {
				return protocolJson.decodeFromString<ClientMessage>(line)
			} catch (e: IllegalArgumentException) {
				// What kotlinx.serialization throws for bad JSON or an unknown "type" (a SerializationException).
				send(ServerMessage.Error("That isn't a message I know: ${e.message}"))
			}
		}
	}

	/** Ends the connection, once what's queued has been written. */
	fun close() {
		queue.close()
	}
}
