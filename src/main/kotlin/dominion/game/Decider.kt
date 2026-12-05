package dominion.game

/**
 * What a card choice is for. The prompt is for people; this is for bots (and later the UI),
 * so they don't have to parse English to know whether picking a card is good or bad for them.
 */
enum class Purpose {
    PLAY, BUY, GAIN, TRASH, DISCARD, TOP_DECK, REVEAL,

    /** Giving a card to another player (Masquerade). */
    PASS,

    /** Choosing a card someone else will gain (Swindler). */
    GIVE,

    /** Choosing a Reaction to reveal (Moat, Diplomat), or none to stop reacting. */
    REACT,
}

/** A request to pick between [min] and [max] of [options]. */
data class CardChoice(
    val prompt: String,
    val purpose: Purpose,
    val options: List<CardInstance>,
    val min: Int,
    val max: Int,
    /**
     * The card the choice is about, if it isn't one of the options: the gained card a Watchtower
     * would move. Lets a bot judge the choice without reading the prompt.
     */
    val subject: CardInstance? = null,
)

/**
 * Whoever makes a player's decisions: a bot, a test script, or later a remote client.
 *
 * Every method is `suspend`, so a decision can take as long as it needs (a person thinking,
 * a network round trip) without blocking a thread. The engine checks every answer, so a
 * decider can't make an illegal choice.
 */
interface Decider {
    suspend fun chooseCards(game: Game, player: PlayerState, choice: CardChoice): List<CardInstance>

    /** Returns the index of the chosen option. */
    suspend fun chooseOption(game: Game, player: PlayerState, prompt: String, options: List<String>): Int

    /**
     * Returns the indexes of exactly [count] different options, chosen together ("Choose two",
     * Pawn; "one per type", Courtier). The choices are made before any of them happens.
     */
    suspend fun chooseOptions(game: Game, player: PlayerState, prompt: String, options: List<String>, count: Int): List<Int>

    /** Returns the same cards, ordered from the one that should end up on top downwards. */
    suspend fun orderCards(game: Game, player: PlayerState, prompt: String, cards: List<CardInstance>): List<CardInstance>
}

/** A player joining a game: a name and who makes their decisions. */
class Seat(val name: String, val decider: Decider)
