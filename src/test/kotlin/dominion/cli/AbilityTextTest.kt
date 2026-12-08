package dominion.cli

import dominion.cards.Bridge
import dominion.cards.Caravan
import dominion.cards.Collection
import dominion.cards.Lighthouse
import dominion.cards.Monkey
import dominion.cards.Possession
import dominion.cards.Quarry
import dominion.game.CardTest
import dominion.game.PlayerState
import kotlin.test.Test
import kotlin.test.assertEquals

/** The status's lines for abilities: when each works, what it does, and its card, as each player sees it. */
class AbilityTextTest : CardTest(players = 2) {
	private fun linesFor(viewer: PlayerState) = game.abilities.toList().map { describe(it, viewer) }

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
}
