"""The player's settings in dominion.toml: the name, kept there without disturbing the rest, and the server."""

import tempfile
import tomllib
import unittest
from pathlib import Path

from dominion_client import autoplay
from dominion_client.settings import MAX_NAME_LENGTH, Settings, check_name, read, save_name, save_setting


class TheFile(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.path = Path(directory.name) / "dominion.toml"
		self.defaults = Path(directory.name) / "defaults.toml"

	def test_with_no_file_saving_the_name_makes_one_from_the_defaults(self):
		save_name(self.path, "Ann")
		self.assertEqual((Settings("Ann"), []), read(self.path, self.defaults))
		_, problems = autoplay.load(self.path)
		self.assertEqual([], problems, "autoplay finds nothing wrong in it")
		with self.path.open("rb") as made, autoplay.DEFAULTS_FILE.open("rb") as defaults:
			self.assertEqual(tomllib.load(defaults)["autoplay"], tomllib.load(made)["autoplay"], "every setting, as the defaults have it")
		self.assertIn("# server = ", self.path.read_text(encoding="utf-8"))

	def test_a_server_in_the_defaults_isnt_copied_as_the_players_own(self):
		self.defaults.write_text('server = "desk"\n# name = "Ann"\n\n[autoplay]\n', encoding="utf-8")
		save_setting(self.path, "name", "Bob", self.defaults)
		self.assertEqual((Settings("Bob"), []), read(self.path, self.path.with_name("none.toml")), "the server is left to the defaults")
		self.assertEqual((Settings("Bob", "desk"), []), read(self.path, self.defaults))

	def test_the_name_goes_in_place_of_the_one_there_and_the_rest_stays(self):
		self.path.write_text('# My notes\nserver = "desk"\nname = "Ann"  # me\n\n[autoplay]\n# name = "not this"\ncoin-of-the-realm = true\n', encoding="utf-8")
		save_name(self.path, "Bob")
		self.assertEqual('# My notes\nserver = "desk"\nname = "Bob"\n\n[autoplay]\n# name = "not this"\ncoin-of-the-realm = true\n', self.path.read_text(encoding="utf-8"))

	def test_a_setting_turned_off_is_turned_on_in_its_place(self):
		save_name(self.path, "Ann")
		save_setting(self.path, "server", "desk:7000")
		text = self.path.read_text(encoding="utf-8")
		self.assertEqual(Settings("Ann", "desk:7000"), read(self.path, self.defaults)[0])
		self.assertNotIn("# server =", text, "the line turned off is the one turned on")
		self.assertLess(text.index("the server to join"), text.index('server = "desk:7000"'), "under its note")

	def test_with_no_name_there_it_goes_first_not_in_a_table(self):
		self.path.write_text('[autoplay]\ncoin-of-the-realm = true\n', encoding="utf-8")
		save_name(self.path, 'Ann "the Bold"')
		with self.path.open("rb") as file:
			data = tomllib.load(file)
		self.assertEqual('Ann "the Bold"', data["name"], "quoted as TOML needs")
		self.assertEqual({"coin-of-the-realm": True}, data["autoplay"])

	def test_the_package_s_server_counts_where_the_player_s_settings_say_none(self):
		self.defaults.write_text('server = "hub.example"\n', encoding="utf-8")
		self.assertEqual(Settings(None, "hub.example"), read(self.path, self.defaults)[0])
		self.path.write_text('server = "desk"\n', encoding="utf-8")
		self.assertEqual(Settings(None, "desk"), read(self.path, self.defaults)[0])

	def test_what_wont_do_is_left_out_and_said(self):
		self.path.write_text(f'name = "{"A" * (MAX_NAME_LENGTH + 1)}"\nserver = 7777\n', encoding="utf-8")
		settings, problems = read(self.path, self.defaults)
		self.assertEqual(Settings(), settings)
		self.assertEqual(2, len(problems), problems)
		self.path.write_text("name = \n", encoding="utf-8")
		self.assertEqual(1, len(read(self.path, self.defaults)[1]), "a file TOML can't read")


class Names(unittest.TestCase):
	def test_a_name_is_trimmed_not_blank_and_not_too_long(self):
		self.assertEqual("Ann", check_name("  Ann "))
		self.assertEqual("A" * MAX_NAME_LENGTH, check_name("A" * MAX_NAME_LENGTH))
		for name in ("", "   ", "A" * (MAX_NAME_LENGTH + 1)):
			with self.assertRaises(ValueError):
				check_name(name)


if __name__ == "__main__":
	unittest.main()
