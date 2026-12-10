package dominion.cli

import dominion.cards.Bridge
import dominion.cards.Caravan
import dominion.cards.Charlatan
import dominion.cards.Champion
import dominion.cards.Collection
import dominion.cards.Duchy
import dominion.cards.Footpad
import dominion.cards.Hireling
import dominion.cards.Lighthouse
import dominion.cards.Monkey
import dominion.cards.Possession
import dominion.cards.Quarry
import dominion.cards.Silver
import dominion.cards.WarChest
import dominion.game.CardTest
import dominion.game.Player
import dominion.game.script
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The status's "In effect" lines: the game's rules, this turn's data, and abilities (when each
 * works, what it does, and its card), as each player sees them.
 */
class AbilityTextTest : CardTest(players = 2, kingdom = listOf(Footpad, Charlatan, WarChest)) {
	private fun linesFor(viewer: Player) = game.abilities.toList().map { describe(it, viewer) }

	@Test
	fun `modifiers say what they do themselves`() {
		play(Bridge)
		play(Quarry)
		assertEquals(listOf("This turn: Cards cost \$1 less (Bridge)", "This turn: Action cards cost \$2 less (Quarry)"), linesFor(alice))
	}

	@Test
	fun `a trigger's card code says what it does`() {
		play(Collection)
		play(Monkey)
		assertEquals(
			listOf(
				"This turn: +1 VP per Action card gained (Collection)",
				"Until your next turn: +1 Card each time Bob gains a card (Monkey)",
				"At the start of your next turn: Monkey",
			),
			linesFor(alice),
		)
	}

	@Test
	fun `an ability at the start of each turn says so`() {
		play(Hireling)
		assertEquals(listOf("At the start of each of your turns: Hireling"), linesFor(alice))
	}

	@Test
	fun `abilities for the rest of the game say so, and Champion's +1 Action names the cards it's for`() {
		play(Champion)
		assertEquals(
			listOf(
				"From now on: Attacks don't affect you (Champion)",
				"From now on: You get +1 Action before each Action card you play (Champion)",
			),
			linesFor(alice),
		)
	}

	@Test
	fun `another player's abilities are theirs`() {
		play(Lighthouse)
		play(Caravan)
		assertEquals(
			listOf(
				"At the start of Alice's next turn: Alice's Lighthouse",
				"Until Alice's next turn: Attacks don't affect Alice (Alice's Lighthouse)",
				"At the start of Alice's next turn: Alice's Caravan",
			),
			linesFor(bob),
		)
	}

	@Test
	fun `abilities for an extra turn say whose turn`() {
		play(Possession)
		assertEquals(
			listOf(
				"After this turn: You take an extra turn (Alice's Possession)",
				"During your extra turn: Alice makes your decisions (Alice's Possession)",
				"During your extra turn: Bob's trashed cards are set aside (Alice's Possession)",
				"At the end of your extra turn: Bob's cards set aside by Possession go to their discard pile (Alice's Possession)",
			),
			linesFor(bob),
		)
	}

	private val rules = listOf(
		"All game: Anyone who gains a card in an Action phase draws a card (Footpad)",
		"All game: Curses are also Treasures that make \$1 (Charlatan)",
	)

	@Test
	fun `the whole game's rules come first, worded by their cards`() {
		play(Bridge)
		assertEquals(rules + "This turn: Cards cost \$1 less (Bridge)", inEffect(game, alice))
	}

	@Test
	fun `this turn's data shows once there's something to show`() {
		turn.extensions.getOrPut(WarChest::BlockedCards) // read, so it's there, but empty
		assertEquals(rules, inEffect(game, bob))
		bob.script.name(Duchy)
		alice.script.pick(Silver)
		play(WarChest)
		assertEquals(rules + "This turn: Cards named for War Chest: Duchy", inEffect(game, bob))
	}
}
