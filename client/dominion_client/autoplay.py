"""
Autoplay: questions the client answers by itself, each kind only if the player turns it on, as
dominion.games has them. The server still asks everything the rules allow; autoplay just saves
asking the person when one answer is clearly right.

The settings are in dominion.toml, in the client's folder (the one with the dominion_client package in it), under
[autoplay], each a name and true or false:

	[autoplay]
	coin-of-the-realm = true

What it doesn't say, defaults.toml in the package does: every setting, as a new dominion.toml starts out.

One more setting is a list of card names, not true or false: treasures, the Treasures Enter plays, in that
order, when you're playing Treasures (any other you name to play it). Unlike the others it isn't turned off by
the 'autoplay' command: it only says what Enter means. With no list at all, Enter plays every Treasure on offer.
"""

import tomllib
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

from .messages import Ask, OptionAsk, PlayerView, reply_to
from .screen import CardBook

SETTINGS_FILE = "dominion.toml"
# Every setting's default, and what a new settings file starts as (with the package's server, if it has one).
DEFAULTS_FILE = Path(__file__).resolve().parent / "defaults.toml"
# The file's settings outside [autoplay]: the player's own (see settings.py), which autoplay leaves alone.
PLAYER_SETTINGS = ("name", "server")
AUTOPLAY_TREASURES = "treasures"

# What a setting does when it's on: the reply to the question, or None to ask the player after all.
type Rule = Callable[[dict, Ask, PlayerView, CardBook], dict | None]


def coin_of_the_realm(question: dict, ask: Ask, view: PlayerView, book: CardBook) -> dict | None:
	"""
	Asked whether to call Coin of the Realm, and nothing else: no, unless its +2 Actions could be
	used now. That's in your own Action phase, with no Actions left (and +Actions not ignored, as
	after Snowy Village), and an Action in hand, by its types now (an Estate under Inheritance).
	It's offered again after every Action, so waiting never loses anything. Still asked inside a
	Throne Room, though its second play needs no Action: the question doesn't say it's inside one.
	"""
	if not isinstance(ask, OptionAsk) or ask.step != "react" or (none := ask.none_index()) is None:
		return None
	responses = [key for i, key in enumerate(ask.keys) if i != none]
	if not responses or any(key.kind != "card" or key.name != "Coin of the Realm" for key in responses):
		return None
	seat, turn = question["player"], view.turn
	hand = view.players[seat].hand
	could_help = (
		turn is not None and turn.player == seat and turn.phase == "ACTION" and turn.actions == 0 and not turn.actions_ignored
		and hand is not None and any(book.is_type(card.name, "Action") for card in hand)
	)
	return None if could_help else reply_to(question, "option", index=none)


@dataclass(frozen=True)
class Setting:
	"""One kind of question autoplay can answer: its name in the file, what it does, and the rule."""

	name: str
	about: str
	rule: Rule


SETTINGS = (
	Setting(
		"coin-of-the-realm",
		"Don't ask to call Coin of the Realm unless it could help now: in your Action phase, with no Actions left and an Action in hand.",
		coin_of_the_realm,
	),
)


@dataclass(frozen=True)
class Autoplay:
	"""The settings that are on, and the file they're from (where it would be, if there's none)."""

	on: frozenset[str] = frozenset()
	path: Path | None = None
	autoplay_treasures: tuple[str, ...] | None = None  # the Treasures Enter plays, in order; None if no file says (all of them)

	def answer(self, question: dict, ask: Ask, view: PlayerView, book: CardBook) -> dict | None:
		"""The reply to question, if a setting that's on answers it; otherwise None, to ask the player."""
		for setting in SETTINGS:
			if setting.name in self.on:
				reply = setting.rule(question, ask, view, book)
				if reply is not None:
					return reply
		return None


def client_folder() -> Path:
	"""Where the client is: the folder with the dominion_client package in it, where its files are kept (settings, the rejoin file)."""
	return Path(__file__).resolve().parent.parent


def read_toml(path: Path) -> tuple[dict, list[str]]:
	"""What the TOML file at path says ({} if there's none), and what's wrong with it, if anything."""
	try:
		with path.open("rb") as file:
			return tomllib.load(file), []
	except FileNotFoundError:
		return {}, []
	except (OSError, tomllib.TOMLDecodeError) as e:
		return {}, [f"Can't read {path}, so its settings are left out: {e}"]


def load(path: Path | None = None, defaults: Path = DEFAULTS_FILE) -> tuple[Autoplay, list[str]]:
	"""
	The settings in the file at path (by default dominion.toml in the client's folder), each the defaults' where
	it doesn't say, and what's wrong with them, if anything: what can't be used is left out, and the rest still counts.
	"""
	path = path or client_folder() / SETTINGS_FILE
	names = [setting.name for setting in SETTINGS]
	on: set[str] = set()
	autoplay_treasures = None
	problems: list[str] = []
	for file in (defaults, path):  # the player's own last, so theirs win
		data, wrong = read_toml(file)
		problems += wrong
		problems += [f"{file}: there's no setting [{key}], so it's left out." for key in data if key not in ("autoplay", *PLAYER_SETTINGS)]
		table = data.get("autoplay", {})
		if not isinstance(table, dict):
			problems.append(f"{file}: autoplay should be a table, [autoplay], so it's left out.")
			continue
		for key, value in table.items():
			if key == AUTOPLAY_TREASURES:
				if isinstance(value, list) and all(isinstance(name, str) for name in value):
					autoplay_treasures = tuple(value)
				else:
					problems.append(f"{file}: autoplay setting {key!r} should be a list of card names, so it's left out.")
			elif key not in names:
				problems.append(f"{file}: there's no autoplay setting {key!r}, so it's left out. There are: {", ".join([*names, AUTOPLAY_TREASURES])}.")
			elif not isinstance(value, bool):
				problems.append(f"{file}: autoplay setting {key!r} should be true or false, so it's left out.")
			elif value:
				on.add(key)
			else:
				on.discard(key)
	return Autoplay(frozenset(on), path, autoplay_treasures), problems
