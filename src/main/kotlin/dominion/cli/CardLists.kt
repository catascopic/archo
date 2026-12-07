package dominion.cli

import dominion.card.CardDef
import dominion.game.CardInstance
import dominion.game.Game

/** "Smithy, Copper x3, Estate": Actions first, then Treasures, then the rest, most expensive first. */
fun grouped(game: Game, cards: Iterable<CardInstance>): String =
	cards.map { it.def }.sortedWith(displayOrder(game)).groupingBy { it }.eachCount().entries
		.joinToString { (def, count) -> if (count == 1) def.name else "${def.name} x$count" }

/** The order cards are listed in: by type (in printed order: Action, Treasure, Victory, …), then by cost. */
fun displayOrder(game: Game): Comparator<CardDef> =
	compareBy({ game.typesOf(it).first().ordinal }, { -game.costOf(it) }, { -game.potionsIn(it) }, { it.name })
