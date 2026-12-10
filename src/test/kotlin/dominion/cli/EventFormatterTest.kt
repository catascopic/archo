package dominion.cli

import dominion.cards.Cellar
import dominion.cards.Chancellor
import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Festival
import dominion.cards.Gold
import dominion.cards.Pawn
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.Village
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.put
import dominion.game.script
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
		return collapseRepeats(joinBonuses(lines))
	}

	/**
	 * Records the start of Alice's turn, as a game played from the start would: a test's turn
	 * starts with no event, and the log leaves out draws before the first turn (the first hands).
	 */
	private fun turnStarts() = game.record(GameEvent.TurnStarted(alice.id, turnNumber = 1))

	@Test
	fun `a draw names the cards for the one drawing, and counts them for the others`() {
		turnStarts()
		game.put(alice.deck, Gold, Silver, Copper) // Copper on top
		val start = game.events.size
		play(Smithy)
		assertEquals(listOf("  You play Smithy", "  You draw Copper, Silver, Gold"), logFor(alice, start))
		assertEquals(listOf("  Alice plays Smithy", "  Alice draws 3 cards"), logFor(bob, start))
	}

	@Test
	fun `a card's bonuses are one line, and a Treasure's $ goes without saying`() {
		turnStarts()
		val start = game.events.size
		play(Festival)
		play(Copper)
		assertEquals(listOf("  Alice plays Festival", "  Alice gets +2 Actions, +1 Buy, +\$2", "  Alice plays Copper"), logFor(bob, start))
		assertEquals("  You get +2 Actions, +1 Buy, +\$2", logFor(alice, start)[1])
	}

	@Test
	fun `the turn's player's discards are logged, but not Clean-up's discards or the next hand`() {
		turnStarts()
		game.put(alice.hand, Estate, Estate)
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper, Copper, Copper)
		alice.script.pick(Estate, Estate)
		val start = game.events.size
		play(Cellar)
		assertEquals(
			listOf("  Alice plays Cellar", "  Alice gets +1 Action", "  Alice discards a card x2", "  Alice draws 2 cards"),
			logFor(bob, start),
		)
		assertEquals(listOf("  You discard Estate x2", "  You draw Copper, Copper"), logFor(alice, start).drop(2))

		val cleanUp = game.events.size
		runBlocking { turn.cleanUp() }
		assertEquals(emptyList(), logFor(alice, cleanUp))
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
	fun `a choice from a card's options is in everyone's log`() {
		game.put(alice.deck, Copper)
		alice.script.options("+\$1", "+1 Card")
		val start = game.events.size
		play(Pawn)
		// In the order the card lists them, which is the order they happen in.
		assertEquals(listOf("  You choose: +1 Card and +\$1"), logFor(alice, start).filter { "choose" in it })
		assertEquals(listOf("  Alice chooses: +1 Card and +\$1"), logFor(bob, start).filter { "choose" in it })
	}

	@Test
	fun `a plain yes or no isn't logged as a choice`() {
		game.put(alice.deck, Copper)
		alice.script.option("No")
		val start = game.events.size
		play(Chancellor)
		assertEquals(emptyList(), logFor(bob, start).filter { "choose" in it })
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
	fun `cards looked at are named for the one looking, and counted for the others`() {
		// Catacombs.
		game.put(alice.deck, Gold, Silver, Copper) // Copper on top
		val start = game.events.size
		PlayerScope(game, alice).lookAtFromDeck(3)
		assertEquals(listOf("  You look at Copper, Silver, Gold"), logFor(alice, start))
		assertEquals(listOf("  Alice looks at the top 3 cards of their deck"), logFor(bob, start))
		assertEquals(listOf("  Alice looks at the top 3 cards of their deck"), logFor(null, start))
	}

	@Test
	fun `a look that runs out of deck shuffles first, and still names every card after`() {
		game.put(alice.deck, Copper)
		game.put(alice.discard, Gold)
		val start = game.events.size
		PlayerScope(game, alice).lookAtFromDeck(2)
		assertEquals(listOf("  You shuffle", "  You look at Copper, Gold"), logFor(alice, start))
		assertEquals(listOf("  Alice shuffles", "  Alice looks at the top 2 cards of their deck"), logFor(bob, start))
	}

	@Test
	fun `one card looked at is the top card`() {
		// Crystal Ball.
		game.put(alice.deck, Gold)
		val start = game.events.size
		PlayerScope(game, alice).lookAtTopOfDeck()
		assertEquals(listOf("  You look at Gold"), logFor(alice, start))
		assertEquals(listOf("  Alice looks at the top card of their deck"), logFor(bob, start))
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
