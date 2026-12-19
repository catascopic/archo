"""How things are shown."""

import argparse
import unittest

from dominion_client.client import Client
from dominion_client.messages import Cost, OrderAsk, PlayerView, ask_from_json
from dominion_client.screen import CardBook, Column, Screen, add_display_options, collapse_repeats, join_bonuses, plain, split_types

from .fixtures import CARDS, view


class DisplayOptions(unittest.TestCase):
	"""Emoji and colors are what's shown unless the command line says plain text."""

	def parse(self, *argv):
		parser = argparse.ArgumentParser()
		add_display_options(parser)
		args = parser.parse_args(list(argv))
		return args.symbols, args.colors

	def test_emoji_and_colors_are_the_default(self):
		self.assertEqual(("emoji", True), self.parse())

	def test_plain_turns_both_off(self):
		self.assertEqual(("plain", False), self.parse("--plain"))
		self.assertEqual(("plain", False), self.parse("-p"))

	def test_each_can_still_be_chosen_alone_and_a_later_option_wins(self):
		self.assertEqual(("plain", True), self.parse("--symbols", "plain"))
		self.assertEqual(("emoji", False), self.parse("--no-colors"))
		self.assertEqual(("plain", True), self.parse("--plain", "--colors"))
		self.assertEqual(("plain", False), self.parse("--colors", "--plain"))


class ShowingCosts(unittest.TestCase):
	"""A cost is numbers from the server, shown in the screen's symbols without any text being read back."""

	COSTS = [
		(Cost(4), "$4", "4🪙"),
		(Cost(0), "$0", "0🪙"),
		(Cost(4, potions=1), "$4P", "4🪙🧪"),
		(Cost(0, potions=1), "$0P", "0🪙🧪"),
		(Cost(0, debt=8), "8D", "8🛑"),
		(Cost(4, debt=3), "$4 3D", "4🪙 3🛑"),
	]

	def test_a_cost_is_written_in_plain_text_or_emoji(self):
		for cost, plain, emoji in self.COSTS:
			with self.subTest(cost=cost):
				self.assertEqual(plain, Screen("plain").cost(cost))
				self.assertEqual(emoji, Screen("emoji").cost(cost))

	def test_no_cost_is_nothing_shown(self):
		self.assertEqual("", Screen("emoji").cost(None))
		self.assertEqual("", Screen("plain").cost_of(None))

	def test_a_cost_still_in_json_is_shown_the_same(self):
		self.assertEqual("4🪙 3🛑", Screen("emoji").cost_of({"coins": 4, "debt": 3}))

	def test_a_landmark_with_no_cost_is_described_without_one(self):
		screen = Screen("plain", width=100)
		screen.book = CardBook(["Copper"], landmarks=["Wall"])
		# The column as wide as "Landmark" indented under the name, the text three after it.
		self.assertEqual(["  Wall         When scoring, -1{VP} per card you have after the first 15.", "    Landmark"], screen.card_table([("Wall", "Wall")]))

	def test_a_cards_text_shows_the_cards_it_names_painted(self):
		plain_screen = Screen("plain")
		plain_screen.book = CardBook(["Baron"])
		self.assertNotIn("{card:", "".join(plain_screen.card_table([("Baron", "Baron")])), "plain words with colors off")
		screen = Screen(colors=True)
		screen.book = CardBook(["Baron"])
		self.assertIn(screen.paint("Estate"), "".join(screen.card_table([("Baron", "Baron")])))


class Showing(unittest.TestCase):
	def test_cards_are_listed_by_type_then_cost(self):
		screen = Screen()
		screen.book = CardBook(CARDS)
		self.assertEqual("Smithy, Familiar, Silver, Copper x2, Estate", screen.grouped(["Copper", "Estate", "Silver", "Copper", "Smithy", "Familiar"]))

	def test_amount_tokens_are_shown_in_the_chosen_symbols(self):
		self.assertEqual("+3🪙 and 4🪙🧪", Screen("emoji").render("+{$3} and {$4}{P}"))
		self.assertEqual("+$3 and $4P", Screen("plain").render("+{$3} and {$4}{P}"))
		self.assertEqual("+$3", Screen().render("+{$3}"), "plain is the default")

	def test_a_bare_dollar_token_is_just_the_coin(self):
		self.assertEqual("+🪙 equal to its cost", Screen("emoji").render("+{$} equal to its cost"))
		self.assertEqual("+$ equal to its cost", Screen("plain").render("+{$} equal to its cost"))

	def test_debt_in_emoji_is_a_stop_sign_and_the_word_debt_is_left_alone(self):
		self.assertEqual("City Quarter 8🛑 | Wedding 4🪙 3🛑", Screen("emoji").render("City Quarter {D8} | Wedding {$4} {D3}"))
		self.assertEqual("City Quarter 8D | Wedding $4 3D", Screen("plain").render("City Quarter {D8} | Wedding {$4} {D3}"))
		self.assertEqual("You take 4 Debt (4 now)", Screen("emoji").render("You take 4 Debt (4 now)"))
		self.assertEqual(7, Screen("emoji").shown_width("{D8} {D3}"), "each stop sign two columns wide")
		self.assertEqual(4, Screen("emoji").shown_width("+2{VP}"), "the shield is two columns wide, and its variation selector none")

	def test_the_debt_token_and_victory_points_have_symbols_too(self):
		self.assertEqual("Take the 🛑, +2🛡️", Screen("emoji").render("Take the {D}, +2{VP}"))
		self.assertEqual("Take the D, +2VP", Screen("plain").render("Take the {D}, +2{VP}"))

	def test_text_that_only_looks_like_an_amount_is_left_alone(self):
		screen = Screen("emoji")
		self.assertEqual("costs $3, 8D or 4D", screen.render("costs $3, 8D or 4D"), "not tokens, so not amounts")
		self.assertEqual("{X} {$a} {P", screen.render("{X} {$a} {P"), "an unknown token is shown as it is")

	def test_cards_with_the_same_dollar_cost_are_listed_most_debt_first(self):
		book = CardBook(["Engineer", "City Quarter"], events=["Wedding"])
		self.assertEqual(["City Quarter", "Engineer"], sorted(["Engineer", "City Quarter"], key=book.sort_key))

	def test_names_in_color(self):
		screen = Screen(colors=True)
		screen.book = CardBook(CARDS)
		self.assertEqual("\x1b[38;2;240;200;40mCopper\x1b[0m", screen.paint("Copper"))

	def test_rich_text_shows_cards_painted_and_players_by_name(self):
		screen = Screen(colors=True)
		screen.book = CardBook(CARDS)
		names = ["Ann", "Bob"].__getitem__
		self.assertEqual(f"Gain a {screen.paint("Copper")} or an {screen.paint("Estate")}", screen.rich("Gain a {card:Copper} or an {card:Estate}", names))
		self.assertEqual("Bob's hand, {$3}", screen.rich("{player:1}'s hand, {$3}", names), "amounts are left for line")
		self.assertEqual("Copper", Screen().rich("{card:Copper}", names), "plain with colors off")
		self.assertEqual("Copper or Bob", plain("{card:Copper} or {player:1}", names))

	def test_rich_text_marks_your_own_name(self):
		names = ["Ann", "Bob"].__getitem__
		self.assertEqual("*Bob gains a Curse, as Ann does", Screen().rich("{player:1} gains a {card:Curse}, as {player:0} does", names, you=1))
		screen = Screen(colors=True)
		self.assertEqual(f"{screen.own_name("Bob")}'s hand", screen.rich("{player:1}'s hand", names, you=1))
		self.assertNotEqual("Bob", screen.own_name("Bob"), "bold with colors on")
		self.assertEqual("Bob", screen.rich("{player:1}", names), "no one is marked with no seat given")

	def test_a_question_s_options_and_prompt_have_the_cards_they_mention_painted(self):
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		question = {"prompt": "Move your token to a pile"}
		client.show_options(["{card:Silver}", "{card:Copper}", "Skip"], question)
		text = "".join(shown)
		self.assertIn(client.screen.paint("Silver"), text)
		self.assertIn(client.screen.paint("Copper"), text)
		self.assertIn("Skip", text.replace(client.screen.paint("Silver"), "").replace(client.screen.paint("Copper"), ""))
		self.assertEqual("Gold: " + client.screen.paint("Silver"), client.prompt({"prompt": "Gold: {card:Silver}", "view": view(), "player": 0}, ask_from_json({"type": "option", "options": ["a"]})))

	def test_a_prompt_starts_with_what_s_asking_unless_it_names_it(self):
		client = Client(Screen(colors=True, write=lambda text: None), lambda: None)
		client.screen.book = CardBook(CARDS)
		ask = ask_from_json({"type": "option", "options": ["a"]})
		question = {"prompt": "Trash a card", "view": view(), "player": 0}
		self.assertEqual(client.screen.paint("Remodel") + ": Trash a card", client.prompt({**question, "asker": "Remodel"}, ask))
		self.assertEqual("Trash a card", client.prompt(question, ask), "the engine's own questions name nothing")
		named = {**question, "prompt": "Reveal {card:Moat}?", "asker": "Moat"}
		self.assertEqual("Reveal " + client.screen.paint("Moat") + "?", client.prompt(named, ask), "named once")

	def test_cards_to_put_back_in_an_order_are_painted(self):
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: "")
		client.screen.book = CardBook(CARDS)
		question = {"id": 1, "player": 0, "prompt": "Put these back on your deck in any order", "coffers": 0, "view": view()}
		ask = OrderAsk.from_json({"cards": [{"id": 1, "name": "Copper"}, {"id": 2, "name": "Estate"}]})
		client.order_cards(question, ask)
		text = "".join(shown)
		self.assertIn(client.screen.paint("Copper"), text)
		self.assertIn(client.screen.paint("Estate"), text)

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
		def line_of(name: str) -> str:
			return next(line for line in text.splitlines() if name in line)

		self.assertIn("\x1b[38;2;150;100;60mRuins", line_of("Ruins"), "the Ruins' color, though the pile is empty")
		self.assertIn("\x1b[38;2;240;200;40mSpoils", line_of("Spoils"))
		self.assertNotIn("\x1b[", line_of("Prizes"), "no one color for a pile of several cards")

	def test_an_open_pile_of_different_cards_lists_them_top_first_under_it(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		castles = ["Humble Castle", "Crumbling Castle", "Small Castle", "Small Castle"]
		table = dict(
			view(),
			supply=[{"name": "Castles", "top": {"id": 7, "name": "Humble Castle"}, "cost": {"coins": 3}, "size": 4, "notes": [], "cards": castles}],
		)
		client.show_supply(PlayerView.from_json(table))
		lines = "".join(shown).splitlines()
		pile_line = next(i for i, line in enumerate(lines) if "Castles" in line)
		self.assertIn("Humble Castle on top", lines[pile_line])
		self.assertEqual("Humble Castle, Crumbling Castle, Small Castle x2", lines[pile_line + 1].strip())

	def test_the_cards_command_colors_names(self):
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS)
		client.show_cards()
		self.assertIn("\x1b[38;2;240;200;40mCopper\x1b[0m", "".join(shown))

	def test_events_are_colored_like_actions(self):
		screen = Screen(colors=True)
		self.assertEqual(f"{screen.paint_types(["Action"], "Alms")}", screen.paint_event("Alms"))
		self.assertEqual("Alms", Screen().paint_event("Alms"))
		shown = []
		client = Client(Screen(colors=True, write=shown.append), lambda: None)
		client.screen.book = CardBook(CARDS, events=["Alms"])
		client.show_cards()
		self.assertIn("\x1b[38;2;160;160;160mAlms\x1b[0m", "".join(shown))
		# And in the kingdom the welcome shows.
		shown.clear()
		client.show_setup({"events": ["Alms"]})
		self.assertIn("\x1b[38;2;160;160;160mAlms\x1b[0m $0", "".join(shown))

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

	def test_amounts_are_replied_as_typed(self):
		typed = iter(["1p", "pass"])
		client = Client(Screen(write=lambda _: None), lambda: next(typed))
		client.screen.book = CardBook(CARDS)

		def ask(ask: dict) -> dict:
			return client.handle({"type": "question", "id": 1, "player": 0, "prompt": "?", "coffers": 0, "ask": ask, "view": view()})

		self.assertEqual({"coins": 1, "potions": 1}, {k: v for k, v in ask({"type": "payment", "coins": 3, "potions": 1}).items() if k in ("coins", "potions")})
		self.assertEqual({"type": "amount", "amount": None}, {k: v for k, v in ask({"type": "amount", "least": 0, "most": 40, "canPass": True}).items() if k in ("type", "amount")})

	def test_shelters_are_red_and_ruins_brown(self):
		screen = Screen(colors=True)
		screen.book = CardBook(["Hovel", "Ruined Village"])
		self.assertEqual("\x1b[38;2;225;70;60mHovel\x1b[0m", screen.paint("Hovel"))
		self.assertEqual("\x1b[38;2;150;100;60mRuined Village\x1b[0m", screen.paint("Ruined Village"))

	def test_repeated_lines_are_counted(self):
		self.assertEqual(["a x3", "b", "a"], collapse_repeats(["a", "a", "a", "b", "a"]))

	def test_a_players_bonuses_in_a_row_are_one_line(self):
		self.assertEqual(
			["Bob plays Festival", ". Bob gets +2 Actions, +1 Buy, +$2", ". You get +1 Action", ". Bob gets +$1"],
			join_bonuses([
				"Bob plays Festival", ". Bob gets +2 Actions", ". Bob gets +1 Buy", ". Bob gets +$2",
				". You get +1 Action", ". Bob gets +$1",
			]),
		)
		# Only at the same place in the log's tree: the second is a play's, under it.
		self.assertEqual(2, len(join_bonuses(["Bob gets +1 Action", ". Bob gets +$1"])))


class Columns(unittest.TestCase):
	"""Columns side by side, each row's text lined up whether it has a number or not; one under another when too wide."""

	COLUMNS = [Column("HAND", [(1, "Village"), (12, "Smithy"), (None, "Copper x2")]), Column("IN PLAY", [(None, "Militia")])]

	def test_side_by_side(self):
		lines = Screen(width=80).columns(self.COLUMNS)
		self.assertEqual(4, len(lines))
		self.assertEqual({lines[0].index("HAND"), lines[3].index("Copper")}, {lines[1].index("Village")}, "titles and unnumbered rows line up")
		self.assertEqual(lines[0].index("IN PLAY"), lines[1].index("Militia"))
		self.assertIn("12) Smithy", lines[2])

	def test_one_under_another_when_they_dont_fit(self):
		lines = Screen(width=20).columns(self.COLUMNS)
		self.assertTrue(all("HAND" not in line or "IN PLAY" not in line for line in lines))
		self.assertGreater(len(lines), 4)
		self.assertTrue(all(len(line) <= 20 for line in lines))


class CardTable(unittest.TestCase):
	"""The 'cards' table: name and cost over the types, the text beside them, wrapped to fit the screen."""

	def table(self, names: list[str], width: int, symbols: str = "plain") -> list[str]:
		screen = Screen(symbols=symbols, width=width)
		screen.book = CardBook(names)
		return [screen.render(line) for line in screen.card_table([(name, name) for name in names])]

	def test_the_text_wraps_in_its_column_within_the_screen(self):
		lines = self.table(["Masquerade", "Village"], 60)
		self.assertTrue(lines_with_all(lines[0], "Masquerade", "$3", "+2 Cards"), lines)
		self.assertTrue(lines[1].strip().startswith("Action"), "the types under the name")
		start = lines[0].index("+2 Cards")
		texts = lines[1:lines.index(next(line for line in lines if "Village" in line))]
		self.assertGreater(len(texts), 2, "Masquerade's text takes several lines")
		self.assertTrue(all(len(line) <= 60 for line in lines), lines)
		self.assertTrue(all(line[start - 1] == " " and line[start] != " " for line in texts), "each lined up with the first")
		self.assertTrue(lines_with_all(lines[-2], "Village", "+1 Card, +2 Actions"), "bonuses together")

	def test_types_go_two_to_a_line(self):
		lines = self.table(["Philosopher's Stone", "Bridge Troll"], 70)  # a long name, for room for two types under it
		troll = next(i for i, line in enumerate(lines) if "Bridge Troll" in line)
		types = [line.strip().split("  ")[0] for line in lines[troll + 1:troll + 3]]
		self.assertEqual(["Action-Duration-", "Attack"], types, lines)
		name_at = lines[troll].index("Bridge Troll")
		self.assertTrue(all(line.index(types[i]) == name_at + 2 for i, line in enumerate(lines[troll + 1:troll + 3])), "indented under the name")
		self.assertEqual(["Action-Duration-", "Attack"], split_types(["Action", "Duration", "Attack"], 40), "two at most, however wide")
		self.assertEqual(["Action-", "Duration-", "Attack"], split_types(["Action", "Duration", "Attack"], 12), "fewer if they don't fit")

	def test_lines_up_with_emoji_and_keeps_a_card_named_whole(self):
		lines = self.table(["Baron", "Estate"], 60, symbols="emoji")
		def shown(line: str) -> str:  # an emoji is two columns wide
			return "".join(char + (" " if ord(char) > 0xFFFF else "") for char in line)
		starts = {shown(line).index(text) for line, text in zip(lines, ["+1 Buy", "You may"])}
		self.assertEqual(1, len(starts), lines)
		self.assertFalse(any(line.rstrip().endswith("an") for line in lines), "'an Estate' isn't split from its card")

	def test_no_narrower_than_the_least_on_a_narrow_screen(self):
		lines = self.table(["Masquerade"], 20)
		self.assertTrue(any(len(line) > 20 for line in lines), "the text still has room to be read")


def lines_with_all(line: str, *words: str) -> bool:
	return all(word in line for word in words)
