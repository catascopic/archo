package dominion.cards

import dominion.game.token
import dominion.remote.OptionKey
import dominion.remote.optionKey
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Player
import dominion.game.Sight
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.remote.playerView
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Nocturne's round 2: the Actions that need little (Conclave, Tragic Hero, Faithful Hound). Changeling
 * and Necromancer, whose rules change every game they're in, have classes of their own below.
 */
class NocturneActionsTest : CardTest(
	players = 3,
	kingdom = listOf(Conclave, TragicHero, FaithfulHound, Village, Smithy, Militia, Cellar, ThroneRoom, Moat, Market),
) {
	// ---- Conclave ----

	@Test
	fun `Conclave gives +$2, plays an Action with no copy in play, and then +1 Action`() {
		game.put(alice.inPlay, Smithy)
		game.put(alice.hand, Smithy, Village, Conclave)
		alice.script.pick(Village)
		play(Conclave)
		assertEquals(2, turn.coins)
		assertEquals(listOf<CardDef>(Village), alice.script.cardChoices.single().options.defs(), "not a Smithy, nor another Conclave")
		assertEquals(1 + 2 + 1, turn.actions, "Village's +2, and Conclave's +1")
	}

	@Test
	fun `Conclave playing nothing gives no Action`() {
		game.put(alice.hand, Village)
		alice.script.pickNothing()
		play(Conclave)
		assertEquals(1, turn.actions)
		assertEquals(2, turn.coins)
	}

	// ---- Tragic Hero ----

	@Test
	fun `Tragic Hero with fewer than 8 cards in hand after drawing stays`() {
		repeat(3) { game.put(alice.deck, Copper) }
		repeat(4) { game.put(alice.hand, Estate) }
		play(TragicHero)
		assertEquals(7, alice.hand.size)
		assertEquals(2, turn.buys)
		assertEquals(listOf<CardDef>(TragicHero), alice.inPlay.defs())
	}

	@Test
	fun `Tragic Hero with 8 or more cards in hand trashes itself and gains a Treasure`() {
		repeat(3) { game.put(alice.deck, Copper) }
		repeat(5) { game.put(alice.hand, Estate) }
		alice.script.pick(Gold)
		play(TragicHero)
		assertEquals(listOf<CardDef>(TragicHero), game.trash.defs())
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
		assertTrue(alice.script.cardChoices.single().options.all { it.def.isType(CardType.TREASURE) })
	}

	@Test
	fun `Throne Room and Tragic Hero gain two Treasures, though it's trashed only once`() {
		repeat(6) { game.put(alice.deck, Copper) }
		repeat(5) { game.put(alice.hand, Estate) }
		game.put(alice.hand, TragicHero)
		alice.script.pick(TragicHero)
		alice.script.pick(Gold)
		alice.script.pick(Silver)
		play(ThroneRoom)
		assertEquals(listOf<CardDef>(TragicHero), game.trash.defs())
		assertEquals(listOf<CardDef>(Gold, Silver), alice.discard.defs())
		assertEquals(3, turn.buys)
	}

	// ---- Faithful Hound ----


	@Test
	fun `Faithful Hound discarded to another player's Attack is set aside, and goes into the hand at the end of that turn`() {
		runBlocking { turn.cleanUp() }
		game.put(alice.hand, FaithfulHound, Copper, Copper, Estate, Estate)
		alice.script.pick(FaithfulHound, Estate)
		alice.script.response(FaithfulHound) // set it aside
		val bobsTurn = runBlocking { game.beginTurn(bob).also { it.play(game.put(bob.hand, Militia).single()) } }
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
		assertFalse(FaithfulHound in alice.hand)
		runBlocking { bobsTurn.cleanUp() }
		assertTrue(FaithfulHound in alice.hand, "back at the end of Bob's turn")
		assertEquals(4, alice.hand.size)
	}

	@Test
	fun `Faithful Hound that isn't set aside stays in the discard pile`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, FaithfulHound)
		alice.script.pick(FaithfulHound) // Cellar: discard it
		alice.script.noResponse() // don't set it aside
		play(Cellar)
		assertEquals(listOf<CardDef>(FaithfulHound), alice.discard.defs())
	}

	@Test
	fun `Faithful Hound set aside on its owner's turn comes back after Clean-up's draw`() {
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.hand, FaithfulHound)
		alice.script.pick(FaithfulHound)
		alice.script.response(FaithfulHound)
		play(Cellar)
		runBlocking { turn.cleanUp() }
		assertEquals(5 + 1, alice.hand.size)
		assertTrue(FaithfulHound in alice.hand)
	}

	@Test
	fun `Faithful Hound discarded in Clean-up isn't offered`() {
		repeat(5) { game.put(alice.deck, Copper) }
		game.put(alice.hand, FaithfulHound)
		runBlocking { turn.cleanUp() }
		assertEquals(listOf<CardDef>(FaithfulHound), alice.discard.defs())
	}

	@Test
	fun `Faithful Hound draws 2`() {
		repeat(2) { game.put(alice.deck, Copper) }
		play(FaithfulHound)
		assertEquals(2, alice.hand.size)
		assertEquals(listOf(CardType.ACTION, CardType.REACTION), FaithfulHound.types.toList())
	}
}

/** Changeling: a Night card, and a rule for every gain in the games it's in. */
class ChangelingTest : CardTest(players = 3, kingdom = listOf(Changeling, DenOfSin, Village, Smithy, Market)) {
	/** [player] gains [card] outside any play, on Alice's turn. */
	private fun Player.gainsNow(card: CardDef) = runBlocking { gains(card) }

	private val pileSize get() = game.supply.pileNamed(Changeling.name)!!.size

	@Test
	fun `gaining a card costing $3 or more, a player may exchange it for a Changeling`() {
		val silvers = game.supply.pileNamed(Silver.name)!!.size
		val changelings = pileSize
		alice.script.yes()
		alice.gainsNow(Silver)
		assertEquals(listOf<CardDef>(Changeling), alice.discard.defs())
		assertEquals(silvers, game.supply.pileNamed(Silver.name)!!.size, "the Silver went back")
		assertEquals(changelings - 1, pileSize)
		assertTrue(turn.gainedBy(alice).any { it.def == Silver }, "the Silver was still gained")
	}

	@Test
	fun `in a window with other abilities, the exchange is offered by Changeling's token, for a client to show as the card`() {
		game.put(alice.hand, Watchtower)
		alice.script.option(Changeling.name)
		alice.script.yes()
		alice.gainsNow(Silver)
		val window = alice.script.optionChoices.first()
		assertTrue(Changeling.token in window.labels, "${window.labels}")
		val exchange = window.options.first { it.label == Changeling.token }
		assertEquals(OptionKey("card", name = Changeling.name), optionKey(exchange.value), "keyed as the card, for a client to know it by")
		assertEquals(listOf<CardDef>(Changeling), alice.discard.defs())
	}

	@Test
	fun `the exchange may be declined, and isn't offered for a cheaper card`() {
		alice.script.no()
		alice.gainsNow(Silver)
		alice.gainsNow(Copper)
		alice.gainsNow(Estate)
		assertEquals(listOf<CardDef>(Silver, Copper, Estate), alice.discard.defs())
	}

	@Test
	fun `any player may, on anyone's turn`() {
		bob.script.yes()
		bob.gainsNow(Village)
		assertEquals(listOf<CardDef>(Changeling), bob.discard.defs())
	}

	@Test
	fun `a card gained to the hand goes back from there, and the Changeling still goes to the discard pile`() {
		alice.script.yes()
		alice.gainsNow(DenOfSin)
		assertTrue(alice.hand.isEmpty())
		assertEquals(listOf<CardDef>(Changeling), alice.discard.defs())
	}

	@Test
	fun `nothing is offered for a Changeling, or with no Changeling left`() {
		alice.gainsNow(Changeling)
		for (c in game.supply.pileNamed(Changeling.name)!!.toList()) game.trash(c)
		alice.gainsNow(Gold)
		assertEquals(listOf<CardDef>(Changeling, Gold), alice.discard.defs())
	}

	@Test
	fun `playing Changeling trashes it and gains a copy of a card in play`() {
		game.put(alice.inPlay, Market, Copper)
		alice.script.pick(Market)
		alice.script.no() // the Market costs $5: keep it
		play(Changeling)
		assertEquals(listOf<CardDef>(Changeling), game.trash.defs())
		assertEquals(listOf<CardDef>(Market), alice.discard.defs())
		assertEquals(listOf<CardDef>(Market, Copper), alice.script.cardChoices.single().options.defs(), "not itself: it's trashed first")
	}
}

/** Necromancer, with the Zombies its setup puts in the trash. */
class NecromancerTest : CardTest(players = 2, kingdom = listOf(Necromancer, Village, Smithy, Caravan, Market)) {
	private fun nextTurn(): Turn = runBlocking {
		turn.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	@Test
	fun `the Zombies start in the trash, belonging to no pile`() {
		assertEquals(listOf<CardDef>(ZombieApprentice, ZombieMason, ZombieSpy), game.trash.defs())
		assertTrue(game.supply.piles.none { it.name.startsWith("Zombie") })
		assertTrue(ZombieSpy.types.contains(CardType.ZOMBIE))
	}

	@Test
	fun `Necromancer plays a non-Duration Action from the trash, leaving it there`() {
		game.put(game.trash, Caravan, Estate, Village)
		game.put(alice.deck, Copper, Silver)
		alice.script.pick(Village)
		play(Necromancer)
		assertEquals(listOf<CardDef>(ZombieApprentice, ZombieMason, ZombieSpy, Village), alice.script.cardChoices.single().options.defs(), "no Duration, no Estate")
		assertTrue(Village in game.trash)
		assertEquals(1 + 2, turn.actions)
		assertEquals(1, alice.hand.size)
		assertEquals(listOf<CardDef>(Necromancer), alice.inPlay.defs())
	}

	@Test
	fun `a card played face down can't be chosen again this turn, and is face up the next`() {
		game.put(alice.deck, Copper, Copper, Copper)
		alice.script.pick(ZombieSpy)
		alice.script.no() // keep the top card
		play(Necromancer)
		alice.script.pick(ZombieMason)
		alice.script.pickNothing() // gain nothing
		play(Necromancer)
		val second = alice.script.cardChoices.drop(1).first().options.defs()
		assertEquals(listOf<CardDef>(ZombieApprentice, ZombieMason), second)
		repeat(5) { game.put(alice.deck, Copper) }
		val next = nextTurn()
		alice.script.pick(ZombieSpy)
		alice.script.no()
		val before = alice.script.cardChoices.size
		runBlocking { next.play(game.put(alice.hand, Necromancer).single()) }
		assertTrue(ZombieSpy in alice.script.cardChoices[before].options.defs())
	}

	@Test
	fun `Zombie Apprentice trashes an Action from the hand for +3 Cards and +1 Action, or does nothing`() {
		repeat(3) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Village, Estate)
		alice.script.pick(ZombieApprentice)
		alice.script.pick(Village)
		play(Necromancer)
		assertTrue(Village in game.trash)
		assertEquals(1 + 3, alice.hand.size)
		assertEquals(2, turn.actions)
	}

	@Test
	fun `Zombie Mason trashes the top card and may gain one costing up to $1 more`() {
		game.put(alice.deck, Silver)
		alice.script.pick(ZombieMason)
		alice.script.pick(Smithy)
		play(Necromancer)
		assertTrue(Silver in game.trash)
		assertEquals(listOf<CardDef>(Smithy), alice.discard.defs())
		assertTrue(alice.script.cardChoices.last().options.none { it.def == Market }, "\$5 is more than \$4")
	}

	@Test
	fun `Zombie Spy draws, and discards or keeps the top card`() {
		game.put(alice.deck, Estate, Gold, Copper)
		alice.script.pick(ZombieSpy)
		alice.script.yes() // discard the Gold? (the top card after drawing the Copper)
		play(Necromancer)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
		assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
		assertEquals(2, turn.actions)
	}

	@Test
	fun `players are shown the face-down cards, for this turn only`() {
		game.put(alice.deck, Copper, Copper)
		alice.script.pick(ZombieSpy)
		alice.script.no()
		play(Necromancer)
		assertTrue(playerView(game, Sight(bob.id)).shared.any { "Zombie Spy" in it })
		repeat(5) { game.put(alice.deck, Copper) }
		nextTurn()
		assertTrue(playerView(game, Sight(bob.id)).shared.none { "Zombie Spy" in it })
	}

	@Test
	fun `Necromancer with no Action in the trash does nothing`() {
		for (c in game.trash.toList()) game.move(c, alice.discard)
		play(Necromancer)
		assertTrue(alice.script.cardChoices.isEmpty())
	}
}
