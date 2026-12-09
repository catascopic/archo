package dominion.remote

import dominion.cli.EventFormatter
import dominion.game.AmountChoice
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
 * from the player (a WebSocket, or a test) is the other end's business.
 *
 * A reply that doesn't fit gets a [ServerMessage.Rejected], and the question stands. One to an
 * earlier question (it crossed with a newer one) is rejected too, and never applied to this one.
 *
 * [seat] is the player's, which can differ from the player a question is for: during a turn they
 * control (Possession), they answer for the other player, and see what that player sees.
 */
class RemoteDecider(
	seat: Int,
	private val outgoing: SendChannel<ServerMessage>,
	private val incoming: ReceiveChannel<ClientMessage>,
) : Decider {
	private val viewer = PlayerId(seat)
	private val sight = Sight(viewer)

	/** Made with the first events, since it needs the game. */
	private var formatter: EventFormatter? = null

	/** How many of the game's events have been sent. */
	private var sent = 0

	private var lastQuestion = 0

	/** Sends the [ServerMessage.Welcome], then what has happened so far. Call it as the game starts. */
	suspend fun start(game: Game) {
		outgoing.send(welcome(game, viewer))
		catchUp(game)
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

	/** Sends the events since the last question, then [asked], and waits for a reply that fits. */
	private suspend fun <T> ask(game: Game, player: Player, prompt: String, asked: Asked<T>): Answer<T> {
		catchUp(game)
		val id = ++lastQuestion
		val coffers = game.coffersSpendableBy(player)
		outgoing.send(ServerMessage.Question(id, player.id.index, prompt, coffers, asked.ask, playerView(game, sight)))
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
		val events = buildList {
			while (sent < game.events.size) {
				val seen = sight.see(game.events[sent++])
				add(SeenEvent(eventData(game, seen), formatter.describeSeen(seen)))
			}
		}
		if (events.isNotEmpty()) outgoing.send(ServerMessage.Events(events))
	}
}
