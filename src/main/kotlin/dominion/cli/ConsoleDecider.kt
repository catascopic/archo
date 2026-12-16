package dominion.cli

import dominion.cards.Colony
import dominion.cards.EVERY_CARD
import dominion.cards.Province
import dominion.cards.Spoils
import dominion.game.AmountChoice
import dominion.game.BuyChoice
import dominion.game.Event
import dominion.game.PaymentChoice
import dominion.game.Purchase
import dominion.game.Answer
import dominion.game.Bonus
import dominion.game.Card
import dominion.game.CardChoice
import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Decider
import dominion.game.FaceDownMat
import dominion.game.FaceDownZone
import dominion.game.FaceUpZone
import dominion.game.Game
import dominion.game.LookingAtZone
import dominion.game.NameChoice
import dominion.game.OptionChoice
import dominion.game.Player
import dominion.game.PlayerMat
import dominion.game.Purpose
import dominion.game.Sight
import dominion.game.SupplyPile
import dominion.game.YesNoChoice
import dominion.game.Zone
import dominion.game.Cost
import dominion.game.describe
import dominion.game.oneOfEachName

internal const val NAME_WIDTH = 18

/**
 * Treasures that Enter doesn't play when you're playing Treasures, because playing them uses them up
 * (Spoils goes back to its pile), so whether to is a real choice. Name one to play it. A set of
 * names, kept here rather than on the cards: it's how this console answers, not a rule of the game.
 * The Python client has the same list.
 */
internal val KEPT_BY_ENTER: Set<CardDef> = setOf(Spoils)

/** The code that colors text in a terminal ([NameColors]), which takes up no room on the screen. */
private val COLOR_CODE = Regex("""\u001B\[[0-9;]*m""")

/** Thrown when the person at the console types `quit`, or their input ends. */
class QuitGame : Exception("The player left the game")

/**
 * A [Decider] for a person at a terminal.
 *
 * Before each question it prints what has happened since the last one, as this player is allowed
 * to see it, then reads answers from [readLine] until it gets a legal one. Input and output are
 * parameters so tests can script a session; by default they're the console. Amounts of $ and
 * Potions are printed in [symbols], and the names of cards in lists (hand, Supply, options) in [colors].
 */
class ConsoleDecider(
	private val readLine: () -> String? = ::readlnOrNull,
	private val write: (String) -> Unit = { print(it); System.out.flush() },
	private val symbols: Symbols = Symbols.PLAIN,
	private val colors: NameColors = NameColors.OFF,
) : Decider {

	private var formatter: EventFormatter? = null
	private var eventsShown = 0

	/** Whether a question that lists cards says what each one does (the `details` command). */
	private var details = false

	/** Bad input: the message is shown and the question asked again. */
	private class BadInput(message: String) : Exception(message)

	/** `Nothing` is the type of an expression that never finishes normally, like a `throw`. */
	private fun bad(message: String): Nothing = throw BadInput(message)

	private fun line(text: String = "") = write(symbols.render(text) + "\n")

	/** [grouped] with this console's colors. */
	private fun listed(game: Game, cards: Iterable<Card>) = grouped(game, cards, colors)

	/** Prints the events that happened since the last call. Main calls it once more at the end of the game. */
	fun catchUp(game: Game, player: Player) {
		val log = formatter ?: EventFormatter(game, viewer = player.id).also { formatter = it }
		val newLines = buildList {
			while (eventsShown < game.log.size) log.describe(game.log[eventsShown++])?.let(::add)
		}
		collapseRepeats(joinBonuses(newLines)).forEach(::line)
	}

	// ---- The three kinds of question ----

	override suspend fun chooseCards(game: Game, player: Player, choice: CardChoice): Answer<List<Card>> {
		catchUp(game, player)
		val fromSupply = choice.options.all { game.zoneOf(it) is SupplyPile }
		// Cards from more than one zone (Hermit's "from your discard pile or hand") are told apart
		// by zone too, so you can say which copy you mean.
		val zones = choice.options.map { game.zoneOf(it) }.distinct()
		val byZone = !fromSupply && zones.size > 1
		// One numbered line per distinct card. Supply piles stay in Supply order; other cards are
		// sorted, zone by zone in the order the options came in.
		val groups = choice.options.groupBy { it.def to if (byZone) game.zoneOf(it) else null }.values.toList()
			.let { groups ->
				if (fromSupply) groups
				else groups.sortedWith(compareBy<List<Card>> { zones.indexOf(game.zoneOf(it.first())) }.thenBy(displayOrder(game)) { it.first().def })
			}
		val names = groups.map { it.first().def.name }
		val labels = groups.map { copies -> copies.first().def.name + if (byZone) zoneNote(game, player, copies.first()) else "" }

		forcedAnswer(choice, groups)?.let { forced ->
			line("${choice.prompt}: ${forced.joinToString { it.def.name }}")
			return Answer.Chosen(forced)
		}

		val playAllByDefault = choice.purpose == Purpose.PLAY && choice.min == 0 && choice.options.all { game.isType(it, CardType.TREASURE) }
		return ask(game, player, render = {
			line()
			showStatus(game, player)
			line("${choice.prompt} ${rangeHint(choice, playAllByDefault)}")
			showCardList(game, groups.map { describeOption(game, player, it, fromSupply, byZone) }, groups.map { aboutCard(game, it.first().def) })
		}) { text -> parseCards(text, groups, names, labels, choice, playAllByDefault) }
	}

	/**
	 * The Buy phase in a game with Events: one list, the Supply's cards and then the Events, and
	 * one of them is chosen by number or name, as cards are, or Enter to stop buying.
	 */
	override suspend fun chooseBuy(game: Game, player: Player, choice: BuyChoice): Answer<Purchase?> {
		catchUp(game, player)
		val names = choice.cards.map { it.def.name } + choice.events.map { it.name }
		val labels = choice.cards.map { describeOption(game, player, listOf(it), fromSupply = true, byZone = false) } +
			choice.events.map { "${colors.paint(it, it.name.padEnd(NAME_WIDTH))} ${it.cost}  (Event)" }
		val abouts = choice.cards.map { aboutCard(game, it.def) } + choice.events.map(::aboutEvent)
		return ask(game, player, render = {
			line()
			showStatus(game, player)
			line("${choice.prompt} (pick a card or an Event, or Enter for none)")
			showCardList(game, labels, abouts)
		}) { text ->
			val words = tokens(text)
			when {
				words.isEmpty() -> null
				words.size > 1 -> bad("Buy one at a time: you'll be asked again while you have Buys.")
				else -> {
					val index = pickIndex(words.single(), names)
					if (index < choice.cards.size) Purchase.OfCard(choice.cards[index]) else Purchase.OfEvent(choice.events[index - choice.cards.size])
				}
			}
		}
	}

	override suspend fun chooseOption(game: Game, player: Player, choice: OptionChoice): Answer<Int> {
		catchUp(game, player)
		val options = choice.labels
		// A plain yes or no that isn't about doing something to a card (Chancellor's): no default.
		if (options == listOf("Yes", "No")) {
			return when (val answer = askYesNo(game, player, choice.prompt, default = null)) {
				is Answer.Chosen -> Answer.Chosen(if (answer.value) 0 else 1)
				is Answer.Instead -> answer
			}
		}
		return ask(game, player, render = {
			line()
			line(choice.prompt)
			options.forEachIndexed { i, option -> line("  ${i + 1}) $option") }
		}) { text -> pickIndex(text, options) }
	}

	/**
	 * "Trash Mining Village?": a yes/no question about doing [YesNoChoice.purpose] to a card. Enter
	 * answers it where a slip costs little: no to trashing (Mining Village, Loan, Watchtower), yes
	 * to playing (Vassal, Sailor). The rest (setting aside, putting onto the deck) are judgment
	 * calls, so they need y or n.
	 */
	override suspend fun confirm(game: Game, player: Player, choice: YesNoChoice): Answer<Boolean> {
		catchUp(game, player)
		val default = when (choice.purpose) {
			Purpose.TRASH -> false
			Purpose.PLAY -> true
			else -> null
		}
		return askYesNo(game, player, choice.prompt, default)
	}

	/**
	 * Asks [prompt] for y or n. With a [default], Enter answers it, and the prompt says which in
	 * the usual way, the capital letter being Enter's answer: `(y/N)`, `(Y/n)`; without one, `(y/n)`.
	 */
	private fun askYesNo(game: Game, player: Player, prompt: String, default: Boolean?): Answer<Boolean> {
		val hint = when (default) {
			true -> "Y/n"
			false -> "y/N"
			null -> "y/n"
		}
		return ask(game, player, render = {
			line()
			line("$prompt ($hint)")
		}) { text ->
			when (text.lowercase()) {
				"y", "yes" -> true
				"n", "no" -> false
				"" -> default ?: bad("Type y or n.")
				else -> bad("Type y or n.")
			}
		}
	}

	/** Reads the number typed, or "pass" where passing is allowed. Enter is the least, or passing. */
	override suspend fun chooseAmount(game: Game, player: Player, choice: AmountChoice): Answer<Int?> {
		catchUp(game, player)
		val range = "${choice.range.first} to ${choice.range.last}" + if (choice.canPass) ", or pass" else ""
		val enter = if (choice.canPass) "pass" else "${choice.range.first}"
		return ask(game, player, render = {
			line()
			line("${choice.prompt} ($range; Enter: $enter)")
		}) { text ->
			when {
				text.isEmpty() -> if (choice.canPass) null else choice.range.first
				choice.canPass && text.equals("pass", ignoreCase = true) -> null
				else -> text.toIntOrNull()?.takeIf { it in choice.range } ?: bad("Type a number from $range.")
			}
		}
	}

	/**
	 * Reads the amount typed, as it's written: "2" or "$2", "1P" or "$1P", "P" for a Potion alone.
	 * Enter is none. No list of every amount: with Potions it would be long, and "2" meaning the
	 * second one would be a trap.
	 */
	override suspend fun choosePayment(game: Game, player: Player, choice: PaymentChoice): Answer<Cost> {
		catchUp(game, player)
		val range = "\$0 to ${choice.most}"
		return ask(game, player, render = {
			line()
			line("${choice.prompt} ($range; Enter: \$0)")
		}) { text ->
			if (text.isEmpty()) return@ask Cost.ZERO
			parsePayment(text)?.takeIf(choice::allows) ?: bad("Type an amount from $range.")
		}
	}

	/**
	 * An amount as it's written, "$2", "1P", "P", with or without the "$", or null if it isn't one.
	 * `Regex.matchEntire` matches the whole text, as Java's `Matcher.matches` does; `destructured`
	 * takes its groups apart, like unpacking a tuple in Python.
	 */
	private fun parsePayment(text: String): Cost? {
		val match = Regex("""\$?(\d*)(P*)""").matchEntire(text.uppercase().replace(" ", "")) ?: return null
		val (coins, potions) = match.destructured
		if (coins.isEmpty() && potions.isEmpty()) return null
		return Cost(coins.ifEmpty { "0" }.toIntOrNull() ?: return null, potions.length)
	}

	override suspend fun chooseOptions(game: Game, player: Player, choice: OptionChoice, count: Int): Answer<List<Int>> {
		catchUp(game, player)
		val prompt = choice.prompt
		val options = choice.labels
		return ask(game, player, render = {
			line()
			line("$prompt (pick $count, e.g. \"${(1..count).joinToString(" ")}\")")
			options.forEachIndexed { i, option -> line("  ${i + 1}) $option") }
		}) { text ->
			val picked = tokens(text).map { token ->
				val n = token.toIntOrNull() ?: bad("Use the numbers, e.g. \"${(1..count).joinToString(" ")}\".")
				if (n !in 1..options.size) bad("Pick numbers from 1 to ${options.size}.")
				n - 1
			}
			if (picked.toSet().size != picked.size) bad("The choices must be different.")
			if (picked.size != count) bad("Choose exactly $count.")
			picked
		}
	}

	/**
	 * Takes any card's name, typed: the full name, or the start of one (case and spaces don't
	 * matter). A start that fits several cards is taken if it fits only one of the suggested ones.
	 */
	override suspend fun nameCard(game: Game, player: Player, choice: NameChoice): Answer<CardDef> {
		catchUp(game, player)
		val known = (choice.suggestions + EVERY_CARD).distinct()
		return ask(game, player, render = {
			line()
			line("${choice.prompt} (type any card's name; 'supply' shows the Supply)")
		}) { text ->
			val key = squash(text)
			if (key.isEmpty()) bad("Type a card's name.")
			known.firstOrNull { squash(it.name) == key }
				?: choice.suggestions.filter { squash(it.name).startsWith(key) }.singleOrNull()
				?: known.filter { squash(it.name).startsWith(key) }.let { matches ->
					when (matches.size) {
						1 -> matches.single()
						0 -> bad("No card called \"$text\".")
						else -> bad("\"$text\" could be ${matches.joinToString(" or ")}.")
					}
				}
		}
	}

	private fun squash(name: String) = name.lowercase().filter { it.isLetter() }

	override suspend fun orderCards(game: Game, player: Player, prompt: String, cards: List<Card>): Answer<List<Card>> {
		catchUp(game, player)
		return ask(game, player, render = {
			line()
			line("$prompt: list the numbers from the top card down (Enter keeps this order)")
			showCardList(game, cards.map { it.def.name }, cards.map { aboutCard(game, it.def) })
		}) { text ->
			val picked = tokens(text).map { token ->
				val n = token.toIntOrNull() ?: bad("Use the numbers, e.g. \"2 1\".")
				if (n !in 1..cards.size) bad("Pick numbers from 1 to ${cards.size}.")
				n - 1
			}
			if (picked.toSet().size != picked.size) bad("Each card can only go in one place.")
			// Any cards left out keep their order, below the ones listed.
			picked.map { cards[it] } + cards.filterIndexed { i, _ -> i !in picked }
		}
	}

	// ---- Asking ----

	/**
	 * Shows a question with [render], then reads lines until [parse] accepts one. Commands like
	 * `help` can be typed at any question; after one, the question is shown again. `coffers`
	 * is answered instead of the question, which the engine then asks again.
	 */
	private fun <T> ask(game: Game, player: Player, render: () -> Unit, parse: (String) -> T): Answer<T> {
		render()
		while (true) {
			write("> ")
			val text = (readLine() ?: throw QuitGame()).trim()
			val words = tokens(text.lowercase())
			when {
				text.lowercase() in setOf("quit", "exit") -> throw QuitGame()
				text.lowercase() in setOf("help", "?") -> showHelp()
				text.lowercase() == "cards" -> showCards(game)
				text.lowercase() == "details" -> {
					details = !details
					line(if (details) "Details on: questions that list cards say what each one does. 'details' again turns them off." else "Details off.")
				}
				text.lowercase() == "supply" -> showSupply(game)
				text.lowercase() == "status" -> showFullStatus(game, player)
				else -> try {
					if (words.firstOrNull() == "coffers") return Answer.SpendCoffers(coffersToSpend(game, player, words.drop(1)))
					return Answer.Chosen(parse(text))
				} catch (e: BadInput) {
					line(e.message ?: "Try again.")
					continue
				}
			}
			render()
		}
	}

	/**
	 * How many Coffers `coffers N` spends, checked here so a mistake is shown rather than failing
	 * the game. `coffers` alone spends one: spending all of them was too easy to do by accident,
	 * and one at a time is easy to repeat.
	 */
	private fun coffersToSpend(game: Game, player: Player, args: List<String>): Int {
		val spendable = game.coffersSpendableBy(player)
		if (player.coffers == 0) bad("You have no Coffers.")
		if (spendable == 0) bad("You can only spend Coffers on your own turn.")
		val count = when (args.size) {
			0 -> 1
			1 -> args[0].toIntOrNull()
			else -> null
		} ?: bad("Type 'coffers' and how many to spend, like 'coffers 2' (you can spend $spendable).")
		if (count < 1) bad("Spend at least 1.")
		if (count > spendable) bad("You have only $spendable Coffers.")
		return count
	}

	/** The answer when there's no real choice: every option is required, or they're all the same card. */
	private fun forcedAnswer(choice: CardChoice, groups: List<List<Card>>): List<Card>? = when {
		choice.optional -> null // declining is a real choice
		choice.min == choice.options.size -> choice.options
		groups.size == 1 && choice.min == choice.max -> choice.options.take(choice.min)
		else -> null
	}

	private fun parseCards(
		text: String,
		groups: List<List<Card>>,
		names: List<String>,
		labels: List<String>,
		choice: CardChoice,
		playAllByDefault: Boolean,
	): List<Card> {
		val words = tokens(text)
		if (words.isEmpty()) return when {
			playAllByDefault -> choice.options.filter { it.def !in KEPT_BY_ENTER } // may be none: that stops
			choice.min == 0 || choice.optional -> emptyList()
			else -> bad(countHint(choice))
		}
		// Playing Treasures asks again after each answer, so Enter can't mean "stop": it means "all".
		if (playAllByDefault && words.singleOrNull()?.lowercase() == "done") return emptyList()
		if (words.singleOrNull()?.lowercase() == "all") {
			if (choice.options.size > choice.max || !choice.keepsRule(choice.options)) bad("You can't choose them all. ${countHint(choice)}")
			return choice.options
		}
		// Each word takes one more copy of the card it names.
		val taken = IntArray(groups.size)
		val chosen = words.map { word ->
			val index = pickIndex(word, names, labels)
			val copies = groups[index]
			if (taken[index] == copies.size) bad("There ${if (copies.size == 1) "is only 1" else "are only ${copies.size}"} ${copies[0].def} to choose.")
			copies[taken[index]++]
		}
		if (chosen.size !in choice.min..choice.max) bad(countHint(choice))
		choice.rule?.problemWith(chosen)?.let { bad(it) }
		return chosen
	}

	/**
	 * Which of [names] [word] means: a number from 1, the full name, or the start of exactly one
	 * name. If it could be several, [labels] tell them apart in the reply ("Estate (your hand)").
	 */
	private fun pickIndex(word: String, names: List<String>, labels: List<String> = names): Int {
		word.toIntOrNull()?.let { n ->
			if (n in 1..names.size) return n - 1
			bad("Pick a number from 1 to ${names.size}.")
		}
		val key = word.lowercase()
		val squashed = names.map { it.lowercase().replace(" ", "") } // so "throne" and "throneroom" both work
		// A full name wins over the start of a longer one, unless two options have it (one per zone).
		val matches = squashed.indices.filter { squashed[it] == key }
			.ifEmpty { squashed.indices.filter { squashed[it].startsWith(key) } }
		return when (matches.size) {
			1 -> matches.single()
			0 -> bad("Nothing here matches \"$word\". Type a number or a card name, or 'help'.")
			else -> bad("\"$word\" could be ${matches.joinToString(" or ") { labels[it] }}.")
		}
	}

	private fun tokens(text: String) = text.split(',', ' ', '\t').filter { it.isNotBlank() }

	// ---- What gets printed ----

	private fun rangeHint(choice: CardChoice, playAllByDefault: Boolean) = when {
		playAllByDefault -> treasureHint(choice.options.map { it.def }.distinct())
		choice.min == 0 && choice.max == 1 -> "(pick one, or Enter for none)"
		choice.min == 0 && choice.max >= choice.options.size -> "(pick any number, or Enter for none)"
		choice.min == 0 -> "(pick up to ${choice.max}, or Enter for none)"
		choice.optional && choice.min == choice.max -> "(pick ${choice.min}, or Enter for none)"
		choice.optional -> "(pick ${choice.min} to ${choice.max}, or Enter for none)"
		choice.min == choice.max -> "(pick ${choice.min})"
		else -> "(pick ${choice.min} to ${choice.max})"
	}

	/** What Enter does when playing Treasures, given the kinds of Treasure in [kinds]. */
	private fun treasureHint(kinds: List<CardDef>): String {
		val kept = kinds.filter { it in KEPT_BY_ENTER }.joinToString(" and ") { it.name }
		return when {
			kept.isEmpty() -> "(Enter = all, pick some, or 'done' to stop)"
			kinds.all { it in KEPT_BY_ENTER } -> "(pick $kept to play it, or Enter to keep it)"
			else -> "(Enter = all but $kept, pick some, or 'done' to stop)"
		}
	}

	private fun countHint(choice: CardChoice): String {
		val count = if (choice.min == choice.max) "Choose exactly ${choice.min}." else "Choose between ${choice.min} and ${choice.max}."
		return if (choice.optional) "$count Or Enter for none." else count
	}

	private fun describeOption(game: Game, player: Player, copies: List<Card>, fromSupply: Boolean, byZone: Boolean): String {
		val def = copies.first().def
		if (!fromSupply) {
			return colors.paint(def) + (if (byZone) zoneNote(game, player, copies.first()) else "") + if (copies.size == 1) "" else " x${copies.size}"
		}
		val left = game.zoneOf(copies.first())?.size ?: 0
		return "${colors.paint(def, def.name.padEnd(NAME_WIDTH))} ${costOf(game, def)}  ($left left)"
	}

	/** Where [card] is, for an option that could be in more than one zone: " (your hand)". */
	private fun zoneNote(game: Game, player: Player, card: Card): String =
		game.zoneOf(card)?.let { " (${it.describe(game, player.id)})" } ?: ""

	/** What [def] costs now, Potion included: "$4", "$4P". */
	private fun costOf(game: Game, def: CardDef): String = "${game.costOf(def)}"

	/** Your counters on your own turn, how close the game is to ending, then your hand. */
	private fun showStatus(game: Game, player: Player) {
		val turn = game.currentTurn
		if (turn != null && turn.player == player) {
			val ignored = if (turn.adjustBonus(Bonus.ACTIONS, 1) == 0) " (more +Actions ignored)" else ""
			val coffers = if (player.coffers > 0) " | Coffers ${player.coffers}" else ""
			val debt = if (player.debt > 0) " | Debt ${player.debt}" else ""
			line("Actions ${turn.actions}$ignored | Buys ${turn.buys} | ${Cost(turn.coins, turn.potions)}$coffers$debt    ${endOfGameStatus(game)}")
			if (!player.inPlay.isEmpty()) line("In play: ${listed(game, player.inPlay)}")
		}
		line("Hand: ${listed(game, player.hand).ifEmpty { "(empty)" }}")
		// Face-down mats get their own line in the full status.
		val setAside = game.cardsOf(player).filter { game.zoneOf(it).let { zone -> zone is FaceDownZone && zone !is FaceDownMat } }
		if (setAside.isNotEmpty()) line("Set aside face down: ${listed(game, setAside)}")
		for (mat in matsOf(game, player).filterIsInstance<FaceDownMat>()) line("${mat.name.capitalized()}: ${listed(game, mat)}")
		// Everyone's, since they matter to everyone (Blockade: gaining a copy costs you a Curse).
		for (each in game.players) {
			val faceUp = game.cardsOf(each).filter { game.zoneOf(it) is FaceUpZone }
			if (faceUp.isNotEmpty()) line("${if (each == player) "You have" else "${each.name} has"} set aside: ${listed(game, faceUp)}")
		}
		showMomentary(game, player)
	}

	/**
	 * Everyone's cards out for the moment, while someone decides what to do with them: "Looking
	 * at: Gold, Estate" (Catacombs), "Revealed (Bob): Silver", or how many if [player] can't see them.
	 */
	private fun showMomentary(game: Game, player: Player) {
		val sight = Sight(player.id)
		for (each in game.players) {
			for (zone in momentaryZonesOf(game, each)) {
				val whose = if (each == player) "" else " (${each.name})"
				val shown = if (sight.seesInto(zone)) listed(game, zone) else "${zone.size} card${if (zone.size == 1) "" else "s"}"
				line("${zone.name.capitalized()}$whose: $shown")
			}
		}
	}

	/**
	 * [player]'s mats with cards on them, wherever they're kept (the Tavern mat on the player,
	 * Island's in its extension), found from the cards: by name.
	 */
	private fun matsOf(game: Game, player: Player): List<Zone> =
		game.cardsOf(player).mapNotNull(game::zoneOf).distinct()
			.filter { it is PlayerMat || it is FaceDownMat }
			.sortedBy { it.name }

	/**
	 * [player]'s zones holding cards an effect has out for the moment ([isMomentary]): "looking
	 * at", "revealed", "set aside".
	 */
	private fun momentaryZonesOf(game: Game, player: Player): List<Zone> =
		game.cardsOf(player).mapNotNull(game::zoneOf).distinct().filter { isMomentary(game, it) }.sortedBy { it.name }

	/** "Provinces left: 5 | Colonies left: 7 | Empty piles: 1/3": the ways the game can end. */
	private fun endOfGameStatus(game: Game): String {
		val provinces = game.supply.pileNamed(Province.name)?.size ?: 0
		val colonies = game.supply.pileNamed(Colony.name)?.let { " | Colonies left: ${it.size}" } ?: ""
		return "Provinces left: $provinces$colonies | Empty piles: ${game.supply.emptyPileCount}/${game.emptyPilesToEnd}"
	}

	private fun showFullStatus(game: Game, player: Player) {
		line()
		line("Deck: ${player.deck.size} cards | Discard pile: ${player.discard.size} cards" +
			(player.discard.top?.let { " (${it.def} on top)" } ?: ""))
		line("Score: " + game.players.joinToString { "${if (it == player) "You" else it.name} ${game.score(it)}" })
		line("Hand: ${listed(game, player.hand).ifEmpty { "(empty)" }}")
		showMomentary(game, player)
		line("Your cards: ${listed(game, game.cardsOf(player))}")
		for (each in game.players) {
			val whose = if (each == player) "Your" else "${each.name}'s"
			for (mat in matsOf(game, each)) {
				// Face down: only its owner sees what's there.
				val shown = if (mat is FaceDownMat && each != player) "${mat.size} card(s)" else listed(game, mat)
				line("${mat.describe(game, player.id).capitalized()}: $shown")
			}
			for (text in each.extensions.shown()) line("$whose $text")
			if (each.vpTokens > 0) line("$whose VP tokens: ${each.vpTokens}")
			if (each.coffers > 0) line("$whose Coffers: ${each.coffers}")
			if (each.debt > 0) line("$whose Debt: ${each.debt}")
		}
		val inEffect = inEffect(game, player)
		if (inEffect.isNotEmpty()) {
			line("In effect:")
			for (text in inEffect) line("  $text")
		}
	}

	private fun showSupply(game: Game) {
		line()
		for (pile in game.supply.piles) {
			val top = pile.top
			// A pile of several different cards (Ruins) says which is on top.
			val onTop = listOfNotNull(top?.takeIf { it.def.name != pile.name }?.let { "${it.def.name} on top" })
			val shown = onTop + pile.extensions.shown() + pileTokenNotes(game, pile) + game.extraPileRulesOf(pile).map { it.name } // "Bane"
			val tokens = if (shown.isEmpty()) "" else "  (${shown.joinToString()})"
			line((if (top == null) "  ${colors.paint(pile.types, pile.name.padEnd(NAME_WIDTH))} (empty)" else "  ${colors.paint(top.def, pile.name.padEnd(NAME_WIDTH))} ${costOf(game, top.def)}  ${pile.size} left") + tokens)
		}
		for (text in game.extensions.shown()) line("  $text") // shared mats (Trade Route)
		// A pile of one card shows its cost and count, as above; a pile of several (Rewards), what's in it.
		for (pile in game.pilesOutsideSupply) {
			val kinds = pile.oneOfEachName()
			val contents = if (kinds.size == 1) "${costOf(game, kinds.single().def)}  ${pile.size} left" else listed(game, pile).ifEmpty { "(empty)" }
			val notes = game.extraPileRulesOf(pile).map { it.name } + "not in the Supply" // "Ferryman's pile"
			// A pile of one card is that card's color, even used up; a pile of several (Prizes) has no one color.
			val name = pile.name.padEnd(NAME_WIDTH).let { text -> pile.types?.let { colors.paint(it, text) } ?: text }
			line("  $name $contents  (${notes.joinToString()})")
		}
		for (event in game.events) line("  ${colors.paint(event, event.name.padEnd(NAME_WIDTH))} ${event.cost}  (Event)")
		for (landmark in game.landmarks) {
			val vp = game.vpOn(landmark).takeIf { it > 0 }?.let { "  $it VP" }.orEmpty()
			line("  ${colors.paint(landmark, landmark.name.padEnd(NAME_WIDTH))} (Landmark)$vp")
		}
	}

	private fun showCards(game: Game) {
		line()
		for (def in game.cardsInGame) { // not what's left: an empty pile's card is still in the game
			line("  ${colors.paint(def)} ${aboutCard(game, def)}")
		}
		for (event in game.events) line("  ${colors.paint(event)} ${aboutEvent(event)}")
		for (landmark in game.landmarks) line("  ${colors.paint(landmark)} (Landmark): ${summaryOf(landmark)}")
	}

	/** "($2, Event): +2 Buys. …", what `cards` says of an Event after its name. */
	private fun aboutEvent(event: Event) = "(${event.cost}, Event): ${summaryOf(event)}"

	/** "($4, Action): +3 Cards.", what `cards` says of a card after its name. */
	private fun aboutCard(game: Game, def: CardDef) = "(${costOf(game, def)}, ${game.typesOf(def).joinToString("-")}): ${summaryOf(def)}"

	/**
	 * A numbered list of cards (or Events): each of [labels], and with `details` on, what each one
	 * does from [abouts] at the same place, all lined up in a column after the longest label (in a
	 * Supply list, after the counts).
	 */
	private fun showCardList(game: Game, labels: List<String>, abouts: List<String>) {
		val width = labels.size.toString().length
		val numbered = labels.mapIndexed { i, label -> "  ${"${i + 1})".padStart(width + 1)} $label" }
		val column = numbered.maxOfOrNull(::shownWidth) ?: 0
		numbered.forEachIndexed { i, text ->
			line(if (details) text + " ".repeat(column - shownWidth(text) + 3) + abouts[i] else text)
		}
	}

	/**
	 * How many columns [text] takes once printed: its amounts in this console's symbols, without
	 * the codes that color it, and an emoji (a code point beyond the first 65,536) two columns wide.
	 * `codePoints()` goes by characters as Unicode counts them, where `length` would count an emoji
	 * as two Java chars.
	 */
	private fun shownWidth(text: String): Int =
		symbols.render(text).replace(COLOR_CODE, "").codePoints().toArray()
			.sumOf { if (Character.isSupplementaryCodePoint(it)) 2 else 1 }

	private fun showHelp() {
		line()
		line("Answer with option numbers or card names: any unambiguous start works (\"sil\" for Silver).")
		line("Separate several with spaces or commas. Repeat one to take more copies: \"copper copper\" or \"1 1\".")
		line("  all      choose every option")
		line("  Enter    choose nothing (when playing Treasures: play them all, but not Spoils); at (y/N) or (Y/n), the capital one")
		line("  done     when playing Treasures: stop, keeping the rest in hand")
		line("  cards    what each card in this game does")
		line("  details  turn on or off saying what each card does whenever you're asked to pick cards")
		line("  supply   how many of each card are left")
		line("  status   your hand, deck, discard pile, cards and the score")
		line("  coffers  on your turn, at any question: spend Coffers for +\$1 each (\"coffers 2\"; alone, 1)")
		line("  quit     leave the game")
	}
}

/**
 * Whether [zone] holds cards an effect has taken out of a player's usual zones for a moment,
 * while it decides what to do with them: cards being looked at, revealed, or set aside (Library).
 * Not a mat, nor cards set aside for longer (Haven, Blockade), which are zones of their own kinds.
 */
internal fun isMomentary(game: Game, zone: Zone): Boolean {
	val owner = zone.owner?.let(game::player) ?: return false
	// `::class` is the zone's own class, which for a plain Zone is exactly Zone, not a subclass.
	return zone is LookingAtZone || zone::class == Zone::class && zone !== owner.hand && zone !== owner.discard
}
