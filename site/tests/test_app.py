"""app.py: what it serves, and how long each may be kept. Needs Flask and Waitress, which only the site's server has."""

import importlib.util
import tempfile
import unittest
from pathlib import Path

HAS_FLASK = all(importlib.util.find_spec(name) is not None for name in ("flask", "waitress"))


@unittest.skipUnless(HAS_FLASK, "Flask and Waitress aren't installed")
class TheApp(unittest.TestCase):
	def setUp(self):
		from app import create_app
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		folder = Path(directory.name)
		(folder / "index.html").write_text("<p>page</p>", encoding="utf-8")
		(folder / "latest.json").write_text("{}", encoding="utf-8")
		(folder / "ArchoDominion-client-1-abc1234.zip").write_bytes(b"zip")
		(folder / "PATH.png").write_bytes(b"png")
		(folder / "logo.gif").write_bytes(b"gif")
		(folder / "secret.txt").write_text("not for serving", encoding="utf-8")
		self.client = create_app(folder).test_client()

	def test_the_page_its_images_and_latest_json_are_fetched_fresh(self):
		for path in ("/", "/latest.json", "/PATH.png", "/logo.gif"):
			response = self.client.get(path)
			self.assertEqual(200, response.status_code, path)
			self.assertEqual("no-cache", response.headers["Cache-Control"], path)

	def test_a_download_is_kept_for_good(self):
		response = self.client.get("/ArchoDominion-client-1-abc1234.zip")
		self.assertEqual(200, response.status_code)
		self.assertIn("immutable", response.headers["Cache-Control"])

	def test_nothing_else_is_served(self):
		for path in ("/secret.txt", "/Dominion-missing.zip", "/../app.py"):
			self.assertEqual(404, self.client.get(path).status_code, path)


if __name__ == "__main__":
	unittest.main()
