"""Tests of release.py, in repositories made for each test with a bare one beside as GitHub: python -m unittest discover -s tools"""
import subprocess
import tempfile
import unittest
from pathlib import Path

import release


def run(cwd: Path, *args: str) -> str:
	return subprocess.run(["git", *args], cwd=cwd, check=True, capture_output=True, text=True).stdout.strip()


class NextTag(unittest.TestCase):
	def test_the_first_release_of_a_protocol_is_its_number(self):
		self.assertEqual("client-44", release.next_tag(44, ["client-43", "client-43.1"]))

	def test_a_later_one_counts_on_from_the_highest(self):
		self.assertEqual("client-44.3", release.next_tag(44, ["client-44", "client-44.2", "client-44.1", "client-4", "client-444.9"]))


class Releasing(unittest.TestCase):
	def setUp(self):
		self.folder = tempfile.TemporaryDirectory()
		root = Path(self.folder.name)
		self.remote, self.repo = root / "github.git", root / "repo"
		run(root, "init", "--quiet", "--bare", "--initial-branch=master", str(self.remote))
		run(root, "clone", "--quiet", str(self.remote), str(self.repo))
		for setting in (("user.name", "Test"), ("user.email", "test@example.com"), ("tag.gpgSign", "false"), ("commit.gpgSign", "false")):
			run(self.repo, "config", *setting)
		self.protocols(44, 44)
		self.commit("first")
		run(self.repo, "push", "--quiet", "origin", "master")
		self.said: list[str] = []

	def tearDown(self):
		self.folder.cleanup()

	def protocols(self, server: int, client: int):
		for path, line in ((release.SERVER_PROTOCOL, f"const val PROTOCOL_VERSION = {server}"), (release.CLIENT_PROTOCOL, f"PROTOCOL_VERSION = {client}")):
			(self.repo / path).parent.mkdir(parents=True, exist_ok=True)
			(self.repo / path).write_text(line + "\n", encoding="utf-8")

	def commit(self, message: str):
		(self.repo / "notes.txt").write_text(message, encoding="utf-8")
		run(self.repo, "add", "-A")
		run(self.repo, "commit", "--quiet", "-m", message)

	def release(self, answer: str = "y", dry_run: bool = False) -> int:
		return release.release(self.repo, dry_run=dry_run, ask=lambda prompt: answer, say=self.said.append)

	def github_tags(self) -> list[str]:
		return run(self.remote, "tag", "--list").split()

	def test_the_first_release_is_tagged_with_the_protocol_and_pushed(self):
		self.assertEqual(0, self.release())
		self.assertEqual(["client-44"], self.github_tags())
		self.assertEqual(run(self.repo, "rev-parse", "HEAD"), run(self.remote, "rev-list", "-n", "1", "client-44"))
		self.assertEqual("tag", run(self.remote, "cat-file", "-t", "client-44"), "annotated, for a date of its own")

	def test_the_next_release_on_the_same_protocol_counts_on(self):
		self.release()
		self.commit("second")
		self.release()
		self.assertEqual(["client-44", "client-44.1"], self.github_tags())

	def test_a_new_protocol_starts_again(self):
		self.release()
		self.protocols(45, 45)
		self.commit("protocol 45")
		self.release()
		self.assertEqual(["client-44", "client-45"], self.github_tags())

	def test_a_commit_not_on_github_yet_is_pushed_first(self):
		self.commit("not pushed")
		self.release()
		self.assertEqual(run(self.repo, "rev-parse", "HEAD"), run(self.remote, "rev-parse", "master"))
		self.assertEqual(["client-44"], self.github_tags())

	def test_a_commit_released_already_isnt_again(self):
		self.release()
		self.assertEqual(0, self.release())
		self.assertEqual(["client-44"], self.github_tags())

	def test_a_tag_pushed_from_elsewhere_is_counted(self):
		run(self.remote, "tag", "client-44", "master")
		self.commit("second")
		self.release()
		self.assertEqual(["client-44", "client-44.1"], self.github_tags())

	def test_saying_no_or_a_dry_run_does_nothing(self):
		self.commit("not pushed")
		self.assertEqual(1, self.release(answer="n"))
		self.assertEqual(0, self.release(dry_run=True))
		self.assertEqual([], self.github_tags())
		self.assertEqual([], run(self.repo, "tag", "--list").split())
		self.assertNotEqual(run(self.repo, "rev-parse", "HEAD"), run(self.remote, "rev-parse", "master"), "master isn't pushed either")

	def test_changes_not_committed_are_refused(self):
		(self.repo / "notes.txt").write_text("changed", encoding="utf-8")
		with self.assertRaises(release.Refused):
			self.release()
		self.assertEqual([], self.github_tags())

	def test_a_branch_other_than_master_is_refused(self):
		run(self.repo, "switch", "--quiet", "-c", "work")
		with self.assertRaises(release.Refused):
			self.release()

	def test_protocols_that_differ_are_refused(self):
		self.protocols(45, 44)
		self.commit("only the server changed")
		with self.assertRaises(release.Refused):
			self.release()
		self.assertEqual([], self.github_tags())


class TheRepository(unittest.TestCase):
	def test_the_server_and_the_client_speak_the_same_protocol(self):
		self.assertEqual(release.protocol_in(release.REPO / release.SERVER_PROTOCOL), release.protocol(release.REPO))


if __name__ == "__main__":
	unittest.main()
