package dominion.cards

import dominion.bots.HeuristicBot
import dominion.card.CardDef
import dominion.cli.EventFormatter
import dominion.game.Answer
import dominion.game.CardChoice
import dominion.game.CardTest
import dominion.game.GainLimit
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.Phase
import dominion.game.PlayerScope
import dominion.game.PlayerState
import dominion.game.Purpose
import dominion.game.Reward
import dominion.game.chosen
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Coffers: taking them, and spending them at any question on your own turn, after which the
 * question is asked again. Then the Cornucopia & Guilds cards that give them, except Footpad,
 * whose rule changes every game it's in ([FootpadTest]). Alice plays them on her turn.
 *
 * Rules: Coffers and Villagers (§ IV), and each card's Card Reference entry.
 */
class CoffersTest : CardTest(players = 3, kingdom = listOf(Butcher, ThroneRoom, Village)) {

	private fun PlayerState.takesCoffers(count: Int) = PlayerScope(game, this).plusCoffers(count)

	// ---- Spending ----

	@Test
	fun `Coffers can be spent at any question on your turn, for +$1 each, and the question is asked again`() {
		alice.takesCoffers(3)
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		alice.script.spendCoffers(2) // at Hamlet's first question
		alice.script.pickNothing() // which is asked again
		alice.script.pickNothing()
		play(Hamlet)
		assertEquals(2, turn.coins)
		assertEquals(1, alice.coffers)
	}

	@Test
	fun `in the Buy phase, spending Coffers makes dearer cards affordable, and the prompt gives the new total`() {
		alice.takesCoffers(3)
		turn.state.coins = 3
		alice.script.spendCoffers(3)
		alice.script.pick(Gold)
		runBlocking { turn.buyPhase() }
		assertTrue(Gold in alice.discard)
		assertEquals(listOf("Buy a card (you have \$6)"), alice.script.prompts)
		assertEquals(0, turn.coins)
	}

	@Test
	fun `no one can spend Coffers on another player's turn`() {
		bob.takesCoffers(1)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Copper)
		bob.script.spendCoffers(1) // when Militia has him discard
		assertFailsWith<IllegalArgumentException> { play(Militia) }
		assertEquals(1, bob.coffers)
	}

	@Test
	fun `spending more Coffers than you have is refused`() {
		alice.takesCoffers(1)
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		alice.script.spendCoffers(2)
		assertFailsWith<IllegalArgumentException> { play(Hamlet) }
		assertEquals(1, alice.coffers)
	}

	@Test
	fun `the log shows Coffers taken and spent`() {
		alice.takesCoffers(2)
		game.put(alice.deck, Copper)
		alice.script.spendCoffers(2)
		alice.script.pickNothing()
		alice.script.pickNothing()
		play(Hamlet)
		val lines = game.events.mapNotNull(EventFormatter(game, viewer = bob.id)::describe).map { it.trim() }
		assertContains(lines, "Alice takes 2 Coffers (2 now)")
		assertContains(lines, "Alice spends 2 Coffers for +\$2 (0 left)")
	}

	// ---- Candlestick Maker ----

	@Test
	fun `Candlestick Maker gives +1 Action, +1 Buy and +1 Coffers, which wait to be spent`() {
		val actions = turn.actions
		val buys = turn.buys
		play(CandlestickMaker)
		assertEquals(actions + 1, turn.actions)
		assertEquals(buys + 1, turn.buys)
		assertEquals(1, alice.coffers)
		assertEquals(0, turn.coins)
	}

	// ---- Plaza ----

	@Test
	fun `Plaza may discard a Treasure for +1 Coffers`() {
		game.put(alice.deck, Estate)
		game.put(alice.hand, Copper)
		val actions = turn.actions
		alice.script.pick(Copper)
		play(Plaza)
		assertEquals(actions + 2, turn.actions)
		assertEquals(1, alice.coffers)
		assertTrue(Copper in alice.discard)
	}

	@Test
	fun `Plaza discarding no Treasure gives no Coffers`() {
		game.put(alice.deck, Estate)
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		play(Plaza)
		assertEquals(0, alice.coffers)
	}

	// ---- Baker ----

	@Test
	fun `Baker gives +1 Card, +1 Action and +1 Coffers`() {
		game.put(alice.deck, Copper)
		val actions = turn.actions
		play(Baker)
		assertEquals(actions + 1, turn.actions)
		assertEquals(1, alice.hand.size)
		assertEquals(1, alice.coffers)
	}

	@Test
	fun `in games with Baker, every player starts with 1 Coffers`() {
		val withBaker = scriptedGame(players = 3, kingdom = listOf(Baker))
		assertEquals(listOf(1, 1, 1), withBaker.players.map { it.coffers })
		assertEquals(0, alice.coffers, "this game has no Baker")
	}

	// ---- Butcher ----

	@Test
	fun `Butcher gains a card costing up to $1 more than the trashed one per Coffers spent, and each still gives +$1`() {
		alice.takesCoffers(1) // with Butcher's 2, she has 3
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		alice.script.option("3")
		alice.script.pick(Gold)
		play(Butcher)
		assertTrue(Silver in game.trash)
		assertTrue(Gold in alice.discard)
		assertEquals(0, alice.coffers)
		assertEquals(3, turn.coins)
	}

	@Test
	fun `Butcher may spend no Coffers, and then gains a card costing up to the trashed card's cost`() {
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		alice.script.option("0")
		alice.script.pick(Silver)
		play(Butcher)
		assertTrue(Silver in alice.discard)
		assertEquals(2, alice.coffers)
		assertEquals(0, turn.coins)
	}

	@Test
	fun `Butcher trashing nothing keeps its 2 Coffers and asks nothing more`() {
		game.put(alice.hand, Silver)
		alice.script.pickNothing()
		play(Butcher)
		assertEquals(2, alice.coffers)
		assertTrue(Silver in alice.hand)
	}

	@Test
	fun `Coffers spent the usual way at Butcher's question don't count for its gain, and it asks again with what's left`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		alice.script.spendCoffers(1)
		alice.script.option("1") // no "2" any more
		alice.script.pick(Silver)
		play(Butcher)
		assertTrue(Silver in alice.discard)
		assertEquals(0, alice.coffers)
		assertEquals(2, turn.coins)
	}

	// ---- Merchant Guild ----

	@Test
	fun `Merchant Guild gives +1 Coffers per card gained in the Buy phase, at its end`() {
		val buys = turn.buys
		play(MerchantGuild)
		assertEquals(buys + 1, turn.buys)
		assertEquals(1, turn.coins)
		runBlocking { alice.gains(Silver) } // in the Action phase: doesn't count
		alice.script.pick(Copper)
		alice.script.pick(Copper)
		runBlocking { turn.buyPhase() }
		assertEquals(2, alice.coffers)
	}

	@Test
	fun `Merchant Guild played twice gives its Coffers twice`() {
		game.put(alice.hand, MerchantGuild)
		alice.script.pick(MerchantGuild)
		play(ThroneRoom)
		alice.script.pick(Copper)
		alice.script.pickNothing() // two Buys left, but she stops
		runBlocking { turn.buyPhase() }
		assertEquals(2, alice.coffers)
	}

	// ---- The bot ----

	@Test
	fun `the bot spends just the Coffers it needs to buy a card it wants more`() = runBlocking {
		alice.takesCoffers(3)
		turn.state.coins = 6
		val affordable = game.supply.topCards.filter { game.costOf(it.def) <= 6 }
		val answer = HeuristicBot().chooseCards(game, alice, CardChoice("Buy a card", Purpose.BUY, affordable, 0, 1))
		assertEquals(Answer.SpendCoffers(2), answer, "for a Province")
	}

	@Test
	fun `the bot keeps its Coffers when it can already buy what it wants most`() = runBlocking {
		alice.takesCoffers(3)
		turn.state.coins = 8
		val affordable = game.supply.topCards.filter { game.costOf(it.def) <= 8 }
		val answer = HeuristicBot().chooseCards(game, alice, CardChoice("Buy a card", Purpose.BUY, affordable, 0, 1))
		assertEquals(Province, answer.chosen().single().def)
	}

	@Test
	fun `the bot spends all its Coffers once the game will end after this turn`() = runBlocking {
		alice.takesCoffers(3)
		turn.state.coins = 2
		val provinces = game.supply.pileNamed(Province.name)!!
		while (!provinces.isEmpty()) game.trash(provinces.top!!)
		val affordable = game.supply.topCards.filter { game.costOf(it.def) <= 2 }
		val answer = HeuristicBot().chooseCards(game, alice, CardChoice("Buy a card", Purpose.BUY, affordable, 0, 1))
		assertEquals(Answer.SpendCoffers(3), answer, "Coffers are worth nothing once the game is over")
	}

	/** What the bot discards at Plaza, from a hand of [hand]. */
	private fun plazaDiscards(vararg hand: CardDef): CardDef? = runBlocking {
		val treasures = game.put(alice.hand, *hand)
		val choice = CardChoice("Discard a Treasure for +1 Coffers", Purpose.DISCARD, treasures, 0, 1, reward = Reward.COFFERS)
		HeuristicBot().chooseCards(game, alice, choice).chosen().singleOrNull()?.def
	}

	@Test
	fun `the bot discards a Copper at Plaza for a Coffers, but nothing better`() {
		assertEquals(Copper, plazaDiscards(Gold, Copper, Silver))
		assertNull(plazaDiscards(Silver, Gold))
	}

	@Test
	fun `the bot spends just enough Coffers at Butcher to gain the best card it can`() = runBlocking {
		alice.takesCoffers(3)
		val gold = game.put(alice.hand, Gold).single()
		val choice = OptionChoice("?", (0..3).map { Option("Spend $it", GainLimit(+it)) }, subject = gold)
		assertEquals(2, HeuristicBot().chooseOption(game, alice, choice).chosen(), "a Province, at \$8")
	}
}

/**
 * Footpad, whose rule is in every game it's in: whoever gains a card in an Action phase draws a
 * card. These tests' turn is still starting, which counts as the Action phase, unless a test
 * moves it on.
 *
 * Rules: Footpad's Card Reference entry; Basic timing rules (start of turn).
 */
class FootpadTest : CardTest(players = 3, kingdom = listOf(Footpad)) {

	@Test
	fun `Footpad gives +2 Coffers, and each other player discards down to 3 cards in hand`() {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper)
		bob.script.pick(Estate, Estate)
		play(Footpad)
		assertEquals(2, alice.coffers)
		assertEquals(3, bob.hand.size)
		assertEquals(3, carol.hand.size)
	}

	@Test
	fun `gaining a card in an Action phase draws a card, on anyone's turn`() {
		turn.state.phase = Phase.ACTION
		game.put(alice.deck, Copper)
		game.put(bob.deck, Copper)
		runBlocking {
			alice.gains(Silver)
			bob.gains(Silver) // on Alice's turn
		}
		assertEquals(1, alice.hand.size)
		assertEquals(1, bob.hand.size)
	}

	@Test
	fun `the start of the turn counts as the Action phase`() {
		assertEquals(Phase.START, turn.phase)
		game.put(alice.deck, Copper)
		runBlocking { alice.gains(Silver) }
		assertEquals(1, alice.hand.size)
	}

	@Test
	fun `gaining a card in the Buy phase draws nothing`() {
		turn.state.phase = Phase.BUY
		game.put(alice.deck, Copper)
		runBlocking { alice.gains(Silver) }
		assertTrue(alice.hand.isEmpty())
	}

	@Test
	fun `the draw can take the gained card itself, if it was gained onto the deck`() {
		runBlocking { PlayerScope(game, alice).gain(Silver, dest = alice.deck) }
		assertEquals(listOf(Silver), alice.hand.map { it.def })
	}

	@Test
	fun `Soothsayer's victims draw twice, once for gaining the Curse and once from Soothsayer`() {
		game.put(alice.deck, Copper)
		game.put(bob.deck, Copper, Copper, Copper)
		game.put(carol.deck, Copper, Copper, Copper)
		play(Soothsayer)
		assertEquals(1, alice.hand.size, "for her Gold")
		assertEquals(2, bob.hand.size)
		assertEquals(2, carol.hand.size)
	}
}
