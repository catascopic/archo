package dominion.cli

import dominion.game.CardInstance
import dominion.game.Deck
import dominion.game.FaceDownMat
import dominion.game.FaceUpZone
import dominion.game.Game
import dominion.game.GameEvent
import dominion.game.MoveReason
import dominion.game.PlayerId
import dominion.game.Placement
import dominion.game.PlayerMat
import dominion.game.SupplyPile

/**
 * Turns the game's event log into lines of text, as one player ([viewer]) would see the game:
 * their own moves read "You play Smithy", everyone else's "Bot plays Smithy". With no viewer,
 * every player is named.
 *
 * Only public information is shown. Draws are left out (you can't see what others draw), and
 * so are cards looked at privately or put back on a deck.
 *
 * Feed it every event, in order: it remembers the previous event and whose turn it is.
 */
class EventFormatter(private val game: Game, private val viewer: PlayerId? = null) {
    private var previous: GameEvent? = null
    private var turnPlayer: PlayerId? = null

    /** The card last gained, until something else is played: everyone saw it, so moving it can be shown. */
    private var justGained: CardInstance? = null

    /** The card last taken from the bottom of a deck (Pearl Diver), so where it goes next can be shown. */
    private var lookedAtFromBottom: CardInstance? = null

    /** One line for [event], or null if it isn't worth showing. */
    fun describe(event: GameEvent): String? {
        val text = when (event) {
            is GameEvent.TurnStarted -> {
                turnPlayer = event.player
                "\n=== Turn ${event.turnNumber}: ${nameOf(event.player)}${if (event.extra) " (extra turn)" else ""} ==="
            }
            is GameEvent.Played -> {
                justGained = null
                "  ${subject(event.player, "play", "plays")} ${event.card.def}" +
                    if (event.leftIn is SupplyPile) " from the Supply, leaving it there" else ""
            }
            is GameEvent.LaterAbilityResolved -> "  ${subject(event.player, "resolve", "resolves")} ${event.card.def} from last turn"
            is GameEvent.OngoingAbilityResolved -> "  ${subject(event.player, "resolve", "resolves")} ${event.card.def}"
            is GameEvent.Bought -> "  ${subject(event.player, "buy", "buys")} ${event.card}"
            is GameEvent.EmbargoTokenAdded ->
                "  ${subject(event.player, "put", "puts")} an Embargo token on the ${event.pile} pile (${event.total} there now)"
            is GameEvent.PirateShipTokenAdded ->
                "  ${subject(event.player, "add", "adds")} a Coin token to ${possessive(event.player)} Pirate Ship mat (${event.total} now)"
            is GameEvent.Revealed -> when {
                !event.wholeHand -> "  ${subject(event.player, "reveal", "reveals")} ${event.cards.joinToString { it.def.name }}"
                event.cards.isEmpty() -> "  ${subject(event.player, "reveal", "reveals")} an empty hand"
                else -> "  ${subject(event.player, "reveal", "reveals")} ${possessive(event.player)} hand: ${event.cards.joinToString { it.def.name }}"
            }
            is GameEvent.DeckPutIntoDiscardPile ->
                "  ${subject(event.player, "put", "puts")} ${possessive(event.player)} deck (${event.count} cards) into ${possessive(event.player)} discard pile"
            is GameEvent.Shuffled -> "  ${subject(event.player, "shuffle", "shuffles")}"
            is GameEvent.Moved -> describeMove(event)
        }
        previous = event
        return text
    }

    private fun describeMove(event: GameEvent.Moved): String? {
        // Trashing from the Supply (Lurker) involves no player's zone: it's the turn player doing it.
        val who = event.to.owner ?: event.from.owner ?: turnPlayer ?: return null
        val card = event.card.def
        if (event.reason == MoveReason.GAIN) justGained = event.card
        if (event.fromBottom) lookedAtFromBottom = event.card
        return when (event.reason) {
            // A bought card is gained right after the Bought event: one line is enough. (Not a
            // Curse an Embargo token gives first.)
            MoveReason.GAIN -> when {
                (previous as? GameEvent.Bought)?.card == card -> null
                event.from === game.trash -> "  ${subject(who, "gain", "gains")} $card from the trash"
                event.to is FaceUpZone -> "  ${subject(who, "gain", "gains")} $card, setting it aside"
                else -> "  ${subject(who, "gain", "gains")} $card"
            }
            MoveReason.TRASH ->
                "  ${subject(who, "trash", "trashes")} $card" + if (event.from is SupplyPile) " from the Supply" else ""
            // Discards in clean-up aren't interesting; discards forced by an Attack (Militia) are.
            MoveReason.DISCARD -> if (who == turnPlayer) null else "  ${subject(who, "discard", "discards")} $card"
            MoveReason.PASS -> describePass(event)
            MoveReason.RETURN -> "  ${subject(who, "return", "returns")} $card to the Supply"
            // Mats are public, and so is a card everyone just saw gained (Watchtower putting it on
            // a deck). Anything else put somewhere (back on a deck, Courtyard) may be hidden.
            MoveReason.PUT -> when {
                event.to is PlayerMat -> "  ${subject(who, "put", "puts")} $card on the ${event.to.name}"
                // Not from the hand: Artisan putting a card from your hand on your deck keeps which one secret.
                event.card == justGained && event.to is Deck && event.from !== game.player(who).hand -> "  ${subject(who, "put", "puts")} $card onto ${if (who == viewer) "your" else "their"} deck"
                // Everyone sees a card taken from the bottom of a deck and where it goes, but only
                // its owner sees which (Pearl Diver).
                event.from is Deck && event.fromBottom ->
                    if (who == viewer) "  You look at the bottom card of your deck, $card"
                    else "  ${subject(who, "look", "looks")} at the bottom card of their deck"
                event.card == lookedAtFromBottom && event.to is Deck ->
                    if (event.placement == Placement.Bottom) "  ${subject(who, "put", "puts")} it back on the bottom"
                    else "  ${subject(who, "put", "puts")} it on top of ${possessive(who)} deck"
                // From play, as everyone saw it (Treasury).
                event.from === game.player(who).inPlay && event.to is Deck ->
                    "  ${subject(who, "put", "puts")} $card onto ${if (who == viewer) "your" else "their"} deck"
                event.from is FaceUpZone && event.to === game.player(who).hand ->
                    "  ${subject(who, "put", "puts")} the set-aside $card into ${if (who == viewer) "your" else "their"} hand"
                // Taking cards back from a face-down mat: everyone sees how many, only the owner which.
                event.from is FaceDownMat && event.to === game.player(who).hand ->
                    if (who == viewer) "  You put $card from your ${event.from.name} into your hand"
                    else "  ${subject(who, "put", "puts")} a card from their ${event.from.name} into their hand"
                else -> null
            }
            // Face down: only the player who set it aside sees which card it is.
            MoveReason.SET_ASIDE -> when {
                event.to is FaceDownMat ->
                    if (who == viewer) "  You put $card on your ${event.to.name}"
                    else "  ${subject(who, "put", "puts")} a card on their ${event.to.name}"
                who == viewer -> "  You set aside $card"
                else -> "  ${subject(who, "set", "sets")} aside a card"
            }
            MoveReason.DRAW, MoveReason.PLAY -> null
        }
    }

    /** A passed card is seen only by the two players involved. */
    private fun describePass(event: GameEvent.Moved): String? {
        val from = event.from.owner ?: return null
        val to = event.to.owner ?: return null
        val card = event.card.def
        return when {
            viewer == null -> "  ${nameOf(from)} passes $card to ${nameOf(to)}"
            viewer == from -> "  You pass $card to ${nameOf(to)}"
            viewer == to -> "  ${nameOf(from)} passes you $card"
            else -> "  ${nameOf(from)} passes a card to ${nameOf(to)}"
        }
    }

    private fun nameOf(player: PlayerId) = if (player == viewer) "You" else game.player(player).name

    private fun possessive(player: PlayerId) = if (player == viewer) "your" else "their"

    /** "You play" or "Bot plays". */
    private fun subject(player: PlayerId, youVerb: String, theyVerb: String) =
        if (player == viewer) "You $youVerb" else "${game.player(player).name} $theyVerb"
}

/** Merges runs of the same line: three "You play Copper" lines become "You play Copper x3". */
fun collapseRepeats(lines: List<String>): List<String> {
    val result = mutableListOf<String>()
    var count = 0
    for ((i, text) in lines.withIndex()) {
        count += 1
        if (i == lines.lastIndex || lines[i + 1] != text) {
            result += if (count == 1) text else "$text x$count"
            count = 0
        }
    }
    return result
}
