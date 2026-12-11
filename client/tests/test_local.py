"""The local game: starting the server, reading when it's ready, dealing another kingdom, and stopping it."""

import socket
import sys
import unittest
from pathlib import Path

from dominion_client.local import Server, ServerFailed, read_until_ready, server_command, start_a_server, wants_this_kingdom

# A stand-in for the server: says what the real one says first, then waits for its input to close.
FAKE_SERVER = [sys.executable, "-c", (
	"import sys\n"
	"print('Dominion: a game for 1 player from elsewhere and 1 bot (seed 7)')\n"
	"print('Kingdom: Smithy, Village')\n"
	"print('Waiting for 1 player on port 5555.', flush=True)\n"
	"sys.stdin.read()\n"
)]


def answers(*lines):
	"""A read_line that gives these lines, then None (the input ended)."""
	given = iter(lines)
	return lambda: next(given, None)


class ReadingTheServer(unittest.TestCase):
	def test_what_comes_before_the_ready_line_is_shown_and_the_port_read(self):
		setup, port = read_until_ready(iter(["Dominion: a game (seed 7)\n", "Kingdom: Smithy\r\n", "Waiting for 1 player on port 51234.\n", "later\n"]))
		self.assertEqual(["Dominion: a game (seed 7)", "Kingdom: Smithy"], setup)
		self.assertEqual(51234, port)

	def test_a_server_that_stops_first_failed_with_what_it_said(self):
		with self.assertRaises(ServerFailed) as failed:
			read_until_ready(iter(["Error: no card named 'Smithee'.\n"]))
		self.assertIn("no card named 'Smithee'", str(failed.exception))

	def test_the_command_is_for_one_player_and_the_bot_on_any_port_with_the_other_options(self):
		command = server_command("big", ["--cards", "smithy", "--colonies"])
		self.assertEqual(["serve", "--players", "1", "--bot", "big", "--port", "0", "--stop-when-input-closes", "--cards", "smithy", "--colonies"], command[1:])


class ChoosingTheKingdom(unittest.TestCase):
	def test_enter_plays_it_r_deals_another_and_q_or_the_input_ending_quits(self):
		said = []
		self.assertTrue(wants_this_kingdom(answers(""), said.append))
		self.assertFalse(wants_this_kingdom(answers(" R "), said.append))
		self.assertIsNone(wants_this_kingdom(answers("q"), said.append))
		self.assertIsNone(wants_this_kingdom(answers(), said.append))

	def test_anything_else_is_asked_again(self):
		said = []
		self.assertTrue(wants_this_kingdom(answers("yes", ""), said.append))
		self.assertIn("Type nothing to play it, r for another kingdom, or q to quit.", said)


class RunningTheServer(unittest.TestCase):
	def test_it_starts_ready_and_closing_its_input_stops_it(self):
		server = Server(FAKE_SERVER)
		self.assertEqual(5555, server.port)
		self.assertEqual(["Dominion: a game for 1 player from elsewhere and 1 bot (seed 7)", "Kingdom: Smithy, Village"], server.setup)
		self.assertIsNone(server.process.poll(), "running")
		server.stop()
		self.assertEqual(0, server.process.returncode)

	def test_one_that_stops_before_it_is_ready_failed(self):
		with self.assertRaises(ServerFailed) as failed:
			Server([sys.executable, "-c", "print('Error: no card named Smithee.')"])
		self.assertIn("no card named Smithee", str(failed.exception))

	def test_dealing_another_kingdom_stops_that_server_and_starts_one_more(self):
		said = []
		server = start_a_server(FAKE_SERVER, ask=True, read_line=answers("r", ""), say=said.append)
		try:
			self.assertEqual(2, said.count("Starting the server..."))
			self.assertEqual(2, said.count("Kingdom: Smithy, Village"))
			self.assertIsNone(server.process.poll())
		finally:
			server.stop()

	def test_quitting_at_the_kingdom_stops_the_server(self):
		self.assertIsNone(start_a_server(FAKE_SERVER, ask=True, read_line=answers("q"), say=lambda line: None))

	def test_with_a_seed_it_is_not_asked(self):
		server = start_a_server(FAKE_SERVER, ask=False, read_line=answers(), say=lambda line: None)
		server.stop()


# The start script installDist builds, which the local game runs.
REAL_SERVER = Path(server_command("big", [])[0])


@unittest.skipUnless(REAL_SERVER.exists(), "the Kotlin server isn't built")
class TheRealServer(unittest.TestCase):
	def test_the_built_server_starts_on_a_free_port_and_stops_when_its_input_closes(self):
		server = Server(server_command("big", ["--seed", "1"]))
		try:
			self.assertTrue(any("seed 1" in line for line in server.setup), server.setup)
			socket.create_connection(("localhost", server.port), timeout=5).close()
		finally:
			server.stop()
		self.assertEqual(0, server.process.returncode)
		# Java has stopped too, not just its start script: nothing takes connections on the port.
		with self.assertRaises(OSError):
			socket.create_connection(("localhost", server.port), timeout=2).close()


if __name__ == "__main__":
	unittest.main()
