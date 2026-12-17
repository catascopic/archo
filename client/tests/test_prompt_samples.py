"""
The client's wording of real questions, against the server's: data/prompt-samples.jsonl in the Kotlin project has
the questions asked in some bot games, as sent, each with the server's prompt (written by `dominion
prompt-samples`). Wherever the client words a question itself (prompts.py), it must say what the server says.
"""

import json
import unittest
from pathlib import Path

from dominion_client.encyclopedia import default
from dominion_client.messages import OptionAsk, OptionsAsk, PlayerView, ask_from_json
from dominion_client.prompts import option_labels, worded

SAMPLES = Path(__file__).resolve().parent.parent.parent / "data" / "prompt-samples.jsonl"


class PromptSamples(unittest.TestCase):
	def test_the_client_words_each_sample_as_the_server_does(self):
		book = default()
		lines = SAMPLES.read_text(encoding="utf-8").splitlines()
		worded_here = 0
		for line in lines:
			question = json.loads(line)
			made = worded(ask_from_json(question["ask"]), PlayerView.from_json(question["view"]), question["player"], book.cost, book)
			if made is None:
				continue  # left to the server's words
			worded_here += 1
			with self.subTest(prompt=question["prompt"]):
				self.assertEqual(question["prompt"], made[0])
		self.assertGreater(worded_here, len(lines) * 3 // 4, "most questions are worded here")

	def test_the_client_words_each_card_s_choices_as_the_server_does(self):
		book = default()
		choices = 0
		for line in SAMPLES.read_text(encoding="utf-8").splitlines():
			question = json.loads(line)
			ask = ask_from_json(question["ask"])
			if not isinstance(ask, OptionAsk | OptionsAsk):
				continue
			choices += sum(1 for key in ask.keys if key.kind == "choice")
			with self.subTest(options=ask.options):
				self.assertEqual(ask.options, option_labels(ask, book))
		self.assertGreater(choices, 50, "the samples have cards' choices to word")


if __name__ == "__main__":
	unittest.main()
