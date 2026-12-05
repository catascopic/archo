package dominion.cli

import dominion.card.CardDef
import dominion.cards.Artisan
import dominion.cards.Bandit
import dominion.cards.Bureaucrat
import dominion.cards.Cellar
import dominion.cards.Chapel
import dominion.cards.Copper
import dominion.cards.CouncilRoom
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Feast
import dominion.cards.Festival
import dominion.cards.Gardens
import dominion.cards.Gold
import dominion.cards.Harbinger
import dominion.cards.Laboratory
import dominion.cards.Library
import dominion.cards.Market
import dominion.cards.Merchant
import dominion.cards.Militia
import dominion.cards.Mine
import dominion.cards.Moat
import dominion.cards.Moneylender
import dominion.cards.Poacher
import dominion.cards.Province
import dominion.cards.Remodel
import dominion.cards.Sentry
import dominion.cards.Silver
import dominion.cards.Smithy
import dominion.cards.ThroneRoom
import dominion.cards.Vassal
import dominion.cards.Village
import dominion.cards.Witch
import dominion.cards.Workshop

/**
 * Short reminders of what each card does, for the console's `cards` command. They're summaries
 * for someone who knows the game, not the official wording; the card's code is what counts.
 */
private val SUMMARIES: Map<CardDef, String> = mapOf(
    Copper to "\$1.",
    Silver to "\$2.",
    Gold to "\$3.",
    Estate to "1 VP.",
    Duchy to "3 VP.",
    Province to "6 VP.",
    Curse to "-1 VP.",

    Artisan to "Gain a card costing up to \$5 into your hand, then put a card from your hand on top of your deck.",
    Bandit to "Gain a Gold. Others reveal their top 2 cards, trash a revealed Treasure other than Copper, and discard the rest.",
    Bureaucrat to "Gain a Silver onto your deck. Others put a Victory card from their hand onto their deck (or reveal a hand with none).",
    Cellar to "+1 Action. Discard any number of cards, then draw that many.",
    Chapel to "Trash up to 4 cards from your hand.",
    CouncilRoom to "+4 Cards, +1 Buy. Each other player draws a card.",
    Festival to "+2 Actions, +1 Buy, +\$2.",
    Gardens to "1 VP for every 10 cards you have (rounded down).",
    Harbinger to "+1 Card, +1 Action. You may put a card from your discard pile on top of your deck.",
    Laboratory to "+2 Cards, +1 Action.",
    Library to "Draw until you have 7 cards in hand. You may skip Actions as you draw them; they're discarded afterwards.",
    Market to "+1 Card, +1 Action, +1 Buy, +\$1.",
    Merchant to "+1 Card, +1 Action. The first Silver you play this turn makes \$1 more.",
    Militia to "+\$2. Others discard down to 3 cards in hand.",
    Mine to "You may trash a Treasure from your hand to gain a Treasure into your hand costing up to \$3 more.",
    Moat to "+2 Cards. When someone else plays an Attack, you can reveal this from your hand to be unaffected by it.",
    Moneylender to "You may trash a Copper from your hand for +\$3.",
    Poacher to "+1 Card, +1 Action, +\$1. Discard a card for each empty Supply pile.",
    Remodel to "Trash a card from your hand and gain a card costing up to \$2 more than it.",
    Sentry to "+1 Card, +1 Action. Look at your top 2 cards: trash or discard any of them, put the rest back in any order.",
    Smithy to "+3 Cards.",
    ThroneRoom to "You may play an Action card from your hand twice.",
    Vassal to "+\$2. Discard your top card; if it's an Action, you may play it.",
    Village to "+1 Card, +2 Actions.",
    Witch to "+2 Cards. Each other player gains a Curse.",
    Workshop to "Gain a card costing up to \$4.",
    Feast to "Trash this card. Gain a card costing up to \$5.",
)

fun summaryOf(card: CardDef): String = SUMMARIES[card] ?: "(no summary yet)"
