package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cli.chooseExtraPiles
import dominion.game.OrderPurpose
import dominion.game.AmountChoice
import dominion.game.Answer
import dominion.game.BuyChoice
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.CardDef
import dominion.game.Cost
import dominion.game.Decider
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.OptionChoice
import dominion.game.PaymentChoice
import dominion.game.Player
import dominion.game.PlayerId
import dominion.game.Purchase
import dominion.game.Seat
import dominion.game.Sight
import dominion.game.YesNoChoice
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertNull

/**
 * Bots play every kingdom card we have, ten at a time, with every question, view, event and
 * answer going through the protocol: each is made into a message, written as JSON and read back,
 * and the bot's answer is sent back as a reply and read into the engine's answer. So every
 * question the engine asks can be said in the protocol, and every answer said back.
 */
class ProtocolRoundTripTest {
	/** The kinds of question and event that came up, by their "type". */
	private val kindsSeen = mutableSetOf<String>()

	/** [message] written as JSON and read back, which must give the same message. */
	private inline fun <reified M> roundTripped(message: M): M {
		val back = protocolJson.decodeFromString<M>(protocolJson.encodeToString(message))
		assertEquals(message, back)
		return back
	}

	/** The reply that gives [value], the bot's answer to [ask]. */
	@Suppress("UNCHECKED_CAST") // the answer's type follows from the kind of question
	private fun replyTo(ask: Ask, value: Any?): ClientMessage.Reply = when (ask) {
		is Ask.Cards, is Ask.Order -> ClientMessage.Cards(1, (value as List<Card>).map { it.id })
		is Ask.Option -> ClientMessage.Option(1, value as Int)
		is Ask.Amount -> ClientMessage.Amount(1, value as Int?)
		is Ask.Payment -> (value as Cost).let { ClientMessage.Payment(1, it.coins, it.potions) }
		is Ask.Options -> ClientMessage.Options(1, value as List<Int>)
		is Ask.YesNo -> ClientMessage.YesNo(1, value as Boolean)
		is Ask.Name -> ClientMessage.Name(1, (value as CardDef).name)
		is Ask.Buy -> when (value) {
			is Purchase.OfCard -> ClientMessage.Buy(1, card = value.card.id)
			is Purchase.OfEvent -> ClientMessage.Buy(1, event = value.event.name)
			is Purchase.OfProject -> ClientMessage.Buy(1, project = value.project.name)
			else -> ClientMessage.Buy(1)
		}
	}

	/** A seat whose [bot] is asked each question after it has gone through the protocol. */
	private inner class ThroughProtocol(private val bot: Decider, seat: Int) : Decider {
		private val viewer = PlayerId(seat)
		private val sight = Sight(viewer)
		private var seen = 0

		override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice) =
			roundTrip(game, player, choice.prompt, asked(game, choice)) { bot.chooseCards(game, player, choice) }

		override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice) =
			roundTrip(game, player, choice.prompt, asked(game, choice)) { bot.chooseOption(game, player, choice) }

		override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int) =
			roundTrip(game, player, choice.prompt, asked(choice, count)) { bot.chooseOptions(game, player, choice, count) }

		override suspend fun nameCard(game: Game, player: Player, choice: NameChoice) =
			roundTrip(game, player, choice.prompt, asked(choice)) { bot.nameCard(game, player, choice) }

		override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>, purpose: OrderPurpose) =
			roundTrip(game, player, prompt, askedOrder(cards, purpose)) { bot.orderCards(game, player, prompt, cards, purpose) }

		override suspend fun confirm(game: Game, player: Player, choice: YesNoChoice) =
			roundTrip(game, player, choice.prompt, asked(choice)) { bot.confirm(game, player, choice) }

		override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice) =
			roundTrip(game, player, choice.prompt, asked(choice)) { bot.chooseAmount(game, player, choice) }

		override suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice) =
			roundTrip(game, player, choice.prompt, asked(choice)) { bot.choosePayment(game, player, choice) }

		override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice) =
			roundTrip(game, player, choice.prompt, asked(game, choice)) { bot.chooseBuy(game, player, choice) }

		private suspend fun <T> roundTrip(game: Game, player: Player, prompt: String, asked: Asked<T>, answer: suspend () -> Answer<T>): Answer<T> {
			while (seen < game.log.size) {
				val event = eventData(game, sight.see(game.log[seen++]))
				kindsSeen += event::class.simpleName!!
				roundTripped<ServerMessage>(ServerMessage.Events(listOf(SeenEvent(event))))
			}
			val view = playerView(game, sight)
			for (other in view.players.filter { it.seat != viewer.index }) {
				assertNull(other.deckSize, "only a deck's owner knows its size")
				assertNull(other.cards, "or what cards they have")
			}
			val sent = ServerMessage.Question(1, player.id.index, prompt, game.coffersSpendableBy(player), asked.ask, view)
			val question = roundTripped<ServerMessage>(sent) as ServerMessage.Question
			kindsSeen += "ask:" + protocolJson.encodeToJsonElement<Ask>(question.ask).jsonObject.getValue("type").jsonPrimitive.content

			val botAnswer = answer()
			val reply = when (botAnswer) {
				is Answer.SpendCoffers -> ClientMessage.SpendCoffers(1, botAnswer.count)
				is Answer.SpendVillagers -> ClientMessage.SpendVillagers(1, botAnswer.count)
				is Answer.PayOffDebt -> ClientMessage.PayOffDebt(1, botAnswer.count)
				is Answer.Give, is Answer.EndGame -> error("Bots don't cheat")
				is Answer.Chosen -> replyTo(question.ask, botAnswer.value)
			}
			val received = roundTripped<ClientMessage>(reply) as ClientMessage.Reply
			if (received is ClientMessage.SpendCoffers) return Answer.SpendCoffers(received.count)
			if (received is ClientMessage.SpendVillagers) return Answer.SpendVillagers(received.count)
			if (received is ClientMessage.PayOffDebt) return Answer.PayOffDebt(received.count)
			val read = asked.read(received)
			assertEquals((botAnswer as Answer.Chosen).value, read)
			return Answer.Chosen(read)
		}
	}

	@Test
	fun `bots play every kingdom card through the protocol`() {
		runBlocking {
			for ((i, kingdom) in ALL_KINGDOM_CARDS.chunked(10).filter { it.size == 10 }.withIndex()) {
				val seats = listOf("A", "B", "C").mapIndexed { seat, name -> Seat(name, ThroughProtocol(HeuristicBot(), seat)) }
				val random = Random(i)
				// Two Events in each game, a different two each time, so the buy question with Events comes up too.
				val events = ALL_EVENTS.chunked(2)[i % ALL_EVENTS.chunked(2).size]
				Game(seats, kingdom, random, extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random), events = events).playToEnd(turnLimit = 300)
			}
		}
		// Every kind of question came up, so none went untried. The serializer describes a sealed
		// type as a "type" and a "value", and the value's elements are the kinds, by their names.
		val kinds = Ask.serializer().descriptor.getElementDescriptor(1)
		val asks = (0 until kinds.elementsCount).map { "ask:" + kinds.getElementName(it) }
		assertTrue(asks.size > 1, "the serializer listed the kinds of question")
		assertEquals(asks.toSet(), kindsSeen.filter { it.startsWith("ask:") }.toSet())
	}
}
