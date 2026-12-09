package dominion.cli

import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Silver
import dominion.cards.Village
import dominion.game.CardTest
import dominion.game.MoveReason
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.put
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How the log words what each player saw: a card they didn't see is "a card". Which cards each
 * player sees is [dominion.game.Sight]'s, tested in `SightTest`; this is the wording.
 */
class EventFormatterTest : CardTest(players = 3) {
	/**
	 * The log as [viewer] reads it, from event [start] on. The formatter is given every event,
	 * since it remembers what came before; only the lines from [start] on are kept.
	 */
	private fun logFor(viewer: Player?, start: Int): List<String> {
		val formatter = EventFormatter(game, viewer?.id)
		// `withIndex()` pairs each event with its index, and `(i, event)` takes each pair apart.
		val lines = game.events.withIndex().mapNotNull { (i, event) -> formatter.describe(event)?.takeIf { i >= start } }
		return collapseRepeats(lines)
	}

	@Test
	fun `cards discarded at once are counted for others, named for their owner`() = runBlocking {
		val start = game.events.size
		PlayerScope(game, bob).discardAll(game.put(bob.hand, Copper, Estate))
		assertEquals(listOf("  Bob discards a card x2"), logFor(alice, start))
		assertEquals(listOf("  You discard Copper", "  You discard Estate"), logFor(bob, start))
	}

	@Test
	fun `a card discarded alone is named for everyone`() = runBlocking {
		val start = game.events.size
		PlayerScope(game, bob).discard(game.put(bob.hand, Copper).single())
		assertEquals(listOf("  Bob discards Copper"), logFor(alice, start))
	}

	@Test
	fun `a passed card is named only for the two players`() {
		val start = game.events.size
		game.move(game.put(alice.hand, Gold).single(), bob.hand, reason = MoveReason.PASS)
		assertEquals(listOf("  You pass Gold to Bob"), logFor(alice, start))
		assertEquals(listOf("  Alice passes you Gold"), logFor(bob, start))
		assertEquals(listOf("  Alice passes a card to Bob"), logFor(carol, start))
		assertEquals(listOf("  Alice passes a card to Bob"), logFor(null, start))
	}

	@Test
	fun `a card set aside face up is named, one set aside face down isn't`() {
		val you = PlayerScope(game, alice)
		val (village, gold) = game.put(alice.hand, Village, Gold)
		val start = game.events.size
		game.move(village, you.newSetAsideZone(), reason = MoveReason.SET_ASIDE)
		you.setAsideFaceDown(gold, "set aside with Haven")
		assertEquals(listOf("  Alice sets aside Village", "  Alice sets aside a card"), logFor(bob, start))
		assertEquals(listOf("  You set aside Village", "  You set aside Gold"), logFor(alice, start))
	}

	@Test
	fun `a gained card put onto the deck is named for everyone`() = runBlocking {
		val you = PlayerScope(game, alice)
		val start = game.events.size
		you.gain(Silver)?.let { you.putOnDeck(it.card) }
		assertEquals(listOf("  Alice gains Silver", "  Alice puts Silver onto their deck"), logFor(bob, start))
	}

	@Test
	fun `the bottom card of a deck is named only for its owner, and where it goes for everyone`() {
		// Pearl Diver.
		val you = PlayerScope(game, alice)
		game.put(alice.deck, Gold, Copper)
		val start = game.events.size
		val gold = you.lookAtBottomOfDeck()!!
		you.putOnDeck(gold)
		assertEquals(listOf("  You look at the bottom card of your deck, Gold", "  You put it on top of your deck"), logFor(alice, start))
		assertEquals(listOf("  Alice looks at the bottom card of their deck", "  Alice puts it on top of their deck"), logFor(bob, start))
	}

	@Test
	fun `a whole deck put into the discard pile is one line`() {
		// Chancellor moves it card by card, each from the bottom, but nobody looks at any of them.
		game.put(alice.deck, Copper, Silver, Gold)
		val start = game.events.size
		PlayerScope(game, alice).putDeckIntoDiscardPile()
		assertEquals(listOf("  You put your deck (3 cards) into your discard pile"), logFor(alice, start))
	}
}
