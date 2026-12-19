"""What's typed, read as answers."""

import unittest

from dominion_client.parsing import (
	BadInput, forced_answer, parse_amount, parse_cards, parse_name, parse_options, parse_order, parse_payment, pick_index, range_hint,
)

from .fixtures import card, cards_ask, grouped_by_name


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
		with self.assertRaisesRegex(BadInput, "Only 1 Estate"):
			parse_cards("estate estate", groups, ask, False)
		with self.assertRaisesRegex(BadInput, "Choose between 0 and 2"):
			parse_cards("1 1 2", groups, ask, False)
		with self.assertRaisesRegex(BadInput, "can't choose them all"):
			parse_cards("all", groups, ask, False)

	def test_a_rule_of_different_names_refuses_a_second_copy_and_all_while_there_is_one(self):
		options = [card(1, "Silver"), card(2, "Silver"), card(3, "Smithy")]
		groups = grouped_by_name(options)
		ask = cards_ask(options, purpose="GAIN", rule="differentNames")
		with self.assertRaisesRegex(BadInput, "Silver is chosen twice, but the cards must have different names"):
			parse_cards("silver silver", groups, ask, False)
		with self.assertRaisesRegex(BadInput, "can't choose them all"):
			parse_cards("all", groups, cards_ask(options, high=3, rule="differentNames"), False)
		self.assertEqual([3, 1], [o.id for o in parse_cards("smithy silver", groups, ask, False)])

	def test_a_rule_the_client_does_not_know_is_left_to_the_server(self):
		options = [card(1, "Silver"), card(2, "Silver")]
		ask = cards_ask(options, rule="someNewRule")
		self.assertEqual([1, 2], [o.id for o in parse_cards("silver silver", grouped_by_name(options), ask, False)])

	def test_enter_is_none_or_all(self):
		options = [card(1, "Copper"), card(2, "Silver")]
		groups = grouped_by_name(options)
		self.assertEqual([], parse_cards("", groups, cards_ask(options), False))
		with self.assertRaisesRegex(BadInput, "Choose exactly 1"):
			parse_cards("", groups, cards_ask(options, low=1, high=1), False)
		self.assertEqual([], parse_cards("", groups, cards_ask(options, low=1, high=1, optional=True), False))
		# Playing Treasures: Enter plays them all, and "done" (or 0) stops.
		play = cards_ask(options, low=0, high=2, purpose="PLAY")
		self.assertEqual([1, 2], [o.id for o in parse_cards("", groups, play, True)])
		self.assertEqual([], parse_cards("done", groups, play, True))
		self.assertEqual([], parse_cards("0", groups, play, True), "0 stops too")

	def test_enter_leaves_spoils_in_hand_but_naming_it_plays_it(self):
		options = [card(1, "Copper"), card(2, "Spoils")]
		groups = grouped_by_name(options)
		play = cards_ask(options, low=0, high=2, purpose="PLAY")
		self.assertEqual([1], [o.id for o in parse_cards("", groups, play, True)])
		self.assertEqual([2], [o.id for o in parse_cards("spoils", groups, play, True)])
		self.assertEqual([1, 2], [o.id for o in parse_cards("all", groups, play, True)])
		self.assertTrue(all(word in range_hint(play, True) for word in ("Enter", "Spoils", "done")), "what Enter does, about Spoils, and how to stop")
		# With only Spoils left, Enter plays nothing.
		only = cards_ask([card(2, "Spoils")], low=0, high=1, purpose="PLAY")
		self.assertEqual([], parse_cards("", grouped_by_name(only.options), only, True))
		self.assertTrue(all(word in range_hint(only, True) for word in ("Enter", "Spoils")))

	def test_enter_leaves_cursed_gold_in_hand_too(self):
		options = [card(1, "Copper"), card(2, "Cursed Gold")]
		play = cards_ask(options, low=0, high=2, purpose="PLAY")
		self.assertEqual([1], [o.id for o in parse_cards("", grouped_by_name(options), play, True)])
		self.assertEqual([2], [o.id for o in parse_cards("cursed", grouped_by_name(options), play, True)])
		self.assertIn("Cursed Gold", range_hint(play, True))

	def test_enter_plays_only_the_treasures_a_list_names(self):
		options = [card(1, "Copper"), card(2, "Bank"), card(3, "Platinum")]
		groups = grouped_by_name(options)
		play = cards_ask(options, low=0, high=3, purpose="PLAY")
		plays = {"Copper", "Silver", "Gold", "Platinum"}
		self.assertEqual([1, 3], [o.id for o in parse_cards("", groups, play, True, None, plays)])
		self.assertEqual([2], [o.id for o in parse_cards("bank", groups, play, True, None, plays)])
		self.assertIn("Bank", range_hint(play, True, plays))
		# With nothing on offer that it plays, Enter plays nothing, which stops.
		only = cards_ask([card(2, "Bank")], low=0, high=1, purpose="PLAY")
		self.assertEqual([], parse_cards("", grouped_by_name(only.options), only, True, None, plays))
		# Naming Cursed Gold in the list makes Enter play it.
		gold = [card(1, "Cursed Gold")]
		ask = cards_ask(gold, low=0, high=1, purpose="PLAY")
		self.assertEqual([1], [o.id for o in parse_cards("", grouped_by_name(gold), ask, True, None, {"Cursed Gold"})])

	def test_enter_plays_crown_before_the_treasures_it_could_play_twice(self):
		options = [card(1, "Gold"), card(2, "Crown"), card(3, "Copper")]
		play = cards_ask(options, low=0, high=3, purpose="PLAY")
		self.assertEqual([2, 1, 3], [o.id for o in parse_cards("", grouped_by_name(options), play, True)])

	def test_no_real_choice_is_answered_without_asking(self):
		options = [card(1, "Copper"), card(2, "Copper")]
		groups = grouped_by_name(options)
		self.assertEqual([1], [o.id for o in forced_answer(cards_ask(options, 1, 1), groups)])
		self.assertEqual([1, 2], [o.id for o in forced_answer(cards_ask(options, 2, 2), groups)])
		self.assertIsNone(forced_answer(cards_ask(options, 1, 1, optional=True), groups), "declining is a choice")
		self.assertIsNone(forced_answer(cards_ask(options + [card(3, "Estate")], 1, 1), grouped_by_name(options + [card(3, "Estate")])))

	def test_the_range_hint_says_how_many_and_whether_enter_picks_none(self):
		options = [card(1, "Copper"), card(2, "Silver"), card(3, "Estate")]
		self.assertIn("Enter", range_hint(cards_ask(options, 0, 1), False))
		up_to_two = range_hint(cards_ask(options, 0, 2), False)
		self.assertIn("2", up_to_two)
		self.assertIn("Enter", up_to_two)
		exactly_two = range_hint(cards_ask(options, 2, 2), False)
		self.assertIn("2", exactly_two)
		self.assertNotIn("Enter", exactly_two, "none isn't an answer")
		self.assertIn("Enter", range_hint(cards_ask(options, 1, 1, optional=True), False), "declining is")

	def test_payments_are_typed_as_written_up_to_the_most_in_each(self):
		self.assertEqual((0, 0), parse_payment("", 2, 1), "Enter is none")
		self.assertEqual((2, 0), parse_payment("2", 2, 1))
		self.assertEqual((2, 0), parse_payment("$2", 2, 1))
		self.assertEqual((0, 1), parse_payment("p", 2, 1))
		self.assertEqual((1, 1), parse_payment("1P", 2, 1))
		for beyond in ("3", "PP", "$", "x"):
			with self.assertRaises(BadInput, msg=beyond):
				parse_payment(beyond, 2, 1)

	def test_numbers_in_range_and_passing_only_where_allowed(self):
		self.assertEqual(0, parse_amount("", 0, 3, False), "Enter is the least")
		self.assertEqual(3, parse_amount("3", 0, 3, False))
		with self.assertRaises(BadInput):
			parse_amount("4", 0, 3, False)
		with self.assertRaises(BadInput):
			parse_amount("pass", 0, 3, False)
		self.assertIsNone(parse_amount("", 0, 40, True), "Enter passes")
		self.assertIsNone(parse_amount("pass", 0, 40, True))
		self.assertEqual(0, parse_amount("0", 0, 40, True), "bidding 0 isn't passing")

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
