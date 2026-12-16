package dominion.game

/**
 * A cost, all of it: $ ([coins]), Potions (Alchemy: Golem costs $4 and a Potion) and Debt
 * (Empires: City Quarter costs 8 Debt). Cards, Events and the limits cards set ("costing up to
 * $4") are all costs of this kind, so the rules for comparing them are in one place,
 * [CostRelation].
 *
 * Cost changes (Bridge) change only the $: the Potions and Debt are always as printed. A card's
 * cost now is `game.costOf(card)`.
 *
 * A `data class` gets `equals`, `hashCode`, `toString` and `copy` made from its properties, like a
 * Java record: two Costs with the same parts are equal.
 */
data class Cost(val coins: Int, val potions: Int = 0, val debt: Int = 0) {
	/**
	 * Whether this is only $, an amount in [range]: "a Kingdom card costing $2 or $3" (Young
	 * Witch's Bane) is `onlyCoinsIn(2..3)`, which $2P and 2D aren't.
	 */
	fun onlyCoinsIn(range: IntRange): Boolean = coins in range && potions == 0 && debt == 0

	/**
	 * This cost with [amount] more $, the Potions and Debt kept: "up to $2 more than the trashed
	 * card" (Remodel) is `costOf(trashed) + 2`. An `operator fun` named `plus` is what `+` calls,
	 * as Python's `__add__` is; it can be negative, and it isn't stopped at $0, so a limit of $-1
	 * allows nothing.
	 */
	operator fun plus(amount: Int): Cost = copy(coins = coins + amount)

	/** This cost with [amount] less $: what `-` calls (see [plus]). */
	operator fun minus(amount: Int): Cost = copy(coins = coins - amount)

	/**
	 * As a cost is written: "$4", "$4P" with a Potion, "8D" with Debt (the $ is left out when it's
	 * $0 and there's Debt), "$4 3D" with both.
	 */
	override fun toString(): String {
		val withCoins = coins != 0 || potions > 0 || debt == 0
		val coinsPart = if (withCoins) "\$$coins" + "P".repeat(potions) else null
		val debtPart = if (debt > 0) "${debt}D" else null
		return listOfNotNull(coinsPart, debtPart).joinToString(" ")
	}

	/**
	 * A `companion object` holds what belongs to the class rather than to one value of it, like
	 * Java's `static`: `Cost.ZERO`.
	 */
	companion object {
		/** $0: nothing overpaid, for one ([Overpay]). */
		val ZERO = Cost(0)
	}
}

/**
 * How a cost compares with a limit: "up to", "exactly", and "less" (cheaper), as the rules name
 * them. A cost has three parts, $, Potions and Debt, and the rules compare them part by part
 * (Rules § "Card costs", "Potions", "Debt"): "up to $6P" is at most $6, at most one Potion and
 * no Debt; "exactly $4P" is all three equal; and "less" (a lower cost) is no part higher and at
 * least one lower. So a limit with only $ ("up to $5", University) never allows a card with a
 * Potion or Debt in its cost, and two costs can be neither higher nor lower: Golem ($4P) is
 * neither cheaper nor dearer than Gold ($6), nor Engineer (4D) than Silver ($3).
 */
enum class CostRelation {
	UP_TO, EXACTLY, LESS;

	fun allows(cost: Cost, limit: Cost): Boolean {
		val notHigher = cost.coins <= limit.coins && cost.potions <= limit.potions && cost.debt <= limit.debt
		return when (this) {
			UP_TO -> notHigher
			EXACTLY -> cost == limit
			LESS -> notHigher && cost != limit
		}
	}

	fun describe(limit: Cost): String = when (this) {
		UP_TO -> "costing up to $limit"
		EXACTLY -> "costing exactly $limit"
		LESS -> "costing less than $limit"
	}
}
