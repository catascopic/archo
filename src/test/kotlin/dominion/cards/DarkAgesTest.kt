package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.EventFormatter
import dominion.cli.chooseExtraPiles
import dominion.cli.decideShelters
import dominion.game.Action
import dominion.game.CardTest
import dominion.game.CardType
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.KingdomCard
import dominion.game.Play
import dominion.game.ScriptedDecider
import dominion.game.Seat
import dominion.game.Sight
import dominion.game.Visibility
import dominion.game.Zone
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The Dark Ages cards. Alice plays them on her turn; Bob is the other player. */
class DarkAgesTest : CardTest(
	players = 2,
	kingdom = listOf(
		Village, Smithy, Mill, Militia, Swindler, Rats, Graverobber, Fortress, MarketSquare, Feodum, BanditCamp, Hermit,
		Urchin, BandOfMisfits, Cultist, DeathCart, Marauder,
	),
) {
	// ---- Altar, Armory, Junk Dealer ----

	@Test
	fun `Altar gains a card even with nothing in hand to trash`() {
		alice.script.pick(Duchy)
		play(Altar)
		assertEquals(listOf(Duchy), alice.discard.defs())
	}

	@Test
	fun `Altar trashes first, then gains`() {
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		alice.script.pick(Silver)
		play(Altar)
		assertEquals(listOf(Estate), game.trash.defs())
		assertEquals(listOf(Silver), alice.discard.defs())
	}

	@Test
	fun `Armory gains a card onto the deck`() {
		game.put(alice.deck, Copper)
		alice.script.pick(Silver)
		play(Armory)
		assertEquals(Silver, alice.deck.top?.def)
	}

	@Test
	fun `Junk Dealer draws before it trashes`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		val actions = turn.actions
		play(JunkDealer)
		assertEquals(actions + 1, turn.actions)
		assertEquals(1, turn.coins)
		assertEquals(listOf(Estate), game.trash.defs())
		assertEquals(listOf(Copper), alice.hand.defs())
	}

	@Test
	fun `Junk Dealer gives its bonuses with nothing to trash`() {
		play(JunkDealer)
		assertEquals(1, turn.coins)
		assertTrue(game.trash.isEmpty())
	}

	// ---- Count ----

	@Test
	fun `Count discards what it can, and the second choice still comes`() {
		game.put(alice.hand, Estate)
		alice.script.option("Discard 2 cards")
		alice.script.pick(Estate)
		alice.script.option("Gain a Duchy")
		play(Count)
		assertEquals(listOf(Estate, Duchy), alice.discard.defs())
	}

	@Test
	fun `Count puts a card onto the deck, then trashes the rest of the hand`() {
		game.put(alice.hand, Copper, Copper, Estate)
		alice.script.option("Put a card from your hand onto your deck")
		alice.script.pick(Estate)
		alice.script.option("Trash your hand")
		play(Count)
		assertEquals(Estate, alice.deck.top?.def)
		assertEquals(listOf(Copper, Copper), game.trash.defs())
		assertTrue(alice.hand.isEmpty())
	}

	@Test
	fun `Count gains a Copper, then gives +$3`() {
		alice.script.option("Gain a Copper")
		alice.script.option("+\$3")
		play(Count)
		assertEquals(listOf(Copper), alice.discard.defs())
		assertEquals(3, turn.coins)
	}

	// ---- Forager ----

	@Test
	fun `Forager counts differently named Treasures in the trash, the one it trashed included`() {
		game.put(game.trash, Copper, Copper, Silver, Curse, Estate)
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		val buys = turn.buys
		play(Forager)
		assertEquals(3, turn.coins, "Copper, Silver and Gold")
		assertEquals(buys + 1, turn.buys)
	}

	@Test
	fun `Forager with an empty hand still counts the trash`() {
		game.put(game.trash, Silver)
		play(Forager)
		assertEquals(1, turn.coins)
	}

	// ---- Ironmonger ----

	@Test
	fun `Ironmonger gives a bonus for each type of the revealed card, even discarded`() {
		game.put(alice.deck, Gold, Mill, Copper) // draws the Copper, reveals Mill (Action–Victory)
		alice.script.yes()
		val actions = turn.actions
		play(Ironmonger)
		assertEquals(listOf(Mill), alice.discard.defs())
		assertEquals(actions + 2, turn.actions)
		assertEquals(listOf(Copper, Gold), alice.hand.defs(), "Mill's +1 Card draws the Gold")
		assertEquals(0, turn.coins)
	}

	@Test
	fun `Ironmonger's +1 Card draws a Victory card that was put back`() {
		game.put(alice.deck, Estate, Copper)
		alice.script.no()
		play(Ironmonger)
		assertEquals(listOf(Copper, Estate), alice.hand.defs())
	}

	@Test
	fun `Ironmonger gives +$1 for a Treasure put back`() {
		game.put(alice.deck, Silver, Copper)
		alice.script.no()
		play(Ironmonger)
		assertEquals(1, turn.coins)
		assertEquals(Silver, alice.deck.top?.def)
	}

	// ---- Mystic ----

	@Test
	fun `Mystic takes the top card if it was named, and leaves it if not`() {
		game.put(alice.deck, Gold, Silver)
		alice.script.name(Silver)
		play(Mystic)
		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(2, turn.coins)
		alice.script.name(Silver)
		play(Mystic)
		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(Gold, alice.deck.top?.def)
	}

	// ---- Poor House ----

	@Test
	fun `Poor House loses $1 per Treasure in hand`() {
		game.put(alice.hand, Copper, Silver, Estate)
		play(PoorHouse)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Poor House can lose $ made before it, but not go below $0`() {
		play(PoorHouse)
		game.put(alice.hand, Copper, Copper, Copper, Copper, Copper, Copper, Copper, Copper, Copper)
		play(PoorHouse)
		assertEquals(0, turn.coins, "\$4 + \$4 - \$9")
	}

	// ---- Rebuild ----

	@Test
	fun `Rebuild skips the named card, discards the others, then trashes and upgrades`() {
		game.put(alice.deck, Silver, Duchy, Copper, Estate)
		alice.script.name(Estate)
		alice.script.pick(Province)
		play(Rebuild)
		assertEquals(listOf(Duchy), game.trash.defs())
		assertEquals(listOf(Estate, Copper, Province), alice.discard.defs())
		assertEquals(listOf(Silver), alice.deck.defs())
	}

	@Test
	fun `Rebuild finding no Victory card discards everything it revealed`() {
		game.put(alice.deck, Estate, Copper)
		alice.script.name(Estate)
		play(Rebuild)
		assertTrue(game.trash.isEmpty())
		assertEquals(setOf(Estate, Copper), alice.discard.defs().toSet())
	}

	// ---- Sage ----

	@Test
	fun `Sage takes the first card costing $3 or more and discards the rest`() {
		game.put(alice.deck, Silver, Gold, Estate, Copper)
		play(Sage)
		assertEquals(listOf(Gold), alice.hand.defs())
		assertEquals(listOf(Copper, Estate), alice.discard.defs())
		assertEquals(listOf(Silver), alice.deck.defs())
	}

	// ---- Scavenger ----

	@Test
	fun `Scavenger can put the deck into the discard pile, then tops a card from it`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.discard, Gold)
		alice.script.yes()
		alice.script.pick(Gold)
		play(Scavenger)
		assertEquals(2, turn.coins)
		assertEquals(listOf(Gold), alice.deck.defs())
		assertEquals(listOf(Copper, Copper), alice.discard.defs())
	}

	@Test
	fun `Scavenger with an empty deck doesn't ask, but still tops a card`() {
		game.put(alice.discard, Estate, Gold)
		alice.script.pick(Gold)
		play(Scavenger)
		assertEquals(listOf(Gold), alice.deck.defs())
	}

	// ---- Storeroom ----

	@Test
	fun `Storeroom discards to draw, then discards for +$1 each`() {
		game.put(alice.deck, Silver, Gold)
		game.put(alice.hand, Estate, Estate, Copper)
		alice.script.pick(Estate, Estate)
		alice.script.pick(Copper, Silver)
		val buys = turn.buys
		play(Storeroom)
		assertEquals(listOf(Gold), alice.hand.defs())
		assertEquals(2, turn.coins)
		assertEquals(buys + 1, turn.buys)
	}

	// ---- Vagrant ----

	@Test
	fun `Vagrant takes a Victory card from the top of the deck, and leaves a Treasure`() {
		game.put(alice.deck, Silver, Estate, Copper)
		play(Vagrant)
		assertEquals(listOf(Copper, Estate), alice.hand.defs())
		play(Vagrant) // draws the Silver; the deck is empty to reveal from
		assertEquals(listOf(Copper, Estate, Silver), alice.hand.defs())
	}

	@Test
	fun `Vagrant takes a Curse, and a card that's Victory among other types`() {
		game.put(alice.deck, Mill, Copper, Curse, Copper)
		play(Vagrant)
		play(Vagrant)
		assertEquals(listOf(Copper, Curse, Copper, Mill), alice.hand.defs())
	}

	// ---- Wandering Minstrel ----

	@Test
	fun `Wandering Minstrel puts the Actions back in any order and discards the rest`() {
		game.put(alice.deck, Estate, Copper, Village, Smithy, Silver)
		alice.script.order(Village, Smithy)
		val actions = turn.actions
		play(WanderingMinstrel)
		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(actions + 2, turn.actions)
		assertEquals(listOf(Estate, Smithy, Village), alice.deck.defs())
		assertEquals(listOf(Copper), alice.discard.defs())
	}

	// ---- Beggar ----

	@Test
	fun `Beggar gains 3 Coppers to the hand`() {
		play(Beggar)
		assertEquals(listOf(Copper, Copper, Copper), alice.hand.defs())
	}

	@Test
	fun `Beggar discarded for an Attack gains 2 Silvers, one onto the deck, and doesn't protect`() {
		game.put(bob.hand, Beggar, Copper, Copper, Copper, Copper)
		bob.script.pick(Beggar)
		bob.script.pick(Copper) // Militia: down to 3
		play(Militia)
		assertEquals(Silver, bob.deck.top?.def)
		assertEquals(listOf(Beggar, Silver, Copper), bob.discard.defs())
		assertEquals(3, bob.hand.size)
	}

	// ---- Catacombs ----

	@Test
	fun `Catacombs can put the cards it looked at into the hand`() {
		game.put(alice.deck, Estate, Silver, Gold, Copper)
		alice.script.option("Put them into your hand")
		play(Catacombs)
		assertEquals(setOf(Copper, Gold, Silver), alice.hand.defs().toSet())
		assertEquals(listOf(Estate), alice.deck.defs())
	}

	@Test
	fun `Catacombs can discard them and draw 3 others`() {
		game.put(alice.deck, Duchy, Duchy, Duchy, Copper, Copper, Copper)
		alice.script.option("Discard them, +3 Cards")
		play(Catacombs)
		assertEquals(listOf(Copper, Copper, Copper), alice.discard.defs())
		assertEquals(listOf(Duchy, Duchy, Duchy), alice.hand.defs())
	}

	@Test
	fun `Catacombs trashed gains a cheaper card`() {
		game.put(alice.hand, Catacombs)
		alice.script.pick(Catacombs) // Chapel
		alice.script.pick(Smithy)
		play(Chapel)
		assertEquals(listOf(Smithy), alice.discard.defs())
	}

	// ---- Counterfeit ----

	@Test
	fun `Counterfeit plays a Treasure twice, then trashes it`() {
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		val buys = turn.buys
		play(Counterfeit)
		assertEquals(1 + 2 + 2, turn.coins)
		assertEquals(buys + 1, turn.buys)
		assertEquals(listOf(Silver), game.trash.defs())
		assertEquals(listOf(Counterfeit), alice.inPlay.defs())
	}

	@Test
	fun `Counterfeit's Treasure is optional`() {
		game.put(alice.hand, Silver)
		alice.script.pickNothing()
		play(Counterfeit)
		assertEquals(1, turn.coins)
		assertEquals(listOf(Silver), alice.hand.defs())
	}

	// ---- Feodum ----

	@Test
	fun `Feodum is worth 1 VP per 3 Silvers, rounded down`() {
		game.put(alice.deck, Feodum, Feodum, Silver, Silver, Silver, Silver, Silver, Silver, Silver, Gold)
		assertEquals(2 * 2, game.score(alice))
	}

	@Test
	fun `Feodum trashed gains 3 Silvers`() {
		game.put(alice.hand, Feodum)
		alice.script.pick(Feodum)
		play(Chapel)
		assertEquals(listOf(Silver, Silver, Silver), alice.discard.defs())
	}

	// ---- Fortress ----

	@Test
	fun `Fortress trashed goes back into the hand, and Altar still gains`() {
		game.put(alice.hand, Fortress)
		alice.script.pick(Fortress)
		alice.script.pick(Duchy)
		play(Altar)
		assertEquals(listOf(Fortress), alice.hand.defs())
		assertTrue(game.trash.isEmpty())
		assertEquals(listOf(Duchy), alice.discard.defs())
	}

	// ---- Graverobber ----

	@Test
	fun `Graverobber gains a card costing $3 to $6 from the trash onto the deck`() {
		game.put(game.trash, Copper, Province, Smithy)
		alice.script.option("Gain a card costing from \$3 to \$6 from the trash, onto your deck")
		alice.script.pick(Smithy)
		play(Graverobber)
		assertEquals(Smithy, alice.deck.top?.def)
		assertEquals(listOf(Copper, Province), game.trash.defs())
	}

	@Test
	fun `Graverobber with nothing in range in the trash gains nothing`() {
		game.put(game.trash, Copper, Province)
		alice.script.option("Gain a card costing from \$3 to \$6 from the trash, onto your deck")
		play(Graverobber)
		assertTrue(alice.deck.isEmpty())
	}

	@Test
	fun `Graverobber can remodel an Action into a card of any type costing up to $3 more`() {
		game.put(alice.hand, Village)
		alice.script.option("Trash an Action card from your hand, and gain a card costing up to \$3 more")
		alice.script.pick(Village)
		alice.script.pick(Gold)
		play(Graverobber)
		assertEquals(listOf(Village), game.trash.defs())
		assertEquals(listOf(Gold), alice.discard.defs())
	}

	// ---- Hunting Grounds ----

	@Test
	fun `Hunting Grounds draws 4, and trashed gains 3 Estates or a Duchy`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		play(HuntingGrounds)
		assertEquals(4, alice.hand.size)
		game.put(alice.hand, HuntingGrounds)
		alice.script.pick(HuntingGrounds)
		alice.script.option("Gain 3 Estates")
		play(Chapel)
		assertEquals(listOf(Estate, Estate, Estate), alice.discard.defs())
	}

	// ---- Market Square ----

	@Test
	fun `each Market Square in hand can be discarded for the same trashed card`() {
		game.put(alice.hand, MarketSquare, MarketSquare, Copper)
		alice.script.pick(Copper) // Chapel
		alice.script.pick(MarketSquare)
		alice.script.pick(MarketSquare)
		play(Chapel)
		assertEquals(listOf(MarketSquare, Gold, MarketSquare, Gold), alice.discard.defs())
	}

	@Test
	fun `Market Square reacts to its owner's card trashed on another player's turn, and not to others' cards`() {
		game.put(bob.deck, Silver)
		game.put(bob.hand, MarketSquare)
		bob.script.pick(MarketSquare)
		alice.script.pick(Village) // Swindler: Bob gains a $3 card instead
		play(Swindler)
		assertEquals(listOf(MarketSquare, Gold, Village), bob.discard.defs())

		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		play(Chapel) // Alice's Copper: Bob isn't asked
		assertEquals(listOf(Copper, Silver), game.trash.defs().sortedBy { it.name })
	}

	// ---- Procession ----

	@Test
	fun `Procession plays an Action twice, trashes it, and gains an Action costing exactly $1 more`() {
		game.put(alice.hand, Village)
		alice.script.pick(Village)
		alice.script.pick(Smithy)
		val actions = turn.actions
		play(Procession)
		assertEquals(actions + 4, turn.actions)
		assertEquals(listOf(Village), game.trash.defs())
		assertEquals(listOf(Smithy), alice.discard.defs())
	}

	@Test
	fun `Procession still gains when the card left play itself, and doesn't trash it again`() {
		game.put(alice.hand, Feast)
		alice.script.pick(Feast)
		alice.script.pick(Duchy) // Feast's first play trashes it
		alice.script.pick(Duchy) // the second can't, but gains
		alice.script.pick(Graverobber) // exactly $5: Feast's $4 + $1
		play(Procession)
		assertEquals(listOf(Feast), game.trash.defs())
		assertEquals(listOf(Duchy, Duchy, Graverobber), alice.discard.defs())
		assertEquals(1, game.log.count { it is GameEvent.Moved && it.to === game.trash })
	}

	@Test
	fun `Procession can't play a Duration`() {
		game.put(alice.hand, Caravan)
		play(Procession) // nothing to choose: no question
		assertEquals(listOf(Caravan), alice.hand.defs())
	}

	// ---- Rats ----

	@Test
	fun `Rats has a pile of 20`() {
		assertEquals(20, game.supply.pileNamed("Rats")!!.size)
	}

	@Test
	fun `Rats gains a Rats and trashes a card that isn't a Rats`() {
		game.put(alice.deck, Estate)
		game.put(alice.hand, Rats, Copper)
		alice.script.pick(Estate)
		play(Rats)
		assertEquals(listOf(Rats), alice.discard.defs())
		assertEquals(listOf(Estate), game.trash.defs())
		assertEquals(listOf(Rats, Copper), alice.hand.defs())
	}

	@Test
	fun `Rats with only Rats in hand reveals the hand`() {
		game.put(alice.deck, Rats)
		play(Rats)
		assertTrue(game.trash.isEmpty())
		assertTrue(game.log.filterIsInstance<GameEvent.Revealed>().single().wholeHand)
	}

	@Test
	fun `Rats trashed draws a card each`() {
		game.put(alice.deck, Copper, Silver)
		game.put(alice.hand, Rats, Rats)
		alice.script.pick(Rats, Rats)
		alice.script.pick(Rats) // which one's ability first: the same either way
		play(Chapel)
		assertEquals(setOf(Copper, Silver), alice.hand.defs().toSet())
	}

	// ---- Rogue ----

	@Test
	fun `Rogue gains a card costing $3 to $6 from the trash, and then attacks no one`() {
		game.put(game.trash, Copper, Silver, Province)
		game.put(bob.deck, Gold, Silver)
		alice.script.pick(Silver)
		play(Rogue)
		assertEquals(2, turn.coins)
		assertEquals(listOf(Silver), alice.discard.defs())
		assertEquals(2, bob.deck.size)
	}

	@Test
	fun `Rogue with nothing to gain has each other player trash a revealed card costing $3 to $6, their choice`() {
		game.put(game.trash, Copper, Province)
		game.put(bob.deck, Copper, Gold, Silver)
		bob.script.pick(Silver)
		play(Rogue)
		assertEquals(listOf(Copper, Province, Silver), game.trash.defs())
		assertEquals(listOf(Gold), bob.discard.defs())
		assertEquals(listOf(Copper), bob.deck.defs())
	}

	@Test
	fun `Rogue's victim with nothing in range just discards`() {
		game.put(bob.deck, Estate, Copper)
		play(Rogue)
		assertTrue(game.trash.isEmpty())
		assertEquals(setOf(Estate, Copper), bob.discard.defs().toSet())
	}

	// ---- Squire ----

	@Test
	fun `Squire gives +$1 and the choice`() {
		alice.script.option("Gain a Silver")
		play(Squire)
		assertEquals(1, turn.coins)
		assertEquals(listOf(Silver), alice.discard.defs())
		val buys = turn.buys
		alice.script.option("+2 Buys")
		play(Squire)
		assertEquals(buys + 2, turn.buys)
	}

	@Test
	fun `Squire trashed gains an Attack card`() {
		game.put(alice.hand, Squire)
		alice.script.pick(Squire)
		alice.script.pick(Militia)
		play(Chapel)
		assertEquals(listOf(Militia), alice.discard.defs())
	}

	// ---- Piles outside the Supply: Spoils, Madman, Mercenary ----

	private fun pile(name: String) = game.pilesOutsideSupply.single { it.name == name }

	@Test
	fun `the piles outside the Supply come with the cards that name them`() {
		assertEquals(15, pile("Spoils").size)
		assertEquals(10, pile("Madman").size)
		assertEquals(10, pile("Mercenary").size)
		assertTrue(game.supply.piles.none { it.name in setOf("Spoils", "Madman", "Mercenary") })
	}

	@Test
	fun `the cards in the game are fixed at setup, so a pile that runs out still has its card there`() = runBlocking {
		val atStart = game.cardsInGame
		assertTrue(Spoils in atStart && Madman in atStart)
		repeat(15) { alice.gains(Spoils) }
		assertTrue(pile("Spoils").isEmpty())
		assertSame(atStart, game.cardsInGame, "the same list, not worked out again")
		assertTrue(Spoils in game.cardsInGame)
	}

	@Test
	fun `Bandit Camp gains a Spoils from its pile`() {
		game.put(alice.deck, Copper)
		val actions = turn.actions
		play(BanditCamp)
		assertEquals(listOf(Spoils), alice.discard.defs())
		assertEquals(14, pile("Spoils").size)
		assertEquals(actions + 2, turn.actions)
	}

	@Test
	fun `Spoils makes $3 and returns to its pile`() {
		play(Spoils)
		assertEquals(3, turn.coins)
		assertTrue(alice.inPlay.isEmpty())
		assertEquals(16, pile("Spoils").size)
		val log = EventFormatter(game, viewer = bob.id).let { f -> game.log.mapNotNull(f::describe) }
		assertTrue("  Alice returns Spoils to the Spoils pile" in log, log.toString())
	}

	@Test
	fun `Counterfeit plays Spoils twice for $3 each, but it goes back once, and isn't trashed`() {
		game.put(alice.hand, Spoils)
		alice.script.pick(Spoils)
		play(Counterfeit)
		assertEquals(1 + 3 + 3, turn.coins)
		assertEquals(16, pile("Spoils").size)
		assertTrue(game.trash.isEmpty())
	}

	@Test
	fun `Madman returns to its pile and draws a card per card in hand`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Estate, Estate)
		val actions = turn.actions
		play(Madman)
		assertEquals(actions + 2, turn.actions)
		assertEquals(4, alice.hand.size)
		assertEquals(11, pile("Madman").size)
	}

	@Test
	fun `Throne Room on Madman gives +2 Actions twice, but draws once`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Madman, Estate, Estate)
		alice.script.pick(Madman)
		val actions = turn.actions
		play(ThroneRoom)
		assertEquals(actions + 4, turn.actions)
		assertEquals(4, alice.hand.size, "the two Estates, and one card for each")
	}

	@Test
	fun `Mercenary trashing 2 cards draws, gives $2, and attacks`() {
		game.put(alice.deck, Silver, Silver)
		game.put(alice.hand, Copper, Estate, Gold)
		game.put(bob.hand, Copper, Copper, Estate, Estate, Silver)
		alice.script.pick(Copper, Estate)
		bob.script.pick(Estate, Estate)
		play(Mercenary)
		assertEquals(listOf(Copper, Estate), game.trash.defs())
		assertEquals(listOf(Gold, Silver, Silver), alice.hand.defs())
		assertEquals(2, turn.coins)
		assertEquals(3, bob.hand.size)
	}

	@Test
	fun `Mercenary trashing only 1 card, all there was, does nothing more`() {
		game.put(alice.deck, Silver, Silver)
		game.put(alice.hand, Estate)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Copper)
		alice.script.pick(Estate)
		play(Mercenary)
		assertEquals(listOf(Estate), game.trash.defs())
		assertEquals(0, turn.coins)
		assertTrue(alice.hand.isEmpty())
		assertEquals(5, bob.hand.size)
	}

	// ---- Hermit ----

	@Test
	fun `Hermit trashes a non-Treasure from the discard pile, gains, and is exchanged for a Madman after an empty Buy phase`() = runBlocking {
		game.put(alice.discard, Estate, Silver)
		alice.script.pick(Estate) // from the discard pile
		alice.script.pick(Silver) // a card costing up to $3
		play(Hermit)
		assertEquals(listOf(Estate), game.trash.defs())

		alice.script.pickNothing() // buy nothing
		turn.buyPhase()
		assertTrue(alice.inPlay.isEmpty())
		assertEquals(Madman, alice.discard.top?.def)
		assertEquals(Hermit, game.supply.pileNamed("Hermit")!!.top?.def)
		assertEquals(9, pile("Madman").size)
		assertTrue(turn.gainedBy(alice).none { it.def == Madman }, "an exchange isn't a gain")
	}

	@Test
	fun `Hermit can trash from the hand, and isn't exchanged after a gain in the Buy phase`() = runBlocking {
		game.put(alice.hand, Curse, Copper)
		alice.script.pick(Curse)
		alice.script.pick(Silver)
		play(Hermit)
		assertEquals(listOf(Curse), game.trash.defs())

		alice.script.pick(Copper) // play it
		alice.script.pick(Copper) // buy a Copper
		turn.buyPhase()
		assertEquals(listOf(Hermit, Copper), alice.inPlay.defs())
		assertEquals(10, pile("Madman").size)
	}

	@Test
	fun `Throne Room on Hermit exchanges it once`() = runBlocking {
		alice.script.pick(Hermit)
		alice.script.pick(Silver)
		alice.script.pick(Silver)
		game.put(alice.hand, Hermit)
		play(ThroneRoom)
		alice.script.pickNothing()
		turn.buyPhase()
		assertEquals(9, pile("Madman").size)
		assertEquals(listOf(ThroneRoom), alice.inPlay.defs())
	}

	@Test
	fun `Hermit played by Band of Misfits stays in the Supply and isn't exchanged`() = runBlocking {
		alice.script.pick(Hermit) // from the Supply
		alice.script.pick(Silver)
		play(BandOfMisfits)
		alice.script.pickNothing()
		turn.buyPhase()
		assertEquals(10, pile("Madman").size)
	}

	// ---- Pillage ----

	@Test
	fun `Pillage trashes itself, gains 2 Spoils, and you choose a card for each 5-card hand to discard`() {
		game.put(bob.hand, Copper, Copper, Copper, Copper, Gold)
		alice.script.pick(Gold)
		play(Pillage)
		assertEquals(listOf(Pillage), game.trash.defs())
		assertEquals(listOf(Spoils, Spoils), alice.discard.defs())
		assertEquals(listOf(Gold), bob.discard.defs())
		assertTrue(game.log.filterIsInstance<GameEvent.Revealed>().single().wholeHand)
		assertEquals(listOf("Choose a card from Bob's hand for Bob to discard"), alice.script.prompts)
	}

	@Test
	fun `Throne Room on Pillage works only once`() {
		game.put(alice.hand, Pillage)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Silver, Gold)
		alice.script.pick(Pillage)
		alice.script.pick(Gold)
		play(ThroneRoom)
		assertEquals(listOf(Spoils, Spoils), alice.discard.defs())
		assertEquals(5, bob.hand.size)
	}

	@Test
	fun `Pillage leaves a 4-card hand alone`() {
		game.put(bob.hand, Copper, Copper, Copper, Gold)
		play(Pillage)
		assertEquals(4, bob.hand.size)
	}

	// ---- Urchin ----

	@Test
	fun `Urchin makes the others discard down to 4`() {
		game.put(alice.deck, Copper)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Estate)
		bob.script.pick(Estate)
		play(Urchin)
		assertEquals(4, bob.hand.size)
		assertEquals(listOf(Copper), alice.hand.defs())
	}

	@Test
	fun `Urchin in play can be trashed for a Mercenary when another Attack is played, before it attacks`() {
		game.put(alice.deck, Copper)
		play(Urchin)
		game.put(bob.hand, Copper, Copper, Copper, Estate)
		alice.script.pick(Urchin) // trash it for a Mercenary
		bob.script.pick(Estate) // Militia: down to 3
		play(Militia)
		assertEquals(listOf(Urchin), game.trash.defs())
		assertEquals(listOf(Mercenary), alice.discard.defs())
		assertEquals(9, pile("Mercenary").size)
	}

	@Test
	fun `Throne Room playing Urchin again doesn't offer the trash`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Urchin)
		alice.script.pick(Urchin)
		play(ThroneRoom) // no question: it's the same Urchin
		assertTrue(game.trash.isEmpty())
	}

	// ---- The Ruins pile ----

	private val ruins: Zone get() = game.supply.pileNamed("Ruins")!!

	/** The Ruins on top of the pile now, the top first. */
	private fun ruinsOnTop(count: Int) = ruins.toList().takeLast(count).reversed().map { it.def }

	@Test
	fun `with a Looter, the Supply has a shuffled Ruins pile after the Curses, as many as there are Curses`() {
		assertEquals(10, ruins.size)
		val names = game.supply.piles.map { it.name }
		assertEquals(names.indexOf("Curse") + 1, names.indexOf("Ruins"))
		assertTrue(ruins.all { it.def in RUINS })
		assertEquals(Visibility.TOP_CARD, ruins.visibility)
		assertFalse(Sight(bob.id).seesInto(ruins), "only the top card is seen")
		assertTrue(game.cardsInGame.containsAll(RUINS), "every kind, whichever were dealt")

		val threePlayers = Game(List(3) { Seat("P$it", ScriptedDecider()) }, kingdom = listOf(Marauder), Random(0), startingDeck = emptyList())
		assertEquals(20, threePlayers.supply.pileNamed("Ruins")!!.size)
		val noLooter = Game(List(2) { Seat("P$it", ScriptedDecider()) }, kingdom = listOf(Village), Random(0), startingDeck = emptyList())
		assertNull(noLooter.supply.pileNamed("Ruins"))
	}

	@Test
	fun `the Ruins come with the Looter type, not with the cards that have it`() {
		assertTrue(Cultist.inGamesUsingThis.isEmpty())
		val game = Game(List(2) { Seat("P$it", ScriptedDecider()) }, kingdom = listOf(StandInLooter), Random(0), startingDeck = emptyList())
		assertEquals(10, game.supply.pileNamed("Ruins")!!.size)
	}

	@Test
	fun `a Looter chosen as Ferryman's pile brings the Ruins too`() {
		val game = Game(
			List(2) { Seat("P$it", ScriptedDecider()) }, kingdom = listOf(Ferryman), Random(0), startingDeck = emptyList(),
			extraPiles = mapOf(Ferryman.FerrymanPile to Marauder),
		)
		assertEquals(10, game.supply.pileNamed("Ruins")!!.size)
	}

	@Test
	fun `a Ruins belongs to the Ruins pile and goes back on top of it`() {
		val survivors = game.put(alice.hand, Survivors).single()
		assertSame(ruins, game.homePileOf(Survivors))
		assertTrue(game.returnToPile(game.track(survivors)))
		assertEquals(Survivors, ruins.top?.def)
		assertEquals(11, ruins.size)
	}

	@Test
	fun `the Ruins pile counts as an empty Supply pile once it runs out`() = runBlocking {
		val before = game.supply.emptyPileCount
		repeat(10) { alice.gains(ruins.top!!.def) }
		assertTrue(ruins.isEmpty())
		assertEquals(before + 1, game.supply.emptyPileCount)
	}

	@Test
	fun `the log names the Ruins gained, which was on top for all to see`() {
		val top = ruinsOnTop(1).single()
		play(Marauder)
		val log = EventFormatter(game, viewer = alice.id).let { f -> game.log.mapNotNull(f::describe) }
		assertTrue(log.any { it.startsWith("  Bob gains ${top.name}") }, log.toString())
	}

	// ---- Looters ----

	@Test
	fun `Marauder gains a Spoils, and each other player gains the Ruins on top`() {
		val top = ruinsOnTop(1)
		play(Marauder)
		assertEquals(listOf(Spoils), alice.discard.defs())
		assertEquals(top, bob.discard.defs())
		assertEquals(9, ruins.size)
	}

	@Test
	fun `Marauder's Ruins come even with no Spoils left`() = runBlocking {
		repeat(15) { alice.gains(Spoils) }
		play(Marauder)
		assertEquals(1, bob.discard.size)
	}

	@Test
	fun `Cultist draws 2, gives a Ruins, and may play a Cultist from hand without an Action`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Cultist)
		val top = ruinsOnTop(2)
		val actions = turn.actions
		alice.script.pick(Cultist)
		play(Cultist)
		assertEquals(4, alice.hand.size)
		assertEquals(top, bob.discard.defs(), "the first Cultist's Ruins first, then the second's on top of it")
		assertEquals(actions, turn.actions)
		assertEquals(listOf(Cultist, Cultist), alice.inPlay.defs())
	}

	@Test
	fun `Moat must be revealed against each Cultist`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Cultist)
		game.put(bob.hand, Moat)
		bob.script.pick(Moat) // against the first
		alice.script.pick(Cultist)
		bob.script.pickNothing() // not against the second
		play(Cultist)
		assertEquals(1, bob.discard.size)
	}

	@Test
	fun `trashing Cultist draws 3 cards`() {
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(alice.hand, Cultist)
		alice.script.pick(Cultist)
		play(Chapel)
		assertEquals(3, alice.hand.size)
	}

	@Test
	fun `Death Cart can trash itself for +$5`() {
		alice.script.pick(DeathCart)
		play(DeathCart)
		assertEquals(5, turn.coins)
		assertEquals(listOf(DeathCart), game.trash.defs())
	}

	@Test
	fun `Death Cart can trash an Action from the hand instead, and stays in play`() {
		game.put(alice.hand, Village, Copper)
		alice.script.pick(Village)
		play(DeathCart)
		assertEquals(5, turn.coins)
		assertEquals(listOf(Village), game.trash.defs())
		assertEquals(listOf(DeathCart), alice.inPlay.defs())
	}

	@Test
	fun `Death Cart gives nothing if nothing is trashed`() {
		alice.script.pickNothing()
		play(DeathCart)
		assertEquals(0, turn.coins)
		assertEquals(listOf(DeathCart), alice.inPlay.defs())
	}

	@Test
	fun `Throne Room on Death Cart can't trash it twice, so the second play needs an Action from the hand`() {
		game.put(alice.hand, DeathCart, Village)
		alice.script.pick(DeathCart) // Throne Room
		alice.script.pick(DeathCart) // first play: trash itself
		alice.script.pick(Village) // second play: only the Village is left to trash
		play(ThroneRoom)
		assertEquals(10, turn.coins)
		assertEquals(listOf(DeathCart, Village), game.trash.defs())
	}

	@Test
	fun `Band of Misfits playing Death Cart can't trash the Supply's copy`() {
		alice.script.pick(DeathCart) // from the Supply
		play(BandOfMisfits) // no Action in hand: nothing to choose
		assertEquals(0, turn.coins)
		assertTrue(game.trash.isEmpty())
	}

	@Test
	fun `gaining Death Cart gains the top 2 Ruins`() = runBlocking {
		val top = ruinsOnTop(2)
		alice.gains(DeathCart)
		assertEquals(listOf(DeathCart) + top, alice.discard.defs())
	}

	// ---- Ruins ----

	@Test
	fun `the four plain Ruins`() {
		game.put(alice.deck, Silver)
		val (actions, buys) = turn.actions to turn.buys
		play(AbandonedMine)
		play(RuinedLibrary)
		play(RuinedMarket)
		play(RuinedVillage)
		assertEquals(1, turn.coins)
		assertEquals(listOf(Silver), alice.hand.defs())
		assertEquals(buys + 1, turn.buys)
		assertEquals(actions + 1, turn.actions)
	}

	@Test
	fun `Survivors discards the top 2 cards, or puts them back in any order`() {
		game.put(alice.deck, Copper, Estate, Gold, Silver) // Silver on top
		alice.script.option("Discard them")
		play(Survivors)
		assertEquals(listOf(Silver, Gold), alice.discard.defs())

		alice.script.option("Put them back in any order")
		alice.script.order(Copper, Estate) // Copper on top
		play(Survivors)
		assertEquals(listOf(Copper, Estate), alice.deck.defs().takeLast(2).reversed())
	}

	// ---- Shelters ----

	private fun gameWithShelters(shelters: Boolean) =
		Game(listOf(Seat("A", ScriptedDecider()), Seat("B", ScriptedDecider())), kingdom = emptyList(), Random(0), usesShelters = shelters)

	@Test
	fun `with Shelters, each player starts with the three Shelters instead of the Estates, and the Estate pile is as usual`() {
		val game = gameWithShelters(true)
		for (player in game.players) {
			val start = game.cardsOf(player).map { it.def }
			assertEquals(7, start.count { it == Copper })
			assertEquals(setOf(Hovel, Necropolis, OvergrownEstate), start.filter { it != Copper }.toSet())
			assertEquals(10, start.size)
		}
		assertEquals(8, game.supply.pileNamed("Estate")!!.size)
		assertTrue(game.cardsInGame.containsAll(SHELTERS))
		assertFalse(gameWithShelters(false).cardsInGame.any { it in SHELTERS })
	}

	@Test
	fun `a kingdom with no Dark Ages cards never has Shelters, an all-Dark Ages one always does, and a mixed one sometimes`() {
		val random = Random(5)
		assertFalse(decideShelters(listOf(Village, Smithy, Militia), random))
		assertEquals(Random(5).nextInt(), random.nextInt(), "the random numbers aren't touched")
		assertTrue(decideShelters(DARK_AGES.take(10), Random(1)))
		val mixed = DARK_AGES.take(3) + listOf(Village, Smithy, Militia, Chapel, Moat, Cellar, Mine)
		val withShelters = (1..1000).count { decideShelters(mixed, Random(it)) }
		assertTrue(withShelters in 230..370, "$withShelters of 1000, expected about 300")
	}

	@Test
	fun `Shelters belong to no pile, so they can't be returned to one`() {
		val necropolis = game.put(alice.hand, Necropolis).single()
		assertNull(game.homePileOf(Necropolis))
		assertFalse(game.returnToPile(game.track(necropolis)))
		assertEquals(listOf(Necropolis), alice.hand.defs())
	}

	@Test
	fun `Necropolis gives +2 Actions`() {
		val actions = turn.actions
		play(Necropolis)
		assertEquals(actions + 2, turn.actions)
	}

	@Test
	fun `Overgrown Estate is worth 0 VP, and trashing it draws a card`() {
		game.put(alice.deck, Silver)
		game.put(alice.hand, OvergrownEstate)
		assertEquals(0, game.score(alice))
		alice.script.pick(OvergrownEstate)
		play(Chapel)
		assertEquals(listOf(Silver), alice.hand.defs())
	}

	@Test
	fun `Overgrown Estate swindled from Bob's deck draws a card for Bob, who trashed it`() {
		game.put(alice.deck, Gold)
		game.put(bob.deck, Copper, OvergrownEstate)
		play(Swindler) // nothing costs $1 for Bob to gain instead
		assertEquals(listOf(OvergrownEstate), game.trash.defs())
		assertEquals(listOf(Copper), bob.hand.defs())
		assertTrue(alice.hand.isEmpty())
	}

	@Test
	fun `Hovel can be trashed from hand when its owner gains a Victory card, and not for other cards`() = runBlocking {
		game.put(alice.hand, Hovel)
		alice.gains(Silver) // not asked
		alice.script.pick(Hovel)
		alice.gains(Estate)
		assertEquals(listOf(Hovel), game.trash.defs())
		assertEquals(listOf(Silver, Estate), alice.discard.defs())
	}

	@Test
	fun `Hovel reacts to a Victory card gained on another player's turn`() {
		game.put(bob.hand, Hovel)
		game.put(bob.deck, Estate)
		alice.script.pick(Estate) // Swindler: Bob gains a $2 card instead
		bob.script.pick(Hovel)
		play(Swindler)
		assertEquals(listOf(Estate, Hovel), game.trash.defs())
		assertEquals(listOf(Estate), bob.discard.defs())
	}

	@Test
	fun `Hovel can be declined`() = runBlocking {
		game.put(alice.hand, Hovel)
		alice.script.pickNothing()
		alice.gains(Duchy)
		assertEquals(listOf(Hovel), alice.hand.defs())
	}

	// ---- Bots ----

	@Test
	fun `bots can play games with the Dark Ages cards, starting with Shelters`() = runBlocking<Unit> {
		for (seed in 1..10) {
			val kingdom = DARK_AGES.shuffled(Random(seed)).take(10)
			val extraPiles = chooseExtraPiles(kingdom, CURRENT_KINGDOM_CARDS, Random(seed))
			val seats = listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot()))
			val game = Game(seats, kingdom, Random(seed), usesShelters = true, extraPiles = extraPiles)
			game.playToEnd(turnLimit = 300)
			assertTrue(game.isOver, "Game with $kingdom didn't finish in 300 turns")
		}
	}
}

/** A Looter that says nothing about Ruins: what brings them is its type. */
private object StandInLooter : KingdomCard("Stand-in Looter", 4, CardType.LOOTER), Action {
	override suspend fun Play.effect() {}
}
