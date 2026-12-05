package dominion.cli

import dominion.card.CardDef
import dominion.cards.*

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

    Baron to "+1 Buy. You may discard an Estate for +\$4; if you don't, gain an Estate.",
    Bridge to "+1 Buy, +\$1. Everything costs \$1 less this turn.",
    Conspirator to "+\$2. If this is at least your 3rd Action played this turn, +1 Card and +1 Action.",
    Courtier to "Reveal a card from your hand. Choose one different bonus per type it has: +1 Action, +1 Buy, +\$3, or gain a Gold.",
    Courtyard to "+3 Cards. Put a card from your hand on top of your deck.",
    Diplomat to "+2 Cards; +2 Actions if your hand is then 5 cards or fewer. Reacts to Attacks from a hand of 5+: draw 2, then discard 3.",
    Duke to "1 VP for each Duchy you have.",
    Farm to "\$2 and 2 VP.",
    Ironworks to "Gain a card costing up to \$4. Bonus by its type: Action +1 Action, Treasure +\$1, Victory +1 Card.",
    Lurker to "+1 Action. Either trash an Action from the Supply, or gain an Action from the trash.",
    Masquerade to "+2 Cards. Everyone with cards in hand passes one to the left, at the same time. Then you may trash a card from your hand.",
    Mill to "+1 Card, +1 Action. You may discard 2 cards for +\$2. Worth 1 VP.",
    MiningVillage to "+1 Card, +2 Actions. You may trash this for +\$2.",
    Minion to "+1 Action. Either +\$2, or discard your hand for +4 Cards while others with 5+ cards do the same, drawing 4.",
    Nobles to "Either +3 Cards or +2 Actions. Worth 2 VP.",
    Patrol to "+3 Cards. Reveal your top 4 cards: Victory cards and Curses go to your hand, the rest back on top in any order.",
    Pawn to "Choose two different: +1 Card, +1 Action, +1 Buy, +\$1.",
    Replace to "Trash a card from your hand, gain one costing up to \$2 more. A gained Action or Treasure goes on your deck; a gained Victory card gives others a Curse.",
    SecretPassage to "+2 Cards, +1 Action. Put a card from your hand anywhere in your deck.",
    ShantyTown to "+2 Actions. Reveal your hand; with no Actions in it, +2 Cards.",
    Steward to "Choose one: +2 Cards, +\$2, or trash 2 cards from your hand.",
    Swindler to "+\$2. Others trash their top card and gain a card of the same cost that you pick.",
    Torturer to "+3 Cards. Others choose: discard 2 cards, or gain a Curse into their hand.",
    TradingPost to "Trash 2 cards from your hand; if you do, gain a Silver into your hand.",
    Upgrade to "+1 Card, +1 Action. Trash a card from your hand and gain one costing exactly \$1 more.",
    WishingWell to "+1 Card, +1 Action. Name a card and reveal your top card; if you guessed right, it goes to your hand.",

    Coppersmith to "Coppers make \$1 more this turn.",
    GreatHall to "+1 Card, +1 Action. Worth 1 VP.",
    Saboteur to "Others reveal cards from their deck until one costs \$3+, trash it, may gain one costing up to \$2 less, and discard the rest.",
    Scout to "+1 Action. Reveal your top 4 cards: Victory cards go to your hand, the rest back on top in any order.",
    SecretChamber to "Discard any number of cards for +\$1 each. Reacts to Attacks: +2 Cards, then put 2 cards from your hand on your deck.",
    Tribute to "The player to your left reveals and discards their top 2. For each different card: Action +2 Actions, Treasure +\$2, Victory +2 Cards.",

    DistantLands to "Put this on your Tavern mat. Worth 4 VP if it's on your Tavern mat at the end of the game, otherwise 0.",
    Watchtower to "Draw until you have 6 cards in hand. When you gain a card, you can reveal this from your hand to trash that card or put it onto your deck.",
    BorderVillage to "+1 Card, +2 Actions. When you gain this, gain a card costing less than it.",
    RoyalSeal to "\$2. While this is in play, when you gain a card, you may put it onto your deck.",
    SnowyVillage to "+1 Card, +4 Actions, +1 Buy. For the rest of this turn, any more +Actions you'd get are ignored.",
    BandOfMisfits to "Play an Action card from the Supply that costs less than this, without taking it (not a Command or Duration).",
)

fun summaryOf(card: CardDef): String = SUMMARIES[card] ?: "(no summary yet)"
