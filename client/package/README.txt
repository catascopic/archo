Dominion
========

A console client for playing Dominion, the card game, against people and bots on a Dominion server.

What it needs
-------------
Python 3.12 or later, from https://www.python.org/downloads/ (on Windows, tick "Add python.exe to
PATH" when installing). Nothing else.

Playing
-------
On Windows, double-click Dominion.bat. Elsewhere, run this in this folder:

	python3 -m dominion_client

The first time, it asks your name (up to 15 characters) and the server to join (its address, or
host:port if it isn't on port 1869), and keeps them in dominion.toml. To join another server once, name it:
Dominion.bat 192.168.1.20.
On a server with several games, you choose one or create one from its menu.

In a game, type help to see the commands. A few:

	cards      what the cards you can choose do (cards all: every card in the game; cards 2: card 2)
	info       a short reminder of what each card on screen does (details: with every question)
	supply     the Supply
	undo       take back your last answer
	quit       leave (the game waits for you)

Recommended kingdoms
--------------------
recommended-kingdoms.md lists the kingdoms the Dominion Strategy Wiki recommends, each as the
options that set it up exactly. On a server with several games, create one with them: new, then
-e and the cards (as the file says, --exact is -e and --cards is -c).

Your settings
-------------
dominion.toml, in this folder, is made the first time you play, and explains each setting: your
name, the server to join, and autoplay (questions answered for you where one answer is clearly
right). Open it in any text editor. To be asked what autoplay would answer, just after one decision,
add -m to that answer ("2 -m"): you're asked until a question you'd be asked anyway.

Leaving and coming back
-----------------------
While you're in a game, dominion-rejoin.json in this folder keeps your place: if you quit, or the
connection drops, run the client again and it takes you back. It's removed when the game is over.

Updating
--------
Unzip the new version over this folder. Your settings and your place in a game are kept: they
aren't in the download.

Command line
------------
Dominion.bat --help (or python3 -m dominion_client --help) lists the options: --name for another
name for one game, --plain for plain text with no emoji or colors, and more.
