"""Whole sessions, against a fake server on a real socket."""

import _thread
import json
import re
import socket
import threading
import time
import unittest

from dominion_client.client import Client
from dominion_client.connection import Connection
from dominion_client.main import parse_address, run
from dominion_client.messages import PROTOCOL_VERSION, PlayerView
from dominion_client.screen import NAME_WIDTH, CardBook, Screen

from .fixtures import CARDS, GAME_OVER, WELCOME, card_ask, event, offered, view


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


def session(script, typed, hello=None, can_come_back=True):
	"""
	Runs the client against script, with typed as what's typed. Gives the exit status, what was
	shown, and what the server received. KeyboardInterrupt() in typed is Ctrl+C at that prompt:
	it's raised, as input() raises it. A function in typed is called for the line, for one typed
	slowly.
	"""
	server = FakeServer(script)
	shown = []
	lines = iter(typed)

	def read_line() -> str | None:
		line = next(lines, None)
		if isinstance(line, BaseException):
			raise line
		return line() if callable(line) else line

	client = Client(Screen(write=shown.append), read_line, can_come_back=can_come_back)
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
			c.send({"type": "waiting", "player": 1}, {"type": "events", "events": [event("  Ann chooses: +2 Cards")]}, {"type": "waiting", "player": 1})
			c.send({"type": "events", "events": [event("Turn 1 - Max"), event("  You play Copper"), event("  You play Copper"), event(None)]})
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
		status, shown, received = session(script, typed)
		self.assertEqual(0, status)
		self.assertEqual([
			{"type": "hello", "protocol": PROTOCOL_VERSION, "name": "Max"},
			{"type": "spendCoffers", "question": 1, "count": 1},
			{"type": "cards", "question": 3, "cards": [1, 3]},
			{"type": "cards", "question": 3, "cards": [1]},
			{"type": "option", "question": 2, "index": 1},
		], received)
		for text in [
			"You're in as Max. If you leave or lose the connection, come back with --token T1",
			"Players, in turn order: Max (you), Ann\nKingdom: Smithy $4, Throne Room $4, Familiar $3P\nBane: Smithy\nWith Platinum and Colony.\n",
			"Waiting for Ann...\n  Ann chooses: +2 Cards\nTurn 1 - Max",
			"  You play Copper x2",
			"Actions 1 | Buys 1 | $0 | Coffers 1    Provinces left: 8 | Empty piles: 0/3",
			"Hand: Copper x2, Estate",
			"Trash up to 2 cards (pick up to 2, or Enter for none)\n  1) Copper x2\n  2) Estate",
			"Your cards: Copper x7, Estate x3",  # status
			"Nothing here matches \"x\"",
			"The server says: Not those",
			"Put your deck into your discard pile? (y/n)",
			"Type y or n.",
			"Max wins!",
		]:
			self.assertIn(text, shown)

	def test_after_a_dropped_connection_it_comes_back_and_shows_nothing_twice(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 0,
					"ask": card_ask([offered(1, "Copper"), offered(3, "Estate")]), "view": view()}
		events = [event("Turn 1 - Max"), event("  You draw a card")]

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
			c.send({"type": "events", "events": [event("  You trash an Estate")]}, GAME_OVER)
			c.close()

		status, shown, received = session(script, ["estate", "estate"])
		self.assertEqual(0, status)
		self.assertEqual(1, shown.count("Turn 1 - Max"), "the replay's events, already shown, aren't shown again")
		self.assertEqual(1, shown.count("Players, in turn order"))
		self.assertIn("The connection dropped. Trying to get back in...", shown)
		self.assertIn("  You trash an Estate", shown)
		self.assertEqual({"type": "cards", "question": 1, "cards": [3]}, received[-1])

	def test_a_refused_hello_ends_it(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "error", "reason": "Max is taken"})
			c.close()

		status, shown, _ = session(script, [])
		self.assertEqual(1, status)
		self.assertIn("The server says: Max is taken", shown)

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

		_, shown, received = session(script, ["estate", "2"])
		self.assertIn("  1) Estate (your discard pile)\n  2) Estate (your hand)\n", shown)
		self.assertIn("could be Estate (your discard pile) or Estate (your hand)", shown)
		self.assertEqual({"type": "cards", "question": 1, "cards": [2]}, received[-1])

	def test_details_says_what_each_card_does_under_it(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 0,
					"ask": {"type": "cards", "purpose": "TRASH", "min": 0, "max": 2, "optional": False,
							"options": [offered(1, "Copper"), offered(2, "Copper"), offered(3, "Smithy")]}, "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, question)
			c.receive()  # the answer
			c.send(dict(question, id=2))
			c.receive()
			c.send(GAME_OVER)
			c.close()

		_, shown, _ = session(script, ["details", "1", "details", ""])
		# Shown again after the command, with each card's text in a column after the longest option.
		self.assertIn("  1) Smithy      ($4, Action): +3 Cards.\n  2) Copper x2   ($0, Treasure): $1.\n", shown)
		after_off = shown.split("Details off.")[1]
		self.assertNotIn("+3 Cards", after_off)

	def test_with_events_the_buy_question_lists_cards_then_events_and_takes_one(self):
		events = [{"name": "Alms", "cost": "$0"}, {"name": "Expedition", "cost": "$3"}]
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Buy a card (you have $3)", "coffers": 0,
					"ask": {"type": "buy", "cards": [offered(50, "Silver", "SUPPLY")], "events": events}, "view": view()}
		welcome = dict(WELCOME, events=[
			{"name": "Alms", "cost": "$0", "types": ["Event"], "summary": "Gain a card costing up to $4."},
			{"name": "Expedition", "cost": "$3", "types": ["Event"], "summary": "Draw 2 more in Clean-up."},
		])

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

		_, shown, received = session(script, ["silver alms", "exp", "silver", ""])
		self.assertIn("Events: Alms $0, Expedition $3\n", shown)
		self.assertIn("(pick a card or an Event, or Enter for none)", shown)
		self.assertIn(f"  3) {"Expedition".ljust(NAME_WIDTH)} $3  (Event)\n", shown)
		self.assertIn("Buy one at a time", shown)
		replies = received[-3:]
		self.assertEqual({"type": "buy", "question": 1, "event": "Expedition"}, replies[0])
		self.assertEqual({"type": "buy", "question": 2, "card": 50}, replies[1])
		self.assertEqual({"type": "buy", "question": 3}, replies[2])

	def test_the_supply_and_cards_listings_end_with_the_events(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		fair = {"name": "Travelling Fair", "cost": "$2", "types": ["Event"], "summary": "+2 Buys."}
		client.screen.book = CardBook(CARDS, [], [fair])
		client.show_supply(PlayerView.from_json(view()))
		client.show_cards()
		text = "".join(shown)
		self.assertIn(f"  {"Travelling Fair".ljust(NAME_WIDTH)} $2  (Event)\n", text)
		self.assertIn("  Travelling Fair ($2, Event): +2 Buys.\n", text)

	def test_the_supply_names_the_card_on_top_of_a_pile_named_otherwise(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		supply = [
			{"name": "Silver", "top": {"id": 1, "name": "Silver"}, "cost": "$3", "size": 40, "notes": []},
			{"name": "Ruins", "top": {"id": 2, "name": "Survivors"}, "cost": "$0", "size": 10, "notes": []},
		]
		client.show_supply(PlayerView.from_json(dict(view(), supply=supply)))
		text = "".join(shown)
		self.assertIn(f"  {"Silver".ljust(NAME_WIDTH)} $3  40 left\n", text)
		self.assertIn(f"  {"Ruins".ljust(NAME_WIDTH)} $0  10 left  (Survivors on top)\n", text)

	def test_the_kingdom_shows_a_pile_that_isnt_a_card_with_its_cost(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		knights = {"name": "Knights", "cost": "$5", "types": ["Action", "Attack", "Knight"], "summary": "Ten different Knights."}
		client.screen.book = CardBook(CARDS, [knights])
		client.show_setup({"kingdom": ["Smithy", "Knights"]})
		self.assertIn("Kingdom: Smithy $4, Knights $5\n", "".join(shown))
		self.assertNotIn("Knights", [card["name"] for card in client.screen.book.cards], "it isn't a card")

	def test_details_line_up_whatever_the_symbols_and_colors(self):
		shown = []
		client = Client(Screen(symbols="emoji", colors=True, write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		client.details = True
		names = ["Smithy", "Familiar", "Copper"]
		labels = [f"{client.screen.paint(name, name.ljust(18))} {client.book.by_name[name]["cost"]}  (10 left)" for name in names]
		client.show_card_list(labels, names)
		# Where each line's details start, as the screen shows it: color codes take no room, and an
		# emoji is two columns wide (one character in Python, which counts code points).
		def width(text: str) -> int:
			return sum(2 if ord(char) > 0xFFFF else 1 for char in re.sub(r"\x1b\[[0-9;]*m", "", text))

		starts = [width(line.split("   (")[0]) for line in "".join(shown).splitlines()]
		self.assertEqual(3, len(starts))
		self.assertEqual(1, len(set(starts)), "".join(shown))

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

		_, shown, _ = session(script, ["status", "1"])
		self.assertIn("Looking at: Silver x2\nLooking at (Bot): 1 card(s)\nRevealed (Bot): Estate\n", shown)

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
		self.assertIn('This client can\'t answer a question of the kind "somethingNew": it may be older than the server.', shown)

	def test_quitting_says_how_to_come_back(self):
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Pick one", "coffers": 0,
					"ask": {"type": "option", "options": ["Trash", "Discard"]}, "view": view()}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME, question)
			c.file.readline()  # nothing more comes: the connection ends
			c.close()

		status, shown, _ = session(script, ["quit"])
		self.assertEqual(0, status)
		self.assertIn("You left the game. It waits for you: come back with --token T9", shown)

	def test_in_a_local_game_there_is_no_token_to_come_back_with_nor_coming_back(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME)
			c.close()  # the server stops

		status, shown, _ = session(script, [], can_come_back=False)
		self.assertEqual(1, status)
		self.assertIn("You're in as Max.\n", shown)
		self.assertNotIn("--token", shown)
		self.assertNotIn("Trying to get back in", shown)


class Undoing(unittest.TestCase):
	TRASH = {"type": "question", "id": 1, "player": 0, "prompt": "Trash up to 2 cards", "coffers": 0,
			"ask": card_ask([offered(1, "Copper"), offered(3, "Estate")]), "view": view()}
	DISCARD_DECK = {"type": "question", "id": 2, "player": 0, "prompt": "Put your deck into your discard pile?", "coffers": 0,
			"ask": {"type": "option", "options": ["Yes", "No"]}, "view": view()}

	def test_undo_goes_back_to_the_last_answer_and_what_happens_after_is_shown_as_it_happens_again(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, {"type": "events", "events": [event("Turn 1 - Max")]}, self.TRASH)
			c.receive()
			c.send({"type": "events", "events": [event("  You trash an Estate")]}, self.DISCARD_DECK)
			c.receive()  # the undo
			# Only the first event still stands; the second comes again, as it happens now.
			c.send({"type": "undone", "question": 1, "events": 1}, self.TRASH)
			c.receive()
			c.send({"type": "events", "events": [event("  You trash a Copper")]}, self.DISCARD_DECK)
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
		self.assertIn("Nothing to undo: you haven't answered anything yet.", shown)
		self.assertIn("Undone: back to turn 1.", shown)
		self.assertIn("  You trash a Copper", shown)
		self.assertEqual(1, shown.count("Turn 1 - Max"))
		self.assertLess(shown.index("Undone: back to"), shown.rindex("Trash up to 2 cards"), "the question undone is asked again")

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

		status, shown, received = session(script, ["estate", "y", "undo 3", "undo 0", "undo x", "undo 2", "copper"])
		self.assertEqual(0, status)
		self.assertEqual({"type": "cards", "question": 1, "cards": [1]}, received[-1])
		self.assertIn("You've answered only 2 question(s): 'undo 2' goes back to the first.", shown)
		self.assertIn("Take back at least 1.", shown)
		self.assertIn("Type 'undo' and how many of your answers to take back, like 'undo 3'.", shown)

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
		self.assertIn("The server says: Undo is only for a game against bots", shown)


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

		status, shown, received = session(script, ["estate", "cards", "undo 2", "undo", "copper", ""])
		self.assertEqual(0, status)
		self.assertIn("Ctrl+C pauses, to undo or look at the cards, also while the game waits for someone else; Ctrl+C twice leaves.", shown)
		self.assertIn("Paused. Type undo", shown)
		self.assertIn("(paused) > ", shown)
		self.assertIn("Smithy", shown[shown.index("(paused) > "):], "the cards, while paused")
		self.assertIn("You've answered only 1 question(s): 'undo 1' goes back to the first.", shown)
		self.assertIn("Undone: back to", shown)
		self.assertIn("Back to the game.", shown)
		self.assertIn("Max wins!", shown)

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

		status, shown, received = session(script, ["estate", enter_after_a_while, "copper"])
		self.assertEqual(0, status)
		notice = "It's your decision. Enter goes back to the game. \a"
		self.assertIn(notice, shown)
		self.assertLess(shown.index("(paused) > "), shown.index(notice), "said while paused")
		self.assertLess(shown.index(notice), shown.index("Back to the game."), "before Enter")
		self.assertEqual(1, shown[shown.index("(paused) > "):].count("\a"), "the bell rings once, not again when the question is shown")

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

		status, shown, received = session(script, [KeyboardInterrupt(), "cards", "", "estate", KeyboardInterrupt(), "undo", "copper"])
		self.assertEqual(0, status)
		self.assertEqual({"type": "cards", "question": 1, "cards": [1], "timeline": 1}, received[-1])
		paused = shown.index("Paused.")
		self.assertIn("Smithy", shown[paused:], "the cards, while paused")
		self.assertIn("Back to the game.", shown)
		self.assertIn("Trash up to 2 cards", shown[shown.index("Back to the game."):], "the question again, after the pause")
		self.assertIn("Undone: back to", shown)

	def test_ctrl_c_twice_leaves(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T9"}, WELCOME, self.TRASH)
			c.file.readline()  # nothing more comes: the connection ends
			c.close()

		status, shown, _ = session(script, [KeyboardInterrupt(), KeyboardInterrupt()])
		self.assertEqual(0, status)
		self.assertIn("Paused.", shown)
		self.assertIn("You left the game. It waits for you: come back with --token T9", shown)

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

		status, shown, received = session(script, ["", "estate"])
		self.assertEqual(0, status)
		self.assertIn("Paused.", shown)
		self.assertIn("Back to the game.", shown)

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

		status, shown, received = session(script, [enter_after_a_while, "copper"])
		self.assertEqual(0, status)
		self.assertEqual(2, len(received), "the hello and one answer")
		notice = "[WARNING] Ann used undo, so the decision you're making no longer stands. Press Enter to leave it. "
		self.assertIn(notice + "\a", shown, "said at once, with the bell")
		self.assertIn("Ann used undo: the game went back to a decision of theirs.", shown[shown.index(notice):], "then the rest")
		self.assertNotIn("taken back too", shown, "he hadn't answered anything")

	def test_how_many_of_your_answers_someone_elses_undo_took_back_counts_only_those_you_typed(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.players = ["Max", "Ann"]
		client.answered = [1, 2, 4]  # question 3 was autoplay's
		client.undo_done({"type": "undone", "question": 3, "events": 0, "by": 1})
		self.assertIn("Ann used undo: the game went back to a decision of theirs.\nYour last 1 decision(s) are taken back too.", "".join(shown))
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
			c.send({"type": "events", "events": [event("  Ann plays a Village")]}, self.TRASH | {"timeline": 1})
			c.receive()
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(script, ["estate", "y", "undo", "copper"])
		self.assertEqual(0, status)
		self.assertEqual({"type": "cards", "question": 1, "cards": [1], "timeline": 1}, received[-1])
		self.assertIn("Ann used undo: the game went back to a decision of theirs.\nYour last 2 decision(s) are taken back too.", shown)
		self.assertIn("Waiting for Ann...", shown)
		self.assertIn("Nothing to undo: you haven't answered anything yet.", shown, "his answers were taken back")
		self.assertNotIn("Undone: back to", shown, "said only to the player who undid")


class Cheating(unittest.TestCase):
	DISCARD_DECK = Undoing.DISCARD_DECK

	def test_with_cheats_on_give_sends_who_to_and_the_card_and_says_cheats_are_on(self):
		gold = {"name": "Gold", "cost": "$6", "types": ["Treasure"], "summary": "$3"}
		welcome = WELCOME | {"players": ["Max", "Bot 2"], "cards": CARDS + [gold], "cheats": True}

		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, welcome, Undoing.TRASH | {"id": 2})
			self.assertEqual({"type": "give", "question": 2, "player": 0, "card": "Gold"}, c.receive())
			c.send({"type": "events", "events": [event("  You cheat: Gold into your hand")]}, self.DISCARD_DECK | {"id": 3})
			self.assertEqual({"type": "give", "question": 3, "player": 1, "card": "Throne Room", "deck": True}, c.receive(), "as the game spells it")
			c.send({"type": "rejected", "question": 3, "reason": "The Throne Room pile is empty"})
			c.receive()
			c.send(GAME_OVER)
			c.close()

		typed = ["give me Gold", "give", "give Ann Gold", "give bot 2 -d throne room", "n"]
		status, shown, received = session(script, typed)
		self.assertEqual(0, status)
		self.assertEqual({"type": "option", "question": 3, "index": 1}, received[-1])
		self.assertIn("Cheats are on, for testing", shown)
		self.assertIn("Cheats on\nHand:", shown, "on the status line")
		self.assertIn("  You cheat: Gold into your hand", shown)
		self.assertEqual(2, shown.count("Type 'give', who to ('me', or Max, Bot 2) and a card, like 'give me Gold'."))
		self.assertIn("The server says: The Throne Room pile is empty", shown)

	def test_with_cheats_off_give_is_refused_here(self):
		def script(server):
			c = server.accept()
			c.receive()
			c.send({"type": "seated", "name": "Max", "token": "T1"}, WELCOME, self.DISCARD_DECK)
			c.receive()
			c.send(GAME_OVER)
			c.close()

		status, shown, received = session(script, ["give me Gold", "y"])
		self.assertEqual({"type": "option", "question": 2, "index": 0}, received[-1])
		self.assertIn("Cheats are off: start the server with --cheat to use 'give'.", shown)
		self.assertNotIn("Cheats on", shown)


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
		self.assertEqual(("localhost", 7777), parse_address("localhost"))
		self.assertEqual(("10.0.0.2", 7000), parse_address("10.0.0.2:7000"))
