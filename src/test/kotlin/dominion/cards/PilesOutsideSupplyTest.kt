package dominion.cards

import dominion.bots.HeuristicBot
import dominion.cli.chooseExtraPiles
import dominion.game.CardChoice
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.FaceUpZone
import dominion.game.GameRule
import dominion.game.KingdomPile
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.chosen
import dominion.game.defs
import dominion.game.oneOfEachName
import dominion.game.put
import dominion.game.script
import dominion.game.scriptedGame
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Setting up the piles some cards bring with them: piles outside the Supply (Joust's Rewards,
 * Tournament's Prizes), and extra Kingdom piles chosen at setup (Young Witch's Bane, in the
 * Supply; Ferryman's pile, outside it).
 *
 * Rules: Special setup, Cornucopia (§ I); Gaining a card (§ III); Empty Supply piles (§ III).
 */
class PilesOutsideSupplyTest {
	@Test
	fun `the Reward pile has one of each Reward with 2 players, and two of each with more`() {
		assertEquals(REWARDS, scriptedGame(players = 2, kingdom = listOf(Joust)).pile(Joust.Rewards)!!.defs())
		assertEquals(12, scriptedGame(players = 3, kingdom = listOf(Joust)).pile(Joust.Rewards)!!.size)
	}

	@Test
	fun `a pile outside the Supply can't be bought from, and its running out isn't an empty Supply pile`() = runBlocking {
		val game = scriptedGame(players = 2, kingdom = listOf(Joust))
		val rewards = game.pile(Joust.Rewards)!!
		assertTrue(game.supply.topCards.none { it in rewards })
		game.beginTurn(game.players[0]) // card code runs only during a turn
		for (reward in rewards) PlayerScope(game, game.players[0]).gain(reward) // Joust's way
		assertTrue(rewards.isEmpty())
		assertEquals(0, game.supply.emptyPileCount)
	}

	@Test
	fun `the Bane pile is an extra Kingdom pile in the Supply`() {
		val game = scriptedGame(kingdom = listOf(YoungWitch), extraPiles = mapOf(YoungWitch.Bane to Moat))
		assertNotNull(game.supply.pileFor(Moat))
		assertEquals(Moat, game.cardChosenFor(YoungWitch.Bane))
	}

	@Test
	fun `a game with Young Witch needs a Bane costing $2 or $3, and one not already in the kingdom`() {
		assertFailsWith<IllegalArgumentException> { scriptedGame(kingdom = listOf(YoungWitch)) }
		assertFailsWith<IllegalArgumentException> { scriptedGame(kingdom = listOf(YoungWitch), extraPiles = mapOf(YoungWitch.Bane to Smithy)) }
		assertFailsWith<IllegalArgumentException> {
			scriptedGame(kingdom = listOf(YoungWitch, Moat), extraPiles = mapOf(YoungWitch.Bane to Moat))
		}
	}

	@Test
	fun `Ferryman's pile is outside the Supply, and a card chosen for it brings its own setup`() {
		// Young Witch as Ferryman's pile is in the game, so there's a Bane too.
		val game = scriptedGame(kingdom = listOf(Ferryman), extraPiles = mapOf(Ferryman.FerrymanPile to YoungWitch, YoungWitch.Bane to Moat))
		assertNull(game.supply.pileFor(YoungWitch))
		assertEquals(10, game.pile(Ferryman.FerrymanPile)!!.count { it.def == YoungWitch })
		assertNotNull(game.supply.pileFor(Moat))
	}

	@Test
	fun `setup chooses each extra pile from unused cards of the right cost, the ones those cards ask for too`() {
		val chosen = chooseExtraPiles(listOf(Ferryman), pool = listOf(Ferryman, YoungWitch, Moat, Witch), Random(0))
		assertEquals(mapOf(Ferryman.FerrymanPile to YoungWitch, YoungWitch.Bane to Moat), chosen)
	}

	@Test
	fun `a named card is the extra pile it's named for, without touching the random numbers`() {
		val random = Random(7)
		val chosen = chooseExtraPiles(listOf(YoungWitch), pool = CURRENT_KINGDOM_CARDS, random, named = mapOf(YoungWitch.Bane to Moat))
		assertEquals(mapOf(YoungWitch.Bane to Moat), chosen)
		assertEquals(Random(7).nextInt(), random.nextInt())
	}

	@Test
	fun `a named card needn't be in the pool, and the piles not named are still chosen at random`() {
		// Young Witch as Ferryman's pile needs a Bane, which no one named.
		val chosen = chooseExtraPiles(
			listOf(Ferryman), pool = listOf(Moat), Random(0), named = mapOf(Ferryman.FerrymanPile to YoungWitch),
		)
		assertEquals(mapOf(Ferryman.FerrymanPile to YoungWitch, YoungWitch.Bane to Moat), chosen)
	}

	@Test
	fun `a card named for one pile isn't chosen at random for another`() {
		// Both piles can be Village ($3); Ferryman's is named, so the Bane can only be Moat.
		for (seed in 0..40) {
			val chosen = chooseExtraPiles(
				listOf(YoungWitch, Ferryman), pool = listOf(Village, Moat), Random(seed), named = mapOf(Ferryman.FerrymanPile to Village),
			)
			assertEquals(mapOf(Ferryman.FerrymanPile to Village, YoungWitch.Bane to Moat), chosen)
		}
	}

	@Test
	fun `a named card that can't be the pile is refused, for the wrong cost, being in the game already, or no card asking for the pile`() {
		fun named(kingdom: List<KingdomPile>, rule: GameRule.ExtraKingdomPile, card: KingdomPile) =
			chooseExtraPiles(kingdom, pool = CURRENT_KINGDOM_CARDS, Random(0), named = mapOf(rule to card))
		assertFailsWith<IllegalArgumentException> { named(listOf(YoungWitch), YoungWitch.Bane, Smithy) }
		assertFailsWith<IllegalArgumentException> { named(listOf(YoungWitch, Moat), YoungWitch.Bane, Moat) }
		assertFailsWith<IllegalArgumentException> { named(listOf(Village), YoungWitch.Bane, Moat) }
		// Ferryman's pile can't be a card another named pile is: that card is in the game by then.
		assertFailsWith<IllegalArgumentException> {
			chooseExtraPiles(
				listOf(YoungWitch, Ferryman), pool = CURRENT_KINGDOM_CARDS, Random(0),
				named = mapOf(YoungWitch.Bane to Village, Ferryman.FerrymanPile to Village),
			)
		}
	}

	@Test
	fun `with nothing left to chance every pile has to be named, and none is chosen at random`() {
		val random = Random(7)
		val all = chooseExtraPiles(listOf(YoungWitch), pool = emptyList(), random, named = mapOf(YoungWitch.Bane to Moat), atRandom = false)
		assertEquals(mapOf(YoungWitch.Bane to Moat), all)
		assertEquals(Random(7).nextInt(), random.nextInt())
		assertFailsWith<IllegalArgumentException> {
			chooseExtraPiles(listOf(YoungWitch), pool = CURRENT_KINGDOM_CARDS, Random(0), atRandom = false)
		}
		assertEquals(emptyMap(), chooseExtraPiles(listOf(Village), pool = emptyList(), Random(0), atRandom = false), "none asked for")
	}

	@Test
	fun `setup with no extra piles to choose leaves the random numbers alone, so seeds replay as before`() {
		val random = Random(7)
		assertEquals(emptyMap(), chooseExtraPiles(listOf(Village, Smithy), pool = CURRENT_KINGDOM_CARDS, random))
		assertEquals(Random(7).nextInt(), random.nextInt())
	}
}

/**
 * Joust, and the Rewards it gains. Alice plays them on her turn, in a 3-player game, so the
 * Reward pile has two of each.
 *
 * Rules: Joust's and Reward's Card Reference entries, and each Reward's; "Do X to"; Crown 3 (for
 * Coronet, an Action and a Treasure in any phase).
 */
class JoustTest : CardTest(players = 3, kingdom = listOf(Joust, ThroneRoom, Village, Smithy)) {
	private val rewards get() = game.pile(Joust.Rewards)!!

	@Test
	fun `Joust may set aside a Province to gain any Reward to the hand, and the Province is discarded in Clean-up`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Province)
		val actions = turn.actions
		alice.script.pick(Province)
		alice.script.pick(Courser)
		play(Joust)
		assertEquals(actions + 1, turn.actions)
		assertEquals(1, turn.coins)
		assertEquals(listOf<CardDef>(Copper, Courser), alice.hand.defs())
		assertEquals(11, rewards.size)
		val province = game.cardsOf(alice).single { it.def == Province }
		assertIs<FaceUpZone>(game.zoneOf(province), "set aside, face up")
		runBlocking { turn.cleanUp() }
		assertTrue(province in alice.discard || province in alice.hand, "discarded, then maybe drawn")
	}

	@Test
	fun `with no Province in hand, there's no question`() {
		game.put(alice.hand, Estate)
		play(Joust)
		assertEquals(12, rewards.size)
	}

	@Test
	fun `with no Rewards left, the Province can still be set aside, for nothing`() = runBlocking {
		for (reward in rewards) PlayerScope(game, bob).gain(reward)
		game.put(alice.hand, Province)
		alice.script.pick(Province)
		play(Joust)
		assertTrue(Province !in alice.hand)
		turn.cleanUp()
		assertTrue(Province in alice.discard || Province in alice.hand)
	}

	@Test
	fun `Throne Room on Joust sets aside two Provinces for two Rewards, and both are discarded in Clean-up`() = runBlocking {
		game.put(alice.hand, Joust, Province, Province)
		alice.script.pick(Joust)
		alice.script.pick(Province)
		alice.script.pick(Renown)
		alice.script.pick(Province)
		alice.script.pick(Renown)
		play(ThroneRoom)
		assertEquals(listOf<CardDef>(Renown, Renown), alice.hand.defs())
		turn.cleanUp()
		assertEquals(2, game.cardsOf(alice).count { it.def == Province && game.zoneOf(it) !is FaceUpZone })
	}

	@Test
	fun `the bot sets aside a Province for Joust and gains the Reward it rates best`() = runBlocking {
		val province = game.put(alice.hand, Province)
		val bot = HeuristicBot()
		assertEquals(province, bot.chooseCards(game, alice, CardChoice("?", Purpose.SET_ASIDE, province, 0, 1)).chosen())
		val choice = CardChoice("?", Purpose.GAIN, rewards.oneOfEachName(), 1, 1)
		assertEquals(Courser, bot.chooseCards(game, alice, choice).chosen().single().def)
	}

	// ---- Coronet ----

	@Test
	fun `Coronet may play a non-Reward Action twice, then a non-Reward Treasure twice`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Village, Silver, Courser) // Courser, a Reward, isn't offered
		alice.script.pick(Village)
		alice.script.pick(Silver)
		play(Coronet)
		assertEquals(4, turn.coins)
		assertEquals(1 + 4, turn.actions)
		assertEquals(listOf<CardDef>(Courser, Copper, Copper), alice.hand.defs())
	}

	@Test
	fun `Coronet played as a Treasure in the Buy phase still plays an Action twice`() = runBlocking {
		game.put(alice.deck, *Array(6) { Estate })
		game.put(alice.hand, Coronet, Smithy)
		alice.script.pick(Coronet) // play Treasures
		alice.script.pick(Smithy)
		alice.script.pickNothing() // buy nothing
		turn.buyPhase()
		assertEquals(listOf<CardDef>(Estate), alice.hand.defs().distinct(), "the 6 Estates the two Smithy plays drew")
		assertEquals(6, alice.hand.size)
		assertEquals(2, turn.timesPlayed(Smithy))
	}

	// ---- The other Rewards ----

	@Test
	fun `Courser does two different things, in the order they're listed`() {
		game.put(alice.deck, Copper, Copper)
		alice.script.options(Courser.Choice.CARDS, Courser.Choice.SILVERS)
		play(Courser)
		assertEquals(2, alice.hand.size)
		assertEquals(4, alice.discard.count { it.def == Silver })
	}

	@Test
	fun `Demesne gives +2 Actions, +2 Buys and a Gold, and is worth 1 VP per Gold`() {
		val actions = turn.actions
		val buys = turn.buys
		play(Demesne)
		assertEquals(actions + 2, turn.actions)
		assertEquals(buys + 2, turn.buys)
		assertTrue(Gold in alice.discard)
		game.put(alice.deck, Gold)
		assertEquals(2, game.score(alice))
	}

	@Test
	fun `Housecarl draws a card per differently named Action card in play, itself included`() {
		game.put(alice.inPlay, Village, Village, Smithy)
		game.put(alice.deck, *Array(5) { Copper })
		play(Housecarl)
		assertEquals(3, alice.hand.size)
	}

	@Test
	fun `Huge Turnip gives +2 Coffers, then +$1 per Coffers, those included`() {
		PlayerScope(game, alice).plusCoffers(1)
		play(HugeTurnip)
		assertEquals(3, alice.coffers)
		assertEquals(3, turn.coins)
	}

	@Test
	fun `Renown gives +1 Buy and lowers costs by $2 this turn, again for each play`() {
		play(Renown)
		play(Renown)
		assertEquals(3, turn.buys)
		assertEquals(2, game.costOf(Gold).coins)
	}
}

/**
 * Young Witch, with Moat as the Bane: a Reaction, so it can be revealed for either reason.
 *
 * Rules: Young Witch's Card Reference entry; Reactions to Attacks (§ III).
 */
class YoungWitchTest : CardTest(players = 3, kingdom = listOf(YoungWitch), extraPiles = mapOf(YoungWitch.Bane to Moat)) {
	@Test
	fun `Young Witch draws 2 and discards 2, and each other player gains a Curse unless they reveal a Bane`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate, Estate)
		game.put(bob.hand, Moat)
		alice.script.pick(Estate, Estate)
		bob.script.noResponse() // doesn't react with Moat when the Attack is played...
		bob.script.pick(Moat) // ...but reveals it as the Bane
		play(YoungWitch)
		assertEquals(listOf<CardDef>(Copper, Copper), alice.hand.defs())
		assertTrue(bob.discard.isEmpty())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
	}

	@Test
	fun `revealing the Bane is a choice`() {
		game.put(bob.hand, Moat)
		bob.script.noResponse() // no Reaction
		bob.script.pickNothing() // no Bane
		play(YoungWitch)
		assertTrue(Curse in bob.discard)
	}

	@Test
	fun `a Bane that's a Reaction revealed against the Attack protects anyway, and isn't asked about again`() {
		game.put(bob.hand, Moat)
		bob.script.response(Moat)
		play(YoungWitch)
		assertTrue(bob.discard.isEmpty())
	}
}

/**
 * Ferryman, with Village as its pile.
 *
 * Rules: Ferryman's Card Reference entry.
 */
class FerrymanTest : CardTest(players = 2, kingdom = listOf(Ferryman), extraPiles = mapOf(Ferryman.FerrymanPile to Village)) {
	@Test
	fun `Ferryman gives +2 Cards and +1 Action, then discards a card`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Estate)
		val actions = turn.actions
		alice.script.pick(Estate)
		play(Ferryman)
		assertEquals(actions + 1, turn.actions)
		assertEquals(listOf<CardDef>(Copper, Copper), alice.hand.defs())
	}

	@Test
	fun `gaining a Ferryman gains a card from its pile, which isn't in the Supply`() = runBlocking {
		assertNull(game.supply.pileFor(Village))
		alice.gains(Ferryman)
		assertEquals(listOf<CardDef>(Ferryman, Village), alice.discard.defs())
		assertEquals(9, game.pile(Ferryman.FerrymanPile)!!.size)
	}

	@Test
	fun `with the pile empty, gaining a Ferryman gains nothing more`() = runBlocking {
		repeat(10) { PlayerScope(game, bob).gainFrom(game.pile(Ferryman.FerrymanPile)!!) }
		alice.gains(Ferryman)
		assertEquals(listOf<CardDef>(Ferryman), alice.discard.defs())
	}
}

/**
 * Tournament (1st edition), and the Prizes it gains. Alice plays them on her turn.
 *
 * Rules: Tournament's, Prize's and each Prize's Card Reference entries.
 */
class TournamentTest : CardTest(players = 3, kingdom = listOf(Tournament)) {
	@Test
	fun `revealing a Province discards it for any Prize onto the deck, and if no one else reveals one, +1 Card draws it, and +$1`() {
		game.put(alice.hand, Province)
		val actions = turn.actions
		alice.script.pick(Province)
		alice.script.pick(TrustySteed)
		play(Tournament)
		assertEquals(actions + 1, turn.actions)
		assertEquals(listOf<CardDef>(TrustySteed), alice.hand.defs())
		assertEquals(listOf<CardDef>(Province), alice.discard.defs())
		assertEquals(1, turn.coins)
		assertEquals(4, game.pile(Tournament.Prizes)!!.size)
	}

	@Test
	fun `another player revealing a Province stops the bonus, and keeps their Province`() {
		game.put(alice.hand, Province)
		game.put(carol.hand, Province)
		alice.script.pick(Province)
		carol.script.pick(Province)
		alice.script.pick(Followers) // everyone has revealed before Alice chooses
		play(Tournament)
		assertEquals(listOf<CardDef>(Followers), alice.deck.defs())
		assertEquals(0, turn.coins)
		assertEquals(listOf<CardDef>(Province), carol.hand.defs())
	}

	@Test
	fun `a Duchy can be gained instead of a Prize`() {
		game.put(alice.hand, Province)
		alice.script.pick(Province)
		alice.script.pick(Duchy)
		play(Tournament)
		assertEquals(listOf<CardDef>(Duchy), alice.hand.defs())
	}

	@Test
	fun `with no one revealing a Province, Tournament gives +1 Card and +$1`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Province)
		alice.script.pickNothing()
		play(Tournament)
		assertEquals(listOf<CardDef>(Province, Copper), alice.hand.defs())
		assertEquals(1, turn.coins)
	}

	@Test
	fun `Bag of Gold gives +1 Action and gains a Gold onto the deck`() {
		val actions = turn.actions
		play(BagOfGold)
		assertEquals(actions + 1, turn.actions)
		assertEquals(listOf<CardDef>(Gold), alice.deck.defs())
	}

	@Test
	fun `Diadem makes $2, and $1 more per Action left`() {
		turn.record.actions = 2
		play(Diadem)
		assertEquals(4, turn.coins)
	}

	@Test
	fun `Followers draws 2 and gains an Estate, and each other player gains a Curse, then discards down to 3`() {
		game.put(alice.deck, Copper, Copper)
		game.put(bob.hand, Copper, Copper, Copper, Copper, Copper)
		bob.script.pick(Copper, Copper)
		play(Followers)
		assertEquals(2, alice.hand.size)
		assertTrue(Estate in alice.discard)
		assertTrue(Curse in bob.discard && Curse in carol.discard)
		assertEquals(3, bob.hand.size)
	}

	@Test
	fun `Princess gives +1 Buy and lowers costs by $2 this turn`() {
		play(Princess)
		assertEquals(2, turn.buys)
		assertEquals(4, game.costOf(Gold).coins)
	}

	@Test
	fun `Trusty Steed's Silvers come with the deck going into the discard pile, after the other choice`() {
		game.put(alice.deck, Copper, Estate)
		alice.script.options(TrustySteed.Choice.ACTIONS, TrustySteed.Choice.SILVERS)
		play(TrustySteed)
		assertEquals(1 + 2, turn.actions)
		assertTrue(alice.deck.isEmpty())
		assertEquals(6, alice.discard.size)
	}

	@Test
	fun `the bot reveals a Province for Tournament and takes the Prize it rates best`() = runBlocking {
		val province = game.put(alice.hand, Province)
		val bot = HeuristicBot()
		assertEquals(province, bot.chooseCards(game, alice, CardChoice("?", Purpose.REVEAL, province, 0, 1)).chosen())
		val options = game.pile(Tournament.Prizes)!!.oneOfEachName() + game.supply.pileFor(Duchy)!!.top!!
		assertEquals(Followers, bot.chooseCards(game, alice, CardChoice("?", Purpose.GAIN, options, 1, 1)).chosen().single().def)
	}
}
