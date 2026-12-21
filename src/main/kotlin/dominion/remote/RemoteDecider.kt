package dominion.remote

import dominion.game.OrderPurpose
import dominion.game.AmountChoice
import dominion.game.BuyChoice
import dominion.game.Cost
import dominion.game.PaymentChoice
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
 *
 * Every reply it takes is kept ([replies]), so the game can be played again up to any question:
 * a new game, with the same seed and setup, whose decider for this seat answers from [replaying]
 * instead of asking. Since the same game with the same answers plays out the same, it reaches the
 * same questions, with the same ids. Nothing is sent while it does: the player has seen it all.
 * [undoing] says the replay is for the player's undo ([ClientMessage.Undo]): once the replies run
 * out, the question it's at is the one they went back to, and they're told so
 * ([ServerMessage.Undone]) before it's asked again; then [undone] runs, with its prompt.
 * [rewound] says the replay is for someone else's undo: then nothing is sent until that player's
 * decider has caught up, and [undoneBy] is called.
 *
 * The game's deciders share an [order], which numbers every reply taken, everyone's, so an undo
 * can tell which replies of each player came before the one it goes back to ([placeOf],
 * [repliesBefore]). [timeline] is the game's: 0 at first, and one more with each undo. Each
 * question says it, and a reply that doesn't say it back was to a question an undo took away, and
 * is dropped.
 *
 * With [cheats] on (`--cheat`), the player can give anyone a card instead of answering
 * ([ClientMessage.Give]). It's a reply like any other, so it's kept and replayed with the rest.
 *
 * [bots] are the seats of the bots, and [undoRule] who has to allow an undo, for the welcome.
 *
 * [taken] is told each reply the player gives, as it's taken (not those replayed): for saving the game.
 */
class RemoteDecider(
	private val seat: Int,
	private val outgoing: SendChannel<ServerMessage>,
	private val incoming: ReceiveChannel<ClientMessage>,
	private val beforeAsking: suspend (Game) -> Unit = {},
	replaying: List<ClientMessage.Reply> = emptyList(),
	private val undoing: Boolean = false,
	private val undone: suspend (Game, String) -> Unit = { _, _ -> },
	private val cheats: Boolean = false,
	private val bots: List<Int> = emptyList(),
	private val timeline: Int = 0,
	private val order: ReplyOrder = ReplyOrder(),
	private val rewound: Boolean = false,
	private val taken: (ClientMessage.Reply) -> Unit = {},
	private val undoRule: UndoRule = UndoRule.FREE,
) : Decider {
	private val viewer = PlayerId(seat)
	private val sight = Sight(viewer)

	/** How many of the game's events have been sent. */
	private var sent = 0

	private var lastQuestion = 0

	/** The question waiting for a reply, if any. */
	private var waiting: ServerMessage.Question? = null

	/** The id of the question waiting for a reply, if any. */
	val asking: Int? get() = waiting?.id

	/** The replies still to be given again, in order, without asking. An `ArrayDeque` is a list that's quick to take from the front. */
	private val toReplay = ArrayDeque(replaying)

	/** Every reply taken, in order, those given again in a replay included: what a replay of the game answers from. */
	val replies = mutableListOf<ClientMessage.Reply>()

	/** The place of each of [replies] among every reply taken in the game, everyone's ([order]). */
	private val places = mutableListOf<Int>()

	/** Whether nothing is sent to the player: while the game is replayed up to where they're asked something again. */
	private var muted = replaying.isNotEmpty() || undoing || rewound

	/** The place among every reply taken in the game ([order]) of this player's reply to [question], if they've answered it. */
	fun placeOf(question: Int): Int? = replies.indexOfFirst { it.question == question }.takeIf { it >= 0 }?.let { places[it] }

	/** This player's replies that were taken before the one at [place] among everyone's: what a replay back to it gives again. */
	fun repliesBefore(place: Int): List<ClientMessage.Reply> = replies.filterIndexed { i, _ -> places[i] < place }

	/** The turn each question was asked in, by its number: what an undo back to it says it goes back to. */
	private val turns = mutableMapOf<Int, Int>()

	/** The turn question [question] was asked in, if it was. */
	fun turnOf(question: Int): Int? = turns[question]

	/** How many of this player's replies were taken at [place] among everyone's or after: what an undo back to it takes back. */
	fun repliesFrom(place: Int): Int = places.count { it >= place }

	/** Keeps [reply], taken now, with its place among everyone's. */
	private fun keep(reply: ClientMessage.Reply) {
		replies += reply
		places += order.next()
	}

	/** Keeps [reply], which the player has just given (not replayed), and tells [taken]. */
	private fun keepNew(reply: ClientMessage.Reply) {
		keep(reply)
		taken(reply)
	}

	/** Sends the [ServerMessage.Welcome], then what has happened so far. Call it as the game starts. */
	suspend fun start(game: Game) {
		outgoing.send(welcome(game, viewer, cheats, bots, undoRule))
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
		for (message in sentSoFar(game)) outgoing.send(message)
		waiting?.let { outgoing.send(it) }
	}

	/**
	 * For a player who comes back once the game is over, with a connection the game no longer
	 * sends to: the welcome, everything that happened, and the result. Call it after [finish].
	 */
	fun ended(game: Game, endedBy: Int? = null): List<ServerMessage> = sentSoFar(game) + gameOver(game, endedBy)

	/** The welcome, and the events sent so far, seen again from the start, with a new Sight, since it keeps track as it goes. */
	private fun sentSoFar(game: Game): List<ServerMessage> = buildList {
		add(welcome(game, viewer, cheats, bots, undoRule))
		val events = seenEvents(game, 0 until sent, Sight(viewer))
		if (events.isNotEmpty()) add(ServerMessage.Events(events))
	}

	/** Tells this player what has happened so far, and that the game is waiting for the player in [seat] to decide. */
	suspend fun waitingFor(game: Game, seat: Int) {
		catchUp(game)
		if (!muted) outgoing.send(ServerMessage.Waiting(seat))
	}

	/**
	 * For a decider made [rewound]: the game has been played again up to the question the player
	 * in seat [by] went back to. Counts the events up to now as sent (the player saw them before),
	 * and tells the player, with the number their next question will have, since their answers
	 * from there on were taken back. From here on, they're sent everything again.
	 */
	suspend fun undoneBy(game: Game, by: Int) {
		catchUp(game)
		muted = false
		outgoing.send(ServerMessage.Undone(lastQuestion + 1, sent, by))
	}

	/** Sends the last events and the result. Call it when the game is over, or the player in seat [endedBy] ended it. */
	suspend fun finish(game: Game, endedBy: Int? = null) {
		catchUp(game)
		outgoing.send(gameOver(game, endedBy))
	}

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> =
		ask(game, player, choice.prompt, asked(game, choice))

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> =
		ask(game, player, choice.prompt, asked(game, choice))

	override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>> =
		ask(game, player, choice.prompt, asked(choice, count))

	override suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef> =
		ask(game, player, choice.prompt, asked(choice))

	override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>, purpose: OrderPurpose): Answer<List<Card>> =
		ask(game, player, prompt, askedOrder(cards, purpose))

	override suspend fun confirm(game: Game, player: Player, choice: YesNoChoice): Answer<Boolean> =
		ask(game, player, choice.prompt, asked(choice))

	override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int?> =
		ask(game, player, choice.prompt, asked(choice))

	override suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice): Answer<Cost> =
		ask(game, player, choice.prompt, asked(choice))

	override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> =
		ask(game, player, choice.prompt, asked(game, choice))

	/**
	 * Sends the events since the last question, then [asked], and waits for a reply that fits. In a
	 * replay, gives the next reply to replay instead, sending nothing.
	 */
	private suspend fun <T> ask(game: Game, player: Player, prompt: String, asked: Asked<T>): Answer<T> {
		val id = ++lastQuestion
		turns[id] = game.turnNumber
		val read: (ClientMessage.Reply) -> Answer<T> = { reply ->
			when (reply) {
				is ClientMessage.Give -> gift(game, reply)
				is ClientMessage.EndGame -> endGame()
				else -> Answer.Chosen(asked.read(reply))
			}
		}
		catchUp(game)
		// `removeFirstOrNull` takes the first reply, if there is one: then that's the answer.
		toReplay.removeFirstOrNull()?.let { return replayed(it, id, read) }
		if (muted) {
			// For someone else's undo, the replies of the player who undid run out first: theirs
			// before it were all given before the question undone was asked.
			check(!rewound) { "Seat $seat was asked question $id before the replay for an undo caught up" }
			// The replay has caught up: from here on, the player is asked.
			muted = false
			if (undoing) {
				outgoing.send(ServerMessage.Undone(id, sent, seat))
				undone(game, prompt)
			}
		}
		beforeAsking(game)
		catchUp(game)
		val question = questionMessage(game, player, sight, id, prompt, asked.ask, timeline)
		waiting = question
		outgoing.send(question)
		val answer = receiveReply(question, read)
		waiting = null
		return answer
	}

	/** Waits for a reply to [question] that fits, rejecting the ones that don't. [read] turns a reply into its answer. */
	private suspend fun <T> receiveReply(question: ServerMessage.Question, read: (ClientMessage.Reply) -> Answer<T>): Answer<T> {
		val id = question.id
		val coffers = question.coffers
		val villagers = question.villagers
		val debt = question.debt
		while (true) {
			val reply = incoming.receive() as? ClientMessage.Reply ?: continue
			// To a question an undo took away: the player is told about the undo, so says nothing.
			if (reply.timeline != timeline) continue
			val reason = when {
				reply.question != id -> "Question ${reply.question} isn't being asked: question $id is"
				reply is ClientMessage.SpendCoffers ->
					if (reply.count in 1..coffers) return Answer.SpendCoffers(reply.count).also { keepNew(reply) }
					else "You can spend 1 to $coffers Coffers now"
				reply is ClientMessage.SpendVillagers ->
					if (reply.count in 1..villagers) return Answer.SpendVillagers(reply.count).also { keepNew(reply) }
					else if (villagers == 0) "You can spend Villagers only in your own Action phase"
					else "You can spend 1 to $villagers Villagers now"
				reply is ClientMessage.PayOffDebt ->
					if (reply.count in 1..debt) return Answer.PayOffDebt(reply.count).also { keepNew(reply) }
					else "You can pay off 1 to $debt Debt now"
				// `try` is an expression: its value is the block's, or the `catch` block's.
				else -> try {
					return read(reply).also { keepNew(reply) }
				} catch (e: BadReply) {
					e.message ?: "That doesn't answer the question"
				}
			}
			outgoing.send(ServerMessage.Rejected(reply.question, markup(reason)))
		}
	}

	/**
	 * The answer [reply] gave the first time to question [id], given again. A replay that doesn't
	 * reach the same question, or whose reply doesn't fit it, has gone differently: a bug, since
	 * the game should play out the same. [read] turns a reply into its answer.
	 */
	private fun <T> replayed(reply: ClientMessage.Reply, id: Int, read: (ClientMessage.Reply) -> Answer<T>): Answer<T> {
		check(reply.question == id) { "The replay went differently: question $id came where question ${reply.question} was" }
		keep(reply)
		if (reply is ClientMessage.SpendCoffers) return Answer.SpendCoffers(reply.count)
		if (reply is ClientMessage.SpendVillagers) return Answer.SpendVillagers(reply.count)
		if (reply is ClientMessage.PayOffDebt) return Answer.PayOffDebt(reply.count)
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

	/** The cheat that ends the game, once the turn is over. */
	private fun endGame(): Answer.EndGame {
		if (!cheats) throw BadReply("Cheats are off: the server was started without --cheat")
		return Answer.EndGame(viewer)
	}

	/**
	 * Sends every event since the last time, each as this player saw it.
	 * Muted, they're only counted as sent (and seen, since [sight] keeps track): the player has.
	 */
	private suspend fun catchUp(game: Game) {
		val events = seenEvents(game, sent until game.log.size, sight)
		sent = game.log.size
		if (events.isNotEmpty() && !muted) outgoing.send(ServerMessage.Events(events))
	}

	/** The game's events at [indexes], as [sight] sees them. */
	private fun seenEvents(game: Game, indexes: IntRange, sight: Sight): List<SeenEvent> =
		indexes.map { index -> SeenEvent(eventData(game, sight.see(game.log[index])), game.logDepths[index]) }
}

/**
 * The message that asks [player] [ask], numbered [id], with the table as [sight] sees it now; [prompt]
 * is the server's own words for it. What [RemoteDecider] sends, and what `dominion prompt-samples`
 * records ([writePromptSamples]).
 */
internal fun questionMessage(game: Game, player: Player, sight: Sight, id: Int, prompt: String, ask: Ask, timeline: Int = 0) =
	ServerMessage.Question(
		id, player.id.index, markup(prompt), game.coffersSpendableBy(player), ask, playerView(game, sight), timeline,
		game.debtPayableBy(player), game.asker?.name, game.villagersSpendableBy(player),
	)

/**
 * Numbers the replies taken in one game, everyone's, in the order they're taken: shared by the
 * game's deciders ([RemoteDecider]), so an undo can tell which replies came before the one it goes
 * back to, whoever gave them. A replay takes the same replies in the same order, so they get the
 * same numbers again. A game played again gets a new one.
 */
class ReplyOrder {
	private var taken = 0

	/** The next reply's number. (`taken++` gives the value before adding 1, as in Java.) */
	fun next(): Int = taken++
}
