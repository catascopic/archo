package dominion.remote

import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.ALL_PROJECTS
import dominion.cli.KingdomNames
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
import dominion.game.OrderPurpose
import dominion.game.PaymentChoice
import dominion.game.Player
import dominion.game.Purchase
import dominion.game.Seat
import dominion.game.Sight
import dominion.game.YesNoChoice
import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random

/**
 * Plays [games] games between bots, each with a random kingdom from every card, Event and Landmark,
 * and writes the questions asked in them to [file] as the server would send them, one JSON line
 * each: the first of each kind (ask type, the server's prompt, and an option question's labels), so the file keeps what a client
 * has to word, without the repeats, and the table without its piles. A client's tests check that it words each the way the server
 * does (the Python client's `tests/test_prompt_samples.py`). Returns how many it wrote.
 *
 * The games are the same each time, for as long as the cards and the bots play the same: seed 1 to
 * [games], from 2 to 4 players.
 */
fun writePromptSamples(file: Path, games: Int = 60): Int {
	val samples = linkedMapOf<String, String>() // each kind of question to its line, in the order first asked
	for (seed in 1..games) {
		val random = Random(seed)
		val setup = setUp(KingdomNames(emptyList(), emptyList()), Pool(ALL_KINGDOM_CARDS, ALL_EVENTS, ALL_LANDMARKS, ALL_PROJECTS), null, null, random)
		val players = 2 + seed % 3
		val seats = (1..players).map { Seat("Bot $it", SamplingDecider(BotKind.BALANCED.make(), samples)) }
		val game = setup.game(seats, random)
		// `runBlocking` runs suspending code from code that isn't, waiting for it: here, the whole game.
		kotlinx.coroutines.runBlocking { game.playToEnd() }
	}
	Files.createDirectories(file.toAbsolutePath().parent)
	Files.writeString(file, samples.values.joinToString("") { it + "\n" }, Charsets.UTF_8)
	return samples.size
}

/**
 * A bot's [Decider] that, before each answer, notes the question as [questionMessage] makes it, as
 * its own player sees the table (a [Sight] it keeps up to date, as [RemoteDecider] does).
 *
 * `by bot` is Kotlin's delegation: every method of [Decider] this class doesn't write itself is
 * passed on to [bot], as if written out by hand. Java would need each one written out; Python's
 * nearest is `__getattr__` forwarding to the wrapped object.
 */
private class SamplingDecider(private val bot: Decider, private val samples: MutableMap<String, String>) : Decider by bot {
	private var sight: Sight? = null
	private var seen = 0
	private var id = 0

	private fun note(game: Game, player: Player, prompt: String, asked: Asked<*>) {
		val sight = sight ?: Sight(player.id).also { sight = it }
		while (seen < game.log.size) sight.see(game.log[seen++])
		val question = questionMessage(game, player, sight, ++id, prompt, asked.ask)
		// `getOrPut` makes the line only for a question not seen before.
		val labels = when (val ask = asked.ask) {
			is Ask.Option -> ask.options
			is Ask.Options -> ask.options
			else -> emptyList()
		}
		val kind = listOf(asked.ask::class.simpleName.orEmpty(), question.prompt, *labels.toTypedArray()).joinToString("\u0000")
		samples.getOrPut(kind) {
			// Without the piles, which no wording reads and which would be most of the file. A data
			// class's `copy` makes another with only the properties named changed.
			val view = question.view.copy(supply = emptyList(), otherPiles = emptyList())
			protocolJson.encodeToString<ServerMessage>(question.copy(view = view))
		}
	}

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> {
		note(game, player, choice.prompt, asked(game, choice))
		return bot.chooseCards(game, player, choice)
	}

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> {
		note(game, player, choice.prompt, asked(game, choice))
		return bot.chooseOption(game, player, choice)
	}

	override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>> {
		note(game, player, choice.prompt, asked(choice, count))
		return bot.chooseOptions(game, player, choice, count)
	}

	override suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef> {
		note(game, player, choice.prompt, asked(choice))
		return bot.nameCard(game, player, choice)
	}

	override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>, purpose: OrderPurpose): Answer<List<Card>> {
		note(game, player, prompt, askedOrder(cards, purpose))
		return bot.orderCards(game, player, prompt, cards, purpose)
	}

	override suspend fun confirm(game: Game, player: Player, choice: YesNoChoice): Answer<Boolean> {
		note(game, player, choice.prompt, asked(choice))
		return bot.confirm(game, player, choice)
	}

	override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int?> {
		note(game, player, choice.prompt, asked(choice))
		return bot.chooseAmount(game, player, choice)
	}

	override suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice): Answer<Cost> {
		note(game, player, choice.prompt, asked(choice))
		return bot.choosePayment(game, player, choice)
	}

	override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> {
		note(game, player, choice.prompt, asked(game, choice))
		return bot.chooseBuy(game, player, choice)
	}
}
