package dominion.remote

import dominion.cli.EventFormatter
import dominion.game.AmountChoice
import dominion.game.BuyChoice
import dominion.game.Purchase
import dominion.game.Answer
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.CardDef
import dominion.game.Decider
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.OptionChoice
import dominion.game.Player
import dominion.game.PlayerId
import dominion.game.Sight
import dominion.game.YesNoChoice
import dominion.game.Zone
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.withContext

/**
 * The decider for a player who plays from elsewhere: each question becomes a [ServerMessage.Question]
 * sent on [outgoing], then it waits for the reply on [incoming]. Before each question it sends
 * what has happened since the last one, as the player saw it ([Sight]).
 *
 * The two are channels: a coroutine's way of handing values to another. `send` and `receive`
 * suspend until the other side is ready, so the game simply waits, in the middle of whatever card
 * asked, until the reply comes, without holding up a thread. What carries the messages to and
 * from the player (a socket, or a test) is the other end's business.
 *
 * A reply that doesn't fit gets a [ServerMessage.Rejected], and the question stands. One to an
 * earlier question (it crossed with a newer one) is rejected too, and never applied to this one.
 *
 * A player whose connection dropped and who has come back is sent it all again by [replay].
 *
 * [seat] is the player's, which can differ from the player a question is for: during a turn they
 * control (Possession), they answer for the other player, and see what that player sees.
 *
 * [beforeAsking] runs before each question, so the other players can be told the game is waiting
 * for this one ([waitingFor]), and [answered] once it's answered, so they can be told it isn't.
 * Other players can be asked while this one is (an Attack's victims are asked at once), each by
 * their own decider; this one never has more than one question out.
 *
 * Every reply it takes is kept ([replies]), so the game can be played again up to any question:
 * a new game, with the same seed and setup, whose decider for this seat answers from [replaying]
 * instead of asking. Since the same game with the same answers plays out the same, it reaches the
 * same questions, with the same ids. Nothing is sent while it does: the player has seen it all.
 * [undoing] says the replay is for the player's undo ([ClientMessage.Undo]): once the replies run
 * out, the question it's at is the one they went back to, and they're told so
 * ([ServerMessage.Undone]) before it's asked again; then [undone] runs, with its prompt.
 *
 * A question asked ahead ([ServerMessage.Question.ahead]) can be put off ([ClientMessage.Defer]):
 * then, once it goes live ([questionLive]), the game calls it off and asks again, as if it had
 * never been asked ahead, with what has happened since. The `defer` is kept with the replies, so
 * a replay puts the question off too, and goes the same way.
 *
 * With [cheats] on (`--cheat`), the player can give anyone a card instead of answering
 * ([ClientMessage.Give]). It's a reply like any other, so it's kept and replayed with the rest.
 */
class RemoteDecider(
	private val seat: Int,
	private val outgoing: SendChannel<ServerMessage>,
	private val incoming: ReceiveChannel<ClientMessage>,
	private val beforeAsking: suspend (Game) -> Unit = {},
	private val answered: suspend (Game) -> Unit = {},
	replaying: List<ClientMessage.Reply> = emptyList(),
	private val undoing: Boolean = false,
	private val undone: (Game, String) -> Unit = { _, _ -> },
	private val cheats: Boolean = false,
) : Decider {
	private val viewer = PlayerId(seat)
	private val sight = Sight(viewer)

	/** Made with the first events, since it needs the game. */
	private var formatter: EventFormatter? = null

	/** How many of the game's events have been sent. */
	private var sent = 0

	private var lastQuestion = 0

	/** The question waiting for a reply, if any. */
	private var waiting: ServerMessage.Question? = null

	/** Whether the question being asked has gone live: their go has come ([questionLive]). */
	private var live = false

	/** Whether the player has put off the question being asked till it goes live ([ClientMessage.Defer]). */
	private var putOff = false

	/** The id of the question waiting for a reply, if any. */
	val asking: Int? get() = waiting?.id

	/** The replies still to be given again, in order, without asking. An `ArrayDeque` is a list that's quick to take from the front. */
	private val toReplay = ArrayDeque(replaying)

	/** Every reply taken, in order, those given again in a replay included: what a replay of the game answers from. */
	val replies = mutableListOf<ClientMessage.Reply>()

	/** Whether nothing is sent to the player: while the game is replayed up to where they're asked something again. */
	private var muted = replaying.isNotEmpty() || undoing

	/** Sends the [ServerMessage.Welcome], then what has happened so far. Call it as the game starts. */
	suspend fun start(game: Game) {
		outgoing.send(welcome(game, viewer, cheats))
		catchUp(game)
	}

	/**
	 * Sends again what the player was sent, for one who's come back with a new connection: the
	 * welcome, everything that has happened so far, and the question waiting for their reply, if
	 * there is one. What was sent but never arrived is covered by this, so the other end can drop
	 * messages while no one is connected. Events not yet sent aren't: they come before the next
	 * question, as usual.
	 */
	suspend fun replay(game: Game) {
		outgoing.send(welcome(game, viewer, cheats))
		// Seen again from the start, with a new Sight and formatter, since both keep track as they go.
		val events = seenEvents(game, 0 until sent, Sight(viewer), EventFormatter(game, viewer))
		if (events.isNotEmpty()) outgoing.send(ServerMessage.Events(events))
		waiting?.let { outgoing.send(it) }
	}

	/** Tells this player what has happened so far, and that the game is waiting for the players in [seats] to decide. */
	suspend fun waitingFor(game: Game, seats: List<Int>) {
		catchUp(game)
		if (!muted) outgoing.send(ServerMessage.Waiting(seats))
	}

	/** Sends the last events and the result. Call it when the game is over. */
	suspend fun finish(game: Game) {
		catchUp(game)
		outgoing.send(gameOver(game, viewer))
	}

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> =
		ask(game, player, choice.prompt, asked(game, choice), choice.ahead)

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> =
		ask(game, player, choice.prompt, asked(choice), choice.ahead)

	override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>> =
		ask(game, player, choice.prompt, asked(choice, count))

	override suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef> =
		ask(game, player, choice.prompt, asked(choice))

	override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>): Answer<List<Card>> =
		ask(game, player, prompt, askedOrder(cards))

	override suspend fun confirm(game: Game, player: Player, choice: YesNoChoice): Answer<Boolean> =
		ask(game, player, choice.prompt, asked(choice))

	override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int> =
		ask(game, player, choice.prompt, asked(choice))

	override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> =
		ask(game, player, choice.prompt, asked(game, choice))

	override suspend fun questionLive(game: Game, player: Player): Boolean {
		live = true
		return putOff
	}

	/**
	 * Sends the events since the last question, then [asked], and waits for a reply that fits. In a
	 * replay, gives the next reply to replay instead, sending nothing.
	 */
	private suspend fun <T> ask(game: Game, player: Player, prompt: String, asked: Asked<T>, ahead: Boolean = false): Answer<T> {
		val id = ++lastQuestion
		val read: (ClientMessage.Reply) -> Answer<T> = { reply ->
			if (reply is ClientMessage.Give) gift(game, reply) else Answer.Chosen(asked.read(reply))
		}
		catchUp(game)
		live = false
		putOff = false
		// `removeFirstOrNull` takes the first reply, if there is one: then that's the answer.
		toReplay.removeFirstOrNull()?.let { reply ->
			if (reply !is ClientMessage.Defer) return replayed(reply, id, read)
			check(reply.question == id) { "The replay went differently: question $id came where question ${reply.question} was put off" }
			replies += reply
			putOff = true
			// Put off as the first time: it waits until the game calls it off, at the player's go.
			awaitCancellation()
		}
		if (muted) {
			// The replay has caught up: from here on, the player is asked.
			muted = false
			if (undoing) {
				outgoing.send(ServerMessage.Undone(id, sent))
				undone(game, prompt)
			}
		}
		beforeAsking(game)
		catchUp(game)
		val coffers = game.coffersSpendableBy(player)
		val question = ServerMessage.Question(id, player.id.index, prompt, coffers, asked.ask, playerView(game, sight), ahead)
		waiting = question
		val answer = try {
			outgoing.send(question)
			receiveReply(question, read)
		} finally {
			// Also if the question is called off (a Reaction asked ahead that no longer matters, or
			// one put off): then it isn't waiting either. A coroutine being cancelled can't suspend, as telling
			// the others might, unless it's told to carry on regardless (`NonCancellable`).
			waiting = null
			withContext(NonCancellable) { answered(game) }
		}
		return answer
	}

	/**
	 * Waits for a reply to [question] that fits, rejecting the ones that don't. [read] turns a reply
	 * into its answer. A question put off waits, taking no reply, till the game calls it off at
	 * the player's go.
	 */
	private suspend fun <T> receiveReply(question: ServerMessage.Question, read: (ClientMessage.Reply) -> Answer<T>): Answer<T> {
		val id = question.id
		val coffers = question.coffers
		while (true) {
			val reply = incoming.receive() as? ClientMessage.Reply ?: continue
			val reason = when {
				reply.question != id -> "Question ${reply.question} isn't being asked: question $id is"
				// Answered after all, it would go differently from its replay, which puts it off.
				putOff -> "You've put off question $id: you'll be asked again at your go"
				reply is ClientMessage.Defer -> when {
					!question.ahead -> "It's your go: there's no one to wait for"
					live -> "Your go has come: decide now"
					else -> {
						replies += reply
						putOff = true
						continue
					}
				}
				reply is ClientMessage.SpendCoffers ->
					if (reply.count in 1..coffers) return Answer.SpendCoffers(reply.count).also { replies += reply }
					else "You can spend 1 to $coffers Coffers now"
				// `try` is an expression: its value is the block's, or the `catch` block's.
				else -> try {
					return read(reply).also { replies += reply }
				} catch (e: BadReply) {
					e.message ?: "That doesn't answer the question"
				}
			}
			outgoing.send(ServerMessage.Rejected(reply.question, reason))
		}
	}

	/**
	 * The answer [reply] gave the first time to question [id], given again. A replay that doesn't
	 * reach the same question, or whose reply doesn't fit it, has gone differently: a bug, since
	 * the game should play out the same. [read] turns a reply into its answer.
	 */
	private fun <T> replayed(reply: ClientMessage.Reply, id: Int, read: (ClientMessage.Reply) -> Answer<T>): Answer<T> {
		check(reply.question == id) { "The replay went differently: question $id came where question ${reply.question} was" }
		replies += reply
		if (reply is ClientMessage.SpendCoffers) return Answer.SpendCoffers(reply.count)
		return try {
			read(reply)
		} catch (e: BadReply) {
			throw IllegalStateException("The replay went differently: question $id's reply no longer fits (${e.message})")
		}
	}

	/**
	 * The cheat [reply] asks for: the top card of the pile it names, into a player's hand. The name
	 * is a card's, any case, as it's on top of a pile (a Knight), or else a pile's (Knights). Only
	 * cards in the game's piles can be given: a card that isn't in the game would be one the game,
	 * and the client, know nothing of.
	 */
	private fun gift(game: Game, reply: ClientMessage.Give): Answer.Give {
		if (!cheats) throw BadReply("Cheats are off: the server was started without --cheat")
		val to = game.players.getOrNull(reply.player) ?: throw BadReply("There's no player in seat ${reply.player}")
		val piles: List<Zone> = game.supply.piles + game.pilesOutsideSupply
		val pile = piles.firstOrNull { it.top?.def?.name.equals(reply.card, ignoreCase = true) }
			?: piles.firstOrNull { it.name.equals(reply.card, ignoreCase = true) }
			?: throw BadReply("No pile in this game has ${reply.card} on top: only cards from the game's piles can be given (add one with --cards)")
		val card = pile.top ?: throw BadReply("The ${pile.name} pile is empty")
		return Answer.Give(viewer, to.id, card, onDeck = reply.deck)
	}

	/**
	 * Sends every event since the last time, each as this player saw it, with its line of the log.
	 * Muted, they're only counted as sent (and seen, since [sight] keeps track): the player has.
	 */
	private suspend fun catchUp(game: Game) {
		val formatter = formatter ?: EventFormatter(game, viewer).also { formatter = it }
		val events = seenEvents(game, sent until game.log.size, sight, formatter)
		sent = game.log.size
		if (events.isNotEmpty() && !muted) outgoing.send(ServerMessage.Events(events))
	}

	/** The game's events at [indexes], as [sight] sees them, each with its line of the log. */
	private fun seenEvents(game: Game, indexes: IntRange, sight: Sight, formatter: EventFormatter): List<SeenEvent> =
		indexes.map { index ->
			val seen = sight.see(game.log[index])
			SeenEvent(eventData(game, seen), formatter.describeSeen(seen))
		}
}
