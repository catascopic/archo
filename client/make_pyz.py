"""
Makes dominion.pyz: the client as one file, to send to anyone who wants to play. They run it with
Python 3.12 or later, and nothing else:

	python dominion.pyz 192.168.1.20 --name Ann

A .pyz is a zip of Python modules with a __main__.py that Python runs (the standard library's
zipapp). This one holds the dominion_client package, and the encyclopedia of cards from the data folder beside this one, and nothing else. Not
the dominion_local package beside it, which starts a game on this machine: it needs the Kotlin project.

	python make_pyz.py                 makes build/dominion.pyz, next to this script
	python make_pyz.py other.pyz       makes it there instead
"""

import shutil
import sys
import tempfile
import zipapp
from pathlib import Path

HERE = Path(__file__).resolve().parent

# What runs when the archive does. Not zipapp's own (its `main` option), which ignores what main()
# returns, so the exit status would be lost.
MAIN = """\
import sys

from dominion_client.main import main

sys.exit(main())
"""


def make_pyz(target: Path) -> Path:
	"""Makes the archive at target, replacing any that's there, and gives its path."""
	target.parent.mkdir(parents=True, exist_ok=True)
	with tempfile.TemporaryDirectory() as staging:
		root = Path(staging)
		shutil.copytree(HERE / "dominion_client", root / "dominion_client", ignore=shutil.ignore_patterns("__pycache__"))
		# The encyclopedia of cards, which the client reads from its own package (encyclopedia.py).
		shutil.copyfile(HERE.parent / "data" / "encyclopedia.json", root / "dominion_client" / "encyclopedia.json")
		(root / "__main__.py").write_text(MAIN, encoding="utf-8")
		zipapp.create_archive(root, target, interpreter="/usr/bin/env python3", compressed=True)
	return target


if __name__ == "__main__":
	made = make_pyz(Path(sys.argv[1]) if len(sys.argv) > 1 else HERE / "build" / "dominion.pyz")
	print(f"Made {made}")
