package dominion.game

import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * A decider that answers from a script, so a test spells out every decision a player makes.
 * Any decision that isn't scripted fails the test, which also catches cards asking questions
 * they shouldn't.
 */
class ScriptedDecider : Decider {
	private sealed interface Step
	private class PickCards(val defs: List<CardDef>) : Step
	private class PickOption(
		val index: Int? = null, val label: String? = null, val value: Any? = null, val response: CardDef? = null, val noResponse: Boolean = false,
	) : Step
	private class Order(val defs: List<CardDef>) : Step
	private class PickOptions(val labels: List<String> = emptyList(), val values: List<Any> = emptyList()) : Step
	private class Name(val def: CardDef) : Step
	private class PickAmount(val amount: Int?) : Step
	private class Pay(val amount: Cost) : Step
	private class Spend(val count: Int) : Step
	private class SpendVillagers(val count: Int) : Step
	private class PayOff(val count: Int) : Step
	private class Give(val gift: Answer.Give) : Step
	private class EndGame(val by: PlayerId) : Step
	private class BuyEvent(val event: Event) : Step
	private class BuyProject(val project: Project) : Step

	private val steps = ArrayDeque<Step>()

	/** The next card choice: pick one option of each of [defs], in that order. */
	fun pick(vararg defs: CardDef) {
		steps += PickCards(defs.toList())
	}

	fun pickNothing() = pick()

	fun yes() {
		steps += PickOption(index = 0)
	}

	fun no() {
		steps += PickOption(index = 1)
	}

	/**
	 * The next option choice: the option with exactly this text, read as plain words, like "Gold" for `{card:Gold}`
	 * (a card's own choice is picked by its value, below).
	 */
	fun option(label: String) {
		steps += PickOption(label = label)
	}

	/** Picks the option that is [value] (a card's own choice: `Charm.Choice.GAIN_ANOTHER`), whatever its words. */
	fun option(value: Enum<*>) {
		steps += PickOption(value = value)
	}

	/**
	 * In a response window (asked as options, see `chooseResponse`), picks the response from a card named [card],
	 * however it's shown: as the card, or, where the card has moved on, in its own words.
	 */
	fun response(card: CardDef) {
		steps += PickOption(response = card)
	}

	/** In a response window that lets the player use none of its responses (a Moat they keep hidden), uses none. */
	fun noResponse() {
		steps += PickOption(noResponse = true)
	}

	/** The next "how many?" question (Butcher's Coffers, paying off Debt, a bid): [amount]. */
	fun amount(amount: Int) {
		steps += PickAmount(amount)
	}

	/** The next "how many?" question, passing (a bid). */
	fun pass() {
		steps += PickAmount(null)
	}

	/** The next "how much $?" question (overpaying): [amount], like `Cost(2)` or `Cost(0, 1)` for a Potion. */
	fun pay(amount: Cost) {
		steps += Pay(amount)
	}

	/** The next choose-several question (Pawn): the options with exactly these texts. */
	fun options(vararg labels: String) {
		steps += PickOptions(labels = labels.toList())
	}

	/** The next choose-several question (Pawn): the options that are these [values] (`Pawn.Choice.CARD`), whatever their words. */
	fun options(vararg values: Enum<*>) {
		steps += PickOptions(values = values.toList())
	}

	/** The next ordering: [defs] from the one that should end up on top downwards. */
	fun order(vararg defs: CardDef) {
		steps += Order(defs.toList())
	}

	/** The next card to name (Wishing Well, War Chest): any card, suggested or not. */
	fun name(def: CardDef) {
		steps += Name(def)
	}

	/**
	 * Instead of answering the next question, whatever it is, spend [count] Coffers. The engine
	 * then asks that question again, so the script goes on with its answer.
	 */
	fun spendCoffers(count: Int) {
		steps += Spend(count)
	}

	/** Instead of answering the next question, whatever it is, spend [count] Villagers. As for [spendCoffers]. */
	fun spendVillagers(count: Int) {
		steps += SpendVillagers(count)
	}

	/** Instead of answering the next question, whatever it is, pay off [count] Debt with $. As for [spendCoffers]. */
	fun payOffDebt(count: Int) {
		steps += PayOff(count)
	}

	/**
	 * Instead of answering the next question, whatever it is, cheat: [by] gives [card], the top
	 * card of a pile, to [to], into their hand or [onDeck]. The engine then asks that question again.
	 */
	fun give(by: Player, to: Player, card: Card, onDeck: Boolean = false) {
		steps += Give(Answer.Give(by.id, to.id, card, onDeck))
	}

	/** Instead of answering the next question, whatever it is, cheat: [by] ends the game (with the turn). The engine then asks that question again. */
	fun endGame(by: Player) {
		steps += EndGame(by.id)
	}

	/** The next buy, in a game with Events: [event]. (A card is bought with [pick], and stopping with [pickNothing].) */
	fun buy(event: Event) {
		steps += BuyEvent(event)
	}

	/** The next buy, in a game with Projects: [project]. */
	fun buy(project: Project) {
		steps += BuyProject(project)
	}

	val isFinished: Boolean get() = steps.isEmpty()

	/** The prompt of every question answered so far, in order (not those a Coffers spend put off), read as plain words ([readable]). */
	val prompts = mutableListOf<String>()

	/** What was asking each card, option and amount question so far ([Game.asker]), in order. */
	val askers = mutableListOf<CardShaped?>()

	/** Every card question asked so far, so a test can check what was offered. */
	val cardChoices = mutableListOf<CardChoice>()

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> {
		spending()?.let { return it }
		askers += game.asker
		cardChoices += choice
		val step = next<PickCards>(game, player, choice.prompt)
		return Answer.Chosen(pickMatching(step.defs, choice.options, choice.prompt))
	}

	/** Every option question asked so far, so a test can check what was offered. */
	val optionChoices = mutableListOf<OptionChoice>()

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> {
		spending()?.let { return it }
		askers += game.asker
		optionChoices += choice
		val step = next<PickOption>(game, player, choice.prompt)
		val index = when {
			step.index != null -> step.index
			step.value != null -> choice.options.indexOfFirst { it.value == step.value }
			step.response != null -> choice.options.indexOfFirst { (it.value as? Offer)?.response?.source?.def == step.response }
			step.noResponse -> choice.options.indexOfFirst { it.value == null }
			else -> plainLabels(game, choice).indexOf(step.label)
		}
		if (index < 0) throw AssertionError("No option \"${step.label ?: step.value ?: step.response ?: "None"}\" for \"${choice.prompt}\": ${choice.labels}")
		return Answer.Chosen(index)
	}

	/** [choice]'s labels as plain words, as a test names them: "Gold" for `{card:Gold}`. */
	private fun plainLabels(game: Game, choice: OptionChoice) = choice.labels.map { label -> readable(label) { game.players[it].name } }

	/** Every choose-several question asked so far (Pawn's). */
	val severalChoices = mutableListOf<OptionChoice>()

	override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>> {
		spending()?.let { return it }
		askers += game.asker
		severalChoices += choice
		val step = next<PickOptions>(game, player, choice.prompt)
		val indexes = step.labels.map { plainLabels(game, choice).indexOf(it) } + step.values.map { value -> choice.options.indexOfFirst { it.value == value } }
		val missing = (step.labels + step.values).filterIndexed { i, _ -> indexes[i] < 0 }
		if (missing.isNotEmpty()) throw AssertionError("No option $missing for \"${choice.prompt}\": ${choice.labels}")
		return Answer.Chosen(indexes)
	}

	/** Every "how many?" question asked so far, so a test can check what was offered. */
	val amountChoices = mutableListOf<AmountChoice>()

	override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int?> {
		spending()?.let { return it }
		askers += game.asker
		amountChoices += choice
		val amount = next<PickAmount>(game, player, choice.prompt).amount
		if (!choice.allows(amount)) throw AssertionError("${amount ?: "Passing"} doesn't answer \"${choice.prompt}\": ${choice.range}")
		return Answer.Chosen(amount)
	}

	override suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice): Answer<Cost> {
		spending()?.let { return it }
		val amount = next<Pay>(game, player, choice.prompt).amount
		if (!choice.allows(amount)) throw AssertionError("$amount doesn't answer \"${choice.prompt}\": up to ${choice.most}")
		return Answer.Chosen(amount)
	}

	override suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef> =
		spending() ?: Answer.Chosen(next<Name>(game, player, choice.prompt).def)

	/** What each ordering asked so far was for. */
	val orderPurposes = mutableListOf<OrderPurpose>()

	override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>, purpose: OrderPurpose): Answer<List<Card>> {
		spending()?.let { return it }
		orderPurposes += purpose
		return Answer.Chosen(pickMatching(next<Order>(game, player, prompt).defs, cards, prompt))
	}

	/** Every buy question with Events asked so far, so a test can check what was offered. */
	val buyChoices = mutableListOf<BuyChoice>()

	override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> {
		spending()?.let { return it }
		buyChoices += choice
		if (steps.firstOrNull() is BuyEvent) {
			val event = next<BuyEvent>(game, player, choice.prompt).event
			if (event !in choice.events) throw AssertionError("$event isn't among the Events for \"${choice.prompt}\": ${choice.events}")
			return Answer.Chosen(Purchase.OfEvent(event))
		}
		if (steps.firstOrNull() is BuyProject) {
			val project = next<BuyProject>(game, player, choice.prompt).project
			if (project !in choice.projects) throw AssertionError("$project isn't among the Projects for \"${choice.prompt}\": ${choice.projects}")
			return Answer.Chosen(Purchase.OfProject(project))
		}
		val step = next<PickCards>(game, player, choice.prompt)
		return Answer.Chosen(pickMatching(step.defs, choice.cards, choice.prompt).singleOrNull()?.let(Purchase::OfCard))
	}

	/** A Coffers spend, a Debt payment or a cheat, if that's what the script has next: something done instead of answering. */
	private fun spending(): Answer.Instead? {
		val instead = when (val step = steps.firstOrNull()) {
			is Spend -> Answer.SpendCoffers(step.count)
			is SpendVillagers -> Answer.SpendVillagers(step.count)
			is PayOff -> Answer.PayOffDebt(step.count)
			is Give -> step.gift
			is EndGame -> Answer.EndGame(step.by)
			else -> return null
		}
		steps.removeFirst()
		return instead
	}

	private inline fun <reified T : Step> next(game: Game, player: Player, prompt: String): T {
		val step = steps.removeFirstOrNull() ?: throw AssertionError("$player wasn't scripted to answer \"$prompt\"")
		prompts += readable(prompt) { game.players[it].name }
		return step as? T ?: throw AssertionError("$player was asked \"$prompt\" but the script had $step next")
	}

	private fun pickMatching(defs: List<CardDef>, options: List<Card>, prompt: String): List<Card> {
		val remaining = options.toMutableList()
		return defs.map { def ->
			val match = remaining.firstOrNull { it.def == def }
				?: throw AssertionError("No $def among the options for \"$prompt\": $options")
			remaining.remove(match)
			match
		}
	}
}

/** The answer to the question, for a test that asks a decider directly; failing if it did something else instead (spent Coffers). */
fun <T> Answer<T>.chosen(): T = when (this) {
	is Answer.Chosen -> value
	is Answer.Instead -> throw AssertionError("Expected an answer, but it did this instead: $this")
}

private val NAMES = listOf("Alice", "Bob", "Carol", "Dave")

/** A game with empty decks and hands and scripted players, so a test can arrange exactly what it needs. */
fun scriptedGame(
	players: Int = 2,
	kingdom: List<KingdomPile> = emptyList(),
	extraPiles: Map<GameRule.ExtraKingdomPile, KingdomPile> = emptyMap(),
	events: List<Event> = emptyList(),
	landmarks: List<Landmark> = emptyList(),
	pileChoices: Map<GameRule.SupplyPileChoice, String> = emptyMap(),
	projects: List<Project> = emptyList(),
) = Game(
	List(players) { Seat(NAMES[it], ScriptedDecider()) }, kingdom, Random(0), startingDeck = emptyList(), extraPiles = extraPiles,
	pileChoices = pileChoices, events = events, landmarks = landmarks, projects = projects,
)

val Player.script: ScriptedDecider get() = decider as ScriptedDecider

/** Creates cards in [zone], in order (so for a deck, the last one ends up on top). */
fun Game.put(zone: Zone, vararg defs: CardDef): List<Card> = defs.map { createCard(it, zone) }

/** What these cards are, for comparing a zone with a list like `listOf(Copper, Estate)`. */
fun Iterable<Card>.defs(): List<CardDef> = map { it.def }

/**
 * The setup most card tests share: a game with empty zones and scripted players, on Alice's
 * turn. A test arranges the zones, scripts every decision, and calls [play].
 *
 * After each test, every scripted answer must have been used. Together with the script failing
 * on unexpected questions, this catches a card asking too many questions or too few.
 */
abstract class CardTest(
	players: Int = 3,
	kingdom: List<KingdomPile> = emptyList(),
	extraPiles: Map<GameRule.ExtraKingdomPile, KingdomPile> = emptyMap(),
	events: List<Event> = emptyList(),
	landmarks: List<Landmark> = emptyList(),
	projects: List<Project> = emptyList(),
) {
	protected val game = scriptedGame(players, kingdom, extraPiles, events, landmarks, projects = projects)
	protected val alice: Player get() = game.players[0]
	protected val bob: Player get() = game.players[1]

	/** Only in games of 3 or more players. */
	protected val carol: Player get() = game.players[2]

	protected val turn = game.beginTurn(alice)

	/** This player gains [card], as if from something outside any play: `bob.gains(Silver)`. */
	protected suspend fun Player.gains(card: CardDef) {
		PlayerScope(game, this).gain(card)
	}

	/** Puts [card] in Alice's hand and plays it, as she would in her Action phase (without spending an Action). */
	protected fun play(card: CardDef) = runBlocking { turn.play(game.put(alice.hand, card).single()) }

	@AfterTest
	fun everyScriptedAnswerWasUsed() {
		for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
	}

	/** Whatever a test left set up (abilities, turns), none of it may hold on to the game. */
	@AfterTest
	fun nothingPointsBackAtTheGame() = assertNothingPointsBack(game)
}

