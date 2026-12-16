"""The client's own wording of a question, from what the server says it is."""

import unittest

from dominion_client.messages import Cost, PlayerView, ask_from_json
from dominion_client.prompts import cost_tokens, worded

from .fixtures import view


def cards_ask(wording, purpose="TRASH", zone="HAND", optional=False, owner=0, name=None):
	return ask_from_json({
		"type": "cards", "purpose": purpose, "min": 0, "max": 1, "optional": optional, "options": [],
		"zone": {"kind": zone, "name": name or zone.lower(), "owner": owner}, "wording": wording,
	})


def say(ask, seat=0, the_view=None, cost_of=lambda name: None):
	made = worded(ask, PlayerView.from_json(the_view or view()), seat, cost_of)
	return None if made is None else made[0]


class CardChoices(unittest.TestCase):
	def test_what_is_allowed_is_worded_from_its_parts(self):
		def prompt(allowed, low=1, high=1, **more):
			return say(cards_ask({"allowed": allowed, "min": low, "max": high, **more}, zone="HAND", name="hand"))

		self.assertEqual("Trash a card from your hand", prompt({}))
		self.assertEqual("Trash a Treasure other than Copper from your hand", prompt({"types": ["Treasure"], "except": ["Copper"]}))
		self.assertEqual("Trash an Action or Treasure from your hand", prompt({"types": ["Action", "Treasure"]}))
		self.assertEqual("Trash a non-Victory card from your hand", prompt({"notType": "Victory"}))
		self.assertEqual("Trash a Silver or Gold from your hand", prompt({"names": ["Silver", "Gold"]}))
		self.assertEqual("Trash a card from the Knights pile from your hand", prompt({"pile": "Knights"}))
		self.assertEqual("Trash an Action card that isn't a Command or Duration from your hand", prompt({"types": ["Action"], "exceptTypes": ["Command", "Duration"]}))
		self.assertEqual("Trash a card costing up to {$4} from your hand", prompt({"costs": [{"relation": "upTo", "limit": {"coins": 4}}]}))
		self.assertEqual("Trash a card costing less than {$5}{P} from your hand", prompt({"costs": [{"relation": "lessThan", "limit": {"coins": 5, "potions": 1}}]}))
		self.assertEqual("Trash a card costing from {$3} to {$6} from your hand", prompt({"costs": [{"relation": "between", "low": 3, "high": 6}]}))
		self.assertEqual("Trash a card that wasn't named this turn from your hand", prompt({"where": ["that wasn't named this turn"]}))

	def test_how_many_is_worded_from_the_counts(self):
		def prompt(low, high, optional=False):
			return say(cards_ask({"allowed": {"names": ["Copper"]}, "min": low, "max": high}, optional=optional, purpose="DISCARD"))

		self.assertEqual("Discard 2 Coppers from your hand", prompt(2, 2))
		self.assertEqual("You may discard a Copper from your hand", prompt(0, 1), "a choice of none or one is a may")
		self.assertEqual("You may discard up to 3 Coppers from your hand", prompt(0, 3, optional=True))
		self.assertEqual("You may discard any number of Coppers from your hand", prompt(0, None, optional=True))
		self.assertEqual("Discard at least 1 Coppers from your hand", prompt(1, None))
		self.assertEqual("Discard 2 to 4 Coppers from your hand", prompt(2, 4))
		self.assertEqual("You may discard 2 Coppers from your hand", prompt(2, 2, optional=True))

	def test_the_purpose_gives_the_verb_and_what_follows(self):
		allowed = {"allowed": {}, "min": 1, "max": 1}
		self.assertEqual("Put a card from your hand onto your deck", say(cards_ask(allowed, purpose="TOP_DECK")))
		self.assertEqual("Return a card from your hand to the Supply", say(cards_ask(allowed, purpose="RETURN_TO_SUPPLY")))
		self.assertEqual("Choose a card from your hand for Bob to discard", say(cards_ask(dict(allowed, doneBy="Bob"), purpose="DISCARD_FOR_OPPONENT")))
		self.assertEqual("Trash a card from your hand for +{$1}", say(cards_ask(dict(allowed, suffix="for +{$1}"))))
		self.assertEqual("Play a card from your hand", say(cards_ask(dict(allowed, verb="Play"))))
		self.assertEqual("Gain a card to your hand", say(cards_ask(dict(allowed, to="hand"), purpose="GAIN", zone="SUPPLY")))
		self.assertEqual("Gain a card onto your deck", say(cards_ask(dict(allowed, to="deck"), purpose="GAIN", zone="SUPPLY")))
		self.assertEqual("Gain a card", say(cards_ask(allowed, purpose="GAIN", zone="SUPPLY")))

	def test_where_the_cards_are_is_said_for_the_zones_a_prompt_names(self):
		allowed = {"allowed": {}, "min": 1, "max": 1}
		self.assertEqual("Trash a card from the trash", say(cards_ask(allowed, zone="TRASH", owner=None)))
		self.assertEqual("Trash a card from Bot's discard pile", say(cards_ask(allowed, zone="DISCARD", owner=1, name="discard pile")))
		self.assertEqual("Trash a card from the Supply", say(cards_ask(allowed, zone="SUPPLY", owner=None)))
		self.assertEqual("Trash a card you revealed", say(cards_ask(allowed, zone="MOMENTARY", name="revealed")))
		self.assertEqual("Trash a card you're looking at", say(cards_ask(allowed, zone="MOMENTARY", name="looking at")))
		self.assertEqual("Trash a card", say(cards_ask(allowed, zone="MAT", name="Island mat")))

	def test_the_servers_words_are_kept_where_a_card_wrote_them_or_the_cards_are_in_several_zones(self):
		self.assertIsNone(say(ask_from_json({"type": "cards", "purpose": "BUY", "min": 0, "max": 1, "optional": True, "options": []})))
		mixed = ask_from_json({
			"type": "cards", "purpose": "TRASH", "min": 1, "max": 1, "optional": False, "wording": {"allowed": {}, "min": 1, "max": 1},
			"options": [
				{"id": 1, "name": "Raze", "zone": {"kind": "PLAY", "name": "play", "owner": 0}},
				{"id": 2, "name": "Copper", "zone": {"kind": "HAND", "name": "hand", "owner": 0}},
			],
		})
		self.assertIsNone(say(mixed))


class OtherQuestions(unittest.TestCase):
	def test_a_yes_or_no_about_a_card_is_worded_from_the_purpose_and_card(self):
		ask = ask_from_json({"type": "yesNo", "purpose": "TRASH", "card": {"id": 1, "name": "Mining Village"}})
		self.assertEqual("Trash Mining Village?", say(ask))
		ask = ask_from_json({"type": "yesNo", "purpose": "TOP_DECK", "card": {"id": 1, "name": "Treasury"}})
		self.assertEqual("Put Treasury onto your deck?", say(ask))

	def test_a_yes_or_no_that_isnt_about_a_card_is_worded_by_the_card_asking(self):
		def option(card):
			return ask_from_json({"type": "option", "options": ["Yes", "No"], "keys": [
				{"kind": "yesNo", "name": "yes", "card": card}, {"kind": "yesNo", "name": "no", "card": card}]})

		self.assertEqual("Put your deck into your discard pile?", say(option("Chancellor")))
		self.assertIsNone(say(option("Some Future Card")), "a card the client has no words for: the server's")

	def test_a_name_is_worded_from_why_and_the_card(self):
		def ask(why, card):
			return ask_from_json({"type": "name", "why": why, "about": 0, "suggestions": [], "card": card})

		self.assertEqual("Name a card for Journeyman to skip", say(ask("SKIP", "Journeyman")))
		self.assertEqual("Name a card, hoping it's your top card", say(ask("GUESS", "Wishing Well")))
		self.assertEqual("Name a card Max can't gain with War Chest", say(ask("BLOCK_GAIN", "War Chest")))
		self.assertIsNone(say(ask("SKIP", None)))

	def test_amounts_and_payments_are_worded_from_their_purpose(self):
		coffers = ask_from_json({"type": "amount", "least": 0, "most": 3, "purpose": "spendCoffers"})
		self.assertEqual("Spend how many Coffers?", say(coffers))
		debt = ask_from_json({"type": "amount", "least": 0, "most": 3, "purpose": "payDebt"})
		with_coins = view(debt=5)
		with_coins["turn"]["coins"] = 3
		self.assertEqual("Pay off how much Debt? (you have 5 Debt and {$3})", say(debt, the_view=with_coins))
		self.assertIsNone(say(ask_from_json({"type": "amount", "least": 0, "most": 40, "canPass": True, "purpose": "bid"})), "what a bid is for isn't said")
		with_coins["turn"]["coins"] = 3
		pay = ask_from_json({"type": "payment", "coins": 2, "potions": 0, "subject": {"id": 1, "name": "Gold"}})
		self.assertEqual("Overpay for Gold? (it costs {$6}; you have {$3})", say(pay, the_view=with_coins, cost_of=lambda name: Cost(6)))

	def test_a_cost_is_written_in_tokens(self):
		self.assertEqual("{$4}", cost_tokens(Cost(4)))
		self.assertEqual("{$0}", cost_tokens(Cost()))
		self.assertEqual("{$4}{P}", cost_tokens(Cost(4, 1)))
		self.assertEqual("{D8}", cost_tokens(Cost(0, 0, 8)))
		self.assertEqual("{$4} {D3}", cost_tokens(Cost(4, 0, 3)))


if __name__ == "__main__":
	unittest.main()
