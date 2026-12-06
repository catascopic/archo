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
import dominion.game.CardQueries
import dominion.game.Occurrence
import dominion.game.Phase
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.Purpose
import dominion.game.Response
import dominion.game.Tracked

// Prosperity (2nd edition, 2022): the big-money set. So far the cards that needed the engine to
// change first: Mint, Watchtower and Royal Seal (1st edition) for the trigger window's rules, and
// Charlatan for types that depend on the game; then the Treasures that do things when played,
// and the cards with their own cost or buy rule (Peddler, Grand Market).
// What the rest of the set needs from the engine is in IDEAS.md.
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

/**
 * $1. Look at the top card of your deck, then trash it, discard it, play it if it's an Action or
 * a Treasure, or put it back. It's set aside while you look. An Action played this way in your Buy phase uses no Action, and
 * its +Actions are no use there, but Treasures it draws can still be played.
 */
object CrystalBall : CardDef("Crystal Ball", 5), Treasure {
    override val coinValue = 1

    /** What Crystal Ball can do with the card. Each constant carries the words shown for it. */
    enum class Choice(private val label: String) {
        PLAY("Play it"),
        TRASH("Trash it"),
        DISCARD("Discard it"),
        PUT_BACK("Put it back");

        override fun toString() = label
    }

    override suspend fun Play.effect() {
        produceCoins()
        // Set aside while you decide (Rules § III, "Revealing or looking at cards").
        val top = lookAtTopOfDeck() ?: return
        val canPlay = top.isAction || top.isTreasure
        val choices = Choice.entries.filter { it != Choice.PLAY || canPlay }
        when (choose(
            "You look at your top card, ${top.def}: what do you do with it?",
            choices, subject = top)) {
            Choice.PLAY -> play(top)
            Choice.TRASH -> trash(top)
            Choice.DISCARD -> discard(top)
            Choice.PUT_BACK -> putOnDeck(top)
        }
    }
}

/**
 * +1 Buy, and for the rest of this turn, each card you gain may go onto your deck. Then you may
 * play a Treasure from your hand twice. The first part comes first, so a card gained by that
 * Treasure can go onto the deck too.
 */
object Tiara : CardDef("Tiara", 4), Treasure {
    override val coinValue = 0 // it makes no $ of its own

    override suspend fun Play.effect() {
        plusBuys(1)
        thisTurn {
            whenGains(player, movesGainedCard = true) { gained ->
                val onDeck = chooseCard(
                    "You may put the ${gained.card.def} you gained onto your deck",
                    listOf(gained.card), Purpose.TOP_DECK, optional = true,
                )
                if (onDeck != null) putOnDeck(gained)
            }
        }
        val treasure = chooseCard("You may play a Treasure from your hand twice", hand, Purpose.PLAY, optional = true) {
            it.isTreasure
        } ?: return
        playAsThroneRoom(treasure, times = 2)
    }
}

/** $1, and for the rest of this turn Actions cost $2 less, wherever they are. Two Quarries: $4 less. */
object Quarry : CardDef("Quarry", 4), Treasure {
    override val coinValue = 1

    override suspend fun Play.effect() {
        produceCoins()
        thisTurn { changeCosts { card, cost -> if (card.isAction) cost - 2 else cost } }
    }
}

/**
 * +$1 for each Treasure you have in play when it's played, counting itself, so it's best played
 * last. Treasures still in play from an earlier turn count (Astrolabe), and with Charlatan so do
 * Curses. Played twice (Tiara), it counts each time.
 */
object Bank : CardDef("Bank", 7), Treasure {
    override val coinValue = 0 // what it makes is worked out as it's played

    override suspend fun Play.effect() {
        plusCoins(inPlay.count { it.isTreasure })
    }
}

/**
 * +1 Card, +1 Action, +$1. During anyone's Buy phase it costs $2 less for each Action card that
 * player has in play, for everyone (a Remodel played then sees the lower cost too). At any other
 * time it costs $8.
 */
object Peddler : CardDef("Peddler", 8), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        plusCoins(1)
    }

    override fun CardQueries.ownCost(): Int {
        val turn = game.currentTurn?.takeIf { it.phase == Phase.BUY } ?: return printedCost
        return printedCost - 2 * turn.player.inPlay.count { it.isAction }
    }
}

/**
 * +1 Card, +1 Action, +1 Buy, +$2. It can't be bought while you have a Copper in play, though it
 * can still be gained other ways. A Copper that has left play (Mint trashed it) doesn't count.
 */
object GrandMarket : CardDef("Grand Market", 6), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        plusBuys(1)
        plusCoins(2)
    }

    override fun PlayerScope.mayBuyThis(): Boolean = inPlay.none { it.def == Copper }
}

/** The Prosperity cards we have so far. */
val PROSPERITY: List<CardDef> = listOf(Watchtower, Quarry, Tiara, Charlatan, CrystalBall, Mint, GrandMarket, Bank, Peddler)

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

/**
 * $1. Reveal cards from your deck until a Treasure turns up, discard the others, then play the
 * Treasure (in that order). If the deck and discard pile run out first, nothing is played.
 */
object Venture : CardDef("Venture", 5), Treasure {
    override val coinValue = 1

    override suspend fun Play.effect() {
        produceCoins()
        val dig = digFor { it.isTreasure }
        discardAll(dig.others)
        for (treasure in dig.found) play(treasure)
    }
}

/**
 * $1. Reveal cards from your deck until a Treasure turns up, discard or trash that Treasure, then
 * discard the others (in that order).
 */
object Loan : CardDef("Loan", 3), Treasure {
    override val coinValue = 1

    override suspend fun Play.effect() {
        produceCoins()
        val dig = digFor { it.isTreasure }
        for (treasure in dig.found) {
            val trashIt = chooseCard(
                "Trash the ${treasure.def}? (Enter discards it)",
                listOf(treasure), Purpose.TRASH, optional = true,
            ) != null
            if (trashIt) trash(treasure) else discard(treasure)
        }
        discardAll(dig.others)
    }
}

/** The Prosperity cards the 2nd edition (2022) removed. */
val PROSPERITY_FIRST_EDITION: List<CardDef> = listOf(Loan, RoyalSeal, Venture)
