"""
The menu of a server that hosts several games (`dominion hub`): the games there, shown, and what's
typed to create one or join one, read as the message to send. Creating takes the words `play` and
`host` take (`new 2 -b big -c smithy`), which are `dominion serve`'s.
"""

import argparse
import re
from collections.abc import Collection, Mapping

from .messages import PROTOCOL_VERSION
from .parsing import BadInput, to_int, tokens


# The bot a game for one person is against when no bot is named, as with `play`.
DEFAULT_BOT = "balanced"

# How many of something: a number, or a range with an end left out ("2", "0..2", "..1", "1..").
RANGE = re.compile(r"\d*(\.\.\d*)?")

HELP = [
	"To create a game, type new, with what it's to be, in the words play and host take:",
	"  new                     you against the balanced bot",
	"  new -b big              against the big money bot (-b big big: two of them)",
	"  new 2                   for 2 people: you, and someone who joins (-b adds bots)",
	"  new -c smithy village   with those cards, and the rest random: a word each (throneroom)",
	"                          also: -s for sets (expansions), --seed, -C for Colonies, --shelters,",
	"                          -p for preview cards, --cheat, and how many Events, Landmarks and Projects:",
	"                          --events 1, --landmarks 0..1, --projects 1, --landscapes ..2 (a number or a range)",
	"  new -x -c ... --setup Ferryman:Fortress   exactly that kingdom, nothing left to chance (see NEW_HELP)",
	"  new 3 -u majority       undo only if most of the people allow it (or unanimous: everyone)",
	"  join 1                  join game 1 (or just 1), or go back to it if you left it",
	"  Enter                   the games again",
	"  quit                    leave the program (quit in a game comes back here)",
]


NEW_HELP = [
	"new [PLAYERS] [options]: create a game and join it. Leave an option out and the server chooses.",
	"  PLAYERS                  how many people play, 1 to 6, you included (default 1). A game for one",
	"                           person with no bot named is against the balanced bot.",
	"  -b, --bot NAME...        the bots, one word each: big, balanced. Repeat a name for more bots",
	"                           (-b big big). Bots take seats on top of PLAYERS.",
	"  -c, --cards NAME...      cards that must be in the kingdom, a word each (throneroom). The rest is random.",
	"  -s, --sets NAME...       deal the random cards only from these sets (expansions).",
	"  --setup CARD:CHOICE...   a choice setup makes at random, made instead: YoungWitch:Moat (or Bane:Moat),",
	"                           Ferryman:Fortress, Obelisk:ThroneRoom. The cards that have it are in the game too.",
	"  -x, --exact              leave nothing to chance: name all 10 cards (-c, --setup) and every choice, and",
	"                           only the Events, Landmarks and Projects named are used; Colonies and Shelters only if",
	"                           -C and --shelters say. It can't be dealt again in the lobby.",
	"  --seed N                 deal from this seed: the same seed gives the same kingdom, so it can't be",
	"                           dealt again in the lobby.",
	"  --events N               how many Events: a number or a range (2, 0..2, ..1, 1..).",
	"  --landmarks N            how many Landmarks, the same way.",
	"  --projects N             how many Projects, the same way.",
	"  --landscapes N           how many Events, Landmarks and Projects together, the same way.",
	"  -u, --undo RULE          who has to allow an undo: free (default), majority or unanimous.",
	"  -p, --preview            allow the preview cards, from sets not yet finished.",
	"  -C, --colonies           play with Platinum and Colony (otherwise by chance, by the kingdom).",
	"  -N, --no-colonies        play without them.",
	"  --shelters               play with Shelters instead of Estates (otherwise by chance).",
	"  --no-shelters            play without them.",
	"  --cheat                  turn cheats on, for testing: give a card, endgame.",
	"  -h, --help               this.",
	"Unless --seed or -x is given, you see the kingdom first, and play it or deal another, while others join.",
	"'help' says what else can be typed here.",
]


class NewParser(argparse.ArgumentParser):
	"""An argument parser for what's typed at the menu: a bad word is a BadInput to show, not a message to stderr and an exit."""

	def error(self, message: str) -> None:
		message = message.removeprefix("argument players: ")  # the number of people is no option: say just what's wrong
		raise BadInput(f"{message[0].upper()}{message[1:]}: 'help' lists what new takes.")


def people(text: str) -> int:
	"""How many people play, 1 to 6."""
	number = to_int(text)
	if number is None:
		raise argparse.ArgumentTypeError(f"'{text}' isn't something new takes")
	if not 1 <= number <= 6:
		raise argparse.ArgumentTypeError(f"A game is for 1 to 6 people, not {number}")
	return number


def how_many(text: str) -> str:
	"""A number or a range, which the server reads: it's sent as typed."""
	if not text or not RANGE.fullmatch(text):
		raise argparse.ArgumentTypeError(f"'{text}' isn't a number or a range (2, 0..2, ..1 or 1..)")
	return text


def new_parser() -> NewParser:
	"""
	The options `new` takes, as `dominion serve` names them. Each one given sets a key of the
	game's settings ("GameSettings", in the Kotlin project's remote/GameSettings.kt), and one left
	out sets none (`argparse.SUPPRESS` as the default), so the server's own defaults stand.
	"""
	parser = NewParser(prog="new", add_help=False)
	absent = argparse.SUPPRESS

	# How many people play, if said: the first word.
	parser.add_argument("players", nargs="?", type=people, default=1)
	# `extend` with `+`: a word each, and an option given twice adds to the first.
	parser.add_argument("-c", "--cards", nargs="+", action="extend", default=absent)
	parser.add_argument("-s", "--sets", dest="expansions", nargs="+", action="extend", default=absent)
	parser.add_argument("--setup", nargs="+", action="extend", default=absent)
	parser.add_argument("-x", "--exact", action="store_true", default=absent)
	parser.add_argument("-b", "--bot", dest="bots", nargs="+", action="extend", default=absent)
	parser.add_argument("--seed", type=int, default=absent)
	parser.add_argument("--events", type=how_many, default=absent)
	parser.add_argument("--landmarks", type=how_many, default=absent)
	parser.add_argument("--projects", type=how_many, default=absent)
	parser.add_argument("--landscapes", type=how_many, default=absent)
	# Who has to allow an undo.
	parser.add_argument("-u", "--undo", type=str.lower, choices=("free", "majority", "unanimous"), default=absent)
	parser.add_argument("-p", "--preview", action="store_true", default=absent)
	parser.add_argument("-C", "--colonies", action="store_const", const=True, default=absent)
	parser.add_argument("-N", "--no-colonies", dest="colonies", action="store_const", const=False, default=absent)
	parser.add_argument("--shelters", action="store_const", const=True, default=absent)
	parser.add_argument("--no-shelters", dest="shelters", action="store_const", const=False, default=absent)
	parser.add_argument("--cheat", dest="cheats", action="store_true", default=absent)
	return parser


NEW_PARSER = new_parser()


def parse_new(words: list[str]) -> dict:
	"""
	The settings for a new game, from the words after `new`: how many people play first, if it's
	said, then the options. A game for one person with no bot named is against the balanced bot.
	"""
	settings = vars(NEW_PARSER.parse_args(words))
	if settings["players"] == 1 and not settings.get("bots"):
		settings["bots"] = [DEFAULT_BOT]
	# The creator sees the kingdom and can have another dealt, unless a seed or an exact kingdom fixes it.
	settings["reroll"] = "seed" not in settings and "exact" not in settings
	return settings


def help_for(text: str) -> list[str] | None:
	"""The help asked for by what's typed at the menu: HELP for `help` or `?`, NEW_HELP for `new` with -h or --help in it; None if it asks for none."""
	if text.strip().lower() in ("help", "?"):
		return HELP
	try:
		words = tokens(text)
	except BadInput:
		return None
	if words and words[0].lower() == "new" and any(word in ("-h", "--help") for word in words[1:]):
		return NEW_HELP
	return None


def read_choice(text: str, games: list[dict], left: Mapping[int, str] = {}) -> dict:
	"""
	What's typed at the menu (not Enter, help or quit), as the message to send: a new game, or one of games to join,
	or to go back to, if it's one of those left, by number, which has its token.
	"""
	words = tokens(text)
	if words[0].lower() == "new":
		return {"type": "createGame", "settings": parse_new(words[1:])}
	if words[0].lower() == "join":
		words = words[1:]
	number = to_int(words[0]) if len(words) == 1 else None
	if number is None:
		raise BadInput("Type new to create a game, or join and a game's number to join one: 'help' says more.")
	game = next((game for game in games if game["id"] == number), None)
	if game is None:
		raise BadInput(f"There's no game {number} here.")
	if number in left:
		return {"type": "hello", "protocol": PROTOCOL_VERSION, "token": left[number]}
	if game["started"]:
		raise BadInput(f"Game {number} has started.")
	return {"type": "joinGame", "game": number}


def describe_games(games: list[dict], left: Collection[int] = ()) -> list[str]:
	"""
	The games, each with who's in it, whether it's waiting for people, and its kingdom, in rich text, with the cards
	marked ({card:Smithy}). Those left, by number, are the player's to go back to.
	"""
	def cards(names: list[str]) -> str:
		return ", ".join(f"{{card:{name}}}" for name in names)

	if not games:
		return ["No games here yet: 'new' creates one."]
	lines = ["Games here:"]
	for game in games:
		who = ", ".join(game["people"] + game.get("bots", []))
		missing = game["seats"] - len(game["people"])
		if game["id"] in left:
			state = f"you left it: join {game["id"]} goes back"
		elif game["started"]:
			state = "playing"
		elif not missing:
			state = "full, about to start"
		else:
			state = f"waiting for {missing} more " + ("person" if missing == 1 else "people")
		cheats = ", cheats on" if game.get("cheats") else ""
		undo = game.get("undo", "free")
		undo = "" if undo == "free" else f", undo by {undo} vote"
		lines.append(f"  {game["id"]}) {who}: {state}{cheats}{undo}")
		kingdom = cards(game["kingdom"])
		events = game.get("events", [])
		landmarks = game.get("landmarks", [])
		projects = game.get("projects", [])
		lines.append(
			f"     {kingdom}" + (f"; Events: {cards(events)}" if events else "") + (f"; Landmarks: {cards(landmarks)}" if landmarks else "")
			+ (f"; Projects: {cards(projects)}" if projects else "")
		)
	return lines
