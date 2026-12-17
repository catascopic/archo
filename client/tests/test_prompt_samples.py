"""
The client's wording of real questions, against the server's: data/prompt-samples.jsonl in the Kotlin project has
the questions asked in some bot games, as sent, each with the server's prompt (written by `dominion
prompt-samples`). Wherever the client words a question itself (prompts.py), it must say what the server says.
"""

import json
import unittest
from pathlib import Path

from dominion_client.encyclopedia import default
from dominion_client.messages import PlayerView, ask_from_json
from dominion_client.prompts import worded

SAMPLES = Path(__file__).resolve().parent.parent.parent / "data" / "prompt-samples.jsonl"


class PromptSamples(unittest.TestCase):
	def test_the_client_words_each_sample_as_the_server_does(self):
		book = default()
		lines = SAMPLES.read_text(encoding="utf-8").splitlines()
		worded_here = 0
		for line in lines:
			question = json.loads(line)
			made = worded(ask_from_json(question["ask"]), PlayerView.from_json(question["view"]), question["player"], book.cost)
			if made is None:
				continue  # left to the server's words
			worded_here += 1
			with self.subTest(prompt=question["prompt"]):
				self.assertEqual(question["prompt"], made[0])
		self.assertGreater(worded_here, len(lines) * 3 // 4, "most questions are worded here")


if __name__ == "__main__":
	unittest.main()
