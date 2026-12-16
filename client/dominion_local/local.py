"""
A game against a bot on this machine, in one command: builds the Kotlin project if anything it's
built from has changed, starts its server for one player and a bot, shows the kingdom (Enter
plays it, r deals another), connects you, and stops the server when you're done, however that is
(the game ends, quit, Ctrl+C).

	python -m dominion_local.local                          a random kingdom, against the balanced bot
	python -m dominion_local.local --cards smithy village    those cards in it, and the rest random
	python -m dominion_local.local --bot big --no-build

console.bat, in the folder above the Kotlin project, opens a console where `play` runs this.
host.py hosts a game for several people the same way (`host 2 Alice`), with the code here.
Options it doesn't know (--cards, --seed, --expansions, --colonies, ...) go to the server:
`dominion serve --help` lists them.

It works only from the source tree, beside the Kotlin project it builds and runs, so make_pyz.py
keeps it in a package of its own, dominion_local, which dominion.pyz leaves out.

The server runs as a process of its own, with --stop-when-input-closes: this holds the server's
input open, and closing it stops the server. If this program dies instead, the operating system
closes it, and the server stops all the same. The server is also kept out of this console's
Ctrl+C, which would otherwise reach it too (and on Windows, make its start script ask
"Terminate batch job (Y/N)?" over the game).

Whether to build is decided by the files' times, not by Gradle: Gradle would decide the same, but
starting it to find out takes seconds (more when its daemon isn't running). After each build,
this writes a file whose time is when that build started; the server is built again when
anything it's built from (BUILD_INPUTS) changed after that, or a file there was added or removed,
which changes its folder's time. --build builds anyway, for a change this can't see (a file
copied in with an older time).
"""

import argparse
import collections
import os
import re
import subprocess
import sys
import threading
import time
from collections.abc import Callable, Iterable, Iterator
from pathlib import Path

from dominion_client import autoplay
from dominion_client.client import Client
from dominion_client.connection import Connection
from dominion_client.main import read_console_line, run
from dominion_client.messages import PROTOCOL_VERSION
from dominion_client.screen import Screen, add_display_options

# The Kotlin project: this file is in client/dominion_local/ inside it.
PROJECT = Path(__file__).resolve().parents[2]

WINDOWS = os.name == "nt"

# What the server is built from, in the Kotlin project: its sources (not its tests) and the build's settings.
BUILD_INPUTS = ["src/main", "build.gradle.kts", "settings.gradle.kts", "gradle.properties", "gradle"]

# The server's line saying it's ready, with the port it took: "Waiting for 1 player on port 51234."
WAITING = re.compile(r"^Waiting for .* on port (\d+)\.$")


class ServerFailed(Exception):
	"""The server stopped before it was ready: a bad card name, or a build that isn't there."""


def start_script(project: Path = PROJECT) -> Path:
	"""The built server's start script, which installDist writes."""
	return project / "build" / "install" / "dominion" / "bin" / ("dominion.bat" if WINDOWS else "dominion")


def built_mark(project: Path = PROJECT) -> Path:
	"""The file whose time is when the last build this ran started. In build/, so a clean removes it too."""
	return project / "build" / "local-game-built"


def last_change(paths: Iterable[Path]) -> float:
	"""The latest time anything at paths changed: the files and folders there, and everything in the folders (0 if none is there)."""
	latest = 0.0
	for path in paths:
		if not path.exists():
			continue
		latest = max(latest, path.stat().st_mtime)
		if path.is_dir():
			for folder, folders, files in path.walk():
				for name in folders + files:
					latest = max(latest, (folder / name).stat().st_mtime)
	return latest


def needs_building(project: Path = PROJECT) -> bool:
	"""Whether the server isn't built, or anything it's built from has changed since this last built it."""
	mark = built_mark(project)
	if not mark.exists() or not start_script(project).exists():
		return True
	return last_change(project / name for name in BUILD_INPUTS) >= mark.stat().st_mtime


def build(project: Path = PROJECT) -> bool:
	"""
	Builds the server with Gradle, and when that works, marks it built as of the build's start (a
	change made while it ran may not be in it). Gives whether it worked.
	"""
	started = time.time()
	gradlew = project / ("gradlew.bat" if WINDOWS else "gradlew")
	if subprocess.run([str(gradlew), "-q", "-p", str(project), "installDist"]).returncode != 0:
		return False
	mark = built_mark(project)
	mark.touch()
	os.utime(mark, (started, started))
	return True


def server_command(bot: str, server_args: list[str], project: Path = PROJECT, colors: bool = False, symbols: str = "plain") -> list[str]:
	"""
	The command that starts the built server, for one player and [bot], on any free port; with
	colors, it colors the card names in the kingdom it prints, which is shown before the game, and
	symbols says how it shows $ in it (plain or emoji).
	"""
	command = [str(start_script(project)), "serve", "--players", "1", "--bot", bot, "--port", "0", "--stop-when-input-closes"]
	return command + (["--colors"] if colors else []) + (["--symbols", symbols] if symbols != "plain" else []) + server_args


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


def new_parser(description: str) -> argparse.ArgumentParser:
	"""
	The command line of a game whose server this starts (here, and in host): the options for
	building it and for showing the game. Any option it doesn't know goes to the server.
	"""
	parser = argparse.ArgumentParser(
		description=description,
		epilog="Other options (--cards, --seed, --expansions, --colonies, ...) go to the server: `dominion serve --help` lists them.",
		# Otherwise the start of a server option would be taken for one of these: --col for --colors, not --colonies.
		allow_abbrev=False,
	)
	building = parser.add_mutually_exclusive_group()
	building.add_argument("--build", action="store_true", help="build the server even if nothing it's built from seems to have changed")
	building.add_argument("--no-build", action="store_true", help="don't build the server, even if something has changed: use the one last built")
	add_display_options(parser)
	return parser


def serve_and_play(
	command: list[str], name: str, args: argparse.Namespace, server_args: list[str],
	before_joining: Callable[[Server, Client], None] = lambda server, client: None,
) -> int:
	"""
	Builds the server if it needs it (or args say so), starts it with command, shows the kingdom
	to play or deal again, runs before_joining, and plays the game as name. The server is stopped
	after, however the game ends. Gives the exit status.
	"""
	sys.stdout.reconfigure(encoding="utf-8" if args.symbols == "emoji" else sys.stdout.encoding, errors="replace")
	if args.build or (not args.no_build and needs_building()):
		print("Building the server...")
		if not build():
			print("The build failed, so the game wasn't started.")
			return 1

	settings, problems = autoplay.load()
	client = Client(Screen(args.symbols, args.colors), read_console_line, settings, can_come_back=False)
	# A seed fixes the kingdom, so dealing another would deal the same one.
	ask = not any(arg in ("-s", "--seed") or arg.startswith("--seed=") for arg in server_args)
	server = None
	try:
		server = start_a_server(command, ask, read_console_line, client.line)
		if server is None:
			return 0
		before_joining(server, client)
		for problem in problems:
			client.line(problem)
		hello = {"type": "hello", "protocol": PROTOCOL_VERSION, "name": name}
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


def main(argv: list[str] | None = None) -> int:
	parser = new_parser("Play Dominion against a bot on this machine: builds and starts the server, connects you, and stops it after.")
	parser.add_argument("-n", "--name", default="Player", help="your name (default: Player)")
	parser.add_argument("-b", "--bot", choices=["big", "balanced"], default="balanced", help="the bot you play against (default: balanced)")
	args, server_args = parser.parse_known_args(argv)
	return serve_and_play(server_command(args.bot, server_args, colors=args.colors, symbols=args.symbols), args.name, args, server_args)


if __name__ == "__main__":
	sys.exit(main())
