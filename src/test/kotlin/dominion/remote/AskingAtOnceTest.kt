package dominion.remote

import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Militia
import dominion.cards.Moat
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

	@Test
	fun `a victim asked ahead can put off deciding until their go, and is asked again then`() = runBlocking {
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

		// Carol is told what Bob did, then asked again, not ahead now.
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
		assertEquals(carolsQuestion.id, again.id)
		assertEquals(false, again.ahead)
		fromCarol.send(choosing(again, "Estate"))
		playing.await()

		assertEquals(listOf(Copper, Copper, Copper), carol.hand.defs())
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
}
