"""Whole sessions, against a fake server on a real socket."""

import _thread
import json
import queue
import re
import socket
import threading
import time
import unittest
from dataclasses import dataclass

from dominion.client import Client, costs_a_villager
from dominion.connection import Connection, ConnectionLost
from dominion.main import parse_address, run
from dominion.messages import DEFAULT_PORT, PROTOCOL_VERSION, OptionKey, PlayerView, ask_from_json
from dominion.screen import CardBook, Screen
from dominion.supply import supply_slots

from .fixtures import CARDS, GAME_OVER, WELCOME, card_ask, cheated, chose, offered, phase_started, played, shuffled, trashed, turn_started, view


class FakeServer:
	"""A server on this machine that plays a script, one connection after another, in a thread of its own."""

	def __init__(self, script):
		self.listener = socket.create_server(("127.0.0.1", 0))
		self.port = self.listener.getsockname()[1]
		self.received = []
		self.connections = []
		self.failure = None
		self.thread = threading.Thread(target=self._run, args=(script,), daemon=True)
		self.thread.start()

	def _run(self, script):
		try:
			script(self)
		except BaseException as e:  # reported by finish(), in the test's thread
			self.failure = e
		finally:
			# Closed whatever happened, so a script that fails doesn't leave the client waiting.
			self.listener.close()
			for connection in self.connections:
				connection.close()

	def accept(self):
		self.listener.settimeout(10)
		sock, _ = self.listener.accept()
		sock.settimeout(10)
		connection = FakeConnection(sock, self.received)
		self.connections.append(connection)
		return connection

	def connect(self):
		return Connection("127.0.0.1", self.port)

	def finish(self):
		self.thread.join(10)
		if self.failure:
			raise self.failure


class FakeConnection:
	def __init__(self, sock, received):
		self.sock = sock
		self.file = sock.makefile("rw", encoding="utf-8", newline="\n")
		self.received = received

	def send(self, *messages):
		for message in messages:
			self.file.write(json.dumps(message) + "\n")
		self.file.flush()

	def receive(self):
		message = json.loads(self.file.readline())
		self.received.append(message)
		return message

	def close(self):
		for thing in (self.file, self.sock):
			try:
				thing.close()
			except OSError:
				pass


@dataclass
class Read:
	"""
	One line read from the person, as session saw it: whether the client was paused then, how much
	had been shown before it was asked for, and how much when it was typed (later, for a line typed
	slowly, if the client showed something meanwhile).
	"""
	paused: bool
	shown_before: int
	typed_at: int = 0


def while_typing(read: Read, shown: str) -> str:
	"""What was shown while the person was typing the line read: what the client said without waiting for it."""
	return shown[read.shown_before:read.typed_at]


def reply_to(reads: list[Read], shown: str, i: int) -> list[str]:
	"""The lines shown after the i-th line read, but the prompt for the next ("> "): what the client said back to it."""
	return [line for line in shown_after(reads, shown, i).splitlines() if line.strip(" >")]


def lines_with(shown: str, *words: str) -> list[str]:
	"""The lines shown that have all of words in them, any case: to check what's on a line, not how it's put."""
	return [line for line in shown.splitlines() if all(word.lower() in line.lower() for word in words)]


def card_entry(lines: list[str], name: str) -> tuple[str, bool]:
	"""
	A card's rows in the 'cards' table (its name and cost, its types, its text wrapped below), as one text; and
	whether they're the table's last.
	"""
	start = next(i for i, line in enumerate(lines) if line.strip().startswith(name))
	end = start + 1
	# The rows go on while the name column is blank, but for the types' (after the name's, and after types ending in a hyphen).
	while end < len(lines) and (end == start + 1 or not lines[end][:3].strip() or lines[end - 1].strip().split("  ")[0].endswith("-")):
		end += 1
	return "\n".join(lines[start:end]), end == len(lines)


def shown_after(reads: list[Read], shown: str, i: int) -> str:
	"""What was shown after the i-th line read, up to the next one: what the client did with it."""
	end = reads[i + 1].shown_before if i + 1 < len(reads) else len(shown)
	return shown[reads[i].shown_before:end]


def session(script, typed, hello=None, can_come_back=True, reads: list[Read] | None = None, name: str | None = None):
	"""
	Runs the client against script, with typed as what's typed. Gives the exit status, what was
	shown, and what the server received. KeyboardInterrupt() in typed is Ctrl+C at that prompt:
	it's raised, as input() raises it. A function in typed is called for the line, for one typed
	slowly. reads, if given, gets a Read for each line read, Ctrl+C included, in order: so a test
	can check what the client did with each, rather than how it words it.
	"""
	server = FakeServer(script)
	shown = []
	lines = iter(typed)

	def read_line() -> str | None:
		read = Read(client.pausing, len("".join(shown)))
		if reads is not None:
			reads.append(read)
		line = next(lines, None)
		if callable(line):
			line = line()
		read.typed_at = len("".join(shown))
		if isinstance(line, BaseException):
			raise line
		return line

	client = Client(Screen(write=shown.append, width=120), read_line, can_come_back=can_come_back)
	client.name = name
	status = run(client, server.connect, hello or {"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"}, retry_seconds=5, wait=lambda _: None)
	server.finish()
	return status, "".join(shown), server.received


class Waiting(unittest.TestCase):
	def test_ctrl_c_works_while_waiting_for_the_server(self):
		# A server that accepts and then says nothing, as while another player decides.
		with socket.create_server(("127.0.0.1", 0)) as listener:
			connection = Connection("127.0.0.1", listener.getsockname()[1])
			try:
				# interrupt_main is what Ctrl+C does: it asks the main thread to raise KeyboardInterrupt.
				threading.Timer(0.2, _thread.interrupt_main).start()
				with self.assertRaises(KeyboardInterrupt):
					connection.receive()
			finally:
				connection.close()

	def test_lines_that_come_in_pieces_or_together_are_split(self):
		with socket.create_server(("127.0.0.1", 0)) as listener:
			connection = Connection("127.0.0.1", listener.getsockname()[1])
			server, _ = listener.accept()
			with server:
				server.sendall(b'{"type": "a"}\n{"type"')
				self.assertEqual({"type": "a"}, connection.receive())
				server.sendall(b': "b"}\n')
				self.assertEqual({"type": "b"}, connection.receive())
			connection.close()


def dealt(seed: int, *kingdom: str) -> dict:
	"""The kingdom a lobby shows, as dealt from seed."""
	return {"kingdom": list(kingdom), "extraPiles": {}, "colonies": False, "shelters": False, "events": [], "landmarks": [], "seed": seed}


class ChoosingTheKingdom(unittest.TestCase):
	def hello(self, c):
		self.assertEqual({"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"}, c.receive())

	def test_the_creator_is_shown_the_kingdom_at_once_and_deals_another_or_settles_on_it(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send({"type": "seated", "name": "Max", "token": "T1"})
			c.send({"type": "lobby", "players": ["Max"], "waitingFor": 2, "setup": dealt(1, "Moat"), "creator": "Max"})
			self.assertEqual({"type": "reroll"}, c.receive())
			# Someone joined before the server had their answer: they aren't asked about that kingdom again.
			c.send({"type": "lobby", "players": ["Max", "Ann"], "waitingFor": 1, "setup": dealt(1, "Moat"), "creator": "Max"})
			c.send({"type": "lobby", "players": ["Max", "Ann"], "waitingFor": 1, "setup": dealt(2, "Cellar"), "creator": "Max"})
			self.assertEqual({"type": "start"}, c.receive())
			c.send({"type": "lobby", "players": ["Max", "Ann"], "waitingFor": 1, "setup": dealt(2, "Cellar"), "creator": "Max", "settled": True})
			c.send(WELCOME, GAME_OVER)
			c.close()

		status, shown, _ = session(script, ["yes", "r", ""])
		self.assertEqual(0, status)
		self.assertEqual(1, len(lines_with(shown, "Moat")), "a kingdom is shown when it's new, not every time someone joins")
		self.assertEqual(1, len(lines_with(shown, "Cellar")))
		self.assertEqual(2, len(lines_with(shown, "play this kingdom")) - 1, "asked again after \"yes\", which isn't an answer, and after another was dealt")

	def test_the_others_see_the_kingdom_and_wait_for_the_creator_without_being_asked(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send({"type": "seated", "name": "Max", "token": "T1"})
			c.send({"type": "lobby", "players": ["Ann", "Max"], "waitingFor": 0, "setup": dealt(1, "Moat"), "creator": "Ann"})
			c.send(WELCOME, GAME_OVER)
			c.close()

		status, shown, received = session(script, [])
		self.assertEqual(0, status)
		self.assertEqual(1, len(lines_with(shown, "Moat")))
		self.assertTrue(lines_with(shown, "Ann", "kingdom"), "told who they wait for")
		self.assertEqual(["hello"], [message["type"] for message in received], "nothing sent but the hello")

	def test_quitting_at_the_kingdom_leaves(self):
		def script(server):
			c = server.accept()
			self.hello(c)
			c.send({"type": "seated", "name": "Max", "token": "T1"})
			c.send({"type": "lobby", "players": ["Max"], "waitingFor": 0, "setup": dealt(1, "Moat"), "creator": "Max"})

		status, _, received = session(script, ["q"])
		self.assertEqual(["hello"], [message["type"] for message in received])


class Sessions(unittest.TestCase):
	def test_a_game_from_hello_to_the_result(self):
		hand = [{"id": 1, "name": "Copper"}, {"id": 2, "name": "Copper"}, {"id": 3, "name": "Estate"}]
		trash = {
			"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 1,
			"ask": card_ask([offered(1, "Copper"), offered(2, "Copper"), offered(3, "Estate")]), "view": view(hand, coffers=1),
		}
		chancellor = {
			"type": "question", "id": 2, "player": 0, "prompt": "Put your deck into your discard pile?", "coffers": 0,
			"ask": {"type": "option", "options": ["Yes", "No"]}, "view": view(hand),
		}

		def script(server):
			c = server.accept()
			self.assertEqual({"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"}, c.receive())
			c.send({"type": "seated", "name": "Max", "token": "T1"}, {"type": "lobby", "players": ["Max", "Bot"], "waitingFor": 0}, WELCOME)
			# Told twice that the game waits for Ann, while she decides two things: said once.
			c.send({"type": "waiting", "player": 1}, {"type": "events", "events": [chose(["+2 Cards"], player=1)]}, {"type": "waiting", "player": 1})
			# The phase starting has no line of its own: it's an event, and nothing is shown for it.
			c.send({"type": "events", "events": [turn_started(1), played("Copper"), played("Copper"), phase_started("buy")]})
			c.send(trash)
			c.receive()  # coffers 1
			c.send(trash | {"id": 3})
			c.receive()  # a reply the server turns down
			c.send({"type": "rejected", "question": 3, "reason": "Not those"})
			c.receive()
			c.send(chancellor)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		typed = ["status", "coffers", "x", "copper estate", "1", "maybe", "n"]
		reads = []
		status, shown, received = session(script, typed, reads=reads)
		self.assertEqual(0, status)
		self.assertEqual([
			{"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"},
			{"type": "spendCoffers", "question": 1, "count": 1},
			{"type": "cards", "question": 3, "cards": [1, 3]},
			{"type": "cards", "question": 3, "cards": [1]},
			{"type": "option", "question": 2, "index": 1},
		], received)
		# "x" and "maybe" fit no option: nothing was sent for them (above), and the person was told something.
		self.assertTrue(reply_to(reads, shown, 2))
		self.assertTrue(reply_to(reads, shown, 5))
		before = shown[:reads[0].shown_before]
		self.assertIn("T1", before, "the token to come back with")
		for name in ["Ann", "Smithy", "Throne Room", "Familiar", "$3P", "Bane", "Platinum", "Colony"]:
			self.assertIn(name, before, "the welcome: the players and the kingdom")
		# Told twice that the game waits for Ann, while she decides: said once, before her events.
		lines = shown.splitlines()
		chose_at = next(i for i, line in enumerate(lines) if "+2 Cards" in line)
		turn_at = next(i for i, line in enumerate(lines) if "Turn 1" in line)
		self.assertEqual(1, "\n".join(lines[chose_at:turn_at]).count("Ann"), "not said again")
		self.assertIn("Ann", lines[chose_at - 1], "said just before")
		plays = lines_with(shown, "Copper", "play")
		self.assertEqual(1, len(plays), "the same event twice in a row is one line")
		self.assertIn("2", plays[0])
		self.assertTrue(lines_with(before, "Coffers", "1"), "the Coffers on the status line")
		self.assertTrue(lines_with(before, "1) Copper x2"), "the hand, each card to choose numbered")
		self.assertTrue(lines_with(before, "2) Estate"), "the hand, each card to choose numbered")
		self.assertIn("Trash up to 2 cards", before)
		self.assertIn(Screen().grouped(["Copper"] * 7 + ["Estate"] * 3), shown_after(reads, shown, 0), "status: the cards you have")
		self.assertIn("Not those", shown_after(reads, shown, 3), "why the server turned it down")
		self.assertIn("You win!", shown_after(reads, shown, 6))

	def test_after_a_dropped_connection_it_comes_back_and_shows_nothing_twice(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 0,
					"ask": card_ask([offered(1, "Copper"), offered(3, "Estate")]), "view": view()}
		events = [turn_started(1), shuffled()]

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, {"type": "events", "events": events}, question)
			c.receive()  # the answer, which is lost with the connection
			c.close()
			c = server.accept()
			self.assertEqual({"type": "hello", "protocol": PROTOCOL_VERSION, "token": "T1"}, c.receive())
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, {"type": "events", "events": events}, question)
			c.receive()
			c.send({"type": "events", "events": [trashed("Estate")]}, GAME_OVER)
			c.close()

		status, shown, received = session(script, ["estate", "estate"])
		self.assertEqual(0, status)
		self.assertEqual(1, len(lines_with(shown, "Turn 1")), "the replay's events, already shown, aren't shown again")
		self.assertEqual(1, len(lines_with(shown, "shuffle")))
		self.assertEqual(1, shown.count("Throne Room"), "nor the welcome, with the kingdom")
		self.assertTrue(lines_with(shown, "trash", "Estate"), "what happened since is shown")
		self.assertEqual({"type": "cards", "question": 1, "cards": [3]}, received[-1])

	def test_a_refused_hello_ends_it(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "error", "reason": "Max is taken"})
			c.close()

		status, shown, _ = session(script, [])
		self.assertEqual(1, status)
		self.assertIn("Max is taken", shown, "why")

	def test_villager_spends_villagers_instead_of_answering_and_alone_one(self):
		ask = card_ask([offered(1, "Smithy")], low=0, high=1, purpose="PLAY") | {"step": "actionPhase"}
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Play an Action card", "coffers": 0, "villagers": 3,
					"ask": ask, "view": view(villagers=3)}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()  # villagers 2
			c.send(question | {"villagers": 1, "view": view(villagers=1, actions=3)})
			c.receive()  # villager: 1
			c.send(question | {"villagers": 0, "view": view(villagers=0, actions=4)})
			c.receive()  # the answer
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["villager 4", "villagers 2", "villager", "villager", "1"], reads=reads)
		self.assertEqual([
			{"type": "spendVillagers", "question": 1, "count": 2},
			{"type": "spendVillagers", "question": 1, "count": 1},
			{"type": "cards", "question": 1, "cards": [1]},
		], received[1:])
		self.assertTrue(lines_with(shown[:reads[0].shown_before], "Villagers 3"), "the Villagers on the status line")
		self.assertTrue(reply_to(reads, shown, 0), "too many: told, not sent")
		self.assertTrue(reply_to(reads, shown, 3), "none left: told, not sent")

	def test_villager_isnt_sent_outside_your_action_phase(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash a card", "coffers": 0, "villagers": 0,
					"ask": card_ask([offered(1, "Estate")], low=0, high=1), "view": view(villagers=2)}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()  # the answer
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["villager", "1"], reads=reads)
		self.assertEqual([{"type": "cards", "question": 1, "cards": [1]}], received[1:])
		self.assertTrue(reply_to(reads, shown, 0), "told why, not sent")

	def test_debt_pays_off_debt_instead_of_answering_and_alone_all_it_can(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash a card", "coffers": 0, "debt": 3,
					"ask": card_ask([offered(1, "Estate")], low=0, high=1), "view": view(debt=5)}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()  # debt 2
			c.send(question | {"debt": 1, "view": view(debt=3)})
			c.receive()  # debt: the 1 it can
			c.send(question | {"debt": 0, "view": view(debt=2)})
			c.receive()  # the answer
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["debt 4", "debt 2", "debt", "debt", "1"], reads=reads)
		self.assertEqual([
			{"type": "payOffDebt", "question": 1, "count": 2},
			{"type": "payOffDebt", "question": 1, "count": 1},
			{"type": "cards", "question": 1, "cards": [1]},
		], received[1:])
		self.assertTrue(lines_with(shown[:reads[0].shown_before], "Debt 5"), "the Debt on the status line")
		self.assertTrue(reply_to(reads, shown, 0), "too much: told, not sent")
		self.assertTrue(reply_to(reads, shown, 3), "none payable now: told, not sent")

	def test_enter_plays_all_treasures_in_the_buy_phase_but_no_lone_crown_in_the_action_phase(self):
		action_phase = {"type": "question", "id": 1, "player": 0, "prompt": "Play an Action", "coffers": 0,
						"ask": card_ask([offered(1, "Crown")], low=0, high=1, purpose="PLAY"), "view": view()}
		buy_view = view()
		buy_view["turn"]["phase"] = "BUY"
		buy_phase = {"type": "question", "id": 2, "player": 0, "prompt": "Play Treasures", "coffers": 0,
					 "ask": card_ask([offered(2, "Gold"), offered(1, "Crown")], low=0, high=2, purpose="PLAY"), "view": buy_view}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, action_phase)
			c.receive()
			c.send(buy_phase)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		_, _, received = session(script, ["", ""])
		self.assertEqual([
			{"type": "cards", "question": 1, "cards": []},
			{"type": "cards", "question": 2, "cards": [2, 1]},
		], received[1:])

	def test_cards_from_two_zones_are_listed_by_zone(self):
		discarded = dict(offered(1, "Estate"), zone={"kind": "DISCARD", "name": "discard pile", "owner": 0})
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash a card", "coffers": 0,
					"ask": card_ask([discarded, offered(2, "Estate")], low=0, high=1), "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["estate", "1"], reads=reads)
		listed = shown[:reads[0].shown_before]
		# A column for each zone, the hand first, each Estate numbered in its own.
		self.assertTrue(lines_with(listed, "HAND", "DISCARD PILE"))
		self.assertTrue(lines_with(listed, "1) Estate", "2) Estate"))
		# "estate" could be either: nothing is sent for it, and the person is told both.
		self.assertEqual(2, len(received), "the hello and one answer")
		self.assertTrue(lines_with(shown_after(reads, shown, 0), "discard pile", "hand"))
		self.assertEqual({"type": "cards", "question": 1, "cards": [2]}, received[-1])

	def test_in_the_action_phase_the_hand_and_in_play_are_columns_and_only_what_can_be_played_is_numbered(self):
		hand = [{"id": 1, "name": "Village"}, {"id": 2, "name": "Smithy"}, {"id": 3, "name": "Copper"}, {"id": 4, "name": "Copper"}, {"id": 5, "name": "Estate"}]
		table = view(hand)
		table["players"][0]["inPlay"] = [{"id": 9, "name": "Militia"}]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Play an Action", "coffers": 0,
					"ask": card_ask([offered(1, "Village"), offered(2, "Smithy")], low=0, high=1, purpose="PLAY"), "view": table}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["2"], reads=reads)
		listed = shown[:reads[0].shown_before]
		self.assertTrue(lines_with(listed, "HAND", "IN PLAY"))
		self.assertTrue(lines_with(listed, "Smithy", "Militia"), "side by side")
		numbered = [line for line in listed.splitlines() if re.match(r"\s*\d+\)", line)]
		self.assertEqual(2, len(numbered), listed)
		self.assertFalse(lines_with(listed, ") Copper"), "Copper can't be played: no number")
		self.assertTrue(lines_with(listed, "Copper x2"))
		self.assertEqual({"type": "cards", "question": 1, "cards": [1]}, received[-1], "2 is the Village, after the dearer Smithy")

	def test_on_someone_elses_turn_your_hand_is_shown_without_their_cards_in_play(self):
		table = view([{"id": 1, "name": "Copper"}, {"id": 2, "name": "Estate"}])
		table["turn"]["player"] = 1
		table["players"][1]["inPlay"] = [{"id": 9, "name": "Gold"}]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Discard a card", "coffers": 0,
					"ask": card_ask([offered(1, "Copper"), offered(2, "Estate")], low=1, high=1, purpose="DISCARD"), "view": table}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["estate"], reads=reads)
		listed = shown[:reads[0].shown_before]
		self.assertTrue(lines_with(listed, "HAND"))
		self.assertFalse(lines_with(listed, "IN PLAY"))
		self.assertFalse(lines_with(listed, "Gold"))
		self.assertEqual({"type": "cards", "question": 1, "cards": [2]}, received[-1])

	def test_cards_tells_what_the_card_on_top_of_a_numbered_pile_does_and_its_name_picks_the_pile(self):
		supply = [
			{"name": "Silver", "top": {"id": 1, "name": "Silver"}, "size": 40, "notes": []},
			{"name": "Ruins", "top": {"id": 2, "name": "Survivors"}, "size": 10, "notes": []},
		]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Gain a card", "coffers": 0,
					"ask": card_ask([offered(1, "Silver", "SUPPLY"), offered(2, "Survivors", "SUPPLY")], low=1, high=1, purpose="GAIN"),
					"view": dict(view(), supply=supply)}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["cards 11", "survivors"], reads=reads)
		told = "".join(shown[reads[0].shown_before:reads[1].shown_before])
		self.assertIn("Survivors", told, "the card on top")
		self.assertIn("top 2 cards", told, "what it does")
		self.assertNotIn("Ten of each", told, "not the pile's text")
		self.assertEqual({"type": "cards", "question": 1, "cards": [2]}, received[-1])

	def test_a_supply_question_shows_every_pile_numbered_the_same_all_game_and_refuses_one_it_cant_take(self):
		supply = [
			{"name": name, "top": {"id": 50 + i, "name": name}, "size": 10, "notes": []}
			for i, name in enumerate(["Smithy", "Gold", "Silver", "Copper"])
		]
		table = dict(view(), supply=supply)
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Gain a card costing up to $4", "coffers": 0,
					"ask": card_ask([offered(50, "Smithy", "SUPPLY"), offered(52, "Silver", "SUPPLY")], low=1, high=1, purpose="GAIN"), "view": table}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(dict(question, id=2))
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["3", "gold", "2", "11"], reads=reads)
		listed = shown[:reads[0].shown_before]
		for number, name in [(2, "Silver"), (11, "Smithy")]:
			self.assertTrue(lines_with(listed, f"{number}) {name}"), (name, listed))
		# Every pile is shown, but one that can't be gained has no number, and its number is skipped.
		self.assertTrue(lines_with(listed, "Gold"))
		self.assertFalse(lines_with(listed, ") Gold"))
		self.assertFalse(lines_with(listed, "3)"))
		self.assertTrue(reply_to(reads, shown, 0), "Gold can't be gained: told, not sent")
		self.assertTrue(reply_to(reads, shown, 1), "nor by name")
		self.assertEqual([
			{"type": "cards", "question": 1, "cards": [52]},
			{"type": "cards", "question": 2, "cards": [50]},
		], received[1:])
		self.assertFalse(lines_with(listed, "HAND"), "only the Supply")

	def test_cards_from_several_piles_outside_the_supply_are_one_column_named_for_what_they_are(self):
		def spirit(id_, name):
			return dict(offered(id_, name), zone={"kind": "PILE", "name": f"{name} pile"})

		question = {"type": "question", "id": 1, "player": 0, "prompt": "Gain a Spirit", "coffers": 0,
					"ask": card_ask([spirit(1, "Will-o'-Wisp"), spirit(2, "Imp")], low=1, high=1, purpose="GAIN"), "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["imp"], reads=reads)
		listed = shown[:reads[0].shown_before]
		self.assertTrue(lines_with(listed, "SPIRITS"))
		self.assertFalse(lines_with(listed, "IMP PILE"), "no column for each pile")
		self.assertTrue(lines_with(listed, ") Imp"))
		self.assertTrue(lines_with(listed, ") Will-o'-Wisp"))
		self.assertEqual({"type": "cards", "question": 1, "cards": [2]}, received[-1])

	def test_zones_shows_each_zone_as_a_column(self):
		table = view([{"id": 1, "name": "Copper"}])
		table["players"][0]["zones"] = [{"zone": {"kind": "MAT", "name": "Island mat", "owner": 0}, "count": 1, "cards": [{"id": 7, "name": "Estate"}]}]
		table["players"][1]["zones"] = [{"zone": {"kind": "MAT", "name": "Native Village mat", "owner": 1, "faceDown": True}, "count": 2, "faceDown": True}]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash a card", "coffers": 0,
					"ask": card_ask([offered(1, "Copper")], low=0, high=1), "view": table}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, _ = session(script, ["zones", ""], reads=reads)
		zones = shown_after(reads, shown, 0)
		self.assertTrue(lines_with(zones, "HAND", "ISLAND MAT", "BOT'S NATIVE VILLAGE MAT"), zones)
		self.assertTrue(lines_with(zones, "Copper", "Estate", "2"), "under each its cards, or how many")

	def test_cards_starts_each_card_at_the_left_edge(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		client.cards_command(["smithy", "gold"], {})
		lines = "".join(shown).splitlines()
		self.assertTrue(any(line.startswith("Smithy") for line in lines), lines)
		self.assertTrue(any(line.startswith("Gold") for line in lines), lines)

	def test_a_zone_set_aside_by_a_card_is_titled_with_the_card_in_its_color(self):
		shown = []
		client = Client(Screen(write=shown.append, colors=True), lambda: None)
		client.screen.book = CardBook(CARDS + ["Crypt"])
		table = view()
		table["players"][0]["zones"] = [{"zone": {"kind": "SET_ASIDE", "name": "set aside with Crypt", "owner": 0, "faceDown": True}, "count": 1, "cards": [{"id": 7, "name": "Gold"}]}]
		table["players"][1]["zones"] = [{"zone": {"kind": "SET_ASIDE", "name": "set aside with Crypt", "owner": 1, "faceDown": True}, "count": 2, "faceDown": True}]
		client.show_zones(PlayerView.from_json(table), 0)
		text = "".join(shown)
		crypt = client.screen.paint("Crypt")
		self.assertIn(f"SET ASIDE ({crypt})", text)
		self.assertIn(f"BOT'S SET ASIDE ({crypt})", text)
		self.assertNotIn("WITH", text)

	def test_cards_set_aside_face_up_are_listed_under_a_question_by_what_set_them_aside(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS + ["Ghost", "Blessed Village", "Joust", "Province", "Blockade"])
		table = view()
		table["players"][0]["zones"] = [
			{"zone": {"kind": "SET_ASIDE", "name": "set aside with Ghost", "owner": 0}, "count": 1, "cards": [{"id": 7, "name": "Blessed Village"}]},
			{"zone": {"kind": "SET_ASIDE", "name": "set aside with Joust", "owner": 0}, "count": 1, "cards": [{"id": 8, "name": "Province"}]},
		]
		table["players"][1]["zones"] = [{"zone": {"kind": "SET_ASIDE", "name": "set aside with Blockade", "owner": 1}, "count": 1, "cards": [{"id": 9, "name": "Silver"}]}]
		client.show_other_zones(PlayerView.from_json(table), 0, ())
		text = "".join(shown)
		self.assertTrue(lines_with(text, "Ghost", "Blessed Village"), text)
		self.assertTrue(lines_with(text, "Joust", "Province"), "a line for each card that set cards aside")
		self.assertFalse(lines_with(text, "Ghost", "Province"), text)
		self.assertTrue(lines_with(text, "Bot", "Blockade", "Silver"), "another player's, with whose")

	def test_info_says_what_the_cards_shown_do_and_details_says_it_with_every_question(self):
		hand = [{"id": 1, "name": "Copper"}, {"id": 2, "name": "Copper"}, {"id": 3, "name": "Smithy"}, {"id": 4, "name": "Estate"}]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 0,
					"ask": {"type": "cards", "purpose": "TRASH", "min": 0, "max": 2, "optional": False,
							"options": [offered(1, "Copper"), offered(2, "Copper"), offered(3, "Smithy")]}, "view": view(hand)}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			for id_ in (2, 3):
				c.receive()
				c.send(dict(question, id=id_))
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["info", "1", "details", "", ""], reads=reads)
		self.assertNotIn("+3 Cards", shown[:reads[0].shown_before])
		info = shown_after(reads, shown, 0)
		self.assertTrue(lines_with(info, "+3 Cards"), "Smithy's short text")
		self.assertTrue(lines_with(info, "Smithy", "Estate"), "side by side, the Estate too, which can't be chosen")
		self.assertEqual({"type": "cards", "question": 1, "cards": [3]}, received[1], "info answers nothing: 1 is the Smithy, listed first")
		detailed = shown_after(reads, shown, 2).splitlines()
		smithy = next(i for i, line in enumerate(detailed) if "1) Smithy" in line)
		self.assertIn("+3 Cards", detailed[smithy + 1], "details: the short text under the card, in its column")
		self.assertEqual(1, sum("+3 Cards" in line for line in detailed), "and not again below the columns")
		self.assertTrue(lines_with(shown_after(reads, shown, 3), "+3 Cards"), "and with the next question")

	def test_cards_says_what_the_cards_given_by_number_or_name_do_alone_the_numbered_ones_and_with_all_every_one(self):
		hand = [{"id": 1, "name": "Copper"}, {"id": 3, "name": "Smithy"}, {"id": 4, "name": "Estate"}]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash a card", "coffers": 0,
					"ask": {"type": "cards", "purpose": "TRASH", "min": 1, "max": 1, "optional": False,
							"options": [offered(1, "Copper"), offered(3, "Smithy")]}, "view": view(hand)}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["cards 1 throne room", "card 7", "card", "cards all", "2"], reads=reads)
		table = shown_after(reads, shown, 0)
		self.assertTrue(lines_with(table, "Smithy", "+3 Cards"), "1 is the Smithy, listed first")
		self.assertTrue(lines_with(table, "Throne Room", "twice"), "a name of two words, typed with its space")
		self.assertFalse(lines_with(table, "Copper", "Treasure"), "only the cards given")
		self.assertNotIn("Smithy", shown_after(reads, shown, 1), "no card has that number: said, and nothing shown")
		numbered = shown_after(reads, shown, 2).split("HAND")[0]  # before the question is shown again
		self.assertTrue(lines_with(numbered, "Smithy") and lines_with(numbered, "Copper"), "none given: the numbered cards ('card', as 'cards')")
		self.assertFalse(lines_with(numbered, "Estate") or lines_with(numbered, "Familiar"), "only those")
		every = shown_after(reads, shown, 3)
		self.assertTrue(lines_with(every, "Familiar") and lines_with(every, "Gold"), "'all': every card in the game")
		self.assertEqual({"type": "cards", "question": 1, "cards": [1]}, received[1], "cards answers nothing: 2 is the Copper")

	def test_info_where_there_are_no_cards_says_so(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "How many?", "coffers": 0,
					"ask": {"type": "amount", "least": 0, "most": 3}, "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["info", "2"], reads=reads)
		self.assertTrue(reply_to(reads, shown, 0))
		self.assertEqual([{"type": "amount", "question": 1, "amount": 2}], received[1:])

	def test_with_events_the_buy_question_lists_cards_then_events_and_takes_one(self):
		events = [{"name": "Alms"}, {"name": "Expedition"}]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Buy a card (you have $3)", "coffers": 0,
					"ask": {"type": "buy", "cards": [offered(50, "Silver", "SUPPLY")], "events": events}, "view": view()}
		welcome = dict(WELCOME, events=["Alms", "Expedition"])

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, welcome, question)
			c.receive()
			c.send(dict(question, id=2))
			c.receive()
			c.send(dict(question, id=3))
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["silver alms", "exp", "silver", ""], reads=reads)
		# The Supply's numbers go on from the kingdom's (none here, so from 11) to the Events.
		self.assertTrue(lines_with(shown[:reads[0].shown_before], "11)", "Alms", "$0"), "the Events, after the kingdom")
		self.assertTrue(lines_with(shown[:reads[0].shown_before], "12)", "Expedition", "$3"))
		# Two at once: nothing is sent, and the person is told something.
		self.assertEqual(4, len(received), "the hello and three answers")
		self.assertTrue(reply_to(reads, shown, 0))
		replies = received[-3:]
		self.assertEqual({"type": "buy", "question": 1, "event": "Expedition"}, replies[0])
		self.assertEqual({"type": "buy", "question": 2, "card": 50}, replies[1])
		self.assertEqual({"type": "buy", "question": 3}, replies[2])

	def test_with_projects_the_buy_question_lists_them_after_the_events_and_takes_one(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Buy a card (you have $4)", "coffers": 0,
					"ask": {"type": "buy", "cards": [offered(50, "Silver", "SUPPLY")], "events": [{"name": "Alms"}], "projects": [{"name": "Fair"}]},
					"view": view()}
		welcome = dict(WELCOME, events=["Alms"], projects=["Fair", "Canal"])

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, welcome, question)
			c.receive()
			c.send(dict(question, id=2))
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, received = session(script, ["canal", "fair", "12"], reads=reads)
		before = shown[:reads[0].shown_before]
		self.assertTrue(lines_with(before, "12)", "Fair", "$4"), "the Projects, after the Events")
		self.assertTrue(lines_with(before, "Canal", "$7"), "one that can't be bought is shown too")
		self.assertTrue(reply_to(reads, shown, 0), "Canal can't be bought")
		self.assertEqual({"type": "buy", "question": 1, "project": "Fair"}, received[-2])
		self.assertEqual({"type": "buy", "question": 2, "project": "Fair"}, received[-1])

	def test_the_supply_shows_who_has_each_project(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, projects=["Barracks", "Canal"])
		table = view()
		table["players"][1]["projects"] = ["Barracks"]
		client.show_supply(PlayerView.from_json(table))
		supply = "".join(shown).strip().splitlines()
		name = table["players"][1]["name"]
		self.assertTrue(lines_with(supply[-2], "Barracks", "$6", "Project", name), supply)
		self.assertNotIn(name, supply[-1], "no one has Canal")

	def test_the_supply_and_cards_listings_end_with_the_events(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, ["Travelling Fair"])
		client.show_supply(PlayerView.from_json(view()))
		supply = "".join(shown).strip().splitlines()
		shown.clear()
		client.show_cards()
		cards = "".join(shown).strip().splitlines()
		self.assertTrue(lines_with(supply[-1], "Travelling Fair", "$2"), supply)
		entry, last = card_entry(cards, "Travelling Fair")
		self.assertTrue(last and lines_with(entry, "Travelling Fair", "$2") and "+2 Buys" in entry, cards)

	def test_the_supply_and_cards_listings_show_the_landmarks_with_the_vp_on_them(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, [], ["Arena", "Wall"])
		client.show_supply(PlayerView.from_json(dict(view(), landmarkVp={"Arena": 12, "Wall": 0})))
		supply = "".join(shown).strip().splitlines()
		shown.clear()
		client.show_cards()
		cards = "".join(shown).strip().splitlines()
		self.assertTrue(lines_with(supply[-2], "Arena", "Landmark", "12 VP"), supply)
		self.assertNotIn("VP", supply[-1], "none on Wall")
		entry, last = card_entry(cards, "Wall")
		self.assertTrue(last and lines_with(entry, "Landmark") and "first 15" in entry, cards)

	def test_the_boons_are_shown_with_the_supply_the_status_and_the_cards(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, boons=["The Sea's Gift", "The Field's Gift"])
		table = view()
		table["players"][1]["boons"] = ["The Field's Gift"]
		table["boons"] = {"deckSize": 9, "discardSize": 2, "discardTop": "The Sea's Gift", "setAside": ["The Sun's Gift"]}
		client.show_supply(PlayerView.from_json(table))
		supply = "".join(shown).strip().splitlines()
		self.assertTrue(lines_with(supply[-1], "9", "2", "The Sea's Gift", "The Sun's Gift"), supply)
		shown.clear()
		client.show_full_status(PlayerView.from_json(table), 0)
		self.assertTrue(lines_with("".join(shown), "Bot", "The Field's Gift"), "in front of Bot")
		shown.clear()
		client.show_cards()
		cards = "".join(shown).strip().splitlines()
		entry, last = card_entry(cards, "The Field's Gift")
		self.assertTrue(last and lines_with(entry, "The Field's Gift", "+1 Action"), cards)

	def test_the_status_lists_druid_s_set_aside_boons_with_what_they_do(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, boons=["The Sea's Gift", "The Field's Gift"])
		table = view()
		table["boons"] = {"deckSize": 9, "discardSize": 0, "setAside": ["The Field's Gift"]}
		client.show_full_status(PlayerView.from_json(table), 0)
		self.assertTrue(lines_with("".join(shown), "set aside", "Druid"), "".join(shown))
		self.assertTrue(lines_with("".join(shown), "The Field's Gift", "+1 Action"), "".join(shown))

	def test_with_details_on_the_options_that_are_cards_or_boons_say_what_they_do(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, boons=["The Field's Gift"])
		options = ["{card:The Field's Gift}", "{card:Smithy}", "Skip"]
		keys = [OptionKey("boon", name="The Field's Gift"), OptionKey("card", name="Smithy"), OptionKey("none")]
		client.show_options(options, {}, keys)
		self.assertNotIn("+1 Action", "".join(shown), "details are off")
		shown.clear()
		client.details = True
		client.show_options(options, {}, keys)
		lines = "".join(shown).splitlines()
		self.assertEqual("  3) Skip", lines[2], "the options first")
		self.assertTrue(lines_with("\n".join(lines[3:]), "+3 Cards"), "Smithy's short text")
		self.assertTrue(lines_with("\n".join(lines[3:]), "The Field's Gift", "+1 Action"), "a Boon with no short text: its whole text")

	def test_the_hexes_and_states_are_shown_with_the_supply_the_status_and_the_cards(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, hexes=["War", "Misery"], states=["Miserable"])
		table = view()
		table["players"][1]["states"] = ["Miserable"]
		table["hexes"] = {"deckSize": 10, "discardSize": 2, "discardTop": "War"}
		client.show_supply(PlayerView.from_json(table))
		supply = "".join(shown).strip().splitlines()
		self.assertTrue(lines_with(supply[-1], "Hexes", "10", "2", "War"), supply)
		shown.clear()
		client.show_full_status(PlayerView.from_json(table), 0)
		self.assertTrue(lines_with("".join(shown), "Bot", "Miserable"), "Bot's State")
		shown.clear()
		client.show_cards()
		cards = "".join(shown).strip().splitlines()
		misery, _ = card_entry(cards, "Misery")
		entry, last = card_entry(cards, "Miserable")
		self.assertTrue(lines_with(misery, "Hex") and "Twice Miserable" in misery, cards)
		self.assertTrue(last and lines_with(entry, "State") and "-2" in entry, cards)

	def test_the_artifacts_are_shown_with_the_status_and_the_cards(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, artifacts=["Flag", "Key"])
		table = view()
		table["players"][1]["artifacts"] = ["Key"]
		client.show_full_status(PlayerView.from_json(table), 0)
		self.assertTrue(lines_with("".join(shown), "Bot", "Key"), "Bot's Artifact")
		shown.clear()
		client.show_cards()
		cards = "".join(shown).strip().splitlines()
		entry, _ = card_entry(cards, "Flag")
		self.assertTrue(lines_with(entry, "Artifact"), cards)

	def test_a_game_without_boons_shows_none(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		client.show_supply(PlayerView.from_json(view()))
		self.assertNotIn("Boons", "".join(shown))

	def test_the_supply_names_the_card_on_top_of_a_pile_named_otherwise(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		supply = [
			{"name": "Silver", "top": {"id": 1, "name": "Silver"}, "size": 40, "notes": []},
			{"name": "Ruins", "top": {"id": 2, "name": "Survivors"}, "size": 10, "notes": []},
		]
		client.show_supply(PlayerView.from_json(dict(view(), supply=supply)))
		text = "".join(shown)
		self.assertTrue(lines_with(text, "Silver", "$3", "40"))
		self.assertTrue(lines_with(text, "Ruins", "$0", "10", "Survivors"), "the card on top")

	def test_the_card_on_top_of_a_pile_named_otherwise_is_in_its_color(self):
		shown = []
		client = Client(Screen(write=shown.append, colors=True), lambda: None)
		client.screen.book = CardBook(CARDS + ["Survivors"])
		supply = [{"name": "Ruins", "top": {"id": 2, "name": "Survivors"}, "size": 10, "notes": []}]
		client.show_supply(PlayerView.from_json(dict(view(), supply=supply)))
		self.assertIn(f"{client.screen.paint("Survivors")} on top", "".join(shown))

	def test_a_supply_question_shows_a_pile_named_otherwise_as_its_top_card_and_numbers_that(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS + ["Survivors"])
		supply = [
			{"name": "Silver", "top": {"id": 1, "name": "Silver"}, "size": 40, "notes": []},
			{"name": "Ruins", "top": {"id": 2, "name": "Survivors"}, "size": 10, "notes": []},
		]
		table = PlayerView.from_json(dict(view(), supply=supply))
		slots = supply_slots(table, client.book, client.supply_numbers(table))
		client.show_supply_table(table, slots, {slot.number for slot in slots})
		text = "".join(shown)
		self.assertTrue(lines_with(text, "Survivors", "10"), text)
		self.assertNotIn("Ruins", text, "the pile's own name isn't needed")

	def test_the_kingdom_shows_a_pile_that_isnt_a_card_with_its_cost(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		client.show_setup({"kingdom": ["Smithy", "Knights"]})
		self.assertTrue(lines_with("".join(shown), "Smithy $4", "Knights $5"))
		self.assertNotIn("Knights", client.screen.book.cards, "it isn't a card")

	def test_the_short_texts_line_up_whatever_the_symbols_and_colors(self):
		shown = []
		client = Client(Screen(symbols="emoji", colors=True, write=shown.append, width=120), lambda: None)
		client.screen.book = CardBook(CARDS)
		client.show_info(["Smithy", "Copper", "Throne Room"])

		# Where each thing starts, as the screen shows it: color codes take no room, and an
		# emoji is two columns wide (one character in Python, which counts code points).
		def plain_line(text: str) -> str:
			return "".join(char + (" " if ord(char) > 0xFFFF else "") for char in re.sub(r"\x1b\[[0-9;]*m", "", text))

		lines = [plain_line(line) for line in "".join(shown).splitlines()]
		titles = next(line for line in lines if "Smithy" in line)
		texts = next(line for line in lines if "+3 Cards" in line)
		self.assertEqual(titles.index("Copper"), texts.index("1"), lines)
		self.assertEqual(titles.index("Throne Room"), texts.index("May play"), lines)

	def test_status_shows_the_cards_being_looked_at_or_revealed(self):
		# Catacombs: you're looking at 2 cards; Ann is looking at one you can't see, and has revealed another.
		looking = view()
		looking["players"][0]["zones"] = [
			{"zone": {"kind": "MOMENTARY", "name": "looking at", "owner": 0}, "count": 2, "cards": [{"id": 7, "name": "Silver"}, {"id": 8, "name": "Silver"}]},
		]
		looking["players"][1]["zones"] = [
			{"zone": {"kind": "MOMENTARY", "name": "looking at", "owner": 1}, "count": 1},
			{"zone": {"kind": "MOMENTARY", "name": "revealed", "owner": 1}, "count": 1, "cards": [{"id": 9, "name": "Estate"}]},
		]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Choose one", "coffers": 0,
					"ask": {"type": "option", "options": ["Put them into your hand", "Discard them, +3 Cards"]}, "view": looking}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		_, shown, _ = session(script, ["status", "1"], reads=reads)
		status = shown_after(reads, shown, 0)
		self.assertTrue([line for line in lines_with(status, "looking at", "Silver x2") if "Bot" not in line], "yours")
		self.assertTrue(lines_with(status, "looking at", "Bot", "1"), "Bot's, which you can't see")
		self.assertTrue(lines_with(status, "revealed", "Bot", "Estate"))

	def test_an_option_question_with_cards_among_its_options_shows_them_where_they_are_and_the_rest_apart(self):
		table = view([{"id": 1, "name": "Copper"}])
		table["players"][0]["inPlay"] = [{"id": 5, "name": "Ghost"}]
		ghost = {"id": 5, "name": "Ghost", "zone": {"kind": "PLAY", "name": "in play", "owner": 0}}
		ask = {"type": "option", "step": "react", "options": ["{card:Ghost}", "Receives {card:The Sea's Gift} ({card:Blessed Village})"], "cards": [ghost, None]}

		def question(id_: int) -> dict:
			return {"type": "question", "id": id_, "player": 0, "prompt": "Start of your turn. Choose which ability resolves next", "coffers": 0, "ask": ask, "view": table}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question(1))
			c.receive()
			c.send(question(2))
			c.receive()
			c.send(GAME_OVER)
			c.close()

		_, shown, received = session(script, ["2", "ghost"])
		text = "".join(shown)
		self.assertTrue(lines_with(text, "IN PLAY", "OTHER"), "the card in its zone's column, the rest in a column of their own")
		self.assertTrue(lines_with(text, "1) Ghost", "2) Receives The Sea's Gift (Blessed Village)"), text)
		replies = [message for message in received if message.get("type") == "option"]
		self.assertEqual([1, 0], [reply["index"] for reply in replies], "a number past the cards picks the rest; a name picks its card")

	def test_a_response_window_that_lets_you_use_none_takes_enter_for_none(self):
		table = view([{"id": 1, "name": "Moat"}])
		moat = {"id": 1, "name": "Moat", "zone": {"kind": "HAND", "name": "hand", "owner": 0}}
		ask = {
			"type": "option", "step": "react", "options": ["{card:Moat}", "None"], "keys": [{"kind": "card", "name": "Moat"}, {"kind": "none"}],
			"cards": [moat, None], "reactingTo": {"kind": "attackPlayed", "player": 1, "cards": ["Militia"]},
		}

		def question(id_: int) -> dict:
			return {"type": "question", "id": id_, "player": 0, "prompt": "{player:1} played {card:Militia}. Reveal a Reaction?", "coffers": 0, "ask": ask, "view": table}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question(1))
			c.receive()
			c.send(question(2))
			c.receive()
			c.send(GAME_OVER)
			c.close()

		_, shown, received = session(script, ["", "1"])
		text = "".join(shown)
		self.assertTrue(lines_with(text, "1) Moat"), text)
		self.assertFalse(lines_with(text, "2) None"), "none isn't numbered: Enter picks it")
		self.assertEqual([1, 0], [message["index"] for message in received if message.get("type") == "option"], "Enter is none; 1 is Moat")

	def test_enter_declines_an_exchange_for_a_changeling(self):
		ask = {"type": "yesNo", "purpose": "EXCHANGE", "card": {"id": 50, "name": "Silver"}}
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Exchange {card:Silver} for a {card:Changeling}?", "coffers": 0, "ask": ask, "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		_, _, received = session(script, [""])
		self.assertEqual([False], [message["yes"] for message in received if message.get("type") == "yesNo"])

	def test_a_question_of_a_kind_it_does_not_know_leaves_the_game(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Do something new", "coffers": 0,
					"ask": {"type": "somethingNew"}, "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME, question)
			c.file.readline()  # nothing more comes: the connection ends
			c.close()

		status, shown, _ = session(script, [])
		self.assertEqual(0, status)
		self.assertIn("somethingNew", shown, "the kind it doesn't know")

	def test_quitting_says_how_to_come_back(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Pick one", "coffers": 0,
					"ask": {"type": "option", "options": ["Trash", "Discard"]}, "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME, question)
			c.file.readline()  # nothing more comes: the connection ends
			c.close()

		reads = []
		status, shown, received = session(script, ["quit"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual(["hello"], [message["type"] for message in received])
		self.assertIn("T9", shown_after(reads, shown, 0), "the token to come back with")

	def test_in_a_local_game_there_is_no_token_to_come_back_with_nor_coming_back(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME)
			c.close()  # the server stops

		status, shown, _ = session(script, [], can_come_back=False)
		self.assertEqual(1, status)
		# No token is offered, and none tried: trying to get back in would say it, when it couldn't.
		self.assertNotIn("T9", shown)


class Undoing(unittest.TestCase):
	TRASH = {"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 0,
			"ask": card_ask([offered(1, "Copper"), offered(3, "Estate")]), "view": view()}
	DISCARD_DECK = {"type": "question", "id": 2, "player": 0, "prompt": "Put your deck into your discard pile?", "coffers": 0,
			"ask": {"type": "option", "options": ["Yes", "No"]}, "view": view()}

	def test_undo_goes_back_to_the_last_answer_and_what_happens_after_is_shown_as_it_happens_again(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, {"type": "events", "events": [turn_started(1)]}, self.TRASH)
			c.receive()
			c.send({"type": "events", "events": [trashed("Estate")]}, self.DISCARD_DECK)
			c.receive()  # the undo
			# Only the first event still stands; the second comes again, as it happens now.
			c.send({"type": "undone", "question": 1, "events": 1}, self.TRASH)
			c.receive()
			c.send({"type": "events", "events": [trashed("Copper")]}, self.DISCARD_DECK)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(script, ["undo", "estate", "undo", "copper", "n"])
		self.assertEqual(0, status)
		self.assertEqual([
			{"type": "cards", "question": 1, "cards": [3]},
			{"type": "undo", "question": 1},
			{"type": "cards", "question": 1, "cards": [1]},
			{"type": "option", "question": 2, "index": 1},
		], received[1:])
		# The first undo, before any answer, sends nothing; the second goes back, and the question is answered again (above).
		self.assertTrue(lines_with(shown, "trash", "Copper"), "what happens after the undo is shown")
		self.assertEqual(1, len(lines_with(shown, "Turn 1", "You")), "the event that still stands isn't shown again (the turn's header, not the undo's own notice)")

	def test_undo_n_goes_back_n_of_your_answers_and_says_how_many_there_are(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.TRASH)
			c.receive()
			c.send(self.DISCARD_DECK | {"id": 2})
			c.receive()
			c.send(self.DISCARD_DECK | {"id": 3})
			self.assertEqual({"type": "undo", "question": 1}, c.receive(), "two back from question 3: question 1")
			c.send({"type": "undone", "question": 1, "events": 0}, self.TRASH)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		status, shown, received = session(script, ["estate", "y", "undo 3", "undo 0", "undo x", "undo 2", "copper"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual({"type": "cards", "question": 1, "cards": [1]}, received[-1])
		self.assertEqual(1, sum(message["type"] == "undo" for message in received), "only undo 2 is sent")
		self.assertIn("2", shown_after(reads, shown, 2), "undo 3: how many there are to take back")
		for i in (3, 4):
			self.assertTrue(reply_to(reads, shown, i), f"the person is told why not: {i}")

	def test_an_undo_the_server_refuses_leaves_the_question_to_answer(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.TRASH)
			c.receive()
			c.send(self.DISCARD_DECK)
			self.assertEqual({"type": "undo", "question": 1}, c.receive())
			c.send({"type": "rejected", "question": 2, "reason": "Undo is only for a game against bots"})
			c.receive()
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(script, ["estate", "undo", "y"])
		self.assertEqual(0, status)
		self.assertEqual({"type": "option", "question": 2, "index": 0}, received[-1])
		self.assertIn("Undo is only for a game against bots", shown, "why")


	def test_ctrl_c_while_waiting_pauses_to_undo_or_look_at_the_cards(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.TRASH)
			c.receive()
			c.send({"type": "waiting", "player": 1})
			# Ctrl+C while the client waits for the server, as Ann decides. (interrupt_main is what
			# Ctrl+C does: it runs the main thread's Ctrl+C handler.)
			time.sleep(0.2)
			_thread.interrupt_main()
			self.assertEqual({"type": "undo", "question": 1}, c.receive())
			c.send({"type": "undone", "question": 1, "events": 0, "by": 0}, self.TRASH | {"timeline": 1})
			self.assertEqual({"type": "cards", "question": 1, "cards": [1], "timeline": 1}, c.receive(), "the reply says back the question's timeline")
			# Ctrl+C again, and Enter: back to waiting, for the result.
			time.sleep(0.2)
			_thread.interrupt_main()
			time.sleep(1)
			c.send(GAME_OVER)
			c.close()

		reads = []
		status, shown, received = session(script, ["estate", "cards", "undo 2", "undo", "copper", ""], reads=reads)
		self.assertEqual(0, status)
		# The answer; then, paused by Ctrl+C, cards, an undo too far, the undo; the question again; paused again, Enter.
		self.assertEqual([False, True, True, True, False, True], [read.paused for read in reads])
		self.assertIn("Smithy", shown_after(reads, shown, 1), "the cards, while paused")
		self.assertEqual(1, sum(message["type"] == "undo" for message in received), "the undo too far isn't sent")

	def test_your_decision_coming_while_you_are_paused_rings_and_says_so_at_once(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.TRASH)
			c.receive()
			c.send({"type": "waiting", "player": 1})
			time.sleep(0.2)
			_thread.interrupt_main()  # Ctrl+C, as Ann decides
			time.sleep(1)  # the game's loop sees it within half a second (WAIT_SLICE), and pauses
			c.send(self.TRASH | {"id": 2})  # Max's go, while he's paused
			self.assertEqual({"type": "cards", "question": 2, "cards": [1]}, c.receive())
			c.send(GAME_OVER)
			c.close()

		def enter_after_a_while():
			time.sleep(1.5)
			return ""

		reads = []
		status, shown, received = session(script, ["estate", enter_after_a_while, "copper"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual([False, True, False], [read.paused for read in reads])
		self.assertIn("\a", while_typing(reads[1], shown), "the bell, at once, while the person is still in the pause")
		self.assertEqual(1, shown[reads[1].shown_before:].count("\a"), "once, not again when the question is shown")

	def test_ctrl_c_at_a_question_pauses_too_and_enter_goes_back_to_the_question(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.TRASH)
			self.assertEqual({"type": "cards", "question": 1, "cards": [3]}, c.receive())
			c.send(self.DISCARD_DECK)
			# Paused at the question, the undo is sent instead of an answer.
			self.assertEqual({"type": "undo", "question": 1}, c.receive())
			c.send({"type": "undone", "question": 1, "events": 0, "by": 0}, self.TRASH | {"timeline": 1})
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		status, shown, received = session(script, [KeyboardInterrupt(), "cards", "", "estate", KeyboardInterrupt(), "undo", "copper"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual({"type": "cards", "question": 1, "cards": [1], "timeline": 1}, received[-1])
		# Ctrl+C at the question; paused, cards and Enter; the question again, answered (the server
		# checks the answer); Ctrl+C at the next question; paused, the undo; the question undone, answered.
		self.assertEqual([False, True, True, False, False, True, False], [read.paused for read in reads])
		self.assertIn("Smithy", shown_after(reads, shown, 1), "the cards, while paused")

	def test_ctrl_c_twice_leaves(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME, self.TRASH)
			c.file.readline()  # nothing more comes: the connection ends
			c.close()

		reads = []
		status, shown, received = session(script, [KeyboardInterrupt(), KeyboardInterrupt()], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual([False, True], [read.paused for read in reads], "the second Ctrl+C comes in the pause the first started")
		self.assertEqual(["hello"], [message["type"] for message in received], "nothing is sent: the client leaves")
		self.assertIn("T9", shown_after(reads, shown, 1), "the token to come back with, as it leaves")

	def test_ctrl_c_just_as_a_question_comes_pauses_rather_than_leaves(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME)
			time.sleep(0.3)  # the welcome shown
			# Ctrl+C, and at once the question: the client pauses while waiting, or at the question,
			# whichever it gets to first, but it doesn't leave.
			_thread.interrupt_main()
			c.send(self.TRASH)
			self.assertEqual({"type": "cards", "question": 1, "cards": [3]}, c.receive())
			c.send(GAME_OVER)
			c.close()

		reads = []
		status, shown, received = session(script, ["", "estate"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual([True, False], [read.paused for read in reads], "Enter in the pause, then the answer (which the server checks)")

	def test_an_undo_by_someone_else_while_you_answer_says_so_at_once_and_enter_leaves_the_question(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.TRASH)
			time.sleep(0.3)  # Max thinking about it
			c.send({"type": "undone", "question": 1, "events": 0, "by": 1}, {"type": "waiting", "player": 1}, self.TRASH | {"timeline": 1})
			self.assertEqual({"type": "cards", "question": 1, "cards": [1], "timeline": 1}, c.receive(), "nothing for the question taken back")
			c.send(GAME_OVER)
			c.close()

		def enter_after_a_while():
			time.sleep(1)
			return ""  # which at this question would trash nothing, if it were sent

		reads = []
		status, shown, received = session(script, [enter_after_a_while, "copper"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual(2, len(received), "the hello and one answer")
		notice = while_typing(reads[0], shown)
		self.assertIn("Ann", notice, "said at once, while he's still typing: who undid")
		self.assertIn("\a", notice, "with the bell")

	def test_how_many_of_your_answers_someone_elses_undo_took_back_counts_only_those_you_typed(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.players = ["Max", "Ann"]
		client.answered = [1, 2, 4]  # question 3 was autoplay's
		client.undo_done({"type": "undone", "question": 3, "events": 0, "by": 1})
		text = "".join(shown)
		self.assertIn("Ann", text)
		self.assertEqual(["1"], re.findall(r"\d+", text), "the one number said: how many of his were taken back")
		self.assertEqual([1, 2], client.answered)

	def test_when_someone_else_undoes_your_answers_since_are_taken_back(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.TRASH)
			c.receive()
			c.send(self.DISCARD_DECK)
			c.receive()
			# Ann went back to before both: Max's next question will be number 1 again.
			c.send({"type": "undone", "question": 1, "events": 0, "by": 1}, {"type": "waiting", "player": 1})
			c.send({"type": "events", "events": [played("Smithy", player=1)]}, self.TRASH | {"timeline": 1})
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		status, shown, received = session(script, ["estate", "y", "undo", "copper"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual({"type": "cards", "question": 1, "cards": [1], "timeline": 1}, received[-1])
		ann_plays = lines_with(shown, "Ann", "Smithy")[0]  # what she did after, as it happens now
		told = shown[reads[1].typed_at:shown.index(ann_plays)]
		self.assertIn("Ann", told, "who undid")
		self.assertIn("2", told, "how many of his answers were taken back")
		self.assertFalse(any(message["type"] == "undo" for message in received), "his answers were taken back: there was nothing of his to undo")


class Cheating(unittest.TestCase):
	DISCARD_DECK = Undoing.DISCARD_DECK

	def test_with_cheats_on_give_sends_who_to_and_the_card_and_says_cheats_are_on(self):
		welcome = WELCOME | {"players": ["Max", "Bot 2"], "cards": CARDS + ["Gold"], "cheats": True}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, welcome, Undoing.TRASH | {"id": 2})
			self.assertEqual({"type": "give", "question": 2, "player": 0, "card": "Gold"}, c.receive())
			c.send({"type": "events", "events": [cheated("Gold")]}, self.DISCARD_DECK | {"id": 3})
			self.assertEqual({"type": "give", "question": 3, "player": 1, "card": "Throne Room", "deck": True}, c.receive(), "as the game spells it")
			c.send({"type": "rejected", "question": 3, "reason": "The Throne Room pile is empty"})
			c.receive()
			c.send(GAME_OVER)
			c.close()

		typed = ["give me Gold", "give", "give Ann Gold", "give bot 2 -d throne room", "n"]
		reads = []
		status, shown, received = session(script, typed, reads=reads)
		self.assertEqual(0, status)
		self.assertEqual({"type": "option", "question": 3, "index": 1}, received[-1])
		self.assertIn("cheat", shown[:reads[0].shown_before].lower(), "everyone is told cheats are on")
		self.assertTrue(lines_with(shown, "Buys", "cheat"), "and the status line says so")
		# The cheat is in the log: a line about Gold that isn't the command's help ("give me Gold").
		self.assertTrue([line for line in lines_with(shown, "cheat", "Gold") if "give" not in line])
		# "give" alone, and to someone not in the game: nothing is sent, and who can be given to is said.
		self.assertEqual(["hello", "give", "give", "option"], [message["type"] for message in received])
		for i in (1, 2):
			self.assertIn("Bot 2", shown_after(reads, shown, i))
		self.assertIn("The Throne Room pile is empty", shown_after(reads, shown, 3), "why")

	def test_endgame_sends_the_cheat_and_is_refused_here_without_cheats(self):
		welcome = WELCOME | {"cheats": True}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, welcome, Undoing.TRASH | {"id": 2})
			self.assertEqual({"type": "endGame", "question": 2}, c.receive())
			c.send({"type": "events", "events": [{"event": {"type": "endedByCheat", "by": 0}}]}, self.DISCARD_DECK | {"id": 3})
			c.receive()
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(script, ["endgame", "n"])
		self.assertEqual(0, status)
		self.assertEqual(["hello", "endGame", "option"], [message["type"] for message in received])
		self.assertTrue(lines_with(shown, "cheats", "ends"), "the cheat is in the log")

		def refused(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.DISCARD_DECK)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(refused, ["endgame", "y"])
		self.assertEqual(["hello", "option"], [message["type"] for message in received], "the cheat isn't sent")

	def test_with_cheats_off_give_is_refused_here(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.DISCARD_DECK)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		reads = []
		status, shown, received = session(script, ["give me Gold", "y"], reads=reads)
		self.assertEqual(["hello", "option"], [message["type"] for message in received], "the give isn't sent")
		self.assertEqual({"type": "option", "question": 2, "index": 0}, received[-1])
		self.assertIn("--cheat", shown_after(reads, shown, 0), "how to turn them on")
		self.assertNotIn("cheat", shown[:reads[0].shown_before].lower(), "cheats aren't said to be on")


class FakeLobby:
	"""A connection that gives messages, one after another, and ends."""

	def __init__(self, messages):
		self.messages = iter(messages)
		self.before_each = lambda: None

	def receive(self):
		self.before_each()
		message = next(self.messages, None)
		if message is None:
			raise ConnectionLost("over")
		return message


class TheBell(unittest.TestCase):
	"""The bell rings when the person is asked something after the game has waited for someone else."""

	QUESTION = {
		"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 0,
		"ask": card_ask([offered(1, "Copper")]), "view": view([{"id": 1, "name": "Copper"}]),
	}

	def client(self, typed):
		lines = iter(typed)
		shown = []
		client = Client(Screen(write=shown.append), lambda: next(lines, None))
		client.screen.book = CardBook(CARDS)
		client.players = ["Max", "Ann"]
		return client, shown

	def test_it_rings_once_the_game_has_waited_for_someone_else(self):
		client, shown = self.client(["1", "1"])
		client.handle({"type": "waiting", "player": 1})
		client.handle(self.QUESTION)
		self.assertEqual(1, shown.count("\a"))
		client.handle(self.QUESTION | {"id": 2})
		self.assertEqual(1, shown.count("\a"), "not again: the question before was theirs too")

	def lobby(self, *players, waiting, seed=1, creator="Max"):
		return {"type": "lobby", "players": list(players), "waitingFor": waiting, "setup": dealt(seed, "Moat"), "creator": creator}

	def test_while_choosing_the_kingdom_the_creator_is_told_who_joins_with_the_bell_once_everyone_is_waiting(self):
		client, shown = self.client([])
		client.name = "Max"
		client.connection = connection = FakeLobby([self.lobby("Max", "Ann", waiting=1), self.lobby("Max", "Ann", "Bob", waiting=0)])
		client.choosing_kingdom = True  # as while they type
		told = []
		connection.before_each = lambda: told.append("".join(shown))
		client.keep_reading(connection, queue.Queue())
		self.assertIn("Ann", told[1])
		self.assertNotIn("\a", told[1], "they keep no one waiting yet")
		self.assertIn("Bob", told[2])
		self.assertEqual(1, told[2].count("\a"))

	def test_it_doesnt_ring_with_no_wait_before(self):
		client, shown = self.client(["1"])
		client.handle(self.QUESTION)
		self.assertNotIn("\a", shown)

	def test_it_rings_at_the_first_question_with_another_person_in_the_game(self):
		client, shown = self.client(["1", "1"])
		client.handle(WELCOME)
		client.handle(self.QUESTION)
		self.assertEqual(1, shown.count("\a"))
		client.handle(WELCOME)  # sent again on coming back after a dropped connection
		client.handle(self.QUESTION | {"id": 2})
		self.assertEqual(1, shown.count("\a"), "only as the game starts")

	def test_not_at_the_first_question_when_everyone_else_is_a_bot(self):
		client, shown = self.client(["1"])
		client.handle(WELCOME | {"bots": [1]})
		client.handle(self.QUESTION)
		self.assertNotIn("\a", shown)


class Addresses(unittest.TestCase):
	def test_addresses(self):
		self.assertEqual(("localhost", DEFAULT_PORT), parse_address("localhost"))
		self.assertEqual(("10.0.0.2", 7000), parse_address("10.0.0.2:7000"))


class VotingOnUndo(unittest.TestCase):
	"""Undo where the others have to allow it: the vote, with + and -, at a question or on its own prompt."""
	WELCOME = WELCOME | {"players": ["Max", "Ann", "Ben"], "undo": "majority"}
	TRASH = Undoing.TRASH
	DISCARD_DECK = Undoing.DISCARD_DECK
	ANN_ASKS = {"type": "undoRequest", "request": 1, "by": 1, "turn": 3, "takesBack": 2, "needed": 1}

	def test_at_a_question_plus_votes_and_the_question_still_stands(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, self.WELCOME, self.TRASH, self.ANN_ASKS)
			self.assertEqual({"type": "undoVote", "request": 1, "allow": True}, c.receive())
			self.assertEqual({"type": "cards", "question": 1, "cards": [3]}, c.receive(), "then the question is answered")
			c.send(GAME_OVER)
			c.close()

		def plus_once_asked():
			time.sleep(0.5)  # the request has come
			return "+"

		reads = []
		status, shown, received = session(script, [plus_once_asked, "-", "estate"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual(1, sum(message["type"] == "undoVote" for message in received), "a second vote isn't sent")
		self.assertTrue(lines_with(shown, "Ann", "turn 3", "2"), "who asks, how far back, and how much of yours it takes back")

	def test_while_waiting_the_vote_is_asked_at_once(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, self.WELCOME, {"type": "waiting", "player": 1}, self.ANN_ASKS)
			self.assertEqual({"type": "undoVote", "request": 1, "allow": False}, c.receive())
			c.send({"type": "undoRefused", "request": 1, "refusedBy": [0]}, self.TRASH)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(script, ["maybe", "refuse", "estate"])
		self.assertEqual(0, status)
		self.assertEqual([{"type": "undoVote", "request": 1, "allow": False}, {"type": "cards", "question": 1, "cards": [3]}], received[1:])

	def test_asking_to_undo_from_a_question_leaves_it_to_answer_until_it_is_allowed(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, self.WELCOME, self.TRASH)
			c.receive()
			c.send(self.DISCARD_DECK)
			self.assertEqual({"type": "undo", "question": 1}, c.receive())
			c.send({"type": "undoRequest", "request": 1, "by": 0, "turn": 1, "takesBack": 1, "needed": 1})
			# Asked again, the question is answered while the others decide.
			self.assertEqual({"type": "option", "question": 2, "index": 0}, c.receive())
			c.send({"type": "undoRefused", "request": 1})
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(script, ["estate", "undo", "y"])
		self.assertEqual(0, status)
		self.assertEqual({"type": "option", "question": 2, "index": 0}, received[-1])

	def test_a_request_decided_before_the_vote_sends_nothing(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, self.WELCOME, {"type": "waiting", "player": 1}, self.ANN_ASKS)
			time.sleep(0.2)
			c.send({"type": "undoRefused", "request": 1, "refusedBy": [2]}, self.TRASH)
			self.assertEqual({"type": "cards", "question": 1, "cards": [3]}, c.receive())
			c.send(GAME_OVER)
			c.close()

		def plus_later():
			time.sleep(0.6)
			return "+"

		status, shown, received = session(script, [plus_later, "estate"])
		self.assertEqual(0, status)
		self.assertFalse(any(message["type"] == "undoVote" for message in received))


class LeavingAGameAgainstBots(unittest.TestCase):
	"""'quit' in a game where everyone else is a bot: end it for good (abandon), or leave it to come back to."""
	WELCOME = WELCOME | {"bots": [1]}
	QUESTION = {"type": "question", "id": 1, "player": 0, "prompt": "Pick one", "coffers": 0,
				"ask": {"type": "option", "options": ["Trash", "Discard"]}, "view": view()}

	def test_yes_ends_it_and_the_result_comes_with_who_ended_it(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, self.WELCOME, self.QUESTION)
			self.assertEqual({"type": "abandon"}, c.receive())
			c.send(GAME_OVER | {"endedBy": 0})
			c.close()

		status, shown, received = session(script, ["quit", "maybe", "y"])
		self.assertEqual(0, status)
		self.assertEqual(["hello", "abandon"], [message["type"] for message in received])
		self.assertTrue(lines_with(shown, "ended", "12"), "who ended it, after how many turns")
		self.assertFalse(lines_with(shown, "wins!"), "no winner announced")

	def test_no_or_enter_leaves_it_to_come_back_to(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, self.WELCOME, self.QUESTION)
			c.file.readline()  # nothing more comes: the connection ends
			c.close()

		status, shown, received = session(script, ["quit", ""])  # Enter: no, the default
		self.assertEqual(0, status)
		self.assertEqual(["hello"], [message["type"] for message in received])
		self.assertIn("T9", shown, "the token to come back with")

	def test_with_other_people_quit_just_leaves(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME, self.QUESTION)
			c.file.readline()
			c.close()

		reads = []
		status, shown, received = session(script, ["quit"], reads=reads)
		self.assertEqual(0, status)
		self.assertEqual(1, len(reads), "nothing asked after quit")
		self.assertEqual(["hello"], [message["type"] for message in received])


class CostsAVillager(unittest.TestCase):
	"""When the Action phase's prompt warns that playing an Action spends a Villager: with no Actions left and Villagers to spend."""

	ACTION_PHASE = card_ask([offered(1, "Smithy")], low=0, high=1, purpose="PLAY") | {"step": "actionPhase"}

	def question(self, actions, villagers, ask=None):
		return {"type": "question", "id": 1, "player": 0, "prompt": "Play an Action card", "coffers": 0, "villagers": villagers,
				"ask": ask or self.ACTION_PHASE, "view": view(villagers=villagers, actions=actions)}

	def costs(self, question):
		return costs_a_villager(question, ask_from_json(question["ask"]))

	def test_with_no_actions_left_and_villagers_it_does(self):
		self.assertTrue(self.costs(self.question(actions=0, villagers=2)))

	def test_with_actions_left_it_doesnt(self):
		self.assertFalse(self.costs(self.question(actions=1, villagers=2)))

	def test_with_no_villagers_to_spend_it_doesnt(self):
		self.assertFalse(self.costs(self.question(actions=0, villagers=0)))

	def test_another_question_doesnt(self):
		self.assertFalse(self.costs(self.question(actions=0, villagers=2, ask=card_ask([offered(1, "Estate")], low=0, high=1))))
