package dominion.remote

import dominion.cards.Copper
import dominion.cards.Minion
import dominion.cards.Nobles
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.script
import kotlin.test.Test
import kotlin.test.assertEquals

/** What each option of an option question is, as data, so a client can use its own words for it. */
class OptionKeysTest : CardTest(players = 2) {
	@Test
	fun `a card's own choice is named by its card, its kind of choice and the choice`() {
		assertEquals(OptionKey("choice", name = "COINS", card = "Minion", group = "Choice"), optionKey(Minion.Choice.COINS))
		assertEquals(OptionKey("choice", name = "CARDS", card = "Nobles", group = "Choice"), optionKey(Nobles.Choice.CARDS))
	}

	@Test
	fun `cards, piles, yes and no, and none have their own kinds`() {
		assertEquals(OptionKey("card", name = "Copper"), optionKey(Copper))
		assertEquals(OptionKey("pile", name = "Silver"), optionKey(game.supply.pileNamed("Silver")))
		assertEquals(OptionKey("yesNo", name = "yes"), optionKey(true))
		assertEquals(OptionKey("yesNo", name = "no"), optionKey(false))
		assertEquals(OptionKey("yesNo", name = "yes", card = "Chancellor"), optionKey(true, dominion.cards.Chancellor))
		assertEquals(OptionKey("none"), optionKey(null))
		assertEquals(OptionKey("other"), optionKey(42))
	}

	@Test
	fun `the question and the log's record of the choice carry the keys`() {
		val choice = OptionChoice("Choose one", listOf(Option("Attack", Minion.Choice.ATTACK), Option("+\$2", Minion.Choice.COINS)))
		val ask = asked(game, choice).ask as Ask.Option
		assertEquals(listOf(Minion.Choice.ATTACK, Minion.Choice.COINS).map(::optionKey), ask.keys)

		// Nobles: +3 Cards, or +2 Actions
		alice.script.option(Nobles.Choice.ACTIONS)
		play(Nobles)
		val chosen = game.log.filterIsInstance<GameEvent.OptionsChosen>().last()
		assertEquals(listOf(Nobles.Choice.ACTIONS), chosen.values)
	}
}
