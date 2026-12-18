package dominion.game

import dominion.cards.Copper
import dominion.cards.Count
import dominion.cards.Jester
import dominion.cards.Minion
import dominion.cards.Oracle
import dominion.cards.NativeVillage
import dominion.cards.PirateShip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** The words of cards' choices, read from the encyclopedia: their keys, their owners, and filling in numbers. */
class CardWordsTest : CardTest() {
	@Test
	fun `a choice's key is its constant's name, after its enum's if that isn't Choice, and its owner is its card`() {
		assertEquals("COINS", wordKey(Minion.Choice.COINS))
		assertEquals("Second.COINS", wordKey(Count.Second.COINS))
		assertEquals(Minion, ownerOf(Minion.Choice.COINS))
		assertEquals(Count, ownerOf(Count.First.COPPER))
	}

	@Test
	fun `placeholders take the numbers given, a noun after one is plural unless it's 1, and tokens are left alone`() {
		assertEquals("Put the 1 card there", fillWords("Put the {n|card} there", WordArgs(n = 1)))
		assertEquals("Put the 0 cards there", fillWords("Put the {n|card} there", WordArgs(n = 0)))
		assertEquals("Gain a {card:Gold}", fillWords("Gain a {card:Gold}", WordArgs()), "a card named in the words is left as it is")
		assertEquals("+{\$3} (+{\$1} each)", fillWords("+{\$n} (+{\$1} each)", WordArgs(n = 3)))
		assertEquals("2{VP} and {P}", fillWords("{n}{VP} and {P}", WordArgs(n = 2)))
	}

	@Test
	fun `a card or a player fills a placeholder as a token, the same to everyone`() {
		val args = WordArgs(card = "Gold", player = bob)
		assertEquals("{player:1} discarded {card:Gold}", fillWords("{player} discarded {card}", args))
		assertEquals("Discard {player:1}'s cards", fillWords("Discard {player|poss} cards", args))
		assertEquals("2 Coin tokens", fillWords("{n|Coin token}", WordArgs(n = 2)), "a noun of two words")
	}

	@Test
	fun `rich text reads as plain words, for a log`() {
		assertEquals("Bob discarded Gold", readable("{player:1} discarded {card:Gold}") { game.players[it].name })
	}

	@Test
	fun `there are only three placeholders, the same for every card`() {
		assertFailsWith<IllegalStateException> { fillWords("to receive {boon} twice", WordArgs(card = "The Sun's Gift")) }
		assertFailsWith<IllegalStateException>("one with nothing to fill it") { fillWords("{player} discarded {card}", WordArgs(card = "Gold")) }
	}

	@Test
	fun `a card's word with values says them, as the encyclopedia words it`() {
		val words = Oracle.Phrases.PROMPT.about(player = bob)
		assertEquals("Oracle" to "PROMPT", words.owner.name to words.key)
		assertEquals(WordArgs(player = bob), words.args)
		assertTrue("{player:1}'s" in Phrasebook.say(words), Phrasebook.say(words))
	}

	@Test
	fun `a copy of a card fills the card's placeholder with its name, as its definition does`() {
		val (copper) = game.put(bob.discard, Copper)
		val words = Jester.Phrases.WHO_GAINS.about(card = copper, player = bob)
		assertEquals(WordArgs(card = "Copper", player = bob), words.args)
		assertEquals(words.args, Jester.Phrases.WHO_GAINS.about(card = Copper, player = bob).args)
		assertTrue("{player:1}" in Phrasebook.say(words) && "{card:Copper}" in Phrasebook.say(words), Phrasebook.say(words))
	}

	@Test
	fun `the engine's labels are plain text`() {
		assertEquals("+$3 and 8D, 1VP, P", plainText("+{\$3} and {D8}, 1{VP}, {P}"))
	}

	@Test
	fun `a card that words its choices with numbers gives them with the question, and the label has them`() {
		alice.script.option(NativeVillage.Choice.STASH)
		play(NativeVillage)
		val asked = alice.script.optionChoices.last()
		assertNotEquals(asked.labels[0], asked.labels[1])
		assertEquals(labelOf(NativeVillage.Choice.TAKE, 0), asked.labels[1])
	}

	@Test
	fun `a choice's label comes from its card's words`() {
		assertEquals(plainText(fillWords("+{\$n}", WordArgs(n = 4))), labelOf(PirateShip.Choice.COINS, 4))
	}
}
