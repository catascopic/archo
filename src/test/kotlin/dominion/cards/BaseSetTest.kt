package dominion.cards

import dominion.bots.HeuristicBot
import dominion.game.Action
import dominion.game.Bonus
import dominion.game.CardDef
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Seat
import dominion.game.CardTest
import dominion.game.Play
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Each test sets up a three-player game with empty zones, scripts every decision, and plays one
 * card on Alice's turn.
 */
class BaseSetTest : CardTest() {

	@Test
	fun `Village draws a card and gives two actions`() {
		game.put(alice.deck, Copper)
		play(Village)
		assertEquals(listOf(Copper), alice.hand.defs())
		assertEquals(3, turn.actions)
	}

	@Test
	fun `Throne Room plays Smithy twice`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Smithy)
		alice.script.pick(Smithy)

		play(ThroneRoom)

		assertEquals(6, alice.hand.size)
		assertEquals(listOf(ThroneRoom, Smithy), alice.inPlay.defs())
	}

	@Test
	fun `Throne Room on Feast trashes it once but gains twice`() {
		game.put(alice.hand, Feast)
		alice.script.pick(Feast)  // Throne Room's choice
		alice.script.pick(Duchy)  // first gain
		alice.script.pick(Duchy)  // second gain: Feast can't trash itself again, but still gains

		play(ThroneRoom)

		assertEquals(listOf(Feast), game.trash.defs())
		assertEquals(listOf(Duchy, Duchy), alice.discard.defs())
	}

	@Test
	fun `Cellar's draw is +Cards, so a change to +Cards changes it`() {
		play(NoCards)
		game.put(alice.deck, Silver)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)

		play(Cellar)

		assertEquals(emptyList(), alice.hand.defs(), "+1 Card per card discarded, and +Cards give nothing")
	}

	@Test
	fun `Cellar discards and draws the same number`() {
		game.put(alice.deck, Silver, Silver)
		game.put(alice.hand, Estate, Estate, Copper)
		alice.script.pick(Estate, Estate)

		play(Cellar)

		assertEquals(setOf(Copper, Silver), alice.hand.defs().toSet())
		assertEquals(3, alice.hand.size)
		assertEquals(listOf(Estate, Estate), alice.discard.defs())
		assertEquals(2, turn.actions)
	}

	@Test
	fun `Chapel trashes up to four cards`() {
		game.put(alice.hand, Copper, Copper, Copper, Estate, Estate)
		alice.script.pick(Estate, Estate, Copper, Copper)

		play(Chapel)

		assertEquals(4, game.trash.size)
		assertEquals(listOf(Copper), alice.hand.defs())
	}

	@Test
	fun `Militia makes others discard down to 3 unless they reveal Moat`() {
		game.put(bob.hand, Moat, Copper, Copper, Copper, Copper)
		game.put(carol.hand, Copper, Copper, Copper, Copper, Copper)
		bob.script.pick(Moat)            // reveal Moat
		carol.script.pick(Copper, Copper)

		play(Militia)

		assertEquals(5, bob.hand.size)
		assertEquals(3, carol.hand.size)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `a player can choose not to reveal Moat`() {
		game.put(bob.hand, Moat, Copper, Copper, Copper, Copper)
		bob.script.pickNothing()         // don't reveal Moat
		bob.script.pick(Copper, Copper)

		play(Militia)

		assertEquals(listOf(Moat, Copper, Copper), bob.hand.defs())
	}

	@Test
	fun `Witch gives each other player a Curse`() {
		game.put(alice.deck, Copper, Copper)

		play(Witch)

		assertEquals(2, alice.hand.size)
		assertEquals(listOf(Curse), bob.discard.defs())
		assertEquals(listOf(Curse), carol.discard.defs())
		assertEquals(18, game.supply.pileNamed("Curse")!!.size)
	}

	@Test
	fun `Bureaucrat tops a Silver and makes others top a Victory card`() {
		game.put(bob.hand, Estate, Copper)
		game.put(carol.hand, Copper, Copper)
		bob.script.pick(Estate)

		play(Bureaucrat)

		assertEquals(Silver, alice.deck.top?.def)
		assertEquals(Estate, bob.deck.top?.def)
		assertTrue(game.log.any { it is GameEvent.Revealed && it.player == carol.id && it.wholeHand && it.cards.size == 2 })
	}

	@Test
	fun `Bandit trashes a revealed non-Copper Treasure and discards the rest`() {
		game.put(bob.deck, Copper, Silver)   // Silver on top
		game.put(carol.deck, Copper, Estate)
		bob.script.pick(Silver)

		play(Bandit)

		assertEquals(listOf(Gold), alice.discard.defs())
		assertEquals(listOf(Silver), game.trash.defs())
		assertEquals(listOf(Copper), bob.discard.defs())
		assertEquals(setOf(Copper, Estate), carol.discard.defs().toSet())
	}

	@Test
	fun `Merchant gives +$1 for the first Silver only`() {
		game.put(alice.deck, Copper)
		val (silver1, silver2) = game.put(alice.hand, Silver, Silver)

		play(Merchant)
		runBlocking {
			turn.play(silver1)
			turn.play(silver2)
		}

		assertEquals(5, turn.coins)
	}

	@Test
	fun `Throne Room on Merchant gives +$2 for the first Silver`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Merchant)
		val silver = game.put(alice.hand, Silver).single()
		alice.script.pick(Merchant)

		play(ThroneRoom)
		runBlocking { turn.play(silver) }

		assertEquals(4, turn.coins)
	}

	@Test
	fun `two Merchants give +$2 for the first Silver, without asking which goes first`() {
		game.put(alice.deck, Copper, Copper)
		val silver = game.put(alice.hand, Silver).single()
		play(Merchant)
		play(Merchant)
		runBlocking { turn.play(silver) }
		assertEquals(2 + 1 + 1, turn.coins)
	}

	@Test
	fun `a Merchant played after the first Silver gives nothing`() {
		game.put(alice.deck, Copper)
		val (silver1, silver2) = game.put(alice.hand, Silver, Silver)
		runBlocking { turn.play(silver1) }
		play(Merchant)
		runBlocking { turn.play(silver2) }
		assertEquals(4, turn.coins)
	}

	@Test
	fun `Merchant's ability ends with the turn`() = runBlocking {
		game.put(alice.deck, Copper)
		play(Merchant)
		turn.cleanUp()
		val next = game.beginTurn(alice)
		next.play(game.put(alice.hand, Silver).single())
		assertEquals(2, next.coins)
	}

	@Test
	fun `Remodel trashes a card and gains one costing up to $2 more`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		alice.script.pick(Silver)

		play(Remodel)

		assertEquals(listOf(Estate), game.trash.defs())
		assertEquals(listOf(Silver), alice.discard.defs())
	}

	@Test
	fun `Mine upgrades a Treasure into the hand`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		alice.script.pick(Silver)

		play(Mine)

		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(listOf(Copper), game.trash.defs())
	}

	@Test
	fun `Moneylender trashes a Copper for +$3`() {
		game.put(alice.hand, Copper, Estate)
		alice.script.pick(Copper)

		play(Moneylender)

		assertEquals(3, turn.coins)
		assertEquals(listOf(Estate), alice.hand.defs())
	}

	@Test
	fun `Library draws to 7, setting aside Actions the player skips`() {
		game.put(alice.deck, Gold, Silver, Silver, Village) // Village on top
		game.put(alice.hand, Copper, Copper, Copper, Copper)
		alice.script.yes() // set Village aside

		play(Library)

		assertEquals(7, alice.hand.size)
		assertEquals(listOf(Village), alice.discard.defs())
		assertTrue(alice.deck.isEmpty())
	}

	@Test
	fun `Sentry trashes, discards, and puts the rest back in a chosen order`() {
		game.put(alice.deck, Estate, Silver, Gold, Copper) // Copper on top, drawn first
		alice.script.pickNothing()        // trash
		alice.script.pickNothing()        // discard
		alice.script.order(Silver, Gold)  // Silver ends up on top

		play(Sentry)

		assertEquals(listOf(Estate, Gold, Silver), alice.deck.defs())
	}

	@Test
	fun `cards put back that are all the same card aren't asked about, since there's no order to choose`() {
		game.put(alice.deck, Estate, Copper, Copper, Copper) // the top 2 Coppers go back
		alice.script.pickNothing() // trash
		alice.script.pickNothing() // discard
		play(Sentry) // no `order` scripted: asking would fail the test

		assertEquals(listOf(Estate, Copper, Copper), alice.deck.defs())
	}

	@Test
	fun `cards put back in an order are one move of that many, the last put down on top`() {
		game.put(alice.deck, Estate, Silver, Gold, Copper)
		alice.script.pickNothing()
		alice.script.pickNothing()
		alice.script.order(Silver, Gold) // Silver ends up on top
		val start = game.log.size
		play(Sentry)
		val puts = game.log.drop(start).filterIsInstance<GameEvent.Moved>().filter { it.reason == MoveReason.PUT && it.to === alice.deck }
		assertEquals(listOf(2, 2), puts.map { it.together })
		assertEquals(listOf<CardDef>(Gold, Silver), puts.map { it.card.def }, "Gold put down first, so it's deepest")
	}

	@Test
	fun `cards trashed or discarded together are one move of that many`() {
		game.put(alice.deck, Estate, Silver, Gold, Copper)
		alice.script.pick(Silver, Gold) // trash both: nothing is left to discard, so that isn't asked
		val start = game.log.size
		play(Sentry)
		val moves = game.log.drop(start).filterIsInstance<GameEvent.Moved>().filter { it.reason == MoveReason.TRASH }
		assertEquals(listOf(2, 2), moves.map { it.together })
	}

	@Test
	fun `Sentry can trash one card and discard the other`() {
		game.put(alice.deck, Silver, Estate, Curse, Copper)
		alice.script.pick(Curse)
		alice.script.pick(Estate)

		play(Sentry)

		assertEquals(listOf(Curse), game.trash.defs())
		assertEquals(listOf(Estate), alice.discard.defs())
		assertEquals(listOf(Silver), alice.deck.defs())
	}

	@Test
	fun `Vassal plays the Action it discards`() {
		game.put(alice.deck, Copper, Village)
		alice.script.yes()

		play(Vassal)

		assertEquals(listOf(Vassal, Village), alice.inPlay.defs())
		assertEquals(listOf(Copper), alice.hand.defs())
		assertEquals(2, turn.coins)
		assertEquals(3, turn.actions)
	}

	@Test
	fun `Artisan gains to hand and tops a card`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Duchy)
		alice.script.pick(Copper)

		play(Artisan)

		assertEquals(listOf(Duchy), alice.hand.defs())
		assertEquals(Copper, alice.deck.top?.def)
	}

	@Test
	fun `Harbinger puts a card from the discard pile onto the deck`() {
		game.put(alice.deck, Copper)
		game.put(alice.discard, Gold, Estate)
		alice.script.pick(Gold)

		play(Harbinger)

		assertEquals(Gold, alice.deck.top?.def)
	}

	@Test
	fun `Council Room draws 4 and each other player draws 1`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(bob.deck, Estate)
		game.put(carol.deck, Estate)

		play(CouncilRoom)

		assertEquals(4, alice.hand.size)
		assertEquals(1, bob.hand.size)
		assertEquals(1, carol.hand.size)
		assertEquals(2, turn.buys)
	}

	@Test
	fun `Gardens is worth 1 VP per 10 cards`() {
		game.put(alice.deck, Gardens)
		repeat(19) { game.put(alice.discard, Copper) }

		assertEquals(2, game.score(alice))
	}
}

class BotGameTest {
	@Test
	fun `bots can play whole games with every base set card`() = runBlocking<Unit> {
		for (seed in 1..20) {
			val kingdom = BASE_SET.shuffled(Random(seed)).take(10)
			val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot()), Seat("C", HeuristicBot())), kingdom, Random(seed))
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
		}
	}
}

/**
 * Test only: +Cards give nothing for the rest of the turn, standing in for Way of the Chameleon,
 * which turns them into +$.
 */
private object NoCards : CardDef("No Cards", 0), Action {
	override suspend fun Play.effect() {
		thisTurn { changeBonuses(about = "+Cards give nothing") { bonus, amount -> if (bonus == Bonus.CARDS) 0 else amount } }
	}
}
