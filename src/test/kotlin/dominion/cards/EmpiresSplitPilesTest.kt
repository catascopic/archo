package dominion.cards

import dominion.cli.parseCardNames
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.Sight
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import dominion.remote.playerView
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Empires' split piles and Castles (round 3). Alice plays them on her turn; Bob is on her left.
 * How split piles work in general, with stand-in cards, is in [SplitPileTest].
 *
 * Rules: each card's Card Reference entry, and § IV, "Split piles".
 */
class EmpiresSplitPilesTest : CardTest(
	players = 3,
	kingdom = listOf(EncampmentPlunder, PatricianEmporium, SettlersBustlingVillage, CatapultRocks, GladiatorFortune, Castles, ThroneRoom, Village),
) {
	private fun pile(name: String) = game.supply.pileNamed(name)!!

	/** Takes [count] cards off the top of the pile named [name], so a card under them can be gained. Nothing responds. */
	private fun uncover(name: String, count: Int) = repeat(count) { game.trash(pile(name).top!!) }

	private fun scopeOf(player: Player) = PlayerScope(game, player)

	// ---- Setup ----

	@Test
	fun `a split pile has five of each card, the cheaper on top, with the cheaper card's cost and types`() {
		val encampments = pile("Encampment/Plunder")
		assertEquals(List(5) { Encampment } + List(5) { Plunder }, encampments.defs().reversed(), "top first")
		assertEquals(setOf(CardType.ACTION), encampments.types)
		assertEquals(setOf(CardType.ACTION, CardType.ATTACK), pile("Catapult/Rocks").types)
		assertNotNull(game.supply.pileFor(Encampment))
		assertNull(game.supply.pileFor(Plunder), "only the top card can be gained")
	}

	@Test
	fun `the Castles are sorted by cost, cheapest on top, with two of four of them in a game of 3 or more`() {
		val castles = pile("Castles")
		assertEquals(12, castles.size)
		assertEquals(Castles.kinds, castles.defs().reversed().distinct())
		assertEquals(setOf(CardType.VICTORY, CardType.CASTLE), castles.types)
		assertEquals(Castles.kinds.sortedBy { it.printedCost.coins }, Castles.kinds)
	}

	@Test
	fun `with 2 players there's one of each Castle`() {
		val game = scriptedGame(players = 2, kingdom = listOf(Castles))
		assertEquals(Castles.kinds, game.supply.pileNamed("Castles")!!.defs().reversed())
	}

	@Test
	fun `a view lists an open pile of different cards, top first`() {
		val view = playerView(game, Sight(alice.id))
		assertEquals(List(5) { Encampment.name } + List(5) { Plunder.name }, view.supply.single { it.name == "Encampment/Plunder" }.cards)
		assertNull(view.supply.single { it.name == "Village" }.cards, "a pile of one card")
	}

	@Test
	fun `a split pile is chosen by its name or the card it's named after first, but not by the other card`() {
		assertEquals(listOf(EncampmentPlunder, Castles), parseCardNames(listOf("encampment", "castles"), EMPIRES))
		assertEquals(listOf(GladiatorFortune), parseCardNames(listOf("gladiator/fortune"), EMPIRES))
		assertContains(assertFailsWith<IllegalArgumentException> { parseCardNames(listOf("plunder"), EMPIRES) }.message!!, "Encampment/Plunder")
		assertContains(assertFailsWith<IllegalArgumentException> { parseCardNames(listOf("grand", "castle"), EMPIRES + GrandMarket) }.message!!, "Castles")
	}

	// ---- Encampment/Plunder ----

	@Test
	fun `Encampment kept by revealing a Gold stays in play`() {
		game.put(alice.hand, Gold)
		game.put(alice.deck, Copper, Copper)
		alice.script.pick(Gold)
		play(Encampment)
		assertEquals(3, turn.actions, "the test plays it without spending an Action")
		assertEquals(listOf<CardDef>(Encampment), alice.inPlay.defs())
		assertEquals(3, alice.hand.size)
	}

	@Test
	fun `Encampment not kept is set aside and goes back on top of its pile at the start of Clean-up`() {
		game.put(alice.hand, Plunder)
		alice.script.pickNothing()
		play(Encampment)
		assertEquals(3, turn.actions, "+2 Actions even so")
		assertTrue(alice.inPlay.isEmpty())
		runBlocking { turn.cleanUp() }
		assertEquals(11, pile("Encampment/Plunder").size)
		assertEquals(Encampment, pile("Encampment/Plunder").top!!.def)
		assertFalse(Encampment in alice.discard.defs())
	}

	@Test
	fun `Encampment played twice by Throne Room is set aside once and returned once`() {
		game.put(alice.hand, Encampment)
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		alice.script.pick(Encampment)
		play(ThroneRoom)
		assertEquals(5, turn.actions)
		assertEquals(4, alice.hand.size)
		runBlocking { turn.cleanUp() }
		assertEquals(11, pile("Encampment/Plunder").size)
	}

	@Test
	fun `Plunder makes $2 and +1 VP`() {
		play(Plunder)
		assertEquals(2, turn.coins)
		assertEquals(1, alice.vpTokens)
	}

	// ---- Patrician/Emporium ----

	@Test
	fun `Patrician puts the revealed card into the hand only if it costs $5 or more`() {
		game.put(alice.deck, Duchy, Copper)
		play(Patrician)
		assertEquals(listOf<CardDef>(Copper, Duchy), alice.hand.defs())
		game.put(alice.deck, Silver, Copper)
		play(Patrician)
		assertEquals(Silver, alice.deck.top!!.def)
	}

	@Test
	fun `Emporium gained with 5 Action cards in play gives +2 VP, and with 4 nothing`() {
		uncover("Patrician/Emporium", 5)
		game.put(alice.inPlay, Village, Village, Village, Village)
		runBlocking { alice.gains(Emporium) }
		assertEquals(0, alice.vpTokens)
		game.put(alice.inPlay, Village)
		runBlocking { alice.gains(Emporium) }
		assertEquals(2, alice.vpTokens)
	}

	@Test
	fun `Emporium gives +1 Card, +1 Action and +$1`() {
		game.put(alice.deck, Copper)
		play(Emporium)
		assertEquals(1, alice.hand.size)
		assertEquals(2, turn.actions)
		assertEquals(1, turn.coins)
	}

	// ---- Settlers/Bustling Village ----

	@Test
	fun `Settlers may take a Copper from the discard pile into the hand`() {
		game.put(alice.discard, Copper, Estate)
		game.put(alice.deck, Silver)
		alice.script.pick(Copper)
		play(Settlers)
		assertEquals(listOf<CardDef>(Silver, Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
	}

	@Test
	fun `Bustling Village gives +3 Actions and may take a Settlers from the discard pile`() {
		game.put(alice.discard, Settlers)
		game.put(alice.deck, Silver)
		alice.script.pick(Settlers)
		play(BustlingVillage)
		assertEquals(4, turn.actions)
		assertEquals(listOf<CardDef>(Silver, Settlers), alice.hand.defs())
	}

	// ---- Catapult/Rocks ----

	@Test
	fun `Catapult trashing a Treasure costing $3 or more gives Curses, all of them before anyone discards`() {
		game.put(alice.hand, Silver)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Copper)
		game.put(carol.hand, Copper, Copper, Copper, Copper)
		alice.script.pick(Silver)
		bob.script.pick(Copper, Copper)
		carol.script.pick(Copper)
		play(Catapult)
		assertEquals(1, turn.coins)
		assertEquals(3, bob.hand.size)
		assertEquals(3, carol.hand.size)
		val moves = game.log.filterIsInstance<GameEvent.Moved>()
		val lastCurse = moves.indexOfLast { it.card.def == Curse && it.reason == MoveReason.GAIN }
		val firstDiscard = moves.indexOfFirst { it.reason == MoveReason.DISCARD }
		assertTrue(lastCurse in 0..<firstDiscard, "Carol's Curse comes before Bob discards")
	}

	@Test
	fun `Catapult trashing a cheap non-Treasure does nothing to the others, and with an empty hand it still gives +$1`() {
		game.put(alice.hand, Estate)
		game.put(bob.hand, Copper, Copper, Copper, Copper)
		alice.script.pick(Estate)
		play(Catapult)
		assertTrue(bob.discard.isEmpty())
		assertEquals(4, bob.hand.size)
		play(Catapult)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Catapult trashing Copper makes the others discard but gain no Curse`() {
		game.put(alice.hand, Copper)
		game.put(bob.hand, Estate, Estate, Estate, Estate)
		alice.script.pick(Copper)
		bob.script.pick(Estate)
		play(Catapult)
		assertEquals(listOf<CardDef>(Estate), bob.discard.defs())
	}

	@Test
	fun `Rocks trashed in the Action phase gains a Silver to the hand`() {
		game.put(alice.hand, Rocks)
		alice.script.pick(Rocks)
		play(Catapult) // $4 and a Treasure: the others' hands are empty, so they only gain Curses
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
	}

	@Test
	fun `Rocks gained in your Buy phase gains a Silver onto your deck`() = runBlocking {
		uncover("Catapult/Rocks", 5)
		turn.record.coins = 4
		alice.script.pick(Rocks)
		turn.buyPhase()
		assertEquals(Silver, alice.deck.top!!.def)
		assertEquals(listOf<CardDef>(Rocks), alice.discard.defs())
	}

	@Test
	fun `Rocks gained on another player's turn gains a Silver to the hand`() = runBlocking {
		uncover("Catapult/Rocks", 5)
		bob.gains(Rocks)
		assertEquals(listOf<CardDef>(Silver), bob.hand.defs())
	}

	@Test
	fun `Rocks makes $1`() {
		play(Rocks)
		assertEquals(1, turn.coins)
	}

	// ---- Gladiator/Fortune ----

	@Test
	fun `Gladiator matched by the player to the left gives only +$2`() {
		game.put(alice.hand, Copper)
		game.put(bob.hand, Copper)
		alice.script.pick(Copper)
		bob.script.pick(Copper)
		play(Gladiator)
		assertEquals(2, turn.coins)
		assertEquals(10, pile("Gladiator/Fortune").size)
	}

	@Test
	fun `Gladiator not matched gives +$1 more and trashes a Gladiator from its pile`() {
		game.put(alice.hand, Copper)
		game.put(bob.hand, Copper)
		alice.script.pick(Copper)
		bob.script.pickNothing()
		play(Gladiator)
		assertEquals(3, turn.coins)
		assertEquals(9, pile("Gladiator/Fortune").size)
		assertEquals(Gladiator, game.trash.defs().last())
	}

	@Test
	fun `Gladiator with nothing to reveal gives +$1 more, and trashes no Fortune from the pile`() {
		uncover("Gladiator/Fortune", 5)
		play(Gladiator)
		assertEquals(3, turn.coins)
		assertEquals(5, pile("Gladiator/Fortune").size)
	}

	@Test
	fun `Fortune doubles the $ once a turn, and gives +1 Buy each time`() {
		turn.record.coins = 3
		play(Fortune)
		assertEquals(6, turn.coins)
		assertEquals(2, turn.buys)
		play(Fortune)
		assertEquals(6, turn.coins)
		assertEquals(3, turn.buys)
	}

	@Test
	fun `Fortune gained gains a Gold per Gladiator in play`() = runBlocking {
		uncover("Gladiator/Fortune", 5)
		game.put(alice.inPlay, Gladiator, Gladiator)
		alice.gains(Fortune)
		assertEquals(listOf<CardDef>(Fortune, Gold, Gold), alice.discard.defs())
	}

	// ---- Castles ----

	@Test
	fun `Humble Castle makes $1 and is worth 1 VP per Castle, King's Castle 2`() {
		play(HumbleCastle)
		assertEquals(1, turn.coins)
		game.put(alice.deck, HumbleCastle, KingsCastle, Estate)
		assertEquals(3 + 3 + 6 + 1, game.score(alice), "three Castles: each Humble Castle 3, the King's Castle 6; and an Estate")
	}

	@Test
	fun `Crumbling Castle gained or trashed gives +1 VP and gains a Silver`() = runBlocking {
		uncover("Castles", 2)
		alice.gains(CrumblingCastle)
		assertEquals(1, alice.vpTokens)
		assertEquals(listOf<CardDef>(CrumblingCastle, Silver), alice.discard.defs())
		scopeOf(alice).trash(alice.discard.first())
		assertEquals(2, alice.vpTokens)
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs())
	}

	@Test
	fun `Small Castle trashes itself to gain a Castle`() {
		alice.script.pick(SmallCastle)
		alice.script.pick(HumbleCastle)
		play(SmallCastle)
		assertEquals(listOf<CardDef>(SmallCastle), game.trash.defs())
		assertEquals(listOf<CardDef>(HumbleCastle), alice.discard.defs())
	}

	@Test
	fun `Small Castle may trash a Castle from the hand instead`() {
		game.put(alice.hand, KingsCastle)
		alice.script.pick(KingsCastle)
		alice.script.pick(HumbleCastle)
		play(SmallCastle)
		assertEquals(listOf<CardDef>(SmallCastle), alice.inPlay.defs())
		assertEquals(listOf<CardDef>(KingsCastle), game.trash.defs())
	}

	@Test
	fun `Small Castle played twice by Throne Room may trash only a Castle from the hand the second time`() {
		game.put(alice.hand, SmallCastle, KingsCastle)
		alice.script.pick(SmallCastle) // for Throne Room
		alice.script.pick(SmallCastle)
		alice.script.pick(HumbleCastle)
		alice.script.pickNothing() // the King's Castle stays
		play(ThroneRoom)
		assertEquals(listOf<CardDef>(SmallCastle), game.trash.defs())
		assertEquals(listOf<CardDef>(KingsCastle), alice.hand.defs())
		assertEquals(listOf<CardDef>(HumbleCastle), alice.discard.defs())
	}

	@Test
	fun `Haunted Castle gained on your turn gains a Gold, and others with 5 or more cards put 2 onto their deck`() = runBlocking {
		uncover("Castles", 5)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Copper)
		bob.script.pick(Copper, Estate)
		bob.script.order(Estate, Copper)
		alice.gains(HauntedCastle)
		assertEquals(listOf<CardDef>(HauntedCastle, Gold), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Estate), bob.deck.defs(), "the Estate on top")
		assertEquals(4, carol.hand.size)
	}

	@Test
	fun `Haunted Castle gained on another player's turn does nothing more`() = runBlocking {
		uncover("Castles", 5)
		turn.cleanUp()
		game.beginTurn(bob)
		game.put(carol.hand, Copper, Copper, Copper, Copper, Copper)
		alice.gains(HauntedCastle)
		assertEquals(listOf<CardDef>(HauntedCastle), alice.discard.defs())
		assertEquals(5, carol.hand.size)
	}

	@Test
	fun `Opulent Castle gives +$2 per Victory card discarded`() {
		game.put(alice.hand, Estate, Duchy, Copper)
		alice.script.pick(Estate, Duchy)
		play(OpulentCastle)
		assertEquals(4, turn.coins)
		assertEquals(listOf<CardDef>(Estate, Duchy), alice.discard.defs())
	}

	@Test
	fun `Sprawling Castle gains a Duchy or 3 Estates`() = runBlocking {
		uncover("Castles", 8)
		alice.script.option(SprawlingCastle.Choice.ESTATES.label)
		alice.gains(SprawlingCastle)
		assertEquals(listOf<CardDef>(SprawlingCastle, Estate, Estate, Estate), alice.discard.defs())
	}

	@Test
	fun `Grand Castle gives +1 VP per Victory card in the hand and in anyone's play area`() = runBlocking {
		uncover("Castles", 9)
		game.put(alice.hand, Estate, Duchy, Copper)
		game.put(alice.inPlay, HumbleCastle)
		game.put(bob.inPlay, Estate)
		alice.gains(GrandCastle)
		assertEquals(4, alice.vpTokens)
		assertTrue(game.log.any { it is GameEvent.Revealed && it.wholeHand })
	}
}
