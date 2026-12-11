"""
A game against a bot on this machine, in one command: builds the Kotlin project if anything has
changed, starts its server for one player and a bot, shows the kingdom (Enter plays it, r deals
another), connects you, and stops the server when you're done, however that is (the game ends,
quit, Ctrl+C).

	python -m dominion_client.local                          a random kingdom, against the balanced bot
	python -m dominion_client.local --cards smithy village    those cards in it, and the rest random
	python -m dominion_client.local --bot big --no-build

play.cmd, in the folder above the Kotlin project, runs this. Options it doesn't know (--cards,
--seed, --expansions, --colonies, ...) go to the server: `dominion serve --help` lists them.

It works only from the source tree, beside the Kotlin project it builds and runs, so make_pyz.py
leaves it out of dominion.pyz.

The server runs as a process of its own, with --stop-when-input-closes: this holds the server's
input open, and closing it stops the server. If this program dies instead, the operating system
closes it, and the server stops all the same. The server is also kept out of this console's
Ctrl+C, which would otherwise reach it too (and on Windows, make its start script ask
"Terminate batch job (Y/N)?" over the game).
"""

import argparse
import collections
import os
import re
import subprocess
import sys
import threading
from collections.abc import Callable, Iterator
from pathlib import Path

from . import autoplay
from .client import Client
from .connection import Connection
from .main import read_console_line, run
from .messages import PROTOCOL_VERSION
from .screen import Screen

# The Kotlin project: this file is in client/dominion_client/ inside it.
PROJECT = Path(__file__).resolve().parents[2]

WINDOWS = os.name == "nt"

# The server's line saying it's ready, with the port it took: "Waiting for 1 player on port 51234."
WAITING = re.compile(r"^Waiting for .* on port (\d+)\.$")


class ServerFailed(Exception):
	"""The server stopped before it was ready: a bad card name, or a build that isn't there."""


def build(project: Path = PROJECT) -> bool:
	"""Builds the server with Gradle, which does nothing if nothing has changed. Gives whether it worked."""
	gradlew = project / ("gradlew.bat" if WINDOWS else "gradlew")
	return subprocess.run([str(gradlew), "-q", "-p", str(project), "installDist"]).returncode == 0


def server_command(bot: str, server_args: list[str], project: Path = PROJECT) -> list[str]:
	"""The command that starts the built server, for one player and [bot], on any free port."""
	script = project / "build" / "install" / "dominion" / "bin" / ("dominion.bat" if WINDOWS else "dominion")
	return [str(script), "serve", "--players", "1", "--bot", bot, "--port", "0", "--stop-when-input-closes", *server_args]


def read_until_ready(lines: Iterator[str]) -> tuple[list[str], int]:
	"""
	Reads the server's first lines, up to the one saying it's ready. Gives what came before it
	(the game's title, with its seed, and the kingdom) and the port. ServerFailed if the lines
	end first, with what they said.
	"""
	before = []
	for line in lines:
		line = line.rstrip("\r\n")
		if match := WAITING.match(line):
			return before, int(match.group(1))
		before.append(line)
	raise ServerFailed("\n".join(before) or "The server stopped without saying why.")


class Server:
	"""The server, started and ready for the player: its process, its port, and what it said first."""

	def __init__(self, command: list[str]):
		# Everything Java prints as UTF-8, whatever the console's code page (the start scripts pass
		# DOMINION_OPTS to Java).
		env = dict(os.environ, DOMINION_OPTS=(os.environ.get("DOMINION_OPTS", "") + " -Dstdout.encoding=UTF-8").strip())
		# Its own process group, so this console's Ctrl+C doesn't reach it.
		keep_from_ctrl_c = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if WINDOWS else {"start_new_session": True}
		self.reader: threading.Thread | None = None
		self.process = subprocess.Popen(
			command, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
			encoding="utf-8", errors="replace", env=env, **keep_from_ctrl_c,
		)
		try:
			self.setup, self.port = read_until_ready(self.process.stdout)
		except ServerFailed:
			self.stop()
			raise
		# The rest of what it prints is kept, the last lines only, in case it fails later. It has
		# to be read: a pipe that's never read fills, and then the server waits on it forever.
		self.last_lines: collections.deque[str] = collections.deque(maxlen=20)
		self.reader = threading.Thread(target=self._keep_reading, daemon=True)
		self.reader.start()

	def _keep_reading(self) -> None:
		for line in self.process.stdout:
			self.last_lines.append(line.rstrip("\r\n"))

	def stop(self) -> None:
		"""Closes its input, which stops it, and waits for it; if it doesn't, ends it."""
		try:
			self.process.stdin.close()
		except OSError:
			pass  # already gone
		try:
			self.process.wait(timeout=10)
		except subprocess.TimeoutExpired:
			if WINDOWS:
				# The start script's whole tree: ending the script alone would leave Java running.
				subprocess.run(["taskkill", "/F", "/T", "/PID", str(self.process.pid)], capture_output=True)
			else:
				self.process.kill()
			self.process.wait()
		# Once it has stopped, what it printed ends, and so does the thread reading it.
		if self.reader is not None:
			self.reader.join(timeout=5)
		self.process.stdout.close()


def wants_this_kingdom(read_line: Callable[[], str | None], say: Callable[[str], None]) -> bool | None:
	"""Asks whether to play the kingdom shown: True to play it, False for another, None to quit."""
	while True:
		say("Play this kingdom? (Enter to play it, r for another, q to quit)")
		answer = read_line()
		if answer is None:
			return None
		match answer.strip().lower():
			case "":
				return True
			case "r":
				return False
			case "q":
				return None
		say("Type nothing to play it, r for another kingdom, or q to quit.")


def start_a_server(command: list[str], ask: bool, read_line: Callable[[], str | None], say: Callable[[str], None]) -> Server | None:
	"""
	Starts servers until one has a kingdom the player wants, showing each; with ask False, the
	first. Gives None if the player quits instead. ServerFailed if one can't start.
	"""
	while True:
		say("Starting the server...")
		server = Server(command)
		say("")
		for line in server.setup:
			say(line)
		say("")
		choice = wants_this_kingdom(read_line, say) if ask else True
		if choice:
			return server
		server.stop()
		if choice is None:
			return None


def main(argv: list[str] | None = None) -> int:
	parser = argparse.ArgumentParser(
		description="Play Dominion against a bot on this machine: builds and starts the server, connects you, and stops it after.",
		epilog="Other options (--cards, --seed, --expansions, --colonies, ...) go to the server: `dominion serve --help` lists them.",
	)
	parser.add_argument("-n", "--name", default="You", help="your name (default: You)")
	parser.add_argument("-b", "--bot", choices=["big", "balanced"], default="balanced", help="the bot you play against (default: balanced)")
	parser.add_argument("--no-build", action="store_true", help="don't build the server first: use the one last built")
	parser.add_argument("-y", "--symbols", choices=["plain", "emoji"], default="plain", help="how to show $ and Potions")
	parser.add_argument("-k", "--colors", action="store_true", help="color card names by type")
	args, server_args = parser.parse_known_args(argv)
	sys.stdout.reconfigure(encoding="utf-8" if args.symbols == "emoji" else sys.stdout.encoding, errors="replace")

	if not args.no_build:
		print("Building the server, if anything has changed...")
		if not build():
			print("The build failed, so the game wasn't started.")
			return 1

	settings, problems = autoplay.load()
	client = Client(Screen(args.symbols, args.colors), read_console_line, settings, can_come_back=False)
	# A seed fixes the kingdom, so dealing another would deal the same one.
	ask = not any(arg in ("-s", "--seed") or arg.startswith("--seed=") for arg in server_args)
	server = None
	try:
		server = start_a_server(server_command(args.bot, server_args), ask, read_console_line, client.line)
		if server is None:
			return 0
		for problem in problems:
			client.line(problem)
		hello = {"type": "hello", "protocol": PROTOCOL_VERSION, "name": args.name}
		status = run(client, lambda: Connection("localhost", server.port), hello)
		if status != 0:
			for line in server.last_lines:
				client.line(line)
		return status
	except ServerFailed as e:
		client.line(f"The server didn't start:\n{e}")
		return 1
	except KeyboardInterrupt:
		client.line()
		client.line("You left.")
		return 0
	finally:
		if server is not None:
			server.stop()


if __name__ == "__main__":
	sys.exit(main())
