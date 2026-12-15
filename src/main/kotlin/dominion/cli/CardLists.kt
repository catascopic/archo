package dominion.cli

import dominion.game.CardDef
import dominion.game.Card
import dominion.game.Game

/**
 * "Smithy, Copper x3, Estate": Actions first, then Treasures, then the rest, most expensive first.
 * Names are in [colors].
 */
fun grouped(game: Game, cards: Iterable<Card>, colors: NameColors = NameColors.OFF): String =
	cards.map { it.def }.sortedWith(displayOrder(game)).groupingBy { it }.eachCount().entries
		.joinToString { (def, count) -> colors.paint(def) + if (count == 1) "" else " x$count" }

/** The order cards are listed in: by first type, in printed order (Action, Treasure, Victory, …), then by cost. */
fun displayOrder(game: Game): Comparator<CardDef> =
	compareBy({ game.typesOf(it).first().precedence }, { -game.costOf(it).coins }, { -game.costOf(it).potions }, { -game.costOf(it).debt }, { it.name })
