package dominion.game

import dominion.bots.HeuristicBot
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.Copper
import dominion.cards.Estate
import dominion.cards.Fortress
import dominion.cards.Gold
import dominion.cards.Masquerade
import dominion.cards.Silver
import dominion.cli.chooseExtraPiles
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How the cards each player has changed over a turn ([GameEvent.TurnEnded]): what the game records,
 * and what each player sees of it ([Sight]): a card they didn't see which it was is counted, not named.
 */
class TurnEndedTest : CardTest(players = 3) {
	private val you = PlayerScope(game, alice)

	/** Runs [action] as a turn of Alice's does, between a turn's start and its end, and gives the turn's changes as each of [viewers] sees them. */
	private fun turnOf(vararg viewers: Player?, action: suspend () -> Unit): Map<Player?, List<CardsChanged>> {
		val start = game.log.size
		val before = game.cardKinds()
		game.record(GameEvent.TurnStarted(alice.id, turnNumber = 1))
		runBlocking { action() }
		game.record(GameEvent.TurnEnded(alice.id, game.changesSince(before)))
		return viewers.associateWith { viewer ->
			val sight = Sight(viewer?.id)
			val seen = game.log.map(sight::see).drop(start)
			(seen.last() as GameEvent.TurnEnded).changes.map { it.inOrder() }
		}
	}

	@Test
	fun `a card that leaves and comes back isn't a change, but a card gained is`() {
		val fortress = game.put(alice.hand, Fortress).single()
		val changes = turnOf(alice) {
			you.trash(fortress) // back to the hand
			you.gain(Silver)
		}
		assertEquals(listOf(CardsChanged(alice.id, gained = listOf(Silver), lost = emptyList())), changes[alice])
	}

	@Test
	fun `a card passed by Masquerade is named only to the players it goes from and to`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Gold)
		game.put(bob.hand, Estate)
		game.put(carol.hand, Silver)
		alice.script.pick(Gold)   // to Bob
		bob.script.pick(Estate)   // to Carol
		carol.script.pick(Silver) // to Alice
		alice.script.pickNothing() // Masquerade's trash

		val masquerade = game.put(alice.hand, Masquerade).single() // in hand before the turn, so not one of its changes
		val changes = turnOf(alice, carol, null) { turn.play(masquerade) }

		assertEquals(
			listOf(
				CardsChanged(alice.id, gained = listOf(Silver), lost = listOf(Gold)),
				CardsChanged(bob.id, gained = listOf(Gold), lost = emptyList(), unseenLost = listOf(carol.id)),
				CardsChanged(carol.id, gained = emptyList(), lost = listOf(Silver), unseenGained = listOf(bob.id)),
			),
			changes[alice],
			"Alice saw what she passed and was passed, not Bob's pass to Carol",
		)
		assertEquals(
			listOf(
				CardsChanged(alice.id, gained = listOf(Silver), lost = emptyList(), unseenLost = listOf(bob.id)),
				CardsChanged(bob.id, gained = emptyList(), lost = listOf(Estate), unseenGained = listOf(alice.id)),
				CardsChanged(carol.id, gained = listOf(Estate), lost = listOf(Silver)),
			),
			changes[carol],
		)
		assertEquals(
			listOf(
				CardsChanged(alice.id, emptyList(), emptyList(), unseenGained = listOf(carol.id), unseenLost = listOf(bob.id)),
				CardsChanged(bob.id, emptyList(), emptyList(), unseenGained = listOf(alice.id), unseenLost = listOf(carol.id)),
				CardsChanged(carol.id, emptyList(), emptyList(), unseenGained = listOf(bob.id), unseenLost = listOf(alice.id)),
			),
			changes[null],
			"someone watching sees no card passed",
		)
	}

	@Test
	fun `a player who passes a card and is passed one of the same kind still shows both to those who saw neither`() {
		game.put(alice.hand, Copper)
		game.put(bob.hand, Estate)
		game.put(carol.hand, Copper)
		alice.script.pick(Copper)  // to Bob
		bob.script.pick(Estate)    // to Carol
		carol.script.pick(Copper)  // to Alice: so nothing of Alice's has changed
		alice.script.pickNothing() // Masquerade's trash
		val masquerade = game.put(alice.hand, Masquerade).single()

		val changes = turnOf(null, bob) { turn.play(masquerade) }

		assertEquals(
			CardsChanged(alice.id, emptyList(), emptyList(), unseenGained = listOf(carol.id), unseenLost = listOf(bob.id)),
			changes.getValue(null).single { it.player == alice.id },
			"someone watching: a card in and a card out, though the game sees no change in Alice's",
		)
		assertEquals(
			CardsChanged(alice.id, gained = emptyList(), lost = listOf(Copper), unseenGained = listOf(carol.id)),
			changes.getValue(bob).single { it.player == alice.id },
			"Bob saw the Copper Alice passed him, not the one she was passed",
		)
	}

	/**
	 * Over bot games with every kingdom card: what each turn's end says changed, for the game and for
	 * each viewer, is what the moves of the turn that change whose a card is add up to, as that viewer
	 * saw them. For the game, that checks the comparison of what everyone had at the turn's start and
	 * end against the moves; for a viewer, that nothing they didn't see is named.
	 */
	@Test
	fun `a turn's changes are what its moves add up to, for the game and as each player sees them`() = runBlocking {
		val seats = listOf(Seat("Alice", HeuristicBot()), Seat("Bob", HeuristicBot()), Seat("Cy", HeuristicBot()))
		ALL_KINGDOM_CARDS.chunked(10).forEachIndexed { i, kingdom ->
			val random = Random(i)
			val played = Game(seats, kingdom, random, extraPiles = chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random)).also { it.playToEnd(turnLimit = 30) }
			for (viewer in listOf<PlayerId?>(PlayerId(0), PlayerId(1), PlayerId(2), null)) {
				val sight = Sight(viewer)
				checkTurns(played.log.map(sight::see), "kingdom $i, viewer ${viewer?.index}")
			}
			checkTurns(played.log, "kingdom $i, the game")
		}
	}

	private fun checkTurns(log: List<GameEvent>, where: String) {
		var moves: MutableList<GameEvent.CardMove>? = null
		for (event in log) when (event) {
			is GameEvent.TurnStarted -> moves = mutableListOf()
			is GameEvent.CardMove -> moves?.takeIf { event.from.owner != event.to.owner }?.add(event)
			is GameEvent.TurnEnded -> {
				assertEquals(addUp(moves.orEmpty()), event.changes.map { it.inOrder() }, where)
				moves = null
			}
			else -> {}
		}
	}

	/** What [moves] add up to for each player: the kinds of card seen, netted; those not seen, counted. */
	private fun addUp(moves: List<GameEvent.CardMove>): List<CardsChanged> {
		val players = moves.flatMap { listOfNotNull(it.from.owner, it.to.owner) }.distinct().sortedBy { it.index }
		return players.mapNotNull { player ->
			val net = mutableMapOf<CardDef, Int>()
			val unseenGained = mutableListOf<PlayerId?>()
			val unseenLost = mutableListOf<PlayerId?>()
			for (move in moves) {
				val def = (move as? GameEvent.Moved)?.card?.def
				if (move.to.owner == player) if (def != null) net.merge(def, 1, Int::plus) else unseenGained += move.from.owner
				if (move.from.owner == player) if (def != null) net.merge(def, -1, Int::plus) else unseenLost += move.to.owner
			}
			CardsChanged(
				player,
				net.flatMap { (def, n) -> List(maxOf(n, 0)) { def } },
				net.flatMap { (def, n) -> List(maxOf(-n, 0)) { def } },
				unseenGained,
				unseenLost,
			).inOrder().takeUnless { it.isEmpty }
		}
	}

	/** In one order, to compare: the kinds by name, the players by seat. */
	private fun CardsChanged.inOrder() = CardsChanged(
		player, gained.sortedBy { it.name }, lost.sortedBy { it.name }, unseenGained.sortedBy { it?.index ?: -1 }, unseenLost.sortedBy { it?.index ?: -1 },
	)
}
