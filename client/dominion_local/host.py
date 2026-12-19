"""
Hosting a game for several people on this machine, in one command: builds the Kotlin project if
anything it's built from has changed, starts its server for that many players on the default port (1869), shows
and joins it as you. The others join it with the usual client, which needs only the address: no
token, since the server seats whoever comes first, until the game is full. Once they have, you,
as the first to join, see the kingdom and choose it (Enter plays it, r deals another).

	python -m dominion_local.host 2 Alice                    Alice and one other person
	python -m dominion_local.host 3 Alice --cards smithy     those cards in it, and the rest random
	python -m dominion_local.host 2 Alice -b big             with a bot too

console.bat, in the folder above the Kotlin project, opens a console where `host 2 Alice` runs
this, and `join Bob` joins the game from another console on this machine. From another machine, the
client's download (make_package.py): `Dominion.bat ADDRESS`.

The server runs as long as this does, as in a local game (local.py, whose code this shares): when
you leave, the game ends for everyone. One server takes one port, so a second game at once needs another
(--port).

It works only from the source tree, beside the Kotlin project it builds and runs, so it's in a
package of its own, dominion_local, which the client's download (make_package.py) leaves out.
"""

import argparse
import socket
import sys

from dominion_client.client import Client
from dominion_client.main import DEFAULT_PORT
from dominion_local.local import PROJECT, Server, new_parser, rerolls, serve_and_play, start_script


def host_command(players: int, port: int, server_args: list[str], colors: bool = False, symbols: str = "plain") -> list[str]:
	"""The command that starts the built server for [players] people on [port]; with colors, it colors the kingdom it prints, and symbols says how it shows $ in it."""
	command = [str(start_script(PROJECT)), "serve", "--players", str(players), "--port", str(port), "--stop-when-input-closes"]
	return command + rerolls(server_args) + (["--colors"] if colors else []) + (["--symbols", symbols] if symbols != "plain" else []) + server_args


def how_to_join(port: int, machine: str) -> list[str]:
	"""What the host is told, for the others: how to join from this machine, and from another, and that the game lasts as long as the host stays."""
	address = "" if port == DEFAULT_PORT else f" localhost:{port}"
	elsewhere = machine if port == DEFAULT_PORT else f"{machine}:{port}"
	return [
		f"The others join with `join NAME{address}` in an ARCHO console on this machine,",
		f"or from another machine with the client's download, `Dominion.bat {elsewhere}` (or this machine's IP address).",
		"The game lasts as long as you're in it: when you leave, the server stops.",
	]


def parse_command_line(argv: list[str] | None) -> tuple[argparse.Namespace, list[str]]:
	"""
	The options for this, and the rest, for the server. The number of players and the name come
	first: after a server option, they'd be taken for its values.
	"""
	parser = new_parser("Host a Dominion game for several people on this machine: builds and starts the server, joins you to it, and stops it after.")
	parser.add_argument("players", type=int, help="how many people play, you included (bots, with -b, come on top)")
	parser.add_argument("name", help="your name")
	parser.add_argument("-o", "--port", type=int, default=DEFAULT_PORT, help=f"the port the others connect to (default: {DEFAULT_PORT})")
	return parser.parse_known_args(argv)


def main(argv: list[str] | None = None) -> int:
	args, server_args = parse_command_line(argv)

	def tell_the_host(server: Server, client: Client) -> None:
		for line in how_to_join(server.port, socket.gethostname()):
			client.line(line)
		client.line()

	command = host_command(args.players, args.port, server_args, colors=args.colors, symbols=args.symbols)
	return serve_and_play(command, args.name, args, server_args, before_joining=tell_the_host)


if __name__ == "__main__":
	sys.exit(main())
