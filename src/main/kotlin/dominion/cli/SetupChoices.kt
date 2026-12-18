package dominion.cli

import dominion.cards.BOONS
import dominion.cards.Ruins
import dominion.cards.rulesOf
import dominion.game.Event
import dominion.game.GameRule
import dominion.game.KingdomPile
import dominion.game.Landmark

/**
 * What `--setup` names: the choices a game's setup would otherwise make at random. Each is typed
 * `Card:Choice`, such as `YoungWitch:Moat` (or `Bane:Moat`, after what's chosen),
 * `Ferryman:Fortress`, `Obelisk:ThroneRoom`.
 *
 * [extraPiles] are the cards named for Young Witch's Bane and Ferryman's pile, [pileChoices] the
 * Supply piles (by name) named for Obelisk, and [boonChoices] the Boons (by name) named for Druid, which
 * is named once for each: `Druid:TheSkysGift Druid:TheSunsGift Druid:TheFlamesGift`. [implied] is what naming them brings into the game, as
 * if named with `--cards`: the card or Landmark that has the choice (naming a Bane brings Young
 * Witch), and Obelisk's pile, which has to be in the Supply, unless it's the Bane, which already is.
 */
class SetupChoices(
	val extraPiles: Map<GameRule.ExtraKingdomPile, KingdomPile> = emptyMap(),
	val pileChoices: Map<GameRule.SupplyPileChoice, String> = emptyMap(),
	val boonChoices: Map<GameRule.BoonsSetAside, List<String>> = emptyMap(),
	val implied: KingdomNames = KingdomNames(emptyList(), emptyList()),
) {
	companion object {
		/** No choices named: the game's setup chooses them all at random. */
		val NONE = SetupChoices()
	}
}

/**
 * A card or Landmark that asks for a choice at setup, and the [rule] it asks for. Each is known by
 * the [owner]'s name and the rule's ("YoungWitch", "Bane").
 */
private class Chooser(val rule: GameRule, val owner: Any, val names: List<String>)

private fun ruleName(rule: GameRule) = rule.toString()

/** Every [Chooser] among [cards], [events] and [landmarks]. */
private fun choosersAmong(cards: List<KingdomPile>, events: List<Event>, landmarks: List<Landmark>): List<Chooser> {
	// `flatMap` makes a list from each element's list and joins them: Python's nested comprehension.
	val ofCards = cards.flatMap { pile ->
		rulesOf(pile).filter { it is GameRule.ExtraKingdomPile || it is GameRule.BoonsSetAside }.map { Chooser(it, pile, listOf(pile.name, ruleName(it))) }
	}
	val ofEvents = events.flatMap { event ->
		event.inGamesUsingThis.filterIsInstance<GameRule.SupplyPileChoice>().map { Chooser(it, event, listOf(event.name, it.name)) }
	}
	val ofLandmarks = landmarks.flatMap { landmark ->
		landmark.inGamesUsingThis.filterIsInstance<GameRule.SupplyPileChoice>().map { Chooser(it, landmark, listOf(landmark.name, it.name)) }
	}
	return ofCards + ofEvents + ofLandmarks
}

/**
 * Reads [words], each one `Card:Choice` (a comma separates them too, and a choice after one with no card of its own is for the same card: `Druid:A,B,C`), as [SetupChoices]. The card is
 * read like a card name, by its start if only one has it, among those that choose something, or it's
 * what's chosen ("bane"). The choice is read as a card name, and for Obelisk's pile may also be
 * the Ruins ("ruins").
 *
 * @throws IllegalArgumentException for a word that isn't that, a name that's none of those, or
 *   something chosen twice. Whether a choice can be made in the game (a Bane costing $2 or $3, a pile
 *   in the Supply) is checked when the game is set up.
 */
fun parseSetupChoices(words: List<String>, cards: List<KingdomPile>, events: List<Event>, landmarks: List<Landmark>): SetupChoices {
	val choosers = choosersAmong(cards, events, landmarks)
	val extraPiles = linkedMapOf<GameRule.ExtraKingdomPile, KingdomPile>()
	val pileChoices = linkedMapOf<GameRule.SupplyPileChoice, String>()
	val boonChoices = linkedMapOf<GameRule.BoonsSetAside, MutableList<String>>()
	val owners = mutableListOf<Any>()
	val supplyTargets = mutableListOf<KingdomPile>()
	// A comma separates choices, and one with no colon goes on the card before it: Druid:TheSkysGift,TheSunsGift.
	var previousCard: String? = null
	val pieces = words.flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
	val spelledOut = pieces.map { piece ->
		if (':' in piece) {
			previousCard = piece.substringBefore(':').trim()
			piece
		} else {
			"${previousCard ?: throw IllegalArgumentException("\"$piece\" isn't a setup choice: write the card, a colon, then what's chosen (YoungWitch:Moat).")}:$piece"
		}
	}
	for (word in spelledOut) {
		val sides = word.split(':').map { it.trim() }
		require(sides.size == 2 && sides.all { squash(it).isNotEmpty() }) {
			"\"$word\" isn't a setup choice: write the card, a colon, then what's chosen (YoungWitch:Moat)."
		}
		val chooser = chooserNamed(sides[0], choosers)
		// Several Boons are set aside, so those are named one at a time; anything else is chosen once.
		require(chooser.rule is GameRule.BoonsSetAside || (chooser.rule !in extraPiles && chooser.rule !in pileChoices)) { "${chooser.rule} is chosen twice." }
		owners += chooser.owner
		when (val rule = chooser.rule) {
			is GameRule.ExtraKingdomPile -> extraPiles[rule] = parseCardNames(listOf(sides[1]), cards).single()
			is GameRule.SupplyPileChoice ->
				if (squash(sides[1]) == squash(Ruins.name)) {
					pileChoices[rule] = Ruins.name
				} else {
					val pile = parseCardNames(listOf(sides[1]), cards).single()
					pileChoices[rule] = pile.name
					supplyTargets += pile
				}
			is GameRule.BoonsSetAside -> {
				val boon = boonNamed(sides[1])
				val named = boonChoices.getOrPut(rule) { mutableListOf() }
				require(boon !in named) { "$boon is chosen twice for $rule." }
				require(named.size < rule.count) { "$rule are ${rule.count}, and more are named." }
				named += boon
			}
			else -> throw IllegalStateException("$rule is no setup choice")
		}
	}
	// Obelisk's pile has to be in the Supply: a Bane is, so it needs nothing more, but other cards are
	// in the game only if they're in the kingdom.
	val banes = extraPiles.filterKeys { it.inSupply }.values
	val implied = KingdomNames(
		piles = (owners.filterIsInstance<KingdomPile>() + supplyTargets.filter { it !in banes }).distinct(),
		events = owners.filterIsInstance<Event>().distinct(),
		landmarks = owners.filterIsInstance<Landmark>().distinct(),
	)
	return SetupChoices(extraPiles, pileChoices, boonChoices, implied)
}

/** The name of the one Boon [text] names: its name as one word, with or without "The", or the start of it if only one has it. */
private fun boonNamed(text: String): String {
	val wanted = squash(text)
	val matches = BOONS.filter { squash(it.name) == wanted || squash(it.name).removePrefix("the") == wanted }
		.ifEmpty { BOONS.filter { squash(it.name).startsWith(wanted) || squash(it.name).removePrefix("the").startsWith(wanted) } }
	return when (matches.size) {
		1 -> matches.single().name
		0 -> throw IllegalArgumentException("No Boon called \"$text\".")
		else -> throw IllegalArgumentException("\"$text\" could be ${matches.joinToString(" or ") { it.name }}.")
	}
}

/**
 * The Boons the cards in a game with [kingdom] set aside ([GameRule.BoonsSetAside]: Druid's) that
 * [chosen] doesn't name in full: the ones that would be left to chance, with how many are missing.
 */
fun unchosenBoons(kingdom: List<KingdomPile>, chosen: Map<GameRule.BoonsSetAside, List<String>>): List<Pair<GameRule.BoonsSetAside, Int>> =
	kingdom.flatMap(::rulesOf).filterIsInstance<GameRule.BoonsSetAside>().distinct()
		.map { it to it.count - chosen[it].orEmpty().size }.filter { (_, missing) -> missing > 0 }

/**
 * The Supply piles the cards in a game with [kingdom], [events] and [landmarks] choose among
 * ([GameRule.SupplyPileChoice]: Obelisk's) that [chosen] doesn't name: the ones that would be left to chance.
 */
fun unchosenSupplyPiles(
	kingdom: List<KingdomPile>,
	events: List<Event>,
	landmarks: List<Landmark>,
	chosen: Map<GameRule.SupplyPileChoice, String>,
): List<GameRule.SupplyPileChoice> =
	(kingdom.flatMap(::rulesOf) + events.flatMap { it.inGamesUsingThis } + landmarks.flatMap { it.inGamesUsingThis })
		.filterIsInstance<GameRule.SupplyPileChoice>().distinct().filter { it !in chosen }

/** The one chooser [text] names: exactly, or else by the start of one name. */
private fun chooserNamed(text: String, choosers: List<Chooser>): Chooser {
	val wanted = squash(text)
	val exact = choosers.filter { chooser -> chooser.names.any { squash(it) == wanted } }
	// Several names of one rule are one chooser ("Young Witch" and "Bane"), so ones for the same rule don't make it ambiguous.
	val matches = exact.ifEmpty { choosers.filter { chooser -> chooser.names.any { squash(it).startsWith(wanted) } } }.distinctBy { it.rule }
	return when (matches.size) {
		1 -> matches.single()
		0 -> throw IllegalArgumentException(
			"\"$text\" has no choice to make at setup. Choose from ${choosers.map { it.names.first() }.distinct().joinToString()}.",
		)
		else -> throw IllegalArgumentException("\"$text\" could be ${matches.joinToString(" or ") { it.names.first() }}.")
	}
}
