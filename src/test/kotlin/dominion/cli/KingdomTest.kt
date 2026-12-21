package dominion.cli

import dominion.cards.ADVENTURES_EVENTS
import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.ALL_PROJECTS
import dominion.cards.Alms
import dominion.cards.Arena
import dominion.cards.Ball
import dominion.cards.Barracks
import dominion.cards.EXPANSION_EVENTS
import dominion.cards.Trade
import dominion.cards.TradeRoute
import dominion.cards.TravellingFair
import dominion.cards.BASE_SET
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cards.EXPANSIONS
import dominion.cards.INTRIGUE
import dominion.cards.PREVIEW
import dominion.cards.PROSPERITY
import dominion.cards.CouncilRoom
import dominion.cards.Feast
import dominion.cards.GrandMarket
import dominion.cards.KingsCourt
import dominion.cards.Mine
import dominion.cards.MiningVillage
import dominion.cards.Moat
import dominion.cards.ThroneRoom
import dominion.cards.Witch
import dominion.cards.WolfDen
import dominion.cli.asOneWord
import dominion.game.Landscape
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class KingdomTest {
	/** Names, one each, as the command line gives them. */
	private fun parse(vararg names: String) = parseCardNames(names.toList(), ALL_KINGDOM_CARDS)

	@Test
	fun `expansion names give their cards, in any case`() {
		assertEquals(BASE_SET + INTRIGUE, parseExpansions(listOf("BaseSet", "Intrigue"), EXPANSIONS))
		assertEquals(BASE_SET, parseExpansions(listOf("base set"), EXPANSIONS), "one name, with a space in it")
		assertEquals(INTRIGUE, parseExpansions(listOf("INTRIGUE"), EXPANSIONS))
	}

	@Test
	fun `an expansion named twice gives its cards once`() {
		assertEquals(INTRIGUE, parseExpansions(listOf("intrigue, Intri"), EXPANSIONS))
	}

	@Test
	fun `unknown, ambiguous and split expansion names are explained`() {
		assertFailsWith<IllegalArgumentException> { parseExpansions(listOf("menagerie"), EXPANSIONS) }
		assertContains(assertFailsWith<IllegalArgumentException> { parseExpansions(listOf("dark", "ages"), EXPANSIONS) }.message!!, "darkages")
		val ambiguous = assertFailsWith<IllegalArgumentException> { parseExpansions(listOf("p"), EXPANSIONS) }.message!!
		assertContains(ambiguous, "Prosperity")
		assertContains(ambiguous, "Preview")
	}

	@Test
	fun `a kingdom from one expansion uses only its cards`() {
		val kingdom = buildKingdom(emptyList(), parseExpansions(listOf("Intrigue"), EXPANSIONS), Random(3))
		assertEquals(10, kingdom.size)
		assertTrue(kingdom.all { it in INTRIGUE })
	}

	@Test
	fun `Preview cards are only named, never in the default pool, but Prosperity's are`() {
		assertTrue(PREVIEW.none { it in CURRENT_KINGDOM_CARDS })
		assertTrue(PROSPERITY.all { it in CURRENT_KINGDOM_CARDS })
	}

	@Test
	fun `each name is one word, or one item, in any case, and commas separate them too`() {
		assertEquals(listOf(ThroneRoom, Witch, CouncilRoom), parse("throneroom", "witch", "CouncilRoom"))
		assertEquals(listOf(Witch, ThroneRoom, Moat), parse("witch, Throne Room,MOAT"), "a name with a space in it, as JSON can send it")
		assertEquals(listOf(KingsCourt), parse("kingscourt"), "punctuation doesn't matter")
	}

	@Test
	fun `a name split into words is refused, saying to write it as one`() {
		// "grand" alone would be Grand Market, by its start, and "market" Market: not what was meant.
		for ((names, oneWord) in listOf(listOf("throne", "room") to "throneroom", listOf("witch", "council", "room") to "councilroom", listOf("grand", "market") to "grandmarket")) {
			// `*` spreads an array into a vararg's arguments, as Python's `*args` does.
			val error = assertFailsWith<IllegalArgumentException>(names.toString()) { parse(*names.toTypedArray()) }
			assertContains(error.message!!, oneWord, message = "what to write instead")
		}
	}

	@Test
	fun `the start of a name is enough, but a full name wins`() {
		assertEquals(listOf(ThroneRoom, MiningVillage), parse("throne", "mining"))
		assertEquals(listOf(Mine), parse("mine"), "Mine, not Mining Village")
	}

	@Test
	fun `no two cards, Events, Landmarks or expansions are the same name in one word`() {
		val names = ALL_KINGDOM_CARDS.flatMap { pile -> pile.kinds.map { it.name } + pile.name }.distinct() +
			(ALL_EVENTS + ALL_LANDMARKS).map { it.name }
		val clashes = names.groupBy { asOneWord(it).lowercase() }.filterValues { it.size > 1 }
		assertEquals(emptyMap(), clashes)
		assertEquals(EXPANSIONS.size, EXPANSIONS.keys.map { asOneWord(it).lowercase() }.toSet().size)
	}

	@Test
	fun `1st-edition cards can be named`() {
		assertEquals(listOf(Feast), parse("feast"))
	}

	@Test
	fun `unknown and ambiguous names are explained`() {
		assertContains(assertFailsWith<IllegalArgumentException> { parse("witch, wizard") }.message!!, "wizard")
		val ambiguous = assertFailsWith<IllegalArgumentException> { parse("secret") }.message!!
		assertContains(ambiguous, "Secret Passage")
		assertContains(ambiguous, "Secret Chamber")
	}

	@Test
	fun `nothing named means no cards`() {
		assertEquals(emptyList(), parse())
		assertEquals(emptyList(), parse("", " , "))
	}

	@Test
	fun `a kingdom has the chosen cards plus random ones up to 10`() {
		val kingdom = buildKingdom(listOf(Witch, Feast), CURRENT_KINGDOM_CARDS, Random(1))
		assertEquals(10, kingdom.size)
		assertTrue(Witch in kingdom && Feast in kingdom)
		assertEquals(10, kingdom.toSet().size, "no duplicates")
	}

	@Test
	fun `naming all 10 cards leaves the random numbers untouched`() {
		val random = Random(42)
		buildKingdom(CURRENT_KINGDOM_CARDS.take(10), CURRENT_KINGDOM_CARDS, random)
		assertEquals(Random(42).nextInt(), random.nextInt(), "so a seed replays the same shuffles")
	}

	@Test
	fun `the same seed gives the same kingdom`() {
		assertEquals(
			buildKingdom(listOf(Moat), CURRENT_KINGDOM_CARDS, Random(7)),
			buildKingdom(listOf(Moat), CURRENT_KINGDOM_CARDS, Random(7)),
		)
	}

	// ---- Events ----

	@Test
	fun `Events are named with the cards, and a full name wins over a longer one it starts`() {
		val named = parseKingdomNames(listOf("witch", "travellingfair", "trade", "traderoute"), ALL_KINGDOM_CARDS, ALL_EVENTS)
		assertEquals(listOf(Witch, TradeRoute), named.piles)
		assertEquals(listOf(TravellingFair, Trade), named.events)
	}

	@Test
	fun `an expansion's Events come with it`() {
		assertEquals(ADVENTURES_EVENTS, parseExpansionLandscapes(listOf("adventures", "base"), EXPANSIONS, EXPANSION_EVENTS))
		assertEquals(emptyList(), parseExpansionLandscapes(listOf("base"), EXPANSIONS, EXPANSION_EVENTS))
	}

	@Test
	fun `Events are dealt with the cards, no more than 2, and some games get none`() {
		val counts = (1..200).map { seed ->
			val dealt = buildKingdom(emptyList(), emptyList(), CURRENT_KINGDOM_CARDS, ALL_EVENTS, Random(seed))
			assertEquals(10, dealt.piles.toSet().size)
			assertEquals(dealt.events.toSet().size, dealt.events.size)
			dealt.events.size
		}
		assertEquals(setOf(0, 1, 2), counts.toSet())
	}

	@Test
	fun `named Events count towards the 2`() {
		for (seed in 1..50) {
			val dealt = buildKingdom(emptyList(), listOf(Alms), CURRENT_KINGDOM_CARDS, ALL_EVENTS, Random(seed))
			assertTrue(dealt.events.size <= 2 && dealt.events.first() == Alms)
			assertEquals(listOf(Alms, Ball), buildKingdom(emptyList(), listOf(Alms, Ball), CURRENT_KINGDOM_CARDS, ALL_EVENTS, Random(seed)).events)
		}
	}

	@Test
	fun `Landmarks are named with the cards and Events`() {
		val named = parseKingdomNames(listOf("witch", "arena", "alms", "wolfden"), ALL_KINGDOM_CARDS, ALL_EVENTS, ALL_LANDMARKS)
		assertEquals(listOf(Witch), named.piles)
		assertEquals(listOf(Alms), named.events)
		assertEquals(listOf(Arena, WolfDen), named.landmarks)
	}

	@Test
	fun `Landmarks are dealt with Events and the cards, no more than 2 of them together`() {
		val dealt = (1..300).map { seed -> buildKingdom(emptyList(), emptyList(), CURRENT_KINGDOM_CARDS, ALL_EVENTS + ALL_LANDMARKS, Random(seed)) }
		assertTrue(dealt.all { it.landscapes.size <= 2 && it.piles.size == 10 })
		assertTrue(dealt.any { it.landmarks.isNotEmpty() } && dealt.any { it.events.isNotEmpty() && it.landmarks.isNotEmpty() })
		val withArena = buildKingdom(emptyList(), listOf(Arena), CURRENT_KINGDOM_CARDS, ALL_EVENTS + ALL_LANDMARKS, Random(1))
		assertEquals(Arena, withArena.landmarks.first())
	}

	// ---- --events, --landmarks, --landscapes ----

	@Test
	fun `a count is a number, or a range with either end left out`() {
		assertEquals(CountRange(2, 2), CountRange.parse("2"))
		assertEquals(CountRange(0, 2), CountRange.parse("0..2"))
		assertEquals(CountRange(0, 1), CountRange.parse("..1"))
		assertEquals(CountRange(1, null), CountRange.parse("1.."))
		assertEquals(CountRange(1, 3), CountRange.parse(" 1..3 "))
		for (text in listOf("", "x", "-1", "2..1", "1..2..3", "1...2", "a..b", "1.5")) {
			assertFailsWith<IllegalArgumentException>(text) { CountRange.parse(text) }
		}
		// As typed back, each reads as the same range.
		for (text in listOf("2", "0..2", "..1", "1..", "1..3")) assertEquals(CountRange.parse(text), CountRange.parse(CountRange.parse(text).toString()))
	}

	private val landscapePool = ALL_EVENTS + ALL_LANDMARKS

	private fun dealt(seed: Int, named: List<Landscape> = emptyList(), limits: LandscapeLimits) =
		buildKingdom(emptyList(), named, CURRENT_KINGDOM_CARDS, landscapePool, Random(seed), limits = limits)

	@Test
	fun `a number asks for exactly that many Events, a range for any number in it`() {
		val exactly = (1..60).map { dealt(it, limits = LandscapeLimits(events = CountRange.parse("2"))) }
		assertTrue(exactly.all { it.events.size == 2 && it.piles.size == 10 })
		val within = (1..200).map { dealt(it, limits = LandscapeLimits(events = CountRange.parse("0..2"))).events.size }
		assertEquals(setOf(0, 1, 2), within.toSet())
	}

	@Test
	fun `Landmarks and the total are limited the same way`() {
		val landmarks = (1..100).map { dealt(it, limits = LandscapeLimits(landmarks = CountRange.parse("1.."))) }
		assertTrue(landmarks.all { it.landmarks.isNotEmpty() && it.landscapes.size <= 2 }, "at least one, and the 2 as always")
		val none = (1..50).map { dealt(it, limits = LandscapeLimits(landscapes = CountRange.parse("0"))) }
		assertTrue(none.all { it.landscapes.isEmpty() })
		val three = (1..50).map { dealt(it, limits = LandscapeLimits(landscapes = CountRange.parse("3"))) }
		assertTrue(three.all { it.landscapes.size == 3 }, "the 2 is only what's dealt when nothing says more")
		val mixed = (1..200).map { dealt(it, limits = LandscapeLimits(events = CountRange.parse("..1"), landscapes = CountRange.parse("2"))) }
		assertTrue(mixed.all { it.events.size <= 1 && it.landscapes.size == 2 })
		assertTrue(mixed.any { it.events.isEmpty() } && mixed.any { it.events.size == 1 }, "either split turns up")
	}

	@Test
	fun `asking for more Events than the 2 deals them, if it's the Events that ask`() {
		val dealt = dealt(1, limits = LandscapeLimits(events = CountRange.parse("3")))
		assertEquals(3, dealt.events.size)
		assertTrue(dealt.landmarks.isEmpty())
	}

	@Test
	fun `named Events and Landmarks count towards the limits`() {
		for (seed in 1..40) {
			val one = dealt(seed, named = listOf(Alms), limits = LandscapeLimits(events = CountRange.parse("1")))
			assertEquals(listOf(Alms), one.events)
			val two = dealt(seed, named = listOf(Alms), limits = LandscapeLimits(events = CountRange.parse("2")))
			assertEquals(2, two.events.size)
			assertEquals(Alms, two.events.first())
			assertEquals(listOf(Alms, Arena), dealt(seed, named = listOf(Alms, Arena), limits = LandscapeLimits(landscapes = CountRange.parse("2"))).landscapes)
		}
	}

	@Test
	fun `a game's limits are checked against the cards named and the pool`() {
		fun counts(limits: LandscapeLimits, events: Int = 0, landmarks: Int = 0, freeEvents: Int = 5, freeLandmarks: Int = 5) =
			landscapeCounts(limits, events, landmarks, freeEvents, freeLandmarks)
		// More named than the limit allows, more asked than there are, and totals no split can make.
		assertFailsWith<IllegalArgumentException> { counts(LandscapeLimits(events = CountRange.parse("..1")), events = 2) }
		assertFailsWith<IllegalArgumentException> { counts(LandscapeLimits(landmarks = CountRange.parse("2")), freeLandmarks = 0) }
		assertFailsWith<IllegalArgumentException> { counts(LandscapeLimits(events = CountRange.parse("3"), landscapes = CountRange.parse("..2"))) }
		assertFailsWith<IllegalArgumentException> { counts(LandscapeLimits(landscapes = CountRange.parse("4..")), freeEvents = 1, freeLandmarks = 1) }
		// And ones that can be met: the total's bounds are what the kinds allow together.
		assertEquals(0..2, counts(LandscapeLimits()).total)
		assertEquals(1..2, counts(LandscapeLimits(landscapes = CountRange.parse("1.."), events = CountRange.parse("..1"), landmarks = CountRange.parse("..1"))).total)
	}

	// ---- Projects ----

	@Test
	fun `Projects are named with the cards, Events and Landmarks`() {
		val named = parseKingdomNames(listOf("witch", "arena", "barracks", "alms"), ALL_KINGDOM_CARDS, ALL_EVENTS, ALL_LANDMARKS, ALL_PROJECTS)
		assertEquals(listOf(Witch), named.piles)
		assertEquals(listOf(Barracks), named.projects)
		assertEquals(listOf(Alms, Arena, Barracks), named.landscapes)
	}

	@Test
	fun `Projects are dealt with the other landscapes, no more than 2 of them together`() {
		val pool = ALL_EVENTS + ALL_LANDMARKS + ALL_PROJECTS
		val dealt = (1..300).map { seed -> buildKingdom(emptyList(), emptyList(), CURRENT_KINGDOM_CARDS, pool, Random(seed)) }
		assertTrue(dealt.all { it.landscapes.size <= 2 && it.piles.size == 10 })
		assertTrue(dealt.any { it.projects.isNotEmpty() } && dealt.any { it.events.isNotEmpty() && it.projects.isNotEmpty() })
	}

	@Test
	fun `--projects limits the Projects, and the others share what's left of the total`() {
		val pool = ALL_EVENTS + ALL_LANDMARKS + ALL_PROJECTS
		fun dealt(seed: Int, limits: LandscapeLimits) = buildKingdom(emptyList(), emptyList(), CURRENT_KINGDOM_CARDS, pool, Random(seed), limits = limits)
		val exactly = (1..60).map { dealt(it, LandscapeLimits(projects = CountRange.parse("2"))) }
		assertTrue(exactly.all { it.projects.size == 2 && it.events.isEmpty() && it.landmarks.isEmpty() })
		val none = (1..60).map { dealt(it, LandscapeLimits(projects = CountRange.parse("0"), landscapes = CountRange.parse("2"))) }
		assertTrue(none.all { it.projects.isEmpty() && it.landscapes.size == 2 })
		val mixed = (1..200).map { dealt(it, LandscapeLimits(projects = CountRange.parse("1"), landscapes = CountRange.parse("2"))) }
		assertTrue(mixed.all { it.projects.size == 1 && it.landscapes.size == 2 })
		assertTrue(mixed.any { it.events.size == 1 } && mixed.any { it.landmarks.size == 1 })
		assertFailsWith<IllegalArgumentException> {
			landscapeCounts(LandscapeLimits(projects = CountRange.parse("2")), 0, 0, 5, 5, namedProjects = 0, freeProjects = 1)
		}
	}

	@Test
	fun `with no Events to deal, a seed gives the kingdom it always did`() {
		assertEquals(
			buildKingdom(listOf(Moat), CURRENT_KINGDOM_CARDS, Random(7)),
			buildKingdom(listOf(Moat), emptyList(), CURRENT_KINGDOM_CARDS, emptyList(), Random(7)).piles,
		)
	}
}
