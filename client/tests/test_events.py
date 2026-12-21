"""The log's lines, from the events the server sends. What these check is which events get a line, who is named, and what is shown (cards, amounts, colors), not how it's worded."""

import re
import unittest

from dominion.client import Client
from dominion.events import EventRenderer
from dominion.screen import CardBook, Screen

from .fixtures import CARDS, WELCOME, card_ref, chose, drawn, moved, phase_started, played, trashed, turn_started, zone_ref


def lines_of(*batches, viewer=0, colors=False, symbols="plain", players=("Max", "Ann")):
	"""The lines the viewer's log shows for these events (and lists of events, in order), as the screen prints them."""
	screen = Screen(symbols=symbols, colors=colors)
	screen.book = CardBook(CARDS)
	renderer = EventRenderer(screen, players, viewer)
	lines = []
	for seen in (event for batch in batches for event in (batch if isinstance(batch, list) else [batch])):
		line = renderer.describe(seen)
		if line is not None:
			lines.append(screen.render(line))
	return lines


def bought(name, player=0, overpaid=None):
	event = {"type": "bought", "player": player, "card": name}
	if overpaid:
		event["overpaid"] = overpaid
	return {"event": event}


def gained(name, player=0, target=None):
	return moved(name, zone_ref("SUPPLY", name), target or zone_ref("DISCARD", "discard pile", player), "GAIN")


def discarded(name, player=0):
	return moved(name, zone_ref("HAND", "hand", player), zone_ref("DISCARD", "discard pile", player), "DISCARD")


def lines_with_all(line, *words):
	return all(word in line for word in words)


def boon(kind, name, player=0):
	return {"event": {"type": kind, "player": player, "boon": name}}


class Lines(unittest.TestCase):
	def test_a_boon_taken_and_received_has_a_line_each_and_its_discard_none(self):
		lines = lines_of(boon("boonTaken", "The Sea's Gift", 1), boon("boonReceived", "The Sea's Gift", 1), boon("boonDiscarded", "The Sea's Gift", 1))
		self.assertEqual(2, len(lines))
		self.assertTrue(all("Ann" in line and "The Sea's Gift" in line for line in lines))

	def test_a_boon_discarded_from_the_deck_without_being_taken_has_a_line(self):
		lines = lines_of(boon("boonDiscarded", "The Mountain's Gift"))
		self.assertEqual(1, len(lines))
		self.assertIn("The Mountain's Gift", lines[0])

	def test_a_hex_given_to_the_others_has_a_line_for_each_and_its_discard_none(self):
		lines = lines_of(
			{"event": {"type": "hexTaken", "player": 0, "hex": "War"}},
			{"event": {"type": "hexReceived", "player": 1, "hex": "War"}},
			{"event": {"type": "hexDiscarded", "player": 0, "hex": "War"}},
		)
		self.assertEqual(2, len(lines))
		self.assertIn("Ann", lines[1])
		self.assertTrue(all("War" in line for line in lines))

	def test_states_taken_flipped_and_returned_have_a_line_each(self):
		lines = lines_of(
			{"event": {"type": "stateTaken", "player": 0, "state": "Lost in the Woods", "from": 1}},
			{"event": {"type": "stateFlipped", "player": 1, "state": "Miserable", "to": "Twice Miserable"}},
			{"event": {"type": "stateReturned", "player": 1, "state": "Deluded"}},
		)
		self.assertEqual(3, len(lines))
		self.assertTrue(lines_with_all(lines[0], "Lost in the Woods", "Ann"), "taken from Ann")
		self.assertTrue(lines_with_all(lines[1], "Ann", "Miserable", "Twice Miserable"))
		self.assertTrue(lines_with_all(lines[2], "Ann", "Deluded"))

	def test_an_artifact_taken_has_a_line_saying_from_whom(self):
		first, second = lines_of(
			{"event": {"type": "artifactTaken", "player": 0, "artifact": "Key"}},
			{"event": {"type": "artifactTaken", "player": 1, "artifact": "Key", "from": 0}},
		)
		self.assertIn("Key", first)
		self.assertTrue(lines_with_all(second, "Key", "Ann"))

	def test_a_project_bought_has_a_line(self):
		line, = lines_of({"event": {"type": "projectBought", "player": 1, "project": "Barracks"}})
		self.assertTrue(lines_with_all(line, "Barracks", "Ann"))

	def test_a_turn_in_the_extra_round_says_so(self):
		regular, = lines_of({"event": {"type": "turnStarted", "player": 1, "number": 30, "extra": False}})
		in_round, = lines_of({"event": {"type": "turnStarted", "player": 1, "number": 30, "extra": False, "extraRound": True}})
		self.assertNotEqual(regular, in_round)
		self.assertIn("Ann", in_round)

	def test_the_extra_round_starting_names_its_players(self):
		line, = lines_of({"event": {"type": "extraRoundStarted", "players": [1, 0]}}, viewer=0)
		self.assertIn("Ann", line)

	def test_a_shuffle_that_put_cards_on_top_says_so(self):
		plain, = lines_of({"event": {"type": "shuffled", "player": 1, "count": 9}})
		kept, = lines_of({"event": {"type": "shuffled", "player": 1, "count": 9, "keptOnTop": 1}})
		self.assertNotEqual(plain, kept)
		self.assertIn("1", kept)

	def test_the_boons_being_shuffled_has_a_line(self):
		self.assertEqual(1, len(lines_of({"event": {"type": "boonsShuffled", "count": 12}})))

	def test_a_turn_starts_with_whose_it_is(self):
		mine, hers = lines_of(turn_started(1, 0), viewer=0), lines_of(turn_started(2, 1), viewer=0)
		self.assertIn("1", mine[0])
		self.assertNotIn("Max", mine[0], "it's yours: you aren't called by name")
		self.assertIn("Ann", hers[0])

	def test_you_and_the_others_are_named_differently(self):
		names = ["Max", "Ann"]
		for viewer in (0, 1):
			mine = lines_of(turn_started(1, viewer), played("Smithy", viewer), viewer=viewer)
			theirs = lines_of(turn_started(1, 1 - viewer), played("Smithy", 1 - viewer), viewer=viewer)
			self.assertNotIn(names[viewer], "".join(mine), "you aren't named in your own lines")
			self.assertIn(names[1 - viewer], "".join(theirs))

	def test_a_card_bought_is_one_line_with_its_gain_not_a_second(self):
		lines = lines_of(turn_started(), bought("Silver"), gained("Silver"))
		self.assertEqual(2, len(lines), "the turn's header, and the buy")
		self.assertIn("Silver", lines[1])

	def test_a_card_someone_else_gains_in_place_of_a_buy_is_another_line(self):
		# Possession: the controller bought it, and the player possessed gains it.
		lines = lines_of(turn_started(1, 1), bought("Silver", player=0), gained("Silver", player=1), viewer=0)
		self.assertEqual(3, len(lines))

	def test_a_gain_with_no_buy_before_it_is_a_line(self):
		self.assertEqual(2, len(lines_of(turn_started(), gained("Silver"))))

	def test_a_bought_card_that_wasnt_the_one_gained_gets_both_lines(self):
		# An Embargo token's Curse is gained first, after the buy.
		self.assertEqual(3, len(lines_of(turn_started(), bought("Silver"), gained("Estate"))))

	def test_playing_a_card_is_one_line_from_the_played_event_not_its_move(self):
		play = moved("Smithy", zone_ref("HAND", "hand", 0), zone_ref("PLAY", "in play", 0), "PLAY")
		self.assertEqual(2, len(lines_of(turn_started(), played("Smithy"), play)))

	def test_a_card_played_from_the_supply_says_so(self):
		event = {"event": {"type": "played", "player": 0, "card": card_ref("Smithy"), "leftIn": zone_ref("SUPPLY", "Smithy")}}
		self.assertIn("Supply", lines_of(turn_started(), event)[1])

	def test_what_is_trashed_is_named_if_seen_and_not_if_unseen(self):
		self.assertIn("Estate", lines_of(turn_started(), trashed("Estate"))[1])
		unseen = moved(None, zone_ref("HAND", "hand", 1), zone_ref("TRASH"), "TRASH")
		line = lines_of(turn_started(), unseen)[1]
		self.assertNotIn("Estate", line)

	def test_an_event_this_client_doesnt_know_has_no_line(self):
		self.assertEqual([], lines_of({"event": {"type": "somethingNew", "player": 0}}))


class Tokens(unittest.TestCase):
	"""Kinds of event that bot games rarely or never make, so the check against the server's own wording didn't cover them."""

	def test_a_cheat_names_the_card_and_whose_hand_it_went_to(self):
		cheat = {"event": {"type": "given", "by": 0, "to": 1, "card": "Gold", "deck": False}}
		line = lines_of(cheat)[0]
		self.assertIn("Gold", line)
		self.assertIn("Ann", line, "another player's hand")
		onto = {"event": {"type": "given", "by": 0, "to": 0, "card": "Gold", "deck": True}}
		self.assertIn("Gold", lines_of(onto)[0])

	def test_tokens_put_on_piles_and_cards_say_where_and_how_many(self):
		embargo = {"event": {"type": "embargoTokenAdded", "player": 1, "pile": "Silver", "total": 3}}
		line = lines_of(embargo)[0]
		self.assertIn("Silver", line)
		self.assertIn("3", line)
		estate = {"event": {"type": "estateTokenMoved", "player": 0, "card": "Smithy"}}
		self.assertIn("Smithy", lines_of(estate)[0])
		ship = {"event": {"type": "pirateShipTokenAdded", "player": 1, "total": 4}}
		self.assertIn("4", lines_of(ship)[0])

	def test_villagers_taken_and_spent_say_who_and_how_many(self):
		taken = lines_of({"event": {"type": "villagersTaken", "player": 1, "amount": 2, "total": 5}})[0]
		self.assertIn("Ann", taken)
		self.assertIn("2", taken)
		self.assertIn("5", taken)
		spent = lines_of({"event": {"type": "villagersSpent", "player": 0, "amount": 3, "left": 1}})[0]
		self.assertIn("3", spent)
		self.assertIn("1", spent)

	def test_a_pile_token_says_which_token_by_its_label(self):
		token = {"event": {"type": "pileTokenMoved", "player": 0, "token": "PLUS_CARD", "pile": "Silver", "label": "+1 Card token"}}
		line = lines_of(token)[0]
		self.assertIn("+1 Card token", line)
		self.assertIn("Silver", line)

	def test_going_back_to_the_action_phase_has_a_line_and_no_other_phase_does(self):
		back = {"event": {"type": "phaseStarted", "player": 0, "phase": "action", "returning": True}}
		self.assertEqual(1, len(lines_of(back)))
		self.assertEqual([], lines_of(phase_started("buy"), phase_started("cleanUp")))

	def test_a_hireling_says_it_happens_each_turn_and_a_caravan_that_it_was_from_last_turn(self):
		each = {"event": {"type": "laterAbilityResolved", "player": 0, "card": card_ref("Smithy"), "eachTurn": True}}
		once = {"event": {"type": "laterAbilityResolved", "player": 0, "card": card_ref("Smithy"), "eachTurn": False}}
		self.assertNotEqual(lines_of(each)[0], lines_of(once)[0])


class Drawing(unittest.TestCase):
	def test_a_draw_names_the_cards_the_viewer_saw(self):
		lines = lines_of(turn_started(), drawn(["Copper", "Estate", "Smithy"]))
		self.assertEqual(2, len(lines), "the cards drawn are one line, not a line each")
		for name in ["Copper", "Estate", "Smithy"]:
			self.assertIn(name, lines[1])

	def test_a_draw_the_viewer_didnt_see_says_how_many(self):
		lines = lines_of(turn_started(1, 1), drawn([None, None, None], player=1), viewer=0)
		self.assertEqual(2, len(lines))
		self.assertIn("3", lines[1])
		self.assertIn("Ann", lines[1])

	def test_a_draw_in_clean_up_and_before_the_first_turn_has_no_line(self):
		self.assertEqual([], lines_of(drawn(["Copper"] * 5)), "the starting hand")
		lines = lines_of(turn_started(), phase_started("cleanUp"), drawn(["Copper"] * 5))
		self.assertEqual(1, len(lines), "just the header: the next hand isn't news")

	def test_a_draw_after_clean_up_on_the_next_turn_is_a_line_again(self):
		lines = lines_of(turn_started(1), phase_started("cleanUp"), turn_started(2, 1), drawn([None], player=1))
		self.assertEqual(3, len(lines))

	def test_discards_in_clean_up_have_no_line_but_others_do(self):
		self.assertEqual(2, len(lines_of(turn_started(), discarded("Estate"))))
		self.assertEqual(1, len(lines_of(turn_started(), phase_started("cleanUp"), discarded("Estate"))))

	def test_the_next_draw_isnt_mixed_with_the_last(self):
		lines = lines_of(turn_started(), drawn(["Copper"]), drawn(["Estate"]))
		self.assertNotIn("Estate", lines[1])
		self.assertNotIn("Copper", lines[2])


class Cards(unittest.TestCase):
	def test_card_names_are_in_color_if_colors_are_on(self):
		screen = Screen(colors=True)
		screen.book = CardBook(CARDS)
		lines = lines_of(turn_started(), played("Copper"), played("Estate"), colors=True)
		self.assertIn(screen.paint("Copper"), lines[1])
		self.assertIn(screen.paint("Estate"), lines[2])
		self.assertNotEqual(screen.paint("Copper"), screen.paint("Estate"), "a Treasure and a Victory card are different colors")

	def test_the_cards_a_choice_mentions_are_in_color(self):
		screen = Screen(colors=True)
		screen.book = CardBook(CARDS)
		chose = {"event": {"type": "optionsChosen", "player": 0, "options": ["Gain a {card:Silver}"]}}
		self.assertIn(screen.paint("Silver"), lines_of(chose, colors=True)[0])

	def test_cards_put_onto_a_deck_are_logged_whoever_chose_to_put_them_there(self):
		looking, deck = zone_ref("MOMENTARY", "looking at", 0), zone_ref("DECK", "deck", 0)
		line = lines_of(moved("Copper", looking, deck, "PUT"))[0]
		self.assertIn("Copper", line)
		self.assertIn("deck", line)
		self.assertTrue(line.startswith("You"), "the viewer's own, as 'You'")

	def test_cards_put_onto_a_deck_that_this_player_couldnt_see_are_just_a_card(self):
		others = moved(None, zone_ref("HAND", "hand", 1), zone_ref("DECK", "deck", 1), "PUT")
		line = lines_of(others)[0]
		self.assertIn("Ann", line)
		self.assertIn("a card", line)
		self.assertNotIn("Copper", line)

	def test_cards_put_onto_a_deck_together_are_one_line_naming_them_from_the_top(self):
		looking, deck = zone_ref("MOMENTARY", "looking at", 0), zone_ref("DECK", "deck", 0)
		first = moved("Potion", looking, deck, "PUT", together=2)
		second = moved("Ranger", looking, deck, "PUT", together=2)
		self.assertEqual([], lines_of(first), "not until the last of them")
		lines = lines_of(first, second)
		self.assertEqual(1, len(lines))
		self.assertLess(lines[0].index("Ranger"), lines[0].index("Potion"), "the last put down is on top")

	def test_cards_put_onto_a_deck_together_that_this_player_couldnt_see_are_counted(self):
		hand, deck = zone_ref("HAND", "hand", 1), zone_ref("DECK", "deck", 1)
		lines = lines_of(*[moved(None, hand, deck, "PUT", together=3)] * 3)
		self.assertEqual(1, len(lines))
		self.assertIn("3 cards", lines[0])

	def test_cards_discarded_or_trashed_together_are_one_line_each(self):
		looking, discard, trash = zone_ref("MOMENTARY", "looking at", 0), zone_ref("DISCARD", "discard pile", 0), zone_ref("TRASH", "trash")
		for target, reason, word in ((discard, "DISCARD", "discard"), (trash, "TRASH", "trash")):
			one, two = moved("Copper", looking, target, reason, together=2), moved("Estate", looking, target, reason, together=2)
			self.assertEqual([], lines_of(turn_started(), one)[1:], "not until the last of them")
			lines = lines_of(turn_started(), one, two)[1:]
			self.assertEqual(1, len(lines), lines)
			self.assertIn(word, lines[0])
			self.assertLess(lines[0].index("Copper"), lines[0].index("Estate"), "in the order they went")

	def test_cards_discarded_together_that_this_player_couldnt_see_are_counted(self):
		hand, discard = zone_ref("HAND", "hand", 1), zone_ref("DISCARD", "discard pile", 1)
		lines = lines_of(turn_started(), *[moved(None, hand, discard, "DISCARD", together=2)] * 2)[1:]
		self.assertEqual(1, len(lines))
		self.assertIn("2 cards", lines[0])

	def test_cards_discarded_together_name_the_one_this_player_saw_on_top_and_count_the_rest(self):
		hand, discard = zone_ref("HAND", "hand", 1), zone_ref("DISCARD", "discard pile", 1)
		lines = lines_of(turn_started(), moved(None, hand, discard, "DISCARD", together=2), moved("Estate", hand, discard, "DISCARD", together=2))[1:]
		self.assertEqual(1, len(lines))
		self.assertIn("Estate and 1 other card", lines[0])
		three = lines_of(turn_started(), *[moved(None, hand, discard, "DISCARD", together=3)] * 2, moved("Estate", hand, discard, "DISCARD", together=3))[1:]
		self.assertIn("Estate and 2 other cards", three[0])

	def test_the_discards_of_clean_up_still_have_no_line_in_a_group(self):
		hand, discard = zone_ref("HAND", "hand", 0), zone_ref("DISCARD", "discard pile", 0)
		cards = [moved("Copper", hand, discard, "DISCARD", together=3)] * 3
		self.assertEqual(1, len(lines_of(turn_started(), phase_started("cleanUp"), *cards)), "only the turn's header")

	def test_a_group_that_stops_short_is_worded_as_far_as_it_got_before_the_next_event(self):
		hand, discard = zone_ref("HAND", "hand", 0), zone_ref("DISCARD", "discard pile", 0)
		short = moved("Copper", hand, discard, "DISCARD", together=2)  # the other card had moved on
		lines = lines_of(turn_started(), short, played("Estate"))[1:]
		self.assertEqual(1, len(lines), lines)  # one result, with the group's line before the play's
		first, second = lines[0].split("\n")
		self.assertIn("Copper", first)
		self.assertIn("Estate", second)

	def test_a_card_put_on_the_bottom_of_a_deck_says_so_and_the_top_doesnt(self):
		hand, deck = zone_ref("HAND", "hand", 0), zone_ref("DECK", "deck", 0)
		bottom = lines_of(moved("Copper", hand, deck, "PUT", placement="bottom"))[0]
		top = lines_of(moved("Copper", hand, deck, "PUT"))[0]
		self.assertIn("bottom", bottom)
		self.assertNotIn("bottom", top)

	def test_there_are_no_color_codes_if_colors_are_off(self):
		self.assertNotIn("\x1b", "".join(lines_of(turn_started(), played("Copper"), bought("Silver"))))

	def test_a_card_whose_types_are_different_now_is_the_color_of_its_types_now(self):
		screen = Screen(colors=True)
		screen.book = CardBook(CARDS)
		screen.book.types_now = {"Estate": ("Action", "Victory")}
		renderer = EventRenderer(screen, ["Max", "Ann"], 0)
		self.assertIn(screen.paint("Estate"), renderer.describe(played("Estate")))

	def test_a_zone_is_named_by_whose_it_is(self):
		put = moved("Copper", zone_ref("PLAY", "in play", 0), zone_ref("DECK", "deck", 0), "PUT")
		other = moved("Copper", zone_ref("PLAY", "in play", 1), zone_ref("DECK", "deck", 1), "PUT")
		self.assertEqual(2, len(lines_of(turn_started(), put)))
		self.assertEqual(2, len(lines_of(turn_started(1, 1), other)))

	def test_a_card_passed_is_shown_to_the_two_players_and_not_to_the_third(self):
		passed = moved("Copper", zone_ref("HAND", "hand", 0), zone_ref("HAND", "hand", 1), "PASS")
		unseen = moved(None, zone_ref("HAND", "hand", 0), zone_ref("HAND", "hand", 1), "PASS")
		self.assertIn("Copper", lines_of(passed, viewer=0, players=("Max", "Ann", "Bo"))[0])
		self.assertIn("Copper", lines_of(passed, viewer=1, players=("Max", "Ann", "Bo"))[0])
		third = lines_of(unseen, viewer=2, players=("Max", "Ann", "Bo"))[0]
		self.assertTrue("Max" in third and "Ann" in third, "who passed to whom")
		self.assertNotIn("Copper", third)

	def test_an_option_chosen_is_shown_as_the_card_offered_it(self):
		self.assertIn("+2 Cards", lines_of(chose(["+2 Cards"], player=1))[0])


class Amounts(unittest.TestCase):
	def test_an_overpayment_is_in_the_symbols_chosen(self):
		plain = lines_of(turn_started(), bought("Silver", overpaid={"coins": 2}))[1]
		emoji = lines_of(turn_started(), bought("Silver", overpaid={"coins": 2}), symbols="emoji")[1]
		self.assertIn("$2", plain)
		self.assertIn("2🪙", emoji)
		self.assertNotIn("$", emoji)

	def test_a_bonus_of_coins_is_in_the_symbols_chosen(self):
		gets = {"event": {"type": "bonusGiven", "player": 0, "bonus": "coins", "amount": 3}}
		self.assertIn("3🪙", lines_of(gets, symbols="emoji")[0])

	def test_a_bonus_taken_away_isnt_a_plus(self):
		takes = {"event": {"type": "bonusGiven", "player": 0, "bonus": "coins", "amount": -1}}
		self.assertNotIn("+", lines_of(takes)[0])

	def test_a_potion_and_debt_are_in_the_symbols_chosen(self):
		over = lines_of(turn_started(), bought("Familiar", overpaid={"coins": 1, "potions": 1}), symbols="emoji")[1]
		self.assertIn("🧪", over)
		paid = {"event": {"type": "debtPaidOff", "player": 0, "amount": 4, "left": 2}}
		self.assertIn("4", lines_of(paid)[0])


class Remembering(unittest.TestCase):
	"""The log remembers things from one event to the next, so the client has to tell it again, from the start, when the game goes back."""

	def test_what_was_drawn_after_the_point_the_game_went_back_to_is_forgotten(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.welcome(WELCOME)
		# The turn starts, and a card is drawn (its move, before the draw it belongs to is said): then an undo
		# takes the game back to just after the turn started.
		client.show_events([turn_started(), drawn(["Copper"])[0]])
		client.undo_done({"type": "undone", "question": 1, "events": 1})
		shown.clear()
		client.show_events(drawn(["Estate"]))
		lines = "".join(shown)
		self.assertIn("Estate", lines)
		self.assertNotIn("Copper", lines, "that draw never happened")

	def test_the_log_starts_afresh_when_the_game_does(self):
		shown = []
		client = Client(Screen(write=shown.append), lambda: None)
		client.welcome(WELCOME)
		client.show_events([turn_started(), drawn(["Copper"])[0]])
		client.welcome(WELCOME)  # a new connection: the events come again from the start
		client.events_shown = 0
		shown.clear()
		client.show_events([turn_started(), *drawn(["Estate"])])
		lines = "".join(shown)
		self.assertIn("Estate", lines)
		self.assertNotIn("Copper", lines)


if __name__ == "__main__":
	unittest.main()


def at(depth, seen):
	"""The event as the server sends it at that depth in the log's tree."""
	return {**seen, "depth": depth}


class TheTree(unittest.TestCase):
	"""Each line marked with where it is in the log's tree: ". " for each level it's under, nothing at the top."""

	def test_lines_are_marked_by_their_depth(self):
		hand, discard = zone_ref("HAND", "hand", 1), zone_ref("DISCARD", "discard pile", 1)
		lines = lines_of(
			turn_started(),
			at(0, played("Militia")),
			at(1, played("Smithy", player=1)),
			at(2, {"event": {"type": "bonusGiven", "player": 1, "bonus": "actions", "amount": 1}}),
			at(1, {"event": {"type": "bonusGiven", "player": 0, "bonus": "coins", "amount": 2}}),
			at(1, moved("Copper", hand, discard, "DISCARD", together=2)),
			at(1, moved("Estate", hand, discard, "DISCARD", together=2)),
			at(0, bought("Silver")),
		)
		self.assertIn("===", lines[0], "a turn's heading, unmarked")
		self.assertEqual([0, 1, 2, 1, 1, 0], [depth_shown(line) for line in lines[1:]])

	def test_a_group_cut_short_is_marked_at_its_own_depth(self):
		hand, discard = zone_ref("HAND", "hand", 1), zone_ref("DISCARD", "discard pile", 1)
		shown = lines_of(turn_started(), at(1, moved("Copper", hand, discard, "DISCARD", together=3)), at(0, played("Smithy")))[1:]
		lines = "\n".join(shown).split("\n")  # worded together, when the play shows the group was cut short
		self.assertEqual([1, 0], [depth_shown(line) for line in lines])

	def test_with_no_depth_an_event_is_at_the_top(self):
		self.assertEqual(0, depth_shown(lines_of(played("Smithy"))[0]))


def depth_shown(line):
	"""How many levels deep the line is shown: its ". " marks, before a line that starts with a letter, as each worded line does."""
	found = re.fullmatch(r"((?:\. )*)[A-Za-z].*", line, re.DOTALL)
	assert found, line
	return len(found[1]) // 2


class TheTurnSummary(unittest.TestCase):
	"""At the end of each turn, how the cards each player has changed in it, as the server says."""

	def summary(self, *changes, player=1, players=("Max", "Ann")):
		"""The summary's rows ending the turn of the player in seat player (Ann's, unless said), watched by Max, with these changes."""
		shown = "\n".join(lines_of(turn_started(1, player=player), turn_ended(player, *changes), turn_started(2, player=1 - player), players=players))
		block = shown[shown.index("[Summary]"):shown.rindex("=== Turn 2")]
		return [line for line in block.splitlines() if line.strip()][1:]

	def row(self, rows, label):
		"""The changes on the summary's row that starts with label, or None if it has none."""
		found = [line.removeprefix(label) for line in rows if line.startswith(label)]
		return found[0].strip() if found else None

	def test_it_lists_what_each_player_gained_and_lost_the_turns_player_first(self):
		rows = self.summary(
			{"player": 0, "gained": ["Copper"], "lost": ["Gold"]},
			{"player": 1, "gained": ["Silver", "Smithy", "Silver"], "lost": []},
		)
		self.assertEqual(["Ann:", "You:"], [line.split()[0] for line in rows])
		self.assertTrue(lines_with_all(self.row(rows, "Ann:"), "+Silver x2", "+Smithy"), rows)
		self.assertEqual("+Copper, -Gold", self.row(rows, "You:"))
		self.assertEqual(1, len({line.index("+") for line in rows}), "the changes lined up")

	def test_cards_not_seen_are_counted_with_whom_they_came_from_or_went_to(self):
		rows = self.summary(
			{"player": 1, "gained": [], "lost": [], "unseenLost": [2]},
			{"player": 2, "gained": [], "lost": [], "unseenGained": [1, 1], "unseenLost": [None]},
			players=("Max", "Ann", "Bob"),
		)
		self.assertEqual("-1 card to Bob", self.row(rows, "Ann:"))
		self.assertEqual("+2 cards from Ann, -1 card", self.row(rows, "Bob:"))

	def test_a_turn_with_no_changes_says_so_for_its_player(self):
		self.assertEqual(["Ann: nothing"], self.summary())

	def test_your_own_turn_has_one_too(self):
		rows = self.summary({"player": 0, "gained": ["Silver"], "lost": []}, {"player": 1, "gained": ["Curse"], "lost": []}, player=0)
		self.assertEqual("+Silver", self.row(rows, "You:"))
		self.assertEqual("+Curse", self.row(rows, "Ann:"))
		self.assertTrue(rows[0].startswith("You:"), "yours first: it was your turn")


def turn_ended(player, *changes):
	return {"event": {"type": "turnEnded", "player": player, "changes": list(changes)}}
