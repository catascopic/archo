package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.EventFormatter
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.NameFor
import dominion.game.Player
import dominion.game.Seat
import dominion.game.chosen
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The cards that have a card named: War Chest, and the 1st edition's Contraband. Alice plays
 * them on her turn; Bob, to her left, names the card.
 */
class ProsperityNamingTest : CardTest(
	players = 3,
	kingdom = listOf(WarChest, Contraband, Laboratory, Market, Smithy, Village, Moat, Cellar, Chapel, Workshop),
) {
	private fun log() = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }

	// ---- War Chest ----

	@Test
	fun `the player to the left names a card, and War Chest gains another costing up to $5`() {
		bob.script.name(Laboratory)
		alice.script.pick(Market)

		play(WarChest)

		assertEquals(listOf<CardDef>(Market), alice.discard.defs())
		assertEquals(0, turn.coins, "War Chest makes no \$")
		assertTrue("  Bob names Laboratory" in log(), log().toString())
	}

	@Test
	fun `War Chest can't gain the named card`() {
		bob.script.name(Laboratory)
		alice.script.pick(Laboratory) // not offered, so the script fails
		assertFailsWith<AssertionError> { play(WarChest) }
	}

	@Test
	fun `the names add up through the turn`() {
		bob.script.name(Laboratory)
		alice.script.pick(Market)
		play(WarChest)
		assertEquals(listOf<CardDef>(Laboratory), turn.extensions.getOrPut(WarChest::BlockedCards).named)

		bob.script.name(Market)
		alice.script.pick(Laboratory) // named for the first War Chest, so still not offered
		assertFailsWith<AssertionError> { play(WarChest) }
		assertEquals(listOf<CardDef>(Laboratory, Market), turn.extensions.getOrPut(WarChest::BlockedCards).named)
	}

	@Test
	fun `the names only stop War Chest's gains, and only this turn`() = runBlocking {
		bob.script.name(Laboratory)
		alice.script.pick(Market)
		play(WarChest)
		assertTrue(game.canBuy(alice, Laboratory))

		turn.cleanUp()
		val next = game.beginTurn(alice)
		assertTrue(next.extensions.getOrPut(WarChest::BlockedCards).named.isEmpty())
	}

	@Test
	fun `any card can be named, even one that isn't in the game`() {
		bob.script.name(Bureaucrat)
		alice.script.pick(Laboratory)
		play(WarChest)
		assertEquals(listOf<CardDef>(Laboratory), alice.discard.defs())
	}

	// ---- Contraband ----

	@Test
	fun `Contraband makes $3 and +1 Buy, and Alice can't buy the named card this turn`() = runBlocking {
		val buys = turn.buys
		bob.script.name(Gold)

		play(Contraband)

		assertEquals(3, turn.coins)
		assertEquals(buys + 1, turn.buys)
		assertFalse(game.canBuy(alice, Gold))
		assertTrue(game.canBuy(alice, Silver))
		assertTrue(game.canBuy(bob, Gold), "the ban is only Alice's")

		alice.gains(Gold) // gaining it other ways still works
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())

		turn.cleanUp()
		game.beginTurn(alice)
		assertTrue(game.canBuy(alice, Gold), "and only this turn")
	}

	@Test
	fun `the named card isn't offered in the Buy phase`() = runBlocking {
		game.put(alice.hand, Contraband, Gold)
		alice.script.pick(Contraband, Gold)
		bob.script.name(Laboratory)
		alice.script.pick(Laboratory) // $9, but it isn't offered
		assertFailsWith<AssertionError> { turn.buyPhase() }
		Unit
	}
}

/** How HeuristicBot names cards. */
class ProsperityNamingBotTest {
	private val game = Game(
		listOf(Seat("Bot", HeuristicBot()), Seat("Other", HeuristicBot())),
		kingdom = listOf(Laboratory, Village), Random(0), startingDeck = emptyList(),
	)
	private val bot = game.players[0]
	private val other = game.players[1]

	private fun name(why: NameFor, about: Player, suggestions: List<CardDef>) = runBlocking {
		HeuristicBot().nameCard(game, bot, NameChoice("?", why, about, suggestions)).chosen()
	}

	@Test
	fun `against War Chest the bot names what the other player would gain`() {
		assertEquals(Laboratory, name(NameFor.BLOCK_GAIN, other, listOf(Copper, Silver, Village, Laboratory)))
	}

	@Test
	fun `against Contraband it names the best card the other player might afford`() {
		game.beginTurn(other)
		game.put(other.hand, Copper, Copper) // no $ yet, and 2 cards in hand: at most $2
		assertEquals(Copper, name(NameFor.BLOCK_BUY, other, listOf(Gold, Province, Copper, Curse)), "nothing better fits \$2")
		game.put(other.hand, Copper, Copper, Copper, Copper, Copper, Copper)
		assertEquals(Province, name(NameFor.BLOCK_BUY, other, listOf(Gold, Province, Copper, Curse)))
	}

	@Test
	fun `with Wishing Well it names what it has most of in its deck`() {
		game.put(bot.deck, Copper, Estate, Estate)
		game.put(bot.hand, Copper, Copper, Copper)
		assertEquals(Estate, name(NameFor.GUESS, bot, listOf(Copper, Estate)))
	}
}
