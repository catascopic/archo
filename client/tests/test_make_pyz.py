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
			self.assertEqual([], [name for name in names if not (name == "__main__.py" or name.startswith("dominion_client/"))], "no tests")
			self.assertEqual([], [name for name in names if "__pycache__" in name])

			# Run from another folder, so it can't be finding the package here instead of in the archive.
			helped = subprocess.run([sys.executable, str(pyz), "--help"], capture_output=True, text=True, cwd=folder)
			self.assertEqual(0, helped.returncode, helped.stderr)
			self.assertIn("Play Dominion in a game hosted with `dominion serve`.", helped.stdout)
			nameless = subprocess.run([sys.executable, str(pyz)], capture_output=True, text=True, cwd=folder)
			self.assertEqual(2, nameless.returncode, "argparse's status for a bad command line")
			self.assertIn("give --name to join a game", nameless.stderr)
