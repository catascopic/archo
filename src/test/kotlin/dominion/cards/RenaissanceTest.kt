package dominion.cards

import dominion.game.Artifact
import dominion.game.CardDef
import dominion.game.CardTest
import dominion.game.GameEvent
import dominion.game.Phase
import dominion.game.PlayerScope
import dominion.game.Turn
import dominion.game.defs
import dominion.game.put
import dominion.game.script
import dominion.game.takeArtifact
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The Renaissance Kingdom cards without Artifacts or Projects. Alice plays them on her turn.
 * Villagers themselves are in [VillagersTest].
 *
 * Rules: each card's Card Reference entry.
 */
class RenaissanceTest : CardTest(
	players = 3,
	kingdom = listOf(
		ActingTroupe, Ducat, Lackeys, Recruiter, Sculptor, SilkMerchant, Spices, Villain,
		Experiment, Hideout, Inventor, MountainVillage, OldWitch, Patron, Priest, Scholar, Seer,
		CargoShip, Improve, Research, Scepter,
		BorderGuard, FlagBearer, Swashbuckler, Treasurer,
		Village, Bridge, Transmute, Bureaucrat, Chapel, Caravan,
	),
) {
	/** Ends [after] (Alice's first turn by default) and starts her next one, skipping the others'. */
	private fun nextTurn(after: Turn = turn): Turn = runBlocking {
		after.cleanUp()
		game.beginTurn(alice).also { it.startOfTurn() }
	}

	private fun takes(artifact: Artifact, player: dominion.game.Player = alice) = PlayerScope(game, player).takeArtifact(artifact)

	private fun artifactsOf(player: dominion.game.Player): List<Artifact> = game.artifactsOf(player)

	// ---- Acting Troupe ----

	@Test
	fun `Acting Troupe gives 4 Villagers and trashes itself`() {
		play(ActingTroupe)
		assertEquals(4, alice.villagers)
		assertTrue(game.trash.any { it.def == ActingTroupe })
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Throne Room on Acting Troupe gives 8 Villagers, though it's trashed the first time`() {
		game.put(alice.hand, ActingTroupe)
		alice.script.pick(ActingTroupe)
		play(ThroneRoom)
		assertEquals(8, alice.villagers)
		assertEquals(1, game.trash.count { it.def == ActingTroupe })
	}

	// ---- Ducat ----

	@Test
	fun `Ducat makes no $, but +1 Coffers and +1 Buy`() {
		play(Ducat)
		assertEquals(0, turn.coins)
		assertEquals(1, alice.coffers)
		assertEquals(2, turn.buys)
	}

	@Test
	fun `gaining Ducat, you may trash a Copper from your hand`() {
		game.put(alice.hand, Copper, Estate)
		alice.script.pick(Copper)
		runBlocking { alice.gains(Ducat) }
		assertEquals(listOf<CardDef>(Estate), alice.hand.defs())
		assertTrue(game.trash.any { it.def == Copper })
	}

	@Test
	fun `gaining Ducat, you may keep your Coppers`() {
		game.put(alice.hand, Copper)
		alice.script.pickNothing()
		runBlocking { alice.gains(Ducat) }
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
	}

	@Test
	fun `gaining Ducat with no Copper in hand asks nothing`() {
		game.put(alice.hand, Estate)
		runBlocking { alice.gains(Ducat) }
		assertTrue(alice.script.cardChoices.isEmpty())
	}

	// ---- Lackeys ----

	@Test
	fun `Lackeys is +2 Cards`() {
		game.put(alice.deck, Copper, Copper, Copper)
		play(Lackeys)
		assertEquals(2, alice.hand.size)
		assertEquals(0, alice.villagers, "only gaining it gives Villagers")
	}

	@Test
	fun `gaining Lackeys gives +2 Villagers, on another player's turn too, to keep for their own`() {
		runBlocking { bob.gains(Lackeys) }
		assertEquals(2, bob.villagers)
	}

	// ---- Recruiter ----

	@Test
	fun `Recruiter draws 2, then trashes a card from your hand for a Villager per $1 it costs`() {
		game.put(alice.deck, Copper, Copper)
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		play(Recruiter)
		assertEquals(6, alice.villagers)
		assertTrue(game.trash.any { it.def == Gold })
	}

	@Test
	fun `Recruiter goes by the trashed card's cost after cost reductions`() {
		game.put(alice.hand, Silver)
		play(Bridge) // cards cost $1 less this turn
		alice.script.pick(Silver)
		play(Recruiter)
		assertEquals(2, alice.villagers)
	}

	@Test
	fun `Recruiter gives no Villagers for a Potion in the cost`() {
		game.put(alice.hand, Transmute) // $0P
		alice.script.pick(Transmute)
		play(Recruiter)
		assertEquals(0, alice.villagers)
	}

	// ---- Sculptor ----

	@Test
	fun `Sculptor gains a card costing up to $4 to your hand, and +1 Villager if it's a Treasure`() {
		alice.script.pick(Silver)
		play(Sculptor)
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `Sculptor gives no Villager for a card that isn't a Treasure`() {
		alice.script.pick(Village)
		play(Sculptor)
		assertEquals(listOf<CardDef>(Village), alice.hand.defs())
		assertEquals(0, alice.villagers)
	}

	// ---- Silk Merchant ----

	@Test
	fun `Silk Merchant is +2 Cards and +1 Buy`() {
		game.put(alice.deck, Copper, Copper, Copper)
		play(SilkMerchant)
		assertEquals(2, alice.hand.size)
		assertEquals(2, turn.buys)
	}

	@Test
	fun `gaining Silk Merchant gives +1 Coffers and +1 Villager`() {
		runBlocking { alice.gains(SilkMerchant) }
		assertEquals(1, alice.coffers)
		assertEquals(1, alice.villagers)
	}

	@Test
	fun `trashing Silk Merchant gives +1 Coffers and +1 Villager`() {
		val merchant = game.put(alice.hand, SilkMerchant).single()
		runBlocking { PlayerScope(game, alice).trash(merchant) }
		assertEquals(1, alice.coffers)
		assertEquals(1, alice.villagers)
	}

	// ---- Spices ----

	@Test
	fun `Spices makes $2 and +1 Buy`() {
		play(Spices)
		assertEquals(2, turn.coins)
		assertEquals(2, turn.buys)
		assertEquals(0, alice.coffers, "only gaining it gives Coffers")
	}

	@Test
	fun `gaining Spices gives +2 Coffers, which can be spent at once`() {
		runBlocking { alice.gains(Spices) }
		assertEquals(2, alice.coffers)
		assertEquals(2, PlayerScope(game, alice).spendableCoffers)
	}

	// ---- Villain ----

	@Test
	fun `Villain gives +2 Coffers, and each other player with 5 cards in hand discards one costing $2 or more`() {
		game.put(bob.hand, Copper, Copper, Estate, Silver, Gold)
		bob.script.pick(Silver)
		play(Villain)
		assertEquals(2, alice.coffers)
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
	}

	@Test
	fun `Villain's victim who has no card costing $2 or more reveals their hand`() {
		game.put(bob.hand, Copper, Copper, Copper, Curse, Curse)
		play(Villain)
		assertTrue(bob.discard.isEmpty())
		assertContains(game.log, GameEvent.Revealed(bob.id, bob.hand.toList(), wholeHand = true))
	}

	@Test
	fun `Villain leaves a player with 4 cards in hand alone`() {
		game.put(bob.hand, Silver, Silver, Silver, Silver)
		play(Villain)
		assertTrue(bob.discard.isEmpty())
		assertFalse(game.log.any { it is GameEvent.Revealed })
	}

	@Test
	fun `Villain counts only $, so a card costing $0 and a Potion doesn't cost $2 or more`() {
		game.put(bob.hand, Copper, Copper, Copper, Copper, Transmute)
		play(Villain)
		assertTrue(bob.discard.isEmpty())
	}

	@Test
	fun `Villain goes by costs now, so after Bridge an Estate at $1 can't be discarded and a Silver at $2 can`() {
		game.put(bob.hand, Copper, Copper, Copper, Estate, Silver)
		play(Bridge)
		bob.script.pick(Silver) // the only card he may discard
		play(Villain)
		assertEquals(listOf<CardDef>(Silver), bob.discard.defs())
		assertEquals(1, bob.script.cardChoices.single().options.size)
	}

	// ---- Experiment ----

	@Test
	fun `Experiment is +2 Cards and +1 Action, and returns to its pile`() {
		game.put(alice.deck, Copper, Copper, Copper)
		val pile = game.supply.pileFor(Experiment)!!.size
		play(Experiment)
		assertEquals(2, alice.hand.size)
		assertEquals(2, turn.actions)
		assertTrue(alice.inPlay.isEmpty())
		assertEquals(pile + 1, game.supply.pileFor(Experiment)!!.size)
	}

	@Test
	fun `Throne Room on Experiment plays it twice, though it returned the first time`() {
		game.put(alice.deck, Copper, Copper, Copper, Copper, Copper)
		game.put(alice.hand, Experiment)
		val pile = game.supply.pileFor(Experiment)!!.size
		alice.script.pick(Experiment)
		play(ThroneRoom)
		assertEquals(4, alice.hand.size)
		assertEquals(3, turn.actions)
		assertEquals(pile + 1, game.supply.pileFor(Experiment)!!.size, "returned once")
	}

	@Test
	fun `gaining an Experiment gains another, whose own when-gain doesn't happen`() {
		val pile = game.supply.pileFor(Experiment)!!.size
		runBlocking { alice.gains(Experiment) }
		assertEquals(listOf<CardDef>(Experiment, Experiment), alice.discard.defs())
		assertEquals(pile - 2, game.supply.pileFor(Experiment)!!.size)
	}

	// ---- Hideout ----

	@Test
	fun `Hideout is +1 Card and +2 Actions, and trashing a Victory card with it gains a Curse`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(Hideout)
		assertEquals(3, turn.actions)
		assertEquals(listOf<CardDef>(Copper), alice.hand.defs())
		assertEquals(listOf<CardDef>(Curse), alice.discard.defs())
	}

	@Test
	fun `Hideout trashing a card that isn't a Victory card gains nothing`() {
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		play(Hideout)
		assertTrue(alice.discard.isEmpty())
	}

	// ---- Inventor ----

	@Test
	fun `Inventor gains a card costing up to $4, then cards cost $1 less this turn`() {
		alice.script.pick(Silver)
		play(Inventor)
		assertEquals(listOf<CardDef>(Silver), alice.discard.defs())
		assertEquals(2, game.costOf(Silver).coins)
	}

	@Test
	fun `a second Inventor gains with the first's reduction, and the reductions add up`() {
		alice.script.pick(Silver)
		play(Inventor)
		alice.script.pick(Duchy) // $5, less $1
		play(Inventor)
		assertEquals(listOf<CardDef>(Silver, Duchy), alice.discard.defs())
		assertEquals(1, game.costOf(Silver).coins)
	}

	// ---- Mountain Village ----

	@Test
	fun `Mountain Village takes a card of your choice from your discard pile into your hand`() {
		game.put(alice.deck, Copper)
		game.put(alice.discard, Estate, Gold)
		alice.script.pick(Gold)
		play(MountainVillage)
		assertEquals(3, turn.actions)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		assertEquals(listOf<CardDef>(Copper), alice.deck.defs(), "no card drawn")
	}

	@Test
	fun `Mountain Village with an empty discard pile draws a card instead`() {
		game.put(alice.deck, Silver)
		play(MountainVillage)
		assertEquals(listOf<CardDef>(Silver), alice.hand.defs())
	}

	// ---- Old Witch ----

	@Test
	fun `Old Witch is +3 Cards, and each other player gains a Curse and may trash one from their hand`() {
		game.put(alice.deck, Copper, Copper, Copper)
		game.put(bob.hand, Curse, Copper)
		bob.script.pick(Curse)
		play(OldWitch)
		assertEquals(3, alice.hand.size)
		assertEquals(listOf<CardDef>(Curse), bob.discard.defs())
		assertEquals(listOf<CardDef>(Copper), bob.hand.defs())
		assertEquals(listOf<CardDef>(Curse), carol.discard.defs())
	}

	@Test
	fun `Old Witch's victims may trash a Curse with none left to gain, or keep it`() {
		for (curse in game.supply.pileFor(Curse)!!.toList()) game.trash(curse)
		game.put(bob.hand, Curse)
		game.put(carol.hand, Curse)
		bob.script.pick(Curse)
		carol.script.pickNothing()
		play(OldWitch)
		assertTrue(bob.hand.isEmpty())
		assertEquals(listOf<CardDef>(Curse), carol.hand.defs())
	}

	// ---- Patron ----

	@Test
	fun `Patron is +1 Villager and +$2`() {
		play(Patron)
		assertEquals(1, alice.villagers)
		assertEquals(2, turn.coins)
		assertEquals(0, alice.coffers, "playing it isn't revealing it")
	}

	@Test
	fun `Patrons revealed in your Action phase give +1 Coffers each (Seer)`() {
		game.put(alice.deck, Patron, Patron, Silver, Copper)
		play(Seer)
		assertEquals(2, alice.coffers)
		assertEquals(listOf<CardDef>(Copper, Silver, Patron, Patron), alice.hand.defs())
	}

	@Test
	fun `Patron revealed with your hand in another player's Action phase gives you +1 Coffers (Bureaucrat)`() {
		game.put(bob.hand, Patron, Copper)
		play(Bureaucrat)
		assertEquals(1, bob.coffers)
		assertEquals(0, alice.coffers)
	}

	@Test
	fun `Patron revealed outside an Action phase gives nothing`() {
		val patron = game.put(alice.hand, Patron).single()
		turn.record.phase = Phase.BUY
		runBlocking { PlayerScope(game, alice).reveal(patron) }
		assertEquals(0, alice.coffers)
	}

	@Test
	fun `Patron revealed by another player's reveal isn't yours to answer`() {
		val patron = game.put(bob.hand, Patron).single()
		runBlocking { PlayerScope(game, alice).reveal(patron) }
		assertEquals(0, bob.coffers)
		assertEquals(0, alice.coffers)
	}

	@Test
	fun `discarding or trashing Patron isn't revealing it`() {
		game.put(alice.hand, Patron, Patron)
		alice.script.pick(Patron)
		play(Chapel)
		runBlocking { PlayerScope(game, alice).discardAll(alice.hand.toList()) }
		assertEquals(0, alice.coffers)
	}

	// ---- Priest ----

	@Test
	fun `Priest is +$2 and trashes a card, which gives nothing, but later trashes this turn give +$2 each`() {
		game.put(alice.hand, Copper, Estate, Estate)
		alice.script.pick(Copper)
		play(Priest)
		assertEquals(2, turn.coins)
		alice.script.pick(Estate, Estate)
		play(Chapel)
		assertEquals(6, turn.coins)
	}

	@Test
	fun `Throne Room on Priest, the second play's trash gets the first's +$2, and each Priest gives its own after`() {
		game.put(alice.hand, Priest, Copper, Copper, Estate)
		alice.script.pick(Priest)
		alice.script.pick(Copper)
		alice.script.pick(Copper)
		play(ThroneRoom)
		assertEquals(6, turn.coins) // +$2, +$2, and +$2 for the second trash
		alice.script.pick(Estate)
		play(Chapel)
		assertEquals(10, turn.coins)
	}

	@Test
	fun `Priest with nothing to trash still gives +$2 and sets up its ability`() {
		play(Priest)
		assertEquals(2, turn.coins)
		game.put(alice.hand, Estate)
		alice.script.pick(Estate)
		play(Chapel)
		assertEquals(4, turn.coins)
	}

	// ---- Scholar ----

	@Test
	fun `Scholar discards your hand, then draws 7`() {
		game.put(alice.deck, *Array(8) { Copper })
		game.put(alice.hand, Estate, Silver)
		play(Scholar)
		assertEquals(7, alice.hand.size)
		assertEquals(listOf<CardDef>(Estate, Silver), alice.discard.defs().sortedBy { it.name })
	}

	@Test
	fun `Scholar with an empty hand still draws 7`() {
		game.put(alice.deck, *Array(8) { Copper })
		play(Scholar)
		assertEquals(7, alice.hand.size)
	}

	// ---- Seer ----

	@Test
	fun `Seer draws 1, takes the revealed cards costing $2 to $4, and puts the rest back in the order chosen`() {
		game.put(alice.deck, Copper, Gold, Transmute, Estate, Village)
		alice.script.order(Gold, Transmute)
		play(Seer)
		assertEquals(2, turn.actions)
		assertEquals(listOf<CardDef>(Village, Estate), alice.hand.defs())
		// Transmute costs $0 and a Potion: not from $2 to $4. Gold costs $6.
		assertEquals(listOf<CardDef>(Copper, Transmute, Gold), alice.deck.defs())
	}

	// ---- Cargo Ship ----

	@Test
	fun `Cargo Ship gives +$2, and sets aside a card gained after it, which comes to hand next turn`() {
		repeat(10) { game.put(alice.deck, Copper) }
		play(CargoShip)
		assertEquals(2, turn.coins)
		alice.script.yes()
		runBlocking { alice.gains(Silver) }
		assertTrue(alice.discard.isEmpty(), "set aside, not in the discard pile")
		nextTurn()
		assertTrue(Silver in alice.hand.defs())
		assertEquals(listOf<CardDef>(CargoShip), alice.inPlay.defs(), "a Duration while it held a card")
	}

	@Test
	fun `Cargo Ship sets aside one card only, and a declined gain leaves it for the next`() {
		play(CargoShip)
		alice.script.no()
		runBlocking { alice.gains(Copper) }
		alice.script.yes()
		runBlocking { alice.gains(Gold) }
		runBlocking { alice.gains(Silver) } // not asked
		assertEquals(listOf<CardDef>(Copper, Silver), alice.discard.defs())
	}

	@Test
	fun `Cargo Ship that set nothing aside is discarded this turn`() {
		play(CargoShip)
		alice.script.no()
		runBlocking { alice.gains(Silver) }
		runBlocking { turn.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Throne Room on Cargo Ship sets aside two cards, and stays in play with it`() {
		repeat(10) { game.put(alice.deck, Copper) }
		game.put(alice.hand, CargoShip)
		alice.script.pick(CargoShip)
		play(ThroneRoom)
		assertEquals(4, turn.coins)
		alice.script.yes()
		runBlocking { alice.gains(Silver) }
		alice.script.yes()
		runBlocking { alice.gains(Gold) }
		nextTurn()
		assertTrue(alice.hand.defs().containsAll(listOf(Silver, Gold)))
		assertEquals(listOf<CardDef>(ThroneRoom, CargoShip), alice.inPlay.defs())
	}

	// ---- Improve ----

	@Test
	fun `Improve at the start of Clean-up trashes an Action from play for a card costing exactly $1 more`() {
		play(Village)
		play(Improve)
		assertEquals(2, turn.coins)
		alice.script.pick(Village)
		alice.script.pick(Bureaucrat) // $4
		runBlocking { turn.cleanUp() }
		assertEquals(listOf<CardDef>(Village), game.trash.defs())
		assertTrue(Bureaucrat in game.cardsOf(alice).defs(), "gained (and maybe shuffled into the new hand)")
	}

	@Test
	fun `Improve can trash itself, or nothing`() {
		play(Improve)
		alice.script.pick(Improve)
		alice.script.pick(Bureaucrat)
		runBlocking { turn.cleanUp() }
		assertEquals(listOf<CardDef>(Improve), game.trash.defs())
		play(Improve)
		alice.script.pickNothing()
		runBlocking { turn.cleanUp() }
		assertEquals(listOf<CardDef>(Improve), game.trash.defs())
	}

	@Test
	fun `Improve can't choose a Duration staying in play`() {
		game.put(alice.deck, Copper)
		play(Caravan)
		play(Improve)
		alice.script.pickNothing()
		runBlocking { turn.cleanUp() }
		val offered = alice.script.cardChoices.last().options.map { it.def }
		assertEquals(listOf<CardDef>(Improve), offered)
	}

	@Test
	fun `Improve trashing a Cargo Ship that holds nothing, the card gained may be set aside on it, for good`() {
		repeat(15) { game.put(alice.deck, Copper) }
		play(CargoShip)
		play(Improve)
		alice.script.pick(CargoShip)
		alice.script.pick(Bureaucrat) // $4
		alice.script.yes() // Cargo Ship's ability sets it aside
		val next = nextTurn()
		val third = nextTurn(after = next)
		nextTurn(after = third)
		assertFalse(Bureaucrat in alice.hand.defs() || Bureaucrat in alice.deck.defs() || Bureaucrat in alice.discard.defs())
		assertTrue(Bureaucrat in game.cardsOf(alice).defs(), "still Alice's, set aside")
	}

	// ---- Research ----

	@Test
	fun `Research trashes a card and sets aside one from the deck per $1 it cost, for the next turn`() {
		repeat(8) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Silver)
		alice.script.pick(Silver)
		play(Research)
		assertEquals(2, turn.actions)
		assertEquals(5, alice.deck.size, "3 set aside")
		nextTurn()
		assertEquals(5 + 3, alice.hand.size)
		assertEquals(listOf<CardDef>(Research), alice.inPlay.defs())
	}

	@Test
	fun `Research goes by the cost now, after reductions`() {
		repeat(8) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Silver)
		play(Bridge)
		alice.script.pick(Silver)
		play(Research)
		assertEquals(6, alice.deck.size, "2 set aside")
	}

	@Test
	fun `Research trashing a card costing $0 sets nothing aside, and is discarded this turn`() {
		repeat(5) { game.put(alice.deck, Copper) }
		game.put(alice.hand, Copper)
		alice.script.pick(Copper)
		play(Research)
		runBlocking { turn.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	@Test
	fun `Research sets aside what there is when the deck runs out`() {
		game.put(alice.deck, Copper)
		game.put(alice.hand, Gold)
		alice.script.pick(Gold)
		play(Research)
		assertTrue(alice.deck.isEmpty())
		runBlocking { turn.cleanUp() }
		assertEquals(listOf<CardDef>(Research), alice.inPlay.defs())
	}

	// ---- Scepter ----

	@Test
	fun `Scepter with no Action to replay gives +$2 without asking`() {
		play(Scepter)
		assertEquals(2, turn.coins)
	}

	@Test
	fun `Scepter replays an Action played this turn that's still in play`() {
		play(Bridge)
		alice.script.option(Scepter.Choice.REPLAY)
		alice.script.pick(Bridge)
		play(Scepter)
		assertEquals(2, turn.coins, "Bridge's +$1 twice")
		assertEquals(3, turn.buys)
	}

	@Test
	fun `Scepter may still choose +$2 with an Action to replay`() {
		play(Bridge)
		alice.script.option(Scepter.Choice.COINS)
		play(Scepter)
		assertEquals(3, turn.coins)
	}

	@Test
	fun `Scepter can't replay an Action that has left play`() {
		play(ActingTroupe) // trashed
		play(Scepter)
		assertEquals(2, turn.coins)
		assertEquals(4, alice.villagers)
	}

	@Test
	fun `Scepter can't replay a Duration still in play from an earlier turn`() {
		repeat(10) { game.put(alice.deck, Copper) }
		play(Caravan)
		val next = nextTurn()
		val scepter = game.put(alice.hand, Scepter).single()
		runBlocking { next.play(scepter) }
		assertEquals(2, next.coins)
	}

	@Test
	fun `Scepter replaying a Duration stays in play with it`() {
		repeat(10) { game.put(alice.deck, Copper) }
		play(Caravan)
		alice.script.option(Scepter.Choice.REPLAY)
		alice.script.pick(Caravan)
		play(Scepter)
		val next = nextTurn()
		assertEquals(listOf<CardDef>(Caravan, Scepter), alice.inPlay.defs())
		assertEquals(5 + 2, alice.hand.size, "both plays' +1 Card next turn")
		runBlocking { next.cleanUp() }
		assertTrue(alice.inPlay.isEmpty())
	}

	// ---- Artifacts ----

	@Test
	fun `the Artifacts are in the game with the cards that give them, and nobody has one at first`() {
		assertEquals(listOf<Artifact>(Lantern, Horn, Flag, TreasureChest, Key), game.artifacts)
		assertTrue(game.players.all { artifactsOf(it).isEmpty() })
	}

	@Test
	fun `taking an Artifact takes it from whoever has it`() {
		takes(Key, bob)
		takes(Key)
		assertEquals(listOf<Artifact>(Key), artifactsOf(alice))
		assertTrue(artifactsOf(bob).isEmpty())
		val taken = game.log.filterIsInstance<GameEvent.ArtifactTaken>().last()
		assertEquals(bob.id, taken.from)
	}

	// ---- Border Guard ----

	@Test
	fun `Border Guard puts one of the top 2 into your hand and discards the other`() {
		game.put(alice.deck, Copper, Village)
		alice.script.pick(Village)
		play(BorderGuard)
		assertEquals(2, turn.actions)
		assertEquals(listOf<CardDef>(Village), alice.hand.defs())
		assertEquals(listOf<CardDef>(Copper), alice.discard.defs())
		assertTrue(artifactsOf(alice).isEmpty(), "not both Actions")
	}

	@Test
	fun `Border Guard revealing 2 Actions takes Lantern or Horn`() {
		game.put(alice.deck, Village, Chapel)
		alice.script.pick(Village)
		alice.script.option(BorderGuard.Choice.LANTERN)
		play(BorderGuard)
		assertEquals(listOf<Artifact>(Lantern), artifactsOf(alice))
	}

	@Test
	fun `Border Guard with Lantern reveals 3 and discards 2, and takes Horn only if all 3 are Actions`() {
		takes(Lantern)
		game.put(alice.deck, Copper, Village, Chapel)
		alice.script.pick(Village)
		play(BorderGuard)
		assertEquals(listOf<CardDef>(Village), alice.hand.defs())
		assertEquals(2, alice.discard.size)
		assertEquals(listOf<Artifact>(Lantern), artifactsOf(alice), "a Copper among them")
		game.put(alice.deck, Bridge, Village, Chapel)
		alice.script.pick(Bridge)
		alice.script.option(BorderGuard.Choice.HORN)
		play(BorderGuard)
		assertEquals(listOf<Artifact>(Lantern, Horn), artifactsOf(alice))
	}

	@Test
	fun `Border Guard with too few cards to reveal takes no Artifact, and a lone card goes into your hand`() {
		game.put(alice.deck, Village)
		play(BorderGuard)
		assertEquals(listOf<CardDef>(Village), alice.hand.defs())
		takes(Lantern)
		game.put(alice.deck, Village, Chapel)
		alice.script.pick(Chapel)
		play(BorderGuard)
		assertEquals(listOf<Artifact>(Lantern), artifactsOf(alice), "2 Actions, but Lantern needs 3")
	}

	// ---- Horn ----

	@Test
	fun `Horn puts a Border Guard discarded from play in Clean-up onto the deck, once a turn`() {
		repeat(10) { game.put(alice.deck, Copper) }
		takes(Horn)
		game.put(alice.inPlay, BorderGuard, BorderGuard)
		alice.script.yes()
		runBlocking { turn.cleanUp() }
		assertEquals(1, alice.hand.defs().count { it == BorderGuard }, "put on the deck, then drawn")
		assertEquals(1, alice.discard.defs().count { it == BorderGuard })
	}

	@Test
	fun `Horn may be declined`() {
		repeat(10) { game.put(alice.deck, Copper) }
		takes(Horn)
		game.put(alice.inPlay, BorderGuard)
		alice.script.no()
		runBlocking { turn.cleanUp() }
		assertEquals(listOf<CardDef>(BorderGuard), alice.discard.defs())
	}

	// ---- Flag Bearer and Flag ----

	@Test
	fun `Flag Bearer gives +$2, and gaining or trashing it takes the Flag`() {
		play(FlagBearer)
		assertEquals(2, turn.coins)
		assertTrue(artifactsOf(alice).isEmpty(), "playing it doesn't")
		runBlocking { PlayerScope(game, bob).gain(FlagBearer) }
		assertEquals(listOf<Artifact>(Flag), artifactsOf(bob))
		val bearer = game.put(alice.hand, FlagBearer).single()
		runBlocking { PlayerScope(game, alice).trash(bearer) }
		assertEquals(listOf<Artifact>(Flag), artifactsOf(alice))
	}

	@Test
	fun `Flag draws one more card for the next hand`() {
		repeat(10) { game.put(alice.deck, Copper) }
		takes(Flag)
		runBlocking { turn.cleanUp() }
		assertEquals(6, alice.hand.size)
	}

	// ---- Treasurer and Key ----

	@Test
	fun `Treasurer gives +$3 and may trash a Treasure from your hand`() {
		game.put(alice.hand, Silver, Estate)
		alice.script.option(Treasurer.Choice.TRASH)
		alice.script.pick(Silver)
		play(Treasurer)
		assertEquals(3, turn.coins)
		assertEquals(listOf<CardDef>(Silver), game.trash.defs())
	}

	@Test
	fun `Treasurer may gain a Treasure from the trash to your hand`() {
		game.put(game.trash, Gold, Estate)
		alice.script.option(Treasurer.Choice.GAIN)
		alice.script.pick(Gold)
		play(Treasurer)
		assertEquals(listOf<CardDef>(Gold), alice.hand.defs())
		assertEquals(listOf<CardDef>(Estate), game.trash.defs())
	}

	@Test
	fun `Treasurer may take the Key, which gives +$1 at the start of each of your turns`() {
		repeat(10) { game.put(alice.deck, Copper) }
		alice.script.option(Treasurer.Choice.KEY)
		play(Treasurer)
		assertEquals(listOf<Artifact>(Key), artifactsOf(alice))
		val next = nextTurn()
		assertEquals(1, next.coins)
	}

	// ---- Swashbuckler and Treasure Chest ----

	@Test
	fun `Swashbuckler with an empty discard pile after drawing gives no Coffers`() {
		repeat(3) { game.put(alice.deck, Copper) }
		play(Swashbuckler)
		assertEquals(3, alice.hand.size)
		assertEquals(0, alice.coffers)
	}

	@Test
	fun `Swashbuckler drawing a shuffle of the whole discard pile gives no Coffers`() {
		game.put(alice.deck, Copper)
		repeat(4) { game.put(alice.discard, Copper) }
		play(Swashbuckler)
		assertEquals(0, alice.coffers)
	}

	@Test
	fun `Swashbuckler gives +1 Coffers with cards in the discard pile, and the Treasure Chest at 4`() {
		repeat(6) { game.put(alice.deck, Copper) }
		game.put(alice.discard, Estate)
		play(Swashbuckler)
		assertEquals(1, alice.coffers)
		assertTrue(artifactsOf(alice).isEmpty())
		runBlocking { PlayerScope(game, alice).plusCoffers(2) }
		play(Swashbuckler)
		assertEquals(4, alice.coffers)
		assertEquals(listOf<Artifact>(TreasureChest), artifactsOf(alice))
	}

	@Test
	fun `Treasure Chest gains a Gold at the start of your Buy phase`() {
		takes(TreasureChest)
		alice.script.pickNothing() // no buy
		runBlocking { turn.buyPhase() }
		assertEquals(listOf<CardDef>(Gold), alice.discard.defs())
	}
}
