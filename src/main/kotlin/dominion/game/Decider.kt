package dominion.game

/**
 * What a card choice is for. The prompt is for people; this is for bots (and later the UI),
 * so they don't have to parse English to know whether picking a card is good or bad for them.
 */
enum class Purpose {
	PLAY, BUY, GAIN, TRASH, DISCARD, TOP_DECK, REVEAL,

	/** Choosing a card to gain a copy of, which stays where it is (Changeling, from your cards in play; Mint, from your hand). */
	GAIN_COPY,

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

	/**
	 * Leaving cards in your discard pile when the rest go into your deck (Annex: all but up to 5
	 * are shuffled in). Best is junk, kept out of the deck for a while.
	 */
	LEAVE_IN_DISCARD,

	/**
	 * Exchanging a card for another ("you may exchange it for a Changeling"): the card goes back to
	 * its pile and the other comes instead. A yes or no about the card given up.
	 */
	EXCHANGE,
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
	 * What the prompt was worded from, so a client can word it its own way; null when the card
	 * has words of its own for it ([words]), or when it's one of the engine's own questions ([step]).
	 */
	val wording: CardWording? = null,
	/** Which of the engine's own questions this is (the Buy phase's), for a client to word; null for a card's. */
	val step: Step? = null,
	/** The card's own words for the whole prompt, where nothing general says it (Secret Passage's), or null. */
	val words: CardText? = null,
) {
	/** Whether [chosen] keeps [rule], however many there are. */
	fun keepsRule(chosen: List<Card>): Boolean = rule?.problemWith(chosen) == null
}

/**
 * What a choice of cards' prompt is worded from, besides its [Purpose] and who is asked: which cards
 * it allows ([what]), how many were asked for ([min] to [max], where [ANY_NUMBER] is any number: not
 * how many there are to pick from), a [suffix] the card adds in its own words ("for +1 Action":
 * Hamlet's), and the player ([doneBy]) who'll do it when it isn't the one asked. A gain
 * says where the card goes ([to]: "hand", "deck" or "deckBottom"; nothing for the discard pile).
 */
data class CardWording(
	val what: CardSpec,
	val min: Int,
	val max: Int,
	val suffix: CardText? = null,
	val doneBy: String? = null,
	val to: String? = null,
	/** For discarding down: the hand size to discard down to ("discard down to 3 cards in hand"). */
	val downTo: Int? = null,
)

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
 * A value that says how it's shown to players as an option: the engine's own (a pile token). A
 * card's own choices aren't these but [WordedChoice]s, worded in the encyclopedia. [PlayerScope.choose]
 * uses [label] for it; other values (cards, Supply piles) are shown by `toString()`. Keeping the
 * wording out of `toString()` leaves that for debugging, where `COINS` says more than a sentence.
 */
interface Labeled {
	val label: String
}

/**
 * How [value] is shown as an option, when the code offering it gives no wording of its own: a card's
 * own choice ([WordedChoice]) as its card's entry in the encyclopedia words it, with [numbers] filled in.
 */
internal fun labelOf(value: Any?, numbers: Map<String, Int> = emptyMap()): String = when (value) {
	is Labeled -> value.label
	is WordedChoice -> CardWords.label(value as Enum<*>, numbers)
	else -> value.toString()
}

/**
 * A request to pick one of [options], or several with [Decider.chooseOptions]. [subject] is the
 * card the choice is about, if there is one (the card Crystal Ball is looking at), so a bot can
 * judge the choice without reading the prompt.
 */
data class OptionChoice(
	val prompt: String,
	val options: List<Option>,
	val subject: Card? = null,
	/** The card asking, where its options don't say (a yes or no: Chancellor's), for a client to word the question by. */
	val asker: CardShaped? = null,
	/**
	 * Whether the card asking wrote [prompt] itself (Crystal Ball's "what do you do with it?"),
	 * rather than its being the plain "Choose one" (or "Choose two"), which a client can say itself.
	 */
	val ownPrompt: Boolean = false,
	/** Which of the engine's own questions this is (a reaction's, among things that aren't cards), or null. */
	val step: Step? = null,
	/** The numbers the options' words have in them, by name (Native Village's "cards": how many on its mat), for a client that words them. */
	val numbers: Map<String, Int> = emptyMap(),
	/** The card's own words for the prompt ([ownPrompt]: Crystal Ball's "You look at your top card, {card}"), or null. */
	val words: CardText? = null,
) {
	val labels: List<String> get() = options.map { it.label }
}

/**
 * A yes/no question about [card], where yes does [purpose] to it: "Put Treasury onto your deck?"
 * is `TOP_DECK`, "Trash Mining Village for +$2?" is `TRASH`. The purpose says what yes means, so a
 * bot can judge the question without reading [prompt], as it does a [CardChoice]. See
 * [PlayerScope.mayDo].
 */
data class YesNoChoice(
	val prompt: String,
	val purpose: Purpose,
	val card: Card,
	/** What the card adds after the question, in its own words (Pixie's "to receive {boon} twice"), or null. */
	val suffix: CardText? = null,
)

/** What an [AmountChoice] is for. */
enum class AmountPurpose { BID, PAY_DEBT, SPEND_COFFERS, DECK_PLACE, OTHER }

/**
 * Which of the engine's own questions a card or option choice is: those it words itself, not
 * from a [CardWording], so that a client can word them its own way. A card's question has none.
 *
 * `sealed`, as [GameRule] is: every kind is declared here, so a `when` over them must cover each.
 * Most are `data object`s, a singleton whose `toString()` is its name; [React] is a class, since
 * it carries what's being reacted to.
 */
sealed interface Step {
	/** The Action phase's "play an Action card", or not. */
	data object ActionPhase : Step

	/** The Buy phase's "play Treasures". */
	data object Treasures : Step

	/** The Buy phase's "buy a card", with the $ the player has. */
	data object Buy : Step

	/** Which of several cards to play first, when they're played in any order ([Play.playInAnyOrder]). */
	data object PlayFirst : Step

	/** Discard a revealed top card, or put it back (Spy, Scrying Pool's own). */
	data object DiscardOrPutBack : Step

	/** In a response window: which ability resolves next, or whether to use one at all, on [occasion]. */
	data class React(val occasion: Occasion) : Step

	/** "You may put your deck into your discard pile" (Chancellor, Messenger, Scavenger): yes or no. */
	data object PutDeckIntoDiscardPile : Step
}

/**
 * What set off a response window, as a question tells it: what [kind] of thing happened, whose
 * turn or doing it was ([by]), and the [cards] it was about (the Attack played, the cards trashed).
 */
data class Occasion(val kind: Kind, val by: PlayerId, val cards: List<CardDef> = emptyList()) {
	enum class Kind {
		ATTACK_PLAYED, CARD_PLAYED, CARD_BOUGHT, CARD_GAINED, CARD_TRASHED, CARD_DISCARDED,
		TURN_STARTING, BUY_PHASE_STARTING, BUY_PHASE_ENDED, CLEAN_UP_STARTING, TURN_ENDING, TURN_ENDED,
	}
}

/** What putting cards in order is for, so a client can word it: onto the deck, back onto it, or a card's own. */
enum class OrderPurpose { TOP_DECK, PUT_BACK, OTHER }

/**
 * "How many?": a number in [range], or, with [canPass], none at all (passing, when bidding, isn't
 * the same as bidding 0). How many Coffers Butcher spends, how much Debt to pay off, a bid of Debt.
 * [meaning] is what each number means, for a bot to judge it by, as an option's value is: a
 * [GainLimit] (Butcher), a [DebtPayment], a [BidOption]. [subject] is the card it's about. See
 * [Decider.chooseAmount].
 *
 * Not a data class: it holds a function, and two functions are equal only if they're the same one.
 */
class AmountChoice(
	val prompt: String,
	val range: IntRange,
	val canPass: Boolean = false,
	val subject: Card? = null,
	/** What the amount is for, as data for a client with words of its own. */
	val purpose: AmountPurpose = AmountPurpose.OTHER,
	/** For a bid, the high bid so far. */
	val highBid: Bid? = null,
	/** What's asking, where the purpose doesn't say (a bid's: Mountain Pass). */
	val asker: CardShaped? = null,
	val meaning: (Int) -> Any = { it },
) {
	/** Whether [amount] answers this: a number in [range], or null for passing if that's allowed. */
	fun allows(amount: Int?): Boolean = if (amount == null) canPass else amount in range
}

/** What a [PaymentChoice] is for. */
enum class PaymentPurpose { OVERPAY }

/**
 * "How much?" in $ and Potions: from nothing up to [most], in each (how much to overpay). It's
 * asked as a limit, not as a list of every amount, which with Potions would be each $ amount
 * once for each number of Potions. [subject] is the card it's about. See [Decider.choosePayment].
 */
data class PaymentChoice(val prompt: String, val most: Cost, val subject: Card? = null, val purpose: PaymentPurpose = PaymentPurpose.OVERPAY) {
	/** Whether [paid] answers this: no more $ or Potions than [most], and no Debt. */
	fun allows(paid: Cost): Boolean = paid.coins in 0..most.coins && paid.potions in 0..most.potions && paid.debt == 0
}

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
 * change is to $, and a Potion or Debt in the given-up card's cost stays in the limit (trashing
 * Golem, $4P, Remodel gains a card costing up to $6P; trashing Engineer, 4D, one costing up to
 * $2 4D). A [fixedLimit] is $ alone. What else the gained card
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

	/** The cost the gain is compared to, for giving up [given], with costs as [game] gives them now. */
	fun limitFor(game: Game, given: CardDef): Cost = fixedLimit?.let { Cost(it) } ?: (game.costOf(given) + costChange)

	/** What giving up [given] allows gaining, cost included, with costs as [game] gives them now. */
	fun specFor(game: Game, given: CardDef): CardSpec =
		(gainsFor?.invoke(given) ?: gains) costing CostLimit(relation, limitFor(game, given))

	/** Whether giving up [given] would allow gaining [candidate]. */
	fun allows(game: Game, given: CardDef, candidate: CardDef): Boolean = specFor(game, given).matches(game, candidate)
}

/**
 * A decider's reply to a question: either an answer to it ([Chosen]), or something the player
 * may do whenever they're asked anything instead ([Instead]: [SpendCoffers], [PayOffDebt],
 * [Give]). After that,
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
	 * Pay $[count] to pay off that much Debt, before answering. Only on the player's own turn, and
	 * only as much as they have Debt and $ for: see [Game.debtPayableBy].
	 */
	data class PayOffDebt(val count: Int) : Instead

	/**
	 * A cheat, for testing (`dominion serve --cheat`): [by] puts [card], the top card of a pile, into
	 * [to]'s hand, or [onDeck], on top of their deck (for their next hand, once this turn's Action
	 * phase is over). It isn't gained, so nothing that happens on gaining a card happens.
	 */
	data class Give(val by: PlayerId, val to: PlayerId, val card: Card, val onDeck: Boolean = false) : Instead

	/**
	 * A cheat, for testing (`dominion serve --cheat`): [by] ends the game, to see the end of it. It
	 * ends with the turn being played, as when a pile runs out ([Game.endByCheat]).
	 */
	data class EndGame(val by: PlayerId) : Instead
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

	/**
	 * Orders the same cards, from the one that should end up on top downwards. [purpose] says what
	 * for, for a client to word. A default for an interface function's parameter is said here,
	 * and an implementation can't say one of its own.
	 */
	suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>, purpose: OrderPurpose = OrderPurpose.OTHER): Answer<List<Card>>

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

	/** Chooses a number that [choice] allows, or null to pass where it may be passed. */
	suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int?>

	/** Chooses an amount of $ and Potions that [choice] allows: nothing, up to its most. */
	suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice): Answer<Cost>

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
	/** The card asking, for a client to word the question by. */
	val asker: CardShaped? = null,
)

/** A player joining a game: a name and who makes their decisions. */
class Seat(val name: String, val decider: Decider)
