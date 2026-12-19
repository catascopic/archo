package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.chooseExtraPiles
import dominion.game.Bonus
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.PlayerScope
import dominion.game.Seat
import dominion.game.Zone
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The Hinterlands cards. Alice plays them on her turn; Bob and Carol are the other players. Border
 * Village's and Tunnel's cases came over with them from the previews.
 */
class HinterlandsTest : CardTest(
	players = 3,
	kingdom = listOf(Village, Smithy, Moat, Watchtower, ThroneRoom, Farmland, Inn, Souk, BorderVillage, Tunnel, Trail, Berserker, Nomads, Trader),
) {
	/** Empties the Supply pile of [card]. */
	private fun emptyPile(card: CardDef) {
		for (c in game.supply.pileNamed(card.name)!!.toList()) game.trash(c)
	}

	// ---- Crossroads ----

	@Test
	fun `Crossroads draws a card per Victory card in hand, and the first gives +3 Actions`() {
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(alice.hand, Estate, Duchy, Copper)
		val actions = turn.actions
		play(Crossroads)
		assertEquals(3 + 2, alice.hand.size)
		assertEquals(actions + 3, turn.actions)
		assertTrue(game.log.filterIsInstance<GameEvent.Revealed>().single().wholeHand)
	}

	@Test
	fun `a second Crossroads this turn gives no Actions`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate)
		play(Crossroads)
		val actions = turn.actions
		play(Crossroads)
		assertEquals(actions, turn.actions)
		assertEquals(3, alice.hand.size, "Estate and a card from each")
	}

	@Test
	fun `Throne Room on Crossroads gives +3 Actions once, but draws twice`() {
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(alice.hand, Crossroads, Estate)
		val actions = turn.actions
		alice.script.pick(Crossroads)
		play(ThroneRoom)
		assertEquals(actions + 3, turn.actions)
		assertEquals(3, alice.hand.size, "Estate and a card from each play")
	}

	// ---- Fool's Gold ----

	@Test
	fun `the first Fool's Gold played makes $1, the next ones $4`() {
		play(FoolsGold)
		assertEquals(1, turn.coins)
		play(FoolsGold)
		play(FoolsGold)
		assertEquals(1 + 4 + 4, turn.coins)
		assertEquals(listOf(CardType.TREASURE, CardType.REACTION), FoolsGold.types.toList())
	}

	@Test
	fun `when another player gains a Province, each Fool's Gold in hand may be trashed for a Gold onto the deck`() = runBlocking {
		game.put(alice.deck, Copper)
		game.put(alice.hand, FoolsGold, FoolsGold)
		alice.script.response(FoolsGold)
		alice.script.response(FoolsGold) // the other one, for the same Province
		bob.gains(Province)
		assertEquals(listOf<CardDef>(FoolsGold, FoolsGold), game.trash.defs())
		assertEquals(listOf<CardDef>(Copper, Gold, Gold), alice.deck.defs(), "bottom to top")
	}

	@Test
	fun `Fool's Gold is optional, and isn't offered for your own Province or another card`() = runBlocking {
		game.put(alice.hand, FoolsGold)
		alice.script.noResponse()
		bob.gains(Province)
		alice.gains(Province) // the script fails if she's asked
		bob.gains(Duchy)
		assertEquals(listOf<CardDef>(FoolsGold), alice.hand.defs())
	}

	// ---- Develop ----

	@Test
	fun `Develop gains a card costing $1 more and one costing $1 less onto the deck, in the chosen order`() {
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		alice.script.option(Develop.Choice.LESS_FIRST)
		alice.script.pick(Moat) // $2 first...
		alice.script.pick(Smithy) // ...then $4, on top
		play(Develop)
		assertEquals(listOf<CardDef>(Silver), game.trash.defs())
		assertEquals(listOf<CardDef>(Moat, Smithy), alice.deck.defs(), "bottom to top")
	}

	@Test
	fun `with nothing costing $1 less, Develop gains only the other, without asking the order`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		alice.script.pick(Village) // $3; nothing costs $1
		play(Develop)
		assertEquals(listOf<CardDef>(Village), alice.deck.defs())
	}

	// ---- Guard Dog: a Reaction that plays itself ----

	@Test
	fun `Guard Dog draws 2, and 2 more with 5 or fewer cards in hand`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Estate, Estate)
		play(GuardDog)
		assertEquals(2 + 2 + 2, alice.hand.size)
	}

	@Test
	fun `with 6 cards in hand after drawing, Guard Dog draws no more`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Estate, Estate, Estate, Estate)
		play(GuardDog)
		assertEquals(4 + 2, alice.hand.size)
	}

	@Test
	fun `Bob may play Guard Dog when Alice plays an Attack, before it does anything, and it's discarded in her Clean-up`() = runBlocking {
		game.put(bob.deck, Copper, Copper, Copper, Copper)
		game.put(bob.hand, GuardDog, Estate, Estate, Estate)
		bob.script.response(GuardDog) // play it
		bob.script.pick(Estate, Estate, Estate, Copper) // then Militia: down to 3, from 7
		play(Militia)
		assertEquals(3, bob.hand.size)
		assertEquals(listOf<CardDef>(GuardDog), bob.inPlay.defs())
		turn.cleanUp()
		assertTrue(bob.inPlay.isEmpty())
		assertTrue(GuardDog in bob.discard.defs())
	}

	@Test
	fun `Guard Dog isn't played against your own Attack`() {
		game.put(alice.hand, GuardDog)
		play(Militia) // the script fails if Alice is asked
		assertEquals(listOf<CardDef>(GuardDog), alice.hand.defs())
	}

	@Test
	fun `a Guard Dog drawn by another can be played against the same Attack`() {
		game.put(bob.deck, Copper, Copper, Copper, Copper, Copper, GuardDog, Copper) // the last is the top
		game.put(bob.hand, GuardDog)
		bob.script.response(GuardDog) // play it: it draws the other
		bob.script.response(GuardDog) // play that one too
		bob.script.pick(Copper, Copper, Copper) // Militia: down to 3, from 6
		play(Militia)
		assertEquals(listOf<CardDef>(GuardDog, GuardDog), bob.inPlay.defs())
		assertEquals(3, bob.hand.size)
	}

	// ---- Oasis ----

	@Test
	fun `Oasis gives +1 Card, +1 Action and +$1, then discards a card`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		val actions = turn.actions
		alice.script.pick(Estate)
		play(Oasis)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Estate), alice.discard.defs())
		assertEquals(actions + 1, turn.actions)
		assertEquals(1, turn.coins)
	}

	@Test
	fun `Oasis gives its bonuses with nothing to discard`() {
		val actions = turn.actions
		play(Oasis)
		assertEquals(actions + 1, turn.actions)
		assertEquals(1, turn.coins)
	}

	// ---- Scheme ----

	@Test
	fun `Scheme may put an Action card onto the deck as it's discarded from play, even itself`() = runBlocking {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper)
		game.put(alice.inPlay, Village)
		play(Scheme)
		alice.script.no() // not the Village, discarded first
		alice.script.yes() // the Scheme
		turn.cleanUp()
		assertEquals(listOf<CardDef>(Village), alice.discard.defs().filter { it != Copper })
		assertTrue(Scheme in alice.hand.defs(), "put onto the deck, so drawn in the new hand")
	}

	@Test
	fun `Scheme saves only one card`() = runBlocking {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper)
		game.put(alice.inPlay, Village)
		play(Scheme)
		alice.script.yes() // the Village: the Scheme isn't asked about
		turn.cleanUp()
		assertTrue(Village in alice.hand.defs())
		assertTrue(Scheme in alice.discard.defs())
	}

	@Test
	fun `Throne Room on Scheme saves two`() = runBlocking {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Scheme)
		alice.script.pick(Scheme)
		play(ThroneRoom)
		alice.script.yes() // the Throne Room
		alice.script.yes() // the Scheme
		turn.cleanUp()
		assertTrue(alice.hand.defs().containsAll(listOf(ThroneRoom, Scheme)))
	}

	// ---- Jack of All Trades ----

	@Test
	fun `Jack gains a Silver, may discard the top card, draws up to 5, and may trash a non-Treasure`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Gold)
		game.put(alice.hand, Estate)
		alice.script.no() // keep the Gold on top
		alice.script.pick(Estate) // the only non-Treasure
		play(JackOfAllTrades)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Copper, Copper, Gold), alice.hand.defs().sortedBy { it.name })
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertTrue("You may trash a non-Treasure card from your hand" in alice.script.prompts)
	}

	@Test
	fun `Jack's discarded top card is replaced by the draw`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper, Estate)
		alice.script.yes() // discard the Estate
		play(JackOfAllTrades)
		assertEquals(listOf<CardDef>(Silver, Estate), alice.discard.defs())
		assertEquals(5, alice.hand.size)
	}

	@Test
	fun `Jack draws nothing with 5 cards in hand already`() {
		game.put(alice.deck, Gold)
		game.put(alice.hand, Copper, Copper, Copper, Copper, Copper)
		alice.script.no()
		play(JackOfAllTrades)
		assertEquals(5, alice.hand.size)
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	// ---- Nomads: +$ outside a play ----

	@Test
	fun `Nomads gives +1 Buy and +$2`() {
		val buys = turn.buys
		play(Nomads)
		assertEquals(buys + 1, turn.buys)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `gaining Nomads gives +$2, without asking`() = runBlocking {
		alice.gains(Nomads)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `trashing Nomads gives +$2`() {
		game.put(alice.hand, Nomads)
		alice.script.pick(Nomads) // Chapel: trash it
		play(Chapel)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Nomads gained on another player's turn gives nobody anything`() = runBlocking {
		bob.gains(Nomads)
		assertEquals(0, turn.coins, "Alice's $ is hers alone")
	}

	// ---- Spice Merchant ----

	@Test
	fun `Spice Merchant trashes a Treasure for +2 Cards and +1 Action`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Copper)
		val actions = turn.actions
		alice.script.pick(Copper)
		alice.script.option(SpiceMerchant.Choice.CARDS)
		play(SpiceMerchant)
		assertEquals(2, alice.hand.size)
		assertEquals(actions + 1, turn.actions)
	}

	@Test
	fun `Spice Merchant trashes a Treasure for +1 Buy and +$2`() {
		game.put(alice.hand, Copper)
		val buys = turn.buys
		alice.script.pick(Copper)
		alice.script.option(SpiceMerchant.Choice.COINS)
		play(SpiceMerchant)
		assertEquals(buys + 1, turn.buys)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Spice Merchant with no Treasure trashed gives no choice`() {
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		play(SpiceMerchant)
		assertEquals(0, turn.coins)
		assertTrue(game.trash.isEmpty())
	}

	// ---- Trader: exchanging ----

	@Test
	fun `Trader trashes a card and gains a Silver per $1 it costs`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(Trader)
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs())
	}

	@Test
	fun `Trader counts the cost after it's trashed, so Highway makes it fewer`() {
		play(Highway)
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		play(Trader)
		assertEquals(List<CardDef>(5) { Silver }, alice.discard.defs())
	}

	@Test
	fun `Trader trashing a Copper gains nothing`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		play(Trader)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `revealing Trader exchanges a gained card for a Silver, which isn't gaining it`() = runBlocking {
		game.put(alice.hand, Trader)
		val duchies = game.supply.pileNamed(Duchy.name)!!.size
		val silvers = game.supply.pileNamed(Silver.name)!!.size
		alice.script.response(Trader) // reveal it
		alice.gains(Duchy)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
		assertEquals(duchies, game.supply.pileNamed(Duchy.name)!!.size, "the Duchy is back")
		assertEquals(silvers - 1, game.supply.pileNamed(Silver.name)!!.size)
		assertEquals(listOf<CardDef>(Duchy), turn.gainedBy(alice).map { it.def }, "the Duchy was gained; the Silver wasn't")
		assertEquals(listOf<CardDef>(Trader), alice.hand.defs())
		assertTrue(game.log.filterIsInstance<GameEvent.Moved>().any { it.reason == MoveReason.EXCHANGE && it.card.def == Silver })
	}

	@Test
	fun `Bob may exchange the Curse from Alice's Witch for a Silver`() {
		game.put(bob.hand, Trader)
		val curses = game.supply.pileNamed(Curse.name)!!.size
		bob.script.response(Trader)
		play(Witch)
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
		assertEquals(curses - 1, game.supply.pileNamed(Curse.name)!!.size, "only Carol's Curse is gone")
	}

	@Test
	fun `with no Silver left, Trader isn't offered`() = runBlocking {
		emptyPile(Silver)
		game.put(alice.hand, Trader)
		alice.gains(Duchy) // the script fails if Alice is asked
		assertEquals(listOf<CardDef>(Duchy), alice.discard.defs())
	}

	@Test
	fun `a second Trader isn't offered once the first has exchanged the card`() = runBlocking {
		game.put(alice.hand, Trader, Trader)
		alice.script.response(Trader) // the script fails if she's asked again
		alice.gains(Duchy)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	@Test
	fun `a Trader gained to the hand can exchange itself`() = runBlocking {
		alice.script.response(Trader)
		aliceGains(Trader, alice.hand)
		assertTrue(alice.hand.isEmpty())
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	// ---- Trail: "you may play it" when gained, trashed or discarded ----

	@Test
	fun `gaining Trail, you may play it, using no Action`() = runBlocking {
		game.put(alice.deck, Copper)
		val actions = turn.actions
		alice.script.response(Trail) // play it
		alice.gains(Trail)
		assertEquals(listOf<CardDef>(Trail), alice.inPlay.defs())
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(actions + 1, turn.actions, "its +1 Action, with none used")
	}

	@Test
	fun `playing a gained Trail is optional`() = runBlocking {
		alice.script.noResponse()
		alice.gains(Trail)
		assertEquals(listOf<CardDef>(Trail), alice.discard.defs())
	}

	@Test
	fun `trashing Trail, you may play it from the trash`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Trail, Estate)
		alice.script.pick(Trail, Estate) // Chapel: trash both
		alice.script.response(Trail) // play it
		play(Chapel)
		assertEquals(listOf<CardDef>(Chapel, Trail), alice.inPlay.defs())
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `a Trail that Watchtower trashes as it's gained is played once at most`() = runBlocking {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Watchtower)
		alice.script.response(Watchtower) // both want to resolve: Watchtower first
		alice.script.yes() // trash the Trail
		alice.script.response(Trail) // its when-trash ability: play it
		// Its when-gain ability has lost track of it now, so the script fails if it asks.
		alice.gains(Trail)
		assertEquals(listOf<CardDef>(Trail), alice.inPlay.defs())
		assertTrue(game.trash.isEmpty())
	}

	@Test
	fun `Trail discarded to Militia draws after the discarding, which isn't done again`() {
		game.put(bob.deck, Copper)
		game.put(bob.hand, Trail, Estate, Copper, Copper, Copper)
		bob.script.pick(Trail, Estate) // Militia: down to 3
		bob.script.response(Trail) // play it
		play(Militia)
		assertEquals(listOf<CardDef>(Trail), bob.inPlay.defs())
		assertEquals(3 + 1, bob.hand.size, "Trail's card on top of the 3 (Village Green 5)")
	}

	@Test
	fun `a Trail that another Trail's draw shuffles into the deck can't be played`() {
		game.put(alice.hand, Trail, Trail)
		alice.script.pick(Trail, Trail) // Cellar: discard both
		alice.script.response(Trail) // play one: its +1 Card shuffles the other in, and draws it
		play(Cellar)
		assertEquals(listOf<CardDef>(Cellar, Trail), alice.inPlay.defs())
		assertEquals(listOf<CardDef>(Trail), alice.hand.defs())
	}

	// ---- Weaver ----

	@Test
	fun `Weaver gains two Silvers, or a card costing up to 4`() {
		alice.script.option(Weaver.Choice.SILVERS)
		play(Weaver)
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs())
		alice.script.option(Weaver.Choice.CARD)
		alice.script.pick(Smithy)
		play(Weaver)
		assertEquals(listOf<CardDef>(Silver, Silver, Smithy), alice.discard.defs())
	}

	@Test
	fun `Weaver discarded on another player's turn may be played, and is discarded in that Clean-up without asking`() = runBlocking {
		game.put(bob.hand, Weaver, Copper, Copper, Copper)
		bob.script.pick(Weaver) // Militia: discard it
		bob.script.response(Weaver) // play it
		bob.script.option(Weaver.Choice.SILVERS)
		play(Militia)
		assertEquals(listOf<CardDef>(Weaver), bob.inPlay.defs())
		assertEquals(listOf<CardDef>(Silver, Silver), bob.discard.defs())
		turn.cleanUp() // discarded in Clean-up: the script fails if Bob is asked to play it
		assertEquals(listOf<CardDef>(Silver, Silver, Weaver), bob.discard.defs())
	}

	@Test
	fun `playing a discarded Weaver is optional`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Weaver)
		alice.script.pick(Weaver) // Cellar: discard it
		alice.script.noResponse() // don't play it
		play(Cellar)
		assertEquals(listOf<CardDef>(Weaver), alice.discard.defs())
	}

	// ---- Berserker ----

	@Test
	fun `Berserker gains a cheaper card, and the others discard down to 3`() {
		game.put(bob.hand, Estate, Copper, Copper, Copper)
		alice.script.pick(Smithy)
		bob.script.pick(Estate)
		play(Berserker)
		assertEquals(listOf<CardDef>(Smithy), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Copper, Copper), bob.hand.defs())
	}

	@Test
	fun `gaining Berserker with an Action in play plays it, without asking`() = runBlocking {
		play(Village)
		alice.script.pick(Silver) // the played Berserker's gain
		alice.gains(Berserker)
		assertEquals(listOf<CardDef>(Village, Berserker), alice.inPlay.defs())
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	@Test
	fun `gaining Berserker with no Action in play doesn't play it`() = runBlocking {
		alice.gains(Berserker)
		assertEquals(listOf<CardDef>(Berserker), alice.discard.defs())
	}

	@Test
	fun `a Berserker that Watchtower put onto the deck is lost track of, so it isn't played`() = runBlocking {
		play(Village)
		game.put(alice.hand, Watchtower)
		alice.script.response(Watchtower) // both want to resolve: Watchtower first
		alice.script.no() // onto the deck
		alice.gains(Berserker)
		assertEquals(listOf<CardDef>(Berserker), alice.deck.defs())
		assertEquals(listOf<CardDef>(Village), alice.inPlay.defs())
	}

	// ---- Cartographer ----

	@Test
	fun `Cartographer looks at 4, discards any of them, and puts the rest back in any order`() {
		game.put(alice.deck, Copper, Estate, Curse, Silver, Gold) // Gold on top, drawn
		alice.script.pick(Curse, Estate)
		alice.script.order(Silver, Copper)
		play(Cartographer)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		assertEquals(setOf<CardDef>(Curse, Estate), alice.discard.defs().toSet())
		assertEquals(listOf<CardDef>(Copper, Silver), alice.deck.defs(), "bottom to top")
	}

	// ---- Cauldron ----

	@Test
	fun `Cauldron makes $2 and +1 Buy, and the third Action gained this turn gives the others a Curse`() = runBlocking {
		val buys = turn.buys
		alice.gains(Village) // before it's played: still counts
		play(Cauldron)
		assertEquals(2, turn.coins)
		assertEquals(buys + 1, turn.buys)
		alice.gains(Smithy)
		alice.gains(Silver) // not an Action
		assertTrue(bob.discard.isEmpty())
		alice.gains(Village) // the third Action
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
		alice.gains(Village) // the fourth gives nothing
		assertEquals(1, bob.discard.size)
	}

	@Test
	fun `Cauldron gives nothing if the third Action was gained before it was played`() = runBlocking {
		repeat(3) { alice.gains(Village) }
		play(Cauldron)
		alice.gains(Village)
		assertTrue(bob.discard.isEmpty())
	}

	@Test
	fun `a player who revealed Moat when Cauldron was played gets no Curse`() = runBlocking {
		game.put(bob.hand, Moat)
		bob.script.response(Moat)
		play(Cauldron)
		repeat(3) { alice.gains(Village) }
		assertTrue(bob.discard.isEmpty())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
	}

	@Test
	fun `Alice resolves Cauldron, so Bob's Curse comes before his Monkey draws for the same gain`() = runBlocking {
		turn.cleanUp()
		val bobsTurn = game.beginTurn(bob)
		bobsTurn.play(game.put(bob.hand, Monkey).single()) // until his next turn, Alice (on his right) gaining draws him a card
		bobsTurn.cleanUp()
		game.put(bob.deck, Watchtower, Copper, Copper) // Watchtower third from the top
		val alicesTurn = game.beginTurn(alice)
		alicesTurn.play(game.put(alice.hand, Cauldron).single())
		repeat(3) { alice.gains(Village) } // the script fails if Bob is offered Watchtower for his Curse
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertTrue(Watchtower in bob.hand.defs(), "drawn by Monkey, after the Curse")
	}

	@Test
	fun `another player's Action gains don't count for Cauldron`() = runBlocking {
		play(Cauldron)
		repeat(3) { bob.gains(Village) }
		assertTrue(carol.discard.isEmpty())
	}

	// ---- Haggler ----

	@Test
	fun `Haggler gains a cheaper non-Victory card when Alice buys a card`() {
		play(Haggler)
		play(Silver)
		assertEquals(4, turn.coins)
		alice.script.pick(Smithy) // bought
		alice.script.pick(Silver) // Haggler's
		runBlocking { turn.buyPhase() }
		assertEquals(listOf<CardDef>(Smithy, Silver), alice.discard.defs())
		assertTrue("Gain a non-Victory card costing less than \$4" in alice.script.prompts)
	}

	@Test
	fun `Haggler gives nothing for a card gained without buying it`() = runBlocking {
		play(Haggler)
		alice.gains(Smithy)
		assertEquals(listOf<CardDef>(Smithy), alice.discard.defs())
	}

	// ---- Highway ----

	@Test
	fun `Highway makes cards cost $1 less this turn, and Throne Room makes it $2`() {
		play(Highway)
		assertEquals(5, game.costOf(Gold).coins)
		game.put(alice.hand, Highway)
		alice.script.pick(Highway)
		play(ThroneRoom)
		assertEquals(3, game.costOf(Gold).coins)
		assertEquals(0, game.costOf(Copper).coins, "never below \$0")
	}

	@Test
	fun `Highway's reduction lasts the turn even once the Highway has left play`() = runBlocking {
		play(Highway)
		PlayerScope(game, alice).trash(alice.inPlay.single())
		assertEquals(5, game.costOf(Gold).coins)
		turn.cleanUp()
		assertEquals(6, game.costOf(Gold).coins, "but only this turn")
	}

	// ---- Inn ----

	@Test
	fun `Inn gives +2 Cards and +2 Actions, then discards 2`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate)
		val actions = turn.actions
		alice.script.pick(Estate, Copper)
		play(Inn)
		assertEquals(1, alice.hand.size)
		assertEquals(actions + 2, turn.actions)
	}

	@Test
	fun `gaining Inn shuffles the Action cards chosen from the discard pile into the deck, the Inn too`() = runBlocking {
		game.put(alice.deck, Gold)
		game.put(alice.discard, Smithy, Copper, Village)
		alice.script.pick(Smithy, Inn) // not the Village
		alice.gains(Inn)
		assertEquals(setOf<CardDef>(Gold, Smithy, Inn), alice.deck.defs().toSet())
		assertEquals(setOf<CardDef>(Copper, Village), alice.discard.defs().toSet())
		assertEquals(3, game.log.filterIsInstance<GameEvent.Shuffled>().single().cardCount)
	}

	@Test
	fun `gaining Inn shuffles the deck even with no cards chosen`() = runBlocking {
		game.put(alice.deck, Gold, Copper)
		alice.script.pickNothing()
		alice.gains(Inn)
		assertEquals(listOf<CardDef>(Inn), alice.discard.defs())
		assertEquals(1, game.log.filterIsInstance<GameEvent.Shuffled>().size)
	}

	@Test
	fun `an Inn shuffled into the deck is lost track of, so Watchtower isn't offered`() = runBlocking {
		game.put(alice.hand, Watchtower)
		alice.script.response(Inn) // its ability first
		alice.script.pick(Inn) // shuffle itself in; the script fails if Watchtower is offered next
		alice.gains(Inn)
		assertEquals(listOf<CardDef>(Inn), alice.deck.defs())
	}

	// ---- Margrave ----

	@Test
	fun `Margrave gives +3 Cards and +1 Buy, and the others draw a card then discard down to 3`() {
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(bob.deck, Estate)
		game.put(bob.hand, Copper, Copper, Copper, Copper)
		val buys = turn.buys
		bob.script.pick(Estate, Copper)
		play(Margrave)
		assertEquals(3, alice.hand.size)
		assertEquals(buys + 1, turn.buys)
		assertEquals(3, bob.hand.size)
		assertEquals(setOf<CardDef>(Estate, Copper), bob.discard.defs().toSet())
		assertTrue(carol.discard.isEmpty(), "Carol drew nothing and has nothing to discard")
	}

	// ---- Souk ----

	@Test
	fun `Souk gives +1 Buy and +$7, less $1 per card in hand`() {
		game.put(alice.hand, Copper, Copper, Estate)
		val buys = turn.buys
		play(Souk)
		assertEquals(4, turn.coins)
		assertEquals(buys + 1, turn.buys)
	}

	@Test
	fun `Souk takes $ from everything you have, not only its own`() {
		play(Gold)
		game.put(alice.hand, *Array(9) { Copper })
		play(Souk)
		assertEquals(3 + 7 - 9, turn.coins)
	}

	@Test
	fun `Souk never takes you below $0, and the log says how much it took`() {
		game.put(alice.hand, *Array(10) { Copper })
		play(Souk)
		assertEquals(0, turn.coins)
		assertTrue(GameEvent.BonusGiven(alice.id, Bonus.COINS, -7) in game.log)
	}

	@Test
	fun `gaining Souk may trash up to 2 cards from hand`() = runBlocking {
		game.put(alice.hand, Estate, Curse, Copper)
		alice.script.pick(Estate, Curse)
		alice.gains(Souk)
		assertEquals(setOf<CardDef>(Estate, Curse), game.trash.defs().toSet())
		assertTrue("Trash up to 2 cards from your hand" in alice.script.prompts)
	}

	// ---- Stables ----

	@Test
	fun `Stables discards a Treasure for +3 Cards and +1 Action`() {
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(alice.hand, Silver)
		val actions = turn.actions
		alice.script.pick(Silver)
		play(Stables)
		assertEquals(3, alice.hand.size)
		assertEquals(actions + 1, turn.actions)
	}

	@Test
	fun `Stables' discard is optional, and gives nothing without it`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Silver)
		val actions = turn.actions
		alice.script.pickNothing()
		play(Stables)
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
		assertEquals(actions, turn.actions)
	}

	// ---- Wheelwright ----

	@Test
	fun `Wheelwright may discard a card to gain an Action costing as much or less`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Silver)
		val actions = turn.actions
		alice.script.pick(Silver)
		alice.script.pick(Village) // $3, as much as Silver
		play(Wheelwright)
		assertEquals(listOf<CardDef>(Silver, Village), alice.discard.defs())
		assertEquals(actions + 1, turn.actions)
		assertTrue("Gain an Action card costing up to \$3" in alice.script.prompts)
	}

	@Test
	fun `Wheelwright's discard is optional`() {
		game.put(alice.hand, Silver)
		alice.script.pickNothing()
		play(Wheelwright)
		assertTrue(alice.discard.isEmpty())
	}

	// ---- Witch's Hut ----

	@Test
	fun `Witch's Hut draws 4, and discarding 2 Actions, revealed, gives the others a Curse`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Village, Smithy)
		alice.script.pick(Village, Smithy)
		play(WitchsHut)
		assertEquals(4, alice.hand.size)
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
		val revealed = game.log.filterIsInstance<GameEvent.Revealed>().single()
		assertEquals(setOf<CardDef>(Village, Smithy), revealed.cards.defs().toSet())
	}

	@Test
	fun `Witch's Hut gives no Curse unless both discarded cards are Actions`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Village)
		alice.script.pick(Village, Copper)
		play(WitchsHut)
		assertTrue(bob.discard.isEmpty())
	}

	@Test
	fun `Moat protects from Witch's Hut`() {
		game.put(alice.hand, Village, Smithy)
		game.put(bob.hand, Moat)
		bob.script.response(Moat)
		alice.script.pick(Village, Smithy)
		play(WitchsHut)
		assertEquals(listOf<CardDef>(Moat), bob.hand.defs())
		assertTrue(bob.discard.isEmpty())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
	}

	// ---- Farmland ----

	@Test
	fun `gaining Farmland trashes a card from hand to gain one costing exactly $2 more`() = runBlocking {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		alice.script.pick(Smithy) // $4
		alice.gains(Farmland)
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
		assertEquals(listOf<CardDef>(Farmland, Smithy), alice.discard.defs())
		assertEquals(2, game.score(alice), "Farmland's 2 VP; the Estate is gone")
	}

	@Test
	fun `Farmland can't gain a Farmland`() = runBlocking {
		emptyPile(Gold)
		emptyPile(BorderVillage)
		game.put(alice.hand, Smithy)
		alice.script.pick(Smithy) // $4: the only $6 card left is Farmland, so nothing is gained
		alice.gains(Farmland)
		assertEquals(listOf<CardDef>(Farmland), alice.discard.defs())
	}

	@Test
	fun `Farmland's trash isn't optional, and does nothing with an empty hand`() = runBlocking {
		alice.gains(Farmland)
		assertEquals(listOf<CardDef>(Farmland), alice.discard.defs())
		assertEquals(12, game.supply.pileNamed(Farmland.name)!!.size + 1, "a Victory card's pile: 12 with 3 players")
	}

	// ---- Border Village: a trigger that isn't in the hand ----

	private fun aliceGains(card: CardDef, to: Zone = alice.discard) = runBlocking { PlayerScope(game, alice).gain(card, to) }

	@Test
	fun `gaining Border Village gains a cheaper card, without asking first`() {
		alice.script.pick(Duchy) // the only question: which card costing less than $6
		aliceGains(BorderVillage)
		assertEquals(listOf<CardDef>(BorderVillage, Duchy), alice.discard.defs())
	}

	@Test
	fun `Border Village's gain happens even if Watchtower trashed it first`() {
		game.put(alice.hand, Watchtower)
		alice.script.response(Watchtower) // both want to resolve: Watchtower first
		alice.script.yes() // trash the Border Village
		alice.script.pick(Silver) // its ability still resolves: gain a cheaper card
		alice.script.noResponse() // the Silver's own window: don't reveal Watchtower
		aliceGains(BorderVillage)
		assertEquals(listOf<CardDef>(BorderVillage), game.trash.defs())
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	@Test
	fun `a Smithy put on the deck covers the Border Village, so Watchtower loses track of it`() {
		// The rules' own example (The "lose track" rule, example 4): Border Village gained onto the deck.
		game.put(alice.hand, Watchtower)
		alice.script.response(BorderVillage) // its ability first...
		alice.script.pick(Smithy) // ...gains a Smithy, and in the Smithy's window...
		alice.script.response(Watchtower)
		alice.script.no() // ...Watchtower puts the Smithy onto the deck, on top of the Border Village
		aliceGains(BorderVillage, to = alice.deck) // the script would fail if Watchtower were offered again
		assertEquals(listOf<CardDef>(BorderVillage, Smithy), alice.deck.defs(), "bottom to top")
	}

	// ---- Tunnel: a when-discard ability ----

	@Test
	fun `Tunnel is a Victory-Reaction worth 2 VP, with a Victory card's pile`() {
		assertEquals(listOf(CardType.VICTORY, CardType.REACTION), Tunnel.types.toList())
		game.put(alice.hand, Tunnel)
		assertEquals(2, game.score(alice))
		assertEquals(12, game.supply.pileNamed(Tunnel.name)!!.size, "12 with 3 players")
	}

	@Test
	fun `discarding Tunnel, you may reveal it to gain a Gold`() {
		game.put(alice.deck, Copper) // for Cellar to draw, so it doesn't shuffle the Tunnel back
		game.put(alice.hand, Tunnel)
		alice.script.pick(Tunnel) // Cellar: discard it
		alice.script.response(Tunnel) // reveal it
		play(Cellar)
		assertEquals(listOf<CardDef>(Tunnel, Gold), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs(), "then Cellar draws")
		val revealed = game.log.filterIsInstance<GameEvent.Revealed>().single()
		assertEquals(listOf<CardDef>(Tunnel), revealed.cards.defs())
	}

	@Test
	fun `revealing Tunnel is optional`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Tunnel)
		alice.script.pick(Tunnel)
		alice.script.noResponse() // don't reveal it
		play(Cellar)
		assertEquals(listOf<CardDef>(Tunnel), alice.discard.defs())
	}

	@Test
	fun `each Tunnel discarded at once can gain a Gold`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Tunnel, Tunnel)
		alice.script.pick(Tunnel, Tunnel) // Cellar: discard both
		alice.script.response(Tunnel) // reveal one...
		alice.script.response(Tunnel) // ...then the other
		play(Cellar)
		assertEquals(listOf<CardDef>(Tunnel, Tunnel, Gold, Gold), alice.discard.defs())
	}

	@Test
	fun `Tunnel works on another player's turn, discarded from cards an Attack revealed`() {
		game.put(bob.deck, Copper, Tunnel)
		// Bandit: no Treasure to trash but Copper, so Bob just discards both. Then:
		bob.script.response(Tunnel) // reveal it for a Gold
		play(Bandit)
		assertEquals(listOf<CardDef>(Copper, Gold, Tunnel), bob.discard.defs().sortedBy { it.name })
		assertEquals(Gold, bob.discard.top?.def, "gained after both were discarded")
	}

	@Test
	fun `revealing Tunnel for Bureaucrat isn't discarding it, so it gains nothing`() {
		game.put(bob.hand, Tunnel)
		bob.script.pick(Tunnel) // the Victory card to put onto his deck
		play(Bureaucrat)
		assertEquals(listOf<CardDef>(Tunnel), bob.deck.defs())
		assertTrue(bob.discard.isEmpty(), "no Gold")
	}
}

class HinterlandsBotGameTest {
	@Test
	fun `the bot gains a cheaper card with Border Village and uses Royal Seal on good cards`() = runBlocking {
		val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom = listOf(BorderVillage, RoyalSeal), Random(0))
		val bot = game.players[0]
		game.beginTurn(bot) // card code runs only during a turn
		val scope = PlayerScope(game, bot)
		val before = game.cardsOf(bot).size
		scope.gain(BorderVillage)
		assertEquals(before + 2, game.cardsOf(bot).size, "Border Village and something cheaper")

		game.put(bot.inPlay, RoyalSeal)
		scope.gain(Gold)
		assertEquals(Gold, bot.deck.top?.def)
		scope.gain(Province)
		assertEquals(Province, bot.discard.top?.def)
	}

	@Test
	fun `the bot reveals Tunnel for a Gold, even when it's discarded along with other cards`() = runBlocking {
		val game = Game(
			listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())),
			kingdom = listOf(Tunnel), Random(0), startingDeck = emptyList(),
		)
		val bot = game.players[0]
		game.put(bot.hand, Tunnel, Copper, Copper, Copper, Copper)
		game.beginTurn(game.players[1]) // the attacker's turn

		PlayerScope(game, bot).discardDownTo(3) // as for Militia: the Tunnel and a Copper, at once

		assertTrue(Tunnel in bot.discard.defs())
		assertEquals(Gold, bot.discard.top?.def)
	}

	@Test
	fun `bots can play games with every Hinterlands card so far`() = runBlocking<Unit> {
		for (seed in 1..10) {
			// Half the kingdom from Hinterlands, taking turns through the list so every card comes up.
			val ours = List(5) { HINTERLANDS[(seed * 5 + it) % HINTERLANDS.size] }.distinct()
			val kingdom = ours + (CURRENT_KINGDOM_CARDS - ours.toSet()).shuffled(Random(seed)).take(10 - ours.size)
			val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, Random(seed))
			val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom, Random(seed), extraPiles = extraPiles)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
		}
	}
}
