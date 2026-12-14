package dominion.game

/**
 * What a card choice is for. The prompt is for people; this is for bots (and later the UI),
 * so they don't have to parse English to know whether picking a card is good or bad for them.
 */
enum class Purpose {
	PLAY, BUY, GAIN, TRASH, DISCARD, TOP_DECK, REVEAL,

	/** Giving a card to another player (Masquerade). */
	PASS,

	/** Choosing a card someone else will gain (Swindler). */
	GIVE,

	/** Choosing a Reaction to reveal (Moat, Diplomat), or none to stop reacting. */
	REACT,

	/** Setting a card aside to get it back later (Haven: into your hand next turn). Best is one that's no use now. */
	SET_ASIDE,

	/**
	 * Putting a card where it stays for the rest of the game, still yours but out of your deck
	 * (Island). Best is a Victory card: it keeps its VP and stops taking up room in your hand.
	 */
	REMOVE_FROM_DECK,

	/**
	 * Choosing the card your Estates will play from now on (Inheritance). Best is one worth
	 * playing whenever an Estate is drawn.
	 */
	INHERIT,

	/**
	 * Returning a card from your hand to the Supply (Ambassador): it leaves your deck, and
	 * others may gain copies. Best is junk.
	 */
	RETURN_TO_SUPPLY,

	/** Trashing another player's card (Pirate Ship). Best is their most valuable. */
	TRASH_FOR_OPPONENT,

	/** Discarding another player's card (Spy), or choosing none to leave it. Best is a good one. */
	DISCARD_FOR_OPPONENT,

	/** Putting cards into your hand from somewhere else, such as Coppers from your discard pile (Counting House). */
	TAKE_INTO_HAND,
}

/** A request to pick between [min] and [max] of [options]. */
data class CardChoice(
	val prompt: String,
	val purpose: Purpose,
	val options: List<Card>,
	val min: Int,
	val max: Int,
	/**
	 * The card the choice is about, if it isn't one of the options: the gained card a Watchtower
	 * would move. Lets a bot judge the choice without reading the prompt.
	 */
	val subject: Card? = null,
	/**
	 * What follows choosing a card, for a choice whose card is then replaced by a gain (Remodel:
	 * trash a card, gain one costing up to $2 more). The purpose still says what happens to the
	 * chosen card; this says what it turns into, so a bot can value the trade.
	 */
	val thenGain: GainLimit? = null,
	/**
	 * Whether choosing nothing is also allowed, although [min] is above 0: "you may discard 2
	 * cards" is 0 or 2, which a range can't say (Mill). Only set when it matters, so it implies
	 * `min > 0`; a choice with `min == 0` already allows nothing.
	 */
	val optional: Boolean = false,
	/**
	 * What the cards chosen together must also be, beyond how many ([CardRule.DifferentNames],
	 * Pilgrimage), or null for nothing more. Like [min] and [max], an answer that breaks it isn't
	 * an answer: the engine refuses it, and a decider that knows the rule never gives one.
	 */
	val rule: CardRule? = null,
	/**
	 * Asked ahead of the player's go: others before them in turn order are still deciding (an
	 * Attack's victims, asked at once). The player may put off deciding until their go comes
	 * ([Decider.questionLive]), if their decider lets them.
	 */
	val ahead: Boolean = false,
) {
	/** Whether [chosen] keeps [rule], however many there are. */
	fun keepsRule(chosen: List<Card>): Boolean = rule?.problemWith(chosen) == null
}

/**
 * Something the cards chosen together must be, as data rather than code, so every decider can
 * follow it: a bot picks only cards that keep it, a person's client can dim the options that
 * would break it, and a remote client is told it by name (`"rule": "differentNames"`).
 *
 * A `sealed interface` is like Java's: its implementations are all in this file, so a `when` over
 * one needs no `else`. A `data object` is an `object` (a singleton) whose `toString()` is its name.
 */
sealed interface CardRule {
	/** Why [chosen] breaks this rule, in words for the player, or null if it keeps it. */
	fun problemWith(chosen: List<Card>): String?

	/** The most of [options] that can be chosen together while keeping this rule. */
	fun mostOf(options: List<Card>): Int

	/**
	 * No two of the cards chosen have the same name: "differently named cards" (Pilgrimage). All
	 * the copies are offered, so a person can pick whichever copy they see; picking one rules out
	 * the rest.
	 */
	data object DifferentNames : CardRule {
		override fun problemWith(chosen: List<Card>): String? {
			val twice = chosen.groupBy { it.def.name }.entries.firstOrNull { it.value.size > 1 } ?: return null
			return "${twice.key} is chosen twice, but the cards must have different names."
		}

		override fun mostOf(options: List<Card>): Int = options.differentlyNamedCount()
	}
}

/**
 * One option in an [OptionChoice]: what it says ([label], for people) and the [value] the card
 * code chose it by, for code (an enum constant such as `CrystalBall.Choice.TRASH`, a card, a
 * Supply pile). A bot compares values, so changing an option's wording can't change what it does.
 */
data class Option(val label: String, val value: Any?)

/**
 * A value that says how it's shown to players as an option: a card's `enum class Choice`, whose
 * constants each carry their wording. [PlayerScope.choose] uses [label] for it; other values
 * (cards, Supply piles, unlabeled enums) are shown by `toString()`. Keeping the wording out of
 * `toString()` leaves that for debugging, where `COINS` says more than a sentence of card text.
 */
interface Labeled {
	val label: String
}

/** How [value] is shown as an option, when the code offering it gives no wording of its own. */
internal fun labelOf(value: Any?): String = (value as? Labeled)?.label ?: value.toString()

/**
 * A request to pick one of [options], or several with [Decider.chooseOptions]. [subject] is the
 * card the choice is about, if there is one (the card Crystal Ball is looking at), so a bot can
 * judge the choice without reading the prompt.
 */
data class OptionChoice(
	val prompt: String,
	val options: List<Option>,
	val subject: Card? = null,
	/** Asked ahead of the player's go, as for [CardChoice.ahead]. */
	val ahead: Boolean = false,
) {
	val labels: List<String> get() = options.map { it.label }
}

/**
 * A yes/no question about [card], where yes does [purpose] to it: "Put Treasury onto your deck?"
 * is `TOP_DECK`, "Trash Mining Village for +$2?" is `TRASH`. The purpose says what yes means, so a
 * bot can judge the question without reading [prompt], as it does a [CardChoice]. See
 * [PlayerScope.mayDo].
 */
data class YesNoChoice(val prompt: String, val purpose: Purpose, val card: Card)

/**
 * "How much?": one of [amounts], from none up (how much to overpay, how many Coffers Butcher
 * spends). Each option's label is the amount as it's written ("$2", "$1P", "3"), so a person can
 * type it, and its value is what it means, for a bot (an [Overpayment], a [GainLimit]). The first
 * is always none. [subject] is the card it's about. See [Decider.chooseAmount].
 */
data class AmountChoice(val prompt: String, val amounts: List<Option>, val subject: Card? = null)

/**
 * How a cost compares with a limit: "up to", "exactly", and "less" (cheaper), as the rules name
 * them. A cost has two parts, $ and Potions, and the rules compare them part by part ("Card
 * costs"): "up to $6P" is at most $6 and at most one Potion; "exactly $4P" is both equal; and
 * "less" (a lower cost) is no part higher and at least one lower. So a limit without a Potion
 * ("up to $5", University) never allows a card with one, and two costs can be neither: Golem
 * ($4P) is neither cheaper nor dearer than Gold ($6).
 */
enum class CostRelation {
	UP_TO, EXACTLY, LESS;

	fun allows(cost: Int, potions: Int, limit: Int, limitPotions: Int): Boolean = when (this) {
		UP_TO -> cost <= limit && potions <= limitPotions
		EXACTLY -> cost == limit && potions == limitPotions
		LESS -> cost <= limit && potions <= limitPotions && (cost < limit || potions < limitPotions)
	}

	fun describe(limit: Int, potions: Int = 0): String = when (this) {
		UP_TO -> "costing up to ${costText(limit, potions)}"
		EXACTLY -> "costing exactly ${costText(limit, potions)}"
		LESS -> "costing less than ${costText(limit, potions)}"
	}
}

/** A cost in words: "$4", or "$4P" with a Potion. */
fun costText(coins: Int, potions: Int = 0): String = "\$$coins" + "P".repeat(potions)

/**
 * The limit on the gain of a "remodel" card: trash a card, then gain one costing up to the
 * trashed card's cost plus [costChange] (which can be negative), or with `exact = true` exactly
 * that. Remodel is `GainLimit(+2)`, Upgrade `GainLimit(+1, exact = true)`. "A cheaper card"
 * (Stonemason) is [cheaper]: not the same as $1 less, once a cost has a Potion (see
 * [CostRelation]). A few cards give up a card for a gain with a limit of its own instead, whatever
 * the card given up costs: Anvil discards a Treasure to gain a card costing up to $4,
 * `GainLimit(fixedLimit = 4)`.
 *
 * The cost part is data, because the rules work it out the same way for every remodeler: the
 * change is to $, and a Potion in the given-up card's cost stays in the limit (trashing Golem,
 * $4P, Remodel gains a card costing up to $6P). A [fixedLimit] has no Potion. What else the gained card
 * must be is [gains], a [CardSpec], which also words the gain's prompt: Mine gains a
 * `TreasureCard`. When that depends on the card given up (Locusts: a card sharing a type with
 * it), [gainsFor] makes the spec from it instead.
 */
// The primary constructor is private, so card code never names a CostRelation: it uses the public
// constructor below, or [cheaper]. `@ConsistentCopyVisibility` makes the data class's generated
// `copy` private too, since `copy` would otherwise be a way round the private constructor.
@ConsistentCopyVisibility
data class GainLimit private constructor(
	val costChange: Int,
	internal val relation: CostRelation,
	val gains: CardSpec,
	val fixedLimit: Int?,
	val gainsFor: ((given: CardDef) -> CardSpec)?,
) {
	constructor(
		costChange: Int = 0,
		exact: Boolean = false,
		gains: CardSpec = AnyCard,
		fixedLimit: Int? = null,
		gainsFor: ((given: CardDef) -> CardSpec)? = null,
	) : this(costChange, if (exact) CostRelation.EXACTLY else CostRelation.UP_TO, gains, fixedLimit, gainsFor)

	// A companion object's members are called on the class itself, `GainLimit.cheaper()`, like
	// Java's static methods: here, a constructor with a name.
	companion object {
		/** A card costing less than the one given up (Stonemason; Locusts, with [gainsFor]). */
		fun cheaper(gains: CardSpec = AnyCard, gainsFor: ((given: CardDef) -> CardSpec)? = null) =
			GainLimit(0, CostRelation.LESS, gains, null, gainsFor)
	}

	/** The cost the gain is compared to, for giving up [given]. */
	fun limitFor(given: CardDef, costOf: (CardDef) -> Int): Int = fixedLimit ?: (costOf(given) + costChange)

	/** What giving up [given] allows gaining, cost included, with costs as [game] gives them now. */
	fun specFor(game: Game, given: CardDef): CardSpec {
		val potions = if (fixedLimit != null) 0 else game.potionsIn(given)
		return (gainsFor?.invoke(given) ?: gains) costing Cost(relation, limitFor(given, game::costOf), potions)
	}

	/** Whether giving up [given] would allow gaining [candidate]. */
	fun allows(game: Game, given: CardDef, candidate: CardDef): Boolean = specFor(game, given).matches(game, candidate)
}

/**
 * A decider's reply to a question: either an answer to it ([Chosen]), or something the player
 * may do whenever they're asked anything instead ([Instead]: [SpendCoffers], [Give]). After that,
 * the engine asks the same question again, made afresh (spending Coffers can make more cards
 * affordable).
 *
 * A `sealed interface` can only be implemented in this file, so a `when` over an [Answer] knows
 * every kind there is and needs no `else`. The `out` in `Answer<out T>` makes an `Answer<Nothing>`
 * count as an answer of every type: [SpendCoffers] says nothing about the question, and `Nothing`
 * is the type that has no values, so it fits wherever any answer is expected.
 */
sealed interface Answer<out T> {
	/** The answer to the question itself. */
	data class Chosen<out T>(val value: T) : Answer<T>

	/**
	 * Something done instead of answering, after which the question is asked again. A sealed
	 * interface within the sealed one: `is Answer.Instead` matches every kind, so the engine's
	 * questions handle them all in one place ([PlayerScope]'s `doInstead`).
	 */
	sealed interface Instead : Answer<Nothing>

	/**
	 * Spend [count] Coffers tokens, for +$1 each, before answering. Only on the player's own
	 * turn, and only as many as they have: see [Game.coffersSpendableBy].
	 */
	data class SpendCoffers(val count: Int) : Instead

	/**
	 * A cheat, for testing (`dominion serve --cheat`): [by] puts [card], the top card of a pile, into
	 * [to]'s hand, or [onDeck], on top of their deck (for their next hand, once this turn's Action
	 * phase is over). It isn't gained, so nothing that happens on gaining a card happens.
	 */
	data class Give(val by: PlayerId, val to: PlayerId, val card: Card, val onDeck: Boolean = false) : Instead
}

/**
 * Whoever makes a player's decisions: a bot, a test script, or later a remote client.
 *
 * Every method is `suspend`, so a decision can take as long as it needs (a person thinking,
 * a network round trip) without blocking a thread. The engine checks every answer, so a
 * decider can't make an illegal choice.
 *
 * Every method returns an [Answer]: the answer to the question, or a Coffers spend, after which
 * the question is asked again.
 */
interface Decider {
	/**
	 * Whether this decider answers every question at once, never keeping anyone waiting (a bot).
	 * Questions are asked ahead ([CardChoice.ahead]) only of players with someone before them who
	 * could keep them waiting: a person. With only such deciders before them, those go first, and
	 * the player is asked at their go. It's said by the decider, not timed, so a game played again
	 * asks the same questions in the same way. False unless a decider says otherwise.
	 */
	val answersAtOnce: Boolean get() = false

	suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>>

	/** Chooses an option by its index. */
	suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int>

	/**
	 * Chooses the indexes of exactly [count] different options, chosen together ("Choose two",
	 * Pawn; "one per type", Courtier). The choices are made before any of them happens.
	 */
	suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>>

	/** Names a card (Wishing Well, War Chest, Contraband): any card, not only a suggested one. */
	suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef>

	/** Orders the same cards, from the one that should end up on top downwards. */
	suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>): Answer<List<Card>>

	/**
	 * Answers a yes/no question about a card: true for yes. By default it's asked as an option
	 * choice between "Yes" and "No", which is all a person needs (the console, a test script).
	 * A bot overrides it to judge by [YesNoChoice.purpose].
	 *
	 * An interface function can have a body: a default that implementations may keep or override.
	 */
	suspend fun confirm(game: Game, player: Player, choice: YesNoChoice): Answer<Boolean> {
		val asOptions = OptionChoice(choice.prompt, listOf(Option("Yes", true), Option("No", false)), choice.card)
		return when (val answer = chooseOption(game, player, asOptions)) {
			is Answer.Chosen -> Answer.Chosen(answer.value == 0)
			is Answer.Instead -> answer
		}
	}

	/**
	 * Chooses an amount by its index in [AmountChoice.amounts]. By default it's asked as an
	 * option choice with the same options, so a bot judges their values as it would any option's,
	 * and a test script picks one by its label (`option("$2")`). The console overrides it to read
	 * the amount typed, rather than a number from a list, which for amounts is easy to confuse.
	 */
	suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int> =
		chooseOption(game, player, OptionChoice(choice.prompt, choice.amounts, choice.subject))

	/**
	 * What to buy, in a game with Events: a card, an Event, or null to stop buying. (In a game
	 * without them, buying is a [chooseCards] with [Purpose.BUY].) By default it's asked as that
	 * choice of the cards only, so a decider that doesn't know Events never buys one (Big Money).
	 */
	suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> {
		if (choice.cards.isEmpty()) return Answer.Chosen(null)
		return when (val answer = chooseCards(game, player, CardChoice(choice.prompt, Purpose.BUY, choice.cards, 0, 1))) {
			// `?.let(Purchase::OfCard)` wraps the card, if there is one: `::` makes a constructor a function.
			is Answer.Chosen -> Answer.Chosen(answer.value.singleOrNull()?.let(Purchase::OfCard))
			is Answer.Instead -> answer
		}
	}

	/**
	 * The question asked ahead ([CardChoice.ahead]) that [player] hasn't answered yet has gone
	 * live: their go has come, everyone before them in turn order is done, and nothing else will
	 * happen before their answer is carried out. True if the player put off deciding till now
	 * (a remote player's `defer`): then the question is called off and asked again as it would
	 * have been without asking ahead, from the game as it is now, with a new question. Most
	 * deciders answer at once and never hear of it.
	 */
	suspend fun questionLive(game: Game, player: Player): Boolean = false
}

/** Why a card is being named, so a bot can name a good one. */
enum class NameFor {
	/** Guessing the top card of your own deck (Wishing Well): name the likeliest. */
	GUESS,

	/** The player it's about can't gain it with this card (War Chest): name what they'd most like to gain. */
	BLOCK_GAIN,

	/** The player it's about can't buy it this turn (Contraband): name what they'd most like to buy. */
	BLOCK_BUY,

	/** Cards with this name are skipped (Journeyman): name the card you'd least like to draw. */
	SKIP,

	/** Cards with this name are trashed (Doctor): name the junk you'd most like to be rid of. */
	TRASH,

	/** Cards with this name are left alone (Rebuild): name what you'd least like to lose. */
	SPARE,
}

/**
 * A request to name a card. Any card at all may be named, even one that isn't in the game, so
 * the answer needn't be one of [suggestions]: those are the cards that could make a difference
 * (for War Chest, the ones the player could gain). [about] is the player the name affects.
 */
data class NameChoice(
	val prompt: String,
	val why: NameFor,
	val about: Player,
	val suggestions: List<CardDef>,
)

/** A player joining a game: a name and who makes their decisions. */
class Seat(val name: String, val decider: Decider)
