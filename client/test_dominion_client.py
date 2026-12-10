"""Tests for dominion_client. Run from this folder: python -m unittest"""

import _thread
import json
import re
import socket
import threading
import unittest

from dataclasses import FrozenInstanceError

from dominion_client import (
	NAME_WIDTH, PROTOCOL_VERSION, AmountAsk, BadInput, BadMessage, BuyAsk, CardBook, CardsAsk, Client, Connection, NameAsk, OfferedCard,
	OptionAsk, OptionsAsk, OrderAsk, PileInfo, PlayerView, Screen, YesNoAsk, ask_from_json, collapse_repeats, forced_answer, join_bonuses,
	parse_address, parse_amount, parse_cards, parse_name, parse_options, parse_order, pick_index, range_hint, run,
)

CARDS = [
	{"name": "Copper", "cost": "$0", "types": ["Treasure"], "summary": "$1."},
	{"name": "Silver", "cost": "$3", "types": ["Treasure"], "summary": "$2."},
	{"name": "Spoils", "cost": "$0", "types": ["Treasure"], "summary": "$3. Returns to the Spoils pile when played."},
	{"name": "Estate", "cost": "$2", "types": ["Victory"], "summary": "1 VP."},
	{"name": "Smithy", "cost": "$4", "types": ["Action"], "summary": "+3 Cards."},
	{"name": "Throne Room", "cost": "$4", "types": ["Action"], "summary": "Play an Action twice."},
	{"name": "Familiar", "cost": "$3P", "types": ["Action", "Attack"], "summary": "+1 Card, +1 Action. Others gain a Curse."},
]


def offered(id_, name, kind="HAND"):
	return {"id": id_, "name": name, "cost": next(c["cost"] for c in CARDS if c["name"] == name), "zone": {"kind": kind, "name": kind.lower(), "owner": 0}}


def card(id_, name, kind="HAND"):
	"""An offered card as the client holds it, made from the JSON the server would send."""
	return OfferedCard.from_json(offered(id_, name, kind))


def cards_ask(options, low=0, high=2, optional=False, purpose="TRASH"):
	"""A cards question as the client holds it, with options made by card()."""
	return CardsAsk(purpose, tuple(options), low, high, optional)


def card_ask(options, low=0, high=2, optional=False, purpose="TRASH"):
	return {"type": "cards", "purpose": purpose, "options": options, "min": low, "max": high, "optional": optional}


def grouped_by_name(options):
	groups = {}
	for option in options:
		groups.setdefault(option.name, []).append(option)
	return list(groups.values())


class ReadingMessages(unittest.TestCase):
	"""The server's JSON objects as dataclasses: every field it always sends is needed, any others are ignored."""

	def test_an_offered_card_is_read_with_its_zone(self):
		offered_card = OfferedCard.from_json({"id": 7, "name": "Smithy", "cost": "$4", "zone": {"kind": "HAND", "name": "hand", "owner": 1}})
		self.assertEqual((7, "Smithy", "$4"), (offered_card.id, offered_card.name, offered_card.cost))
		self.assertEqual(("HAND", "hand", 1), (offered_card.zone.kind, offered_card.zone.name, offered_card.zone.owner))
		supply = OfferedCard.from_json({"id": 8, "name": "Silver", "cost": "$3", "zone": {"kind": "SUPPLY", "name": "the Supply"}})
		self.assertIsNone(supply.zone.owner, "a zone nobody owns has no owner")

	def test_they_are_frozen_and_equal_by_value(self):
		first, second = card(1, "Copper"), card(1, "Copper")
		self.assertEqual(first, second)
		self.assertEqual(first.zone, second.zone)
		self.assertEqual(1, len({first.zone, second.zone}), "a zone can be used as a dictionary key")
		with self.assertRaises(FrozenInstanceError):
			first.name = "Gold"  # type: ignore[misc]

	def test_a_missing_field_is_an_error_but_an_extra_one_is_not(self):
		with self.assertRaisesRegex(BadMessage, "offered card from the server has no 'cost'"):
			OfferedCard.from_json({"id": 1, "name": "Copper", "zone": {"kind": "HAND", "name": "hand"}})
		with self.assertRaisesRegex(BadMessage, "zone from the server has no 'kind'"):
			OfferedCard.from_json({"id": 1, "name": "Copper", "cost": "$0", "zone": {"name": "hand"}})
		extra = OfferedCard.from_json({"id": 1, "name": "Copper", "cost": "$0", "zone": {"kind": "HAND", "name": "hand"}, "colour": "red"})
		self.assertEqual("Copper", extra.name)

	def test_a_pile_has_an_optional_top_and_types(self):
		used_up = PileInfo.from_json({"name": "Spoils", "top": None, "cost": None, "size": 0, "notes": ["not in the Supply"], "cards": [], "types": ["Treasure"]})
		self.assertIsNone(used_up.top)
		self.assertEqual(("Treasure",), used_up.types)
		self.assertEqual(("not in the Supply",), used_up.notes)
		full = PileInfo.from_json({"name": "Silver", "top": {"id": 50, "name": "Silver"}, "cost": "$3", "size": 40, "notes": []})
		self.assertEqual((50, "Silver"), (full.top.id, full.top.name))
		self.assertIsNone(full.types, "a server that doesn't say leaves it unknown")
		self.assertIsNone(full.cards)
		with self.assertRaisesRegex(BadMessage, "pile from the server has no 'size'"):
			PileInfo.from_json({"name": "Silver", "top": None, "notes": []})


class ReadingTheView(unittest.TestCase):
	"""The table as the server sends it, read as classes: what a viewer may not see is None."""

	def test_the_view_is_read_with_its_players_and_piles(self):
		table = PlayerView.from_json(view(hand=[{"id": 1, "name": "Copper"}], coffers=2))
		self.assertEqual(0, table.you)
		self.assertEqual((1, 1, "ACTION"), (table.turn.actions, table.turn.buys, table.turn.phase))
		self.assertFalse(table.turn.actions_ignored, "the server leaves it out unless it's true")
		me, bot = table.players
		self.assertEqual(("Max", 2, 5), (me.name, me.coffers, me.deck_size))
		self.assertEqual(["Copper"], [c.name for c in me.hand])
		self.assertEqual(10, len(me.cards))
		self.assertIsNone(bot.hand, "another player's hand isn't sent")
		self.assertIsNone(bot.deck_size)
		self.assertIsNone(bot.discard_top)
		self.assertEqual(("Silver", 50), (table.supply[0].name, table.supply[0].top.id))
		self.assertEqual((8, None, 0, 3), (table.game_end.provinces_left, table.game_end.colonies_left, table.game_end.empty_piles, table.game_end.empty_piles_to_end))

	def test_no_turn_between_turns_and_zones_keep_what_may_be_seen(self):
		between = PlayerView.from_json(view(turn=False))
		self.assertIsNone(between.turn)
		mat = {"zone": {"kind": "MAT", "name": "Island mat", "owner": 0}, "count": 2, "cards": [{"id": 5, "name": "Island"}]}
		hidden = {"zone": {"kind": "SET_ASIDE", "name": "set aside", "owner": 1}, "count": 3, "faceDown": True}
		table = view()
		table["players"][0]["zones"] = [mat, hidden]
		first, second = PlayerView.from_json(table).players[0].zones
		self.assertEqual(("MAT", 2, False, ["Island"]), (first.zone.kind, first.count, first.face_down, [c.name for c in first.cards]))
		self.assertEqual((3, True, None), (second.count, second.face_down, second.cards))

	def test_types_now_are_read_by_name_and_none_when_left_out(self):
		self.assertEqual({}, PlayerView.from_json(view()).types_now)
		inherited = PlayerView.from_json(dict(view(), typesNow={"Estate": ["Action", "Victory", "Command"]}))
		self.assertEqual({"Estate": ("Action", "Victory", "Command")}, inherited.types_now)

	def test_a_missing_field_is_an_error_and_it_is_frozen(self):
		table = view()
		del table["gameEnd"]
		with self.assertRaisesRegex(BadMessage, "view from the server has no 'gameEnd' field"):
			PlayerView.from_json(table)
		player = view()["players"][0]
		del player["coffers"]
		with self.assertRaisesRegex(BadMessage, "player from the server has no 'coffers' field"):
			PlayerView.from_json(dict(view(), players=[player]))
		with self.assertRaises(FrozenInstanceError):
			PlayerView.from_json(view()).you = 1  # type: ignore[misc]


class ReadingQuestions(unittest.TestCase):
	"""A question's ask is read as the class for its kind."""

	def test_each_kind_of_ask_is_read_as_its_class(self):
		cards = ask_from_json(card_ask([offered(1, "Copper")], low=1, high=1, purpose="TRASH"))
		self.assertIsInstance(cards, CardsAsk)
		self.assertEqual(("Copper",), tuple(o.name for o in cards.options))
		self.assertEqual((1, 1, False, "TRASH"), (cards.min, cards.max, cards.optional, cards.purpose))
		self.assertIsNone(cards.subject)
		self.assertEqual(OptionAsk(("Yes", "No")), ask_from_json({"type": "option", "options": ["Yes", "No"]}))
		self.assertEqual(OptionsAsk(("A", "B"), 2), ask_from_json({"type": "options", "options": ["A", "B"], "count": 2}))
		yes_no = ask_from_json({"type": "yesNo", "purpose": "PLAY", "card": {"id": 4, "name": "Spoils"}})
		self.assertEqual(YesNoAsk("PLAY", yes_no.card), yes_no)
		self.assertEqual("Spoils", yes_no.card.name)
		self.assertEqual(AmountAsk(("$0", "$1")), ask_from_json({"type": "amount", "amounts": ["$0", "$1"]}))
		self.assertEqual(NameAsk("WISH", 0, ("Gold",)), ask_from_json({"type": "name", "why": "WISH", "about": 0, "suggestions": ["Gold"]}))
		order = ask_from_json({"type": "order", "cards": [{"id": 1, "name": "Copper"}, {"id": 2, "name": "Estate"}]})
		self.assertEqual([1, 2], [c.id for c in order.cards])
		self.assertIsInstance(order, OrderAsk)
		buy = ask_from_json({"type": "buy", "cards": [offered(5, "Silver", "SUPPLY")], "events": [{"name": "Alms", "cost": "$0"}]})
		self.assertIsInstance(buy, BuyAsk)
		self.assertEqual((("Silver",), ("Alms",)), (tuple(c.name for c in buy.cards), tuple(e.name for e in buy.events)))

	def test_a_subject_is_read_when_there_is_one(self):
		ask = ask_from_json({"type": "option", "options": ["Trash", "Discard"], "subject": {"id": 9, "name": "Smithy"}})
		self.assertEqual("Smithy", ask.subject.name)

	def test_a_kind_it_does_not_know_is_none_and_a_missing_field_is_an_error(self):
		self.assertIsNone(ask_from_json({"type": "somethingNew"}))
		with self.assertRaisesRegex(BadMessage, "cards question from the server has no 'min' field"):
			ask_from_json({"type": "cards", "purpose": "TRASH", "options": [], "max": 1, "optional": False})


class ReadingWhatsTyped(unittest.TestCase):
	def test_an_option_is_picked_by_number_name_or_the_start_of_one(self):
		names = ["Silver", "Smithy", "Throne Room"]
		self.assertEqual(1, pick_index("2", names))
		self.assertEqual(0, pick_index("SILVER", names))
		self.assertEqual(1, pick_index("sm", names))
		self.assertEqual(2, pick_index("throneroom", names))
		with self.assertRaisesRegex(BadInput, "could be Silver or Smithy"):
			pick_index("s", names)
		with self.assertRaisesRegex(BadInput, "from 1 to 3"):
			pick_index("4", names)
		with self.assertRaisesRegex(BadInput, "Nothing here matches"):
			pick_index("gold", names)

	def test_a_name_two_options_share_needs_the_number(self):
		names = ["Estate", "Estates", "Estate"]
		self.assertEqual(1, pick_index("estates", names))
		with self.assertRaisesRegex(BadInput, r"could be Estate \(your discard pile\) or Estate \(your hand\)"):
			pick_index("estate", names, ["Estate (your discard pile)", "Estates (your hand)", "Estate (your hand)"])

	def test_each_word_takes_one_more_copy(self):
		options = [card(1, "Copper"), card(2, "Copper"), card(3, "Estate")]
		groups = grouped_by_name(options)
		ask = cards_ask(options)
		self.assertEqual([1, 2], [o.id for o in parse_cards("copper copper", groups, ask, False)])
		self.assertEqual([3, 1], [o.id for o in parse_cards("e,1", groups, ask, False)])
		with self.assertRaisesRegex(BadInput, "There is only 1 Estate"):
			parse_cards("estate estate", groups, ask, False)
		with self.assertRaisesRegex(BadInput, "Choose between 0 and 2"):
			parse_cards("1 1 2", groups, ask, False)
		with self.assertRaisesRegex(BadInput, "can't choose them all"):
			parse_cards("all", groups, ask, False)

	def test_enter_is_none_or_all(self):
		options = [card(1, "Copper"), card(2, "Silver")]
		groups = grouped_by_name(options)
		self.assertEqual([], parse_cards("", groups, cards_ask(options), False))
		with self.assertRaisesRegex(BadInput, "Choose exactly 1"):
			parse_cards("", groups, cards_ask(options, low=1, high=1), False)
		self.assertEqual([], parse_cards("", groups, cards_ask(options, low=1, high=1, optional=True), False))
		# Playing Treasures: Enter plays them all, and "done" stops.
		play = cards_ask(options, low=0, high=2, purpose="PLAY")
		self.assertEqual([1, 2], [o.id for o in parse_cards("", groups, play, True)])
		self.assertEqual([], parse_cards("done", groups, play, True))

	def test_enter_leaves_spoils_in_hand_but_naming_it_plays_it(self):
		options = [card(1, "Copper"), card(2, "Spoils")]
		groups = grouped_by_name(options)
		play = cards_ask(options, low=0, high=2, purpose="PLAY")
		self.assertEqual([1], [o.id for o in parse_cards("", groups, play, True)])
		self.assertEqual([2], [o.id for o in parse_cards("spoils", groups, play, True)])
		self.assertEqual([1, 2], [o.id for o in parse_cards("all", groups, play, True)])
		self.assertEqual("(Enter = all but Spoils, pick some, or 'done' to stop)", range_hint(play, True))
		# With only Spoils left, Enter plays nothing.
		only = cards_ask([card(2, "Spoils")], low=0, high=1, purpose="PLAY")
		self.assertEqual([], parse_cards("", grouped_by_name(only.options), only, True))
		self.assertEqual("(pick Spoils to play it, or Enter to keep it)", range_hint(only, True))

	def test_no_real_choice_is_answered_without_asking(self):
		options = [card(1, "Copper"), card(2, "Copper")]
		groups = grouped_by_name(options)
		self.assertEqual([1], [o.id for o in forced_answer(cards_ask(options, 1, 1), groups)])
		self.assertEqual([1, 2], [o.id for o in forced_answer(cards_ask(options, 2, 2), groups)])
		self.assertIsNone(forced_answer(cards_ask(options, 1, 1, optional=True), groups), "declining is a choice")
		self.assertIsNone(forced_answer(cards_ask(options + [card(3, "Estate")], 1, 1), grouped_by_name(options + [card(3, "Estate")])))

	def test_the_range_hint(self):
		options = [card(1, "Copper"), card(2, "Silver"), card(3, "Estate")]
		self.assertEqual("(pick one, or Enter for none)", range_hint(cards_ask(options, 0, 1), False))
		self.assertEqual("(pick up to 2, or Enter for none)", range_hint(cards_ask(options, 0, 2), False))
		self.assertEqual("(pick 2)", range_hint(cards_ask(options, 2, 2), False))
		self.assertEqual("(pick 1, or Enter for none)", range_hint(cards_ask(options, 1, 1, optional=True), False))

	def test_amounts_are_typed_as_written(self):
		labels = ["$0", "$1", "$2", "$0P", "$1P"]
		self.assertEqual(0, parse_amount("", labels))
		self.assertEqual(2, parse_amount("2", labels))
		self.assertEqual(2, parse_amount("$2", labels))
		self.assertEqual(3, parse_amount("p", labels))
		self.assertEqual(4, parse_amount("1P", labels))
		with self.assertRaisesRegex(BadInput, r"from \$0 to \$1P"):
			parse_amount("5", labels)

	def test_options_and_orders_by_number(self):
		self.assertEqual([2, 0], parse_options("3 1", ["a", "b", "c"], 2))
		with self.assertRaisesRegex(BadInput, "exactly 2"):
			parse_options("1", ["a", "b", "c"], 2)
		with self.assertRaisesRegex(BadInput, "must be different"):
			parse_options("1 1", ["a", "b", "c"], 2)
		self.assertEqual([1, 0, 2], parse_order("2", 3), "the rest keep their order, below")
		self.assertEqual([0, 1, 2], parse_order("", 3))
		with self.assertRaisesRegex(BadInput, "only go in one place"):
			parse_order("1 1", 3)

	def test_naming_a_card(self):
		known = ["Silver", "Smithy", "Copper", "Estate"]
		self.assertEqual("Smithy", parse_name("smithy", ["Silver"], known))
		self.assertEqual("Silver", parse_name("s", ["Silver"], known), "the only suggestion that fits")
		with self.assertRaisesRegex(BadInput, "could be Silver or Smithy"):
			parse_name("s", [], known)
		self.assertEqual("Platinum", parse_name("Platinum", [], known), "a card this client doesn't know goes to the server as typed")

	def test_repeated_lines_are_counted(self):
		self.assertEqual(["a x3", "b", "a"], collapse_repeats(["a", "a", "a", "b", "a"]))

	def test_a_players_bonuses_in_a_row_are_one_line(self):
		self.assertEqual(
			["  Bob plays Festival", "  Bob gets +2 Actions, +1 Buy, +$2", "  You get +1 Action", "  Bob gets +$1"],
			join_bonuses([
				"  Bob plays Festival", "  Bob gets +2 Actions", "  Bob gets +1 Buy", "  Bob gets +$2",
				"  You get +1 Action", "  Bob gets +$1",
			]),
		)

	def test_addresses(self):
		self.assertEqual(("localhost", 7777), parse_address("localhost"))
		self.assertEqual(("10.0.0.2", 7000), parse_address("10.0.0.2:7000"))


class Showing(unittest.TestCase):
	def test_cards_are_listed_by_type_then_cost(self):
		screen = Screen()
		screen.book = CardBook(CARDS)
		self.assertEqual("Smithy, Familiar, Silver, Copper x2, Estate", screen.grouped(["Copper", "Estate", "Silver", "Copper", "Smithy", "Familiar"]))

	def test_amounts_in_emoji(self):
		self.assertEqual("+3🪙 and 4🪙🧪", Screen("emoji").render("+$3 and $4P"))
		self.assertEqual("+$3", Screen().render("+$3"))

	def test_names_in_color(self):
		screen = Screen(colors=True)
		screen.book = CardBook(CARDS)
		self.assertEqual("\x1b[38;2;240;200;40mCopper\x1b[0m", screen.paint("Copper"))

	def test_used_up_piles_keep_their_color(self):
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: None)
		table = dict(
			view(),
			supply=[{"name": "Ruins", "top": None, "cost": None, "size": 0, "notes": [], "types": ["Action", "Ruins"]}],
			otherPiles=[
				{"name": "Spoils", "top": None, "cost": None, "size": 0, "notes": ["not in the Supply"], "cards": [], "types": ["Treasure"]},
				{"name": "Prizes", "top": None, "cost": None, "size": 0, "notes": [], "cards": [], "types": None},
			],
		)
		client.show_supply(PlayerView.from_json(table))
		text = "".join(shown)
		self.assertIn(f"\x1b[38;2;150;100;60m{"Ruins".ljust(NAME_WIDTH)}\x1b[0m (empty)", text)
		self.assertIn(f"\x1b[38;2;240;200;40m{"Spoils".ljust(NAME_WIDTH)}\x1b[0m (empty)", text)
		self.assertIn(f"  {"Prizes".ljust(NAME_WIDTH)} (empty)", text)  # no one color for a pile of several cards

	def test_the_cards_command_colors_names(self):
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		client.show_cards()
		self.assertIn("  \x1b[38;2;240;200;40mCopper\x1b[0m (", "".join(shown))

	def test_events_are_colored_like_actions(self):
		screen = Screen(colors=True)
		self.assertEqual(f"{screen.paint_types(["Action"], "Alms")}", screen.paint_event("Alms"))
		self.assertEqual("Alms", Screen().paint_event("Alms"))
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, events=[{"name": "Alms", "cost": "$0", "types": [], "summary": ""}])
		client.show_cards()
		self.assertIn("  \x1b[38;2;160;160;160mAlms\x1b[0m (", "".join(shown))

	def test_each_question_says_which_cards_have_other_types_for_now(self):
		client = Client(Screen(write=lambda _: None), lambda: "yes")
		client.screen.book = CardBook(CARDS)

		def ask(table):
			question = {
				"type": "question", "id": 1, "player": 0, "prompt": "Play Estate?", "coffers": 0,
				"ask": {"type": "yesNo", "purpose": "PLAY", "card": {"id": 3, "name": "Estate"}}, "view": table,
			}
			self.assertTrue(client.handle(question)["yes"])

		ask(dict(view(), typesNow={"Estate": ["Action", "Victory", "Command"]}))  # a turn with Inheritance's Estate token out
		self.assertTrue(client.book.is_type("Estate", "Action"))
		self.assertEqual("Estate, Copper", client.screen.grouped(["Copper", "Estate"]), "listed with the Actions")
		ask(view())
		self.assertEqual(["Victory"], list(client.book.types("Estate")), "back to the welcome's")
		self.assertEqual("Copper, Estate", client.screen.grouped(["Copper", "Estate"]))

	def test_shelters_are_red_and_ruins_brown(self):
		screen = Screen(colors=True)
		screen.book = CardBook([
			{"name": "Hovel", "cost": "$1", "types": ["Reaction", "Shelter"], "summary": ""},
			{"name": "Ruined Village", "cost": "$0", "types": ["Action", "Ruins"], "summary": ""},
		])
		self.assertEqual("\x1b[38;2;225;70;60mHovel\x1b[0m", screen.paint("Hovel"))
		self.assertEqual("\x1b[38;2;150;100;60mRuined Village\x1b[0m", screen.paint("Ruined Village"))


# ---- Whole sessions, against a fake server on a real socket ----


def view(hand=(), coffers=0, turn=True):
	return {
		"you": 0,
		"turn": {"player": 0, "number": 1, "phase": "ACTION", "actions": 1, "buys": 1, "coins": 0, "potions": 0} if turn else None,
		"players": [
			{
				"seat": 0, "name": "Max", "handSize": len(hand), "hand": list(hand), "deckSize": 5, "discardSize": 0,
				"inPlay": [], "zones": [], "vpTokens": 0, "coffers": coffers, "score": 3, "tokens": [],
				"cards": ["Copper"] * 7 + ["Estate"] * 3,
			},
			{"seat": 1, "name": "Bot", "handSize": 5, "inPlay": [], "zones": [], "vpTokens": 0, "coffers": 0, "score": 3, "tokens": []},
		],
		"supply": [{"name": "Silver", "top": {"id": 50, "name": "Silver"}, "cost": "$3", "size": 40, "notes": []}],
		"otherPiles": [],
		"trash": [],
		"shared": [],
		"inEffect": [],
		"gameEnd": {"provincesLeft": 8, "emptyPiles": 0, "emptyPilesToEnd": 3},
	}


WELCOME = {
	"type": "welcome", "protocol": PROTOCOL_VERSION, "you": 0, "players": ["Max", "Ann"], "cards": CARDS,
	"kingdom": ["Smithy", "Throne Room", "Familiar"], "extraPiles": {"Bane": "Smithy"}, "colonies": True,
}
GAME_OVER = {"type": "gameOver", "lines": ["Max wins!"], "scores": [5, 3]}


def event(text):
	return {"event": {"type": "shuffled", "player": 0, "count": 10}, "text": text}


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


def session(script, typed, hello=None):
	"""Runs the client against script, with typed as what's typed. Gives the exit status, what was shown, and what the server received."""
	server = FakeServer(script)
	shown = []
	lines = iter(typed)
	client = Client(Screen(write=shown.append), lambda: next(lines, None))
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
		self.assertIn("Looking at: Silver x2\nLooking at (Bot): 1 card\nRevealed (Bot): Estate\n", shown)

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


if __name__ == "__main__":
	unittest.main()
