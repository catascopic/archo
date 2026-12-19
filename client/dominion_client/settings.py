"""
The player's own settings, in dominion.toml in the client's folder (beside autoplay's, which are in it too):
their name in games, and the server to join when none is given.

	name = "Ann"
	server = "192.168.1.20"

Each is asked for when the client needs it and has none (the name with no name or token given, the server
with none given, and no rejoin file), and written into the file, which is made then if it isn't there, with every setting in it explained. So a copy of the client is sent with no
dominion.toml, and a new copy can be put over an old one without losing anyone's settings.

A copy can also come with a server to join (make_package.py --server): defaults.toml in the package, read
when the player's own file doesn't say.
"""

import json
import re
import tomllib
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

from . import autoplay

MAX_NAME_LENGTH = 15  # as the server has it
DEFAULTS_FILE = Path(__file__).resolve().parent / "defaults.toml"  # what this copy of the client was packaged with, if anything


@dataclass(frozen=True)
class Settings:
	name: str | None = None
	server: str | None = None


def check_name(name: str) -> str:
	"""The name, without spaces at its ends; or ValueError, saying what's wrong with it."""
	name = name.strip()
	if not name:
		raise ValueError("A name can't be blank.")
	if len(name) > MAX_NAME_LENGTH:
		raise ValueError(f"A name is {MAX_NAME_LENGTH} characters at most: \"{name}\" is {len(name)}.")
	return name


def read(path: Path, defaults: Path = DEFAULTS_FILE) -> tuple[Settings, list[str]]:
	"""
	The settings in the file at path, each the package's defaults' where it doesn't say; and what's wrong
	with them. A setting that's wrong is left out.
	"""
	problems: list[str] = []

	def strings(file: Path) -> dict[str, str]:
		try:
			with file.open("rb") as opened:
				data = tomllib.load(opened)
		except FileNotFoundError:
			return {}
		except (OSError, tomllib.TOMLDecodeError) as e:
			problems.append(f"Can't read {file}: {e}")
			return {}
		found = {}
		for key in autoplay.PLAYER_SETTINGS:
			if key in data and not isinstance(data[key], str):
				problems.append(f"{file}: {key} should be in quotes, so it's left out.")
			elif key in data:
				found[key] = data[key]
		return found

	values = strings(defaults) | strings(path)  # the player's own win
	name = values.get("name")
	if name is not None:
		try:
			name = check_name(name)
		except ValueError as e:
			problems.append(f"{path}: {e}")
			name = None
	return Settings(name, values.get("server")), problems


# The first table's heading, after which a line is in that table, not at the top.
TABLE = re.compile(r"^\s*\[", re.MULTILINE)


def save_name(path: Path, name: str) -> None:
	"""Puts the name in the file (see save_setting)."""
	save_setting(path, "name", name)


def save_setting(path: Path, key: str, value: str) -> None:
	"""
	Puts one of the player's settings in the file, above every table: in place of the line that sets it, or
	else of the one that has it turned off ("# server = ..."), or else as the file's first line. The rest is left
	as it was, notes too. With no file, it's made (starter_text).
	"""
	setting = f"{key} = {json.dumps(value, ensure_ascii=False)}"  # a JSON string is a TOML one, quotes and all
	try:
		text = path.read_text(encoding="utf-8")
	except FileNotFoundError:
		text = starter_text()
	table = TABLE.search(text)
	top, rest = (text[:table.start()], text[table.start():]) if table else (text, "")
	for line in (rf"^{key}\s*=.*$", rf"^#\s*{key}\s*=.*$"):
		if re.search(line, top, re.MULTILINE):
			top = re.sub(line, lambda _: setting, top, count=1, flags=re.MULTILINE)
			break
	else:
		top = f"{setting}\n{top}"
	path.write_text(top + rest, encoding="utf-8")


def starter_text() -> str:
	"""A new settings file: every setting explained, turned off, for save_setting to turn on the player's."""
	lines = [
		"# Your settings for the Dominion client. A line starting with # is a note, or a setting turned off:",
		"# take its # away to turn it on.",
		"",
		f"# Your name in games: up to {MAX_NAME_LENGTH} characters. --name gives another for one game.",
		"# name = \"Ann\"",
		"",
		"# The server to join when none is given: \"host\", or \"host:port\" (the port is 7777 if it isn't given).",
		"# server = \"192.168.1.20\"",
		"",
		"# Questions answered for you where one answer is clearly right. 'autoplay' in a game lists them,",
		"# and turns them off for a while.",
		"[autoplay]",
	]
	for setting in autoplay.SETTINGS:
		lines += [f"# {setting.about}", f"# {setting.name} = true"]
	lines += [
		"# The Treasures Enter plays when you're playing Treasures (any other is played by picking it).",
		"# Without this, Enter plays them all but those with a cost or a choice.",
		f"# {autoplay.ENTER_PLAYS} = [\"Copper\", \"Silver\", \"Gold\", \"Platinum\"]",
	]
	return "\n".join(lines) + "\n"


def ask_server(read_line: Callable[[], str | None], write: Callable[[str], None], default: str, check: Callable[[str], object]) -> str | None:
	"""
	Asks the person for the server to join, until they give one check takes (it raises ValueError, saying what's
	wrong, for one it won't); Enter takes default. None if they stop (the end of input).
	"""
	while True:
		write(f"The server to join, host or host:port (Enter for {default}): ")
		text = read_line()
		if text is None:
			return None
		text = text.strip() or default
		try:
			check(text)
			return text
		except ValueError as e:
			write(f"{e}\n")


def ask_name(read_line: Callable[[], str | None], write: Callable[[str], None]) -> str | None:
	"""Asks the person for a name until they give one that will do; None if they stop (the end of input)."""
	while True:
		write(f"Your name in games (up to {MAX_NAME_LENGTH} characters): ")
		text = read_line()
		if text is None:
			return None
		try:
			return check_name(text)
		except ValueError as e:
			write(f"{e}\n")
