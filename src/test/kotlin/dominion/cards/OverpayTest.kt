package dominion.cards

import dominion.bots.HeuristicBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.CardTest
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.Overpayment
import dominion.game.PlayerScope
import dominion.game.chosen
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Overpaying: how much is chosen while buying, and the overpay abilities, which are when-gain
 * abilities that only a bought card with something overpaid for it has. Then the Cornucopia &
 * Guilds cards that have them: Stonemason, Herald, Farrier, Infirmary, and the 1st edition's
 * Doctor and Masterpiece. Alice buys and plays them on her turn.
 *
 * Rules: Overpaying (§ IV), and each card's Card Reference entry.
 */
class OverpayTest : CardTest(
	players = 3,
	kingdom = listOf(Masterpiece, Stonemason, Herald, Farrier, Infirmary, Doctor, Village, Watchtower, Transmute),
) {
	/** Alice gains [card] as if she had just bought it, overpaying [overpaid]. */
	private fun buyWithOverpay(card: CardDef, overpaid: Overpayment) {
		runBlocking { PlayerScope(game, alice).gainBought(card, overpaid) }
	}

	private fun count(card: CardDef) = alice.discard.count { it.def == card }

	// ---- Overpaying ----

	@Test
	fun `buying a card that allows it asks how much to overpay, and the overpay ability uses the amount`() {
		turn.state.coins = 5
		alice.script.pick(Masterpiece)
		alice.script.option("\$2")
		runBlocking { turn.buyPhase() }
		assertEquals(0, turn.coins)
		assertEquals(2, count(Silver))
		val lines = game.events.mapNotNull(EventFormatter(game, viewer = bob.id)::describe).map { it.trim() }
		assertContains(lines, "Alice buys Masterpiece, overpaying \$2")
	}

	@Test
	fun `with nothing to spare beyond the cost, there's no question`() {
		turn.state.coins = 3
		alice.script.pick(Masterpiece)
		runBlocking { turn.buyPhase() }
		assertEquals(0, count(Silver))
	}

	@Test
	fun `overpaying nothing gives nothing`() {
		turn.state.coins = 5
		alice.script.pick(Masterpiece)
		alice.script.option("\$0")
		runBlocking { turn.buyPhase() }
		assertEquals(2, turn.coins)
		assertEquals(0, count(Silver))
	}

	@Test
	fun `Coffers can be spent at the overpay question, which then offers more`() {
		PlayerScope(game, alice).plusCoffers(2)
		turn.state.coins = 3
		alice.script.pick(Masterpiece)
		alice.script.spendCoffers(2)
		alice.script.option("\$2")
		runBlocking { turn.buyPhase() }
		assertEquals(2, count(Silver))
	}

	@Test
	fun `gaining the card without buying it gives no overpay ability`() {
		runBlocking { alice.gains(Masterpiece) }
		assertEquals(0, count(Silver))
	}

	@Test
	fun `a Potion can be overpaid, and Stonemason then gains cards with a Potion in their cost`() {
		turn.state.coins = 2
		turn.state.potions = 1
		alice.script.pick(Stonemason)
		alice.script.option("\$0P")
		alice.script.pick(Transmute)
		alice.script.pick(Transmute)
		runBlocking { turn.buyPhase() }
		assertEquals(2, count(Transmute))
		assertEquals(0, turn.potions)
	}

	// ---- Stonemason ----

	@Test
	fun `Stonemason trashes a card and gains 2 cards each costing less than it, which can differ`() {
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		alice.script.pick(Duchy)
		alice.script.pick(Silver)
		play(Stonemason)
		assertTrue(Gold in game.trash)
		assertEquals(listOf<CardDef>(Duchy, Silver), alice.discard.defs())
	}

	@Test
	fun `Stonemason trashing a $0 card gains nothing`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		play(Stonemason)
		assertTrue(Copper in game.trash)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `overpaying for Stonemason gains 2 Action cards costing exactly the amount, which can differ`() {
		alice.script.pick(Village)
		alice.script.pick(Infirmary)
		buyWithOverpay(Stonemason, Overpayment(3))
		assertEquals(listOf<CardDef>(Stonemason, Village, Infirmary), alice.discard.defs())
	}

	// ---- Herald ----

	@Test
	fun `Herald plays the top card of the deck if it's an Action`() {
		game.put(alice.deck, Village, Copper) // Copper on top, drawn first
		val actions = turn.actions
		play(Herald)
		assertTrue(Village in alice.inPlay)
		assertEquals(actions + 1 + 2, turn.actions)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `a top card that isn't an Action stays on the deck`() {
		game.put(alice.deck, Estate, Copper)
		play(Herald)
		assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
	}

	@Test
	fun `overpaying for Herald puts a card per $1 from the discard pile onto the deck, Herald included`() {
		game.put(alice.discard, Gold, Estate)
		alice.script.pick(Gold, Herald)
		alice.script.order(Herald, Gold)
		buyWithOverpay(Herald, Overpayment(2))
		assertEquals(listOf<CardDef>(Gold, Herald), alice.deck.defs(), "bottom to top")
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
	}

	@Test
	fun `with fewer cards in the discard pile than $ overpaid, Herald puts back all of them`() {
		alice.script.pick(Herald) // all there is
		buyWithOverpay(Herald, Overpayment(3))
		assertEquals(listOf<CardDef>(Herald), alice.deck.defs())
	}

	// ---- Farrier ----

	@Test
	fun `Farrier gives +1 Card, +1 Action and +1 Buy`() {
		game.put(alice.deck, Copper)
		val actions = turn.actions
		val buys = turn.buys
		play(Farrier)
		assertEquals(1, alice.hand.size)
		assertEquals(actions + 1, turn.actions)
		assertEquals(buys + 1, turn.buys)
	}

	@Test
	fun `overpaying for Farrier draws a card per $1 at the end of the turn, after the new hand`() {
		game.put(alice.deck, *Array(10) { Copper })
		buyWithOverpay(Farrier, Overpayment(2))
		assertTrue(alice.hand.isEmpty(), "not yet")
		runBlocking { turn.cleanUp() }
		assertEquals(7, alice.hand.size)
	}

	// ---- Infirmary ----

	@Test
	fun `Infirmary draws a card and may trash a card from the hand`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(Infirmary)
		assertTrue(Estate in game.trash)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `overpaying for Infirmary plays it once per $1, each play finishing before the next`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate, Curse)
		alice.script.pick(Estate) // the first play's trash
		alice.script.pick(Curse) // the second's
		buyWithOverpay(Infirmary, Overpayment(2))
		assertTrue(Infirmary in alice.inPlay)
		assertEquals(2, turn.timesPlayed(Infirmary))
		assertEquals(listOf<CardDef>(Copper, Copper), alice.hand.defs())
	}

	@Test
	fun `Infirmary moved first by Watchtower can't play itself`() {
		game.put(alice.hand, Watchtower)
		alice.script.pick(Watchtower) // both want to resolve: Watchtower first
		alice.script.pick(Infirmary) // trash it
		buyWithOverpay(Infirmary, Overpayment(1))
		assertTrue(Infirmary in game.trash)
		assertEquals(0, turn.timesPlayed(Infirmary))
	}

	// ---- Doctor (1st edition) ----

	@Test
	fun `Doctor trashes the named cards among the top 3 and puts the rest back`() {
		game.put(alice.deck, Silver, Copper, Estate, Copper)
		alice.script.name(Copper)
		play(Doctor)
		assertEquals(listOf<CardDef>(Copper, Copper), game.trash.defs())
		assertEquals(listOf<CardDef>(Silver, Estate), alice.deck.defs())
	}

	@Test
	fun `overpaying for Doctor looks at the top card once per $1, and one put back is looked at again`() {
		game.put(alice.deck, Silver, Curse, Estate)
		alice.script.option("Put it back") // the Estate
		alice.script.option("Discard it") // the same Estate again
		alice.script.option("Trash it") // the Curse under it
		buyWithOverpay(Doctor, Overpayment(3))
		assertEquals(listOf<CardDef>(Curse), game.trash.defs())
		assertTrue(Estate in alice.discard)
		assertEquals(listOf<CardDef>(Silver), alice.deck.defs())
	}

	// ---- Masterpiece (1st edition) ----

	@Test
	fun `Masterpiece makes $1`() {
		play(Masterpiece)
		assertEquals(1, turn.coins)
	}

	// ---- The bot ----

	private fun botOverpays(card: CardDef, upTo: Int): Overpayment {
		val amounts = (0..upTo).map { Overpayment(it) }
		val choice = OptionChoice("?", amounts.map { Option(it.toString(), it) }, subject = game.supply.pileFor(card)!!.top)
		return amounts[runBlocking { HeuristicBot().chooseOption(game, alice, choice).chosen() }]
	}

	@Test
	fun `the bot overpays all it has left on its last Buy, and nothing while it has more`() {
		turn.state.buys = 1
		assertEquals(Overpayment(3), botOverpays(Masterpiece, upTo = 3))
		turn.state.buys = 2
		assertEquals(Overpayment.NONE, botOverpays(Masterpiece, upTo = 3))
	}

	@Test
	fun `the bot overpays for Stonemason only what gains Actions it wants`() {
		game.put(alice.deck, *Array(10) { Copper }) // room in the deck for a terminal
		assertEquals(Overpayment.NONE, botOverpays(Stonemason, upTo = 2), "no \$1 Action, and no \$2 one it wants")
		assertEquals(Overpayment(3), botOverpays(Stonemason, upTo = 3), "for Infirmary or Doctor")
	}
}
