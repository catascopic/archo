package dominion.remote

import kotlin.random.Random

/**
 * A random reply to [question] that fits it: what the tests' remote players answer. It says back
 * the question's timeline, as a client does.
 */
internal fun randomReply(question: ServerMessage.Question, random: Random): ClientMessage.Reply {
	val id = question.id
	val timeline = question.timeline
	return when (val ask = question.ask) {
		is Ask.Cards -> {
			// With "differentNames" (Pilgrimage), one card of each name at most.
			val differentNames = ask.rule == "differentNames"
			val most = minOf(ask.max, if (differentNames) ask.options.distinctBy { it.name }.size else ask.options.size)
			val count = if (ask.min > most || ask.optional && random.nextInt(4) == 0) 0 else random.nextInt(ask.min, most + 1)
			val shuffled = ask.options.shuffled(random)
			ClientMessage.Cards(id, (if (differentNames) shuffled.distinctBy { it.name } else shuffled).take(count).map { it.id }, timeline)
		}
		is Ask.Option -> ClientMessage.Option(id, random.nextInt(ask.options.size), timeline)
		is Ask.Options -> ClientMessage.Options(id, ask.options.indices.shuffled(random).take(ask.count), timeline)
		is Ask.YesNo -> ClientMessage.YesNo(id, random.nextBoolean(), timeline)
		is Ask.Amount -> ClientMessage.Amount(id, if (ask.canPass && random.nextInt(4) == 0) null else random.nextInt(ask.least, ask.most + 1), timeline)
		is Ask.Payment -> ClientMessage.Payment(id, random.nextInt(ask.coins + 1), random.nextInt(ask.potions + 1), timeline)
		is Ask.Name -> ClientMessage.Name(id, ask.suggestions.randomOrNull(random) ?: "Copper", timeline)
		is Ask.Order -> ClientMessage.Cards(id, ask.cards.shuffled(random).map { it.id }, timeline)
		is Ask.Buy -> when (random.nextInt(3)) {
			0 -> ClientMessage.Buy(id, card = ask.cards.randomOrNull(random)?.id, timeline = timeline)
			1 -> ClientMessage.Buy(id, event = ask.events.randomOrNull(random)?.name, timeline = timeline)
			else -> ClientMessage.Buy(id, timeline = timeline)
		}
	}
}
