package dominion.remote

import dominion.cards.Arena
import dominion.cards.Bridge
import dominion.cards.Charlatan
import dominion.cards.Curse
import dominion.cards.Estate
import dominion.cards.Inheritance
import dominion.cards.Village
import dominion.cards.Wall
import dominion.game.CardTest
import dominion.game.PlayerScope
import dominion.game.Sight
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import dominion.game.moveEstateToken

/**
 * What a remote player is told about the cards: the welcome names them, the encyclopedia says what
 * each is as printed, and each view what's different for now. Alice plays; Bob is watching.
 */
class EncodingTest : CardTest(players = 2, kingdom = listOf(Village, Bridge, Charlatan), events = listOf(Inheritance)) {
	/** Alice sets aside a Village with her Estate token, as Inheritance does, without asking. */
	private fun aliceInheritsVillage() = PlayerScope(game, alice).moveEstateToken(game.supply.pileNamed("Village")!!.top!!)

	private fun costsNowFor(seat: Int) = playerView(game, Sight(game.players[seat].id)).costsNow

	private fun typesNowFor(seat: Int) = playerView(game, Sight(game.players[seat].id)).typesNow

	@Test
	fun `the welcome names the cards, whatever the turn does to them`() {
		aliceInheritsVillage()
		play(Bridge) // cards cost $1 less this turn
		assertEquals(true, listOf("Village", "Bridge", "Charlatan", "Estate", "Curse").all { it in welcome(game, bob.id).cards })
	}

	@Test
	fun `each view tells only the cards that cost something other than what's printed, to everyone`() {
		assertEquals(emptyMap(), costsNowFor(0))
		play(Bridge) // cards cost $1 less this turn
		val now = costsNowFor(0)
		assertEquals(CostInfo(2), now["Village"], "printed \$3")
		assertEquals(CostInfo(1), now["Estate"], "printed \$2")
		assertEquals(null, now["Copper"], "free, so no cheaper")
		assertEquals(now, costsNowFor(1))
	}

	@Test
	fun `each view tells only the cards whose types are different now, to everyone, and only on the turns that change them`() = runBlocking {
		val curseNow = mapOf(Curse.name to listOf("Treasure", "Curse"))
		assertEquals(curseNow, typesNowFor(0), "Charlatan makes Curses Treasures all game, which isn't printed on them")
		aliceInheritsVillage()
		val estateNow = curseNow + mapOf(Estate.name to listOf("Action", "Victory", "Command"))
		assertEquals(estateNow, typesNowFor(0))
		assertEquals(estateNow, typesNowFor(1), "Bob's Estates are Actions on Alice's turns too")

		turn.cleanUp()
		game.beginTurn(bob)
		assertEquals(curseNow, typesNowFor(0), "Bob has no Estate token")
	}
}

/** What a remote player is told of the game's Landmarks: what each is, in the welcome, and the VP on each, in every view. */
class LandmarkEncodingTest : CardTest(players = 2, landmarks = listOf(Arena, Wall)) {
	@Test
	fun `the welcome lists the Landmarks, and each view the VP on them`() = runBlocking {
		assertEquals(listOf("Arena", "Wall"), welcome(game, alice.id).landmarks)
		PlayerScope(game, bob).takeVp(2, from = Arena)
		assertEquals(mapOf("Arena" to 10, "Wall" to 0), playerView(game, Sight(alice.id)).landmarkVp)
	}
}
