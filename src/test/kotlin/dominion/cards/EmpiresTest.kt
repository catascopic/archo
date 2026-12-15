package dominion.cards

import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Event
import dominion.game.GameEvent
import dominion.game.MinusCardToken
import dominion.game.Player
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Empires cards and Events so far (round 1: those with Debt in their costs, and Capital;
 * round 2: those that needed little new). Alice plays them on her turn. How Debt itself works is
 * in [DebtTest].
 *
 * Rules: each card's Card Reference entry.
 */
class EmpiresTest : CardTest(
	players = 3,
	kingdom = listOf(
		Capital, CityQuarter, Engineer, Overlord, RoyalBlacksmith, Village, Smithy, ThroneRoom, Mint, Market, BandOfMisfits, Caravan,
		Archive, ChariotRace, Charm, Crown, Enchantress, Forum, Groundskeeper, Legionary, Sacrifice,
	),
	events = EMPIRES_EVENTS - Tax, // Tax would put Debt on every pile: it's in [EmpiresTokensTest]
) {
	private fun pileSize(card: CardDef) = game.supply.pileNamed(card.name)!!.size

	private fun emptyPile(card: CardDef) {
		val pile = game.supply.pileNamed(card.name)!!
		while (!pile.isEmpty()) game.trash(pile.top!!)
	}

	/** Alice's Buy phase with $[coins] and [buys] Buys, and no Treasures in hand: her script says what she buys. */
	private fun buyPhase(coins: Int, buys: Int = 1) = runBlocking {
		turn.record.coins = coins
		turn.record.buys = buys
		turn.buyPhase()
	}

	private fun cleanUp() = runBlocking { turn.cleanUp() }

	/** Ends [after] (Alice's first turn by default) and starts her next one, skipping the others'. */
	private fun nextTurn(after: Turn = turn): Turn = runBlocking {
		after.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	/** Ends Alice's turn and starts [player]'s. */
	private fun turnOf(player: Player): Turn {
		runBlocking { turn.cleanUp() }
		return game.beginTurn(player)
	}

	/** Puts [card] in the hand of [turn]'s player and plays it, without spending an Action. */
	private fun play(turn: Turn, card: CardDef) = runBlocking { turn.play(game.put(turn.player.hand, card).single()) }

	/** The Events Alice was offered at her last buy question. */
	private fun lastOffered(): List<Event> = alice.script.buyChoices.last().events

	// ---- City Quarter ----

	@Test
	fun `City Quarter gives +2 Actions and draws a card per Action card in the hand it reveals`() {
		game.put(alice.hand, Village, Smithy, Copper)
		game.put(alice.deck, Gold, Gold, Gold)
		play(CityQuarter)
		assertEquals(3, turn.actions, "the test plays it without spending an Action")
		assertEquals(5, alice.hand.size, "two Actions: two cards")
		assertTrue(game.log.any { it is GameEvent.Revealed && it.wholeHand })
	}

	@Test
	fun `City Quarter with no Actions in hand draws nothing`() {
		game.put(alice.hand, Copper, Estate)
		game.put(alice.deck, Gold)
		play(CityQuarter)
		assertEquals(2, alice.hand.size)
	}

	// ---- Engineer ----

	@Test
	fun `Engineer gains a card costing up to $4, then may trash itself to gain another`() {
		alice.script.pick(Silver)
		alice.script.yes()
		alice.script.pick(Village)
		play(Engineer)
		assertEquals(listOf<CardDef>(Silver, Village), alice.discard.defs())
		assertEquals(listOf<CardDef>(Engineer), game.trash.defs())
	}

	@Test
	fun `Engineer kept gains only the one card`() {
		alice.script.pick(Silver)
		alice.script.no()
		play(Engineer)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
		assertEquals(listOf<CardDef>(Engineer), alice.inPlay.defs())
	}

	@Test
	fun `Engineer played twice can be trashed only by the first play, but each play gains`() {
		game.put(alice.hand, Engineer)
		alice.script.pick(Engineer) // for Throne Room
		alice.script.pick(Silver)
		alice.script.yes()
		alice.script.pick(Village)
		alice.script.pick(Silver) // the second play: no question about trashing
		play(ThroneRoom)
		assertEquals(listOf<CardDef>(Silver, Village, Silver), alice.discard.defs())
		assertEquals(listOf<CardDef>(Engineer), game.trash.defs())
	}

	@Test
	fun `Engineer can't gain a card with Debt in its cost, or one costing over $4`() {
		alice.script.pick(Silver)
		alice.script.no()
		play(Engineer)
		val offered = alice.script.cardChoices.first().options.defs()
		assertTrue(Village in offered && Silver in offered)
		assertFalse(Engineer in offered || CityQuarter in offered || Market in offered)
	}

	// ---- Royal Blacksmith ----

	@Test
	fun `Royal Blacksmith draws 5 cards, then discards the Coppers in hand, drawn or not`() {
		game.put(alice.hand, Copper)
		game.put(alice.deck, Estate, Copper, Silver, Copper, Gold, Province)
		play(RoyalBlacksmith)
		assertEquals(setOf<CardDef>(Province, Gold, Silver), alice.hand.defs().toSet())
		assertEquals(listOf<CardDef>(Copper, Copper, Copper), alice.discard.defs())
		assertEquals(listOf<CardDef>(Estate), alice.deck.defs())
	}

	// ---- Overlord ----

	@Test
	fun `Overlord plays an Action from the Supply, which stays on its pile`() {
		game.put(alice.deck, Copper)
		val villages = pileSize(Village)
		alice.script.pick(Village)
		play(Overlord)
		assertEquals(1, alice.hand.size)
		assertEquals(3, turn.actions, "Village's +2 Actions")
		assertEquals(villages, pileSize(Village))
		assertEquals(listOf<CardDef>(Overlord), alice.inPlay.defs())
	}

	@Test
	fun `Overlord offers Actions costing up to $5 with no Debt, other than Commands and Durations`() {
		alice.script.pick(Market)
		play(Overlord)
		val offered = alice.script.cardChoices.first().options.defs()
		assertTrue(Market in offered && Village in offered && ThroneRoom in offered)
		assertFalse(Engineer in offered, "4 Debt")
		assertFalse(Overlord in offered || BandOfMisfits in offered, "Commands")
		assertFalse(Caravan in offered, "a Duration")
	}

	// ---- Capital ----

	@Test
	fun `Capital gives $6 and +1 Buy, then 6 Debt when it's discarded from play, which the $ left can pay off`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper) // for Clean-up to draw
		play(Capital)
		assertEquals(6, turn.coins)
		assertEquals(2, turn.buys)
		turn.record.coins = 4
		alice.script.option("4")
		cleanUp()
		assertTrue(Capital in alice.discard.defs())
		assertTrue(game.log.any { it is GameEvent.DebtTaken && it.amount == 6 })
		assertEquals(2, alice.debt)
	}

	@Test
	fun `Capital's Debt with no $ left stays, and she isn't asked`() {
		play(Capital)
		turn.record.coins = 0
		cleanUp()
		assertEquals(6, alice.debt)
	}

	@Test
	fun `Capital that leaves play before Clean-up gives no Debt`() {
		play(Capital)
		alice.script.pick(Mint) // gaining Mint trashes the Treasures in play
		alice.script.pickNothing()
		runBlocking { turn.buyPhase() }
		cleanUp()
		assertTrue(Capital in game.trash.defs())
		assertEquals(0, alice.debt)
	}

	// ---- Events ----

	@Test
	fun `Wedding costs $4 and 3 Debt, and gives +1 VP and a Gold`() {
		alice.script.buy(Wedding)
		buyPhase(coins = 4)
		assertEquals(1, alice.vpTokens)
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
		assertEquals(3, alice.debt)
		assertEquals(0, turn.coins)
	}

	@Test
	fun `Wedding gives the VP even with no Gold left`() {
		emptyPile(Gold)
		alice.script.buy(Wedding)
		buyPhase(coins = 4)
		assertEquals(1, alice.vpTokens)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Events with only Debt in their costs can be bought with no $, but Wedding needs its $4`() {
		alice.script.pickNothing()
		buyPhase(coins = 3)
		// Advance costs $0, Delve $2 and Banquet $3.
		assertEquals(listOf<Event>(Advance, Annex, Banquet, Delve, Donate, Triumph), lastOffered())
	}

	@Test
	fun `after buying an Event with Debt, nothing more can be bought until it's paid off`() {
		alice.script.buy(Wedding)
		buyPhase(coins = 4, buys = 2)
		assertEquals(1, alice.script.buyChoices.size)
		assertEquals(1, turn.buys)
	}

	@Test
	fun `Triumph gains an Estate and gives +1 VP per card gained this turn, the Estate included`() {
		runBlocking { alice.gains(Silver) }
		alice.script.buy(Triumph)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Silver, Estate), alice.discard.defs())
		assertEquals(2, alice.vpTokens)
		assertEquals(5, alice.debt)
	}

	@Test
	fun `Triumph with no Estate to gain gives no VP`() {
		runBlocking { alice.gains(Silver) }
		emptyPile(Estate)
		alice.script.buy(Triumph)
		buyPhase(coins = 0)
		assertEquals(0, alice.vpTokens)
		assertEquals(5, alice.debt)
	}

	@Test
	fun `Annex leaves up to 5 chosen cards in the discard pile, shuffles the rest into the deck, and gains a Duchy`() {
		game.put(alice.discard, Copper, Copper, Estate, Estate, Silver, Gold, Curse)
		game.put(alice.deck, Province)
		alice.script.buy(Annex)
		alice.script.pick(Estate, Estate, Curse)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Estate, Estate, Curse, Duchy), alice.discard.defs())
		assertEquals(listOf<CardDef>(Copper, Copper, Gold, Province, Silver), alice.deck.defs().sortedBy { it.name })
		assertEquals(8, alice.debt)
	}

	@Test
	fun `Annex leaving none shuffles every card in, even with 5 or fewer in the discard pile`() {
		game.put(alice.discard, Copper, Estate)
		alice.script.buy(Annex)
		alice.script.pickNothing()
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Copper, Estate), alice.deck.defs().sortedBy { it.name })
		assertEquals(listOf<CardDef>(Duchy), alice.discard.defs())
	}

	@Test
	fun `Annex with an empty discard pile still shuffles the deck and gains the Duchy`() {
		game.put(alice.deck, Copper, Estate)
		alice.script.buy(Annex)
		buyPhase(coins = 0)
		assertTrue(game.log.any { it is GameEvent.Shuffled })
		assertEquals(listOf<CardDef>(Duchy), alice.discard.defs())
	}

	// ---- Archive ----

	@Test
	fun `Archive puts one of 3 set-aside cards into the hand now and one at the start of each of the next two turns`() {
		repeat(15) { game.put(alice.deck, Copper) }
		game.put(alice.deck, Province, Silver, Gold)
		alice.script.pick(Gold)
		play(Archive)
		assertEquals(2, turn.actions)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		alice.script.pick(Silver)
		val second = nextTurn()
		assertTrue(Silver in alice.hand)
		assertEquals(listOf<CardDef>(Archive), alice.inPlay.defs(), "it stays in play while cards are left")
		val third = nextTurn(after = second)
		assertTrue(Province in alice.hand, "the last card, without a choice")
		assertEquals(listOf<CardDef>(Archive), alice.inPlay.defs())
		runBlocking { third.cleanUp() }
		assertTrue(alice.inPlay.isEmpty(), "discarded the turn the last card was taken")
	}

	@Test
	fun `Archive sets aside what it can, and leaves play once that runs out`() {
		game.put(alice.deck, Silver, Gold)
		alice.script.pick(Gold)
		play(Archive)
		val next = nextTurn()
		assertTrue(Silver in alice.hand)
		runBlocking { next.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Archive with nothing to set aside is discarded this turn`() {
		play(Archive)
		cleanUp()
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Throne Room and Archive keep two sets of cards, each giving one card a turn`() {
		repeat(15) { game.put(alice.deck, Copper) }
		game.put(alice.deck, Estate, Duchy, Province, Curse, Silver, Gold)
		game.put(alice.hand, Archive)
		alice.script.pick(Archive)
		alice.script.pick(Gold)
		alice.script.pick(Province)
		play(ThroneRoom)
		assertEquals(listOf<CardDef>(Gold, Province), alice.hand.defs())
		alice.script.pick(Silver)
		alice.script.pick(Duchy)
		val second = nextTurn()
		assertTrue(Silver in alice.hand && Duchy in alice.hand)
		val third = nextTurn(after = second)
		assertTrue(Curse in alice.hand && Estate in alice.hand)
		assertEquals(listOf<CardDef>(ThroneRoom, Archive), alice.inPlay.defs())
		runBlocking { third.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	// ---- Chariot Race ----

	@Test
	fun `Chariot Race gives +$1 and +1 VP when its card costs more than the next player's top card, which goes back`() {
		game.put(alice.deck, Gold)
		game.put(bob.deck, Copper, Silver)
		play(ChariotRace)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		assertEquals(2, turn.actions)
		assertEquals(1, turn.coins)
		assertEquals(1, alice.vpTokens)
		assertEquals(listOf<CardDef>(Copper, Silver), bob.deck.defs())
	}

	@Test
	fun `Chariot Race gives nothing for a card costing the same`() {
		game.put(alice.deck, Silver)
		game.put(bob.deck, Silver)
		play(ChariotRace)
		assertEquals(0, turn.coins)
		assertEquals(0, alice.vpTokens)
	}

	@Test
	fun `Chariot Race gives nothing when the next player has no card`() {
		game.put(alice.deck, Gold)
		play(ChariotRace)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		assertEquals(0, alice.vpTokens)
	}

	@Test
	fun `Chariot Race gives nothing when the −1 Card token takes its draw`() {
		alice.extensions.getOrPut(::MinusCardToken).onDeck = true
		game.put(alice.deck, Gold)
		game.put(bob.deck, Copper)
		play(ChariotRace)
		assertTrue(alice.hand.isEmpty())
		assertEquals(0, alice.vpTokens)
	}

	@Test
	fun `Chariot Race compares Debt too, part by part`() {
		game.put(alice.deck, Engineer)
		game.put(bob.deck, Copper)
		play(ChariotRace)
		assertEquals(1, alice.vpTokens, "0 and 4D is more than 0")
		game.put(alice.deck, CityQuarter)
		game.put(bob.deck, Silver)
		play(ChariotRace)
		assertEquals(1, alice.vpTokens, "8D isn't more than \$3: neither is")
	}

	// ---- Charm ----

	@Test
	fun `Charm can give +1 Buy and +$2`() {
		alice.script.option(Charm.Choice.BUY_AND_COINS.label)
		play(Charm)
		assertEquals(2, turn.coins)
		assertEquals(2, turn.buys)
	}

	@Test
	fun `Charm lets the next card gained this turn, only, bring a differently named card with the same cost`() {
		alice.script.option(Charm.Choice.GAIN_ANOTHER.label)
		play(Charm)
		alice.script.pick(Silver)
		alice.script.pick(Village)
		alice.script.pick(Silver)
		buyPhase(coins = 6, buys = 2)
		assertEquals(listOf<CardDef>(Silver, Village, Silver), alice.discard.defs())
		val charmed = alice.script.cardChoices.single { Village in it.options.defs() && it.max == 1 && Gold !in it.options.defs() }
		assertTrue(Silver !in charmed.options.defs(), "not the gained card's name")
	}

	@Test
	fun `Charm's extra card may be declined`() {
		alice.script.option(Charm.Choice.GAIN_ANOTHER.label)
		play(Charm)
		alice.script.pick(Silver)
		alice.script.pickNothing()
		buyPhase(coins = 3)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
	}

	@Test
	fun `two Charms both answer the same gain, and may gain copies of each other`() {
		repeat(2) {
			alice.script.option(Charm.Choice.GAIN_ANOTHER.label)
			play(Charm)
		}
		alice.script.pick(Silver)
		alice.script.pick(Village)
		// The second Charm isn't set off by the first one's Village: it gains for the Silver, so Village is allowed.
		alice.script.pick(Village)
		buyPhase(coins = 3)
		assertEquals(listOf<CardDef>(Silver, Village, Village), alice.discard.defs())
		assertTrue(Silver !in alice.script.cardChoices.last().options.defs())
	}

	// ---- Crown ----

	@Test
	fun `Crown in the Action phase plays an Action from the hand twice`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Village)
		alice.script.pick(Village)
		play(Crown)
		assertEquals(1 + 2 + 2, turn.actions)
		assertEquals(2, alice.hand.size)
	}

	@Test
	fun `Crown in the Buy phase plays a Treasure from the hand twice`() {
		game.put(alice.hand, Crown, Gold)
		alice.script.pick(Crown)
		alice.script.pick(Gold)
		alice.script.pickNothing()
		buyPhase(coins = 0)
		assertEquals(6, turn.coins)
	}

	@Test
	fun `Throne Room playing Crown plays an Action twice, twice`() {
		repeat(4) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Crown, Village, Village)
		alice.script.pick(Crown)
		alice.script.pick(Village)
		alice.script.pick(Village)
		play(ThroneRoom)
		assertEquals(1 + 4 * 2, turn.actions)
	}

	// ---- Enchantress ----

	@Test
	fun `Enchantress makes another player's first Action on their turn give +1 Card and +1 Action instead`() {
		play(Enchantress)
		val bobs = turnOf(bob)
		repeat(5) { game.put(bob.deck, Copper) }
		play(bobs, Smithy)
		assertEquals(1, bob.hand.size)
		assertEquals(2, bobs.actions)
		play(bobs, Smithy)
		assertEquals(1 + 3, bob.hand.size, "the second Action is played as usual")
	}

	@Test
	fun `two Enchantresses still replace only the first Action, once`() {
		play(Enchantress)
		play(Enchantress)
		val bobs = turnOf(bob)
		repeat(5) { game.put(bob.deck, Copper) }
		play(bobs, Smithy)
		assertEquals(1, bob.hand.size)
		assertEquals(2, bobs.actions)
		play(bobs, Smithy)
		assertEquals(4, bob.hand.size)
	}

	@Test
	fun `Enchantress doesn't affect its own player's Actions`() {
		repeat(5) { game.put(alice.deck, Copper) }
		play(Enchantress)
		play(Smithy)
		assertEquals(3, alice.hand.size)
	}

	@Test
	fun `Enchantress draws 2 at the start of the next turn, and then no longer affects anyone`() {
		repeat(10) { game.put(alice.deck, Copper) }
		play(Enchantress)
		val next = nextTurn()
		assertEquals(5 + 2, alice.hand.size)
		runBlocking { next.cleanUp() }
		val bobs = game.beginTurn(bob)
		repeat(5) { game.put(bob.deck, Copper) }
		play(bobs, Smithy)
		assertEquals(3, bob.hand.size)
	}

	@Test
	fun `an Enchanted Duration sets nothing up, and is discarded that turn`() {
		play(Enchantress)
		val bobs = turnOf(bob)
		repeat(5) { game.put(bob.deck, Copper) }
		play(bobs, Archive)
		assertEquals(1, bob.hand.size, "+1 Card, and nothing set aside")
		assertEquals(4, bob.deck.size)
		runBlocking { bobs.cleanUp() }
		assertTrue(bob.inPlay.isEmpty())
	}

	@Test
	fun `a Crown played first in the Buy phase is an Action played, so it's Enchanted`() {
		play(Enchantress)
		val bobs = turnOf(bob)
		game.put(bob.deck, Copper)
		game.put(bob.hand, Crown, Gold)
		bob.script.pick(Crown)
		bob.script.pick(Gold, Copper)
		bob.script.pickNothing()
		runBlocking { bobs.buyPhase() }
		assertEquals(4, bobs.coins, "Gold played once, and the Copper Crown drew")
	}

	// ---- Forum ----

	@Test
	fun `Forum draws 3, gives +1 Action, and discards 2`() {
		game.put(alice.hand, Estate, Estate)
		repeat(3) { game.put(alice.deck, Copper) }
		alice.script.pick(Estate, Estate)
		play(Forum)
		assertEquals(listOf<CardDef>(Copper, Copper, Copper), alice.hand.defs())
		assertEquals(2, turn.actions)
	}

	@Test
	fun `gaining Forum on your turn gives +1 Buy`() {
		alice.script.pick(Forum)
		alice.script.pickNothing()
		buyPhase(coins = 5)
		assertEquals(1, turn.buys)
	}

	// ---- Groundskeeper ----

	@Test
	fun `Groundskeeper gives +1 VP for each Victory card gained this turn, from each play`() = runBlocking {
		repeat(2) { game.put(alice.deck, Copper) }
		play(Groundskeeper)
		assertEquals(2, turn.actions)
		alice.gains(Estate)
		alice.gains(Silver)
		assertEquals(1, alice.vpTokens)
		play(Groundskeeper)
		alice.gains(Duchy)
		assertEquals(1 + 2, alice.vpTokens)
	}

	@Test
	fun `Groundskeeper's VP are for this turn only`() {
		play(Groundskeeper)
		nextTurn()
		runBlocking { alice.gains(Estate) }
		assertEquals(0, alice.vpTokens)
	}

	// ---- Legionary ----

	@Test
	fun `Legionary revealing a Gold makes each other player discard down to 2, then draw a card`() {
		game.put(alice.hand, Gold)
		game.put(bob.hand, Estate, Estate, Estate, Copper, Copper)
		game.put(bob.deck, Silver)
		game.put(carol.hand, Copper, Copper, Copper)
		game.put(carol.deck, Gold)
		alice.script.pick(Gold)
		bob.script.pick(Estate, Estate, Estate)
		carol.script.pick(Copper)
		play(Legionary)
		assertEquals(3, turn.coins)
		assertEquals(listOf<CardDef>(Copper, Copper, Silver), bob.hand.defs())
		assertEquals(listOf<CardDef>(Copper, Copper, Gold), carol.hand.defs())
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs(), "the Gold stays in hand")
	}

	@Test
	fun `Legionary without revealing a Gold only gives +$3`() {
		game.put(alice.hand, Gold)
		game.put(bob.hand, Copper, Copper, Copper)
		alice.script.pickNothing()
		play(Legionary)
		assertEquals(3, turn.coins)
		assertEquals(3, bob.hand.size)
	}

	@Test
	fun `Legionary with no Gold in hand doesn't ask`() {
		game.put(bob.hand, Copper, Copper, Copper)
		play(Legionary)
		assertEquals(3, bob.hand.size)
	}

	// ---- Sacrifice ----

	@Test
	fun `Sacrifice trashing an Action gives +2 Cards and +2 Actions`() {
		game.put(alice.hand, Smithy)
		repeat(2) { game.put(alice.deck, Copper) }
		alice.script.pick(Smithy)
		play(Sacrifice)
		assertEquals(2, alice.hand.size)
		assertEquals(3, turn.actions)
		assertEquals(0, turn.coins)
	}

	@Test
	fun `Sacrifice trashing a Treasure gives +$2, and a Victory card +2 VP`() {
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		play(Sacrifice)
		assertEquals(2, turn.coins)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(Sacrifice)
		assertEquals(2, alice.vpTokens)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Sacrifice trashing a card with two of the types gives both`() {
		game.put(alice.hand, GreatHall)
		repeat(2) { game.put(alice.deck, Copper) }
		alice.script.pick(GreatHall)
		play(Sacrifice)
		assertEquals(3, turn.actions)
		assertEquals(2, alice.hand.size)
		assertEquals(2, alice.vpTokens)
	}

	@Test
	fun `Sacrifice trashing a Curse gives nothing`() {
		game.put(alice.hand, Curse)
		alice.script.pick(Curse)
		play(Sacrifice)
		assertEquals(listOf<CardDef>(Curse), game.trash.defs())
		assertEquals(1, turn.actions)
		assertEquals(0, alice.vpTokens)
	}

	// ---- Events (round 2) ----

	@Test
	fun `Advance trashes an Action from the hand to gain an Action costing up to $6`() {
		game.put(alice.hand, Smithy, Estate)
		alice.script.buy(Advance)
		alice.script.pick(Smithy)
		alice.script.pick(Market)
		buyPhase(coins = 0)
		assertEquals(listOf<CardDef>(Smithy), game.trash.defs())
		assertEquals(listOf<CardDef>(Market), alice.discard.defs())
		assertTrue(alice.script.cardChoices.last().options.all { it.def.isType(CardType.ACTION) })
	}

	@Test
	fun `Advance trashing nothing gains nothing`() {
		game.put(alice.hand, Smithy)
		alice.script.buy(Advance)
		alice.script.pickNothing()
		buyPhase(coins = 0)
		assertTrue(alice.discard.isEmpty())
	}

	@Test
	fun `Banquet gains 2 Coppers and a non-Victory card costing up to $5`() {
		alice.script.buy(Banquet)
		alice.script.pick(Market)
		buyPhase(coins = 3)
		assertEquals(listOf<CardDef>(Copper, Copper, Market), alice.discard.defs())
		assertTrue(Duchy !in alice.script.cardChoices.last().options.defs())
	}

	@Test
	fun `Conquest gains 2 Silvers and gives +1 VP per Silver gained this turn`() {
		runBlocking { alice.gains(Silver) }
		alice.script.buy(Conquest)
		buyPhase(coins = 6)
		assertEquals(3, alice.vpTokens)
	}

	@Test
	fun `Delve gives the Buy back and gains a Silver`() {
		alice.script.buy(Delve)
		alice.script.buy(Delve)
		alice.script.pickNothing()
		buyPhase(coins = 4)
		assertEquals(listOf<CardDef>(Silver, Silver), alice.discard.defs())
		assertEquals(1, turn.buys)
	}

	@Test
	fun `Dominate gains a Province and +9 VP, or nothing with none left`() {
		alice.script.buy(Dominate)
		buyPhase(coins = 14)
		assertEquals(listOf<CardDef>(Province), alice.discard.defs())
		assertEquals(9, alice.vpTokens)
		emptyPile(Province)
		alice.script.buy(Dominate)
		buyPhase(coins = 14)
		assertEquals(9, alice.vpTokens)
	}

	@Test
	fun `Ritual gains a Curse, then trashes a card from the hand for +1 VP per $1 it costs`() {
		game.put(alice.hand, Duchy)
		alice.script.buy(Ritual)
		alice.script.pick(Duchy)
		buyPhase(coins = 4)
		assertEquals(listOf<CardDef>(Curse), alice.discard.defs())
		assertEquals(5, alice.vpTokens)
	}

	@Test
	fun `Ritual with no Curse to gain trashes nothing`() {
		emptyPile(Curse)
		game.put(alice.hand, Duchy)
		alice.script.buy(Ritual)
		buyPhase(coins = 4)
		assertEquals(listOf<CardDef>(Duchy), alice.hand.defs())
		assertEquals(0, alice.vpTokens)
	}

	@Test
	fun `Salt the Earth gives +1 VP and trashes a Victory card from the Supply`() {
		val provinces = pileSize(Province)
		alice.script.buy(SaltTheEarth)
		alice.script.pick(Province)
		buyPhase(coins = 4)
		assertEquals(1, alice.vpTokens)
		assertEquals(provinces - 1, pileSize(Province))
		assertEquals(listOf<CardDef>(Province), game.trash.defs())
		assertTrue(alice.script.cardChoices.last().options.all { it.def.isType(CardType.VICTORY) })
	}

	@Test
	fun `Windfall gains 3 Golds only with an empty deck and discard pile`() {
		alice.script.buy(Windfall)
		buyPhase(coins = 5)
		assertEquals(listOf<CardDef>(Gold, Gold, Gold), alice.discard.defs())
		alice.script.buy(Windfall)
		buyPhase(coins = 5)
		assertEquals(3, alice.discard.size)
	}
}
