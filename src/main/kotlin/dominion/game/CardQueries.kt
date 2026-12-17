package dominion.game

/**
 * Questions card code asks about cards: `gained.isAction`, `card.isDuration`. Card code runs in
 * scopes that implement this ([PlayerScope], and so [Play] and [Turn]; [OngoingScope]), so these
 * read like the card's text wherever it's written.
 *
 * They're member extensions of a scope rather than plain extensions on [Card] because a
 * card's types aren't always its printed ones: the kingdom can add some (with Charlatan, Curses
 * are Treasures too), and some effects change them while they last (Inheritance makes your
 * Estates Actions too). A card doesn't know the game it's in, but a scope does, so these ask
 * the game ([Game.typesOf]).
 *
 * Ask these for "is it an Action?". Kotlin's `card.def is Treasure` asks something else: whether
 * the card's code implements [Treasure], which is for using its members
 * (`coinValue`).
 *
 * The [CardDef] versions are for cards not yet in the game, offered by name (a Supply pile's
 * filter). What the kingdom adds applies to them too: with Charlatan, a Curse in the Supply is a
 * Treasure.
 */
interface CardQueries {
	val game: Game

	val Card.isAction: Boolean get() = isType(CardType.ACTION)
	val Card.isTreasure: Boolean get() = isType(CardType.TREASURE)
	val Card.isVictory: Boolean get() = isType(CardType.VICTORY)
	val Card.isCurse: Boolean get() = isType(CardType.CURSE)
	val Card.isAttack: Boolean get() = isType(CardType.ATTACK)
	val Card.isDuration: Boolean get() = isType(CardType.DURATION)
	val Card.isReaction: Boolean get() = isType(CardType.REACTION)
	val Card.isCommand: Boolean get() = isType(CardType.COMMAND)
	val Card.isCastle: Boolean get() = isType(CardType.CASTLE)
	val Card.isNight: Boolean get() = isType(CardType.NIGHT)

	/** The one place a card in the game is asked its types: what the game says they are now. */
	fun Card.isType(type: CardType): Boolean = game.isType(this, type)

	/** All its types in this game, for counting them (Courtier). */
	val Card.types: Set<CardType> get() = game.typesOf(this)

	val CardDef.isAction: Boolean get() = game.isType(this, CardType.ACTION)
	val CardDef.isTreasure: Boolean get() = game.isType(this, CardType.TREASURE)
	val CardDef.isVictory: Boolean get() = game.isType(this, CardType.VICTORY)
	val CardDef.isCurse: Boolean get() = game.isType(this, CardType.CURSE)
	val CardDef.isAttack: Boolean get() = game.isType(this, CardType.ATTACK)
	val CardDef.isDuration: Boolean get() = game.isType(this, CardType.DURATION)
	val CardDef.isReaction: Boolean get() = game.isType(this, CardType.REACTION)
	val CardDef.isCommand: Boolean get() = game.isType(this, CardType.COMMAND)
	val CardDef.isCastle: Boolean get() = game.isType(this, CardType.CASTLE)
	val CardDef.isNight: Boolean get() = game.isType(this, CardType.NIGHT)
}

/** [CardQueries] with nothing else around them, for engine code that hands them on (a cost change). */
internal class GameQueries(override val game: Game) : CardQueries
