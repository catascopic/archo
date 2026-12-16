package dominion.remote

import java.net.Socket
import kotlin.random.Random
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.fail

/** What a client was sent over a game: the welcome, the result, how many questions it answered, and whose seats it was told the game waited for. */
internal class Played(val welcome: ServerMessage.Welcome, val result: ServerMessage.GameOver, val questions: Int, val waitedFor: Set<Int>)

/** A client of the server on this machine, reading and writing lines of JSON on a real socket. */
internal class TestClient(port: Int) : AutoCloseable {
	private val socket = Socket("localhost", port).apply { soTimeout = 30_000 } // a hung test fails, rather than waits forever
	private val reader = socket.getInputStream().bufferedReader(Charsets.UTF_8)
	private val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)

	fun send(message: ClientMessage) = sendLine(protocolJson.encodeToString<ClientMessage>(message))

	fun sendLine(line: String) {
		writer.write(line + "\n")
		writer.flush()
	}

	/** The next message, or null once the server has closed the connection. */
	fun receive(): ServerMessage? = reader.readLine()?.let { protocolJson.decodeFromString<ServerMessage>(it) }

	/** The next message, null once the connection is closed: also if it was closed by the other end mid-read (an exception). */
	fun receiveOrNullAfterClose(): ServerMessage? = try {
		receive()
	} catch (_: java.net.SocketException) {
		null
	}

	/** The next message, which must be an [M]. */
	inline fun <reified M : ServerMessage> next(): M = assertIs<M>(receive())

	/** The next [M], skipping any other messages before it. */
	inline fun <reified M : ServerMessage> skipTo(): M {
		while (true) {
			val message = receive() ?: fail("The connection closed")
			if (message is M) return message
		}
	}

	/**
	 * The next message that says who's being asked something: a question for this client, a wait
	 * for someone else ([ServerMessage.Waiting]), or the end of the game. Fails on a refusal.
	 */
	fun nextAsked(): ServerMessage {
		while (true) {
			when (val message = receive()) {
				is ServerMessage.Question, is ServerMessage.Waiting, is ServerMessage.GameOver -> return message
				is ServerMessage.Rejected -> fail("Rejected: ${message.reason}")
				is ServerMessage.Error -> fail("Error: ${message.reason}")
				null -> fail("The connection closed")
				else -> {}
			}
		}
	}

	/** Says hello as [name], to a hub, which sends the games there are. */
	fun menu(name: String): List<GameSummary> {
		send(ClientMessage.Hello(PROTOCOL_VERSION, name = name))
		return next<ServerMessage.Games>().games
	}

	/** Reads lists of games until one that [fits], which it gives. */
	fun gamesUntil(fits: (List<GameSummary>) -> Boolean): List<GameSummary> {
		while (true) {
			val games = skipTo<ServerMessage.Games>().games
			if (fits(games)) return games
		}
	}

	/** Joins as [name]. */
	fun hello(name: String): ServerMessage.Seated {
		send(ClientMessage.Hello(PROTOCOL_VERSION, name = name))
		return next()
	}

	/**
	 * Plays to the end of the game, answering each question at random with an answer that fits,
	 * starting with [waiting], if a question was already asked (and [welcome] read). None should be rejected.
	 */
	fun playRandomly(random: Random, welcome: ServerMessage.Welcome? = null, waiting: ServerMessage.Question? = null): Played {
		var welcome = welcome
		var questions = 0
		val waitedFor = mutableSetOf<Int>()
		if (waiting != null) {
			send(randomReply(waiting, random))
			questions++
		}
		while (true) {
			when (val message = receive()) {
				is ServerMessage.Welcome -> welcome = message
				is ServerMessage.Waiting -> waitedFor += message.player
				is ServerMessage.Question -> {
					send(randomReply(message, random))
					questions++
				}
				is ServerMessage.Rejected -> fail("An answer that fits was rejected: ${message.reason}")
				is ServerMessage.GameOver -> {
					assertNull(receive(), "the connection is closed after the result")
					return Played(welcome ?: fail("No welcome"), message, questions, waitedFor)
				}
				null -> fail("The connection closed before the game was over")
				else -> {}
			}
		}
	}

	override fun close() = socket.close()
}
