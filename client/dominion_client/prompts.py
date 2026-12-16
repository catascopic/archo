"""
The question's words, made here from what the server says the question is, rather than read from the
server's English prompt: which cards, how many, what for, and where. The server's prompt stays as the
fallback for what can't be worded from data: a card's own prompt (the Buy phase's "you have $5", a bid
for a Prize), and its option questions, whose labels are the cards' own text.

Each wording gives its text, with amounts in tokens as everything is ("{$4}"), and the names of the cards
in it, for painting. The Kotlin it follows is `choicePrompt` and `phrasing` in CardSpec.kt.
"""

from .messages import AmountAsk, Ask, CardsAsk, CostConstraint, Cost, NameAsk, OptionAsk, PaymentAsk, PlayerView, SpecInfo, YesNoAsk, ZoneRef

type Worded = tuple[str, list[str]]

# What a purpose says, and what follows the cards ("onto your deck"); see phrasing() in CardSpec.kt.
PHRASING: dict[str, tuple[str, str | None]] = {
	"PLAY": ("Play", None),
	"GAIN": ("Gain", None),
	"BUY": ("Buy", None),
	"TRASH": ("Trash", None),
	"TRASH_FOR_OPPONENT": ("Choose", "for {by} to trash"),
	"DISCARD": ("Discard", None),
	"DISCARD_FOR_OPPONENT": ("Choose", "for {by} to discard"),
	"TOP_DECK": ("Put", "onto your deck"),
	"REVEAL": ("Reveal", None),
	"PASS": ("Pass", None),
	"GIVE": ("Choose", None),
	"SET_ASIDE": ("Set aside", None),
	"REMOVE_FROM_DECK": ("Set aside", None),
	"INHERIT": ("Set aside", "with your Estate token"),
	"RETURN_TO_SUPPLY": ("Return", "to the Supply"),
	"TAKE_INTO_HAND": ("Take", "into your hand"),
	"LEAVE_IN_DISCARD": ("Leave", "in your discard pile"),
	"REACT": ("Reveal", None),
}

# Where a gain goes, when it isn't the discard pile.
GAIN_TO = {"hand": "to your hand", "deck": "onto your deck", "deckBottom": "to the bottom of your deck"}

# The yes/no that isn't about a card, by the card that asks it.
YES_NO_QUESTIONS = {name: "Put your deck into your discard pile?" for name in ("Chancellor", "Messenger", "Scavenger")}

# Naming a card, by why.
NAME_QUESTIONS = {
	"SKIP": "Name a card for {card} to skip",
	"TRASH": "Name a card for {card} to trash",
	"SPARE": "Name a card for {card} to leave alone",
	"GUESS": "Name a card, hoping it's your top card",
	"BLOCK_GAIN": "Name a card {about} can't gain with {card}",
	"BLOCK_BUY": "Name a card {about} can't buy this turn",
}


def cost_tokens(cost: Cost) -> str:
	"""A cost in tokens: "{$4}", "{$4}{P}", "{D8}", "{$4} {D3}"."""
	parts = []
	if cost.coins or cost.potions or not cost.debt:
		parts.append(f"{{${cost.coins}}}" + "{P}" * cost.potions)
	if cost.debt:
		parts.append(f"{{D{cost.debt}}}")
	return " ".join(parts)


def with_article(noun: str) -> str:
	return ("an " if noun[0].upper() in "AEIOU" else "a ") + noun


def type_noun(card_type: str, plural: bool) -> str:
	"""The rules say "a Treasure" and "a Curse", but "an Action card" and "a Victory card"."""
	word = card_type if card_type in ("Treasure", "Curse") else f"{card_type} card"
	return word + "s" if plural else word


def head_noun(spec: SpecInfo, plural: bool) -> str:
	"""The kind of card: "card", "Treasure", "Action or Treasure", "non-Victory card", "Silver or Gold"."""
	if spec.types:
		if len(spec.types) == 1:
			return type_noun(spec.types[0], plural)
		last = type_noun(spec.types[-1], False)
		words = " or ".join(spec.types[:-1]) + f" or {last}"
		return (words + "s" if words.endswith(" card") else words + " cards") if plural else words
	if spec.not_type:
		return f"non-{spec.not_type} " + ("cards" if plural else "card")
	if spec.names:
		return " or ".join(name + "s" if plural else name for name in spec.names)
	if spec.pile:
		return ("cards" if plural else "card") + f" from the {spec.pile} pile"
	return "cards" if plural else "card"


def constraint_words(constraint: CostConstraint) -> str:
	if constraint.relation == "between":
		return f"costing from {{${constraint.low}}} to {{${constraint.high}}}"
	limit = cost_tokens(constraint.limit or Cost())
	return {"upTo": "costing up to", "exactly": "costing exactly", "lessThan": "costing less than"}[constraint.relation] + f" {limit}"


def noun(spec: SpecInfo, plural: bool = False) -> str:
	"""The cards a spec allows, without an article: "Treasure other than Copper", "cards costing up to {$4}"."""
	parts = [head_noun(spec, plural)]
	parts += [constraint_words(constraint) for constraint in spec.costs]
	parts += [f"other than {name}" for name in spec.except_]
	if spec.except_types:
		parts.append("that isn't " + with_article(" or ".join(spec.except_types)))
	parts += spec.where
	return " ".join(parts)


def names_in(spec: SpecInfo) -> list[str]:
	return [*(spec.names or ()), *spec.except_]


def count_of(spec: SpecInfo, low: int, high: int | None) -> str:
	"""How many of them: "a Treasure", "2 cards", "up to 4 cards", "any number of Coppers"."""

	def cards(n: int) -> str:
		return with_article(noun(spec)) if n == 1 else f"{n} {noun(spec, plural=True)}"

	if high is not None and low == high:
		return cards(high)
	if high is None:
		return f"any number of {noun(spec, plural=True)}" if low == 0 else f"at least {low} {noun(spec, plural=True)}"
	if low == 0 and high == 1:
		return cards(1)
	if low == 0:
		return f"up to {cards(high)}"
	return f"{low} to {high} {noun(spec, plural=True)}"


def source_of(zone: ZoneRef | None, view: PlayerView, seat: int, purpose: str) -> str | None:
	"""Where the cards are, for the prompt: "from your hand", "from the trash", "you revealed"; nothing for a zone it needn't name."""
	if zone is None:
		return None
	if zone.kind == "SUPPLY":
		return None if purpose == "GAIN" else "from the Supply"
	if zone.kind == "TRASH":
		return "from the trash"
	if zone.owner is None:
		return None
	mine = zone.owner == seat
	if zone.kind in ("HAND", "DISCARD"):
		return f"from {"your" if mine else view.players[zone.owner].name + "'s"} {zone.name}"
	if zone.kind == "MOMENTARY":
		if zone.name == "revealed":
			return "you revealed" if mine else f"{view.players[zone.owner].name} revealed"
		if zone.name == "looking at" and mine:
			return "you're looking at"
	return None


def cards_prompt(ask: CardsAsk, view: PlayerView, seat: int) -> Worded | None:
	wording = ask.wording
	if wording is None or ask.purpose not in PHRASING:
		return None
	if ask.zone is None and len({(option.zone.kind, option.zone.owner) for option in ask.options}) > 1:
		return None  # from more than one zone (Hermit, Raze): where is said in the server's words
	verb, after = PHRASING[ask.purpose]
	if after:
		after = after.format(by=wording.done_by or "them")
	start = wording.verb or verb
	if ask.optional or wording.min == 0 and wording.max == 1:
		start = f"You may {start.lower()}"
	text = " ".join(part for part in (
		start, count_of(wording.allowed, wording.min, wording.max), source_of(ask.zone, view, seat, ask.purpose),
		GAIN_TO.get(wording.to or "") or after, wording.suffix,
	) if part)
	return text, names_in(wording.allowed)


def yes_no_prompt(ask: YesNoAsk) -> Worded | None:
	if ask.purpose not in PHRASING:
		return None
	verb, after = PHRASING[ask.purpose]
	return " ".join(part for part in (verb, ask.card.name, after) if part) + "?", [ask.card.name]


def option_prompt(ask: OptionAsk) -> Worded | None:
	"""A yes or no that isn't about a card: by the card that asks."""
	if len(ask.keys) != 2 or any(key.kind != "yesNo" for key in ask.keys) or ask.keys[0].card not in YES_NO_QUESTIONS:
		return None
	return YES_NO_QUESTIONS[ask.keys[0].card], []


def amount_prompt(ask: AmountAsk, view: PlayerView, seat: int) -> Worded | None:
	player = view.players[seat]
	match ask.purpose:
		case "spendCoffers":
			return "Spend how many Coffers?", []
		case "payDebt" if view.turn is not None:
			return f"Pay off how much Debt? (you have {player.debt} Debt and {{${view.turn.coins}}})", []
	return None  # a bid is for something the question doesn't say (Mountain Pass's +8 VP): the server's words


def payment_prompt(ask: PaymentAsk, view: PlayerView, cost: Cost | None) -> Worded | None:
	if ask.purpose != "overpay" or ask.subject is None or view.turn is None or cost is None:
		return None
	has = Cost(view.turn.coins, view.turn.potions)
	return f"Overpay for {ask.subject.name}? (it costs {cost_tokens(cost)}; you have {cost_tokens(has)})", [ask.subject.name]


def name_prompt(ask: NameAsk, view: PlayerView) -> Worded | None:
	if ask.why not in NAME_QUESTIONS or ask.card is None:
		return None
	return NAME_QUESTIONS[ask.why].format(card=ask.card, about=view.players[ask.about].name), [ask.card]


def worded(ask: Ask, view: PlayerView, seat: int, cost_of=lambda name: None) -> Worded | None:
	"""The question's words from its data, or None where the server's prompt is all there is."""
	match ask:
		case CardsAsk():
			return cards_prompt(ask, view, seat)
		case YesNoAsk():
			return yes_no_prompt(ask)
		case OptionAsk():
			return option_prompt(ask)
		case AmountAsk():
			return amount_prompt(ask, view, seat)
		case PaymentAsk():
			return payment_prompt(ask, view, cost_of(ask.subject.name) if ask.subject else None)
		case NameAsk():
			return name_prompt(ask, view)
	return None
