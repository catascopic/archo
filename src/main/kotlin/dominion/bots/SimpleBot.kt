package dominion.bots

import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Treasure
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Estate
import dominion.game.CardChoice
import dominion.game.CardInstance
import dominion.game.Decider
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.PlayerState
import dominion.game.Purpose

/**
 * A deliberately simple bot: crude rules of thumb for every choice, and [buyRules] for what to
 * buy or gain. It makes legal, mostly sensible choices, which is enough to play whole games
 * while the engine is being built. The default rules buy money plus up to two of each Action
 * the deck has room for; [BigMoneyBot] uses the same bot with stricter rules.
 */
class SimpleBot(private val buyRules: BuyRules = SimpleBuyRules) : Decider {
    override suspend fun chooseCards(game: Game, player: PlayerState, choice: CardChoice): List<CardInstance> {
        val options = choice.options
        val preferred: List<CardInstance> = when (choice.purpose) {
            Purpose.PLAY ->
                if (options.all { it.def is Treasure }) options // play all Treasures
                else listOfNotNull(options.maxByOrNull { playPriority(game, it.def) })
            Purpose.BUY, Purpose.GAIN ->
                listOfNotNull(options.filter { gainPriority(game, player, it.def) > 0 }.maxByOrNull { gainPriority(game, player, it.def) })
            Purpose.TRASH -> options.filter { isJunk(game, player, it.def) }
            Purpose.DISCARD -> options.filter { it.def.isType(CardType.VICTORY) || it.def == Curse }
            Purpose.TOP_DECK -> listOfNotNull(options.maxByOrNull { game.costOf(it.def) })
            Purpose.REVEAL -> listOfNotNull(options.maxByOrNull { it.def.types.size }) // Courtier: more types, more choices
            Purpose.PASS -> listOfNotNull(options.minByOrNull { if (it.def == Curse) -1 else game.costOf(it.def) })
            Purpose.GIVE -> listOfNotNull(options.minWithOrNull(compareBy({ gainPriority(game, player, it.def) }, { game.costOf(it.def) })))
            Purpose.REACT -> listOfNotNull(options.firstOrNull { it !in revealedSinceLastPlay(game, player) })
        }
        return fitToLimits(game, preferred, choice)
    }

    /**
     * Options are text meant for people, so this is the crudest part of the bot. It says yes to
     * everything except trashing its own cards (Mining Village), and otherwise picks the option
     * whose wording sounds best. A smarter bot will need options it can understand, the way
     * [Purpose] describes card choices.
     */
    override suspend fun chooseOption(game: Game, player: PlayerState, prompt: String, options: List<String>): Int {
        if (options == listOf("Yes", "No")) return if (prompt.startsWith("Trash")) 1 else 0
        val needsActions = needsActions(game, player)
        return options.indices.maxBy { optionScore(options[it], needsActions) } // the first of any ties
    }

    /** The [count] best-sounding options, by the same scores as [chooseOption]. */
    override suspend fun chooseOptions(game: Game, player: PlayerState, prompt: String, options: List<String>, count: Int): List<Int> {
        val needsActions = needsActions(game, player)
        return options.indices.sortedByDescending { optionScore(options[it], needsActions) }.take(count) // stable: ties keep card order
    }

    private fun optionScore(option: String, needsActions: Boolean) = when {
        "Action" in option && "+" in option && needsActions -> 6 // Pawn, Nobles: keep playing Actions
        "Gold" in option -> 5
        "+$" in option -> 4
        "Card" in option && "+" in option -> 3
        "Action" in option && "+" in option -> 2
        "Buy" in option -> 1
        else -> 0
    }

    /** True on the bot's own turn when it has no Actions left but still has Action cards to play. */
    private fun needsActions(game: Game, player: PlayerState): Boolean {
        val turn = game.currentTurn ?: return false
        return turn.player == player && turn.actions == 0 && player.hand.any { it.def.isType(CardType.ACTION) }
    }

    /**
     * The cards this player has revealed since the last card was played. Reacting to an Attack
     * can go on as long as players like (Secret Chamber can be revealed again and again), so the
     * bot reveals each Reaction once per Attack.
     */
    private fun revealedSinceLastPlay(game: Game, player: PlayerState): Set<CardInstance> =
        game.events.asReversed()
            .takeWhile { it !is GameEvent.Played }
            .filterIsInstance<GameEvent.Revealed>()
            .filter { it.player == player.id }
            .flatMapTo(HashSet()) { it.cards }

    override suspend fun orderCards(game: Game, player: PlayerState, prompt: String, cards: List<CardInstance>) =
        cards.sortedByDescending { game.costOf(it.def) }

    /** Trims to [CardChoice.max], or tops up to [CardChoice.min] with the cheapest remaining options. */
    private fun fitToLimits(game: Game, preferred: List<CardInstance>, choice: CardChoice): List<CardInstance> {
        val chosen = preferred.take(choice.max).toMutableList()
        if (chosen.size < choice.min) {
            val rest = choice.options.filterNot { it in chosen }
            val fill = if (choice.purpose == Purpose.GAIN || choice.purpose == Purpose.BUY) {
                rest.sortedByDescending { game.costOf(it.def) } // must gain something: take the best
            } else {
                rest.sortedBy { game.costOf(it.def) } // must give something up: give up the least
            }
            chosen += fill.take(choice.min - chosen.size)
        }
        return chosen
    }

    private fun playPriority(game: Game, card: CardDef): Int {
        val givesActions = card in NON_TERMINALS
        return (if (givesActions) 100 else 0) + game.costOf(card)
    }

    private fun gainPriority(game: Game, player: PlayerState, card: CardDef) = buyRules.priority(game, player, card)

    /** Cards the bot is happy to trash when it has the choice. */
    private fun isJunk(game: Game, player: PlayerState, card: CardDef): Boolean = when (card) {
        Curse -> true
        Estate -> provincesLeft(game) > 4
        // Copper is only junk once there's better money to replace it. Without this check the bot
        // trashed every Copper it drew, and since it never buys Copper it could end up with no
        // money at all and never buy anything again.
        Copper -> betterMoney(player, game) >= MONEY_TO_KEEP
        else -> false
    }

    /** The $ the player's Treasures other than Copper make, as printed (Silver 2, Gold 3, Farm 2). */
    private fun betterMoney(player: PlayerState, game: Game): Int =
        game.cardsOf(player).sumOf { card ->
            val treasure = card.def as? Treasure
            if (treasure == null || card.def == Copper) 0 else treasure.coinValue
        }

    private companion object {
        /** Enough non-Copper money to trash Coppers: two Golds, or three Silvers. */
        const val MONEY_TO_KEEP = 6
    }
}
