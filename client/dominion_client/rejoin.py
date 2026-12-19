"""
The file the client keeps in its folder (beside dominion.toml) to come back to a game: where, as whom, and
with what token. It's written once the server has seated the player, so it's there however they
leave (quitting, a crash, a lost connection), and removed when the game is over or the server
says the token is no good. Starting the client with no name or token reads it.
"""

import json
from dataclasses import dataclass
from pathlib import Path

FILE_NAME = "dominion-rejoin.json"


@dataclass(frozen=True)
class Rejoin:
	"""Where a player's place is: a token is good only on the server that gave it."""

	server: str  # "host:port"
	name: str
	token: str


def save(path: Path, rejoin: Rejoin) -> None:
	"""Writes the file, replacing one that's there (another game's, or this one's from before)."""
	path.write_text(json.dumps({"server": rejoin.server, "name": rejoin.name, "token": rejoin.token}, indent="\t") + "\n", encoding="utf-8")


def load(path: Path) -> Rejoin | None:
	"""What the file says, or None if there's none or it isn't one this client wrote."""
	try:
		data = json.loads(path.read_text(encoding="utf-8"))
		return Rejoin(str(data["server"]), str(data["name"]), str(data["token"]))
	except (OSError, ValueError, KeyError, TypeError):
		return None


def delete(path: Path) -> None:
	"""Removes the file, if it's there."""
	path.unlink(missing_ok=True)
