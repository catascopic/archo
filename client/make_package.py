"""
Makes the client's download: a folder, Dominion, and the same as a zip, Dominion.zip, to send to anyone who
wants to play. They unzip it and run Dominion.bat (or `python3 -m dominion_client` in it), with Python 3.12 or
later and nothing else.

	Dominion/
		Dominion.bat       runs the client from this folder (package/Dominion.bat)
		Update.bat         updates it from the site it came from, keeping the player's settings (Dominion.bat -U)
		README.txt         how to play (package/README.txt)
		recommended-kingdoms.md   the wiki's Recommended Kingdoms, as the options that set each one up (copied as it is)
		dominion_client/   the client, the encyclopedia of cards in it, and defaults.toml, every setting's default,
		                   and version.json: which version this is, the protocol it speaks, and the site it's from

It has no dominion.toml, the player's settings, which the client makes the first time it runs: so a new
version unzipped over an old one keeps them. Nor the dominion_local package, which starts a game on this
machine: it needs the Kotlin project beside it.

	python make_package.py                         makes build/Dominion and build/Dominion.zip, next to this script
	python make_package.py --out somewhere         makes them in somewhere instead
	python make_package.py --server host:port      and the client joins that server when its player's settings name none
	                                               (it's put in defaults.toml)
	python make_package.py --version client-43 --site https://dominion.example.com
	                                               says which version it is, and the site its newer versions are on
	                                               (both put in version.json; the site's publish.py does this)
"""

import argparse
import json
import shutil
import sys
import zipfile
from pathlib import Path

from dominion_client.messages import PROTOCOL_VERSION
from dominion_client.settings import save_setting

HERE = Path(__file__).resolve().parent
FOLDER_NAME = "Dominion"
# Files of the package's own, copied with Windows line endings: a batch file needs them, and Notepad shows them best.
PACKAGE_FILES = ["Dominion.bat", "Update.bat", "README.txt"]
# Files beside this script, copied as they are.
COPIED_FILES = ["recommended-kingdoms.md"]


def make_package(out: Path, server: str | None = None, version: str | None = None, site: str | None = None) -> tuple[Path, Path]:
	"""
	Makes the folder and the zip in out, replacing any that are there, and gives their paths. The package's version.json
	says version and site, or null for those not given (a package made by hand, not published).
	"""
	folder, archive = out / FOLDER_NAME, out / f"{FOLDER_NAME}.zip"
	if folder.exists():
		shutil.rmtree(folder)
	folder.mkdir(parents=True)
	shutil.copytree(HERE / "dominion_client", folder / "dominion_client", ignore=shutil.ignore_patterns("__pycache__"))
	for name in PACKAGE_FILES:
		text = (HERE / "package" / name).read_text(encoding="utf-8")
		(folder / name).write_bytes(text.replace("\r\n", "\n").replace("\n", "\r\n").encode("utf-8"))
	for name in COPIED_FILES:
		shutil.copyfile(HERE / name, folder / name)
	if server is not None:
		save_setting(folder / "dominion_client" / "defaults.toml", "server", server)
	stamp = {"version": version, "protocol": PROTOCOL_VERSION, "site": site}
	(folder / "dominion_client" / "version.json").write_text(json.dumps(stamp, indent="\t") + "\n", encoding="utf-8")
	archive.unlink(missing_ok=True)
	with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as zipped:
		for path in sorted(folder.rglob("*")):
			zipped.write(path, path.relative_to(out).as_posix())
	return folder, archive


def main(argv: list[str] | None = None) -> int:
	parser = argparse.ArgumentParser(description="Make the client's download: the Dominion folder, and Dominion.zip.")
	parser.add_argument("--out", type=Path, default=HERE / "build", help="where to make them (default: build, next to this script)")
	parser.add_argument("--server", help="the server it joins when its player's settings name none: host or host:port")
	parser.add_argument("--version", help="which version it is, for version.json (the release's tag)")
	parser.add_argument("--site", help="the address of the site its newer versions are on, for version.json")
	args = parser.parse_args(argv)
	folder, archive = make_package(args.out, args.server, args.version, args.site)
	print(f"Made {folder} and {archive}")
	return 0


if __name__ == "__main__":
	sys.exit(main())
