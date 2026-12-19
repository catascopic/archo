package dominion.remote

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ServerSocket
import java.net.Socket

/**
 * One client's connection. Messages to it are queued, and written in order by [writeAll], so
 * sending never waits; [receive] reads what it sends, a line at a time.
 */
internal class Connection(private val socket: Socket) {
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
				withContext(Dispatchers.IO) { readLine() }
			} catch (_: IOException) {
				null
			} catch (_: LineTooLong) {
				// No message is that long: it can't be a client playing, so it's not read any further.
				send(ServerMessage.Error("That line is longer than $MAX_LINE characters"))
				close()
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

	/**
	 * The next line, without its end, or null at the end of the stream, as `readLine` gives; but
	 * [LineTooLong] past [MAX_LINE] characters, rather than keeping however many come.
	 */
	private fun readLine(): String? {
		val line = StringBuilder()
		while (true) {
			// `read` gives one character, as an Int, or -1 at the end (from the reader's buffer, so it's quick).
			val char = reader.read()
			when {
				char == -1 -> return if (line.isEmpty()) null else line.toString()
				char == '\n'.code -> return line.toString().removeSuffix("\r")
				line.length == MAX_LINE -> throw LineTooLong()
				else -> line.append(char.toChar())
			}
		}
	}

	/**
	 * The hello the client starts with, if it's one this server understands; or null, once the
	 * client has been told why not (a message that isn't a hello, another protocol version), or
	 * the connection has ended.
	 */
	suspend fun receiveHello(): ClientMessage.Hello? = when (val hello = receive()) {
		null -> null
		is ClientMessage.Hello -> if (hello.protocol == PROTOCOL_VERSION) hello else {
			send(ServerMessage.Error("This server speaks protocol $PROTOCOL_VERSION, not ${hello.protocol}"))
			null
		}
		else -> {
			send(ServerMessage.Error("Say hello first"))
			null
		}
	}

	/** Ends the connection, once what's queued has been written. */
	fun close() {
		queue.close()
	}
}

/** The longest line a client may send, in characters: far more than any message needs. */
const val MAX_LINE = 16 * 1024

/** The port a server listens on unless told another. The Python client has the same, as its DEFAULT_PORT (messages.py). */
const val DEFAULT_PORT = 1869

private class LineTooLong : Exception()

/**
 * Takes connections on [listener], each to be greeted in a coroutine of its own, and keeps the
 * ones open, to [close] them all at the end. Use it from one lane (its owner's): it has no locks.
 */
internal class Door(private val listener: ServerSocket) {
	private val connections = mutableSetOf<Connection>()

	/**
	 * Takes each connection as it comes, until [close], launching in [scope] its writer and
	 * [greet], which reads what it sends; once [greet] is done with it, it's closed.
	 */
	suspend fun open(scope: CoroutineScope, greet: suspend (Connection) -> Unit) {
		while (true) {
			// `accept` waits for the next connection; closing the listener ends the wait with an exception.
			val socket = try {
				withContext(Dispatchers.IO) { listener.accept() }
			} catch (_: IOException) {
				return
			}
			val connection = Connection(socket)
			connections += connection
			scope.launch { connection.writeAll() }
			scope.launch {
				try {
					greet(connection)
				} finally {
					connection.close()
					connections -= connection
				}
			}
		}
	}

	/**
	 * Stops taking connections, and ends the ones open, once what's queued for them is written.
	 * Their coroutines can't finish while they're waiting on a socket, so this lets them.
	 */
	fun close() {
		listener.close()
		connections.toList().forEach(Connection::close)
	}
}
