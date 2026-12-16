"""
Fills in each card's `text` in data/encyclopedia.json from the Dominion Strategy Wiki's list of cards
(resources/cards.html, a saved copy of the page), once. The file's own text is the one to edit from
then on: this leaves a card that has text alone, unless --force says to replace it.

	python tools/import_card_text.py                  fills in the cards with no text
	python tools/import_card_text.py --force          replaces every card's text
	python tools/import_card_text.py --file F --html H

The text of a card is a list of paragraphs: a dividing line and a <p> each start a new one, and a
line break (<br>) inside one is "\\n". Bold and italics are dropped. The icons become tokens, as in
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
DEFAULT_FILE = PROJECT / "data" / "encyclopedia.json"
DEFAULT_HTML = PROJECT.parent / "resources" / "cards.html"

LINE_BREAK = "\x00"  # stands for a <br> until the spaces are tidied

# A card the wiki's list has under another name: Intrigue's 2nd edition renamed Harem as Farm, and the list
# has the row's name as both, run together.
ALIASES = {"Farm": "HaremFarm"}


class TextParser(HTMLParser):
	"""One text cell's HTML, as paragraphs."""

	def __init__(self):
		super().__init__(convert_charrefs=True)
		self.paragraphs: list[str] = []
		self.current: list[str] = []
		self.spans: list[bool] = []  # for each <span> open: whether it's hidden (the icon's text, shown to a screen reader only)
		self.unknown_icons: set[str] = set()

	@property
	def hidden(self) -> bool:
		return any(self.spans)

	def flush(self) -> None:
		self.paragraphs.append("".join(self.current))
		self.current = []

	def handle_starttag(self, tag, attrs):
		attributes = dict(attrs)
		match tag:
			case "p" | "hr":
				self.flush()
			case "br":
				self.current.append(LINE_BREAK)
			case "span":
				self.spans.append("font-size: 0" in (attributes.get("style") or ""))
			case "img":
				if not self.hidden:
					self.current.append(self.token(attributes.get("alt") or ""))

	def handle_endtag(self, tag):
		if tag == "p":
			self.flush()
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
	parser.flush()
	result = []
	for paragraph in parser.paragraphs:
		# A minus sign is an en dash or a minus before a number or an amount ("\u2013{$1}", "\u20131 Card"): -
		paragraph = paragraph.replace("\u200a", "").replace("\u2212", "-").replace("\u2019", "'")
		paragraph = re.sub("\u2013(?=\\{|\\d)", "-", paragraph)
		paragraph = re.sub(r"[ \t\r\n\xa0\u2009]+", " ", paragraph)
		lines = [line.strip() for line in paragraph.split(LINE_BREAK)]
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


def main() -> int:
	parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
	parser.add_argument("--file", type=Path, default=DEFAULT_FILE, help="the encyclopedia (default: data/encyclopedia.json)")
	parser.add_argument("--html", type=Path, default=DEFAULT_HTML, help="the saved wiki page (default: resources/cards.html)")
	parser.add_argument("--force", action="store_true", help="replace the text of cards that have some")
	args = parser.parse_args()

	encyclopedia = json.loads(args.file.read_text(encoding="utf-8"))
	texts, unknown = wiki_texts(args.html)
	filled, missing, icons = 0, [], set()
	for sections in encyclopedia.values():
		for entries in sections.values():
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
	args.file.write_text(json.dumps(encyclopedia, indent=2, ensure_ascii=False) + "\n", encoding="utf-8", newline="\n")
	print(f"Filled in the text of {filled} entries.")
	if missing:
		print(f"Not in the wiki's list, so with no text: {', '.join(missing)}")
	if icons:
		print(f"Icons with no token (written as {{alt}}): {', '.join(sorted(icons))}")
	return 0


if __name__ == "__main__":
	sys.exit(main())
