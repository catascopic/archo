package dominion.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.TRUNCATE_EXISTING

/*
 * Saving a hub's games, so they come back after the server is restarted (IDEAS.md, "Saving
 * games"). A game is its settings, its seed and the replies taken, everyone's, in order: playing
 * it again from those gives the game as it was, which is how undo already works. So a game is
 * saved as that, a line of JSON at a time, as it goes ([SaveFile]), and brought back by reading it
 * ([SavedGame.read]) and replaying it ([GameRoom], given the saved game).
 */

/** A person in a saved game: their name, and the token that takes their place back. */
@Serializable
data class SavedPerson(val name: String, val token: String)

/** A line of a save file. */
@Serializable
sealed interface SavedLine {
	/**
	 * The first line, written as the game starts: the game's number on the hub, who created it, its
	 * settings (with the seed it was dealt from), its [setup] as it's described before the game
	 * (to tell whether the same settings still deal it), and the people, in the order they joined.
	 */
	@Serializable
	@SerialName("game")
	data class Header(val id: Int, val by: String, val settings: GameSettings, val setup: String, val people: List<SavedPerson>) : SavedLine

	/** A reply [person] (an index into the header's people) gave. Its place among everyone's is its place in the file's replies. */
	@Serializable
	@SerialName("reply")
	data class Taken(val person: Int, val reply: ClientMessage.Reply) : SavedLine

	/** An undo went back to the reply at [place] (counting from 0): that one and those after it are taken back. */
	@Serializable
	@SerialName("undo")
	data class Undone(val place: Int) : SavedLine
}

/** What a room tells about its game as it goes, so it can be saved: the people as it starts, each reply a person gives, and each undo. */
internal interface GameRecord {
	fun started(people: List<SavedPerson>)
	fun taken(person: Int, reply: ClientMessage.Reply)
	fun undone(place: Int)
}

/**
 * A game's save file, at [path], written a line at a time, each appended as it happens: the
 * header once the game starts, made from [header] with the people, then the replies and undos. A
 * game brought back goes on appending to the file it came from. If writing fails, [warn] is told,
 * once, and the game goes on unsaved.
 */
internal class SaveFile(
	val path: Path,
	private val header: (List<SavedPerson>) -> SavedLine.Header,
	private val warn: (String) -> Unit,
) : GameRecord {
	private var failed = false

	override fun started(people: List<SavedPerson>) = write(header(people), TRUNCATE_EXISTING)

	override fun taken(person: Int, reply: ClientMessage.Reply) = write(SavedLine.Taken(person, reply), APPEND)

	override fun undone(place: Int) = write(SavedLine.Undone(place), APPEND)

	/**
	 * Writes [line], appending it, or for the header, starting the file again ([TRUNCATE_EXISTING]).
	 * It's small, and written on the room's lane: a game waits on its players far longer.
	 */
	private fun write(line: SavedLine, how: java.nio.file.OpenOption) {
		if (failed) return
		try {
			Files.createDirectories(path.parent)
			Files.writeString(path, protocolJson.encodeToString<SavedLine>(line) + "\n", Charsets.UTF_8, CREATE, how)
		} catch (e: IOException) {
			failed = true
			warn("Can't save the game to $path (${e.message}). Playing on without saving it.")
		}
	}

	/** The game is over, or dropped: there's nothing to bring back. */
	fun delete() {
		try {
			Files.deleteIfExists(path)
		} catch (_: IOException) {
		}
	}

	/** The game can't be brought back (it failed, say): the file is renamed with [why] on the end, so it isn't read again, but kept to look into. */
	fun setAside(why: String) = setAside(path, why)

	companion object {
		/** Renames [path] with [why] on the end: see [setAside]. */
		fun setAside(path: Path, why: String) {
			try {
				Files.move(path, path.resolveSibling("${path.fileName}.$why"), StandardCopyOption.REPLACE_EXISTING)
			} catch (_: IOException) {
			}
		}
	}
}

/**
 * A game read from its save file: its header, and the replies that still stand, everyone's, in
 * the order they were taken (each undo has taken back the ones from its place on).
 */
class SavedGame(val header: SavedLine.Header, val replies: List<SavedLine.Taken>) {
	/** The replies [person] (an index into the header's people) gave, in order: what their decider replays. */
	fun repliesOf(person: Int): List<ClientMessage.Reply> = replies.filter { it.person == person }.map { it.reply }

	companion object {
		/**
		 * Reads the save file at [path]. A last line that can't be read is left out: the server
		 * stopped while writing it, so that reply wasn't saved, and will be asked for again.
		 *
		 * @throws IllegalArgumentException if it isn't a save file, or a line before the last can't be read.
		 */
		fun read(path: Path): SavedGame {
			val lines = Files.readAllLines(path, Charsets.UTF_8).filter { it.isNotBlank() }
			val read = lines.mapIndexedNotNull { i, line ->
				try {
					protocolJson.decodeFromString<SavedLine>(line)
				} catch (e: IllegalArgumentException) {
					if (i == lines.lastIndex) null else throw IllegalArgumentException("Line ${i + 1} of $path can't be read: ${e.message}", e)
				}
			}
			val header = read.firstOrNull() as? SavedLine.Header ?: throw IllegalArgumentException("$path doesn't start with a game")
			val replies = mutableListOf<SavedLine.Taken>()
			for (line in read.drop(1)) {
				when (line) {
					is SavedLine.Taken -> {
						require(line.person in header.people.indices) { "$path has a reply from person ${line.person}, who isn't in the game" }
						replies += line
					}
					is SavedLine.Undone -> while (replies.size > line.place) replies.removeLast()
					is SavedLine.Header -> throw IllegalArgumentException("$path has a second game in it")
				}
			}
			return SavedGame(header, replies)
		}
	}
}
