"""
The server's words for real questions: data/prompt-samples.jsonl in the Kotlin project has the questions asked in
some bot games, as sent (written by `dominion prompt-samples`). The server words every question in rich text, and
this client shows it as it is (Screen.rich), so each prompt and option must be text it knows how to show: amounts,
cards and players as tokens it reads, and nothing else in braces.
"""

import json
import re
import unittest
from pathlib import Path

from dominion_client.encyclopedia import default
from dominion_client.messages import OptionAsk, OptionsAsk, ask_from_json
from dominion_client.screen import THING, TOKEN, CardBook, Screen

SAMPLES = Path(__file__).resolve().parent.parent.parent / "data" / "prompt-samples.jsonl"


class PromptSamples(unittest.TestCase):
	def test_every_prompt_and_option_is_rich_text_the_client_can_show(self):
		book = default()
		screen = Screen(colors=True)
		screen.book = CardBook([], encyclopedia=book)
		lines = SAMPLES.read_text(encoding="utf-8").splitlines()
		cards = 0
		for line in lines:
			question = json.loads(line)
			ask = ask_from_json(question["ask"])
			seats = range(len(question["view"]["players"]))
			options = ask.options if isinstance(ask, OptionAsk | OptionsAsk) else ()
			for text in (question["prompt"], *options):
				with self.subTest(text=text):
					for kind, value in THING.findall(text):
						if kind == "card":
							cards += 1
							self.assertIn(value, book, "a card the encyclopedia has")
						else:
							self.assertIn(int(value), seats, "a player in the game")
					shown = screen.render(screen.rich(text, lambda seat: f"P{seat}"))
					self.assertNotIn("{", TOKEN.sub("", shown), "nothing in braces is left once shown")
					self.assertIsNone(re.search(r"\{(card|player|n)(\|\w+)?\}", text), "no placeholder left unfilled")
		self.assertGreater(cards, 50, "the samples name cards")


if __name__ == "__main__":
	unittest.main()
