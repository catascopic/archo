"""
Autoplay: questions the client answers by itself, each kind only if the player turns it on, as
dominion.games has them. The server still asks everything the rules allow; autoplay just saves
asking the person when one answer is clearly right.

The settings are in settings.toml, in the client's folder (the one with the dominion package in it), under
[autoplay], each a name and true or false:

	[autoplay]
	coin-of-the-realm = true

What it doesn't say, defaults.toml in the package does: every setting, as a new settings.toml starts out.

One more setting is a list of card names, not true or false: treasures, the Treasures Enter plays, in that
order, when you're playing Treasures (any other you name to play it). Unlike the others it isn't turned off by
the 'autoplay' command: it only says what Enter means. With no list at all, Enter plays every Treasure on offer.
And changeling-ask is a list of card names that changeling still asks about: see changeling.
"""

import tomllib
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

from .messages import Ask, BuyAsk, CardsAsk, OptionAsk, PlayerView, YesNoAsk, ask_from_json, reply_to
from .screen import CardBook

SETTINGS_FILE = "settings.toml"
# Every setting's default, and what a new settings file starts as (with the package's server, if it has one).
DEFAULTS_FILE = Path(__file__).resolve().parent / "defaults.toml"
# The file's settings outside [autoplay]: the player's own (see settings.py), which autoplay leaves alone.
PLAYER_SETTINGS = ("name", "server")
AUTOPLAY_TREASURES = "treasures"
CHANGELING_ASK = "changeling-ask"
# The settings that are lists of card names, not true or false.
LISTS = (AUTOPLAY_TREASURES, CHANGELING_ASK)


@dataclass(frozen=True)
class SupplyPick:
	"""
	Cards the player picked from the Supply, to buy or to gain (by their ids), what the question offered (by name), what
	asked (a card being played, or None for a buy), and on which turn: what changeling needs to know of the pick.
	"""

	cards: frozenset[int]
	offered: frozenset[str]
	asker: str | None
	turn: int | None


def supply_pick(question: dict, reply: dict) -> SupplyPick | None:
	"""The pick from the Supply that reply to question makes, if it makes one: cards bought or gained from it."""
	ask = ask_from_json(question["ask"]) if "ask" in question else None
	match ask:
		case CardsAsk() if reply.get("type") == "cards":
			options, chosen = ask.options, set(reply.get("cards", []))
		case BuyAsk() if reply.get("type") == "buy" and reply.get("card") is not None:
			options, chosen = ask.cards, {reply["card"]}
		case _:
			return None
	picked = [option for option in options if option.id in chosen]
	if not picked or any(option.zone is None or option.zone.kind != "SUPPLY" for option in picked):
		return None
	turn = question.get("view", {}).get("turn")
	return SupplyPick(frozenset(option.id for option in picked), frozenset(option.name for option in options), question.get("asker"), turn and turn["number"])


@dataclass(frozen=True)
class Situation:
	"""What a rule judges a question by: the question, its ask and view, the cards, the settings, and the last pick from the Supply."""

	question: dict
	ask: Ask
	view: PlayerView
	book: CardBook
	settings: "Autoplay"
	last_pick: SupplyPick | None = None


# What a setting does when it's on: the reply to the question, or None to ask the player after all.
type Rule = Callable[[Situation], dict | None]


def coin_of_the_realm(situation: Situation) -> dict | None:
	"""
	Asked whether to call Coin of the Realm, and nothing else: no, unless its +2 Actions could be
	used now. That's in your own Action phase, with no Actions left (and +Actions not ignored, as
	after Snowy Village), and an Action in hand, by its types now (an Estate under Inheritance).
	It's offered again after every Action, so waiting never loses anything. Still asked inside a
	Throne Room, though its second play needs no Action: the question doesn't say it's inside one.
	"""
	question, ask, view, book = situation.question, situation.ask, situation.view, situation.book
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


def changeling(situation: Situation) -> dict | None:
	"""
	Asked whether to exchange a card you've gained for a Changeling: no, if you could have picked a Changeling
	instead, when you picked that card from the Supply (bought it, or gained it for a card such as Workshop): the
	server offered a Changeling then. Asked, if the card wasn't picked so (Bureaucrat's Silver), or the pick was for
	a card that changeling-ask names: those (Ironworks, Replace) do something for the card's types as it's gained,
	which an exchange keeps, so taking the card and then the Changeling can be worth it.

	And asked which ability resolves next, as the card is gained, with Changeling's among them (Tracker's too): if
	the exchange would be declined, Changeling's, first. Declining does nothing, so the order can't matter; and first,
	the rest still find the card where it is (once Tracker has put it onto the deck, it can't be exchanged).
	"""
	question, ask = situation.question, situation.ask
	if isinstance(ask, YesNoAsk) and ask.purpose == "EXCHANGE":
		return reply_to(question, "yesNo", yes=False) if exchange_declined(situation, ask.card.id) else None
	if isinstance(ask, OptionAsk) and ask.step == "react" and ask.subject is not None:
		gained = ask.reacting_to is not None and ask.reacting_to.kind == "cardGained"
		# Changeling's exchange, a rule's: keyed as the card, and not shown as one (a Changeling card has no response).
		exchange = next((
			i for i, key in enumerate(ask.keys)
			if key.kind == "card" and key.name == "Changeling" and (not ask.cards or ask.cards[i] is None)
		), None)
		if gained and exchange is not None and exchange_declined(situation, ask.subject.id):
			return reply_to(question, "option", index=exchange)
	return None


def exchange_declined(situation: Situation, card: int) -> bool:
	"""Whether changeling declines exchanging the card gained (by id) for a Changeling: see changeling."""
	pick, turn = situation.last_pick, situation.view.turn
	return (
		pick is not None and card in pick.cards and pick.turn == (turn and turn.number)
		and "Changeling" in pick.offered and pick.asker not in situation.settings.changeling_ask
	)


def pageant(situation: Situation) -> dict | None:
	"""
	Asked whether to pay $1 to Pageant for +1 Coffers, at the end of your Buy phase: yes, as $ left then is lost and a
	Coffers can be spent later. Asked, though, while a Wine Merchant on your Tavern mat could still be discarded and
	paying would leave less than the $2 it needs: Pageant first, the Wine Merchant can't go back to your hand.
	"""
	question, ask, view = situation.question, situation.ask, situation.view
	if not isinstance(ask, OptionAsk) or ask.step is not None or len(ask.keys) != 2:
		return None
	if any(key.kind != "yesNo" or key.card != "Pageant" for key in ask.keys):
		return None
	yes = next(i for i, key in enumerate(ask.keys) if key.name == "yes")
	seat, turn = question["player"], view.turn
	mats = view.players[seat].zones
	wine_merchant = any(
		zone.zone.name == "Tavern mat" and any(card.name == "Wine Merchant" for card in zone.cards or ())
		for zone in mats
	)
	if wine_merchant and (turn is None or turn.coins - 1 < 2):
		return None
	return reply_to(question, "option", index=yes)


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
	Setting(
		"changeling",
		"Don't ask to exchange a card for a Changeling if you could have picked a Changeling instead (unless it was for a card changeling-ask names), nor where it comes among other abilities.",
		changeling,
	),
	Setting(
		"pageant",
		"Pay Pageant $1 for +1 Coffers without asking, unless it would leave too little to discard a Wine Merchant from your Tavern mat.",
		pageant,
	),
)


@dataclass(frozen=True)
class Autoplay:
	"""The settings that are on, and the file they're from (where it would be, if there's none)."""

	on: frozenset[str] = frozenset()
	path: Path | None = None
	autoplay_treasures: tuple[str, ...] | None = None  # the Treasures Enter plays, in order; None if no file says (all of them)
	changeling_ask: tuple[str, ...] = ()  # what changeling still asks about, when a pick was for one of them (Ironworks)

	def answer(self, question: dict, ask: Ask, view: PlayerView, book: CardBook, last_pick: SupplyPick | None = None) -> dict | None:
		"""The reply to question, if a setting that's on answers it; otherwise None, to ask the player."""
		situation = Situation(question, ask, view, book, self, last_pick)
		for setting in SETTINGS:
			if setting.name in self.on:
				reply = setting.rule(situation)
				if reply is not None:
					return reply
		return None


def client_folder() -> Path:
	"""Where the client is: the folder with the dominion package in it, where its files are kept (settings, the rejoin file)."""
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
	The settings in the file at path (by default settings.toml in the client's folder), each the defaults' where
	it doesn't say, and what's wrong with them, if anything: what can't be used is left out, and the rest still counts.
	"""
	path = path or client_folder() / SETTINGS_FILE
	names = [setting.name for setting in SETTINGS]
	on: set[str] = set()
	lists: dict[str, tuple[str, ...]] = {}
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
			if key in LISTS:
				if isinstance(value, list) and all(isinstance(name, str) for name in value):
					lists[key] = tuple(value)
				else:
					problems.append(f"{file}: autoplay setting {key!r} should be a list of card names, so it's left out.")
			elif key not in names:
				problems.append(f"{file}: there's no autoplay setting {key!r}, so it's left out. There are: {", ".join([*names, *LISTS])}.")
			elif not isinstance(value, bool):
				problems.append(f"{file}: autoplay setting {key!r} should be true or false, so it's left out.")
			elif value:
				on.add(key)
			else:
				on.discard(key)
	return Autoplay(frozenset(on), path, lists.get(AUTOPLAY_TREASURES), lists.get(CHANGELING_ASK, ())), problems
