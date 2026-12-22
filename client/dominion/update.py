"""
-U, --update: the client brought up to the version its site has published, unzipped over its own folder.

The package's version.json (made by make_package.py) says which version it is and the site it's from. The site's
latest.json (made by the website's update.py, in its own repository, archo-site) says the version published, its zip and the zip's checksum. If they
differ, the zip is downloaded, checked, and each file in it written over the one in the client's folder: so
whatever isn't in the zip is kept (settings.toml, the rejoin file), and a file the same as it was isn't written
(Dominion.bat, which may be running). A copy run from the repository has no version.json, and isn't updated: git
does that.
"""

import hashlib
import io
import json
import re
import urllib.error
import urllib.request
import zipfile
from collections.abc import Callable
from pathlib import Path, PurePosixPath

VERSION_FILE = Path(__file__).resolve().parent / "version.json"
FOLDER_IN_ZIP = "ArchoDominion"  # the zip holds the client's folder (make_package.py's FOLDER_NAME)
ZIP_NAME = re.compile(r"ArchoDominion-[A-Za-z0-9._-]+\.zip")  # as the site names them: no other path
TIMEOUT_SECONDS = 30

Fetch = Callable[[str], bytes]


class UpdateFailed(Exception):
	"""Why the update couldn't be made, in words for the player."""


def fetch(url: str) -> bytes:
	"""What's at url. A plain User-Agent: some sites turn away Python's own."""
	request = urllib.request.Request(url, headers={"User-Agent": "dominion-client"})
	with urllib.request.urlopen(request, timeout=TIMEOUT_SECONDS) as response:
		return response.read()


def update(folder: Path, version_file: Path = VERSION_FILE, fetch: Fetch = fetch, say: Callable[[str], None] = print) -> int:
	"""Updates the client in folder, if its site has a newer version; gives the exit status (0 updated or up to date)."""
	try:
		say(bring_up_to_date(folder, version_file, fetch))
		return 0
	except UpdateFailed as e:
		say(str(e))
		return 1


def bring_up_to_date(folder: Path, version_file: Path, fetch: Fetch) -> str:
	"""Updates the client in folder, if it isn't the version published; says what it did."""
	current = this_version(version_file)
	site = current["site"].rstrip("/")
	try:
		latest = json.loads(fetch(f"{site}/latest.json"))
		version, zip_name, checksum = latest["version"], latest["zip"], latest["sha256"]
	except (urllib.error.URLError, OSError) as e:
		raise UpdateFailed(f"Couldn't reach {site} to see what's newest: {getattr(e, "reason", e)}")
	except (ValueError, KeyError, TypeError):
		raise UpdateFailed(f"{site} didn't say what's newest in a way this version understands: download it again from there.")
	if version == current["version"]:
		return f"Up to date: {version}."
	if not isinstance(zip_name, str) or not ZIP_NAME.fullmatch(zip_name):
		raise UpdateFailed(f"{site} names a download this version won't fetch ({zip_name!r}): download it again from there.")
	try:
		data = fetch(f"{site}/{zip_name}")
	except (urllib.error.URLError, OSError) as e:
		raise UpdateFailed(f"Couldn't download {zip_name}: {getattr(e, "reason", e)}")
	if hashlib.sha256(data).hexdigest() != checksum:
		raise UpdateFailed(f"{zip_name} didn't download whole (its checksum is wrong), so nothing was changed. Try again.")
	written = unzip_over(data, folder)
	return f"Updated from {current["version"]} to {version} ({written} files changed). Run it again to play."


def this_version(version_file: Path) -> dict:
	"""What version.json says, if it says a version and a site: else this copy can't be updated."""
	try:
		stamp = json.loads(version_file.read_text(encoding="utf-8"))
	except FileNotFoundError:
		stamp = {}
	except ValueError:
		raise UpdateFailed(f"{version_file} isn't readable, so this copy can't be updated: download it again.")
	if not stamp.get("version") or not stamp.get("site"):
		raise UpdateFailed("This copy wasn't downloaded from a site (it has no version), so -U can't update it. In a clone of the repository, git pull does.")
	return stamp


def unzip_over(data: bytes, folder: Path) -> int:
	"""
	Writes each file in the zip (its folder's, ArchoDominion/...) over the one in folder, unless it's the same already;
	gives how many it wrote. Every name is checked before anything is written: none may lead out of the folder.
	"""
	with zipfile.ZipFile(io.BytesIO(data)) as zipped:
		files = []
		for member in zipped.infolist():
			if member.is_dir():
				continue
			parts = PurePosixPath(member.filename).parts
			if len(parts) < 2 or parts[0] != FOLDER_IN_ZIP or any(part in ("..", "") or ":" in part or "\\" in part for part in parts):
				raise UpdateFailed(f"The download has a file this version won't write ({member.filename}), so nothing was changed.")
			files.append((folder.joinpath(*parts[1:]), zipped.read(member)))
	written = 0
	try:
		for path, content in files:
			if path.is_file() and path.read_bytes() == content:
				continue
			path.parent.mkdir(parents=True, exist_ok=True)
			path.write_bytes(content)
			written += 1
	except OSError as e:
		raise UpdateFailed(f"Couldn't write {e.filename}: {e.strerror}. The update is only partly done: download it again from the site.")
	return written
