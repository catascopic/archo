package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CommonToken
import dominion.game.CommonTokensOnPile
import dominion.game.GameEvent
import dominion.game.Landmark
import dominion.game.Player
import dominion.game.ScoringScope
import dominion.game.SupplyPile
import dominion.game.Zone
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** What a pile has of VP. */
private fun SupplyPile.vp() = extensions.get<CommonTokensOnPile>()?.count(CommonToken.VP) ?: 0

/**
 * The Landmarks that score at the end of the game (Empires, round 5). Each test gives the players
 * cards and asks what one Landmark gives them.
 *
 * Rules: Landmarks and Allies (§ IV), Game end (§ II), each Landmark's Card Reference entry.
 */
class LandmarkScoringTest : CardTest(
	players = 2,
	kingdom = listOf(Village, Smithy, Gardens, CatapultRocks),
	landmarks = listOf(BanditFort, Fountain, Keep, Museum, Obelisk, Orchard, Palace, Tower, TriumphalArch, Wall, WolfDen),
) {
	/** Gives [this] player [card], [copies] times, in their deck: where it is doesn't matter for scoring. */
	private fun Player.has(card: CardDef, copies: Int = 1) = repeat(copies) { game.put(deck, card) }

	private fun Player.vpFrom(landmark: Landmark): Int = with(landmark) { ScoringScope(game, this@vpFrom).victoryPoints() }

	@Test
	fun `Bandit Fort takes 2 VP for each Silver and each Gold`() {
		alice.has(Silver, 2)
		alice.has(Gold)
		alice.has(Copper, 4)
		assertEquals(-6, alice.vpFrom(BanditFort))
	}

	@Test
	fun `Fountain gives 15 VP with 10 Coppers, and none with 9`() {
		alice.has(Copper, 10)
		bob.has(Copper, 9)
		assertEquals(15, alice.vpFrom(Fountain))
		assertEquals(0, bob.vpFrom(Fountain))
	}

	@Test
	fun `Keep gives 5 VP for each Treasure no one has more copies of, ties included`() {
		alice.has(Gold, 2)
		bob.has(Gold, 2)
		alice.has(Silver)
		bob.has(Silver, 2)
		alice.has(Copper)
		assertEquals(10, alice.vpFrom(Keep), "Gold (a tie) and Copper, not Silver")
		assertEquals(10, bob.vpFrom(Keep), "Gold and Silver")
	}

	@Test
	fun `Museum gives 2 VP per differently named card`() {
		alice.has(Copper, 3)
		alice.has(Estate)
		alice.has(Village)
		assertEquals(6, alice.vpFrom(Museum))
	}

	@Test
	fun `Obelisk's pile is chosen at setup from the Action Supply piles`() {
		val chosen = assertNotNull(game.extensions.get<Obelisk.ChosenPile>()?.pile)
		assertTrue(chosen.name in setOf("Village", "Smithy", "Catapult/Rocks"), "not ${chosen.name}")
	}

	@Test
	fun `Obelisk gives 2 VP per card from its pile, both halves of a split pile counting`() {
		game.extensions.getOrPut(Obelisk::ChosenPile).pile = game.supply.homePileOf(Catapult)
		alice.has(Catapult)
		alice.has(Rocks, 2)
		alice.has(Village)
		assertEquals(6, alice.vpFrom(Obelisk))
	}

	@Test
	fun `Orchard gives 4 VP per Action card with 3 or more copies`() {
		alice.has(Village, 3)
		alice.has(Smithy, 2)
		alice.has(Copper, 5)
		assertEquals(4, alice.vpFrom(Orchard))
	}

	@Test
	fun `Palace gives 3 VP per set of Copper, Silver and Gold`() {
		alice.has(Copper, 5)
		alice.has(Silver, 2)
		alice.has(Gold, 3)
		assertEquals(6, alice.vpFrom(Palace))
	}

	@Test
	fun `Tower gives 1 VP per non-Victory card from an empty Supply pile`() {
		alice.has(Village, 2)
		alice.has(Smithy)
		alice.has(Gardens)
		val gone = Zone("out of the game", owner = null)
		for (card in game.supply.homePileOf(Village)!! + game.supply.homePileOf(Gardens)!!) game.move(card, gone)
		assertEquals(2, alice.vpFrom(Tower), "the Villages, not Gardens (a Victory card) or Smithy (its pile isn't empty)")
	}

	@Test
	fun `Triumphal Arch gives 3 VP per copy of the 2nd most common Action, either of a tie`() {
		alice.has(Village, 4)
		alice.has(Smithy, 2)
		alice.has(Catapult, 2)
		assertEquals(6, alice.vpFrom(TriumphalArch))
		bob.has(Village)
		assertEquals(0, bob.vpFrom(TriumphalArch), "with one kind of Action, none")
	}

	@Test
	fun `Wall takes 1 VP per card after the first 15`() {
		alice.has(Copper, 18)
		bob.has(Copper, 15)
		assertEquals(-3, alice.vpFrom(Wall))
		assertEquals(0, bob.vpFrom(Wall))
	}

	@Test
	fun `Wolf Den takes 3 VP per card with exactly one copy`() {
		alice.has(Copper, 2)
		alice.has(Gold)
		alice.has(Village)
		assertEquals(-6, alice.vpFrom(WolfDen))
	}

	@Test
	fun `the score adds what the Landmarks give`() {
		alice.has(Copper, 10)
		alice.has(Estate)
		val landmarks = game.scoreFromLandmarks(alice)
		assertEquals(1 + landmarks, game.score(alice))
		assertTrue(landmarks != 0)
	}
}

/**
 * The Landmarks with VP on them at setup, taken as things happen: Arena, Basilica, Baths,
 * Battlefield, Colonnade, Labyrinth. One game with each, so no two of them answer one gain.
 *
 * Rules: each Landmark's Card Reference entry (Basilica, Colonnade: their current versions).
 */
class ArenaTest : CardTest(players = 3, kingdom = listOf(Village), landmarks = listOf(Arena)) {
	private fun buyPhase() = runBlocking { turn.buyPhase() }

	@Test
	fun `Arena starts with 6 VP per player`() {
		assertEquals(18, game.vpOn(Arena))
	}

	@Test
	fun `at the start of the Buy phase, discarding an Action card takes 2 VP from Arena`() {
		game.put(alice.hand, Village, Copper)
		alice.script.pick(Village) // Arena
		alice.script.pickNothing() // no Treasures
		alice.script.pickNothing() // no buy
		buyPhase()
		assertEquals(2, alice.vpTokens)
		assertEquals(16, game.vpOn(Arena))
		assertTrue(alice.discard.any { it.def == Village })
	}

	@Test
	fun `an Action card can be discarded to Arena with no VP left on it, for nothing`() {
		game.takeVp(Arena, 100)
		game.put(alice.hand, Village)
		alice.script.pick(Village)
		alice.script.pickNothing()
		buyPhase()
		assertEquals(0, alice.vpTokens)
		assertTrue(alice.discard.any { it.def == Village })
	}
}

class BasilicaTest : CardTest(players = 2, landmarks = listOf(Basilica)) {
	private fun buyPhase(coins: Int) = runBlocking {
		turn.record.coins = coins
		turn.buyPhase()
	}

	@Test
	fun `gaining a card in your Buy phase with $2 left takes 2 VP from Basilica`() {
		alice.script.pick(Silver)
		buyPhase(coins = 5)
		assertEquals(2, alice.vpTokens)
		assertEquals(10, game.vpOn(Basilica))
	}

	@Test
	fun `with less than $2 left, Basilica gives nothing`() {
		alice.script.pick(Silver)
		buyPhase(coins = 4)
		assertEquals(0, alice.vpTokens)
	}

	@Test
	fun `gaining a card outside your Buy phase takes nothing`() {
		turn.record.coins = 5
		runBlocking { alice.gains(Silver) }
		assertEquals(0, alice.vpTokens)
	}
}

class BathsTest : CardTest(players = 2, landmarks = listOf(Baths)) {
	private fun cleanUp() = runBlocking { turn.cleanUp() }

	@Test
	fun `ending your turn without having gained a card takes 2 VP from Baths, and only for you`() {
		cleanUp()
		assertEquals(2, alice.vpTokens)
		assertEquals(0, bob.vpTokens)
		assertEquals(10, game.vpOn(Baths))
	}

	@Test
	fun `having gained a card, Baths gives nothing`() {
		runBlocking { alice.gains(Copper) }
		cleanUp()
		assertEquals(0, alice.vpTokens)
	}
}

class BattlefieldTest : CardTest(players = 2, landmarks = listOf(Battlefield)) {
	@Test
	fun `gaining a Victory card, on anyone's turn, takes 2 VP from Battlefield`() {
		runBlocking {
			bob.gains(Estate)
			alice.gains(Silver)
		}
		assertEquals(2, bob.vpTokens)
		assertEquals(0, alice.vpTokens)
	}

	@Test
	fun `with 1 VP left, Battlefield gives that`() {
		game.takeVp(Battlefield, game.vpOn(Battlefield) - 1)
		runBlocking { alice.gains(Estate) }
		assertEquals(1, alice.vpTokens)
		assertEquals(0, game.vpOn(Battlefield))
	}
}

class ColonnadeTest : CardTest(players = 2, kingdom = listOf(Village, Smithy), landmarks = listOf(Colonnade)) {
	private fun buyPhase(coins: Int) = runBlocking {
		turn.record.coins = coins
		turn.buyPhase()
	}

	@Test
	fun `buying an Action card with a copy of it in play takes 2 VP from Colonnade`() {
		game.put(alice.inPlay, Village)
		alice.script.pick(Village)
		buyPhase(coins = 3)
		assertEquals(2, alice.vpTokens)
	}

	@Test
	fun `with no copy in play, Colonnade gives nothing`() {
		game.put(alice.inPlay, Village)
		alice.script.pick(Smithy)
		buyPhase(coins = 4)
		assertEquals(0, alice.vpTokens)
	}
}

class LabyrinthTest : CardTest(players = 2, landmarks = listOf(Labyrinth)) {
	@Test
	fun `gaining your 2nd card in your turn takes 2 VP from Labyrinth, and the 3rd nothing`() {
		runBlocking {
			alice.gains(Copper)
			assertEquals(0, alice.vpTokens)
			alice.gains(Copper)
			assertEquals(2, alice.vpTokens)
			alice.gains(Copper)
		}
		assertEquals(2, alice.vpTokens)
	}

	@Test
	fun `gaining cards on someone else's turn takes nothing`() {
		runBlocking {
			bob.gains(Copper)
			bob.gains(Copper)
		}
		assertEquals(0, bob.vpTokens)
	}
}

/**
 * The Landmarks that move VP from Supply piles to themselves, and give them up: Aqueduct and
 * Defiled Shrine (current version).
 */
class AqueductTest : CardTest(players = 2, landmarks = listOf(Aqueduct)) {
	private fun pile(card: CardDef) = game.supply.homePileOf(card)!!

	@Test
	fun `Aqueduct's setup puts 8 VP on the Silver and Gold piles`() {
		assertEquals(8, pile(Silver).vp())
		assertEquals(8, pile(Gold).vp())
		assertEquals(0, pile(Copper).vp())
	}

	@Test
	fun `gaining a Treasure moves 1 VP from its pile to Aqueduct, and gaining a Victory card takes them`() {
		runBlocking {
			alice.gains(Silver)
			bob.gains(Gold)
			alice.gains(Copper) // its pile has none
		}
		assertEquals(7, pile(Silver).vp())
		assertEquals(2, game.vpOn(Aqueduct))
		runBlocking { bob.gains(Estate) }
		assertEquals(2, bob.vpTokens)
		assertEquals(0, game.vpOn(Aqueduct))
	}
}

class DefiledShrineTest : CardTest(players = 2, kingdom = listOf(Village, FarmersMarket, Gardens, Witch), landmarks = listOf(DefiledShrine)) {
	private fun pile(card: CardDef) = game.supply.homePileOf(card)!!

	@Test
	fun `Defiled Shrine's setup puts 2 VP on each Action Supply pile but the Gathering ones`() {
		assertEquals(2, pile(Village).vp())
		assertEquals(2, pile(Witch).vp())
		assertEquals(0, pile(FarmersMarket).vp(), "a Gathering pile")
		assertEquals(0, pile(Gardens).vp())
	}

	@Test
	fun `gaining an Action card moves 1 VP from its pile to Defiled Shrine`() {
		runBlocking { bob.gains(Village) }
		assertEquals(1, pile(Village).vp())
		assertEquals(1, game.vpOn(DefiledShrine))
	}

	@Test
	fun `gaining a Curse in your Buy phase takes the VP from Defiled Shrine`() {
		runBlocking { alice.gains(Village) }
		alice.script.pick(Curse)
		runBlocking { turn.buyPhase() }
		assertEquals(1, alice.vpTokens)
		assertEquals(0, game.vpOn(DefiledShrine))
	}

	@Test
	fun `gaining a Curse outside your Buy phase takes nothing (Witch's)`() {
		runBlocking { alice.gains(Village) }
		play(Witch)
		assertEquals(0, bob.vpTokens)
		assertEquals(1, game.vpOn(DefiledShrine))
	}
}

/** Mountain Pass (current version): the auction, right when the first Province is gained. */
class MountainPassTest : CardTest(players = 3, landmarks = listOf(MountainPass)) {
	@Test
	fun `the first to gain a Province has each player bid, from their left round to them, and the high bidder gets 8 VP and the Debt`() {
		carol.script.pass()
		alice.script.amount(2)
		bob.script.pass()
		runBlocking { bob.gains(Province) }
		assertEquals(listOf(carol.id, alice.id, bob.id), game.log.filterIsInstance<GameEvent.BidMade>().map { it.player })
		assertEquals(8, alice.vpTokens)
		assertEquals(2, alice.debt)
		assertEquals(0, bob.debt)
		assertEquals(listOf<dominion.game.CardShaped?>(MountainPass), alice.script.askers, "the Landmark asks")
	}

	@Test
	fun `each bid must beat the last, and the gainer, last, can outbid everyone`() {
		bob.script.amount(3)
		carol.script.pass()
		alice.script.amount(4)
		runBlocking { alice.gains(Province) }
		assertEquals(8, alice.vpTokens)
		assertEquals(4, alice.debt)
		assertEquals(0, bob.vpTokens)
	}

	@Test
	fun `only the first Province starts an auction, even when everyone passed`() {
		bob.script.pass()
		carol.script.pass()
		alice.script.pass()
		runBlocking {
			alice.gains(Province)
			bob.gains(Province)
		}
		assertEquals(0, alice.vpTokens + bob.vpTokens + carol.vpTokens)
		assertFalse(game.log.filterIsInstance<GameEvent.BidMade>().size > 3)
	}
}

class TombTest : CardTest(players = 2, kingdom = listOf(Village), landmarks = listOf(Tomb)) {
	@Test
	fun `trashing cards gives +1 VP each, to whoever trashes them`() {
		game.put(alice.hand, Estate, Copper)
		alice.script.pick(Estate, Copper)
		play(Chapel)
		assertEquals(2, alice.vpTokens)
		assertEquals(0, bob.vpTokens)
	}

	@Test
	fun `trashing a card from the Supply counts (Lurker)`() {
		alice.script.option("Trash an Action card from the Supply")
		alice.script.pick(Village)
		play(Lurker)
		assertEquals(1, alice.vpTokens)
	}
}
