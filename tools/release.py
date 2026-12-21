"""
Releases the client: tags the commit checked out with the next client- tag for its protocol and pushes it, for the
site's publish.py to publish. release.bat, in the repository's root, runs it.

The tag is client-<protocol> (client-44), or for a later release on the same protocol the next of client-44.1,
client-44.2, ... It's annotated, so it has a date of its own, which is how publish.py tells the newest.

It refuses to release:
	- with changes not committed (what's released is a commit, and the changes wouldn't be in it);
	- from a branch other than master;
	- if the server's and the client's protocol versions differ (Messages.kt and messages.py);
	- a commit that's released already.
It pushes master first if GitHub doesn't have the commit yet, and asks before pushing anything.

	python tools/release.py              asks, then tags and pushes
	python tools/release.py --dry-run    says what it would do, and does nothing
	python tools/release.py --yes        doesn't ask
"""
import argparse
import re
import subprocess
import sys
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
PREFIX = "client-"
BRANCH = "master"
REMOTE = "origin"
SERVER_PROTOCOL = Path("src/main/kotlin/dominion/remote/Messages.kt")
CLIENT_PROTOCOL = Path("client/dominion/messages.py")


class Refused(Exception):
	"""Why the release can't be made: said to the person, who fixes it and runs this again."""


def git(repo: Path, *args: str) -> str:
	result = subprocess.run(["git", *args], cwd=repo, capture_output=True, text=True, encoding="utf-8")
	if result.returncode != 0:
		raise Refused(f"git {' '.join(args)} failed: {result.stderr.strip() or result.stdout.strip()}")
	return result.stdout.strip()


def protocol_in(path: Path) -> int:
	"""The PROTOCOL_VERSION a source file sets (`const val PROTOCOL_VERSION = 44`, `PROTOCOL_VERSION = 44`)."""
	found = re.search(r"^\s*(?:const val )?PROTOCOL_VERSION = (\d+)", path.read_text(encoding="utf-8"), re.MULTILINE)
	if found is None:
		raise Refused(f"{path} doesn't say its PROTOCOL_VERSION.")
	return int(found.group(1))


def protocol(repo: Path) -> int:
	"""The protocol the server and the client both speak: refused if they differ."""
	server, client = protocol_in(repo / SERVER_PROTOCOL), protocol_in(repo / CLIENT_PROTOCOL)
	if server != client:
		raise Refused(f"The server speaks protocol {server} ({SERVER_PROTOCOL}) and the client {client} ({CLIENT_PROTOCOL}): make them the same.")
	return server


def next_tag(protocol: int, tags: list[str]) -> str:
	"""The tag for the next release on a protocol: client-44 first, then client-44.1, client-44.2, ..."""
	base = f"{PREFIX}{protocol}"
	if base not in tags:
		return base
	later = [int(found.group(1)) for tag in tags if (found := re.fullmatch(re.escape(base) + r"\.(\d+)", tag))]
	return f"{base}.{max(later, default=0) + 1}"


def release(repo: Path, dry_run: bool = False, ask=input, say=print) -> int:
	"""Tags and pushes the next release, if the repository is ready: the exit status (0 released, or nothing to do)."""
	if git(repo, "status", "--porcelain"):
		raise Refused("There are changes not committed: commit them (or set them aside) first, as a release is a commit.")
	branch = git(repo, "branch", "--show-current")
	if branch != BRANCH:
		raise Refused(f"This is {branch or 'no branch'}, not {BRANCH}: releases are made from {BRANCH}.")
	number = protocol(repo)
	# GitHub's tags, and its master, as they are now: a tag made elsewhere is counted too.
	git(repo, "fetch", "--quiet", "--tags", REMOTE, BRANCH)
	commit = git(repo, "rev-parse", "HEAD")
	short = commit[:7]
	here = git(repo, "tag", "--points-at", commit, "--list", f"{PREFIX}*").split()
	if here:
		say(f"{short} is released already, as {here[0]}: there's nothing new to release.")
		return 0
	tags = git(repo, "tag", "--list", f"{PREFIX}*").split()
	tag = next_tag(number, tags)
	# On GitHub's master (or before it) already, as fetched just now: else master is pushed first.
	pushed = subprocess.run(["git", "merge-base", "--is-ancestor", commit, f"{REMOTE}/{BRANCH}"], cwd=repo, capture_output=True).returncode == 0
	subject = git(repo, "log", "-1", "--format=%s", commit)

	say(f"Release {tag}: {short} {subject} (protocol {number}).")
	if not pushed:
		say(f"GitHub doesn't have it yet, so {BRANCH} is pushed first.")
	if dry_run:
		say("Nothing done (--dry-run).")
		return 0
	if ask("Tag it and push? [y/N] ").strip().lower() not in ("y", "yes"):
		say("Nothing done.")
		return 1
	if not pushed:
		git(repo, "push", REMOTE, BRANCH)
	git(repo, "tag", "--annotate", tag, "--message", f"Client release {tag} (protocol {number})", commit)
	try:
		git(repo, "push", REMOTE, f"refs/tags/{tag}")
	except Refused:
		# Not on GitHub, so not released: the tag goes too, for the next try to make it again.
		git(repo, "tag", "--delete", tag)
		raise
	say(f"Pushed {tag}. The site publishes it within a few minutes (or when publish.py is next run there).")
	return 0


def main(argv: list[str] | None = None) -> int:
	parser = argparse.ArgumentParser(description="Tag the commit checked out as the client's next release, and push it.")
	parser.add_argument("--dry-run", action="store_true", help="say what would be done, and do nothing")
	parser.add_argument("--yes", action="store_true", help="don't ask before pushing")
	parser.add_argument("--repo", type=Path, default=REPO, help="the repository (default: the one this script is in)")
	args = parser.parse_args(argv)
	try:
		return release(args.repo, dry_run=args.dry_run, ask=(lambda prompt: "y") if args.yes else input)
	except Refused as e:
		print(e, file=sys.stderr)
		return 1
	except (EOFError, KeyboardInterrupt):
		print("\nNothing done.", file=sys.stderr)
		return 1


if __name__ == "__main__":
	sys.exit(main())
