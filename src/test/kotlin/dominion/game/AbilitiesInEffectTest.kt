package dominion.game

import dominion.cards.Silver
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Abilities the game works out afresh each time it looks, a card's while it's in play and a
 * rule's ([Game.abilitiesInEffect]). Nothing keeps them, so what works by ending a kept ability
 * fails loudly for them rather than quietly doing nothing.
 */
class AbilitiesInEffectTest : CardTest(players = 2) {
	@Test
	fun `one can't happen just once`() {
		val card = game.put(alice.inPlay, OnceWhileInPlay).single()
		val failure = assertFailsWith<IllegalStateException> { game.abilitiesInEffect() }
		assertTrue("Once While In Play" in failure.message.orEmpty(), failure.message)
		game.trash(card) // so nothing after the test looks at it
	}

	@Test
	fun `one can't end itself`() {
		// A block body, not `= runBlocking { … }`: that would return what its last line does, and
		// JUnit skips a test that returns anything.
		val card = game.put(alice.inPlay, EndsItselfWhileInPlay).single()
		val failure = assertFailsWith<IllegalStateException> { runBlocking { alice.gains(Silver) } }
		assertTrue("can't be ended" in failure.message.orEmpty(), failure.message)
		game.trash(card)
	}

	private object OnceWhileInPlay : CardDef("Once While In Play", 0), Action {
		override suspend fun Play.effect() {}

		override fun OngoingScope.whileInPlay() {
			atEndOfTurn(about = "does nothing, once") {}
		}
	}

	private object EndsItselfWhileInPlay : CardDef("Ends Itself While In Play", 0), Action {
		override suspend fun Play.effect() {}

		override fun OngoingScope.whileInPlay() {
			whenGains(player, about = "ends itself") { endThisAbility() }
		}
	}
}
