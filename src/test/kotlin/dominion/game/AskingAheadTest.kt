package dominion.game

import dominion.cards.Bureaucrat
import dominion.cards.Clerk
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.GhostShip
import dominion.cards.Soldier
import dominion.cards.Village
import dominion.cards.YoungWitch
import dominion.cards.Mountebank
import dominion.cards.Torturer
import dominion.cards.HorseTraders
import dominion.cards.Moat
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Margrave
import dominion.cards.Militia
import dominion.cards.Silver
import dominion.cards.ThroneRoom
import dominion.cards.Tunnel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** When you discard this, each other player draws a card: a stand-in for a card that changes another player's hand. */
private object TestGift : CardDef("Test Gift", 2), WhenDiscardThis {
	override val optional = false

	override suspend fun PlayerScope.whenDiscardThis(card: Tracked) {
		for (other in others) other.draw(1)
	}
}

/** When you discard this, each other player discards the Silvers in their hand: a stand-in for one that takes a chosen card away. */
private object TestRaid : CardDef("Test Raid", 2), WhenDiscardThis {
	override val optional = false

	override suspend fun PlayerScope.whenDiscardThis(card: Tracked) {
		for (other in others) other.discardAll(other.hand.filter { it.def == Silver })
	}
}

/** When you discard this, each other player discards their Coppers and draws as many: a stand-in for one that changes a hand but not its size. */
private object TestSwap : CardDef("Test Swap", 2), WhenDiscardThis {
	override val optional = false

	override suspend fun PlayerScope.whenDiscardThis(card: Tracked) {
		for (other in others) other.draw(other.discardAll(other.hand.filter { it.def == Copper }).size)
	}
}

/**
 * An attack's victims are asked its question ahead ([PlayerScope.chooseAhead]): all of them
 * before any answer is carried out, the answers then carried out in turn order, and asked again
 * only if the question has changed by then.
 */
class AskingAheadTest : CardTest(kingdom = listOf(Militia, Tunnel, Margrave, ThroneRoom, Torturer, Mountebank, Bureaucrat, Clerk, GhostShip)) {
	/** Leaves [left] Curses in the Supply. */
	private fun cursesLeft(left: Int) {
		val pile = game.supply.pileNamed(Curse.name)!!
		for (curse in pile.toList().drop(left)) game.trash(curse)
	}

	private val discard2 = Torturer.Choice.DISCARD.label
	private val takeCurse = Torturer.Choice.CURSE.label

	@Test
	fun `Torturer asks every victim to choose at once, and tells their choices in turn order`() {
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(bob.hand, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Estate, Estate)
		bob.script.option(discard2)
		bob.script.pick(Estate, Estate)
		carol.script.option(takeCurse)
		val carolAsked = CompletableDeferred<Unit>()
		carol.script.whenAsked = { carolAsked.complete(Unit) }
		bob.script.beforeAnswering = { withTimeout(5_000) { carolAsked.await() } }

		play(Torturer)

		assertEquals(listOf<CardDef>(Copper, Copper), bob.hand.defs())
		assertEquals(listOf<CardDef>(Copper, Copper, Estate, Estate, Curse), carol.hand.defs())
		val told = game.log.filterIsInstance<GameEvent.OptionsChosen>().map { it.player }
		assertEquals(listOf(bob.id, carol.id), told)
	}

	@Test
	fun `if the Curses run out before their go, a Torturer victim who chose to discard may change their mind`() {
		game.put(alice.deck, Copper, Copper, Copper)
		cursesLeft(1)
		game.put(bob.hand, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Estate, Estate)
		bob.script.option(takeCurse) // takes the last Curse
		carol.script.option(discard2)
		carol.script.no() // doesn't keep it, now that a Curse costs nothing
		carol.script.option(takeCurse)

		play(Torturer)

		assertEquals(listOf<CardDef>(Copper, Copper, Estate, Estate, Curse), bob.hand.defs())
		assertEquals(listOf<CardDef>(Copper, Copper, Estate, Estate), carol.hand.defs(), "no Curse left to gain")
		assertTrue(carol.script.optionChoices[1].prompt.startsWith("Since you chose, the Curse pile has run out. Keep your choice (Discard 2 cards)?"))
	}

	@Test
	fun `a Torturer victim who chose the Curse isn't asked again when the Curses run out`() {
		game.put(alice.deck, Copper, Copper, Copper)
		cursesLeft(1)
		game.put(bob.hand, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Estate, Estate)
		bob.script.option(takeCurse)
		carol.script.option(takeCurse) // only got better: nothing to rethink

		play(Torturer)

		assertEquals(4, carol.hand.size)
		assertEquals(1, carol.script.optionChoices.size)
	}

	@Test
	fun `if the Curses run out before their go, a Mountebank victim who chose to discard a Curse is asked whether to keep that`() {
		cursesLeft(1)
		game.put(bob.hand, Copper)
		game.put(carol.hand, Curse, Copper)
		carol.script.pick(Curse)
		carol.script.yes() // keeps it: discards the Curse anyway

		play(Mountebank)

		assertEquals(listOf<CardDef>(Curse, Copper), bob.discard.defs(), "Bob had no Curse to discard: he gained the last one, and a Copper")
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
		assertTrue(carol.script.optionChoices.single().prompt.contains("the Curse pile has run out. Keep your choice (Curse)?"))
	}

	@Test
	fun `Militia asks every victim before anyone discards`() {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		bob.script.pick(Estate, Estate)
		carol.script.pick(Estate, Estate)
		var bobsHandWhenCarolWasAsked = 0
		carol.script.whenAsked = { bobsHandWhenCarolWasAsked = bob.hand.size }

		play(Militia)

		assertEquals(5, bobsHandWhenCarolWasAsked, "Bob hadn't discarded yet")
		assertEquals(3, bob.hand.size)
		assertEquals(3, carol.hand.size)
		val discardedTo = game.log.filterIsInstance<GameEvent.Moved>().map { it.to }.filter { it != alice.inPlay }
		assertEquals(listOf(bob.discard, bob.discard, carol.discard, carol.discard), discardedTo, "discards in turn order")
	}

	@Test
	fun `a victim is asked while the one before is still choosing`() {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		bob.script.pick(Estate, Estate)
		carol.script.pick(Estate, Estate)
		val carolAsked = CompletableDeferred<Unit>()
		carol.script.whenAsked = { carolAsked.complete(Unit) }
		// Bob answers only once Carol has been asked. Asked one at a time, he'd wait forever, so the timeout ends the test.
		bob.script.beforeAnswering = { withTimeout(5_000) { carolAsked.await() } }

		play(Militia)

		assertEquals(3, bob.hand.size)
		assertEquals(3, carol.hand.size)
	}

	@Test
	fun `everyone with a Reaction is asked whether to reveal it at once`() {
		game.put(bob.hand, Moat, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Moat, Copper, Copper, Copper, Estate)
		bob.script.pick(Moat)
		carol.script.pickNothing() // keeps Moat in hand
		carol.script.pick(Moat, Estate)
		val carolAsked = CompletableDeferred<Unit>()
		carol.script.whenAsked = { carolAsked.complete(Unit) }
		bob.script.beforeAnswering = { withTimeout(5_000) { carolAsked.await() } }

		play(Militia)

		assertEquals(5, bob.hand.size, "Moat kept Militia away")
		assertEquals(listOf<CardDef>(Copper, Copper, Copper), carol.hand.defs())
	}

	@Test
	fun `a player who reveals a Reaction asked ahead is asked again about the rest`() {
		game.put(bob.hand, HorseTraders, Moat, Copper, Copper, Copper)
		game.put(carol.hand, Moat, Copper, Copper)
		bob.script.pick(HorseTraders) // asked ahead
		bob.script.pick(Moat) // asked once the window comes back round to him
		carol.script.pick(Moat)

		play(Militia)

		assertEquals(listOf<CardDef>(Moat, Copper, Copper, Copper), bob.hand.defs())
		assertEquals(2, bob.script.cardChoices.size)
	}

	@Test
	fun `another victim's Tunnel doesn't change a later answer`() {
		game.put(bob.hand, Copper, Copper, Copper, Tunnel, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		bob.script.pick(Tunnel, Estate)
		carol.script.pick(Estate, Estate)
		bob.script.pick(Tunnel) // reveal it: gain a Gold

		play(Militia)

		assertEquals(listOf<CardDef>(Tunnel, Estate, Gold), bob.discard.defs())
		assertEquals(listOf<CardDef>(Estate, Estate), carol.discard.defs())
		assertEquals(1, carol.script.cardChoices.size, "Carol wasn't asked again")
	}

	@Test
	fun `a victim whose hand grows before their go is asked again`() {
		game.put(bob.hand, Copper, Copper, Copper, TestGift, Estate)
		game.put(carol.deck, Silver)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		bob.script.pick(TestGift, Estate)
		carol.script.pick(Estate, Estate)
		carol.script.pick(Estate, Estate, Silver) // asked again: now 6 cards, so 3 to discard

		play(Militia)

		assertEquals(listOf<CardDef>(Copper, Copper, Copper), carol.hand.defs())
		assertEquals(2, carol.script.cardChoices.size)
	}

	@Test
	fun `a victim whose hand changed but whose answer still fits is asked whether to keep it`() {
		game.put(bob.hand, Copper, Copper, Copper, TestSwap, Estate)
		game.put(carol.deck, Silver, Silver, Silver)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		bob.script.pick(TestSwap, Estate)
		carol.script.pick(Estate, Estate)
		carol.script.yes() // keep it

		play(Militia)

		assertEquals(listOf<CardDef>(Silver, Silver, Silver), carol.hand.defs())
		assertTrue(carol.script.optionChoices.single().prompt.contains("Keep your choice (Estate, Estate)?"))
	}

	@Test
	fun `a victim who doesn't keep their answer is asked again`() {
		game.put(bob.hand, Copper, Copper, Copper, TestSwap, Estate)
		game.put(carol.deck, Silver, Silver, Silver)
		game.put(carol.hand, Copper, Copper, Copper, Estate, Estate)
		bob.script.pick(TestSwap, Estate)
		carol.script.pick(Estate, Estate)
		carol.script.no()
		carol.script.pick(Silver, Estate)

		play(Militia)

		assertEquals(listOf<CardDef>(Estate, Silver, Silver), carol.hand.defs().sortedBy { it.name })
		assertTrue(carol.script.cardChoices.last().prompt.startsWith("Since you chose, the cards you chose from have changed."))
	}

	@Test
	fun `a victim whose chosen card is taken before their go is asked again`() {
		game.put(bob.hand, Copper, Copper, Copper, TestRaid, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Silver, Estate)
		bob.script.pick(TestRaid, Estate)
		carol.script.pick(Silver, Estate)
		carol.script.pick(Estate) // the Silver's gone: 4 cards, so 1 to discard

		play(Militia)

		assertEquals(listOf<CardDef>(Copper, Copper, Copper), carol.hand.defs())
		assertEquals(listOf<CardDef>(Silver, Estate), carol.discard.defs())
	}

	@Test
	fun `a victim with nothing to discard at first still discards if their hand grows before their go`() {
		game.put(bob.hand, Copper, Copper, Copper, TestGift, Estate)
		game.put(carol.deck, Silver)
		game.put(carol.hand, Copper, Copper, Copper)
		bob.script.pick(TestGift, Estate)
		carol.script.pick(Silver) // asked only at her go

		play(Militia)

		assertEquals(listOf<CardDef>(Copper, Copper, Copper), carol.hand.defs())
	}

	@Test
	fun `Margrave's victims each draw, in turn order, before anyone is asked to discard`() {
		game.put(bob.deck, Silver)
		game.put(carol.deck, Silver)
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(bob.hand, Copper, Copper, Copper)
		game.put(carol.hand, Copper, Copper, Copper)
		bob.script.pick(Silver)
		carol.script.pick(Silver)
		var bobsHandWhenCarolWasAsked = 0
		carol.script.whenAsked = { bobsHandWhenCarolWasAsked = bob.hand.size }

		play(Margrave)

		assertEquals(4, bobsHandWhenCarolWasAsked)
		assertEquals(3, bob.hand.size)
		assertEquals(3, carol.hand.size)
	}

	@Test
	fun `with Throne Room, each play of Militia asks its victims afresh`() {
		game.put(alice.hand, Militia)
		game.put(bob.hand, Copper, Copper, Copper, Estate, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Copper)
		alice.script.pick(Militia)
		bob.script.pick(Estate, Estate)
		carol.script.pick(Copper)

		play(ThroneRoom)

		assertEquals(3, bob.hand.size)
		assertEquals(3, carol.hand.size)
	}

	@Test
	fun `Bureaucrat asks every victim for a Victory card before anyone puts one on their deck`() {
		game.put(bob.hand, Copper, Estate, Duchy)
		game.put(carol.hand, Copper, Estate, Duchy)
		bob.script.pick(Duchy)
		carol.script.pick(Estate)
		var bobsDeckWhenCarolWasAsked = -1
		carol.script.whenAsked = { bobsDeckWhenCarolWasAsked = bob.deck.size }

		play(Bureaucrat)

		assertEquals(0, bobsDeckWhenCarolWasAsked, "Bob hadn't put his Duchy back yet")
		assertEquals(listOf<CardDef>(Duchy), bob.deck.defs())
		assertEquals(listOf<CardDef>(Estate), carol.deck.defs())
	}

	@Test
	fun `Clerk asks every victim with 5 cards before anyone puts one on their deck`() {
		game.put(bob.hand, Copper, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Copper, Copper, Copper, Copper, Estate)
		bob.script.pick(Estate)
		carol.script.pick(Estate)
		var bobsDeckWhenCarolWasAsked = -1
		carol.script.whenAsked = { bobsDeckWhenCarolWasAsked = bob.deck.size }

		play(Clerk)

		assertEquals(0, bobsDeckWhenCarolWasAsked)
		assertEquals(listOf<CardDef>(Estate), bob.deck.defs())
		assertEquals(listOf<CardDef>(Estate), carol.deck.defs())
	}

	@Test
	fun `Ghost Ship asks every victim which cards to put back before anyone does, and the order at their go`() {
		game.put(alice.deck, Copper, Copper)
		game.put(bob.hand, Copper, Copper, Copper, Estate, Duchy)
		game.put(carol.hand, Copper, Copper, Copper, Copper)
		bob.script.pick(Estate, Duchy)
		bob.script.order(Duchy, Estate)
		carol.script.pick(Copper)
		var bobsDeckWhenCarolWasAsked = -1
		carol.script.whenAsked = { bobsDeckWhenCarolWasAsked = bob.deck.size }

		play(GhostShip)

		assertEquals(0, bobsDeckWhenCarolWasAsked)
		assertEquals(Duchy, bob.deck.top?.def, "Duchy on top, as Bob chose")
		assertEquals(2, bob.deck.size)
		assertEquals(3, carol.hand.size)
	}

	@Test
	fun `Soldier asks every victim with 4 cards before anyone discards, and no one with fewer`() {
		game.put(bob.hand, Copper, Copper, Copper, Estate)
		game.put(carol.hand, Copper, Copper, Estate)
		bob.script.pick(Estate) // Carol, with 3, isn't asked

		play(Soldier)

		assertEquals(listOf<CardDef>(Estate), bob.discard.defs())
		assertEquals(3, carol.hand.size)
	}
}

/** Young Witch's victims, asked at once about the Bane (Village here: not a Reaction, so nothing else is asked). */
class AskingAheadBaneTest : CardTest(kingdom = listOf(YoungWitch), extraPiles = mapOf(YoungWitch.Bane to Village)) {
	@Test
	fun `Young Witch asks every victim whether to reveal the Bane before anyone gains a Curse`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate, Estate)
		game.put(bob.hand, Village)
		game.put(carol.hand, Village)
		alice.script.pick(Estate, Estate)
		bob.script.pickNothing() // takes the Curse
		carol.script.pick(Village)
		var bobsDiscardWhenCarolWasAsked = -1
		carol.script.whenAsked = { bobsDiscardWhenCarolWasAsked = bob.discard.size }

		play(YoungWitch)

		assertEquals(0, bobsDiscardWhenCarolWasAsked, "Bob hadn't gained his Curse yet")
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertTrue(carol.discard.isEmpty())
	}

	@Test
	fun `if the Curses run out before their go, a Young Witch victim who chose to reveal the Bane may think again`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate, Estate)
		val curses = game.supply.pileNamed(Curse.name)!!
		for (curse in curses.toList().drop(1)) game.trash(curse)
		game.put(carol.hand, Village)
		alice.script.pick(Estate, Estate)
		// Bob has no Bane, so isn't asked: he gains the last Curse.
		carol.script.pick(Village)
		carol.script.no() // doesn't keep it: there's no Curse to keep out now
		carol.script.pickNothing()

		play(YoungWitch)

		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertTrue(carol.discard.isEmpty(), "no Curse left to gain")
		assertTrue(carol.script.optionChoices.single().prompt.contains("the Curse pile has run out. Keep your choice (Village)?"))
		assertTrue(game.log.none { it is GameEvent.Revealed && it.player == carol.id }, "Carol didn't reveal her Village")
	}
}
