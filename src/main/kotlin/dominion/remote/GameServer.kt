package dominion.remote

import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.ServerSocket
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Hosts a game for players who connect from elsewhere, over plain TCP: each message is one line of
 * JSON (see IDEAS.md, "Remote play: the protocol"). The server takes the connections on
 * [listener], checks each one's hello, and hands it to the game, a [GameRoom], which seats the
 * players and plays. For now there's one room, set up from the command line; the server is to hold
 * several (IDEAS.md, "Many games on one server").
 *
 * [remoteSeats], [bots], [say], [undone], [cheats], [undoRule] and [undoTimeout] are the room's: see [GameRoom].
 *
 * The server runs in a lane of its own, as a room does (see [GameRoom]'s `lane`): one thing at a
 * time, so its list of connections needs no lock, and [run] can be called from anywhere. The room
 * runs in its own, so a game, and its undos, which play it again from the start, don't hold up
 * the server, nor (once there are several rooms) each other.
 */
class GameServer(
	private val listener: ServerSocket,
	remoteSeats: Int,
	bots: List<Seat>,
	/** Where to say who comes and goes: the host's console. */
	say: (String) -> Unit = ::println,
	/** Runs when an undo has gone back to a question ([ClientMessage.Undo]): with the game now, who undid, and the question's prompt. */
	undone: (game: Game, player: String, prompt: String) -> Unit = { _, _, _ -> },
	/** Whether players may cheat, for testing ([ClientMessage.Give]): everyone is told so in the welcome. */
	cheats: Boolean = false,
	/** Who has to allow an undo. */
	undoRule: UndoRule = UndoRule.FREE,
	/** How long an undo request waits to be decided. */
	undoTimeout: Duration = 30.seconds,
	/** If given, the first player to join chooses the kingdom, from it: see [GameRoom]. */
	dealing: Dealing? = null,
) {
	// Constructor parameters without `val` aren't kept as properties: they can only be used while
	// the object is made, as here.
	private val room = GameRoom(remoteSeats, bots, say, undone, cheats, undoRule = undoRule, undoTimeout = undoTimeout, dealing = dealing)

	/** Where the server's own work runs: taking connections and reading hellos. */
	private val lane = Dispatchers.Default.limitedParallelism(1, "game server")

	/** Takes the connections, and closes them all at the end. */
	private val door = Door(listener)

	/**
	 * Takes connections, and plays the game once its players are here: see [GameRoom.run], which
	 * says what [newRandom] and [newGame] are. Returns the game once it's over and everyone has
	 * been sent the result. If the game fails, this throws what it failed with, once the players
	 * have been told.
	 */
	suspend fun run(newRandom: () -> Random, newGame: (List<Seat>, Random) -> Game, turnLimit: Int = 1000): Game = withContext(lane) {
		// `coroutineScope` returns only once every coroutine launched inside it has finished, so
		// every connection is done with when this returns.
		val played = coroutineScope {
			val scope = this
			launch { door.open(scope) { connection -> greet(connection) } }
			// A failure is kept, as a `Result`, rather than thrown here: thrown out of `coroutineScope`,
			// it would stop the coroutines writing to the connections, before they'd sent the room's
			// word that the game has stopped. A `Result` holds a value or the exception that came
			// instead, and `getOrThrow` gives the one or throws the other.
			try {
				Result.success(room.run(newRandom, newGame, turnLimit))
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Result.failure(e)
			} finally {
				// Whether the game ended or failed.
				door.close()
			}
		}
		played.getOrThrow()
	}

	/** Waits for [connection]'s hello, and hands it to the room if it's one this server understands. */
	private suspend fun greet(connection: Connection) {
		val hello = connection.receiveHello() ?: return
		room.talkTo(connection, hello)
	}
}
