"""The client as one file: make_pyz.py's archive runs on its own."""

import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

from make_pyz import make_pyz


class MakingThePyz(unittest.TestCase):
	def test_the_archive_holds_only_the_client_and_runs_with_its_exit_status(self):
		with tempfile.TemporaryDirectory() as folder:
			pyz = make_pyz(Path(folder) / "dominion.pyz")
			with zipfile.ZipFile(pyz) as archive:
				names = archive.namelist()
			self.assertIn("__main__.py", names)
			self.assertIn("dominion_client/client.py", names)
			self.assertIn("dominion_client/encyclopedia.json", names, "the cards, for the client to read")
			self.assertEqual([], [name for name in names if not (name == "__main__.py" or name.startswith("dominion_client/"))], "no tests")
			self.assertEqual([], [name for name in names if "__pycache__" in name])
			self.assertEqual([], [name for name in names if "dominion_local" in name or name.endswith(("/local.py", "/host.py"))], "it needs the Kotlin project beside it")

			# Run from another folder, so it can't be finding the package here instead of in the archive.
			helped = subprocess.run([sys.executable, str(pyz), "--help"], capture_output=True, text=True, cwd=folder)
			self.assertEqual(0, helped.returncode, helped.stderr)
			self.assertIn("--name", helped.stdout, "the usage")
			# And it finds the encyclopedia in the archive, not in the project folder it was made from.
			read = subprocess.run(
				[sys.executable, "-c", f"import sys; sys.path.insert(0, {str(pyz)!r}); from dominion_client.encyclopedia import default; print(default().text('Council Room'))"],
				capture_output=True, text=True, cwd=folder,
			)
			self.assertEqual(0, read.returncode, read.stderr)
			self.assertIn("Each other player draws a card.", read.stdout)
			nameless = subprocess.run([sys.executable, str(pyz)], capture_output=True, text=True, cwd=folder)
			self.assertEqual(2, nameless.returncode, "argparse's status for a bad command line")
			self.assertIn("--name", nameless.stderr, "what's missing")

	def test_its_settings_file_is_the_one_next_to_it(self):
		with tempfile.TemporaryDirectory() as folder, tempfile.TemporaryDirectory() as elsewhere:
			pyz = make_pyz(Path(folder) / "dominion.pyz")
			(Path(folder) / "dominion.toml").write_text("[autoplay]\nno-such-setting = true\n", encoding="utf-8")
			# Nothing listens on port 1, so it stops there, having read the settings.
			ran = subprocess.run([sys.executable, str(pyz), "localhost:1", "--name", "Max"], capture_output=True, text=True, cwd=elsewhere)
			self.assertIn("no-such-setting", ran.stdout, "the setting it didn't know: so it read that file")
			self.assertEqual(1, ran.returncode, "it couldn't connect")
