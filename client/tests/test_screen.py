"""How things are shown."""

import unittest

from dominion_client.client import Client
from dominion_client.messages import PlayerView
from dominion_client.screen import NAME_WIDTH, CardBook, Screen, collapse_repeats, join_bonuses

from .fixtures import CARDS, view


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

	def test_waiting_for_players_who_decide_at_once(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.players = ["Max", "Bob", "Carol", "Dee"]
		for seats in ([1, 2, 3], [1, 2, 3], [2, 3], [3]):
			client.handle({"type": "waiting", "players": seats})
		self.assertEqual(["Waiting for Bob, Carol and Dee...\n", "Waiting for Carol and Dee...\n", "Waiting for Dee...\n"], shown)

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
		# And in the kingdom the welcome shows.
		shown.clear()
		client.show_setup({"events": [{"name": "Alms", "cost": "$0"}]})
		self.assertIn("Events: \x1b[38;2;160;160;160mAlms\x1b[0m $0\n", "".join(shown))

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
