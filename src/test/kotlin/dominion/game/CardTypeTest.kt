package dominion.game

import dominion.cards.AbandonedMine
import dominion.cards.Astrolabe
import dominion.cards.BandOfMisfits
import dominion.cards.Blockade
import dominion.cards.Coronet
import dominion.cards.Cultist
import dominion.cards.DameJosephine
import dominion.cards.Demesne
import dominion.cards.Diadem
import dominion.cards.DistantLands
import dominion.cards.Farm
import dominion.cards.FoolsGold
import dominion.cards.Followers
import dominion.cards.Hovel
import dominion.cards.Knights
import dominion.cards.Mill
import dominion.cards.OvergrownEstate
import dominion.cards.Pirate
import dominion.cards.Tunnel
import kotlin.test.Test
import kotlin.test.assertEquals

/** Card types come out in the order they're printed in, whatever order they're declared in. */
class CardTypeTest {
	private fun printed(types: Set<CardType>) = types.joinToString("–")

	@Test
	fun `each card's types are in printed order`() {
		val expected = mapOf(
			Blockade to "Action–Duration–Attack", // Duration before Attack
			Pirate to "Action–Duration–Reaction",
			DameJosephine to "Action–Attack–Knight–Victory", // Victory isn't always last...
			DistantLands to "Action–Reserve–Victory",
			Mill to "Action–Victory",
			Farm to "Treasure–Victory",
			Tunnel to "Victory–Reaction", // ...and Reaction comes after it
			OvergrownEstate to "Victory–Shelter",
			Hovel to "Reaction–Shelter",
			Demesne to "Action–Victory–Reward",
			Coronet to "Action–Treasure–Reward",
			Astrolabe to "Treasure–Duration",
			FoolsGold to "Treasure–Reaction",
			Followers to "Action–Attack–Prize",
			Diadem to "Treasure–Prize",
			Cultist to "Action–Attack–Looter",
			AbandonedMine to "Action–Ruins",
			BandOfMisfits to "Action–Command",
		)
		for ((card, types) in expected) assertEquals(types, printed(card.types), card.name)
	}

	@Test
	fun `a split pile's types are in printed order too`() {
		assertEquals("Action–Attack–Knight", printed(Knights.types))
		assertEquals("Action–Attack–Knight", printed(SplitPile("Test", Cost(5), setOf(CardType.KNIGHT, CardType.ATTACK, CardType.ACTION), emptyList(), false).types))
	}
}
