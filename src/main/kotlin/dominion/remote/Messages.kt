package dominion.remote

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/*
 * The messages of remote play: what the server sends a player, and what the player sends back.
 * See IDEAS.md, "Remote play: the protocol". Each is JSON, its kind in "type".
 *
 * `@Serializable` has the serialization compiler plugin write the code that turns a class into
 * JSON and back, from its constructor's properties. A sealed interface whose subclasses are all
 * `@Serializable` is written with its subclass's `@SerialName` in the "type" field, and read back
 * as that subclass. Nothing here is the engine's own types: cards, zones and players are sent as
 * plain values ([SeenCard], [ZoneRef], seat numbers), so what's sent can't drag the game along.
 */

/** The protocol's version, sent in [ClientMessage.Hello] and [ServerMessage.Welcome]. Raise it when a message changes. */
const val PROTOCOL_VERSION = 38

/**
 * How messages are written: the kind in "type", values left out when they're null (a card nobody
 * saw), defaults written out so a client can rely on every other field, and fields a client
 * doesn't know about ignored when reading, so a newer client still works.
 */
val protocolJson = Json {
	classDiscriminator = "type"
	explicitNulls = false
	encodeDefaults = true
	ignoreUnknownKeys = true
}

/**
 * One game on a server with several ([ServerMessage.Games]): its number, its kingdom (and Events and Landmarks),
 * the people in it so far of the [seats] for people, its bots, whether it has started (then no one
 * else can join), whether cheats are on, and who has to allow an undo.
 */
@Serializable
data class GameSummary(
	val id: Int,
	val kingdom: List<String>,
	val events: List<String> = emptyList(),
	val landmarks: List<String> = emptyList(),
	val people: List<String>,
	val seats: Int,
	val bots: List<String> = emptyList(),
	val started: Boolean = false,
	val cheats: Boolean = false,
	val undo: UndoRule = UndoRule.FREE,
)

/**
 * How a game is set up, as data: the [kingdom] (a pile that isn't a card of the same name, Knights,
 * by its name), the cards chosen for extra piles by what each is for ("Bane" to "Pawn"), the
 * [events] and [landmarks], whether it's with Platinum and Colony and with Shelters, and the [seed]
 * that dealt it. The same fields as [ServerMessage.Welcome]'s, which sends them again at the start.
 */
@Serializable
data class SetupInfo(
	val kingdom: List<String>,
	val extraPiles: Map<String, String> = emptyMap(),
	val colonies: Boolean = false,
	val shelters: Boolean = false,
	val events: List<String> = emptyList(),
	val landmarks: List<String> = emptyList(),
	val seed: Int = 0,
)

/** A card the player can see: its id in this game, and its name. */
@Serializable
data class SeenCard(val id: Int, val name: String)

/**
 * The kinds of zone, so a client can tell a hand from a mat without reading names. [MOMENTARY] is
 * cards an effect has out for the moment, while someone decides what to do with them: its name
 * says how ("looking at", "revealed", "set aside" by Library). [SET_ASIDE] is cards set aside for
 * longer (Haven, Blockade).
 */
@Serializable
enum class ZoneKind { HAND, DECK, DISCARD, PLAY, TRASH, SUPPLY, PILE, MAT, SET_ASIDE, MOMENTARY }

/**
 * A zone: its kind, its name as the game has it ("Island mat", "set aside with Haven"), and whose it is (a seat).
 * [faceDown]: its cards are face down, which only their owner may look at (Haven, Native Village's mat).
 */
@Serializable
data class ZoneRef(val kind: ZoneKind, val name: String, val owner: Int? = null, val faceDown: Boolean = false)

/**
 * What something costs, as numbers for the client to show as it likes (protocol 17 stopped sending
 * "$4P"): $ ([coins]), Potions and Debt, as in the engine's `Cost`. Only the parts that aren't 0 are
 * written (`{"coins":4}`, `{"potions":1}`), except that a cost of nothing is `{"coins":0}`; a part
 * that's left out is 0.
 */
@Serializable(with = CostInfoSerializer::class)
data class CostInfo(val coins: Int = 0, val potions: Int = 0, val debt: Int = 0)

/** [CostInfo] as it's written: a part that's null isn't (`explicitNulls = false` in [protocolJson] leaves it out). */
@Serializable
private class CostInfoWire(val coins: Int? = null, val potions: Int? = null, val debt: Int? = null)

/**
 * Writes a [CostInfo] through [CostInfoWire], which leaves out what's 0. A `KSerializer` is how a class
 * says its own way of being turned into JSON and back, where `@Serializable` alone would write every
 * property; this one hands the work to a stand-in class that has the shape wanted ("surrogate" is the
 * name for that).
 */
object CostInfoSerializer : KSerializer<CostInfo> {
	override val descriptor: SerialDescriptor = CostInfoWire.serializer().descriptor

	override fun serialize(encoder: Encoder, value: CostInfo) {
		val nothing = value.coins == 0 && value.potions == 0 && value.debt == 0
		encoder.encodeSerializableValue(
			CostInfoWire.serializer(),
			CostInfoWire(value.coins.takeIf { it != 0 || nothing }, value.potions.takeIf { it != 0 }, value.debt.takeIf { it != 0 }),
		)
	}

	override fun deserialize(decoder: Decoder): CostInfo {
		val wire = decoder.decodeSerializableValue(CostInfoWire.serializer())
		return CostInfo(wire.coins ?: 0, wire.potions ?: 0, wire.debt ?: 0)
	}
}

/** What the server sends. */
@Serializable
sealed interface ServerMessage {
	/**
	 * The answer to a [ClientMessage.Hello]: the player has a place in the game, as [name]. Sending
	 * [token] in a later hello takes the place back, after a dropped connection.
	 */
	@Serializable
	@SerialName("seated")
	data class Seated(val name: String, val token: String) : ServerMessage

	/**
	 * From a server that hosts several games (`dominion hub`), to a client that said hello with a
	 * name: the games there are, to create one ([ClientMessage.CreateGame]) or join one
	 * ([ClientMessage.JoinGame]). Sent again whenever they change, until the client is in one: so
	 * one sent before the server read the client's choice can still come after it, before the
	 * answer ([Seated], or [Error] if the choice is refused).
	 */
	@Serializable
	@SerialName("games")
	data class Games(val games: List<GameSummary>) : ServerMessage

	/**
	 * Before the game: who has joined so far, and how many more players it's waiting for. Sent to
	 * each of them whenever it changes. In a game whose kingdom can be chosen ([GameSettings.reroll]),
	 * it also has the [setup] dealt so far and the [creator], who, once everyone is here
	 * ([waitingFor] is 0), sends [ClientMessage.Start] to play it or [ClientMessage.Reroll] for
	 * another; the game starts only then. Both are null in a game that starts as soon as it's full.
	 */
	@Serializable
	@SerialName("lobby")
	data class Lobby(val players: List<String>, val waitingFor: Int, val setup: SetupInfo? = null, val creator: String? = null) : ServerMessage

	/**
	 * Something the client sent couldn't be used at all: a line that isn't a message, or a hello
	 * that's refused (then the connection is closed). Replies that don't fit get [Rejected] instead.
	 */
	@Serializable
	@SerialName("error")
	data class Error(val reason: String) : ServerMessage

	/**
	 * Sent as the game starts, and again on a resume: who the player is (their seat), who's playing,
	 * and every card in the game. Also how the game was set up: the [kingdom], the cards chosen for
	 * extra piles, by what each is for ("Bane" to "Pawn"), and whether it's with Platinum and Colony,
	 * and with Shelters. A kingdom pile that isn't a card of the same name (Knights) is in the
	 * [kingdom] by its name, which the encyclopedia describes (its cost and types) as it does a card.
	 */
	@Serializable
	@SerialName("welcome")
	data class Welcome(
		val protocol: Int,
		val you: Int,
		val players: List<String>,
		/** The names of the game's cards, with the encyclopedia to say what they are. */
		val cards: List<String>,
		val kingdom: List<String> = emptyList(),
		val extraPiles: Map<String, String> = emptyMap(),
		val colonies: Boolean = false,
		val shelters: Boolean = false,
		/** The names of the game's Events (Adventures). */
		val events: List<String> = emptyList(),
		/** The names of the game's Landmarks (Empires). */
		val landmarks: List<String> = emptyList(),
		/** The names of the game's Boons (Nocturne), all twelve in a game with a Fate card (since protocol 32). */
		val boons: List<String> = emptyList(),
		/** The names of the game's Hexes (Nocturne), all twelve in a game with a Doom card (since protocol 33). */
		val hexes: List<String> = emptyList(),
		/** The names of the States the game's cards may give out (Nocturne), each side of a two-sided one (since protocol 33). */
		val states: List<String> = emptyList(),
		/** Whether cheats are on (`--cheat`): any player can [ClientMessage.Give] a card. */
		val cheats: Boolean = false,
		/** The seats of the bots: the other seats are people, who can keep the game waiting. */
		val bots: List<Int> = emptyList(),
		/** Who has to allow an undo ([UndoRequest]). */
		val undo: UndoRule = UndoRule.FREE,
	) : ServerMessage

	/**
	 * The game is waiting for the player in seat [player] to decide something. Sent to everyone
	 * else, after what has happened up to then.
	 */
	@Serializable
	@SerialName("waiting")
	data class Waiting(val player: Int) : ServerMessage

	/** What has happened since the last of these, as this player saw it. */
	@Serializable
	@SerialName("events")
	data class Events(val events: List<SeenEvent>) : ServerMessage

	/**
	 * A question for this player, numbered [id]: what to decide ([ask]), for whom ([player], a seat:
	 * someone else's, during a turn this player controls), how many Coffers they could spend and
	 * how much Debt they could pay off instead of answering, and the table as they see it now.
	 * [cards] are the names of the game's cards that the prompt and the options mention, for a client
	 * to color (protocol 16). [asker] (since protocol 35) is the name of what's asking: the card being
	 * played or whose ability or Reaction is resolving, the Event, Landmark, Boon, Hex or State; none for
	 * the engine's own questions (the turn's, a response window's).
	 * [timeline] is the timeline it's asked
	 * in: 0 at first, and one more with each undo, which plays the game again. The reply says it
	 * back ([ClientMessage.Reply.timeline]).
	 */
	@Serializable
	@SerialName("question")
	data class Question(
		val id: Int,
		val player: Int,
		val prompt: String,
		val coffers: Int,
		val ask: Ask,
		val view: PlayerView,
		val timeline: Int = 0,
		val debt: Int = 0,
		val cards: List<String> = emptyList(),
		val asker: String? = null,
	) : ServerMessage

	/** A reply to question [question] couldn't be used, and why. The question still stands, unless it's an old one. */
	@Serializable
	@SerialName("rejected")
	data class Rejected(val question: Int, val reason: String) : ServerMessage

	/**
	 * The game went back, as the player in seat [by] asked ([ClientMessage.Undo]). To them, [question]
	 * is the question they went back to, which comes next, asked again. To everyone else, it's the
	 * number their next question will have: their answers from that one on were taken back. Only
	 * the first [events] of the game's events still stand: the ones after them were undone, and
	 * what's sent from now on comes after the first [events].
	 */
	@Serializable
	@SerialName("undone")
	data class Undone(val question: Int, val events: Int, val by: Int) : ServerMessage

	/**
	 * The player in seat [by] asks to undo, in a game where others have to allow it
	 * ([GameSettings.undo]): request number [request], back to turn [turn], which takes back
	 * [takesBack] of this player's own replies (to the one it's sent to: the one asking too). Sent
	 * to every person, the one asking included, and again to one who comes back while it's open.
	 * [needed] more of the others have to allow it ([ClientMessage.UndoVote]). The game goes on
	 * meanwhile. If it's allowed, the undo is done ([Undone]); if not, or no one decides in time,
	 * everyone is told ([UndoRefused]).
	 */
	@Serializable
	@SerialName("undoRequest")
	data class UndoRequest(val request: Int, val by: Int, val turn: Int, val takesBack: Int, val needed: Int) : ServerMessage

	/**
	 * Undo request [request] ([UndoRequest]) is refused: by the seats in [refusedBy], or, if it's
	 * empty, because not enough allowed it in time.
	 */
	@Serializable
	@SerialName("undoRefused")
	data class UndoRefused(val request: Int, val refusedBy: List<Int> = emptyList()) : ServerMessage

	/**
	 * The game is over, as data for the client to word: how many [turns] it took, the seats of the
	 * [winners] (more than one for a tie that's still a tie after the fewest-turns rule), and each
	 * seat's [results], in seat order. The same for every player.
	 */
	@Serializable
	@SerialName("gameOver")
	data class GameOver(val turns: Int, val winners: List<Int>, val results: List<PlayerResult>) : ServerMessage {
		/** Each seat's score, in seat order. (A property without a stored value isn't in the JSON.) */
		val scores: List<Int> get() = results.map { it.score }
	}
}

/**
 * One player's result: their [score], where each VP of it came from ([sources], in no set order:
 * the client sorts them), and every card they ended with ([deck], by name, one for each card,
 * wherever it was).
 */
@Serializable
data class PlayerResult(val score: Int, val sources: List<ScoreSourceInfo>, val deck: List<String>)

/**
 * One source of a player's VP: [count] of [name], each worth [each] VP, [count] times [each] in all.
 * [kind] says what a name is, so a client can color it: a card's, a Landmark's, or "VP tokens".
 */
@Serializable
data class ScoreSourceInfo(val name: String, val kind: ScoreSourceKind, val count: Int, val each: Int)

/** What a [ScoreSourceInfo] is a source of. */
@Serializable
enum class ScoreSourceKind {
	@SerialName("card") CARD,
	@SerialName("landmark") LANDMARK,
	@SerialName("vpTokens") VP_TOKENS,
	/** A State that scores (Miserable), since protocol 33. */
	@SerialName("state") STATE,
}

/** What a player sends. */
@Serializable
sealed interface ClientMessage {
	/**
	 * An answer to question number [question], or Coffers spent instead of answering it. [timeline]
	 * is the question's own ([ServerMessage.Question.timeline]): a reply from an earlier timeline was
	 * to a question an undo took away, and is dropped, even if a question with the same number is
	 * asked now. (An interface's properties are like Java's abstract getters: each class has to give it,
	 * which these do with `override val` in their constructors.)
	 */
	@Serializable
	sealed interface Reply : ClientMessage {
		val question: Int
		val timeline: Int
	}

	/**
	 * Take back this player's replies from question [question] on, which they answered, and
	 * everyone else's given since: the game goes back to that question and asks it again
	 * ([ServerMessage.Undone], to everyone). It can be sent at any time, also while the game waits
	 * for someone else. Refused for a question not answered, with [ServerMessage.Rejected] for the
	 * question being asked, or [ServerMessage.Error] when none is. Where others have to allow it
	 * ([GameSettings.undo]), they're asked ([ServerMessage.UndoRequest]), and it's done only once
	 * enough have; one request at a time, so another while one is open is refused, as above.
	 */
	@Serializable
	@SerialName("undo")
	data class Undo(val question: Int) : ClientMessage

	/**
	 * The first thing a client sends: the [protocol] version it speaks, and either a [name] to join
	 * under or the [token] it was given ([ServerMessage.Seated]), to take its place back. A server
	 * with one game (`dominion serve`) seats a name at once; one with several (`dominion hub`) sends
	 * the games ([ServerMessage.Games]) to choose from. A token takes the player straight back to
	 * their game either way.
	 */
	/**
	 * Allow undo request [request] ([ServerMessage.UndoRequest]), or refuse it. A vote on a request
	 * that's no longer open (decided while it was on its way), a second vote, and one by the
	 * player asking, are ignored.
	 */
	@Serializable
	@SerialName("undoVote")
	data class UndoVote(val request: Int, val allow: Boolean) : ClientMessage

	@Serializable
	@SerialName("hello")
	data class Hello(val protocol: Int, val name: String? = null, val token: String? = null) : ClientMessage

	/**
	 * To a server with several games, after the hello: create a game with [settings], and join it.
	 * Settings that can't make a game are refused with [ServerMessage.Error], followed by the games
	 * ([ServerMessage.Games]) to choose again from. A game for one person and bots starts at once.
	 */
	@Serializable
	@SerialName("createGame")
	data class CreateGame(val settings: GameSettings) : ClientMessage

	/**
	 * In the lobby of a game whose kingdom can be chosen, from its creator only: deal another
	 * ([ServerMessage.Lobby] comes again, with it, to everyone). Refused with [ServerMessage.Error]
	 * for anyone else, once the game has started, and where the seed was fixed, which deals one kingdom.
	 */
	@Serializable
	@SerialName("reroll")
	data object Reroll : ClientMessage

	/**
	 * In the lobby of a game whose kingdom can be chosen, from its creator only, once everyone is
	 * here: play the kingdom shown. Refused with [ServerMessage.Error] while others are still to come.
	 */
	@Serializable
	@SerialName("start")
	data object Start : ClientMessage

	/** To a server with several games, after the hello: join game [game] ([GameSummary.id]). Refused, as [CreateGame] is, if it can't be. */
	@Serializable
	@SerialName("joinGame")
	data class JoinGame(val game: Int) : ClientMessage

	/** Cards, by id: the ones chosen ([Ask.Cards]), or all of them in order, top first ([Ask.Order]). */
	@Serializable
	@SerialName("cards")
	data class Cards(override val question: Int, val cards: List<Int>, override val timeline: Int = 0) : Reply

	/** One option, by its index ([Ask.Option]). */
	@Serializable
	@SerialName("option")
	data class Option(override val question: Int, val index: Int, override val timeline: Int = 0) : Reply

	/** A number ([Ask.Amount]), or null to pass where that's allowed. */
	@Serializable
	@SerialName("amount")
	data class Amount(override val question: Int, val amount: Int?, override val timeline: Int = 0) : Reply

	/** An amount of $ and Potions ([Ask.Payment]). */
	@Serializable
	@SerialName("payment")
	data class Payment(override val question: Int, val coins: Int, val potions: Int = 0, override val timeline: Int = 0) : Reply

	/** Several options, by index ([Ask.Options]). */
	@Serializable
	@SerialName("options")
	data class Options(override val question: Int, val indexes: List<Int>, override val timeline: Int = 0) : Reply

	/** Yes or no ([Ask.YesNo]). */
	@Serializable
	@SerialName("yesNo")
	data class YesNo(override val question: Int, val yes: Boolean, override val timeline: Int = 0) : Reply

	/** A card's name ([Ask.Name]): any card, not only a suggested one. */
	@Serializable
	@SerialName("name")
	data class Name(override val question: Int, val name: String, override val timeline: Int = 0) : Reply

	/**
	 * What to buy ([Ask.Buy]): the card with id [card], or the Event named [event], or neither to
	 * stop buying. Not both.
	 */
	@Serializable
	@SerialName("buy")
	data class Buy(override val question: Int, val card: Int? = null, val event: String? = null, override val timeline: Int = 0) : Reply

	/** Spend [count] Coffers for +$1 each instead of answering: the question is then asked again, with a new number. */
	@Serializable
	@SerialName("spendCoffers")
	data class SpendCoffers(override val question: Int, val count: Int, override val timeline: Int = 0) : Reply

	/** Pay $[count] to pay off that much Debt instead of answering: the question is then asked again, with a new number. */
	@Serializable
	@SerialName("payOffDebt")
	data class PayOffDebt(override val question: Int, val count: Int, override val timeline: Int = 0) : Reply

	/**
	 * A cheat, for testing, in a game whose server was started with `--cheat` ([ServerMessage.Welcome.cheats]):
	 * put the top card of the pile of [card] (a card's name, any case, or a pile's) into the hand
	 * of the player in seat [player], or on top of their [deck], instead of answering. The question
	 * is then asked again, with a new number, as after spending Coffers.
	 */
	@Serializable
	@SerialName("give")
	data class Give(override val question: Int, val player: Int, val card: String, val deck: Boolean = false, override val timeline: Int = 0) : Reply

	/**
	 * A cheat, for testing, in a game whose server was started with `--cheat`: end the game, instead
	 * of answering. It's over when the turn is, as when a pile runs out. The question is then asked
	 * again, with a new number.
	 */
	@Serializable
	@SerialName("endGame")
	data class EndGame(override val question: Int, override val timeline: Int = 0) : Reply
}

/**
 * What a question asks, one kind for each way the engine asks ([dominion.game.Decider]). A
 * `purpose` or `why` is the engine's name for what the choice is for ("TRASH", "BLOCK_GAIN"),
 * for a client that wants to judge it without reading the prompt.
 */
@Serializable
sealed interface Ask {
	/**
	 * Choose between [min] and [max] of [options], or none if [optional]. Reply with
	 * [ClientMessage.Cards]. [rule] is what the cards chosen must also be together, by name, or
	 * left out for nothing more: `"differentNames"`, no two with the same name (Pilgrimage). A
	 * reply that breaks it is rejected, as one with too many cards is. [words] (since protocol 37) are the
	 * card's own words for the whole prompt, where nothing general says it (then there's no [wording]).
	 *
	 * [step] (since protocol 34) says which of the engine's own questions it is, for a client to word: "actionPhase"
	 * (play an Action card), "treasures" (play Treasures), "buy" (buy a card, with the $ in the view's turn),
	 * "playFirst" (which card to play first), "discardOrPutBack" (Spy's: discard the revealed card, or not to put it
	 * back; the zone's owner is whose it is) or "react" (in a response window, which of the abilities resolves next,
	 * or, if [optional], whether to use one: [reactingTo] is what set it off). A card's question has none.
	 */
	@Serializable
	@SerialName("cards")
	data class Cards(
		val purpose: String,
		val options: List<OfferedCard>,
		val min: Int,
		val max: Int,
		val optional: Boolean,
		val subject: SeenCard? = null,
		val rule: String? = null,
		val wording: Wording? = null,
		/** Where all of [options] are, if they're all in one zone; if not, each says its own. */
		val zone: ZoneRef? = null,
		val step: String? = null,
		val reactingTo: ReactingTo? = null,
		val words: PhraseRef? = null,
	) : Ask

	/**
	 * Choose one of [options], the card's own words for each. [keys] says what each is, at the same place,
	 * for a client with words of its own ([OptionKey]); the card a choice is from is in its keys.
	 * Reply with [ClientMessage.Option]. The prompt is "Choose one" unless [ownPrompt] (since protocol 34):
	 * then the card asking wrote its own, which only the question's `prompt` has. [step] "react" is a
	 * response window's question among things that aren't all cards (an Embargo token's), with
	 * [reactingTo]; see [Cards]. [n] (since protocol 38; before, `numbers`, by name) is the number in the
	 * words of a card's choices, `{n}`, for a client that words them from the encyclopedia's `options` (Native
	 * Village's: how many cards are on its mat). [words] (since protocol 37) are the card's own words for its prompt,
	 * where it has some ([ownPrompt]); step "putDeckIntoDiscardPile" is "Put your deck into your discard pile?",
	 * yes or no (Chancellor's).
	 */
	@Serializable
	@SerialName("option")
	data class Option(
		val options: List<String>,
		val subject: SeenCard? = null,
		val keys: List<OptionKey> = emptyList(),
		val ownPrompt: Boolean = false,
		val step: String? = null,
		val reactingTo: ReactingTo? = null,
		val n: Int? = null,
		val words: PhraseRef? = null,
	) : Ask

	/**
	 * Choose [count] different ones of [options], together. Reply with [ClientMessage.Options]. The
	 * prompt is "Choose two" (for 2) unless [ownPrompt], as for [Option], with the card's [words].
	 */
	@Serializable
	@SerialName("options")
	data class Options(
		val options: List<String>,
		val count: Int,
		val subject: SeenCard? = null,
		val keys: List<OptionKey> = emptyList(),
		val ownPrompt: Boolean = false,
		val words: PhraseRef? = null,
	) : Ask

	/**
	 * Yes or no, where yes does [purpose] to [card]. "EXCHANGE" (since protocol 30) is Changeling's: exchange [card]
	 * for a Changeling. [suffix] (since protocol 37) is what the card adds after the question, in its own words
	 * ("Trash Pixie to receive The Sun's Gift twice?"). Reply with [ClientMessage.YesNo].
	 */
	@Serializable
	@SerialName("yesNo")
	data class YesNo(val purpose: String, val card: SeenCard, val suffix: PhraseRef? = null) : Ask

	/**
	 * How many: a number from [least] to [most], or with [canPass], null to pass (a bid, where
	 * passing isn't bidding 0). Reply with [ClientMessage.Amount].
	 */
	@Serializable
	@SerialName("amount")
	data class Amount(
		val least: Int,
		val most: Int,
		val canPass: Boolean = false,
		val subject: SeenCard? = null,
		/** What for: "bid", "payDebt", "spendCoffers", "deckPlace" (how many cards go above the subject being put into the deck) or "other". */
		val purpose: String = "other",
		/** For a bid, the high bid so far and the seat that made it; none if no one has bid. */
		val highBid: Int? = null,
		val highBidder: Int? = null,
		/** What's asking, where [purpose] doesn't say: a bid's (Mountain Pass). Since protocol 34. */
		val card: String? = null,
	) : Ask

	/**
	 * How much $ and Potions to pay (to overpay): from none up to [coins] $ and [potions]
	 * Potions, each. Reply with [ClientMessage.Payment].
	 */
	@Serializable
	@SerialName("payment")
	data class Payment(val coins: Int, val potions: Int, val subject: SeenCard? = null, val purpose: String = "overpay") : Ask

	/** Name a card, any card; [suggestions] are those that could make a difference. [about] is the seat it affects, [why] says how, and [card] is the card asking. Reply with [ClientMessage.Name]. */
	@Serializable
	@SerialName("name")
	data class Name(val why: String, val about: Int, val suggestions: List<String>, val card: String? = null) : Ask

	/**
	 * The Buy phase in a game with Events: one of [cards] or [events], or nothing to stop buying.
	 * Reply with [ClientMessage.Buy]. (Without Events, buying is an [Ask.Cards] with purpose "BUY".)
	 */
	@Serializable
	@SerialName("buy")
	data class Buy(val cards: List<OfferedCard>, val events: List<OfferedEvent>, val zone: ZoneRef? = null) : Ask

	/**
	 * Put [cards] in order, top first. Reply with [ClientMessage.Cards], all of them. [purpose] (since
	 * protocol 34) is "topDeck" (onto the deck), "putBack" (back onto it, the rest of what was revealed or
	 * looked at) or "other" (a card's own prompt).
	 */
	@Serializable
	@SerialName("order")
	data class Order(val cards: List<SeenCard>, val purpose: String = "other") : Ask
}

/**
 * What a card choice's prompt is worded from, so a client can word it its own way (the prompt is
 * still sent, as the server words it): which cards are [allowed], how many were asked for, and what
 * the card adds. `min` to `max` as the card asked: `max` is left out for any number, and isn't
 * how many there are to pick from (the ask's own `min` and `max` are). The words are:
 * the purpose's verb, the count and the cards ("a Treasure other than Copper", "up to 2 cards",
 * "any number of Coppers"), where they are (the options' zone), and the [suffix], in the card's own words
 * (since protocol 37; before, the server's text); for a choice
 * another player will carry out, [doneBy] is their name ("Choose a card from Bob's hand for Bob to discard");
 * for a gain, [to] is where the card goes: "hand", "deck" or "deckBottom", left out for the discard pile.
 * Discarding down to a hand size has [downTo] (since protocol 34): "Discard down to 3 cards in hand".
 */
@Serializable
data class Wording(
	val allowed: SpecInfo,
	val min: Int,
	val max: Int? = null,
	val suffix: PhraseRef? = null,
	val doneBy: String? = null,
	val to: String? = null,
	val downTo: Int? = null,
)

/**
 * Words of a card's own (since protocol 37), from the encyclopedia entry of the card [of] (or an Event's, a
 * Boon's...) under `words`, at [key], with what fills their placeholders (since protocol 38: before, three maps
 * of values by name). There are three, the same for every card:
 *  - [card], a card's name (or a Boon's, a Way's...): `{card}`;
 *  - [player], a player's seat: `{player}` is their name, or "you" for the player asked, and `{player:possessive}`
 *    "Bob's" or "your";
 *  - [n], a number: `{n}` is the number, `{$n}` the number as $ (the token `{$3}`), and `{n:card}` the number with
 *    a noun after it, plural unless it's 1 ("1 card", "0 cards").
 * A placeholder that starts the words is capitalized.
 */
@Serializable
data class PhraseRef(val of: String, val key: String, val card: String? = null, val player: Int? = null, val n: Int? = null)

/**
 * What set off a response window, for a question in one (step "react"): [kind] is what happened
 * ("attackPlayed", "cardPlayed", "cardBought", "cardGained", "cardTrashed", "cardDiscarded", "turnStarting",
 * "buyPhaseStarting", "buyPhaseEnded", "cleanUpStarting", "turnEnding", "turnEnded"), [player] the seat whose
 * doing or turn it was, and [cards] what it was about: the card played, bought or gained, or the cards
 * trashed or discarded together.
 */
@Serializable
data class ReactingTo(val kind: String, val player: Int, val cards: List<String> = emptyList())

/**
 * Which cards a choice allows (see [dominion.game.CardSpec]): a kind of card, then qualifiers. Of the
 * kinds, at most one is given and none means any card: any of the `types` ("Action", "Treasure": any of
 * them), a card that isn't of the `notType`, any of the `names`, or any card of a pile that has several
 * different cards (`pile`). The qualifiers narrow it: `costs` (all of them must hold), `except` (cards
 * left out by name), `exceptTypes` (types left out), `noCopyInPlay` (since protocol 37: "that you don't have
 * a copy of in play", by name, the player asked), and `where`, other conditions in the card's own words.
 * Types are as the game has them now, so with Charlatan a Curse is a Treasure.
 */
@Serializable
data class SpecInfo(
	val types: List<String>? = null,
	val notType: String? = null,
	val names: List<String>? = null,
	val pile: String? = null,
	val costs: List<CostConstraint> = emptyList(),
	val except: List<String> = emptyList(),
	val exceptTypes: List<String> = emptyList(),
	val noCopyInPlay: Boolean = false,
	val where: List<PhraseRef> = emptyList(),
)

/**
 * A limit on cost: `relation` is "upTo" (nothing above `limit` in any part), "exactly", "lessThan"
 * (not above, and not equal), or "between" (`low` to `high` in $, ends included, as Graverobber says it).
 */
@Serializable
data class CostConstraint(val relation: String, val limit: CostInfo? = null, val low: Int? = null, val high: Int? = null)

/**
 * A card offered in a choice: which, and where it is, if that isn't where the question says all
 * of them are ([Ask.Cards.zone]): only Hermit's, from two zones, say it each.
 */
@Serializable
data class OfferedCard(val id: Int, val name: String, val zone: ZoneRef? = null)

/** An Event offered to buy: its name. */
@Serializable
data class OfferedEvent(val name: String)

/** One event as the player saw it. Clients word the log from the data themselves (protocol 15 stopped sending lines of text). */
@Serializable
data class SeenEvent(val event: EventData)

/** What happened, as data: one kind for each of the engine's events ([dominion.game.GameEvent]). Players are seats. */
@Serializable
sealed interface EventData {
	@Serializable
	@SerialName("turnStarted")
	data class TurnStarted(val player: Int, val number: Int, val extra: Boolean, val controlledBy: Int? = null) : EventData

	/**
	 * A card moved; [card] is null if the player didn't see which. [placement] is where in [to] it
	 * went: "top", "bottom", or "under" [cardsAbove] cards. [together] is how many moved at once.
	 * [fromTop]: it was the top card of a pile only whose top card everyone sees (a discard pile), so
	 * everyone saw which card it was.
	 */
	@Serializable
	@SerialName("move")
	data class Move(
		val card: SeenCard?,
		val from: ZoneRef,
		val to: ZoneRef,
		val reason: String,
		val placement: String,
		val cardsAbove: Int? = null,
		val fromBottom: Boolean,
		val together: Int,
		val fromTop: Boolean = false,
	) : EventData

	/** [leftIn] is where it was played from and stayed (the Supply, for Band of Misfits). */
	@Serializable
	@SerialName("played")
	data class Played(val player: Int, val card: SeenCard, val leftIn: ZoneRef? = null) : EventData

	/** [eachTurn]: it happens at the start of every turn (Hireling), not once. */
	@Serializable
	@SerialName("laterAbilityResolved")
	data class LaterAbilityResolved(val player: Int, val card: SeenCard, val eachTurn: Boolean = false) : EventData

	@Serializable
	@SerialName("ongoingAbilityResolved")
	data class OngoingAbilityResolved(val player: Int, val card: SeenCard) : EventData

	/** [token]: "COIN" (the −$1 token) or "CARD" (the −1 Card token); [on]: taken or put on the deck, not used up. */
	@Serializable
	@SerialName("minusTokenChanged")
	data class MinusTokenChanged(val player: Int, val token: String, val on: Boolean) : EventData

	/** [overpaid] is how much more than its cost was paid, if any. */
	@Serializable
	@SerialName("bought")
	data class Bought(val player: Int, val card: String, val overpaid: CostInfo? = null) : EventData

	/** [event] is the Event's name. */
	@Serializable
	@SerialName("eventBought")
	data class EventBought(val player: Int, val event: String) : EventData

	/** A cheat (`--cheat`): [by] put a [card] from its pile into [to]'s hand, or on top of their [deck]. */
	@Serializable
	@SerialName("given")
	data class Given(val by: Int, val to: Int, val card: String, val deck: Boolean = false) : EventData

	/** A cheat (`--cheat`): [by] ended the game, which is over when the turn is. */
	@Serializable
	@SerialName("endedByCheat")
	data class EndedByCheat(val by: Int) : EventData

	/**
	 * [token]: "PLUS_CARD", "PLUS_ACTION", "PLUS_BUY", "PLUS_COIN", "MINUS_COST" or "TRASHING"; [label]: its
	 * name in words ("+1 Card token"); [pile]: the Supply pile it's on now.
	 */
	@Serializable
	@SerialName("pileTokenMoved")
	data class PileTokenMoved(val player: Int, val token: String, val pile: String, val label: String = "") : EventData

	@Serializable
	@SerialName("estateTokenMoved")
	data class EstateTokenMoved(val player: Int, val card: String) : EventData

	@Serializable
	@SerialName("embargoTokenAdded")
	data class EmbargoTokenAdded(val player: Int, val pile: String, val total: Int) : EventData

	@Serializable
	@SerialName("tradeRouteTokenMoved")
	data class TradeRouteTokenMoved(val pile: String, val total: Int) : EventData

	@Serializable
	@SerialName("pirateShipTokenAdded")
	data class PirateShipTokenAdded(val player: Int, val total: Int) : EventData

	/** A player's phase started: "action", "buy", "night" (since protocol 29, only in a game with Night cards) or "cleanUp". */
	@Serializable
	@SerialName("phaseStarted")
	data class PhaseStarted(val player: Int, val phase: String, val returning: Boolean = false) : EventData

	/** How many cards were drawn, after the moves that drew them (which name them for whoever saw them). */
	@Serializable
	@SerialName("drew")
	data class Drew(val player: Int, val count: Int) : EventData

	/** How many cards were taken from the top of a deck to look at, after the moves that took them (which name them for the one looking). */
	@Serializable
	@SerialName("lookedAt")
	data class LookedAt(val player: Int, val count: Int) : EventData

	/** [bonus] is "actions", "buys" or "coins". */
	@Serializable
	@SerialName("bonusGiven")
	data class BonusGiven(val player: Int, val bonus: String, val amount: Int) : EventData

	@Serializable
	@SerialName("optionsChosen")
	data class OptionsChosen(
		val player: Int,
		val options: List<String>,
		val cards: List<String> = emptyList(),
		/** What each option is ([OptionKey]), for a client with words of its own. */
		val keys: List<OptionKey> = emptyList(),
	) : EventData

	@Serializable
	@SerialName("cardNamed")
	data class CardNamed(val player: Int, val card: String) : EventData

	@Serializable
	@SerialName("vpTokensTaken")
	data class VpTokensTaken(val player: Int, val amount: Int, val total: Int, val from: String? = null, val landmark: String? = null) : EventData

	/** 1 VP moved from the [pile] pile to the Landmark [landmark], which now has [total] (Aqueduct). */
	@Serializable
	@SerialName("vpMoved")
	data class VpMoved(val player: Int, val pile: String, val landmark: String, val total: Int) : EventData

	/** A bid of [amount] Debt, or a pass with none (Mountain Pass). */
	@Serializable
	@SerialName("bidMade")
	data class BidMade(val player: Int, val amount: Int?) : EventData

	/** Common tokens added to a Supply pile: [token] is "VP" or "Debt". */
	@Serializable
	@SerialName("tokensAdded")
	data class TokensAdded(val player: Int, val token: String, val amount: Int, val pile: String, val total: Int) : EventData

	@Serializable
	@SerialName("coffersTaken")
	data class CoffersTaken(val player: Int, val amount: Int, val total: Int) : EventData

	@Serializable
	@SerialName("coffersSpent")
	data class CoffersSpent(val player: Int, val amount: Int, val left: Int) : EventData

	@Serializable
	@SerialName("debtTaken")
	data class DebtTaken(val player: Int, val amount: Int, val total: Int, val from: String? = null) : EventData

	@Serializable
	@SerialName("debtPaidOff")
	data class DebtPaidOff(val player: Int, val amount: Int, val left: Int) : EventData

	@Serializable
	@SerialName("revealed")
	data class Revealed(val player: Int, val cards: List<SeenCard>, val wholeHand: Boolean) : EventData

	@Serializable
	@SerialName("deckPutIntoDiscardPile")
	data class DeckPutIntoDiscardPile(val player: Int, val count: Int) : EventData

	@Serializable
	@SerialName("shuffled")
	data class Shuffled(val player: Int, val count: Int) : EventData

	/** [player] took the Boon [boon] from the Boon deck, to receive (since protocol 32, as are the other Boon events). */
	@Serializable
	@SerialName("boonTaken")
	data class BoonTaken(val player: Int, val boon: String) : EventData

	/** [player] received the Boon [boon]: what it does comes next. */
	@Serializable
	@SerialName("boonReceived")
	data class BoonReceived(val player: Int, val boon: String) : EventData

	/** [player] discarded the Boon [boon] to the Boon discard pile, from in front of them or from the deck (Pixie). */
	@Serializable
	@SerialName("boonDiscarded")
	data class BoonDiscarded(val player: Int, val boon: String) : EventData

	/** The Boon discard pile was shuffled into a new Boon deck of [count]. */
	@Serializable
	@SerialName("boonsShuffled")
	data class BoonsShuffled(val count: Int) : EventData

	/** [player] took the Hex [hex] from the Hex deck, for themselves or the others to receive (since protocol 33, as are the other Hex and State events). */
	@Serializable
	@SerialName("hexTaken")
	data class HexTaken(val player: Int, val hex: String) : EventData

	/** [player] received the Hex [hex]: what it does follows. */
	@Serializable
	@SerialName("hexReceived")
	data class HexReceived(val player: Int, val hex: String) : EventData

	/** [player] discarded the Hex [hex], to the Hex discard pile. */
	@Serializable
	@SerialName("hexDiscarded")
	data class HexDiscarded(val player: Int, val hex: String) : EventData

	/** The Hex discard pile was shuffled into a new Hex deck of [count]. */
	@Serializable
	@SerialName("hexesShuffled")
	data class HexesShuffled(val count: Int) : EventData

	/** [player] took the State [state]: from the pool, or from the player in seat [from] (Lost in the Woods). */
	@Serializable
	@SerialName("stateTaken")
	data class StateTaken(val player: Int, val state: String, val from: Int? = null) : EventData

	/** [player] flipped their State [state] over, to [to] (Miserable to Twice Miserable). */
	@Serializable
	@SerialName("stateFlipped")
	data class StateFlipped(val player: Int, val state: String, val to: String) : EventData

	/** [player] returned their State [state] (Deluded, Envious). */
	@Serializable
	@SerialName("stateReturned")
	data class StateReturned(val player: Int, val state: String) : EventData
}

/**
 * The table as one player sees it, sent with every question. Built by the server for that
 * player ([playerView]), so it holds nothing they may not know.
 */
@Serializable
data class PlayerView(
	/** The player's seat. */
	val you: Int,
	/** The turn being played, if one is. */
	val turn: TurnInfo?,
	/** Every player, in seat order. */
	val players: List<PlayerInfo>,
	val supply: List<PileInfo>,
	/** Piles outside the Supply (Joust's Rewards). */
	val otherPiles: List<PileInfo>,
	val trash: List<SeenCard>,
	/** What cards keep for the whole game, and for this turn, in words ("Trade Route mat: 2 tokens", "Face down in the trash: Zombie Spy"). */
	val shared: List<String>,
	/** What's in effect, in words, as the console's status says it. */
	val inEffect: List<String>,
	val gameEnd: GameEndInfo,
	/**
	 * The cards whose types are different right now from the encyclopedia's (the printed ones), by
	 * name, with their types now: Estates, on the turns of a player with Inheritance's Estate
	 * token out, or Curses with Charlatan in the game. Usually empty.
	 */
	val typesNow: Map<String, List<String>> = emptyMap(),
	/**
	 * The cards whose cost right now isn't the encyclopedia's (the printed one), by name, with
	 * their cost now: cheaper with Bridge's or Highway's effect, or a Ferry's cost token on their pile.
	 * Usually empty. A question's cards cost what this says.
	 */
	val costsNow: Map<String, CostInfo> = emptyMap(),
	/** The VP on each of the game's Landmarks, by name (Arena: 12), in the welcome's order. */
	val landmarkVp: Map<String, Int> = emptyMap(),
	/** Where the Boons are, in a game with them (since protocol 32). */
	val boons: BoonsInfo? = null,
	/** Where the Hexes are, in a game with them (since protocol 33). */
	val hexes: HexesInfo? = null,
)

/**
 * The Boons that aren't in front of a player: how many are in the face-down deck and the face-up
 * discard pile, which nobody may look through, so only its top one ([discardTop]) is shown; and
 * those set aside for Druid ([setAside]), face up.
 */
@Serializable
data class BoonsInfo(val deckSize: Int, val discardSize: Int, val discardTop: String? = null, val setAside: List<String> = emptyList())

/** The Hexes that aren't in front of a player, as for the Boons ([BoonsInfo]): how many in the deck and the discard pile, and its top one. */
@Serializable
data class HexesInfo(val deckSize: Int, val discardSize: Int, val discardTop: String? = null)

/**
 * The turn being played: whose, its number, its phase, and its counters, which everyone sees;
 * and whether +Actions give nothing more this turn (Snowy Village).
 */
@Serializable
data class TurnInfo(
	val player: Int,
	val number: Int,
	val phase: String,
	val actions: Int,
	val buys: Int,
	val coins: Int,
	val potions: Int,
	val actionsIgnored: Boolean = false,
)

/**
 * One player, as the viewer sees them. Their hand is there only if the viewer may see it (their
 * own, or during a turn they control), and so are the sizes only its owner knows: the deck's
 * (Rules § "Open information to you only") and the discard pile's, which nobody may look through.
 */
@Serializable
data class PlayerInfo(
	val seat: Int,
	val name: String,
	val handSize: Int,
	val hand: List<SeenCard>? = null,
	val deckSize: Int? = null,
	val discardSize: Int? = null,
	/** Every card they have, wherever it is, by name: only for their owner, as [deckSize]. */
	val cards: List<String>? = null,
	val discardTop: SeenCard? = null,
	val inPlay: List<SeenCard>,
	/**
	 * Their mats, cards set aside, and cards out for the moment ([ZoneKind.MOMENTARY]), each with
	 * its cards if the viewer may see them.
	 */
	val zones: List<ZoneInfo>,
	val vpTokens: Int,
	val coffers: Int,
	val score: Int,
	/** Their Debt tokens (Empires), which everyone sees. */
	val debt: Int = 0,
	/** What cards keep for them, in words ("Pirate Ship mat: 1 token"). */
	val tokens: List<String>,
	/** The Boons in front of them: taken and not yet received, or kept until Clean-up (since protocol 32). */
	val boons: List<String> = emptyList(),
	/** The Hex in front of them, while it's being received (since protocol 33). */
	val hexes: List<String> = emptyList(),
	/** The States they have, face-up side, in the order taken (since protocol 33). */
	val states: List<String> = emptyList(),
)

/** A mat or cards set aside, with its cards if the viewer may see them, how many there are, which anyone may, and whether it's face down. */
@Serializable
data class ZoneInfo(val zone: ZoneRef, val count: Int, val cards: List<SeenCard>? = null, val faceDown: Boolean = false)

/**
 * A pile: its top card, if there is one (what it costs is in [PlayerView.costsNow] or the encyclopedia); how many are left; and what's on
 * it or what it is ("1 Embargo token", "Bane"). A pile outside the Supply, all face up, also has
 * its [cards] by name, top first, since it can hold several different ones (Joust's Rewards); so
 * does a Supply pile of different cards that may be looked through (Castles), but not one that's
 * shuffled (Knights).
 */
@Serializable
data class PileInfo(
	val name: String,
	val top: SeenCard?,
	val size: Int,
	val notes: List<String>,
	val cards: List<String>? = null,
	/** The pile's types, so a used-up pile can still be colored; null for a pile of several different cards outside the Supply. */
	val types: List<String>? = null,
)

/** How close the game is to ending: the ways it can end. */
@Serializable
data class GameEndInfo(val provincesLeft: Int, val coloniesLeft: Int? = null, val emptyPiles: Int, val emptyPilesToEnd: Int)
