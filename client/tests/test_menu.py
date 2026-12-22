"""The menu of a server with several games: what's typed, read, and whole sessions against a fake hub."""

import threading
import time
import unittest

from dominion.client import Client, Quit
from dominion.menu import HELP, NEW_HELP, NEW_PARSER, describe_games, help_for, parse_new, read_choice
from dominion.messages import PROTOCOL_VERSION
from dominion.parsing import BadInput
from dominion.screen import Screen

from .fixtures import GAME_OVER, WELCOME, card_ask, offered, view
from .test_sessions import reply_to, session, while_typing


def game(id_, people, seats=2, bots=(), started=False, kingdom=("Smithy", "Village"), events=()):
	return {
		"id": id_, "kingdom": list(kingdom), "events": list(events), "people": list(people), "seats": seats,
		"bots": list(bots), "started": started, "cheats": False,
	}


WAITING = game(1, ["Ann"])
PLAYING = game(2, ["Ben"], seats=1, bots=["Bot"], started=True, kingdom=("Chapel", "Witch"), events=("Alms",))


QUESTION = {
	"type": "question", "id": 1, "player": 0, "prompt": "Trash a card", "coffers": 0,
	"ask": card_ask([offered(1, "Copper")]), "view": view([{"id": 1, "name": "Copper"}]),
}


def games(*listed):
	return {"type": "games", "games": list(listed)}


def seated_and_over(c):
	"""What a hub sends once the person is in a game: here, a game that ends at once."""
	c.send({"type": "seated", "name": "Max", "token": "1.T"}, {"type": "lobby", "players": ["Max", "Bot"], "waitingFor": 0}, WELCOME, GAME_OVER)


class NewGame(unittest.TestCase):
	def test_alone_it_is_against_the_balanced_bot(self):
		self.assertEqual({"players": 1, "bots": ["balanced"], "reroll": True}, parse_new([]))

	def test_a_number_first_is_how_many_people_play_with_no_bots_unless_named(self):
		self.assertEqual({"players": 2, "reroll": True}, parse_new(["2"]))
		self.assertEqual({"players": 3, "bots": ["big"], "reroll": True}, parse_new(["3", "-b", "big"]))

	def test_the_options_are_the_servers(self):
		words = "-c throne room smithy -b big big --seed 42 -s base intrigue -C --shelters -p --cheat".split()
		self.assertEqual({
			"cards": ["throne", "room", "smithy"], "bots": ["big", "big"], "seed": 42, "expansions": ["base", "intrigue"],
			"colonies": True, "shelters": True, "preview": True, "cheats": True, "players": 1, "reroll": False,
		}, parse_new(words))
		self.assertEqual({"colonies": False, "shelters": False, "bots": ["balanced"], "players": 1, "reroll": True}, parse_new(["-N", "--no-shelters"]))

	def test_an_exact_kingdom_is_not_dealt_again_and_setup_choices_are_sent_a_word_each(self):
		self.assertEqual(
			{"setup": ["Ferryman:Fortress", "Obelisk:ThroneRoom"], "exact": True, "cards": ["smithy"], "players": 1, "bots": ["balanced"], "reroll": False},
			parse_new(["-x", "-c", "smithy", "--setup", "Ferryman:Fortress", "Obelisk:ThroneRoom"]),
		)
		self.assertEqual({"setup": ["Bane:Moat"], "players": 1, "bots": ["balanced"], "reroll": True}, parse_new(["--setup", "Bane:Moat"]))

	def test_how_many_events_and_landmarks_is_a_number_or_a_range_sent_as_typed(self):
		self.assertEqual(
			{"events": "1", "landmarks": "0..2", "landscapes": "..2", "players": 2, "reroll": True},
			parse_new(["2", "--events", "1", "--landmarks", "0..2", "--landscapes", "..2"]),
		)
		self.assertEqual({"events": "1..", "cards": ["smithy"], "players": 1, "bots": ["balanced"], "reroll": True}, parse_new(["--events", "1..", "-c", "smithy"]))

	def test_who_has_to_allow_an_undo(self):
		self.assertEqual({"undo": "majority", "players": 3, "reroll": True}, parse_new(["3", "-u", "Majority"]))
		self.assertEqual({"undo": "unanimous", "players": 2, "reroll": True}, parse_new(["2", "--undo", "unanimous"]))

	def test_words_that_dont_make_settings_are_refused(self):
		for words in (["-c"], ["-c", "-b", "big"], ["-s"], ["--seed"], ["--seed", "x"], ["-e"], ["--bogus"], ["smithy"], ["7"], ["0"], ["2", "3"], ["-u"], ["-u", "most"], ["--events"], ["--events", "lots"], ["--landmarks", "1...2"], ["--landscapes", "-1"], ["--events", "-c", "smithy"]):
			with self.subTest(words=words), self.assertRaises(BadInput):
				parse_new(words)


class AskingForHelp(unittest.TestCase):
	def test_help_and_a_question_mark_give_the_menu_help(self):
		for text in ("help", " HELP ", "?"):
			with self.subTest(text=text):
				self.assertEqual(HELP, help_for(text))

	def test_new_with_h_or_help_gives_help_on_its_options(self):
		for text in ("new -h", "new 2 --help", "NEW -b big -h"):
			with self.subTest(text=text):
				self.assertEqual(NEW_HELP, help_for(text))
		self.assertNotEqual(HELP, NEW_HELP)

	def test_anything_else_asks_for_none(self):
		for text in ("new", "new 2 -b big", "join 1", "1", "-h", "join -h", "new 'unclosed"):
			with self.subTest(text=text):
				self.assertIsNone(help_for(text))

	def test_every_option_new_takes_is_explained(self):
		explained = "\n".join(NEW_HELP)
		for action in NEW_PARSER._actions:
			for flag in action.option_strings:
				with self.subTest(flag=flag):
					self.assertIn(flag, explained)


class Choosing(unittest.TestCase):
	def test_new_and_join(self):
		listed = [WAITING, PLAYING]
		self.assertEqual({"type": "createGame", "settings": {"players": 2, "reroll": True}}, read_choice("new 2", listed))
		self.assertEqual({"type": "createGame", "settings": {"players": 1, "bots": ["balanced"], "reroll": True}}, read_choice("NEW", listed))
		self.assertEqual({"type": "joinGame", "game": 1}, read_choice("join 1", listed))
		self.assertEqual({"type": "joinGame", "game": 1}, read_choice("1", listed))

	def test_a_game_not_there_or_started_or_anything_else_is_refused(self):
		for text in ("join 3", "join 2", "2", "join", "join 1 2", "play"):
			with self.subTest(text=text), self.assertRaises(BadInput):
				read_choice(text, [WAITING, PLAYING])

	def test_each_game_is_shown_with_its_people_bots_and_kingdom(self):
		lines = describe_games([WAITING, PLAYING])
		for id_, names in ((1, ["Ann", "Smithy", "Village"]), (2, ["Ben", "Bot", "Chapel", "Witch", "Alms"])):
			at = next(i for i, line in enumerate(lines) if f"{id_})" in line)
			shown = " ".join(lines[at:at + 2])
			for name in names:
				self.assertIn(name, shown)
		self.assertNotEqual(describe_games([WAITING]), describe_games([WAITING | {"started": True}]), "whether it has started")
		self.assertTrue(describe_games([]), "something, with no games")


class MenuSessions(unittest.TestCase):
	def hello(self, c):
		self.assertEqual({"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"}, c.receive())

	def menu_again(self, server, *listed):
		"""The client comes back for the menu, by name, on a connection of its own, which is given."""
		c = server.accept()
		self.hello(c)
		c.send(games(*listed))
		return c

	def test_creating_a_game_and_playing_it(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games())
			c.receive()
			seated_and_over(c)
			self.menu_again(server)

		status, shown, received = session(script, ["new -b big", "quit"])
		self.assertEqual(0, status)
		self.assertEqual({"type": "createGame", "settings": {"bots": ["big"], "players": 1, "reroll": True}}, received[1])
		self.assertIn("1.T", shown, "the token to come back with")

	def test_what_cant_be_chosen_is_caught_and_a_refused_choice_is_chosen_again(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games(WAITING, PLAYING))
			c.receive()  # join 1: refused, and the games again, now without it
			c.send({"type": "error", "reason": "Max is taken"}, games(PLAYING))
			c.receive()
			seated_and_over(c)
			self.menu_again(server)

		typed = ["join 2", "join 5", "frob", "new -c", "1", "new", "quit"]
		reads = []
		status, shown, received = session(script, typed, reads=reads)
		self.assertEqual(0, status)
		self.assertEqual([
			{"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"},
			{"type": "joinGame", "game": 1},
			{"type": "createGame", "settings": {"players": 1, "bots": ["balanced"], "reroll": True}},
			{"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"},
		], received)
		for i in range(4):
			self.assertTrue(reply_to(reads, shown, i), f"told why not: {typed[i]}")
		self.assertIn("Max is taken", shown)
		self.assertEqual(len(typed), len(reads), "asked again after the refusal, and not after the last choice")

	def test_lists_that_come_while_a_choice_is_on_its_way_arent_a_menu(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games(WAITING))
			c.receive()
			# Sent before the server read the choice: the client waits for its answer.
			c.send(games(WAITING | {"people": ["Ann", "Cy"]}), games())
			seated_and_over(c)
			self.menu_again(server)

		reads = []
		status, _, received = session(script, ["1", "quit"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual({"type": "joinGame", "game": 1}, received[1])
		self.assertEqual(2, len(reads), "not asked again")

	def test_games_that_change_while_typing_are_told_of_and_enter_shows_them(self):
		typing = threading.Event()

		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games())
			typing.wait(5)
			c.send(games(WAITING))
			c.receive()
			seated_and_over(c)
			self.menu_again(server)

		def slowly():
			typing.set()
			time.sleep(0.5)  # while the list comes
			return ""

		reads = []
		status, shown, received = session(script, [slowly, "join 1", "quit"], reads=reads)
		self.assertEqual(0, status)
		self.assertTrue(while_typing(reads[0], shown).strip(), "told as they typed")
		self.assertNotIn("Ann", shown[:reads[0].typed_at])
		self.assertIn("Ann", "\n".join(reply_to(reads, shown, 0)), "the games as they are now")
		self.assertEqual({"type": "joinGame", "game": 1}, received[1])

	def test_quitting_at_the_menu(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games(WAITING))
			self.assertEqual("", c.file.readline(), "nothing more: the connection closes")

		status, _, received = session(script, ["quit"])
		self.assertEqual(0, status)
		self.assertEqual(1, len(received))

	def lobby(self, **more):
		setup = {"kingdom": ["Moat"], "extraPiles": {}, "colonies": False, "shelters": False, "seed": 1}
		return {"type": "lobby", "players": ["Max"], "waitingFor": 1, "setup": setup, "creator": "Max"} | more

	def test_leaving_the_lobby_goes_back_to_the_menu(self):
		for typed in ("q", KeyboardInterrupt()):
			with self.subTest(typed=typed):
				def script(server):
					c = server.accept()
					self.hello(c)
					c.send(games())
					c.receive()
					c.send({"type": "seated", "name": "Max", "token": "1.T"}, self.lobby())
					self.menu_again(server)

				reads = []
				status, shown, received = session(script, ["new 2", typed, "quit"], reads=reads)
				self.assertEqual(0, status)
				self.assertEqual(3, len(reads), "the menu's prompt again")
				self.assertNotIn("1.T", shown, "no way back to a game that hadn't started")

	def test_a_game_left_is_gone_back_to_from_the_menu(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games())
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "2.T"}, WELCOME, QUESTION)
			c = self.menu_again(server, PLAYING)
			self.assertEqual({"type": "hello", "protocol": PROTOCOL_VERSION, "token": "2.T"}, c.receive())
			seated_and_over(c)
			self.menu_again(server)

		status, shown, _ = session(script, ["new 2", "quit", "join 2", "quit"])
		self.assertEqual(0, status)

	def test_a_game_gone_since_it_was_left_leaves_the_person_at_the_menu(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games())
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "2.T"}, WELCOME, QUESTION)
			c = self.menu_again(server, PLAYING)
			c.receive()
			c.send({"type": "error", "reason": "No game here has that token", "tokenRefused": True}, games(PLAYING))
			self.assertEqual("", c.file.readline(), "the second go isn't sent: it's no longer theirs")

		reads = []
		status, _, _ = session(script, ["new 2", "quit", "2", "2", "quit"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual(5, len(reads))

	def test_a_token_whose_game_is_gone_leads_to_the_menu(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "error", "reason": "No game here has that token", "tokenRefused": True})
			c.close()
			self.menu_again(server)

		hello = {"type": "hello", "protocol": PROTOCOL_VERSION, "token": "1.T"}
		status, _, received = session(script, ["quit"], hello=hello, name="Max")
		self.assertEqual(0, status)
		self.assertEqual("Max", received[-1]["name"])

	def test_the_menu_comes_back_after_a_dropped_connection(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send(games())
			c.close()
			self.menu_again(server)

		def once_dropped():
			time.sleep(0.5)
			return "new 2"

		status, _, received = session(script, [once_dropped, "quit"])
		self.assertEqual(0, status)
		self.assertEqual(2, len([message for message in received if message["type"] == "hello"]))

	def test_the_kingdoms_cards_are_in_their_colors(self):
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: "quit")
		with self.assertRaises(Quit):
			client.games = [PLAYING]  # as keep_reading does
			client.handle(games(PLAYING))
		painted = "".join(shown)
		for name in ("Chapel", "Witch", "Alms"):
			self.assertIn(client.screen.paint_thing(name), painted)
			self.assertNotEqual(name, client.screen.paint_thing(name))
