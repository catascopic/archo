package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.PlayerScope
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Renaissance cards of round 1, which need only Coffers and Villagers. Alice plays them on her
 * turn. Villagers themselves are in [VillagersTest].
 *
 * Rules: each card's Card Reference entry.
 */
class RenaissanceTest : CardTest(
	players = 3,
	kingdom = listOf(ActingTroupe, Ducat, Lackeys, Recruiter, Sculptor, SilkMerchant, Spices, Villain, Village, Bridge, Transmute),
) {

	// ---- Acting Troupe ----

	@Test
	fun `Acting Troupe gives 4 Villagers and trashes itself`() {
		play(ActingTroupe)
		assertEquals(4, alice.villagers)
		assertTrue(game.trash.any { it.def == ActingTroupe })
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Throne Room on Acting Troupe gives 8 Villagers, though it's trashed the first time`() {
		game.put(alice.hand, ActingTroupe)
		alice.script.pick(ActingTroupe)
		play(ThroneRoom)
		assertEquals(8, alice.villagers)
		assertEquals(1, game.trash.count { it.def == ActingTroupe })
	}

	// ---- Ducat ----

	@Test
	fun `Ducat makes no $, but +1 Coffers and +1 Buy`() {
		play(Ducat)
		assertEquals(0, turn.coins)
		assertEquals(1, alice.coffers)
		assertEquals(2, turn.buys)
	}

	@Test
	fun `gaining Ducat, you may trash a Copper from your hand`() {
		game.put(alice.hand, Copper, Estate)
		alice.script.pick(Copper)
		runBlocking { alice.gains(Ducat) }
		assertEquals(listOf<CardDef>(Estate), alice.hand.defs())
		assertTrue(game.trash.any { it.def == Copper })
	}

	@Test
	fun `gaining Ducat, you may keep your Coppers`() {
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		runBlocking { alice.gains(Ducat) }
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `gaining Ducat with no Copper in hand asks nothing`() {
		game.put(alice.hand, Estate)
		runBlocking { alice.gains(Ducat) }
		assertTrue(alice.script.cardChoices.isEmpty())
	}

	// ---- Lackeys ----

	@Test
	fun `Lackeys is +2 Cards`() {
		game.put(alice.deck, Copper, Copper, Copper)
		play(Lackeys)
		assertEquals(2, alice.hand.size)
		assertEquals(0, alice.villagers, "only gaining it gives Villagers")
	}

	@Test
	fun `gaining Lackeys gives +2 Villagers, on another player's turn too, to keep for their own`() {
		runBlocking { bob.gains(Lackeys) }
		assertEquals(2, bob.villagers)
	}

	// ---- Recruiter ----

	@Test
	fun `Recruiter draws 2, then trashes a card from your hand for a Villager per $1 it costs`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		play(Recruiter)
		assertEquals(6, alice.villagers)
		assertTrue(game.trash.any { it.def == Gold })
	}

	@Test
	fun `Recruiter goes by the trashed card's cost after cost reductions`() {
		game.put(alice.hand, Silver)
		play(Bridge) // cards cost $1 less this turn
		alice.script.pick(Silver)
		play(Recruiter)
		assertEquals(2, alice.villagers)
	}

	@Test
	fun `Recruiter gives no Villagers for a Potion in the cost`() {
		game.put(alice.hand, Transmute) // $0P
		alice.script.pick(Transmute)
		play(Recruiter)
		assertEquals(0, alice.villagers)
	}

	// ---- Sculptor ----

	@Test
	fun `Sculptor gains a card costing up to $4 to your hand, and +1 Villager if it's a Treasure`() {
		alice.script.pick(Silver)
		play(Sculptor)
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `Sculptor gives no Villager for a card that isn't a Treasure`() {
		alice.script.pick(Village)
		play(Sculptor)
		assertEquals(listOf<CardDef>(Village), alice.hand.defs())
		assertEquals(0, alice.villagers)
	}

	// ---- Silk Merchant ----

	@Test
	fun `Silk Merchant is +2 Cards and +1 Buy`() {
		game.put(alice.deck, Copper, Copper, Copper)
		play(SilkMerchant)
		assertEquals(2, alice.hand.size)
		assertEquals(2, turn.buys)
	}

	@Test
	fun `gaining Silk Merchant gives +1 Coffers and +1 Villager`() {
		runBlocking { alice.gains(SilkMerchant) }
		assertEquals(1, alice.coffers)
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `trashing Silk Merchant gives +1 Coffers and +1 Villager`() {
		val merchant = game.put(alice.hand, SilkMerchant).single()
		runBlocking { PlayerScope(game, alice).trash(merchant) }
		assertEquals(1, alice.coffers)
		assertEquals(1, alice.villagers)
	}

	// ---- Spices ----

	@Test
	fun `Spices makes $2 and +1 Buy`() {
		play(Spices)
		assertEquals(2, turn.coins)
		assertEquals(2, turn.buys)
		assertEquals(0, alice.coffers, "only gaining it gives Coffers")
	}

	@Test
	fun `gaining Spices gives +2 Coffers, which can be spent at once`() {
		runBlocking { alice.gains(Spices) }
		assertEquals(2, alice.coffers)
		assertEquals(2, PlayerScope(game, alice).spendableCoffers)
	}

	// ---- Villain ----

	@Test
	fun `Villain gives +2 Coffers, and each other player with 5 cards in hand discards one costing $2 or more`() {
		game.put(bob.hand, Copper, Copper, Estate, Silver, Gold)
		bob.script.pick(Silver)
		play(Villain)
		assertEquals(2, alice.coffers)
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
	}

	@Test
	fun `Villain's victim who has no card costing $2 or more reveals their hand`() {
		game.put(bob.hand, Copper, Copper, Copper, Curse, Curse)
		play(Villain)
		assertTrue(bob.discard.isEmpty())
		assertContains(game.log, GameEvent.Revealed(bob.id, bob.hand.toList(), wholeHand = true))
	}

	@Test
	fun `Villain leaves a player with 4 cards in hand alone`() {
		game.put(bob.hand, Silver, Silver, Silver, Silver)
		play(Villain)
		assertTrue(bob.discard.isEmpty())
		assertFalse(game.log.any { it is GameEvent.Revealed })
	}

	@Test
	fun `Villain counts only $, so a card costing $0 and a Potion doesn't cost $2 or more`() {
		game.put(bob.hand, Copper, Copper, Copper, Copper, Transmute)
		play(Villain)
		assertTrue(bob.discard.isEmpty())
	}

	@Test
	fun `Villain goes by costs now, so after Bridge an Estate at $1 can't be discarded and a Silver at $2 can`() {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Silver)
		play(Bridge)
		bob.script.pick(Silver) // the only card he may discard
		play(Villain)
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
		assertEquals(1, bob.script.cardChoices.single().options.size)
	}
}
