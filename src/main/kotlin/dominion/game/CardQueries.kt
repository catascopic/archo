package dominion.game

import dominion.card.CardDef
import dominion.card.CardType

/**
 * Questions card code asks about cards: `gained.isAction`, `card.isDuration`. Card code runs in
 * scopes that implement this ([PlayerScope], and so [Play] and [Turn]; [OngoingScope]), so these
 * read like the card's text wherever it's written.
 *
 * They're member extensions of a scope rather than plain extensions on [CardInstance] because a
 * card's types won't always be its printed ones: some effects change them while they last
 * (Inheritance makes your Estates Actions too). A card doesn't know the game it's in, but a
 * scope does, so when such an effect arrives, only these getters change, not every card that
 * asks. Today they read the printed types.
 *
 * Ask these for "is it an Action?". Kotlin's `card.def is Treasure` asks something else: whether
 * the card's code implements [dominion.card.Treasure], which is for using its members
 * (`coinValue`).
 *
 * The [CardDef] versions are for cards not yet in the game, offered by name (a Supply pile's
 * filter): nothing can have changed their types.
 */
interface CardQueries {
    val game: Game

    val CardInstance.isAction: Boolean get() = isType(CardType.ACTION)
    val CardInstance.isTreasure: Boolean get() = isType(CardType.TREASURE)
    val CardInstance.isVictory: Boolean get() = isType(CardType.VICTORY)
    val CardInstance.isCurse: Boolean get() = isType(CardType.CURSE)
    val CardInstance.isAttack: Boolean get() = isType(CardType.ATTACK)
    val CardInstance.isDuration: Boolean get() = isType(CardType.DURATION)
    val CardInstance.isReaction: Boolean get() = isType(CardType.REACTION)
    val CardInstance.isCommand: Boolean get() = isType(CardType.COMMAND)

    /** The one place a card in the game is asked its types. Later: what the game says they are now. */
    fun CardInstance.isType(type: CardType): Boolean = def.isType(type)

    val CardDef.isAction: Boolean get() = isType(CardType.ACTION)
    val CardDef.isTreasure: Boolean get() = isType(CardType.TREASURE)
    val CardDef.isVictory: Boolean get() = isType(CardType.VICTORY)
    val CardDef.isCurse: Boolean get() = isType(CardType.CURSE)
    val CardDef.isAttack: Boolean get() = isType(CardType.ATTACK)
    val CardDef.isDuration: Boolean get() = isType(CardType.DURATION)
    val CardDef.isReaction: Boolean get() = isType(CardType.REACTION)
    val CardDef.isCommand: Boolean get() = isType(CardType.COMMAND)
}
