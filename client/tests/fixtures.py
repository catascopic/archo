"""What the tests share: the game's cards, and messages as the server would send them."""

from dominion_client.messages import PROTOCOL_VERSION, CardsAsk, OfferedCard


CARDS = [
	{"name": "Copper", "cost": "$0", "types": ["Treasure"], "summary": "$1."},
	{"name": "Silver", "cost": "$3", "types": ["Treasure"], "summary": "$2."},
	{"name": "Gold", "cost": "$6", "types": ["Treasure"], "summary": "$3."},
	{"name": "Crown", "cost": "$5", "types": ["Action", "Treasure"], "summary": "Play an Action twice, or in the Buy phase a Treasure."},
	{"name": "Spoils", "cost": "$0", "types": ["Treasure"], "summary": "$3. Returns to the Spoils pile when played."},
	{"name": "Estate", "cost": "$2", "types": ["Victory"], "summary": "1 VP."},
	{"name": "Smithy", "cost": "$4", "types": ["Action"], "summary": "+3 Cards."},
	{"name": "Throne Room", "cost": "$4", "types": ["Action"], "summary": "Play an Action twice."},
	{"name": "Familiar", "cost": "$3P", "types": ["Action", "Attack"], "summary": "+1 Card, +1 Action. Others gain a Curse."},
]


def offered(id_, name, kind="HAND"):
	return {"id": id_, "name": name, "cost": next(c["cost"] for c in CARDS if c["name"] == name), "zone": {"kind": kind, "name": kind.lower(), "owner": 0}}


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


def view(hand=(), coffers=0, turn=True, debt=0):
	return {
		"you": 0,
		"turn": {"player": 0, "number": 1, "phase": "ACTION", "actions": 1, "buys": 1, "coins": 0, "potions": 0} if turn else None,
		"players": [
			{
				"seat": 0, "name": "Max", "handSize": len(hand), "hand": list(hand), "deckSize": 5, "discardSize": 0,
				"inPlay": [], "zones": [], "vpTokens": 0, "coffers": coffers, "score": 3, "tokens": [], "debt": debt,
				"cards": ["Copper"] * 7 + ["Estate"] * 3,
			},
			{"seat": 1, "name": "Bot", "handSize": 5, "inPlay": [], "zones": [], "vpTokens": 0, "coffers": 0, "score": 3, "tokens": []},
		],
		"supply": [{"name": "Silver", "top": {"id": 50, "name": "Silver"}, "cost": "$3", "size": 40, "notes": []}],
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
GAME_OVER = {"type": "gameOver", "lines": ["Max wins!"], "scores": [5, 3]}


def event(text):
	return {"event": {"type": "shuffled", "player": 0, "count": 10}, "text": text}
