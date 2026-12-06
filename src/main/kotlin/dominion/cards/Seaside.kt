package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Treasure
import dominion.card.Victory
import dominion.game.Play
import dominion.game.Purpose

// Seaside (2nd edition, 2022): the Duration set. A Duration's abilities for later are set up with
// atStartOfNextTurn (or takeExtraTurn); the engine keeps the card in play until they've happened.
//
// Still to come, each needing something new (see IDEAS.md and CORNER_CASES.md):
//  - effects lasting until your next turn: Lighthouse, Monkey, Corsair, Blockade;
//  - playing a card outside your Action phase: Pirate, Sailor;
//  - Treasury (when you discard it from play) and Smugglers (what was gained last turn).
// The cards the 2nd edition removed (Ambassador, Embargo, Pirate Ship, …) aren't here either.

object Astrolabe : CardDef("Astrolabe", 3, CardType.DURATION), Treasure {
    override val coinValue = 1

    /**
     * A Treasure that's also a Duration, doing the same thing now and next turn. Both halves
     * produce its coin value, so a change to what Astrolabe makes would apply to whichever half
     * happens while that change lasts.
     */
    override suspend fun Play.effect() {
        produceCoins()
        plusBuys(1)
        atStartOfNextTurn {
            produceCoins()
            plusBuys(1)
        }
    }
}

object Bazaar : CardDef("Bazaar", 5), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(2)
        plusCoins(1)
    }
}

/**
 * The simplest Duration: a cantrip now and +1 Card at the start of the next turn. It stays in
 * play until then (and a Throne Room that played it stays too).
 */
object Caravan : CardDef("Caravan", 4, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        atStartOfNextTurn { plusCards(1) }
    }
}

/** Each other player discards a Copper. There's nothing to choose between Coppers, so nobody is asked. */
object Cutpurse : CardDef("Cutpurse", 4, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        plusCoins(2)
        attack {
            val copper = hand.firstOrNull { it.def == Copper }
            if (copper != null) discard(copper) else reveal(hand.toList())
        }
    }
}

object FishingVillage : CardDef("Fishing Village", 3, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusActions(2)
        plusCoins(1)
        atStartOfNextTurn {
            plusActions(1)
            plusCoins(1)
        }
    }
}

/**
 * A Duration that sets a card aside face down and puts it into your hand next turn. With nothing
 * to set aside it sets nothing up, so it's discarded this turn. If its ability is stopped (Band of
 * Misfits playing Throne Room on Haven), the card stays set aside for the rest of the game, and
 * still counts as yours.
 */
object Haven : CardDef("Haven", 2, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val card = chooseCard("Set aside a card from your hand face down; it comes back next turn", hand, Purpose.SET_ASIDE, optional = false)
            ?: return
        val setAside = setAsideFaceDown(card, "set aside with Haven")
        atStartOfNextTurn { game.move(setAside, hand) }
    }
}

/**
 * Puts itself and a card from your hand on your Island mat (public) for the rest of the game,
 * where both still count as yours: Island's 2 VP, and a Victory card's too. Played without
 * entering play (Band of Misfits), or a second time by Throne Room, it can't move itself but
 * still takes a card from your hand.
 */
object Island : CardDef("Island", 4), Action, Victory {
    override val printedVictoryPoints = 2

    override suspend fun Play.effect() {
        moveThis(player.islandMat)
        val card = chooseCard("Put a card from your hand on your Island mat", hand, Purpose.REMOVE_FROM_DECK, optional = false)
            ?: return
        game.move(card, player.islandMat)
    }
}

/**
 * Look at the top 3 cards: trash one, discard one, put the other back, in that order. With fewer
 * than 3 to look at, do as much as you can: with 1, trash it.
 */
object Lookout : CardDef("Lookout", 3), Action {
    override suspend fun Play.effect() {
        plusActions(1)
        val looking = lookAtFromDeck(3)
        chooseCard("Trash one of these", looking, Purpose.TRASH, optional = false)?.let { trash(it) }
        chooseCard("Discard one of these", looking, Purpose.DISCARD, optional = false)?.let { discard(it) }
        looking.top?.let { putOnDeck(it) }
    }
}

object MerchantShip : CardDef("Merchant Ship", 5, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCoins(2)
        atStartOfNextTurn { plusCoins(2) }
    }
}

/**
 * Either put the top card of your deck face down on your Native Village mat, or put every card
 * from the mat into your hand. Only you may look at the mat. You choose before seeing the card.
 */
object NativeVillage : CardDef("Native Village", 2), Action {
    override suspend fun Play.effect() {
        plusActions(2)
        val mat = player.nativeVillageMat
        val options = listOf(
            "Put your top card face down on your Native Village mat",
            "Put the ${mat.size} card(s) on your Native Village mat into your hand",
        )
        when (chooseOption("Choose one", options)) {
            0 -> setAsideFromDeck(mat)
            else -> for (card in mat) game.move(card, hand)
        }
    }
}

/**
 * Seaside's extra turn. It sets up two abilities. Clean-up this turn draws 3 cards instead of 5,
 * which always happens. Then an extra turn after this one, which doesn't happen if it would be a
 * third turn in a row (two Outposts, or one played on an extra turn; that limit is the card's
 * own, not a game rule), if the game has ended, or if Outpost has left play (2025 rule).
 * Outpost stays in play until the extra turn's Clean-up; one that gave no extra turn stays until
 * the next Clean-up, usually the next player's.
 */
object Outpost : CardDef("Outpost", 5, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        drawInCleanUp(3)
        takeExtraTurn(player) { turnsInARow(player) < 2 } // but not a third turn in a row
    }
}

/** +$ equal to the trashed card's cost, as it is when trashed. */
object Salvager : CardDef("Salvager", 4), Action {
    override suspend fun Play.effect() {
        plusBuys(1)
        val trashed = trashFromHand() ?: return
        plusCoins(costOf(trashed.def))
    }
}

/**
 * Reveal the top card; if you have a copy of it in play, it goes into your hand, otherwise it
 * stays on your deck. The Sea Chart itself counts: revealing another Sea Chart takes it.
 */
object SeaChart : CardDef("Sea Chart", 3), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val card = revealFromDeck(1).top ?: return
        if (inPlay.any { it.def == card.def }) game.move(card, hand) else putOnDeck(card)
    }
}

object SeaWitch : CardDef("Sea Witch", 5, CardType.ATTACK, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCards(2)
        attack { gain(Curse) }
        atStartOfNextTurn {
            plusCards(2)
            discardFromHand(2)
        }
    }
}

/**
 * Discards your hand for a big next turn. It must discard at least one card to set that up, so
 * with an empty hand it does nothing and is discarded this turn, and Throne Room + Tactician
 * gives the bonus only once.
 */
object Tactician : CardDef("Tactician", 5, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        if (hand.isEmpty()) return
        discardAll(hand)
        atStartOfNextTurn {
            plusCards(5)
            plusActions(1)
            plusBuys(1)
        }
    }
}

object TidePools : CardDef("Tide Pools", 4, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCards(3)
        plusActions(1)
        atStartOfNextTurn { discardFromHand(2) }
    }
}

/**
 * Trash this and a Treasure Map from your hand; the 4 Golds come only if both of *those* were
 * trashed. So a Treasure Map played a second time by Throne Room, or without entering play (Band
 * of Misfits), can't trash itself and gains nothing, even if it trashes another from your hand.
 */
object TreasureMap : CardDef("Treasure Map", 4), Action {
    override suspend fun Play.effect() {
        val trashedThis = trashThis()
        val other = hand.firstOrNull { it.def == TreasureMap } // all alike: nothing to choose
        val trashedOther = other != null && trash(other)
        if (trashedThis && trashedOther) repeat(4) { gain(Gold, to = deck) }
    }
}

object Warehouse : CardDef("Warehouse", 3), Action {
    override suspend fun Play.effect() {
        plusCards(3)
        plusActions(1)
        discardFromHand(3)
    }
}

object Wharf : CardDef("Wharf", 5, CardType.DURATION), Action {
    override suspend fun Play.effect() {
        plusCards(2)
        plusBuys(1)
        atStartOfNextTurn {
            plusCards(2)
            plusBuys(1)
        }
    }
}

/** The Seaside cards we have so far. */
val SEASIDE: List<CardDef> = listOf(
    Haven, NativeVillage,
    Astrolabe, FishingVillage, Lookout, SeaChart, Warehouse,
    Caravan, Cutpurse, Island, Salvager, TidePools, TreasureMap,
    Bazaar, MerchantShip, Outpost, SeaWitch, Tactician, Wharf,
)
