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

	python3 -m dominion

The first time, it asks your name (up to 15 characters) and the server to join (its address, or
host:port if it isn't on port 1869), and keeps them in settings.toml. To join another server once, name it:
Dominion.bat 192.168.1.20.
On a server with several games, you choose one or create one from its menu.

In a game, type help to see the commands. A few:

	cards      what the cards you can choose do (cards all: every card in the game; cards 2: card 2)
	info       a short reminder of what each card on screen does (details: with every question)
	supply     the Supply
	undo       take back your last answer
	quit       leave (the game waits for you), back to the server's menu if it has one

Recommended kingdoms
--------------------
recommended-kingdoms.txt lists the kingdoms the Dominion Strategy Wiki recommends, each as the
line that creates a game of it: paste one at the menu of a server with several games.

Your settings
-------------
settings.toml, in this folder, is made the first time you play, and explains each setting: your
name, the server to join, and autoplay (questions answered for you where one answer is clearly
right). Open it in any text editor. To be asked what autoplay would answer, just after one decision,
add -m to that answer ("2 -m"): you're asked until a question you'd be asked anyway.

Leaving and coming back
-----------------------
On a server with several games, leaving a game, or finishing it, takes you back to the menu: quit
there to stop. A game you left is marked in the list, and joining it takes you back.
Once a game has started, rejoin.json in this folder keeps your place: if you quit, or the
connection drops, run the client again and it takes you back. It's removed when the game is over.
In a game against bots only, quit asks whether to end the game for good instead.

Updating
--------
Double-click Update.bat (or in a terminal in this folder, Dominion.bat -U; elsewhere, python3 -m
dominion -U). It gets the newest version from the site this one came from and puts it over this
folder, then stops: run it again to play. Or download the new version and unzip it over this
folder yourself.

Either way, your settings and your place in a game are kept: they aren't in the download. Keep
files of your own out of the dominion folder, which is the download's: the client itself. If anything ever goes wrong, delete this folder and download it
again (keep settings.toml, your settings).

Command line
------------
Dominion.bat --help (or python3 -m dominion --help) lists the options: --name for another
name for one game, --plain for plain text with no emoji or colors, and more.
