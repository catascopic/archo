package dominion.remote

import dominion.cards.EVERY_CARD
import dominion.game.AmountChoice
import dominion.game.BuyChoice
import dominion.game.Cost
import dominion.game.PaymentChoice
import dominion.game.Purchase
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.CardRule
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.OptionChoice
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

internal fun asked(game: Game, choice: CardChoice) = Asked(
	Ask.Cards(
		purpose = choice.purpose.name,
		options = choice.options.map { OfferedCard(it.id, it.def.name, costNow(game, it.def), zoneRef(game, game.zoneOf(it)!!)) },
		min = choice.min,
		max = choice.max,
		optional = choice.optional,
		subject = choice.subject?.let(::seenCard),
		rule = choice.rule?.let(::ruleName),
	),
) { reply ->
	val chosen = cardsById(reply.expect<ClientMessage.Cards>("cards").cards, choice.options)
	val fits = chosen.size in choice.min..choice.max || choice.optional && chosen.isEmpty()
	if (!fits) bad("Choose ${if (choice.optional) "none, or " else ""}${choice.min} to ${choice.max} cards")
	choice.rule?.problemWith(chosen)?.let(::bad)
	chosen
}

/** A rule's name in the protocol (see [Ask.Cards.rule]). */
private fun ruleName(rule: CardRule): String = when (rule) {
	CardRule.DifferentNames -> "differentNames"
}

/** A card from the Supply by id, or an Event by name, or neither to stop: one of what's offered, and not both. */
internal fun asked(game: Game, choice: BuyChoice) = Asked(
	Ask.Buy(
		cards = choice.cards.map { OfferedCard(it.id, it.def.name, costNow(game, it.def), zoneRef(game, game.zoneOf(it)!!)) },
		events = choice.events.map { OfferedEvent(it.name, costInfo(it.cost)) },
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

internal fun asked(choice: OptionChoice) = Asked(Ask.Option(choice.labels.map(::markup), choice.subject?.let(::seenCard))) { reply ->
	reply.expect<ClientMessage.Option>("an option").index.also { if (it !in choice.options.indices) bad("There's no option $it") }
}

internal fun asked(choice: OptionChoice, count: Int) = Asked(Ask.Options(choice.labels.map(::markup), count, choice.subject?.let(::seenCard))) { reply ->
	val indexes = reply.expect<ClientMessage.Options>("options").indexes
	if (indexes.size != count || indexes.toSet().size != count) bad("Choose $count different options")
	if (indexes.any { it !in choice.options.indices }) bad("There are only ${choice.options.size} options")
	indexes
}

internal fun asked(choice: YesNoChoice) = Asked(Ask.YesNo(choice.purpose.name, seenCard(choice.card))) { reply ->
	reply.expect<ClientMessage.YesNo>("yes or no").yes
}

internal fun asked(choice: AmountChoice) =
	Asked(Ask.Amount(choice.range.first, choice.range.last, choice.canPass, choice.subject?.let(::seenCard))) { reply ->
		reply.expect<ClientMessage.Amount>("an amount").amount.also {
			if (!choice.allows(it)) bad(if (it == null) "You can't pass" else "Choose from ${choice.range.first} to ${choice.range.last}")
		}
	}

internal fun asked(choice: PaymentChoice) = Asked(Ask.Payment(choice.most.coins, choice.most.potions, choice.subject?.let(::seenCard))) { reply ->
	val payment = reply.expect<ClientMessage.Payment>("an amount of \$")
	Cost(payment.coins, payment.potions).also { if (!choice.allows(it)) bad("Pay from \$0 to ${choice.most}") }
}

/** Any card may be named, so a name is looked up among every card there is, not only the suggestions. */
internal fun asked(choice: NameChoice) = Asked(Ask.Name(choice.why.name, choice.about.id.index, choice.suggestions.map { it.name })) { reply ->
	val name = reply.expect<ClientMessage.Name>("a card's name").name
	(choice.suggestions + EVERY_CARD).firstOrNull { it.name.equals(name, ignoreCase = true) } ?: bad("There's no card called \"$name\"")
}

internal fun askedOrder(cards: List<Card>) = Asked(Ask.Order(cards.map(::seenCard))) { reply ->
	val order = cardsById(reply.expect<ClientMessage.Cards>("cards").cards, cards)
	if (order.size != cards.size) bad("Put all ${cards.size} cards in order")
	order
}
