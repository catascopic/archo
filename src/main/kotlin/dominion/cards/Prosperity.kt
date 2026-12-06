package dominion.cards

import dominion.card.Action
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.GainReaction
import dominion.card.GameRule
import dominion.card.Treasure
import dominion.card.Trigger
import dominion.card.WhenGainThis
import dominion.game.CardInstance
import dominion.game.Occurrence
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.Tracked

// Prosperity (2nd edition, 2022): the big-money set. So far the cards that needed the engine to
// change first: Mint, Watchtower and Royal Seal (1st edition) for the trigger window's rules, and
// Charlatan for types that depend on the game. What the rest of the set needs from the engine is
// in IDEAS.md.
//
// Then the cards the 2nd edition removed, in their last printed versions.

/**
 * +$3, and each other player gains a Curse, even when there are none left to gain. In a game with
 * Charlatan in the kingdom, every Curse is also a Treasure that makes $1, for the whole game and
 * wherever it is: it can be played in the Buy phase, and anything that looks for a Treasure finds
 * it (Mine in hand, Bandit when revealed, Mint in play). It's still a Curse worth -1 VP.
 */
object Charlatan : CardDef("Charlatan", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        plusCoins(3)
        attack { gain(Curse) }
    }

    override val inGamesUsingThis = listOf(GameRule.AlsoTreasure(Curse, coins = 1))
}

/**
 * You may reveal a Treasure from your hand to gain a copy of it; the Treasure stays in your hand.
 * Gaining a Mint, whether you bought it or not, trashes every Treasure you have in play that isn't
 * also a Duration, all at once. The $ they made stays in your pool. It happens even if the Mint
 * itself has been moved first (Watchtower), since you gained it all the same.
 */
object Mint : CardDef("Mint", 5), Action, WhenGainThis {

    override suspend fun Play.effect() {
        val treasure = chooseCard(
            "You may reveal a Treasure to gain a copy of it",
            hand, Purpose.GAIN, optional = true) {
            it.isTreasure
        } ?: return
        reveal(treasure)
        gain(treasure.def)
    }

    override suspend fun PlayerScope.whenGainThis(card: Tracked) {
        trashAll(inPlay.filter { it.isTreasure && !it.isDuration })
    }
}

/**
 * The first "when you gain" Reaction: it can be revealed whenever its owner gains a card, on
 * anyone's turn (a Curse from Witch), to trash the card or put it onto their deck. Moving the
 * card makes everything else lose track of it, so Replace can't then move it.
 */
object Watchtower : CardDef("Watchtower", 3), Action, GainReaction {
    override suspend fun Play.effect() {
        // "Draw until", not +Cards: nothing that changes bonuses affects it.
        while (hand.size < 6) {
            if (draw(1).isEmpty()) break // nothing left to draw
        }
    }

    override suspend fun PlayerScope.reactToGain(gained: Tracked) {
        val trashIt = chooseCard(
            "Trash the ${gained.card.def} you gained? (Enter puts it onto your deck instead)",
            listOf(gained.card), Purpose.TRASH, optional = true,
        ) != null
        if (trashIt) trash(gained) else putOnDeck(gained)
    }
}

/** The Prosperity cards we have so far. */
val PROSPERITY: List<CardDef> = listOf(Watchtower, Charlatan, Mint)

// ---- 1st edition only ----

/**
 * Makes $2, and as long as it's in play, each card you gain can go onto your deck instead. Being
 * in play is what sets it off: once set off, it still resolves after leaving play (the Mint you
 * gain trashes it first). It competes with Watchtower for the same gained card: whichever moves
 * the card first leaves the other with nothing to do, so it isn't offered.
 */
object RoyalSeal : CardDef("Royal Seal", 5), Treasure, Trigger {
    override val coinValue = 2

    override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: CardInstance): Response? {
        if (player != occurrence.gainer || card !in inPlay) return null
        val gained = occurrence.gained
        return Response(card, needs = listOf(gained)) { putOnDeck(gained) }
    }
}

/** The Prosperity cards the 2nd edition (2022) removed. */
val PROSPERITY_FIRST_EDITION: List<CardDef> = listOf(RoyalSeal)
