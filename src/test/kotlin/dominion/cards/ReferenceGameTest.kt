package dominion.cards

import dominion.bots.SimpleBot
import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * One fixed bot-vs-bot game: same kingdom, same shuffles (seed 42), and bots that never use
 * randomness, so it plays out identically every time.
 *
 * If this fails, a change altered how games play. That may be intended (a bot improvement, a
 * rules fix that touches these cards): if so, check the new result makes sense and update the
 * numbers. If not, something broke.
 *
 * To watch it: dominion demo --bot simple --seed 42 --cards cellar moat merchant village militia remodel smithy throne market witch
 */
class ReferenceGameTest {
    @Test
    fun `the reference game ends the same way`() = runBlocking {
        val game = Game(
            listOf(Seat("Alice", SimpleBot()), Seat("Bob", SimpleBot())),
            kingdom = listOf(Cellar, Moat, Merchant, Village, Militia, Remodel, Smithy, ThroneRoom, Market, Witch),
            random = Random(42),
        )
        val scores = game.playToEnd().mapKeys { it.key.name }

        assertEquals(56, game.turnNumber)
        assertEquals(mapOf("Alice" to 44, "Bob" to 32), scores)
    }
}
