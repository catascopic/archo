package dominion.bots

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.cards.Bandit
import dominion.cards.Bridge
import dominion.cards.Chapel
import dominion.cards.CouncilRoom
import dominion.cards.Courtier
import dominion.cards.Courtyard
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Laboratory
import dominion.cards.Library
import dominion.cards.Lurker
import dominion.cards.Militia
import dominion.cards.Mine
import dominion.cards.Province
import dominion.cards.TreasureMap
import dominion.cards.RoyalSeal
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.Torturer
import dominion.cards.Witch
import dominion.cards.WishingWell
import dominion.game.Game
import dominion.game.PlayerState

/**
 * What a bot wants to gain. [SimpleBot] makes every other decision itself and asks these rules
 * only which card to buy or gain (and, for Masquerade, which card it minds losing least).
 */
interface BuyRules {
    /** How much [player] wants [card] right now: 0 or less means not at all, higher means more. */
    fun priority(game: Game, player: PlayerState, card: CardDef): Int
}

internal fun provincesLeft(game: Game) = game.supply.pileNamed(Province.name)?.size ?: 0

/**
 * Money and Victory cards, plus up to two copies of any Action costing $3+ that the deck has
 * room for (see [fitsDeck]).
 */
object SimpleBuyRules : BuyRules {
    /**
     * Cards this bot plays badly, so it never buys or gains them by choice. (It still plays them
     * if it ends up with one, from Masquerade say.) A smarter bot would need a shorter list.
     */
    private val avoids = setOf(
        Lurker,      // it can't tell which option helps, so it trashes Supply cards for nothing
        WishingWell, // it names Gold, whatever is likely to be on top
        TreasureMap, // it only works with two in hand at once
    )

    override fun priority(game: Game, player: PlayerState, card: CardDef): Int {
        val provincesLeft = provincesLeft(game)
        val copiesOwned = game.cardsOf(player).count { it.def == card }
        return when {
            card in avoids -> 0
            card == Province -> 100
            card == Duchy && provincesLeft <= 4 -> 60
            card == Gold -> 50
            card == Estate && provincesLeft <= 2 -> 20
            card is Action && game.costOf(card) >= 3 && copiesOwned < 2 && fitsDeck(game, player, card) -> 10 + game.costOf(card)
            card == RoyalSeal -> 11 // a Silver that can put good gains on the deck
            card == Silver -> 10
            else -> 0
        }
    }

    /**
     * Whether the deck has room for another of this Action, so the bot doesn't keep drawing
     * Actions it has no Actions left to play:
     *  - cantrips (Laboratory) always fit;
     *  - a terminal (Smithy) fits while there's one per 10 cards, counting the new one, plus one
     *    per village;
     *  - a village fits only while there are more terminals than villages to play them with.
     */
    private fun fitsDeck(game: Game, player: PlayerState, card: CardDef): Boolean {
        val cards = game.cardsOf(player)
        val roles = cards.mapNotNull { actionRole(it.def) }
        val terminals = roles.count { it == ActionRole.TERMINAL }
        val villages = roles.count { it == ActionRole.VILLAGE }
        return when (actionRole(card)) {
            ActionRole.CANTRIP -> true
            ActionRole.TERMINAL -> terminals + 1 <= villages + (cards.size + 1) / 10
            ActionRole.VILLAGE -> villages < terminals
            null -> false
        }
    }
}

/**
 * "Big Money": treasure first. Province at $8, else Gold, else Silver, with Victory cards near
 * the end. A few Actions that work well in a deck of mostly treasure are bought now and then:
 * one, if it would keep Actions to at most [MAX_ACTION_PERCENT]% of the deck.
 */
object BigMoneyBuyRules : BuyRules {
    /** Best first. Terminal draw and attacks, mostly: one in a deck of treasure is played nearly every shuffle. */
    private val whitelist = listOf(
        Chapel,
        Witch, Torturer, CouncilRoom, Bridge, Bandit,
        Library, Smithy, Militia, Mine, Courtyard, Courtier,
    )
    // Farm? Nobles?
    // Replace? Trading Post?

    const val MAX_ACTION_PERCENT = 10

    override fun priority(game: Game, player: PlayerState, card: CardDef): Int {
        val provincesLeft = provincesLeft(game)
        return when {
            card == Province -> 100
            card == Duchy && provincesLeft <= 4 -> 60
            card == Gold -> 50
            card == Duchy && provincesLeft <= 5 -> 40
            card == Estate && provincesLeft <= 2 -> 30
            card in whitelist && roomForAnotherAction(game, player) -> 20 + (whitelist.size - whitelist.indexOf(card))
            card == Silver -> 10
            else -> 0 // never Copper, Curse, or anything else
        }
    }

    /** Counting the card about to be gained: so in the 10-card starting deck the first one is allowed (1 of 11). */
    private fun roomForAnotherAction(game: Game, player: PlayerState): Boolean {
        val cards = game.cardsOf(player)
        val actions = cards.count { it.def.isType(CardType.ACTION) }
        return (actions + 1) * 100 <= MAX_ACTION_PERCENT * (cards.size + 1)
    }
}
