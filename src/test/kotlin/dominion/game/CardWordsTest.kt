package dominion.game

import dominion.cards.Count
import dominion.cards.Minion
import dominion.cards.Oracle
import dominion.cards.NativeVillage
import dominion.cards.PirateShip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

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
		assertEquals("Put the 1 card there", fillWords("Put the {cards:card} there", mapOf("cards" to 1)))
		assertEquals("Put the 0 cards there", fillWords("Put the {cards:card} there", mapOf("cards" to 0)))
		assertEquals("+{\$3} (+{\$1} each)", fillWords("+{\$coins} (+{\$1} each)", mapOf("coins" to 3)))
		assertEquals("2{VP} and {P}", fillWords("{n}{VP} and {P}", mapOf("n" to 2)))
	}

	@Test
	fun `a card or a player fills a placeholder by name, and the player asked is you`() {
		val args = WordArgs(cards = mapOf("card" to "Gold"), players = mapOf("player" to bob))
		assertEquals("Bob discarded Gold", fillWords("{player} discarded {card}", args, to = alice))
		assertEquals("You discarded Gold", fillWords("{player} discarded {card}", args, to = bob), "capitalized at the start")
		assertEquals("Discard your cards", fillWords("Discard {player:possessive} cards", args, to = bob))
		assertEquals("Discard Bob's cards", fillWords("Discard {player:possessive} cards", args, to = alice))
	}

	@Test
	fun `a card's word with values says them, as the encyclopedia words it`() {
		val words = Oracle.Words.PROMPT.with("player" to bob)
		assertEquals("Oracle" to "PROMPT", ownerOf(words.word).name to wordKey(words.word))
		assertEquals(mapOf("player" to bob), words.args.players)
		assertNotEquals(CardWords.say(words, alice), CardWords.say(words, bob), "\"Bob's\" to Alice, \"your\" to Bob")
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
		assertEquals(mapOf("cards" to 0), asked.numbers)
		assertNotEquals(asked.labels[0], asked.labels[1])
		assertEquals(labelOf(NativeVillage.Choice.TAKE, mapOf("cards" to 0)), asked.labels[1])
	}

	@Test
	fun `a choice's label comes from its card's words`() {
		assertEquals(plainText(fillWords("+{\$coins}", mapOf("coins" to 4))), labelOf(PirateShip.Choice.COINS, mapOf("coins" to 4)))
	}
}
