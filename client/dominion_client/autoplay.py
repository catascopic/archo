"""
Autoplay: questions the client answers by itself, each kind only if the player turns it on, as
dominion.games has them. The server still asks everything the rules allow; autoplay just saves
asking the person when one answer is clearly right.

The settings are in dominion.toml, in the client's folder (the one with the dominion_client package in it), under
[autoplay], each a name and true or false:

	[autoplay]
	coin-of-the-realm = true

With no file, they're all off.

One more setting is a list of card names, not true or false: enter-plays, the Treasures Enter plays when
you're playing Treasures (any other you name to play it):

	[autoplay]
	enter-plays = ["Copper", "Silver", "Gold", "Platinum"]

Without it, Enter plays them all but those with a cost or a choice (parsing.KEPT_BY_ENTER). Unlike the
others it isn't turned off by the 'autoplay' command: it only says what Enter means.
"""

import tomllib
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

from .messages import Ask, CardsAsk, PlayerView, reply_to
from .screen import CardBook

SETTINGS_FILE = "dominion.toml"
# The file's settings outside [autoplay]: the player's own (see settings.py), which autoplay leaves alone.
PLAYER_SETTINGS = ("name", "server")
ENTER_PLAYS = "enter-plays"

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
	if not isinstance(ask, CardsAsk) or ask.purpose != "REACT" or not ask.optional:
		return None
	if not ask.options or any(option.name != "Coin of the Realm" for option in ask.options):
		return None
	seat, turn = question["player"], view.turn
	hand = view.players[seat].hand
	could_help = (
		turn is not None and turn.player == seat and turn.phase == "ACTION" and turn.actions == 0 and not turn.actions_ignored
		and hand is not None and any(book.is_type(card.name, "Action") for card in hand)
	)
	return None if could_help else reply_to(question, "cards", cards=[])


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
	enter_plays: frozenset[str] | None = None  # the Treasures Enter plays; None if the file doesn't say (all but KEPT_BY_ENTER)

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


def load(path: Path | None = None) -> tuple[Autoplay, list[str]]:
	"""
	The settings in the file at path (by default dominion.toml in the client's folder), and what's
	wrong with it, if anything: what can't be used is left off, and the rest still counts.
	"""
	path = path or client_folder() / SETTINGS_FILE
	try:
		with path.open("rb") as file:
			data = tomllib.load(file)
	except FileNotFoundError:
		return Autoplay(path=path), []
	except (OSError, tomllib.TOMLDecodeError) as e:
		return Autoplay(path=path), [f"Can't read {path}, so autoplay is off: {e}"]
	problems = [f"{path}: there's no setting [{key}], so it's left out." for key in data if key not in ("autoplay", *PLAYER_SETTINGS)]
	table = data.get("autoplay", {})
	if not isinstance(table, dict):
		return Autoplay(path=path), problems + [f"{path}: autoplay should be a table, [autoplay], so autoplay is off."]
	names = [setting.name for setting in SETTINGS]
	on = set()
	enter_plays = None
	for key, value in table.items():
		if key == ENTER_PLAYS:
			if isinstance(value, list) and all(isinstance(name, str) for name in value):
				enter_plays = frozenset(value)
			else:
				problems.append(f"{path}: autoplay setting {key!r} should be a list of card names, so it's left out.")
		elif key not in names:
			problems.append(f"{path}: there's no autoplay setting {key!r}, so it's left out. There are: {", ".join([*names, ENTER_PLAYS])}.")
		elif not isinstance(value, bool):
			problems.append(f"{path}: autoplay setting {key!r} should be true or false, so it's off.")
		elif value:
			on.add(key)
	return Autoplay(frozenset(on), path, enter_plays), problems
