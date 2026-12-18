"""
A console client for Dominion games hosted with `dominion serve`, or created and joined on a
server that hosts several (`dominion hub`), which shows a menu of them first.

	python dominion.pyz --name Max                    a server on this machine, port 7777
	python dominion.pyz 192.168.1.20 --name Max       a server on another machine
	python dominion.pyz 192.168.1.20:7000 --token T   come back to your place in a game
	python dominion.pyz                               come back to the game dominion-rejoin.json says (see rejoin.py)

dominion.pyz is this package as one file, to send to anyone who wants to play: make_pyz.py makes
it. In the client folder, `python -m dominion_client` runs the package the same way.

It plays like the console game: you see the log as your player sees it, then each question,
answered by typing, with the same commands (help, cards, supply, status, coffers, quit). The
server words the prompts, in rich text, which this client shows with the cards in it in color and the players by name;
what the cards do is the encyclopedia's; this client words the log from the events' data (events.py), with card names
in color, lays everything out, and checks what's typed before
sending it, so a slip is caught here with the console's messages.

It needs Python 3.12 or later, and nothing outside its standard library. The messages are in the Kotlin project's IDEAS.md,
"Remote play: the protocol": one JSON object per line, each way, over TCP.

The modules, each using only ones listed before it:
	messages     what the server sends, read as classes
	encyclopedia the cards as printed (cost, types, text), from the file the Kotlin project makes
	parsing      what's typed, read as answers
	screen       how things are shown: amounts, colors, the cards' types and costs, columns, the log's lines
	supply       the Supply's numbers, the same all game, and a pile picked by number or name
	events       the log's lines, worded from the events' data
	autoplay     questions answered without asking, as the player sets in dominion.toml
	menu         a server with several games (dominion hub): the games shown, and creating or
	             joining one
	rejoin       dominion-rejoin.json, which keeps the way back to a game: written once seated, removed at the end
	connection   the connection to the server: a line of JSON each way
	client       one player's side of a game: what comes, shown, and the questions answered
	main         the command line, and coming back after a dropped connection

Starting a server on this machine for a test game is not part of the client: that is the
dominion_local package beside this one (see its __init__.py), which uses this one and is left out
of dominion.pyz.
"""
