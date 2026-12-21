"""
Publishes the client's download on the site: run on the site's server, in a sparse clone of the repository
(client/ and site/ only), by Task Scheduler every few minutes. It fetches, and if the latest release tag
(client-*) isn't the one published yet, checks it out, packages the client (client/make_package.py), and puts
it in the folder the site serves (app.py):

	ArchoDominion-client-43-1a2b3c4.zip   the download, named by its version, so no cache keeps an old one under its name
	latest.json                      the version published, its zip and the zip's checksum: what the client's -U reads
	PATH.png ...                     the page's images (site/*.png, *.jpg, *.gif, *.svg), copied as they are
	index.html                       the page (site/index.html), with the download's name and size filled in

Each is written whole and then put in place, in that order, so the page never names a zip or an image that isn't there.
The two zips before are kept (a download under way finishes); older ones are removed.

	python site/publish.py --out C:\\dominion-site --site https://dominion.example.com
	python site/publish.py --out ... --site ... --server example.com:1869    and the client joins that server
	                                                                           when its player's settings name none

Only the standard library, and git on the path.
"""

import argparse
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import time
from collections.abc import Callable
from datetime import date, datetime
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
TAG_PREFIX = "client-"
IMAGES = ("*.png", "*.jpg", "*.gif", "*.svg")  # the page's images, in site/
KEEP = 3  # zips kept, the one published included


def git(repo: Path, *args: str) -> str:
	"""
	Runs git in repo and gives what it printed, without the last newline; fails if git does. It's told the clone is
	safe to work in (safe.directory), for this command only: run by Task Scheduler as SYSTEM, git would refuse a clone
	that someone else owns.
	"""
	done = subprocess.run(["git", "-c", "safe.directory=*", "-C", str(repo), *args], capture_output=True, text=True)
	if done.returncode != 0:
		raise RuntimeError(f"git {" ".join(args)} failed: {done.stderr.strip()}")
	return done.stdout.strip()


def latest_tag(repo: Path, prefix: str = TAG_PREFIX) -> tuple[str, str] | None:
	"""The release tag made last (by its date), and its commit; None if there's none."""
	tags = git(repo, "for-each-ref", "--sort=-creatordate", "--format=%(refname:short)", f"refs/tags/{prefix}*").splitlines()
	if not tags:
		return None
	return tags[0], git(repo, "rev-list", "-n", "1", tags[0])


def published(out: Path) -> dict | None:
	"""What latest.json in out says is published, or None if nothing is."""
	try:
		return json.loads((out / "latest.json").read_text(encoding="utf-8"))
	except FileNotFoundError:
		return None


def replace(write: Callable[[Path], None], path: Path) -> None:
	"""
	Writes path whole beside it and then puts it in place. On Windows that fails while the file is being sent
	(the web server has it open), so it's tried again for a few seconds.
	"""
	partial = path.with_name(path.name + ".partial")
	write(partial)
	for attempt in range(20):
		try:
			os.replace(partial, path)
			return
		except PermissionError:
			if attempt == 19:
				raise
			time.sleep(0.25)


def page(template: str, zip_name: str, version: str, size: int) -> str:
	"""The page, with the download filled in: {{zip}}, {{version}}, {{size}} (in MB) and {{date}}."""
	filled = {"zip": zip_name, "version": version, "size": f"{size / 1_000_000:.1f} MB", "date": date.today().isoformat()}
	for key, value in filled.items():
		template = template.replace("{{" + key + "}}", value)
	return template


def remove_old_zips(out: Path, keep: int = KEEP) -> None:
	"""Removes all but the newest keep zips. One being downloaded can't be removed on Windows: it's left for next time."""
	zips = sorted(out.glob("ArchoDominion-*.zip"), key=lambda path: path.stat().st_mtime, reverse=True)
	for old in zips[keep:]:
		try:
			old.unlink()
		except PermissionError:
			pass


def publish(repo: Path, out: Path, site: str, server: str | None = None, fetch: bool = True) -> str:
	"""Publishes the latest release, if it isn't already; says what it did."""
	if fetch:
		git(repo, "fetch", "--quiet", "--force", "--prune", "--prune-tags", "--tags", "origin")
	found = latest_tag(repo)
	if found is None:
		return f"No release yet: no {TAG_PREFIX}* tag."
	tag, commit = found
	now = published(out)
	if now is not None and now.get("commit") == commit:
		return f"{tag} is published already."
	git(repo, "checkout", "--quiet", "--force", "--detach", commit)
	version = f"{tag}-{commit[:7]}"
	out.mkdir(parents=True, exist_ok=True)
	with tempfile.TemporaryDirectory() as building:
		# The tag's own make_package.py, in a process of its own: not this one's, which may be older.
		command = [sys.executable, str(repo / "client" / "make_package.py"), "--out", building, "--version", version, "--site", site]
		if server is not None:
			command += ["--server", server]
		made = subprocess.run(command, capture_output=True, text=True)
		if made.returncode != 0:
			raise RuntimeError(f"make_package.py failed: {made.stderr.strip()}")
		archive = Path(building) / "ArchoDominion.zip"
		data = archive.read_bytes()
		stamp = json.loads((Path(building) / "ArchoDominion" / "dominion" / "version.json").read_text(encoding="utf-8"))
	zip_name = f"ArchoDominion-{version}.zip"
	replace(lambda path: path.write_bytes(data), out / zip_name)
	latest = {
		"version": version, "tag": tag, "commit": commit, "protocol": stamp["protocol"],
		"zip": zip_name, "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
	}
	replace(lambda path: path.write_text(json.dumps(latest, indent="\t") + "\n", encoding="utf-8"), out / "latest.json")
	for image in sorted(path for pattern in IMAGES for path in (repo / "site").glob(pattern)):
		content = image.read_bytes()
		replace(lambda path: path.write_bytes(content), out / image.name)
	template = (repo / "site" / "index.html").read_text(encoding="utf-8")
	replace(lambda path: path.write_text(page(template, zip_name, version, len(data)), encoding="utf-8"), out / "index.html")
	remove_old_zips(out)
	return f"Published {version} (protocol {stamp["protocol"]})."


def main(argv: list[str] | None = None) -> int:
	parser = argparse.ArgumentParser(description="Publish the client's latest release on the site, if it isn't already.")
	parser.add_argument("--out", type=Path, required=True, help="the folder the site serves (app.py's --folder)")
	parser.add_argument("--site", required=True, help="the site's address, which the client's -U looks for newer versions at")
	parser.add_argument("--server", help="the game server the client joins when its player's settings name none: host or host:port")
	parser.add_argument("--repo", type=Path, default=REPO, help="the clone to publish from (default: the one this script is in)")
	parser.add_argument("--no-fetch", action="store_true", help="publish from the clone as it is, without fetching first")
	args = parser.parse_args(argv)
	when = f"{datetime.now():%Y-%m-%d %H:%M}"  # each line of the log dated
	try:
		print(when, publish(args.repo, args.out, args.site, args.server, fetch=not args.no_fetch))
	except RuntimeError as error:
		print(when, error, file=sys.stderr)
		return 1
	return 0


if __name__ == "__main__":
	sys.exit(main())
