package dominion.cards

import dominion.cli.describe
import dominion.game.CardDef
import dominion.game.CardRule
import dominion.game.CardTest
import dominion.game.Event
import dominion.game.EventScope
import dominion.game.GameEvent
import dominion.game.JourneyToken
import dominion.game.MinusCardToken
import dominion.game.MinusCoinToken
import dominion.game.Player
import dominion.game.defs
import dominion.game.put
import dominion.game.readable
import dominion.game.script
import dominion.game.scriptedGame
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The Adventures Events (round 5 in IDEAS.md), bought in Alice's Buy phase. The game has all 13,
 * so each buy question offers every one she can afford, and Copper is always a card she could
 * buy: so while she has a Buy left, she's asked again, and her script ends with `pickNothing()`.
 *
 * Rules: § "Events and Projects", and each Event's Card Reference entry.
 */
class EventsTest : CardTest(players = 3, kingdom = listOf(Bridge, Village, Smithy, Militia, Outpost, Moat, Mandarin), events = ADVENTURES_EVENTS) {
	/** Alice's Buy phase with $[coins] and [buys] Buys, and no Treasures in hand: her script says what she buys. */
	private fun buyPhase(coins: Int, buys: Int = 1) = runBlocking {
		turn.record.coins = coins
		turn.record.buys = buys
		turn.buyPhase()
	}

	/** The Events Alice was offered at her last buy question. */
	private fun lastOffered(): List<Event> = alice.script.buyChoices.last().events

	private fun cleanUp() = runBlocking { turn.cleanUp() }

	private fun minusCoinTokenHeld(player: Player) = player.extensions.get<MinusCoinToken>()?.held == true

	private fun minusCardTokenOnDeck(player: Player) = player.extensions.get<MinusCardToken>()?.onDeck == true

	// ---- Buying Events ----

	@Test
	fun `buying an Event uses a Buy and its cost, and isn't buying a card`() {
		alice.script.buy(Expedition)
		alice.script.pickNothing()
		buyPhase(coins = 5, buys = 2)
		assertEquals(2, turn.coins)
		assertEquals(1, turn.buys)
		assertTrue(game.log.any { it is GameEvent.EventBought && it.event == Expedition })
		assertTrue(game.log.none { it is GameEvent.Bought }, "no card was bought")
		assertTrue(alice.discard.isEmpty(), "nor gained")
	}

	@Test
	fun `the buy question offers the cards and the Events that can be afforded`() {
		alice.script.pickNothing()
		buyPhase(coins = 2)
		val choice = alice.script.buyChoices.single()
		assertEquals(listOf(Alms, Borrow, Quest, Save, ScoutingParty, TravellingFair), choice.events)
		assertTrue(choice.cards.all { game.costOf(it.def).coins <= 2 } && Moat in choice.cards.defs())
	}

	@Test
	fun `an Event's cost isn't lowered by Bridge, since it isn't a card`() {
		play(Bridge) // +1 Buy, +$1, cards cost $1 less
		alice.script.pickNothing()
		buyPhase(coins = 2)
		assertFalse(Expedition in lastOffered(), "Expedition still costs \$3")
		assertTrue(Village in alice.script.buyChoices.last().cards.defs(), "while Village costs \$2 now")
	}

	@Test
	fun `an Event can be bought as often as there are Buys, unless it's once per turn`() {
		alice.script.buy(Borrow) // +1 Buy, so still 2
		alice.script.buy(Quest)
		alice.script.option(Quest.Choice.NOTHING)
		alice.script.buy(Quest)
		alice.script.option(Quest.Choice.NOTHING)
		buyPhase(coins = 0, buys = 2)
		val (afterBorrow, afterQuest) = alice.script.buyChoices.drop(1)
		assertFalse(Borrow in afterBorrow.events)
		assertTrue(Quest in afterQuest.events)
		assertEquals(0, turn.buys)
	}

	// ---- Each Event ----

	@Test
	fun `Alms gains a card costing up to $4 with no Treasures in play`() {
		alice.script.buy(Alms)
		alice.script.pick(Smithy)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Smithy), alice.discard.defs())
	}

	@Test
	fun `Alms gains nothing with a Treasure in play`() {
		game.put(alice.inPlay, Copper)
		alice.script.buy(Alms)
		buyPhase(coins = 0)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Ball takes the -$1 token and gains 2 cards, even if the token was already taken`() {
		alice.extensions.getOrPut(::MinusCoinToken).held = true
		alice.script.buy(Ball)
		alice.script.pick(Smithy)
		alice.script.pick(Silver)
		buyPhase(coins = 5)
		assertTrue(minusCoinTokenHeld(alice))
		assertEquals(listOf<CardDef>(Smithy, Silver), alice.discard.defs())
	}

	@Test
	fun `Bonfire trashes up to 2 Coppers from play, and only Coppers`() {
		game.put(alice.inPlay, Copper, Silver, Copper, Copper)
		alice.script.buy(Bonfire)
		alice.script.pick(Copper, Copper)
		buyPhase(coins = 3)
		assertEquals(listOf<CardDef>(Copper, Copper), game.trash.defs())
		assertEquals(listOf<CardDef>(Silver, Copper), alice.inPlay.defs())
	}

	@Test
	fun `Borrow gives +$1 for putting the -1 Card token on the deck, but nothing if it's there already`() {
		alice.script.buy(Borrow)
		alice.script.pickNothing()
		buyPhase(coins = 0)
		assertTrue(minusCardTokenOnDeck(alice))
		assertEquals(1, turn.coins)
		assertEquals(1, turn.buys, "its +1 Buy makes up for the Buy it took")
	}

	@Test
	fun `Borrow with the -1 Card token already on the deck gives only +1 Buy`() {
		alice.extensions.getOrPut(::MinusCardToken).onDeck = true
		alice.script.buy(Borrow)
		alice.script.pickNothing()
		buyPhase(coins = 0)
		assertEquals(0, turn.coins)
		assertEquals(1, turn.buys)
	}

	@Test
	fun `Expedition draws 2 more in Clean-up, and twice, 4 more`() {
		repeat(12) { game.put(alice.deck, Copper) }
		alice.script.buy(Expedition)
		alice.script.buy(Expedition)
		buyPhase(coins = 6, buys = 2)
		cleanUp()
		assertEquals(9, alice.hand.size)
	}

	@Test
	fun `Expedition adds its 2 to Outpost's 3`() {
		repeat(12) { game.put(alice.deck, Copper) }
		play(Outpost)
		alice.script.buy(Expedition)
		buyPhase(coins = 3)
		cleanUp()
		assertEquals(5, alice.hand.size)
	}

	@Test
	fun `Expedition says what it does while it lasts`() {
		alice.script.buy(Expedition)
		buyPhase(coins = 3)
		assertEquals(listOf("This turn: Alice's Clean-up draws 2 more cards (Alice's Expedition)"), game.abilities.toList().map { readable(describe(it)) { seat -> game.players[seat].name } })
	}

	@Test
	fun `Pilgrimage turns the Journey token face down, and then gains nothing`() {
		game.put(alice.inPlay, Village, Smithy)
		alice.script.buy(Pilgrimage)
		buyPhase(coins = 4)
		assertFalse(alice.extensions.getOrPut(::JourneyToken).faceUp)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Pilgrimage turning the token face up gains a copy of up to 3 different cards in play, from the Supply only`() {
		alice.extensions.getOrPut(::JourneyToken).turnOver()
		game.put(alice.inPlay, Village, Copper, Copper, Spoils, Smithy)
		alice.script.buy(Pilgrimage)
		alice.script.pick(Village, Spoils, Copper)
		buyPhase(coins = 4)
		assertTrue(alice.extensions.getOrPut(::JourneyToken).faceUp)
		assertEquals(listOf<CardDef>(Village, Copper), alice.discard.defs(), "Spoils' pile isn't in this game, so there's no Spoils to gain")
	}

	@Test
	fun `Pilgrimage offers every card in play, for a choice of differently named ones`() {
		alice.extensions.getOrPut(::JourneyToken).turnOver()
		game.put(alice.inPlay, Gold, Gold, Village)
		alice.script.buy(Pilgrimage)
		alice.script.pick(Gold, Village)
		buyPhase(coins = 4)
		val choice = alice.script.cardChoices.single()
		assertEquals(3, choice.options.size, "both Golds, so either can be picked")
		assertEquals(CardRule.DifferentNames, choice.rule)
		assertEquals(2, choice.max, "only 2 names among them")
		assertEquals(listOf<CardDef>(Gold, Village), alice.discard.defs())
	}

	@Test
	fun `Pilgrimage refuses two cards with the same name`() {
		alice.extensions.getOrPut(::JourneyToken).turnOver()
		game.put(alice.inPlay, Gold, Gold, Village)
		alice.script.buy(Pilgrimage)
		alice.script.pick(Gold, Gold)
		val refused = assertFailsWith<IllegalArgumentException> { buyPhase(coins = 4) }
		assertContains(refused.message.orEmpty(), "Gold is chosen twice")
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Pilgrimage gains the copies in the order the cards were named, not the order they're in play`() {
		alice.extensions.getOrPut(::JourneyToken).turnOver()
		game.put(alice.inPlay, Village, Smithy, Copper)
		alice.script.buy(Pilgrimage)
		alice.script.pick(Copper, Smithy, Village)
		buyPhase(coins = 4)
		assertEquals(listOf<CardDef>(Copper, Smithy, Village), alice.discard.defs(), "the first gained at the bottom")
	}

	@Test
	fun `Pilgrimage still gains a copy of a Treasure that an earlier gain took out of play (Pilgrimage 4)`() {
		alice.extensions.getOrPut(::JourneyToken).turnOver()
		val silver = game.put(alice.inPlay, Mandarin, Silver)[1]
		alice.script.buy(Pilgrimage)
		alice.script.pick(Mandarin, Silver)
		buyPhase(coins = 4)
		assertEquals(silver, alice.deck.top, "gaining Mandarin put the Silver in play onto the deck")
		assertEquals(listOf<CardDef>(Mandarin, Silver), alice.discard.defs(), "and a copy of it was still gained")
	}

	@Test
	fun `Quest gains a Gold for an Attack discarded`() {
		game.put(alice.hand, Militia, Estate)
		alice.script.buy(Quest)
		alice.script.option(Quest.Choice.ATTACK)
		alice.script.pick(Militia)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Militia, Gold), alice.discard.defs())
	}

	@Test
	fun `Quest discards what Curses it can, but gains a Gold only for 2`() {
		game.put(alice.hand, Curse, Estate)
		alice.script.buy(Quest)
		alice.script.option(Quest.Choice.CURSES)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Curse), alice.discard.defs())
	}

	@Test
	fun `Quest gains a Gold for 6 cards, but discarding the 5 there are isn't enough`() {
		game.put(alice.hand, Estate, Estate, Curse, Smithy, Village, Duchy, Estate)
		alice.script.buy(Quest)
		alice.script.option(Quest.Choice.SIX_CARDS)
		alice.script.pick(Estate, Estate, Curse, Smithy, Village, Duchy)
		alice.script.buy(Quest)
		alice.script.option(Quest.Choice.SIX_CARDS)
		alice.script.pick(Estate) // all there is left
		buyPhase(coins = 0, buys = 2)
		assertEquals(listOf<CardDef>(Estate, Estate, Curse, Smithy, Village, Duchy, Gold, Estate), alice.discard.defs())
	}

	@Test
	fun `Raid gains a Silver per Silver in play, and isn't an Attack, so Moat isn't revealed`() {
		game.put(alice.inPlay, Silver, Silver, Copper)
		game.put(bob.hand, Moat)
		alice.script.buy(Raid)
		buyPhase(coins = 5)
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs())
		assertTrue(minusCardTokenOnDeck(bob) && minusCardTokenOnDeck(carol))
		assertFalse(minusCardTokenOnDeck(alice))
	}

	@Test
	fun `Save keeps the Buys as they were, and puts the card back in hand after Clean-up draws`() {
		repeat(5) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Village, Estate)
		alice.script.buy(Save)
		alice.script.pick(Village)
		alice.script.pickNothing()
		buyPhase(coins = 1)
		assertEquals(1, turn.buys)
		assertEquals(listOf<CardDef>(Estate), alice.hand.defs())
		cleanUp()
		assertEquals(listOf<CardDef>(Copper, Copper, Copper, Copper, Copper, Village), alice.hand.defs())
	}

	@Test
	fun `Scouting Party gives +1 Buy, and discards 3 of the top 5 cards`() {
		game.put(alice.deck, Estate, Gold, Curse, Silver, Duchy, Copper) // Copper on top: Duchy to Copper are looked at
		alice.script.buy(ScoutingParty)
		alice.script.pick(Duchy, Curse, Copper)
		alice.script.order(Silver, Gold)
		alice.script.pickNothing()
		buyPhase(coins = 2)
		assertEquals(listOf<CardDef>(Duchy, Curse, Copper), alice.discard.defs())
		assertEquals(listOf<CardDef>(Estate, Gold, Silver), alice.deck.defs(), "Silver on top")
		assertEquals(1, turn.buys)
	}

	@Test
	fun `Scouting Party with only 2 cards to look at discards them both`() {
		game.put(alice.deck, Estate, Copper)
		alice.script.buy(ScoutingParty)
		alice.script.pick(Estate, Copper)
		alice.script.pickNothing()
		buyPhase(coins = 2)
		assertEquals(setOf<CardDef>(Estate, Copper), alice.discard.defs().toSet())
		assertTrue(alice.deck.isEmpty())
	}

	@Test
	fun `Trade gains a Silver per card trashed, all trashed first`() {
		game.put(alice.hand, Estate, Curse, Village)
		alice.script.buy(Trade)
		alice.script.pick(Estate, Curse)
		buyPhase(coins = 5)
		assertEquals(listOf<CardDef>(Estate, Curse), game.trash.defs())
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs())
	}

	@Test
	fun `Travelling Fair gives +2 Buys, and each card gained this turn may go onto the deck`() {
		alice.script.buy(TravellingFair)
		alice.script.pick(Silver)
		alice.script.yes()
		alice.script.pick(Copper)
		alice.script.no()
		buyPhase(coins = 5)
		assertEquals(listOf<CardDef>(Silver), alice.deck.defs())
		assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
	}
}

/**
 * Mission, played through whole turns as in [OutpostTest], since its extra turn comes between
 * turns. Alice's deck is all Copper.
 */
class MissionTest {
	private val game = scriptedGame(players = 2, kingdom = listOf(Village, Smithy), events = listOf(Mission))
	private val alice = game.players[0]
	private val bob = game.players[1]

	init {
		repeat(20) { game.put(alice.deck, Copper) }
	}

	@AfterTest
	fun everyScriptedAnswerWasUsed() {
		for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
	}

	private fun turns(): List<String> =
		game.log.filterIsInstance<GameEvent.TurnStarted>().map { game.player(it.player).name + if (it.extra) "+" else "" }

	@Test
	fun `Mission gives an extra turn in which only Events can be bought, and no third turn in a row`() {
		game.put(alice.hand, Gold, Silver)
		alice.script.pick(Gold, Silver)
		alice.script.buy(Mission)
		// The extra turn: 5 Coppers, and Mission again, which gives no third turn.
		alice.script.pick(Copper, Copper, Copper, Copper, Copper)
		alice.script.buy(Mission)
		bob.script.pickNothing()
		runBlocking {
			game.playTurn()
			game.playTurn()
		}
		assertEquals(listOf("Alice", "Alice+", "Bob"), turns())
		val (first, inExtraTurn) = alice.script.buyChoices
		assertTrue(first.cards.isNotEmpty())
		assertTrue(inExtraTurn.cards.isEmpty(), "no cards can be bought in the extra turn")
		assertEquals(listOf<Event>(Mission), inExtraTurn.events)
		assertTrue(bob.script.buyChoices.single().cards.isNotEmpty(), "the ban was only for Alice's extra turn")
	}
}

/** "Once per game", which no Event we have says yet (Menagerie's Seize the Day will): one made up here. */
class OncePerGameTest {
	private object Keepsake : Event("Keepsake", 0, Event.Limit.ONCE_PER_GAME) {
		override suspend fun EventScope.effect() {}
	}

	private val game = scriptedGame(players = 2, events = listOf(Keepsake))
	private val alice = game.players[0]
	private val bob = game.players[1]

	@Test
	fun `an Event bought once per game is offered to each player until they buy it, and never again`() = runBlocking {
		val first = game.beginTurn(alice)
		alice.script.buy(Keepsake)
		alice.script.pickNothing()
		first.record.buys = 2
		first.buyPhase()
		assertFalse(Keepsake in alice.script.buyChoices.last().events, "not again this turn")
		first.cleanUp()

		game.beginTurn(bob)
		assertTrue(game.canBuy(bob, Keepsake), "Bob hasn't bought it")
		game.beginTurn(alice)
		assertFalse(game.canBuy(alice, Keepsake), "nor again in a later turn")
	}
}
