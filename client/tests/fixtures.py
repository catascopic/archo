"""What the tests share: the game's cards, and messages as the server would send them."""

from dominion.messages import PROTOCOL_VERSION, CardsAsk, OfferedCard


# The names of the cards in the games these tests play: the encyclopedia (the real one) says what each is.
CARDS = ["Copper", "Silver", "Gold", "Crown", "Spoils", "Estate", "Smithy", "Throne Room", "Familiar"]


def offered(id_, name, kind="HAND"):
	return {"id": id_, "name": name, "zone": {"kind": kind, "name": kind.lower(), "owner": 0}}


def card(id_, name, kind="HAND"):
	"""An offered card as the client holds it, made from the JSON the server would send."""
	return OfferedCard.from_json(offered(id_, name, kind))


def cards_ask(options, low=0, high=2, optional=False, purpose="TRASH", rule=None):
	"""A cards question as the client holds it, with options made by card()."""
	return CardsAsk(purpose, tuple(options), low, high, optional, rule=rule)


def card_ask(options, low=0, high=2, optional=False, purpose="TRASH"):
	return {"type": "cards", "purpose": purpose, "options": options, "min": low, "max": high, "optional": optional}


def grouped_by_name(options):
	groups = {}
	for option in options:
		groups.setdefault(option.name, []).append(option)
	return list(groups.values())


def view(hand=(), coffers=0, turn=True, debt=0, villagers=0, actions=1):
	return {
		"you": 0,
		"turn": {"player": 0, "number": 1, "phase": "ACTION", "actions": actions, "buys": 1, "coins": 0, "potions": 0} if turn else None,
		"players": [
			{
				"seat": 0, "name": "Max", "handSize": len(hand), "hand": list(hand), "deckSize": 5, "discardSize": 0,
				"inPlay": [], "zones": [], "vpTokens": 0, "coffers": coffers, "score": 3, "tokens": [], "debt": debt, "villagers": villagers,
				"cards": ["Copper"] * 7 + ["Estate"] * 3,
			},
			{"seat": 1, "name": "Bot", "handSize": 5, "inPlay": [], "zones": [], "vpTokens": 0, "coffers": 0, "score": 3, "tokens": []},
		],
		"supply": [{"name": "Silver", "top": {"id": 50, "name": "Silver"}, "size": 40, "notes": []}],
		"otherPiles": [],
		"trash": [],
		"shared": [],
		"inEffect": [],
		"gameEnd": {"provincesLeft": 8, "emptyPiles": 0, "emptyPilesToEnd": 3},
	}


WELCOME = {
	"type": "welcome", "protocol": PROTOCOL_VERSION, "you": 0, "players": ["Max", "Ann"], "cards": CARDS,
	"kingdom": ["Smithy", "Throne Room", "Familiar"], "extraPiles": {"Bane": "Smithy"}, "colonies": True,
}
GAME_OVER = {
	"type": "gameOver", "turns": 12, "winners": [0],
	"results": [
		{"score": 5, "sources": [{"name": "Estate", "kind": "card", "count": 2, "each": 1}, {"name": "VP tokens", "kind": "vpTokens", "count": 3, "each": 1}], "deck": ["Copper", "Estate", "Estate"]},
		{"score": 3, "sources": [{"name": "Estate", "kind": "card", "count": 3, "each": 1}], "deck": ["Copper", "Estate", "Estate", "Estate"]},
	],
}


# Events as the server sends them in "events" (what the player saw, as data): each of these is one entry.


def card_ref(name, id_=1):
	return {"id": id_, "name": name}


def zone_ref(kind, name=None, owner=None, face_down=False):
	"""A zone as the server names it: kind and name, like "HAND" and "hand"."""
	zone = {"kind": kind, "name": name or kind.lower()}
	if owner is not None:
		zone["owner"] = owner
	if face_down:
		zone["faceDown"] = True
	return zone


def turn_started(number=1, player=0, extra=False):
	return {"event": {"type": "turnStarted", "player": player, "number": number, "extra": extra}}


def phase_started(phase="buy", player=0):
	"""The start of a phase: an event with no line of its own (unless it's going back to the Action phase)."""
	return {"event": {"type": "phaseStarted", "player": player, "phase": phase}}


def played(name, player=0):
	return {"event": {"type": "played", "player": player, "card": card_ref(name)}}


def moved(name, source, target, reason, **more):
	"""A card moved: source and target are zone_ref()s. name None is a card this player didn't see."""
	event = {
		"type": "move", "from": source, "to": target, "reason": reason, "placement": "top", "fromBottom": False, "together": 1, **more,
	}
	if name is not None:
		event["card"] = card_ref(name)
	return {"event": event}


def trashed(name, player=0):
	return moved(name, zone_ref("HAND", "hand", player), zone_ref("TRASH"), "TRASH")


def drawn(names, player=0):
	"""A draw: a move for each card (None for one this player didn't see), then the draw itself."""
	moves = [moved(name, zone_ref("DECK", "deck", player), zone_ref("HAND", "hand", player), "DRAW") for name in names]
	return moves + [{"event": {"type": "drew", "player": player, "count": len(names)}}]


def shuffled(player=0):
	return {"event": {"type": "shuffled", "player": player, "count": 10}}


def chose(options, player=1):
	return {"event": {"type": "optionsChosen", "player": player, "options": list(options)}}


def cheated(name, by=0, to=0):
	return {"event": {"type": "given", "by": by, "to": to, "card": name, "deck": False}}
