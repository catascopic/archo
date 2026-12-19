"""The local game: starting the server, reading when it's ready, dealing another kingdom, and stopping it."""

import os
import socket
import sys
import tempfile
import time
import unittest
from pathlib import Path

from dominion_client.messages import DEFAULT_PORT
from dominion_local.host import host_command, how_to_join, parse_command_line
from dominion_local.local import (
	WINDOWS, Server, ServerFailed, build, built_mark, needs_building, read_until_ready, rerolls, server_command, start_a_server,
	start_script,
)

# A stand-in for the server: says what the real one says first, then waits for its input to close.
FAKE_SERVER = [sys.executable, "-c", (
	"import sys\n"
	"print('Dominion: a game for 1 player from elsewhere and 1 bot (seed 7)')\n"
	"print('Kingdom: Smithy, Village')\n"
	"print('Waiting for 1 player on port 5555.', flush=True)\n"
	"sys.stdin.read()\n"
)]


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
		self.assertEqual(["serve", "--players", "1", "--bot", "big", "--port", "0", "--stop-when-input-closes", "--reroll", "--cards", "smithy", "--colonies"], command[1:])
		# With colors, the kingdom it prints, which is shown before the game, is in color too.
		self.assertEqual(["--reroll", "--colors", "--cards", "smithy"], server_command("big", ["--cards", "smithy"], colors=True)[-4:])
		# With emoji, it writes the $ in that kingdom as emoji (the client shows what the server printed as it is).
		self.assertEqual(["--reroll", "--symbols", "emoji", "--cards", "smithy"], server_command("big", ["--cards", "smithy"], symbols="emoji")[-5:])


class DecidingWhetherToBuild(unittest.TestCase):
	"""A made-up project, its files all an hour old, built (by its mark) half an hour ago."""

	def setUp(self):
		folder = tempfile.TemporaryDirectory()
		self.addCleanup(folder.cleanup)
		self.project = Path(folder.name)
		self.hour_ago = time.time() - 3600
		for name in ["src/main/kotlin/dominion/Game.kt", "src/main/kotlin/dominion/cards/Base.kt", "src/test/kotlin/GameTest.kt", "build.gradle.kts", "gradle/wrapper/gradle-wrapper.properties"]:
			self.write(name)
		start_script(self.project).parent.mkdir(parents=True)
		start_script(self.project).touch()
		built_mark(self.project).touch()
		for path in [*self.project.rglob("*"), self.project]:
			os.utime(path, (self.hour_ago, self.hour_ago))
		os.utime(built_mark(self.project), (self.hour_ago + 1800, self.hour_ago + 1800))

	def write(self, name: str) -> None:
		path = self.project / name
		path.parent.mkdir(parents=True, exist_ok=True)
		path.write_text("// code")

	def test_nothing_changed_since_the_build_needs_none(self):
		self.assertFalse(needs_building(self.project))

	def test_a_source_or_build_setting_changed_since_needs_one(self):
		for name in ["src/main/kotlin/dominion/cards/Base.kt", "build.gradle.kts", "gradle/wrapper/gradle-wrapper.properties"]:
			with self.subTest(name):
				self.setUp()
				self.write(name)
				self.assertTrue(needs_building(self.project))

	def test_a_source_added_or_removed_needs_one(self):
		self.write("src/main/kotlin/dominion/cards/Seaside.kt")
		self.assertTrue(needs_building(self.project))
		self.setUp()
		(self.project / "src/main/kotlin/dominion/cards/Base.kt").unlink()
		self.assertTrue(needs_building(self.project))

	def test_a_test_changed_needs_none(self):
		self.write("src/test/kotlin/GameTest.kt")
		self.assertFalse(needs_building(self.project))

	def test_never_built_by_this_or_not_built_at_all_needs_one(self):
		built_mark(self.project).unlink()
		self.assertTrue(needs_building(self.project))
		self.setUp()
		start_script(self.project).unlink()
		self.assertTrue(needs_building(self.project))

	def test_a_build_that_works_marks_it_built_as_of_when_it_started_and_one_that_fails_does_not(self):
		for works in [True, False]:
			with self.subTest(works=works):
				self.setUp()
				built_mark(self.project).unlink()
				# A stand-in for Gradle's wrapper, which changes a source as it runs.
				change = self.project / "src/main/kotlin/dominion/Game.kt"
				if WINDOWS:
					(self.project / "gradlew.bat").write_text(f'@echo // changed>> "{change}"\r\n@exit /b {0 if works else 1}\r\n')
				else:
					(self.project / "gradlew").write_text(f"echo // changed >> '{change}'\nexit {0 if works else 1}\n")
					(self.project / "gradlew").chmod(0o755)
				before = time.time()
				self.assertEqual(works, build(self.project))
				self.assertEqual(works, built_mark(self.project).exists())
				if works:
					self.assertLessEqual(abs(built_mark(self.project).stat().st_mtime - before), 2)
					# The change made while it ran may not be in the build, so the next game builds again.
					self.assertTrue(needs_building(self.project))


class DealingAnother(unittest.TestCase):
	def test_the_server_can_deal_another_kingdom_unless_a_seed_or_exact_fixes_it(self):
		self.assertEqual(["--reroll"], rerolls(["--cards", "smithy"]))
		for args in (["--seed", "3"], ["-s", "3"], ["--seed=3"], ["--exact"], ["-e", "--cards", "smithy"]):
			with self.subTest(args=args):
				self.assertEqual([], rerolls(args))
		self.assertIn("--reroll", server_command("big", []))
		self.assertNotIn("--reroll", server_command("big", ["--seed", "3"]))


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

	def test_starting_a_server_gives_it_running(self):
		server = start_a_server(FAKE_SERVER, say=lambda line: None)
		try:
			self.assertIsNone(server.process.poll())
		finally:
			server.stop()


class Hosting(unittest.TestCase):
	def test_the_command_is_for_that_many_players_on_the_port_with_the_other_options(self):
		command = host_command(3, 7777, ["--cards", "smithy", "-b", "big"])
		self.assertEqual(["serve", "--players", "3", "--port", "7777", "--stop-when-input-closes", "--reroll", "--cards", "smithy", "-b", "big"], command[1:])
		self.assertEqual(["--reroll", "--colors"], host_command(2, 7777, [], colors=True)[-2:])

	def test_the_players_and_name_come_first_and_the_rest_goes_to_the_server(self):
		args, server_args = parse_command_line(["2", "Alice", "--cards", "smithy", "village", "-kyemoji", "-b", "big"])
		self.assertEqual((2, "Alice", DEFAULT_PORT, True, "emoji"), (args.players, args.name, args.port, args.colors, args.symbols))
		self.assertEqual(["--cards", "smithy", "village", "-b", "big"], server_args)
		args, _ = parse_command_line(["2", "Alice", "--port", "7000"])
		self.assertEqual(7000, args.port)

	def test_the_host_is_told_how_the_others_join(self):
		told = how_to_join(DEFAULT_PORT, "desk")
		# The commands to type, here and on another machine.
		self.assertIn("join NAME", told[0])
		self.assertIn("Dominion.bat desk", told[1])
		# On another port, it's in them.
		told = how_to_join(7000, "desk")
		self.assertIn("join NAME localhost:7000", told[0])
		self.assertIn("Dominion.bat desk:7000", told[1])


# The start script installDist builds, which the local game runs.
REAL_SERVER = Path(server_command("big", [])[0])


@unittest.skipUnless(REAL_SERVER.exists(), "the Kotlin server isn't built")
class TheRealServer(unittest.TestCase):
	def test_with_colors_the_built_server_prints_the_kingdom_in_color(self):
		server = Server(server_command("big", ["--seed", "1", "--cards", "smithy", "alms", "--no-shelters"], colors=True))
		server.stop()
		kingdom = next(line for line in server.setup if line.startswith("Kingdom: "))
		self.assertIn("\x1b[38;2;160;160;160mSmithy\x1b[0m $4", kingdom)
		events = next(line for line in server.setup if line.startswith("Events: "))
		self.assertIn("\x1b[38;2;160;160;160mAlms\x1b[0m $0", events)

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
