package dominion.game

/**
 * Adventures' two tokens that work against their player, each kept as one of the player's
 * [Extension]s: what the game reads when they get +$ ([Turn.giveBonus]) or draw ([Game.draw]).
 * Rules § IV, "Adventures tokens", and each token's own entry.
 */
enum class MinusToken { COIN, CARD }

/**
 * A player's −$1 token (Bridge Troll; Ball later). While they have it, the next time they get +$
 * (+$1 or more: from a card, a Treasure or a Coffers token, on anyone's turn) they get $1 less,
 * and it goes back. +$0 leaves it. Taking it again while they have it does nothing.
 */
class MinusCoinToken : Extension {
	var held = false
		internal set

	override fun shown() = if (held) "-\$1 token: taken (\$1 off the next +\$)" else null
}

/**
 * A player's −1 Card token (Relic; Raid and Borrow later). While it's on their deck, the next time
 * they're told to draw (+Cards, "draw", Clean-up's new hand), they remove it instead of drawing
 * the first card, even with no cards to draw. Revealing or looking at cards leaves it. Putting it
 * there again while it's there does nothing.
 */
class MinusCardToken : Extension {
	var onDeck = false
		internal set

	override fun shown() = if (onDeck) "-1 Card token: on the deck (one card fewer at the next draw)" else null
}
