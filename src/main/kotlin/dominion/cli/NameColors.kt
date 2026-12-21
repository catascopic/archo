package dominion.cli

import dominion.game.CardDef
import dominion.game.CardType
import dominion.game.Event
import dominion.game.Landmark
import dominion.game.Project

/**
 * What kind of thing a name is, which decides its color when the console prints it (`--colors`).
 * Each kind has its color as red, green and blue from 0 to 255.
 *
 * The first ten are the kinds of card, in the order that settles a card with several types: the
 * first one a card has wins, so a Treasure–Victory card is a Treasure. [of] does that. The rest are
 * things that aren't cards; nothing in the game uses them yet, but the palette is kept in one place.
 */
enum class NameKind(val red: Int, val green: Int, val blue: Int) {
	ACTION(160, 160, 160),
	TREASURE(240, 200, 40),
	VICTORY(70, 190, 90),
	CURSE(170, 90, 200),
	REACTION(80, 140, 240),
	DURATION(240, 140, 40),
	SHELTER(225, 70, 60),
	RUINS(150, 100, 60),
	RESERVE(210, 180, 140),
	NIGHT(74, 96, 107),

	EVENT(160, 160, 160),
	LANDMARK(70, 190, 90),
	BOON(250, 230, 80),
	HEX(170, 90, 200),
	STATE(160, 160, 160),
	PROJECT(245, 140, 190),
	ARTIFACT(170, 120, 80),
	WAY(140, 200, 245),
	ALLY(230, 210, 175),
	TRAIT(190, 160, 235),
	PROPHECY(70, 210, 220);

	/** The escape sequence that turns this color on: `ESC [ 38;2;r;g;b m`, a 24-bit foreground color. */
	val escape: String get() = "\u001B[38;2;$red;$green;${blue}m"

	companion object {
		/**
		 * The kind of [card], from the types printed on it. Not what the game makes of it:
		 * Charlatan's Curses are Treasures to the rules, but their name stays Curse-colored.
		 * `when` with no subject takes the first branch whose condition is true.
		 */
		fun of(card: CardDef): NameKind = of(card.types)

		/** The kind of a card, or of a Kingdom pile (Knights), with [types]. */
		fun of(types: Set<CardType>): NameKind = when {
			CardType.SHELTER in types -> SHELTER
			CardType.VICTORY in types -> VICTORY
			CardType.TREASURE in types -> TREASURE
			CardType.REACTION in types -> REACTION
			CardType.RUINS in types -> RUINS
			CardType.RESERVE in types -> RESERVE
			CardType.DURATION in types -> DURATION
			CardType.NIGHT in types -> NIGHT
			CardType.CURSE in types -> CURSE
			else -> ACTION
		}
	}
}

/**
 * Whether the console colors card names, chosen with `--colors`.
 *
 * Only a display choice, like [Symbols]; but the console asks for it where it lists cards (the
 * hand, the Supply, the option lines), rather than searching text for names, so messages and the
 * log stay plain.
 */
enum class NameColors {
	/** Names as they are. */
	OFF,

	/** Each name in its [NameKind]'s color. */
	ON;

	/** [text], which is about [card] (usually its name, maybe padded), in the card's color if colors are on. */
	fun paint(card: CardDef, text: String = card.name): String = paint(card.types, text)

	/** [text], which is about something with [types] (a Kingdom pile's name), colored as a card with them would be. */
	fun paint(types: Set<CardType>, text: String): String =
		if (this == ON) "${NameKind.of(types).escape}$text$RESET" else text

	/** [text], which is about [event], in the Events' color (the Actions' gray) if colors are on. */
	fun paint(event: Event, text: String = event.name): String = paint(NameKind.EVENT, text)

	fun paint(landmark: Landmark, text: String = landmark.name): String = paint(NameKind.LANDMARK, text)

	fun paint(project: Project, text: String = project.name): String = paint(NameKind.PROJECT, text)

	private fun paint(kind: NameKind, text: String): String = if (this == ON) "${kind.escape}$text$RESET" else text

	private companion object {
		const val RESET = "\u001B[0m"
	}
}
