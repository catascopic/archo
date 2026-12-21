package dominion.remote

import dominion.cards.Alms
import dominion.cards.Copper
import dominion.cards.Expedition
import dominion.cards.TravellingFair
import dominion.cli.summaryOf
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Silver
import dominion.game.Answer
import dominion.game.BuyChoice
import dominion.game.CardChoice
import dominion.game.CardRule
import dominion.game.CardTest
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.PlayerScope
import dominion.game.Purchase
import dominion.game.Purpose
import dominion.game.put
import dominion.game.scriptedGame
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * A [RemoteDecider] for Alice, with the test as her client at the other end of the channels:
 * what she's sent before and with a question, and how her replies are checked.
 */
class RemoteDeciderTest : CardTest(players = 3) {
	private val toClient = Channel<ServerMessage>(Channel.UNLIMITED)
	private val fromClient = Channel<ClientMessage>(Channel.UNLIMITED)
	private val remote = RemoteDecider(seat = 0, toClient, fromClient)

	/** The next message the client gets, which must be an [M]. */
	private suspend inline fun <reified M : ServerMessage> next(): M = assertIs<M>(toClient.receive())

	/** Alice is asked to trash up to 2 of [cards] from her hand. */
	private fun trashChoice(vararg cards: dominion.game.CardDef): CardChoice =
		CardChoice("Trash up to 2 cards", Purpose.TRASH, game.put(alice.hand, *cards), min = 0, max = 2)

	@Test
	fun `while another player decides, the client is told what happened, and who it's waiting for`() = runBlocking {
		remote.start(game)
		next<ServerMessage.Welcome>()
		PlayerScope(game, bob).gain(Silver)
		remote.waitingFor(game, seat = 1)
		val gain = next<ServerMessage.Events>().events.single().event as EventData.Move
		assertEquals("Silver", gain.card?.name)
		assertEquals("GAIN", gain.reason)
		assertEquals(ServerMessage.Waiting(1), next<ServerMessage.Waiting>())
	}

	@Test
	fun `the client is welcomed, then sent what it saw happen, then asked`() = runBlocking {
		remote.start(game)
		val welcome = next<ServerMessage.Welcome>()
		assertEquals(0, welcome.you)
		assertEquals(listOf("Alice", "Bob", "Carol"), welcome.players)

		PlayerScope(game, alice).gain(Silver)
		game.put(bob.deck, Gold)
		PlayerScope(game, bob).draw(1)
		val choice = trashChoice(Copper)
		val answer = async { remote.chooseCards(game, alice, choice) }

		val (gain, draw) = next<ServerMessage.Events>().events
		assertEquals("Silver", (gain.event as EventData.Move).card?.name)
		assertNull((draw.event as EventData.Move).card, "Bob's draw is unseen")

		val question = next<ServerMessage.Question>()
		assertEquals(0, question.player)
		val ask = assertIs<Ask.Cards>(question.ask)
		assertEquals(listOf("Copper"), ask.options.map { it.name })
		assertEquals(ZoneKind.HAND, ask.zone?.kind)
		assertNull(ask.options.single().zone, "the question says where they all are")
		val bobSeen = question.view.players[1]
		assertNull(bobSeen.hand, "Alice doesn't see Bob's hand")
		assertNull(bobSeen.deckSize, "nor how many cards are in his deck")
		assertEquals(1, bobSeen.handSize)

		fromClient.send(ClientMessage.Cards(question.id, listOf(ask.options.single().id)))
		assertEquals(Answer.Chosen(choice.options), answer.await())
	}

	@Test
	fun `a reply that doesn't fit is rejected, and the question stands`() = runBlocking {
		val choice = trashChoice(Copper, Estate, Gold)
		val answer = async { remote.chooseCards(game, alice, choice) }
		val question = next<ServerMessage.Question>()
		val (copper, estate, gold) = choice.options.map { it.id }

		fromClient.send(ClientMessage.Cards(question.id + 1, listOf(copper))) // a question not asked
		fromClient.send(ClientMessage.Option(question.id, 0)) // the wrong kind of answer
		fromClient.send(ClientMessage.Cards(question.id, listOf(-1))) // not an option
		fromClient.send(ClientMessage.Cards(question.id, listOf(copper, estate, gold))) // too many
		fromClient.send(ClientMessage.Cards(question.id, listOf(copper, copper))) // the same card twice
		fromClient.send(ClientMessage.SpendCoffers(question.id, 1)) // none to spend
		repeat(6) { next<ServerMessage.Rejected>() }

		fromClient.send(ClientMessage.Cards(question.id, listOf(estate, copper)))
		assertEquals(Answer.Chosen(listOf(choice.options[1], choice.options[0])), answer.await())
	}

	@Test
	fun `a choice's rule is sent by name, and a reply that breaks it is rejected`() = runBlocking {
		val choice = CardChoice("Choose up to 3", Purpose.GAIN, game.put(alice.inPlay, Gold, Gold, Silver), 0, 2, rule = CardRule.DifferentNames)
		val answer = async { remote.chooseCards(game, alice, choice) }
		val question = next<ServerMessage.Question>()
		assertEquals("differentNames", assertIs<Ask.Cards>(question.ask).rule)
		val (gold, otherGold, silver) = choice.options.map { it.id }

		fromClient.send(ClientMessage.Cards(question.id, listOf(gold, otherGold)))
		assertEquals("Gold is chosen twice, but the cards must have different names.", next<ServerMessage.Rejected>().reason)
		fromClient.send(ClientMessage.Cards(question.id, listOf(otherGold, silver)))
		assertEquals(Answer.Chosen(listOf(choice.options[1], choice.options[2])), answer.await())
	}

	@Test
	fun `a choice without a rule sends none`() = runBlocking {
		val choice = trashChoice(Copper)
		async { remote.chooseCards(game, alice, choice) }
		val question = next<ServerMessage.Question>()
		assertNull(assertIs<Ask.Cards>(question.ask).rule)
		assertFalse("rule" in protocolJson.encodeToString(ServerMessage.serializer(), question), "left out, not sent as null")
		fromClient.send(ClientMessage.Cards(question.id, emptyList()))
	}

	@Test
	fun `the buy question with Events takes a card by id or an Event by name, or neither, but not both`() = runBlocking {
		val cards = game.supply.topCards.filter { it.def == Copper || it.def == Silver }
		val choice = BuyChoice("Buy a card (you have \$3)", cards, listOf(Alms, Expedition))
		val answer = async { remote.chooseBuy(game, alice, choice) }
		val question = next<ServerMessage.Question>()
		val ask = assertIs<Ask.Buy>(question.ask)
		assertEquals(listOf(OfferedEvent("Alms"), OfferedEvent("Expedition")), ask.events)
		assertEquals(listOf("Copper", "Silver"), ask.cards.map { it.name })

		fromClient.send(ClientMessage.Buy(question.id, card = cards[0].id, event = "Alms")) // both
		fromClient.send(ClientMessage.Buy(question.id, event = "Ball")) // not offered
		fromClient.send(ClientMessage.Cards(question.id, listOf(cards[0].id))) // the wrong kind of answer
		repeat(3) { next<ServerMessage.Rejected>() }
		fromClient.send(ClientMessage.Buy(question.id, event = "expedition"))
		assertEquals(Answer.Chosen(Purchase.OfEvent(Expedition)), answer.await())

		val nothing = async { remote.chooseBuy(game, alice, choice) }
		fromClient.send(ClientMessage.Buy(next<ServerMessage.Question>().id))
		assertEquals(Answer.Chosen(null), nothing.await())
	}

	@Test
	fun `the welcome names the game's Events`() = runBlocking {
		val withEvents = scriptedGame(events = listOf(TravellingFair))
		val welcome = welcome(withEvents, withEvents.players[0].id)
		assertEquals(listOf("Travelling Fair"), welcome.events)
	}

	@Test
	fun `Coffers can be spent instead of answering, as many as there are`() = runBlocking {
		alice.coffers = 2
		val answer = async { remote.chooseCards(game, alice, trashChoice(Copper)) }
		val question = next<ServerMessage.Question>()
		assertEquals(2, question.coffers)
		fromClient.send(ClientMessage.SpendCoffers(question.id, 3))
		next<ServerMessage.Rejected>()
		fromClient.send(ClientMessage.SpendCoffers(question.id, 2))
		assertEquals(Answer.SpendCoffers(2), answer.await())
	}

	@Test
	fun `Villagers can be spent instead of answering in your Action phase, as many as there are`() = runBlocking {
		alice.villagers = 2
		val answer = async { remote.chooseCards(game, alice, trashChoice(Copper)) }
		val question = next<ServerMessage.Question>()
		assertEquals(2, question.villagers)
		assertEquals(2, question.view.players[0].villagers)
		fromClient.send(ClientMessage.SpendVillagers(question.id, 3))
		next<ServerMessage.Rejected>()
		fromClient.send(ClientMessage.SpendVillagers(question.id, 2))
		assertEquals(Answer.SpendVillagers(2), answer.await())
	}

	@Test
	fun `Villagers can't be spent outside your Action phase, though the view shows them`() = runBlocking {
		bob.villagers = 2
		val bobs = RemoteDecider(seat = 1, toClient, fromClient)
		val answer = async { bobs.chooseCards(game, bob, trashChoice(Copper)) }
		val question = next<ServerMessage.Question>()
		assertEquals(0, question.villagers)
		assertEquals(2, question.view.players[1].villagers)
		fromClient.send(ClientMessage.SpendVillagers(question.id, 1))
		next<ServerMessage.Rejected>()
		fromClient.send(ClientMessage.Cards(question.id, emptyList()))
		assertEquals(Answer.Chosen(emptyList()), answer.await())
	}

	@Test
	fun `Debt can be paid off instead of answering, as much as there's Debt and $ for`() = runBlocking {
		alice.debt = 5
		turn.record.coins = 3
		val answer = async { remote.chooseCards(game, alice, trashChoice(Copper)) }
		val question = next<ServerMessage.Question>()
		assertEquals(3, question.debt)
		assertEquals(5, question.view.players.first { it.seat == 0 }.debt)
		fromClient.send(ClientMessage.PayOffDebt(question.id, 4))
		next<ServerMessage.Rejected>()
		fromClient.send(ClientMessage.PayOffDebt(question.id, 3))
		assertEquals(Answer.PayOffDebt(3), answer.await())
	}

	@Test
	fun `a card is named by any card's name, whatever its case`() = runBlocking {
		val answer = async {
			remote.nameCard(game, alice, dominion.game.NameChoice("Name a card", dominion.game.NameFor.GUESS, alice, suggestions = listOf(Copper)))
		}
		val question = next<ServerMessage.Question>()
		fromClient.send(ClientMessage.Name(question.id, "Nothing"))
		next<ServerMessage.Rejected>()
		fromClient.send(ClientMessage.Name(question.id, "gold"))
		assertEquals(Answer.Chosen(Gold), answer.await())
	}
}
