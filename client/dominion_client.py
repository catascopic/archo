#!/usr/bin/env python3
"""A console client for Dominion games hosted with `dominion serve`.

	python dominion_client.py --name Max                    a server on this machine, port 7777
	python dominion_client.py 192.168.1.20 --name Max       a server on another machine
	python dominion_client.py 192.168.1.20:7000 --token T   come back to your place in a game

It plays like the console game: you see the log as your player sees it, then each question,
answered by typing, with the same commands (help, cards, supply, status, coffers, quit). The
server words everything (the log, the prompts, what the cards do); this client lays it out, and
checks what's typed before sending it, so a slip is caught here with the console's messages.

It needs Python 3.12 or later, and nothing outside its standard library. The messages are in the Kotlin project's IDEAS.md,
"Remote play: the protocol": one JSON object per line, each way, over TCP.
"""

import argparse
import dataclasses
import functools
import json
import re
import socket
import sys
import time
import typing
from collections.abc import Callable, Sequence
from dataclasses import dataclass
from types import UnionType
from typing import ClassVar, Self

PROTOCOL_VERSION = 3
DEFAULT_PORT = 7777
NAME_WIDTH = 18

# The card types in the order they're printed on a card, which is how the server lists cards: by
# the first type each has.
TYPE_ORDER = [
	"Action", "Treasure", "Duration", "Attack", "Reserve", "Knight", "Victory", "Curse", "Reaction", "Command", "Prize",
	"Reward", "Ruins", "Shelter", "Looter",
]

# Name colors (--colors): the first of these types a card has decides its color; any other card is gray.
TYPE_COLORS = [
	("Treasure", (240, 200, 40)),
	("Shelter", (225, 70, 60)),
	("Victory", (70, 190, 90)),
	("Curse", (170, 90, 200)),
	("Ruins", (150, 100, 60)),
	("Reaction", (80, 140, 240)),
	("Reserve", (210, 180, 140)),
	("Duration", (240, 140, 40)),
]
ACTION_COLOR = (160, 160, 160)

# Treasures that Enter doesn't play when you're playing Treasures, because playing them uses them up
# (Spoils goes back to its pile), so whether to is a real choice. Name one to play it. The Kotlin
# console (ConsoleDecider's KEPT_BY_ENTER) has the same list.
KEPT_BY_ENTER = {"Spoils"}

def color_of_types(types: Sequence[str]) -> tuple[int, int, int]:
	"""The name color for something with these types: the first of TYPE_COLORS it has, else the Action gray."""
	for card_type, rgb in TYPE_COLORS:
		if card_type in types:
			return rgb
	return ACTION_COLOR


# An amount as the server writes it: "$3", "$4P", "$" alone. The groups are the digits and the Potions.
MONEY = re.compile(r"\$(\d*)(P*)")
COLOR_CODE = re.compile(r"\x1b\[[0-9;]*m")  # what colors text in a terminal, which takes up no room on the screen


class BadInput(Exception):
	"""What was typed doesn't answer the question: the message is shown and the question asked again."""


class Quit(Exception):
	"""The player typed quit, or their input ended."""


class ConnectionLost(Exception):
	"""The connection to the server ended."""


class BadMessage(Exception):
	"""The server sent something that isn't in the form this client knows: a field it should have is missing."""


# ---- What the server sends ----
#
# The messages are JSON, which Python reads as dictionaries. These are the shapes the client uses
# most, as frozen dataclasses: the same names and fields as the Kotlin project's Messages.kt. A
# field written in snake_case here (in_play) is the JSON's camelCase one (inPlay). Each is made
# from its JSON object by from_json, which reads the fields from their types: a field that may be
# None, or has a default, may be left out by the server, and any other is needed. Fields this
# client doesn't know are ignored, so that a newer server's extra fields don't break it. The rest
# of the messages are still read as dictionaries.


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
	"""'in_play' as 'inPlay'."""
	first, *rest = name.split("_")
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
	"""A zone: its kind ("HAND", "SUPPLY", ...), its name as the game has it, and whose it is (a seat), if anyone's."""

	DESCRIPTION = "zone"

	kind: str
	name: str
	owner: int | None = None


@dataclass(frozen=True)
class OfferedCard(FromJson):
	"""A card offered in a choice: which, what it costs now, and where it is."""

	DESCRIPTION = "offered card"

	id: int
	name: str
	cost: str
	zone: ZoneRef


@dataclass(frozen=True)
class PileInfo(FromJson):
	"""
	A pile: its top card and what that costs now, if there is one; how many are left; and what's on
	it or what it is ("1 Embargo token", "Bane"). A pile outside the Supply also has its cards by
	name, since it can hold several different ones. types are the pile's own, so that a used-up pile
	can still be colored; None for a pile of several different cards outside the Supply.
	"""

	DESCRIPTION = "pile"

	name: str
	top: SeenCard | None
	cost: str | None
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


@dataclass(frozen=True)
class GameEndInfo(FromJson):
	"""How close the game is to ending: the ways it can end."""

	DESCRIPTION = "game end"

	provinces_left: int
	colonies_left: int | None
	empty_piles: int
	empty_piles_to_end: int


@dataclass(frozen=True)
class PlayerView(FromJson):
	"""
	The table as one player sees it: the turn, every player, the piles, the trash, and what's in
	effect. types_now has the cards whose types are different right now from the welcome's, by
	name (Estates, on the turns of a player with Inheritance's Estate token out).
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


# What a question asks, one class for each way the server asks. A purpose or why is the engine's
# name for what the choice is for ("TRASH", "BLOCK_GAIN"). subject is the card it's about, if any.


@dataclass(frozen=True)
class CardsAsk(FromJson):
	"""Choose between min and max of the options, or none if optional. Reply with the options' ids."""

	DESCRIPTION = "cards question"

	purpose: str
	options: tuple[OfferedCard, ...]
	min: int
	max: int
	optional: bool
	subject: SeenCard | None = None


@dataclass(frozen=True)
class OptionAsk(FromJson):
	"""Choose one of the options, by its index."""

	DESCRIPTION = "option question"

	options: tuple[str, ...]
	subject: SeenCard | None = None


@dataclass(frozen=True)
class OptionsAsk(FromJson):
	"""Choose count different ones of the options, together, by their indexes."""

	DESCRIPTION = "options question"

	options: tuple[str, ...]
	count: int
	subject: SeenCard | None = None


@dataclass(frozen=True)
class YesNoAsk(FromJson):
	"""Yes or no, where yes does the purpose to the card."""

	DESCRIPTION = "yes/no question"

	purpose: str
	card: SeenCard


@dataclass(frozen=True)
class AmountAsk(FromJson):
	"""How much: one of the amounts, as written ("$2"), the first always none. Reply with its index."""

	DESCRIPTION = "amount question"

	amounts: tuple[str, ...]
	subject: SeenCard | None = None


@dataclass(frozen=True)
class NameAsk(FromJson):
	"""Name a card, any card; the suggestions are those that could make a difference. about is the seat it affects."""

	DESCRIPTION = "name question"

	why: str
	about: int
	suggestions: tuple[str, ...]


@dataclass(frozen=True)
class OrderAsk(FromJson):
	"""Put the cards in order, top first."""

	DESCRIPTION = "order question"

	cards: tuple[SeenCard, ...]


@dataclass(frozen=True)
class OfferedEvent(FromJson):
	"""An Event offered to buy: its name and cost."""

	DESCRIPTION = "offered Event"

	name: str
	cost: str


@dataclass(frozen=True)
class BuyAsk(FromJson):
	"""The Buy phase in a game with Events: one of the cards or the Events, or nothing to stop buying."""

	DESCRIPTION = "buy question"

	cards: tuple[OfferedCard, ...]
	events: tuple[OfferedEvent, ...]


type Ask = CardsAsk | OptionAsk | OptionsAsk | YesNoAsk | AmountAsk | NameAsk | OrderAsk | BuyAsk
ASK_KINDS: dict[str, type[FromJson]] = {
	"cards": CardsAsk, "option": OptionAsk, "options": OptionsAsk, "yesNo": YesNoAsk, "amount": AmountAsk, "name": NameAsk, "order": OrderAsk,
	"buy": BuyAsk,
}


def ask_from_json(data: dict) -> Ask | None:
	"""The question's ask as the class for its kind, or None for a kind this client doesn't know (it may be older than the server)."""
	kind = ASK_KINDS.get(data.get("type", ""))
	return kind.from_json(data) if kind else None  # type: ignore[return-value]


# ---- Reading what's typed ----
#
# Each of these takes what was typed and gives the answer it means, or raises BadInput with what to
# type instead: the same rules and messages as the console game's (ConsoleDecider).


def tokens(text: str) -> list[str]:
	"""The words typed, split at spaces and commas."""
	return [word for word in re.split(r"[,\s]+", text) if word]


def to_int(word: str) -> int | None:
	try:
		return int(word)
	except ValueError:
		return None


def pick_index(word: str, names: Sequence[str], labels: Sequence[str] | None = None) -> int:
	"""
	Which of names word means: a number from 1, the full name, or the start of exactly one name.
	If it could be several, labels tell them apart in the reply ("Estate (your hand)").
	"""
	number = to_int(word)
	if number is not None:
		if 1 <= number <= len(names):
			return number - 1
		raise BadInput(f"Pick a number from 1 to {len(names)}.")
	key = word.lower()
	squashed = [name.lower().replace(" ", "") for name in names]  # so "throne" and "throneroom" both work
	# A full name wins over the start of a longer one, unless two options have it (one per zone).
	matches = [i for i, name in enumerate(squashed) if name == key]
	if not matches:
		matches = [i for i, name in enumerate(squashed) if name.startswith(key)]
	if len(matches) == 1:
		return matches[0]
	if not matches:
		raise BadInput(f"Nothing here matches \"{word}\". Type a number or a card name, or 'help'.")
	raise BadInput(f"\"{word}\" could be {" or ".join((labels or names)[i] for i in matches)}.")


def count_hint(ask: CardsAsk) -> str:
	low, high = ask.min, ask.max
	count = f"Choose exactly {low}." if low == high else f"Choose between {low} and {high}."
	return f"{count} Or Enter for none." if ask.optional else count


def treasure_hint(ask: CardsAsk) -> str:
	"""What Enter does when playing Treasures, given the Treasures on offer."""
	names = sorted({option.name for option in ask.options})
	kept = [name for name in names if name in KEPT_BY_ENTER]
	if not kept:
		return "(Enter = all, pick some, or 'done' to stop)"
	if len(kept) == len(names):
		return f"(pick {" and ".join(kept)} to play it, or Enter to keep it)"
	return f"(Enter = all but {" and ".join(kept)}, pick some, or 'done' to stop)"


def range_hint(ask: CardsAsk, play_all_by_default: bool) -> str:
	low, high, optional = ask.min, ask.max, ask.optional
	if play_all_by_default:
		return treasure_hint(ask)
	if low == 0 and high == 1:
		return "(pick one, or Enter for none)"
	if low == 0 and high >= len(ask.options):
		return "(pick any number, or Enter for none)"
	if low == 0:
		return f"(pick up to {high}, or Enter for none)"
	if optional and low == high:
		return f"(pick {low}, or Enter for none)"
	if optional:
		return f"(pick {low} to {high}, or Enter for none)"
	if low == high:
		return f"(pick {low})"
	return f"(pick {low} to {high})"


def forced_answer(ask: CardsAsk, groups: list[list[OfferedCard]]) -> list[OfferedCard] | None:
	"""The answer when there's no real choice: every option is required, or they're all the same card."""
	if ask.optional:
		return None  # declining is a real choice
	if ask.min == len(ask.options):
		return list(ask.options)
	if len(groups) == 1 and ask.min == ask.max:
		return list(ask.options[: ask.min])
	return None


def parse_cards(
	text: str, groups: list[list[OfferedCard]], ask: CardsAsk, play_all_by_default: bool, labels: list[str] | None = None,
) -> list[OfferedCard]:
	"""The options chosen: each word, a number or a name, takes one more copy of the card it names."""
	words = tokens(text)
	if not words:
		if play_all_by_default:
			return [option for option in ask.options if option.name not in KEPT_BY_ENTER]  # may be none: that stops
		if ask.min == 0 or ask.optional:
			return []
		raise BadInput(count_hint(ask))
	# Playing Treasures asks again after each answer, so Enter can't mean "stop": it means "all".
	if play_all_by_default and len(words) == 1 and words[0].lower() == "done":
		return []
	if len(words) == 1 and words[0].lower() == "all":
		if len(ask.options) > ask.max:
			raise BadInput(f"You can't choose them all. {count_hint(ask)}")
		return list(ask.options)
	names = [copies[0].name for copies in groups]
	taken = [0] * len(groups)
	chosen = []
	for word in words:
		index = pick_index(word, names, labels)
		copies = groups[index]
		if taken[index] == len(copies):
			there = "is only 1" if len(copies) == 1 else f"are only {len(copies)}"
			raise BadInput(f"There {there} {copies[0].name} to choose.")
		chosen.append(copies[taken[index]])
		taken[index] += 1
	if not ask.min <= len(chosen) <= ask.max:
		raise BadInput(count_hint(ask))
	return chosen


def parse_yes_no(text: str, default: bool | None) -> bool:
	answer = text.lower()
	if answer in ("y", "yes"):
		return True
	if answer in ("n", "no"):
		return False
	if answer == "" and default is not None:
		return default
	raise BadInput("Type y or n.")


def amount_key(text: str) -> str:
	"""An amount reduced to its digits and Potions, so "$2" and "2" match, and "p" matches "$0P"."""
	key = "".join(c for c in text.upper() if c.isdigit() or c == "P")
	return "0" + key if key.startswith("P") else key


def parse_amount(text: str, labels: Sequence[str]) -> int:
	"""Which amount was typed, as it's written ("2", "$2", "1P", "P"); Enter is the first, none."""
	if text == "":
		return 0
	for index, label in enumerate(labels):
		if amount_key(label) == amount_key(text):
			return index
	raise BadInput(f"Type an amount from {labels[0]} to {labels[-1]}.")


def parse_numbers(text: str, count: int, example: str) -> list[int]:
	"""The numbers typed, from 1 to count, as indexes from 0."""
	picked = []
	for word in tokens(text):
		number = to_int(word)
		if number is None:
			raise BadInput(f"Use the numbers, e.g. \"{example}\".")
		if not 1 <= number <= count:
			raise BadInput(f"Pick numbers from 1 to {count}.")
		picked.append(number - 1)
	return picked


def parse_options(text: str, labels: Sequence[str], count: int) -> list[int]:
	"""Exactly count different options, by number."""
	example = " ".join(str(i) for i in range(1, count + 1))
	picked = parse_numbers(text, len(labels), example)
	if len(set(picked)) != len(picked):
		raise BadInput("The choices must be different.")
	if len(picked) != count:
		raise BadInput(f"Choose exactly {count}.")
	return picked


def parse_order(text: str, count: int) -> list[int]:
	"""An order for count cards, top first: the numbers listed, then any left out, as they were."""
	picked = parse_numbers(text, count, "2 1")
	if len(set(picked)) != len(picked):
		raise BadInput("Each card can only go in one place.")
	return picked + [i for i in range(count) if i not in picked]


def squash(name: str) -> str:
	return "".join(c for c in name.lower() if c.isalpha())


def parse_name(text: str, suggestions: Sequence[str], known: Sequence[str]) -> str:
	"""
	A card's name: the full name, or the start of one (case and spaces don't matter). A start that
	fits several cards is taken if it fits only one suggested one. The server knows every card
	there is and this client only the game's, so a name that fits none here is sent as typed.
	"""
	key = squash(text)
	if not key:
		raise BadInput("Type a card's name.")
	for name in known:
		if squash(name) == key:
			return name
	suggested = [name for name in suggestions if squash(name).startswith(key)]
	if len(suggested) == 1:
		return suggested[0]
	matches = [name for name in known if squash(name).startswith(key)]
	if len(matches) == 1:
		return matches[0]
	if matches:
		raise BadInput(f"\"{text}\" could be {" or ".join(matches)}.")
	return text


BONUS_LINE = re.compile(r"(  (?:You get|.+ gets) )\+.*")


def join_bonuses(lines: list[str]) -> list[str]:
	"""A player's bonuses in a row as one line: "  Bob gets +2 Actions, +1 Buy, +$2" (Festival)."""
	result: list[str] = []
	for text in lines:
		match = BONUS_LINE.fullmatch(text)
		last = BONUS_LINE.fullmatch(result[-1]) if result else None
		if match and last and match[1] == last[1]:
			result[-1] += ", " + text.removeprefix(match[1])
		else:
			result.append(text)
	return result


def collapse_repeats(lines: list[str]) -> list[str]:
	"""Runs of the same line as one, with a count: "  You play Copper x3"."""
	result = []
	for i, text in enumerate(lines):
		if i > 0 and lines[i - 1] == text:
			continue
		count = 1
		while i + count < len(lines) and lines[i + count] == text:
			count += 1
		result.append(text if count == 1 else f"{text} x{count}")
	return result


def about_card(card: dict) -> str:
	"""What 'cards' says of a card after its name, like "($4, Action): +3 Cards." for Smithy."""
	return f"({card["cost"]}, {"-".join(card["types"])}): {card["summary"]}"


def cost_value(cost: str | None) -> tuple[int, int]:
	"""'$4P' as (4, 1)."""
	match = MONEY.search(cost or "")
	if not match:
		return 0, 0
	return int(match.group(1) or 0), len(match.group(2))


def cost_text(coins: int, potions: int = 0) -> str:
	return f"${coins}" + "P" * potions


# ---- Showing things ----


class CardBook:
	"""
	The game's cards, from the welcome: each one's printed cost, types and what it does. Also the kingdom's
	piles that aren't cards (Knights), by name, for showing the kingdom, though they aren't listed with the cards,
	and the game's Events, described as cards are. types_now is the latest view's: the cards whose
	types are different for now.
	"""

	def __init__(self, cards: list[dict], piles: list[dict] | None = None, events: list[dict] | None = None):
		self.cards = cards
		self.events = events or []
		self.by_name = {card["name"]: card for card in (piles or []) + cards + self.events}
		self.types_now: dict[str, tuple[str, ...]] = {}

	def types(self, name: str) -> Sequence[str]:
		"""A card's types now: the welcome's, unless the latest view says they're different for now."""
		return self.types_now.get(name) or self.by_name.get(name, {}).get("types", [])

	def is_type(self, name: str, card_type: str) -> bool:
		return card_type in self.types(name)

	def sort_key(self, name: str):
		"""The order cards are listed in: by type (Actions, then Treasures, ...), then most expensive first."""
		orders = [TYPE_ORDER.index(t) for t in self.types(name) if t in TYPE_ORDER]
		coins, potions = cost_value(self.by_name.get(name, {}).get("cost"))
		return min(orders, default=len(TYPE_ORDER)), -coins, -potions, name

	def color(self, name: str) -> tuple[int, int, int]:
		return color_of_types(self.types(name))


class Screen:
	"""Where everything is printed: amounts of $ and Potions in the chosen symbols, card names in color if asked."""

	def __init__(self, symbols: str = "plain", colors: bool = False, write: Callable[[str], None] | None = None):
		self.symbols = symbols
		self.colors = colors
		self.write = write or self._print
		self.book = CardBook([])

	@staticmethod
	def _print(text: str) -> None:
		sys.stdout.write(text)
		sys.stdout.flush()

	def render(self, text: str) -> str:
		"""text with its amounts in this screen's symbols: "+$3" or "+3🪙", "$4P" or "4🪙🧪"."""
		if self.symbols != "emoji":
			return text
		return MONEY.sub(lambda m: m.group(1) + "🪙" + "🧪" * len(m.group(2)), text)

	def line(self, text: str = "") -> None:
		self.write(self.render(text) + "\n")

	def shown_width(self, text: str) -> int:
		"""How many columns text takes once printed: amounts in these symbols, no color codes, an emoji two wide."""
		shown = COLOR_CODE.sub("", self.render(text))
		return sum(2 if ord(char) > 0xFFFF else 1 for char in shown)

	def paint(self, name: str, text: str | None = None) -> str:
		"""text (the card's name, maybe padded) in the card's color, if colors are on."""
		text = name if text is None else text
		if not self.colors:
			return text
		red, green, blue = self.book.color(name)
		return f"\x1b[38;2;{red};{green};{blue}m{text}\x1b[0m"

	def paint_types(self, types: Sequence[str] | None, text: str) -> str:
		"""text in the color of something with these types (a pile, even a used-up one), if colors are on and there are types."""
		if not self.colors or types is None:
			return text
		red, green, blue = color_of_types(types)
		return f"\x1b[38;2;{red};{green};{blue}m{text}\x1b[0m"

	def paint_event(self, text: str) -> str:
		"""text, an Event's name, in the Actions' gray (an Event has no types), if colors are on."""
		return self.paint_types((), text)

	def grouped(self, names: list[str]) -> str:
		"""'Smithy, Copper x3, Estate': the cards in listing order, with a count for copies."""
		counts: dict[str, int] = {}
		for name in sorted(names, key=self.book.sort_key):
			counts[name] = counts.get(name, 0) + 1
		return ", ".join(self.paint(name) + ("" if count == 1 else f" x{count}") for name, count in counts.items())


def names_of(cards: Sequence[SeenCard] | None) -> list[str]:
	return [card.name for card in cards or ()]


# ---- The connection ----


class Connection:
	"""
	A connection to the server: a line of JSON each way.

	It waits for the server in short slices rather than all at once: on Windows, Ctrl+C can't
	interrupt a read from a socket, so with no limit it would do nothing until the server sent
	something. (A file from socket.makefile can't be read again after a timeout, so the lines are
	split here.)
	"""

	SLICE = 0.5  # seconds

	def __init__(self, host: str, port: int):
		self.socket = socket.create_connection((host, port), timeout=10)
		self.socket.settimeout(self.SLICE)
		self.received = b""  # what has come but isn't a whole line yet

	def send(self, message: dict) -> None:
		try:
			self.socket.sendall((json.dumps(message) + "\n").encode("utf-8"))
		except OSError as e:
			raise ConnectionLost(str(e)) from e

	def receive(self) -> dict:
		while b"\n" not in self.received:
			try:
				chunk = self.socket.recv(65536)
			except TimeoutError:
				continue  # nothing yet; a Ctrl+C gets its chance here
			except OSError as e:
				raise ConnectionLost(str(e)) from e
			if not chunk:
				raise ConnectionLost("The server closed the connection.")
			self.received += chunk
		line, _, self.received = self.received.partition(b"\n")
		return json.loads(line.decode("utf-8"))

	def close(self) -> None:
		try:
			self.socket.close()
		except OSError:
			pass


# ---- The game ----


class Client:
	"""
	One player's side of a game: shows what the server sends, and has the person at the keyboard
	answer its questions. read_line gives the next line typed, or None once input has ended.
	"""

	def __init__(self, screen: Screen, read_line: Callable[[], str | None]):
		self.screen = screen
		self.read_line = read_line
		self.token: str | None = None
		self.seated = False  # on this connection
		self.welcomed = False
		self.over = False
		self.events_shown = 0  # of the game's events, so a replay after a dropped connection doesn't show them again
		self.events_received = 0  # since the last welcome
		self.question: dict | None = None
		self.players: list[str] = []
		self.waiting_for: int | None = None  # the seat last said to be keeping the game waiting, until something moves on
		self.details = False  # whether a question that lists cards says what each one does (the 'details' command)

	def line(self, text: str = "") -> None:
		self.screen.line(text)

	@property
	def book(self) -> CardBook:
		return self.screen.book

	def play(self, connection, hello: dict) -> None:
		"""Says hello on connection, then shows what comes and answers questions until the game is over."""
		self.seated = False
		connection.send(hello)
		while not self.over:
			reply = self.handle(connection.receive())
			if reply is not None:
				connection.send(reply)

	def handle(self, message: dict) -> dict | None:
		"""Shows message, and gives the reply to send, if it needs one. Kinds this client doesn't know are skipped."""
		kind = message.get("type")
		if kind == "seated":
			self.seated = True
			if self.token is None:
				self.line(f"You're in as {message["name"]}. If you leave or lose the connection, come back with --token {message["token"]}")
			self.token = message["token"]
		elif kind == "lobby":
			waiting = message["waitingFor"]
			here = f"Here: {", ".join(message["players"])}."
			self.line(f"{here} Waiting for {waiting} more {"player" if waiting == 1 else "players"}." if waiting else f"{here} Everyone's here.")
		elif kind == "error":
			self.line(f"The server says: {message["reason"]}")
		elif kind == "welcome":
			self.welcome(message)
		elif kind == "events":
			self.show_events(message["events"])
		elif kind == "waiting":
			# Said once while the same player keeps deciding, and again on a new turn or after your own question.
			seat = message["player"]
			if seat != self.waiting_for:
				self.waiting_for = seat
				name = self.players[seat] if seat < len(self.players) else f"seat {seat}"
				self.line(f"Waiting for {name}...")
		elif kind == "question":
			self.question = message
			self.waiting_for = None
			# The cards' types as they are now, for this question and what's shown until the next one.
			self.book.types_now = PlayerView.from_json(message["view"]).types_now
			return self.answer(message)
		elif kind == "rejected":
			self.line(f"The server says: {message["reason"]}")
			if self.question is not None and message["question"] == self.question["id"]:
				return self.answer(self.question)
		elif kind == "gameOver":
			self.line()
			for text in message["lines"]:
				self.line(text)
			self.over = True
		return None

	def welcome(self, message: dict) -> None:
		self.screen.book = CardBook(message["cards"], message.get("piles", []), message.get("events", []))
		self.players = message["players"]
		self.events_received = 0  # the events come again from the start
		if not self.welcomed:
			self.welcomed = True
			you = message["you"]
			players = [f"{name} (you)" if seat == you else name for seat, name in enumerate(self.players)]
			self.line(f"Players, in turn order: {", ".join(players)}")
			self.show_setup(message)
			self.line("Commands you can type at any prompt: help, cards (what they do), supply, status, trash, quit.")

	def show_setup(self, welcome: dict) -> None:
		"""The kingdom, with costs, then the extra piles ("Bane: Pawn") and whether it's with Colonies or Shelters, as the console game starts."""
		kingdom = welcome.get("kingdom", [])
		if kingdom:
			self.line("Kingdom: " + ", ".join(f"{self.screen.paint(name)} {self.book.by_name.get(name, {}).get("cost", "")}" for name in kingdom))
		events = welcome.get("events", [])
		if events:
			self.line("Events: " + ", ".join(f"{event["name"]} {event["cost"]}" for event in events))
		for pile, card in welcome.get("extraPiles", {}).items():
			self.line(f"{pile}: {self.screen.paint(card)}")
		if welcome.get("colonies"):
			self.line("With Platinum and Colony.")
		if welcome.get("shelters"):
			self.line("With Shelters.")

	def show_events(self, events: list[dict]) -> None:
		lines = []
		for seen in events:
			index = self.events_received
			self.events_received += 1
			if index < self.events_shown:
				continue  # shown before the connection dropped
			self.events_shown = index + 1
			if seen["event"].get("type") == "turnStarted":
				self.waiting_for = None
			if seen.get("text") is not None:
				lines.append(seen["text"])
		for text in collapse_repeats(join_bonuses(lines)):
			self.line(text)

	# ---- Asking ----

	@staticmethod
	def reply(question: dict, kind: str, **fields) -> dict:
		"""The reply to question: a message of this kind, with these fields."""
		return {"type": kind, "question": question["id"], **fields}

	def show_options(self, options: Sequence[str]) -> None:
		for i, option in enumerate(options):
			self.line(f"  {i + 1}) {option}")

	def ask(self, question: dict, render: Callable[[], None], parse: Callable[[str], dict]) -> dict:
		"""
		Shows the question with render, then reads lines until parse accepts one and gives the reply.
		Commands like help can be typed at any question; after one, the question is shown again.
		'coffers' is answered instead of the question, which the server then asks again.
		"""
		view = PlayerView.from_json(question["view"])
		render()
		while True:
			self.screen.write("> ")
			text = self.read_line()
			if text is None:
				raise Quit()
			text = text.strip()
			command = text.lower()
			if command in ("quit", "exit"):
				raise Quit()
			elif command in ("help", "?"):
				self.show_help()
			elif command == "cards":
				self.show_cards()
			elif command == "details":
				self.details = not self.details
				self.line("Details on: questions that list cards say what each one does. 'details' again turns them off." if self.details else "Details off.")
			elif command == "supply":
				self.show_supply(view)
			elif command == "status":
				self.show_full_status(view, question["player"])
			elif command == "trash":
				self.show_trash(view)
			else:
				try:
					words = tokens(command)
					if words and words[0] == "coffers":
						return self.reply(question, "spendCoffers", count=self.coffers_to_spend(question, view, words[1:]))
					return parse(text)
				except BadInput as e:
					self.line(str(e))
					continue
			render()

	def answer(self, question: dict) -> dict:
		ask = ask_from_json(question["ask"])
		match ask:
			case CardsAsk():
				return self.choose_cards(question, ask)
			case OptionAsk():
				return self.choose_option(question, ask)
			case OptionsAsk():
				return self.choose_options(question, ask)
			case YesNoAsk():
				# Enter answers where a slip costs little: no to trashing, yes to playing.
				default = {"TRASH": False, "PLAY": True}.get(ask.purpose)
				return self.ask_yes_no(question, default, lambda yes: self.reply(question, "yesNo", yes=yes))
			case AmountAsk():
				return self.choose_amount(question, ask)
			case NameAsk():
				return self.name_card(question, ask)
			case OrderAsk():
				return self.order_cards(question, ask)
			case BuyAsk():
				return self.choose_buy(question, ask)
			case _:
				self.line(f"This client can't answer a question of the kind \"{question["ask"].get("type")}\": it may be older than the server.")
				raise Quit()

	def choose_cards(self, question: dict, ask: CardsAsk) -> dict:
		options, view, seat = ask.options, PlayerView.from_json(question["view"]), question["player"]
		from_supply = all(option.zone.kind == "SUPPLY" for option in options)
		# Cards from more than one zone (Hermit's "from your discard pile or hand") are told apart
		# by zone too, so you can say which copy you mean.
		zones = list(dict.fromkeys(option.zone for option in options))
		by_zone = not from_supply and len(zones) > 1
		# One numbered line per different card. Supply piles stay in Supply order; other cards are
		# sorted, zone by zone in the order the options came in.
		groups: dict[tuple, list[OfferedCard]] = {}
		for option in options:
			groups.setdefault((option.name, option.zone if by_zone else None), []).append(option)
		grouped = list(groups.values())
		if not from_supply:
			grouped.sort(key=lambda copies: (zones.index(copies[0].zone), self.book.sort_key(copies[0].name)))
		notes = [self.zone_note(view, seat, copies[0]) if by_zone else "" for copies in grouped]
		labels = [copies[0].name + note for copies, note in zip(grouped, notes)]

		def reply(chosen: list[OfferedCard]) -> dict:
			return self.reply(question, "cards", cards=[option.id for option in chosen])

		forced = forced_answer(ask, grouped)
		if forced is not None:
			self.line(f"{question["prompt"]}: {", ".join(option.name for option in forced)}")
			return reply(forced)
		play_all = ask.purpose == "PLAY" and ask.min == 0 and all(self.book.is_type(o.name, "Treasure") for o in options)

		def render() -> None:
			self.line()
			self.show_status(view, seat)
			self.line(f"{question["prompt"]} {range_hint(ask, play_all)}")
			shown = [self.describe_option(view, copies, from_supply, note) for copies, note in zip(grouped, notes)]
			self.show_card_list(shown, [copies[0].name for copies in grouped])

		return self.ask(question, render, lambda text: reply(parse_cards(text, grouped, ask, play_all, labels)))

	def choose_buy(self, question: dict, ask: BuyAsk) -> dict:
		"""The Buy phase with Events: one list, the Supply's cards and then the Events, chosen by number or name, or Enter to stop."""
		view, seat = PlayerView.from_json(question["view"]), question["player"]
		names = [card.name for card in ask.cards] + [event.name for event in ask.events]
		labels = [self.describe_option(view, [card], True) for card in ask.cards] + [f"{self.screen.paint_event(event.name.ljust(NAME_WIDTH))} {event.cost}  (Event)" for event in ask.events]

		def render() -> None:
			self.line()
			self.show_status(view, seat)
			self.line(f"{question["prompt"]} (pick a card or an Event, or Enter for none)")
			self.show_card_list(labels, names)

		def parse(text: str) -> dict:
			words = tokens(text)
			if not words:
				return self.reply(question, "buy")
			if len(words) > 1:
				raise BadInput("Buy one at a time: you'll be asked again while you have Buys.")
			index = pick_index(words[0], names)
			if index < len(ask.cards):
				return self.reply(question, "buy", card=ask.cards[index].id)
			return self.reply(question, "buy", event=ask.events[index - len(ask.cards)].name)

		return self.ask(question, render, parse)

	def zone_note(self, view: PlayerView, seat: int, option: OfferedCard) -> str:
		"""Where an option is, when it could be in more than one zone: " (your hand)"."""
		zone = option.zone
		if zone.owner is None:
			whose = "the"
		elif zone.owner == seat:
			whose = "your"
		else:
			whose = f"{view.players[zone.owner].name}'s"
		return f" ({whose} {zone.name})"

	def describe_option(self, view: PlayerView, copies: list[OfferedCard], from_supply: bool, note: str = "") -> str:
		name = copies[0].name
		if not from_supply:
			return self.screen.paint(name) + note + ("" if len(copies) == 1 else f" x{len(copies)}")
		pile = next((p for p in view.supply if p.top and p.top.id == copies[0].id), None)
		left = pile.size if pile else 0
		return f"{self.screen.paint(name, name.ljust(NAME_WIDTH))} {copies[0].cost}  ({left} left)"

	def choose_option(self, question: dict, ask: OptionAsk) -> dict:
		options = ask.options

		def reply(index: int) -> dict:
			return self.reply(question, "option", index=index)

		# A plain yes or no that isn't about doing something to a card (Chancellor's): no default.
		if options == ("Yes", "No"):
			return self.ask_yes_no(question, None, lambda yes: reply(0 if yes else 1))

		def render() -> None:
			self.line()
			self.line(question["prompt"])
			self.show_options(options)

		return self.ask(question, render, lambda text: reply(pick_index(text, options)))

	def ask_yes_no(self, question: dict, default: bool | None, reply: Callable[[bool], dict]) -> dict:
		"""Asks for y or n. With a default, Enter answers it, and the prompt shows it as the capital letter."""
		hint = {True: "Y/n", False: "y/N", None: "y/n"}[default]

		def render() -> None:
			self.line()
			self.line(f"{question["prompt"]} ({hint})")

		return self.ask(question, render, lambda text: reply(parse_yes_no(text, default)))

	def choose_options(self, question: dict, ask: OptionsAsk) -> dict:
		options, count = ask.options, ask.count
		example = " ".join(str(i) for i in range(1, count + 1))

		def render() -> None:
			self.line()
			self.line(f"{question["prompt"]} (pick {count}, e.g. \"{example}\")")
			self.show_options(options)

		return self.ask(question, render, lambda text: self.reply(question, "options", indexes=parse_options(text, options, count)))

	def choose_amount(self, question: dict, ask: AmountAsk) -> dict:
		"""No numbered list: with amounts, "2" meaning the second option would be a trap."""
		labels = ask.amounts

		def render() -> None:
			self.line()
			self.line(f"{question["prompt"]} ({labels[0]} to {labels[-1]}; Enter: {labels[0]})")

		return self.ask(question, render, lambda text: self.reply(question, "option", index=parse_amount(text, labels)))

	def name_card(self, question: dict, ask: NameAsk) -> dict:
		suggestions = ask.suggestions
		known = list(dict.fromkeys([*suggestions, *(card["name"] for card in self.book.cards)]))  # without repeats, in order

		def render() -> None:
			self.line()
			self.line(f"{question["prompt"]} (type any card's name; 'supply' shows the Supply)")

		return self.ask(question, render, lambda text: self.reply(question, "name", name=parse_name(text, suggestions, known)))

	def order_cards(self, question: dict, ask: OrderAsk) -> dict:
		cards = ask.cards

		def render() -> None:
			self.line()
			self.line(f"{question["prompt"]}: list the numbers from the top card down (Enter keeps this order)")
			self.show_card_list([card.name for card in cards], [card.name for card in cards])

		def parse(text: str) -> dict:
			order = parse_order(text, len(cards))
			return self.reply(question, "cards", cards=[cards[i].id for i in order])

		return self.ask(question, render, parse)

	def coffers_to_spend(self, question: dict, view: PlayerView, args: list[str]) -> int:
		"""
		How many Coffers 'coffers N' spends, checked here so a mistake is shown at once. 'coffers'
		alone spends one: spending all of them was too easy to do by accident.
		"""
		spendable = question["coffers"]
		if view.players[question["player"]].coffers == 0:
			raise BadInput("You have no Coffers.")
		if spendable == 0:
			raise BadInput("You can only spend Coffers on your own turn.")
		count = 1 if not args else to_int(args[0]) if len(args) == 1 else None
		if count is None:
			raise BadInput(f"Type 'coffers' and how many to spend, like 'coffers 2' (you can spend {spendable}).")
		if count < 1:
			raise BadInput("Spend at least 1.")
		if count > spendable:
			raise BadInput(f"You have only {spendable} Coffers.")
		return count

	# ---- What the commands show ----

	def show_status(self, view: PlayerView, seat: int) -> None:
		"""Your counters on your own turn, how close the game is to ending, then your hand."""
		me = view.players[seat]
		turn = view.turn
		if turn is not None and turn.player == seat:
			ignored = " (more +Actions ignored)" if turn.actions_ignored else ""
			coffers = f" | Coffers {me.coffers}" if me.coffers > 0 else ""
			counters = f"Actions {turn.actions}{ignored} | Buys {turn.buys} | {cost_text(turn.coins, turn.potions)}{coffers}"
			self.line(f"{counters}    {self.end_of_game(view)}")
			if me.in_play:
				self.line(f"In play: {self.screen.grouped(names_of(me.in_play))}")
		self.line(f"Hand: {self.screen.grouped(names_of(me.hand)) or "(empty)"}")
		for zone in me.zones:
			if zone.face_down and zone.cards:
				label = "Set aside face down" if zone.zone.kind == "SET_ASIDE" else zone.zone.name
				self.line(f"{label}: {self.screen.grouped(names_of(zone.cards))}")
		# Everyone's, since they matter to everyone (Blockade: gaining a copy costs you a Curse).
		for each in view.players:
			face_up = [card for zone in each.zones if zone.zone.kind == "SET_ASIDE" and not zone.face_down for card in zone.cards or ()]
			if face_up:
				who = "You have" if each.seat == seat else f"{each.name} has"
				self.line(f"{who} set aside: {self.screen.grouped(names_of(face_up))}")
		self.show_momentary(view, seat)

	def show_momentary(self, view: PlayerView, seat: int) -> None:
		"""
		Everyone's cards out for the moment, while someone decides what to do with them: 'Looking
		at: Gold, Estate' (Catacombs), 'Revealed (Bob): Silver', or how many if you can't see them.
		"""
		for each in view.players:
			for zone in each.zones:
				if zone.zone.kind != "MOMENTARY":
					continue
				whose = "" if each.seat == seat else f" ({each.name})"
				shown = self.screen.grouped(names_of(zone.cards)) if zone.cards is not None else f"{zone.count} card{"" if zone.count == 1 else "s"}"
				name = zone.zone.name
				# Not `capitalize()`, which would lowercase the rest ("set aside by Possession").
				self.line(f"{name[:1].upper()}{name[1:]}{whose}: {shown}")

	@staticmethod
	def end_of_game(view: PlayerView) -> str:
		"""'Provinces left: 5 | Colonies left: 7 | Empty piles: 1/3': the ways the game can end."""
		end = view.game_end
		colonies = f" | Colonies left: {end.colonies_left}" if end.colonies_left is not None else ""
		return f"Provinces left: {end.provinces_left}{colonies} | Empty piles: {end.empty_piles}/{end.empty_piles_to_end}"

	def show_full_status(self, view: PlayerView, seat: int) -> None:
		me = view.players[seat]
		grouped = self.screen.grouped
		self.line()
		if me.deck_size is not None:
			top = f" ({me.discard_top.name} on top)" if me.discard_top else ""
			self.line(f"Deck: {me.deck_size} cards | Discard pile: {me.discard_size} cards{top}")
		self.line("Score: " + ", ".join(f"{"You" if p.seat == seat else p.name} {p.score}" for p in view.players))
		self.line(f"Hand: {grouped(names_of(me.hand)) or "(empty)"}")
		self.show_momentary(view, seat)
		if me.cards is not None:
			self.line(f"Your cards: {grouped(list(me.cards))}")
		for each in view.players:
			whose = "Your" if each.seat == seat else f"{each.name}'s"
			for zone in each.zones:
				if zone.zone.kind != "MAT":
					continue
				# Face down: only its owner sees what's there.
				contents = grouped(names_of(zone.cards)) if zone.cards is not None else f"{zone.count} card(s)"
				self.line(f"{whose} {zone.zone.name}: {contents}")
			for text in each.tokens:
				self.line(f"{whose} {text}")
			if each.vp_tokens > 0:
				self.line(f"{whose} VP tokens: {each.vp_tokens}")
			if each.coffers > 0:
				self.line(f"{whose} Coffers: {each.coffers}")
		if view.in_effect:
			self.line("In effect:")
			for text in view.in_effect:
				self.line(f"  {text}")

	def show_supply(self, view: PlayerView) -> None:
		self.line()
		for pile in view.supply:
			top = pile.top
			# A pile of several different cards (Ruins) says which is on top.
			shown = ([f"{top.name} on top"] if top is not None and top.name != pile.name else []) + list(pile.notes)
			notes = f"  ({", ".join(shown)})" if shown else ""
			if top is None:
				# An empty pile has no top card to ask, so it's colored by the types the server sends for it.
				self.line(f"  {self.screen.paint_types(pile.types, pile.name.ljust(NAME_WIDTH))} (empty){notes}")
			else:
				self.line(f"  {self.screen.paint(top.name, pile.name.ljust(NAME_WIDTH))} {pile.cost}  {pile.size} left{notes}")
		for text in view.shared:  # shared mats (Trade Route)
			self.line(f"  {text}")
		# A pile of one card shows its cost and count, as above; a pile of several (Rewards), what's in it.
		for pile in view.other_piles:
			cards = list(pile.cards or ())
			# A pile of one card is that card's color, even used up; a pile of several has no types to color by.
			name = self.screen.paint_types(pile.types, pile.name.ljust(NAME_WIDTH))
			if len(set(cards)) == 1:
				contents = f"{pile.cost}  {pile.size} left"
			else:
				contents = self.screen.grouped(cards) or "(empty)"
			self.line(f"  {name} {contents}  ({", ".join(pile.notes)})")
		for event in self.book.events:
			self.line(f"  {self.screen.paint_event(event["name"].ljust(NAME_WIDTH))} {event["cost"]}  (Event)")

	def show_trash(self, view: PlayerView) -> None:
		self.line()
		self.line(f"Trash: {self.screen.grouped(names_of(view.trash)) or "(empty)"}")

	def show_cards(self) -> None:
		self.line()
		for card in self.book.cards:
			self.line(f"  {self.screen.paint(card["name"])} {about_card(card)}")
		for event in self.book.events:
			self.line(f"  {self.screen.paint_event(event["name"])} {about_card(event)}")

	def show_card_list(self, labels: list[str], names: list[str]) -> None:
		"""
		A numbered list of cards: each label, for the card named at the same place in names. With
		'details' on, what each card does follows on its line, all lined up in a column after the
		longest label (in a Supply list, after the counts).
		"""
		width = len(str(len(labels)))
		numbered = [f"  {(str(i + 1) + ")").rjust(width + 1)} {label}" for i, label in enumerate(labels)]
		column = max((self.screen.shown_width(text) for text in numbered), default=0)
		for text, name in zip(numbered, names):
			card = self.book.by_name.get(name)
			if self.details and card:
				text += " " * (column - self.screen.shown_width(text) + 3) + about_card(card)
			self.line(text)

	def show_help(self) -> None:
		self.line()
		self.line("Answer with option numbers or card names: any unambiguous start works (\"sil\" for Silver).")
		self.line("Separate several with spaces or commas. Repeat one to take more copies: \"copper copper\" or \"1 1\".")
		self.line("  all      choose every option")
		self.line("  Enter    choose nothing (when playing Treasures: play them all, but not Spoils); at (y/N) or (Y/n), the capital one")
		self.line("  done     when playing Treasures: stop, keeping the rest in hand")
		self.line("  cards    what each card in this game does")
		self.line("  details  turn on or off saying what each card does whenever you're asked to pick cards")
		self.line("  supply   how many of each card are left")
		self.line("  status   your hand, deck, discard pile, cards and the score")
		self.line("  trash    what's in the trash")
		self.line("  coffers  on your turn, at any question: spend Coffers for +$1 each (\"coffers 2\"; alone, 1)")
		self.line("  quit     leave the game: it waits for you, and --token brings you back")


# ---- Running it ----


def run(
	client: Client, connect: Callable[[], Connection], hello: dict,
	retry_seconds: float = 60, wait: Callable[[float], None] = time.sleep,
) -> int:
	"""
	Plays the game to the end, coming back in after a dropped connection, for up to retry_seconds.
	Gives the exit status: 0 when the game is over or the player left, 1 when it couldn't go on.
	"""
	if "token" in hello:
		client.token = hello["token"]
	try:
		connection = connect()
	except OSError as e:
		client.line(f"Can't connect to the server: {e}")
		return 1
	while True:
		try:
			client.play(connection, hello)
			connection.close()
			return 0
		except Quit:
			connection.close()
			client.line()
			client.line(f"You left the game. It waits for you: come back with --token {client.token}" if client.token else "You left.")
			return 0
		except ConnectionLost as e:
			connection.close()
			if client.over:
				return 0
			if not client.seated or client.token is None:
				client.line(f"The connection ended: {e}")  # the server said why, if it refused the hello
				return 1
			client.line("The connection dropped. Trying to get back in...")
			hello = {"type": "hello", "protocol": PROTOCOL_VERSION, "token": client.token}
			connection = reconnect(connect, retry_seconds, wait)
			if connection is None:
				client.line(f"Couldn't get back in. Try again later with --token {client.token}")
				return 1


def reconnect(connect: Callable[[], Connection], retry_seconds: float, wait: Callable[[float], None]) -> Connection | None:
	deadline = time.monotonic() + retry_seconds
	while True:
		try:
			return connect()
		except OSError:
			if time.monotonic() >= deadline:
				return None
			wait(2)


def parse_address(text: str) -> tuple[str, int]:
	"""'host' or 'host:port'."""
	host, _, port = text.rpartition(":")
	if not host:
		return text, DEFAULT_PORT
	if not port.isdigit():
		raise ValueError(f"'{port}' isn't a port number")
	return host, int(port)


def read_console_line() -> str | None:
	try:
		return input()
	except EOFError:
		return None


def main(argv: list[str] | None = None) -> int:
	parser = argparse.ArgumentParser(description="Play Dominion in a game hosted with `dominion serve`.")
	parser.add_argument("server", nargs="?", default="localhost", help=f"host or host:port (default: localhost:{DEFAULT_PORT})")
	parser.add_argument("-n", "--name", help="your name, to join a game")
	parser.add_argument("-t", "--token", help="the token you were given, to come back to your place in a game")
	parser.add_argument(
		"-y", "--symbols", choices=["plain", "emoji"], default="plain",
		help="how to show $ and Potions: plain (+$3, the default) or emoji",
	)
	parser.add_argument("-k", "--colors", action="store_true", help="color card names by type")
	args = parser.parse_args(argv)
	if not args.name and not args.token:
		parser.error("give --name to join a game, or --token to come back to one")
	try:
		host, port = parse_address(args.server)
	except ValueError as e:
		parser.error(str(e))
	# Whatever the console's code page, never fail on a character it can't show.
	sys.stdout.reconfigure(encoding="utf-8" if args.symbols == "emoji" else sys.stdout.encoding, errors="replace")
	hello = {"type": "hello", "protocol": PROTOCOL_VERSION}
	hello.update({"token": args.token} if args.token else {"name": args.name})
	client = Client(Screen(args.symbols, args.colors), read_console_line)
	try:
		return run(client, lambda: Connection(host, port), hello)
	except KeyboardInterrupt:
		client.line()
		client.line(f"You left the game. It waits for you: come back with --token {client.token}" if client.token else "You left.")
		return 0


if __name__ == "__main__":
	sys.exit(main())
