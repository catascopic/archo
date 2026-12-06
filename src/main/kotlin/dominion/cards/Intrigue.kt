package dominion.cards

import dominion.card.Action
import dominion.card.AttackReaction
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Treasure
import dominion.card.Victory
import dominion.game.ANY_NUMBER
import dominion.game.MoveReason
import dominion.game.CardInstance
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.ScoringScope
import dominion.game.Purpose
import dominion.game.CostRelation
import dominion.game.ThenGain

// The kingdom cards of Intrigue (2nd edition), then the six removed in the 2nd edition.
// Same conventions as BaseSet.kt: bold bonuses use plusX, costs are read with costOf().
//
// For "choose one" cards, the options are listed in the order the card prints them.

object Baron : CardDef("Baron", 4), Action {
    override suspend fun Play.effect() {
        plusBuys(1)
        val estate = chooseCard(
            "You may discard an Estate for +$4 (if you don't, you gain one)",
            hand, Purpose.DISCARD, optional = true) {
            it.def == Estate
        }
        if (estate != null && discard(estate)) plusCoins(4) else gain(Estate)
    }
}

object Bridge : CardDef("Bridge", 4), Action {
    override suspend fun Play.effect() {
        plusBuys(1)
        plusCoins(1)
        thisTurn { changeCosts { _, cost -> cost - 1 } } // `_` names a parameter we don't need
    }
}

object Conspirator : CardDef("Conspirator", 4), Action {
    override suspend fun Play.effect() {
        plusCoins(2)
        // Counts plays, not cards: a card played twice by Throne Room counts twice.
        if (playedThisTurn.count { it.isAction } >= 3) {
            plusCards(1)
            plusActions(1)
        }
    }
}

object Courtier : CardDef("Courtier", 5), Action {
    override suspend fun Play.effect() {
        val revealed = chooseCard(
            "Reveal a card from your hand",
            hand, Purpose.REVEAL, optional = false) ?: return
        reveal(revealed)
        for (pick in chooseSeveral(
            "Choose one per type of ${revealed.def}",
            Choice.entries, revealed.types.size)) {
            when (pick) {
                Choice.ACTION -> plusActions(1)
                Choice.BUY -> plusBuys(1)
                Choice.COINS -> plusCoins(3)
                Choice.GOLD -> gain(Gold)
            }
        }
    }

    enum class Choice(private val label: String) {
        ACTION("+1 Action"),
        BUY("+1 Buy"),
        COINS("+\$3"),
        GOLD("Gain a Gold");

        override fun toString() = label
    }
}

object Courtyard : CardDef("Courtyard", 2), Action {
    override suspend fun Play.effect() {
        plusCards(3)
        chooseCard(
            "Put a card from your hand onto your deck",
            hand, Purpose.TOP_DECK, optional = false
        )?.let { putOnDeck(it) }
    }
}

object Diplomat : CardDef("Diplomat", 4), Action, AttackReaction {
    override suspend fun Play.effect() {
        plusCards(2)
        if (hand.size <= 5) plusActions(2)
    }

    override fun PlayerScope.canReveal(attack: Play) = hand.size >= 5

    override suspend fun PlayerScope.reactToAttack(attack: Play): Boolean {
        draw(2)
        discardFromHand(3)
        return false // Diplomat doesn't protect you from the Attack
    }
}

object Duke : CardDef("Duke", 5), Victory {
    override fun ScoringScope.victoryPoints(card: CardInstance) = count(Duchy)
}

/** Called Harem in older printings. */
object Farm : CardDef("Farm", 6), Treasure, Victory {
    override val coinValue = 2

    override val victoryPointValue = 2
}

object Ironworks : CardDef("Ironworks", 4), Action {
    override suspend fun Play.effect() {
        val gained = gainCardCostingUpTo(4)?.card ?: return
        // A card with several types gets several bonuses (Farm: +$1 and +1 Card). They depend only
        // on what was gained, so they still come if Watchtower has trashed it since.
        if (gained.isAction) plusActions(1)
        if (gained.isTreasure) plusCoins(1)
        if (gained.isVictory) plusCards(1)
    }
}

object Lurker : CardDef("Lurker", 2), Action {
    override suspend fun Play.effect() {
        plusActions(1)
        when (val choice = choose("Choose one", Choice.entries)) {
            Choice.TRASH -> chooseCard(
                choice.toString(), game.supply.topCards, Purpose.TRASH, optional = false,
                filter = { it.isAction }
            )?.let { trash(it) }
            Choice.GAIN -> chooseCard(
                choice.toString(), game.trash, Purpose.GAIN, optional = false,
                filter = { it.isAction }
            )?.let { gain(it) }
        }
    }

    enum class Choice(private val label: String) {
        TRASH("Trash an Action card from the Supply"),
        GAIN("Gain an Action card from the trash");

        override fun toString() = label
    }
}

object Masquerade : CardDef("Masquerade", 3), Action {
    override suspend fun Play.effect() {
        plusCards(2)
        // Everyone with cards in hand passes one to the next such player, all at once: so every
        // choice is made before any card moves.
        val passers = (listOf<PlayerScope>(this) + others).filter { !it.hand.isEmpty() }
        if (passers.size >= 2) {
            val passes = passers.mapIndexed { i, from ->
                val receiver = passers[(i + 1) % passers.size]
                val card = from.chooseCard(
                    "Pass a card to ${receiver.player}",
                    from.hand, Purpose.PASS, optional = false
                )!!
                card to receiver.hand // `a to b` makes a Pair
            }
            // Passing isn't gaining: the card just moves to another player's hand. Its owner
            // changes with it, because ownership comes from the zone a card is in.
            for ((card, hand) in passes) game.move(card, hand, reason = MoveReason.PASS)
        }
        trashFromHand(0, 1)
    }
}

object Mill : CardDef("Mill", 4), Action, Victory {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val discarded = discardFromHand(2, optional = true, prompt = "You may discard 2 cards for +\$2")
        if (discarded.size == 2) plusCoins(2) // with only 1 card in hand, you can discard it but get nothing
    }

    override val victoryPointValue = 1
}

object MiningVillage : CardDef("Mining Village", 4), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(2)
        // Only ask if trashing could work: under Throne Room, the second play can't trash it again.
        if (canMoveThis && yesNo("Trash Mining Village for +\$2?") && trashThis()) plusCoins(2)
    }
}

object Minion : CardDef("Minion", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        plusActions(1)
        when (choose("Choose one", Choice.entries)) {
            Choice.COINS -> plusCoins(2)
            Choice.ATTACK -> {
                discardAll(hand)
                plusCards(4)
                attack {
                    if (hand.size >= 5) {
                        discardAll(hand)
                        draw(4)
                    }
                }
            }
        }
    }

    enum class Choice(private val label: String) {
        COINS("+\$2"),
        ATTACK("Discard your hand, +4 Cards; others with 5+ cards in hand discard theirs and draw 4");

        override fun toString() = label
    }
}

object Nobles : CardDef("Nobles", 6), Action, Victory {
    override suspend fun Play.effect() {
        when (choose("Choose one", Choice.entries)) {
            Choice.CARDS -> plusCards(3)
            Choice.ACTIONS -> plusActions(2)
        }
    }

    override val victoryPointValue = 2

    enum class Choice(private val label: String) {
        CARDS("+3 Cards"),
        ACTIONS("+2 Actions");

        override fun toString() = label
    }
}

object Patrol : CardDef("Patrol", 5), Action {
    override suspend fun Play.effect() {
        plusCards(3)
        val revealed = revealFromDeck(4)
        for (card in revealed) {
            if (card.isVictory || card.isCurse) game.move(card, hand)
        }
        putOnDeckInOrder("Put the rest back on your deck", revealed.toList())
    }
}

object Pawn : CardDef("Pawn", 2), Action {
    override suspend fun Play.effect() {
        for (pick in chooseSeveral("Choose two", Choice.entries, 2)) {
            when (pick) {
                Choice.CARD -> plusCards(1)
                Choice.ACTION -> plusActions(1)
                Choice.BUY -> plusBuys(1)
                Choice.COIN -> plusCoins(1)
            }
        }
    }

    enum class Choice(private val label: String) {
        CARD("+1 Card"),
        ACTION("+1 Action"),
        BUY("+1 Buy"),
        COIN("+\$1");

        override fun toString() = label
    }
}

object Replace : CardDef("Replace", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        val upgrade = ThenGain(+2)
        val trashed = trashFromHand(upgrade) ?: return
        val gained = gainCardFor(trashed, upgrade) ?: return
        val card = gained.card
        // Both can happen: a Farm goes onto your deck *and* gives out Curses. If a when-gain
        // ability (Watchtower) moved the card first, Replace has lost track of it and can't move it.
        if (card.isAction || card.isTreasure) putOnDeck(gained)
        if (card.isVictory) attack { gain(Curse) }
    }
}

object SecretPassage : CardDef("Secret Passage", 4), Action {
    override suspend fun Play.effect() {
        plusCards(2)
        plusActions(1)
        val card = chooseCard(
            "Put a card from your hand anywhere in your deck",
            hand, Purpose.TOP_DECK, optional = false) ?: return
        putAnywhereInDeck(card)
    }
}

object ShantyTown : CardDef("Shanty Town", 3), Action {
    override suspend fun Play.effect() {
        plusActions(2)
        revealHand()
        if (hand.none { it.isAction }) plusCards(2)
    }
}

object Steward : CardDef("Steward", 3), Action {
    override suspend fun Play.effect() {
        when (choose("Choose one", Choice.entries)) {
            Choice.CARDS -> plusCards(2)
            Choice.COINS -> plusCoins(2)
            Choice.TRASH -> trashFromHand(2)
        }
    }

    enum class Choice(private val label: String) {
        CARDS("+2 Cards"),
        COINS("+\$2"),
        TRASH("Trash 2 cards from your hand");

        override fun toString() = label
    }
}

object Swindler : CardDef("Swindler", 3, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        plusCoins(2)
        // Inside attack { }, `this` is the victim. To ask the Swindler's player, keep a name for them.
        val swindler: PlayerScope = this
        attack {
            val trashed = trashFromDeck() ?: return@attack // `return@attack` leaves just this lambda
            val cost = costOf(trashed.def)
            val replacement = swindler.chooseFromSupply(
                "Choose a card costing $$cost for $player to gain",
                Purpose.GIVE) {
                costOf(it) == cost
            } ?: return@attack
            gain(replacement)
        }
    }
}

object Torturer : CardDef("Torturer", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        plusCards(3)
        attack {
            // Either option can be picked, even one that can't be done (discarding from an empty hand).
            when (choose("Choose one", Choice.entries)) {
                Choice.DISCARD -> discardFromHand(2)
                Choice.CURSE -> gain(Curse, dest = hand)
            }
        }
    }

    enum class Choice(private val label: String) {
        DISCARD("Discard 2 cards"),
        CURSE("Gain a Curse to your hand");

        override fun toString() = label
    }
}

object TradingPost : CardDef("Trading Post", 5), Action {
    override suspend fun Play.effect() {
        val trashed = trashFromHand(2)
        if (trashed.size == 2) gain(Silver, dest = hand)
    }
}

object Upgrade : CardDef("Upgrade", 5), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val upgrade = ThenGain(+1, CostRelation.EXACTLY)
        val trashed = trashFromHand(upgrade) ?: return
        gainCardFor(trashed, upgrade)
    }
}

object WishingWell : CardDef("Wishing Well", 3), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        // You can name any card. Offering the Supply and your own cards covers every useful guess.
        val names = (game.supply.topCards.map { it.def } + game.cardsOf(player).map { it.def }).distinct()
        val named = choose("Name a card", names)
        for (card in revealFromDeck(1)) {
            if (card.def == named) game.move(card, hand) else putOnDeck(card)
        }
    }
}

val INTRIGUE: List<CardDef> = listOf(
    Baron, Bridge, Conspirator, Courtier, Courtyard, Diplomat, Duke, Farm, Ironworks, Lurker,
    Masquerade, Mill, MiningVillage, Minion, Nobles, Patrol, Pawn, Replace, SecretPassage,
    ShantyTown, Steward, Swindler, Torturer, TradingPost, Upgrade, WishingWell,
)

// ---- 1st edition only ----

object Coppersmith : CardDef("Coppersmith", 4), Action {
    override suspend fun Play.effect() {
        thisTurn { changeCoinValues { card, value -> if (card.def == Copper) value + 1 else value } }
    }
}

object GreatHall : CardDef("Great Hall", 3), Action, Victory {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
    }

    override val victoryPointValue = 1
}

object Saboteur : CardDef("Saboteur", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        attack {
            val dig = digFor { costOf(it.def) >= 3 }
            val target = dig.found.firstOrNull()
            if (target != null) {
                trash(target)
                gainCardCostingUpTo(costOf(target.def) - 2, optional = true)
            }
            discardAll(dig.others)
        }
    }
}

object Scout : CardDef("Scout", 4), Action {
    override suspend fun Play.effect() {
        plusActions(1)
        val revealed = revealFromDeck(4)
        for (card in revealed) if (card.isVictory) game.move(card, hand)
        putOnDeckInOrder("Put the rest back on your deck", revealed.toList())
    }
}

object SecretChamber : CardDef("Secret Chamber", 2), Action, AttackReaction {
    override suspend fun Play.effect() {
        val discarded = discardFromHand(
            0, ANY_NUMBER,
            prompt = "Discard any number of cards for +\$1 each")
        plusCoins(discarded.size)
    }

    override suspend fun PlayerScope.reactToAttack(attack: Play): Boolean {
        draw(2)
        val toTop = chooseCards(
            "Put 2 cards from your hand onto your deck",
            hand, Purpose.TOP_DECK, 2, 2)
        putOnDeckInOrder("Put them on your deck", toTop)
        return false
    }
}

object Tribute : CardDef("Tribute", 5), Action {
    override suspend fun Play.effect() {
        val left = others.firstOrNull() ?: return
        val revealed = left.revealFromDeck(2)
        val differentCards = revealed.distinctBy { it.def } // one of each name
        left.discardAll(revealed)
        for (card in differentCards) {
            if (card.isAction) plusActions(2)
            if (card.isTreasure) plusCoins(2)
            if (card.isVictory) plusCards(2)
        }
    }
}

val INTRIGUE_FIRST_EDITION: List<CardDef> = listOf(Coppersmith, GreatHall, Saboteur, Scout, SecretChamber, Tribute)
