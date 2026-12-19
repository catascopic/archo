package dominion.game

import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Haven
import dominion.cards.Silver
import dominion.cards.Village
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * Which moved cards each player sees ([Sight]), by Rules § "Open information to all players" and
 * "… to you only", and "Discarding cards". Alice acts; Bob and Carol watch, and so does someone
 * with no seat (`null`).
 */
class SightTest : CardTest(players = 3) {
	private val you = PlayerScope(game, alice)

	/** For each card moved since event [start], the card [viewer] saw, or null if they didn't see which. */
	private fun seenBy(viewer: Player?, start: Int): List<CardDef?> {
		val sight = Sight(viewer?.id)
		return game.log.map(sight::see).drop(start)
			.filterIsInstance<GameEvent.CardMove>()
			.map { (it as? GameEvent.Moved)?.card?.def }
	}

	/** Runs [action], then checks which of its moves each viewer saw. */
	private fun moves(action: suspend () -> Unit, alice: List<CardDef?>, others: List<CardDef?>) {
		val start = game.log.size
		runBlocking { action() }
		assertEquals(alice, seenBy(this.alice, start), "Alice")
		for (viewer in listOf(bob, carol, null)) assertEquals(others, seenBy(viewer, start), "${viewer ?: "someone watching"}")
	}

	@Test
	fun `a drawn card is seen only by the player drawing it`() {
		game.put(alice.deck, Gold)
		moves({ you.draw(1) }, alice = listOf(Gold), others = listOf(null))
	}

	@Test
	fun `a gained card is seen by everyone`() {
		moves({ you.gain(Silver) }, alice = listOf(Silver), others = listOf(Silver))
	}

	@Test
	fun `a card discarded alone is seen by everyone`() {
		val copper = game.put(alice.hand, Copper).single()
		moves({ you.discard(copper) }, alice = listOf(Copper), others = listOf(Copper))
	}

	@Test
	fun `of cards discarded at once, others see only the last, which lands on top of the discard pile`() {
		val cards = game.put(alice.hand, Copper, Estate)
		moves({ you.discardAll(cards) }, alice = listOf(Copper, Estate), others = listOf(null, Estate))
	}

	@Test
	@OptIn(BypassesTriggers::class)
	fun `a card of a group not said to be the last is seen only by its owner`() {
		val (copper, estate) = game.put(alice.hand, Copper, Estate)
		// As a caller that says how many go together but forgets which is last: none is shown.
		moves({ game.discard(game.track(copper), together = 2); game.discard(game.track(estate), together = 2) }, alice = listOf(Copper, Estate), others = listOf(null, null))
	}

	@Test
	fun `a second group discarded at once is counted from its own start`() {
		val first = game.put(alice.hand, Copper, Estate)
		val second = game.put(alice.hand, Silver, Gold, Copper)
		moves({ you.discardAll(first); you.discardAll(second) }, alice = listOf(Copper, Estate, Silver, Gold, Copper), others = listOf(null, Estate, null, null, Copper))
	}

	@Test
	fun `cards discarded from play are seen by everyone, however many`() {
		val cards = game.put(alice.inPlay, Copper, Silver)
		moves({ you.discardAll(cards) }, alice = listOf(Copper, Silver), others = listOf(Copper, Silver))
	}

	@Test
	fun `a gained card put from the discard pile onto the deck is seen by everyone`() {
		// Watchtower, Royal Seal: it was on top of the discard pile, where everyone saw it.
		moves({ you.gain(Silver)?.let { you.putOnDeck(it.card) } }, alice = listOf(Silver, Silver), others = listOf(Silver, Silver))
	}

	@Test
	fun `a card taken from under the top of the discard pile is seen only if it goes somewhere open`() {
		val (copper, _) = game.put(alice.discard, Copper, Estate)
		moves({ you.putOnDeck(copper) }, alice = listOf(null), others = listOf(null))
	}

	@Test
	fun `a card put from the hand onto the deck is seen only by its owner`() {
		val gold = game.put(alice.hand, Gold).single()
		moves({ you.putOnDeck(gold) }, alice = listOf(Gold), others = listOf(null))
	}

	@Test
	fun `a whole deck put into the discard pile is seen by nobody`() {
		// Chancellor: not even its owner looks through it.
		game.put(alice.deck, Copper, Gold)
		moves({ you.putDeckIntoDiscardPile() }, alice = listOf(null, null), others = listOf(null, null))
	}

	@Test
	fun `revealed cards are seen by everyone, looked-at ones only by the player looking`() {
		game.put(alice.deck, Copper, Silver, Gold)
		moves({ you.revealFromDeck(1) }, alice = listOf(Gold), others = listOf(Gold))
		moves({ you.lookAtFromDeck(1) }, alice = listOf(Silver), others = listOf(null))
		moves({ you.lookAtBottomOfDeck() }, alice = listOf(Copper), others = listOf(null))
	}

	@Test
	fun `a card set aside is seen by everyone, unless face down`() {
		// Library's set-aside cards are face up; Haven's is face down.
		val (village, gold) = game.put(alice.hand, Village, Gold)
		moves({ game.move(village, you.newSetAsideZone(), reason = MoveReason.SET_ASIDE) }, alice = listOf(Village), others = listOf(Village))
		moves({ you.setAsideFaceDown(gold, by = Haven) }, alice = listOf(Gold), others = listOf(null))
	}

	@Test
	fun `a passed card is seen only by the two players`() {
		val gold = game.put(alice.hand, Gold).single()
		val start = game.log.size
		game.move(gold, bob.hand, reason = MoveReason.PASS)
		assertEquals(listOf<CardDef?>(Gold), seenBy(alice, start))
		assertEquals(listOf<CardDef?>(Gold), seenBy(bob, start))
		assertEquals(listOf<CardDef?>(null), seenBy(carol, start))
		assertEquals(listOf<CardDef?>(null), seenBy(null, start))
	}

	@Test
	fun `during a turn someone else controls, the controller sees what the player sees`() {
		// Possession: Alice controls Bob's turn, and sees his draws. Carol doesn't, and once the
		// next turn starts, neither does Alice.
		val (first, second) = game.put(bob.deck, Gold, Silver)
		val draw = { card: Card -> GameEvent.Moved(card, bob.deck, bob.hand, MoveReason.DRAW) }
		val alices = Sight(alice.id)
		val carols = Sight(carol.id)
		for (sight in listOf(alices, carols)) sight.see(GameEvent.TurnStarted(bob.id, 2, extra = true, controlledBy = alice.id))
		assertIs<GameEvent.Moved>(alices.see(draw(first)))
		assertIs<GameEvent.UnseenMove>(carols.see(draw(first)))
		alices.see(GameEvent.TurnStarted(carol.id, 3))
		assertIs<GameEvent.UnseenMove>(alices.see(draw(second)))
	}
}
