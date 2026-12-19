package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.Phase
import dominion.game.PlayerScope
import dominion.game.ScriptedDecider
import dominion.game.Seat
import dominion.game.Sight
import dominion.game.State
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.remote.playerView
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import dominion.game.receiveHex
import dominion.game.takeState

/**
 * Nocturne's round 5: the Hex deck, the twelve Hexes, the States they give, and the Doom cards.
 * Alice plays them on her turn; Bob and Carol receive the Hexes. The deck is stacked for each
 * test (`stack`), since it's shuffled.
 *
 * Rules: Boons and Hexes, States and Artifacts (§ IV), "Special setup" (Nocturne), and each card's
 * Card Reference entry.
 */
class NocturneHexesTest : CardTest(
	players = 3,
	kingdom = listOf(CursedVillage, Leprechaun, Skulk, Tormentor, Vampire, Werewolf, Moat, Village, Smithy, ThroneRoom),
) {
	private val hexes get() = game.hexes!!

	private fun hexEvents() = game.log.filter { it is GameEvent.HexTaken || it is GameEvent.HexReceived || it is GameEvent.HexDiscarded }

	/** Alice receives [hex] (not as an Attack), with it stacked on top of the deck. */
	private fun receives(hex: dominion.game.Hex, player: dominion.game.Player = alice) {
		hexes.stack(hex)
		runBlocking { PlayerScope(game, player).receiveHex() }
	}

	/** Alice's Buy phase, playing [treasures] and buying nothing. */
	private fun buyPhase(vararg treasures: CardDef) = runBlocking {
		if (treasures.isNotEmpty()) alice.script.pick(*treasures)
		alice.script.pickNothing() // no buy
		turn.buyPhase()
	}

	private fun statesOf(player: dominion.game.Player): List<State> = player.states

	// ---- The Hex deck and the States ----

	@Test
	fun `a Doom card brings the 12 Hexes and the States they give, but not Lost in the Woods`() {
		assertEquals(HEXES.toSet(), hexes.all.toSet())
		assertEquals(12, hexes.deckSize)
		assertEquals(listOf<State>(Deluded, Envious, Miserable, TwiceMiserable), game.states)
		val noDoom = Game(listOf(Seat("A", ScriptedDecider()), Seat("B", ScriptedDecider())), listOf(Village), Random(0))
		assertNull(noDoom.hexes)
		assertTrue(noDoom.states.isEmpty())
	}

	@Test
	fun `with the Hex deck empty, its discard pile is shuffled into a new one`() {
		repeat(12) { hexes.discardTop(game, alice) }
		assertEquals(0, hexes.deckSize)
		// With every zone empty, no Hex has anything to ask, so whichever comes up is fine.
		val hex = runBlocking { PlayerScope(game, alice).receiveHex() }
		assertTrue(hex in HEXES)
		assertEquals(GameEvent.HexesShuffled(12), game.log.filterIsInstance<GameEvent.HexesShuffled>().single())
		assertEquals(11, hexes.deckSize)
	}

	// ---- Receiving the next Hex: an Attack ----

	@Test
	fun `Skulk takes one Hex, each other player receives it, and it's discarded once`() {
		hexes.stack(Greed)
		play(Skulk)
		assertEquals(2, turn.buys)
		assertEquals(listOf<CardDef>(Copper), bob.deck.defs())
		assertEquals(listOf<CardDef>(Copper), carol.deck.defs())
		assertEquals(
			listOf(
				GameEvent.HexTaken(alice.id, Greed), GameEvent.HexReceived(bob.id, Greed),
				GameEvent.HexReceived(carol.id, Greed), GameEvent.HexDiscarded(alice.id, Greed),
			),
			hexEvents(),
		)
		assertTrue(alice.deck.isEmpty(), "Alice doesn't receive it")
	}

	@Test
	fun `Moat blocks the Hex, which is taken and discarded even when everyone blocks it`() {
		game.put(bob.hand, Moat)
		game.put(carol.hand, Moat)
		bob.script.response(Moat)
		carol.script.response(Moat)
		hexes.stack(Greed)
		play(Skulk)
		assertTrue(bob.deck.isEmpty() && carol.deck.isEmpty())
		assertEquals(listOf(GameEvent.HexTaken(alice.id, Greed), GameEvent.HexDiscarded(alice.id, Greed)), hexEvents())
		assertEquals(1, hexes.discardSize)
	}

	@Test
	fun `gaining Skulk gains a Gold`() {
		runBlocking { alice.gains(Skulk) }
		assertEquals(listOf<CardDef>(Skulk, Gold), alice.discard.defs())
	}

	@Test
	fun `Tormentor alone in play gains an Imp, and the Hex goes to the others otherwise`() {
		play(Tormentor)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Imp), alice.discard.defs())
		assertTrue(game.log.none { it is GameEvent.HexTaken })

		hexes.stack(Greed)
		play(Tormentor)
		assertEquals(listOf<CardDef>(Imp), alice.discard.defs(), "no second Imp")
		assertEquals(listOf<CardDef>(Copper), bob.deck.defs())
	}

	@Test
	fun `Vampire gives the Hex, gains a card costing up to $5 other than a Vampire, and becomes a Bat`() {
		hexes.stack(Greed)
		alice.script.pick(Duchy)
		val vampiresBefore = game.supply.pileNamed(Vampire.name)!!.size
		play(Vampire)
		assertTrue(alice.script.cardChoices.last().options.none { it.def == Vampire })
		assertEquals(listOf<CardDef>(Duchy, Bat), alice.discard.defs())
		assertTrue(alice.inPlay.isEmpty())
		assertEquals(vampiresBefore + 1, game.supply.pileNamed(Vampire.name)!!.size)
		assertEquals(9, game.pile(Bat.Pile)!!.size)
		assertEquals(listOf<CardDef>(Copper), bob.deck.defs())
	}

	@Test
	fun `Bat trashing a card becomes a Vampire, and trashing none stays a Bat`() {
		game.put(alice.hand, Estate, Copper)
		alice.script.pick(Estate)
		play(Bat)
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(listOf<CardDef>(Vampire), alice.discard.defs())
		assertEquals(11, game.pile(Bat.Pile)!!.size, "returned to its pile")

		alice.script.pickNothing()
		play(Bat)
		assertEquals(listOf<CardDef>(Bat), alice.inPlay.defs())
	}

	@Test
	fun `Werewolf draws 3 outside the Night phase, and gives the Hex in it`() {
		repeat(3) { game.put(alice.deck, Copper) }
		play(Werewolf)
		assertEquals(3, alice.hand.size)
		assertTrue(game.log.none { it is GameEvent.HexTaken })

		turn.record.phase = Phase.NIGHT
		hexes.stack(Greed)
		play(Werewolf)
		assertEquals(3, alice.hand.size)
		assertEquals(listOf<CardDef>(Copper), bob.deck.defs())
	}

	@Test
	fun `Werewolf is an Attack in the Action phase too, so Moat can be revealed`() {
		game.put(bob.hand, Moat)
		bob.script.response(Moat)
		play(Werewolf)
		assertTrue(game.log.any { it is GameEvent.Revealed && it.player == bob.id })
	}

	// ---- Receiving a Hex that isn't an Attack ----

	@Test
	fun `gaining Cursed Village receives a Hex, which Moat can't block`() {
		game.put(alice.hand, Moat)
		hexes.stack(Greed)
		runBlocking { alice.gains(CursedVillage) }
		assertEquals(listOf<CardDef>(Copper), alice.deck.defs())
	}

	@Test
	fun `Cursed Village draws until 6 cards in hand`() {
		repeat(8) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Estate, Estate)
		play(CursedVillage)
		assertEquals(6, alice.hand.size)
		assertEquals(3, turn.actions)
	}

	@Test
	fun `Leprechaun with exactly 7 cards in play gains a Wish, and otherwise receives a Hex`() {
		repeat(6) { game.put(alice.inPlay, Copper) }
		play(Leprechaun)
		assertEquals(listOf<CardDef>(Gold, Wish), alice.discard.defs())

		hexes.stack(Greed)
		play(Leprechaun) // 8 in play now
		assertEquals(listOf<CardDef>(Gold, Wish, Gold), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper), alice.deck.defs())
	}

	// ---- The Hexes ----

	@Test
	fun `Bad Omens puts the deck into the discard pile and 2 Coppers from it onto the deck`() {
		game.put(alice.deck, Copper, Estate)
		game.put(alice.discard, Copper, Silver)
		receives(BadOmens)
		assertEquals(listOf<CardDef>(Copper, Copper), alice.deck.defs())
		assertEquals(listOf<CardDef>(Estate, Silver), alice.discard.defs().sortedBy { it.name })
		assertTrue(game.log.none { it is GameEvent.Revealed })
	}

	@Test
	fun `Bad Omens with fewer than 2 Coppers puts what there is and reveals the discard pile`() {
		game.put(alice.deck, Copper, Estate)
		receives(BadOmens)
		assertEquals(listOf<CardDef>(Copper), alice.deck.defs())
		assertTrue(game.log.any { it is GameEvent.Revealed && it.player == alice.id })
	}

	@Test
	fun `Delusion gives Deluded, unless you have Deluded or Envious`() {
		receives(Delusion)
		assertEquals(listOf<State>(Deluded), statesOf(alice))
		receives(Envy)
		assertEquals(listOf<State>(Deluded), statesOf(alice), "already Deluded")
	}

	@Test
	fun `Deluded is returned at the start of the Buy phase, and Actions can't be bought that turn`() {
		receives(Delusion)
		assertTrue(game.canBuy(alice, Village), "not before the Buy phase")
		buyPhase()
		assertTrue(statesOf(alice).isEmpty())
		assertFalse(game.canBuy(alice, Village))
		assertTrue(game.canBuy(alice, Silver))
		assertTrue(game.log.any { it is GameEvent.StateReturned && it.state == Deluded })
	}

	@Test
	fun `Envious is returned at the start of the Buy phase, and Silver and Gold make $1 that turn`() {
		receives(Envy)
		game.put(alice.hand, Silver, Gold, Copper)
		buyPhase(Silver, Gold, Copper)
		assertEquals(3, turn.coins)
		assertTrue(statesOf(alice).isEmpty())
	}

	@Test
	fun `Envious received on another player's turn waits for its holder's Buy phase`() {
		receives(Envy, player = bob)
		buyPhase() // Alice's
		assertEquals(listOf<State>(Envious), statesOf(bob))
	}

	@Test
	fun `Famine discards the Actions of the top 3 and shuffles the rest into the deck`() {
		game.put(alice.deck, Estate, Village, Copper, Smithy) // the last on top
		receives(Famine)
		assertEquals(setOf<CardDef>(Village, Smithy), alice.discard.defs().toSet())
		assertEquals(setOf<CardDef>(Copper, Estate), alice.deck.defs().toSet())
	}

	@Test
	fun `Fear makes a 5-card hand discard an Action or Treasure`() {
		game.put(alice.hand, Estate, Estate, Estate, Copper, Village)
		alice.script.pick(Copper)
		receives(Fear)
		assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
	}

	@Test
	fun `Fear with neither reveals the hand, and with 4 cards does nothing`() {
		game.put(alice.hand, Estate, Estate, Estate, Estate, Curse)
		receives(Fear)
		assertTrue(game.log.any { it is GameEvent.Revealed })
		game.put(bob.hand, Copper, Copper, Copper, Copper)
		receives(Fear, player = bob)
		assertTrue(bob.discard.isEmpty())
	}

	@Test
	fun `Greed gains a Copper onto the deck, and Plague a Curse to the hand`() {
		receives(Greed)
		receives(Plague)
		assertEquals(listOf<CardDef>(Copper), alice.deck.defs())
		assertEquals(listOf<CardDef>(Curse), alice.hand.defs())
	}

	@Test
	fun `Haunting puts a card from a 4-card hand onto the deck`() {
		game.put(alice.hand, Estate, Copper, Silver, Gold)
		alice.script.pick(Gold)
		receives(Haunting)
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	@Test
	fun `Locusts trashing a Copper or Estate gains a Curse`() {
		game.put(alice.deck, Estate)
		receives(Locusts)
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(listOf<CardDef>(Curse), alice.discard.defs())
	}

	@Test
	fun `Locusts trashing anything else gains a cheaper card sharing a type with it`() {
		game.put(alice.deck, Silver)
		alice.script.pick(Copper)
		receives(Locusts)
		assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
		val offered = alice.script.cardChoices.last().options.map { it.def }.toSet()
		assertEquals(setOf<CardDef>(Copper), offered, "the only Treasure cheaper than Silver here")
	}

	@Test
	fun `Misery gives Miserable, then flips it to Twice Miserable, then does nothing`() {
		receives(Misery)
		assertEquals(listOf<State>(Miserable), statesOf(alice))
		assertEquals(-2, game.score(alice))
		receives(Misery)
		assertEquals(listOf<State>(TwiceMiserable), statesOf(alice))
		receives(Misery)
		assertEquals(listOf<State>(TwiceMiserable), statesOf(alice))
		assertEquals(-4, game.score(alice))
	}

	@Test
	fun `Poverty discards down to 3`() {
		game.put(alice.hand, Estate, Estate, Copper, Copper, Silver)
		alice.script.pick(Estate, Estate)
		receives(Poverty)
		assertEquals(3, alice.hand.size)
		assertEquals(listOf<dominion.game.CardShaped?>(Poverty), alice.script.askers, "the Hex asks")
	}

	@Test
	fun `War trashes the first card costing $3 or $4 and discards the rest`() {
		game.put(alice.deck, Gold, Silver, Estate, Copper) // the last on top
		receives(War)
		assertEquals(listOf<CardDef>(Silver), game.trash.defs())
		assertEquals(listOf<CardDef>(Copper, Estate), alice.discard.defs())
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	@Test
	fun `everyone sees each player's States and where the Hexes are`() {
		receives(Misery, player = bob)
		val view = playerView(game, Sight(alice.id))
		assertEquals(listOf(Miserable.name), view.players[bob.id.index].states)
		assertEquals(11, view.hexes!!.deckSize)
		assertEquals(Misery.name, view.hexes!!.discardTop)
	}
}

/** Fool, Lost in the Woods and Lucky Coin. */
class FoolTest : CardTest(players = 2, kingdom = listOf(Fool, Village)) {
	private val boons get() = game.boons!!

	private fun nextTurn(after: Turn = turn): Turn = runBlocking {
		after.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	@Test
	fun `Fool brings Lost in the Woods, Lucky Coin and the Boons`() {
		assertEquals(listOf<State>(LostInTheWoods), game.states)
		assertTrue(game.boons != null)
		val start = Game(listOf(Seat("A", ScriptedDecider()), Seat("B", ScriptedDecider())), listOf(Fool), Random(0)).let { it.cardsOf(it.players[0]) }
		assertEquals(1, start.count { it.def == LuckyCoin })
	}

	@Test
	fun `Fool takes Lost in the Woods from whoever has it, and receives 3 Boons in the order chosen`() {
		PlayerScope(game, bob).takeState(LostInTheWoods)
		boons.stack(TheSeasGift, TheMountainsGift, TheForestsGift)
		alice.script.option(TheMountainsGift.name)
		alice.script.option(TheForestsGift.name)
		play(Fool)
		assertEquals(listOf<State>(LostInTheWoods), alice.states)
		assertTrue(bob.states.isEmpty())
		assertEquals(GameEvent.StateTaken(alice.id, LostInTheWoods, from = bob.id), game.log.filterIsInstance<GameEvent.StateTaken>().last())
		assertEquals(
			listOf(TheMountainsGift, TheForestsGift, TheSeasGift),
			game.log.filterIsInstance<GameEvent.BoonReceived>().map { it.boon },
		)
		assertEquals(listOf<dominion.game.Boon>(TheForestsGift), boons.inFrontOf(alice), "kept until Clean-up")
	}

	@Test
	fun `Fool does nothing for the player with Lost in the Woods, so Throne Room's second play does nothing`() {
		game.put(alice.hand, Fool)
		boons.stack(TheSeasGift, TheMountainsGift, TheSwampsGift)
		alice.script.pick(Fool)
		alice.script.option(TheSeasGift.name)
		alice.script.option(TheMountainsGift.name)
		play(ThroneRoom)
		assertEquals(3, game.log.count { it is GameEvent.BoonTaken }, "the first play's 3, and none for the second")
	}

	@Test
	fun `Lost in the Woods may discard a card at the start of each turn to receive a Boon`() {
		PlayerScope(game, alice).takeState(LostInTheWoods)
		repeat(7) { game.put(alice.deck, Estate) }
		boons.stack(TheSeasGift)
		alice.script.pick(Estate)
		nextTurn()
		assertEquals(5, alice.hand.size, "5 drawn, one discarded, one from The Sea's Gift")
		assertEquals(GameEvent.BoonReceived(alice.id, TheSeasGift), game.log.filterIsInstance<GameEvent.BoonReceived>().single())
	}

	@Test
	fun `Lucky Coin makes $1 and gains a Silver`() {
		play(LuckyCoin)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}
}
