package dominion.remote

import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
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

	/** Who the game last waited for, so a player who comes back can be told. */
	private var waitingOn: Remote? = null

	private var over = false

	/**
	 * Waits for the players, plays the game, and returns it once it's over and everyone has been
	 * sent the result. [newGame] makes the game from the seats in order; [random] seats them.
	 */
	suspend fun run(random: Random, newGame: (List<Seat>) -> Game, turnLimit: Int = 1000): Game = coroutineScope {
		// `coroutineScope` returns only once every coroutine launched inside it has finished, so
		// every connection is done with when this returns.
		launch { acceptConnections() }
		try {
			play(random, newGame, turnLimit)
		} finally {
			// Whether the game ended or failed, stop taking connections and end the ones open. Their
			// coroutines can't finish while they're waiting on a socket, so this lets them.
			listener.close()
			connections.toList().forEach(Connection::close)
		}
	}

	private suspend fun CoroutineScope.play(random: Random, newGame: (List<Seat>) -> Game, turnLimit: Int): Game {
		everyoneHere.await()
		val seats = seat(random)
		say("The game starts: " + seats.joinToString { it.name } + ".")
		val game = newGame(seats)
		this@GameServer.game = game
		val pumps = remotes.map { remote -> launch { pump(remote) } }
		for (remote in remotes) remote.decider.start(game)
		game.playToEnd(turnLimit)
		over = true
		for (remote in remotes) remote.decider.finish(game)
		// Closing a channel ends the `for` loop reading it once what's in it has been read.
		for (remote in remotes) remote.outgoing.close()
		pumps.joinAll()
		return game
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
			waitingOn?.takeIf { it !== remote }?.let { other -> remote.outgoing.send(ServerMessage.Waiting(other.seat)) }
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
		val order = (0 until remotes.size + bots.size).shuffled(random)
		return order.mapIndexed { seat, who ->
			if (who < remotes.size) {
				val remote = remotes[who]
				remote.seat = seat
				remote.decider = RemoteDecider(seat, remote.outgoing, remote.incoming, beforeAsking = { game -> waitingFor(remote, game) })
				Seat(remote.name, remote.decider)
			} else {
				bots[who - remotes.size]
			}
		}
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
