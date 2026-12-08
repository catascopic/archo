package dominion.game

import dominion.bots.HeuristicBot
import dominion.card.Action
import dominion.card.CardDef
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.Outpost
import dominion.cards.Silver
import dominion.cli.chooseExtraPiles
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * The rule that nothing the game holds refers back to it ([assertNothingPointsBack]). Every
 * [CardTest] checks it when it ends; these cover what those don't reach.
 */
class NothingPointsBackTest : CardTest(players = 2, kingdom = listOf(Outpost)) {
	@Test
	fun `Outpost's extra turn, waiting for the turn to end, holds nothing of the game`() {
		play(Outpost)
		assertTrue(!game.abilities.isEmpty())
		assertNothingPointsBack(game) // and again after the test
	}

	@Test
	fun `an ability whose code keeps the play that set it up is caught`() {
		play(Clingy)
		assertFailsWith<AssertionError> { assertNothingPointsBack(game) }
		runBlocking { turn.cleanUp() } // its turn ends, and the ability with it
	}

	/** Keeps hold of its own play (`this@effect`) in an ability that lasts the turn. */
	private object Clingy : CardDef("Clingy", 3), Action {
		override suspend fun Play.effect() {
			thisTurn { afterPlays(player, about = "+\$1 per Silver", condition = { card.def == Silver }) { this@effect.plusCoins(1) } }
		}
	}
}

/**
 * Bots play every kingdom card we have, ten at a time, and at each purchase the check runs: so
 * whatever abilities are in effect then, from any card the bots played, are covered.
 */
class NothingPointsBackInBotGamesTest {
	private class Checking(private val bot: Decider) : Decider by bot {
		override suspend fun chooseCards(game: Game, player: PlayerState, choice: CardChoice): Answer<List<CardInstance>> {
			if (choice.purpose == Purpose.BUY) assertNothingPointsBack(game)
			return bot.chooseCards(game, player, choice)
		}
	}

	@Test
	fun `nothing points back at the game during bot games with every kingdom card`() = runBlocking {
		for ((i, kingdom) in ALL_KINGDOM_CARDS.chunked(10).filter { it.size == 10 }.withIndex()) {
			val seats = listOf("A", "B", "C").map { Seat(it, Checking(HeuristicBot())) }
			val random = Random(i)
			Game(seats, kingdom, random, extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random)).playToEnd(turnLimit = 300)
		}
	}
}
