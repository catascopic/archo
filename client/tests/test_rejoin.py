"""The file that keeps the way back to a game: written when seated, removed when the game ends or the token is refused."""

import contextlib
import io
import tempfile
import unittest
from pathlib import Path

from dominion import main as main_module
from dominion.client import Client
from dominion.messages import DEFAULT_PORT
from dominion.rejoin import FILE_NAME, Rejoin, delete, load, save
from dominion.screen import Screen
from dominion.settings import Settings, read

from .fixtures import GAME_OVER, WELCOME

SEATED = {"type": "seated", "name": "Ann", "token": "1.T"}


class TheFile(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.path = Path(directory.name) / FILE_NAME

	def test_what_is_saved_is_loaded(self):
		save(self.path, Rejoin("host:7777", "Ann", "1.T"))
		self.assertEqual(Rejoin("host:7777", "Ann", "1.T"), load(self.path))

	def test_a_new_file_replaces_an_old_one(self):
		save(self.path, Rejoin("host:7777", "Ann", "1.T"))
		save(self.path, Rejoin("host:7777", "Ann", "2.U"))
		self.assertEqual("2.U", load(self.path).token)

	def test_no_file_or_a_broken_one_is_nothing(self):
		self.assertIsNone(load(self.path))
		self.path.write_text("not json", encoding="utf-8")
		self.assertIsNone(load(self.path))
		self.path.write_text('{"server": "a"}', encoding="utf-8")
		self.assertIsNone(load(self.path))

	def test_deleting_what_is_not_there_is_fine(self):
		delete(self.path)
		save(self.path, Rejoin("a:1", "Ann", "T"))
		delete(self.path)
		self.assertFalse(self.path.exists())


class TheClient(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.path = Path(directory.name) / FILE_NAME
		self.shown = []
		self.client = Client(Screen(write=self.shown.append), lambda: None)
		self.client.rejoin_file = self.path
		self.client.server_address = "host:7777"

	def test_the_games_start_writes_it(self):
		self.client.handle(SEATED)
		self.assertFalse(self.path.exists(), "leaving the lobby gives up the place, so there's nothing to come back to")
		self.client.handle(WELCOME)
		self.assertEqual(Rejoin("host:7777", "Ann", "1.T"), load(self.path))

	def test_the_end_of_the_game_removes_it(self):
		self.client.handle(SEATED)
		self.client.handle(WELCOME)
		self.client.handle(GAME_OVER)
		self.assertFalse(self.path.exists())

	def test_a_refused_token_removes_it(self):
		save(self.path, Rejoin("host:7777", "Ann", "1.T"))
		self.client.token = "1.T"  # sent in the hello
		self.client.handle({"type": "error", "reason": "No game here has that token: it may be over", "tokenRefused": True})
		self.assertFalse(self.path.exists())

	def test_an_updated_servers_refusal_of_an_old_client_leaves_it(self):
		save(self.path, Rejoin("host:7777", "Ann", "1.T"))
		self.client.token = "1.T"
		self.client.handle({"type": "error", "reason": "This server speaks protocol 99, not 1"})
		self.assertTrue(self.path.exists(), "the game may still be there for a newer client")

	def test_the_file_goes_back_to_a_game_left_earlier_when_a_later_one_is_over(self):
		self.client.handle(SEATED)
		self.client.handle(WELCOME)
		self.client.back_to_menu()
		self.client.handle(SEATED | {"token": "2.U"})
		self.client.handle(WELCOME)
		self.assertEqual("2.U", load(self.path).token)
		self.client.handle(GAME_OVER)
		self.client.back_to_menu()
		self.assertEqual("1.T", load(self.path).token)

	def test_another_refusal_leaves_it(self):
		save(self.path, Rejoin("host:7777", "Ann", "1.T"))
		self.client.handle({"type": "error", "reason": "That game is full"})  # a name chosen, no token yet
		self.assertTrue(self.path.exists())

	def test_a_game_that_cannot_be_come_back_to_writes_none(self):
		client = Client(Screen(write=self.shown.append), lambda: None, can_come_back=False)
		client.rejoin_file = self.path
		client.handle(SEATED)
		client.handle(WELCOME)
		self.assertFalse(self.path.exists())

	def test_leaving_before_the_start_promises_no_way_back(self):
		self.client.handle(SEATED)
		self.assertNotIn("1.T", main_module.left_message(self.client))

	def test_leaving_says_the_file_has_it_too(self):
		self.client.handle(SEATED)
		self.client.handle(WELCOME)
		message = main_module.left_message(self.client)
		self.assertIn("--token 1.T", message)
		self.assertIn(FILE_NAME, message)


class TheStart(unittest.TestCase):
	"""What main sends in its hello, from the file and the arguments."""

	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.path = Path(directory.name) / FILE_NAME
		self.settings = Path(directory.name) / "settings.toml"
		self.typed: list[str] = []  # what the person types, if asked
		self.hellos = []
		self.ran_for = []

		def fake_run(client, connect, hello, *rest):
			self.hellos.append(hello)
			self.ran_for.append(client.server_address)
			return 0

		original = main_module.run
		main_module.run = fake_run
		self.addCleanup(setattr, main_module, "run", original)

	def start(self, *argv):
		def read_line():
			return self.typed.pop(0) if self.typed else None

		with contextlib.redirect_stdout(io.TextIOWrapper(io.BytesIO(), encoding="utf-8")):  # one main can reconfigure
			return main_module.main(list(argv), self.path, self.settings, read_line)

	def test_with_a_file_and_no_arguments_it_comes_back(self):
		save(self.path, Rejoin("example:7000", "Ann", "1.T"))
		self.start()
		self.assertEqual("1.T", self.hellos[0]["token"])
		self.assertNotIn("name", self.hellos[0])
		self.assertEqual(["example:7000"], self.ran_for)

	def test_a_name_or_token_given_wins_over_the_file(self):
		save(self.path, Rejoin("example:7000", "Ann", "1.T"))
		self.settings.write_text('server = "example:7000"\n', encoding="utf-8")
		self.start("--name", "Bob")
		self.assertEqual("Bob", self.hellos[0]["name"])
		self.start("--token", "9.Z")
		self.assertEqual("9.Z", self.hellos[1]["token"])

	def test_a_different_server_given_does_not_use_the_file(self):
		save(self.path, Rejoin("example:7000", "Ann", "1.T"))
		self.settings.write_text('name = "Max"\n', encoding="utf-8")
		self.start("other:7000")
		self.assertEqual({"type": "hello", "protocol": self.hellos[0]["protocol"], "name": "Max"}, self.hellos[0], "the settings' name")
		self.start("example:7000")
		self.assertEqual("1.T", self.hellos[1]["token"])

	def test_no_rejoin_ignores_the_file(self):
		save(self.path, Rejoin("example:7000", "Ann", "1.T"))
		self.settings.write_text('name = "Max"\n', encoding="utf-8")
		self.typed = [""]  # the server: this machine's
		self.start("--no-rejoin")
		self.assertEqual("Max", self.hellos[0]["name"])
		self.assertEqual([f"localhost:{DEFAULT_PORT}"], self.ran_for)


class TheName(TheStart):
	"""The name: the one given, or the settings', or asked for once and kept in the settings."""

	def test_with_no_name_anywhere_it_asks_once_and_keeps_it(self):
		self.typed = ["   ", "Bartholomew Smith", " Ann ", ""]
		self.assertEqual(0, self.start())
		self.assertEqual("Ann", self.hellos[0]["name"], "asked again until it will do, its spaces taken off")
		self.assertEqual([f"localhost:{DEFAULT_PORT}"], self.ran_for, "Enter for the server: this machine's")
		self.assertEqual(Settings("Ann", "localhost"), read(self.settings, self.settings.parent / "none.toml")[0], "both kept")
		self.start()
		self.assertEqual("Ann", self.hellos[1]["name"], "not asked again")
		self.assertEqual([], self.typed)

	def test_the_first_time_the_server_is_asked_too_and_kept(self):
		self.typed = ["Ann", "desk:port", "desk:7000"]
		self.start()
		self.assertEqual(["desk:7000"], self.ran_for, "asked again after one that won't do")
		self.assertEqual(Settings("Ann", "desk:7000"), read(self.settings, self.settings.parent / "none.toml")[0])
		self.start()
		self.assertEqual(["desk:7000", "desk:7000"], self.ran_for, "and not asked again")

	def test_a_server_given_isnt_asked_for(self):
		self.typed = ["Ann"]
		self.start("other")
		self.assertEqual([f"other:{DEFAULT_PORT}"], self.ran_for)
		self.assertEqual(Settings("Ann"), read(self.settings, self.settings.parent / "none.toml")[0], "nor kept")

	def test_with_none_given_or_kept_the_server_is_asked_for_whatever_else_is_given(self):
		self.typed = ["desk"]
		self.start("--name", "Bob")
		self.assertEqual([f"desk:{DEFAULT_PORT}"], self.ran_for)
		self.assertEqual(Settings(None, "desk"), read(self.settings, self.settings.parent / "none.toml")[0], "kept, without the name")
		self.start("--token", "9.Z")
		self.assertEqual([f"desk:{DEFAULT_PORT}", f"desk:{DEFAULT_PORT}"], self.ran_for, "not asked again")
		self.assertEqual([], self.typed)

	def test_asked_and_given_none_it_stops(self):
		self.assertEqual(1, self.start())
		self.assertEqual([], self.hellos)
		self.assertFalse(self.settings.exists())
		self.typed = ["Ann"]
		self.assertEqual(1, self.start(), "nor a server")
		self.assertEqual(1, self.start("--name", "Bob"), "with a name given, a server is still needed")
		self.assertEqual([], self.hellos)

	def test_a_name_given_is_for_this_game_and_must_fit(self):
		self.start("--name", "Bob", "desk")
		self.assertEqual("Bob", self.hellos[0]["name"])
		self.assertFalse(self.settings.exists(), "not kept")
		with self.assertRaises(SystemExit):
			self.start("--name", "Bartholomew Smith")

	def test_a_name_in_the_settings_that_wont_do_is_asked_for_again(self):
		self.settings.write_text('name = "Bartholomew Smith"\n', encoding="utf-8")
		self.typed = ["Ann", ""]
		self.start()
		self.assertEqual("Ann", self.hellos[0]["name"])
		self.assertEqual(['name = "Ann"'], [line for line in self.settings.read_text(encoding="utf-8").splitlines() if "name" in line], "put in its place")

	def test_the_settings_server_is_joined_when_none_is_given(self):
		self.settings.write_text('name = "Max"\nserver = "example:7000"\n', encoding="utf-8")
		self.start()
		self.start("other")
		self.assertEqual(["example:7000", f"other:{DEFAULT_PORT}"], self.ran_for)


if __name__ == "__main__":
	unittest.main()


class FilesWithTheirOldNames(unittest.TestCase):
	"""dominion.toml and dominion-rejoin.json, kept by an update, are given the names the client reads now."""

	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.folder = Path(directory.name)

	def test_are_renamed(self):
		(self.folder / "dominion.toml").write_text('name = "Max"\n', encoding="utf-8")
		(self.folder / "dominion-rejoin.json").write_text("{}", encoding="utf-8")
		main_module.move_old_files(self.folder)
		self.assertEqual(['name = "Max"\n', "{}"], [(self.folder / name).read_text(encoding="utf-8") for name in main_module.OLD_NAMES])
		self.assertEqual([], [name for name in main_module.OLD_NAMES.values() if (self.folder / name).exists()])

	def test_dont_replace_a_file_with_the_new_name(self):
		(self.folder / "dominion.toml").write_text('name = "Old"\n', encoding="utf-8")
		(self.folder / "settings.toml").write_text('name = "New"\n', encoding="utf-8")
		main_module.move_old_files(self.folder)
		self.assertEqual('name = "New"\n', (self.folder / "settings.toml").read_text(encoding="utf-8"))
		self.assertTrue((self.folder / "dominion.toml").exists(), "left as it was")
