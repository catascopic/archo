"""
The encyclopedia of cards, Events and Landmarks: what each one is as printed (its cost, types and
text), which the server doesn't send. It's the Kotlin project's data/encyclopedia.json, an array
with an object for each set (see Encyclopedia.kt there for the format). The archive made by
make_pyz.py has a copy of it in this package; run from the source folders, it's read from where it is
there.
"""

import functools
import json
import pkgutil
import re
from collections.abc import Iterator
from pathlib import Path

from .messages import Cost

# Where the file is in the project, beside the client's folder.
PROJECT_FILE = Path(__file__).resolve().parent.parent.parent / "data" / "encyclopedia.json"


def slug_of(name: str) -> str:
	"""A card's slug, for a client that keeps art or text by one: "Council Room" as "council_room", "King's Castle" as "kings_castle"."""
	return re.sub(r"[^a-z0-9]+", "_", re.sub(r"['’]", "", name.lower())).strip("_")


class Encyclopedia:
	"""The entries by name, whichever set they're in (or removed from)."""

	def __init__(self, sets: list[dict]):
		self.entries: dict[str, dict] = {entry["name"]: entry for entry in entries_in(sets)}

	def __contains__(self, name: str) -> bool:
		return name in self.entries

	def cost(self, name: str) -> Cost | None:
		"""The printed cost; None for what has none (a Landmark) or isn't in the encyclopedia."""
		data = self.entries.get(name, {}).get("cost")
		return Cost.from_json(data) if data else None

	def types(self, name: str) -> tuple[str, ...]:
		"""The printed types, in the order printed on the card; none for a card that isn't in the encyclopedia."""
		return tuple(self.entries.get(name, {}).get("types", ()))

	def text(self, name: str) -> list[str]:
		"""The card's words: a paragraph for each side of its dividing line, with "\\n" between lines inside one."""
		return list(self.entries.get(name, {}).get("text", ()))

	def option(self, name: str, key: str) -> str | None:
		"""The words for one of a card's own choices, by its key ("COINS", "First.COPPER"), with placeholders for numbers; None if there are none."""
		return self.entries.get(name, {}).get("options", {}).get(key) or None

	def words(self, name: str, key: str) -> str | None:
		"""A card's own words for its questions, by key ("FOR_ACTION"), with placeholders; None if there are none."""
		return self.entries.get(name, {}).get("words", {}).get(key) or None

	def pile(self, name: str) -> str | None:
		"""The name of the pile it's in, for a card in a pile of another name (Sir Michael: "Knights")."""
		return self.entries.get(name, {}).get("pile")


def entries_in(parts: list[dict] | dict) -> Iterator[dict]:
	"""Every entry in a list of sets, or in a set: its arrays, and what's in its `removed`."""
	for part in parts if isinstance(parts, list) else [parts]:
		for value in part.values():
			if isinstance(value, list):
				yield from value
			elif isinstance(value, dict):
				yield from entries_in(value)


@functools.cache
def default() -> Encyclopedia:
	"""The encyclopedia that comes with the client, read once."""
	try:
		data = pkgutil.get_data(__package__, "encyclopedia.json")
	except FileNotFoundError:
		data = None
	if data is None:
		data = PROJECT_FILE.read_bytes()
	return Encyclopedia(json.loads(data.decode("utf-8")))
