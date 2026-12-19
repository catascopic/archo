"""The Supply's numbers, the same all game."""

import unittest

from dominion_client.messages import PlayerView
from dominion_client.parsing import BadInput
from dominion_client.screen import CardBook
from dominion_client.supply import pick_slot, supply_numbers, supply_slots

from .fixtures import view


def table(*names, empty=()):
	piles = [
		{"name": name, "top": None if name in empty else {"id": i, "name": "Survivors" if name == "Ruins" else name}, "size": 0 if name in empty else 10, "notes": []}
		for i, name in enumerate(names)
	]
	return PlayerView.from_json(dict(view(), supply=piles))


class Numbers(unittest.TestCase):
	def test_the_basic_cards_keep_their_numbers_and_the_kingdom_starts_at_11_cheapest_first(self):
		numbers = supply_numbers(table("Witch", "Copper", "Village", "Curse", "Colony", "Cellar", "Province"), CardBook([]))
		self.assertEqual({"Copper": 1, "Curse": 7, "Province": 6, "Colony": 10, "Cellar": 11, "Village": 12, "Witch": 13}, numbers)

	def test_the_bane_then_ruins_then_the_events_follow_the_kingdom(self):
		book = CardBook([], ["Alms"])
		numbers = supply_numbers(table("Ruins", "Moat", "Witch", "Village", "Copper"), book, bane="Moat")
		self.assertEqual([11, 12, 13, 14, 15], [numbers[name] for name in ["Village", "Witch", "Moat", "Ruins", "Alms"]])

	def test_a_used_up_pile_keeps_its_place(self):
		book = CardBook([])
		self.assertEqual(supply_numbers(table("Village", "Cellar"), book), supply_numbers(table("Village", "Cellar", empty=["Cellar"]), book))


class Picking(unittest.TestCase):
	def setUp(self):
		book = CardBook([])
		self.view = table("Copper", "Silver", "Smithy", "Sentry", "Cellar", empty=["Cellar"])
		self.slots = supply_slots(self.view, book, supply_numbers(self.view, book))
		self.numbers = {slot.name: slot.number for slot in self.slots}

	def pick(self, word, *choosable):
		return pick_slot(word, self.slots, {self.numbers[name] for name in choosable}).name

	def test_by_number_or_name_or_its_start(self):
		self.assertEqual("Silver", self.pick("2", "Silver"))
		self.assertEqual("Silver", self.pick("sil", "Silver"))
		self.assertEqual("Smithy", self.pick(str(self.numbers["Smithy"]), "Smithy"))

	def test_a_start_that_fits_several_takes_the_one_that_can_be_chosen(self):
		self.assertEqual("Sentry", self.pick("s", "Sentry", "Copper"))
		with self.assertRaises(BadInput):
			self.pick("s", "Sentry", "Silver")

	def test_one_that_cant_be_chosen_is_refused(self):
		for word in ["1", "copper", "cellar", "99"]:
			with self.subTest(word=word), self.assertRaises(BadInput):
				self.pick(word, "Silver")

	def test_a_pile_of_different_cards_is_shown_as_its_top_card_and_picked_by_either_name(self):
		book = CardBook([])
		view = table("Copper", "Ruins", "Smithy")
		slots = supply_slots(view, book, supply_numbers(view, book))
		ruins = next(slot for slot in slots if slot.name == "Ruins")
		self.assertEqual("Survivors", ruins.shown_name)
		for word in ["survivors", "ruins", "surv"]:
			with self.subTest(word=word):
				self.assertIs(ruins, pick_slot(word, slots, {ruins.number}))
		empty = table("Ruins", empty=["Ruins"])
		self.assertEqual("Ruins", supply_slots(empty, book, supply_numbers(empty, book))[0].shown_name, "with no top card, the pile's name")

