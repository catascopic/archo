package dominion.remote

import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cli.chooseExtraPiles
import dominion.game.Game
import dominion.game.Seat
import dominion.bots.HeuristicBot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

/**
 * Undo where others have to allow it ([UndoRule]): three people, Ann, Ben and Cy, play in step on
 * one thread, answering at random, until Ann has answered a few questions; then whoever is being
 * asked holds their question while Ann asks to undo her last answer, and the others vote.
 */
class UndoVotesTest {
	private val listener = ServerSocket(0)

	private fun newGame(seats: List<Seat>, random: Random): Game {
		val kingdom = ALL_KINGDOM_CARDS.chunked(10)[3]
		return Game(seats, kingdom, random, extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random))
	}

	/** Plays a game for three people with [rule] (to 60 turns), running [test] with the table once everyone is welcomed. */
	// `: Unit` because JUnit only runs test functions that give nothing, and `runBlocking` gives its block's last value.
	private fun withThree(rule: UndoRule, timeout: Duration = 2.minutes, test: (Table) -> Unit): Unit = runBlocking {
		val game = async {
			GameServer(listener, 3, emptyList(), say = {}, undoRule = rule, undoTimeout = timeout).run({ Random(6) }, ::newGame, turnLimit = 60)
		}
		async(Dispatchers.IO) {
			val clients = listOf("Ann", "Ben", "Cy").map { TestClient(listener.localPort) }
			val tokens = clients.zip(listOf("Ann", "Ben", "Cy")).map { (client, name) -> client.hello(name).token }
			try {
				test(Table(clients, clients.map { it.skipTo<ServerMessage.Welcome>().you }, tokens))
			} finally {
				clients.forEach { it.close() }
			}
		}.await()
		game.await()
	}

	/** Ann asks to undo her last answer, while a question is held: gives what each of the three is told of it. */
	private fun Table.annAsks(): List<ServerMessage.UndoRequest> {
		clients[0].send(ClientMessage.Undo(answered(0).last().id))
		return clients.map { it.skipTo<ServerMessage.UndoRequest>() }
	}

	@Test
	fun `with majority, one of the two others allowing is enough, and the undo is done for everyone`() = withThree(UndoRule.MAJORITY) { table ->
		val held = table.playUntilAnnHasAnswered(3)
		val undone = table.answered(0).last()
		val requests = table.annAsks()
		assertEquals(setOf(table.seats[0]), requests.map { it.by }.toSet())
		assertEquals(1, requests.map { it.request }.toSet().size, "one request, told to all")
		assertEquals(1, requests[0].takesBack, "her own answer it takes back")
		assertEquals(undone.view.turn?.number, requests[0].turn)
		assertEquals(1, requests[0].needed, "one more")
		// A refusal alone doesn't decide it: the other could still allow it.
		table.clients[1].send(ClientMessage.UndoVote(requests[1].request, allow = false))
		table.clients[2].send(ClientMessage.UndoVote(requests[2].request, allow = true))
		table.clients.forEach { it.skipTo<ServerMessage.Undone>() }
		val (who, again) = table.nextQuestion() ?: error("The game ended")
		assertEquals(0, who)
		assertEquals(undone.copy(timeline = 1), again, "her question again")
		table.answer(who, again)
		// The question held was taken back: its reply is dropped.
		table.clients[held.first].send(randomReply(held.second, table.random))
		table.playToEnd()
	}

	@Test
	fun `with unanimous, one refusal refuses it at once, and the game goes on from where it was`() = withThree(UndoRule.UNANIMOUS) { table ->
		val held = table.playUntilAnnHasAnswered(2)
		val requests = table.annAsks()
		assertEquals(2, requests[0].needed)
		// One request at a time: Ann's second is refused, while the first is open.
		table.clients[0].send(ClientMessage.Undo(table.answered(0).first().id))
		val refusal = table.clients[0].receive()
		assertTrue(refusal is ServerMessage.Rejected || refusal is ServerMessage.Error, "$refusal")
		table.clients[1].send(ClientMessage.UndoVote(requests[1].request, allow = false))
		val told = table.clients.map { it.skipTo<ServerMessage.UndoRefused>() }
		assertEquals(listOf(ServerMessage.UndoRefused(requests[0].request, listOf(table.seats[1]))), told.distinct())
		// A vote once it's decided is ignored.
		table.clients[2].send(ClientMessage.UndoVote(requests[2].request, allow = true))
		table.answer(held.first, held.second)
		table.playToEnd()
	}

	@Test
	fun `a request no one decides in time is refused, and one who comes back meanwhile is asked`() = withThree(UndoRule.MAJORITY, timeout = 1500.milliseconds) { table ->
		val held = table.playUntilAnnHasAnswered(2)
		val requests = table.annAsks()
		// Cy comes back on a new connection: the request is sent again, to vote on.
		val token = table.tokens[2]
		val cy = TestClient(listener.localPort)
		cy.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
		assertEquals(requests[2], cy.skipTo<ServerMessage.UndoRequest>())
		val clients = table.clients.toMutableList().also { it[2] = cy }
		val back = Table(clients, table.seats, table.tokens)
		assertEquals(ServerMessage.UndoRefused(requests[0].request), back.clients[0].skipTo<ServerMessage.UndoRefused>(), "no one said: not enough in time")
		back.answer(held.first, held.second)
		back.playToEnd()
		cy.close()
	}

	@Test
	fun `against bots, majority never asks, and the undo is done at once`(): Unit = runBlocking {
		val game = async {
			GameServer(listener, 1, listOf(Seat("Bot", HeuristicBot())), say = {}, undoRule = UndoRule.MAJORITY).run({ Random(6) }, ::newGame, turnLimit = 60)
		}
		async(Dispatchers.IO) {
			TestClient(listener.localPort).use { ann ->
				ann.hello("Ann")
				val welcome = ann.skipTo<ServerMessage.Welcome>()
				assertEquals(UndoRule.MAJORITY, welcome.undo)
				val first = ann.skipTo<ServerMessage.Question>()
				ann.send(randomReply(first, Random(1)))
				ann.skipTo<ServerMessage.Question>()
				ann.send(ClientMessage.Undo(first.id))
				assertIs<ServerMessage.Undone>(ann.receive())
				ann.playRandomly(Random(2), welcome)
			}
		}.await()
		game.await()
	}
}

/**
 * Three clients in step: each question asked shows in all three, as a question for one and a
 * wait for them in the others. [seats] are their seats, and [tokens] their tokens, read from the
 * welcome and the seating.
 */
private class Table(val clients: List<TestClient>, val seats: List<Int>, val tokens: List<String> = emptyList()) {
	val random = Random(31)
	private val answers = mutableMapOf<Int, MutableList<ServerMessage.Question>>()

	fun answered(who: Int): List<ServerMessage.Question> = answers[who].orEmpty()

	/** The next question, and who (an index into [clients]) is asked it, unanswered; null once the game is over. */
	fun nextQuestion(): Pair<Int, ServerMessage.Question>? {
		val first = clients[0].nextAsked()
		if (first is ServerMessage.GameOver) {
			clients.drop(1).forEach { assertIs<ServerMessage.GameOver>(it.nextAsked()) }
			return null
		}
		val seat = if (first is ServerMessage.Question) seats[0] else assertIs<ServerMessage.Waiting>(first).player
		val who = seats.indexOf(seat)
		var question = first as? ServerMessage.Question
		for (i in 1 until clients.size) {
			val told = clients[i].nextAsked()
			if (i == who) question = assertIs<ServerMessage.Question>(told) else assertEquals(ServerMessage.Waiting(seat), told)
		}
		return who to checkNotNull(question)
	}

	fun answer(who: Int, question: ServerMessage.Question) {
		clients[who].send(randomReply(question, random))
		answers.getOrPut(who) { mutableListOf() } += question
	}

	/** Answers questions until Ann (the first) has answered [count], and gives the next one asked, held: not answered. */
	fun playUntilAnnHasAnswered(count: Int): Pair<Int, ServerMessage.Question> {
		while (true) {
			val (who, question) = nextQuestion() ?: error("The game ended too soon")
			if (answered(0).size >= count) return who to question
			answer(who, question)
		}
	}

	fun playToEnd() {
		while (true) {
			val (who, question) = nextQuestion() ?: return
			answer(who, question)
		}
	}
}
