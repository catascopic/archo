package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.EventFormatter
import dominion.game.Action
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.Occurrence
import dominion.game.Play
import dominion.game.PlayerId
import dominion.game.PlayerScope
import dominion.game.Response
import dominion.game.Seat
import dominion.game.Trigger
import dominion.game.Zone
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Possession (2023 version), which needs whole turns: the possessed turn comes after Alice's.
 * Bob's decisions on it are Alice's to make, so everything on that turn is in Alice's script; a
 * question to Bob's own script would fail the test. Both decks are 20 Coppers, so the cards each
 * Clean-up draws are known.
 *
 * Each turn asks its player to play Treasures (if they have any) and to buy a card (Copper and
 * Curse cost $0, so always).
 *
 * Rules: Possession's Card Reference entry, and its detailed timing.
 */
class PossessionTest {
	private val game = scriptedGame(players = 2, kingdom = listOf(Possession, Village, Chapel, Ironworks, Monument, Caravan, Outpost, Masterpiece, Engineer, Villa))
	private val alice = game.players[0]
	private val bob = game.players[1]

	init {
		repeat(20) { game.put(alice.deck, Copper) }
		repeat(20) { game.put(bob.deck, Copper) }
	}

	@AfterTest
	fun everyScriptedAnswerWasUsed() {
		for (player in game.players) assertTrue(player.script.isFinished, "$player has unused scripted answers")
	}

	private fun playTurn() = runBlocking { game.playTurn() }

	/** Each turn so far: "Alice", "Bob+" for an extra turn, "Bob+ (Alice)" for one Alice controlled. */
	private fun turns(): List<String> = game.log.filterIsInstance<GameEvent.TurnStarted>().map {
		game.player(it.player).name + (if (it.extra) "+" else "") + (it.controlledBy?.let { c -> " (${game.player(c).name})" } ?: "")
	}

	private fun eventsOf(n: Int): List<GameEvent> {
		val starts = game.log.indices.filter { game.log[it] is GameEvent.TurnStarted }
		return game.log.subList(starts[n - 1], starts.getOrElse(n) { game.log.size })
	}

	/**
	 * Alice plays [actions] from her hand (put there first), then buys nothing. With Treasures in
	 * her hand by then, she's asked to play them first: [treasuresInHand] says she will be.
	 */
	private fun alicePlays(vararg actions: CardDef, treasuresInHand: Boolean = false) {
		game.put(alice.hand, *actions)
		for (action in actions) alice.script.pick(action)
		if (treasuresInHand) alice.script.pickNothing() // play no Treasures
		alice.script.pickNothing() // buy nothing
	}

	@Test
	fun `the player to the left takes an extra turn after this one, with every decision Alice's and the gains hers`() {
		alicePlays(Possession)
		game.put(bob.hand, Silver)
		alice.script.pick(Silver) // Bob's Treasures, played by Alice
		alice.script.pick(Estate) // Bob's $2 buys an Estate, which Alice gains

		playTurn()

		assertEquals(listOf("Alice", "Bob+ (Alice)"), turns())
		assertTrue(Estate in alice.discard)
		assertTrue(game.cardsOf(bob).none { it.def == Estate }, "Bob gains nothing")
		assertEquals(5, bob.hand.size, "his Clean-up drew as usual")
	}

	@Test
	fun `Bob still takes his own turn after the possessed one`() {
		alicePlays(Possession)
		alice.script.pickNothing() // Bob's possessed turn: buy nothing
		bob.script.pick(Copper, Copper, Copper, Copper, Copper) // his own turn: play his Treasures
		bob.script.pickNothing()

		playTurn()
		playTurn()

		assertEquals(listOf("Alice", "Bob+ (Alice)", "Bob"), turns())
	}

	@Test
	fun `Bob's cards trashed on the possessed turn go to his discard pile at the end of it, after his new hand`() {
		alicePlays(Possession)
		game.put(bob.hand, Chapel, Gold)
		alice.script.pick(Chapel)
		alice.script.pick(Gold) // Chapel trashes Bob's Gold
		alice.script.pickNothing() // buy nothing

		playTurn()

		assertTrue(eventsOf(2).any { it is GameEvent.Moved && it.reason == MoveReason.TRASH && it.card.def == Gold }, "it was trashed")
		assertTrue(game.trash.isEmpty())
		assertEquals(listOf<CardDef>(Chapel, Gold), bob.discard.defs())
		assertTrue(bob.hand.all { it.def == Copper }, "the Gold came back after the draw")
	}

	@Test
	fun `effects about the card Bob gains find none, since Alice gained it`() {
		alicePlays(Possession)
		game.put(bob.hand, Ironworks)
		alice.script.pick(Ironworks)
		alice.script.pick(Estate) // a Victory card: Ironworks would draw Bob a card for it
		alice.script.pickNothing() // buy nothing

		playTurn()

		assertTrue(Estate in alice.discard)
		val drawn = eventsOf(2).count { it is GameEvent.Moved && it.reason == MoveReason.DRAW }
		assertEquals(5, drawn, "only Clean-up's draw")
	}

	@Test
	fun `VP tokens Bob would take on the possessed turn, Alice takes`() {
		alicePlays(Possession)
		game.put(bob.hand, Monument)
		alice.script.pick(Monument)
		alice.script.pickNothing()

		playTurn()

		assertEquals(0, bob.vpTokens)
		assertEquals(1, alice.vpTokens)
	}

	@Test
	fun `a Villa bought on the possessed turn goes into Alice's hand, and no one goes back to an Action phase`() {
		game.put(bob.hand, Silver, Silver)
		alicePlays(Possession)
		alice.script.pick(Silver, Silver)
		alice.script.pick(Villa)

		playTurn()

		assertTrue(Villa in alice.hand)
		assertTrue(game.log.filterIsInstance<GameEvent.PhaseStarted>().none { it.returning })
	}

	@Test
	fun `on the possessed turn Alice can spend Bob's Coffers, never her own`() {
		PlayerScope(game, alice).plusCoffers(1)
		PlayerScope(game, bob).plusCoffers(2)
		alicePlays(Possession)
		alice.script.spendCoffers(2) // Bob's
		alice.script.pick(Estate) // his $2 buys an Estate, which Alice gains

		playTurn()

		assertTrue(Estate in alice.discard)
		assertEquals(0, bob.coffers)
		assertEquals(1, alice.coffers)
	}

	@Test
	fun `Debt Bob would take on the possessed turn, Alice takes, and she can't pay it off with his $`() {
		game.put(bob.hand, Silver)
		alicePlays(Possession)
		alice.script.pick(Silver)
		alice.script.pick(Engineer) // 4 Debt: hers, with Bob's $2 left and no question to pay it off

		playTurn()

		assertTrue(Engineer in alice.discard)
		assertEquals(4, alice.debt)
		assertEquals(0, bob.debt)
	}

	@Test
	fun `on the possessed turn Alice can have Bob pay off his own Debt`() {
		PlayerScope(game, bob).plusDebt(2)
		game.put(bob.hand, Silver)
		alicePlays(Possession)
		alice.script.pick(Silver)
		alice.script.option("2") // asked before Bob's buy, since with Debt he can't buy
		alice.script.pickNothing()

		playTurn()

		assertEquals(0, bob.debt)
	}

	@Test
	fun `a card bought on the possessed turn can't be overpaid for`() {
		PlayerScope(game, bob).plusCoffers(5)
		alicePlays(Possession)
		alice.script.spendCoffers(5)
		alice.script.pick(Masterpiece) // with $2 to spare, but no question

		playTurn()

		assertTrue(Masterpiece in alice.discard)
		assertTrue(alice.discard.none { it.def == Silver })
	}

	@Test
	fun `two Possessions in one turn give one extra turn`() {
		alicePlays(Village, Possession, Possession, treasuresInHand = true) // Village drew a Copper
		alice.script.pickNothing() // the possessed turn: buy nothing
		bob.script.pick(Copper, Copper, Copper, Copper, Copper)
		bob.script.pickNothing()

		playTurn()
		playTurn()

		assertEquals(listOf("Alice", "Bob+ (Alice)", "Bob"), turns())
		assertTrue(game.abilities.isEmpty(), "the second Possession's abilities, whose turn never came, are gone too")
	}

	@Test
	fun `abilities for the possessed turn don't work before it, so on Alice's own turn Bob's trashed card stays trashed and he gains his own Curse`() {
		game.put(alice.hand, Village, Possession, Swindler)
		alice.script.pick(Village)
		alice.script.pick(Possession)
		alice.script.pick(Swindler)
		alice.script.pick(Curse) // Swindler trashed Bob's Copper: a card costing $0 for him
		alice.script.pickNothing() // plays no Treasures (Village drew a Copper)
		alice.script.pickNothing() // buys nothing
		alice.script.pickNothing() // the possessed turn: buys nothing

		playTurn()

		assertEquals(listOf<CardDef>(Copper), game.trash.defs())
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
	}

	// ---- The set-aside is an ordinary when-trash ability (Fortress 2) ----

	/** On the possessed turn, Bob's Chapel trashes his Boomerang, and Alice has [first]'s ability resolve first. */
	private fun bobTrashesKeep(first: CardDef) {
		alicePlays(Possession)
		game.put(bob.hand, Chapel, Boomerang)
		alice.script.pick(Chapel)
		alice.script.pick(Boomerang) // Chapel trashes it
		alice.script.pick(first) // which when-trash ability resolves first: Boomerang's or Possession's
		alice.script.pickNothing() // buy nothing
		playTurn()
	}

	/** Where Boomerang went from the trash on the possessed turn. */
	private fun keepMovedTo(): List<Zone> =
		eventsOf(2).filterIsInstance<GameEvent.Moved>().filter { it.card.def == Boomerang && it.from === game.trash }.map { it.to }

	@Test
	fun `setting Boomerang aside first means it can't go back to Bob's hand, and it comes back at the end of the turn`() {
		bobTrashesKeep(first = Possession)
		assertTrue(keepMovedTo().single() !== bob.hand, "set aside, not into his hand")
		assertTrue(Boomerang in bob.discard)
	}

	@Test
	fun `Boomerang's ability first puts it into Bob's hand, and then Possession's has nothing to set aside`() {
		bobTrashesKeep(first = Boomerang)
		assertTrue(keepMovedTo().single() === bob.hand)
		assertTrue(Boomerang in bob.discard, "discarded from his hand in Clean-up")
	}

	@Test
	fun `Bob's Durations resolve on the possessed turn, which is his next turn`() {
		alice.script.pickNothing() // turn 1: Alice buys nothing
		game.put(bob.hand, Caravan)
		bob.script.pick(Caravan) // turn 2: Bob plays Caravan, which draws a Copper
		bob.script.pickNothing() // plays no Treasures
		bob.script.pickNothing() // and buys nothing
		playTurn()
		playTurn()

		alicePlays(Possession, treasuresInHand = true) // turn 3, with the 5 Coppers she drew
		alice.script.pickNothing() // turn 4, possessed: Bob plays no Treasures
		alice.script.pickNothing() // and buys nothing
		playTurn()

		assertEquals(listOf("Alice", "Bob", "Alice", "Bob+ (Alice)"), turns())
		val drawn = eventsOf(4).count { it is GameEvent.Moved && it.reason == MoveReason.DRAW }
		assertEquals(1 + 5, drawn, "Caravan's +1 Card at the start, then Clean-up")
	}

	@Test
	fun `bots can control each other's turns through whole games`() = runBlocking {
		var controlled = 0
		for (seed in 1..5) {
			val game = Game(
				listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
				kingdom = listOf(Possession, Golem, Familiar, Alchemist, Herbalist, Apprentice, Chapel, Village, Smithy, Market),
				random = Random(seed),
			)
			// The bots never buy Possession, so each starts with one.
			for (player in game.players) game.put(player.hand, Possession)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "seed $seed")
			controlled += game.log.count { it is GameEvent.TurnStarted && it.controlledBy != null }
		}
		assertTrue(controlled >= 5, "every game had possessed turns: $controlled")
	}

	@Test
	fun `the log says who controls the turn`() {
		alicePlays(Possession)
		alice.script.pickNothing()
		playTurn()
		val log = EventFormatter(game)
		assertTrue(game.log.mapNotNull(log::describe).any { it.trim() == "=== Turn 2: Bob (extra turn, controlled by Alice) ===" })
	}

	@Test
	fun `the log says the controller gains what the possessed player buys`() {
		alicePlays(Possession)
		game.put(bob.hand, Silver)
		alice.script.pick(Silver)
		alice.script.pick(Estate)
		playTurn()
		fun linesFor(viewer: PlayerId?) = EventFormatter(game, viewer).let { log -> game.log.mapNotNull(log::describe) }
		// Each line comes after the one before.
		val everyone = linesFor(null)
		val buys = everyone.indexOfFirst { it.trim() == "Bob buys Estate" }
		assertEquals("Alice gains it instead", everyone[buys + 1].trim())
		val forAlice = linesFor(alice.id)
		assertEquals("You gain it instead", forAlice[forAlice.indexOfFirst { it.trim() == "Bob buys Estate" } + 1].trim())
	}
}

/** Like Fortress (Dark Ages): when you trash this, it goes into your hand. It was still trashed. */
private object Boomerang : CardDef("Boomerang", 4), Action, Trigger {
	override suspend fun Play.effect() {
		plusCards(1)
		plusActions(2)
	}

	override fun PlayerScope.onCardTrashed(occurrence: Occurrence.CardTrashed, card: Card): Response? {
		if (occurrence.trashed.card != card || occurrence.trasher != player) return null
		return Response(card, mandatory = true) { game.move(occurrence.trashed, hand) }
	}
}
