package dominion.remote

import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.EVERY_CARD
import dominion.game.Boon
import dominion.game.Card
import dominion.game.CardDef
import dominion.game.CardShaped
import dominion.game.Offer
import dominion.game.PileForToken
import dominion.game.SupplyPile
import kotlinx.serialization.Serializable

/**
 * What an option is, as data, besides its label (the card's own words for it): a client with
 * words of its own looks its own up by this. [kind] says what sort of thing it is:
 *
 *  - `"choice"`: one of a card's own choices (an `enum class Choice` in the card): [name] is the
 *    constant ("COINS"), [group] the enum's name ("Choice": a card with two kinds of choice has
 *    two), and [card] the card (or Event or Landmark) it belongs to, if it's in one. Together
 *    they name the option for good: `Minion`, `Choice`, `COINS`.
 *  - `"card"`: a card, by [name] (in a response window, the card a response comes from, whether it's shown as the
 *    card or in its own words); `"pile"`: a Supply pile, by [name]; `"boon"`: a Boon, by [name] (Druid's).
 *  - `"yesNo"`: [name] is `"yes"` or `"no"`, and [card] the card asking.
 *  - `"none"`: none of the above, where that's an option (a Reaction not revealed).
 *  - `"other"`: anything else, which a client can show only by its label (an Embargo token to use).
 */
@Serializable
data class OptionKey(val kind: String, val name: String? = null, val card: String? = null, val group: String? = null)

/**
 * The card, Event or Landmark each class in the game is (`Minion`'s own class is the Kotlin object),
 * so that an enum declared inside one can say whose it is. `javaClass` is Kotlin's `getClass()`.
 */
private val OWNERS: Map<Class<*>, String> by lazy {
	// The three lists' common type is CardShaped, so one `associate` makes the map from all of them.
	(EVERY_CARD + ALL_EVENTS + ALL_LANDMARKS).associate { it.javaClass to it.name }
}

/** The key of an option's [value], the thing the card code chose it by ([dominion.game.Option.value]). */
internal fun optionKey(value: Any?, asker: CardShaped? = null): OptionKey = when (value) {
	null -> OptionKey("none")
	// An enum constant can have a body, which makes its class a subclass of the enum: the enum is then the superclass.
	is Enum<*> -> {
		val enum = if (value.javaClass.isEnum) value.javaClass else value.javaClass.superclass
		OptionKey("choice", name = value.name, card = enum.enclosingClass?.let(OWNERS::get), group = enum.simpleName)
	}
	is Card -> OptionKey("card", name = value.def.name)
	// A response window's: the card it comes from, however it's shown; or for a rule's, what it's named after, if it's
	// a card (Changeling's exchange) or a Boon. An Embargo token's is "other": it's named after the token, not a card.
	is Offer -> value.response.source?.let { OptionKey("card", name = it.def.name) } ?: when (val asker = value.response.asker?.takeIf { it.name == value.response.label }) {
		is CardDef -> OptionKey("card", name = asker.name)
		is Boon -> OptionKey("boon", name = asker.name)
		else -> OptionKey("other")
	}
	is CardDef -> OptionKey("card", name = value.name)
	is SupplyPile -> OptionKey("pile", name = value.name)
	is PileForToken -> OptionKey("pile", name = value.pile.name)
	is Boolean -> OptionKey("yesNo", name = if (value) "yes" else "no", card = asker?.name)
	is Boon -> OptionKey("boon", name = value.name)
	else -> OptionKey("other")
}
