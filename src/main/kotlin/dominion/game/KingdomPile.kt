package dominion.game

/**
 * A pile a kingdom is made of, known by its Randomizer card: what's chosen for a game (`--cards`,
 * a random kingdom, Young Witch's Bane). Almost every one is a [KingdomCard], a pile of copies of
 * itself. A few are piles of differently named cards ([SplitPile]: Dark Ages' Knights), which
 * aren't cards themselves: their name, cost and types are the Randomizer's.
 *
 * Rules about a pile's type or cost (Trade Route's Victory piles, the Bane's cost) go by these,
 * not by the card on top: "split piles instead follow the Randomizer card" (Rules § IV, "Pile type
 * and cost").
 *
 * A [KingdomCard] is a [CardDef] too, so it already has [name], [printedCost], [potion], [debt],
 * [fullPrintedCost], [types], [isType] and [printedCostIn]: what it inherits from [CardDef] is
 * what implements them here.
 */
interface KingdomPile {
	val name: String
	val printedCost: Int
	val potion: Boolean
	val debt: Int
	val types: Set<CardType>

	/** The whole printed cost: see [CardDef.fullPrintedCost]. */
	val fullPrintedCost: Cost

	/** Whether the pile has [type], as its Randomizer says. */
	fun isType(type: CardType): Boolean

	/** Whether the pile's printed cost is one of [coins] and has no Potion or Debt: see [CardDef.printedCostIn]. */
	fun printedCostIn(coins: IntRange): Boolean

	/** The different cards that can be in the pile, each once. */
	val kinds: List<CardDef>

	/**
	 * Whether the pile is shuffled at setup, and then only its top card is seen (Knights). A pile
	 * that isn't keeps [deal]'s order, and can be looked through.
	 */
	val shuffled: Boolean

	/** What's in the pile for a game of [players] players, top card first, before any shuffling. */
	fun deal(players: Int): List<CardDef>

	/**
	 * What the pile changes for the whole game when it's in the kingdom ("In games using this":
	 * Charlatan). The game collects these when it's set up, with those its cards' types bring
	 * (`RULES_BY_TYPE`: a Looter brings the Ruins).
	 */
	val inGamesUsingThis: List<GameRule> get() = emptyList()
}

/**
 * A Kingdom card whose pile is copies of itself: nearly every Kingdom card. It's the [CardDef]
 * and its own [KingdomPile] at once.
 *
 * In the rules, cards from a [SplitPile] are Kingdom cards too (Sir Martin), but they aren't
 * this: they aren't piles of their own, so they can't be chosen for a kingdom by name. Whether a
 * card is a Kingdom card in the rules' sense is a question about the game's piles, not this class.
 *
 * `abstract` means there are no `KingdomCard`s that are only that: each card is an `object` that
 * extends it, as with [CardDef].
 */
abstract class KingdomCard(
	name: String,
	printedCost: Int,
	vararg extraTypes: CardType,
	potion: Boolean = false,
	debt: Int = 0,
) : CardDef(name, printedCost, *extraTypes, potion = potion, debt = debt), KingdomPile {
	override val kinds: List<CardDef> get() = listOf(this)

	override val shuffled: Boolean get() = false

	/**
	 * How many copies its pile has, for the few cards that say (Rats: 20). Null for the usual
	 * size: 10, or as many as the Victory piles for a Victory card.
	 */
	open val pileSize: Int? get() = null

	override fun deal(players: Int): List<CardDef> {
		val size = pileSize ?: when {
			!isType(CardType.VICTORY) -> 10
			players == 2 -> 8
			else -> 12
		}
		return List(size) { this }
	}

	override val inGamesUsingThis: List<GameRule> get() = emptyList()
}

/**
 * A Kingdom pile of differently named cards (Rules § IV, "Split piles"): [cards], top first, or
 * in a game of 2 players [forTwoPlayers] (Castles: one of each). Its [name], [printedCost] and
 * [types] are its Randomizer's, which the cards in it needn't share. Only one of its cards can be
 * gained or bought at a time, the one on top; and none can be gained as "a copy" of another,
 * since none has the same name. One that isn't [shuffled] (Empires' piles) can be looked through.
 */
class SplitPile(
	override val name: String,
	override val printedCost: Int,
	types: Set<CardType>,
	private val cards: List<CardDef>,
	override val shuffled: Boolean,
	private val forTwoPlayers: List<CardDef> = cards,
) : KingdomPile {
	override val types: Set<CardType> = CardType.inPrintedOrder(types)

	override val potion: Boolean get() = false

	override val debt: Int get() = 0

	override val fullPrintedCost: Cost get() = Cost(printedCost)

	override val kinds: List<CardDef> = cards.distinct()

	override fun isType(type: CardType) = type in types

	override fun printedCostIn(coins: IntRange) = printedCost in coins && !potion

	override fun deal(players: Int): List<CardDef> = if (players == 2) forTwoPlayers else cards

	override fun toString() = name
}
