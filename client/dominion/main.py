"""The command line: joining a game, or coming back to one, and coming back after a dropped connection."""

import argparse
import sys
import time
from collections.abc import Callable
from pathlib import Path

from . import autoplay, settings as player_settings, update
from .client import Client, LeftGame, Quit
from .connection import Connection, ConnectionLost
from .messages import DEFAULT_PORT, PROTOCOL_VERSION
from .rejoin import FILE_NAME, load as load_rejoin
from .screen import Screen, add_display_options


def run(
	client: Client, connect: Callable[[], Connection], hello: dict,
	retry_seconds: float = 60, wait: Callable[[float], None] = time.sleep,
) -> int:
	"""
	Plays a game to the end, coming back in after a dropped connection, for up to retry_seconds. On a
	server with several games, the end of a game, or leaving it, goes back to the server's menu, and it's
	leaving that which ends this; so does a token the server no longer has a game for. Gives the exit
	status: 0 when the player left, or the game is over and there's no menu, 1 when it couldn't go on.
	Not when the client can't come back (a local game), which ends when the connection does.
	"""
	client.token = hello.get("token")
	client.name = client.name or hello.get("name")
	try:
		connection = connect()
	except OSError as e:
		client.line(f"Can't connect to the server: {e}")
		return 1
	while True:
		lost: ConnectionLost | None = None
		try:
			client.play(connection, hello)
		except Quit:
			client.line()
			client.line(left_message(client))
			return 0
		except LeftGame:
			client.line()
			client.line(left_message(client, to_menu=client.has_menu))
			if not client.has_menu:
				return 0
		except ConnectionLost as e:
			lost = e
		finally:
			connection.close()
		if lost is not None and not client.over and not client.token_refused:
			if not (client.seated or client.at_menu) or not client.can_come_back:
				client.line(f"The connection ended: {lost}")  # the server said why, if it refused the hello
				return 1
			client.line("The connection dropped. Trying to get back in...")
			hello = hello_with(client)
			connection = reconnect(connect, retry_seconds, wait)
			if connection is None:
				again = f" with --token {client.token}" if client.token and client.welcomed else ""
				client.line(f"Couldn't get back in. Try again later{again}.")
				return 1
			continue
		if not client.has_menu:
			if client.token_refused:
				client.line(f"The connection ended: {lost}")
				return 1
			return 0
		client.back_to_menu()
		hello = hello_with(client)
		connection = reconnect(connect, retry_seconds, wait)
		if connection is None:
			client.line("Couldn't get back to the server's games. Try again later.")
			return 1


def hello_with(client: Client) -> dict:
	"""The hello that comes back to the game the client is in, by its token, or with none, to the server's menu, by name."""
	who = {"token": client.token} if client.token else {"name": client.name}
	return {"type": "hello", "protocol": PROTOCOL_VERSION} | who


def left_message(client: Client, to_menu: bool = False) -> str:
	"""
	What's said when the player leaves a game, or the program: with the way back to the game, if one waits for them,
	unless they go to_menu, which says it.
	"""
	saved = f" (it's also in {client.rejoin_file.name}: run the client again to come back)" if client.rejoin_file is not None else ""
	if client.token and client.can_come_back:
		if not client.welcomed:
			return "You left before the game started."
		if to_menu:
			return "You left the game. It waits for you."
		return f"You left the game. It waits for you: come back with --token {client.token}{saved}"
	if client.left_games:
		number, token = list(client.left_games.items())[-1]
		return f"You left. Game {number} waits for you: come back with --token {token}{saved}"
	return "You left."


def reconnect(connect: Callable[[], Connection], retry_seconds: float, wait: Callable[[float], None]) -> Connection | None:
	deadline = time.monotonic() + retry_seconds
	while True:
		try:
			return connect()
		except OSError:
			if time.monotonic() >= deadline:
				return None
			wait(2)


def parse_address(text: str) -> tuple[str, int]:
	"""'host' or 'host:port'."""
	host, _, port = text.rpartition(":")
	if not host:
		return text, DEFAULT_PORT
	if not port.isdigit():
		raise ValueError(f"'{port}' isn't a port number")
	return host, int(port)


def read_console_line() -> str | None:
	try:
		return input()
	except EOFError:
		return None


def first_server(settings_file: Path, read_line: Callable[[], str | None]) -> str | None:
	"""
	The server asked for, with none given or in the settings, and written there for next time (Enter takes this
	machine's, which is kept too, so it isn't asked again); None if none is given.
	"""
	server = player_settings.ask_server(read_line, lambda text: print(text, end="", flush=True), "localhost", parse_address)
	if server is None:
		print()
		return None
	try:
		player_settings.save_setting(settings_file, "server", server)
		print(f"Saved in {settings_file}: change it there.")
	except OSError as e:
		print(f"Couldn't save it in {settings_file}, so you'll be asked again next time: {e}")
	return server


def first_name(settings_file: Path, read_line: Callable[[], str | None]) -> str | None:
	"""The name asked for, with none in the settings, and written there for next time; None if none is given."""
	name = player_settings.ask_name(read_line, lambda text: print(text, end="", flush=True))
	if name is None:
		print()
		return None
	try:
		player_settings.save_name(settings_file, name)
		print(f"Saved in {settings_file}: change it there.")
	except OSError as e:
		print(f"Couldn't save it in {settings_file}, so you'll be asked again next time: {e}")
	return name


# What the files in the client's folder were called before (in versions up to protocol 44), by what they're called now.
OLD_NAMES = {autoplay.SETTINGS_FILE: "dominion.toml", FILE_NAME: "dominion-rejoin.json"}


def move_old_files(folder: Path) -> None:
	"""
	Gives the files in folder that have their old names (OLD_NAMES) the new ones, where there isn't
	one already: an update unzips over the folder and keeps the player's files, which would then be
	left unread. A file that can't be moved is left as it is.
	"""
	for new, old in OLD_NAMES.items():
		if (folder / old).exists() and not (folder / new).exists():
			try:
				(folder / old).rename(folder / new)
			except OSError:
				pass


def main(
	argv: list[str] | None = None, rejoin_file: Path | None = None, settings_file: Path | None = None,
	read_line: Callable[[], str | None] = read_console_line,
) -> int:
	"""
	rejoin_file is where the way back to a game is kept, and settings_file the player's settings: by default
	rejoin.json and settings.toml in the client's folder (where files with their old names are given the
	new ones first: see move_old_files). read_line reads what the person types.
	"""
	folder = autoplay.client_folder()
	if rejoin_file is None or settings_file is None:
		move_old_files(folder)
	rejoin_file = rejoin_file or folder / FILE_NAME
	settings_file = settings_file or folder / autoplay.SETTINGS_FILE
	parser = argparse.ArgumentParser(
		description="Play Dominion on a server: a game hosted with `dominion serve`, or one you create or join on `dominion hub`.",
	)
	parser.add_argument(
		"server", nargs="?",
		help=f"host or host:port, the port {DEFAULT_PORT} if not given (default: where {FILE_NAME} says, or {settings_file.name}'s server, asked for if it has none)",
	)
	parser.add_argument(
		"-n", "--name",
		help=f"your name, for this game (on a hub, to create or join one); without it, {settings_file.name}'s, asked for if it has none",
	)
	parser.add_argument("-t", "--token", help="the token you were given, to come back to your place in a game")
	parser.add_argument("--no-rejoin", action="store_true", help=f"don't go back to the game {FILE_NAME} says you're in")
	parser.add_argument(
		"-U", "--update", action="store_true",
		help="update this copy to the newest version on the site it came from, keeping your settings, and stop (play again after)",
	)
	add_display_options(parser)
	args = parser.parse_args(argv)
	if args.update:
		return update.update(folder)
	if args.name is not None:
		try:
			args.name = player_settings.check_name(args.name)
		except ValueError as e:
			parser.error(str(e))
	mine, problems = player_settings.read(settings_file)
	# With no name or token, the game the file says you're in, on the server it says (or the one given, if it's the same).
	saved = None if args.name or args.token or args.no_rejoin else load_rejoin(rejoin_file)
	try:
		if saved is not None and args.server and parse_address(saved.server) != parse_address(args.server):
			saved = None
	except ValueError as e:
		parser.error(str(e))
	if problems and not (args.name or args.token or saved):
		for problem in problems:  # now, before any question about them
			print(problem)
		problems = []
	if saved is not None:
		args.name, args.token = saved.name, saved.token
	elif not args.name and not args.token:
		# The first time: asked, and kept for next time.
		args.name = mine.name or first_name(settings_file, read_line)
		if args.name is None:
			return 1
	# The server given, or the one the rejoin file or the settings say (or the package's); else asked, and kept.
	server = args.server or (saved.server if saved else None) or mine.server or first_server(settings_file, read_line)
	if server is None:
		return 1
	try:
		host, port = parse_address(server)
	except ValueError as e:
		parser.error(f"{server}: {e}")
	# Whatever the console's code page, never fail on a character it can't show.
	sys.stdout.reconfigure(encoding="utf-8" if args.symbols == "emoji" else sys.stdout.encoding, errors="replace")
	hello = {"type": "hello", "protocol": PROTOCOL_VERSION}
	hello.update({"token": args.token} if args.token else {"name": args.name})
	settings, autoplay_problems = autoplay.load(settings_file)
	problems += autoplay_problems
	client = Client(Screen(args.symbols, args.colors), read_console_line, settings)
	client.rejoin_file = rejoin_file
	client.server_address = f"{host}:{port}"
	client.name = args.name or mine.name  # for the menu, after a game come back to by its token
	if saved is not None:
		client.line(f"Coming back as {saved.name} to the game on {client.server_address} ({rejoin_file.name}).")
	for problem in problems:
		client.line(problem)
	try:
		return run(client, lambda: Connection(host, port), hello)
	except KeyboardInterrupt:
		client.line()
		client.line(left_message(client))
		return 0
