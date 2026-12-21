"""
The game's log, worded here: each event the server sends (its data, as that player saw it) as a line of
text, with card names in color. Amounts of $ are written with the screen's symbols (Screen.coins), as
the server's text has them as tokens ("{$3}") for Screen.line to show in them.

The server sends no text for events (protocol 15): this is where they are worded. It was ported from the
Kotlin project's EventFormatter, since deleted, and keeps what that did: which events get a
line is decided from the data a player sees alone, so whether there's a line can't give away a card they
didn't see; and what every turn does anyway (Clean-up's discards and draw, the hands before the first
turn) is left out.
"""

from collections.abc import Sequence

from .screen import Screen

INDENT = "  "  # what line_for starts a line with (all but a turn's heading), for describe to put the tree's marks in place of

def tree_marks(depth: int) -> str:
	"""
	What a line starts with to show where it is in the log's tree (the server sends each event's depth): ". " for each
	level it's under, nothing at the top. So "Alice plays Militia", ". Bob plays Caravan Guard", ". . Bob draws a card",
	". Alice gets +$2". The same as the Kotlin log's (LogLines.kt). Plain ASCII, so it shows on any console.
	"""
	return ". " * depth


def marked(text: str | None, depth: int) -> str | None:
	"""The line with its tree marks (tree_marks) in place of its INDENT; a turn's heading, which has none, as it is."""
	if text is None or not text.startswith(INDENT):
		return text
	return tree_marks(depth) + text.removeprefix(INDENT)


class EventRenderer:
	"""
	Words the events of one game for the player in seat `you`, in order: it remembers the previous
	event, whose turn it is and its phase, and the cards drawn (or looked at) since the last "drew"
	(or "lookedAt"), which words them. Feed it every event from the start, shown or not, and make a
	new one to go back (see Client.undo_done).
	"""

	def __init__(self, screen: Screen, players: Sequence[str], you: int):
		self.screen = screen
		self.players = players
		self.you = you
		self.previous: dict | None = None
		self.turn_player: int | None = None
		self.in_clean_up = False
		# The cards of the draw being made, as this player saw them: a name, or None for a card they didn't see.
		self.drawing: list[str | None] = []
		# The same for the cards being taken from a deck to look at.
		self.looking_at: list[str | None] = []
		# The cards of a group moved together (Sentry's trashed, discarded or put back), worded with the last of them:
		# the group's key (see group_key), the cards' names as this player saw them, and the last move.
		self.group: tuple[tuple, list[str | None], dict] | None = None
		# Where the card last taken from the bottom of a deck went (Pearl Diver), so where it goes next can be shown.
		self.looking_from_bottom: dict | None = None
		# How deep the event being worded is in the log's tree, and how deep the last move of the group being collected was.
		self.depth = 0
		self.group_depth = 0
		# The Boons taken and not yet discarded: discarding one of those goes without saying.
		self.boons_taken: list[str] = []
		# The same for the Hexes.
		self.hexes_taken: list[str] = []

	def describe(self, seen: dict) -> str | None:
		"""The line for one event in the server's "events" list ({"event": {...}, ...}), or None if it isn't worth one."""
		event = seen["event"]
		self.depth = seen.get("depth", 0)
		# A group that the events stopped short of (a card in it had moved on) is worded as far as it got, before this.
		unfinished = marked(self.finish_group(), self.group_depth) if self.group and self.group[0] != self.group_key(event) else None
		summary = self.turn_summary(event) if event["type"] == "turnEnded" else None
		line = marked(self.line_for(event), self.depth)
		self.previous = event
		shown = [text for text in (unfinished, summary, line) if text is not None]
		return "\n".join(shown) if shown else None

	# ---- The summary after each turn ----

	def turn_summary(self, event: dict) -> str | None:
		"""
		The lines that end a turn ("turnEnded"), this player's own too: how the cards each player has changed in it, as the
		server tells it to this player, the turn's player first, always, and then whoever else's changed. A card this
		player didn't see which it was (passed by Masquerade between two others) is counted.

			[Summary]
			Ann: +Gold, +Will-o'-Wisp x2, -Estate
			You: +Curse
			Bob: +1 card from Ann, -1 card to Cy
		"""
		player = event["player"]
		changes = {changed["player"]: changed for changed in event.get("changes", [])}
		seats = [player, *(seat for seat in sorted(changes) if seat != player)]
		rows = [(f"{self.name_of(seat)}:", self.changed(changes[seat]) if seat in changes else "no change") for seat in seats]
		width = max(len(label) for label, _ in rows)
		return "\n".join(["[Summary]", *(f"{label.ljust(width)} {cards}" for label, cards in rows)])

	def changed(self, changed: dict) -> str:
		"""One player's changes: each kind of card gained, then lost, once with a count ("+Silver x2, -Curse"), then those unseen."""
		parts = [f"+{cards}" for cards in self.screen.counts(changed.get("gained", []))]
		parts += [f"-{cards}" for cards in self.screen.counts(changed.get("lost", []))]
		parts += self.unseen("+", "from", changed.get("unseenGained", []))
		parts += self.unseen("-", "to", changed.get("unseenLost", []))
		return ", ".join(parts)

	def unseen(self, sign: str, way: str, seats: Sequence[int | None]) -> list[str]:
		"""Cards not seen, counted by whom they came from or went to ("+2 cards from Ann"); None is nobody's (the Supply)."""
		counts: dict[int | None, int] = {}
		for seat in seats:
			counts[seat] = counts.get(seat, 0) + 1
		return [f"{sign}{self.plural(count, "card")}" + ("" if seat is None else f" {way} {self.whom(seat)}") for seat, count in counts.items()]

	def whom(self, seat: int) -> str:
		"""A player after a word, as "to" or "from": "you", or their name."""
		return "you" if seat == self.you else self.player(seat)

	# ---- Cards moved together ----

	def acting(self, event: dict) -> int | None:
		"""Whose move it is: the owner of where the card went, else of where it was, else the turn's player."""
		who = event["to"].get("owner")
		if who is None:
			who = event["from"].get("owner")
		return self.turn_player if who is None else who

	def group_key(self, event: dict) -> tuple | None:
		"""
		What cards moved together (trashed, discarded or put onto a deck at once) have in common, or None for a move
		that isn't one of those: the engine says how many are moved at once, and each card still has an event of its own.
		"""
		if event["type"] != "move" or event["together"] < 2:
			return None
		reason, source, target = event["reason"], event["from"], event["to"]
		if reason == "PUT":
			# Not the other puts, which have lines of their own (a card from the top of the discard pile, or from a mat).
			if target["kind"] != "DECK" or source["kind"] in ("DECK", "PLAY", "MAT") or event.get("fromTop"):
				return None
		elif reason not in ("DISCARD", "TRASH"):
			return None
		return reason, event["together"], self.acting(event), event["placement"]

	def finish_group(self) -> str | None:
		"""The line for the group being collected, worded now, and no group after."""
		assert self.group is not None
		_, names, last = self.group
		self.group = None
		who = self.acting(last)
		if who is None:
			return None
		# Put down one by one, the first is deepest: they're named from the top, as the player ordered them.
		named = names[::-1] if last["reason"] == "PUT" else names
		cards = self.group_cards(named)
		match last["reason"]:
			case "DISCARD":
				return None if self.in_clean_up else f"{INDENT}{self.subject(who, "discard", "discards")} {cards}"
			case "TRASH":
				return f"{INDENT}{self.subject(who, "trash", "trashes")} {cards}"
		return f"{INDENT}{self.subject(who, "put", "puts")} {cards} {self.deck_place(last)}"

	def group_cards(self, names: Sequence[str | None]) -> str:
		"""
		The cards of a group, as this player saw them: all named, or "3 cards" if none were seen, or the ones they saw
		and the rest counted ("Estate and 1 other card": the last one discarded is on top of the pile, so seen).
		"""
		seen = [name for name in names if name is not None]
		unseen = len(names) - len(seen)
		if not unseen:
			return self.cards(seen)
		if not seen:
			return self.counted(unseen)
		return f"{self.cards(seen)} and {unseen} other card{"" if unseen == 1 else "s"}"

	def deck_place(self, event: dict) -> str:
		"""Where on a deck a card was put: "onto their deck", "onto the bottom of their deck", or "into their deck"."""
		target = self.zone(event["to"])
		return {"top": f"onto {target}", "bottom": f"onto the bottom of {target}"}.get(event["placement"], f"into {target}")

	# ---- Names ----

	def name_of(self, seat: int) -> str:
		"""A player at the start of a line, or after "by": "You", or their name."""
		return "You" if seat == self.you else self.player(seat)

	def player(self, seat: int) -> str:
		return self.players[seat] if seat < len(self.players) else f"seat {seat}"

	def their(self, seat: int) -> str:
		"""After a subject: "You take your", "Bob takes their"."""
		return "your" if seat == self.you else "their"

	def subject(self, seat: int, you_verb: str, they_verb: str) -> str:
		"""'You play' or 'Bot plays'."""
		return f"You {you_verb}" if seat == self.you else f"{self.player(seat)} {they_verb}"

	def card(self, name: str | None) -> str:
		"""A card by name, in its color, or "a card" for one this player didn't see."""
		return "a card" if name is None else self.screen.paint(name)

	def cards(self, names: Sequence[str]) -> str:
		return ", ".join(self.screen.paint(name) for name in names)

	def pile(self, name: str) -> str:
		"""A Supply pile by name, in its card's color if it's one of the game's cards (not "Ruins")."""
		return self.screen.paint(name) if name in self.screen.book.names else name

	def zone(self, zone: dict) -> str:
		"""A zone as a line names it: "your hand", "their deck", "the Supply". "Their", not "Bob's": the line has just named Bob."""
		kind, owner = zone["kind"], zone.get("owner")
		if kind == "SUPPLY":
			return "the Supply"
		if kind == "PILE":
			return f"the {zone["name"]} pile"
		if kind == "PLAY":
			return "play"
		if owner is None:
			return f"the {zone["name"]}"
		return f"{self.their(owner)} {zone["name"]}"

	@staticmethod
	def plural(count: int, word: str) -> str:
		return f"{count} {word}" if count == 1 else f"{count} {word}s"

	@staticmethod
	def counted(cards: int) -> str:
		return "a card" if cards == 1 else f"{cards} cards"

	# ---- The lines ----

	def line_for(self, event: dict) -> str | None:  # noqa: C901 (one case for each kind of event, as the Kotlin `when` is)
		match event["type"]:
			case "turnStarted":
				self.turn_player = event["player"]
				self.in_clean_up = False
				extra = ""
				if event.get("extra"):
					controlled = f", controlled by {self.name_of(event["controlledBy"])}" if event.get("controlledBy") is not None else ""
					extra = f" (extra turn{controlled})"
				elif event.get("extraRound"):
					extra = " (extra round)"
				return f"\n=== Turn {event["number"]}: {self.name_of(event["player"])}{extra} ==="
			case "extraRoundStarted":
				# Fleet: the game would have ended, but these players have one more turn each first.
				players = ", ".join("you" if seat == self.you else self.player(seat) for seat in event["players"])
				return f"\nThe game would end, but first an extra round of turns, for {players}"
			case "turnEnded":
				return None  # its lines are the summary's (turn_summary)
			case "played":
				left = " from the Supply, leaving it there" if (event.get("leftIn") or {}).get("kind") == "SUPPLY" else ""
				return f"{INDENT}{self.subject(event["player"], "play", "plays")} {self.card(event["card"]["name"])}{left}"
			case "laterAbilityResolved":
				when = "(each turn)" if event.get("eachTurn") else "from last turn"
				return f"{INDENT}{self.subject(event["player"], "resolve", "resolves")} {self.card(event["card"]["name"])} {when}"
			case "ongoingAbilityResolved":
				return f"{INDENT}{self.subject(event["player"], "resolve", "resolves")} {self.card(event["card"]["name"])}"
			case "minusTokenChanged":
				return self.minus_token(event)
			case "bought":
				overpaid = f", overpaying {self.screen.cost_of(event["overpaid"])}" if event.get("overpaid") else ""
				return f"{INDENT}{self.subject(event["player"], "buy", "buys")} {self.card(event["card"])}{overpaid}"
			case "eventBought":
				return f"{INDENT}{self.subject(event["player"], "buy", "buys")} the Event {self.screen.paint_event(event["event"])}"
			case "given":
				# "Max cheats: Gold into their hand", "You cheat: Chapel onto Bot's deck".
				to = event["to"]
				whose = self.their(to) if to in (self.you, event["by"]) else f"{self.player(to)}'s"
				where = f"onto {whose} deck" if event.get("deck") else f"into {whose} hand"
				return f"{INDENT}{self.subject(event["by"], "cheat", "cheats")}: {self.card(event["card"])} {where}"
			case "endedByCheat":
				return f"{INDENT}{self.subject(event["by"], "cheat", "cheats")}: the game ends with this turn"
			case "pileTokenMoved":
				return f"{INDENT}{self.subject(event["player"], "put", "puts")} {self.their(event["player"])} {event["label"]} on the {self.pile(event["pile"])} pile"
			case "estateTokenMoved":
				return f"{INDENT}{self.subject(event["player"], "put", "puts")} {self.their(event["player"])} Estate token on {self.card(event["card"])}"
			case "embargoTokenAdded":
				return f"{INDENT}{self.subject(event["player"], "put", "puts")} an Embargo token on the {self.pile(event["pile"])} pile ({event["total"]} there now)"
			case "tradeRouteTokenMoved":
				return f"{INDENT}The Trade Route token on the {self.pile(event["pile"])} pile moves to the Trade Route mat ({event["total"]} there now)"
			case "pirateShipTokenAdded":
				return f"{INDENT}{self.subject(event["player"], "add", "adds")} a Coin token to {self.their(event["player"])} Pirate Ship mat ({event["total"]} now)"
			case "phaseStarted":
				self.in_clean_up = event["phase"] == "cleanUp"
				if event.get("returning"):
					return f"{INDENT}{self.subject(event["player"], "return", "returns")} to {self.their(event["player"])} Action phase"
				return None
			case "drew":
				return self.draw(event["player"])
			case "lookedAt":
				return self.look(event["player"])
			case "bonusGiven":
				return f"{INDENT}{self.subject(event["player"], "get", "gets")} {self.bonus(event["bonus"], event["amount"])}"
			case "optionsChosen":
				return f"{INDENT}{self.subject(event["player"], "choose", "chooses")}: {self.screen.rich(" and ".join(event["options"]), self.player, self.you)}"
			case "cardNamed":
				return f"{INDENT}{self.subject(event["player"], "name", "names")} {self.card(event["card"])}"
			case "vpTokensTaken":
				amount = event["amount"]
				pile = f" from the {self.pile(event["from"])} pile" if event.get("from") else ""
				landmark = f" from {self.screen.paint_landmark(event["landmark"])}" if event.get("landmark") else ""
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {self.plural(amount, "VP token")}{pile}{landmark} ({event["total"]} now)"
			case "vpMoved":
				return (
					f"{INDENT}{self.subject(event["player"], "move", "moves")} 1 VP token from the {self.pile(event["pile"])} pile "
					f"to {self.screen.paint_landmark(event["landmark"])} ({event["total"]} there now)"
				)
			case "bidMade":
				amount = event.get("amount")
				if amount is None:
					return f"{INDENT}{self.subject(event["player"], "pass", "passes")}"
				return f"{INDENT}{self.subject(event["player"], "bid", "bids")} {amount} Debt"
			case "tokensAdded":
				tokens = self.plural(event["amount"], "VP token") if event["token"] == "VP" else f"{event["amount"]} {event["token"]}"
				return f"{INDENT}{self.subject(event["player"], "add", "adds")} {tokens} to the {self.pile(event["pile"])} pile ({event["total"]} there now)"
			case "coffersTaken":
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {event["amount"]} Coffers ({event["total"]} now)"
			case "coffersSpent":
				return f"{INDENT}{self.subject(event["player"], "spend", "spends")} {event["amount"]} Coffers for +{self.screen.coins(event["amount"])} ({event["left"]} left)"
			case "villagersTaken":
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {self.plural(event["amount"], "Villager")} ({event["total"]} now)"
			case "villagersSpent":
				actions = self.plural(event["amount"], "Action")
				return f"{INDENT}{self.subject(event["player"], "spend", "spends")} {self.plural(event["amount"], "Villager")} for +{actions} ({event["left"]} left)"
			case "debtTaken":
				pile = f" from the {self.pile(event["from"])} pile" if event.get("from") else ""
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {event["amount"]} Debt{pile} ({event["total"]} now)"
			case "debtPaidOff":
				return f"{INDENT}{self.subject(event["player"], "pay", "pays")} off {event["amount"]} Debt for {self.screen.coins(event["amount"])} ({event["left"]} left)"
			case "revealed":
				return self.reveal(event)
			case "deckPutIntoDiscardPile":
				count = self.plural(event["count"], "card")
				player = event["player"]
				return (
					f"{INDENT}{self.subject(player, "put", "puts")} {self.their(player)} deck ({count}) into {self.their(player)} discard pile"
				)
			case "shuffled":
				kept = event.get("keptOnTop", 0)
				# Star Chart: which card went on top is the shuffler's to know, not how many.
				on_top = f", putting {kept} card{"" if kept == 1 else "s"} on top" if kept else ""
				return f"{INDENT}{self.subject(event["player"], "shuffle", "shuffles")}{on_top}"
			case "boonTaken":
				self.boons_taken.append(event["boon"])
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {self.screen.paint_boon(event["boon"])}"
			case "boonReceived":
				return f"{INDENT}{self.subject(event["player"], "receive", "receives")} {self.screen.paint_boon(event["boon"])}"
			case "boonDiscarded":
				if event["boon"] in self.boons_taken:
					self.boons_taken.remove(event["boon"])
					return None
				# The top of the deck, not taken first (Pixie).
				return f"{INDENT}{self.subject(event["player"], "discard", "discards")} {self.screen.paint_boon(event["boon"])} from the Boon deck"
			case "boonsShuffled":
				return f"{INDENT}The Boons are shuffled ({event["count"]})"
			case "hexTaken":
				self.hexes_taken.append(event["hex"])
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {self.screen.paint_hex(event["hex"])}"
			case "hexReceived":
				return f"{INDENT}{self.subject(event["player"], "receive", "receives")} {self.screen.paint_hex(event["hex"])}"
			case "hexDiscarded":
				if event["hex"] in self.hexes_taken:
					self.hexes_taken.remove(event["hex"])
					return None
				return f"{INDENT}{self.subject(event["player"], "discard", "discards")} {self.screen.paint_hex(event["hex"])}"
			case "hexesShuffled":
				return f"{INDENT}The Hexes are shuffled ({event["count"]})"
			case "stateTaken":
				source = f" from {self.player(event["from"])}" if event.get("from") is not None else ""
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {self.screen.paint_state(event["state"])}{source}"
			case "stateFlipped":
				state, to = self.screen.paint_state(event["state"]), self.screen.paint_state(event["to"])
				return f"{INDENT}{self.subject(event["player"], "flip", "flips")} {state} over to {to}"
			case "stateReturned":
				return f"{INDENT}{self.subject(event["player"], "return", "returns")} {self.screen.paint_state(event["state"])}"
			case "projectBought":
				return f"{INDENT}{self.subject(event["player"], "buy", "buys")} {self.screen.paint_project(event["project"])}"
			case "artifactTaken":
				source = f" from {self.player(event["from"])}" if event.get("from") is not None else ""
				return f"{INDENT}{self.subject(event["player"], "take", "takes")} {self.screen.paint_artifact(event["artifact"])}{source}"
			case "move":
				return self.move(event)
		return None  # a kind of event this client doesn't know (it may be older than the server)

	def minus_token(self, event: dict) -> str:
		player, on = event["player"], event["on"]
		their = self.their(player)
		if event["token"] == "COIN":
			if on:
				return f"{INDENT}{self.subject(player, "take", "takes")} {their} -{self.screen.coins(1)} token"
			return f"{INDENT}{self.subject(player, "return", "returns")} {their} -{self.screen.coins(1)} token, getting {self.screen.coins(1)} less"
		if on:
			return f"{INDENT}{self.subject(player, "put", "puts")} {their} -1 Card token on {their} deck"
		return f"{INDENT}{self.subject(player, "remove", "removes")} {their} -1 Card token, drawing one card fewer"

	def bonus(self, bonus: str, amount: int) -> str:
		"""'+2 Actions', '+1 Buy', '+$3'."""
		match bonus:
			case "actions":
				return f"+{amount} Action{"" if amount == 1 else "s"}"
			case "buys":
				return f"+{amount} Buy{"" if amount == 1 else "s"}"
			case "coins":
				return f"-{self.screen.coins(-amount)}" if amount < 0 else f"+{self.screen.coins(amount)}"  # Souk takes $ away
			case "cards":
				return f"+{amount} Card{"" if amount == 1 else "s"}"
		return f"+{amount} {bonus}"

	def reveal(self, event: dict) -> str:
		player = event["player"]
		said = self.subject(player, "reveal", "reveals")
		names = self.cards([card["name"] for card in event["cards"]])
		if not event.get("wholeHand"):
			return f"{INDENT}{said} {names}"
		if not event["cards"]:
			return f"{INDENT}{said} an empty hand"
		return f"{INDENT}{said} {self.their(player)} hand: {names}"

	def draw(self, player: int) -> str | None:
		"""The cards just drawn: by name if this player saw them all ("You draw Copper, Silver"), or how many ("Bob draws 2 cards")."""
		cards, self.drawing = self.drawing, []
		if self.in_clean_up or self.turn_player is None:
			return None  # not the next hand drawn in Clean-up, nor the first
		what = self.cards([name for name in cards if name is not None]) if all(name is not None for name in cards) else self.counted(len(cards))
		return f"{INDENT}{self.subject(player, "draw", "draws")} {what}"

	def look(self, player: int) -> str:
		"""The cards just taken from a deck to look at: by name for the one looking, else how many ("Bob looks at the top 2 cards of their deck")."""
		cards, self.looking_at = self.looking_at, []
		said = self.subject(player, "look", "looks")
		if all(name is not None for name in cards):
			return f"{INDENT}{said} at {self.cards([name for name in cards if name is not None])}"
		top = "the top card" if len(cards) == 1 else f"the top {len(cards)} cards"
		return f"{INDENT}{said} at {top} of {self.their(player)} deck"

	def pass_line(self, event: dict, card: str) -> str | None:
		"""A passed card: card is its name in color, or "a card" for anyone but the two players involved."""
		giver, taker = event["from"].get("owner"), event["to"].get("owner")
		if giver is None or taker is None:
			return None
		if self.you == giver:
			return f"{INDENT}You pass {card} to {self.name_of(taker)}"
		if self.you == taker:
			return f"{INDENT}{self.name_of(giver)} passes you {card}"
		return f"{INDENT}{self.name_of(giver)} passes {card} to {self.name_of(taker)}"

	def move(self, event: dict) -> str | None:  # noqa: C901 (the cases of the Kotlin version)
		source, target = event["from"], event["to"]
		# Trashing from the Supply (Lurker) involves no player's zone: it's the turn player doing it.
		who = self.acting(event)
		if who is None:
			return None
		card_data = event.get("card")
		seen = card_data["name"] if card_data else None
		key = self.group_key(event)
		if key is not None:
			names = self.group[1] if self.group else []
			names.append(seen)
			self.group = key, names, event
			self.group_depth = self.depth
			return self.finish_group() if len(names) == event["together"] else None
		card = self.card(seen)
		# One card taken from the bottom of a deck: not a whole deck moved card by card (Chancellor).
		from_bottom = bool(event.get("fromBottom")) and event.get("together") == 1
		if from_bottom:
			self.looking_from_bottom = target

		def say(you_verb: str, they_verb: str) -> str:
			return self.subject(who, you_verb, they_verb)

		is_mat = target["kind"] == "MAT" and not target.get("faceDown")  # a public mat: Tavern, Island
		is_face_down_mat = target["kind"] == "MAT" and target.get("faceDown")
		match event["reason"]:
			case "GAIN":
				previous = self.previous
				# A bought card is gained right after the Bought event: one line is enough, unless someone
				# else gains it (Possession's controller). (Not a Curse an Embargo token gives first.)
				if seen is not None and previous and previous["type"] == "bought" and previous["card"] == seen:
					return None if previous["player"] == who else f"{INDENT}{say("gain", "gains")} it instead"
				if source["kind"] == "TRASH":
					return f"{INDENT}{say("gain", "gains")} {card} from {self.zone(source)}"
				if target["kind"] == "SET_ASIDE" and not target.get("faceDown"):
					return f"{INDENT}{say("gain", "gains")} {card}, setting it aside"
				return f"{INDENT}{say("gain", "gains")} {card}"
			case "TRASH":
				return f"{INDENT}{say("trash", "trashes")} {card}" + (f" from {self.zone(source)}" if source["kind"] == "SUPPLY" else "")
			case "DISCARD":
				# Every turn ends by discarding everything: those aren't worth a line.
				return None if self.in_clean_up else f"{INDENT}{say("discard", "discards")} {card}"
			case "PASS":
				return self.pass_line(event, card)
			case "RETURN":
				return f"{INDENT}{say("return", "returns")} {card} to {self.zone(target)}"
			case "EXCHANGE":
				return f"{INDENT}{say("take", "takes")} {card} in exchange"
			case "CALL":
				return f"{INDENT}{say("call", "calls")} {card}"
			case "PUT":
				# Cards put somewhere get a line where it's worth one; which card it was, only if seen.
				if is_mat:
					return f"{INDENT}{say("put", "puts")} {card} on {self.zone(target)}"
				# Off the top of a discard pile, where everyone saw it: a card just gained, which Watchtower or Royal Seal puts onto the deck.
				if event.get("fromTop") and target["kind"] == "DECK":
					return f"{INDENT}{say("put", "puts")} {card} onto {self.zone(target)}"
				# Everyone sees a card taken from the bottom of a deck and where it goes, but only its owner sees which (Pearl Diver).
				if source["kind"] == "DECK" and from_bottom:
					return f"{INDENT}{say("look", "looks")} at the bottom card of {self.zone(source)}" + (f", {card}" if seen else "")
				# Worded with the others looked at, at the "lookedAt" that follows them.
				if target["kind"] == "MOMENTARY" and target["name"] == "looking at":
					self.looking_at.append(seen)
					return None
				if self.looking_from_bottom is not None and source == self.looking_from_bottom and target["kind"] == "DECK":
					if event["placement"] == "bottom":
						return f"{INDENT}{say("put", "puts")} it back on the bottom"
					return f"{INDENT}{say("put", "puts")} it on top of {self.zone(target)}"
				# From play, as everyone saw it (Treasury).
				if source["kind"] == "PLAY" and source.get("owner") == who and target["kind"] == "DECK":
					return f"{INDENT}{say("put", "puts")} {card} onto {self.zone(target)}"
				in_hand = target["kind"] == "HAND" and target.get("owner") == who
				if source["kind"] == "SET_ASIDE" and not source.get("faceDown") and in_hand:
					return f"{INDENT}{say("put", "puts")} the set-aside {card} into {self.zone(target)}"
				# Taking cards back from a face-down mat: everyone sees how many, only the owner which.
				if source["kind"] == "MAT" and source.get("faceDown") and in_hand:
					return f"{INDENT}{say("put", "puts")} {card} from {self.zone(source)} into {self.zone(target)}"
				# Anything else put on a deck, whoever chose it (Cartographer's cards put back, Harbinger's): a card that
				# wasn't seen is "a card", and the line is as long as the player's own, so a choice made for them is still logged.
				if target["kind"] == "DECK":
					return f"{INDENT}{say("put", "puts")} {card} {self.deck_place(event)}"
				return None
			case "SET_ASIDE":
				if is_face_down_mat:
					return f"{INDENT}{say("put", "puts")} {card} on {self.zone(target)}"
				return f"{INDENT}{say("set", "sets")} aside {card}"
			case "DRAW":
				# Worded with the others of the same draw, at the "drew" that follows them.
				self.drawing.append(seen)
				return None
		return None  # PLAY: the "played" event says it
