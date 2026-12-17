package dominion.remote

import dominion.cards.EVERY_CARD
import dominion.game.AmountChoice
import dominion.game.BuyChoice
import dominion.game.Cost
import dominion.game.PaymentChoice
import dominion.game.Purchase
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.ANY_NUMBER
import dominion.game.CardRule
import dominion.game.CardSpec
import dominion.game.CardText
import dominion.game.CardWording
import dominion.game.ownerOf
import dominion.game.wordKey
import dominion.game.CostLimit
import dominion.game.CostRange
import dominion.game.CostRelation
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.Occasion
import dominion.game.OptionChoice
import dominion.game.OrderPurpose
import dominion.game.Step
import dominion.game.YesNoChoice

/*
 * Each of the engine's questions ([dominion.game.Decider]) as it's sent ([Ask]), with how to read
 * a reply to it. A reply is checked here as fully as the engine checks an answer, so whatever a
 * client sends, the engine never gets an answer it would refuse: a refused answer stops the game.
 */

/** A reply that doesn't answer the question, and why, in words for the player. */
internal class BadReply(reason: String) : Exception(reason)

/**
 * A question as it's sent ([ask]), and how to read a reply to it into the engine's answer
 * ([read]), which throws [BadReply] for one that doesn't fit. `<T>` is the answer's type: the
 * cards chosen, an option's index, yes or no, a card named.
 */
internal class Asked<T>(val ask: Ask, val read: (ClientMessage.Reply) -> T)

/**
 * `inline` and `reified`, as in `Extensions.getOrPut`: R is known where this is called, so
 * `as? R` checks for the right kind of reply.
 */
private inline fun <reified R : ClientMessage.Reply> ClientMessage.Reply.expect(kind: String): R =
	this as? R ?: throw BadReply("This question is answered with $kind")

private fun bad(reason: String): Nothing = throw BadReply(reason)

/** The options' cards, by id, in the order given; each must be one of [options], and none twice. */
private fun cardsById(ids: List<Int>, options: List<Card>): List<Card> {
	val chosen = ids.map { id -> options.find { it.id == id } ?: bad("Card $id isn't one of the options") }
	if (chosen.toSet().size != chosen.size) bad("A card was chosen twice")
	return chosen
}

internal fun asked(game: Game, choice: CardChoice) = offeredCards(game, choice.options).let { offered -> Asked(
	Ask.Cards(
		purpose = choice.purpose.name,
		options = offered.cards,
		min = choice.min,
		max = choice.max,
		optional = choice.optional,
		subject = choice.subject?.let(::seenCard),
		rule = choice.rule?.let(::ruleName),
		wording = choice.wording?.let(::wordingInfo),
		zone = offered.zone,
		step = choice.step?.let(::stepName),
		reactingTo = (choice.step as? Step.React)?.let { reactingTo(it.occasion) },
		words = choice.words?.let(::phrase),
	),
) { reply ->
	val chosen = cardsById(reply.expect<ClientMessage.Cards>("cards").cards, choice.options)
	val fits = chosen.size in choice.min..choice.max || choice.optional && chosen.isEmpty()
	if (!fits) bad("Choose ${if (choice.optional) "none, or " else ""}${choice.min} to ${choice.max} cards")
	choice.rule?.problemWith(chosen)?.let(::bad)
	chosen
} }

/** Cards offered, and the one zone they're all in, if they are: then no card says its own. */
private class Offered(val zone: ZoneRef?, val cards: List<OfferedCard>)

private fun offeredCards(game: Game, cards: List<Card>): Offered {
	// Every Supply pile is a zone of its own, but to a question they're all "the Supply".
	val zones = cards.map { zoneRef(game, game.zoneOf(it)!!).let { zone -> if (zone.kind == ZoneKind.SUPPLY) ZoneRef(ZoneKind.SUPPLY, "Supply") else zone } }
	val shared = zones.distinct().singleOrNull()
	return Offered(shared, cards.mapIndexed { i, card -> OfferedCard(card.id, card.def.name, if (shared == null) zones[i] else null) })
}

/** What a prompt was worded from, as the protocol says it ([Wording]). */
internal fun wordingInfo(wording: CardWording) = Wording(
	allowed = specInfo(wording.what),
	min = wording.min,
	max = wording.max.takeIf { it != ANY_NUMBER },
	suffix = wording.suffix?.let(::phrase),
	doneBy = wording.doneBy,
	to = wording.to,
	downTo = wording.downTo,
)

/** A [Step]'s name in the protocol ([Ask.Cards.step]). */
private fun stepName(step: Step): String = when (step) {
	Step.ActionPhase -> "actionPhase"
	Step.Treasures -> "treasures"
	Step.Buy -> "buy"
	Step.PlayFirst -> "playFirst"
	Step.DiscardOrPutBack -> "discardOrPutBack"
	is Step.React -> "react"
	Step.PutDeckIntoDiscardPile -> "putDeckIntoDiscardPile"
}

/** A card's own words, as the protocol sends them ([Phrase]). */
internal fun phrase(text: CardText) = Phrase(
	card = ownerOf(text.word).name,
	key = wordKey(text.word),
	numbers = text.args.numbers,
	cards = text.args.cards,
	players = text.args.players.mapValues { it.value.id.index },
)

/** What set off a response window, as the protocol says it ([ReactingTo]). */
private fun reactingTo(occasion: Occasion) = ReactingTo(occasion.kind.wireName(), occasion.by.index, occasion.cards.map { it.name })

/** A spec as data: the kind of card, then each qualifier where it belongs ([SpecInfo]). */
internal fun specInfo(spec: CardSpec): SpecInfo {
	val head = spec.headPart
	val qualifiers = spec.qualifierParts
	return SpecInfo(
		types = when (head) {
			is CardSpec.OfType -> listOf("${head.type}")
			is CardSpec.OfAnyType -> head.types.map { "$it" }
			else -> null
		},
		notType = (head as? CardSpec.NotOfType)?.type?.let { "$it" },
		names = when (head) {
			is CardSpec.Named -> listOf(head.card.name)
			is CardSpec.AnyNamed -> head.cards.map { it.name }
			else -> null
		},
		pile = when (head) {
			is CardSpec.FromPile -> head.pile.name
			is CardSpec.FromSupplyPile -> head.pile.name
			else -> null
		},
		costs = qualifiers.mapNotNull {
			when (it) {
				is CostLimit -> CostConstraint(relationName(it.relation), limit = costInfo(it.limit))
				is CostRange -> CostConstraint("between", low = it.low, high = it.high)
				else -> null
			}
		},
		except = qualifiers.filterIsInstance<CardSpec.Except>().map { it.card.name },
		exceptTypes = qualifiers.filterIsInstance<CardSpec.ExceptTypes>().flatMap { it.types.map { type -> "$type" } },
		noCopyInPlay = qualifiers.any { it is CardSpec.NoCopyInPlay },
		where = qualifiers.filterIsInstance<CardSpec.Where>().map { phrase(it.text) },
	)
}

private fun relationName(relation: CostRelation) = when (relation) {
	CostRelation.UP_TO -> "upTo"
	CostRelation.EXACTLY -> "exactly"
	CostRelation.LESS -> "lessThan"
}

/** A rule's name in the protocol (see [Ask.Cards.rule]). */
private fun ruleName(rule: CardRule): String = when (rule) {
	CardRule.DifferentNames -> "differentNames"
}

/** A card from the Supply by id, or an Event by name, or neither to stop: one of what's offered, and not both. */
internal fun asked(game: Game, choice: BuyChoice) = Asked(
	Ask.Buy(
		cards = offeredCards(game, choice.cards).cards,
		events = choice.events.map { OfferedEvent(it.name) },
		zone = offeredCards(game, choice.cards).zone,
	),
) { reply ->
	val buy = reply.expect<ClientMessage.Buy>("buy")
	when {
		buy.card != null && buy.event != null -> bad("Buy a card or an Event, not both")
		buy.card != null -> Purchase.OfCard(cardsById(listOf(buy.card), choice.cards).single())
		buy.event != null -> Purchase.OfEvent(choice.events.find { it.name.equals(buy.event, ignoreCase = true) } ?: bad("${buy.event} isn't an Event you can buy now"))
		else -> null
	}
}

internal fun asked(choice: OptionChoice) = Asked(Ask.Option(
	choice.labels.map(::markup), choice.subject?.let(::seenCard), choice.options.map { optionKey(it.value, choice.asker) },
	ownPrompt = choice.ownPrompt, step = choice.step?.let(::stepName), reactingTo = (choice.step as? Step.React)?.let { reactingTo(it.occasion) },
	numbers = choice.numbers, words = choice.words?.let(::phrase),
)) { reply ->
	reply.expect<ClientMessage.Option>("an option").index.also { if (it !in choice.options.indices) bad("There's no option $it") }
}

internal fun asked(choice: OptionChoice, count: Int) = Asked(Ask.Options(
	choice.labels.map(::markup), count, choice.subject?.let(::seenCard), choice.options.map { optionKey(it.value, choice.asker) },
	ownPrompt = choice.ownPrompt, words = choice.words?.let(::phrase),
)) { reply ->
	val indexes = reply.expect<ClientMessage.Options>("options").indexes
	if (indexes.size != count || indexes.toSet().size != count) bad("Choose $count different options")
	if (indexes.any { it !in choice.options.indices }) bad("There are only ${choice.options.size} options")
	indexes
}

internal fun asked(choice: YesNoChoice) = Asked(Ask.YesNo(choice.purpose.name, seenCard(choice.card), choice.suffix?.let(::phrase))) { reply ->
	reply.expect<ClientMessage.YesNo>("yes or no").yes
}

internal fun asked(choice: AmountChoice) =
	Asked(Ask.Amount(
	choice.range.first, choice.range.last, choice.canPass, choice.subject?.let(::seenCard),
	purpose = choice.purpose.wireName(), highBid = choice.highBid?.amount, highBidder = choice.highBid?.bidder?.id?.index,
	card = choice.asker?.name,
)) { reply ->
		reply.expect<ClientMessage.Amount>("an amount").amount.also {
			if (!choice.allows(it)) bad(if (it == null) "You can't pass" else "Choose from ${choice.range.first} to ${choice.range.last}")
		}
	}

internal fun asked(choice: PaymentChoice) = Asked(Ask.Payment(choice.most.coins, choice.most.potions, choice.subject?.let(::seenCard), choice.purpose.wireName())) { reply ->
	val payment = reply.expect<ClientMessage.Payment>("an amount of \$")
	Cost(payment.coins, payment.potions).also { if (!choice.allows(it)) bad("Pay from \$0 to ${choice.most}") }
}

/** Any card may be named, so a name is looked up among every card there is, not only the suggestions. */
internal fun asked(choice: NameChoice) = Asked(Ask.Name(choice.why.name, choice.about.id.index, choice.suggestions.map { it.name }, choice.asker?.name)) { reply ->
	val name = reply.expect<ClientMessage.Name>("a card's name").name
	(choice.suggestions + EVERY_CARD).firstOrNull { it.name.equals(name, ignoreCase = true) } ?: bad("There's no card called \"$name\"")
}

internal fun askedOrder(cards: List<Card>, purpose: OrderPurpose) = Asked(Ask.Order(cards.map(::seenCard), purpose.wireName())) { reply ->
	val order = cardsById(reply.expect<ClientMessage.Cards>("cards").cards, cards)
	if (order.size != cards.size) bad("Put all ${cards.size} cards in order")
	order
}

/** An enum constant's name as it goes on the wire: `PAY_DEBT` as "payDebt". */
private fun Enum<*>.wireName(): String =
	name.lowercase().split("_").mapIndexed { i, word -> if (i == 0) word else word.replaceFirstChar(Char::uppercase) }.joinToString("")
