"""One player's side of a game: what the server sends, shown, and its questions answered by the person at the keyboard."""

import queue
import re
import signal
import threading
from collections.abc import Callable, Collection, Sequence
from pathlib import Path

from . import menu
from .autoplay import AUTOPLAY_TREASURES, CHANGELING_ASK, SETTINGS, Autoplay, SupplyPick, supply_pick
from .events import EventRenderer
from .messages import (
	Ask, AmountAsk, BoonsInfo, BuyAsk, HexesInfo, CardsAsk, Cost, GameOver, NameAsk, OfferedCard, OptionAsk, OptionKey, OptionsAsk, OrderAsk, PaymentAsk, PlayerView, SeenCard, YesNoAsk, ZoneRef, ask_from_json,
	reply_to,
)
from .rejoin import Rejoin, delete as delete_rejoin, save as save_rejoin
from .parsing import (
	BadInput, forced_answer, parse_amount, parse_cards, parse_name, parse_options, parse_order, parse_payment, parse_yes_no, pick_index, range_hint, squash,
	written_payment,
	to_int, tokens, without_manual_flag,
)
from .result import result_lines
from .screen import NAME_WIDTH, TYPE_ORDER, CardBook, Column, Screen, collapse_repeats, join_bonuses, plain
from .supply import Slot, pick_slot, supply_numbers, supply_slots


class Quit(Exception):
	"""The player leaves the program: they typed quit at the menu, or their input ended."""


class LeftGame(Exception):
	"""The player leaves the game they're in, or its lobby: back to the server's menu, if it has one (see main.run)."""


class TakenBack(Exception):
	"""The question the person is answering no longer stands: someone undid, back to before it."""


# How long the game's loop waits for the server at a time, before seeing whether Ctrl+C was pressed.
WAIT_SLICE = 0.5  # seconds

PAUSED = "Paused. Type undo (\"undo 3\": your last 3 answers), cards, autoplay or quit; + or - to vote on an undo; Enter goes back to the game, and Ctrl+C leaves the game."

# Types too many cards have to say what cards from several piles have in common (see piles_title).
COMMON_TYPES = {"Action", "Treasure", "Victory", "Night", "Duration", "Attack", "Reaction"}

# A zone of cards set aside by a card, as the server names it ("set aside with Crypt", "Ann's set aside by Possession"): what
# comes before the card, and the card.
SET_ASIDE_BY = re.compile(r"(.*set aside) (?:with|by) (.+)")


# What votes on someone's undo, at any prompt: + (or allow) allows it, - (or refuse) refuses it.
VOTES = {"+": True, "allow": True, "-": False, "refuse": False}


def costs_a_villager(question: dict, ask: Ask | None) -> bool:
	"""
	Whether question is the Action phase's, asked with no Actions left: the server goes on asking while there are
	Villagers to spend, and an Action played now spends one.
	"""
	if getattr(ask, "step", None) != "actionPhase" or question.get("villagers", 0) == 0:
		return False
	turn = PlayerView.from_json(question["view"]).turn
	return turn is not None and turn.actions == 0


def names_of(cards: Sequence[SeenCard] | None) -> list[str]:
	return [card.name for card in cards or ()]


def zone_key(zone: ZoneRef | None) -> tuple | None:
	"""What tells zones apart: their kind, whose they are, and their name, but for a hand or what's in play (one each)."""
	if zone is None:
		return None
	return zone.kind, zone.owner, "" if zone.kind in ("HAND", "PLAY") else zone.name


def zone_cards(view: PlayerView, zone: ZoneRef | None) -> tuple[tuple[SeenCard, ...] | None, int]:
	"""What the view has of a zone: its cards, if they can be seen (None if not, or if the view doesn't have them), and how many."""
	if zone is None:
		return None, 0
	if zone.owner is None:
		return (view.trash, len(view.trash)) if zone.kind == "TRASH" else (None, 0)
	player = view.players[zone.owner]
	if zone.kind == "HAND":
		return player.hand, player.hand_size
	if zone.kind == "PLAY":
		return player.in_play, len(player.in_play)
	for info in player.zones:
		if zone_key(info.zone) == zone_key(zone):
			return info.cards, info.count
	return None, 0


class Client:
	"""
	One player's side of a game: shows what the server sends, and has the person at the keyboard
	answer its questions. read_line gives the next line typed, or None once input has ended.
	"""

	def __init__(
		self, screen: Screen, read_line: Callable[[], str | None], autoplay: Autoplay = Autoplay(), can_come_back: bool = True,
	):
		self.screen = screen
		# Whether the game goes on without the player, to come back to with their token: not in a
		# local game, whose server stops when the player leaves.
		self.can_come_back = can_come_back
		self.read_line = read_line
		self.autoplay = autoplay
		# The player's name, to say hello with at a server's menu: set by main, and by the server once they're seated.
		self.name: str | None = None
		# Where to keep the token to come back with (see rejoin.py), and the address of the server it's for: set by
		# main, left unset where the person can't come back or isn't to have a file.
		self.rejoin_file: Path | None = None
		self.server_address = ""
		self.details = False  # whether every question says what the cards in it do, as 'info' does (the 'details' command)
		self.typing = False  # whether the person is typing a line: then Ctrl+C leaves
		self.ctrl_c = False  # whether Ctrl+C was pressed while waiting for the server: see play
		self.menu_seen = False  # whether the server has a menu, of several games, to go back to: known once it sends one
		# The started games the person has left, on a server with a menu, by number: the token to go back to each with, the last left last.
		self.left_games: dict[int, str] = {}
		self.start_afresh()

	def start_afresh(self) -> None:
		"""Everything kept of one game, and of the choice of one, as it is before there is one."""
		self.token: str | None = None
		self.token_refused = False  # whether the server refused the token: the game is over or gone
		self.seated = False  # on this connection
		self.newly_seated = False  # whether they've been seated with no token of their own, so they're to be told it
		self.at_menu = False  # whether the server has sent its games on this connection, to choose from
		self.welcomed = False
		self.over = False
		self.events_shown = 0  # of the game's events, so a replay after a dropped connection doesn't show them again
		self.events_received = 0  # since the last welcome
		# The events received since the last welcome, and the log's wording of them (which is told every one, shown or
		# not, to know where the game stands): kept to go back to an earlier point, for an undo (see new_renderer).
		self.seen_events: list[dict] = []
		self.renderer: EventRenderer | None = None
		self.question: dict | None = None
		self.players: list[str] = []
		self.you = 0  # this player's seat
		self.cheats = False  # whether the server lets players cheat ('give'), for testing
		self.waiting_for: int | None = None  # the seat last said to be keeping the game waiting, until something moves on
		# Whether the game has waited for someone else since the person was last asked something (or
		# has just started, with other people in it): if so, the next question they're asked rings the
		# bell, to call them back to the game.
		self.waited = False
		self.info_names: list[str] = []  # the cards in the question shown last, for 'info': set as it's shown (see show_details)
		self.numbered: dict[int, str] = {}  # the card each number in the question shown last picks, for 'card 2': set as it's shown
		# Answering with -m turns autoplay off until a question the person would be asked anyway ("2 -m": Ironworks a
		# Silver, then exchange it for a Changeling), so it asks what it would have answered meanwhile.
		self.manual = False
		# Whether manual mode was on as each question was asked (by its id), so going back to one by undo puts it back as
		# it was then: undoing the answer that said -m takes manual mode back with it.
		self.manual_before: dict[int, bool] = {}
		self.last_pick: SupplyPick | None = None  # the person's last pick from the Supply, for autoplay (Changeling's)
		self.autoplay_paused = False  # whether the person has turned autoplay off for now, to be asked everything (the 'autoplay' command)
		# The ids of the questions the person answered (not autoplay), in order: 'undo' goes back to the last.
		self.answered: list[int] = []
		self.undone_to: int | None = None  # the question an undo went back to, which the person answers, not autoplay
		self.answering = False  # whether a question is being put to the person, from showing it to their answer
		self.pausing = False  # whether the person is in the pause (see paused)
		self.rang = False  # whether the bell has rung for the next question already, while paused (see keep_reading)
		# The undos the server has said were done ("undone"), as read (keep_reading, on its thread) and as
		# handled (undo_done): while more are read than handled, the question being answered is from before one.
		self.undos_read = 0
		self.undos_handled = 0
		self.undo_rule = "free"  # who has to allow an undo: free (nobody), majority or unanimous
		# Someone else's undo request ("undoRequest") the person can still vote on: set and cleared by
		# keep_reading as requests come and are decided, and cleared here once they vote.
		self.undo_request: dict | None = None
		# The question the person asked to undo from, where others have to allow it: asked again once
		# the server says it's asking them, since it still stands until they do.
		self.ask_again: dict | None = None
		self.connection = None  # the connection being played on, for a vote typed at a question
		# On a server with several games: the games there, as last sent (set by keep_reading, as they
		# come), as last shown, whether the person is at the menu's prompt, and whether their choice
		# has been sent, and its answer not yet come (then a list that comes isn't shown).
		self.games: list[dict] = []
		self.games_shown: list[dict] | None = None
		self.choosing = False
		self.choice_sent = False
		self.going_back: str | None = None  # the token of the game the person last chose to go back to
		# The kingdom the lobby showed last (shown again only when another is dealt), and the one the person has
		# answered about, if they're the one who chooses: a lobby that comes after was sent before their answer got there.
		self.lobby_seed: int | None = None
		self.kingdom_answered: int | None = None
		self.choosing_kingdom = False  # whether the person is being asked about the kingdom: then they're told who joins as they do
		# The game's Bane (Young Witch's), from the welcome, and the Supply's numbers (see supply.py), worked out once a
		# question about the Supply needs them.
		self.bane: str | None = None
		self.numbers: dict[str, int] | None = None

	def line(self, text: str = "") -> None:
		self.screen.line(text)

	@property
	def has_menu(self) -> bool:
		"""
		Whether leaving a game goes back to a menu: on a server with several games (whose tokens start with the
		game's number), with a name to say hello with. Not a game hosted alone, which is all its server has.
		"""
		return self.can_come_back and self.name is not None and (self.menu_seen or self.game_number is not None)

	@property
	def game_number(self) -> int | None:
		"""The number of the game the player is in, on a server with several: what its token starts with."""
		number, dot, _ = (self.token or "").partition(".")
		return int(number) if dot and number.isdecimal() else None

	def back_to_menu(self) -> None:
		"""
		Done with the game, for the server's menu: forgets it, but for the way back to it if it goes on. The rejoin
		file is then for the last game left that does.
		"""
		if self.game_number is not None and self.token is not None:
			self.left_games.pop(self.game_number, None)
			if self.welcomed and not self.over and not self.token_refused:
				self.left_games[self.game_number] = self.token
		self.connection = None  # so a thread still reading the old one changes nothing more
		self.menu_seen = True
		self.start_afresh()
		self.screen.book = CardBook([])
		self.keep_last_left()

	def keep_last_left(self) -> None:
		"""Makes the rejoin file the way back to the last game left that goes on, if there is one."""
		if self.left_games:
			self.keep_rejoin_file(list(self.left_games.values())[-1])

	@property
	def book(self) -> CardBook:
		return self.screen.book

	def play(self, connection, hello: dict) -> None:
		"""
		Says hello on connection, then shows what comes and answers questions until the game is
		over. Ctrl+C pauses (see paused), whether the game is waiting for someone else or for this
		player; Ctrl+C again, while paused, leaves.

		What the server sends is read on a thread of its own (keep_reading), and handed over here in
		order: so it's read while the person types too, and an undo by someone else can tell them
		at once that the question they're answering was taken back.

		Python runs a Ctrl+C handler wherever the program is when it gets to it, and the usual one
		raises KeyboardInterrupt there: just after a message was taken, it would be lost. So while
		this plays, in the main thread, where Ctrl+C is handled, the handler raises only while the
		person types, when nothing is lost; otherwise it notes the Ctrl+C, and this loop pauses for
		it between waits for the server.
		"""
		self.seated = self.at_menu = self.token_refused = self.choice_sent = False
		in_main_thread = threading.current_thread() is threading.main_thread()
		previous = signal.signal(signal.SIGINT, self.on_ctrl_c) if in_main_thread else None
		# One for each connection: a thread still reading an old one, about to end, puts nothing here.
		messages: queue.Queue[dict | Exception] = queue.Queue()
		self.connection = connection
		threading.Thread(target=self.keep_reading, args=(connection, messages), daemon=True).start()
		try:
			connection.send(hello)
			while not self.over:
				if self.ctrl_c:
					self.ctrl_c = False
					reply = self.paused()
				else:
					try:
						message = messages.get(timeout=WAIT_SLICE)
					except queue.Empty:
						continue  # nothing yet; a Ctrl+C gets its chance here
					if isinstance(message, Exception):
						raise message  # what ended the reading: ConnectionLost, for run to handle
					try:
						reply = self.handle(message)
					except TakenBack:
						reply = None  # the undo that took it back comes next
					finally:
						self.answering = False
				if reply is not None:
					connection.send(reply)
		finally:
			if in_main_thread:
				signal.signal(signal.SIGINT, previous)

	def keep_reading(self, connection, messages: queue.Queue) -> None:
		"""
		Reads what the server sends, on a thread of its own, and puts each message on messages, for
		play, in order; at the end, what ended the reading (ConnectionLost when the connection is
		closed). It shows nothing, but a few things, at once. Who joins, while
		the person chooses the kingdom, and that the games have changed, while they choose one. And two with the bell. An undo by someone else
		while a question is put to the person, which takes it back: they're told in red, since they
		may be thinking about it, and asked to press Enter to leave it; what they typed goes nowhere
		(see read), and the rest of the undo is handled in its turn (undo_done). And a question for
		them while they're paused, which autoplay won't answer: their go has come, and Enter takes
		them back to it.
		"""
		while True:
			try:
				message = connection.receive()
			except Exception as e:  # ConnectionLost, or a line that isn't JSON
				messages.put(e)
				return
			if connection is not self.connection:
				return  # the person has gone on to another
			if message.get("type") == "undone":
				self.undos_read += 1
				self.undo_request = None  # the undo asked for is done, if one was
				by = message.get("by", self.you)
				if self.answering and by != self.you:
					self.line()
					# No newline: the cursor waits after it, for the Enter, whose echo ends the line.
					self.screen.write(self.screen.warn(f"[WARNING] {self.name_of(by)} used undo, so the decision you're making no longer stands. Press Enter to leave it.") + " ")
					self.screen.bell()
			elif message.get("type") == "undoRequest" and message["by"] != self.you:
				self.undo_request = message
				if self.answering or self.pausing:
					# Their question, or the pause, still stands: they can vote at its prompt.
					self.line()
					self.line(self.screen.call(self.undo_asked(message)) + " " + self.screen.call("+ to allow, - to refuse."))
					self.screen.write("(paused) > " if self.pausing else "> ")
					self.screen.bell()
			elif message.get("type") == "undoRefused" and self.undo_request and self.undo_request["request"] == message["request"]:
				self.undo_request = None
			elif message.get("type") == "games":
				self.games = message["games"]
				if self.choosing and self.games != self.games_shown:
					self.line()
					self.screen.write("(The games here have changed: Enter shows them.) ")
			elif message.get("type") == "lobby" and self.choosing_kingdom:
				self.line()
				self.line(self.here(message))
				self.screen.write("(Enter to play this kingdom, r for another) > ")
				if not message["waitingFor"]:
					self.screen.bell()  # they're keeping everyone waiting now
			elif message.get("type") == "question" and self.pausing and not self.answering and self.autoplayed(message) is None:
				self.rang = True  # so showing it doesn't ring again
				self.line()
				self.screen.write(self.screen.call("It's your decision. Enter goes back to the game.") + " ")
				self.screen.bell()
			messages.put(message)

	def undo_asked(self, request: dict) -> str:
		"""What someone else's undo request asks: who, how far back, and how much of the person's own it takes back."""
		mine = request["takesBack"]
		yours = f", which takes back {mine} of your decisions" if mine else ""
		return f"{self.name_of(request["by"])} asks to undo, back to turn {request["turn"]}{yours}."

	def show_open_vote(self) -> None:
		"""Under a question: someone else's undo, if one is waiting for the person's vote, which they can give at its prompt."""
		request = self.undo_request
		if request is not None:
			self.line(self.screen.call(self.undo_asked(request)) + " " + self.screen.call("+ to allow, - to refuse."))

	def vote(self, allow: bool) -> dict | None:
		"""
		The vote to send on the undo request open, if there is one, which the person has voted on
		now; or None, once they're told there's none (decided already, or never asked).
		"""
		request = self.undo_request
		if request is None:
			self.line("There's no undo to vote on.")
			return None
		self.undo_request = None
		self.line(f"You {"allowed" if allow else "refused"} {self.name_of(request["by"])}'s undo.")
		return {"type": "undoVote", "request": request["request"], "allow": allow}

	def ask_vote(self, request: dict) -> dict | None:
		"""
		Asks the person to vote on someone else's undo request, which came while they weren't being
		asked anything: gives the vote, or None if it was decided before they did. Ctrl+C pauses.
		"""
		self.line(self.undo_asked(request))
		while True:
			self.screen.write("Allow it? + to allow, - to refuse > ")
			try:
				text = self.read()
			except KeyboardInterrupt:
				undo = self.paused()
				if undo is not None:
					return undo
				continue
			if text is None:
				raise Quit()
			command = text.strip().lower()
			if command in ("quit", "exit"):
				return self.leave()
			if command in VOTES:
				if self.undo_request is not request:
					self.line("It was decided before you voted.")
					return None
				return self.vote(VOTES[command])
			self.line("Type + to allow it, or - to refuse it.")

	def name_of(self, seat: int) -> str:
		return self.players[seat] if seat < len(self.players) else f"seat {seat}"

	@property
	def question_taken_back(self) -> bool:
		"""Whether the question being put to the person was taken back: an undo has come that isn't handled yet, so it's from before it."""
		return self.answering and self.undos_read > self.undos_handled

	def on_ctrl_c(self, signum, frame) -> None:
		"""The Ctrl+C handler while playing: see play."""
		if self.typing:
			raise KeyboardInterrupt()
		self.ctrl_c = True

	def read(self) -> str | None:
		"""
		The next line the person types, or None once input has ended. Ctrl+C raises
		KeyboardInterrupt, as input() does: while they type, and also if it was pressed just before,
		while the client was busy showing what came (a question, say), which is where they pause.
		TakenBack if the question they're answering was taken back, before they type or while they
		do: then what they typed was for it, and goes nowhere.
		"""
		if self.question_taken_back:
			raise TakenBack()
		if self.ctrl_c:
			self.ctrl_c = False
			raise KeyboardInterrupt()
		self.typing = True
		try:
			text = self.read_line()
		finally:
			self.typing = False
		if self.question_taken_back:
			raise TakenBack()
		return text

	def leave(self) -> dict:
		"""
		'quit' during the game. In a game against bots only, the person is asked whether to end it for
		good: then it gives the message that does ("abandon"), and the server sends the result, which
		ends the game here too. Otherwise, or if they'd rather keep it, they leave it (LeftGame), to come
		back to with their token (or the rejoin file). A game with other people goes on without them.
		"""
		if self.with_people or not self.can_come_back:
			raise LeftGame()
		self.line("No leaves it, to come back to later.")
		while True:
			self.screen.write("End this game for good? (y/N) > ")
			try:
				text = self.read()
			except KeyboardInterrupt:
				raise LeftGame()
			if text is None:
				raise Quit()
			try:
				end = parse_yes_no(text.strip(), default=False)
			except BadInput as e:
				self.line(str(e))
				continue
			if end:
				return {"type": "abandon"}
			raise LeftGame()

	def paused(self) -> dict | None:
		"""
		Ctrl+C during the game, while waiting for the server or at a question: a pause, in which the
		person can undo, look at the cards or autoplay, or leave. Gives the undo to send, if they ask
		for one; Enter goes back to the game. What the server sends meanwhile waits for them. Ctrl+C
		again leaves the game, so a single Ctrl+C never does; before the game starts, Ctrl+C leaves at once.
		"""
		if not self.welcomed or self.over:
			raise LeftGame() if self.seated else Quit()
		self.line()
		self.pausing = True
		try:
			return self.pause()
		finally:
			self.pausing = False

	def pause(self) -> dict | None:
		"""The pause's commands, until one ends it: see paused."""
		while True:
			self.screen.write("(paused) > ")
			try:
				text = self.read()
			except KeyboardInterrupt:
				raise LeftGame()  # Ctrl+C again
			if text is None:
				raise Quit()
			command = text.strip().lower()
			words = tokens(command)
			if not command:
				self.line("Back to the game.")
				return None
			elif command in ("quit", "exit"):
				return self.leave()
			elif words[:1] in (["cards"], ["card"]):
				try:
					self.cards_command(words[1:], {})  # no question shown, so no numbers
				except BadInput as e:
					self.line(str(e))
			elif command == "autoplay":
				self.switch_autoplay()
			elif command in VOTES:
				vote = self.vote(VOTES[command])
				if vote is not None:
					self.connection.send(vote)
			elif words and words[0] == "undo":
				try:
					return {"type": "undo", "question": self.undo_target(words[1:])}
				except BadInput as e:
					self.line(str(e))
			else:
				self.line(PAUSED)

	def handle(self, message: dict) -> dict | None:
		"""Shows message, and gives the reply to send, if it needs one. Kinds this client doesn't know are skipped."""
		kind = message.get("type")
		if kind == "games":
			self.at_menu = self.menu_seen = True
			# Not while a choice is on its way: its answer comes next, and then the games again if it was refused.
			return None if self.choice_sent else self.choose_game()
		elif kind == "seated":
			self.choice_sent = False
			self.seated = True
			self.name = message["name"]
			if self.token is None:
				self.newly_seated = True
				self.line(f"You're in as {self.name}.")
			self.token = message["token"]
		elif kind == "lobby":
			return self.lobby(message)
		elif kind == "error":
			self.choice_sent = False
			self.line(f"The server says: {message["reason"]}")
			if message.get("tokenRefused"):
				self.forget_token()
			elif self.seated and not self.welcomed and self.kingdom_answered is not None:
				self.kingdom_answered = None
				return self.choose_kingdom()  # another couldn't be dealt
		elif kind == "welcome":
			self.welcome(message)
		elif kind == "events":
			self.show_events(message["events"])
		elif kind == "waiting":
			# Said once while the same player keeps deciding, and again on a new turn or after your own question.
			seat = message["player"]
			self.waited = True
			if seat != self.waiting_for:
				self.waiting_for = seat
				name = self.players[seat] if seat < len(self.players) else f"seat {seat}"
				self.line(f"Waiting for {name}...")
		elif kind == "question":
			self.question = message
			self.waiting_for = None
			view = PlayerView.from_json(message["view"])
			# The cards' types as they are now, for this question and what's shown until the next one.
			self.book.types_now = view.types_now
			self.book.costs_now = view.costs_now
			# Gone back to by an undo, it's the person's to answer again, whatever autoplay would say.
			again, self.undone_to = message["id"] == self.undone_to, None
			if again:
				self.line(f"Undone: back to turn {view.turn.number}." if view.turn else "Undone.")
			return self.answer(message, autoplay=not again)
		elif kind == "undone":
			self.undo_done(message)
		elif kind == "undoRequest":
			return self.undo_requested(message)
		elif kind == "undoRefused":
			self.undo_refused(message)
		elif kind == "rejected":
			self.ask_again = None  # asked again here, if it's still the question
			self.line(f"The server says: {message["reason"]}")
			if self.question is not None and message["question"] == self.question["id"]:
				# The person answers, even if autoplay did before: it would only be turned down again.
				return self.answer(self.question, autoplay=False)
		elif kind == "gameOver":
			self.line()
			for text in result_lines(GameOver.from_json(message), self.players, self.you, self.screen):
				self.line(text)
			self.over = True
			self.remove_rejoin_file()
		return None

	def forget_token(self) -> None:
		"""
		The server has no game with the token sent: this one, coming back to a game, or the last one the person
		went back to from the menu, where they still are. So the way back to that game goes.
		"""
		if self.at_menu:
			self.left_games = {number: token for number, token in self.left_games.items() if token != self.going_back}
		else:
			self.token_refused = True
		self.remove_rejoin_file()
		self.keep_last_left()

	def keep_rejoin_file(self, token: str) -> None:
		"""Saves where to come back to, if there's to be a file; one that can't be written (a read-only folder) only means no file."""
		if self.rejoin_file is None or not self.can_come_back or self.name is None:
			return
		try:
			save_rejoin(self.rejoin_file, Rejoin(self.server_address, self.name, token))
		except OSError as e:
			self.line(f"Couldn't write {self.rejoin_file.name} to come back with: {e}")
			self.rejoin_file = None

	def remove_rejoin_file(self) -> None:
		if self.rejoin_file is not None:
			try:
				delete_rejoin(self.rejoin_file)
			except OSError:
				pass

	def lobby(self, message: dict) -> dict | None:
		"""
		Who's here before the game starts. In a game whose kingdom is chosen, the message has the kingdom
		dealt (shown when it's new) and the creator, who's asked whether to play it, whether or not everyone is
		here yet: that gives the message to send, start or reroll. The others are told who they wait for. Once
		it's settled, the game starts by itself when everyone is here.
		"""
		setup = message.get("setup")
		creator = message.get("creator")
		if setup is not None and setup["seed"] != self.lobby_seed:
			self.lobby_seed = setup["seed"]
			cards = [*setup["kingdom"], *setup.get("extraPiles", {}).values()]
			self.screen.book = CardBook(
				cards, setup.get("events", []), setup.get("landmarks", []),
				boons=setup.get("boons", []), hexes=setup.get("hexes", []), states=setup.get("states", []),
				artifacts=setup.get("artifacts", []), projects=setup.get("projects", []),
			)
			self.line()
			self.show_setup(setup)
			self.line()
		self.line(self.here(message))
		if setup is None or message.get("settled") or setup["seed"] == self.kingdom_answered:
			return None
		if creator != self.name:
			self.line(f"{creator} is choosing the kingdom.")
			return None
		return self.choose_kingdom()

	@staticmethod
	def here(lobby: dict) -> str:
		"""Who's in the lobby, and how many more the game waits for."""
		waiting = lobby["waitingFor"]
		return f"Here: {", ".join(lobby["players"])}. " + (f"Waiting for {waiting} more player(s) to join." if waiting else "Everyone's here.")

	def choose_kingdom(self) -> dict:
		"""Asks the creator of the game whether to play the kingdom shown: the message to send, start or reroll. LeftGame if they'd rather leave."""
		while True:
			self.line("Play this kingdom? (Enter to play it, r for another, q to leave)")
			self.screen.write("> ")
			self.choosing_kingdom = True
			try:
				text = self.read()
			except KeyboardInterrupt:
				raise LeftGame()
			finally:
				self.choosing_kingdom = False
			if text is None:
				raise Quit()
			match text.strip().lower():
				case "":
					self.kingdom_answered = self.lobby_seed
					return {"type": "start"}
				case "r":
					self.kingdom_answered = self.lobby_seed
					return {"type": "reroll"}
				case "q" | "quit" | "exit":
					raise LeftGame()
			self.line("Type nothing to play it, r for another kingdom, or q to leave.")

	def choose_game(self) -> dict:
		"""
		The menu of a server with several games: shows them, and reads what's typed until it's a game
		to create or join, which it gives, as the message to send. Enter shows the games again, as
		they are now: if they change while the person types, they're told. Leaving here leaves the program.
		"""
		self.show_games()
		self.line("Type new to create a game ('help' says how), join and a game's number to join it, or quit.")
		while True:
			self.screen.write("> ")
			self.choosing = True
			try:
				text = self.read()
			except KeyboardInterrupt:
				raise Quit()
			finally:
				self.choosing = False
			if text is None:
				raise Quit()
			command = text.strip()
			if command.lower() in ("q", "quit", "exit"):
				raise Quit()
			elif (help_lines := menu.help_for(command)) is not None:
				for line in help_lines:
					self.line(line)
			elif not command:
				self.show_games()
			else:
				try:
					choice = menu.read_choice(command, self.games, self.left_games)
				except BadInput as e:
					self.line(str(e))
					continue
				self.choice_sent = True
				self.going_back = choice.get("token")
				return choice

	def show_games(self) -> None:
		self.games_shown = self.games
		self.line()
		for line in menu.describe_games(self.games, self.left_games):
			self.line(self.rich(line))

	def undo_requested(self, request: dict) -> dict | None:
		"""
		An undo that others have to allow. The person's own: they're told it's been asked, and the
		question they asked it from, which still stands, is asked again. Someone else's, which they
		haven't voted on: they're asked to, unless it was decided already (see keep_reading).
		"""
		if request["by"] == self.you:
			more = request["needed"]
			self.line(f"You asked to undo, back to turn {request["turn"]}: {more} more {"person has" if more == 1 else "people have"} to allow it.")
			question, self.ask_again = self.ask_again, None
			return self.answer(question, autoplay=False) if question is not None else None
		if self.undo_request is not None and self.undo_request["request"] == request["request"]:
			return self.ask_vote(self.undo_request)
		return None

	def undo_refused(self, message: dict) -> None:
		"""An undo request was refused: by the seats in message["refusedBy"], or, if none, as not enough allowed it in time."""
		refused_by = message.get("refusedBy", [])
		why = f"refused by {", ".join(self.name_of(seat) for seat in refused_by)}" if refused_by else "not enough people allowed it in time"
		self.line(f"The undo was {why}: the game goes on.")

	def undo_done(self, message: dict) -> None:
		"""
		The game went back, as the player in seat message["by"] asked. Only its first
		message["events"] events still stand: those after them come again, as they happen now. If
		this player asked, message["question"] is the question they went back to, which comes next.
		If someone else did, it's the number of this player's next question: their answers from
		that one on were taken back, and they're told how many of those they typed (autoplay's
		aren't counted, as 'undo 3' doesn't count them).
		"""
		self.undos_handled += 1
		self.ask_again = None  # the question asked again is the one undone to, which comes next
		back_to = message["question"]
		by = message.get("by", self.you)  # an older server sends it only to the player who undid
		# Manual mode as it was when the question gone back to was asked (if it was: someone else's undo may take back none).
		self.manual = self.manual_before.get(back_to, self.manual)
		kept = [question for question in self.answered if question < back_to]
		taken_back = len(self.answered) - len(kept)  # of the answers the person typed
		self.answered = kept
		self.events_received = self.events_shown = message["events"]
		self.new_renderer(self.seen_events[:message["events"]])
		self.waiting_for = None
		if by == self.you:
			self.undone_to = back_to  # the question, coming next, says what turn it's back to
			return

		self.line(f"{self.name_of(by)} used undo: the game went back to a decision of theirs.")
		if taken_back:
			self.line(f"Your last {taken_back} decision(s) are taken back too.")

	def welcome(self, message: dict) -> None:
		self.screen.book = CardBook(
			message["cards"], message.get("events", []), message.get("landmarks", []),
			boons=message.get("boons", []), hexes=message.get("hexes", []), states=message.get("states", []),
			artifacts=message.get("artifacts", []), projects=message.get("projects", []),
		)
		self.players = message["players"]
		self.you = message["you"]
		self.cheats = message.get("cheats", False)
		self.bane = message.get("extraPiles", {}).get("Bane")
		self.numbers = None
		self.undo_rule = message.get("undo", "free")
		self.events_received = 0  # the events come again from the start
		self.new_renderer([])
		# Whether anyone else in the game is a person: with only bots, quitting can end the game for good (see leave).
		self.with_people = any(seat != message["you"] and seat not in message.get("bots", []) for seat in range(len(self.players)))
		if not self.welcomed:
			self.welcomed = True
			# Now there's a game to come back to: before it starts, leaving gives up the place.
			if self.token is not None:
				self.keep_rejoin_file(self.token)
				if self.newly_seated and self.can_come_back:
					self.line(f"If you leave or lose the connection, come back with --token {self.token}")
			you = message["you"]
			# The game has just started, maybe after a wait in the lobby: the first question rings the
			# bell, unless everyone else is a bot, who never keeps anyone waiting.
			bots = message.get("bots", [])
			self.waited = any(seat != you and seat not in bots for seat in range(len(self.players)))
			players = [f"{name} (you)" if seat == you else name for seat, name in enumerate(self.players)]
			self.line(f"Players, in turn order: {", ".join(players)}")
			self.show_setup(message)
			self.line("Commands you can type at any prompt: help, info and cards (what they do), supply, status, zones, trash, undo, quit.")
			self.line("Ctrl+C pauses, to undo or look at the cards, also while the game waits for someone else; Ctrl+C twice leaves the game.")
			if self.undo_rule != "free" and self.waited:  # with other people, who are asked; bots aren't
				who = "most of the other people" if self.undo_rule == "majority" else "everyone else"
				self.line(f"An undo has to be allowed by {who}: when someone asks, type + to allow it or - to refuse it.")
			if self.cheats:
				self.line(self.screen.warn("Cheats are on, for testing: 'give me Gold' or 'give Bot Chapel' puts a card from its pile into a hand; -d puts it onto the deck. 'endgame' ends the game with this turn."))

	def show_setup(self, welcome: dict) -> None:
		"""The kingdom, with costs, then the extra piles ("Bane: Pawn") and whether it's with Colonies or Shelters, as the console game starts."""
		kingdom = welcome.get("kingdom", [])
		if kingdom:
			self.line("Kingdom: " + ", ".join(f"{self.screen.paint(name)} {self.screen.cost(self.book.cost(name))}" for name in kingdom))
		events = welcome.get("events", [])
		if events:
			self.line("Events: " + ", ".join(f"{self.screen.paint_event(event)} {self.screen.cost(self.book.cost(event))}" for event in events))
		landmarks = welcome.get("landmarks", [])
		if landmarks:
			self.line("Landmarks: " + ", ".join(self.screen.paint_landmark(landmark) for landmark in landmarks))
		projects = welcome.get("projects", [])
		if projects:
			self.line("Projects: " + ", ".join(f"{self.screen.paint_project(project)} {self.screen.cost(self.book.cost(project))}" for project in projects))
		for pile, card in welcome.get("extraPiles", {}).items():
			self.line(f"{pile}: {self.screen.paint(card)}")
		if welcome.get("boons"):
			self.line("With Boons.")
		if welcome.get("hexes"):
			self.line("With Hexes.")
		if welcome.get("colonies"):
			self.line("With Platinum and Colony.")
		if welcome.get("shelters"):
			self.line("With Shelters.")

	def new_renderer(self, events: list[dict]) -> None:
		"""
		Starts the log's wording afresh, as it stands after events (the first ones of the game, or none): it
		remembers things from one event to the next (the cards drawn, whose turn it is), so going back to
		an earlier point, or starting again after a welcome, means telling it everything up to there again.
		"""
		self.renderer = EventRenderer(self.screen, self.players, self.you)
		self.seen_events = list(events)
		for seen in events:
			self.renderer.describe(seen)

	def show_events(self, events: list[dict]) -> None:
		if self.renderer is None:
			self.new_renderer([])
		assert self.renderer is not None
		lines = []
		for seen in events:
			index = self.events_received
			self.events_received += 1
			self.seen_events.append(seen)
			text = self.renderer.describe(seen)  # every event, to know where the game stands
			if index < self.events_shown:
				continue  # shown before the connection dropped
			self.events_shown = index + 1
			if seen["event"].get("type") == "turnStarted":
				self.waiting_for = None
			if text is not None:
				lines.append(text)
		for text in collapse_repeats(join_bonuses(lines)):
			self.line(text)

	# ---- Asking ----

	def reply(self, question: dict, kind: str, **fields) -> dict:
		"""The person's reply to question, a message of this kind (see reply_to), noting it if it picks from the Supply, for autoplay."""
		reply = reply_to(question, kind, **fields)
		self.last_pick = supply_pick(question, reply) or self.last_pick
		return reply

	def prompt(self, question: dict, ask: Ask) -> str:
		"""
		The question's prompt, the server's rich text as this screen shows it (cards in color, players by name). It starts
		with what's asking (the card being played, the Reaction, the Hex: "Remodel: Trash a card from your hand"), unless
		it names it already.
		"""
		text = question["prompt"]
		asker = question.get("asker")
		if asker is not None and f"{{card:{asker}}}" not in text:
			text = f"{{card:{asker}}}: {text}"
		shown = self.rich(text)
		# Out of Actions, playing one spends a Villager, which the server's prompt says: this makes it stand out.
		return self.screen.warn(shown) if costs_a_villager(question, ask) else shown

	def rich(self, text: str) -> str:
		"""The server's rich text as this screen shows it, this player's own name marked: see Screen.rich."""
		return self.screen.rich(text, self.name_of, self.you)

	def plain(self, text: str) -> str:
		"""The server's rich text as plain words, for matching what's typed: see screen.plain."""
		return plain(text, self.name_of)

	def show_options(self, options: Sequence[str], question: dict, keys: Sequence[OptionKey] = ()) -> None:
		"""The numbered options; then, with 'details' on, what those that are cards, piles or Boons (by their keys) do."""
		for i, option in enumerate(options):
			self.line(f"  {i + 1}) {self.rich(option)}")
		self.numbered = {i + 1: key.name for i, key in enumerate(keys) if key.kind in ("card", "pile", "boon") and key.name}
		self.show_details([key.name for key in keys if key.kind in ("card", "pile", "boon") and key.name])

	def ask(self, question: dict, render: Callable[[], None], parse: Callable[[str], dict]) -> dict:
		"""
		Shows the question with render, then reads lines until parse accepts one and gives the reply.
		Commands like help can be typed at any question; after one, the question is shown again.
		'coffers', 'villager' and 'debt' are answered instead of the question, which the server then asks again. So is
		'undo', which asks to go back to the last question the person answered ('undo 3': three back).
		"""
		view = PlayerView.from_json(question["view"])
		self.answering = True  # until play has the reply
		asked = ask_from_json(question["ask"]) if "ask" in question else None
		subject = getattr(asked, "subject", None)  # the card asking, which 'info' describes too

		def show() -> None:
			self.info_names = [subject.name] if subject is not None else []
			self.numbered = {}
			render()

		show()
		self.show_open_vote()
		while True:
			self.screen.write("> ")
			try:
				text = self.read()
			except KeyboardInterrupt:
				# The same pause as while waiting, from which an undo is sent instead of an answer.
				undo = self.paused()
				if undo is not None:
					if undo["type"] == "undo":
						self.asked_undo(question)
					return undo
				show()
				self.show_open_vote()
				continue
			if text is None:
				raise Quit()
			text = text.strip()
			command = text.lower()
			if command in ("quit", "exit"):
				return self.leave()
			elif command in ("help", "?"):
				self.show_help()
			elif command == "info":
				self.show_info(self.info_names)
			elif tokens(command)[:1] in (["cards"], ["card"]):
				try:
					self.cards_command(tokens(command)[1:], self.numbered)
				except BadInput as e:
					self.line(str(e))
					continue
			elif command == "details":
				self.details = not self.details
				self.line("Details on: every question says what the cards in it do, as 'info' does. 'details' again turns them off." if self.details else "Details off.")
			elif command == "supply":
				self.show_supply(view)
			elif command == "status":
				self.show_full_status(view, question["player"])
			elif command == "zones":
				self.show_zones(view, question["player"])
			elif command == "trash":
				self.show_trash(view)
			elif command == "autoplay":
				self.switch_autoplay()
			elif command in VOTES:
				# A vote on someone else's undo: sent now, and the question still stands.
				vote = self.vote(VOTES[command])
				if vote is not None:
					self.connection.send(vote)
			else:
				try:
					words = tokens(command)
					if words and words[0] == "undo":
						undo = {"type": "undo", "question": self.undo_target(words[1:])}
						self.asked_undo(question)
						return undo
					if words and words[0] == "give":
						seat, card, onto_deck = self.gift(words[1:])
						reply = self.reply(question, "give", player=seat, card=card)
						if onto_deck:
							reply["deck"] = True
					elif words and words[0] == "endgame":
						if not self.cheats:
							raise BadInput("Cheats are off: start the server with --cheat to use 'endgame'.")
						reply = self.reply(question, "endGame")
					elif words and words[0] == "coffers":
						reply = self.reply(question, "spendCoffers", count=self.coffers_to_spend(question, view, words[1:]))
					elif words and words[0] in ("villager", "villagers"):
						reply = self.reply(question, "spendVillagers", count=self.villagers_to_spend(question, view, words[1:]))
					elif words and words[0] == "debt":
						reply = self.reply(question, "payOffDebt", count=self.debt_to_pay_off(question, view, words[1:]))
					else:
						text, manual = without_manual_flag(text)
						reply = parse(text)
						if manual:
							self.manual = True
							self.line("Manual: autoplay will ask you instead, until a question you'd be asked anyway.")
				except BadInput as e:
					self.line(str(e))
					continue
				# Once for each question: one asked again after a rejected answer is the same question.
				if question["id"] not in self.answered[-1:]:
					self.answered.append(question["id"])
				return reply
			show()
			self.show_open_vote()

	def asked_undo(self, question: dict) -> None:
		"""The person asked to undo from question: where others have to allow it, it still stands meanwhile, and is asked again (see undo_requested)."""
		if self.undo_rule != "free":
			self.ask_again = question

	def autoplayed(self, question: dict) -> dict | None:
		"""Autoplay's reply to question, if a setting that's on answers it and autoplay isn't turned off for now."""
		ask = ask_from_json(question["ask"])
		if self.autoplay_paused or ask is None:
			return None
		return self.autoplay.answer(question, ask, PlayerView.from_json(question["view"]), self.book, self.last_pick)

	def answer(self, question: dict, autoplay: bool = True) -> dict:
		"""
		The reply to question: autoplay's, if a setting that's on answers it (and autoplay is
		allowed, and not turned off for now), or else the person's. Asking the person rings the
		bell if the game has waited for someone else since they were last asked: their go has come.
		"""
		ask = ask_from_json(question["ask"])
		if autoplay:
			self.manual_before[question["id"]] = self.manual
			automatic = self.autoplayed(question)
			if automatic is None:
				self.manual = False  # a question they'd be asked anyway: manual mode, if it was on, ends with it
			elif self.manual:
				self.line("Manual: asked, though autoplay would have answered this.")
			else:
				return automatic
		rang, self.rang = self.rang, False
		if self.waited:
			self.waited = False
			if not rang:
				self.screen.bell()
		match ask:
			case CardsAsk():
				return self.choose_cards(question, ask)
			case OptionAsk():
				return self.choose_option(question, ask)
			case OptionsAsk():
				return self.choose_options(question, ask)
			case YesNoAsk():
				# Enter answers where a slip costs little: no to trashing or exchanging for a Changeling, yes to playing.
				default = {"TRASH": False, "EXCHANGE": False, "PLAY": True}.get(ask.purpose)
				return self.ask_yes_no(question, ask, default, lambda yes: self.reply(question, "yesNo", yes=yes))
			case AmountAsk():
				return self.choose_amount(question, ask)
			case PaymentAsk():
				return self.choose_payment(question, ask)
			case NameAsk():
				return self.name_card(question, ask)
			case OrderAsk():
				return self.order_cards(question, ask)
			case BuyAsk():
				return self.choose_buy(question, ask)
			case _:
				self.line(f"This client can't answer a question of the kind \"{question["ask"].get("type")}\": it may be older than the server.")
				raise Quit()

	def choose_cards(self, question: dict, ask: CardsAsk) -> dict:
		"""
		Cards to choose. From the Supply, the whole Supply is shown, numbered as it is all game (see supply.py). Otherwise
		the cards are shown where they are, in columns: your hand, what you have in play on your turn, and any other zone
		the options are in or that has cards out for the moment (revealed, looked at), each option numbered.
		"""
		options, view, seat = ask.options, PlayerView.from_json(question["view"]), question["player"]
		if options and all(option.zone is not None and option.zone.kind == "SUPPLY" for option in options):
			from_supply = self.choose_from_supply(question, ask, view, seat)
			if from_supply is not None:
				return from_supply
		_, grouped, labels, shown, names = self.card_columns(view, seat, options)

		def reply(chosen: list[OfferedCard]) -> dict:
			return self.reply(question, "cards", cards=[option.id for option in chosen])

		forced = forced_answer(ask, grouped)
		if forced is not None:
			self.line(f"{self.prompt(question, ask)}: {", ".join(option.name for option in forced)}")
			return reply(forced)
		# Playing Treasures, where Enter plays them all. Not a lone Action-Treasure (Crown) in the
		# Action phase: that's playing an Action, and Enter plays none.
		play_all = ask.purpose == "PLAY" and ask.min == 0 and all(self.book.is_type(o.name, "Treasure") for o in options) and (
			view.turn is not None and view.turn.phase == "BUY" or any(not self.book.is_type(o.name, "Action") for o in options)
		)

		def render() -> None:
			self.line()
			self.show_counters(view, seat)
			# Made each time, as 'details' (short texts in them, or not) may have changed since.
			for text in self.screen.columns(self.card_columns(view, seat, options)[0]):
				self.line(text)
			self.numbered = {i + 1: copies[0].name for i, copies in enumerate(grouped)}
			self.show_other_zones(view, seat, shown)
			self.show_details(names, in_columns=names)
			hint = range_hint(ask, play_all, self.autoplay.autoplay_treasures)
			self.line(f"{self.prompt(question, ask)} {hint}" if hint else self.prompt(question, ask))

		return self.ask(question, render, lambda text: reply(parse_cards(text, grouped, ask, play_all, labels, self.autoplay.autoplay_treasures)))

	def card_columns(
		self, view: PlayerView, seat: int, options: Sequence[OfferedCard],
	) -> tuple[list[Column], list[list[OfferedCard]], list[str], set, list[str]]:
		"""
		The columns a cards question shows (see choose_cards): in each, the options there first, one numbered row per
		different card, then the rest of its cards, if they can be seen. Also the options in groups of copies of one card
		in a zone, in the order they're numbered; how each group is told apart from the others with the same name, in a
		reply ("Estate (your hand)"); the zones shown, by zone_key; and the names of the cards shown, the options first.
		"""
		my_turn = view.turn is not None and view.turn.player == seat
		zones: list[ZoneRef | None] = [ZoneRef("HAND", "hand", seat)]
		if my_turn:
			zones.append(ZoneRef("PLAY", "in play", seat))
		# Options in several piles outside the Supply (Exorcist's Spirits) are one column, named for what they have in common.
		piles = ZoneRef("PILE", self.piles_title([option.name for option in options if option.zone is not None and option.zone.kind == "PILE"]))

		def place(zone: ZoneRef | None) -> ZoneRef | None:
			return piles if zone is not None and zone.kind == "PILE" else zone

		zones += [place(option.zone) for option in options]
		zones += [info.zone for player in view.players for info in player.zones if info.zone.kind == "MOMENTARY"]
		places: dict[tuple | None, ZoneRef | None] = {}
		for zone in zones:
			places.setdefault(zone_key(zone), zone)
		columns: list[Column] = []
		grouped: list[list[OfferedCard]] = []
		labels: list[str] = []
		others: list[str] = []
		for key, zone in places.items():
			offered = [option for option in options if zone_key(place(option.zone)) == key]
			groups: dict[str, list[OfferedCard]] = {}
			for option in offered:
				groups.setdefault(option.name, []).append(option)
			rows: list[tuple[int | None, str]] = []
			for name in sorted(groups, key=self.book.sort_key):
				copies = groups[name]
				grouped.append(copies)
				labels.append(name + (self.zone_note(view, seat, copies[0]) if len(places) > 1 and zone is not None else ""))
				rows.append((len(grouped), self.screen.counts([name] * len(copies))[0]))
				rows += self.brief_rows(name)
			cards, count = zone_cards(view, zone)
			ids = {option.id for option in offered}
			rest = [card.name for card in cards or () if card.id not in ids]
			others += rest
			# counts lists each different card once, in this order.
			for name, text in zip(dict.fromkeys(sorted(rest, key=self.book.sort_key)), self.screen.counts(rest)):
				rows.append((None, text))
				rows += self.brief_rows(name)
			if not rows:
				rows.append((None, f"{count} card(s)" if cards is None and count else "(empty)"))
			columns.append(Column(self.zone_title(view, seat, zone), rows))
		return columns, grouped, labels, set(places), [copies[0].name for copies in grouped] + others

	def brief_rows(self, name: str) -> list[tuple[int | None, str]]:
		"""With 'details' on, the card's short text, as rows to go under its own in a column; otherwise none."""
		if not self.details:
			return []
		return [(None, self.rich(text)) for text in self.book.brief(name)]

	def piles_title(self, names: Sequence[str]) -> str:
		"""
		What cards from several piles outside the Supply are, for their column's title: the type they all have that
		fewest cards do ("Spirits"), or "piles" if they have none in common but the common ones (Action, Treasure...).
		"""
		common = set.intersection(*(set(self.book.printed_types(name)) for name in names)) if names else set()
		rare = [card_type for card_type in TYPE_ORDER if card_type in common and card_type not in COMMON_TYPES]
		return f"{rare[-1]}s" if rare else "piles"

	def zone_label(self, view: PlayerView, seat: int, zone: ZoneRef) -> str:
		"""
		A zone's name in a line, as zone_title has it in a column's title but not in capitals: "Set aside (Ghost)", "Ann's set
		aside (Blockade)".
		"""
		name = zone.name if zone.owner is None or zone.owner == seat else f"{view.players[zone.owner].name}'s {zone.name}"
		by_card = SET_ASIDE_BY.fullmatch(name)
		if by_card:
			name = f"{by_card[1]} ({self.screen.paint_thing(by_card[2])})"
		return name[:1].upper() + name[1:]

	def zone_title(self, view: PlayerView, seat: int, zone: ZoneRef | None) -> str:
		"""
		A column's title: the zone's name ("HAND", "REVEALED"), with whose it is if it's someone else's ("ANN'S REVEALED").
		Cards set aside by a card are "SET ASIDE (Crypt)", the card named as it is, in its color.
		"""
		if zone is None:
			return "TO CHOOSE FROM"
		name = "in play" if zone.kind == "PLAY" else zone.name
		if zone.owner is not None and zone.owner != seat:
			name = f"{view.players[zone.owner].name}'s {name}"
		by_card = SET_ASIDE_BY.fullmatch(name)
		if by_card:
			return f"{by_card[1].upper()} ({self.screen.paint_thing(by_card[2])})"
		return name.upper()

	def show_details(self, names: Sequence[str], in_columns: Collection[str] = ()) -> None:
		"""
		The cards a question shows, for 'info' (after the card asking, if any): called as each question is shown. With
		'details' on, what they do is shown too, there, but for those in_columns that have a short text: that's already
		under each in its column (see brief_rows).
		"""
		self.info_names += names
		if self.details:
			left = [name for name in self.info_names if not (name in in_columns and self.book.brief(name))]
			self.show_info(left, quiet=True)

	def show_info(self, names: Sequence[str], quiet: bool = False) -> None:
		"""
		The 'info' command: what each of these cards does. Those with a short text (the encyclopedia's brief) side by
		side, as many to a row as fit; then the rest, one line each, with their cost and whole text. If none of them
		is a card, it says so, unless quiet.
		"""
		known = [name for name in dict.fromkeys(names) if self.book.knows(name)]
		if not known:
			if not quiet:
				self.line("No cards here to describe: 'cards' says what every card in the game does.")
			return
		briefed = [name for name in known if self.book.brief(name)]
		columns = [
			Column(" ".join(part for part in (self.screen.paint_thing(name), self.screen.cost(self.book.printed_cost(name))) if part),
				[(None, self.rich(text)) for text in self.book.brief(name)])
			for name in briefed
		]
		self.line()
		for text in self.screen.grid(columns):
			self.line(text)
		for name in known:
			if name not in briefed:
				cost = self.screen.cost(self.book.printed_cost(name))
				text = self.screen.rich(self.book.summary(name), str)
				self.line(f"  {self.screen.paint_thing(name)}{f" ({cost})" if cost else ""}: {text}")

	def supply_numbers(self, view: PlayerView) -> dict[str, int]:
		"""The Supply's numbers for this game (see supply.py), worked out from the first view that needs them."""
		if self.numbers is None:
			self.numbers = supply_numbers(view, self.book, self.bane)
		return self.numbers

	def choose_from_supply(self, question: dict, ask: CardsAsk, view: PlayerView, seat: int) -> dict | None:
		"""
		Cards to choose from the Supply: the whole Supply shown, each pile that can be chosen with its number.
		None if an option isn't on top of a Supply pile the view has (which shouldn't happen): it's then asked as any other.
		"""
		slots = supply_slots(view, self.book, self.supply_numbers(view))
		by_top = {slot.pile.top.id: slot for slot in slots if slot.pile is not None and slot.pile.top is not None}
		if any(option.id not in by_top for option in ask.options):
			return None
		grouped = [[option] for option in sorted(ask.options, key=lambda option: by_top[option.id].number)]
		index_of = {by_top[copies[0].id].number: i for i, copies in enumerate(grouped)}

		def reply(chosen: list[OfferedCard]) -> dict:
			return self.reply(question, "cards", cards=[option.id for option in chosen])

		forced = forced_answer(ask, grouped)
		if forced is not None:
			self.line(f"{self.prompt(question, ask)}: {", ".join(option.name for option in forced)}")
			return reply(forced)

		def render() -> None:
			self.line()
			self.show_counters(view, seat)
			self.show_supply_table(view, slots, set(index_of))
			self.numbered = {slot.number: slot.shown_name for slot in slots}  # unshown numbers too: they're the same all game
			self.show_details([slot.shown_name for slot in slots if not slot.is_basic])
			self.line(f"{self.prompt(question, ask)} {range_hint(ask, False)}")

		def pick(word: str) -> int:
			return index_of[pick_slot(word, slots, set(index_of)).number]

		return self.ask(question, render, lambda text: reply(parse_cards(text, grouped, ask, False, pick=pick)))

	def choose_buy(self, question: dict, ask: BuyAsk) -> dict:
		"""The Buy phase with Events or Projects: the whole Supply and them, numbered as all game, one chosen by number or name, or Enter to stop."""
		view, seat = PlayerView.from_json(question["view"]), question["player"]
		slots = supply_slots(view, self.book, self.supply_numbers(view))
		by_top = {slot.pile.top.id: slot for slot in slots if slot.pile is not None and slot.pile.top is not None}
		cards = {by_top[card.id].number: card for card in ask.cards if card.id in by_top}
		events = {event.name for event in ask.events}
		projects = {project.name for project in ask.projects}
		choosable = set(cards) | {
			slot.number for slot in slots if (slot.is_event and slot.name in events) or (slot.is_project and slot.name in projects)
		}
		landscapes = " or ".join(kind for kind, offered in (("an Event", ask.events), ("a Project", ask.projects)) if offered)

		def render() -> None:
			self.line()
			self.show_counters(view, seat)
			self.show_supply_table(view, slots, choosable)
			self.numbered = {slot.number: slot.shown_name for slot in slots}  # unshown numbers too: they're the same all game
			self.show_details([slot.shown_name for slot in slots if not slot.is_basic])
			self.line(f"{self.prompt(question, ask)} (pick a card{f" or {landscapes}" if landscapes else ""}, or Enter for none)")

		def parse(text: str) -> dict:
			words = tokens(text)
			if not words:
				return self.reply(question, "buy")
			if len(words) > 1:
				raise BadInput("Buy one at a time: you'll be asked again while you have Buys.")
			slot = pick_slot(words[0], slots, choosable)
			if slot.is_event:
				return self.reply(question, "buy", event=slot.name)
			if slot.is_project:
				return self.reply(question, "buy", project=slot.name)
			return self.reply(question, "buy", card=cards[slot.number].id)

		return self.ask(question, render, parse)

	def show_supply_table(self, view: PlayerView, slots: Sequence[Slot], choosable: Collection[int]) -> None:
		"""
		Every Supply pile, Event and Project, those that can be chosen with their numbers, in two columns: the basic
		cards with the Events and Projects below them, and the kingdom.
		"""
		basics = self.slot_rows([slot for slot in slots if slot.is_basic], choosable)
		kingdom = self.slot_rows([slot for slot in slots if not slot.is_basic and slot.pile is not None], choosable)
		events = self.slot_rows([slot for slot in slots if slot.is_event], choosable)
		if events:
			basics += [(None, ""), (None, "EVENTS"), *events]
		projects = self.slot_rows([slot for slot in slots if slot.is_project], choosable)
		if projects:
			basics += [(None, ""), (None, "PROJECTS"), *projects]
		for text in self.screen.columns([Column("BASIC CARDS", basics), Column("KINGDOM", kingdom)]):
			self.line(text)

	def slot_rows(self, slots: Sequence[Slot], choosable: Collection[int]) -> list[tuple[int | None, str]]:
		"""Each slot as a row, "Village  $3  10" (its cost now and how many are left), lined up; numbered only if it can be chosen."""
		# A pile of several different cards (Catapult/Rocks, Ruins) is shown as the card on top: that's the one to be had.
		names = [slot.shown_name for slot in slots]
		costs = [self.screen.cost(self.book.cost(name)) for name in names]
		name_width = max((len(name) for name in names), default=0)
		cost_width = max((self.screen.shown_width(cost) for cost in costs), default=0)
		rows: list[tuple[int | None, str]] = []
		for slot, shown, cost in zip(slots, names, costs):
			pile = slot.pile
			if pile is None:
				paint = self.screen.paint_project if slot.is_project else self.screen.paint_event
				name, left, notes = paint(slot.name), "", []
			else:
				name = self.screen.paint_types(pile.types, slot.name) if pile.top is None else self.screen.paint(shown)
				left = str(pile.size).rjust(2) if pile.size else "empty"
				notes = list(map(self.rich, pile.notes))
			text = f"{name}{" " * (name_width - len(shown))}  {cost}{" " * (cost_width - self.screen.shown_width(cost))}  {left}"
			text = (text + (f"  ({", ".join(notes)})" if notes else "")).rstrip()
			rows.append((slot.number if slot.number in choosable else None, text))
		return rows

	def zone_note(self, view: PlayerView, seat: int, option: OfferedCard) -> str:
		"""Where an option is, to tell it from a card of the same name elsewhere: " (your hand)"."""
		zone = option.zone
		if zone.owner is None:
			whose = "the"
		elif zone.owner == seat:
			whose = "your"
		else:
			whose = f"{view.players[zone.owner].name}'s"
		return f" ({whose} {zone.name})"

	def choose_option(self, question: dict, ask: OptionAsk) -> dict:
		options = ask.options

		def reply(index: int) -> dict:
			return self.reply(question, "option", index=index)

		# A plain yes or no that isn't about doing something to a card (Chancellor's): no default.
		if tuple(options) == ("Yes", "No"):
			return self.ask_yes_no(question, ask, None, lambda yes: reply(0 if yes else 1))
		if ask.step == "react" or any(card is not None for card in ask.cards):
			return self.choose_option_in_columns(question, ask)

		def render() -> None:
			self.line()
			self.line(self.prompt(question, ask))
			self.show_options(options, question, ask.keys)

		return self.ask(question, render, lambda text: reply(pick_index(text, [self.plain(option) for option in options])))

	def choose_option_in_columns(self, question: dict, ask: OptionAsk) -> dict:
		"""
		A response window's question, or another option question some of whose options are cards: the cards where they
		are (a Reaction in hand, a Duration in play), in columns, as for a cards question, and the rest (an ability whose
		card has moved on, in its words; an Embargo token) in a column of their own, OTHER, numbered after them. The
		option that's none of them isn't numbered: Enter picks it.
		"""
		view, seat = PlayerView.from_json(question["view"]), question["player"]
		shown_as = ask.cards or (None,) * len(ask.options)
		none = ask.none_index()
		cards = [card for card in shown_as if card is not None]
		index_of = {card.id: i for i, card in enumerate(shown_as) if card is not None}
		others = [i for i, card in enumerate(shown_as) if card is None and i != none]
		_, grouped, labels, shown, names = self.card_columns(view, seat, cards)
		# The option each number picks: the cards' groups, in the order card_columns numbers them, then the rest.
		by_number = [index_of[copies[0].id] for copies in grouped] + others
		words = labels + [self.plain(ask.options[i]) for i in others]

		def render() -> None:
			self.line()
			self.show_counters(view, seat)
			columns = self.card_columns(view, seat, cards)[0] if cards else []
			if others:
				columns.append(Column("OTHER", [(len(grouped) + k + 1, self.rich(ask.options[i])) for k, i in enumerate(others)]))
			for text in self.screen.columns(columns):
				self.line(text)
			self.numbered = {i + 1: copies[0].name for i, copies in enumerate(grouped)}
			self.show_other_zones(view, seat, shown)
			self.show_details(names, in_columns=names)
			self.line(f"{self.prompt(question, ask)} {"(pick one, or Enter for none)" if none is not None else "(pick one)"}")

		def parse(text: str) -> dict:
			if not text and none is not None:
				return self.reply(question, "option", index=none)
			return self.reply(question, "option", index=by_number[pick_index(text, words)])

		return self.ask(question, render, parse)

	def ask_yes_no(self, question: dict, ask: Ask, default: bool | None, reply: Callable[[bool], dict]) -> dict:
		"""Asks for y or n. With a default, Enter answers it, and the prompt shows it as the capital letter."""
		hint = {True: "Y/n", False: "y/N", None: "y/n"}[default]

		def render() -> None:
			self.line()
			self.show_details([ask.card.name] if isinstance(ask, YesNoAsk) else [])
			self.line(f"{self.prompt(question, ask)} ({hint})")

		return self.ask(question, render, lambda text: reply(parse_yes_no(text, default)))

	def choose_options(self, question: dict, ask: OptionsAsk) -> dict:
		options, count = ask.options, ask.count
		example = " ".join(str(i) for i in range(1, count + 1))

		def render() -> None:
			self.line()
			self.line(f"{self.prompt(question, ask)} (pick {count}, e.g. \"{example}\")")
			self.show_options(options, question, ask.keys)

		return self.ask(question, render, lambda text: self.reply(question, "options", indexes=parse_options(text, [self.plain(option) for option in options], count)))

	def choose_amount(self, question: dict, ask: AmountAsk) -> dict:
		"""A number typed, or "pass" where passing is allowed (a bid)."""
		passing = ", or pass" if ask.can_pass else ""
		enter = "pass" if ask.can_pass else ask.least

		def render() -> None:
			self.line()
			self.show_details([])
			self.line(f"{self.prompt(question, ask)} ({ask.least} to {ask.most}{passing}; Enter: {enter})")

		return self.ask(question, render, lambda text: self.reply(
			question, "amount", amount=parse_amount(text, ask.least, ask.most, ask.can_pass),
		))

	def choose_payment(self, question: dict, ask: PaymentAsk) -> dict:
		"""An amount of $ typed as it's written ("2", "$2", "1P"): no list of every amount, which with Potions would be long."""

		def render() -> None:
			self.line()
			self.show_details([])
			self.line(f"{self.prompt(question, ask)} ({{$0}} to {written_payment(ask.coins, ask.potions)}; Enter: {{$0}})")

		def reply(text: str) -> dict:
			coins, potions = parse_payment(text, ask.coins, ask.potions)
			return self.reply(question, "payment", coins=coins, potions=potions)

		return self.ask(question, render, reply)

	def name_card(self, question: dict, ask: NameAsk) -> dict:
		suggestions = ask.suggestions
		known = list(dict.fromkeys([*suggestions, *self.book.cards]))  # without repeats, in order

		def render() -> None:
			self.line()
			self.show_details([])
			self.line(f"{self.prompt(question, ask)} (type any card's name; 'supply' shows the Supply)")

		return self.ask(question, render, lambda text: self.reply(question, "name", name=parse_name(text, suggestions, known)))

	def order_cards(self, question: dict, ask: OrderAsk) -> dict:
		cards = ask.cards

		def render() -> None:
			self.line()
			self.line(f"{self.prompt(question, ask)}: list the numbers from the top card down (Enter keeps this order)")
			self.show_card_list([self.screen.paint(card.name) for card in cards])
			self.numbered = {i + 1: card.name for i, card in enumerate(cards)}
			self.show_details([card.name for card in cards])

		def parse(text: str) -> dict:
			order = parse_order(text, len(cards))
			return self.reply(question, "cards", cards=[cards[i].id for i in order])

		return self.ask(question, render, parse)

	def coffers_to_spend(self, question: dict, view: PlayerView, args: list[str]) -> int:
		"""
		How many Coffers 'coffers N' spends, checked here so a mistake is shown at once. 'coffers'
		alone spends one: spending all of them was too easy to do by accident.
		"""
		spendable = question["coffers"]
		if view.players[question["player"]].coffers == 0:
			raise BadInput("You have no Coffers.")
		if spendable == 0:
			raise BadInput("You can only spend Coffers on your own turn.")
		count = 1 if not args else to_int(args[0]) if len(args) == 1 else None
		if count is None:
			raise BadInput(f"Type 'coffers' and how many to spend, like 'coffers 2' (you can spend {spendable}).")
		if count < 1:
			raise BadInput("Spend at least 1.")
		if count > spendable:
			raise BadInput(f"You have only {spendable} Coffers.")
		return count

	def villagers_to_spend(self, question: dict, view: PlayerView, args: list[str]) -> int:
		"""
		How many Villagers 'villager N' spends, checked here so a mistake is shown at once. 'villager' alone spends one.
		It's seldom needed: playing an Action with no Actions left spends one by itself (see costs_a_villager).
		"""
		spendable = question.get("villagers", 0)
		if view.players[question["player"]].villagers == 0:
			raise BadInput("You have no Villagers.")
		if spendable == 0:
			raise BadInput("You can only spend Villagers in your own Action phase.")
		count = 1 if not args else to_int(args[0]) if len(args) == 1 else None
		if count is None:
			raise BadInput(f"Type 'villager' and how many to spend, like 'villager 2' (you can spend {spendable}).")
		if count < 1:
			raise BadInput("Spend at least 1.")
		if count > spendable:
			raise BadInput(f"You have only {spendable} Villagers.")
		return count

	def debt_to_pay_off(self, question: dict, view: PlayerView, args: list[str]) -> int:
		"""
		How much Debt 'debt N' pays off with $, checked here so a mistake is shown at once. 'debt'
		alone pays off all it can: with any Debt left, nothing can be bought.
		"""
		payable = question.get("debt", 0)
		if view.players[question["player"]].debt == 0:
			raise BadInput("You have no Debt.")
		if payable == 0:
			raise BadInput("You can only pay off Debt on your own turn, with {$}.")
		count = payable if not args else to_int(args[0]) if len(args) == 1 else None
		if count is None:
			raise BadInput(f"Type 'debt' and how much to pay off, like 'debt 2' (you can pay off {payable}).")
		if count < 1:
			raise BadInput("Pay off at least 1.")
		if count > payable:
			raise BadInput(f"You can pay off only {payable} Debt now.")
		return count

	def gift(self, args: list[str]) -> tuple[int, str, bool]:
		"""
		Who 'give PLAYER CARD' gives to, by seat, the card's name, and whether it goes on top of their
		deck ('-d' or '--deck', anywhere after 'give') rather than into their hand. PLAYER is 'me' or a
		player's name, any case, which can be more than one word ("Bot 2"). The card's name is sent as
		the game spells it, if it's one of the game's; the server finds its pile, and refuses a card no
		pile has on top.
		"""
		if not self.cheats:
			raise BadInput("Cheats are off: start the server with --cheat to use 'give'.")
		onto_deck = any(word.lower() in ("-d", "--deck") for word in args)
		args = [word for word in args if word.lower() not in ("-d", "--deck")]
		lowered = [word.lower() for word in args]
		# The longest name that fits, so "Bot 2" isn't taken for a player named "Bot".
		names = [("me", self.you)] + [(name.lower(), seat) for seat, name in enumerate(self.players)]
		for name, seat in sorted(names, key=lambda named: -len(named[0].split())):
			length = len(name.split())
			if lowered[:length] == name.split() and len(args) > length:
				typed = " ".join(args[length:])
				return seat, next((card for card in self.book.names if card.lower() == typed.lower()), typed), onto_deck
		raise BadInput(f"Type 'give', who to ('me', or {", ".join(self.players)}) and a card, like 'give me Gold'.")

	def undo_target(self, args: list[str]) -> int:
		"""
		The question 'undo N' goes back to: the Nth last the person answered, so that it and the N - 1
		after it are taken back. 'undo' alone is the last. Autoplay's answers aren't counted: going
		back to a question takes back every answer after it, autoplay's too.
		"""
		count = 1 if not args else to_int(args[0]) if len(args) == 1 else None
		if count is None:
			raise BadInput("Type 'undo' and how many of your answers to take back, like 'undo 3'.")
		if count < 1:
			raise BadInput("Take back at least 1.")
		if not self.answered:
			raise BadInput("Nothing to undo: you haven't answered anything yet.")
		if count > len(self.answered):
			made = len(self.answered)
			raise BadInput(f"You've answered only {made} question(s): 'undo {made}' goes back to the first.")
		return self.answered[-count]

	# ---- What the commands show ----

	def show_counters(self, view: PlayerView, seat: int) -> None:
		"""On your own turn, your counters and how close the game is to ending."""
		me = view.players[seat]
		turn = view.turn
		if turn is None or turn.player != seat:
			return
		ignored = " (more +Actions ignored)" if turn.actions_ignored else ""
		villagers = f" | Villagers {me.villagers}" if me.villagers > 0 else ""
		coffers = f" | Coffers {me.coffers}" if me.coffers > 0 else ""
		debt = f" | Debt {me.debt}" if me.debt > 0 else ""
		counters = f"Actions {turn.actions}{ignored}{villagers} | Buys {turn.buys} | {self.screen.cost(Cost(turn.coins, turn.potions))}{coffers}{debt}"
		cheats = "    " + self.screen.warn("Cheats on") if self.cheats else ""
		self.line(f"{counters}    {self.end_of_game(view)}{cheats}")

	def show_other_zones(self, view: PlayerView, seat: int, shown: Collection) -> None:
		"""Under a question's columns, the zones not in them (by zone_key) that matter: your face-down cards, and everyone's set aside face up."""
		me = view.players[seat]
		for zone in me.zones:
			if zone.face_down and zone.cards and zone_key(zone.zone) not in shown:
				label = "Set aside face down" if zone.zone.kind == "SET_ASIDE" else zone.zone.name
				self.line(f"{label}: {self.screen.grouped(names_of(zone.cards))}")
		# Everyone's, since they matter to everyone (Blockade: gaining a copy costs you a Curse). A line for each zone, by its
		# name, which says what set them aside ("Set aside with Ghost: Blessed Village"), as cards set aside by different
		# cards are there for different reasons.
		for each in view.players:
			for zone in each.zones:
				if zone.zone.kind != "SET_ASIDE" or zone.face_down or not zone.cards or zone_key(zone.zone) in shown:
					continue
				self.line(f"{self.zone_label(view, seat, zone.zone)}: {self.screen.grouped(names_of(zone.cards))}")

	def show_zones(self, view: PlayerView, seat: int) -> None:
		"""
		The 'zones' command: each of your zones as a column (hand, in play, deck and discard pile, mats, set aside, cards
		out for the moment), then everyone else's that have cards in them, but their hands.
		"""
		columns = []
		for each in sorted(view.players, key=lambda player: player.seat != seat):
			own = each.seat == seat
			zones = [ZoneRef("HAND", "hand", each.seat)] if own else []
			zones += [ZoneRef("PLAY", "in play", each.seat)] + [info.zone for info in each.zones]
			for zone in zones:
				cards, count = zone_cards(view, zone)
				if not own and count == 0:
					continue
				rows = [(None, text) for text in self.screen.counts(names_of(cards))]
				columns.append(Column(self.zone_title(view, seat, zone), rows or [(None, f"{count} card(s)" if count else "(empty)")]))
			if own and each.deck_size is not None:
				top = [(None, f"{self.screen.paint(each.discard_top.name)} on top")] if each.discard_top else []
				columns.append(Column("DECK", [(None, f"{each.deck_size} card(s)")]))
				columns.append(Column("DISCARD PILE", [(None, f"{each.discard_size} card(s)"), *top]))
		self.line()
		for text in self.screen.columns(columns):
			self.line(text)

	def show_momentary(self, view: PlayerView, seat: int) -> None:
		"""
		Everyone's cards out for the moment, while someone decides what to do with them: 'Looking
		at: Gold, Estate' (Catacombs), 'Revealed (Bob): Silver', or how many if you can't see them.
		"""
		for each in view.players:
			for zone in each.zones:
				if zone.zone.kind != "MOMENTARY":
					continue
				whose = "" if each.seat == seat else f" ({each.name})"
				shown = self.screen.grouped(names_of(zone.cards)) if zone.cards is not None else f"{zone.count} card(s)"
				name = zone.zone.name
				# Not `capitalize()`, which would lowercase the rest ("set aside by Possession").
				self.line(f"{name[:1].upper()}{name[1:]}{whose}: {shown}")

	@staticmethod
	def end_of_game(view: PlayerView) -> str:
		"""'Provinces left: 5 | Colonies left: 7 | Empty piles: 1/3': the ways the game can end."""
		end = view.game_end
		colonies = f" | Colonies left: {end.colonies_left}" if end.colonies_left is not None else ""
		return f"Provinces left: {end.provinces_left}{colonies} | Empty piles: {end.empty_piles}/{end.empty_piles_to_end}"

	def show_full_status(self, view: PlayerView, seat: int) -> None:
		me = view.players[seat]
		grouped = self.screen.grouped
		self.line()
		if me.deck_size is not None:
			top = f" ({me.discard_top.name} on top)" if me.discard_top else ""
			self.line(f"Deck: {me.deck_size} cards | Discard pile: {me.discard_size} cards{top}")
		self.line("Score: " + ", ".join(f"{"You" if p.seat == seat else p.name} {p.score}" for p in view.players))
		self.line(f"Hand: {grouped(names_of(me.hand)) or "(empty)"}")
		self.show_momentary(view, seat)
		if me.cards is not None:
			self.line(f"Your cards: {grouped(list(me.cards))}")
		for each in view.players:
			whose = "Your" if each.seat == seat else f"{each.name}'s"
			for zone in each.zones:
				if zone.zone.kind != "MAT":
					continue
				# Face down: only its owner sees what's there.
				contents = grouped(names_of(zone.cards)) if zone.cards is not None else f"{zone.count} card(s)"
				self.line(f"{whose} {zone.zone.name}: {contents}")
			for text in each.tokens:
				self.line(f"{whose} {self.rich(text)}")
			if each.boons:
				self.line(f"{whose} Boons: {", ".join(map(self.screen.paint_boon, each.boons))}")
			if each.hexes:
				self.line(f"{whose} Hex: {", ".join(map(self.screen.paint_hex, each.hexes))}")
			if each.states:
				self.line(f"{whose} States: {", ".join(map(self.screen.paint_state, each.states))}")
			if each.artifacts:
				self.line(f"{whose} Artifacts: {", ".join(map(self.screen.paint_artifact, each.artifacts))}")
			if each.projects:
				self.line(f"{whose} Projects: {", ".join(map(self.screen.paint_project, each.projects))}")
			if each.vp_tokens > 0:
				self.line(f"{whose} VP tokens: {each.vp_tokens}")
			if each.villagers > 0:
				self.line(f"{whose} Villagers: {each.villagers}")
			if each.coffers > 0:
				self.line(f"{whose} Coffers: {each.coffers}")
			if each.debt > 0:
				self.line(f"{whose} Debt: {each.debt}")
		# Druid's Boons, set aside all game, and what each does: to choose from, when it's played.
		if view.boons is not None and view.boons.set_aside:
			self.line("Boons set aside (Druid):")
			for text in self.screen.card_table([(boon, self.screen.paint_boon(boon)) for boon in view.boons.set_aside]):
				self.line(text)
		if view.in_effect:
			self.line("In effect:")
			for text in view.in_effect:
				self.line(f"  {self.rich(text)}")

	def show_supply(self, view: PlayerView) -> None:
		self.line()
		for pile in view.supply:
			top = pile.top
			# A pile of several different cards (Ruins) says which is on top.
			shown = ([f"{self.screen.paint(top.name)} on top"] if top is not None and top.name != pile.name else []) + list(map(self.rich, pile.notes))
			notes = f"  ({", ".join(shown)})" if shown else ""
			if top is None:
				# An empty pile has no top card to ask, so it's colored by the types the server sends for it.
				self.line(f"  {self.screen.paint_types(pile.types, pile.name.ljust(NAME_WIDTH))} (empty){notes}")
			else:
				self.line(f"  {self.screen.paint(top.name, pile.name.ljust(NAME_WIDTH))} {self.screen.cost(self.book.cost(top.name))}  {pile.size} left{notes}")
			# A pile of different cards that may be looked through (Castles) has them listed below it, top first.
			if pile.cards:
				self.line(f"  {"".ljust(NAME_WIDTH)} {self.screen.in_order(list(pile.cards))}")
		for text in view.shared:  # shared mats (Trade Route), and this turn's notes (Necromancer's face-down cards)
			self.line(f"  {self.rich(text)}")
		# A pile of one card shows its cost and count, as above; a pile of several (Rewards), what's in it.
		for pile in view.other_piles:
			cards = list(pile.cards or ())
			# A pile of one card is that card's color, even used up; a pile of several has no types to color by.
			name = self.screen.paint_types(pile.types, pile.name.ljust(NAME_WIDTH))
			if len(set(cards)) == 1:
				contents = f"{self.screen.cost(self.book.cost(cards[0]))}  {pile.size} left"
			else:
				contents = self.screen.grouped(cards) or "(empty)"
			self.line(f"  {name} {contents}  ({", ".join(map(self.rich, pile.notes))})")
		for event in self.book.events:
			self.line(f"  {self.screen.paint_event(event.ljust(NAME_WIDTH))} {self.screen.cost(self.book.cost(event))}  (Event)")
		for landmark in self.book.landmarks:
			vp = view.landmark_vp.get(landmark, 0)
			self.line(f"  {self.screen.paint_landmark(landmark.ljust(NAME_WIDTH))} (Landmark)" + (f"  {vp} VP" if vp else ""))
		for project in self.book.projects:
			owners = [player.name for player in view.players if project in player.projects]
			owned = f"  ({", ".join(owners)})" if owners else ""
			self.line(f"  {self.screen.paint_project(project.ljust(NAME_WIDTH))} {self.screen.cost(self.book.cost(project))}  (Project){owned}")
		if view.boons is not None:
			self.line(f"  {self.boons_line(view.boons)}")
		if view.hexes is not None:
			self.line(f"  {self.hexes_line(view.hexes)}")

	def boons_line(self, boons: BoonsInfo) -> str:
		"""'Boons: 9 in the deck, 2 discarded (The Sea's Gift on top); set aside: …', where the Boons are."""
		top = f" ({self.screen.paint_boon(boons.discard_top)} on top)" if boons.discard_top else ""
		aside = f"; set aside: {", ".join(map(self.screen.paint_boon, boons.set_aside))}" if boons.set_aside else ""
		return f"Boons: {boons.deck_size} in the deck, {boons.discard_size} discarded{top}{aside}"

	def hexes_line(self, hexes: HexesInfo) -> str:
		"""'Hexes: 9 in the deck, 3 discarded (War on top)', where the Hexes are."""
		top = f" ({self.screen.paint_hex(hexes.discard_top)} on top)" if hexes.discard_top else ""
		return f"Hexes: {hexes.deck_size} in the deck, {hexes.discard_size} discarded{top}"

	def show_trash(self, view: PlayerView) -> None:
		self.line()
		self.line(f"Trash: {self.screen.grouped(names_of(view.trash)) or "(empty)"}")

	def show_cards(self) -> None:
		"""The 'cards' command: every card in the game, then the Events, Landmarks, Projects, Boons, Hexes, States and Artifacts, in one table (see Screen.card_table)."""
		screen, book = self.screen, self.book
		painted = [
			*((card, screen.paint(card)) for card in book.cards),
			*((event, screen.paint_event(event)) for event in book.events),
			*((landmark, screen.paint_landmark(landmark)) for landmark in book.landmarks),
			*((project, screen.paint_project(project)) for project in book.projects),
			*((boon, screen.paint_boon(boon)) for boon in book.boons),
			*((hex_, screen.paint_hex(hex_)) for hex_ in book.hexes),
			*((state, screen.paint_state(state)) for state in book.states),
			*((artifact, screen.paint_artifact(artifact)) for artifact in book.artifacts),
		]
		self.line()
		for text in screen.card_table(painted, indent=0):  # at the left edge: the table is all there is
			self.line(text)

	def cards_command(self, words: Sequence[str], numbered: dict[int, str]) -> None:
		"""
		The 'cards' command ('card' too): what cards do. Alone, those numbered in the question shown (numbered says
		what each number picks), or every card in the game if none are; with 'all' (or '-a'), every card; with cards
		after it, by number or by name, those.
		"""
		if words in (["all"], ["-a"]) or not words and not numbered:
			self.show_cards()
		elif not words:
			self.show_some_cards([numbered[number] for number in sorted(numbered)])
		else:
			self.show_some_cards(self.card_names(words, numbered))

	def show_some_cards(self, names: Sequence[str]) -> None:
		"""What these cards do, in the table 'cards' shows them all in."""
		self.line()
		for text in self.screen.card_table([(name, self.screen.paint_thing(name)) for name in dict.fromkeys(names)], indent=0):
			self.line(text)

	def card_names(self, words: Sequence[str], numbered: dict[int, str]) -> list[str]:
		"""
		The cards 'cards' was given: each a number in the question shown (what numbered says it picks), or a name, or the start of one. A name of
		several words may be typed with its spaces ("throne room"). A name or a start is looked for in the question
		first, then in the game, then among every card there is.
		"""
		pools = [list(dict.fromkeys([*numbered.values(), *self.info_names])), self.book.names, list(self.book.encyclopedia.entries)]
		names: list[str] = []
		i = 0
		while i < len(words):
			number = to_int(words[i])
			if number is not None:
				if number not in numbered:
					raise BadInput(f"No card here has the number {number}.")
				names.append(numbered[number])
				i += 1
				continue
			# The most words that are a whole name together, or else this one word, a name or the start of one.
			for length in (3, 2):
				whole = [name for pool in pools for name in pool if squash(name) == "".join(map(squash, words[i:i + length]))]
				if i + length <= len(words) and whole:
					names.append(whole[0])
					i += length
					break
			else:
				names.append(self.name_in(words[i], pools))
				i += 1
		return names

	def name_in(self, word: str, pools: Sequence[Sequence[str]]) -> str:
		"""The name word means: the whole name, or the start of only one, in the first pool that has any."""
		key = squash(word)
		for pool in pools:
			matches = [name for name in pool if squash(name) == key] or [name for name in dict.fromkeys(pool) if squash(name).startswith(key)]
			if len(matches) == 1 or matches and squash(matches[0]) == key:
				return matches[0]
			if matches:
				shown = ", ".join(matches[:5]) + (", ..." if len(matches) > 5 else "")
				raise BadInput(f"\"{word}\" could be {shown}.")
		raise BadInput(f"No card is called \"{word}\".")

	def show_card_list(self, labels: list[str]) -> None:
		"""A numbered list of cards, each label lined up after its number."""
		width = len(str(len(labels)))
		for i, label in enumerate(labels):
			self.line(f"  {(str(i + 1) + ")").rjust(width + 1)} {label}")

	def switch_autoplay(self) -> None:
		"""
		The 'autoplay' command: turns every autoplay setting off, so the person is asked everything,
		or back on as the file sets them; then lists them. With none on in the file, it only lists them.
		"""
		if self.autoplay.on:
			self.autoplay_paused = not self.autoplay_paused
			self.line()
			if self.autoplay_paused:
				self.line("Autoplay off: you'll be asked everything. 'autoplay' again turns it back on.")
			else:
				self.line("Autoplay back on. 'autoplay' again turns it off.")
		self.show_autoplay()

	def show_autoplay(self) -> None:
		"""Each autoplay setting, on or off, with what it does; and the file they're set in."""
		path = self.autoplay.path
		self.line()
		if path is None:
			self.line("Autoplay is off: no settings file was read.")
		elif path.is_file():
			now = " (all off for now)" if self.autoplay_paused else ""
			self.line(f"Autoplay, as set in {path}{now} (the file is read when the client starts):")
		else:
			self.line(f"Autoplay, as the defaults have it (to change it, make {path}, as the package's defaults.toml is, and start the client again):")
		width = max(len(setting.name) for setting in SETTINGS)
		for setting in SETTINGS:
			state = "on " if setting.name in self.autoplay.on else "off"
			self.line(f"  {setting.name.ljust(width)}  {state}  {setting.about}")
		if self.autoplay.autoplay_treasures is not None:
			self.line(f"  {AUTOPLAY_TREASURES} = {", ".join(self.autoplay.autoplay_treasures)}: the Treasures Enter plays, in that order; name any other.")
		if self.autoplay.changeling_ask:
			self.line(f"  {CHANGELING_ASK} = {", ".join(self.autoplay.changeling_ask)}: changeling still asks after a pick for one of these.")

	def show_help(self) -> None:
		self.line()
		self.line("Answer with option numbers or card names: any unambiguous start works (\"sil\" for Silver).")
		self.line("Separate several with spaces or commas. Repeat one to take more copies: \"copper copper\" or \"1 1\".")
		self.line("  all      choose every option")
		self.line("  Enter    choose nothing (when playing Treasures: play the Treasures listed in treasures in settings.toml); at (y/N) or (Y/n), the capital one")
		self.line("  done     when playing Treasures: stop, keeping the rest in hand (0 too)")
		self.line("  cards    what the numbered cards here do; 'cards all', every card in the game; or some, by number or name: cards 1 3 throne room ('card' too)")
		self.line("  info     what the cards in this question do: your hand, in play, the cards to choose from, the kingdom")
		self.line("  details  turn on or off doing 'info' with every question")
		self.line("  supply   how many of each card are left")
		self.line("  status   your hand, deck, discard pile, cards and the score")
		self.line("  zones    your zones side by side (hand, in play, mats, set aside...), then everyone else's")
		self.line("  trash    what's in the trash")
		self.line("  coffers  on your turn, at any question: spend Coffers for +{$1} each (\"coffers 2\"; alone, 1)")
		self.line("  villager in your Action phase, at any question: spend Villagers for +1 Action each (\"villager 2\"; alone, 1).")
		self.line("           Playing an Action with none left spends one by itself ('villagers' too)")
		self.line("  debt     on your turn, at any question: pay off Debt, {$1} each (\"debt 2\"; alone, all you can)")
		self.line("  autoplay turn off answering questions for you, to be asked everything; again, back on. Lists the settings")
		self.line("  -m       with an answer (\"2 -m\"): be asked what autoplay would answer, until a question you'd be asked anyway")
		self.line("  undo     undo your last decision, or n decisions (\"undo 3\": your last 3), taking back everyone's moves since")
		if self.undo_rule != "free":
			self.line("  + / -    allow or refuse someone else's undo, when they ask (or allow / refuse)")
		self.line("  Ctrl+C   pause mode: allows you to enter commands or use undo while waiting for another player. Ctrl+C while paused quits the game.")
		self.line("  quit     leave the game, to come back to later (run the client again). Against bots only, you can end it for good instead")
		if self.cheats:
			self.line("  give     cheats are on: put a card from its pile into a hand (\"give me Gold\", \"give Bot Chapel\"); with -d, onto the deck")
			self.line("  endgame  cheats are on: end the game, when this turn is over")
