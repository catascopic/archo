package dominion.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.io.IOException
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
