package dominion.cli

import dominion.cards.DARK_AGES
import dominion.cards.rulesOf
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
fun parseCardNames(text: String, cards: List<KingdomPile>): List<KingdomPile> {
	val squashed = cards.associateBy { squash(it.name) }
	// The cards in piles not named after them (Sir Martin, in the Knights), which are chosen by the pile.
	val inOtherPiles = cards.flatMap { pile -> pile.kinds.filter { it.name != pile.name }.map { squash(it.name) to (it to pile) } }.toMap()
	val words = text.split(',', ' ', '\t').filter { it.isNotBlank() }
	val found = mutableListOf<KingdomPile>()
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
		// ...or a card that can't be chosen on its own...
		val ofPile = (words.size downTo i + 1).firstNotNullOfOrNull { end -> inOtherPiles[squash(words.subList(i, end).joinToString(""))] }
		if (ofPile != null) {
			val (card, pile) = ofPile
			throw IllegalArgumentException("$card can't be chosen on its own: it's in the ${pile.name} pile, so choose \"${pile.name}\".")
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
	return found.distinct()
}

private fun squash(name: String) = name.lowercase().filter { it.isLetter() }

/**
 * A kingdom of [size] cards: everything in [chosen], filled up with random cards from [pool].
 * If [size] or more cards are chosen, they're all used, and [random] isn't touched: so with all
 * the cards named, a seed replays exactly the same shuffles as a game created with `Random(seed)`.
 */
fun buildKingdom(chosen: List<KingdomPile>, pool: List<KingdomPile>, random: Random, size: Int = 10): List<KingdomPile> {
	val missing = size - chosen.size
	val fill = if (missing <= 0) emptyList() else (pool - chosen.toSet()).shuffled(random).take(missing)
	return (chosen + fill).sortedWith(compareBy({ it.printedCost }, { it.potion }, { it.name }))
}

/**
 * Reads expansion names typed by a person ("BaseSet Intrigue", or "base, intrigue") and returns
 * the cards of those expansions, each card once. Names match like card names: case and spaces
 * don't matter, and a unique start is enough.
 *
 * @throws IllegalArgumentException for a name that matches no expansion, or more than one.
 */
fun parseExpansions(text: String, expansions: Map<String, List<KingdomPile>>): List<KingdomPile> {
	val words = text.split(',', ' ', '\t').filter { it.isNotBlank() }
	val names = mutableListOf<String>()
	var i = 0
	while (i < words.size) {
		// The longest run of words that spells a full name exactly ("base set"), if any...
		val exact = (words.size downTo i + 1).firstNotNullOfOrNull { end ->
			val spelled = squash(words.subList(i, end).joinToString(""))
			expansions.keys.firstOrNull { squash(it) == spelled }?.let { it to end }
		}
		if (exact != null) {
			names += exact.first
			i = exact.second
			continue
		}
		// ...otherwise the one name that starts with this word.
		val word = words[i]
		val wanted = squash(word)
		val matches = expansions.keys.filter { squash(it).startsWith(wanted) }
		names += when (matches.size) {
			1 -> matches.single()
			0 -> throw IllegalArgumentException("No expansion called \"$word\". Choose from ${expansions.keys.joinToString()}.")
			else -> throw IllegalArgumentException("\"$word\" could be ${matches.joinToString(" or ")}.")
		}
		i += 1
	}
	return names.distinct().flatMap { expansions.getValue(it) }.distinct()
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
