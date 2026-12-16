package dominion.cli

import dominion.cards.Alms
import dominion.cards.Copper
import dominion.cards.Expedition
import dominion.cards.TravellingFair
import dominion.cards.Embargo
import dominion.cards.Estate
import dominion.cards.Ferryman
import dominion.cards.Gold
import dominion.cards.Island
import dominion.cards.Joust
import dominion.cards.Marauder
import dominion.cards.Moat
import dominion.cards.NativeVillage
import dominion.cards.Pawn
import dominion.cards.PirateShip
import dominion.cards.Province
import dominion.cards.REWARDS
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.ThroneRoom
import dominion.cards.Village
import dominion.cards.YoungWitch
import dominion.game.AmountChoice
import dominion.game.Answer
import dominion.game.BuyChoice
import dominion.game.Cost
import dominion.game.PaymentChoice
import dominion.game.Purchase
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.CardRule
import dominion.game.Game
import dominion.game.NameChoice
import dominion.game.NameFor
import dominion.game.Option
import dominion.game.OptionChoice
import dominion.game.Player
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.YesNoChoice
import dominion.game.chosen
import dominion.game.put
import dominion.game.scriptedGame
import dominion.cards.BanditCamp
import dominion.cards.Spoils
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

class ConsoleDeciderTest {
	private val game: Game = scriptedGame(kingdom = listOf(Smithy, Village))
	private val alice: Player = game.players[0]
	private val output = StringBuilder()

	/** A console that answers with [lines], then fails the test if asked anything more. */
	private fun console(vararg lines: String): ConsoleDecider {
		val remaining = ArrayDeque(lines.toList())
		return ConsoleDecider(
			readLine = { remaining.removeFirstOrNull() ?: throw AssertionError("Asked for more input than scripted:\n$output") },
			write = { output.append(it) },
		)
	}

	private fun handChoice(min: Int = 0, max: Int = Int.MAX_VALUE, purpose: Purpose = Purpose.DISCARD) =
		CardChoice("Choose", purpose, alice.hand.toList(), min, minOf(max, alice.hand.size))

	private fun choose(console: ConsoleDecider, choice: CardChoice): List<Card> =
		runBlocking { console.chooseCards(game, alice, choice).chosen() }

	private fun List<Card>.names() = map { it.def.name }

	@Test
	fun `with Events, the buy question lists the cards, then the Events, and takes one of either`() {
		val events = scriptedGame(kingdom = listOf(Smithy, Village), events = listOf(Alms, Expedition))
		val bob = events.players[1]
		val cards = events.supply.topCards.filter { it.def == Smithy || it.def == Copper }
		val choice = BuyChoice("Buy a card (you have \$4)", cards, listOf(Alms, Expedition))
		val console = console("expedition", "smithy", "", "smithy alms")
		assertEquals(Purchase.OfEvent(Expedition), runBlocking { console.chooseBuy(events, bob, choice).chosen() })
		assertContains(output, "(pick a card or an Event, or Enter for none)")
		assertContains(output, Regex("""\d\) Expedition +\$3 {2}\(Event\)"""))
		assertEquals(Purchase.OfCard(cards.first { it.def == Smithy }), runBlocking { console.chooseBuy(events, bob, choice).chosen() })
		assertEquals(null, runBlocking { console.chooseBuy(events, bob, choice).chosen() })
		assertFailsWith<AssertionError> { runBlocking { console.chooseBuy(events, bob, choice) } } // one at a time: asked again, with no input left
		assertContains(output, "Buy one at a time")
	}

	@Test
	fun `the Supply and the cards listings end with the Events`() {
		val events = scriptedGame(kingdom = listOf(Smithy), events = listOf(TravellingFair))
		runBlocking { console("supply", "cards", "1").chooseOption(events, events.players[0], OptionChoice("Go on?", listOf(Option("Yes", true)))) }
		assertContains(output, Regex("""Travelling Fair +\$2 {2}\(Event\)"""))
		assertContains(output, "Travelling Fair (\$2, Event): +2 Buys.")
	}

	@Test
	fun `cards from two zones are listed by zone, and a name in both needs the number`() {
		game.put(alice.discard, Estate, Copper)
		game.put(alice.hand, Estate)
		val choice = CardChoice("Trash a card", Purpose.TRASH, alice.discard.toList() + alice.hand.toList(), 0, 1)
		val chosen = choose(console("estate", "3"), choice)
		assertEquals(listOf(alice.hand.single()), chosen)
		assertContains(output, "1) Copper (your discard pile)")
		assertContains(output, "2) Estate (your discard pile)")
		assertContains(output, "3) Estate (your hand)")
		assertContains(output, "could be Estate (your discard pile) or Estate (your hand)")
	}

	@Test
	fun `numbers pick options, sorted Actions first`() {
		game.put(alice.hand, Copper, Estate, Smithy)
		val chosen = choose(console("1 3"), handChoice())
		assertEquals(listOf("Smithy", "Estate"), chosen.names())
		assertContains(output, "1) Smithy")
	}

	@Test
	fun `names and prefixes pick options, and repeating one takes another copy`() {
		game.put(alice.hand, Copper, Copper, Copper, Estate)
		val chosen = choose(console("cop, COPPER e"), handChoice())
		assertEquals(listOf("Copper", "Copper", "Estate"), chosen.names())
		assertContains(output, "Copper x3")
	}

	@Test
	fun `a choice of differently named cards refuses a second copy, and 'all' while there's one`() {
		game.put(alice.inPlay, Gold, Gold, Village)
		val choice = CardChoice("Choose up to 2 differently named cards", Purpose.GAIN, alice.inPlay.toList(), 0, 2, rule = CardRule.DifferentNames)
		val chosen = choose(console("gold gold", "all", "village gold"), choice)
		assertEquals(listOf("Village", "Gold"), chosen.names())
		assertContains(output, "Gold is chosen twice, but the cards must have different names.")
		assertContains(output, "You can't choose them all.")
	}

	@Test
	fun `details says what each card does, in a column after the names, until turned off`() {
		game.put(alice.hand, Copper, Copper, Smithy)
		val console = console("details", "1", "details", "1")
		choose(console, handChoice())
		// The list is shown again after the command, now with each card's text after the longest option.
		assertContains(output, "  1) Smithy      (\$4, Action): +3 Cards.\n  2) Copper x2   (\$0, Treasure): \$1.\n")
		output.clear()
		choose(console, handChoice()) // asked with details on; 'details' turns them off, and it's asked again
		assertFalse("+3 Cards" in output.toString().substringAfter("Details off."), "turned off again")
	}

	@Test
	fun `in a Supply list the details come after the counts, lined up whatever the symbols and colors`() {
		val console = ConsoleDecider(
			readLine = ArrayDeque(listOf("details", "")).let { lines -> { lines.removeFirstOrNull() } },
			write = { output.append(it) },
			symbols = Symbols.EMOJI,
			colors = NameColors.ON,
		)
		val supply = game.supply.topCards.filter { it.def == Smithy || it.def == Copper || it.def == Province }
		runBlocking { console.chooseCards(game, alice, CardChoice("Gain a card", Purpose.GAIN, supply, 0, 1)) }
		// Where each line's details start, as the screen shows it: without the color codes, whose
		// length differs by card. The coin emoji is two chars and two columns wide, so `length` is the width.
		val starts = output.lines().filter { "): " in it && "left)" in it }.map { line ->
			line.replace(Regex("\u001B\\[[0-9;]*m"), "").substringBefore("   (").length
		}
		assertEquals(3, starts.size, output.toString())
		assertEquals(1, starts.distinct().size, "the details line up:\n$output")
	}

	@Test
	fun `status lists the mats cards keep, and only their owner sees a face-down one`() {
		val bob = game.players[1]
		game.put(alice.extensions.getOrPut { Island.Mat(alice.id) }.cards, Island, Estate)
		game.put(bob.extensions.getOrPut { NativeVillage.Mat(bob.id) }.cards, Gold, Silver)
		game.put(alice.hand, Copper)
		choose(console("status", ""), handChoice())
		assertContains(output, "Your Island mat: Island, Estate")
		assertContains(output, "Bob's Native Village mat: 2 card(s)")
	}

	@Test
	fun `all and Enter`() {
		game.put(alice.hand, Copper, Estate)
		assertEquals(2, choose(console("all"), handChoice()).size)
		assertEquals(0, choose(console(""), handChoice()).size)
	}

	@Test
	fun `Enter plays every Treasure`() {
		game.put(alice.hand, Copper, Silver, Gold)
		assertEquals(3, choose(console(""), handChoice(purpose = Purpose.PLAY)).size)
	}

	@Test
	fun `Enter leaves Spoils in hand, but naming it plays it`() {
		game.put(alice.hand, Copper, Silver, Spoils)
		val enter = choose(console(""), handChoice(purpose = Purpose.PLAY))
		assertEquals(listOf("Copper", "Silver"), enter.map { it.def.name })
		assertContains(output, "(Enter = all but Spoils, pick some, or 'done' to stop)")
		assertEquals(listOf("Spoils"), choose(console("spoils"), handChoice(purpose = Purpose.PLAY)).map { it.def.name })
		assertEquals(3, choose(console("all"), handChoice(purpose = Purpose.PLAY)).size) // asking for all is explicit
	}

	@Test
	fun `with only Spoils left, Enter plays nothing`() {
		game.put(alice.hand, Spoils)
		assertEquals(0, choose(console(""), handChoice(purpose = Purpose.PLAY)).size)
		assertContains(output, "(pick Spoils to play it, or Enter to keep it)")
	}

	@Test
	fun `an optional choice can be declined even though it has a minimum, and is always asked`() {
		game.put(alice.hand, Copper, Estate)
		val optionalTwo = CardChoice("Discard 2", Purpose.DISCARD, alice.hand.toList(), 2, 2, optional = true)
		assertEquals(0, choose(console(""), optionalTwo).size)
		assertContains(output, "(pick 2, or Enter for none)")
		assertEquals(2, choose(console("1 2"), optionalTwo).size)
		choose(console("1", ""), optionalTwo) // one card is refused with a hint, then Enter declines
		assertContains(output, "Choose exactly 2. Or Enter for none.")
	}

	@Test
	fun `bad answers are explained and asked again`() {
		game.put(alice.hand, Copper, Estate, Silver)
		val chosen = choose(console("9", "e e", "x", "", "s"), handChoice(min = 1, max = 1))
		assertEquals(listOf("Silver"), chosen.names())
		assertContains(output, "Pick a number from 1 to 3")
		assertContains(output, "There is only 1 Estate")
		assertContains(output, "Nothing here matches \"x\"")
		assertContains(output, "Choose exactly 1")
	}

	@Test
	fun `an ambiguous start of a name is refused`() {
		game.put(alice.hand, Silver, Smithy)
		val chosen = choose(console("s", "smi"), handChoice())
		assertEquals(listOf("Smithy"), chosen.names())
		assertContains(output, "\"s\" could be Smithy or Silver")
	}

	@Test
	fun `choices with only one possible answer aren't asked`() {
		game.put(alice.hand, Copper, Copper, Estate)
		assertEquals(3, choose(console(), handChoice(min = 3, max = 3)).size)
		assertEquals(listOf("Copper"), choose(console(), CardChoice("Trash", Purpose.TRASH, alice.hand.filter { it.def == Copper }, 1, 1)).names())
	}

	@Test
	fun `commands show information and then ask again`() {
		game.put(alice.hand, Copper)
		choose(console("cards", "supply", "status", "help", "1"), handChoice())
		assertContains(output, "Smithy (\$4, Action): +3 Cards.")
		assertContains(output, "${"Province".padEnd(NAME_WIDTH)} \$8  8 left")
		assertContains(output, "Score: You 0, Bob 0")
		assertContains(output, "unambiguous start")
	}

	@Test
	fun `cards still lists the cards of a pile that has run out`() {
		val game = scriptedGame(kingdom = listOf(Smithy, Joust))
		for (pile in listOf(game.supply.pileNamed(Smithy.name)!!, game.pile(Joust.Rewards)!!))
			while (!pile.isEmpty()) game.trash(pile.top!!)
		runBlocking { console("cards", "1").chooseOption(game, game.players[0], OptionChoice("Reveal Moat?", listOf(Option("Yes", true)))) }
		assertContains(output, "Smithy (")
		for (reward in REWARDS) assertContains(output, "${reward.name} (")
	}

	@Test
	fun `with colors on, the cards command colors each name`() {
		val console = ConsoleDecider(
			readLine = ArrayDeque(listOf("cards", "1")).let { lines -> { lines.removeFirstOrNull() } },
			write = { output.append(it) },
			colors = NameColors.ON,
		)
		runBlocking { console.chooseOption(game, game.players[0], OptionChoice("Reveal Moat?", listOf(Option("Yes", true)))) }
		assertContains(output, "  ${NameKind.ACTION.escape}Smithy\u001B[0m (")
		assertContains(output, "  ${NameKind.TREASURE.escape}Copper\u001B[0m (")
	}

	@Test
	fun `with colors on, a used-up pile outside the Supply keeps its color`() {
		val game = scriptedGame(kingdom = listOf(BanditCamp))
		val console = ConsoleDecider(
			readLine = ArrayDeque(listOf("supply", "1")).let { lines -> { lines.removeFirstOrNull() } },
			write = { output.append(it) },
			colors = NameColors.ON,
		)
		val spoils = game.pile(Spoils.Pile)!!
		while (!spoils.isEmpty()) game.trash(spoils.top!!)
		runBlocking { console.chooseOption(game, game.players[0], OptionChoice("Reveal Moat?", listOf(Option("Yes", true)))) }
		assertContains(output, "${NameKind.TREASURE.escape}${"Spoils".padEnd(NAME_WIDTH)}\u001B[0m")
	}

	@Test
	fun `with colors on, an empty Supply pile keeps its color`() {
		val game = scriptedGame(kingdom = listOf(Smithy), extraPiles = mapOf())
		val console = ConsoleDecider(
			readLine = ArrayDeque(listOf("supply", "1")).let { lines -> { lines.removeFirstOrNull() } },
			write = { output.append(it) },
			colors = NameColors.ON,
		)
		val smithies = game.supply.pileNamed(Smithy.name)!!
		while (!smithies.isEmpty()) game.trash(smithies.top!!)
		runBlocking { console.chooseOption(game, game.players[0], OptionChoice("Reveal Moat?", listOf(Option("Yes", true)))) }
		assertContains(output, "${NameKind.ACTION.escape}${"Smithy".padEnd(NAME_WIDTH)}\u001B[0m (empty)")
	}

	@Test
	fun `the Supply listing marks each extra pile with what it was chosen for`() {
		val game = scriptedGame(kingdom = listOf(Ferryman), extraPiles = mapOf(Ferryman.FerrymanPile to YoungWitch, YoungWitch.Bane to Moat))
		runBlocking { console("supply", "1").chooseOption(game, game.players[0], OptionChoice("Reveal Moat?", listOf(Option("Yes", true)))) }
		assertContains(output, Regex("""Moat .* left  \(Bane\)"""))
		assertContains(output, Regex("""Young Witch .* left  \(Ferryman's pile, not in the Supply\)"""))
	}

	@Test
	fun `the Supply listing names the Ruins on top, and only that one`() {
		val game = scriptedGame(kingdom = listOf(Marauder))
		val ruins = game.supply.pileNamed("Ruins")!!
		runBlocking { console("supply", "1").chooseOption(game, game.players[0], OptionChoice("Go on?", listOf(Option("Yes", true)))) }
		assertContains(output, "${"Ruins".padEnd(NAME_WIDTH)} \$0  10 left  (${ruins.top!!.def.name} on top)")
	}

	@Test
	fun `status shows the cards being looked at or revealed, and only how many of another's looked at`() {
		// Catacombs: Alice is asked what to do with the cards she's looking at.
		val bob = game.players[1]
		game.put(alice.deck, Gold, Gold)
		game.put(bob.deck, Silver, Estate) // Estate on top
		PlayerScope(game, alice).lookAtFromDeck(2)
		PlayerScope(game, bob).lookAtFromDeck(1)
		PlayerScope(game, bob).revealFromDeck(1)
		val choice = OptionChoice("Choose one", listOf(Option("Put them into your hand", 0), Option("Discard them, +3 Cards", 1)))
		runBlocking { console("status", "1").chooseOption(game, alice, choice) }
		assertContains(output, "Looking at: Gold x2\nLooking at (Bob): 1 card\nRevealed (Bob): Silver\n")
	}

	@Test
	fun `status lists the hand`() {
		game.put(alice.hand, Estate, Copper)
		choose(console("status", "1"), handChoice())
		assertContains(output, "Hand: Copper, Estate")
	}

	@Test
	fun `buying shows costs and pile sizes`() {
		val supplyTops = game.supply.topCards
		choose(console("smithy"), CardChoice("Buy a card", Purpose.BUY, supplyTops, 0, 1))
		assertContains(output, "${"Smithy".padEnd(NAME_WIDTH)} \$4  (10 left)")
	}

	@Test
	fun `quitting, or input running out, ends the game`() {
		game.put(alice.hand, Copper, Estate)
		assertFailsWith<QuitGame> { choose(console("quit"), handChoice()) }
		assertFailsWith<QuitGame> {
			choose(ConsoleDecider(readLine = { null }, write = { output.append(it) }), handChoice())
		}
	}

	@Test
	fun `yes or no`() = runBlocking {
		val console = console("maybe", "", "Y", "no")
		val yesNo = OptionChoice("Put your deck into your discard pile?", listOf(Option("Yes", true), Option("No", false)))
		assertEquals(0, console.chooseOption(game, alice, yesNo).chosen())
		assertEquals(1, console.chooseOption(game, alice, yesNo).chosen())
		assertContains(output, "Put your deck into your discard pile? (y/n)")
		assertContains(output, "Type y or n.", message = "for \"maybe\", and for Enter, which has no answer here")
	}

	@Test
	fun `Enter answers no to trashing and yes to playing, and nothing else`() = runBlocking {
		val card = game.put(alice.hand, Silver).single()
		suspend fun ask(console: ConsoleDecider, purpose: Purpose) =
			console.confirm(game, alice, YesNoChoice("${purpose.name} Silver?", purpose, card)).chosen()

		assertEquals(false, ask(console(""), Purpose.TRASH))
		assertContains(output, "TRASH Silver? (y/N)")
		assertEquals(true, ask(console(""), Purpose.PLAY))
		assertContains(output, "PLAY Silver? (Y/n)")
		assertEquals(true, ask(console("", "y"), Purpose.TOP_DECK), "Enter isn't an answer here")
		assertContains(output, "TOP_DECK Silver? (y/n)")
		assertContains(output, "Type y or n.")
		assertEquals(true, ask(console("y"), Purpose.TRASH), "a default can still be answered either way")
	}

	/** Overpaying with $3 and a Potion to spare, as `chooseOverpayment` would ask it. */
	private val overpay = PaymentChoice("Overpay for Masterpiece?", most = Cost(3, 1))

	@Test
	fun `an amount of $ is typed as it's written, with or without the $`() = runBlocking {
		val console = console("2", "\$3", "1p", "P", "")
		assertEquals(Cost(2), console.choosePayment(game, alice, overpay).chosen())
		assertEquals(Cost(3), console.choosePayment(game, alice, overpay).chosen())
		assertEquals(Cost(1, 1), console.choosePayment(game, alice, overpay).chosen())
		assertEquals(Cost(0, 1), console.choosePayment(game, alice, overpay).chosen())
		assertEquals(Cost.ZERO, console.choosePayment(game, alice, overpay).chosen(), "Enter is none")
	}

	@Test
	fun `an amount of $ beyond the most, in $ or Potions, is refused, and asked again`() = runBlocking {
		val console = console("4", "PP", "x", "3P")
		assertEquals(Cost(3, 1), console.choosePayment(game, alice, overpay).chosen())
	}

	@Test
	fun `a number out of range is refused, and asked again`() = runBlocking {
		val coffers = AmountChoice("Spend how many Coffers?", 0..2)
		assertEquals(1, console("5", "1").chooseAmount(game, alice, coffers).chosen())
		assertEquals(0, console("").chooseAmount(game, alice, coffers).chosen(), "Enter is the least")
	}

	@Test
	fun `a bid can be passed, by name or with Enter, but only where passing is allowed`() = runBlocking {
		val bid = AmountChoice("Bid Debt?", 0..40, canPass = true)
		assertEquals(null, console("pass").chooseAmount(game, alice, bid).chosen())
		assertEquals(null, console("").chooseAmount(game, alice, bid).chosen())
		assertEquals(0, console("0").chooseAmount(game, alice, bid).chosen(), "bidding 0 isn't passing")
		assertEquals(2, console("pass", "2").chooseAmount(game, alice, AmountChoice("Pay off how much Debt?", 0..3)).chosen())
	}

	@Test
	fun `several options chosen at once`() = runBlocking {
		val console = console("1 1", "2", "4, 1")
		val pawn = OptionChoice("Choose two", Pawn.Choice.entries.map { Option(it.toString(), it) })
		assertEquals(listOf(3, 0), console.chooseOptions(game, alice, pawn, 2).chosen())
		assertContains(output, "Choose two (pick 2, e.g. \"1 2\")")
		assertContains(output, "The choices must be different.")
		assertContains(output, "Choose exactly 2.")
	}

	@Test
	fun `ordering cards, top first`() = runBlocking {
		val cards = game.put(alice.hand, Copper, Silver, Gold)
		val console = console("3 1", "")
		assertEquals(listOf("Gold", "Copper", "Silver"), console.orderCards(game, alice, "Put them back", cards).chosen().names())
		assertEquals(cards, console.orderCards(game, alice, "Put them back", cards).chosen())
	}

	@Test
	fun `events since the last question are shown first, as this player sees them`() {
		game.put(alice.deck, Smithy)
		game.draw(alice)
		game.put(alice.hand, Copper, Estate)
		game.gain(game.players[1], Silver)
		choose(console(""), handChoice())
		assertTrue("Bob gains Silver" in output, output.toString())
		assertTrue("Smithy" !in output.toString().substringBefore("Hand:"), "Draws are private:\n$output")
	}

	@Test
	fun `naming a card takes any card's name, or the start of one of the suggested ones`() = runBlocking {
		val console = console("", "s", "smi", "throne room")
		val choice = NameChoice("Name a card", NameFor.GUESS, alice, listOf(Smithy, Silver, Village))
		assertEquals(Smithy, console.nameCard(game, alice, choice).chosen(), "\"s\" fits Smithy and Silver, so it's asked again")
		assertEquals(ThroneRoom, console.nameCard(game, alice, choice).chosen(), "not suggested, but any card can be named")
		assertContains(output, "Type a card's name.")
		assertContains(output, "\"s\" could be")
	}

	@Test
	fun `cards' data in extensions shows in the Supply listing and the status`() = runBlocking {
		game.supply.pileNamed(Smithy.name)!!.extensions.getOrPut(Embargo::Tokens).count = 2
		alice.extensions.getOrPut(PirateShip::Mat).tokens = 1
		game.players[1].extensions.getOrPut(PirateShip::Mat).tokens // asked for, but 0: nothing shown
		val console = console("supply", "status", "y")
		console.chooseOption(game, alice, OptionChoice("Reveal Moat?", listOf(Option("Yes", true), Option("No", false)))).chosen()
		assertContains(output, "(2 Embargo tokens)")
		assertContains(output, "Your Pirate Ship mat: 1 Coin token(s)")
		assertTrue("Bob's Pirate Ship mat" !in output, output.toString())
	}

	@Test
	fun `'coffers N' at any question spends Coffers on your own turn, and the status shows them`() = runBlocking {
		game.beginTurn(alice)
		PlayerScope(game, alice).plusCoffers(3)
		game.put(alice.hand, Copper)
		assertEquals(Answer.SpendCoffers(2), console("coffers 2").chooseCards(game, alice, handChoice()))
		assertContains(output, "Coffers 3")
		assertEquals(Answer.SpendCoffers(1), console("coffers").chooseOption(game, alice, OptionChoice("Reveal Moat?", listOf(Option("Yes", true), Option("No", false)))), "alone: one")
		assertEquals(Answer.SpendCoffers(3), console("coffers 2 3", "coffers 3").chooseOption(game, alice, OptionChoice("Reveal Moat?", listOf(Option("Yes", true), Option("No", false)))))
		assertContains(output, "like 'coffers 2' (you can spend 3)", message = "two numbers: it asks again")
	}

	@Test
	fun `spending Coffers is refused when not your turn, or more than you have`() = runBlocking {
		PlayerScope(game, alice).plusCoffers(2)
		game.put(alice.hand, Copper)
		assertEquals(listOf("Copper"), choose(console("coffers 1", "1"), handChoice()).names(), "no turn has begun")
		assertContains(output, "You can only spend Coffers on your own turn.")
		game.beginTurn(alice)
		assertEquals(Answer.SpendCoffers(2), console("coffers 3", "coffers 2").chooseCards(game, alice, handChoice()))
		assertContains(output, "You have only 2 Coffers.")
	}
}
