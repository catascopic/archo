package dominion.game

import dominion.card.CardDef
import dominion.card.GameRule
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.assertTrue

/**
 * A decider that answers from a script, so a test spells out every decision a player makes.
 * Any decision that isn't scripted fails the test, which also catches cards asking questions
 * they shouldn't.
 */
class ScriptedDecider : Decider {
	private sealed interface Step
	private class PickCards(val defs: List<CardDef>) : Step
	private class PickOption(val index: Int? = null, val label: String? = null) : Step
	private class Order(val defs: List<CardDef>) : Step
	private class PickOptions(val labels: List<String>) : Step
	private class Name(val def: CardDef) : Step
	private class Spend(val count: Int) : Step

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

	/** The next option choice: the option with exactly this text, like "+\$2". */
	fun option(label: String) {
		steps += PickOption(label = label)
	}

	/** The next choose-several question (Pawn): the options with exactly these texts. */
	fun options(vararg labels: String) {
		steps += PickOptions(labels.toList())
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

	val isFinished: Boolean get() = steps.isEmpty()

	/** The prompt of every question answered so far, in order (not those a Coffers spend put off). */
	val prompts = mutableListOf<String>()

	override suspend fun chooseCards(game: Game, player: PlayerState, choice: CardChoice): Answer<List<CardInstance>> {
		spending()?.let { return it }
		val step = next<PickCards>(player, choice.prompt)
		return Answer.Chosen(pickMatching(step.defs, choice.options, choice.prompt))
	}

	override suspend fun chooseOption(game: Game, player: PlayerState, choice: OptionChoice): Answer<Int> {
		spending()?.let { return it }
		val step = next<PickOption>(player, choice.prompt)
		return Answer.Chosen(step.index ?: choice.labels.indexOf(step.label).takeIf { it >= 0 }
			?: throw AssertionError("No option \"${step.label}\" for \"${choice.prompt}\": ${choice.labels}"))
	}

	override suspend fun chooseOptions(game: Game, player: PlayerState, choice: OptionChoice, count: Int): Answer<List<Int>> {
		spending()?.let { return it }
		return Answer.Chosen(next<PickOptions>(player, choice.prompt).labels.map { label ->
			choice.labels.indexOf(label).takeIf { it >= 0 }
				?: throw AssertionError("No option \"$label\" for \"${choice.prompt}\": ${choice.labels}")
		})
	}

	override suspend fun nameCard(game: Game, player: PlayerState, choice: NameChoice): Answer<CardDef> =
		spending() ?: Answer.Chosen(next<Name>(player, choice.prompt).def)

	override suspend fun orderCards(game: Game, player: PlayerState, prompt: String, cards: List<CardInstance>): Answer<List<CardInstance>> =
		spending() ?: Answer.Chosen(pickMatching(next<Order>(player, prompt).defs, cards, prompt))

	/** A Coffers spend, if that's what the script has next. */
	private fun spending(): Answer.SpendCoffers? {
		val step = steps.firstOrNull() as? Spend ?: return null
		steps.removeFirst()
		return Answer.SpendCoffers(step.count)
	}

	private inline fun <reified T : Step> next(player: PlayerState, prompt: String): T {
		val step = steps.removeFirstOrNull() ?: throw AssertionError("$player wasn't scripted to answer \"$prompt\"")
		prompts += prompt
		return step as? T ?: throw AssertionError("$player was asked \"$prompt\" but the script had $step next")
	}

	private fun pickMatching(defs: List<CardDef>, options: List<CardInstance>, prompt: String): List<CardInstance> {
		val remaining = options.toMutableList()
		return defs.map { def ->
			val match = remaining.firstOrNull { it.def == def }
				?: throw AssertionError("No $def among the options for \"$prompt\": $options")
			remaining.remove(match)
			match
		}
	}
}

/** The answer to the question, for a test that asks a decider directly; failing if it spent Coffers instead. */
fun <T> Answer<T>.chosen(): T = when (this) {
	is Answer.Chosen -> value
	is Answer.SpendCoffers -> throw AssertionError("Expected an answer, but it spent $count Coffers")
}

private val NAMES = listOf("Alice", "Bob", "Carol", "Dave")

/** A game with empty decks and hands and scripted players, so a test can arrange exactly what it needs. */
fun scriptedGame(players: Int = 2, kingdom: List<CardDef> = emptyList(), extraPiles: Map<GameRule.ExtraKingdomPile, CardDef> = emptyMap()) =
	Game(List(players) { Seat(NAMES[it], ScriptedDecider()) }, kingdom, Random(0), startingDeck = emptyList(), extraPiles = extraPiles)

val PlayerState.script: ScriptedDecider get() = decider as ScriptedDecider

/** Creates cards in [zone], in order (so for a deck, the last one ends up on top). */
fun Game.put(zone: Zone, vararg defs: CardDef): List<CardInstance> = defs.map { createCard(it, zone) }

/** What these cards are, for comparing a zone with a list like `listOf(Copper, Estate)`. */
fun Iterable<CardInstance>.defs(): List<CardDef> = map { it.def }

/**
 * The setup most card tests share: a game with empty zones and scripted players, on Alice's
 * turn. A test arranges the zones, scripts every decision, and calls [play].
 *
 * After each test, every scripted answer must have been used. Together with the script failing
 * on unexpected questions, this catches a card asking too many questions or too few.
 */
abstract class CardTest(
	players: Int = 3,
	kingdom: List<CardDef> = emptyList(),
	extraPiles: Map<GameRule.ExtraKingdomPile, CardDef> = emptyMap(),
) {
	protected val game = scriptedGame(players, kingdom, extraPiles)
	protected val alice: PlayerState get() = game.players[0]
	protected val bob: PlayerState get() = game.players[1]

	/** Only in games of 3 or more players. */
	protected val carol: PlayerState get() = game.players[2]

	protected val turn = game.beginTurn(alice)

	/** This player gains [card], as if from something outside any play: `bob.gains(Silver)`. */
	protected suspend fun PlayerState.gains(card: CardDef) {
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
