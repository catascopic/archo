"""
Makes client/recommended-kingdoms.txt: the Recommended Kingdoms of the Dominion Strategy Wiki, each as the line a
player types at a server's menu to create a game of it (new -e -c ...), in plain text, for the client's download.
Don't edit the file: run this again. A test (RecommendedKingdomsTest) checks that every line sets up the kingdom
it names. The same options work after `play` in the console that console.bat opens (play -e -c ...).

It reads the wiki's pages saved as HTML (one per expansion, in resources/recommended: each lists its
own kingdoms and those it makes with every other expansion, so most kingdoms are on two pages and
are listed once here) and client/dominion/encyclopedia.json, to tell the cards the engine has from those it
doesn't yet (Renaissance, Menagerie, Allies, Plunder, Rising Sun), whose kingdoms are listed apart.

Run it from the dominion folder (it needs Python 3.12):  python tools/recommended_kingdoms.py
The folder of pages and the file to write can be given: recommended_kingdoms.py PAGES_DIR OUT.txt
"""
import glob
import html
import json
import os
import re
import sys
import textwrap

HERE = os.path.dirname(os.path.abspath(__file__))
PROJECT = os.path.dirname(HERE)
PAGES = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(PROJECT), "resources", "recommended")
OUT = sys.argv[2] if len(sys.argv) > 2 else os.path.join(PROJECT, "client", "recommended-kingdoms.txt")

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
	for entry in json.load(open(os.path.join(PROJECT, "client", "dominion", "encyclopedia.json"), encoding="utf-8")):
		for key, value in entry.items():
			if key == "removed":
				for removed in value.values():
					names.update(c["name"] for c in removed if "name" in c)
			elif isinstance(value, list):
				names.update(c["name"] for c in value if isinstance(c, dict) and "name" in c)
	return names


def boon_names() -> set[str]:
	"""The Boons, which a kingdom lists among its extras when Druid sets three aside."""
	return {b["name"] for entry in json.load(open(os.path.join(PROJECT, "client", "dominion", "encyclopedia.json"), encoding="utf-8")) for b in entry.get("boons", [])}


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
	"""The options that create a game of exactly a kingdom: -e (--exact), -c (--cards), and the rest."""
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
	words = ["-e", "-c", *cards]
	if setup:
		words += ["--setup", *setup]
	return words + flags


def removed_names() -> set[str]:
	"""The cards a 2nd edition removed, which only a 1st edition kingdom has."""
	return {c["name"] for entry in json.load(open(os.path.join(PROJECT, "client", "dominion", "encyclopedia.json"), encoding="utf-8"))
		for removed in entry.get("removed", {}).values() for c in removed if "name" in c}


def first_edition(kingdom: Kingdom, removed: set[str]) -> bool:
	"""Whether a kingdom is a 1st edition one: listed with a 1st edition set, or with a card the 2nd edition removed."""
	return any(part.endswith("1E") for heading in kingdom.headings for part in heading) or any(c in removed for c in kingdom.cards)


def types_of_cards() -> dict[str, list[str]]:
	types = {}
	for entry in json.load(open(os.path.join(PROJECT, "client", "dominion", "encyclopedia.json"), encoding="utf-8")):
		for key, value in entry.items():
			if isinstance(value, list):
				types.update({c["name"]: c.get("types", []) for c in value if isinstance(c, dict) and "name" in c})
			elif key == "removed":
				for removed in value.values():
					types.update({c["name"]: c.get("types", []) for c in removed if "name" in c})
	return types


# The section of recommended kingdoms that are against the rules (RecommendedKingdomsTest looks for it by name).
ILLEGAL_SECTION = "Kingdoms that can't be set up"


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

	def heading(text: str, under: str = "-") -> list[str]:
		return [text, under * len(text), ""]

	def kingdom(k: Kingdom) -> list[str]:
		# The command on a line of its own, never wrapped, so it can be copied whole.
		return [k.title, "    new " + " ".join(arguments(k, types)), ""]

	lines = [
		*heading("Recommended Kingdoms", "="),
		"The Dominion Strategy Wiki's Recommended Kingdoms, each as the line that creates a game of it:",
		"https://wiki.dominionstrategy.com/index.php/Recommended_Kingdoms",
		"",
		*heading("Playing one"),
		"On a server with several games, its menu (where you create or join one) takes a line from here as it",
		"is: copy it, paste it there, and press Enter. That's a game for you against a bot. For a game with",
		"other people, put how many of you there are after new, like this: new 2 -e -c ... ('new -h' at the",
		"menu lists everything new takes).",
		"",
		"What the options mean:",
		"",
		"    -e            exactly this kingdom, nothing left to chance: no Events or Landmarks but these,",
		"                  and Colonies and Shelters only if it says",
		"    -c            the 10 cards, and the kingdom's Events and Landmarks",
		"    --setup       Young Witch's Bane, Ferryman's pile, Obelisk's pile and Druid's 3 Boons",
		"    --colonies    play with Platinum and Colony",
		"    --shelters    start with Shelters instead of Estates",
		"",
		f"Only kingdoms of the current editions are here. {len(playable)} can be played now; {len(waiting)} more use cards",
		"of expansions the game doesn't have yet, and are listed at the end with what each is missing.",
		"",
	]

	by_heading: dict[tuple[str, ...], list[Kingdom]] = {}
	for k in ordered(playable):
		by_heading.setdefault(first_heading(k), []).append(k)
	for heading_sets, group in by_heading.items():
		lines += heading(section_name(heading_sets) if len(heading_sets) > 1 else heading_sets[0] + " alone")
		for k in group:
			lines += kingdom(k)

	if illegal:
		lines += heading(ILLEGAL_SECTION)
		lines += ["Recommended, but against the rules, so the server refuses them.", ""]
		for k in illegal:
			lines += kingdom(k)

	lines += heading("Not playable yet")
	lines += ["Kingdoms with cards of expansions that aren't in the game yet, and what each is missing.", ""]
	for k in ordered(waiting):
		# Wrapped only between names: a no-break space inside each, which textwrap doesn't break at, put back after.
		names = ", ".join(name.replace(" ", "\u00a0") for name in missing(k, known))
		text = f"{k.title} ({section_name(first_heading(k))}): {names}"
		lines += [line.replace("\u00a0", " ") for line in textwrap.wrap(text, width=100, subsequent_indent="    ", break_on_hyphens=False)]
	lines += [""]

	with open(OUT, "w", encoding="utf-8", newline="\n") as out:
		out.write("\n".join(lines))
	print(f"{len(kingdoms)} kingdoms: {len(playable)} playable, {len(illegal)} illegal, {len(waiting)} waiting; wrote {OUT}")


main()
