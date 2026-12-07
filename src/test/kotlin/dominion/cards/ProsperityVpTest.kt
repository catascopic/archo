package dominion.cards

import dominion.bots.HeuristicBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.chosen
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * VP tokens and the Prosperity cards that give them (Monument, Bishop, Investment, Collection),
 * plus the 1st edition's Counting House and Mountebank. Alice plays them on her turn; Bob and
 * Carol are the other players.
 */
class ProsperityVpTest : CardTest(
	players = 3,
	kingdom = listOf(Monument, Bishop, Investment, Collection, CountingHouse, Mountebank, Bridge, Tiara, Smithy, Moat),
) {
	private fun log() = EventFormatter(game, viewer = alice.id).let { f -> game.events.mapNotNull(f::describe) }

	/** Empties the Supply pile of [card]. */
	private fun emptyPile(card: CardDef) {
		val pile = game.supply.pileNamed(card.name)!!
		for (c in pile.toList()) game.trash(c)
	}

	// ---- VP tokens ----

	@Test
	fun `VP tokens count towards the score, and the log shows them`() {
		game.put(alice.deck, Estate)
		play(Monument)
		play(Monument)
		assertEquals(2, alice.vpTokens)
		assertEquals(1 + 2, game.score(alice), "the Estate, and the tokens")
		assertTrue("  You take 1 VP token (2 now)" in log(), log().toString())
	}

	// ---- Monument ----

	@Test
	fun `Monument gives +$2 and +1 VP`() {
		play(Monument)
		assertEquals(2, turn.coins)
		assertEquals(1, alice.vpTokens)
	}

	// ---- Bishop ----

	@Test
	fun `Bishop trashes a card for +1 VP per $2 it costs, and the others may trash one`() {
		game.put(alice.hand, Gold)
		game.put(bob.hand, Estate)
		game.put(carol.hand, Copper)
		alice.script.pick(Gold)
		bob.script.pick(Estate)
		carol.script.pickNothing()

		play(Bishop)

		assertEquals(1, turn.coins)
		assertEquals(1 + 3, alice.vpTokens, "+1, and Gold costs \$6")
		assertEquals(listOf<CardDef>(Gold, Estate), game.trash.defs())
		assertEquals(listOf<CardDef>(Copper), carol.hand.defs())
		assertEquals(0, bob.vpTokens, "the others get no VP for trashing")
	}

	@Test
	fun `Bishop rounds down, and with nothing to trash still gives +$1 and +1 VP`() {
		game.put(alice.hand, Silver) // $3: 1 VP
		alice.script.pick(Silver)
		play(Bishop)
		assertEquals(1 + 1, alice.vpTokens)

		play(Bishop) // nothing in hand now, and the others have nothing either
		assertEquals(2 + 1, alice.vpTokens)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Bishop counts the cost once trashed, so a cost reduction means fewer VP`() {
		play(Bridge) // cards cost $1 less this turn
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		play(Bishop)
		assertEquals(1 + 2, alice.vpTokens, "Gold costs \$5 now")
	}

	// ---- Investment ----

	@Test
	fun `Investment trashes a card from hand, then can give +$1`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		alice.script.option("+\$1")
		play(Investment)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(listOf<CardDef>(Investment), alice.inPlay.defs())
	}

	@Test
	fun `Investment can trash itself for +1 VP per differently named Treasure in hand, after the first trash`() {
		game.put(alice.hand, Copper, Copper, Silver, Gold, Estate)
		alice.script.pick(Gold) // trashed first, so it doesn't count
		alice.script.option("Trash this to reveal your hand for +1 VP per differently named Treasure")

		play(Investment)

		assertEquals(2, alice.vpTokens, "Copper and Silver; two Coppers count once")
		assertEquals(0, turn.coins)
		assertEquals(setOf(Gold, Investment), game.trash.defs().toSet())
		assertTrue(log().any { it.startsWith("  You reveal your hand: ") }, log().toString())
	}

	@Test
	fun `played twice by Tiara, Investment trashes two cards but pays VP once`() {
		game.put(alice.hand, Investment, Estate, Curse, Copper, Silver)
		alice.script.pick(Investment) // Tiara plays it twice
		alice.script.pick(Estate)
		alice.script.option("Trash this to reveal your hand for +1 VP per differently named Treasure")
		alice.script.pick(Curse)
		alice.script.option("Trash this to reveal your hand for +1 VP per differently named Treasure")

		play(Tiara)

		assertEquals(2, alice.vpTokens, "the second play couldn't trash it, so it got nothing")
		assertEquals(setOf(Estate, Curse, Investment), game.trash.defs().toSet())
	}

	@Test
	fun `with an empty hand Investment still asks which to choose`() {
		alice.script.option("+\$1")
		play(Investment)
		assertEquals(1, turn.coins)
	}

	// ---- Collection ----

	@Test
	fun `Collection makes $2, +1 Buy, and +1 VP per Action Alice gains this turn`() = runBlocking {
		val buys = turn.buys
		play(Collection)
		assertEquals(2, turn.coins)
		assertEquals(buys + 1, turn.buys)

		alice.gains(Smithy)
		alice.gains(Silver) // not an Action
		bob.gains(Smithy) // not Alice's gain
		assertEquals(1, alice.vpTokens)
		assertEquals(0, bob.vpTokens)
	}

	@Test
	fun `two Collections give +2 VP per Action, and it ends with the turn`() = runBlocking {
		play(Collection)
		play(Collection)
		alice.gains(Smithy)
		assertEquals(2, alice.vpTokens)

		turn.cleanUp()
		game.beginTurn(alice)
		alice.gains(Smithy)
		assertEquals(2, alice.vpTokens)
	}

	// ---- Counting House ----

	@Test
	fun `Counting House takes the Coppers Alice picks from her discard pile into her hand`() {
		game.put(alice.discard, Copper, Estate, Copper, Copper, Silver)
		alice.script.pick(Copper, Copper)
		play(CountingHouse)
		assertEquals(listOf<CardDef>(Copper, Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Estate, Copper, Silver), alice.discard.defs())
		assertTrue("  You reveal Copper, Copper" in log(), log().toString())
	}

	@Test
	fun `Counting House doesn't ask without a Copper in the discard pile`() {
		game.put(alice.discard, Silver)
		play(CountingHouse)
		assertTrue(alice.hand.isEmpty())
	}

	// ---- Mountebank ----

	@Test
	fun `Mountebank gives +$2, and each other player discards a Curse or gains a Curse and a Copper`() {
		game.put(bob.hand, Curse)
		game.put(carol.hand, Curse)
		bob.script.pick(Curse)
		carol.script.pickNothing()

		play(Mountebank)

		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertEquals(listOf<CardDef>(Curse, Copper), carol.discard.defs(), "a Curse, then a Copper")
		assertEquals(listOf<CardDef>(Curse), carol.hand.defs())
	}

	@Test
	fun `with no Curses left, Mountebank's victims still gain a Copper, and Moat protects`() {
		emptyPile(Curse)
		game.put(bob.hand, Moat)
		bob.script.pick(Moat)

		play(Mountebank)

		assertTrue(bob.discard.isEmpty())
		assertEquals(listOf<CardDef>(Copper), carol.discard.defs())
	}
}

/** How HeuristicBot answers these cards' questions. */
class ProsperityVpBotTest {
	private val game = Game(listOf(Seat("Bot", HeuristicBot()), Seat("Other", HeuristicBot())), kingdom = emptyList(), Random(0), startingDeck = emptyList())
	private val bot = game.players[0]

	private fun investmentChoice(): Investment.Choice = runBlocking {
		val options = Investment.Choice.entries.map { Option(it.toString(), it) }
		Investment.Choice.entries[HeuristicBot().chooseOption(game, bot, OptionChoice("Investment: choose one", options)).chosen()]
	}

	@Test
	fun `the bot cashes in Investment for 3 VP or more, but not for less while Provinces are plentiful`() {
		game.put(bot.hand, Copper, Silver)
		assertEquals(Investment.Choice.COINS, investmentChoice())
		game.put(bot.hand, Gold)
		assertEquals(Investment.Choice.VP, investmentChoice())
	}

	@Test
	fun `the bot takes every Copper with Counting House, and discards a Curse to Mountebank`() = runBlocking {
		val coppers = game.put(bot.discard, Copper, Copper)
		assertEquals(coppers, HeuristicBot().chooseCards(game, bot, CardChoice("?", Purpose.TAKE_INTO_HAND, coppers, 0, Int.MAX_VALUE)).chosen())
		val curse = game.put(bot.hand, Curse)
		assertEquals(curse, HeuristicBot().chooseCards(game, bot, CardChoice("?", Purpose.DISCARD, curse, 0, 1)).chosen())
	}
}
