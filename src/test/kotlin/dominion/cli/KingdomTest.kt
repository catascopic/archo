package dominion.cli

import dominion.cards.ADVENTURES_EVENTS
import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.Alms
import dominion.cards.Arena
import dominion.cards.Ball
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
		assertFailsWith<IllegalArgumentException> { parseExpansions(listOf("nocturne"), EXPANSIONS) }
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

	@Test
	fun `with no Events to deal, a seed gives the kingdom it always did`() {
		assertEquals(
			buildKingdom(listOf(Moat), CURRENT_KINGDOM_CARDS, Random(7)),
			buildKingdom(listOf(Moat), emptyList(), CURRENT_KINGDOM_CARDS, emptyList(), Random(7)).piles,
		)
	}
}
