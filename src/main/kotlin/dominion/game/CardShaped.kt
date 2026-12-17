package dominion.game

/**
 * Anything printed on something card-shaped, as a definition, with its [name]: a card
 * ([CardDef]), an Event or Landmark ([Landscape]), a Boon, a Hex or a State. Not a [Card], one
 * physical copy in a game, which has its definition ([Card.def]). What asks a question is one of
 * these ([OptionChoice.asker]: Chancellor, Mountain Pass), so a client can word it by name.
 *
 * `sealed`, as [Landscape] is: its direct implementers are all in this package (the card
 * `object`s in `dominion.cards` are subclasses of them, which is allowed), so a `when` over a
 * `CardShaped` covers every kind without an `else`.
 */
sealed interface CardShaped {
	val name: String
}
