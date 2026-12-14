package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Estate
import dominion.cards.Militia
import dominion.cards.Moat
import dominion.cards.Torturer
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.ScriptedDecider
import dominion.game.Seat
import dominion.game.defs
import dominion.game.put
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * An Attack's victims who play from elsewhere are sent their questions at once, each by their own
 * [RemoteDecider], and their answers are carried out in turn order whichever comes first.
 */
class AskingAtOnceTest {
	private val toBob = Channel<ServerMessage>(Channel.UNLIMITED)
	private val fromBob = Channel<ClientMessage>(Channel.UNLIMITED)
	private val toCarol = Channel<ServerMessage>(Channel.UNLIMITED)
	private val fromCarol = Channel<ClientMessage>(Channel.UNLIMITED)
	private val game = Game(
		listOf(Seat("Alice", ScriptedDecider()), Seat("Bob", RemoteDecider(1, toBob, fromBob)), Seat("Carol", RemoteDecider(2, toCarol, fromCarol))),
		emptyList(), Random(0), startingDeck = emptyList(),
	)
	private val alice = game.players[0]
	private val bob = game.players[1]
	private val carol = game.players[2]

	/** The next question sent on [channel], skipping what comes before it; failing, rather than waiting forever, if none comes. */
	private suspend fun questionOn(channel: ReceiveChannel<ServerMessage>): ServerMessage.Question = withTimeout(5_000) {
		var message = channel.receive()
		while (message !is ServerMessage.Question) message = channel.receive()
		message
	}

	/** A reply to [question] choosing the options named [name]. */
	private fun choosing(question: ServerMessage.Question, name: String) =
		ClientMessage.Cards(question.id, assertIs<Ask.Cards>(question.ask).options.filter { it.name == name }.map { it.id })

	/** The next message on [channel] that's a [M], skipping the rest; failing, rather than waiting forever, if none comes. */
	private suspend inline fun <reified M : ServerMessage> next(channel: ReceiveChannel<ServerMessage>): M = withTimeout(5_000) {
		var message = channel.receive()
		while (message !is M) message = channel.receive()
		message
	}

	@Test
	fun `a victim asked ahead can put off deciding until their go, and is asked anew then`() = runBlocking {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		val bobsQuestion = questionOn(toBob)
		val carolsQuestion = questionOn(toCarol)
		assertEquals(false, bobsQuestion.ahead, "no one before Bob")
		assertEquals(true, carolsQuestion.ahead)
		fromCarol.send(ClientMessage.Defer(carolsQuestion.id))
		fromBob.send(choosing(bobsQuestion, "Estate"))

		// Carol is told what Bob did, then asked again, with a new question, not ahead.
		var seenBobDiscard = false
		var again: ServerMessage.Question? = null
		while (again == null) {
			when (val message = withTimeout(5_000) { toCarol.receive() }) {
				is ServerMessage.Events -> if (message.events.any { it.text?.contains("Bob discards") == true }) seenBobDiscard = true
				is ServerMessage.Question -> again = message
				else -> {}
			}
		}
		assertTrue(seenBobDiscard, "Carol saw Bob's discards before being asked again")
		assertEquals(carolsQuestion.id + 1, again.id)
		assertEquals(false, again.ahead)
		fromCarol.send(choosing(again, "Estate"))
		playing.await()

		assertEquals(listOf(Copper, Copper, Copper), carol.hand.defs())
	}

	@Test
	fun `a question put off is put off again when the game is played again from the replies, as for an undo`() = runBlocking {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }
		val bobsQuestion = questionOn(toBob)
		val carolsQuestion = questionOn(toCarol)
		fromCarol.send(ClientMessage.Defer(carolsQuestion.id))
		fromBob.send(choosing(bobsQuestion, "Estate"))
		fromCarol.send(choosing(questionOn(toCarol), "Estate"))
		playing.await()
		val bobsReplies = (game.deciderFor(bob) as RemoteDecider).replies.toList()
		val carolsReplies = (game.deciderFor(carol) as RemoteDecider).replies.toList()
		assertEquals(listOf(ClientMessage.Defer(1)), carolsReplies.take(1), "the defer kept with the replies")

		// Closed channels: asked anything past its replies, a decider fails rather than waiting.
		val closed = Channel<ClientMessage>().apply { close() }
		val sent = Channel<ServerMessage>(Channel.UNLIMITED)
		val again = Game(
			listOf(Seat("Alice", ScriptedDecider()), Seat("Bob", RemoteDecider(1, sent, closed, replaying = bobsReplies)), Seat("Carol", RemoteDecider(2, sent, closed, replaying = carolsReplies))),
			emptyList(), Random(0), startingDeck = emptyList(),
		)
		again.put(again.players[1].hand, Copper, Copper, Copper, Estate, Estate)
		again.put(again.players[2].hand, Copper, Copper, Copper, Estate, Estate)
		again.beginTurn(again.players[0]).play(again.put(again.players[0].hand, Militia).single())

		assertEquals(carolsReplies, (again.deciderFor(again.players[2]) as RemoteDecider).replies)
		assertEquals(listOf(Copper, Copper, Copper), again.players[2].hand.defs())
		assertEquals(game.log.size, again.log.size)
	}

	@Test
	fun `once put off, a question takes no answer until it's asked again`() = runBlocking {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		val bobsQuestion = questionOn(toBob)
		val carolsQuestion = questionOn(toCarol)
		fromCarol.send(ClientMessage.Defer(carolsQuestion.id))
		fromCarol.send(choosing(carolsQuestion, "Estate"))
		assertEquals(carolsQuestion.id, next<ServerMessage.Rejected>(toCarol).question)
		fromBob.send(choosing(bobsQuestion, "Estate"))
		fromCarol.send(choosing(questionOn(toCarol), "Estate"))
		playing.await()

		assertEquals(listOf(Copper, Copper, Copper), carol.hand.defs())
	}

	@Test
	fun `a Torturer victim who put off deciding isn't asked to keep their choice when the Curses ran out before it`() = runBlocking {
		val curses = game.supply.pileNamed(Curse.name)!!
		for (curse in curses.toList().drop(1)) game.trash(curse)
		game.put(bob.hand, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Estate, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Torturer).single()) }

		val bobsQuestion = questionOn(toBob)
		val carolsQuestion = questionOn(toCarol)
		fromCarol.send(ClientMessage.Defer(carolsQuestion.id))
		fromBob.send(ClientMessage.Option(bobsQuestion.id, Torturer.Choice.CURSE.ordinal)) // the last Curse

		val again = questionOn(toCarol)
		assertIs<Ask.Option>(again.ask, "asked the choice again, not whether to keep one")
		fromCarol.send(ClientMessage.Option(again.id, Torturer.Choice.DISCARD.ordinal))
		val discarding = questionOn(toCarol)
		fromCarol.send(choosing(discarding, "Estate"))
		playing.await()

		assertEquals(listOf(Copper, Copper), carol.hand.defs())
	}

	@Test
	fun `Moat put off is asked anew at the player's go`() = runBlocking {
		game.put(bob.hand, Moat, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Moat, Copper, Copper, Copper, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		val bobsQuestion = questionOn(toBob)
		val carolsQuestion = questionOn(toCarol)
		fromCarol.send(ClientMessage.Defer(carolsQuestion.id))
		fromBob.send(choosing(bobsQuestion, "Moat"))
		val again = questionOn(toCarol)
		assertEquals(false, again.ahead)
		fromCarol.send(choosing(again, "Moat"))
		playing.await()

		assertEquals(5, carol.hand.size)
	}

	@Test
	fun `the first victim has no one to wait for, so can't put off deciding`() = runBlocking {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		val bobsQuestion = questionOn(toBob)
		fromBob.send(ClientMessage.Defer(bobsQuestion.id))
		var rejected: ServerMessage.Rejected? = null
		while (rejected == null) rejected = withTimeout(5_000) { toBob.receive() } as? ServerMessage.Rejected
		assertEquals(bobsQuestion.id, rejected.question)
		fromBob.send(choosing(bobsQuestion, "Estate"))
		playing.await()

		assertEquals(3, bob.hand.size)
	}

	@Test
	fun `everyone with Moat is asked whether to reveal it at once`() = runBlocking {
		game.put(bob.hand, Moat, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Moat, Copper, Copper, Copper, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		val bobsQuestion = questionOn(toBob)
		val carolsQuestion = questionOn(toCarol) // asked while Bob is still deciding
		fromCarol.send(choosing(carolsQuestion, "Moat"))
		fromBob.send(choosing(bobsQuestion, "Moat"))
		playing.await()

		assertEquals(5, bob.hand.size)
		assertEquals(5, carol.hand.size)
	}

	@Test
	fun `Militia's victims are both asked before either answers, and discard in turn order`() = runBlocking {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		val bobsQuestion = questionOn(toBob)
		val carolsQuestion = questionOn(toCarol) // asked while Bob is still deciding
		fromCarol.send(choosing(carolsQuestion, "Estate")) // Carol answers first
		fromBob.send(choosing(bobsQuestion, "Estate"))
		playing.await()

		assertEquals(listOf(Copper, Copper, Copper), bob.hand.defs())
		assertEquals(listOf(Copper, Copper, Copper), carol.hand.defs())
		val discardedTo = game.log.filterIsInstance<GameEvent.Moved>().map { it.to }.filter { it != alice.inPlay }
		assertEquals(listOf(bob.discard, bob.discard, carol.discard, carol.discard), discardedTo, "Bob's discards first, as he's first in turn order")
	}

	@Test
	fun `a victim with only a bot before them isn't asked ahead, and sees what the bot did first`() = runBlocking {
		val game = Game(
			listOf(Seat("Alice", ScriptedDecider()), Seat("Bot", HeuristicBot()), Seat("Carol", RemoteDecider(2, toCarol, fromCarol))),
			emptyList(), Random(0), startingDeck = emptyList(),
		)
		val (alice, bot, carol) = game.players
		game.put(bot.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		var seenBotDiscard = false
		var question: ServerMessage.Question? = null
		while (question == null) {
			when (val message = withTimeout(5_000) { toCarol.receive() }) {
				is ServerMessage.Events -> if (message.events.any { it.text?.contains("Bot discards") == true }) seenBotDiscard = true
				is ServerMessage.Question -> question = message
				else -> {}
			}
		}
		assertTrue(seenBotDiscard, "the bot had discarded before Carol was asked")
		assertEquals(false, question.ahead, "no one to wait for")
		fromCarol.send(choosing(question, "Estate"))
		playing.await()

		assertEquals(3, bot.hand.size)
		assertEquals(listOf(Copper, Copper, Copper), carol.hand.defs())
	}

	@Test
	fun `with only a bot before them, a victim with Moat is asked about it when the window reaches them, not ahead`() = runBlocking {
		val game = Game(
			listOf(Seat("Alice", ScriptedDecider()), Seat("Bot", HeuristicBot()), Seat("Carol", RemoteDecider(2, toCarol, fromCarol))),
			emptyList(), Random(0), startingDeck = emptyList(),
		)
		val (alice, bot, carol) = game.players
		game.put(bot.hand, Moat, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Moat, Copper, Copper, Copper, Estate)
		val turn = game.beginTurn(alice)
		val playing = async { turn.play(game.put(alice.hand, Militia).single()) }

		val moat = questionOn(toCarol)
		assertEquals(false, moat.ahead)
		fromCarol.send(choosing(moat, "Moat"))
		playing.await()

		assertEquals(5, carol.hand.size)
	}
}
