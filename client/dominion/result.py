"""
The end of the game, worded here from the data the server sends (messages.GameOver): how long it took,
a boxed announcement of who won, the scores in two columns, then for each player where their VP came
from and their deck. The server sends no text for it (protocol 28); the Kotlin project's `resultLines`
does the same for its demo and its log files, and this keeps what that does.
"""

from collections.abc import Sequence

from .messages import GameOver, ScoreSource
from .screen import Screen


def result_lines(over: GameOver, players: Sequence[str], you: int, screen: Screen) -> list[str]:
	"""The lines to show for the end of the game, to the player in seat you: "You win!" for them, a name for anyone else."""
	if over.ended_by is not None:
		# Ended before its end: who was ahead then isn't a winner, so there's no box.
		who = "You" if over.ended_by == you else players[over.ended_by]
		lines = [f"{who} ended the game after {over.turns} turns.", ""]
	else:
		lines = [f"Game over after {over.turns} turns.", "", *boxed(announcement(over.winners, players, you)), ""]

	name_width = max(len(name) for name in players)
	score_width = max(len(str(result.score)) for result in over.results)
	for seat, result in enumerate(over.results):
		lines.append(f"  {players[seat].ljust(name_width)}  {" " * (score_width - len(str(result.score)))}{screen.vp(result.score)}")

	for seat, result in enumerate(over.results):
		owner = "Your" if seat == you else f"{players[seat]}'s"
		lines += ["", f"{owner} score:", *source_lines(result.sources, result.score, screen)]
		lines += ["", f"{owner} deck ({len(result.deck)} cards):", f"  {screen.grouped(list(result.deck))}"]
	return lines


def announcement(winners: Sequence[int], players: Sequence[str], you: int) -> str:
	"""Who won: "You win!", "Ann wins!", or "It's a tie: You, Ann"."""
	if len(winners) == 1:
		return "You win!" if winners[0] == you else f"{players[winners[0]]} wins!"
	return "It's a tie: " + ", ".join("You" if seat == you else players[seat] for seat in winners)


def boxed(text: str) -> list[str]:
	"""text centered in a box of ASCII characters, with a little room each side."""
	inner = len(text) + 6
	edge = "+" + "-" * inner + "+"
	return [edge, "|" + text.rjust((inner + len(text)) // 2).ljust(inner) + "|", edge]


def source_lines(sources: Sequence[ScoreSource], score: int, screen: Screen) -> list[str]:
	"""
	A player's VP by source, one line each, the biggest first, lined up in columns
	("  5x Province (6 VP) = 30", or "(6🛡️)" with emoji symbols), then a TOTAL line, which is score. Names are painted as their kind is.
	"""
	ordered = sorted(sources, key=lambda source: (-source.total, source.name))
	name_width = max((len(source.name) for source in ordered), default=0)
	count_width = max((len(str(source.count)) for source in ordered), default=0)
	each_width = max((len(str(source.each)) for source in ordered), default=0)
	total_width = max([len(str(score)), *(len(str(source.total)) for source in ordered)])
	lines = []
	label_width = 5  # "TOTAL", with no rows
	for source in ordered:
		padded = source.name.ljust(name_width)
		name = {"card": screen.paint(source.name, padded), "landmark": screen.paint_landmark(padded), "state": screen.paint_state(padded)}.get(source.kind, padded)
		label = f"{str(source.count).rjust(count_width)}x {name} ({" " * (each_width - len(str(source.each)))}{screen.vp(source.each)})"
		# "=" lines up with the rows above, by what each shows (the VP as a symbol or a word, the name in color or not).
		label_width = screen.shown_width(label)
		lines.append(f"  {label} = {str(source.total).rjust(total_width)}")
	lines.append(f"  {"TOTAL".ljust(label_width)} = {str(score).rjust(total_width)}")
	return lines
