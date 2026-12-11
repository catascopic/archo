package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cli.chooseExtraPiles
import dominion.game.Event
import dominion.game.Game
import dominion.game.KingdomPile
import dominion.game.Seat
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * A game played again with the same seed, setup and replies plays out the same, event for event:
 * what undo relies on, since it goes back by replaying the game up to the question undone. Played
 * on kingdoms that between them have every Kingdom card and Event, by two players answering at
 * random (which reaches far more of each card than a bot does) and a bot.
 */
class ReplayRepliesTest {
	/** How a game is set up: all of it, so it can be set up again the same. */
	private class Setup(val seed: Int, val kingdom: List<KingdomPile>, val events: List<Event>) {
		override fun toString() = "seed $seed, kingdom ${kingdom.map { it.name }}, events ${events.map { it.name }}"
	}

	/** One kingdom for each 10 Kingdom cards in turn, with 2 Events in turn, and with Colonies and Shelters on some. */
	private val setups: List<Setup> = ALL_KINGDOM_CARDS.chunked(10).mapIndexed { i, cards ->
		// The last chunk may be short: filled up with the first cards.
		val kingdom = (cards + ALL_KINGDOM_CARDS.take(10 - cards.size))
		val events = ALL_EVENTS.chunked(2).let { it[i % it.size] }
		Setup(seed = 100 + i, kingdom = kingdom, events = events)
	}

	private val turnLimit = 60

	private fun newGame(setup: Setup, seats: List<Seat>): Game {
		val random = Random(setup.seed)
		val extraPiles = chooseExtraPiles(setup.kingdom, ALL_KINGDOM_CARDS, random)
		return Game(
			seats, setup.kingdom, random, usesColonies = setup.seed % 2 == 0, usesShelters = setup.seed % 3 == 0,
			extraPiles = extraPiles, events = setup.events,
		)
	}

	/** One remote player's decider, with the channels to and from it. */
	private class Remote(seat: Int, replaying: List<ClientMessage.Reply> = emptyList(), undoing: Boolean = false) {
		val outgoing = Channel<ServerMessage>(Channel.UNLIMITED)
		val incoming = Channel<ClientMessage>(Channel.UNLIMITED)
		val decider = RemoteDecider(seat, outgoing, incoming, replaying = replaying, undoing = undoing)
	}

	private fun seatsFor(remotes: List<Remote>) = remotes.mapIndexed { i, remote -> Seat("Player $i", remote.decider) } + Seat("Bot", HeuristicBot())

	/** A game played by two players who answer at random, and a bot. */
	private class Played(val game: Game, val replies: List<List<ClientMessage.Reply>>, val questions: List<Map<Int, ServerMessage.Question>>)

	private fun playRandomly(setup: Setup): Played = runBlocking {
		val remotes = List(2) { Remote(it) }
		val questions = List(2) { mutableMapOf<Int, ServerMessage.Question>() }
		val game = newGame(setup, seatsFor(remotes))
		val answering = remotes.mapIndexed { i, remote -> launch { answerAtRandom(remote, Random(setup.seed * 10 + i), questions[i]) } }
		game.playToEnd(turnLimit)
		remotes.forEach { it.outgoing.close() }
		answering.joinAll()
		Played(game, remotes.map { it.decider.replies.toList() }, questions)
	}

	/** Answers each question [remote] is asked at random, again if the answer is rejected (one breaking a rule, as Pilgrimage's). */
	private suspend fun answerAtRandom(remote: Remote, random: Random, questions: MutableMap<Int, ServerMessage.Question>) {
		var last: ServerMessage.Question? = null
		for (message in remote.outgoing) {
			when (message) {
				is ServerMessage.Question -> {
					last = message
					questions[message.id] = message
					remote.incoming.send(randomReply(message, random))
				}
				is ServerMessage.Rejected -> remote.incoming.send(randomReply(last!!, random))
				else -> {}
			}
		}
	}

	/** Every event of [game], as text: a card is its name and id, so the same text is the same cards too. */
	private fun eventsOf(game: Game): List<String> = game.log.map { it.toString() }

	@Test
	fun `a game played again with the same replies plays out the same`() {
		for (setup in setups) {
			val played = playRandomly(setup)
			assertTrue(played.replies.all { it.isNotEmpty() }, "both players were asked things ($setup)")
			val remotes = played.replies.mapIndexed { seat, replies -> Remote(seat, replaying = replies) }
			val again = newGame(setup, seatsFor(remotes))
			// Asked anything past the replies, a decider would wait for a reply that never comes: closed, the wait fails.
			remotes.forEach { it.incoming.close() }
			runBlocking { again.playToEnd(turnLimit) }
			assertEquals(eventsOf(played.game), eventsOf(again), "the same events ($setup)")
			assertEquals(played.game.players.map(played.game::score), again.players.map(again::score), "the same scores ($setup)")
			remotes.forEachIndexed { seat, remote ->
				assertEquals(played.replies[seat], remote.decider.replies, "every reply given again ($setup)")
				assertTrue(remote.outgoing.tryReceive().isFailure, "nothing was sent while replaying ($setup)")
			}
		}
	}

	@Test
	fun `replayed to undo, a game stops at the question undone and asks it again as it was`() {
		for (setup in setups.take(8)) {
			val played = playRandomly(setup)
			// Undo the first player's reply halfway through the game, and every reply after it.
			val replies = played.replies[0]
			val undone = replies[replies.size / 2].question
			val remotes = listOf(
				Remote(0, replaying = replies.takeWhile { it.question < undone }, undoing = true),
				Remote(1, replaying = played.replies[1]),
			)
			val again = newGame(setup, seatsFor(remotes))
			runBlocking {
				val playing = launch { again.playToEnd(turnLimit) }
				val told = assertIs<ServerMessage.Undone>(remotes[0].outgoing.receive(), "the first thing sent ($setup)")
				val asked = assertIs<ServerMessage.Question>(remotes[0].outgoing.receive(), "then the question ($setup)")
				playing.cancelAndJoin()
				assertEquals(undone, told.question)
				assertEquals(played.questions[0][undone], asked, "the question as it was first asked, the table as it was ($setup)")
				assertEquals(again.log.size, told.events, "the events that still stand ($setup)")
				assertEquals(eventsOf(played.game).take(told.events), eventsOf(again), "the same events up to there ($setup)")
			}
		}
	}
}
