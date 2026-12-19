"""
Makes client/recommended-kingdoms.md: the Recommended Kingdoms of the Dominion Strategy Wiki, as the
`--exact` arguments that set each one up.

It reads the wiki's pages saved as HTML (one per expansion, in resources/recommended: each lists its
own kingdoms and those it makes with every other expansion, so most kingdoms are on two pages and
are listed once here) and client/dominion_client/encyclopedia.json, to tell the cards the engine has from those it
doesn't yet (Renaissance, Menagerie, Allies, Plunder, Rising Sun), whose kingdoms are listed apart.

Run it from the dominion folder (it needs Python 3.12):  python tools/recommended_kingdoms.py
The folder of pages and the file to write can be given: recommended_kingdoms.py PAGES_DIR OUT.md
"""
import glob
import html
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
PAGES = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(PROJECT), "resources", "recommended")
OUT = sys.argv[2] if len(sys.argv) > 2 else os.path.join(PROJECT, "client", "recommended-kingdoms.md")

# The order the wiki's pages and the sets go in.
SETS = [
	"Dominion", "Intrigue", "Seaside", "Alchemy", "Prosperity", "Cornucopia & Guilds", "Hinterlands", "Dark Ages",
	"Adventures", "Empires", "Nocturne", "Renaissance", "Menagerie", "Allies", "Plunder", "Rising Sun",
]

# Names the wiki uses for cards the engine names otherwise (Harem is Farm, since Intrigue's 2nd edition).
ALIASES = {"Harem": "Farm"}

BOONS: set[str] = set()

# Extra rows of a kingdom that aren't a card, Event or Landmark: how each is set up.
FLAGS = {"Colony": "--colonies", "Shelters": "--shelters"}


def text(fragment: str) -> str:
	fragment = re.sub(r"<br\s*/?>", "\n", fragment)
	return re.sub(r"[ \t]+", " ", html.unescape(re.sub(r"<[^>]+>", "", fragment))).strip()


def read_pages() -> list[dict]:
	"""Every kingdom table of every page: its title, the heading above it, its 10 cards, the rest of its rows and the note after it."""
	kingdoms = []
	for path in sorted(glob.glob(os.path.join(PAGES, "*.htm"))):
		s = open(path, encoding="utf-8", errors="replace").read()
		headings = [(h.start(), text(h.group(2))) for h in re.finditer(r"<h([1-4])[^>]*>(.*?)</h\1>", s, flags=re.S)]
		for m in re.finditer(r'<table class="wikitable"[^>]*>.*?</table>', s, flags=re.S):
			table = m.group(0)
			if "Landscapes and Additional Cards" not in table and "mw-customtoggle" not in table:
				continue
			rows = re.findall(r"<tr[^>]*>.*?</tr>", table, flags=re.S)
			title = text(re.sub(r"<span[^>]*mw-customtoggle.*?</span>\s*</span>", "", rows[0], flags=re.S))
			title = re.sub(r"\s*\[\s*images\s*\]\s*", "", title).strip().replace("_", " ")
			cards, extras, in_extras = [], [], False
			for row in rows[1:]:
				if "Landscapes and Additional Cards" in row:
					in_extras = True
					continue
				if "<img" in row and "<th" not in row:
					continue
				cells = [text(c) for c in re.findall(r"<th[^>]*>(.*?)</th>", row, flags=re.S)]
				(extras if in_extras else cards).extend(c for c in cells if c)
			before = [name for start, name in headings if start < m.start()]
			after = s[m.end():m.end() + 2500]
			# The arrow in a note ("out → Thief; in → Bandit") is saved as a character that isn't one.
			note = text(re.split(r"<table|<h[1-4]", after)[0]).replace("\ufffd", ":")
			kingdoms.append({"title": title, "heading": before[-1] if before else "", "cards": cards, "extras": extras, "note": note})
	return kingdoms


def known_names() -> set[str]:
	"""Every card, Event and Landmark in the encyclopedia, 1st edition cards no longer printed included."""
	names = set()
	for entry in json.load(open(os.path.join(PROJECT, "client", "dominion_client", "encyclopedia.json"), encoding="utf-8")):
		for key, value in entry.items():
			if key == "removed":
				for removed in value.values():
					names.update(c["name"] for c in removed if "name" in c)
			elif isinstance(value, list):
				names.update(c["name"] for c in value if isinstance(c, dict) and "name" in c)
	return names


def boon_names() -> set[str]:
	"""The Boons, which a kingdom lists among its extras when Druid sets three aside."""
	return {b["name"] for entry in json.load(open(os.path.join(PROJECT, "client", "dominion_client", "encyclopedia.json"), encoding="utf-8")) for b in entry.get("boons", [])}


def one_word(name: str) -> str:
	"""A name as the server reads it as one word: Throne Room is ThroneRoom, Fool's Gold FoolsGold, Gladiator/Fortune GladiatorFortune."""
	return "".join(c for c in name if c.isalnum())


def sets_of(heading: str) -> tuple[str, ...]:
	"""The sets a heading is about, in the order of SETS, with the editions: 'Intrigue 1E & Dominion' is ('Dominion', 'Intrigue 1E')."""
	heading = re.sub(r"\s*(alone|only)$", "", heading)
	heading = heading.replace("Guilds & Cornucopia", "Cornucopia & Guilds").replace("Cornucopia & Guilds", "Cornucopia+Guilds")
	parts = [p.strip().replace("Cornucopia+Guilds", "Cornucopia & Guilds") for p in heading.split("&")]
	return tuple(sorted(parts, key=lambda p: SETS.index(re.sub(r" [12]E$", "", p))))


class Kingdom:
	"""One recommended kingdom, with where it was found."""

	def __init__(self, raw: dict):
		self.title = raw["title"]
		self.cards = [ALIASES.get(c, c) for c in raw["cards"]]
		self.extras = raw["extras"]
		self.headings = {sets_of(raw["heading"])}
		self.notes = [raw["note"]] if raw["note"] else []

	@property
	def key(self):
		return (tuple(sorted(self.cards)), tuple(sorted(self.extras)))

	def merge(self, raw: dict):
		self.headings.add(sets_of(raw["heading"]))
		if raw["note"] and raw["note"] not in self.notes:
			self.notes.append(raw["note"])


def unique(raw_kingdoms: list[dict]) -> list[Kingdom]:
	found: dict[tuple, Kingdom] = {}
	for raw in raw_kingdoms:
		kingdom = Kingdom(raw)
		if kingdom.key in found:
			found[kingdom.key].merge(raw)
		else:
			found[kingdom.key] = kingdom
	return list(found.values())


def missing(kingdom: Kingdom, known: set[str]) -> list[str]:
	"""What the kingdom has that the engine doesn't: cards, Events and the rest of its rows (never the ones that are choices of a pile)."""
	names = [part for card in kingdom.cards for part in card.split("/")]
	for extra in kingdom.extras:
		name = extra.split("\n")[-1]
		if "\n" in extra:
			# "Bane pile:\nVassal", "Pile for Ferryman\nFortress", and the choices of other sets' cards ("Trait for ...").
			label = extra.split("\n")[0]
			if label.startswith(("Bane pile", "Pile for Ferryman")):
				names.append(name)
			else:
				names.append(extra.replace("\n", ": "))
		elif name not in FLAGS:
			names.append(name)
	return [n for n in dict.fromkeys(names) if n not in known]


def arguments(kingdom: Kingdom, types_of: dict[str, list[str]]) -> list[str]:
	"""The `--exact` arguments for a kingdom."""
	cards = [one_word(c) for c in kingdom.cards]
	setup, flags = [], []
	for extra in kingdom.extras:
		if "\n" in extra:
			label, name = extra.split("\n")
			if label.startswith("Bane pile"):
				setup.append(f"Bane:{one_word(name)}")
			elif label.startswith("Pile for Ferryman"):
				setup.append(f"Ferryman:{one_word(name)}")
		elif extra in FLAGS:
			flags.append(FLAGS[extra])
		elif extra in BOONS:
			setup.append(f"Druid:{one_word(extra)}")
		else:
			cards.append(one_word(extra))
	if "Obelisk" in kingdom.extras:
		# The rules (and the wiki) don't say which pile: the first Action pile of the kingdom is used.
		for card in kingdom.cards:
			if "Action" in types_of.get(card.split("/")[0], []):
				setup.append(f"Obelisk:{one_word(card)}")
				break
	# Druid's 3 Boons are one choice: Druid:A,B,C.
	boons = [s.removeprefix("Druid:") for s in setup if s.startswith("Druid:")]
	setup = [s for s in setup if not s.startswith("Druid:")] + ([f"Druid:{','.join(boons)}"] if boons else [])
	words = ["--exact", "--cards", *cards]
	if setup:
		words += ["--setup", *setup]
	return words + flags


def removed_names() -> set[str]:
	"""The cards a 2nd edition removed, which only a 1st edition kingdom has."""
	return {c["name"] for entry in json.load(open(os.path.join(PROJECT, "client", "dominion_client", "encyclopedia.json"), encoding="utf-8"))
		for removed in entry.get("removed", {}).values() for c in removed if "name" in c}


def first_edition(kingdom: Kingdom, removed: set[str]) -> bool:
	"""Whether a kingdom is a 1st edition one: listed with a 1st edition set, or with a card the 2nd edition removed."""
	return any(part.endswith("1E") for heading in kingdom.headings for part in heading) or any(c in removed for c in kingdom.cards)


def types_of_cards() -> dict[str, list[str]]:
	types = {}
	for entry in json.load(open(os.path.join(PROJECT, "client", "dominion_client", "encyclopedia.json"), encoding="utf-8")):
		for key, value in entry.items():
			if isinstance(value, list):
				types.update({c["name"]: c.get("types", []) for c in value if isinstance(c, dict) and "name" in c})
			elif key == "removed":
				for removed in value.values():
					types.update({c["name"]: c.get("types", []) for c in removed if "name" in c})
	return types


def section_name(heading: tuple[str, ...]) -> str:
	return " & ".join(heading)


def main():
	BOONS.update(boon_names())
	known = known_names()
	types = types_of_cards()
	removed = removed_names()
	kingdoms = [k for k in unique(read_pages()) if not first_edition(k, removed)]
	playable = [k for k in kingdoms if not missing(k, known)]
	waiting = [k for k in kingdoms if missing(k, known)]
	illegal = [k for k in playable if any("is a mistake" in n for n in k.notes)]
	playable = [k for k in playable if k not in illegal]

	def first_heading(k: Kingdom):
		# A kingdom on two pages has the same heading, with the sets in the same order, on both.
		return sorted(k.headings, key=lambda h: [SETS.index(re.sub(r" [12]E$", "", p)) for p in h] + [len(h)])[0]

	def ordered(group: list[Kingdom]):
		return sorted(group, key=lambda k: ([SETS.index(re.sub(r" [12]E$", "", p)) for p in first_heading(k)], len(first_heading(k)), k.title))

	lines = [
		"# Recommended Kingdoms",
		"",
		"The Dominion Strategy Wiki's [Recommended Kingdoms](https://wiki.dominionstrategy.com/index.php/Recommended_Kingdoms),",
		"each as the command that sets it up exactly. Made by `tools/recommended_kingdoms.py` from the wiki's pages (saved in",
		"`resources/recommended`): don't edit this file, run that again. A test (`RecommendedKingdomsTest`) checks that",
		"every command here sets up the kingdom it names.",
		"",
		"## Running one",
		"",
		"Each block is the arguments of a game: put one after `play` in the console that `console.bat` opens, which plays",
		"it against the balanced bot, as `play --exact --cards ...`.",
		"",
		"- `host 2 Alice --exact --cards ...` is the same for a game with another person; `new -e -c ...` creates one on a",
		"  hub (`dominion hub`), where `--exact` is `-e`, `--cards` is `-c`, and `--setup` and `--shelters` are as here.",
		"- `--exact` means nothing is left to chance: the 10 cards are the ones named, with Young Witch's Bane, Ferryman's",
		"  pile, Obelisk's pile and Druid's 3 Boons named by `--setup`. Only the Events and Landmarks named are used (they're among",
		"  the `--cards`), and Colonies and Shelters only where the recommendation has them.",
		"- Only kingdoms of the current editions are here, not the 1st edition ones.",
		f"- {len(playable)} kingdoms can be played now. {len(waiting)} more are recommended with cards of sets the game doesn't have yet:",
		"  they're listed at the end, with what each is missing.",
		"",
	]

	by_heading: dict[tuple[str, ...], list[Kingdom]] = {}
	for k in ordered(playable):
		by_heading.setdefault(first_heading(k), []).append(k)
	for heading, group in by_heading.items():
		lines += [f"## {section_name(heading) if len(heading) > 1 else heading[0] + ' alone'}", ""]
		for k in group:
			lines += [f"### {k.title}", "", "```", " ".join(arguments(k, types)), "```", ""]

	if illegal:
		lines += [
			"## Kingdoms that can't be set up",
			"",
			"Recommended, but against the rules, so the server refuses them: a test checks that it does.",
			"",
		]
		for k in illegal:
			lines += [f"### {k.title}", "", "```", " ".join(arguments(k, types)), "```", ""]

	lines += ["## Not playable yet", "", "Kingdoms with cards of sets that aren't in the game: what each is missing.", ""]
	for k in ordered(waiting):
		lines += [f"- **{k.title}** ({section_name(first_heading(k))}): {', '.join(missing(k, known))}"]
	lines += [""]

	with open(OUT, "w", encoding="utf-8", newline="\n") as out:
		out.write("\n".join(lines))
	print(f"{len(kingdoms)} kingdoms: {len(playable)} playable, {len(illegal)} illegal, {len(waiting)} waiting; wrote {OUT}")


main()
