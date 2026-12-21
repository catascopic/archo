package dominion.remote

import dominion.bots.HeuristicBot
import dominion.cards.Alms
import dominion.cards.Barracks
import dominion.cards.Ferryman
import dominion.cards.Fortress
import dominion.cards.Moat
import dominion.cards.Obelisk
import dominion.cards.Smithy
import dominion.cards.ThroneRoom
import dominion.cards.Village
import dominion.cards.YoungWitch
import dominion.cli.KingdomNames
import dominion.game.Seat
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
	fun `--projects sets how many Projects, and one named is in the game`() {
		val settings = GameSettings(bots = listOf("big"), projects = "1", events = "0", landmarks = "0", seed = 5)
		val setup = settings.prepare().setup
		assertEquals(1, setup.projects.size)
		assertEquals(setup.projects, settings.prepare().setup.projects)
		assertEquals("--events 0 --landmarks 0 --projects 1", settings.setupWords())
		assertEquals(listOf(Barracks), GameSettings(bots = listOf("big"), cards = listOf("barracks"), projects = "1", seed = 3).prepare().setup.projects)
		assertFailsWith<BadSettings> { GameSettings(bots = listOf("big"), expansions = listOf("base"), projects = "1").prepare() }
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
	fun `a card named for an extra pile is never dealt into the random kingdom, and the pile is that card`() {
		val cards = KingdomNames(listOf(YoungWitch), emptyList())
		val pool = GameSettings().pool()
		// Moat is one of the many cards a kingdom could be dealt, so without keeping it out it would turn up in some of these.
		for (seed in 0..300) {
			val setup = setUp(cards, pool, colonies = false, shelters = false, Random(seed), namedExtraPiles = mapOf(YoungWitch.Bane to Moat))
			assertFalse(Moat in setup.kingdom, "Moat dealt with seed $seed")
			assertEquals(10, setup.kingdom.size)
			assertEquals(Moat, setup.extraPiles[YoungWitch.Bane])
		}
	}

	@Test
	fun `setup choices set Bane, Ferryman's pile and Obelisk's pile, and bring their cards into the game`() {
		val settings = GameSettings(bots = listOf("big"), setup = listOf("YoungWitch:Moat", "Ferryman:Fortress", "Obelisk:ThroneRoom"))
		for (seed in 0..30) {
			val prepared = settings.copy(seed = seed).prepare()
			val setup = prepared.setup
			assertTrue(setup.kingdom.containsAll(listOf(YoungWitch, Ferryman, ThroneRoom)), "the cards that choose, and Obelisk's pile: seed $seed")
			assertFalse(Moat in setup.kingdom || Fortress in setup.kingdom, "the piles named for the extra piles aren't kingdom cards: seed $seed")
			assertEquals(mapOf(YoungWitch.Bane to Moat, Ferryman.FerrymanPile to Fortress), setup.extraPiles.toMap())
			assertTrue(Obelisk in setup.landmarks)
			val game = prepared.game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), prepared.newRandom())
			assertEquals("Throne Room", game.extensions.get<Obelisk.ChosenPile>()?.pile?.name)
		}
	}

	@Test
	fun `a choice that can't be made is refused with the settings, not when the game starts`() {
		val bots = listOf("big")
		assertFailsWith<BadSettings> { GameSettings(bots = bots, setup = listOf("YoungWitch:Smithy")).prepare() }  // costs $4
		assertFailsWith<BadSettings> { GameSettings(bots = bots, cards = listOf("moat"), setup = listOf("YoungWitch:Moat")).prepare() }  // already in
		assertFailsWith<BadSettings> { GameSettings(bots = bots, setup = listOf("Obelisk:Gardens")).prepare() }  // not an Action pile
		assertFailsWith<BadSettings> { GameSettings(bots = bots, expansions = listOf("base"), setup = listOf("Obelisk:Ruins")).prepare() }  // no Looter (the Base set has none), so no Ruins
		assertFailsWith<BadSettings> { GameSettings(bots = bots, setup = listOf("Obelisk")).prepare() }
		GameSettings(bots = bots, cards = listOf("marauder"), setup = listOf("Obelisk:Ruins")).prepare()
	}

	@Test
	fun `the choices are shown with the seed, so a game can be dealt again from its title`() {
		val settings = GameSettings(cards = listOf("smithy"), setup = listOf("YoungWitch:Moat", "Obelisk:Throne Room"))
		assertEquals("--cards smithy --setup YoungWitch:Moat Obelisk:ThroneRoom", settings.setupWords())
		assertEquals(emptyList(), GameSettings().setup)
	}

	/** Ten Prosperity cards, so that without `exact` the game is certain to be dealt Colonies. */
	private val prosperous = listOf("bishop", "city", "expand", "forge", "grandmarket", "hoard", "kingscourt", "mint", "vault", "watchtower")

	@Test
	fun `an exact game is the 10 cards named, with nothing drawn at random and no Colonies or Shelters unless said`() {
		val settings = GameSettings(bots = listOf("big"), cards = prosperous, seed = 4)
		assertTrue(settings.prepare().setup.colonies, "without exact, all Prosperity means Colonies")
		val prepared = settings.copy(exact = true).prepare()
		assertEquals(10, prepared.setup.kingdom.size)
		assertEquals(settings.kingdomNames().piles.toSet(), prepared.setup.kingdom.toSet())
		assertFalse(prepared.setup.colonies)
		assertFalse(prepared.setup.shelters)
		assertEquals(Random(4).nextInt(), prepared.newRandom().nextInt(), "setup drew no random numbers")
		assertTrue(settings.copy(exact = true, colonies = true, shelters = true).prepare().setup.let { it.colonies && it.shelters })
	}

	@Test
	fun `an exact game has only the Events and Landmarks named`() {
		val exact = GameSettings(bots = listOf("big"), cards = prosperous, exact = true)
		for (seed in 0..20) {
			val setup = exact.copy(seed = seed).prepare().setup
			assertTrue(setup.events.isEmpty() && setup.landmarks.isEmpty(), "none dealt: seed $seed")
		}
		assertEquals(listOf(Alms), exact.copy(cards = prosperous + "alms").prepare().setup.events)
	}

	@Test
	fun `an exact game without all 10 cards named is refused`() {
		val bots = listOf("big")
		assertFailsWith<BadSettings> { GameSettings(bots = bots, exact = true).prepare() }
		assertFailsWith<BadSettings> { GameSettings(bots = bots, cards = prosperous.take(9), exact = true).prepare() }
		// What a choice brings into the game counts: 9 cards and Young Witch are 10.
		GameSettings(bots = bots, cards = prosperous.take(9), setup = listOf("YoungWitch:Moat"), exact = true).prepare()
	}

	@Test
	fun `an exact game needs every pile the cards choose named, which Young Witch, Ferryman and Obelisk ask for`() {
		val bots = listOf("big")
		val nine = prosperous.take(9)
		assertFailsWith<BadSettings> { GameSettings(bots = bots, cards = nine + "youngwitch", exact = true).prepare() }
		assertFailsWith<BadSettings> { GameSettings(bots = bots, cards = nine + "ferryman", exact = true).prepare() }
		assertFailsWith<BadSettings> { GameSettings(bots = bots, cards = prosperous + "obelisk", exact = true).prepare() }
		val named = GameSettings(bots = bots, cards = prosperous, setup = listOf("Obelisk:KingsCourt"), exact = true).prepare()
		val game = named.game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), named.newRandom())
		assertEquals("King's Court", game.extensions.get<Obelisk.ChosenPile>()?.pile?.name)
	}

	/** Ten cards with Druid, which sets 3 Boons aside. */
	private val druidly = listOf("druid", "smithy", "village", "moat", "militia", "market", "mine", "witch", "chapel", "cellar")
	private val threeBoons = listOf("Druid:TheSkysGift", "Druid:TheSunsGift", "Druid:TheFlamesGift")

	private fun setAside(settings: GameSettings): List<String> {
		val prepared = settings.prepare()
		val game = prepared.game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), prepared.newRandom())
		return game.boons!!.setAside.map { it.name }
	}

	@Test
	fun `Druid's Boons can be named, and are the ones set aside`() {
		val named = setAside(GameSettings(bots = listOf("big"), cards = druidly, setup = threeBoons, seed = 1))
		assertEquals(setOf("The Sky's Gift", "The Sun's Gift", "The Flame's Gift"), named.toSet())
		assertEquals(3, named.size)
		// Without being named they're the top of the deck, as they were: the same seed sets the same ones aside.
		val random = GameSettings(bots = listOf("big"), cards = druidly, seed = 1)
		assertEquals(3, setAside(random).size)
		assertEquals(setAside(random), setAside(random))
		// Fewer than 3 named: the rest are the top ones.
		val one = setAside(random.copy(setup = listOf("Druid:Sky")))
		assertEquals(3, one.size)
		assertEquals("The Sky's Gift", one.first())
	}

	@Test
	fun `a Boon for Druid is named by what it is, once, and no more than 3`() {
		val settings = GameSettings(bots = listOf("big"), cards = druidly)
		assertFailsWith<BadSettings> { settings.copy(setup = listOf("Druid:Moat")).prepare() }
		assertFailsWith<BadSettings> { settings.copy(setup = listOf("Druid:TheSkysGift", "Druid:TheSkysGift")).prepare() }
		assertFailsWith<BadSettings> { settings.copy(setup = threeBoons + "Druid:TheWindsGift").prepare() }
	}

	@Test
	fun `an exact game needs all 3 of Druid's Boons named`() {
		val exact = GameSettings(bots = listOf("big"), cards = druidly, exact = true)
		assertFailsWith<BadSettings> { exact.prepare() }
		assertFailsWith<BadSettings> { exact.copy(setup = threeBoons.take(2)).prepare() }
		assertEquals(3, setAside(exact.copy(setup = threeBoons)).size)
	}

	@Test
	fun `exact is refused with what only random cards need, or with dealing the kingdom again`() {
		val exact = GameSettings(bots = listOf("big"), cards = prosperous, exact = true)
		exact.prepare()
		assertFailsWith<BadSettings> { exact.copy(expansions = listOf("base")).prepare() }
		assertFailsWith<BadSettings> { exact.copy(preview = true).prepare() }
		assertFailsWith<BadSettings> { exact.copy(events = "0").prepare() }
		assertFailsWith<BadSettings> { exact.copy(landmarks = "1").prepare() }
		assertFailsWith<BadSettings> { exact.copy(landscapes = "..2").prepare() }
		assertFailsWith<BadSettings> { exact.copy(reroll = true).prepare() }
		assertEquals("This game's kingdom is exact, so it has only one", Dealing(exact.prepare()).reroll())
	}

	@Test
	fun `exact is shown with the setup, so a game can be dealt again from its title`() {
		assertEquals("--cards smithy --exact", GameSettings(cards = listOf("smithy"), exact = true).setupWords())
		assertEquals(false, GameSettings().exact)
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
