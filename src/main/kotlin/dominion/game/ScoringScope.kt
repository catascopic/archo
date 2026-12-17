package dominion.game

/**
 * One source of a player's VP, for the end of the game's breakdown: [count] of [name], each worth
 * [each] (more than one copy of a card can be worth different amounts, then they're separate
 * sources). [kind] says what [name] is, and [card] is the card when it's one, to list and color it
 * as cards are.
 */
class ScoreSource(val name: String, val kind: Kind, val count: Int, val each: Int, val card: CardDef? = null) {
	enum class Kind { CARD, LANDMARK, VP_TOKENS, STATE }

	val total: Int get() = count * each
}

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

	/** [player]'s total: the VP of every Scored card they have, plus their VP tokens, plus what the Landmarks and their States give. */
	internal fun total(): Int = sources().sumOf { it.total }

	/**
	 * Where [player]'s VP come from, each source once: their VP tokens, each Landmark that gives
	 * them VP, each State they have that scores (Miserable), and their cards, the copies of one card worth the same together (so Distant Lands on
	 * the Tavern mat and off it are two). Anything worth nothing is left out. The totals add up to [total].
	 */
	internal fun sources(): List<ScoreSource> = buildList {
		if (player.vpTokens != 0) add(ScoreSource("VP tokens", ScoreSource.Kind.VP_TOKENS, player.vpTokens, 1))
		for (landmark in game.landmarks) {
			val vp = with(landmark) { victoryPoints() }
			if (vp != 0) add(ScoreSource(landmark.name, ScoreSource.Kind.LANDMARK, 1, vp))
		}
		// The States they have that score (Miserable: −2).
		for (state in player.states) {
			if (state.victoryPoints != 0) add(ScoreSource(state.name, ScoreSource.Kind.STATE, 1, state.victoryPoints))
		}
		val worths = cards.mapNotNull { card ->
			val scored = card.def as? Scored ?: return@mapNotNull null
			card.def to with(scored) { worth(card) } // worth is an extension on ScoringScope, which `this` is
		}
		// Pairs of (card, worth) count as one key, since a Pair compares by its two halves.
		for ((key, count) in worths.groupingBy { it }.eachCount()) {
			val (def, worth) = key
			if (worth != 0) add(ScoreSource(def.name, ScoreSource.Kind.CARD, count, worth, def))
		}
	}

	/** What the game's Landmarks give [player] when scoring (Palace), which can be fewer than none (Wall). */
	internal fun fromLandmarks(): Int = game.landmarks.sumOf { with(it) { victoryPoints() } }
}
