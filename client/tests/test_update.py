"""-U: the client updated from its site, over its own folder, keeping what isn't in the download."""

import functools
import hashlib
import http.server
import io
import json
import os
import subprocess
import sys
import tempfile
import threading
import unittest
import urllib.error
import zipfile
from pathlib import Path

from dominion_client.update import update
from make_package import make_package

SITE = "https://dominion.example.com"


def zipped(folder: Path, extra: dict[str, bytes] | None = None) -> bytes:
	"""The folder as the site's zip has it (each file under Dominion/), with extra files added (name: content)."""
	buffer = io.BytesIO()
	with zipfile.ZipFile(buffer, "w") as archive:
		for path in sorted(folder.rglob("*")):
			if path.is_file():
				archive.write(path, f"Dominion/{path.relative_to(folder).as_posix()}")
		for name, content in (extra or {}).items():
			archive.writestr(f"Dominion/{name}", content)
	return buffer.getvalue()


def latest(version: str, data: bytes, zip_name: str | None = None) -> bytes:
	"""latest.json, as publish.py writes it, for a zip of data."""
	return json.dumps({
		"version": version, "zip": zip_name or f"Dominion-{version}.zip", "sha256": hashlib.sha256(data).hexdigest(),
		"size": len(data), "protocol": 0,
	}).encode()


class Updating(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		base = Path(directory.name)
		# The copy the player has: version 1, with their settings and a file of their own.
		self.folder, _ = make_package(base / "installed", version="client-1-aaaaaaa", site=SITE)
		(self.folder / "dominion.toml").write_text('name = "Max"\n', encoding="utf-8")
		(self.folder / "notes.txt").write_text("mine\n", encoding="utf-8")
		# What the site has: version 2, with a module the first didn't have.
		newer, _ = make_package(base / "newer", version="client-2-bbbbbbb", site=SITE)
		self.data = zipped(newer, {"dominion_client/added.py": b"# new in version 2\n"})
		self.site = {f"{SITE}/latest.json": latest("client-2-bbbbbbb", self.data), f"{SITE}/Dominion-client-2-bbbbbbb.zip": self.data}
		self.fetched: list[str] = []
		self.said: list[str] = []

	def fetch(self, url: str) -> bytes:
		self.fetched.append(url)
		if url not in self.site:
			raise urllib.error.URLError("not found")
		return self.site[url]

	def update(self) -> int:
		return update(self.folder, self.folder / "dominion_client" / "version.json", self.fetch, self.said.append)

	def version(self) -> str:
		return json.loads((self.folder / "dominion_client" / "version.json").read_text(encoding="utf-8"))["version"]

	def test_a_newer_version_is_unzipped_over_the_folder_keeping_what_isnt_in_it(self):
		batch = self.folder / "Dominion.bat"
		batch_written = batch.stat().st_mtime_ns
		self.assertEqual(0, self.update(), self.said)
		self.assertEqual("client-2-bbbbbbb", self.version())
		self.assertTrue((self.folder / "dominion_client" / "added.py").is_file(), "a file new in it")
		self.assertEqual('name = "Max"\n', (self.folder / "dominion.toml").read_text(encoding="utf-8"), "the settings kept")
		self.assertEqual("mine\n", (self.folder / "notes.txt").read_text(encoding="utf-8"), "a file of the player's kept")
		self.assertEqual(batch_written, batch.stat().st_mtime_ns, "a file the same as it was isn't written: the batch file may be running")

	def test_up_to_date_nothing_is_downloaded(self):
		self.site[f"{SITE}/latest.json"] = latest("client-1-aaaaaaa", self.data)
		self.assertEqual(0, self.update())
		self.assertEqual([f"{SITE}/latest.json"], self.fetched)
		self.assertEqual("client-1-aaaaaaa", self.version())

	def test_a_download_with_the_wrong_checksum_changes_nothing(self):
		self.site[f"{SITE}/Dominion-client-2-bbbbbbb.zip"] = self.data[:-10]
		self.assertEqual(1, self.update())
		self.assertEqual("client-1-aaaaaaa", self.version())
		self.assertFalse((self.folder / "dominion_client" / "added.py").exists())

	def test_a_download_with_a_file_outside_the_folder_changes_nothing(self):
		bad = zipped(self.folder, {"../escaped.txt": b"no"})
		self.site[f"{SITE}/latest.json"] = latest("client-2-bbbbbbb", bad)
		self.site[f"{SITE}/Dominion-client-2-bbbbbbb.zip"] = bad
		self.assertEqual(1, self.update())
		self.assertFalse((self.folder.parent / "escaped.txt").exists())
		self.assertEqual("client-1-aaaaaaa", self.version())

	def test_a_download_named_as_another_path_isnt_fetched(self):
		self.site[f"{SITE}/latest.json"] = latest("client-2-bbbbbbb", self.data, zip_name="../elsewhere.zip")
		self.assertEqual(1, self.update())
		self.assertEqual([f"{SITE}/latest.json"], self.fetched)

	def test_a_site_it_cant_reach_changes_nothing(self):
		self.site.clear()
		self.assertEqual(1, self.update())
		self.assertEqual("client-1-aaaaaaa", self.version())

	def test_a_copy_with_no_version_isnt_updated(self):
		(self.folder / "dominion_client" / "version.json").unlink()
		self.assertEqual(1, self.update())
		self.assertEqual([], self.fetched, "it doesn't know where to look")


class QuietHandler(http.server.SimpleHTTPRequestHandler):
	def log_message(self, format, *args):
		pass


class UpdatingFromARealSite(unittest.TestCase):
	"""The packaged client run with -U, as Dominion.bat runs it, against a site served over HTTP on this machine."""

	def test_dash_U_updates_it_and_stops(self):
		with tempfile.TemporaryDirectory() as directory:
			base = Path(directory)
			served = base / "site"
			served.mkdir()
			server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(QuietHandler, directory=str(served)))
			threading.Thread(target=server.serve_forever, daemon=True).start()
			self.addCleanup(server.server_close)
			self.addCleanup(server.shutdown)
			site = f"http://127.0.0.1:{server.server_address[1]}"
			folder, _ = make_package(base / "installed", version="client-1-aaaaaaa", site=site)
			newer, _ = make_package(base / "newer", version="client-2-bbbbbbb", site=site)
			data = zipped(newer)
			(served / "Dominion-client-2-bbbbbbb.zip").write_bytes(data)
			(served / "latest.json").write_bytes(latest("client-2-bbbbbbb", data))

			env = dict(os.environ, PYTHONPATH=str(folder), PYTHONDONTWRITEBYTECODE="1")
			ran = subprocess.run([sys.executable, "-m", "dominion_client", "-U"], capture_output=True, text=True, cwd=base, env=env, timeout=60)
			self.assertEqual(0, ran.returncode, ran.stdout + ran.stderr)
			stamp = json.loads((folder / "dominion_client" / "version.json").read_text(encoding="utf-8"))
			self.assertEqual("client-2-bbbbbbb", stamp["version"])
			self.assertFalse((folder / "dominion.toml").exists(), "it stopped: it didn't go on to ask a name and play")


if __name__ == "__main__":
	unittest.main()
