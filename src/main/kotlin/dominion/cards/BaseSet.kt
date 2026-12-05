package dominion.cards

import dominion.card.Action
import dominion.card.AttackReaction
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Treasure
import dominion.card.Victory
import dominion.game.CardInstance
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.ScoringScope
import dominion.game.Purpose

// The kingdom cards of Dominion (2nd edition), plus Feast from the 1st edition.
//
// Inside `effect()`, `this` is the Play, so `plusCards(3)`, `gain(Silver)` and `attack { … }`
// are all methods of the Play (see game/Scopes.kt).
//
// Two conventions keep these cards open to modification by other cards:
//  - Bold bonuses ("+2 Cards", "+1 Action", "+$2") use plusCards/plusActions/plusBuys/plusCoins.
//    Plain "draw" wording (Library, Council Room's other players) uses draw().
//  - Costs are read with costOf(card), never from the card directly.

object Artisan : CardDef("Artisan", 6), Action {
    override suspend fun Play.effect() {
        gainCard("Gain a card to your hand costing up to $5", to = hand) { costOf(it) <= 5 }
        val toTopDeck = chooseCard("Put a card from your hand onto your deck", hand, Purpose.TOP_DECK, optional = false)
        if (toTopDeck != null) putOnDeck(toTopDeck)
    }
}

object Bandit : CardDef("Bandit", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        gain(Gold)
        attack {
            val revealed = revealFromDeck(2)
            val target = chooseCard("Trash a revealed Treasure other than Copper", revealed, Purpose.TRASH, optional = false) {
                it.def is Treasure && it.def != Copper
            }
            if (target != null) trash(target)
            discardAll(revealed)
        }
    }
}

object Bureaucrat : CardDef("Bureaucrat", 4, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        gain(Silver, to = deck)
        attack {
            val victoryCard = chooseCard("Put a Victory card from your hand onto your deck", hand, Purpose.TOP_DECK, optional = false) {
                it.def.isType(CardType.VICTORY)
            }
            if (victoryCard != null) {
                reveal(victoryCard)
                putOnDeck(victoryCard)
            } else {
                reveal(hand.toList()) // a hand with no Victory cards
            }
        }
    }
}

object Cellar : CardDef("Cellar", 2), Action {
    override suspend fun Play.effect() {
        plusActions(1)
        val discarded = chooseCards("Discard any number of cards, then draw that many", hand, Purpose.DISCARD)
        discardAll(discarded)
        plusCards(discarded.size)
    }
}

object Chapel : CardDef("Chapel", 2), Action {
    override suspend fun Play.effect() {
        val toTrash = chooseCards("Trash up to 4 cards from your hand", hand, Purpose.TRASH, max = 4)
        toTrash.forEach { trash(it) }
    }
}

object CouncilRoom : CardDef("Council Room", 5), Action {
    override suspend fun Play.effect() {
        plusCards(4)
        plusBuys(1)
        others.forEach { it.draw() }
    }
}

object Festival : CardDef("Festival", 5), Action {
    override suspend fun Play.effect() {
        plusActions(2)
        plusBuys(1)
        plusCoins(2)
    }
}

object Gardens : CardDef("Gardens", 4), Victory {
    override fun ScoringScope.victoryPoints(card: CardInstance) = cards.size / 10
}

object Harbinger : CardDef("Harbinger", 3), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val fromDiscard = chooseCard("You may put a card from your discard pile onto your deck", discardPile, Purpose.TOP_DECK, optional = true)
        if (fromDiscard != null) putOnDeck(fromDiscard)
    }
}

object Laboratory : CardDef("Laboratory", 5), Action {
    override suspend fun Play.effect() {
        plusCards(2)
        plusActions(1)
    }
}

object Library : CardDef("Library", 5), Action {
    override suspend fun Play.effect() {
        val setAside = newSetAsideZone()
        while (hand.size < 7) {
            val drawn = draw().singleOrNull() ?: break // deck and discard pile are both empty
            if (drawn.def is Action && yesNo("Set aside ${drawn.def} instead of keeping it?")) {
                game.move(drawn, setAside)
            }
        }
        discardAll(setAside)
    }
}

object Market : CardDef("Market", 5), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        plusBuys(1)
        plusCoins(1)
    }
}

object Merchant : CardDef("Merchant", 3), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        // "The first time you play a Silver this turn, +$1." The +$1 is Merchant's bonus, so it
        // comes from this play, not from the Silver's.
        afterEachPlay { later ->
            if (later.card.def == Silver && timesPlayed(Silver) == 1) plusCoins(1)
        }
    }
}

object Militia : CardDef("Militia", 4, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        plusCoins(2)
        attack { discardDownTo(3) }
    }
}

object Mine : CardDef("Mine", 5), Action {
    override suspend fun Play.effect() {
        val treasure = chooseCard("You may trash a Treasure from your hand", hand, Purpose.TRASH, optional = true) {
            it.def is Treasure
        } ?: return
        trash(treasure)
        val limit = costOf(treasure.def) + 3
        gainCard("Gain a Treasure to your hand costing up to $$limit", to = hand) { it is Treasure && costOf(it) <= limit }
    }
}

object Moat : CardDef("Moat", 2), Action, AttackReaction {
    override suspend fun Play.effect() {
        plusCards(2)
    }

    /** Revealing Moat again once you're protected would change nothing, so it isn't offered. */
    override fun PlayerScope.canReveal(attack: Play) = !attack.isUnaffected(player)

    override suspend fun PlayerScope.reactToAttack(attack: Play) = true
}

object Moneylender : CardDef("Moneylender", 4), Action {
    override suspend fun Play.effect() {
        val copper = chooseCard("You may trash a Copper from your hand for +$3", hand, Purpose.TRASH, optional = true) {
            it.def == Copper
        } ?: return
        trash(copper)
        plusCoins(3)
    }
}

object Poacher : CardDef("Poacher", 4), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        plusCoins(1)
        val emptyPiles = game.supply.emptyPileCount
        discardAll(chooseCards("Discard a card per empty Supply pile", hand, Purpose.DISCARD, emptyPiles, emptyPiles))
    }
}

object Remodel : CardDef("Remodel", 4), Action {
    override suspend fun Play.effect() {
        val trashed = chooseCard("Trash a card from your hand", hand, Purpose.TRASH, optional = false) ?: return
        trash(trashed)
        val limit = costOf(trashed.def) + 2
        gainCard("Gain a card costing up to $$limit") { costOf(it) <= limit }
    }
}

object Sentry : CardDef("Sentry", 5), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val looking = lookAtFromDeck(2)
        chooseCards("Trash any number of these", looking, Purpose.TRASH).forEach { trash(it) }
        discardAll(chooseCards("Discard any number of these", looking, Purpose.DISCARD))
        putOnDeckInOrder("Put the rest back in any order", looking.toList())
    }
}

object Smithy : CardDef("Smithy", 4), Action {
    override suspend fun Play.effect() {
        plusCards(3)
    }
}

object ThroneRoom : CardDef("Throne Room", 4), Action {
    override suspend fun Play.effect() {
        val action = chooseCard("You may play an Action card from your hand twice", hand, Purpose.PLAY, optional = true) {
            it.def is Action
        } ?: return
        play(action, times = 2)
    }
}

object Vassal : CardDef("Vassal", 3), Action {
    override suspend fun Play.effect() {
        plusCoins(2)
        val discarded = discardFromDeck() ?: return
        if (discarded.def is Action && yesNo("Play the ${discarded.def} you discarded?")) play(discarded)
    }
}

object Village : CardDef("Village", 3), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(2)
    }
}

object Witch : CardDef("Witch", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        plusCards(2)
        attack { gain(Curse) }
    }
}

object Workshop : CardDef("Workshop", 3), Action {
    override suspend fun Play.effect() {
        gainCard("Gain a card costing up to $4") { costOf(it) <= 4 }
    }
}

/** 1st edition only. Kept because Throne Room + Feast is the classic Stop-Moving test. */
object Feast : CardDef("Feast", 4), Action {
    override suspend fun Play.effect() {
        trashThis() // does nothing the second time under Throne Room: the card has already moved
        gainCard("Gain a card costing up to $5") { costOf(it) <= 5 }
    }
}

val BASE_SET: List<CardDef> = listOf(
    Artisan, Bandit, Bureaucrat, Cellar, Chapel, CouncilRoom, Festival, Gardens, Harbinger,
    Laboratory, Library, Market, Merchant, Militia, Mine, Moat, Moneylender, Poacher, Remodel,
    Sentry, Smithy, ThroneRoom, Vassal, Village, Witch, Workshop,
)
