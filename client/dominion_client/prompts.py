"""
The question's words, made here from what the server says the question is, rather than read from the
server's English prompt: which cards, how many, what for, and where, or which of the engine's own questions
it is (its step: the Action phase's, a reaction's). What a card says in its own words (a prompt of its own, a
suffix, a condition) comes as a phrase: a key into its encyclopedia entry's "words", with what fills them in.
The server's prompt stays as the fallback, for a question this client can't word.

Each wording gives its text, with amounts in tokens as everything is ("{$4}"), and the names of the cards
in it, for painting. The Kotlin it follows is `choicePrompt` and `phrasing` in CardSpec.kt.
"""

import re

from .encyclopedia import Encyclopedia
from .messages import (
	AmountAsk, Ask, BuyAsk, CardsAsk, CostConstraint, Cost, NameAsk, OptionAsk, OptionKey, OptionsAsk, OrderAsk, PaymentAsk, PhraseRef,
	PlayerView, ReactingTo, SpecInfo, YesNoAsk, ZoneRef,
)

type Worded = tuple[str, list[str]]

# A placeholder in a card's words, for what the card gives. There are three, the same for every card: the number ({n}
# is the number, {$n} the number as $ (the token {$3}), {n:card} the number with a noun, plural unless it's 1), the
# card ({card}: its name) and the player ({player}: their name, or "you" for the player asked; {player:possessive}:
# "Bob's" or "your"). One at the start says "You", not "you". As fillWords in CardWords.kt.
PLACEHOLDER = re.compile(r"\{(\$?)([a-z]\w*)(?::(\w+))?}")


class You:
	"""The player a placeholder's player is when it's the player asked: "you"."""


YOU = You()


def fill_words(template: str, n: int | None = None, card: str | None = None, player: str | You | None = None) -> str:
	"""
	template with its placeholders filled: "+{$n}" with n 3 is "+{$3}". player is a name, or YOU for the player asked.
	A placeholder with nothing to fill it, or that isn't one of the three, is a KeyError.
	"""
	def fill(match: re.Match) -> str:
		dollar, name, modifier = match.groups()
		if name == "n" and n is not None:
			if dollar:
				words = f"{{${n}}}"
			elif modifier:
				words = f"{n} {modifier if n == 1 else modifier + 's'}"
			else:
				words = str(n)
		elif name == "card" and card is not None:
			words = card
		elif name == "player" and player is not None:
			if modifier == "possessive":
				words = "your" if player is YOU else f"{player}'s"
			else:
				words = "you" if player is YOU else player
		else:
			raise KeyError(name)
		return words[:1].upper() + words[1:] if match.start() == 0 else words
	return PLACEHOLDER.sub(fill, template)


def phrase_words(phrase: PhraseRef | None, book: Encyclopedia | None, view: PlayerView, seat: int) -> str | None:
	"""A card's own words, as its encyclopedia entry has them, filled in for the player asked; None without them."""
	if phrase is None or book is None:
		return None
	template = book.words(phrase.of, phrase.key)
	if template is None:
		return None
	try:
		player = None if phrase.player is None else YOU if phrase.player == seat else view.players[phrase.player].name
		return fill_words(template, phrase.n, phrase.card, player)
	except (KeyError, IndexError):
		return None  # something the server didn't send


def word_key(key: OptionKey) -> str:
	"""The key of a card's choice in its encyclopedia entry's options: "COINS", or "First.COPPER" for a kind of choice not called Choice."""
	return key.name if key.group == "Choice" else f"{key.group}.{key.name}"


def option_labels(ask: OptionAsk | OptionsAsk, book: Encyclopedia) -> tuple[str, ...]:
	"""
	The options' words: a card's own choice as its card's entry in the encyclopedia words it, with the question's number
	filled in; anything else (or a choice the encyclopedia has no words for) as the server words it.
	"""
	n = ask.n if isinstance(ask, OptionAsk) else None

	def label(server: str, key: OptionKey | None) -> str:
		if key is None or key.kind != "choice" or key.card is None or key.name is None:
			return server
		template = book.option(key.card, word_key(key))
		if template is None:
			return server
		try:
			return fill_words(template, n)
		except KeyError:
			return server  # a number the server didn't send
	keys = ask.keys if len(ask.keys) == len(ask.options) else (None,) * len(ask.options)
	return tuple(label(server, key) for server, key in zip(ask.options, keys))

# What a purpose says, and what follows the cards ("onto your deck"); see phrasing() in CardSpec.kt.
PHRASING: dict[str, tuple[str, str | None]] = {
	"PLAY": ("Play", None),
	"GAIN": ("Gain", None),
	"GAIN_COPY": ("Choose", "to gain a copy of"),
	"BUY": ("Buy", None),
	"TRASH": ("Trash", None),
	"TRASH_FOR_OPPONENT": ("Choose", "for {by} to trash"),
	"DISCARD": ("Discard", None),
	"DISCARD_FOR_OPPONENT": ("Choose", "for {by} to discard"),
	"TOP_DECK": ("Put", "onto your deck"),
	"REVEAL": ("Reveal", None),
	"PASS": ("Pass", None),
	"GIVE": ("Choose", "for {by} to gain"),
	"SET_ASIDE": ("Set aside", None),
	"REMOVE_FROM_DECK": ("Set aside", None),
	"INHERIT": ("Set aside", "with your Estate token"),
	"RETURN_TO_SUPPLY": ("Return", "to the Supply"),
	"TAKE_INTO_HAND": ("Take", "into your hand"),
	"LEAVE_IN_DISCARD": ("Leave", "in your discard pile"),
	"REACT": ("Reveal", None),
	"EXCHANGE": ("Exchange", "for a Changeling"),  # a yes or no only (Changeling's)
}

# Where a gain goes, when it isn't the discard pile.
GAIN_TO = {"hand": "to your hand", "deck": "onto your deck", "deckBottom": "to the bottom of your deck"}

# Putting cards in order, by what for.
ORDER_QUESTIONS = {"topDeck": "Put them onto your deck in any order", "putBack": "Put them back onto your deck in any order"}

# A small count as a word: "Choose two".
COUNT_WORDS = ("none", "one", "two", "three", "four", "five", "six")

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


def noun(spec: SpecInfo, plural: bool = False, where: list[str] | None = None) -> str:
	"""
	The cards a spec allows, without an article: "Treasure other than Copper", "cards costing up to {$4}". where are
	its conditions in the cards' own words, worded already (see spec_where), which come last.
	"""
	parts = [head_noun(spec, plural)]
	parts += [constraint_words(constraint) for constraint in spec.costs]
	parts += [f"other than {name}" for name in spec.except_]
	if spec.except_types:
		parts.append("that isn't " + with_article(" or ".join(spec.except_types)))
	if spec.no_copy_in_play:
		parts.append("that you don't have a copy of in play")
	parts += where or []
	return " ".join(parts)


def spec_where(spec: SpecInfo, book: Encyclopedia | None, view: PlayerView, seat: int) -> list[str] | None:
	"""A spec's conditions in the cards' own words, or None if any can't be worded here."""
	words = [phrase_words(phrase, book, view, seat) for phrase in spec.where]
	return None if None in words else words  # type: ignore[return-value]


def names_in(spec: SpecInfo) -> list[str]:
	return [*(spec.names or ()), *spec.except_]


def count_of(spec: SpecInfo, low: int, high: int | None, where: list[str] | None = None, rule: str | None = None) -> str:
	"""
	How many of them: "a Treasure", "2 cards", "up to 4 cards", "any number of Coppers". Cards that must have different
	names (rule "differentNames") are "differently named".
	"""
	plural = ("differently named " if rule == "differentNames" else "") + noun(spec, plural=True, where=where)

	def cards(n: int) -> str:
		return with_article(noun(spec, where=where)) if n == 1 else f"{n} {plural}"

	if high is not None and low == high:
		return cards(high)
	if high is None:
		return f"any number of {plural}" if low == 0 else f"at least {low} {plural}"
	if low == 0 and high == 1:
		return cards(1)
	if low == 0:
		return f"up to {cards(high)}"
	return f"{low} to {high} {plural}"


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
	if zone.kind == "PLAY" and mine:
		return "you have in play"
	if zone.kind == "MOMENTARY":
		if zone.name == "revealed":
			return "you revealed" if mine else f"{view.players[zone.owner].name} revealed"
		if zone.name == "looking at" and mine:
			return "you're looking at"
	return None


def buy_prompt(view: PlayerView) -> Worded | None:
	"""The Buy phase's question, with the $ the player has."""
	if view.turn is None:
		return None
	return f"Buy a card (you have {cost_tokens(Cost(view.turn.coins, view.turn.potions))})", []


def react_prompt(reacting_to: ReactingTo, must_choose: bool, view: PlayerView, seat: int) -> Worded:
	"""A response window's question: what happened, then whether to use an ability, or which resolves next."""
	who = "You" if reacting_to.player == seat else view.players[reacting_to.player].name
	cards = ", ".join(reacting_to.cards)
	next_one = "Choose which ability resolves next" if must_choose else "Use an ability?"
	match reacting_to.kind:
		case "attackPlayed":
			return f"{who} played {cards}. Reveal a Reaction?", list(reacting_to.cards)
		case "cardPlayed":
			happened = f"{who} played {cards}"
		case "cardBought":
			happened = f"{who} bought {cards}"
		case "cardGained":
			happened = f"{who} gained {cards}"
		case "cardTrashed":
			happened = f"{who} trashed {cards}"
		case "cardDiscarded":
			happened = f"{who} discarded {cards}"
		case "turnStarting":
			happened = "Start of your turn"
		case "buyPhaseStarting":
			happened = "Start of your Buy phase"
		case "buyPhaseEnded":
			happened = "End of your Buy phase"
		case "cleanUpStarting":
			happened, next_one = "Start of your Clean-up", "Choose which ability resolves next"
		case _:  # "turnEnding", "turnEnded", or one this client doesn't know
			happened, next_one = "End of your turn", "Choose which ability resolves next"
	return f"{happened}. {next_one}", list(reacting_to.cards)


def step_prompt(ask: CardsAsk, view: PlayerView, seat: int) -> Worded | None:
	"""The engine's own card questions, by their step."""
	match ask.step:
		case "actionPhase":
			return "Play an Action card", []
		case "treasures":
			return "Play Treasures", []
		case "buy":
			return buy_prompt(view)
		case "playFirst":
			return "Play which card first?", []
		case "discardOrPutBack" if ask.zone is not None and ask.zone.owner is not None:
			whose = "your" if ask.purpose == "DISCARD" else view.players[ask.zone.owner].name + "'s"
			return f"Discard {whose} revealed card? (Enter puts it back)", []
		case "react" if ask.reacting_to is not None:
			return react_prompt(ask.reacting_to, ask.min > 0, view, seat)
	return None


def several_zones(ask: CardsAsk, seat: int) -> str | None:
	"""
	Where the options are when they're in several of the player's own zones: "from your discard pile or your hand"
	(Hermit), in the order the options are; None if they aren't all the player's.
	"""
	zones = list(dict.fromkeys(option.zone for option in ask.options if option.zone is not None))
	if not zones or any(zone.owner != seat for zone in zones):
		return None
	return "from " + " or ".join("your cards in play" if zone.kind == "PLAY" else f"your {zone.name}" for zone in zones)


def cards_prompt(ask: CardsAsk, view: PlayerView, seat: int, book: Encyclopedia | None = None) -> Worded | None:
	if ask.step is not None:
		return step_prompt(ask, view, seat)
	if ask.words is not None:
		return own_words(ask.words, book, view, seat)
	wording = ask.wording
	if wording is not None and wording.down_to is not None:
		return f"Discard down to {wording.down_to} cards in hand", []
	if wording is None or ask.purpose not in PHRASING:
		return None
	if ask.zone is None and len({(option.zone.kind, option.zone.owner) for option in ask.options}) > 1:
		source = several_zones(ask, seat)
		if source is None:
			return None
	else:
		source = source_of(ask.zone, view, seat, ask.purpose)
	where = spec_where(wording.allowed, book, view, seat)
	suffix = phrase_words(wording.suffix, book, view, seat)
	if where is None or wording.suffix is not None and suffix is None:
		return None  # a card's own words this client hasn't got
	verb, after = PHRASING[ask.purpose]
	if after:
		after = after.format(by=wording.done_by or "them")
	start = verb
	if ask.optional or wording.min == 0 and wording.max == 1:
		start = f"You may {start.lower()}"
	text = " ".join(part for part in (
		start, count_of(wording.allowed, wording.min, wording.max, where, ask.rule), source,
		GAIN_TO.get(wording.to or "") or after, suffix,
	) if part)
	return text, names_in(wording.allowed)


def yes_no_prompt(ask: YesNoAsk, view: PlayerView, seat: int, book: Encyclopedia | None = None) -> Worded | None:
	if ask.purpose not in PHRASING:
		return None
	suffix = phrase_words(ask.suffix, book, view, seat)
	if ask.suffix is not None and suffix is None:
		return None
	verb, after = PHRASING[ask.purpose]
	return " ".join(part for part in (verb, ask.card.name, after, suffix) if part) + "?", [ask.card.name]


def own_words(phrase: PhraseRef | None, book: Encyclopedia | None, view: PlayerView, seat: int) -> Worded | None:
	"""A question in the card's own words, with the cards it names."""
	words = phrase_words(phrase, book, view, seat)
	return None if words is None or phrase is None else (words, [phrase.of, *([phrase.card] if phrase.card else [])])


def option_prompt(ask: OptionAsk, view: PlayerView, seat: int, book: Encyclopedia | None = None) -> Worded | None:
	"""A response window's, the engine's own yes or no, the card's own words, or the plain "Choose one"."""
	if ask.step == "react" and ask.reacting_to is not None:
		return react_prompt(ask.reacting_to, all(key.kind != "none" for key in ask.keys), view, seat)
	if ask.step == "putDeckIntoDiscardPile":
		return "Put your deck into your discard pile?", []
	if ask.own_prompt:
		return own_words(ask.words, book, view, seat)
	return "Choose one", []


def options_prompt(ask: OptionsAsk, view: PlayerView, seat: int, book: Encyclopedia | None = None) -> Worded | None:
	"""The plain "Choose two", unless the card has its own words."""
	if ask.own_prompt:
		return own_words(ask.words, book, view, seat)
	return "Choose " + (COUNT_WORDS[ask.count] if ask.count < len(COUNT_WORDS) else str(ask.count)), []


def amount_prompt(ask: AmountAsk, view: PlayerView, seat: int) -> Worded | None:
	player = view.players[seat]
	match ask.purpose:
		case "spendCoffers":
			return "Spend how many Coffers?", []
		case "payDebt" if view.turn is not None:
			return f"Pay off how much Debt? (you have {player.debt} Debt and {{${view.turn.coins}}})", []
		case "deckPlace" if ask.subject is not None:
			name = ask.subject.name
			return f"Put {name} under how many cards of your deck? (0 is on top, {ask.most} is the bottom)", [name]
		case "bid" if ask.card is not None:
			if ask.high_bid is None or ask.high_bidder is None:
				high = "no one has bid yet"
			else:
				by = "you" if ask.high_bidder == seat else view.players[ask.high_bidder].name
				high = f"the high bid is {ask.high_bid} Debt, by {by}"
			return f"Bid Debt for {ask.card}? ({high})", [ask.card]
	return None


def payment_prompt(ask: PaymentAsk, view: PlayerView, cost: Cost | None) -> Worded | None:
	if ask.purpose != "overpay" or ask.subject is None or view.turn is None or cost is None:
		return None
	has = Cost(view.turn.coins, view.turn.potions)
	return f"Overpay for {ask.subject.name}? (it costs {cost_tokens(cost)}; you have {cost_tokens(has)})", [ask.subject.name]


def name_prompt(ask: NameAsk, view: PlayerView) -> Worded | None:
	if ask.why not in NAME_QUESTIONS or ask.card is None:
		return None
	return NAME_QUESTIONS[ask.why].format(card=ask.card, about=view.players[ask.about].name), [ask.card]


def worded(ask: Ask, view: PlayerView, seat: int, cost_of=lambda name: None, book: Encyclopedia | None = None) -> Worded | None:
	"""
	The question's words from its data, with the cards' own words from book, or None where the server's prompt is
	all there is.
	"""
	match ask:
		case CardsAsk():
			return cards_prompt(ask, view, seat, book)
		case YesNoAsk():
			return yes_no_prompt(ask, view, seat, book)
		case OptionAsk():
			return option_prompt(ask, view, seat, book)
		case OptionsAsk():
			return options_prompt(ask, view, seat, book)
		case OrderAsk():
			return (ORDER_QUESTIONS[ask.purpose], []) if ask.purpose in ORDER_QUESTIONS else None
		case BuyAsk():
			return buy_prompt(view)
		case AmountAsk():
			return amount_prompt(ask, view, seat)
		case PaymentAsk():
			return payment_prompt(ask, view, cost_of(ask.subject.name) if ask.subject else None)
		case NameAsk():
			return name_prompt(ask, view)
	return None
