"""The client's download: make_package.py's folder runs on its own, and keeps its files in itself."""

import json
import os
import subprocess
import sys
import tempfile
import tomllib
import unittest
import zipfile
from pathlib import Path

from dominion_client.messages import PROTOCOL_VERSION
from make_package import make_package


def run_client(folder: Path, *args: str, cwd: Path, stdin: str = "") -> subprocess.CompletedProcess:
	"""The client in folder, as Dominion.bat runs it (python -m dominion_client), but from cwd and with only folder on the path."""
	env = dict(os.environ, PYTHONPATH=str(folder), PYTHONDONTWRITEBYTECODE="1")
	return subprocess.run([sys.executable, "-m", "dominion_client", *args], capture_output=True, text=True, cwd=cwd, env=env, input=stdin)


class MakingThePackage(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.out = Path(directory.name)

	def test_the_folder_and_the_zip_hold_the_client_and_no_settings(self):
		folder, archive = make_package(self.out)
		names = sorted(path.relative_to(folder).as_posix() for path in folder.rglob("*") if path.is_file())
		self.assertIn("Dominion.bat", names)
		self.assertIn("README.txt", names)
		self.assertIn("recommended-kingdoms.md", names)
		self.assertIn("dominion_client/client.py", names)
		self.assertIn("dominion_client/encyclopedia.json", names, "the cards, for the client to read")
		self.assertIn("Update.bat", names)
		self.assertEqual([], [name for name in names if not (name in ("Dominion.bat", "Update.bat", "README.txt", "recommended-kingdoms.md") or name.startswith("dominion_client/"))], "no tests, no dominion_local")
		self.assertEqual([], [name for name in names if "__pycache__" in name or name.endswith("dominion.toml")], "no settings of the player's")
		self.assertIn("dominion_client/defaults.toml", names, "the settings' defaults")
		self.assertIn(b"\r\n", (folder / "Dominion.bat").read_bytes(), "Windows line endings")
		self.assertNotIn(b"\r\r", (folder / "Dominion.bat").read_bytes())
		with zipfile.ZipFile(archive) as zipped:
			self.assertEqual(sorted(f"Dominion/{name}" for name in names), sorted(name for name in zipped.namelist() if not name.endswith("/")), "the folder, in a folder")

	def test_it_runs_from_its_folder_wherever_it_is_started(self):
		folder, _ = make_package(self.out)
		with tempfile.TemporaryDirectory() as elsewhere:
			helped = run_client(folder, "--help", cwd=Path(elsewhere))
			self.assertEqual(0, helped.returncode, helped.stderr)
			self.assertIn("--name", helped.stdout, "the usage")
			# It asks a name, and keeps it in its own folder, not where it was started; nothing listens on port 1.
			ran = run_client(folder, "localhost:1", cwd=Path(elsewhere), stdin="Max\n")
			self.assertEqual(1, ran.returncode, "it couldn't connect")
			self.assertIn('name = "Max"', (folder / "dominion.toml").read_text(encoding="utf-8"))
			self.assertEqual([], list(Path(elsewhere).iterdir()), "nothing left where it was started")

	def test_a_server_it_comes_with_is_joined_unless_the_settings_say_another(self):
		folder, _ = make_package(self.out, server="localhost:1")
		with (folder / "dominion_client" / "defaults.toml").open("rb") as file:
			self.assertEqual("localhost:1", tomllib.load(file)["server"])
		(folder / "dominion.toml").write_text('name = "Max"\n', encoding="utf-8")
		ran = run_client(folder, cwd=folder)
		self.assertIn("Can't connect", ran.stdout, "to localhost:1, where nothing listens")
		self.assertEqual(1, ran.returncode)

	def test_it_says_its_version_protocol_and_site(self):
		folder, _ = make_package(self.out, version="client-43", site="https://dominion.example.com")
		stamp = json.loads((folder / "dominion_client" / "version.json").read_text(encoding="utf-8"))
		self.assertEqual({"version": "client-43", "protocol": PROTOCOL_VERSION, "site": "https://dominion.example.com"}, stamp)

	def test_made_by_hand_it_has_no_version_or_site(self):
		folder, _ = make_package(self.out)
		stamp = json.loads((folder / "dominion_client" / "version.json").read_text(encoding="utf-8"))
		self.assertEqual((None, None), (stamp["version"], stamp["site"]))


if __name__ == "__main__":
	unittest.main()
