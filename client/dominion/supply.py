"""
The Supply's numbers, the same all game, so they can be typed from memory: the basic cards are always
1 to 10 (Copper, Silver, Gold, Estate, Duchy, Province, Curse, then Potion, Platinum and Colony, their
numbers kept for them in a game without them), the kingdom from 11, cheapest first, then the Bane
(Young Witch's), then Ruins, which is seldom wanted, then the Events, then the Projects. A question about the Supply
shows every pile with its number, those that can't be chosen too.
"""

from collections.abc import Collection, Sequence
from dataclasses import dataclass

from .messages import Cost, PileInfo, PlayerView
from .parsing import BadInput, to_int
from .screen import CardBook


BASIC_NUMBERS = {
	"Copper": 1, "Silver": 2, "Gold": 3, "Estate": 4, "Duchy": 5, "Province": 6, "Curse": 7, "Potion": 8, "Platinum": 9, "Colony": 10,
}
FIRST_KINGDOM_NUMBER = 11
RUINS = "Ruins"


@dataclass(frozen=True)
class Slot:
	"""A numbered place in the Supply: a pile (as the view has it now), or an Event or a Project (pile None)."""

	number: int
	name: str
	pile: PileInfo | None = None
	project: bool = False  # a Project, not an Event, when there's no pile

	@property
	def shown_name(self) -> str:
		"""
		What a question shows the slot as: the card on top of its pile, which is the one to be had, for a pile of several
		different cards (Catapult/Rocks, Ruins, Knights) too; the pile's own name when it's empty, and an Event's.
		"""
		return self.pile.top.name if self.pile is not None and self.pile.top is not None else self.name

	@property
	def is_event(self) -> bool:
		return self.pile is None and not self.project

	@property
	def is_project(self) -> bool:
		return self.project

	@property
	def is_basic(self) -> bool:
		return self.number < FIRST_KINGDOM_NUMBER


def supply_numbers(view: PlayerView, book: CardBook, bane: str | None = None) -> dict[str, int]:
	"""
	The number of each Supply pile, Event and Project, by name: worked out once for a game (from its first
	view), since the kingdom's order, by printed cost, can't be told from a pile that's used up.
	"""
	numbers = {pile.name: BASIC_NUMBERS[pile.name] for pile in view.supply if pile.name in BASIC_NUMBERS}
	rest = [pile for pile in view.supply if pile.name not in BASIC_NUMBERS]

	def cost(pile: PileInfo) -> Cost:
		return book.printed_cost(pile.name) or (book.printed_cost(pile.top.name) if pile.top else None) or Cost()

	kingdom = sorted((pile for pile in rest if pile.name not in (bane, RUINS)), key=lambda pile: (*astuple(cost(pile)), pile.name))
	last = [pile for pile in rest if pile.name == bane] + [pile for pile in rest if pile.name == RUINS]
	following = [pile.name for pile in kingdom + last] + list(book.events) + list(book.projects)
	for number, name in enumerate(following, FIRST_KINGDOM_NUMBER):
		numbers[name] = number
	return numbers


def astuple(cost: Cost) -> tuple[int, int, int]:
	return cost.coins, cost.potions, cost.debt


def supply_slots(view: PlayerView, book: CardBook, numbers: dict[str, int]) -> list[Slot]:
	"""Every Supply pile, Event and Project as it is now, in number order. One the numbers don't have (which shouldn't happen) comes last."""
	names = [pile.name for pile in view.supply] + list(book.events) + list(book.projects)
	after = max(numbers.values(), default=FIRST_KINGDOM_NUMBER - 1)
	extra = {name: after + i for i, name in enumerate((name for name in names if name not in numbers), 1)}
	piles = {pile.name: pile for pile in view.supply}
	projects = set(book.projects)
	slots = [Slot(numbers.get(name) or extra[name], name, piles.get(name), name in projects) for name in names]
	return sorted(slots, key=lambda slot: slot.number)


def squashed(name: str) -> str:
	return name.lower().replace(" ", "").replace("'", "")


def pick_slot(word: str, slots: Sequence[Slot], choosable: Collection[int]) -> Slot:
	"""
	The slot word means: its number, its name, or the start of one name. A start that fits several
	is taken if only one of those can be chosen. A slot that can't be chosen now is refused.
	"""
	number = to_int(word)
	if number is not None:
		matches = [slot for slot in slots if slot.number == number]
		if not matches:
			raise BadInput(f"No pile has the number {number}.")
	else:
		key = squashed(word)
		# By the card shown or the pile's own name: "catapult" or "catapult/rocks".
		matches = [slot for slot in slots if key in (squashed(slot.shown_name), squashed(slot.name))] or [
			slot for slot in slots if squashed(slot.shown_name).startswith(key) or squashed(slot.name).startswith(key)
		]
		if len(matches) > 1:
			matches = [slot for slot in matches if slot.number in choosable] or matches
		if not matches:
			raise BadInput(f"Nothing in the Supply matches \"{word}\". Type a number or a name, or 'help'.")
		if len(matches) > 1:
			raise BadInput(f"\"{word}\" could be {" or ".join(slot.shown_name for slot in matches)}.")
	slot = matches[0]
	if slot.number not in choosable:
		if slot.pile is not None and slot.pile.size == 0:
			raise BadInput(f"The {slot.name} pile is empty.")
		raise BadInput(f"You can't choose {slot.shown_name} now.")
	return slot
