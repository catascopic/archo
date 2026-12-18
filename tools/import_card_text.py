"""
Fills in each card's `text` in client/dominion_client/encyclopedia.json from the Dominion Strategy Wiki's list of cards
(resources/cards.html, a saved copy of the page), once. The file's own text is the one to edit from
then on: this leaves a card that has text alone, unless --force says to replace it.

	python tools/import_card_text.py                  fills in the cards with no text
	python tools/import_card_text.py --force          replaces every card's text
	python tools/import_card_text.py --file F --html H

The text of a card is a list of paragraphs, one for each side of its dividing line (<hr>), with a line
break (<br>, or a <p>) inside one as "\\n". Bold and italics are dropped. The icons become tokens, as in
the text the server sends: {$2} for $ (from the icon's alt text, "$2"), {P} for a Potion, {D8} for
Debt, and {VP} for a Victory point. Run from the Kotlin project's folder (dominion/).
"""

import argparse
import html
import json
import re
import sys
from html.parser import HTMLParser
from pathlib import Path

PROJECT = Path(__file__).resolve().parent.parent
DEFAULT_FILE = PROJECT / "client" / "dominion_client" / "encyclopedia.json"
DEFAULT_HTML = PROJECT.parent / "resources" / "cards.html"

LINE_BREAK = "\x00"  # stands for a <br> or a <p> until the spaces are tidied
DIVIDER = "\x01"  # stands for the dividing line

# A card the wiki's list has under another name: Intrigue's 2nd edition renamed Harem as Farm, and the list
# has the row's name as both, run together.
ALIASES = {"Farm": "HaremFarm"}


class TextParser(HTMLParser):
	"""One text cell's HTML, as paragraphs."""

	def __init__(self):
		super().__init__(convert_charrefs=True)
		self.current: list[str] = []
		self.spans: list[bool] = []  # for each <span> open: whether it's hidden (the icon's text, shown to a screen reader only)
		self.unknown_icons: set[str] = set()

	@property
	def hidden(self) -> bool:
		return any(self.spans)

	def handle_starttag(self, tag, attrs):
		attributes = dict(attrs)
		match tag:
			case "hr":
				self.current.append(DIVIDER)
			case "p" | "br":
				self.current.append(LINE_BREAK)
			case "span":
				self.spans.append("font-size: 0" in (attributes.get("style") or ""))
			case "img":
				if not self.hidden:
					self.current.append(self.token(attributes.get("alt") or ""))

	def handle_endtag(self, tag):
		if tag == "p":
			self.current.append(LINE_BREAK)
		elif tag == "span" and self.spans:
			self.spans.pop()

	def handle_data(self, data):
		if not self.hidden:
			self.current.append(data)

	def token(self, alt: str) -> str:
		"""An icon as a token, from its alt text: "$2" as {$2}, "VP" as {VP}, "P" as {P}, "8D" as {D8}."""
		if alt in ("VP", "P", "$"):
			return "{" + alt + "}"
		if alt == "D":  # the Debt token, with no number of its own: {D}
			return "{D}"
		if match := re.fullmatch(r"\$(\d+)", alt):
			return "{$" + match.group(1) + "}"
		if match := re.fullmatch(r"(\d+)D", alt):
			return "{D" + match.group(1) + "}"
		self.unknown_icons.add(alt)
		return "{" + alt + "}"


def paragraphs_of(cell: str) -> tuple[list[str], set[str]]:
	"""A text cell's HTML as its paragraphs, and the icons that had no token."""
	parser = TextParser()
	parser.feed(cell)
	parser.close()
	result = []
	for part in "".join(parser.current).split(DIVIDER):
		# A minus sign is an en dash or a minus before a number or an amount ("\u2013{$1}", "\u20131 Card"): -
		part = part.replace("\u200a", "").replace("\u2212", "-").replace("\u2019", "'")
		part = re.sub("\u2013(?=\\{|\\d)", "-", part)
		part = re.sub(r"[ \t\r\n\xa0\u2009]+", " ", part)
		lines = [line.strip() for line in part.split(LINE_BREAK)]
		text = "\n".join(line for line in lines if line)
		if text:
			result.append(text)
	return result, parser.unknown_icons


def wiki_texts(html_file: Path) -> tuple[dict[str, list[str]], dict[str, set[str]]]:
	"""
	Each card's paragraphs in the saved wiki page, by name (the page's rows have five cells: name, set,
	types, cost, text), and the icons in each card's text that have no token.
	"""
	page = html_file.read_text(encoding="utf-8")
	texts, unknown = {}, {}
	for row in re.findall(r"<tr>(.*?)</tr>", page, re.S):
		cells = re.findall(r"<td[^>]*>(.*?)</td>", row, re.S)
		if len(cells) != 5:
			continue
		name = html.unescape(re.sub(r"<[^>]+>", "", cells[0])).strip().replace("’", "'")
		paragraphs, icons = paragraphs_of(cells[4])
		texts[name] = paragraphs
		unknown[name] = icons
	return texts, unknown


def written(value, indent: str = "", one_line: bool = False) -> str:
	"""The file's text: JSON indented by two spaces, with "cost" and "types" on one line (as `dominion encyclopedia` writes it)."""
	if isinstance(value, (dict, list)) and not value:
		return "{}" if isinstance(value, dict) else "[]"
	if isinstance(value, dict):
		if one_line:
			return "{ " + ", ".join(f"{json.dumps(k)}: {written(v, '', True)}" for k, v in value.items()) + " }"
		items = [f"{indent}  {json.dumps(k)}: {written(v, indent + '  ', k in ('cost', 'types'))}" for k, v in value.items()]
		return "{\n" + ",\n".join(items) + "\n" + indent + "}"
	if isinstance(value, list):
		if one_line:
			return "[" + ", ".join(written(v, '', True) for v in value) + "]"
		return "[\n" + ",\n".join(f"{indent}  {written(v, indent + '  ')}" for v in value) + "\n" + indent + "]"
	return json.dumps(value, ensure_ascii=False)


def arrays_of(sets: list[dict]):
	"""The lists of entries in an encyclopedia: each set's cards, events and landmarks, and those in its `removed`."""
	for section in sets:
		for value in section.values():
			if isinstance(value, list):
				yield value
			elif isinstance(value, dict):
				yield from arrays_of([value])


def main() -> int:
	parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
	parser.add_argument("--file", type=Path, default=DEFAULT_FILE, help="the encyclopedia (default: client/dominion_client/encyclopedia.json)")
	parser.add_argument("--html", type=Path, default=DEFAULT_HTML, help="the saved wiki page (default: resources/cards.html)")
	parser.add_argument("--force", action="store_true", help="replace the text of cards that have some")
	args = parser.parse_args()

	encyclopedia = json.loads(args.file.read_text(encoding="utf-8"))
	texts, unknown = wiki_texts(args.html)
	filled, missing, icons = 0, [], set()
	for entries in arrays_of(encyclopedia):
		for entry in entries:
			if entry["text"] and not args.force:
				continue
			source = ALIASES.get(entry["name"], entry["name"])
			found = texts.get(source)
			if found:
				entry["text"] = found
				icons |= unknown[source]
				filled += 1
			else:
				missing.append(entry["name"])
	args.file.write_text(written(encyclopedia) + "\n", encoding="utf-8", newline="\n")
	print(f"Filled in the text of {filled} entries.")
	if missing:
		print(f"Not in the wiki's list, so with no text: {', '.join(missing)}")
	if icons:
		print(f"Icons with no token (written as {{alt}}): {', '.join(sorted(icons))}")
	return 0


if __name__ == "__main__":
	sys.exit(main())
