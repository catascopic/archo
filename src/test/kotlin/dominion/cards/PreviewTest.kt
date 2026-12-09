package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.EventFormatter
import dominion.cli.chooseExtraPiles
import dominion.game.CardDef
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Seat
import dominion.game.CardTest
import dominion.game.Treasure
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Preview cards from later expansions. Alice plays them on her turn, as in [BaseSetTest]. */
class PreviewTest : CardTest(
	players = 2,
	kingdom = listOf(Watchtower, Workshop, Artisan, Replace, Witch, Ironworks, RoyalSeal, Smithy),
) {

	@Test
	fun `Distant Lands goes to the Tavern mat and is worth 4 there`() {
		play(DistantLands)
		assertEquals(listOf<CardDef>(DistantLands), alice.tavernMat.defs())
		assertTrue(alice.inPlay.isEmpty(), "so Clean-up won't discard it")
		assertEquals(4, game.score(alice))
	}

	@Test
	fun `Distant Lands anywhere else is worth nothing`() {
		game.put(alice.hand, DistantLands)
		game.put(alice.deck, DistantLands)
		game.put(alice.discard, DistantLands)
		assertEquals(0, game.score(alice))
	}

	@Test
	fun `a Distant Lands on the mat still counts as one of your cards`() {
		play(DistantLands)
		game.put(alice.discard, Gardens, Copper, Copper, Copper, Copper, Copper, Copper, Copper, Copper)
		assertEquals(4 + 1, game.score(alice), "Gardens sees 10 cards")
	}

	@Test
	fun `Throne Room plays Distant Lands twice, but it only moves once`() {
		game.put(alice.hand, DistantLands)
		alice.script.pick(DistantLands)
		play(ThroneRoom)
		assertEquals(1, alice.tavernMat.size)
		assertEquals(listOf<CardDef>(ThroneRoom), alice.inPlay.defs())
		assertEquals(4, game.score(alice))
	}

	// ---- Snowy Village ----

	@Test
	fun `Snowy Village gives its own +4 Actions, then ignores the rest`() {
		game.put(alice.deck, Copper, Copper, Copper)
		play(SnowyVillage)
		assertEquals(1 + 4, turn.actions)
		assertEquals(2, turn.buys)
		assertEquals(1, alice.hand.size)

		play(Village)
		assertEquals(5, turn.actions, "Village's +2 Actions are ignored")
		assertEquals(2, alice.hand.size, "but its +1 Card isn't")

		play(SnowyVillage)
		assertEquals(5, turn.actions, "so are a second Snowy Village's")
		assertEquals(3, turn.buys)
	}

	@Test
	fun `Actions already in the pool are kept`() {
		game.put(alice.deck, Copper, Copper)
		play(Village)
		assertEquals(3, turn.actions)
		play(SnowyVillage)
		assertEquals(7, turn.actions)
	}

	@Test
	fun `Throne Room on Snowy Village gets the +4 Actions once`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, SnowyVillage)
		alice.script.pick(SnowyVillage)
		play(ThroneRoom)
		assertEquals(5, turn.actions)
		assertEquals(3, turn.buys)
		assertEquals(2, alice.hand.size)
	}

	@Test
	fun `Pawn's +1 Action is ignored too`() {
		game.put(alice.deck, Copper)
		play(SnowyVillage)
		alice.script.options("+1 Action", "+1 Buy")
		play(Pawn)
		assertEquals(5, turn.actions)
		assertEquals(3, turn.buys)
	}

	@Test
	fun `next turn, +Actions count again`() = runBlocking {
		game.put(alice.deck, Copper, Copper)
		play(SnowyVillage)
		val nextTurn = game.beginTurn(alice)
		nextTurn.play(game.put(alice.hand, Village).single())
		assertEquals(3, nextTurn.actions)
	}

	@Test
	fun `the log shows it going to the mat`() {
		play(DistantLands)
		val log = EventFormatter(game)
		assertTrue(game.events.mapNotNull(log::describe).any { it.trim() == "Alice puts Distant Lands on their Tavern mat" })
	}
}

class PreviewBotGameTest {
	@Test
	fun `the bot plays Snowy Village after its other villages`() = runBlocking {
		val game = Game(
			listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
			kingdom = listOf(SnowyVillage, Village, Smithy), Random(0), startingDeck = emptyList(),
		)
		val bot = game.players[0]
		game.put(bot.deck, *Array(10) { Copper })
		game.put(bot.hand, SnowyVillage, Smithy, Village)

		game.playTurn()

		val played = game.events.filterIsInstance<GameEvent.Played>().map { it.card.def }.filter { it !is Treasure }
		assertEquals(listOf(Village, SnowyVillage, Smithy), played)
	}

	@Test
	fun `bots can play games with every preview card`() = runBlocking<Unit> {
		for (seed in 1..10) {
			val kingdom = PREVIEW + CURRENT_KINGDOM_CARDS.shuffled(Random(seed)).take(10 - PREVIEW.size)
			val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, Random(seed))
			val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom, Random(seed), extraPiles = extraPiles)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
		}
	}

	@Test
	fun `bots can play games with Distant Lands, and only played ones score`() = runBlocking<Unit> {
		for (seed in 1..10) {
			val kingdom = listOf(DistantLands) + CURRENT_KINGDOM_CARDS.shuffled(Random(seed)).take(9)
			val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, Random(seed))
			val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom, Random(seed), extraPiles = extraPiles)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
			for (player in game.players) {
				val cards = game.cardsOf(player).defs()
				val expected = cards.count { it == Province } * 6 + cards.count { it == Duchy } * 3 +
					cards.count { it == Estate } - cards.count { it == Curse } +
					player.tavernMat.count { it.def == DistantLands } * 4 + otherVictoryPoints(game, cards) + player.vpTokens
				assertEquals(expected, game.score(player), "$player with $cards")
			}
		}
	}

	/** VP from kingdom Victory cards other than Distant Lands, worked out the old way. */
	private fun otherVictoryPoints(game: Game, cards: List<CardDef>) =
		cards.count { it == Gardens } * (cards.size / 10) + cards.count { it == Duke } * cards.count { it == Duchy } +
			cards.count { it == Farm || it == Nobles || it == Island } * 2 + cards.count { it == Mill || it == GreatHall } * 1
}
