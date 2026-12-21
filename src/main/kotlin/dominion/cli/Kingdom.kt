package dominion.cli

import dominion.cards.DARK_AGES
import dominion.cards.rulesOf
import dominion.game.Event
import dominion.game.KingdomPile
import dominion.game.GameRule
import dominion.game.Landmark
import dominion.game.Landscape
import dominion.game.Project
import kotlin.random.Random

/**
 * Reads the names of Kingdom piles, each one name (a comma separates names too, so "witch,moat"
 * is two): "throneroom" or "Throne Room", but not "throne room" as two names. Case, spaces and
 * punctuation don't matter ("kingscourt" for King's Court), and the start of a name is enough if
 * only one card starts that way ("throne" for Throne Room). A name typed as two ("throne room") is
 * refused, saying to write it as one word, rather than read as two cards, or one and an error.
 *
 * A card from a pile of several (Sir Martin, in the Knights) isn't a pile of its own, so naming
 * one says to name its pile instead.
 *
 * @throws IllegalArgumentException for a name that matches no pile, or more than one.
 */
fun parseCardNames(names: List<String>, cards: List<KingdomPile>): List<KingdomPile> = parseKingdomNames(names, cards, emptyList()).piles

/** The Kingdom piles, Events, Landmarks and Projects named for a game ([parseKingdomNames]), or dealt ([buildKingdom]). */
data class KingdomNames(
	val piles: List<KingdomPile>,
	val events: List<Event>,
	val landmarks: List<Landmark> = emptyList(),
	val projects: List<Project> = emptyList(),
) {
	/** The Events, Landmarks and Projects together. */
	val landscapes: List<Landscape> get() = events + landmarks + projects

	/**
	 * Everything named in either, each once. `operator` lets it be written `a + b`, as Python's `__add__` does.
	 */
	operator fun plus(other: KingdomNames) =
		KingdomNames(
			(piles + other.piles).distinct(), (events + other.events).distinct(), (landmarks + other.landmarks).distinct(),
			(projects + other.projects).distinct(),
		)
}

/**
 * Reads the names of Kingdom piles, Events, Landmarks and Projects, together: "witch", "moat",
 * "travellingfair", "arena", "barracks". Read as [parseCardNames] reads card names, with [events],
 * [landmarks] and [projects] among them.
 *
 * @throws IllegalArgumentException for a name that matches nothing, or more than one thing.
 */
fun parseKingdomNames(
	names: List<String>,
	cards: List<KingdomPile>,
	events: List<Event>,
	landmarks: List<Landmark> = emptyList(),
	projects: List<Project> = emptyList(),
): KingdomNames {
	// Piles and landscapes in one map, so a name is looked up among all. `Any` is Kotlin's Object.
	val squashed: Map<String, Any> =
		cards.associateBy { squash(it.name) } + (events + landmarks + projects).associateBy { squash(it.name) }
	// The cards in piles not named after them (Sir Martin, in the Knights), which are chosen by the pile.
	val inOtherPiles = cards.flatMap { pile -> pile.kinds.filter { it.name != pile.name }.map { squash(it.name) to (it to pile) } }.toMap()

	/**
	 * What [name] names exactly: a pile, Event or Landmark, or the pile of a card in a pile named
	 * after something else. The card a pile is named after first chooses it ("encampment" for
	 * Encampment/Plunder), but any other card can't be chosen on its own.
	 */
	fun exactly(name: String): Any? = squashed[name] ?: inOtherPiles[name]?.let { (card, pile) ->
		require(squash(pile.name).startsWith(squash(card.name))) {
			"$card can't be chosen on its own: it's in the ${pile.name} pile, so choose \"${pile.name}\"."
		}
		pile
	}

	val found = readNames(names, ::exactly) { word, start ->
		// The one thing whose name starts this way.
		val matches = squashed.filterKeys { it.startsWith(start) }.values
		when (matches.size) {
			1 -> matches.single()
			0 -> throw IllegalArgumentException("No card called \"$word\".")
			else -> throw IllegalArgumentException("\"$word\" could be ${matches.joinToString(" or ")}.")
		}
	}
	val distinct = found.distinct()
	// `filterIsInstance` keeps the elements of one type, and its result is a list of that type.
	return KingdomNames(
		distinct.filterIsInstance<KingdomPile>(), distinct.filterIsInstance<Event>(), distinct.filterIsInstance<Landmark>(),
		distinct.filterIsInstance<Project>(),
	)
}

internal fun squash(name: String) = name.lowercase().filter { it.isLetterOrDigit() }

/** [name] as it's typed as one word, keeping its case: "ThroneRoom" for Throne Room, "KingsCourt" for King's Court. */
fun asOneWord(name: String) = name.filter { it.isLetterOrDigit() }

/**
 * Reads [names], each one name, but split at commas too, as what each is: what [exactly] says a
 * whole name (squashed) is, or else what [byStart] makes of it, given the name as typed and
 * squashed. A name that isn't one by itself, but spells one run together with the names after it
 * ("throne", "room"), is refused, saying to write it as one word. `<T>` makes it generic, like a
 * Java generic method: piles and Events from one, expansions' names from another.
 */
private fun <T : Any> readNames(names: List<String>, exactly: (String) -> T?, byStart: (word: String, start: String) -> T): List<T> {
	val words = names.flatMap { it.split(',') }.map { it.trim() }.filter { squash(it).isNotEmpty() }
	return words.mapIndexed { i, word ->
		exactly(squash(word)) ?: run {
			for (end in words.size downTo i + 2) {
				val joined = squash(words.subList(i, end).joinToString(""))
				exactly(joined)?.let { spelled -> throw IllegalArgumentException("Write $spelled as one word: \"$joined\".") }
			}
			byStart(word, squash(word))
		}
	}
}

/**
 * A kingdom of [size] cards and its landscape cards (Events, Landmarks and Projects): everything in
 * [chosen] and [chosenLandscapes], the kingdom filled up with random cards from [pool], and the
 * landscapes with those dealt along the way from [landscapePool]. As the rules suggest, they're
 * shuffled in with the cards, and those that come up before the kingdom is full are used, no more
 * than 2 in all (Rules § "Preparation"). Named ones count towards the 2; more than 2 named are all
 * used.
 *
 * With none to deal (an empty [landscapePool], or 2 named), it's [buildKingdom]: the same
 * shuffle, so seeds replay as before for pools without them. With the kingdom all named,
 * [random] isn't touched and none are dealt.
 *
 * With [limits] (`--events`, `--landmarks`, `--projects`, `--landscapes`), the counts are decided
 * first, then the cards dealt: a total in what's allowed, split among Events, Landmarks and
 * Projects within what's allowed for each, all at random. Those games are dealt differently from the above, so a seed
 * deals the same kingdom only with the same limits.
 * @throws IllegalArgumentException if the limits can't be met ([landscapeCounts]).
 */
fun buildKingdom(
	chosen: List<KingdomPile>,
	chosenLandscapes: List<Landscape>,
	pool: List<KingdomPile>,
	landscapePool: List<Landscape>,
	random: Random,
	size: Int = KINGDOM_SIZE,
	limits: LandscapeLimits = LandscapeLimits.NONE,
): KingdomNames {
	if (!limits.isNone) return buildKingdomWithLimits(chosen, chosenLandscapes, pool, landscapePool, random, size, limits)
	val landscapesWanted = MAX_LANDSCAPES - chosenLandscapes.size
	val missing = size - chosen.size
	if (landscapePool.isEmpty() || landscapesWanted <= 0 || missing <= 0) {
		return kingdomNames(buildKingdom(chosen, pool, random, size), chosenLandscapes)
	}
	val dealt = ((pool - chosen.toSet()) + (landscapePool - chosenLandscapes.toSet())).shuffled(random)
	val piles = mutableListOf<KingdomPile>()
	val landscapes = mutableListOf<Landscape>()
	for (next in dealt) {
		if (piles.size == missing) break
		when (next) {
			is KingdomPile -> piles += next
			is Landscape -> if (landscapes.size < landscapesWanted) landscapes += next
		}
	}
	return kingdomNames(inKingdomOrder(chosen + piles), chosenLandscapes + landscapes)
}

/** [buildKingdom] with [limits] given: how many of each landscape card first, then which. */
private fun buildKingdomWithLimits(
	chosen: List<KingdomPile>,
	chosenLandscapes: List<Landscape>,
	pool: List<KingdomPile>,
	landscapePool: List<Landscape>,
	random: Random,
	size: Int,
	limits: LandscapeLimits,
): KingdomNames {
	val namedEvents = chosenLandscapes.filterIsInstance<Event>()
	val namedLandmarks = chosenLandscapes.filterIsInstance<Landmark>()
	val namedProjects = chosenLandscapes.filterIsInstance<Project>()
	val freeEvents = landscapePool.filterIsInstance<Event>() - namedEvents.toSet()
	val freeLandmarks = landscapePool.filterIsInstance<Landmark>() - namedLandmarks.toSet()
	val freeProjects = landscapePool.filterIsInstance<Project>() - namedProjects.toSet()
	val counts = landscapeCounts(
		limits, namedEvents.size, namedLandmarks.size, freeEvents.size, freeLandmarks.size, namedProjects.size, freeProjects.size,
	)
	val total = random.nextInt(counts.total.first, counts.total.last + 1)
	// The Events: as few as the others can't make up for, as many as leave the others their least.
	val eventRange = maxOf(counts.events.first, total - counts.landmarks.last - counts.projects.last)..
		minOf(counts.events.last, total - counts.landmarks.first - counts.projects.first)
	val eventCount = random.nextInt(eventRange.first, eventRange.last + 1)
	// Then the Landmarks the same way, of what's left, and the Projects are the rest. With no Projects to deal,
	// there's nothing to split, and no number drawn: so seeds deal as they did before there were Projects.
	val rest = total - eventCount
	val hasProjects = namedProjects.size + freeProjects.size > 0
	val landmarkCount = if (!hasProjects) rest else {
		val landmarkRange = maxOf(counts.landmarks.first, rest - counts.projects.last)..minOf(counts.landmarks.last, rest - counts.projects.first)
		random.nextInt(landmarkRange.first, landmarkRange.last + 1)
	}
	val events = freeEvents.shuffled(random).take(eventCount - namedEvents.size)
	val landmarks = freeLandmarks.shuffled(random).take(landmarkCount - namedLandmarks.size)
	val projects = if (!hasProjects) emptyList() else freeProjects.shuffled(random).take(rest - landmarkCount - namedProjects.size)
	return kingdomNames(buildKingdom(chosen, pool, random, size), chosenLandscapes + events + landmarks + projects)
}

private fun kingdomNames(piles: List<KingdomPile>, landscapes: List<Landscape>) =
	KingdomNames(piles, landscapes.filterIsInstance<Event>(), landscapes.filterIsInstance<Landmark>(), landscapes.filterIsInstance<Project>())

/** How many Kingdom piles a game has, the extra piles (Young Witch's Bane) not counted. */
const val KINGDOM_SIZE = 10

/** The most landscape cards (Events, Landmarks and Projects) a random game deals: the rules suggest no more than 2. */
const val MAX_LANDSCAPES = 2

/** The order a kingdom is listed in: by cost, then name. */
private fun inKingdomOrder(piles: List<KingdomPile>) = piles.sortedWith(compareBy({ it.printedCost.coins }, { it.printedCost.potions }, { it.name }))

/**
 * A kingdom of [size] cards: everything in [chosen], filled up with random cards from [pool].
 * If [size] or more cards are chosen, they're all used, and [random] isn't touched: so with all
 * the cards named, a seed replays exactly the same shuffles as a game created with `Random(seed)`.
 */
fun buildKingdom(chosen: List<KingdomPile>, pool: List<KingdomPile>, random: Random, size: Int = KINGDOM_SIZE): List<KingdomPile> {
	val missing = size - chosen.size
	val fill = if (missing <= 0) emptyList() else (pool - chosen.toSet()).shuffled(random).take(missing)
	return inKingdomOrder(chosen + fill)
}

/**
 * Reads expansion names, each one name ("BaseSet", "intrigue") as card names are read
 * ([parseCardNames]), and returns the cards of those expansions, each card once.
 *
 * @throws IllegalArgumentException for a name that matches no expansion, or more than one.
 */
fun parseExpansions(names: List<String>, expansions: Map<String, List<KingdomPile>>): List<KingdomPile> =
	expansionNames(names, expansions.keys).flatMap { expansions.getValue(it) }.distinct()

/**
 * The Events, the Landmarks or the Projects of the expansions in [names], read as [parseExpansions] reads
 * them: [landscapes] has each expansion's. `<T : Landscape>` makes it generic, like a Java generic
 * method, for either kind: a list of Events in, a list of Events out.
 */
fun <T : Landscape> parseExpansionLandscapes(
	names: List<String>,
	expansions: Map<String, List<KingdomPile>>,
	landscapes: Map<String, List<T>>,
): List<T> = expansionNames(names, expansions.keys).flatMap { landscapes[it].orEmpty() }.distinct()

/** The expansions in [names], each once, from [expansions]. */
private fun expansionNames(names: List<String>, expansions: Collection<String>): List<String> =
	readNames(names, { name -> expansions.firstOrNull { squash(it) == name } }) { word, start ->
		val matches = expansions.filter { squash(it).startsWith(start) }
		when (matches.size) {
			1 -> matches.single()
			0 -> throw IllegalArgumentException("No expansion called \"$word\". Choose from ${expansions.joinToString()}.")
			else -> throw IllegalArgumentException("\"$word\" could be ${matches.joinToString(" or ")}.")
		}
	}.distinct()

/**
 * Chooses the extra Kingdom piles the cards in the game ask for at setup ([GameRule.ExtraKingdomPile]:
 * Young Witch's Bane, Ferryman's pile), each at random among the cards in [pool] that aren't in
 * the game yet and cost what it says. A chosen card is in the game too, so its own extra pile is
 * chosen next (Ferryman's pile can be Young Witch, which then needs a Bane). With none asked
 * for, [random] isn't touched, so seeds for other kingdoms replay as before.
 *
 * The cards in [named] are the choice for the rules they're keyed by, wherever they come from
 * (not only [pool]); [random] is left alone for those, and no other pile is chosen at random to
 * be one of them. Only the rest are chosen at random, unless [atRandom] is false (`--exact`), when
 * there's no choosing left to do: a pile not named is an error, and [pool] and [random] aren't used.
 *
 * @throws IllegalArgumentException if no card in [pool] can be one, or a named card can't be the
 *   pile it's named for (it costs the wrong amount, or is in the game already), or is named for a
 *   rule no card in the game asks for, or a pile isn't named when none may be chosen at random.
 */
fun chooseExtraPiles(
	kingdom: List<KingdomPile>,
	pool: List<KingdomPile>,
	random: Random,
	named: Map<GameRule.ExtraKingdomPile, KingdomPile> = emptyMap(),
	atRandom: Boolean = true,
): Map<GameRule.ExtraKingdomPile, KingdomPile> {
	val chosen = linkedMapOf<GameRule.ExtraKingdomPile, KingdomPile>()
	while (true) {
		val inGame = kingdom + chosen.values
		val next = inGame.flatMap(::rulesOf).filterIsInstance<GameRule.ExtraKingdomPile>().firstOrNull { it !in chosen } ?: break
		val card = named[next]
		chosen[next] = if (card != null) {
			require(next.allows(card)) { "${card.name} can't be the $next." }
			require(card !in inGame) { "${card.name} is in the game already, so it can't be the $next." }
			card
		} else {
			require(atRandom) { "Nothing is left to chance, so the $next has to be named: --setup, as Card:Choice." }
			val candidates = pool.filter { next.allows(it) && it !in inGame && it !in named.values }
			require(candidates.isNotEmpty()) { "No unused card left to be the $next." }
			candidates[random.nextInt(candidates.size)]
		}
	}
	// `firstOrNull { }` on a map's keys: a named rule that never came up is one no card in the game asks for.
	named.keys.firstOrNull { it !in chosen }?.let { throw IllegalArgumentException("No card in the game asks for the $it.") }
	return chosen
}

/**
 * Whether a game with [kingdom] is played with Colonies (Platinum and Colony), as the setup rules
 * say: at random, in proportion to the kingdom's cards from [expansion] (Prosperity, its 1st
 * edition included). One kingdom card is picked at random, and Colonies are used if it's from
 * Prosperity. With no Prosperity cards there's no chance, and [random] isn't touched, so seeds
 * for such kingdoms replay as before.
 */
fun decideColonies(kingdom: List<KingdomPile>, expansion: Collection<KingdomPile>, random: Random): Boolean =
	randomCardIsFrom(kingdom, expansion, random)

/**
 * Whether a game with [kingdom] is played with Shelters, decided as Colonies are ([decideColonies]),
 * by the kingdom's cards from Dark Ages: with a kingdom card picked at random of its own.
 */
fun decideShelters(kingdom: List<KingdomPile>, random: Random): Boolean = randomCardIsFrom(kingdom, DARK_AGES, random)

/** Whether a kingdom card picked at random is from [expansion]. [random] is left alone if none is. */
private fun randomCardIsFrom(kingdom: List<KingdomPile>, expansion: Collection<KingdomPile>, random: Random): Boolean {
	if (kingdom.none { it in expansion }) return false
	return kingdom[random.nextInt(kingdom.size)] in expansion
}
