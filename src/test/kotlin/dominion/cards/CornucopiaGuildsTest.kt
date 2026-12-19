package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Sight
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Cornucopia & Guilds cards that needed little from the engine: the ones counting differently
 * named cards (Menagerie, Shop, Carnival, Horn of Plenty, Hunting Party, Fairgrounds), Farmhands'
 * play at the start of the next turn, and Hamlet, Advisor, Remake, Jester, Journeyman and
 * Soothsayer. Alice plays them on her turn; Bob and Carol are the other players.
 */
class CornucopiaGuildsTest : CardTest(players = 3, kingdom = listOf(Farmhands, Artisan, Village)) {

	/** Ends Alice's turn and starts her next one (skipping the others' turns, which nothing here needs). */
	private fun nextTurn(): Turn = runBlocking {
		turn.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	/** Empties the Supply pile of [card]. */
	private fun emptyPile(card: CardDef) {
		for (c in game.supply.pileNamed(card.name)!!.toList()) game.trash(c)
	}

	// ---- Hamlet ----

	@Test
	fun `Hamlet may discard a card for +1 Action and another for +1 Buy`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate, Curse)
		val actions = turn.actions
		val buys = turn.buys
		alice.script.pick(Estate) // for +1 Action
		alice.script.pick(Curse) // for +1 Buy
		play(Hamlet)
		assertEquals(actions + 2, turn.actions)
		assertEquals(buys + 1, turn.buys)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `Hamlet's discards are each optional, and no discard means no bonus`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		val actions = turn.actions
		val buys = turn.buys
		alice.script.pickNothing()
		alice.script.pick(Estate) // only for the Buy
		play(Hamlet)
		assertEquals(actions + 1, turn.actions)
		assertEquals(buys + 1, turn.buys)
	}

	// ---- Menagerie ----

	@Test
	fun `Menagerie draws 3 when no two cards in hand share a name`() {
		game.put(alice.deck, *Array(5) { Copper })
		game.put(alice.hand, Copper, Silver, Estate)
		play(Menagerie)
		assertEquals(6, alice.hand.size)
	}

	@Test
	fun `Menagerie draws 1 when two cards in hand share a name`() {
		game.put(alice.deck, *Array(5) { Copper })
		game.put(alice.hand, Copper, Copper, Estate)
		play(Menagerie)
		assertEquals(4, alice.hand.size)
	}

	@Test
	fun `Menagerie with an empty hand draws 3`() {
		game.put(alice.deck, *Array(5) { Copper })
		play(Menagerie)
		assertEquals(3, alice.hand.size)
	}

	// ---- Shop ----

	@Test
	fun `Shop plays an Action from hand that has no copy in play, using no Action`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Village)
		val actions = turn.actions
		alice.script.pick(Village)
		play(Shop)
		assertEquals(1, turn.coins)
		assertEquals(actions + 2, turn.actions, "Village's +2 Actions; Shop's play of it cost nothing")
		assertEquals(listOf<CardDef>(Shop, Village), alice.inPlay.defs())
	}

	@Test
	fun `Shop doesn't offer a card with a copy in play, Shop included`() {
		game.put(alice.deck, Copper)
		game.put(alice.inPlay, Village)
		game.put(alice.hand, Village, Shop) // neither can be played: one Village and one Shop are in play
		play(Shop)
		assertEquals(setOf<CardDef>(Village, Shop, Copper), alice.hand.defs().toSet())
	}

	// ---- Advisor ----

	@Test
	fun `Advisor's left-hand player picks one of the 3 revealed cards to discard, the rest go into hand`() {
		game.put(alice.deck, Copper, Silver, Gold)
		val actions = turn.actions
		bob.script.pick(Gold)
		play(Advisor)
		assertEquals(actions + 1, turn.actions)
		assertEquals(setOf<CardDef>(Copper, Silver), alice.hand.defs().toSet())
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
		assertEquals(listOf("Choose a card Alice revealed for Alice to discard"), bob.script.prompts)
	}

	@Test
	fun `with only one card to reveal, Advisor's discard takes it`() {
		game.put(alice.deck, Gold)
		bob.script.pick(Gold)
		play(Advisor)
		assertTrue(alice.hand.isEmpty())
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
	}

	// ---- Farmhands ----

	@Test
	fun `gaining Farmhands may set aside an Action from hand, played at the start of the next turn using no Action`() {
		repeat(10) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Smithy, Estate)
		alice.script.pick(Smithy) // set it aside
		runBlocking { alice.gains(Farmhands) }
		assertEquals(listOf<CardDef>(Estate), alice.hand.defs())
		val next = nextTurn()
		assertEquals(listOf<CardDef>(Smithy), alice.inPlay.defs())
		assertEquals(5 + 3, alice.hand.size, "Clean-up's 5, then Smithy's 3")
		assertEquals(1, next.actions, "playing it used no Action")
	}

	@Test
	fun `a Treasure set aside by Farmhands makes its $ at the start of the next turn`() {
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		runBlocking { alice.gains(Farmhands) }
		val next = nextTurn()
		assertEquals(2, next.coins)
		assertEquals(listOf<CardDef>(Silver), alice.inPlay.defs())
	}

	@Test
	fun `Farmhands' set-aside is optional, and only Actions and Treasures are offered`() {
		game.put(alice.hand, Estate, Copper)
		alice.script.pickNothing()
		runBlocking { alice.gains(Farmhands) }
		assertEquals(listOf<CardDef>(Estate, Copper), alice.hand.defs())
	}

	@Test
	fun `with no Action or Treasure in hand, gaining Farmhands asks nothing`() {
		game.put(alice.hand, Estate)
		runBlocking { alice.gains(Farmhands) }
		assertEquals(listOf<CardDef>(Estate), alice.hand.defs())
	}

	@Test
	fun `a Farmhands gained on someone else's turn plays its card at the start of its owner's next turn`() {
		game.put(bob.hand, Silver)
		bob.script.pick(Silver)
		runBlocking { bob.gains(Farmhands) }
		val alicesNext = nextTurn()
		assertEquals(0, alicesNext.coins, "not on Alice's turn")
		runBlocking { alicesNext.cleanUp() }
		val bobs = game.beginTurn(bob).also { runBlocking { it.startOfTurn() } }
		assertEquals(2, bobs.coins)
		assertEquals(listOf<CardDef>(Silver), bob.inPlay.defs())
	}

	@Test
	fun `a Duration Farmhands plays at the start of a turn does its next-turn part on the turn after, not that one`() {
		repeat(20) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Caravan)
		alice.script.pick(Caravan)
		runBlocking { alice.gains(Farmhands) }
		nextTurn()
		assertEquals(5 + 1, alice.hand.size, "Caravan's +1 Card now, but not its next-turn card")
		assertEquals(listOf<CardDef>(Caravan), alice.inPlay.defs())
		nextTurn()
		assertEquals(5 + 1, alice.hand.size, "its next-turn card")
		assertEquals(listOf<CardDef>(Caravan), alice.inPlay.defs(), "discarded only in this turn's Clean-up")
	}

	@Test
	fun `two cards set aside by Farmhands are played in the order their owner chooses`() {
		repeat(10) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Smithy, Village)
		alice.script.pick(Smithy)
		runBlocking { alice.gains(Farmhands) }
		alice.script.pick(Village)
		runBlocking { alice.gains(Farmhands) }
		alice.script.response(Village) // play Village first
		nextTurn()
		assertEquals(listOf<CardDef>(Village, Smithy), alice.inPlay.defs())
	}

	@Test
	fun `two copies of one card set aside by Farmhands need no choice`() {
		repeat(10) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Smithy, Smithy)
		alice.script.pick(Smithy)
		runBlocking { alice.gains(Farmhands) }
		alice.script.pick(Smithy)
		runBlocking { alice.gains(Farmhands) }
		nextTurn()
		assertEquals(listOf<CardDef>(Smithy, Smithy), alice.inPlay.defs())
	}

	@Test
	fun `a Farmhands gained to the hand can set itself aside`() {
		repeat(10) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Estate)
		alice.script.pick(Farmhands) // Artisan gains it to her hand
		alice.script.pick(Farmhands) // Farmhands sets itself aside
		alice.script.pick(Estate) // Artisan puts a card from her hand onto her deck
		play(Artisan)
		assertEquals(Estate, alice.deck.top?.def)
		val next = nextTurn()
		assertTrue(Farmhands in alice.inPlay)
		assertEquals(1 + 2, next.actions, "Farmhands' +2 Actions")
	}

	@Test
	fun `everyone sees which card Farmhands set aside`() {
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		runBlocking { alice.gains(Farmhands) }
		val seenByBob = game.log.map(Sight(bob.id)::see)
		assertTrue(seenByBob.any { it is GameEvent.Moved && it.reason == MoveReason.SET_ASIDE && it.card.def == Silver })
	}

	// ---- Remake ----

	@Test
	fun `Remake trashes and gains twice, each gain costing exactly $1 more`() {
		game.put(alice.hand, Estate, Silver)
		alice.script.pick(Estate) // trash
		alice.script.pick(Silver) // gain: exactly $3
		alice.script.pick(Silver) // trash
		alice.script.pick(Farmhands) // gain: exactly $4 (the hand is empty now, so Farmhands asks nothing)
		play(Remake)
		assertEquals(setOf<CardDef>(Estate, Silver), game.trash.defs().toSet())
		assertEquals(setOf<CardDef>(Silver, Farmhands), alice.discard.defs().toSet())
	}

	@Test
	fun `Remake goes one card at a time, so the first gain's abilities come before the second trash`() {
		game.put(alice.hand, Silver, Smithy)
		alice.script.pick(Silver) // trash
		alice.script.pick(Farmhands) // gain
		alice.script.pick(Smithy) // Farmhands sets Smithy aside: now the hand is empty
		play(Remake) // so the second time there's nothing to trash
		assertEquals(listOf<CardDef>(Silver), game.trash.defs())
	}

	@Test
	fun `Remake gains nothing when nothing costs exactly $1 more`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper) // nothing costs $1, so no gain is asked
		play(Remake)
		assertEquals(listOf<CardDef>(Copper), game.trash.defs())
		assertTrue(alice.discard.isEmpty())
	}

	// ---- Carnival ----

	@Test
	fun `Carnival takes one of each differently named card of the top 4, and discards the rest`() {
		game.put(alice.deck, Estate, Silver, Copper, Copper)
		play(Carnival)
		assertEquals(setOf<CardDef>(Copper, Silver, Estate), alice.hand.defs().toSet())
		assertEquals(3, alice.hand.size)
		assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
	}

	@Test
	fun `Carnival with fewer than 4 cards takes what there is`() {
		game.put(alice.deck, Gold)
		play(Carnival)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
	}

	// ---- Horn of Plenty ----

	@Test
	fun `Horn of Plenty gains a card costing up to $1 per differently named card in play, counting itself`() {
		game.put(alice.inPlay, Copper, Copper, Silver)
		alice.script.pick(Silver) // up to $3: Copper, Silver and Horn of Plenty
		play(HornOfPlenty)
		assertEquals(0, turn.coins, "it makes no \$")
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
		assertTrue(HornOfPlenty in alice.inPlay)
	}

	@Test
	fun `Horn of Plenty is trashed when it gains a Victory card`() {
		game.put(alice.inPlay, Copper)
		alice.script.pick(Estate)
		play(HornOfPlenty)
		assertEquals(listOf<CardDef>(HornOfPlenty), game.trash.defs())
	}

	@Test
	fun `Horn of Plenty is trashed even if Watchtower moved the Victory card it gained`() {
		game.put(alice.inPlay, Copper)
		game.put(alice.hand, Watchtower)
		alice.script.pick(Estate)
		alice.script.response(Watchtower) // reveal it
		alice.script.yes() // trash the Estate
		play(HornOfPlenty)
		assertEquals(setOf<CardDef>(Estate, HornOfPlenty), game.trash.defs().toSet())
	}

	@Test
	fun `Horn of Plenty played twice by Tiara counts again, without itself once trashed`() {
		game.put(alice.hand, HornOfPlenty)
		alice.script.pick(HornOfPlenty) // Tiara plays it twice
		alice.script.pick(Estate) // up to $2: Tiara and Horn of Plenty
		alice.script.no() // Tiara: don't put the Estate onto the deck
		alice.script.pick(Copper) // up to $1: Tiara alone
		alice.script.no() // nor the Copper
		play(Tiara)
		assertEquals(listOf<CardDef>(HornOfPlenty), game.trash.defs())
		assertEquals(setOf<CardDef>(Estate, Copper), alice.discard.defs().toSet())
	}

	// ---- Hunting Party ----

	@Test
	fun `Hunting Party draws, then digs for a card that isn't a copy of one in hand`() {
		game.put(alice.deck, Gold, Silver, Copper, Estate) // Estate is drawn first
		game.put(alice.hand, Copper, Silver)
		val actions = turn.actions
		play(HuntingParty)
		assertEquals(actions + 1, turn.actions)
		assertEquals(setOf<CardDef>(Copper, Silver, Estate, Gold), alice.hand.defs().toSet())
		assertEquals(setOf<CardDef>(Copper, Silver), alice.discard.defs().toSet())
	}

	@Test
	fun `Hunting Party finding nothing new discards everything it revealed`() {
		game.put(alice.deck, Copper, Copper, Estate)
		game.put(alice.hand, Copper)
		play(HuntingParty) // draws the Estate; then only Coppers
		assertEquals(setOf<CardDef>(Copper, Estate), alice.hand.defs().toSet())
		assertEquals(listOf<CardDef>(Copper, Copper), alice.discard.defs())
	}

	// ---- Jester ----

	@Test
	fun `Jester gives a Curse for a discarded Victory card`() {
		game.put(bob.deck, Estate)
		play(Jester)
		assertEquals(2, turn.coins)
		assertEquals(setOf<CardDef>(Estate, Curse), bob.discard.defs().toSet())
	}

	@Test
	fun `for anything else, Jester's player chooses who gains a copy`() {
		game.put(bob.deck, Silver)
		game.put(carol.deck, Gold)
		alice.script.option(Jester.Choice.THEY_GAIN) // Bob's Silver
		alice.script.option(Jester.Choice.YOU_GAIN) // Carol's Gold
		play(Jester)
		assertEquals(listOf<CardDef>(Silver, Silver), bob.discard.defs())
		assertEquals(listOf<CardDef>(Gold), carol.discard.defs())
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
	}

	@Test
	fun `Jester asks nothing when the discarded card has no copy in the Supply`() {
		game.put(bob.deck, Smithy) // not in this kingdom
		emptyPile(Silver)
		game.put(carol.deck, Silver)
		play(Jester)
		assertEquals(listOf<CardDef>(Smithy), bob.discard.defs())
		assertEquals(listOf<CardDef>(Silver), carol.discard.defs())
	}

	// ---- Journeyman ----

	@Test
	fun `Journeyman takes the first 3 cards without the named name, and discards the rest`() {
		game.put(alice.deck, Gold, Copper, Estate, Copper, Silver, Copper) // top: Copper, Silver, Copper, Estate…
		alice.script.name(Copper)
		play(Journeyman)
		assertEquals(setOf<CardDef>(Silver, Estate, Gold), alice.hand.defs().toSet())
		assertEquals(listOf<CardDef>(Copper, Copper, Copper), alice.discard.defs())
	}

	@Test
	fun `Journeyman with too few other cards takes what it finds`() {
		game.put(alice.deck, Copper, Silver)
		alice.script.name(Copper)
		play(Journeyman)
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
		assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
	}

	// ---- Soothsayer ----

	@Test
	fun `Soothsayer gains a Gold, and each other player gains a Curse and draws a card`() {
		game.put(bob.deck, Copper)
		game.put(carol.deck, Copper)
		play(Soothsayer)
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
		for (other in listOf(bob, carol)) {
			assertEquals(listOf<CardDef>(Curse), other.discard.defs())
			assertEquals(listOf<CardDef>(Copper), other.hand.defs())
		}
	}

	@Test
	fun `a player who gains no Curse draws nothing from Soothsayer`() {
		emptyPile(Curse)
		game.put(bob.deck, Copper)
		play(Soothsayer)
		assertTrue(bob.hand.isEmpty())
	}

	@Test
	fun `a Curse that Watchtower trashes was still gained, so Soothsayer's victim draws`() {
		game.put(bob.deck, Copper)
		game.put(bob.hand, Watchtower)
		bob.script.response(Watchtower)
		bob.script.yes() // trash it
		play(Soothsayer)
		assertEquals(listOf<CardDef>(Curse), game.trash.defs())
		assertEquals(setOf<CardDef>(Watchtower, Copper), bob.hand.defs().toSet())
	}

	// ---- Fairgrounds ----

	@Test
	fun `Fairgrounds is worth 2 VP per 5 differently named cards, rounded down, counting itself`() {
		game.put(alice.deck, Fairgrounds, Copper, Silver, Gold, Estate, Copper) // 5 names
		assertEquals(2 + 1, game.score(alice), "Fairgrounds 2, Estate 1")
		game.put(alice.discard, Duchy, Village, Smithy, Smithy) // 8 names
		assertEquals(2 + 1 + 3, game.score(alice))
		game.put(alice.discard, Province, Curse) // 10 names
		assertEquals(4 + 1 + 3 + 6 - 1, game.score(alice))
	}
}
