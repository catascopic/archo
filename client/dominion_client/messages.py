"""
What the server sends. The messages are JSON, which Python reads as dictionaries. These are the
shapes the client uses most, as frozen dataclasses: the same names and fields as the Kotlin
project's Messages.kt. A field written in snake_case here (in_play) is the JSON's camelCase one
(inPlay). Each is made from its JSON object by from_json, which reads the fields from their types:
a field that may be None, or has a default, may be left out by the server, and any other is
needed. Fields this client doesn't know are ignored, so that a newer server's extra fields don't
break it. The rest of the messages are still read as dictionaries.
"""

import dataclasses
import functools
import typing
from dataclasses import dataclass
from types import UnionType
from typing import ClassVar, Self

# The protocol this client speaks, said in its hello: the server turns away any other.


PROTOCOL_VERSION = 37


class BadMessage(Exception):
	"""The server sent something that isn't in the form this client knows: a field it should have is missing."""


class FromJson:
	"""What a message class made from JSON has: from_json, and its description for errors ("offered card")."""

	DESCRIPTION: ClassVar[str]

	@classmethod
	def from_json(cls, data: dict) -> Self:
		"""One of this class from its JSON object; a field it needs that isn't there is a BadMessage."""
		values = {}
		for field in dataclasses.fields(cls):  # type: ignore[arg-type]
			key, field_type = camel_case(field.name), field_types(cls)[field.name]
			if key in data:
				values[field.name] = from_json_value(field_type, data[key])
			elif field.default is dataclasses.MISSING and field.default_factory is dataclasses.MISSING:
				if not may_be_none(field_type):
					raise BadMessage(f"A {cls.DESCRIPTION} from the server has no {key!r} field (is this client older than the server?).")
				values[field.name] = None
		return cls(**values)


@functools.cache
def field_types(cls: type) -> dict[str, type]:
	"""The types of a dataclass's fields, by name (looked up once per class)."""
	return typing.get_type_hints(cls)


def camel_case(name: str) -> str:
	"""'in_play' as 'inPlay'; a trailing _ (for a Python keyword, 'except_') is left off."""
	first, *rest = name.rstrip("_").split("_")
	return first + "".join(word.capitalize() for word in rest)


def may_be_none(field_type) -> bool:
	return type(None) in typing.get_args(field_type)


def from_json_value(field_type, value):
	"""value, from JSON, as field_type: a message class, a tuple (from a list), a dict (from an object), or as it is."""
	if value is None:
		return None
	if isinstance(field_type, UnionType):  # X | None: the X
		(field_type,) = [t for t in typing.get_args(field_type) if t is not type(None)]
	if typing.get_origin(field_type) is tuple:  # tuple[X, ...]
		(item_type, _) = typing.get_args(field_type)
		return tuple(from_json_value(item_type, item) for item in value)
	if typing.get_origin(field_type) is dict:  # dict[str, X]
		(_, item_type) = typing.get_args(field_type)
		return {key: from_json_value(item_type, item) for key, item in value.items()}
	if isinstance(field_type, type) and issubclass(field_type, FromJson):
		return field_type.from_json(value)
	return value


@dataclass(frozen=True)
class SeenCard(FromJson):
	"""A card the player can see: its id in this game, and its name."""

	DESCRIPTION = "card"

	id: int
	name: str


@dataclass(frozen=True)
class ZoneRef(FromJson):
	"""
	A zone: its kind ("HAND", "SUPPLY", ...), its name as the game has it, and whose it is (a seat), if anyone's.
	face_down: its cards are face down, which only their owner may look at (Haven, Native Village's mat).
	"""

	DESCRIPTION = "zone"

	kind: str
	name: str
	owner: int | None = None
	face_down: bool = False


@dataclass(frozen=True)
class Cost(FromJson):
	"""What something costs: $ (coins), Potions and Debt. The server leaves out a part that's 0 (a cost of nothing is {"coins": 0}). How it's written is the screen's business."""

	DESCRIPTION = "cost"

	coins: int = 0
	potions: int = 0
	debt: int = 0


@dataclass(frozen=True)
class OfferedCard(FromJson):
	"""A card offered in a choice: which, and where it is (what it costs is in the view: PlayerView.costs_now, or the encyclopedia's)."""

	DESCRIPTION = "offered card"

	id: int
	name: str
	zone: ZoneRef | None = None  # only where the question's cards aren't all in one zone; see with_zones


@dataclass(frozen=True)
class PileInfo(FromJson):
	"""
	A pile: its top card, if there is one; how many are left; and what's on
	it or what it is ("1 Embargo token", "Bane"). A pile outside the Supply also has its cards by
	name, top first, since it can hold several different ones; so does a Supply pile of different
	cards that may be looked through (Castles). types are the pile's own, so that a used-up pile
	can still be colored; None for a pile of several different cards outside the Supply.
	"""

	DESCRIPTION = "pile"

	name: str
	top: SeenCard | None
	size: int
	notes: tuple[str, ...]
	cards: tuple[str, ...] | None = None
	types: tuple[str, ...] | None = None


# The table as one player sees it, sent with every question.


@dataclass(frozen=True)
class TurnInfo(FromJson):
	"""The turn being played: whose, its number, its phase, and its counters; and whether +Actions give nothing more (Snowy Village)."""

	DESCRIPTION = "turn"

	player: int
	number: int
	phase: str
	actions: int
	buys: int
	coins: int
	potions: int
	actions_ignored: bool = False


@dataclass(frozen=True)
class ZoneInfo(FromJson):
	"""A mat or cards set aside: its cards if the viewer may see them, how many there are, and whether it's face down."""

	DESCRIPTION = "zone's contents"

	zone: ZoneRef
	count: int
	cards: tuple[SeenCard, ...] | None = None
	face_down: bool = False


@dataclass(frozen=True)
class PlayerInfo(FromJson):
	"""
	One player, as the viewer sees them. The hand is there only if the viewer may see it, and so are
	the sizes only its owner knows (deck_size, discard_size) and cards, every card they have by name.
	"""

	DESCRIPTION = "player"

	seat: int
	name: str
	hand_size: int
	hand: tuple[SeenCard, ...] | None
	deck_size: int | None
	discard_size: int | None
	cards: tuple[str, ...] | None
	discard_top: SeenCard | None
	in_play: tuple[SeenCard, ...]
	zones: tuple[ZoneInfo, ...]
	vp_tokens: int
	coffers: int
	score: int
	tokens: tuple[str, ...]
	debt: int = 0
	boons: tuple[str, ...] = ()  # in front of them: taken and not received yet, or kept until Clean-up
	hexes: tuple[str, ...] = ()  # in front of them while it's being received
	states: tuple[str, ...] = ()  # the States they have, face-up side


@dataclass(frozen=True)
class GameEndInfo(FromJson):
	"""How close the game is to ending: the ways it can end."""

	DESCRIPTION = "game end"

	provinces_left: int
	colonies_left: int | None
	empty_piles: int
	empty_piles_to_end: int


@dataclass(frozen=True)
class BoonsInfo(FromJson):
	"""Where the Boons are: how many in the deck and the discard pile, its top one, and those set aside (Druid's)."""

	DESCRIPTION = "Boons"

	deck_size: int
	discard_size: int
	discard_top: str | None = None
	set_aside: tuple[str, ...] = ()


@dataclass(frozen=True)
class HexesInfo(FromJson):
	"""Where the Hexes are: how many in the deck and the discard pile, and its top one."""

	DESCRIPTION = "Hexes"

	deck_size: int
	discard_size: int
	discard_top: str | None = None


@dataclass(frozen=True)
class PlayerView(FromJson):
	"""
	The table as one player sees it: the turn, every player, the piles, the trash, and what's in
	effect. types_now has the cards whose types are different right now from the encyclopedia's,
	by name (Estates, on the turns of a player with Inheritance's Estate token out), and costs_now
	those whose cost is (cheaper with Bridge's effect). landmark_vp has the VP on each of the
	game's Landmarks, by name, and boons and hexes where the Boons and Hexes are, in a game with them.
	"""

	DESCRIPTION = "view"

	you: int
	turn: TurnInfo | None
	players: tuple[PlayerInfo, ...]
	supply: tuple[PileInfo, ...]
	other_piles: tuple[PileInfo, ...]
	trash: tuple[SeenCard, ...]
	shared: tuple[str, ...]
	in_effect: tuple[str, ...]
	game_end: GameEndInfo
	types_now: dict[str, tuple[str, ...]] = dataclasses.field(default_factory=dict)
	costs_now: dict[str, Cost] = dataclasses.field(default_factory=dict)
	landmark_vp: dict[str, int] = dataclasses.field(default_factory=dict)
	boons: BoonsInfo | None = None
	hexes: HexesInfo | None = None


@dataclass(frozen=True)
class ScoreSource(FromJson):
	"""
	Where some of a player's VP came from: count of name, each worth each VP. kind says what name is:
	"card", "landmark" or "vpTokens" (the name is then "VP tokens").
	"""

	DESCRIPTION = "score source"

	name: str
	kind: str
	count: int
	each: int

	@property
	def total(self) -> int:
		return self.count * self.each


@dataclass(frozen=True)
class PlayerResult(FromJson):
	"""One player's result: their score, its sources (in no set order) and every card they ended with, by name."""

	DESCRIPTION = "player result"

	score: int
	sources: tuple[ScoreSource, ...]
	deck: tuple[str, ...]


@dataclass(frozen=True)
class GameOver(FromJson):
	"""The end of the game: its length in turns, the seats of the winners, and each seat's result, in seat order."""

	DESCRIPTION = "game over"

	turns: int
	winners: tuple[int, ...]
	results: tuple[PlayerResult, ...]


# What a question asks, one class for each way the server asks. A purpose or why is the engine's
# name for what the choice is for ("TRASH", "BLOCK_GAIN"). subject is the card it's about, if any.


def with_zones(cards: tuple[OfferedCard, ...], shared: ZoneRef | None) -> tuple[OfferedCard, ...]:
	"""
	The cards, each with its zone: the server says it once for the question where they're all in one
	zone, and for each card only where they aren't, but the rest of the client wants it on each.
	"""
	if shared is None:
		return cards
	return tuple(dataclasses.replace(card, zone=shared) for card in cards)


@dataclass(frozen=True)
class CostConstraint(FromJson):
	"""A limit on cost: relation is "upTo", "exactly", "lessThan" (against limit) or "between" (low to high, in $)."""

	DESCRIPTION = "cost constraint"

	relation: str
	limit: Cost | None = None
	low: int | None = None
	high: int | None = None


@dataclass(frozen=True)
class Phrase(FromJson):
	"""
	Words of a card's own, in its encyclopedia entry (card) under "words", at key, with what fills their placeholders:
	numbers, cards by name, and players by seat. See prompts.phrase_words.
	"""

	DESCRIPTION = "phrase"

	card: str
	key: str
	numbers: dict[str, int] = dataclasses.field(default_factory=dict)
	cards: dict[str, str] = dataclasses.field(default_factory=dict)
	players: dict[str, int] = dataclasses.field(default_factory=dict)


@dataclass(frozen=True)
class SpecInfo(FromJson):
	"""
	Which cards a choice allows: a kind of card (at most one of types, not_type, names and pile; none means
	any card), then qualifiers that narrow it. A client that words the prompt itself reads this.
	"""

	DESCRIPTION = "card spec"

	types: tuple[str, ...] | None = None
	not_type: str | None = None
	names: tuple[str, ...] | None = None
	pile: str | None = None
	costs: tuple[CostConstraint, ...] = ()
	except_: tuple[str, ...] = ()  # "except" in the JSON: a trailing _ is for a name Python won't have
	except_types: tuple[str, ...] = ()
	no_copy_in_play: bool = False  # "that you don't have a copy of in play"
	where: tuple[Phrase, ...] = ()  # conditions in the card's own words


@dataclass(frozen=True)
class Wording(FromJson):
	"""What a card choice's prompt is worded from: which cards, how many were asked for (max None is any number), and what the card adds."""

	DESCRIPTION = "wording"

	allowed: SpecInfo
	min: int
	max: int | None = None
	suffix: Phrase | None = None  # what the card adds, in its own words ("for +1 Action")
	done_by: str | None = None
	to: str | None = None
	down_to: int | None = None  # discarding down to this hand size


@dataclass(frozen=True)
class ReactingTo(FromJson):
	"""
	What set off a response window: kind is what happened ("attackPlayed", "cardPlayed", "cardBought", "cardGained",
	"cardTrashed", "cardDiscarded", "turnStarting", "buyPhaseStarting", "buyPhaseEnded", "cleanUpStarting", "turnEnding",
	"turnEnded"), player the seat whose doing or turn it was, and cards what it was about.
	"""

	DESCRIPTION = "reacting to"

	kind: str
	player: int
	cards: tuple[str, ...] = ()


@dataclass(frozen=True)
class CardsAsk(FromJson):
	"""
	Choose between min and max of the options, or none if optional. Reply with the options' ids.
	rule is what the cards chosen must also be together, or None for nothing more:
	"differentNames" (Pilgrimage) is no two with the same name. See parsing.rule_problem.
	step is which of the engine's own questions it is, if it is one: "actionPhase", "treasures", "buy", "playFirst",
	"discardOrPutBack" or "react" (with reacting_to). words are the card's own for the whole prompt, where nothing
	general says it (then there's no wording).
	"""

	DESCRIPTION = "cards question"

	purpose: str
	options: tuple[OfferedCard, ...]
	min: int
	max: int
	optional: bool
	subject: SeenCard | None = None
	rule: str | None = None
	wording: Wording | None = None
	zone: ZoneRef | None = None  # where all the options are, if they're all in one zone
	step: str | None = None
	reacting_to: ReactingTo | None = None
	words: Phrase | None = None

	def __post_init__(self):
		object.__setattr__(self, "options", with_zones(self.options, self.zone))


@dataclass(frozen=True)
class OptionKey(FromJson):
	"""
	What an option is, besides its label: kind is "choice" (one of a card's own choices: name the constant, group
	the kind of choice, card the card), "card" or "pile" (by name), "yesNo" (name "yes" or "no"), "none" or "other".
	"""

	DESCRIPTION = "option key"

	kind: str
	name: str | None = None
	card: str | None = None
	group: str | None = None


@dataclass(frozen=True)
class OptionAsk(FromJson):
	"""
	Choose one of the options, by its index; keys say what each is, at the same place. The prompt is "Choose one"
	unless own_prompt: the card asking has its own, its words. step "react" is a response window's, with reacting_to;
	"putDeckIntoDiscardPile" is Chancellor's yes or no. numbers are the numbers in the words of a card's choices, by
	name (Native Village's "cards"; see option_labels).
	"""

	DESCRIPTION = "option question"

	options: tuple[str, ...]
	subject: SeenCard | None = None
	keys: tuple[OptionKey, ...] = ()
	own_prompt: bool = False
	step: str | None = None
	reacting_to: ReactingTo | None = None
	numbers: dict[str, int] = dataclasses.field(default_factory=dict)
	words: Phrase | None = None


@dataclass(frozen=True)
class OptionsAsk(FromJson):
	"""
	Choose count different ones of the options, together, by their indexes. The prompt is "Choose two" (for 2) unless
	own_prompt: then it's the card's words.
	"""

	DESCRIPTION = "options question"

	options: tuple[str, ...]
	count: int
	subject: SeenCard | None = None
	keys: tuple[OptionKey, ...] = ()
	own_prompt: bool = False
	words: Phrase | None = None


@dataclass(frozen=True)
class YesNoAsk(FromJson):
	"""Yes or no, where yes does the purpose to the card; suffix is what the card adds after, in its own words."""

	DESCRIPTION = "yes/no question"

	purpose: str
	card: SeenCard
	suffix: Phrase | None = None


@dataclass(frozen=True)
class AmountAsk(FromJson):
	"""How many: a number from least to most, or if can_pass, None to pass (a bid, where passing isn't bidding 0)."""

	DESCRIPTION = "amount question"

	least: int
	most: int
	can_pass: bool = False
	subject: SeenCard | None = None
	purpose: str = "other"  # "bid", "payDebt", "spendCoffers", "deckPlace" or "other"
	high_bid: int | None = None  # for a bid, the high bid so far, and the seat that made it
	high_bidder: int | None = None
	card: str | None = None  # what's asking, where the purpose doesn't say: a bid's (Mountain Pass)


@dataclass(frozen=True)
class PaymentAsk(FromJson):
	"""How much $ and Potions to pay (to overpay): from none up to coins $ and potions Potions, each."""

	DESCRIPTION = "payment question"

	coins: int
	potions: int
	subject: SeenCard | None = None
	purpose: str = "overpay"


@dataclass(frozen=True)
class NameAsk(FromJson):
	"""Name a card, any card; the suggestions are those that could make a difference. about is the seat it affects."""

	DESCRIPTION = "name question"

	why: str
	about: int
	suggestions: tuple[str, ...]
	card: str | None = None  # the card asking


@dataclass(frozen=True)
class OrderAsk(FromJson):
	"""Put the cards in order, top first. purpose is "topDeck", "putBack" or "other" (a card's own prompt)."""

	DESCRIPTION = "order question"

	cards: tuple[SeenCard, ...]
	purpose: str = "other"


@dataclass(frozen=True)
class OfferedEvent(FromJson):
	"""An Event offered to buy: its name (its cost is in the encyclopedia)."""

	DESCRIPTION = "offered Event"

	name: str


@dataclass(frozen=True)
class BuyAsk(FromJson):
	"""The Buy phase in a game with Events: one of the cards or the Events, or nothing to stop buying."""

	DESCRIPTION = "buy question"

	cards: tuple[OfferedCard, ...]
	events: tuple[OfferedEvent, ...]
	zone: ZoneRef | None = None  # where all the cards are (the Supply)

	def __post_init__(self):
		object.__setattr__(self, "cards", with_zones(self.cards, self.zone))


type Ask = CardsAsk | OptionAsk | OptionsAsk | YesNoAsk | AmountAsk | PaymentAsk | NameAsk | OrderAsk | BuyAsk
ASK_KINDS: dict[str, type[FromJson]] = {
	"cards": CardsAsk, "option": OptionAsk, "options": OptionsAsk, "yesNo": YesNoAsk, "amount": AmountAsk, "name": NameAsk, "order": OrderAsk,
	"payment": PaymentAsk, "buy": BuyAsk,
}


def ask_from_json(data: dict) -> Ask | None:
	"""The question's ask as the class for its kind, or None for a kind this client doesn't know (it may be older than the server)."""
	kind = ASK_KINDS.get(data.get("type", ""))
	return kind.from_json(data) if kind else None  # type: ignore[return-value]


def reply_to(question: dict, kind: str, **fields) -> dict:
	"""
	The reply to question: a message of this kind, with these fields. It says back the question's
	timeline, if it isn't the first (0), so the server can tell a reply to a question an undo took away.
	"""
	reply = {"type": kind, "question": question["id"], **fields}
	if question.get("timeline"):
		reply["timeline"] = question["timeline"]
	return reply
