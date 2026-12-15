package dominion.game

/**
 * What scoring can see for one player: every card they have and where each one is. Scoring
 * cards work out their VP with this as `this` (see [Scored.victoryPoints]).
 *
 * The rules gather all your cards into your deck before scoring. We never actually move them,
 * which is what lets a card ask where it ended the game (Distant Lands). Every card counts as
 * "in your deck" for scoring, wherever it is: [cards] includes mats and set-aside cards.
 */
class ScoringScope internal constructor(override val game: Game, val player: Player) : CardQueries {
	/** Every card [player] has, wherever it is. */
	val cards: List<Card> = game.cardsOf(player)

	/** How many copies of each card: the multiset view of [cards]. */
	private val counts: Map<CardDef, Int> = cards.groupingBy { it.def }.eachCount()

	/** How many copies of [def] [player] has (Duke counts Duchies). */
	fun count(def: CardDef): Int = counts[def] ?: 0

	/** The other players, whose cards some Landmarks compare with [player]'s (Keep). */
	val otherPlayers: List<Player> get() = game.players - player

	/** How many copies of [def] [owner] has: another player's, to compare (Keep). */
	fun count(def: CardDef, owner: Player): Int = if (owner == player) count(def) else game.cardsOf(owner).count { it.def == def }

	/** The Supply pile [def] belongs to, empty or not, or null if it has none (Tower, Obelisk). */
	fun pileOf(def: CardDef): SupplyPile? = game.supply.homePileOf(def)

	val tavernMat: Zone get() = player.tavernMat

	/** Where [card] is at the end of the game. */
	fun zoneOf(card: Card): Zone? = game.zoneOf(card)

	/** [player]'s total: the VP of every Scored card they have, plus their VP tokens, plus what the Landmarks give. */
	internal fun total(): Int = player.vpTokens + fromLandmarks() + cards.sumOf { card ->
		val scored = card.def as? Scored ?: return@sumOf 0
		with(scored) { victoryPoints(card) } // victoryPoints is an extension on ScoringScope, which `this` is
	}

	/** What the game's Landmarks give [player] when scoring (Palace), which can be fewer than none (Wall). */
	internal fun fromLandmarks(): Int = game.landmarks.sumOf { with(it) { victoryPoints() } }
}
