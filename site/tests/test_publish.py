"""publish.py, against a repository of its own: the client and the site copied into it, released by tags, and published from a sparse clone of it."""

import hashlib
import json
import os
import shutil
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path

from publish import page, publish

ROOT = Path(__file__).resolve().parent.parent.parent  # the repository: client/ and site/ are in it
SITE = "https://dominion.example.com"


class Publishing(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.base = Path(directory.name)
		self.origin, self.clone, self.out = self.base / "origin", self.base / "clone", self.base / "out"
		self.commits = 0
		self.origin.mkdir()
		self.git(self.origin, "init", "--quiet", "--initial-branch=master")
		client = self.origin / "client"
		shutil.copytree(ROOT / "client" / "dominion", client / "dominion", ignore=shutil.ignore_patterns("__pycache__"))
		shutil.copytree(ROOT / "client" / "package", client / "package")
		for name in ("make_package.py", "recommended-kingdoms.txt"):
			shutil.copyfile(ROOT / "client" / name, client / name)
		shutil.copytree(ROOT / "site", self.origin / "site", ignore=shutil.ignore_patterns("__pycache__", "tests"))
		(self.origin / "src").mkdir()
		(self.origin / "src" / "Server.kt").write_text("// the server's code, which the clone doesn't need\n")
		self.release("client-1")
		# As the site's server clones it: only what it needs.
		self.git(self.base, "clone", "--quiet", "--filter=blob:none", "--sparse", self.origin.as_uri(), "clone")
		self.git(self.clone, "sparse-checkout", "set", "client", "site")

	def git(self, where: Path, *args: str) -> None:
		# Each commit a minute after the last, so the tags' dates put them in order.
		when = f"2026-01-01T00:{self.commits:02d}:00"
		env = dict(os.environ, GIT_AUTHOR_NAME="Test", GIT_AUTHOR_EMAIL="test@example.com", GIT_COMMITTER_NAME="Test",
			GIT_COMMITTER_EMAIL="test@example.com", GIT_AUTHOR_DATE=when, GIT_COMMITTER_DATE=when)
		subprocess.run(["git", "-C", str(where), *args], check=True, capture_output=True, env=env)

	def release(self, tag: str) -> None:
		"""Commits what's in the origin, and tags it."""
		self.commits += 1
		(self.origin / "site" / "release.txt").write_text(f"{tag}\n")  # something new in each
		self.git(self.origin, "add", "--all")
		self.git(self.origin, "commit", "--quiet", "-m", tag)
		self.git(self.origin, "tag", tag)

	def test_it_publishes_the_latest_release_with_its_page_and_checksum_and_only_once(self):
		said = publish(self.clone, self.out, SITE)
		latest = json.loads((self.out / "latest.json").read_text(encoding="utf-8"))
		self.assertIn("client-1", said)
		self.assertEqual("client-1", latest["tag"])
		archive = self.out / latest["zip"]
		self.assertTrue(archive.name.startswith("ArchoDominion-client-1-") and archive.name.endswith(".zip"), archive.name)
		self.assertEqual(hashlib.sha256(archive.read_bytes()).hexdigest(), latest["sha256"])
		with zipfile.ZipFile(archive) as zipped:
			stamp = json.loads(zipped.read("ArchoDominion/dominion/version.json"))
		self.assertEqual({"version": latest["version"], "protocol": latest["protocol"], "site": SITE}, stamp, "the package knows its version and site")
		self.assertIn(f'href="{latest["zip"]}"', (self.out / "index.html").read_text(encoding="utf-8"), "the page links to it")
		for image in ("PATH.png", "logo.gif"):
			self.assertEqual((ROOT / "site" / image).read_bytes(), (self.out / image).read_bytes(), f"and has its image {image}")
		self.assertFalse((self.clone / "src").exists(), "the clone has the client and the site, not the server")

		self.assertIn("already", publish(self.clone, self.out, SITE))

	def test_a_newer_release_is_published_and_the_oldest_zips_are_removed(self):
		names = []
		for tag in ("client-1", "client-2", "client-3", "client-4"):
			if tag != "client-1":
				self.release(tag)
			publish(self.clone, self.out, SITE)
			names.append(json.loads((self.out / "latest.json").read_text(encoding="utf-8"))["zip"])
		self.assertIn("client-4", names[-1])
		self.assertEqual(sorted(names[1:]), sorted(path.name for path in self.out.glob("ArchoDominion-*.zip")), "the newest three kept")

	def test_a_package_server_is_baked_in(self):
		publish(self.clone, self.out, SITE, server="example.com:1869")
		latest = json.loads((self.out / "latest.json").read_text(encoding="utf-8"))
		with zipfile.ZipFile(self.out / latest["zip"]) as zipped:
			self.assertIn('server = "example.com:1869"', zipped.read("ArchoDominion/dominion/defaults.toml").decode("utf-8"))


class ThePage(unittest.TestCase):
	def test_the_download_is_filled_in(self):
		filled = page('<a href="{{zip}}">{{version}}, {{size}}</a>', "ArchoDominion-client-1-abc.zip", "client-1-abc", 2_400_000)
		self.assertEqual('<a href="ArchoDominion-client-1-abc.zip">client-1-abc, 2.4 MB</a>', filled)

	def test_the_sites_page_has_every_placeholder_filled(self):
		filled = page((ROOT / "site" / "index.html").read_text(encoding="utf-8"), "Dominion-x.zip", "x", 1)
		self.assertNotIn("{{", filled)


if __name__ == "__main__":
	unittest.main()
