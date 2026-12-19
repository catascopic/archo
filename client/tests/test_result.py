"""The end of the game, worded from the data the server sends."""

import unittest

from dominion_client.messages import BadMessage, GameOver
from dominion_client.result import announcement, result_lines
from dominion_client.screen import VICTORY_EMOJI, CardBook, Screen

from .fixtures import GAME_OVER

PLAYERS = ["Max", "Ann"]


def source(name, count, each, kind="card"):
	return {"name": name, "kind": kind, "count": count, "each": each}


def over(*results, winners=(0,), turns=10):
	return GameOver.from_json({"type": "gameOver", "turns": turns, "winners": list(winners), "results": list(results)})


def result(score, sources, deck=()):
	return {"score": score, "sources": sources, "deck": list(deck)}


class Worded(unittest.TestCase):
	def lines(self, game_over, you=0, screen=None):
		return result_lines(game_over, PLAYERS, you, screen or Screen())

	def test_the_winner_is_announced_to_them_as_you_and_to_others_by_name(self):
		self.assertEqual("You win!", announcement([0], PLAYERS, 0))
		self.assertEqual("Max wins!", announcement([0], PLAYERS, 1))
		self.assertEqual("It's a tie: You, Ann", announcement([0, 1], PLAYERS, 0))

	def test_a_game_is_the_turns_a_box_the_scores_then_each_players_sources_and_deck(self):
		lines = self.lines(GameOver.from_json(GAME_OVER))
		self.assertEqual("Game over after 12 turns.", lines[0])
		self.assertEqual(["+--------------+", "|   You win!   |", "+--------------+"], lines[2:5])
		self.assertIn("  Max  5 VP", lines)
		self.assertIn("  Ann  3 VP", lines)
		self.assertIn("Your score:", lines)
		self.assertIn("Ann's score:", lines)
		self.assertIn("Your deck (3 cards):", lines)

	def test_sources_are_in_columns_biggest_first_and_a_player_with_none_says_so(self):
		game_over = over(
			result(14, [source("Estate", 2, 1), source("Province", 2, 6)]),
			result(0, []),
		)
		lines = self.lines(game_over)
		self.assertIn("  2x Province (6 VP) = 12", lines)
		self.assertIn("  2x Estate   (1 VP) =  2", lines)
		self.assertLess(lines.index("  2x Province (6 VP) = 12"), lines.index("  2x Estate   (1 VP) =  2"))
		self.assertIn("  TOTAL              = 14", lines)
		self.assertIn("  TOTAL = 0", lines, "a player with no VP has only the total")

	def test_with_emoji_symbols_vp_is_a_shield_and_the_totals_still_line_up(self):
		screen = Screen(symbols="emoji")
		game_over = over(result(14, [source("Estate", 2, 1), source("Province", 2, 6)]), result(3, []))
		lines = self.lines(game_over, screen=screen)
		scores = [line for line in lines if line.startswith("  Max") or line.startswith("  Ann")]
		self.assertTrue(scores and all(VICTORY_EMOJI in line and "VP" not in line for line in scores), scores)
		rows = [line for line in lines if " = " in line][:3]  # Max's two sources and his TOTAL
		self.assertTrue(all(VICTORY_EMOJI in line for line in rows[:2]), rows)
		self.assertEqual(1, len({screen.shown_width(line[:line.index(" = ")]) for line in rows}), rows)

	def test_names_are_painted_by_what_they_are(self):
		screen = Screen(colors=True)
		screen.book = CardBook(["Estate"])
		game_over = over(result(7, [source("Estate", 1, 1), source("Tower", 1, 4, "landmark"), source("VP tokens", 2, 1, "vpTokens")]), result(0, []))
		lines = self.lines(game_over, screen=screen)
		by_name = {name: next(line for line in lines if name in line) for name in ("Estate", "Tower", "VP tokens")}
		self.assertIn("\x1b[", by_name["Estate"])
		self.assertIn("\x1b[", by_name["Tower"])
		self.assertNotIn("\x1b[", by_name["VP tokens"])

	def test_a_result_without_its_fields_is_a_bad_message(self):
		with self.assertRaises(BadMessage):
			GameOver.from_json({"type": "gameOver", "turns": 3})


if __name__ == "__main__":
	unittest.main()
