package dominion.game

import dominion.cards.WarChest
import dominion.bots.HeuristicBot
import dominion.cards.BandOfMisfits
import dominion.cards.Caravan
import dominion.cards.Charlatan
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.GreatHall
import dominion.cards.Silver
import dominion.cards.Smithy
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a [CardSpec] allows, and the words made from it: the noun phrases, and whole prompts. */
class CardSpecTest {
	private fun game(vararg kingdom: KingdomPile) =
		Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom.toList(), Random(0))

	private val game = game(Smithy, GreatHall)

	private fun CardSpec.allows(vararg cards: CardDef) = cards.all { matches(game, it) }

	// ---- Matching ----

	@Test
	fun `a type allows cards of that type, Action-Victory cards counting as both`() {
		assertTrue(TreasureCard.allows(Copper, Silver, Gold))
		assertFalse(TreasureCard.allows(Estate))
		assertTrue(ActionCard.allows(Smithy, GreatHall))
		assertTrue(VictoryCard.allows(Estate, GreatHall))
		assertFalse(VictoryCard.allows(Smithy))
	}

	@Test
	fun `types are the game's, so with Charlatan a Curse is a Treasure`() {
		assertFalse(TreasureCard.matches(game, Curse))
		assertTrue(TreasureCard.matches(game(Charlatan), Curse))
	}

	@Test
	fun `qualifiers narrow the head`() {
		assertTrue((TreasureCard except Copper).allows(Silver, Gold))
		assertFalse((TreasureCard except Copper).allows(Copper))
		assertTrue((AnyCard costing upTo(4)).allows(Copper, Estate, Silver, Smithy))
		assertFalse((AnyCard costing upTo(4)).allows(Duchy))
		assertTrue((AnyCard costing exactly(3)).allows(GreatHall, Silver))
		assertFalse((ActionCard costing lessThan(4)).allows(Smithy))
		assertTrue(named(Copper).allows(Copper))
		assertFalse(named(Copper).allows(Silver))
		assertFalse(AnyCard.where(WarChest.Phrases.NOT_NAMED) { it != Gold }.allows(Gold))
	}

	@Test
	fun `a card not of a type, worded as the rules do`() {
		val nonVictory = notOfType(CardType.VICTORY)
		assertTrue(nonVictory.allows(Copper, Smithy))
		assertFalse(nonVictory.allows(Estate))
		assertFalse(nonVictory.allows(GreatHall), "an Action-Victory card is still a Victory card")
		assertEquals("a non-Victory card", nonVictory.one())
		assertEquals("non-Treasure cards costing up to \$4", (notOfType(CardType.TREASURE) costing upTo(4)).noun(plural = true))
		assertTrue(notOfType(CardType.TREASURE).matches(game, Curse))
		assertFalse(notOfType(CardType.TREASURE).matches(game(Charlatan), Curse), "with Charlatan, a Curse is a Treasure")
	}

	// ---- Words ----

	@Test
	fun `nouns follow the rules' wording, with a or an`() {
		assertEquals("a Treasure", TreasureCard.one())
		assertEquals("an Action card", ActionCard.one())
		assertEquals("a Victory card", VictoryCard.one())
		assertEquals("an {card:Estate}", named(Estate).one())
		assertEquals("a card", AnyCard.one())
		assertEquals("a Treasure other than {card:Copper}", (TreasureCard except Copper).one())
		assertEquals("a card costing up to \$4", (AnyCard costing upTo(4)).one())
		assertEquals("an Action card costing less than \$5", (ActionCard costing lessThan(5)).one())
	}

	@Test
	fun `names joined with or allow either, and name each`() {
		val spec = named(Silver) or named(Gold)
		assertTrue(spec.matches(game, Gold) && spec.matches(game, Silver))
		assertFalse(spec.matches(game, Copper))
		assertEquals("a {card:Silver} or {card:Gold}", spec.one())
		assertEquals("{card:Silver}s or {card:Gold}s", spec.noun(plural = true))
		assertEquals("a {card:Copper} or {card:Silver} or {card:Gold}", (named(Copper) or spec).one())
	}

	@Test
	fun `a type and a name joined with or allow either (Tournament's Prize or Duchy)`() {
		val spec = ofType(CardType.ACTION) or named(Gold)
		assertTrue(spec.matches(game, Smithy) && spec.matches(game, Gold))
		assertFalse(spec.matches(game, Silver))
	}

	@Test
	fun `types joined with or allow either, and name each`() {
		val spec = ActionCard or TreasureCard
		assertTrue(spec.allows(Smithy, Copper, GreatHall))
		assertFalse(spec.matches(game, Estate))
		assertEquals("an Action or Treasure", spec.one())
		assertEquals("Action or Treasure cards", spec.noun(plural = true))
		assertEquals("a Treasure or Victory card", (TreasureCard or VictoryCard).one())
		assertEquals("Treasure or Victory cards", (TreasureCard or VictoryCard).noun(plural = true))
		assertEquals(
			"You may set aside an Action or Treasure from your hand to play at the start of your next turn",
			choicePrompt(Purpose.SET_ASIDE, spec, 0, 1, source = "from your hand", suffix = "to play at the start of your next turn"),
		)
	}

	@Test
	fun `types left out are worded together`() {
		val spec = ActionCard costing lessThan(6) except CardType.COMMAND except CardType.DURATION
		assertTrue(spec.allows(Smithy, GreatHall))
		assertFalse(spec.allows(BandOfMisfits), "a Command")
		assertFalse(spec.allows(Caravan), "a Duration")
		assertEquals("an Action card costing less than \$6 that isn't a Command or Duration", spec.one())
		assertEquals("a card that isn't an Action", (AnyCard except CardType.ACTION).one())
	}

	@Test
	fun `plurals`() {
		assertEquals("Treasures", TreasureCard.noun(plural = true))
		assertEquals("Action cards", ActionCard.noun(plural = true))
		assertEquals("{card:Copper}s", named(Copper).noun(plural = true))
		assertEquals("cards costing up to \$4", (AnyCard costing upTo(4)).noun(plural = true))
	}

	@Test
	fun `prompts are worded from the purpose, the numbers, the spec and where the cards are`() {
		assertEquals("You may trash a Treasure from your hand", choicePrompt(Purpose.TRASH, TreasureCard, 0, 1, source = "from your hand"))
		assertEquals("Put a Victory card from your hand onto your deck", choicePrompt(Purpose.TOP_DECK, VictoryCard, 1, 1, source = "from your hand"))
		assertEquals(
			"You may play an Action card from your hand twice",
			choicePrompt(Purpose.PLAY, ActionCard, 0, 1, source = "from your hand", suffix = "twice"),
		)
		assertEquals("Trash up to 4 cards from your hand", choicePrompt(Purpose.TRASH, AnyCard, 0, 4, source = "from your hand"))
		assertEquals("You may discard 2 cards from your hand", choicePrompt(Purpose.DISCARD, AnyCard, 2, 2, optional = true, source = "from your hand"))
		assertEquals(
			"Take any number of {card:Copper}s from your discard pile into your hand",
			choicePrompt(Purpose.TAKE_INTO_HAND, named(Copper), 0, ANY_NUMBER, source = "from your discard pile"),
		)
		assertEquals("Gain a card costing up to \$5 to your hand", choicePrompt(Purpose.GAIN, AnyCard costing upTo(5), 1, 1, after = "to your hand"))
	}

	@Test
	fun `a GainLimit's spec adds the cost the given-up card allows`() {
		val mine = GainLimit(+3, gains = TreasureCard)
		assertEquals("a Treasure costing up to \$6", mine.specFor(game, Silver).one())
		assertEquals("a card costing up to \$4", GainLimit(fixedLimit = 4).specFor(game, Gold).one())
	}
}
