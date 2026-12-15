package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CommonToken
import dominion.game.CommonTokensOnPile
import dominion.game.GameEvent
import dominion.game.Phase
import dominion.game.PlayerScope
import dominion.game.SupplyPile
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What a pile has of [token]. */
private fun SupplyPile.count(token: CommonToken) = extensions.get<CommonTokensOnPile>()?.count(token) ?: 0

/**
 * Empires' cards that put VP tokens on their own piles (round 4): Farmers' Market, Temple and Wild
 * Hunt. Alice plays them on her turn. Tax, which puts Debt on every pile, is in [TaxTest].
 *
 * Rules: each card's Card Reference entry.
 */
class EmpiresTokensTest : CardTest(players = 3, kingdom = listOf(FarmersMarket, Temple, WildHunt, ThroneRoom, Village, Overlord)) {
	private fun pile(card: CardDef) = game.supply.homePileOf(card)!!

	/** Puts [amount] VP on [card]'s pile without anyone doing it, as a test's starting point. */
	private fun vpOnPileOf(card: CardDef, amount: Int) = pile(card).extensions.getOrPut(::CommonTokensOnPile).add(CommonToken.VP, amount)

	// ---- Farmers' Market ----

	@Test
	fun `Farmers' Market adds 1 VP to its pile and gives +$1 per VP there, then takes 4 and trashes itself`() {
		repeat(4) { play(FarmersMarket) }
		assertEquals(1 + 2 + 3 + 4, turn.coins)
		assertEquals(4, pile(FarmersMarket).count(CommonToken.VP))
		play(FarmersMarket)
		assertEquals(10, turn.coins, "no \$ the time it takes them")
		assertEquals(4, alice.vpTokens)
		assertEquals(0, pile(FarmersMarket).count(CommonToken.VP))
		assertEquals(listOf<CardDef>(FarmersMarket), game.trash.defs())
		assertEquals(1 + 5, turn.buys, "+1 Buy every time, the trashed one's too")
	}

	@Test
	fun `Farmers' Market played twice after trashing itself starts again from $1`() {
		vpOnPileOf(FarmersMarket, 4)
		game.put(alice.hand, FarmersMarket)
		alice.script.pick(FarmersMarket)
		play(ThroneRoom)
		assertEquals(4, alice.vpTokens)
		assertEquals(1, turn.coins)
		assertEquals(1, pile(FarmersMarket).count(CommonToken.VP))
	}

	@Test
	fun `Farmers' Market works with its pile empty`() {
		while (!pile(FarmersMarket).isEmpty()) game.trash(pile(FarmersMarket).top!!)
		play(FarmersMarket)
		assertEquals(1, turn.coins)
		assertEquals(1, pile(FarmersMarket).count(CommonToken.VP))
	}

	@Test
	fun `Overlord playing Farmers' Market uses its pile, and takes the VP though it can't trash it`() {
		alice.script.pick(FarmersMarket)
		play(Overlord)
		assertEquals(1, pile(FarmersMarket).count(CommonToken.VP))
		assertEquals(1, turn.coins)
		vpOnPileOf(FarmersMarket, 3)
		alice.script.pick(FarmersMarket)
		play(Overlord)
		assertEquals(4, alice.vpTokens)
		assertTrue(game.trash.isEmpty(), "the Farmers' Market was played leaving it in the Supply")
		assertEquals(10, pile(FarmersMarket).size)
	}

	// ---- Temple ----

	@Test
	fun `Temple gives +1 VP, trashes up to 3 differently named cards and adds 1 VP to its pile`() {
		game.put(alice.hand, Copper, Copper, Estate, Silver)
		alice.script.pick(Copper, Estate, Silver)
		play(Temple)
		assertEquals(1, alice.vpTokens)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(1, pile(Temple).count(CommonToken.VP))
		assertEquals(3, alice.script.cardChoices.last().max)
	}

	@Test
	fun `Temple with a hand of copies may trash only one`() {
		game.put(alice.hand, Copper, Copper, Copper)
		alice.script.pick(Copper)
		play(Temple)
		assertEquals(1, alice.script.cardChoices.last().max)
		assertEquals(2, alice.hand.size)
	}

	@Test
	fun `Temple with an empty hand still gives +1 VP and adds to its pile`() {
		play(Temple)
		assertEquals(1, alice.vpTokens)
		assertEquals(1, pile(Temple).count(CommonToken.VP))
	}

	@Test
	fun `gaining a Temple takes the VP from its pile`() = runBlocking {
		vpOnPileOf(Temple, 3)
		bob.gains(Temple)
		assertEquals(3, bob.vpTokens)
		assertEquals(0, pile(Temple).count(CommonToken.VP))
		assertTrue(game.log.any { it is GameEvent.VpTokensTaken && it.from == "Temple" })
	}

	// ---- Wild Hunt ----

	@Test
	fun `Wild Hunt's draw adds 1 VP to its pile`() {
		game.put(alice.deck, Copper, Copper, Copper)
		alice.script.option(WildHunt.Choice.DRAW.label)
		play(WildHunt)
		assertEquals(3, alice.hand.size)
		assertEquals(1, pile(WildHunt).count(CommonToken.VP))
	}

	@Test
	fun `Wild Hunt's Estate takes the VP from its pile`() {
		vpOnPileOf(WildHunt, 2)
		alice.script.option(WildHunt.Choice.ESTATE.label)
		play(WildHunt)
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
		assertEquals(2, alice.vpTokens)
		assertEquals(0, pile(WildHunt).count(CommonToken.VP))
	}

	@Test
	fun `Wild Hunt with no Estate to gain takes no VP`() {
		vpOnPileOf(WildHunt, 2)
		while (!pile(Estate).isEmpty()) game.trash(pile(Estate).top!!)
		alice.script.option(WildHunt.Choice.ESTATE.label)
		play(WildHunt)
		assertEquals(0, alice.vpTokens)
		assertEquals(2, pile(WildHunt).count(CommonToken.VP))
	}
}

/**
 * Tax: Debt on every Supply pile from the start, more where it's bought for, and taken by whoever
 * gains a card in their own Buy phase. Rules: Tax (its current version, which goes by gaining).
 */
class TaxTest : CardTest(players = 3, kingdom = listOf(Village, Smithy), events = listOf(Tax)) {
	private fun pile(card: CardDef) = game.supply.homePileOf(card)!!

	private fun buyPhase(coins: Int) = runBlocking {
		turn.record.coins = coins
		turn.buyPhase()
	}

	@Test
	fun `Tax's setup puts 1 Debt on each Supply pile`() {
		assertTrue(game.supply.piles.all { it.count(CommonToken.DEBT) == 1 })
	}

	@Test
	fun `buying a card takes the Debt from its pile`() {
		alice.script.pick(Silver)
		buyPhase(coins = 3)
		assertEquals(1, alice.debt)
		assertEquals(0, pile(Silver).count(CommonToken.DEBT))
		assertTrue(game.log.any { it is GameEvent.DebtTaken && it.from == "Silver" })
	}

	@Test
	fun `gaining in the Buy phase from the trash takes the Debt from the pile the card belongs to`() = runBlocking {
		val copper = game.put(game.trash, Copper).single()
		turn.record.phase = Phase.BUY
		PlayerScope(game, alice).gain(copper)
		assertEquals(1, alice.debt)
		assertEquals(0, pile(Copper).count(CommonToken.DEBT))
	}

	@Test
	fun `gaining in the Action phase, or on another player's turn, takes nothing`() = runBlocking {
		turn.record.phase = Phase.ACTION
		alice.gains(Silver)
		turn.record.phase = Phase.BUY
		bob.gains(Silver)
		assertEquals(0, alice.debt)
		assertEquals(0, bob.debt)
		assertEquals(1, pile(Silver).count(CommonToken.DEBT))
	}

	@Test
	fun `buying Tax adds 2 Debt to the pile chosen`() {
		alice.script.buy(Tax)
		alice.script.option("Province")
		buyPhase(coins = 2)
		assertEquals(3, pile(Province).count(CommonToken.DEBT))
		assertEquals(0, alice.debt, "buying an Event gains nothing")
	}
}
