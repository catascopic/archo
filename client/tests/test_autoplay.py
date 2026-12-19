"""Autoplay: the settings file, and the questions each setting answers."""

import re
import tempfile
import tomllib
import unittest
from pathlib import Path

import dominion_client
from dominion_client.autoplay import DEFAULTS_FILE, AUTOPLAY_TREASURES, SETTINGS, Autoplay, client_folder, coin_of_the_realm, load
from dominion_client.client import Client
from dominion_client.messages import PlayerView, ask_from_json
from dominion_client.screen import CardBook, Screen

from .fixtures import CARDS, offered, view

COIN = "Coin of the Realm"
ROYAL_CARRIAGE = "Royal Carriage"
BOOK = CardBook(CARDS + [COIN, ROYAL_CARRIAGE])


def on_mat(id_, name):
	return dict(offered(id_, "Copper"), name=name, zone={"kind": "MAT", "name": "Tavern mat", "owner": 0})


def calling(*mat, actions=0, hand=("Smithy",), phase="ACTION", seat=0, types_now=None, actions_ignored=False):
	"""Alice (seat 0) is asked whether to call what's on her mat, on her turn, with this left: the question and its view."""
	table = view(hand=[{"id": 20 + i, "name": name} for i, name in enumerate(hand)])
	table["turn"] |= {"actions": actions, "phase": phase, "actionsIgnored": actions_ignored}
	if types_now:
		table["typesNow"] = types_now
	mat = mat or ("Coin of the Realm",)
	# A response window: one option for each card on the mat, shown as the card, and "None", last.
	ask = {
		"type": "option", "step": "react", "options": [f"{{card:{name}}}" for name in mat] + ["None"],
		"keys": [{"kind": "card", "name": name} for name in mat] + [{"kind": "none"}],
		"cards": [on_mat(10 + i, name) for i, name in enumerate(mat)] + [None],
		"reactingTo": {"kind": "cardPlayed", "player": seat, "cards": ["Village"]},
	}
	return {"type": "question", "id": 7, "player": seat, "prompt": "You played Village. Use an ability?", "coffers": 0, "ask": ask, "view": table}


def autoplayed(question, book=BOOK):
	"""What the Coin of the Realm setting answers: its reply, or None to ask."""
	return coin_of_the_realm(question, ask_from_json(question["ask"]), PlayerView.from_json(question["view"]), book)


DECLINED = {"type": "option", "question": 7, "index": 1}  # "None", after the one Coin of the Realm
CALLED = {"type": "option", "question": 7, "index": 0}
NOWHERE = Path(tempfile.gettempdir()) / "no such folder" / "dominion.toml"


class CoinOfTheRealm(unittest.TestCase):
	def test_declined_while_there_are_actions_left(self):
		self.assertEqual(DECLINED, autoplayed(calling(actions=1)))

	def test_asked_with_no_actions_left_and_an_action_in_hand(self):
		self.assertIsNone(autoplayed(calling(actions=0)))

	def test_declined_with_no_action_in_hand(self):
		self.assertEqual(DECLINED, autoplayed(calling(hand=("Copper", "Estate"))))
		self.assertEqual(DECLINED, autoplayed(calling(hand=())))

	def test_an_estate_is_an_action_while_the_view_says_so(self):
		inherited = {"Estate": ["Action", "Victory", "Command"]}
		book = CardBook(CARDS + [COIN])
		book.types_now = inherited  # as the client sets it from each question's view
		self.assertIsNone(autoplayed(calling(hand=("Estate",), types_now=inherited), book))
		self.assertEqual(DECLINED, autoplayed(calling(hand=("Estate",)), CardBook(CARDS + [COIN])))

	def test_declined_outside_the_action_phase_and_when_actions_are_ignored(self):
		self.assertEqual(DECLINED, autoplayed(calling(phase="BUY")))
		self.assertEqual(DECLINED, autoplayed(calling(actions_ignored=True)), "after Snowy Village, +2 Actions gives nothing")

	def test_several_copies_are_declined_together(self):
		self.assertEqual(dict(DECLINED, index=2), autoplayed(calling("Coin of the Realm", "Coin of the Realm", actions=2)))

	def test_left_to_the_player_when_something_else_is_offered_too(self):
		self.assertIsNone(autoplayed(calling("Coin of the Realm", "Royal Carriage", actions=2)))
		self.assertIsNone(autoplayed(calling("Royal Carriage", actions=2)))

	def test_only_the_question_whether_to_call(self):
		question = calling(actions=2)
		question["ask"]["step"] = None
		self.assertIsNone(autoplayed(question))
		required = calling(actions=2)
		for field in ("options", "keys", "cards"):
			required["ask"][field] = required["ask"][field][:-1]
		self.assertIsNone(autoplayed(required), "declining isn't allowed")


class TheClientAutoplays(unittest.TestCase):
	def client(self, typed=(), on=frozenset({"coin-of-the-realm"})):
		lines = iter(typed)
		shown = []
		client = Client(Screen(write=shown.append), lambda: next(lines, None), Autoplay(on, NOWHERE))
		client.screen.book = CardBook(CARDS + [COIN])
		return client, shown

	def test_it_answers_without_asking_and_only_when_turned_on(self):
		client, shown = self.client()
		self.assertEqual(DECLINED, client.handle(calling(actions=1)))
		self.assertEqual("", "".join(shown), "nothing shown, nothing asked")
		off, _ = self.client(["1"], on=frozenset())
		self.assertEqual(CALLED, off.handle(calling(actions=1)))

	def test_the_bell_waits_for_a_question_the_person_is_asked(self):
		client, shown = self.client(["1"])
		client.handle({"type": "waiting", "player": 1})
		client.handle(calling(actions=1))  # declined by autoplay: the person isn't asked
		self.assertNotIn("\a", shown)
		client.handle(calling(actions=0))  # asked, since calling could help
		self.assertEqual(1, shown.count("\a"))

	def test_a_rejected_answer_is_asked_of_the_person(self):
		client, shown = self.client(["1"])
		client.handle(calling(actions=1))
		reply = client.handle({"type": "rejected", "question": 7, "reason": "Not now"})
		self.assertEqual(CALLED, reply)
		self.assertIn("Use an ability?", "".join(shown))

	def test_the_autoplay_command_turns_it_all_off_and_back_on(self):
		# Asked, since calling could help: the person turns autoplay off, then calls.
		client, shown = self.client(["autoplay", "1", "1", "autoplay", "1"])
		self.assertEqual(CALLED, client.handle(calling(actions=0)))
		self.assertTrue(client.autoplay_paused)
		# Now asked even what autoplay would have declined.
		self.assertEqual(CALLED, client.handle(calling(actions=1)))
		# Turned back on while answering another, and then it declines without asking again.
		client.handle(calling(actions=0))
		self.assertFalse(client.autoplay_paused)
		self.assertEqual(DECLINED, client.handle(calling(actions=1)))

	def test_with_nothing_on_the_command_only_lists_the_settings(self):
		client, shown = self.client(["autoplay", "1"], on=frozenset())
		client.handle(calling(actions=0))
		self.assertFalse(client.autoplay_paused, "with nothing on, there's nothing to turn off")
		self.assertEqual("off", setting_state("".join(shown), "coin-of-the-realm"))

	def test_the_autoplay_command_lists_the_settings(self):
		client, shown = self.client(["autoplay", "1"])
		client.handle(calling(actions=0))
		text = "".join(shown)
		self.assertIn(str(NOWHERE), text, "the settings file to make, since there's none")
		self.assertEqual("on", setting_state(text, "coin-of-the-realm"))


def setting_state(listing: str, setting: str) -> str | None:
	"""Whether the autoplay listing shows setting as on or off: the word after its name, on its line (not the example settings file's)."""
	found = re.search(rf"^\s*{re.escape(setting)}\s+(on|off)\b", listing, re.MULTILINE)
	return found.group(1) if found else None


class TheSettingsFile(unittest.TestCase):
	def loaded(self, text):
		with tempfile.TemporaryDirectory() as folder:
			path = Path(folder) / "dominion.toml"
			path.write_text(text, encoding="utf-8")
			settings, problems = load(path, NOWHERE)  # the file alone, without the defaults
			return settings.on, [problem.replace(str(path), "FILE") for problem in problems]

	def test_settings_are_on_when_true(self):
		self.assertEqual((frozenset({"coin-of-the-realm"}), []), self.loaded("[autoplay]\ncoin-of-the-realm = true  # a comment\n"))
		self.assertEqual((frozenset(), []), self.loaded("[autoplay]\ncoin-of-the-realm = false\n"))

	def test_no_file_and_no_defaults_is_all_off(self):
		settings, problems = load(NOWHERE, NOWHERE)
		self.assertEqual((frozenset(), None, []), (settings.on, settings.autoplay_treasures, problems))

	def test_the_defaults_name_every_setting_and_count_where_the_file_doesnt_say(self):
		with DEFAULTS_FILE.open("rb") as file:
			table = tomllib.load(file)["autoplay"]
		self.assertEqual({setting.name for setting in SETTINGS} | {AUTOPLAY_TREASURES}, set(table), "every setting, spelled out")
		settings, problems = load(NOWHERE)
		self.assertEqual([], problems)
		self.assertEqual(tuple(table[AUTOPLAY_TREASURES]), settings.autoplay_treasures)
		with tempfile.TemporaryDirectory() as folder:
			defaults, path = Path(folder) / "defaults.toml", Path(folder) / "dominion.toml"
			defaults.write_text('[autoplay]\ncoin-of-the-realm = true\ntreasures = ["Copper"]\n', encoding="utf-8")
			path.write_text('name = "Ann"\n', encoding="utf-8")
			self.assertEqual((frozenset({"coin-of-the-realm"}), ("Copper",)), (load(path, defaults)[0].on, load(path, defaults)[0].autoplay_treasures))
			path.write_text('[autoplay]\ncoin-of-the-realm = false\ntreasures = ["Gold", "Silver"]\n', encoding="utf-8")
			settings, problems = load(path, defaults)
			self.assertEqual((frozenset(), ("Gold", "Silver"), []), (settings.on, settings.autoplay_treasures, problems), "the player's own win")

	def test_what_cant_be_used_is_said_and_left_off(self):
		on, problems = self.loaded("[autoplay]\ncoin-of-the-realm = true\ncoin-of-realm = true\nroyal-seal = \"yes\"\n[colors]\n")
		self.assertEqual(frozenset({"coin-of-the-realm"}), on, "the rest still counts")
		self.assertEqual([
			"FILE: there's no setting [colors], so it's left out.",
			"FILE: there's no autoplay setting 'coin-of-realm', so it's left out. There are: coin-of-the-realm, treasures.",
			"FILE: there's no autoplay setting 'royal-seal', so it's left out. There are: coin-of-the-realm, treasures.",
		], problems)
		on, problems = self.loaded("[autoplay]\ncoin-of-the-realm = 1\n")
		self.assertEqual((frozenset(), ["FILE: autoplay setting 'coin-of-the-realm' should be true or false, so it's left out."]), (on, problems))

	def test_the_treasures_enter_plays_are_a_list_of_names(self):
		with tempfile.TemporaryDirectory() as folder:
			path = Path(folder) / "dominion.toml"
			path.write_text('[autoplay]\ntreasures = ["Copper", "Gold"]\n', encoding="utf-8")
			settings, problems = load(path)
			self.assertEqual((("Copper", "Gold"), []), (settings.autoplay_treasures, problems), "in order")
			path.write_text('[autoplay]\ntreasures = "Gold"\n', encoding="utf-8")
			settings, problems = load(path, NOWHERE)
			self.assertEqual((None, 1), (settings.autoplay_treasures, len(problems)))

	def test_a_file_that_isnt_toml_turns_autoplay_off(self):
		on, problems = self.loaded("[autoplay\n")
		self.assertEqual(frozenset(), on)
		self.assertTrue(problems[0].startswith("Can't read FILE, so its settings are left out: "), problems)

	def test_it_is_in_the_client_folder(self):
		self.assertEqual(Path(dominion_client.__file__).resolve().parent.parent, client_folder())
