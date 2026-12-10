package dominion.cards

import dominion.cli.EventFormatter
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.EstateToken
import dominion.game.GameEvent
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * Inheritance and the Estate token (round 7 in IDEAS.md). Alice plays; Bob and Carol are the
 * others.
 *
 * Rules: Inheritance and Your Estate token in the Card Reference; § VII, "Play a card while
 * leaving it"; § IV, "Split piles: Pile type and cost".
 */
class InheritanceTest : CardTest(
	players = 3,
	kingdom = listOf(Village, Smithy, Feast, Haven, Festival, ThroneRoom, BandOfMisfits),
	events = listOf(Inheritance),
) {
	/** [this] player sets aside the top card of [card]'s pile with their Estate token, as Inheritance does, without asking. */
	private fun Player.inherits(card: CardDef) = PlayerScope(game, this).moveEstateToken(game.supply.pileNamed(card.name)!!.top!!)

	private fun estateTokenCard(player: Player) = player.extensions.get<EstateToken>()?.card

	@Test
	fun `Inheritance sets aside an Action from the Supply costing up to $4, not a Duration, and it stays the buyer's without being gained`() {
		val smithies = game.supply.pileNamed("Smithy")!!.size
		alice.script.buy(Inheritance)
		alice.script.pick(Smithy)
		runBlocking {
			turn.record.coins = 7
			turn.buyPhase()
		}
		val offered = alice.script.cardChoices.last().options.map { it.def }.toSet()
		assertEquals(setOf<CardDef>(Village, Smithy, Feast, ThroneRoom), offered, "not Haven, a Duration, nor Festival or Band of Misfits, costing \$5")

		val smithy = estateTokenCard(alice)!!
		assertEquals(Smithy, smithy.def)
		assertEquals(smithies - 1, game.supply.pileNamed("Smithy")!!.size)
		assertTrue(smithy in game.cardsOf(alice), "it's one of Alice's cards, for scoring too")
		assertTrue(turn.gainedBy(alice).isEmpty(), "setting it aside isn't gaining it")

		val log = EventFormatter(game)
		assertTrue(game.log.mapNotNull(log::describe).any { it.trim() == "Alice puts their Estate token on Smithy" })
		assertEquals(listOf("Estate token on Smithy (on your turns, Estates play it)"), alice.extensions.shown())
	}

	@Test
	fun `on its owner's turns every Estate is a Command Action, and on others' turns it isn't`() = runBlocking {
		assertEquals(setOf(CardType.VICTORY), game.typesOf(Estate), "before Alice has an Estate token out")
		alice.inherits(Village)
		val bobs = game.put(bob.hand, Estate).single()
		assertEquals(listOf(CardType.ACTION, CardType.VICTORY, CardType.COMMAND), game.typesOf(bobs).toList(), "Bob's too")
		assertTrue(game.isPlayable(bobs))
		assertEquals(setOf(CardType.VICTORY), game.supply.pileNamed("Estate")!!.types, "the pile's types stay the printed ones")

		turn.cleanUp()
		game.beginTurn(bob)
		assertEquals(setOf(CardType.VICTORY), game.typesOf(Estate), "Bob has no Estate token")
		assertFalse(game.isPlayable(bobs))
	}

	@Test
	fun `an Estate played in the Action phase plays the card with the Estate token, leaving it set aside`() = runBlocking {
		alice.inherits(Village)
		val village = estateTokenCard(alice)!!
		val setAsideIn = game.zoneOf(village)
		repeat(3) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Estate)
		alice.script.pick(Estate) // then the hand has no Action, and isn't asked again
		turn.actionPhase()
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(2, turn.actions, "one used on the Estate, two from Village")
		assertEquals(listOf<CardDef>(Estate), alice.inPlay.defs())
		assertTrue(game.zoneOf(village) === setAsideIn, "Village stays where it was")
		assertEquals(listOf<CardDef>(Estate, Village), game.log.filterIsInstance<GameEvent.Played>().map { it.card.def })
	}

	@Test
	fun `Throne Room on an Estate plays the card with the Estate token twice`() {
		alice.inherits(Smithy)
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(ThroneRoom)
		assertEquals(6, alice.hand.size)
	}

	@Test
	fun `the card with the Estate token can't move itself, since it's played where it is`() {
		alice.inherits(Feast)
		val feast = estateTokenCard(alice)!!
		val setAsideIn = game.zoneOf(feast)
		alice.script.pick(Festival)
		play(Estate)
		assertTrue(game.zoneOf(feast) === setAsideIn, "Feast isn't trashed")
		assertTrue(game.trash.isEmpty())
		assertEquals(listOf<CardDef>(Festival), alice.discard.defs(), "but its gain still happens")
	}

	@Test
	fun `another player's Estate played on the owner's turn plays that player's own card, or nothing`() = runBlocking {
		alice.inherits(Village)
		val actions = turn.actions
		turn.play(game.put(bob.hand, Estate).single(), by = bob)
		assertEquals(listOf<CardDef>(Estate), bob.inPlay.defs(), "played, doing nothing: Bob has no Estate token")
		assertEquals(actions, turn.actions)

		bob.inherits(Smithy)
		repeat(3) { game.put(bob.deck, Copper) }
		turn.play(game.put(bob.hand, Estate).single(), by = bob)
		assertEquals(List<CardDef>(3) { Copper }, bob.hand.defs(), "Bob's Smithy draws for Bob")
	}

	@Test
	fun `only the current player's Estate token makes Estates Actions`() {
		bob.inherits(Smithy)
		assertFalse(game.isType(Estate, CardType.ACTION), "it's Alice's turn, and she has no Estate token")
	}

	@Test
	fun `Band of Misfits can't play an Estate from the Supply, which is a Command card on the owner's turn`() {
		alice.inherits(Village)
		repeat(3) { game.put(alice.deck, Copper) }
		alice.script.pick(Smithy)
		play(BandOfMisfits)
		val offered = alice.script.cardChoices.last().options.map { it.def }
		assertTrue(Estate !in offered, "$offered")
		assertTrue(Village in offered)
		assertEquals(3, alice.hand.size)
	}
}
