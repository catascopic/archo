"""The command line: joining a game, or coming back to one, and coming back after a dropped connection."""

import argparse
import sys
import time
from collections.abc import Callable

from . import autoplay
from .client import Client, Quit
from .connection import Connection, ConnectionLost
from .messages import PROTOCOL_VERSION
from .screen import Screen


DEFAULT_PORT = 7777


def run(
	client: Client, connect: Callable[[], Connection], hello: dict,
	retry_seconds: float = 60, wait: Callable[[float], None] = time.sleep,
) -> int:
	"""
	Plays the game to the end, coming back in after a dropped connection, for up to retry_seconds.
	Gives the exit status: 0 when the game is over or the player left, 1 when it couldn't go on.
	Not when the client can't come back (a local game), which ends when the connection does.
	"""
	if "token" in hello:
		client.token = hello["token"]
	try:
		connection = connect()
	except OSError as e:
		client.line(f"Can't connect to the server: {e}")
		return 1
	while True:
		try:
			client.play(connection, hello)
			connection.close()
			return 0
		except Quit:
			connection.close()
			client.line()
			client.line(left_message(client))
			return 0
		except ConnectionLost as e:
			connection.close()
			if client.over:
				return 0
			if not client.seated or client.token is None or not client.can_come_back:
				client.line(f"The connection ended: {e}")  # the server said why, if it refused the hello
				return 1
			client.line("The connection dropped. Trying to get back in...")
			hello = {"type": "hello", "protocol": PROTOCOL_VERSION, "token": client.token}
			connection = reconnect(connect, retry_seconds, wait)
			if connection is None:
				client.line(f"Couldn't get back in. Try again later with --token {client.token}")
				return 1


def left_message(client: Client) -> str:
	"""What's said when the player leaves: with their token, if the game waits for them."""
	if client.token and client.can_come_back:
		return f"You left the game. It waits for you: come back with --token {client.token}"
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


def main(argv: list[str] | None = None) -> int:
	parser = argparse.ArgumentParser(
		description="Play Dominion on a server: a game hosted with `dominion serve`, or one you create or join on `dominion hub`.",
	)
	parser.add_argument("server", nargs="?", default="localhost", help=f"host or host:port (default: localhost:{DEFAULT_PORT})")
	parser.add_argument("-n", "--name", help="your name, to join a game (on a hub, to create or join one)")
	parser.add_argument("-t", "--token", help="the token you were given, to come back to your place in a game")
	parser.add_argument(
		"-y", "--symbols", choices=["plain", "emoji"], default="plain",
		help="how to show $, Potions and Debt: plain (+$3, the default) or emoji",
	)
	parser.add_argument("-k", "--colors", action="store_true", help="color card names by type")
	args = parser.parse_args(argv)
	if not args.name and not args.token:
		parser.error("give --name to join a game, or --token to come back to one")
	try:
		host, port = parse_address(args.server)
	except ValueError as e:
		parser.error(str(e))
	# Whatever the console's code page, never fail on a character it can't show.
	sys.stdout.reconfigure(encoding="utf-8" if args.symbols == "emoji" else sys.stdout.encoding, errors="replace")
	hello = {"type": "hello", "protocol": PROTOCOL_VERSION}
	hello.update({"token": args.token} if args.token else {"name": args.name})
	settings, problems = autoplay.load()
	client = Client(Screen(args.symbols, args.colors), read_console_line, settings)
	for problem in problems:
		client.line(problem)
	try:
		return run(client, lambda: Connection(host, port), hello)
	except KeyboardInterrupt:
		client.line()
		client.line(left_message(client))
		return 0
