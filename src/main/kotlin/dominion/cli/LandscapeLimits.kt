package dominion.cli

/**
 * How many of something a game is to have, as `--events`, `--landmarks`, `--projects` and `--landscapes` take it:
 * from [min] to [max] (null: as many as there can be). Typed as a number, which is exactly that
 * many ("2"), or as a range, with either end left out: "0..2", "..1" (at most 1), "1.." (at least 1).
 *
 * A `data class` is a class that gets `equals`, `hashCode` and `copy` from its properties, like a
 * Java record. `companion object` holds what Java would make `static`: here, the reader.
 */
data class CountRange(val min: Int = 0, val max: Int? = null) {
	init {
		require(min >= 0) { "A count can't be below 0." }
		require(max == null || max >= min) { "The range $min..$max is backwards." }
	}

	/** As it's typed: "2", "0..2" for a range from 0, "..1" and "1.." for the open ones. */
	override fun toString() = if (min == max) "$min" else "${if (min == 0) "" else min.toString()}..${max ?: ""}"

	companion object {
		/** Reads [text], as typed: "2", "0..2", "..1", "1..". @throws IllegalArgumentException if it isn't one. */
		fun parse(text: String): CountRange {
			val word = text.trim()
			fun bad(): Nothing = throw IllegalArgumentException("\"$word\" isn't a count: say a number (2) or a range (0..2, ..1 or 1..).")
			// `toIntOrNull` is null for text that isn't a number; `takeIf` keeps the number only if the condition holds.
			fun number(digits: String) = digits.toIntOrNull()?.takeIf { it >= 0 && digits.all(Char::isDigit) } ?: bad()
			val ends = word.split("..")
			return when (ends.size) {
				1 -> number(ends[0]).let { CountRange(it, it) }
				2 -> CountRange(
					min = if (ends[0].isEmpty()) 0 else number(ends[0]),
					max = if (ends[1].isEmpty()) null else number(ends[1]),
				)
				else -> bad()
			}
		}
	}
}

/**
 * What a game asks of its landscape cards: how many Events, Landmarks, Projects, and all together (null:
 * not asked, so that kind is as the random deal makes it). With none asked ([NONE]) the deal is the
 * old one, and seeds replay as they did.
 */
data class LandscapeLimits(
	val events: CountRange? = null,
	val landmarks: CountRange? = null,
	val landscapes: CountRange? = null,
	val projects: CountRange? = null,
) {
	val isNone: Boolean get() = events == null && landmarks == null && landscapes == null && projects == null

	companion object {
		val NONE = LandscapeLimits()
	}
}

/**
 * How many Events, Landmarks and Projects, and how many landscape cards in all, a game can have, once its limits,
 * the cards named and what's in the pool are taken into account.
 */
class LandscapeCounts(val events: IntRange, val landmarks: IntRange, val total: IntRange, val projects: IntRange = 0..0)

/**
 * What [limits] allow for a game with [namedEvents], [namedLandmarks] and [namedProjects] named (they
 * count) and [freeEvents], [freeLandmarks] and [freeProjects] more in the pool to deal from. Without
 * `--landscapes`, the most is [MAX_LANDSCAPES], as the rules suggest, or what `--events`, `--landmarks`
 * and `--projects` ask for at least, or
 * what's named, if that's more: asking for 3 Events is asking for 3. With it, its word is final
 * (an open end, "1..", only goes as far as the rules suggest).
 *
 * @throws IllegalArgumentException, saying why, if no game can have what's asked.
 */
fun landscapeCounts(
	limits: LandscapeLimits,
	namedEvents: Int,
	namedLandmarks: Int,
	freeEvents: Int,
	freeLandmarks: Int,
	namedProjects: Int = 0,
	freeProjects: Int = 0,
): LandscapeCounts {
	val events = boundsOf("--events", "Events", limits.events, namedEvents, freeEvents)
	val landmarks = boundsOf("--landmarks", "Landmarks", limits.landmarks, namedLandmarks, freeLandmarks)
	val projects = boundsOf("--projects", "Projects", limits.projects, namedProjects, freeProjects)
	val needed = events.first + landmarks.first + projects.first
	val available = events.last + landmarks.last + projects.last
	val asked = limits.landscapes
	// An open end ("1..", "3..") is as many as the rules suggest, or as many as are needed or asked for at least.
	val most = asked?.max ?: maxOf(MAX_LANDSCAPES, needed, asked?.min ?: 0)
	require(needed <= most) { "--landscapes $asked allows $most, but $needed are needed (the cards named, and --events, --landmarks and --projects)." }
	val total = maxOf(asked?.min ?: 0, needed)..minOf(most, available)
	require(!total.isEmpty()) {
		"--landscapes $asked needs ${asked?.min} landscape cards, but only $available can be dealt (named, or in the pool)."
	}
	return LandscapeCounts(events, landmarks, total, projects)
}

/** The counts of one kind that [range] allows: at least those [named], at most [named] and [free] together. */
private fun boundsOf(flag: String, noun: String, range: CountRange?, named: Int, free: Int): IntRange {
	val most = range?.max
	require(most == null || named <= most) { "$named $noun are named, more than $flag $range allows." }
	val bounds = maxOf(range?.min ?: 0, named)..minOf(most ?: Int.MAX_VALUE, named + free)
	require(!bounds.isEmpty()) { "$flag $range needs ${range?.min} $noun, but only ${named + free} are available (named, or in the pool)." }
	return bounds
}
