package dominion.bots

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Treasure
import dominion.cards.Cellar
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Festival
import dominion.cards.Gold
import dominion.cards.Harbinger
import dominion.cards.Laboratory
import dominion.cards.Market
import dominion.cards.Merchant
import dominion.cards.Poacher
import dominion.cards.Province
import dominion.cards.Sentry
import dominion.cards.Silver
import dominion.cards.ThroneRoom
import dominion.cards.Village
import dominion.cards.GreatHall
import dominion.cards.Lurker
import dominion.cards.Mill
import dominion.cards.MiningVillage
import dominion.cards.Minion
import dominion.cards.Pawn
import dominion.cards.Scout
import dominion.cards.SecretPassage
import dominion.cards.ShantyTown
import dominion.cards.Upgrade
import dominion.cards.WishingWell
import dominion.game.CardChoice
import dominion.game.CardInstance
import dominion.game.Decider
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.PlayerState
import dominion.game.Purpose

/**
 * A deliberately simple bot: "Big Money" buying with a couple of copies of each Action, and
 * crude rules of thumb for everything else. It makes legal, mostly sensible choices, which is
 * enough to play whole games while the engine is being built.
 */
class SimpleBot : Decider {
    /** Actions the bot plays first because they give +Actions (or, for Throne Room, are usually worth it). */
    private val nonTerminals = setOf(
        Village, Festival, Market, Laboratory, Merchant, Cellar, Harbinger, Poacher, Sentry, ThroneRoom,
        ShantyTown, MiningVillage, Lurker, Mill, Upgrade, SecretPassage, WishingWell, Pawn, Minion,
        GreatHall, Scout,
    )

    /**
     * Cards this bot plays badly, so it never buys or gains them by choice. (It still plays them
     * if it ends up with one, from Masquerade say.) A smarter bot would need a shorter list.
     */
    private val avoids = setOf(
        Lurker,      // it can't tell which option helps, so it trashes Supply cards for nothing
        WishingWell, // it names Gold, whatever is likely to be on top
    )

    override suspend fun chooseCards(game: Game, player: PlayerState, choice: CardChoice): List<CardInstance> {
        val options = choice.options
        val preferred: List<CardInstance> = when (choice.purpose) {
            Purpose.PLAY ->
                if (options.all { it.def is Treasure }) options // play all Treasures
                else listOfNotNull(options.maxByOrNull { playPriority(game, it.def) })
            Purpose.BUY, Purpose.GAIN ->
                listOfNotNull(options.filter { gainPriority(game, player, it.def) > 0 }.maxByOrNull { gainPriority(game, player, it.def) })
            Purpose.TRASH -> options.filter { isJunk(game, it.def) }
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
        val givesActions = card in nonTerminals
        return (if (givesActions) 100 else 0) + game.costOf(card)
    }

    private fun gainPriority(game: Game, player: PlayerState, card: CardDef): Int {
        val provincesLeft = game.supply.pileNamed(Province.name)?.size ?: 0
        val copiesOwned = game.cardsOf(player).count { it.def == card }
        return when {
            card in avoids -> 0
            card == Province -> 100
            card == Duchy && provincesLeft <= 4 -> 60
            card == Gold -> 50
            card == Estate && provincesLeft <= 2 -> 20
            card is Action && game.costOf(card) >= 3 && copiesOwned < 2 -> 10 + game.costOf(card)
            card == Silver -> 10
            else -> 0
        }
    }

    private fun isJunk(game: Game, card: CardDef): Boolean {
        val provincesLeft = game.supply.pileNamed(Province.name)?.size ?: 0
        return card == Curse || card == Copper || (card == Estate && provincesLeft > 4)
    }
}
