package dominion.cards

import dominion.cli.pileTokenNotes
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.PileToken
import dominion.game.PileTokens
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.SupplyPile
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import dominion.game.actionSupplyPiles
import dominion.game.moveToken

/**
 * Adventures' tokens on Supply piles (round 6 in IDEAS.md): the Events that move them, Teacher,
 * and what each token does. Alice plays; Bob and Carol are the others.
 *
 * Rules: § IV, "Adventures tokens" and "Split piles: Pile type and cost"; each token's and each
 * card's Card Reference entry.
 */
class PileTokensTest : CardTest(
	players = 3,
	kingdom = listOf(Smithy, Village, Militia, Moat, Bridge, Peasant, ThroneRoom),
	events = ADVENTURES_EVENTS,
) {
	private fun pile(card: CardDef): SupplyPile = game.supply.pileNamed(card.name)!!

	/** [this] player puts their [token] on [card]'s pile, as an Event would, without asking. */
	private fun Player.puts(token: PileToken, on: CardDef) = PlayerScope(game, this).moveToken(token, to = pile(on))

	private fun pileOf(player: Player, token: PileToken): SupplyPile? = player.extensions.get<PileTokens>()?.pileOf(token)

	private fun empty(card: CardDef) {
		val pile = pile(card)
		while (!pile.isEmpty()) game.trash(pile.top!!)
	}

	/** Alice's Buy phase with $[coins] and [buys] Buys, and no Treasures in hand: her script says what she buys. */
	private fun buyPhase(coins: Int, buys: Int = 1) = runBlocking {
		turn.record.coins = coins
		turn.record.buys = buys
		turn.buyPhase()
	}

	/** Ends Alice's turn and starts her next one (skipping the others', which nothing here needs). */
	private fun nextTurn(): Turn = runBlocking {
		turn.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	// ---- Moving the tokens ----

	@Test
	fun `Lost Arts moves the +1 Action token to an Action Supply pile, an empty one too`() {
		empty(Smithy)
		assertEquals(
			setOf("Smithy", "Village", "Militia", "Moat", "Bridge", "Peasant", "Throne Room"),
			PlayerScope(game, alice).actionSupplyPiles.map { it.name }.toSet(),
			"the Action piles, and not Copper's or Estate's",
		)
		alice.script.buy(LostArts)
		alice.script.option("Smithy")
		buyPhase(coins = 6)
		assertEquals(pile(Smithy), pileOf(alice, PileToken.PLUS_ACTION))
	}

	@Test
	fun `moving a token takes it off the pile it was on`() {
		repeat(10) { game.put(alice.deck, Copper) }
		alice.puts(PileToken.PLUS_CARD, on = Smithy)
		alice.puts(PileToken.PLUS_CARD, on = Village)
		play(Smithy)
		assertEquals(3, alice.hand.size)
	}

	@Test
	fun `Seaway gains an Action costing up to $4 and moves the +1 Buy token to its pile`() {
		alice.script.buy(Seaway)
		alice.script.pick(Village)
		buyPhase(coins = 5)
		assertEquals(listOf<CardDef>(Village), alice.discard.defs())
		assertEquals(pile(Village), pileOf(alice, PileToken.PLUS_BUY))
	}

	@Test
	fun `Seaway gaining nothing moves nothing`() {
		for (card in listOf(Smithy, Village, Militia, Moat, Bridge, Peasant, ThroneRoom)) empty(card)
		alice.script.buy(Seaway)
		buyPhase(coins = 5)
		assertNull(pileOf(alice, PileToken.PLUS_BUY))
	}

	@Test
	fun `a moved token shows in the log, the owner's status and the Supply listing`() {
		alice.puts(PileToken.PLUS_CARD, on = Smithy)
		assertTrue(GameEvent.PileTokenMoved(alice.id, PileToken.PLUS_CARD, "Smithy") in game.log)
		assertEquals(listOf("+1 Card token on {card:Smithy}"), alice.extensions.shown())
		assertEquals(listOf("{player:0}'s +1 Card token"), pileTokenNotes(game, pile(Smithy)))
	}

	// ---- The + tokens ----

	@Test
	fun `a + token gives its bonus first whenever its player plays a card from its pile`() {
		repeat(5) { game.put(alice.deck, Copper) }
		alice.puts(PileToken.PLUS_ACTION, on = Smithy)
		val actions = turn.actions
		play(Smithy)
		assertEquals(actions + 1, turn.actions)
		assertEquals(3, alice.hand.size)
	}

	@Test
	fun `the +1 Card token draws before the others react to an Attack`() {
		game.put(alice.deck, Copper)
		game.put(bob.hand, Moat, Copper, Copper, Copper, Copper)
		alice.puts(PileToken.PLUS_CARD, on = Militia)
		bob.script.response(Moat)
		play(Militia)
		val drawn = game.log.indexOfFirst { it is GameEvent.Moved && it.reason == MoveReason.DRAW && it.to === alice.hand }
		val revealed = game.log.indexOfFirst { it is GameEvent.Revealed && it.player == bob.id }
		assertTrue(drawn in 0..<revealed, "drawn at $drawn, Moat revealed at $revealed")
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `with Throne Room each play of the card gets the bonus`() {
		alice.puts(PileToken.PLUS_COIN, on = Village)
		game.put(alice.hand, Village)
		alice.script.pick(Village)
		play(ThroneRoom)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `a token stays on its pile when it's emptied, and still works for a card from it`() {
		alice.puts(PileToken.PLUS_BUY, on = Village)
		empty(Village)
		val buys = turn.buys
		play(Village)
		assertEquals(buys + 1, turn.buys)
		assertEquals(pile(Village), pileOf(alice, PileToken.PLUS_BUY))
	}

	@Test
	fun `another player's token does nothing for you`() {
		bob.puts(PileToken.PLUS_BUY, on = Village)
		val buys = turn.buys
		play(Village)
		assertEquals(buys, turn.buys)
	}

	// ---- The -$2 cost token (Ferry) ----

	@Test
	fun `Ferry's token makes cards from its pile cost $2 less, on its owner's turns only`() {
		alice.script.buy(Ferry)
		alice.script.option("Smithy")
		buyPhase(coins = 3)
		bob.puts(PileToken.MINUS_COST, on = Village)
		assertEquals(2, game.costOf(Smithy).coins)
		assertEquals(3, game.costOf(Village).coins, "Bob's token works on Bob's turns")
		play(Bridge)
		assertEquals(1, game.costOf(Smithy).coins, "after Bridge's \$1 too")

		runBlocking { turn.cleanUp() }
		game.beginTurn(bob)
		assertEquals(4, game.costOf(Smithy).coins)
		assertEquals(1, game.costOf(Village).coins)
	}

	// ---- The Trashing token (Plan) ----

	@Test
	fun `Plan's token lets its player trash a card from hand when they gain a card from its pile, on anyone's turn`() = runBlocking {
		bob.puts(PileToken.TRASHING, on = Village)
		game.put(bob.hand, Estate, Copper)
		bob.script.pick(Estate)
		PlayerScope(game, bob).gain(Village)
		PlayerScope(game, bob).gain(Smithy) // from another pile: not asked
		PlayerScope(game, alice).gain(Village) // by another player: not asked
		// Last, so the block's value is Unit: JUnit runs no test that returns something.
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
	}

	@Test
	fun `the Trashing token works for a card from its pile gained from anywhere, the trash too`() = runBlocking {
		alice.script.buy(Plan)
		alice.script.option("Village")
		buyPhase(coins = 3)
		val village = game.put(game.trash, Village).single()
		game.put(alice.hand, Curse)
		alice.script.pick(Curse)
		PlayerScope(game, alice).gain(village)
		assertEquals(listOf<CardDef>(Curse), game.trash.defs())
	}

	// ---- Teacher ----

	@Test
	fun `Disciple is exchanged for a Teacher`() = runBlocking {
		repeat(5) { game.put(alice.deck, Copper) }
		play(Disciple) // no Action in hand: nothing to play
		alice.script.response(Disciple)
		turn.cleanUp()
		assertTrue(Teacher in alice.discard.defs())
		assertTrue(Disciple !in alice.discard.defs())
	}

	@Test
	fun `Teacher called moves a + token to a pile with none of its player's tokens, others' tokens no matter`() {
		repeat(10) { game.put(alice.deck, Copper) }
		alice.puts(PileToken.PLUS_CARD, on = Smithy)
		alice.puts(PileToken.TRASHING, on = Village)
		bob.puts(PileToken.PLUS_ACTION, on = Militia)
		play(Teacher)
		assertEquals(listOf<CardDef>(Teacher), alice.tavernMat.defs())
		alice.script.response(Teacher)
		alice.script.option(PileToken.PLUS_BUY)
		alice.script.option("Militia")
		nextTurn()
		assertEquals(pile(Militia), pileOf(alice, PileToken.PLUS_BUY))
		val offered = alice.script.optionChoices.last().labels
		assertTrue("Smithy" !in offered && "Village" !in offered, "$offered")
		assertEquals(listOf("+1 Card token", "+1 Action token", "+1 Buy token", "+\$1 token"), alice.script.optionChoices[1].labels, "after calling Teacher")
	}
}
