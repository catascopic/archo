package dominion.game

import dominion.card.CardDef
import dominion.card.Scored

/**
 * What scoring can see for one player: every card they have and where each one is. Scoring
 * cards work out their VP with this as `this` (see [Scored.victoryPoints]).
 *
 * The rules gather all your cards into your deck before scoring. We never actually move them,
 * which is what lets a card ask where it ended the game (Distant Lands). Every card counts as
 * "in your deck" for scoring, wherever it is: [cards] includes mats and set-aside cards.
 */
class ScoringScope internal constructor(override val game: Game, val player: PlayerState) : CardQueries {
	/** Every card [player] has, wherever it is. */
	val cards: List<CardInstance> = game.cardsOf(player)

	/** How many copies of each card: the multiset view of [cards]. */
	private val counts: Map<CardDef, Int> = cards.groupingBy { it.def }.eachCount()

	/** How many copies of [def] [player] has (Duke counts Duchies). */
	fun count(def: CardDef): Int = counts[def] ?: 0

	val tavernMat: Zone get() = player.tavernMat

	/** Where [card] is at the end of the game. */
	fun zoneOf(card: CardInstance): Zone? = game.zoneOf(card)

	/** [player]'s total: the VP of every Scored card they have, plus their VP tokens. */
	internal fun total(): Int = player.vpTokens + cards.sumOf { card ->
		val scored = card.def as? Scored ?: return@sumOf 0
		with(scored) { victoryPoints(card) } // victoryPoints is an extension on ScoringScope, which `this` is
	}
}
