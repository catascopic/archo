package dominion.cli

import dominion.card.CardType
import dominion.cards.Province
import dominion.game.Bonus
import dominion.game.CardChoice
import dominion.game.CardInstance
import dominion.game.Decider
import dominion.game.FaceDownMat
import dominion.game.FaceDownZone
import dominion.game.FaceUpZone
import dominion.game.Game
import dominion.game.OptionChoice
import dominion.game.PlayerState
import dominion.game.Purpose
import dominion.game.SupplyPile

/** Thrown when the person at the console types `quit`, or their input ends. */
class QuitGame : Exception("The player left the game")

/**
 * A [Decider] for a person at a terminal.
 *
 * Before each question it prints what has happened since the last one, as this player is allowed
 * to see it, then reads answers from [readLine] until it gets a legal one. Input and output are
 * parameters so tests can script a session; by default they're the console.
 */
class ConsoleDecider(
    private val readLine: () -> String? = ::readlnOrNull,
    private val write: (String) -> Unit = { print(it); System.out.flush() },
) : Decider {

    private var formatter: EventFormatter? = null
    private var eventsShown = 0

    /** Bad input: the message is shown and the question asked again. */
    private class BadInput(message: String) : Exception(message)

    /** `Nothing` is the type of an expression that never finishes normally, like a `throw`. */
    private fun bad(message: String): Nothing = throw BadInput(message)

    private fun line(text: String = "") = write(text + "\n")

    /** Prints the events that happened since the last call. Main calls it once more at the end of the game. */
    fun catchUp(game: Game, player: PlayerState) {
        val log = formatter ?: EventFormatter(game, viewer = player.id).also { formatter = it }
        val newLines = buildList {
            while (eventsShown < game.events.size) log.describe(game.events[eventsShown++])?.let(::add)
        }
        collapseRepeats(newLines).forEach(::line)
    }

    // ---- The three kinds of question ----

    override suspend fun chooseCards(game: Game, player: PlayerState, choice: CardChoice): List<CardInstance> {
        catchUp(game, player)
        val fromSupply = choice.options.all { game.zoneOf(it) is SupplyPile }
        // One numbered line per distinct card. Supply piles stay in Supply order; other cards are sorted.
        val groups = choice.options.groupBy { it.def }.values.toList()
            .let { if (fromSupply) it else it.sortedWith(compareBy(displayOrder(game)) { group -> group.first().def }) }

        forcedAnswer(choice, groups)?.let { forced ->
            line("${choice.prompt}: ${forced.joinToString { it.def.name }}")
            return forced
        }

        val playAllByDefault = choice.purpose == Purpose.PLAY && choice.min == 0 && choice.options.all { game.isType(it, CardType.TREASURE) }
        return ask(game, player, render = {
            line()
            showStatus(game, player)
            line("${choice.prompt} ${rangeHint(choice, playAllByDefault)}")
            val width = groups.size.toString().length
            groups.forEachIndexed { i, copies ->
                line("  ${"${i + 1})".padStart(width + 1)} ${describeOption(game, copies, fromSupply)}")
            }
        }) { text -> parseCards(text, groups, choice, playAllByDefault) }
    }

    override suspend fun chooseOption(game: Game, player: PlayerState, choice: OptionChoice): Int {
        catchUp(game, player)
        val prompt = choice.prompt
        val options = choice.labels
        val isYesNo = options == listOf("Yes", "No")
        return ask(game, player, render = {
            line()
            if (isYesNo) {
                line("$prompt (y/n)")
            } else {
                line(prompt)
                options.forEachIndexed { i, option -> line("  ${i + 1}) $option") }
            }
        }) { text ->
            val key = text.lowercase()
            when {
                isYesNo && key in setOf("y", "yes") -> 0
                isYesNo && key in setOf("n", "no") -> 1
                else -> pickIndex(text, options)
            }
        }
    }

    override suspend fun chooseOptions(game: Game, player: PlayerState, choice: OptionChoice, count: Int): List<Int> {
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

    override suspend fun orderCards(game: Game, player: PlayerState, prompt: String, cards: List<CardInstance>): List<CardInstance> {
        catchUp(game, player)
        return ask(game, player, render = {
            line()
            line("$prompt: list the numbers from the top card down (Enter keeps this order)")
            cards.forEachIndexed { i, card -> line("  ${i + 1}) ${card.def}") }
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
     * `help` can be typed at any question; after one, the question is shown again.
     */
    private fun <T> ask(game: Game, player: PlayerState, render: () -> Unit, parse: (String) -> T): T {
        render()
        while (true) {
            write("> ")
            val text = (readLine() ?: throw QuitGame()).trim()
            when (text.lowercase()) {
                "quit", "exit" -> throw QuitGame()
                "help", "?" -> showHelp()
                "cards" -> showCards(game)
                "supply" -> showSupply(game)
                "status" -> showFullStatus(game, player)
                else -> try {
                    return parse(text)
                } catch (e: BadInput) {
                    line(e.message ?: "Try again.")
                    continue
                }
            }
            render()
        }
    }

    /** The answer when there's no real choice: every option is required, or they're all the same card. */
    private fun forcedAnswer(choice: CardChoice, groups: List<List<CardInstance>>): List<CardInstance>? = when {
        choice.optional -> null // declining is a real choice
        choice.min == choice.options.size -> choice.options
        groups.size == 1 && choice.min == choice.max -> choice.options.take(choice.min)
        else -> null
    }

    private fun parseCards(
        text: String,
        groups: List<List<CardInstance>>,
        choice: CardChoice,
        playAllByDefault: Boolean,
    ): List<CardInstance> {
        val words = tokens(text)
        if (words.isEmpty()) return when {
            playAllByDefault -> choice.options
            choice.min == 0 || choice.optional -> emptyList()
            else -> bad(countHint(choice))
        }
        // Playing Treasures asks again after each answer, so Enter can't mean "stop": it means "all".
        if (playAllByDefault && words.singleOrNull()?.lowercase() == "done") return emptyList()
        if (words.singleOrNull()?.lowercase() == "all") {
            if (choice.options.size > choice.max) bad("You can't choose them all. ${countHint(choice)}")
            return choice.options
        }
        // Each word takes one more copy of the card it names.
        val taken = IntArray(groups.size)
        val chosen = words.map { word ->
            val index = pickIndex(word, groups.map { it.first().def.name })
            val copies = groups[index]
            if (taken[index] == copies.size) bad("There ${if (copies.size == 1) "is only 1" else "are only ${copies.size}"} ${copies[0].def} to choose.")
            copies[taken[index]++]
        }
        if (chosen.size !in choice.min..choice.max) bad(countHint(choice))
        return chosen
    }

    /** Which of [names] [word] means: a number from 1, the full name, or the start of exactly one name. */
    private fun pickIndex(word: String, names: List<String>): Int {
        word.toIntOrNull()?.let { n ->
            if (n in 1..names.size) return n - 1
            bad("Pick a number from 1 to ${names.size}.")
        }
        val key = word.lowercase()
        val squashed = names.map { it.lowercase().replace(" ", "") } // so "throne" and "throneroom" both work
        squashed.indexOf(key).takeIf { it >= 0 }?.let { return it }
        val matches = squashed.indices.filter { squashed[it].startsWith(key) }
        return when (matches.size) {
            1 -> matches.single()
            0 -> bad("Nothing here matches \"$word\". Type a number or a card name, or 'help'.")
            else -> bad("\"$word\" could be ${matches.joinToString(" or ") { names[it] }}.")
        }
    }

    private fun tokens(text: String) = text.split(',', ' ', '\t').filter { it.isNotBlank() }

    // ---- What gets printed ----

    private fun rangeHint(choice: CardChoice, playAllByDefault: Boolean) = when {
        playAllByDefault -> "(Enter = all, pick some, or 'done' to stop)"
        choice.min == 0 && choice.max == 1 -> "(pick one, or Enter for none)"
        choice.min == 0 && choice.max >= choice.options.size -> "(pick any number, or Enter for none)"
        choice.min == 0 -> "(pick up to ${choice.max}, or Enter for none)"
        choice.optional && choice.min == choice.max -> "(pick ${choice.min}, or Enter for none)"
        choice.optional -> "(pick ${choice.min} to ${choice.max}, or Enter for none)"
        choice.min == choice.max -> "(pick ${choice.min})"
        else -> "(pick ${choice.min} to ${choice.max})"
    }

    private fun countHint(choice: CardChoice): String {
        val count = if (choice.min == choice.max) "Choose exactly ${choice.min}." else "Choose between ${choice.min} and ${choice.max}."
        return if (choice.optional) "$count Or Enter for none." else count
    }

    private fun describeOption(game: Game, copies: List<CardInstance>, fromSupply: Boolean): String {
        val def = copies.first().def
        if (!fromSupply) return if (copies.size == 1) def.name else "${def.name} x${copies.size}"
        val left = game.zoneOf(copies.first())?.size ?: 0
        return "${def.name.padEnd(13)} \$${game.costOf(def)}  ($left left)"
    }

    /** Your counters on your own turn, how close the game is to ending, then your hand. */
    private fun showStatus(game: Game, player: PlayerState) {
        val turn = game.currentTurn
        if (turn != null && turn.player == player) {
            val ignored = if (turn.adjustBonus(Bonus.ACTIONS, 1) == 0) " (more +Actions ignored)" else ""
            line("Actions ${turn.actions}$ignored | Buys ${turn.buys} | \$${turn.coins}    ${endOfGameStatus(game)}")
            if (!player.inPlay.isEmpty()) line("In play: ${grouped(game, player.inPlay)}")
        }
        line("Hand: ${grouped(game, player.hand).ifEmpty { "(empty)" }}")
        // Face-down mats get their own line in the full status.
        val setAside = game.cardsOf(player).filter { game.zoneOf(it).let { zone -> zone is FaceDownZone && zone !is FaceDownMat } }
        if (setAside.isNotEmpty()) line("Set aside face down: ${grouped(game, setAside)}")
        if (!player.nativeVillageMat.isEmpty()) line("Native Village mat: ${grouped(game, player.nativeVillageMat)}")
        // Everyone's, since they matter to everyone (Blockade: gaining a copy costs you a Curse).
        for (each in game.players) {
            val faceUp = game.cardsOf(each).filter { game.zoneOf(it) is FaceUpZone }
            if (faceUp.isNotEmpty()) line("${if (each == player) "You have" else "${each.name} has"} set aside: ${grouped(game, faceUp)}")
        }
    }

    /** "Provinces left: 5 | Empty piles: 1/3": the two ways the game can end. */
    private fun endOfGameStatus(game: Game): String {
        val provinces = game.supply.pileNamed(Province.name)?.size ?: 0
        return "Provinces left: $provinces | Empty piles: ${game.supply.emptyPileCount}/${game.emptyPilesToEnd}"
    }

    private fun showFullStatus(game: Game, player: PlayerState) {
        line()
        line("Deck: ${player.deck.size} cards | Discard pile: ${player.discard.size} cards" +
            (player.discard.top?.let { " (${it.def} on top)" } ?: ""))
        line("Score: " + game.players.joinToString { "${if (it == player) "You" else it.name} ${game.score(it)}" })
        line("Your cards: ${grouped(game, game.cardsOf(player))}")
        for (each in game.players) {
            val whose = if (each == player) "Your" else "${each.name}'s"
            for (mat in listOf(each.tavernMat, each.islandMat)) {
                if (!mat.isEmpty()) line("$whose ${mat.name}: ${grouped(game, mat)}")
            }
            // Face down: only its owner sees what's there.
            val village = each.nativeVillageMat
            if (!village.isEmpty()) {
                line("$whose ${village.name}: " + if (each == player) grouped(game, village) else "${village.size} card(s)")
            }
            if (each.pirateShipTokens > 0) line("$whose Pirate Ship mat: ${each.pirateShipTokens} Coin token(s)")
        }
    }

    private fun showSupply(game: Game) {
        line()
        for (pile in game.supply.piles) {
            val top = pile.top
            val embargoes = game.supply.embargoTokensOn(pile)
            val tokens = if (embargoes > 0) "  ($embargoes Embargo token${if (embargoes > 1) "s" else ""})" else ""
            line((if (top == null) "  ${pile.name.padEnd(13)} (empty)" else "  ${pile.name.padEnd(13)} \$${game.costOf(top.def)}  ${pile.size} left") + tokens)
        }
    }

    private fun showCards(game: Game) {
        line()
        for (pile in game.supply.piles) {
            val def = pile.top?.def ?: continue
            line("  ${def.name} (\$${game.costOf(def)}, ${game.typesOf(def).joinToString("-")}): ${summaryOf(def)}")
        }
    }

    private fun showHelp() {
        line()
        line("Answer with option numbers or card names: any unambiguous start works (\"sil\" for Silver).")
        line("Separate several with spaces or commas. Repeat one to take more copies: \"copper copper\" or \"1 1\".")
        line("  all      choose every option")
        line("  Enter    choose nothing (when playing Treasures: play them all)")
        line("  done     when playing Treasures: stop, keeping the rest in hand")
        line("  cards    what each card in this game does")
        line("  supply   how many of each card are left")
        line("  status   your deck, discard pile, cards and the score")
        line("  quit     leave the game")
    }
}
