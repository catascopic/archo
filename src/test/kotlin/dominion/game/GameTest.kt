package dominion.game

import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Province
import dominion.cards.Silver
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private fun emptyGame() = scriptedGame()

private fun seats(vararg names: String) = names.map { Seat(it, ScriptedDecider()) }

class SetupTest {
	@Test
	fun `each player starts with 7 Coppers and 3 Estates, 5 of them in hand`() {
		val game = Game(seats("Alice", "Bob", "Carol"), kingdom = emptyList(), random = Random(1))
		for (player in game.players) {
			assertEquals(5, player.hand.size)
			assertEquals(5, player.deck.size)
			val all = player.hand.defs() + player.deck.defs()
			assertEquals(7, all.count { it == Copper })
			assertEquals(3, all.count { it == Estate })
		}
	}

	@Test
	fun `Supply pile sizes follow the rules for 2 players`() {
		val supply = emptyGame().supply
		val sizes = supply.piles.associate { it.name to it.size }
		assertEquals(46, sizes["Copper"])
		assertEquals(40, sizes["Silver"])
		assertEquals(30, sizes["Gold"])
		assertEquals(8, sizes["Estate"])
		assertEquals(8, sizes["Duchy"])
		assertEquals(8, sizes["Province"])
		assertEquals(10, sizes["Curse"])
	}

	@Test
	fun `Provinces and Curses scale with player count`() {
		val game = Game(seats("P1", "P2", "P3", "P4"), kingdom = emptyList())
		assertEquals(12, game.supply.pileNamed("Province")!!.size)
		assertEquals(12, game.supply.pileNamed("Duchy")!!.size)
		assertEquals(30, game.supply.pileNamed("Curse")!!.size)
	}
}

class DrawTest {
	@Test
	fun `draws from the top of the deck`() {
		val game = emptyGame()
		val alice = game.players[0]
		game.createCard(Copper, alice.deck)
		val top = game.createCard(Gold, alice.deck)

		assertEquals(listOf(top), runBlocking { game.draw(alice) })
		assertEquals(listOf(Copper), alice.deck.defs())
	}

	@Test
	fun `shuffles the discard pile only when the deck runs out mid-draw`() {
		val game = emptyGame()
		val alice = game.players[0]
		game.createCard(Gold, alice.deck)
		game.createCard(Silver, alice.discard)
		game.createCard(Silver, alice.discard)

		val drawn = runBlocking { game.draw(alice, 2) }

		assertEquals(setOf(Gold, Silver), drawn.map { it.def }.toSet())
		assertEquals(listOf(Silver), alice.deck.defs())
		assertTrue(alice.discard.isEmpty())
		assertEquals(1, game.log.count { it is GameEvent.Shuffled })
	}

	@Test
	fun `does not shuffle when the deck has enough cards`() {
		val game = emptyGame()
		val alice = game.players[0]
		repeat(2) { game.createCard(Copper, alice.deck) }
		game.createCard(Silver, alice.discard)

		runBlocking { game.draw(alice, 2) }

		assertEquals(listOf(Silver), alice.discard.defs())
		assertTrue(game.log.none { it is GameEvent.Shuffled })
	}

	@Test
	fun `stops early when deck and discard pile are both empty`() {
		val game = emptyGame()
		val alice = game.players[0]
		game.createCard(Copper, alice.deck)

		assertEquals(1, runBlocking { game.draw(alice, 3) }.size)
	}
}

class GainTest {
	@Test
	fun `gains the top card of the pile to the discard pile`() {
		val game = emptyGame()
		val alice = game.players[0]
		val pile = game.supply.pileNamed("Silver")!!

		val gained = game.gain(alice, Silver)!!

		assertEquals(39, pile.size)
		assertSame(alice.discard, game.zoneOf(gained))
		assertEquals(GameEvent.Moved(gained, pile, alice.discard, MoveReason.GAIN), game.log.last())
	}

	@Test
	fun `can gain onto the deck`() {
		val game = emptyGame()
		val alice = game.players[0]

		val gained = game.gain(alice, Gold, to = alice.deck)!!

		assertSame(gained, alice.deck.top)
	}

	@Test
	fun `gaining from an empty pile gains nothing`() {
		val game = emptyGame()
		val alice = game.players[0]
		repeat(10) { game.gain(alice, Curse) }

		assertNull(game.gain(alice, Curse))
		assertEquals(10, alice.discard.size)
	}
}

class OwnershipTest {
	@Test
	fun `discarding goes to the discard pile of whoever has the card`() {
		val game = emptyGame()
		val bob = game.players[1]
		val card = game.createCard(Province, bob.hand)

		game.discard(card)

		assertSame(bob.discard, game.zoneOf(card))
	}

	@Test
	fun `owner follows the card when it changes hands`() {
		val game = emptyGame()
		val (alice, bob) = game.players
		val card = game.createCard(Duchy, alice.hand)

		game.move(card, bob.hand) // e.g. Masquerade

		assertSame(bob, game.ownerOf(card))
	}
}

/** The Stop-Moving rule: an effect can't move a card once the game has lost track of it. */
class TrackingTest {
	@Test
	fun `a card that already moved cannot be moved again by an old handle`() {
		// Throne Room on Feast: the second "trash this" must do nothing. (No Feast yet, so any
		// card in play stands in for it.)
		val game = emptyGame()
		val alice = game.players[0]
		val played = game.track(game.createCard(Gold, alice.inPlay))

		assertTrue(game.trash(played))
		assertFalse(game.trash(played))
		assertFalse(game.move(played, alice.hand))
		assertSame(game.trash, game.zoneOf(played.card))
		assertEquals(1, game.trash.size)
	}

	@Test
	fun `moving a card away and back still loses track of it`() {
		val game = emptyGame()
		val alice = game.players[0]
		val card = game.createCard(Silver, alice.hand)
		val handle = game.track(card)

		game.move(card, alice.inPlay)
		game.move(card, alice.hand)

		assertFalse(game.isTrackable(handle))
	}

	@Test
	fun `covering the top card of a deck loses track of it`() {
		val game = emptyGame()
		val alice = game.players[0]
		val silver = game.createCard(Silver, alice.hand)
		game.move(silver, alice.deck)
		val handle = game.track(silver)

		game.gain(alice, Gold, to = alice.deck)

		assertFalse(game.move(handle, alice.hand))
		assertSame(alice.deck, game.zoneOf(silver))
	}

	@Test
	fun `putting a card on the bottom of a deck does not cover the top`() {
		val game = emptyGame()
		val alice = game.players[0]
		val handle = game.track(game.createCard(Silver, alice.deck))

		game.gain(alice, Gold, to = alice.deck.onBottom)

		assertTrue(game.isTrackable(handle))
	}

	@Test
	fun `covering a card in a discard pile does not lose track of it`() {
		// Since the 2019 rules, a covered card in a discard pile can still be moved.
		val game = emptyGame()
		val alice = game.players[0]
		val silver = game.gain(alice, Silver)!!
		val handle = game.track(silver)

		game.gain(alice, Gold)

		assertTrue(game.move(handle, alice.deck))
		assertSame(silver, alice.deck.top)
	}

	@Test
	fun `shuffling loses track of the shuffled cards`() {
		val game = emptyGame()
		val alice = game.players[0]
		val silver = game.createCard(Silver, alice.discard)
		game.createCard(Copper, alice.discard)
		val handle = game.track(silver)

		runBlocking { game.draw(alice) } // deck is empty, so this shuffles the discard pile into it

		assertFalse(game.isTrackable(handle))
	}

	@Test
	fun `identical cards are still told apart`() {
		// The fungibility failure from the old design: with an older Silver in the discard pile,
		// "move that Silver" must not grab the wrong one.
		val game = emptyGame()
		val alice = game.players[0]
		val oldSilver = game.gain(alice, Silver)!!
		val newSilver = game.track(game.gain(alice, Silver)!!)

		game.move(newSilver, alice.deck) // e.g. Tiara puts it onto the deck
		val movedAgain = game.trash(newSilver) // e.g. Watchtower then tries to trash it

		assertFalse(movedAgain)
		assertSame(alice.discard, game.zoneOf(oldSilver))
		assertTrue(game.trash.isEmpty())
	}
}

class ZoneTest {
	@Test
	fun `a zone can be asked for a card by name`() {
		val game = emptyGame()
		val alice = game.players[0]
		val silver = game.put(alice.inPlay, Silver).single()
		assertTrue(Silver in alice.inPlay)
		assertFalse(Gold in alice.inPlay)
		assertSame(silver, alice.inPlay.find(Silver))
		assertNull(alice.inPlay.find(Gold))
	}

	@Test
	fun `a zone says how it reads to a player, whether it's theirs, someone else's, or no one's`() {
		val game = emptyGame()
		val (alice, bob) = game.players
		assertEquals("your hand", alice.hand.describe(game, alice.id))
		assertEquals("${bob.name}'s Tavern mat", bob.tavernMat.describe(game, alice.id))
		assertEquals("the trash", game.trash.describe(game, alice.id))
		assertEquals("the Supply", game.supply.piles.first().describe(game, alice.id))
		assertEquals("play", alice.inPlay.describe(game, alice.id), "not \"your in play\"")
		assertEquals("their deck", bob.deck.describe("their"), "the log's form, after a subject")
	}
}
