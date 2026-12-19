"""
Reading what's typed. Each of these takes what was typed and gives the answer it means, or raises
BadInput with what to type instead. (They began as the retired Kotlin console's rules and messages.)
"""

import re
from collections.abc import Callable, Collection, Sequence

from .messages import CardsAsk, OfferedCard


# Treasures that Enter doesn't play when you're playing Treasures, because playing them has a cost, so whether to is a
# real choice: Spoils is used up (it goes back to its pile), and Cursed Gold gains a Curse. Name one to play it.
KEPT_BY_ENTER = {"Spoils", "Cursed Gold"}

# Treasures that Enter plays before the rest, because they play another Treasure from the hand
# (Crown, which asks which one): played after the others, they'd find none left.
PLAYED_FIRST_BY_ENTER = {"Crown"}


class BadInput(Exception):
	"""What was typed doesn't answer the question: the message is shown and the question asked again."""


def tokens(text: str) -> list[str]:
	"""The words typed, split at spaces and commas."""
	return [word for word in re.split(r"[,\s]+", text) if word]


def to_int(word: str) -> int | None:
	try:
		return int(word)
	except ValueError:
		return None


def pick_index(word: str, names: Sequence[str], labels: Sequence[str] | None = None) -> int:
	"""
	Which of names word means: a number from 1, the full name, or the start of exactly one name.
	If it could be several, labels tell them apart in the reply ("Estate (your hand)").
	"""
	number = to_int(word)
	if number is not None:
		if 1 <= number <= len(names):
			return number - 1
		raise BadInput(f"Pick a number from 1 to {len(names)}.")
	key = word.lower()
	squashed = [name.lower().replace(" ", "") for name in names]  # so "throne" and "throneroom" both work
	# A full name wins over the start of a longer one, unless two options have it (one per zone).
	matches = [i for i, name in enumerate(squashed) if name == key]
	if not matches:
		matches = [i for i, name in enumerate(squashed) if name.startswith(key)]
	if len(matches) == 1:
		return matches[0]
	if not matches:
		raise BadInput(f"Nothing here matches \"{word}\". Type a number or a card name, or 'help'.")
	raise BadInput(f"\"{word}\" could be {" or ".join((labels or names)[i] for i in matches)}.")


def count_hint(ask: CardsAsk) -> str:
	low, high = ask.min, ask.max
	count = f"Choose exactly {low}." if low == high else f"Choose between {low} and {high}."
	return f"{count} Or Enter for none." if ask.optional else count


def kept_by_enter(names: Collection[str], plays: Collection[str] | None) -> list[str]:
	"""
	Which of these Treasures' names Enter leaves in hand: those not in plays (the player's own list, from dominion.toml),
	or, with no list, the ones in KEPT_BY_ENTER.
	"""
	return [name for name in names if (name not in plays if plays is not None else name in KEPT_BY_ENTER)]


def treasure_hint(ask: CardsAsk, plays: Collection[str] | None = None) -> str:
	"""What Enter does when playing Treasures, given the Treasures on offer."""
	names = sorted({option.name for option in ask.options})
	kept = kept_by_enter(names, plays)
	if not kept:
		return "(Enter = all, pick some, or 'done' or 0 to stop)"
	if len(kept) == len(names):
		return f"(pick {" and ".join(kept)} to play it, or Enter to keep it)" if len(kept) == 1 else f"(pick {" and ".join(kept)}, or Enter to keep them)"
	return f"(Enter = all but {" and ".join(kept)}, pick some, or 'done' or 0 to stop)"


def range_hint(ask: CardsAsk, play_all_by_default: bool, plays: Collection[str] | None = None) -> str:
	low, high, optional = ask.min, ask.max, ask.optional
	if play_all_by_default:
		return treasure_hint(ask, plays)
	if low == 0 and high == 1:
		return "(pick one, or Enter for none)"
	if low == 0 and high >= len(ask.options):
		return "(pick any number, or Enter for none)"
	if low == 0:
		return f"(pick up to {high}, or Enter for none)"
	if optional and low == high:
		return f"(pick {low}, or Enter for none)"
	if optional:
		return f"(pick {low} to {high}, or Enter for none)"
	if low == high:
		return f"(pick {low})"
	return f"(pick {low} to {high})"


def rule_problem(ask: CardsAsk, chosen: list[OfferedCard]) -> str | None:
	"""
	Why the chosen cards break the question's rule, in words for the player, or None if they keep
	it. A rule this client doesn't know is left for the server to check.
	"""
	if ask.rule == "differentNames":
		seen = set()
		for option in chosen:
			if option.name in seen:
				return f"{option.name} is chosen twice, but the cards must have different names."
			seen.add(option.name)
	return None


def forced_answer(ask: CardsAsk, groups: list[list[OfferedCard]]) -> list[OfferedCard] | None:
	"""The answer when there's no real choice: every option is required, or they're all the same card."""
	if ask.optional:
		return None  # declining is a real choice
	if ask.min == len(ask.options):
		return list(ask.options)
	if len(groups) == 1 and ask.min == ask.max:
		return list(ask.options[: ask.min])
	return None


def parse_cards(
	text: str, groups: list[list[OfferedCard]], ask: CardsAsk, play_all_by_default: bool, labels: list[str] | None = None,
	plays: Collection[str] | None = None, pick: Callable[[str], int] | None = None,
) -> list[OfferedCard]:
	"""
	The options chosen: each word, a number or a name, takes one more copy of the card it names. pick, if given, says which
	of the groups a word means (the Supply's numbers aren't the groups' places); otherwise it's pick_index's.
	"""
	words = tokens(text)
	if not words:
		if play_all_by_default:
			kept = kept_by_enter({option.name for option in ask.options}, plays)
			played = [option for option in ask.options if option.name not in kept]  # may be none: that stops
			return sorted(played, key=lambda option: option.name not in PLAYED_FIRST_BY_ENTER)  # stable: the rest keep their order
		if ask.min == 0 or ask.optional:
			return []
		raise BadInput(count_hint(ask))
	# Playing Treasures asks again after each answer, so Enter can't mean "stop": it means "all".
	# "done", or 0, stops.
	if play_all_by_default and len(words) == 1 and words[0].lower() in ("done", "0"):
		return []
	if len(words) == 1 and words[0].lower() == "all":
		if len(ask.options) > ask.max or rule_problem(ask, list(ask.options)):
			raise BadInput(f"You can't choose them all. {count_hint(ask)}")
		return list(ask.options)
	names = [copies[0].name for copies in groups]
	taken = [0] * len(groups)
	chosen = []
	for word in words:
		index = pick(word) if pick else pick_index(word, names, labels)
		copies = groups[index]
		if taken[index] == len(copies):
			raise BadInput(f"Only {len(copies)} {copies[0].name} to choose.")
		chosen.append(copies[taken[index]])
		taken[index] += 1
	if not ask.min <= len(chosen) <= ask.max:
		raise BadInput(count_hint(ask))
	if problem := rule_problem(ask, chosen):
		raise BadInput(problem)
	return chosen


def parse_yes_no(text: str, default: bool | None) -> bool:
	answer = text.lower()
	if answer in ("y", "yes"):
		return True
	if answer in ("n", "no"):
		return False
	if answer == "" and default is not None:
		return default
	raise BadInput("Type y or n.")


def written_payment(coins: int, potions: int) -> str:
	"""An amount of $ and Potions as it's written, in tokens: "{$2}", "{$1}{P}", "{$0}{P}"."""
	return f"{{${coins}}}{"{P}" * potions}"


def parse_amount(text: str, least: int, most: int, can_pass: bool) -> int | None:
	"""The number typed, or None for "pass" where passing is allowed; Enter is the least, or passing."""
	if text == "":
		return None if can_pass else least
	if can_pass and text.lower() == "pass":
		return None
	number = to_int(text)
	if number is None or not least <= number <= most:
		raise BadInput(f"Type a number from {least} to {most}{", or pass" if can_pass else ""}.")
	return number


def parse_payment(text: str, coins: int, potions: int) -> tuple[int, int]:
	"""
	The amount of $ and Potions typed, as it's written ("2", "$2", "1P", "P" for a Potion alone),
	as ($, Potions), up to coins and potions; Enter is none.
	"""
	if text == "":
		return 0, 0
	match = re.fullmatch(r"\$?(\d*)(P*)", text.upper().replace(" ", ""))
	if match is not None and match.group(0) != "" and match.group(0) != "$":
		paid = int(match.group(1) or 0), len(match.group(2))
		if paid[0] <= coins and paid[1] <= potions:
			return paid
	raise BadInput(f"Type an amount from {{$0}} to {written_payment(coins, potions)}.")


def parse_numbers(text: str, count: int, example: str) -> list[int]:
	"""The numbers typed, from 1 to count, as indexes from 0."""
	picked = []
	for word in tokens(text):
		number = to_int(word)
		if number is None:
			raise BadInput(f"Use the numbers, e.g. \"{example}\".")
		if not 1 <= number <= count:
			raise BadInput(f"Pick numbers from 1 to {count}.")
		picked.append(number - 1)
	return picked


def parse_options(text: str, labels: Sequence[str], count: int) -> list[int]:
	"""Exactly count different options, by number."""
	example = " ".join(str(i) for i in range(1, count + 1))
	picked = parse_numbers(text, len(labels), example)
	if len(set(picked)) != len(picked):
		raise BadInput("The choices must be different.")
	if len(picked) != count:
		raise BadInput(f"Choose exactly {count}.")
	return picked


def parse_order(text: str, count: int) -> list[int]:
	"""An order for count cards, top first: the numbers listed, then any left out, as they were."""
	picked = parse_numbers(text, count, "2 1")
	if len(set(picked)) != len(picked):
		raise BadInput("Each card can only go in one place.")
	return picked + [i for i in range(count) if i not in picked]


def squash(name: str) -> str:
	return "".join(c for c in name.lower() if c.isalpha())


def parse_name(text: str, suggestions: Sequence[str], known: Sequence[str]) -> str:
	"""
	A card's name: the full name, or the start of one (case and spaces don't matter). A start that
	fits several cards is taken if it fits only one suggested one. The server knows every card
	there is and this client only the game's, so a name that fits none here is sent as typed.
	"""
	key = squash(text)
	if not key:
		raise BadInput("Type a card's name.")
	for name in known:
		if squash(name) == key:
			return name
	suggested = [name for name in suggestions if squash(name).startswith(key)]
	if len(suggested) == 1:
		return suggested[0]
	matches = [name for name in known if squash(name).startswith(key)]
	if len(matches) == 1:
		return matches[0]
	if matches:
		raise BadInput(f"\"{text}\" could be {" or ".join(matches)}.")
	return text
