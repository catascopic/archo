"""The server's messages, read as classes."""

import unittest
from dataclasses import FrozenInstanceError

from dominion_client.messages import (
	AmountAsk, BadMessage, BuyAsk, CardsAsk, Cost, NameAsk, OfferedCard, OptionAsk, OptionsAsk, OrderAsk, PaymentAsk, PhraseRef, PileInfo, PlayerView, YesNoAsk,
	ask_from_json,
)

from .fixtures import card, card_ask, offered, view


class ReadingMessages(unittest.TestCase):
	"""The server's JSON objects as dataclasses: every field it always sends is needed, any others are ignored."""

	def test_an_offered_card_is_read_with_its_zone(self):
		offered_card = OfferedCard.from_json({"id": 7, "name": "Smithy", "zone": {"kind": "HAND", "name": "hand", "owner": 1}})
		self.assertEqual((7, "Smithy"), (offered_card.id, offered_card.name))
		self.assertEqual(("HAND", "hand", 1), (offered_card.zone.kind, offered_card.zone.name, offered_card.zone.owner))
		supply = OfferedCard.from_json({"id": 8, "name": "Silver", "zone": {"kind": "SUPPLY", "name": "the Supply"}})
		self.assertIsNone(supply.zone.owner, "a zone nobody owns has no owner")

	def test_they_are_frozen_and_equal_by_value(self):
		first, second = card(1, "Copper"), card(1, "Copper")
		self.assertEqual(first, second)
		self.assertEqual(first.zone, second.zone)
		self.assertEqual(1, len({first.zone, second.zone}), "a zone can be used as a dictionary key")
		with self.assertRaises(FrozenInstanceError):
			first.name = "Gold"  # type: ignore[misc]

	def test_a_missing_field_is_an_error_but_an_extra_one_is_not(self):
		with self.assertRaisesRegex(BadMessage, "offered card from the server has no 'name'"):
			OfferedCard.from_json({"id": 1, "zone": {"kind": "HAND", "name": "hand"}})
		with self.assertRaisesRegex(BadMessage, "zone from the server has no 'kind'"):
			OfferedCard.from_json({"id": 1, "name": "Copper", "zone": {"name": "hand"}})
		extra = OfferedCard.from_json({"id": 1, "name": "Copper", "zone": {"kind": "HAND", "name": "hand"}, "colour": "red"})
		self.assertEqual("Copper", extra.name)

	def test_a_pile_has_an_optional_top_and_types(self):
		used_up = PileInfo.from_json({"name": "Spoils", "top": None, "size": 0, "notes": ["not in the Supply"], "cards": [], "types": ["Treasure"]})
		self.assertIsNone(used_up.top)
		self.assertEqual(("Treasure",), used_up.types)
		self.assertEqual(("not in the Supply",), used_up.notes)
		full = PileInfo.from_json({"name": "Silver", "top": {"id": 50, "name": "Silver"}, "size": 40, "notes": []})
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

	def test_a_cards_question_says_what_its_prompt_is_worded_from(self):
		ask = ask_from_json({
			"type": "cards", "purpose": "TRASH", "options": [offered(1, "Copper")], "min": 0, "max": 1, "optional": False,
			"wording": {
				"allowed": {"types": ["Treasure"], "except": ["Copper"], "costs": [{"relation": "upTo", "limit": {"coins": 4}}]},
				"min": 0, "max": 1, "suffix": {"of": "Hamlet", "key": "FOR_ACTION"}, "doneBy": "Bob", "to": "hand",
			},
		})
		wording = ask.wording
		self.assertEqual(("Treasure",), wording.allowed.types)
		self.assertEqual(("Copper",), wording.allowed.except_)
		self.assertEqual(("upTo", Cost(coins=4)), (wording.allowed.costs[0].relation, wording.allowed.costs[0].limit))
		self.assertEqual((0, 1, PhraseRef("Hamlet", "FOR_ACTION"), "Bob", "hand"), (wording.min, wording.max, wording.suffix, wording.done_by, wording.to))
		self.assertEqual(((), (), None, None), (wording.allowed.except_types, wording.allowed.where, wording.allowed.names, wording.allowed.not_type))

	def test_a_question_says_where_all_its_cards_are_once(self):
		hand = {"kind": "HAND", "name": "hand", "owner": 0}
		discard = {"kind": "DISCARD", "name": "discard pile", "owner": 0}
		bare = lambda id_, name, zone=None: dict({"id": id_, "name": name}, **({"zone": zone} if zone else {}))
		ask = ask_from_json({"type": "cards", "purpose": "TRASH", "min": 0, "max": 1, "optional": False, "zone": hand,
			"options": [bare(1, "Copper"), bare(2, "Estate")]})
		self.assertEqual(["HAND", "HAND"], [option.zone.kind for option in ask.options])
		mixed = ask_from_json({"type": "cards", "purpose": "TRASH", "min": 0, "max": 1, "optional": False,
			"options": [bare(1, "Copper", hand), bare(2, "Estate", discard)]})
		self.assertEqual(["HAND", "DISCARD"], [option.zone.kind for option in mixed.options])
		buy = ask_from_json({"type": "buy", "events": [], "zone": {"kind": "SUPPLY", "name": "Supply"}, "cards": [bare(5, "Silver")]})
		self.assertEqual("SUPPLY", buy.cards[0].zone.kind)

	def test_a_name_question_says_which_card_is_asking(self):
		ask = ask_from_json({"type": "name", "why": "SKIP", "about": 0, "suggestions": ["Copper"], "card": "Journeyman"})
		self.assertEqual(("SKIP", "Journeyman"), (ask.why, ask.card))
		self.assertIsNone(ask_from_json({"type": "name", "why": "SKIP", "about": 0, "suggestions": []}).card)

	def test_an_amount_question_says_what_it_is_for(self):
		bid = ask_from_json({"type": "amount", "least": 3, "most": 40, "canPass": True, "purpose": "bid", "highBid": 2, "highBidder": 1})
		self.assertEqual(("bid", 2, 1), (bid.purpose, bid.high_bid, bid.high_bidder))
		plain = ask_from_json({"type": "amount", "least": 0, "most": 3})
		self.assertEqual(("other", None), (plain.purpose, plain.high_bid))
		self.assertEqual("overpay", ask_from_json({"type": "payment", "coins": 2, "potions": 0}).purpose)

	def test_an_option_question_says_what_each_option_is(self):
		keys = [{"kind": "choice", "name": "COINS", "card": "Minion", "group": "Choice"}, {"kind": "yesNo", "name": "no"}, {"kind": "none"}]
		ask = ask_from_json({"type": "option", "options": ["+$2", "No", "None"], "keys": keys})
		self.assertEqual(("choice", "COINS", "Minion", "Choice"), (ask.keys[0].kind, ask.keys[0].name, ask.keys[0].card, ask.keys[0].group))
		self.assertEqual((("yesNo", "no", None, None)), (ask.keys[1].kind, ask.keys[1].name, ask.keys[1].card, ask.keys[1].group))
		self.assertEqual("none", ask.keys[2].kind)
		several = ask_from_json({"type": "options", "options": ["a", "b"], "count": 1, "keys": keys[:2]})
		self.assertEqual(2, len(several.keys))
		self.assertEqual((), ask_from_json({"type": "option", "options": ["a"]}).keys, "an older server sends none")

	def test_the_wording_is_left_out_when_the_card_worded_the_prompt_and_any_number_is_none(self):
		bare = {"type": "cards", "purpose": "BUY", "options": [], "min": 0, "max": 1, "optional": False}
		self.assertIsNone(ask_from_json(bare).wording)
		any_number = ask_from_json(dict(bare, wording={"allowed": {}, "min": 0}))
		self.assertIsNone(any_number.wording.max)
		self.assertEqual(((), None), (any_number.wording.allowed.costs, any_number.wording.allowed.types))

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
		self.assertIsNone(cards.rule, "left out when there's none")
		self.assertEqual("differentNames", ask_from_json(card_ask([], purpose="GAIN") | {"rule": "differentNames"}).rule)
		self.assertEqual(OptionAsk(("Yes", "No")), ask_from_json({"type": "option", "options": ["Yes", "No"]}))
		self.assertEqual(OptionsAsk(("A", "B"), 2), ask_from_json({"type": "options", "options": ["A", "B"], "count": 2}))
		yes_no = ask_from_json({"type": "yesNo", "purpose": "PLAY", "card": {"id": 4, "name": "Spoils"}})
		self.assertEqual(YesNoAsk("PLAY", yes_no.card), yes_no)
		self.assertEqual("Spoils", yes_no.card.name)
		self.assertEqual(AmountAsk(0, 3), ask_from_json({"type": "amount", "least": 0, "most": 3}))
		self.assertEqual(AmountAsk(1, 40, can_pass=True), ask_from_json({"type": "amount", "least": 1, "most": 40, "canPass": True}))
		self.assertEqual(PaymentAsk(3, 1), ask_from_json({"type": "payment", "coins": 3, "potions": 1}))
		self.assertEqual(NameAsk("WISH", 0, ("Gold",)), ask_from_json({"type": "name", "why": "WISH", "about": 0, "suggestions": ["Gold"]}))
		order = ask_from_json({"type": "order", "cards": [{"id": 1, "name": "Copper"}, {"id": 2, "name": "Estate"}]})
		self.assertEqual([1, 2], [c.id for c in order.cards])
		self.assertIsInstance(order, OrderAsk)
		buy = ask_from_json({"type": "buy", "cards": [offered(5, "Silver", "SUPPLY")], "events": [{"name": "Alms"}]})
		self.assertIsInstance(buy, BuyAsk)
		self.assertEqual((("Silver",), ("Alms",)), (tuple(c.name for c in buy.cards), tuple(e.name for e in buy.events)))

	def test_a_subject_is_read_when_there_is_one(self):
		ask = ask_from_json({"type": "option", "options": ["Trash", "Discard"], "subject": {"id": 9, "name": "Smithy"}})
		self.assertEqual("Smithy", ask.subject.name)

	def test_a_kind_it_does_not_know_is_none_and_a_missing_field_is_an_error(self):
		self.assertIsNone(ask_from_json({"type": "somethingNew"}))
		with self.assertRaisesRegex(BadMessage, "cards question from the server has no 'min' field"):
			ask_from_json({"type": "cards", "purpose": "TRASH", "options": [], "max": 1, "optional": False})
