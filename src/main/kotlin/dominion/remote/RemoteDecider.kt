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
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.channels.SendChannel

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
 * for this one ([waitingFor]).
 */
class RemoteDecider(
	private val seat: Int,
	private val outgoing: SendChannel<ServerMessage>,
	private val incoming: ReceiveChannel<ClientMessage>,
	private val beforeAsking: suspend (Game) -> Unit = {},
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

	/** Sends the [ServerMessage.Welcome], then what has happened so far. Call it as the game starts. */
	suspend fun start(game: Game) {
		outgoing.send(welcome(game, viewer))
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
		outgoing.send(welcome(game, viewer))
		// Seen again from the start, with a new Sight and formatter, since both keep track as they go.
		val events = seenEvents(game, 0 until sent, Sight(viewer), EventFormatter(game, viewer))
		if (events.isNotEmpty()) outgoing.send(ServerMessage.Events(events))
		waiting?.let { outgoing.send(it) }
	}

	/** Tells this player what has happened so far, and that the game is waiting for the player in [seat] to decide. */
	suspend fun waitingFor(game: Game, seat: Int) {
		catchUp(game)
		outgoing.send(ServerMessage.Waiting(seat))
	}

	/** Sends the last events and the result. Call it when the game is over. */
	suspend fun finish(game: Game) {
		catchUp(game)
		outgoing.send(gameOver(game, viewer))
	}

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> =
		ask(game, player, choice.prompt, asked(game, choice))

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> =
		ask(game, player, choice.prompt, asked(choice))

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

	/** Sends the events since the last question, then [asked], and waits for a reply that fits. */
	private suspend fun <T> ask(game: Game, player: Player, prompt: String, asked: Asked<T>): Answer<T> {
		beforeAsking(game)
		catchUp(game)
		val id = ++lastQuestion
		val coffers = game.coffersSpendableBy(player)
		val question = ServerMessage.Question(id, player.id.index, prompt, coffers, asked.ask, playerView(game, sight))
		waiting = question
		outgoing.send(question)
		val answer = receiveReply(question, asked)
		waiting = null
		return answer
	}

	/** Waits for a reply to [question] that fits, rejecting the ones that don't. */
	private suspend fun <T> receiveReply(question: ServerMessage.Question, asked: Asked<T>): Answer<T> {
		val id = question.id
		val coffers = question.coffers
		while (true) {
			val reply = incoming.receive() as? ClientMessage.Reply ?: continue
			val reason = when {
				reply.question != id -> "Question ${reply.question} isn't being asked: question $id is"
				reply is ClientMessage.SpendCoffers ->
					if (reply.count in 1..coffers) return Answer.SpendCoffers(reply.count)
					else "You can spend 1 to $coffers Coffers now"
				// `try` is an expression: its value is the block's, or the `catch` block's.
				else -> try {
					return Answer.Chosen(asked.read(reply))
				} catch (e: BadReply) {
					e.message ?: "That doesn't answer the question"
				}
			}
			outgoing.send(ServerMessage.Rejected(reply.question, reason))
		}
	}

	/** Sends every event since the last time, each as this player saw it, with its line of the log. */
	private suspend fun catchUp(game: Game) {
		val formatter = formatter ?: EventFormatter(game, viewer).also { formatter = it }
		val events = seenEvents(game, sent until game.log.size, sight, formatter)
		sent = game.log.size
		if (events.isNotEmpty()) outgoing.send(ServerMessage.Events(events))
	}

	/** The game's events at [indexes], as [sight] sees them, each with its line of the log. */
	private fun seenEvents(game: Game, indexes: IntRange, sight: Sight, formatter: EventFormatter): List<SeenEvent> =
		indexes.map { index ->
			val seen = sight.see(game.log[index])
			SeenEvent(eventData(game, seen), formatter.describeSeen(seen))
		}
}
