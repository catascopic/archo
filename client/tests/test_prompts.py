"""The client's own wording of a question, from what the server says it is."""

import unittest

from dominion_client.encyclopedia import Encyclopedia
from dominion_client.messages import Cost, PlayerView, ask_from_json
from dominion_client.prompts import cost_tokens, fill_words, option_labels, worded

from .fixtures import view


def cards_ask(wording, purpose="TRASH", zone="HAND", optional=False, owner=0, name=None):
	return ask_from_json({
		"type": "cards", "purpose": purpose, "min": 0, "max": 1, "optional": optional, "options": [],
		"zone": {"kind": zone, "name": name or zone.lower(), "owner": owner}, "wording": wording,
	})


# Cards' own words, as the encyclopedia has them.
BOOK = Encyclopedia([{"cards": [
	{"name": "Hamlet", "words": {"FOR_ACTION": "for +1 Action"}},
	{"name": "War Chest", "words": {"NOT_NAMED": "that wasn't named for War Chest this turn"}},
	{"name": "Oracle", "words": {"PROMPT": "Discard {player:possessive} revealed cards, or put them back?"}},
	{"name": "Masquerade", "words": {"TO": "to {player}"}},
	{"name": "Pixie", "words": {"TWICE": "to receive {card} twice"}},
]}])


def say(ask, seat=0, the_view=None, cost_of=lambda name: None, book=BOOK):
	made = worded(ask, PlayerView.from_json(the_view or view()), seat, cost_of, book)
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
		self.assertEqual("Trash a card that wasn't named for War Chest this turn from your hand", prompt({"where": [{"of": "War Chest", "key": "NOT_NAMED"}]}))
		self.assertEqual("Trash an Action card that you don't have a copy of in play from your hand", prompt({"types": ["Action"], "noCopyInPlay": True}))
		self.assertIsNone(prompt({"where": [{"of": "Some Future Card", "key": "WHERE"}]}), "a card's words this client hasn't got: the server's")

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
		self.assertEqual("Trash a card from your hand for +1 Action", say(cards_ask(dict(allowed, suffix={"of": "Hamlet", "key": "FOR_ACTION"}))))
		self.assertEqual("Pass a card from your hand to Bot", say(cards_ask(dict(allowed, suffix={"of": "Masquerade", "key": "TO", "player": 1}), purpose="PASS")))
		self.assertEqual("Choose a card you have in play to gain a copy of", say(cards_ask(allowed, purpose="GAIN_COPY", zone="PLAY", name="play")))
		self.assertEqual("Choose a card from the Supply for Bob to gain", say(cards_ask(dict(allowed, doneBy="Bob"), purpose="GIVE", zone="SUPPLY", owner=None)))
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

	def test_cards_in_several_of_your_zones_are_from_each_and_the_card_can_say_more(self):
		def mixed(owner=0, rule=None, high=1):
			return ask_from_json({
				"type": "cards", "purpose": "TRASH", "min": 1, "max": high, "optional": False, "rule": rule,
				"wording": {"allowed": {}, "min": 1, "max": high},
				"options": [
					{"id": 1, "name": "Raze", "zone": {"kind": "PLAY", "name": "play", "owner": 0}},
					{"id": 2, "name": "Copper", "zone": {"kind": "HAND", "name": "hand", "owner": owner}},
				],
			})
		self.assertEqual("Trash a card from your cards in play or your hand", say(mixed()), "in the options' order")
		self.assertIsNone(say(mixed(owner=1)), "someone else's too: the server's words")
		self.assertEqual("Trash 1 to 3 differently named cards from your cards in play or your hand", say(mixed(rule="differentNames", high=3)))

	def test_the_servers_words_are_kept_where_the_client_has_none(self):
		self.assertIsNone(say(ask_from_json({"type": "cards", "purpose": "BUY", "min": 0, "max": 1, "optional": True, "options": []})))
		own = {"type": "cards", "purpose": "TOP_DECK", "min": 1, "max": 1, "optional": False, "options": [], "words": {"of": "Some Future Card", "key": "PROMPT"}}
		self.assertIsNone(say(ask_from_json(own)), "a card's own words this client hasn't got")


class OtherQuestions(unittest.TestCase):
	def test_a_yes_or_no_about_a_card_is_worded_from_the_purpose_and_card(self):
		ask = ask_from_json({"type": "yesNo", "purpose": "TRASH", "card": {"id": 1, "name": "Mining Village"}})
		self.assertEqual("Trash Mining Village?", say(ask))
		ask = ask_from_json({"type": "yesNo", "purpose": "TOP_DECK", "card": {"id": 1, "name": "Treasury"}})
		self.assertEqual("Put Treasury onto your deck?", say(ask))
		ask = ask_from_json({"type": "yesNo", "purpose": "EXCHANGE", "card": {"id": 1, "name": "Silver"}})
		self.assertEqual("Exchange Silver for a Changeling?", say(ask))
		ask = ask_from_json({
			"type": "yesNo", "purpose": "TRASH", "card": {"id": 1, "name": "Pixie"},
			"suffix": {"of": "Pixie", "key": "TWICE", "card": "The Sun's Gift"},
		})
		self.assertEqual("Trash Pixie to receive The Sun's Gift twice?", say(ask), "with what the card adds")

	def test_putting_the_deck_into_the_discard_pile_is_the_engine_s_own_question(self):
		ask = ask_from_json({"type": "option", "options": ["Yes", "No"], "step": "putDeckIntoDiscardPile", "keys": [
			{"kind": "yesNo", "name": "yes"}, {"kind": "yesNo", "name": "no"}]})
		self.assertEqual("Put your deck into your discard pile?", say(ask))

	def test_an_option_question_in_the_card_s_own_words_names_the_player_as_the_one_asked_sees_them(self):
		ask = ask_from_json({
			"type": "option", "options": ["Discard", "Put back"], "ownPrompt": True,
			"words": {"of": "Oracle", "key": "PROMPT", "player": 1},
		})
		self.assertEqual("Discard Bot's revealed cards, or put them back?", say(ask, seat=0))
		self.assertEqual("Discard your revealed cards, or put them back?", say(ask, seat=1))
		self.assertIsNone(say(ask, book=None), "without the encyclopedia: the server's words")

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
		self.assertIsNone(say(ask_from_json({"type": "amount", "least": 0, "most": 40, "canPass": True, "purpose": "bid"})), "with nothing asking, the server's")
		bid = {"type": "amount", "least": 0, "most": 40, "canPass": True, "purpose": "bid", "card": "Mountain Pass"}
		self.assertEqual("Bid Debt for Mountain Pass? (no one has bid yet)", say(ask_from_json(bid)))
		self.assertEqual("Bid Debt for Mountain Pass? (the high bid is 5 Debt, by Bot)", say(ask_from_json({**bid, "highBid": 5, "highBidder": 1})))
		self.assertEqual("Bid Debt for Mountain Pass? (the high bid is 5 Debt, by you)", say(ask_from_json({**bid, "highBid": 5, "highBidder": 0})))
		place = ask_from_json({"type": "amount", "least": 0, "most": 4, "purpose": "deckPlace", "subject": {"id": 1, "name": "Gold"}})
		self.assertEqual("Put Gold under how many cards of your deck? (0 is on top, 4 is the bottom)", say(place))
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


def step_ask(step, purpose="PLAY", min_=0, zone=None, reacting_to=None):
	return ask_from_json({
		"type": "cards", "purpose": purpose, "min": min_, "max": 1, "optional": False, "options": [], "step": step,
		"zone": zone, "reactingTo": reacting_to,
	})


class EngineQuestions(unittest.TestCase):
	"""The questions the engine asks of its own accord, worded from which they are."""

	def test_the_turns_questions_are_worded_by_their_step(self):
		self.assertEqual("Play an Action card", say(step_ask("actionPhase")))
		self.assertEqual("Play Treasures", say(step_ask("treasures")))
		self.assertEqual("Play which card first?", say(step_ask("playFirst")))
		with_coins = view()
		with_coins["turn"]["coins"], with_coins["turn"]["potions"] = 5, 1
		self.assertEqual("Buy a card (you have {$5}{P})", say(step_ask("buy", purpose="BUY"), the_view=with_coins))
		buy_with_events = ask_from_json({"type": "buy", "cards": [], "events": []})
		self.assertEqual("Buy a card (you have {$5}{P})", say(buy_with_events, the_view=with_coins))

	def test_spys_question_says_whose_revealed_card(self):
		own = step_ask("discardOrPutBack", "DISCARD", zone={"kind": "MOMENTARY", "name": "revealed", "owner": 0})
		self.assertEqual("Discard your revealed card? (Enter puts it back)", say(own))
		theirs = step_ask("discardOrPutBack", "DISCARD_FOR_OPPONENT", zone={"kind": "MOMENTARY", "name": "revealed", "owner": 1})
		self.assertEqual("Discard Bot's revealed card? (Enter puts it back)", say(theirs))

	def test_a_reaction_says_what_its_a_reaction_to(self):
		def react(kind, player=1, cards=(), min_=0):
			return say(step_ask("react", "REACT", min_=min_, reacting_to={"kind": kind, "player": player, "cards": list(cards)}))

		self.assertEqual("Bot played Militia. Reveal a Reaction?", react("attackPlayed", cards=["Militia"]))
		self.assertEqual("You played Smithy. Use an ability?", react("cardPlayed", player=0, cards=["Smithy"]))
		self.assertEqual("Bot gained Silver. Use an ability?", react("cardGained", cards=["Silver"]))
		self.assertEqual("You trashed Copper, Estate. Choose which ability resolves next", react("cardTrashed", player=0, cards=["Copper", "Estate"], min_=1))
		self.assertEqual("Start of your turn. Use an ability?", react("turnStarting", player=0))
		self.assertEqual("Start of your Clean-up. Choose which ability resolves next", react("cleanUpStarting", player=0))
		self.assertEqual("End of your turn. Choose which ability resolves next", react("turnEnded", player=0))

	def test_a_reaction_among_things_that_arent_cards_is_an_option_question(self):
		reacting_to = {"kind": "cardBought", "player": 0, "cards": ["Silver"]}
		optional = ask_from_json({"type": "option", "options": ["Embargo", "None"], "step": "react", "reactingTo": reacting_to,
			"keys": [{"kind": "other"}, {"kind": "none"}]})
		self.assertEqual("You bought Silver. Use an ability?", say(optional))
		must = ask_from_json({"type": "option", "options": ["Embargo", "Trade Route"], "step": "react", "reactingTo": reacting_to,
			"keys": [{"kind": "other"}, {"kind": "other"}]})
		self.assertEqual("You bought Silver. Choose which ability resolves next", say(must))

	def test_choosing_options_is_worded_unless_the_card_wrote_its_own(self):
		self.assertEqual("Choose one", say(ask_from_json({"type": "option", "options": ["a", "b"]})))
		self.assertIsNone(say(ask_from_json({"type": "option", "options": ["a", "b"], "ownPrompt": True})))
		self.assertEqual("Choose two", say(ask_from_json({"type": "options", "options": ["a", "b", "c"], "count": 2})))
		self.assertIsNone(say(ask_from_json({"type": "options", "options": ["a", "b", "c"], "count": 2, "ownPrompt": True})))

	def test_discarding_down_and_ordering_are_worded(self):
		down = cards_ask({"allowed": {}, "min": 2, "max": 2, "downTo": 3}, purpose="DISCARD")
		self.assertEqual("Discard down to 3 cards in hand", say(down))
		def order(purpose):
			return say(ask_from_json({"type": "order", "cards": [], "purpose": purpose}))
		self.assertEqual("Put them onto your deck in any order", order("topDeck"))
		self.assertEqual("Put them back onto your deck in any order", order("putBack"))
		self.assertIsNone(order("other"), "a card's own words: the server's")


class ChoiceWords(unittest.TestCase):
	"""A card's own choices, worded from its encyclopedia entry's options."""

	BOOK = Encyclopedia([{"set": "Test", "cards": [
		{"name": "Native Village", "options": {"STASH": "Stash", "TAKE": "Take the {n:card}"}},
		{"name": "Count", "options": {"First.COPPER": "Gain a Copper", "Second.COINS": "+{$n}"}},
	]}])

	@staticmethod
	def ask(options: list[str], keys: list[dict], n: int | None = None):
		return ask_from_json({"type": "option", "options": options, "keys": keys, "n": n})

	def test_numbers_fill_placeholders_with_a_plural_unless_1_and_tokens_stay(self):
		self.assertEqual("Take the 1 card", fill_words("Take the {n:card}", 1))
		self.assertEqual("Take the 0 cards", fill_words("Take the {n:card}", 0))
		self.assertEqual("+{$3}, 1{VP}", fill_words("+{$n}, 1{VP}", 3))

	def test_only_the_three_placeholders_are_filled(self):
		with self.assertRaises(KeyError):
			fill_words("to receive {boon} twice", card="The Sun's Gift")
		with self.assertRaises(KeyError):
			fill_words("{player} discarded {card}", card="Gold")

	def test_a_choice_is_looked_up_by_its_card_and_key(self):
		keys = [{"kind": "choice", "name": "STASH", "card": "Native Village", "group": "Choice"},
			{"kind": "choice", "name": "TAKE", "card": "Native Village", "group": "Choice"}]
		self.assertEqual(("Stash", "Take the 2 cards"), option_labels(self.ask(["s", "t"], keys, 2), self.BOOK))
		count = [{"kind": "choice", "name": "COINS", "card": "Count", "group": "Second"}]
		self.assertEqual(("+{$4}",), option_labels(self.ask(["x"], count, 4), self.BOOK), "a group not called Choice is in the key")

	def test_anything_else_keeps_the_server_s_words(self):
		keys = [{"kind": "card", "name": "Gold"}, {"kind": "choice", "name": "NEW", "card": "Native Village", "group": "Choice"},
			{"kind": "choice", "name": "TAKE", "card": "Native Village", "group": "Choice"}]
		self.assertEqual(("Gold", "New", "Take it"), option_labels(self.ask(["Gold", "New", "Take it"], keys), self.BOOK),
			"a card, a choice with no words, and one missing its number")
