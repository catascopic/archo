package dominion.game

/**
 * Adventures' two tokens that work against their player, each kept as one of the player's
 * [Extension]s: what the game reads when they get +$ ([Turn.giveBonus]) or draw ([Game.draw]).
 * Rules § IV, "Adventures tokens", and each token's own entry.
 */
enum class MinusToken { COIN, CARD }

/**
 * A player's −$1 token (Bridge Troll; Ball later). While they have it, the next time they get +$
 * (+$1 or more: from a card, a Treasure or a Coffers token, on anyone's turn) they get $1 less,
 * and it goes back. +$0 leaves it. Taking it again while they have it does nothing.
 */
class MinusCoinToken : Extension {
	var held = false
		internal set

	override fun shown() = listOfNotNull(if (held) "-\$1 token: taken (\$1 off the next +\$)" else null)
}

/**
 * A player's −1 Card token (Relic; Raid and Borrow later). While it's on their deck, the next time
 * they're told to draw (+Cards, "draw", Clean-up's new hand), they remove it instead of drawing
 * the first card, even with no cards to draw. Revealing or looking at cards leaves it. Putting it
 * there again while it's there does nothing.
 */
class MinusCardToken : Extension {
	var onDeck = false
		internal set

	override fun shown() = listOfNotNull(if (onDeck) "-1 Card token: on the deck (one card fewer at the next draw)" else null)
}

/**
 * Adventures' tokens a player puts on Supply piles, one of each per player: the four "+" tokens,
 * which give their bonus first whenever their player plays a card from that pile (Pathfinding,
 * Lost Arts, Seaway, Training, Teacher); the −$2 cost token, which makes cards from it cost $2 less
 * on their player's turns (Ferry); and the Trashing token, which lets its player trash a card from
 * their hand when they gain a card from it (Plan). Rules § IV, "Adventures tokens", and each one's
 * entry. Where each player's are is a [PileTokens].
 *
 * An `enum class` can have properties, set by each constant's constructor call, like a Java enum's.
 */
enum class PileToken(override val label: String, val bonus: Bonus? = null) : Labeled {
	PLUS_CARD("+1 Card token", Bonus.CARDS),
	PLUS_ACTION("+1 Action token", Bonus.ACTIONS),
	PLUS_BUY("+1 Buy token", Bonus.BUYS),
	PLUS_COIN("+\$1 token", Bonus.COINS),
	MINUS_COST("-\$2 cost token"),
	TRASHING("Trashing token"),
	;

	companion object {
		/** The four that give a bonus, which Teacher moves. */
		val PLUS: List<PileToken> = entries.filter { it.bonus != null }
	}
}

/**
 * Which Supply pile each of a player's [PileToken]s is on, for those they've put out. A token stays
 * on its pile when the cards leave it, the pile empty included, and moves only when the player
 * puts it on another one. What the tokens do is worked out from here each time it's asked
 * ([pileTokenAbility]), so moving one is all it takes.
 */
class PileTokens : Extension {
	private val where = LinkedHashMap<PileToken, SupplyPile>()

	/** Each token put out so far, with its pile. */
	val placed: Map<PileToken, SupplyPile> get() = where

	/** The pile [token] is on, if it's been put on one. */
	fun pileOf(token: PileToken): SupplyPile? = where[token]

	/** This player's tokens on [pile]. */
	fun on(pile: SupplyPile): List<PileToken> = PileToken.entries.filter { where[it] === pile }

	internal fun put(token: PileToken, pile: SupplyPile) {
		where[token] = pile
	}

	override fun shown() = where.entries.map { (token, pile) -> "${token.label} on ${cardToken(pile.name)}" }
}

/**
 * A player's Estate token (Inheritance), on [card]: an Action they set aside from the Supply,
 * which stays theirs, set aside, for the rest of the game. During their turns, every Estate
 * (anyone's, wherever it is) is also a Command Action ([Game.typesOf]), whose play plays the card
 * with the Estate token of whoever plays it, leaving it there ([playCardWithEstateToken]).
 */
class EstateToken : Extension {
	var card: Card? = null
		internal set

	override fun shown() = listOfNotNull(card?.let { "Estate token on ${it.token} (on their turns, ${pluralOf(cardToken("Estate"))} play it)" })
}

/** Whether Estates are Command Actions right now: during the turn of a player with their Estate token out. */
internal fun Game.estatesAreActions(): Boolean = currentTurn?.player?.extensions?.get<EstateToken>()?.card != null

/**
 * What an Estate does when it's played as an Action: plays the card with its player's Estate
 * token, leaving it where it is. Without one (another player's turn made it an Action), nothing.
 */
internal suspend fun Play.playCardWithEstateToken() {
	val card = player.extensions.get<EstateToken>()?.card ?: return
	playLeavingIt(card)
}

/** One Supply pile a token can be moved to: the option a player picks it by, which a bot can judge by both. */
data class PileForToken(val token: PileToken, val pile: SupplyPile) : Labeled {
	override val label: String get() = cardToken(pile.name)
}

/**
 * A player's Journey token: face up or face down. It starts face up, and Giant and Ranger turn
 * it over each time they're played, whatever turned it last. Kept with the player, and shown
 * in their status once it's been used.
 */
class JourneyToken : Extension {
	var faceUp = true
		private set

	/** Turns the token over, and says whether it's face up now. */
	fun turnOver(): Boolean {
		faceUp = !faceUp
		return faceUp
	}

	override fun shown() = listOf("Journey token: face ${if (faceUp) "up" else "down"}")
}

/**
 * What [token] on [pile] does for this scope's player, said as the abilities a card says
 * ([Game.abilitiesInEffect] works it out afresh each time, as for a rule). Nothing here keeps the
 * scope: the trigger's code gets its own.
 */
internal fun OngoingScope.pileTokenAbility(token: PileToken, pile: SupplyPile) {
	val fromIt = fromPile(pile)
	when (token) {
		PileToken.PLUS_CARD, PileToken.PLUS_ACTION, PileToken.PLUS_BUY, PileToken.PLUS_COIN ->
			firstGetWhenPlaying(fromIt, token.bonus!!)
		// "On your turns": worked out each time, so it holds exactly while it's this player's turn.
		PileToken.MINUS_COST -> if (game.currentTurn?.player == player) reduceCosts(2, fromIt)
		PileToken.TRASHING ->
			whenGains(player, condition = { gained -> game.supply.homePileOf(gained.card.def) === pile }) {
				trashFromHand(0, 1)
			}
	}
}

/**
 * Empires' common tokens put on Supply piles: VP tokens (Farmers' Market, Temple and Wild Hunt add
 * them to their own piles) and Debt tokens (Tax). They're nobody's, so all a pile has of them is a
 * count of each ([CommonTokensOnPile]). Rules § II, "Common tokens".
 */
enum class CommonToken(val label: String) { VP("VP"), DEBT("Debt") }

/**
 * The [CommonToken]s on one Supply pile, kept with it ([SupplyPile.extensions]) and shown in its
 * notes ("3 VP"). Card code adds and takes them with [PlayerScope.addTokens] and
 * [PlayerScope.takeTokens], which log it; a setup puts them there with [add].
 */
class CommonTokensOnPile : Extension {
	private val counts = mutableMapOf<CommonToken, Int>()

	fun count(token: CommonToken): Int = counts[token] ?: 0

	/** Puts [amount] more [token]s here. */
	fun add(token: CommonToken, amount: Int) {
		counts[token] = count(token) + amount
	}

	/** Takes every [token] off, and returns how many there were. */
	internal fun takeAll(token: CommonToken): Int = count(token).also { counts.remove(token) }

	override fun shown() =
		listOfNotNull(CommonToken.entries.filter { count(it) > 0 }.joinToString { "${count(it)} ${it.label}" }.ifEmpty { null })
}

// ---- What card code does with tokens on Supply piles and the Estate token: extensions of PlayerScope ----

/** The Action Supply piles, empty ones too: where the Adventures tokens go. A split pile counts by its Randomizer's types. */
val PlayerScope.actionSupplyPiles: List<SupplyPile> get() = game.supply.piles.filter { CardType.ACTION in it.types }

/**
 * Sets [card] aside, face up, and moves this player's Estate token to it (Inheritance): it
 * stays theirs, and on their turns their Estates play it ([EstateToken]).
 */
fun PlayerScope.moveEstateToken(to: Card) {
	setAsideFaceUp(to, "set aside with the Estate token")
	player.extensions.getOrPut(::EstateToken).card = to
	game.record(GameEvent.EstateTokenMoved(player.id, to.def))
}

/** This player's tokens on [pile]. */
fun PlayerScope.tokensOn(pile: SupplyPile): List<PileToken> = player.extensions.get<PileTokens>()?.on(pile).orEmpty()

/** Puts this player's [token] on [to], from wherever it was. */
fun PlayerScope.moveToken(token: PileToken, to: SupplyPile) {
	player.extensions.getOrPut(::PileTokens).put(token, to)
	game.record(GameEvent.PileTokenMoved(player.id, token, to.name))
}

/**
 * This player moves their [token] to one of [piles] they choose, by default any Action Supply
 * pile (Lost Arts). Returns the pile, or null with none to choose from.
 */
suspend fun PlayerScope.moveToken(token: PileToken, piles: List<SupplyPile> = actionSupplyPiles): SupplyPile? {
	if (piles.isEmpty()) return null
	// The move is logged, so the choice needn't be.
	val options = piles.map { PileForToken(token, it) }
	val choice = OptionChoice("Move your ${token.label} to a pile", options.map { Option(it.label, it) })
	val pile = choose(options, choice, inLog = false).pile
	moveToken(token, pile)
	return pile
}
