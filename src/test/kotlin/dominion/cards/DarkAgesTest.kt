package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.chooseExtraPiles
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.Seat
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Dark Ages cards. Alice plays them on her turn; Bob is the other player. */
class DarkAgesTest : CardTest(
	players = 2,
	kingdom = DARK_AGES.take(9) + listOf(Village, Smithy, Mill),
) {
	// ---- Altar, Armory, Junk Dealer ----

	@Test
	fun `Altar gains a card even with nothing in hand to trash`() {
		alice.script.pick(Duchy)
		play(Altar)
		assertEquals(listOf(Duchy), alice.discard.defs())
	}

	@Test
	fun `Altar trashes first, then gains`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		alice.script.pick(Silver)
		play(Altar)
		assertEquals(listOf(Estate), game.trash.defs())
		assertEquals(listOf(Silver), alice.discard.defs())
	}

	@Test
	fun `Armory gains a card onto the deck`() {
		game.put(alice.deck, Copper)
		alice.script.pick(Silver)
		play(Armory)
		assertEquals(Silver, alice.deck.top?.def)
	}

	@Test
	fun `Junk Dealer draws before it trashes`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		val actions = turn.actions
		play(JunkDealer)
		assertEquals(actions + 1, turn.actions)
		assertEquals(1, turn.coins)
		assertEquals(listOf(Estate), game.trash.defs())
		assertEquals(listOf(Copper), alice.hand.defs())
	}

	@Test
	fun `Junk Dealer gives its bonuses with nothing to trash`() {
		play(JunkDealer)
		assertEquals(1, turn.coins)
		assertTrue(game.trash.isEmpty())
	}

	// ---- Count ----

	@Test
	fun `Count discards what it can, and the second choice still comes`() {
		game.put(alice.hand, Estate)
		alice.script.option("Discard 2 cards")
		alice.script.pick(Estate)
		alice.script.option("Gain a Duchy")
		play(Count)
		assertEquals(listOf(Estate, Duchy), alice.discard.defs())
	}

	@Test
	fun `Count puts a card onto the deck, then trashes the rest of the hand`() {
		game.put(alice.hand, Copper, Copper, Estate)
		alice.script.option("Put a card from your hand onto your deck")
		alice.script.pick(Estate)
		alice.script.option("Trash your hand")
		play(Count)
		assertEquals(Estate, alice.deck.top?.def)
		assertEquals(listOf(Copper, Copper), game.trash.defs())
		assertTrue(alice.hand.isEmpty())
	}

	@Test
	fun `Count gains a Copper, then gives +$3`() {
		alice.script.option("Gain a Copper")
		alice.script.option("+\$3")
		play(Count)
		assertEquals(listOf(Copper), alice.discard.defs())
		assertEquals(3, turn.coins)
	}

	// ---- Forager ----

	@Test
	fun `Forager counts differently named Treasures in the trash, the one it trashed included`() {
		game.put(game.trash, Copper, Copper, Silver, Curse, Estate)
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		val buys = turn.buys
		play(Forager)
		assertEquals(3, turn.coins, "Copper, Silver and Gold")
		assertEquals(buys + 1, turn.buys)
	}

	@Test
	fun `Forager with an empty hand still counts the trash`() {
		game.put(game.trash, Silver)
		play(Forager)
		assertEquals(1, turn.coins)
	}

	// ---- Ironmonger ----

	@Test
	fun `Ironmonger gives a bonus for each type of the revealed card, even discarded`() {
		game.put(alice.deck, Gold, Mill, Copper) // draws the Copper, reveals Mill (Action–Victory)
		alice.script.yes()
		val actions = turn.actions
		play(Ironmonger)
		assertEquals(listOf(Mill), alice.discard.defs())
		assertEquals(actions + 2, turn.actions)
		assertEquals(listOf(Copper, Gold), alice.hand.defs(), "Mill's +1 Card draws the Gold")
		assertEquals(0, turn.coins)
	}

	@Test
	fun `Ironmonger's +1 Card draws a Victory card that was put back`() {
		game.put(alice.deck, Estate, Copper)
		alice.script.no()
		play(Ironmonger)
		assertEquals(listOf(Copper, Estate), alice.hand.defs())
	}

	@Test
	fun `Ironmonger gives +$1 for a Treasure put back`() {
		game.put(alice.deck, Silver, Copper)
		alice.script.no()
		play(Ironmonger)
		assertEquals(1, turn.coins)
		assertEquals(Silver, alice.deck.top?.def)
	}

	// ---- Mystic ----

	@Test
	fun `Mystic takes the top card if it was named, and leaves it if not`() {
		game.put(alice.deck, Gold, Silver)
		alice.script.name(Silver)
		play(Mystic)
		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(2, turn.coins)
		alice.script.name(Silver)
		play(Mystic)
		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(Gold, alice.deck.top?.def)
	}

	// ---- Poor House ----

	@Test
	fun `Poor House loses $1 per Treasure in hand`() {
		game.put(alice.hand, Copper, Silver, Estate)
		play(PoorHouse)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Poor House can lose $ made before it, but not go below $0`() {
		play(PoorHouse)
		game.put(alice.hand, Copper, Copper, Copper, Copper, Copper, Copper, Copper, Copper, Copper)
		play(PoorHouse)
		assertEquals(0, turn.coins, "\$4 + \$4 - \$9")
	}

	// ---- Rebuild ----

	@Test
	fun `Rebuild skips the named card, discards the others, then trashes and upgrades`() {
		game.put(alice.deck, Silver, Duchy, Copper, Estate)
		alice.script.name(Estate)
		alice.script.pick(Province)
		play(Rebuild)
		assertEquals(listOf(Duchy), game.trash.defs())
		assertEquals(listOf(Estate, Copper, Province), alice.discard.defs())
		assertEquals(listOf(Silver), alice.deck.defs())
	}

	@Test
	fun `Rebuild finding no Victory card discards everything it revealed`() {
		game.put(alice.deck, Estate, Copper)
		alice.script.name(Estate)
		play(Rebuild)
		assertTrue(game.trash.isEmpty())
		assertEquals(setOf(Estate, Copper), alice.discard.defs().toSet())
	}

	// ---- Sage ----

	@Test
	fun `Sage takes the first card costing $3 or more and discards the rest`() {
		game.put(alice.deck, Silver, Gold, Estate, Copper)
		play(Sage)
		assertEquals(listOf(Gold), alice.hand.defs())
		assertEquals(listOf(Copper, Estate), alice.discard.defs())
		assertEquals(listOf(Silver), alice.deck.defs())
	}

	// ---- Scavenger ----

	@Test
	fun `Scavenger can put the deck into the discard pile, then tops a card from it`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.discard, Gold)
		alice.script.yes()
		alice.script.pick(Gold)
		play(Scavenger)
		assertEquals(2, turn.coins)
		assertEquals(listOf(Gold), alice.deck.defs())
		assertEquals(listOf(Copper, Copper), alice.discard.defs())
	}

	@Test
	fun `Scavenger with an empty deck doesn't ask, but still tops a card`() {
		game.put(alice.discard, Estate, Gold)
		alice.script.pick(Gold)
		play(Scavenger)
		assertEquals(listOf(Gold), alice.deck.defs())
	}

	// ---- Storeroom ----

	@Test
	fun `Storeroom discards to draw, then discards for +$1 each`() {
		game.put(alice.deck, Silver, Gold)
		game.put(alice.hand, Estate, Estate, Copper)
		alice.script.pick(Estate, Estate)
		alice.script.pick(Copper, Silver)
		val buys = turn.buys
		play(Storeroom)
		assertEquals(listOf(Gold), alice.hand.defs())
		assertEquals(2, turn.coins)
		assertEquals(buys + 1, turn.buys)
	}

	// ---- Vagrant ----

	@Test
	fun `Vagrant takes a Victory card from the top of the deck, and leaves a Treasure`() {
		game.put(alice.deck, Silver, Estate, Copper)
		play(Vagrant)
		assertEquals(listOf(Copper, Estate), alice.hand.defs())
		play(Vagrant) // draws the Silver; the deck is empty to reveal from
		assertEquals(listOf(Copper, Estate, Silver), alice.hand.defs())
	}

	@Test
	fun `Vagrant takes a Curse, and a card that's Victory among other types`() {
		game.put(alice.deck, Mill, Copper, Curse, Copper)
		play(Vagrant)
		play(Vagrant)
		assertEquals(listOf(Copper, Curse, Copper, Mill), alice.hand.defs())
	}

	// ---- Wandering Minstrel ----

	@Test
	fun `Wandering Minstrel puts the Actions back in any order and discards the rest`() {
		game.put(alice.deck, Estate, Copper, Village, Smithy, Silver)
		alice.script.order(Village, Smithy)
		val actions = turn.actions
		play(WanderingMinstrel)
		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(actions + 2, turn.actions)
		assertEquals(listOf(Estate, Smithy, Village), alice.deck.defs())
		assertEquals(listOf(Copper), alice.discard.defs())
	}

	// ---- Bots ----

	@Test
	fun `bots can play games with the Dark Ages cards`() = runBlocking<Unit> {
		for (seed in 1..10) {
			val kingdom = DARK_AGES.shuffled(Random(seed)).take(10)
			val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, Random(seed))
			val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom, Random(seed), extraPiles = extraPiles)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
		}
	}
}
