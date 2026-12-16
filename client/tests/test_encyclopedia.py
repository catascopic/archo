"""The encyclopedia of cards the client reads, and what it says in the game."""

import unittest

from dominion_client.client import Client
from dominion_client.encyclopedia import Encyclopedia, default, slug_of
from dominion_client.messages import Cost, PlayerView
from dominion_client.screen import CardBook, Screen

from .fixtures import CARDS, view

SETS = [
	{"set": "Base", "cards": [{"name": "Moat", "cost": {"coins": 2}, "types": ["Action", "Reaction"], "text": ["+2 Cards", "When another player plays an Attack card, ..."]}],
	 "removed": {"cards": [{"name": "Chancellor", "cost": {"coins": 3}, "types": ["Action"], "text": ["+{$2}"]}]}},
	{"set": "Dark Ages", "cards": [{"name": "Sir Michael", "cost": {"coins": 5}, "types": ["Action", "Attack", "Knight"], "pile": "Knights", "text": ["x"]}]},
	{"set": "Empires", "landmarks": [{"name": "Wall", "types": ["Landmark"], "text": ["-1{VP} per card after 15."]}]},
]


class Reading(unittest.TestCase):
	def test_an_entry_is_found_by_name_in_whichever_part_of_a_set_it_is(self):
		book = Encyclopedia(SETS)
		self.assertEqual(Cost(coins=2), book.cost("Moat"))
		self.assertEqual(("Action", "Reaction"), book.types("Moat"))
		self.assertEqual(["+2 Cards", "When another player plays an Attack card, ..."], book.text("Moat"))
		self.assertEqual(Cost(coins=3), book.cost("Chancellor"), "a card its 2nd edition removed")
		self.assertEqual("Knights", book.pile("Sir Michael"))
		self.assertIsNone(book.pile("Moat"))
		self.assertIsNone(book.cost("Wall"), "a Landmark has no cost")
		self.assertEqual(("Landmark",), book.types("Wall"))
		self.assertIn("Wall", book)

	def test_what_is_not_in_it_is_nothing(self):
		book = Encyclopedia(SETS)
		self.assertEqual(((), [], None), (book.types("Nope"), book.text("Nope"), book.cost("Nope")))
		self.assertNotIn("Nope", book)

	def test_the_one_that_comes_with_the_client_has_the_games_cards(self):
		book = default()
		self.assertEqual(Cost(coins=6, ), book.cost("Border Village"))
		self.assertEqual(Cost(coins=4, potions=0, debt=3), book.cost("Wedding"))
		self.assertEqual(("Action", "Attack", "Knight"), book.types("Sir Michael")[:3])
		self.assertEqual(["+4 Cards\n+1 Buy\nEach other player draws a card."], book.text("Council Room"))
		self.assertEqual(Cost(coins=3, potions=1), book.cost("Familiar"))

	def test_a_slug_is_made_from_the_name_as_the_server_would(self):
		self.assertEqual("council_room", slug_of("Council Room"))
		self.assertEqual("kings_castle", slug_of("King's Castle"))
		self.assertEqual("ill_gotten_gains", slug_of("Ill-Gotten Gains"))


class InTheGame(unittest.TestCase):
	def test_a_cost_is_the_printed_one_unless_the_view_says_it_is_different_now(self):
		book = CardBook(CARDS)
		self.assertEqual(Cost(coins=4), book.cost("Smithy"))
		table = PlayerView.from_json(dict(view(), costsNow={"Smithy": {"coins": 3}, "Copper": {"coins": 0}}))
		self.assertEqual({"Smithy": Cost(coins=3), "Copper": Cost(coins=0)}, table.costs_now)
		book.costs_now = table.costs_now
		self.assertEqual(Cost(coins=3), book.cost("Smithy"))
		self.assertEqual(Cost(coins=0), book.cost("Copper"))
		self.assertEqual(Cost(coins=4), book.printed_cost("Smithy"), "the 'cards' list stays with what's printed")
		self.assertEqual({}, PlayerView.from_json(view()).costs_now)

	def test_each_question_sets_the_costs_from_its_view(self):
		client = Client(Screen(write=lambda _: None), lambda: "")
		client.screen.book = CardBook(CARDS)
		question = {"type": "question", "id": 1, "player": 0, "prompt": "Play Estate?", "coffers": 0,
					"ask": {"type": "yesNo", "purpose": "PLAY", "card": {"id": 3, "name": "Estate"}}, "view": dict(view(), costsNow={"Estate": {"coins": 1}})}
		client.handle(question)
		self.assertEqual(Cost(coins=1), client.book.cost("Estate"))
		client.handle(dict(question, view=view()))
		self.assertEqual(Cost(coins=2), client.book.cost("Estate"), "back to the printed cost")

	def test_a_pile_that_isnt_a_card_is_in_the_encyclopedia_too(self):
		book = CardBook(["Smithy"])
		self.assertEqual(Cost(coins=5), book.cost("Knights"))
		self.assertEqual(["Action", "Attack", "Knight"], list(book.types("Knights")))
		self.assertIn("Ten different Knights", book.summary("Knights"))
		self.assertTrue(book.knows("Knights"))
		self.assertEqual(Cost(coins=3), book.cost("Castles"))
		self.assertEqual("Ruins", default().pile("Survivors"))
		self.assertIsNone(book.cost("Ruins"), "the Ruins have no cost of their own")
		self.assertEqual("+3 Cards", book.summary("Smithy"))
