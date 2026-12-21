package dominion.game

/**
 * Which cards a choice allows, as data rather than a lambda: it both tests a card ([matches]) and
 * says in words what it allows ([noun]), so a prompt made from it can't disagree with its filter.
 *
 * A spec is a head noun, then qualifiers:
 *  - the head is [AnyCard], a type ([TreasureCard], [ActionCard], [VictoryCard], [ofType]), any
 *    card but one type ([notOfType]: "a non-Victory card"), one card by name ([named]), or any
 *    card from a Kingdom pile ([fromPile]); types, or names, can be joined with [or];
 *  - qualifiers narrow it: a cost ([costing], with [upTo], [exactly], [lessThan] or [between]), a card or
 *    types left out ([except]), or anything else with its own words ([where]).
 *
 * So `TreasureCard except Copper` is "a Treasure other than Copper", and `AnyCard costing upTo(4)`
 * is "a card costing up to $4". Types are asked of the game, not the card's printed types, so with
 * Charlatan a Curse is a [TreasureCard] too. Costs are compared when the choice is made, so cost
 * changes (Bridge) count; the limit itself is worked out by the card code.
 */
class CardSpec private constructor(private val head: Head, private val qualifiers: List<Qualifier>) {
	internal constructor(head: Head) : this(head, emptyList())

	/** Whether [card], in the game, is allowed: its types as the game says they are now. */
	fun matches(game: Game, card: Card): Boolean =
		head.matches(game, card.def, card) && qualifiers.all { it.matches(game, card.def) }

	/** Whether [card], not yet in the game (a Supply pile's card), is allowed. */
	fun matches(game: Game, card: CardDef): Boolean =
		head.matches(game, card, null) && qualifiers.all { it.matches(game, card) }

	/** Narrowed to cards whose cost passes [limit]: `AnyCard costing upTo(4)`. */
	infix fun costing(limit: CostLimit): CardSpec = CardSpec(head, qualifiers + limit)

	/** Narrowed to cards whose cost is in [range]: `AnyCard costing between(3, 6)`. */
	infix fun costing(range: CostRange): CardSpec = CardSpec(head, qualifiers + range)

	/** Narrowed to cards costing at least [floor]'s $: `AnyCard costing atLeast(2)`. */
	infix fun costing(floor: CostFloor): CardSpec = CardSpec(head, qualifiers + floor)

	/**
	 * A card of either type: `ActionCard or TreasureCard` is "an Action or Treasure" (Farmhands).
	 * Or either card by name: `named(Silver) or named(Gold)` is "a Silver or Gold" (Noble Brigand).
	 * Or a type or a name: `ofType(PRIZE) or named(Duchy)` is "a Prize card or Duchy" (Tournament).
	 * Only before any qualifier: what "a Treasure costing $4 or an Action card" should say is a
	 * question for a card that needs it.
	 */
	infix fun or(other: CardSpec): CardSpec {
		val heads = listOf(this, other).map { spec ->
			require(spec.qualifiers.isEmpty()) { "Only plain types or names can be joined with or: $spec" }
			spec.head
		}
		// `all { it is OfType || it is OfAnyType }`: an `is` check, like Java's `instanceof`.
		if (heads.all { it is OfType || it is OfAnyType }) {
			val types = heads.flatMap { if (it is OfType) listOf(it.type) else (it as OfAnyType).types }
			return CardSpec(OfAnyType(types.distinct()))
		}
		if (heads.all { it is Named || it is AnyNamed }) {
			val cards = heads.flatMap { if (it is Named) listOf(it.card) else (it as AnyNamed).cards }
			return CardSpec(AnyNamed(cards.distinct()))
		}
		// Different kinds, each worded as it is alone.
		return CardSpec(AnyOf(heads))
	}

	/** Without one card: `TreasureCard except Copper`. */
	infix fun except(card: CardDef): CardSpec = CardSpec(head, qualifiers + Except(card))

	/**
	 * Without cards of a type: `ActionCard except CardType.DURATION except CardType.COMMAND` is
	 * "an Action card that isn't a Duration or Command" ([NonDurationNonCommandAction]). Types left
	 * out one after another are worded together.
	 */
	infix fun except(type: CardType): CardSpec {
		val last = qualifiers.lastOrNull()
		return if (last is ExceptTypes) CardSpec(head, qualifiers.dropLast(1) + ExceptTypes(last.types + type))
		else CardSpec(head, qualifiers + ExceptTypes(listOf(type)))
	}

	/**
	 * Narrowed by a test the other qualifiers can't say, with the words for it ([description],
	 * which follows the noun: "that wasn't named for War Chest this turn").
	 */
	fun where(text: CardText, test: (CardDef) -> Boolean): CardSpec = CardSpec(head, qualifiers + Where(text, test))

	/** Narrowed to cards with no copy, by name, in [inPlay]: "that you don't have a copy of in play" (Shop, Conclave, Imp). */
	internal fun withNoCopyIn(inPlay: Iterable<Card>): CardSpec = CardSpec(head, qualifiers + NoCopyInPlay(inPlay))

	/**
	 * The noun phrase, without an article: "Treasure other than Copper", "cards costing up to $4".
	 * Types left out come after the other qualifiers, and a [where]'s words last, however it was built:
	 * "an Action card costing up to $4 that isn't a Duration or Command" (Prince), "a card costing less
	 * than $6 sharing a type with Gold" (Locusts). `sortedBy` keeps the order of those it ranks the same.
	 */
	fun noun(plural: Boolean = false): String {
		val inOrder = qualifiers.sortedBy { qualifier ->
			when (qualifier) {
				is ExceptTypes -> 1
				is Where -> 2
				else -> 0
			}
		}
		return (listOf(head.noun(plural)) + inOrder.map { it.description }).joinToString(" ")
	}

	/** One of these, with its article: "a Treasure", "an Action card". */
	fun one(): String = withArticle(noun())

	override fun toString() = noun()

	internal sealed interface Head {
		fun matches(game: Game, card: CardDef, instance: Card?): Boolean
		fun noun(plural: Boolean): String
	}

	internal data object Anything : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) = true
		override fun noun(plural: Boolean) = if (plural) "cards" else "card"
	}

	internal data class OfType(val type: CardType) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) =
			if (instance != null) game.isType(instance, type) else game.isType(card, type)

		/** The rules say "a Treasure" and "a Curse", but "an Action card" and "a Victory card". */
		override fun noun(plural: Boolean): String {
			val word = if (type == CardType.TREASURE || type == CardType.CURSE) "$type" else "$type card"
			return if (plural) "${word}s" else word
		}
	}

	/**
	 * Any of several types ([or]). The words name each type once, and the noun of the last one
	 * ends it: "Action or Treasure", "Action or Victory card", in the plural "Action or Treasure cards".
	 */
	internal data class OfAnyType(val types: List<CardType>) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) =
			types.any { OfType(it).matches(game, card, instance) }

		override fun noun(plural: Boolean): String {
			val last = OfType(types.last()).noun(plural = false)
			val words = types.dropLast(1).joinToString(" or ") { "$it" } + " or $last"
			return if (!plural) words else if (words.endsWith(" card")) "${words}s" else "$words cards"
		}
	}

	/** Any card that isn't of [type] ([notOfType]): "non-Victory card", in the rules' words. */
	internal data class NotOfType(val type: CardType) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) = !OfType(type).matches(game, card, instance)
		override fun noun(plural: Boolean) = if (plural) "non-$type cards" else "non-$type card"
	}

	/** Any card from a pile of several different cards ([fromPile]): "card from the Knights pile". */
	internal data class FromPile(val pile: KingdomPile) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) = card in pile.kinds
		override fun noun(plural: Boolean) = "${if (plural) "cards" else "card"} from the ${cardToken(pile.name)} pile"
	}

	/**
	 * Any card that belongs to a Supply pile ([fromPile]), wherever it is now: "card from the
	 * Smithy pile". By the pile, not the cards in it now, so it holds for an empty pile too.
	 */
	internal data class FromSupplyPile(val pile: SupplyPile) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) = game.supply.homePileOf(card) === pile
		override fun noun(plural: Boolean) = "${if (plural) "cards" else "card"} from the ${cardToken(pile.name)} pile"
	}

	internal data class Named(val card: CardDef) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) = card == this.card
		override fun noun(plural: Boolean) = if (plural) pluralOf(card.token) else card.token
	}

	/** Any of several cards by name ([or]): "Silver or Gold", in the plural "Silvers or Golds". */
	internal data class AnyNamed(val cards: List<CardDef>) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) = card in cards
		override fun noun(plural: Boolean) = cards.joinToString(" or ") { Named(it).noun(plural) }
	}

	/** Any of several heads of different kinds ([or]): "Prize card or Duchy". */
	internal data class AnyOf(val heads: List<Head>) : Head {
		override fun matches(game: Game, card: CardDef, instance: Card?) = heads.any { it.matches(game, card, instance) }
		override fun noun(plural: Boolean) = heads.joinToString(" or ") { it.noun(plural) }
	}

	/** What narrows a spec: [CostLimit], or one of the kinds here. */
	sealed interface Qualifier {
		val description: String
		fun matches(game: Game, card: CardDef): Boolean
	}

	internal data class Except(val card: CardDef) : Qualifier {
		override val description get() = "other than ${card.token}"
		override fun matches(game: Game, card: CardDef) = card != this.card
	}

	/** Asks the game for the types, so a type a card has gained or lost counts. */
	internal data class ExceptTypes(val types: List<CardType>) : Qualifier {
		override val description get() = "that isn't " + withArticle(types.joinToString(" or "))
		override fun matches(game: Game, card: CardDef) = types.none { game.isType(card, it) }
	}

	/** No copy of it in the play area the asking player has: [inPlay]. */
	internal class NoCopyInPlay(val inPlay: Iterable<Card>) : Qualifier {
		override val description get() = "that you don't have a copy of in play"
		override fun matches(game: Game, card: CardDef) = inPlay.none { it.def == card }
	}

	/** A card's own condition, in its own words ([CardText]: Locusts' "sharing a type with {card}"). */
	internal class Where(val text: CardText, val test: (CardDef) -> Boolean) : Qualifier {
		override val description get() = Phrasebook.say(text)
		override fun matches(game: Game, card: CardDef) = test(card)
	}
}

/**
 * A limit on a card's cost, for [CardSpec.costing]: "costing up to $4", or "up to $6P" with a
 * Potion. Every part is compared (see [CostRelation]), so `upTo(5)` never allows a card with a
 * Potion or Debt in its cost.
 */
class CostLimit internal constructor(val relation: CostRelation, val limit: Cost) : CardSpec.Qualifier {
	override val description get() = relation.describe(limit)
	override fun matches(game: Game, card: CardDef) = allows(game.costOf(card))

	/** Whether [cost] is within this limit: for a cost that isn't a card's now (Talisman: what a card was bought for). */
	fun allows(cost: Cost): Boolean = relation.allows(cost, limit)
}

/**
 * "Costing from $3 to $6" (Graverobber, Rogue): both ends included. As with [upTo], a cost with a
 * Potion or Debt in it is above $6, so it's never in the range.
 */
class CostRange internal constructor(val low: Int, val high: Int) : CardSpec.Qualifier {
	override val description get() = "costing from ${Cost(low)} to ${Cost(high)}"
	override fun matches(game: Game, card: CardDef) =
		CostRelation.UP_TO.allows(game.costOf(card), Cost(high)) && game.costOf(card).coins >= low
}

fun between(low: Int, high: Int) = CostRange(low, high)

/**
 * "Costing $2 or more" (Villain): the $ alone, as text naming only $ means, so a Potion or Debt
 * in a cost doesn't count toward it (Transmute, $0P, isn't "$2 or more"). With cost changes:
 * after a Bridge, a Silver costs $2 and still is.
 */
class CostFloor internal constructor(val coins: Int) : CardSpec.Qualifier {
	override val description get() = "costing ${Cost(coins)} or more"
	override fun matches(game: Game, card: CardDef) = game.costOf(card).coins >= coins
}

fun atLeast(coins: Int) = CostFloor(coins)

/** "Costing up to $[coins]": `upTo(4)`. */
fun upTo(coins: Int) = upTo(Cost(coins))

/** "Costing up to" a cost with more than $ in it, or one worked out from a card's: `upTo(costOf(target) - 2)`. */
fun upTo(limit: Cost) = CostLimit(CostRelation.UP_TO, limit)

fun exactly(coins: Int) = exactly(Cost(coins))
fun exactly(limit: Cost) = CostLimit(CostRelation.EXACTLY, limit)
fun lessThan(coins: Int) = lessThan(Cost(coins))
fun lessThan(limit: Cost) = CostLimit(CostRelation.LESS, limit)

/** Any card at all. */
val AnyCard = CardSpec(CardSpec.Anything)

// Named for what they match. They can't be `Treasure` or `Action`, which are the interfaces a
// card's code implements (dominion.game.Treasure); the words shown are the rules' own.
val TreasureCard = ofType(CardType.TREASURE)
val ActionCard = ofType(CardType.ACTION)
val VictoryCard = ofType(CardType.VICTORY)

/**
 * An Action card that isn't a Duration or a Command: what a card that plays another card may play
 * (Band of Misfits, Overlord, Inheritance's Estates, Prince). Commands are left out so that no
 * card plays others in a loop; Durations since 2025.
 */
val NonDurationNonCommandAction = ActionCard except CardType.DURATION except CardType.COMMAND

fun ofType(type: CardType) = CardSpec(CardSpec.OfType(type))

/** A card that isn't of [type]: `notOfType(CardType.VICTORY)` is "a non-Victory card" (Haggler). */
fun notOfType(type: CardType) = CardSpec(CardSpec.NotOfType(type))

/** One card, by name: `named(Copper)` is "a Copper". */
fun named(card: CardDef) = CardSpec(CardSpec.Named(card))

/**
 * A card from a Kingdom pile (Young Witch's Bane): [named] for a pile of one card ("a Pawn"), or
 * any card from a split pile ("a card from the Knights pile").
 */
fun fromPile(pile: KingdomPile): CardSpec = pile.kinds.singleOrNull()?.let(::named) ?: CardSpec(CardSpec.FromPile(pile))

/** Any card that belongs to the Supply pile [pile], even after it's empty (Adventures tokens): "a card from the Smithy pile". */
fun fromPile(pile: SupplyPile): CardSpec = CardSpec(CardSpec.FromSupplyPile(pile))

/** "a Treasure", "an Action card", "an Estate" (by the name in a card's token: "an {card:Estate}"). */
internal fun withArticle(noun: String) = (if (noun.removePrefix("{card:").first().uppercaseChar() in "AEIOU") "an " else "a ") + noun

/**
 * Card names add an "s" ("Coppers", "Throne Rooms"), after the token, which has the name alone ("{card:Copper}s");
 * the few that won't can be added here when they come.
 */
internal fun pluralOf(name: String) = "${name}s"

/**
 * A prompt for choosing cards, in rich text (cards and players as tokens, `{card:Gold}`), worded from what the choice is: the verb from [purpose], how many from [min], [max] and [optional], the cards from [what], where they are from
 * [source], and anything the card adds ([suffix], "for +1 Action"). So "You may trash a Treasure from
 * your hand", "Put a Victory card from your hand onto your deck", "Discard any number of cards".
 * Cards that must have different names ([rule]) are "differently named": "Trash 1 to 3 differently named cards".
 * A choice made for another player ([Purpose.DISCARD_FOR_OPPONENT]) says who'll do it, [doneBy]:
 * "Choose a card from Bob's hand for Bob to discard".
 */
internal fun choicePrompt(
	purpose: Purpose,
	what: CardSpec,
	min: Int,
	max: Int,
	optional: Boolean = false,
	source: String? = null,
	after: String? = null,
	suffix: String? = null,
	doneBy: String? = null,
	rule: CardRule? = null,
): String {
	val (start, purposeAfter) = phrasing(purpose, doneBy)
	val count = countOf(what, min, max, rule)
	val mayChooseNone = optional || (min == 0 && max == 1)
	return listOfNotNull(
		if (mayChooseNone) "You may ${start.lowercase()}" else start,
		count, source, after ?: purposeAfter, suffix,
	).joinToString(" ")
}

/**
 * A yes/no question about doing [purpose] to [card]: "Trash Mining Village?", "Put Treasury onto your deck?",
 * with what the card adds after it, [suffix] ("Trash Pixie to receive The Sun's Gift twice?").
 */
internal fun yesNoPrompt(purpose: Purpose, card: CardDef, suffix: String? = null): String {
	val (verb, after) = phrasing(purpose)
	return listOfNotNull(verb, card.token, after, suffix).joinToString(" ") + "?"
}

/** "a Treasure", "2 cards", "up to 4 cards", "any number of Coppers". */
private fun countOf(what: CardSpec, min: Int, max: Int, rule: CardRule? = null): String {
	val plural = (if (rule == CardRule.DifferentNames) "differently named " else "") + what.noun(plural = true)
	fun cards(n: Int) = if (n == 1) what.one() else "$n $plural"
	return when {
		min == max -> cards(max)
		max == ANY_NUMBER -> if (min == 0) "any number of $plural" else "at least $min $plural"
		min == 0 && max == 1 -> cards(1)
		min == 0 -> "up to ${cards(max)}"
		else -> "$min to $max $plural"
	}
}

/**
 * The verb for [purpose], and what follows the cards ("onto your deck"). One done by another
 * player, [doneBy], is a choice for them: "Choose … for Bob to trash".
 */
private fun phrasing(purpose: Purpose, doneBy: String? = null): Pair<String, String?> = when (purpose) {
	Purpose.PLAY -> "Play" to null
	Purpose.GAIN -> "Gain" to null
	Purpose.GAIN_COPY -> "Choose" to "to gain a copy of"
	Purpose.BUY -> "Buy" to null
	Purpose.TRASH -> "Trash" to null
	Purpose.TRASH_FOR_OPPONENT -> "Choose" to "for ${doneBy ?: "them"} to trash"
	Purpose.DISCARD -> "Discard" to null
	Purpose.DISCARD_FOR_OPPONENT -> "Choose" to "for ${doneBy ?: "them"} to discard"
	Purpose.TOP_DECK -> "Put" to "onto your deck"
	Purpose.REVEAL -> "Reveal" to null
	Purpose.PASS -> "Pass" to null
	Purpose.GIVE -> "Choose" to "for ${doneBy ?: "them"} to gain"
	Purpose.SET_ASIDE -> "Set aside" to null
	Purpose.REMOVE_FROM_DECK -> "Put" to null
	Purpose.INHERIT -> "Set aside" to "with your Estate token"
	Purpose.RETURN_TO_SUPPLY -> "Return" to "to the Supply"
	Purpose.TAKE_INTO_HAND -> "Take" to "into your hand"
	Purpose.LEAVE_IN_DISCARD -> "Leave" to "in your discard pile"
	Purpose.EXCHANGE -> "Exchange" to "for a ${cardToken("Changeling")}"
}
