package dominion.game

import dominion.bots.HeuristicBot
import dominion.card.CardDef
import dominion.cards.Baron
import dominion.cards.Cellar
import dominion.cards.CountingHouse
import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Explorer
import dominion.cards.Lookout
import dominion.cards.Province
import dominion.cards.KingsCourt
import dominion.cards.Lurker
import dominion.cards.Mine
import dominion.cards.Moneylender
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.WarChest
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The prompts cards worded from their choices ([CardSpec]), as a player sees them when the card is played. */
class CardPromptTest {
	/** A bot that keeps the prompt of every card choice it's asked. */
	private class Recorder(private val bot: HeuristicBot = HeuristicBot()) : Decider by bot {
		val prompts = mutableListOf<String>()

		override suspend fun chooseCards(game: Game, player: PlayerState, choice: CardChoice): Answer<List<CardInstance>> {
			prompts += choice.prompt
			return bot.chooseCards(game, player, choice)
		}
	}

	private val recorder = Recorder()
	private val game = Game(
		listOf(Seat("A", recorder), Seat("B", HeuristicBot())),
		kingdom = listOf(CountingHouse, KingsCourt, Lurker, Mine, Moneylender, Smithy, WarChest),
		Random(0),
	)
	private val alice = game.players[0]

	/** Alice plays [card] with nothing else in hand but [hand]; returns the prompts she was shown. */
	private fun play(card: CardDef, vararg hand: CardDef): List<String> = runBlocking {
		val turn = game.beginTurn(alice)
		for (c in alice.hand.toList()) game.trash(c)
		val played = game.put(alice.hand, card).single()
		game.put(alice.hand, *hand)
		turn.play(played)
		recorder.prompts.toList()
	}

	@Test
	fun `Mine asks for a Treasure, then offers a Treasure costing up to $3 more`() {
		assertEquals(listOf("You may trash a Treasure from your hand", "Gain a Treasure costing up to \$6 to your hand"), play(Mine, Silver))
	}

	@Test
	fun `Moneylender adds what it gives`() {
		assertEquals(listOf("You may trash a Copper from your hand for +\$3"), play(Moneylender, Copper))
	}

	@Test
	fun `King's Court says three times`() {
		assertEquals("You may play an Action card from your hand three times", play(KingsCourt, Smithy).first())
	}

	@Test
	fun `Lurker says where the Action card is`() {
		val prompts = play(Lurker)
		assertTrue(prompts.single() in listOf("Trash an Action card from the Supply", "Gain an Action card from the trash"), "$prompts")
	}

	@Test
	fun `War Chest's gain says what can't be gained`() {
		assertEquals(listOf("Gain a card costing up to \$5 that wasn't named for War Chest this turn"), play(WarChest))
	}

	@Test
	fun `Baron's discard says what it's for`() {
		assertEquals(listOf("You may discard an Estate from your hand for +\$4 (if you don't, you gain one)"), play(Baron, Estate))
	}

	@Test
	fun `Cellar's discard joins what follows with a comma`() {
		assertEquals(listOf("Discard any number of cards from your hand, then draw that many"), play(Cellar, Estate))
	}

	@Test
	fun `Explorer reveals a Province from the hand`() {
		assertEquals(listOf("You may reveal a Province from your hand"), play(Explorer, Province))
	}

	@Test
	fun `cards being looked at are the ones you're looking at`() {
		game.put(alice.deck, Copper, Estate, Silver)
		assertEquals(listOf("Trash a card you're looking at", "Discard a card you're looking at"), play(Lookout))
	}

	@Test
	fun `Counting House takes Coppers from the discard pile`() {
		game.put(alice.discard, Copper)
		assertEquals(listOf("Take any number of Coppers from your discard pile into your hand"), play(CountingHouse))
	}
}
