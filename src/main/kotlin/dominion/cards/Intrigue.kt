package dominion.cards

import dominion.card.Action
import dominion.card.AttackReaction
import dominion.card.CardDef
import dominion.card.CardType
import dominion.card.Treasure
import dominion.card.Victory
import dominion.game.MoveReason
import dominion.game.Placement
import dominion.game.CardInstance
import dominion.game.Play
import dominion.game.PlayerScope
import dominion.game.ScoringScope
import dominion.game.Purpose

// The kingdom cards of Intrigue (2nd edition), then the six removed in the 2nd edition.
// Same conventions as BaseSet.kt: bold bonuses use plusX, costs are read with costOf().
//
// For "choose one" cards, the options are listed in the order the card prints them.

object Baron : CardDef("Baron", 4), Action {
    override suspend fun Play.effect() {
        plusBuys(1)
        val estate = chooseCard("You may discard an Estate for +$4 (if you don't, you gain one)", hand, Purpose.DISCARD, optional = true) {
            it.def == Estate
        }
        if (estate != null && discard(estate)) plusCoins(4) else gain(Estate)
    }
}

object Bridge : CardDef("Bridge", 4), Action {
    override suspend fun Play.effect() {
        plusBuys(1)
        plusCoins(1)
        changeCostsThisTurn { _, cost -> cost - 1 } // `_` names a parameter we don't need
    }
}

object Conspirator : CardDef("Conspirator", 4), Action {
    override suspend fun Play.effect() {
        plusCoins(2)
        // Counts plays, not cards: a card played twice by Throne Room counts twice.
        if (turn.played.count { it.def.isType(CardType.ACTION) } >= 3) {
            plusCards(1)
            plusActions(1)
        }
    }
}

object Courtier : CardDef("Courtier", 5), Action {
    override suspend fun Play.effect() {
        val revealed = chooseCard("Reveal a card from your hand", hand, Purpose.REVEAL, optional = false) ?: return
        reveal(revealed)
        val options = listOf("+1 Action", "+1 Buy", "+\$3", "Gain a Gold")
        for (pick in chooseOptions("Choose one per type of ${revealed.def}", options, revealed.def.types.size)) {
            when (pick) {
                0 -> plusActions(1)
                1 -> plusBuys(1)
                2 -> plusCoins(3)
                else -> gain(Gold)
            }
        }
    }
}

object Courtyard : CardDef("Courtyard", 2), Action {
    override suspend fun Play.effect() {
        plusCards(3)
        chooseCard("Put a card from your hand onto your deck", hand, Purpose.TOP_DECK, optional = false)?.let { putOnDeck(it) }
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
        discardAll(chooseCards("Discard 3 cards", hand, Purpose.DISCARD, 3, 3))
        return false // Diplomat doesn't protect you from the Attack
    }
}

object Duke : CardDef("Duke", 5), Victory {
    override fun ScoringScope.victoryPoints(card: CardInstance) = count(Duchy)
}

/** Called Harem in older printings. */
object Farm : CardDef("Farm", 6), Treasure, Victory {
    override val coinValue = 2

    override val printedVictoryPoints = 2
}

object Ironworks : CardDef("Ironworks", 4), Action {
    override suspend fun Play.effect() {
        val gained = gainCard("Gain a card costing up to \$4") { costOf(it) <= 4 }?.card ?: return
        // A card with several types gets several bonuses (Farm: +$1 and +1 Card). They depend only
        // on what was gained, so they still come if Watchtower has trashed it since.
        if (gained.def.isType(CardType.ACTION)) plusActions(1)
        if (gained.def.isType(CardType.TREASURE)) plusCoins(1)
        if (gained.def.isType(CardType.VICTORY)) plusCards(1)
    }
}

object Lurker : CardDef("Lurker", 2), Action {
    override suspend fun Play.effect() {
        plusActions(1)
        val options = listOf("Trash an Action card from the Supply", "Gain an Action card from the trash")
        when (chooseOption("Choose one", options)) {
            0 -> {
                val supplyTops = game.supply.piles.mapNotNull { it.top }
                chooseCard(options[0], supplyTops, Purpose.TRASH, optional = false) { it.def.isType(CardType.ACTION) }
                    ?.let { trash(it) }
            }
            else -> chooseCard(options[1], game.trash, Purpose.GAIN, optional = false) { it.def.isType(CardType.ACTION) }
                ?.let { gain(it) }
        }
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
                val to = passers[(i + 1) % passers.size]
                val card = from.chooseCard("Pass a card to ${to.player}", from.hand, Purpose.PASS, optional = false)!!
                card to to.hand // `a to b` makes a Pair
            }
            // Passing isn't gaining: the card just moves to another player's hand. Its owner
            // changes with it, because ownership comes from the zone a card is in.
            for ((card, hand) in passes) game.move(card, hand, reason = MoveReason.PASS)
        }
        chooseCard("You may trash a card from your hand", hand, Purpose.TRASH, optional = true)?.let { trash(it) }
    }
}

object Mill : CardDef("Mill", 4), Action, Victory {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        if (hand.isEmpty() || !yesNo("Discard 2 cards for +\$2?")) return
        val discarded = chooseCards("Discard 2 cards", hand, Purpose.DISCARD, 2, 2)
        discardAll(discarded)
        if (discarded.size == 2) plusCoins(2) // with only 1 card in hand, you can discard it but get nothing
    }

    override val printedVictoryPoints = 1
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
        val options = listOf("+\$2", "Discard your hand, +4 Cards; others with 5+ cards in hand discard theirs and draw 4")
        when (chooseOption("Choose one", options)) {
            0 -> plusCoins(2)
            else -> {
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
}

object Nobles : CardDef("Nobles", 6), Action, Victory {
    override suspend fun Play.effect() {
        when (chooseOption("Choose one", listOf("+3 Cards", "+2 Actions"))) {
            0 -> plusCards(3)
            else -> plusActions(2)
        }
    }

    override val printedVictoryPoints = 2
}

object Patrol : CardDef("Patrol", 5), Action {
    override suspend fun Play.effect() {
        plusCards(3)
        val revealed = revealFromDeck(4)
        for (card in revealed) {
            if (card.def.isType(CardType.VICTORY) || card.def.isType(CardType.CURSE)) game.move(card, hand)
        }
        putOnDeckInOrder("Put the rest back on your deck", revealed.toList())
    }
}

object Pawn : CardDef("Pawn", 2), Action {
    override suspend fun Play.effect() {
        for (pick in chooseOptions("Choose two", listOf("+1 Card", "+1 Action", "+1 Buy", "+\$1"), 2)) {
            when (pick) {
                0 -> plusCards(1)
                1 -> plusActions(1)
                2 -> plusBuys(1)
                else -> plusCoins(1)
            }
        }
    }
}

object Replace : CardDef("Replace", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        val trashed = chooseCard("Trash a card from your hand", hand, Purpose.TRASH, optional = false) ?: return
        trash(trashed)
        val limit = costOf(trashed.def) + 2
        val gained = gainCard("Gain a card costing up to $$limit") { costOf(it) <= limit } ?: return
        val def = gained.card.def
        // Both can happen: a Farm goes onto your deck *and* gives out Curses. If a when-gain
        // ability (Watchtower) moved the card first, Replace has lost track of it and can't move it.
        if (def.isType(CardType.ACTION) || def.isType(CardType.TREASURE)) putOnDeck(gained)
        if (def.isType(CardType.VICTORY)) attack { gain(Curse) }
    }
}

object SecretPassage : CardDef("Secret Passage", 4), Action {
    override suspend fun Play.effect() {
        plusCards(2)
        plusActions(1)
        val card = chooseCard("Put a card from your hand anywhere in your deck", hand, Purpose.TOP_DECK, optional = false) ?: return
        val depth = if (deck.isEmpty()) 0 else {
            val places = (0..deck.size).map { above ->
                when (above) {
                    0 -> "On top"
                    deck.size -> "On the bottom"
                    1 -> "Under the top card"
                    else -> "Under the top $above cards"
                }
            }
            chooseOption("Where should ${card.def} go?", places)
        }
        game.move(card, deck, Placement.Under(depth))
    }
}

object ShantyTown : CardDef("Shanty Town", 3), Action {
    override suspend fun Play.effect() {
        plusActions(2)
        reveal(hand.toList())
        if (hand.none { it.def.isType(CardType.ACTION) }) plusCards(2)
    }
}

object Steward : CardDef("Steward", 3), Action {
    override suspend fun Play.effect() {
        when (chooseOption("Choose one", listOf("+2 Cards", "+\$2", "Trash 2 cards from your hand"))) {
            0 -> plusCards(2)
            1 -> plusCoins(2)
            else -> chooseCards("Trash 2 cards from your hand", hand, Purpose.TRASH, 2, 2).forEach { trash(it) }
        }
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
            val replacement = swindler.chooseFromSupply("Choose a card costing $$cost for $player to gain", Purpose.GIVE) {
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
            when (chooseOption("Choose one", listOf("Discard 2 cards", "Gain a Curse to your hand"))) {
                0 -> discardAll(chooseCards("Discard 2 cards", hand, Purpose.DISCARD, 2, 2))
                else -> gain(Curse, to = hand)
            }
        }
    }
}

object TradingPost : CardDef("Trading Post", 5), Action {
    override suspend fun Play.effect() {
        val trashed = chooseCards("Trash 2 cards from your hand", hand, Purpose.TRASH, 2, 2)
        trashed.forEach { trash(it) }
        if (trashed.size == 2) gain(Silver, to = hand)
    }
}

object Upgrade : CardDef("Upgrade", 5), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        val trashed = chooseCard("Trash a card from your hand", hand, Purpose.TRASH, optional = false) ?: return
        trash(trashed)
        val target = costOf(trashed.def) + 1
        gainCard("Gain a card costing exactly $$target") { costOf(it) == target }
    }
}

object WishingWell : CardDef("Wishing Well", 3), Action {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
        // You can name any card. Offering the Supply and your own cards covers every useful guess.
        val names = (game.supply.piles.mapNotNull { it.top?.def } + game.cardsOf(player).map { it.def }).distinct()
        val named = names[chooseOption("Name a card", names.map { it.name })]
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
        changeCoinValuesThisTurn { card, value -> if (card.def == Copper) value + 1 else value }
    }
}

object GreatHall : CardDef("Great Hall", 3), Action, Victory {
    override suspend fun Play.effect() {
        plusCards(1)
        plusActions(1)
    }

    override val printedVictoryPoints = 1
}

object Saboteur : CardDef("Saboteur", 5, CardType.ATTACK), Action {
    override suspend fun Play.effect() {
        attack {
            val revealed = newSetAsideZone("revealed")
            while (true) {
                val card = revealNextFromDeck(into = revealed) ?: break
                if (costOf(card.def) < 3) continue
                trash(card)
                val limit = costOf(card.def) - 2
                gainCard("You may gain a card costing up to $$limit", optional = true) { costOf(it) <= limit }
                break
            }
            discardAll(revealed)
        }
    }
}

object Scout : CardDef("Scout", 4), Action {
    override suspend fun Play.effect() {
        plusActions(1)
        val revealed = revealFromDeck(4)
        for (card in revealed) if (card.def.isType(CardType.VICTORY)) game.move(card, hand)
        putOnDeckInOrder("Put the rest back on your deck", revealed.toList())
    }
}

object SecretChamber : CardDef("Secret Chamber", 2), Action, AttackReaction {
    override suspend fun Play.effect() {
        val discarded = chooseCards("Discard any number of cards for +\$1 each", hand, Purpose.DISCARD)
        discardAll(discarded)
        plusCoins(discarded.size)
    }

    override suspend fun PlayerScope.reactToAttack(attack: Play): Boolean {
        draw(2)
        val toTop = chooseCards("Put 2 cards from your hand onto your deck", hand, Purpose.TOP_DECK, 2, 2)
        putOnDeckInOrder("Put them on your deck", toTop)
        return false
    }
}

object Tribute : CardDef("Tribute", 5), Action {
    override suspend fun Play.effect() {
        val left = others.firstOrNull() ?: return
        val revealed = left.revealFromDeck(2)
        val differentCards = revealed.map { it.def }.distinct()
        left.discardAll(revealed)
        for (card in differentCards) {
            if (card.isType(CardType.ACTION)) plusActions(2)
            if (card.isType(CardType.TREASURE)) plusCoins(2)
            if (card.isType(CardType.VICTORY)) plusCards(2)
        }
    }
}

val INTRIGUE_FIRST_EDITION: List<CardDef> = listOf(Coppersmith, GreatHall, Saboteur, Scout, SecretChamber, Tribute)
