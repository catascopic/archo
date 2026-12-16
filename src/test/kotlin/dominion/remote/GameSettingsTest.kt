package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.Smithy
import dominion.cards.Village
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A game's settings as data: read as a client sends them, checked, and set up as the seed deals them. */
class GameSettingsTest {
	@Test
	fun `settings are read from JSON as a client sends them, with what's left out as by default`() {
		val settings = protocolJson.decodeFromString<GameSettings>("""{"cards": ["smithy", "lost city"], "bots": ["big"], "colonies": false}""")
		assertEquals(GameSettings(cards = listOf("smithy", "lost city"), bots = listOf("big"), colonies = false), settings)
		assertEquals(settings, protocolJson.decodeFromString<GameSettings>(protocolJson.encodeToString(settings)), "and written back")
	}

	@Test
	fun `a name that isn't a card, an expansion or a bot is refused, saying which`() {
		val card = assertFailsWith<BadSettings> { GameSettings(cards = listOf("smithee"), bots = listOf("big")).prepare() }
		assertContains(card.message.orEmpty(), "smithee", ignoreCase = true)
		val expansion = assertFailsWith<BadSettings> { GameSettings(expansions = listOf("nowhere"), bots = listOf("big")).prepare() }
		assertContains(expansion.message.orEmpty(), "nowhere", ignoreCase = true)
		val bot = assertFailsWith<BadSettings> { GameSettings(bots = listOf("clever")).prepare() }
		assertContains(bot.message.orEmpty(), "clever")
	}

	@Test
	fun `a number of players Dominion isn't for is refused`() {
		assertFailsWith<BadSettings> { GameSettings(players = 1).prepare() }  // no one to play against
		assertFailsWith<BadSettings> { GameSettings(players = 0, bots = listOf("big", "big")).prepare() }
		assertFailsWith<BadSettings> { GameSettings(players = 5, bots = listOf("big", "big")).prepare() }
		GameSettings(players = 2).prepare()
		GameSettings(players = 1, bots = listOf("big")).prepare()
	}

	@Test
	fun `the seed is the settings' own, or a new one, and the same settings and seed deal the same kingdom`() {
		val settings = GameSettings(cards = listOf("smithy", "village"), bots = listOf("big"))
		assertEquals(7, settings.copy(seed = 7).prepare { error("no new seed wanted") }.seed)
		val prepared = settings.prepare { 7 }
		assertEquals(7, prepared.seed)
		assertTrue(prepared.setup.kingdom.containsAll(listOf(Smithy, Village)), "the cards named")
		assertEquals(10, prepared.setup.kingdom.size)
		assertEquals(prepared.setup.kingdom, settings.copy(seed = 7).prepare().setup.kingdom)
	}

	@Test
	fun `--events, --landmarks and --landscapes set how many, and the same seed deals the same ones`() {
		val settings = GameSettings(bots = listOf("big"), events = "1", landmarks = "0", seed = 5)
		val setup = settings.prepare().setup
		assertEquals(1, setup.events.size)
		assertTrue(setup.landmarks.isEmpty())
		assertEquals(setup.events, settings.prepare().setup.events)
		assertEquals(setup.events, settings.prepare().let { it.newRandom(); it.setup.events }, "as undo plays it again")
		assertEquals(2, GameSettings(bots = listOf("big"), landscapes = "2", seed = 9).prepare().setup.let { it.events.size + it.landmarks.size })
		assertEquals("--events 1 --landmarks 0", settings.setupWords())
		assertEquals("--landscapes ..2", GameSettings(landscapes = " ..2 ").setupWords())
	}

	@Test
	fun `a count that isn't one, or that no game can have, is refused`() {
		val bots = listOf("big")
		assertFailsWith<BadSettings> { GameSettings(bots = bots, events = "lots").prepare() }
		assertFailsWith<BadSettings> { GameSettings(bots = bots, events = "3", landscapes = "..2").prepare() }
		// Landmarks are in the pool only with Empires' cards or a named one; with Base alone, none.
		assertFailsWith<BadSettings> { GameSettings(bots = bots, expansions = listOf("base"), landmarks = "1").prepare() }
		assertFailsWith<BadSettings> { GameSettings(bots = bots, cards = listOf("alms", "ball"), events = "..1").prepare() }
	}

	@Test
	fun `each newRandom gives the same numbers, for undo, which plays the game again from the start`() {
		val prepared = GameSettings(bots = listOf("big")).prepare { 12 }
		assertEquals(List(5) { prepared.newRandom().nextInt() }.toSet().size, 1)
	}

	@Test
	fun `the bots are named Bot, or numbered when there are several`() {
		assertEquals(listOf("Bot"), GameSettings(bots = listOf("big")).prepare().botSeats().map { it.name })
		assertEquals(listOf("Bot 1", "Bot 2"), GameSettings(bots = listOf("big", "balanced")).prepare().botSeats().map { it.name })
	}

	@Test
	fun `a prepared game plays to its end with the kingdom it dealt`() {
		val prepared = GameSettings(cards = listOf("smithy"), bots = listOf("balanced")).prepare { 3 }
		val game = prepared.game(listOf(Seat("Ann", HeuristicBot())) + prepared.botSeats(), prepared.newRandom())
		runBlocking { game.playToEnd() }
		assertTrue(game.isOver)
		assertEquals(prepared.setup.kingdom, game.kingdom)
	}
}
