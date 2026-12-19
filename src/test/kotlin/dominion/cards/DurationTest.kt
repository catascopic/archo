package dominion.cards

import dominion.bots.HeuristicBot
import dominion.game.Action
import dominion.game.CardChoice
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.FaceDownZone
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Play
import dominion.game.Player
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.Sight
import dominion.game.Turn
import dominion.game.chosen
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Durations, with Caravan: +1 Card +1 Action now, +1 Card at the start of the next turn. Alice
 * plays it, Clean-up runs, and her next turn starts. Her deck is all Copper, so hand sizes show
 * what was drawn: Clean-up draws 5, and each Caravan ability 1 more.
 */
class DurationTest : CardTest(players = 2, kingdom = listOf(Caravan, Haven, ThroneRoom, BandOfMisfits, Smithy, Procession)) {
	init {
		repeat(20) { game.put(alice.deck, Copper) }
	}

	/** Ends Alice's turn and starts her next one (skipping Bob's, which nothing here needs). */
	private fun nextTurn(): Turn = runBlocking {
		turn.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	private fun Turn.end() = runBlocking { cleanUp() }

	@Test
	fun `Caravan stays in play until its ability next turn, then is discarded`() {
		play(Caravan)
		assertEquals(1, alice.hand.size)
		assertEquals(2, turn.actions)

		val next = nextTurn()
		assertEquals(5 + 1, alice.hand.size, "Caravan's +1 Card at the start of the turn")
		assertEquals(listOf<CardDef>(Caravan), alice.inPlay.defs(), "it stayed in play through Clean-up")

		next.end()
		assertTrue(alice.inPlay.isEmpty(), "discarded in the Clean-up of the turn its ability happened")
		assertTrue(Caravan in alice.discard.defs())
	}

	@Test
	fun `Throne Room + Caravan gives +2 Cards next turn, and the Throne Room stays too`() {
		game.put(alice.hand, Caravan)
		alice.script.pick(Caravan)
		play(ThroneRoom)

		val next = nextTurn() // two abilities from one Caravan: nothing to choose
		assertEquals(5 + 2, alice.hand.size)
		assertEquals(listOf<CardDef>(ThroneRoom, Caravan), alice.inPlay.defs())

		next.end()
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `only the throne-room that played the Duration directly stays in play`() {
		// Throne Room plays a Throne Room twice: it plays Caravan twice, then Smithy twice.
		game.put(alice.hand, ThroneRoom, Caravan, Smithy)
		alice.script.pick(ThroneRoom)
		alice.script.pick(Caravan)
		alice.script.pick(Smithy)
		play(ThroneRoom)

		nextTurn()
		assertEquals(listOf<CardDef>(ThroneRoom, Caravan), alice.inPlay.defs(), "the first Throne Room and Smithy were discarded")
		assertEquals(5 + 2, alice.hand.size)
	}

	@Test
	fun `Band of Misfits playing Throne Room on Caravan gives just 1 card next turn`() {
		// The rules' own example: the Throne Room stays in the Supply, so its replay's ability stops.
		game.put(alice.hand, Caravan)
		alice.script.pick(ThroneRoom) // from the Supply
		alice.script.pick(Caravan)
		play(BandOfMisfits)

		nextTurn()
		assertEquals(5 + 1, alice.hand.size)
		assertEquals(listOf<CardDef>(Caravan), alice.inPlay.defs())
	}

	@Test
	fun `Procession playing Throne Room on Caravan trashes the Throne Room, so the replay's ability stops`() {
		// Procession can't play a Duration itself, but it can play a Throne Room that does (Procession 3).
		game.put(alice.hand, ThroneRoom, Caravan)
		alice.script.pick(ThroneRoom) // Procession
		alice.script.pick(Caravan) // the first Throne Room play; the second has nothing to play
		alice.script.pick(BandOfMisfits) // exactly $5: Throne Room's $4 + $1
		play(Procession)
		assertEquals(listOf<CardDef>(ThroneRoom), game.trash.defs())

		nextTurn()
		assertEquals(5 + 1, alice.hand.size)
		assertEquals(listOf<CardDef>(Caravan), alice.inPlay.defs())
	}

	@Test
	fun `a Caravan moved out of play loses its ability`() {
		val caravan = game.put(alice.hand, Caravan).single()
		runBlocking { turn.play(caravan) }
		game.move(caravan, alice.hand) // as if something returned it from play

		nextTurn()
		assertEquals(5, alice.hand.size, "no +1 Card")
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `a Throne Room is discarded if the Duration it played leaves play`() {
		val caravan = game.put(alice.hand, Caravan).single()
		alice.script.pick(Caravan)
		play(ThroneRoom)
		game.move(caravan, alice.hand)

		nextTurn()
		assertTrue(alice.inPlay.isEmpty(), "both abilities lost track of Caravan, so nothing holds the Throne Room")
		assertEquals(5, alice.hand.size)
	}

	@Test
	fun `with two Durations, the player chooses which resolves first`() {
		play(Caravan)
		play(Caravan)
		alice.script.response(Caravan) // the window asks once; the other is then the only one left

		nextTurn()
		assertEquals(5 + 2, alice.hand.size)
	}

	@Test
	fun `Band of Misfits can't play a Duration`() {
		alice.script.pick(Caravan)
		assertFailsWith<AssertionError> { play(BandOfMisfits) }
	}

	@Test
	fun `the log shows the ability happening`() {
		play(Caravan)
		nextTurn()
		assertTrue(game.log.any { it is GameEvent.LaterAbilityResolved && it.player == alice.id && it.card.def == Caravan && !it.eachTurn })
	}

	// ---- Haven: a Duration that sets a card aside ----

	@Test
	fun `Haven sets a card aside face down and puts it into your hand next turn`() {
		val gold = game.put(alice.hand, Gold).single()
		alice.script.pick(Gold)
		play(Haven)

		assertEquals(listOf<CardDef>(Copper), alice.hand.defs(), "Haven's +1 Card; the Gold is set aside")
		assertTrue(game.zoneOf(gold) is FaceDownZone)

		val next = nextTurn()
		assertTrue(gold in alice.hand, "back in hand at the start of the turn")
		assertEquals(5 + 1, alice.hand.size)
		assertEquals(listOf<CardDef>(Haven), alice.inPlay.defs(), "Haven stayed in play until then")

		next.end()
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `a set-aside card is still yours, and counts at the end of the game`() {
		game.put(alice.hand, Province)
		alice.script.pick(Province)
		play(Haven)
		assertEquals(6, game.score(alice))
	}

	@Test
	fun `Haven with nothing to set aside sets nothing up, and is discarded this turn`() {
		for (card in alice.deck) game.trash(card) // nothing to draw either
		play(Haven) // no question: the hand is empty

		nextTurn()
		assertTrue(alice.inPlay.isEmpty())
		assertTrue(Haven in alice.hand.defs() + alice.discard.defs() + alice.deck.defs())
	}

	@Test
	fun `when a replay's ability is stopped, its card stays set aside for the rest of the game`() {
		// Band of Misfits plays Throne Room from the Supply, which plays Haven twice. The Throne
		// Room isn't in play, so the replay's ability stops: the Silver never comes back.
		game.put(alice.hand, Haven, Gold, Silver)
		alice.script.pick(ThroneRoom)
		alice.script.pick(Haven)
		alice.script.pick(Gold)
		alice.script.pick(Silver)
		play(BandOfMisfits)
		val silver = game.cardsOf(alice).single { it.def == Silver }

		val next = nextTurn()
		assertTrue(Gold in alice.hand.defs())
		assertTrue(game.zoneOf(silver) is FaceDownZone)

		next.end()
		assertTrue(game.abilities.isEmpty(), "nothing will ever bring it back")
		assertTrue(game.zoneOf(silver) is FaceDownZone, "still set aside")
		assertTrue(silver in game.cardsOf(alice), "and still Alice's")
	}

	// ---- A cost change this turn and next (Bridge Troll, without its token) ----

	@Test
	fun `a cost change can come back next turn, on Alice's turns but not on Bob's in between`() {
		play(Troll)
		assertEquals(3, game.costOf(Smithy).coins)
		assertEquals(2, turn.buys)

		runBlocking { turn.cleanUp() }
		game.beginTurn(bob)
		assertEquals(4, game.costOf(Smithy).coins, "not on Bob's turn")

		val next = runBlocking { game.beginTurn(alice).also { it.startOfTurn() } }
		assertEquals(3, game.costOf(Smithy).coins, "again on Alice's next turn")
		assertEquals(2, next.buys)
		assertEquals(listOf<CardDef>(Troll), alice.inPlay.defs(), "it stayed in play until then")

		next.end()
		game.beginTurn(bob)
		assertEquals(4, game.costOf(Smithy).coins, "and then it's over")
	}

	@Test
	fun `a Troll moved out of play still makes things cheaper this turn, but not next`() {
		val troll = game.put(alice.hand, Troll).single()
		runBlocking { turn.play(troll) }
		game.move(troll, alice.hand)
		assertEquals(3, game.costOf(Smithy).coins, "this turn's change came from playing it")

		nextTurn()
		assertEquals(4, game.costOf(Smithy).coins)
	}

	@Test
	fun `only Haven's owner sees which card was set aside`() {
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		play(Haven)
		fun seenBy(viewer: Player?) = game.log.map(Sight(viewer?.id)::see)
		assertTrue(seenBy(alice).any { it is GameEvent.Moved && it.reason == MoveReason.SET_ASIDE && it.card.def == Gold })
		for (others in listOf(seenBy(bob), seenBy(null))) {
			assertTrue(others.any { it is GameEvent.UnseenMove && it.reason == MoveReason.SET_ASIDE })
			assertTrue(others.none { it is GameEvent.Moved && it.reason == MoveReason.SET_ASIDE })
		}
	}
}

/**
 * Like Bridge Troll (Adventures, current version) without its −$1 token, which the engine doesn't
 * have yet: on this turn and your next turn, cards cost $1 less; now and at the start of your next
 * turn, +1 Buy. The cost change is a this-turn ability set up twice, once now and once by the
 * later ability. So it doesn't apply on other players' turns in between, and if the play loses
 * track of the card, only the first happens. *Bridge Troll.*
 */
private object Troll : CardDef("Troll", 5, CardType.DURATION), Action {
	override suspend fun Play.effect() {
		plusBuys(1)
		thisTurn { reduceCosts(1) }
		atStartOfNextTurn {
			plusBuys(1)
			thisTurn { reduceCosts(1) }
		}
	}
}

class HavenBotTest {
	private val game = Game(listOf(Seat("Bot", HeuristicBot()), Seat("Other", HeuristicBot())), kingdom = listOf(Smithy, Haven), random = Random(0))
	private val bot = game.players[0]

	/** What the bot sets aside from [hand] with one Action left to play. */
	private fun setsAside(vararg hand: CardDef): CardDef = runBlocking {
		game.beginTurn(bot)
		for (card in bot.hand) game.trash(card)
		val options = game.put(bot.hand, *hand)
		HeuristicBot().chooseCards(game, bot, CardChoice("Set aside", Purpose.SET_ASIDE, options, 1, 1)).chosen().single().def
	}

	@Test
	fun `the bot sets aside an Action it can't play this turn`() {
		assertEquals(Smithy, setsAside(Smithy, Smithy, Gold, Estate))
	}

	@Test
	fun `otherwise a card that's no use now, rather than money`() {
		assertEquals(Estate, setsAside(Smithy, Gold, Estate, Copper))
		assertEquals(Copper, setsAside(Gold, Copper))
	}
}
