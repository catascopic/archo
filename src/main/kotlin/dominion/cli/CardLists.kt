package dominion.cli

import dominion.card.CardDef
import dominion.game.CardInstance
import dominion.game.Game

/** "Smithy, Copper x3, Estate": Actions first, then Treasures, then the rest, most expensive first. */
fun grouped(game: Game, cards: Iterable<CardInstance>): String =
    cards.map { it.def }.sortedWith(displayOrder(game)).groupingBy { it }.eachCount().entries
        .joinToString { (def, count) -> if (count == 1) def.name else "${def.name} x$count" }

/** The order cards are listed in: by type (as printed: Action, Treasure, Victory, …), then by cost. */
fun displayOrder(game: Game): Comparator<CardDef> =
    compareBy({ it.types.first().ordinal }, { -game.costOf(it) }, { it.name })
