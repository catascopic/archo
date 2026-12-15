package dominion.cli

import dominion.cards.DARK_AGES
import dominion.cards.rulesOf
import dominion.game.Event
import dominion.game.KingdomPile
import dominion.game.GameRule
import kotlin.random.Random

/**
 * Reads the names of Kingdom piles typed by a person: "witch, throne room, moat", or the same
 * without commas.
 *
 * Case and spaces don't matter, and the start of a name is enough if only one card starts that
 * way ("throne" for Throne Room). Commas are optional because PowerShell turns `witch,moat` into
 * two separate arguments, so a name with a space in it has to be recognized from its words.
 *
 * A card from a pile of several (Sir Martin, in the Knights) isn't a pile of its own, so naming
 * one says to name its pile instead.
 *
 * @throws IllegalArgumentException for a name that matches no pile, or more than one.
 */
fun parseCardNames(text: String, cards: List<KingdomPile>): List<KingdomPile> = parseKingdomNames(text, cards, emptyList()).piles

/** The Kingdom piles and the Events named for a game ([parseKingdomNames]). */
data class KingdomNames(val piles: List<KingdomPile>, val events: List<Event>)

/**
 * Reads the names of Kingdom piles and Events typed by a person, together: "witch, moat,
 * travelling fair". Read as [parseCardNames] reads card names, with [events] among them.
 *
 * @throws IllegalArgumentException for a name that matches nothing, or more than one thing.
 */
fun parseKingdomNames(text: String, cards: List<KingdomPile>, events: List<Event>): KingdomNames {
	// Piles and Events in one map, so a name is looked up among both. `Any` is Kotlin's Object.
	val squashed: Map<String, Any> = cards.associateBy { squash(it.name) } + events.associateBy { squash(it.name) }
	// The cards in piles not named after them (Sir Martin, in the Knights), which are chosen by the pile.
	val inOtherPiles = cards.flatMap { pile -> pile.kinds.filter { it.name != pile.name }.map { squash(it.name) to (it to pile) } }.toMap()
	val words = text.split(',', ' ', '\t').filter { it.isNotBlank() }
	val found = mutableListOf<Any>()
	var i = 0
	while (i < words.size) {
		// The longest run of words that spells a full name exactly ("council room"), if any...
		val exact = (words.size downTo i + 1).firstNotNullOfOrNull { end ->
			squashed[squash(words.subList(i, end).joinToString(""))]?.let { it to end }
		}
		if (exact != null) {
			found += exact.first
			i = exact.second
			continue
		}
		// ...or a card in a pile named after something else: the card a pile is named after first
		// chooses it ("encampment" for Encampment/Plunder), but any other can't be chosen on its own...
		val ofPile = (words.size downTo i + 1).firstNotNullOfOrNull { end ->
			inOtherPiles[squash(words.subList(i, end).joinToString(""))]?.let { it to end }
		}
		if (ofPile != null) {
			val (named, end) = ofPile
			val (card, pile) = named
			require(squash(pile.name).startsWith(squash(card.name))) {
				"$card can't be chosen on its own: it's in the ${pile.name} pile, so choose \"${pile.name}\"."
			}
			found += pile
			i = end
			continue
		}
		// ...otherwise the one card whose name starts with this word.
		val word = words[i]
		val matches = squashed.filterKeys { it.startsWith(squash(word)) }.values
		found += when (matches.size) {
			1 -> matches.single()
			0 -> throw IllegalArgumentException("No card called \"$word\".")
			else -> throw IllegalArgumentException("\"$word\" could be ${matches.joinToString(" or ")}.")
		}
		i += 1
	}
	val distinct = found.distinct()
	// `filterIsInstance` keeps the elements of one type, and its result is a list of that type.
	return KingdomNames(distinct.filterIsInstance<KingdomPile>(), distinct.filterIsInstance<Event>())
}

private fun squash(name: String) = name.lowercase().filter { it.isLetter() }

/**
 * A kingdom of [size] cards and its Events: everything in [chosen] and [chosenEvents], the
 * kingdom filled up with random cards from [pool], and the Events with those dealt along the way
 * from [eventPool]. As the rules suggest, the Events are shuffled in with the cards, and those that
 * come up before the kingdom is full are used, no more than 2 in all (Rules § "Preparation").
 * Named Events count towards the 2; more than 2 named are all used.
 *
 * With no Events to deal (an empty [eventPool], or 2 named), it's [buildKingdom]: the same
 * shuffle, so seeds replay as before for pools without Events. With the kingdom all named,
 * [random] isn't touched and no Events are dealt.
 */
fun buildKingdom(
	chosen: List<KingdomPile>,
	chosenEvents: List<Event>,
	pool: List<KingdomPile>,
	eventPool: List<Event>,
	random: Random,
	size: Int = 10,
): KingdomNames {
	val eventsWanted = MAX_EVENTS - chosenEvents.size
	val missing = size - chosen.size
	if (eventPool.isEmpty() || eventsWanted <= 0 || missing <= 0) {
		return KingdomNames(buildKingdom(chosen, pool, random, size), chosenEvents)
	}
	val dealt = ((pool - chosen.toSet()) + (eventPool - chosenEvents.toSet())).shuffled(random)
	val piles = mutableListOf<KingdomPile>()
	val events = mutableListOf<Event>()
	for (next in dealt) {
		if (piles.size == missing) break
		when (next) {
			is KingdomPile -> piles += next
			is Event -> if (events.size < eventsWanted) events += next
		}
	}
	return KingdomNames(inKingdomOrder(chosen + piles), chosenEvents + events)
}

/** The most Events a random game deals: the rules suggest no more than 2 landscape cards. */
const val MAX_EVENTS = 2

/** The order a kingdom is listed in: by cost, then name. */
private fun inKingdomOrder(piles: List<KingdomPile>) = piles.sortedWith(compareBy({ it.printedCost.coins }, { it.printedCost.potions }, { it.name }))

/**
 * A kingdom of [size] cards: everything in [chosen], filled up with random cards from [pool].
 * If [size] or more cards are chosen, they're all used, and [random] isn't touched: so with all
 * the cards named, a seed replays exactly the same shuffles as a game created with `Random(seed)`.
 */
fun buildKingdom(chosen: List<KingdomPile>, pool: List<KingdomPile>, random: Random, size: Int = 10): List<KingdomPile> {
	val missing = size - chosen.size
	val fill = if (missing <= 0) emptyList() else (pool - chosen.toSet()).shuffled(random).take(missing)
	return inKingdomOrder(chosen + fill)
}

/**
 * Reads expansion names typed by a person ("BaseSet Intrigue", or "base, intrigue") and returns
 * the cards of those expansions, each card once. Names match like card names: case and spaces
 * don't matter, and a unique start is enough.
 *
 * @throws IllegalArgumentException for a name that matches no expansion, or more than one.
 */
fun parseExpansions(text: String, expansions: Map<String, List<KingdomPile>>): List<KingdomPile> =
	expansionNames(text, expansions.keys).flatMap { expansions.getValue(it) }.distinct()

/** The Events of the expansions named in [text], read as [parseExpansions] reads them: [events] has each expansion's. */
fun parseExpansionEvents(text: String, expansions: Map<String, List<KingdomPile>>, events: Map<String, List<Event>>): List<Event> =
	expansionNames(text, expansions.keys).flatMap { events[it].orEmpty() }.distinct()

/** The expansions named in [text], each once, from [expansions]. */
private fun expansionNames(text: String, expansions: Collection<String>): List<String> {
	val words = text.split(',', ' ', '\t').filter { it.isNotBlank() }
	val names = mutableListOf<String>()
	var i = 0
	while (i < words.size) {
		// The longest run of words that spells a full name exactly ("base set"), if any...
		val exact = (words.size downTo i + 1).firstNotNullOfOrNull { end ->
			val spelled = squash(words.subList(i, end).joinToString(""))
			expansions.firstOrNull { squash(it) == spelled }?.let { it to end }
		}
		if (exact != null) {
			names += exact.first
			i = exact.second
			continue
		}
		// ...otherwise the one name that starts with this word.
		val word = words[i]
		val wanted = squash(word)
		val matches = expansions.filter { squash(it).startsWith(wanted) }
		names += when (matches.size) {
			1 -> matches.single()
			0 -> throw IllegalArgumentException("No expansion called \"$word\". Choose from ${expansions.joinToString()}.")
			else -> throw IllegalArgumentException("\"$word\" could be ${matches.joinToString(" or ")}.")
		}
		i += 1
	}
	return names.distinct()
}

/**
 * Chooses the extra Kingdom piles the cards in the game ask for at setup ([GameRule.ExtraKingdomPile]:
 * Young Witch's Bane, Ferryman's pile), each at random among the cards in [pool] that aren't in
 * the game yet and cost what it says. A chosen card is in the game too, so its own extra pile is
 * chosen next (Ferryman's pile can be Young Witch, which then needs a Bane). With none asked
 * for, [random] isn't touched, so seeds for other kingdoms replay as before.
 *
 * @throws IllegalArgumentException if no card in [pool] can be one.
 */
fun chooseExtraPiles(kingdom: List<KingdomPile>, pool: List<KingdomPile>, random: Random): Map<GameRule.ExtraKingdomPile, KingdomPile> {
	val chosen = linkedMapOf<GameRule.ExtraKingdomPile, KingdomPile>()
	while (true) {
		val inGame = kingdom + chosen.values
		val next = inGame.flatMap(::rulesOf).filterIsInstance<GameRule.ExtraKingdomPile>().firstOrNull { it !in chosen }
			?: return chosen
		val candidates = pool.filter { next.allows(it) && it !in inGame }
		require(candidates.isNotEmpty()) { "No unused card left to be the $next." }
		chosen[next] = candidates[random.nextInt(candidates.size)]
	}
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
