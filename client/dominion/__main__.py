"""
Runs the client: python -m dominion --name Max. Or this file by its path, from any folder, as Dominion.bat does.

Nothing here may need Python 3.12, which the rest of the package does, so that an older Python is told it's too old
rather than failing on the package's syntax. Dominion.bat says the same before it runs this; this says it elsewhere.
"""

import os
import sys

if sys.version_info < (3, 12):
	print("Dominion needs Python 3.12 or later, and this is " + sys.version.split()[0] + ".")
	print("Get it from https://www.python.org/downloads/")
	sys.exit(1)

if not __package__:
	# Run by its path: Python looks for modules in this file's folder, so it's told the one above, where the package is,
	# and that this is part of it, for the import below.
	sys.path[0] = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
	__package__ = "dominion"

from .main import main  # noqa: E402 (after the version check, which must come first)


def pause_if_asked() -> None:
	"""
	Double-clicked, Dominion.bat's window would close when the client stops, before its last lines could be read: so
	it sets DOMINION_PAUSE, and this waits for Enter. In Python, not the batch file, so the batch file has nothing left
	to read after running the client (see Dominion.bat).
	"""
	if os.environ.get("DOMINION_PAUSE") == "1":
		try:
			input("Press Enter to close this window.")
		except (EOFError, KeyboardInterrupt):
			pass


try:
	status = main()
except KeyboardInterrupt:
	status = 1
finally:
	pause_if_asked()
sys.exit(status)
