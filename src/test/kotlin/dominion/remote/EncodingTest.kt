package dominion.remote

import dominion.cards.Arena
import dominion.cards.Bridge
import dominion.cards.Charlatan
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

/**
 * What a remote player is told about the cards: the welcome says what each one is all game, and
 * each view what's different for now. Alice plays; Bob is watching.
 */
class EncodingTest : CardTest(players = 2, kingdom = listOf(Village, Bridge, Charlatan), events = listOf(Inheritance)) {
	/** Alice sets aside a Village with her Estate token, as Inheritance does, without asking. */
	private fun aliceInheritsVillage() = PlayerScope(game, alice).moveEstateToken(game.supply.pileNamed("Village")!!.top!!)

	private fun welcomed(name: String) = welcome(game, bob.id).cards.single { it.name == name }

	private fun typesNowFor(seat: Int) = playerView(game, Sight(game.players[seat].id)).typesNow

	@Test
	fun `the welcome describes the cards as they are all game, even when sent partway through a turn that changes them`() {
		aliceInheritsVillage()
		play(Bridge) // cards cost $1 less this turn
		assertEquals(CardInfo("Estate", CostInfo(2), listOf("Victory"), welcomed("Estate").summary), welcomed("Estate"), "not a Command Action, nor \$1")
		assertEquals(CostInfo(3), welcomed("Village").cost)
		assertEquals(listOf("Treasure", "Curse"), welcomed("Curse").types, "Charlatan makes Curses Treasures all game")
	}

	@Test
	fun `each view tells only the cards whose types are different now, to everyone, and only on the turns that change them`() = runBlocking {
		assertEquals(emptyMap(), typesNowFor(0), "not Curse: the welcome already has it as a Treasure")
		aliceInheritsVillage()
		val estateNow = mapOf(Estate.name to listOf("Action", "Victory", "Command"))
		assertEquals(estateNow, typesNowFor(0))
		assertEquals(estateNow, typesNowFor(1), "Bob's Estates are Actions on Alice's turns too")

		turn.cleanUp()
		game.beginTurn(bob)
		assertEquals(emptyMap(), typesNowFor(0), "Bob has no Estate token")
	}
}

/** What a remote player is told of the game's Landmarks: what each is, in the welcome, and the VP on each, in every view. */
class LandmarkEncodingTest : CardTest(players = 2, landmarks = listOf(Arena, Wall)) {
	@Test
	fun `the welcome lists the Landmarks, and each view the VP on them`() = runBlocking {
		assertEquals(listOf("Arena", "Wall"), welcome(game, alice.id).landmarks.map { it.name })
		assertEquals(listOf("Landmark"), welcome(game, alice.id).landmarks.first().types)
		PlayerScope(game, bob).takeVp(2, from = Arena)
		assertEquals(mapOf("Arena" to 10, "Wall" to 0), playerView(game, Sight(alice.id)).landmarkVp)
	}
}
