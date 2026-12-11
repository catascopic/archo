package dominion.remote

import kotlin.random.Random

/** A random reply to [question] that fits it: what the tests' remote players answer. */
internal fun randomReply(question: ServerMessage.Question, random: Random): ClientMessage.Reply = when (val ask = question.ask) {
	is Ask.Cards -> {
		val most = minOf(ask.max, ask.options.size)
		val count = if (ask.min > most || ask.optional && random.nextInt(4) == 0) 0 else random.nextInt(ask.min, most + 1)
		ClientMessage.Cards(question.id, ask.options.shuffled(random).take(count).map { it.id })
	}
	is Ask.Option -> ClientMessage.Option(question.id, random.nextInt(ask.options.size))
	is Ask.Options -> ClientMessage.Options(question.id, ask.options.indices.shuffled(random).take(ask.count))
	is Ask.YesNo -> ClientMessage.YesNo(question.id, random.nextBoolean())
	is Ask.Amount -> ClientMessage.Option(question.id, random.nextInt(ask.amounts.size))
	is Ask.Name -> ClientMessage.Name(question.id, ask.suggestions.randomOrNull(random) ?: "Copper")
	is Ask.Order -> ClientMessage.Cards(question.id, ask.cards.shuffled(random).map { it.id })
	is Ask.Buy -> when (random.nextInt(3)) {
		0 -> ClientMessage.Buy(question.id, card = ask.cards.randomOrNull(random)?.id)
		1 -> ClientMessage.Buy(question.id, event = ask.events.randomOrNull(random)?.name)
		else -> ClientMessage.Buy(question.id)
	}
}
