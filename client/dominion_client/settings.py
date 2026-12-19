"""
The player's own settings, in dominion.toml in the client's folder (beside autoplay's, which are in it too):
their name in games, and the server to join when none is given.

	name = "Ann"
	server = "192.168.1.20"

The name is asked for the first time the client runs without one, and written into the file, which is made
then if it isn't there, with every setting in it explained. So a copy of the client is sent with no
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


# A line that sets the name, and the first table's heading, after which a line is in that table, not at the top.
NAME_LINE = re.compile(r"^name\s*=.*$", re.MULTILINE)
TABLE = re.compile(r"^\s*\[", re.MULTILINE)


def save_name(path: Path, name: str) -> None:
	"""
	Puts the name in the file: in place of the line that sets it, if one does (above every table), or as the
	file's first line; the rest is left as it was, notes too. With no file, it's made (starter_text).
	"""
	setting = f"name = {json.dumps(name, ensure_ascii=False)}"  # a JSON string is a TOML one, quotes and all
	try:
		text = path.read_text(encoding="utf-8")
	except FileNotFoundError:
		path.write_text(starter_text(setting), encoding="utf-8")
		return
	table = TABLE.search(text)
	top = text[:table.start()] if table else text
	if NAME_LINE.search(top):
		text = NAME_LINE.sub(lambda _: setting, top, count=1) + text[len(top):]
	else:
		text = f"{setting}\n{text}"
	path.write_text(text, encoding="utf-8")


def starter_text(name_setting: str) -> str:
	"""A new settings file: the name set, and every other setting explained, turned off."""
	lines = [
		"# Your settings for the Dominion client. A line starting with # is a note, or a setting turned off:",
		"# take its # away to turn it on.",
		"",
		f"# Your name in games: up to {MAX_NAME_LENGTH} characters. --name gives another for one game.",
		name_setting,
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
