"""
How things are shown: amounts of $, Potions and Debt in the chosen symbols, card names in color, the
cards' costs and types as the welcome and the latest view say (CardBook), and the log's lines
tidied up.
"""

import argparse
import itertools
import re
import shutil
import sys
from collections.abc import Callable, Sequence
from dataclasses import dataclass, field

from .encyclopedia import Encyclopedia
from .encyclopedia import default as default_encyclopedia
from .messages import Cost


NAME_WIDTH = 18

# The space between columns laid out side by side (Screen.columns), and the width assumed when the terminal's can't be found.
COLUMN_GAP = 3
DEFAULT_WIDTH = 100


@dataclass(frozen=True)
class Column:
	"""
	One column of a table laid out side by side (Screen.columns): its title, and its rows, each a number to pick it by
	(or None, for a row that can't be picked) and its text, which may have colors and amount tokens in it.
	"""

	title: str
	rows: list[tuple[int | None, str]] = field(default_factory=list)


class Plain(argparse.Action):
	"""--plain: plain text, which is --symbols plain and --no-colors. Later options still say otherwise (--plain --colors)."""

	def __init__(self, option_strings, dest, **kwargs):
		super().__init__(option_strings, dest, nargs=0, default=argparse.SUPPRESS, **kwargs)

	def __call__(self, parser, namespace, values, option_string=None):
		namespace.symbols = "plain"
		namespace.colors = False


def add_display_options(parser: argparse.ArgumentParser) -> None:
	"""
	How things are shown, for every way of starting the client: emoji for $, Potions and Debt and
	colored card names, unless --plain says plain text (args.symbols and args.colors are then set).
	"""
	parser.add_argument(
		"-y", "--symbols", choices=["plain", "emoji"], default="emoji",
		help="how to show $, Potions and Debt: emoji (the default) or plain (+$3)",
	)
	parser.add_argument("-k", "--colors", action=argparse.BooleanOptionalAction, default=True, help="color card names by type (the default; --no-colors turns it off)")
	parser.add_argument("-p", "--plain", action=Plain, help="plain text: no colors, and +$3 for $ (the same as --symbols plain --no-colors)")


# The card types in the order they're printed on a card, which is how the server lists cards: by
# the first type each has.
TYPE_ORDER = [
	"Action", "Treasure", "Night", "Duration", "Attack", "Traveller", "Reserve", "Knight", "Victory", "Castle", "Curse", "Reaction",
	"Command", "Prize", "Reward", "Ruins", "Shelter", "Looter", "Gathering", "Spirit", "Zombie",
	"Heirloom", "Fate", "Doom",
]

# Name colors (--colors): the first of these types a card has decides its color; any other card is gray.
TYPE_COLORS = [
	("Curse", (170, 90, 200)),
	("Shelter", (225, 70, 60)),
	("Victory", (70, 190, 90)),
	("Treasure", (240, 200, 40)),
	("Reaction", (80, 140, 240)),
	("Ruins", (150, 100, 60)),
	("Reserve", (210, 180, 140)),
	("Duration", (240, 140, 40)),
	("Night", (74, 96, 107)),
]
ACTION_COLOR = (160, 160, 160)
BOON_COLOR = (235, 215, 150)  # a Boon has no card types; a pale gold, like the sky on its card
HEX_COLOR = (150, 120, 190)  # a Hex's dusky violet
STATE_COLOR = (200, 200, 210)  # a State's pale gray, which its card's frame is
ARTIFACT_COLOR = (205, 165, 110)  # an Artifact's tan, which its card's frame is
PROJECT_COLOR = (240, 150, 190)  # a Project's pink, which its card's frame is


def color_of_types(types: Sequence[str]) -> tuple[int, int, int]:
	"""The name color for something with these types: the first of TYPE_COLORS it has, else the Action gray."""
	for card_type, rgb in TYPE_COLORS:
		if card_type in types:
			return rgb
	return ACTION_COLOR


# An amount in text, as a token: "{$3}", "{$}" alone, "{P}" for a Potion, "{D8}" for Debt ("{D}" for the Debt token itself),
# and "{VP}" for a Victory point. The groups are the $'s digits, the Potion, the Debt's digits and the VP. (The server
# sends text this way since protocol 18, the encyclopedia's text has them too, and this client's own text uses them.)
TOKEN = re.compile(r"\{(?:\$(\d*)|(P)|D(\d*)|(VP))\}")
# A thing in the server's rich text (since protocol 38): "{card:Gold}", a card's name (or a pile's, a Boon's, an
# Event's...), and "{player:1}", another player, by seat. The groups are the kind and the name or seat.
THING = re.compile(r"\{(card|player):([^}]*)\}")


def plain(text: str, player_name: Callable[[int], str]) -> str:
	"""Rich text as plain words, with no colors: "{card:Gold}" as "Gold", "{player:1}" as the player's name."""
	return THING.sub(lambda match: player_name(int(match[2])) if match[1] == "player" else match[2], text)


VICTORY_EMOJI = "\U0001F6E1\ufe0f"  # a shield, for a Victory point; the second character makes it the colored emoji, not a plain symbol

COLOR_CODE = re.compile(r"\x1b\[[0-9;]*m")  # what colors text in a terminal, which takes up no room on the screen

# A word of rich text, for wrapping it: what's between spaces, but a thing in braces whole ("{card:Throne Room}),").
RICH_WORD = re.compile(r"(?:\{[^}]*\}|[^\s{])+")
MIN_TEXT_WIDTH = 30  # the narrowest a card's text is wrapped to (Screen.card_table), however narrow the screen


TYPES_PER_LINE = 2  # how many of a card's types go on a line, at most (split_types)
TYPES_INDENT = 2  # how far a card's types are indented under its name, in 'cards'


def split_types(types: Sequence[str], width: int) -> list[str]:
	"""
	A card's types, "Night-Duration-Spirit", on as many lines as they need: at most TYPES_PER_LINE on each and at
	most width long, each line but the last ending in a hyphen.
	"""
	pieces = [f"{card_type}-" for card_type in types[:-1]] + list(types[-1:])  # "Night-", "Duration-", "Spirit"
	lines: list[str] = []
	on_line = 0  # how many types are on the last line
	for piece in pieces:
		if lines and on_line < TYPES_PER_LINE and len(lines[-1]) + len(piece) <= width:
			lines[-1] += piece
			on_line += 1
		else:
			lines.append(piece)
			on_line = 1
	return lines


# A line of bonuses, after its place in the log's tree (events.tree_marks): only one at the same place can join it.
BONUS_LINE = re.compile(r"((?:\. )*(?:You get|.+ gets) )\+.*")


def join_bonuses(lines: list[str]) -> list[str]:
	"""A player's bonuses in a row as one line: ". Bob gets +2 Actions, +1 Buy, +$2" (Festival)."""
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
	"""Runs of the same line as one, with a count: "You play Copper x3"."""
	result = []
	for i, text in enumerate(lines):
		if i > 0 and lines[i - 1] == text:
			continue
		count = 1
		while i + count < len(lines) and lines[i + count] == text:
			count += 1
		result.append(text if count == 1 else f"{text} x{count}")
	return result


class CardBook:
	"""
	The game's cards, by name, from the welcome: the cards, Events, Landmarks, Projects, Boons, Hexes, States and Artifacts in it. What each is, as
	printed, is the encyclopedia's (its cost, types and text), which also has the kingdom's piles that
	aren't cards (Knights), by name, for showing the kingdom, though they aren't listed with the cards.
	types_now and costs_now are the latest view's: the cards whose types or cost are different for now.
	"""

	def __init__(
		self, cards: list[str], events: list[str] | None = None, landmarks: list[str] | None = None,
		encyclopedia: Encyclopedia | None = None, boons: list[str] | None = None,
		hexes: list[str] | None = None, states: list[str] | None = None, artifacts: list[str] | None = None,
		projects: list[str] | None = None,
	):
		self.cards = cards
		self.events = events or []
		self.landmarks = landmarks or []
		self.boons = boons or []
		self.hexes = hexes or []
		self.states = states or []
		self.artifacts = artifacts or []
		self.projects = projects or []
		self.names = [*cards, *self.events, *self.landmarks, *self.projects, *self.boons, *self.hexes, *self.states, *self.artifacts]
		self.encyclopedia = encyclopedia or default_encyclopedia()
		self.types_now: dict[str, tuple[str, ...]] = {}
		self.costs_now: dict[str, Cost] = {}

	def knows(self, name: str) -> bool:
		"""Whether this is a card, Event, Landmark, Project, Boon, Hex, State, Artifact or pile that can be described."""
		return name in self.names or name in self.encyclopedia

	def printed_types(self, name: str) -> Sequence[str]:
		return self.encyclopedia.types(name)

	def printed_cost(self, name: str) -> Cost | None:
		"""A card's printed cost; None for what has none (a Landmark, a Boon, a Hex, a State, an Artifact) or isn't known."""
		return self.encyclopedia.cost(name)

	def types(self, name: str) -> Sequence[str]:
		"""A card's types now: the printed ones, unless the latest view says they're different for now."""
		return self.types_now.get(name) or self.printed_types(name)

	def cost(self, name: str) -> Cost | None:
		"""A card's cost now: the printed one, unless the latest view says it's different for now."""
		return self.costs_now.get(name) or self.printed_cost(name)

	def summary(self, name: str) -> str:
		"""What a card does, on one line: the encyclopedia's text, with its lines divided by " / "."""
		return " / ".join(line for paragraph in self.encyclopedia.text(name) for line in paragraph.split("\n"))

	def brief(self, name: str) -> list[str]:
		"""What a card does, in short: the encyclopedia's brief, a few short lines, if it has one."""
		return self.encyclopedia.brief(name)

	def is_type(self, name: str, card_type: str) -> bool:
		return card_type in self.types(name)

	def sort_key(self, name: str):
		"""The order cards are listed in: by type (Actions, then Treasures, ...), then most expensive first."""
		orders = [TYPE_ORDER.index(t) for t in self.types(name) if t in TYPE_ORDER]
		cost = self.cost(name) or Cost()
		return min(orders, default=len(TYPE_ORDER)), -cost.coins, -cost.potions, -cost.debt, name

	def color(self, name: str) -> tuple[int, int, int]:
		return color_of_types(self.types(name))


class Screen:
	"""Where everything is printed: amounts of $ and Potions in the chosen symbols, card names in color if asked."""

	def __init__(self, symbols: str = "plain", colors: bool = False, write: Callable[[str], None] | None = None, width: int | None = None):
		self.symbols = symbols
		self.colors = colors
		self.write = write or self._print
		self.book = CardBook([])
		self.width = width  # how wide the screen is, in columns; None for the terminal's width, asked each time (it may be resized)

	def available_width(self) -> int:
		"""How many columns of text fit on a line: the width given, or the terminal's."""
		return self.width or shutil.get_terminal_size((DEFAULT_WIDTH, 24)).columns

	@staticmethod
	def _print(text: str) -> None:
		sys.stdout.write(text)
		sys.stdout.flush()

	def render(self, text: str) -> str:
		"""
		text with its amount tokens in this screen's symbols: "+{$3}" as "+$3" or "+3🪙", "{$4}{P}" as "$4P" or
		"4🪙🧪", "{$4} {D3}" as "$4 3D" or "4🪙 3🛑" (a stop sign, which looks most like the Debt token), and
		{VP} as "🛡️" (a shield) or "VP". Anything else in braces is left as it is.
		"""
		emoji = self.symbols == "emoji"

		def symbol(match: re.Match[str]) -> str:
			digits, potion, debt, victory = match.groups()
			if victory:
				return VICTORY_EMOJI if emoji else "VP"
			if potion:
				return "🧪" if emoji else "P"
			if debt is not None:
				return f"{debt}🛑" if emoji else f"{debt}D"
			return f"{digits}🪙" if emoji else f"${digits}"

		return TOKEN.sub(symbol, text)

	def coins(self, amount: int) -> str:
		"""An amount of $: "$3", or "3🪙"."""
		return f"{amount}🪙" if self.symbols == "emoji" else f"${amount}"

	def vp(self, amount: int) -> str:
		"""An amount of VP: "6 VP", or "6🛡️"."""
		return f"{amount}{VICTORY_EMOJI}" if self.symbols == "emoji" else f"{amount} VP"

	def cost(self, cost: Cost | None) -> str:
		"""
		A cost in this screen's symbols: "$4", "$4P" with a Potion, "8D" with Debt (the $ is left out
		when it's $0 and there's Debt), "$4 3D" with both; or "4🪙🧪", "8🛑", "4🪙 3🛑". Nothing for no cost.
		"""
		if cost is None:
			return ""
		emoji = self.symbols == "emoji"
		parts = []
		if cost.coins or cost.potions or not cost.debt:
			parts.append(self.coins(cost.coins) + ("🧪" if emoji else "P") * cost.potions)
		if cost.debt:
			parts.append(f"{cost.debt}🛑" if emoji else f"{cost.debt}D")
		return " ".join(parts)

	def cost_of(self, data: dict | None) -> str:
		"""The same for a cost still as JSON, in a dictionary's "cost" (the welcome's); nothing if there's none."""
		return self.cost(Cost.from_json(data) if data else None)

	def card_table(self, painted: Sequence[tuple[str, str]], indent: int = 2) -> list[str]:
		"""
		What 'cards' shows of these cards (each its name and its name as shown, painted as what it is), as lines:
		each card's name and cost over its types (indented under the name) on the left, its text on the right, wrapped to
		fit the screen. The types go on as many lines as they need under the cost too, two to a line at most, split after
		a hyphen.
		"""
		names = [name for name, _ in painted]
		costs = [self.cost(self.book.printed_cost(name)) for name in names]
		name_width = max((len(name) for name in names), default=0)
		cost_width = max((self.shown_width(cost) for cost in costs), default=0)
		# As wide as a name and its cost, or as the longest type (which can't be split) indented under it.
		longest_type = max((len(card_type) for name in names for card_type in self.book.printed_types(name)), default=0)
		left_width = max(name_width + (2 + cost_width if cost_width else 0), TYPES_INDENT + longest_type)
		text_width = max(MIN_TEXT_WIDTH, self.available_width() - indent - left_width - COLUMN_GAP)
		lines = []
		for (name, shown), cost in zip(painted, costs):
			left = [f"{shown}{" " * (name_width - len(name))}  {cost}".rstrip() if cost else shown]
			left += [" " * TYPES_INDENT + types for types in split_types(self.book.printed_types(name), left_width - TYPES_INDENT)]
			right = self.card_text_lines(name, text_width)
			lines += self.side_by_side([left, right], [left_width, text_width], indent)
		return lines

	def card_text_lines(self, name: str, width: int) -> list[str]:
		"""A card's text wrapped to width: each of its lines on a new line, but its bonuses ("+1 Card", "+2 Actions") together."""
		lines: list[str] = []
		bonuses = False  # whether the last line is bonuses, which another can go on
		for paragraph in self.book.encyclopedia.text(name):
			for text in paragraph.split("\n"):
				bonus = text.startswith("+") and len(text) <= 12
				if bonus and bonuses:
					lines[-1] += f", {text}"
				else:
					lines.append(text)
				bonuses = bonus
		# The text is rich text, with the cards in it marked ({card:Gold}), and no players: str stands in for their names.
		return [self.rich(line, str) for text in lines for line in self.wrap(text, width)]

	def wrap(self, text: str, width: int) -> list[str]:
		"""Rich text broken into lines of at most width as shown (in this screen's symbols), between words; a card named in it ({card:Throne Room}) is one word."""
		lines: list[str] = []
		for word in RICH_WORD.findall(text):
			if lines and self.shown_width(plain(f"{lines[-1]} {word}", str)) <= width:
				lines[-1] += f" {word}"
			else:
				lines.append(word)
		return lines or [""]

	def line(self, text: str = "") -> None:
		self.write(self.render(text) + "\n")

	def bell(self) -> None:
		"""Rings the terminal's bell (a sound, or a flash, as the terminal is set up), to get the person's attention."""
		self.write("\a")

	def shown_width(self, text: str) -> int:
		"""How many columns text takes once printed: amounts in these symbols, no color codes, an emoji two wide."""
		shown = COLOR_CODE.sub("", self.render(text))
		return sum(0 if char == "\ufe0f" else 2 if ord(char) > 0xFFFF else 1 for char in shown)  # U+FE0F only asks for the emoji look

	def columns(self, columns: Sequence[Column], indent: int = 2) -> list[str]:
		"""
		The columns side by side, as lines: each one's title over its rows, each row after its number ("1) Village"),
		and the titles and the rows with no number lined up with the rows' text. The columns are as wide as their
		widest row, COLUMN_GAP apart. If they don't fit across the screen, they're one under another instead.
		"""
		numbers = [number for column in columns for number, _ in column.rows if number is not None]
		digits = max((len(str(number)) for number in numbers), default=0)
		margin = digits + 2 if digits else 0  # "12) "

		def row(number: int | None, text: str) -> str:
			if number is None:
				return " " * margin + text
			return f"{number})".rjust(digits + 1) + " " + text

		blocks = [[" " * margin + column.title, *(row(number, text) for number, text in column.rows)] for column in columns]
		widths = [max(self.shown_width(text) for text in block) for block in blocks]
		if indent + sum(widths) + COLUMN_GAP * (len(blocks) - 1) > self.available_width() and len(blocks) > 1:
			lines: list[str] = []
			for block in blocks:
				if lines:
					lines.append("")
				lines.extend(" " * indent + text for text in block)
			return lines
		return self.side_by_side(blocks, widths, indent)

	def grid(self, columns: Sequence[Column], indent: int = 2) -> list[str]:
		"""
		The columns (with no numbers) all as wide as the widest, as many to a row as fit across the screen, the rows
		a line apart: for many short columns, like the cards' short texts.
		"""
		blocks = [[column.title, *(text for _, text in column.rows)] for column in columns]
		width = max((self.shown_width(text) for block in blocks for text in block), default=0)
		across = max(1, (self.available_width() - indent + COLUMN_GAP) // (width + COLUMN_GAP))
		lines: list[str] = []
		for start in range(0, len(blocks), across):
			if lines:
				lines.append("")
			row = blocks[start:start + across]
			lines += self.side_by_side(row, [width] * len(row), indent)
		return lines

	def side_by_side(self, blocks: Sequence[Sequence[str]], widths: Sequence[int], indent: int) -> list[str]:
		"""Blocks of lines next to each other, each padded to its width, COLUMN_GAP apart."""
		lines = []
		for texts in itertools.zip_longest(*blocks, fillvalue=""):
			padded = [text + " " * (width - self.shown_width(text)) for text, width in zip(texts, widths)]
			lines.append((" " * indent + (" " * COLUMN_GAP).join(padded)).rstrip())
		return lines

	def paint(self, name: str, text: str | None = None) -> str:
		"""text (the card's name, maybe padded) in the card's color, if colors are on."""
		text = name if text is None else text
		if not self.colors:
			return text
		red, green, blue = self.book.color(name)
		return f"\x1b[38;2;{red};{green};{blue}m{text}\x1b[0m"

	def rich(self, text: str, player_name: Callable[[int], str], you: int | None = None) -> str:
		"""
		The server's rich text as this screen shows it: each card in it painted (if colors are on) and each player
		by name, the one at seat you marked as yours (see own_name), since the server names every player, the one it
		asks too. Its amounts are left as tokens, for line to put in this screen's symbols.
		"""
		def thing(match: re.Match) -> str:
			if match[1] != "player":
				return self.paint_thing(match[2])
			seat = int(match[2])
			return self.own_name(player_name(seat)) if seat == you else player_name(seat)
		return THING.sub(thing, text)

	def own_name(self, name: str) -> str:
		"""This screen's own player's name, marked: in bold if colors are on, otherwise after an asterisk ("*Bob")."""
		return f"\x1b[1m{name}\x1b[0m" if self.colors else f"*{name}"

	def paint_thing(self, name: str) -> str:
		"""Anything card-shaped by name, painted as its kind is: a card by its types, a Boon, Hex, State or Artifact, an Event, a Landmark, a Project."""
		types = self.book.printed_types(name)
		for kind, paint in (("Boon", self.paint_boon), ("Hex", self.paint_hex), ("State", self.paint_state), ("Artifact", self.paint_artifact),
				("Event", self.paint_event), ("Landmark", self.paint_landmark), ("Project", self.paint_project)):
			if kind in types:
				return paint(name)
		return self.paint(name)

	def paint_types(self, types: Sequence[str] | None, text: str) -> str:
		"""text in the color of something with these types (a pile, even a used-up one), if colors are on and there are types."""
		if not self.colors or types is None:
			return text
		red, green, blue = color_of_types(types)
		return f"\x1b[38;2;{red};{green};{blue}m{text}\x1b[0m"

	def paint_event(self, text: str) -> str:
		"""text, an Event's name, in the Actions' gray (an Event has no types), if colors are on."""
		return self.paint_types((), text)

	def paint_landmark(self, text: str) -> str:
		"""text, a Landmark's name, in the Victory cards' green, if colors are on."""
		return self.paint_types(("Victory",), text)

	def paint_project(self, text: str) -> str:
		"""text, a Project's name, in a pink, if colors are on."""
		return self.paint_rgb(PROJECT_COLOR, text)

	def paint_boon(self, text: str) -> str:
		"""text, a Boon's name, in a pale gold, if colors are on."""
		return self.paint_rgb(BOON_COLOR, text)

	def paint_hex(self, text: str) -> str:
		"""text, a Hex's name, in a dusky violet, if colors are on."""
		return self.paint_rgb(HEX_COLOR, text)

	def paint_state(self, text: str) -> str:
		"""text, a State's name, in a pale gray, if colors are on."""
		return self.paint_rgb(STATE_COLOR, text)

	def paint_artifact(self, text: str) -> str:
		"""text, an Artifact's name, in a tan, if colors are on."""
		return self.paint_rgb(ARTIFACT_COLOR, text)

	def paint_rgb(self, rgb: tuple[int, int, int], text: str) -> str:
		"""text in this color, if colors are on."""
		red, green, blue = rgb
		return f"\x1b[38;2;{red};{green};{blue}m{text}\x1b[0m" if self.colors else text

	def warn(self, text: str) -> str:
		"""text that should stand out (cheats are on), in bold red if colors are on."""
		return f"\x1b[1;38;2;230;60;60m{text}\x1b[0m" if self.colors else text

	def call(self, text: str) -> str:
		"""text that calls the person back to the game (their go has come), in bold green if colors are on."""
		return f"\x1b[1;38;2;60;200;90m{text}\x1b[0m" if self.colors else text

	def in_order(self, names: list[str]) -> str:
		"""'Encampment x5, Plunder x5': the cards in the order given (a pile's, top first), with a count for copies in a row."""
		runs: list[tuple[str, int]] = []
		for name in names:
			if runs and runs[-1][0] == name:
				runs[-1] = (name, runs[-1][1] + 1)
			else:
				runs.append((name, 1))
		return ", ".join(self.paint(name) + ("" if count == 1 else f" x{count}") for name, count in runs)

	def grouped(self, names: list[str]) -> str:
		"""'Smithy, Copper x3, Estate': the cards in listing order, with a count for copies."""
		return ", ".join(self.counts(names))

	def counts(self, names: list[str]) -> list[str]:
		"""['Smithy', 'Copper x3', 'Estate']: each different card once, in listing order, with a count for copies."""
		counts: dict[str, int] = {}
		for name in sorted(names, key=self.book.sort_key):
			counts[name] = counts.get(name, 0) + 1
		return [self.paint(name) + ("" if count == 1 else f" x{count}") for name, count in counts.items()]
