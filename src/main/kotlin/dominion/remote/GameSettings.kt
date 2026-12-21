package dominion.remote

import dominion.bots.BigMoneyBot
import dominion.bots.HeuristicBot
import dominion.cards.ALL_EVENTS
import dominion.cards.ALL_KINGDOM_CARDS
import dominion.cards.ALL_LANDMARKS
import dominion.cards.ALL_PROJECTS
import dominion.cards.CURRENT_EVENTS
import dominion.cards.CURRENT_KINGDOM_CARDS
import dominion.cards.CURRENT_LANDMARKS
import dominion.cards.CURRENT_PROJECTS
import dominion.cards.EXPANSIONS
import dominion.cards.EXPANSION_EVENTS
import dominion.cards.EXPANSION_LANDMARKS
import dominion.cards.EXPANSION_PROJECTS
import dominion.cards.PREVIEW
import dominion.cards.PROSPERITY
import dominion.cards.PROSPERITY_FIRST_EDITION
import dominion.cli.CountRange
import dominion.cli.KINGDOM_SIZE
import dominion.cli.KingdomNames
import dominion.cli.LandscapeLimits
import dominion.cli.unchosenBoons
import dominion.cli.unchosenSupplyPiles
import dominion.cli.SetupChoices
import dominion.cli.parseSetupChoices
import dominion.cli.landscapeCounts
import dominion.cli.NameColors
import dominion.cli.buildKingdom
import dominion.cli.chooseExtraPiles
import dominion.cli.decideColonies
import dominion.cli.decideShelters
import dominion.cli.asOneWord
import dominion.cli.parseExpansionLandscapes
import dominion.cli.parseExpansions
import dominion.cli.parseKingdomNames
import dominion.game.Decider
import dominion.game.Event
import dominion.game.Game
import dominion.game.GameRule
import dominion.game.KingdomPile
import dominion.game.Landmark
import dominion.game.PLAYER_COUNTS
import dominion.game.Project
import dominion.game.Seat
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.random.Random

/**
 * How to set up a game, as data: what `dominion serve`'s options say, and what a client is to send
 * to create a game on a server that holds several (IDEAS.md, "Many games on one server"). Each
 * name is one item, as the command line takes it, a word each: [cards] are card, Event and Landmark
 * names ("throneroom", "Lost City", "throne": case, spaces and punctuation don't matter, and a
 * start that only one name has is enough), [expansions] limit where random cards come from,
 * [colonies] and [shelters] say yes or no, or leave it to chance (null), as [seed] leaves the seed
 * to chance. [players] is how many people connect, and [bots] the bots who play too, a word each
 * ("big", "balanced"). [undo] says whether a player can undo as they like, or only once enough
 * of the others allow it ([UndoRule]).
 *
 * [prepare] checks them and sets the game up; settings that can't make a game are refused with a
 * reason ([BadSettings]), which a server can send back, rather than ending the program.
 */
@Serializable
data class GameSettings(
	val cards: List<String> = emptyList(),
	val expansions: List<String> = emptyList(),
	val preview: Boolean = false,
	val colonies: Boolean? = null,
	val shelters: Boolean? = null,
	val seed: Int? = null,
	val players: Int = 1,
	val bots: List<String> = emptyList(),
	val cheats: Boolean = false,
	val undo: UndoRule = UndoRule.FREE,
	/**
	 * Whether the game's creator chooses its kingdom: once everyone is here, they play what was dealt
	 * or have another dealt ([ClientMessage.Reroll]), and the game starts when they say so ([ClientMessage.Start])
	 * rather than as soon as it's full. Not with a [seed], which deals one kingdom.
	 */
	val reroll: Boolean = false,
	val events: String? = null,
	val landmarks: String? = null,
	val landscapes: String? = null,
	val projects: String? = null,
	/**
	 * Choices setup would make at random, made instead, a word each: "YoungWitch:Moat" (or "Bane:Moat"),
	 * "Ferryman:Fortress", "Obelisk:ThroneRoom" ([SetupChoices]). What they name comes into the game too.
	 */
	val setup: List<String> = emptyList(),
	/**
	 * Whether nothing is left to chance: every kingdom card is named ([cards] and [setup]), and so are
	 * the piles cards choose at setup (Bane, Ferryman's pile, Obelisk's). No Events or Landmarks are
	 * dealt but those named, and Colonies and Shelters are used only if [colonies] and [shelters] say
	 * so. For a kingdom someone recommends. Without random cards there's nothing to deal again, so not with
	 * [reroll]; and [expansions], [preview] and the counts of Events and Landmarks only matter to random
	 * ones, so they're refused ([checkExact]).
	 */
	val exact: Boolean = false,
) {
	/**
	 * How many Events, Landmarks, Projects and landscape cards in all the game is to have, as typed ("2",
	 * "0..2", "..1": [CountRange]); null is not asking. Checked against [cards] and [pool] by
	 * [prepare], so asking for what no game can have is refused there.
	 */
	fun landscapeLimits(): LandscapeLimits = reading {
		LandscapeLimits(
			events?.let(CountRange::parse), landmarks?.let(CountRange::parse), landscapes?.let(CountRange::parse), projects?.let(CountRange::parse),
		)
	}

	/** [landscapeLimits], checked: that the cards named and the pool allow a game with them. */
	fun checkedLandscapeLimits(): LandscapeLimits {
		val limits = landscapeLimits()
		if (!limits.isNone) {
			val named = kingdomNames()
			val pool = pool()
			reading {
				landscapeCounts(
					limits, named.events.size, named.landmarks.size,
					(pool.events - named.events.toSet()).size, (pool.landmarks - named.landmarks.toSet()).size,
					named.projects.size, (pool.projects - named.projects.toSet()).size,
				)
			}
		}
		return limits
	}

	/** The choices named in [setup]. */
	fun setupChoices(): SetupChoices = reading {
		parseSetupChoices(setup, ALL_KINGDOM_CARDS, ALL_EVENTS, ALL_LANDMARKS)
	}

	/** The cards, Events, Landmarks and Projects named in [cards], and those the choices in [setup] bring into the game. */
	fun kingdomNames(): KingdomNames = reading {
		parseKingdomNames(cards, ALL_KINGDOM_CARDS, ALL_EVENTS, ALL_LANDMARKS, ALL_PROJECTS) + setupChoices().implied
	}

	/**
	 * Refuses [exact] with what asks for random cards (or for them to be dealt again), which it has none of.
	 * @throws BadSettings, saying which.
	 */
	fun checkExact() {
		if (!exact) return
		val random = listOfNotNull(
			"--sets".takeIf { expansions.isNotEmpty() }, "--preview".takeIf { preview },
			"--events".takeIf { events != null }, "--landmarks".takeIf { landmarks != null }, "--projects".takeIf { projects != null },
			"--landscapes".takeIf { landscapes != null },
		)
		if (random.isNotEmpty()) throw BadSettings("--exact leaves nothing to chance, so ${random.joinToString(" and ")} would do nothing: leave them out.")
		if (reroll) throw BadSettings("--exact has one kingdom, so it can't be dealt again (--reroll).")
	}

	/**
	 * Where random kingdom cards and landscapes come from: without [expansions], the expansions
	 * in print; and with [exact], nowhere.
	 */
	fun pool(): Pool = reading {
		if (exact) return@reading Pool(emptyList(), emptyList(), emptyList(), emptyList())
		val base = if (expansions.isEmpty()) CURRENT_KINGDOM_CARDS else parseExpansions(expansions, EXPANSIONS)
		val events = if (expansions.isEmpty()) CURRENT_EVENTS else parseExpansionLandscapes(expansions, EXPANSIONS, EXPANSION_EVENTS)
		val landmarks = if (expansions.isEmpty()) CURRENT_LANDMARKS else parseExpansionLandscapes(expansions, EXPANSIONS, EXPANSION_LANDMARKS)
		val projects = if (expansions.isEmpty()) CURRENT_PROJECTS else parseExpansionLandscapes(expansions, EXPANSIONS, EXPANSION_PROJECTS)
		Pool(if (preview) (base + PREVIEW).distinct() else base, events, landmarks, projects)
	}

	/**
	 * The settings that decide the setup, besides the seed, as they'd be typed on the command line:
	 * "--cards save --sets adv base". A seed deals the same kingdom only with these the same
	 * too, since naming a card or choosing expansions changes what the seed shuffles. So they go
	 * with the seed in each game's title and log. Empty if none was given.
	 */
	fun setupWords(): String = listOfNotNull(
		// `takeIf` gives its receiver if the condition holds, and null if not; `listOfNotNull` leaves the nulls out.
		cards.takeIf { it.isNotEmpty() }?.let { "--cards " + oneWordEach(it) },
		setup.takeIf { it.isNotEmpty() }?.let { "--setup " + setupWordsAsTyped(it) },
		"--exact".takeIf { exact },
		expansions.takeIf { it.isNotEmpty() }?.let { "--sets " + oneWordEach(it) },
		"--preview".takeIf { preview },
		"--colonies".takeIf { colonies == true },
		"--no-colonies".takeIf { colonies == false },
		"--shelters".takeIf { shelters == true },
		"--no-shelters".takeIf { shelters == false },
		// Each as the range reads back, so "1..2 " and "1..2" come out the same.
		events?.let { "--events " + CountRange.parse(it) },
		landmarks?.let { "--landmarks " + CountRange.parse(it) },
		projects?.let { "--projects " + CountRange.parse(it) },
		landscapes?.let { "--landscapes " + CountRange.parse(it) },
	).joinToString(" ")

	/** [names] as they're typed: a word each ("Lost City" as LostCity), split where a comma separates names. */
	private fun oneWordEach(names: List<String>) = names.flatMap { it.split(',') }.map(::asOneWord).filter { it.isNotEmpty() }.joinToString(" ")

	/** [words] of [setup] as they're typed: a word each, with no spaces, so the colon stays ("Ferryman:Fortress"). */
	private fun setupWordsAsTyped(words: List<String>) =
		words.flatMap { it.split(',') }.map { word -> word.filterNot(Char::isWhitespace) }.filter { it.isNotEmpty() }.joinToString(" ")

	/**
	 * Checks these settings and sets the game up: the seed (from [newSeed] if [seed] doesn't say),
	 * the kingdom it deals, and the bots. Throws [BadSettings], saying why, for a name that isn't a
	 * card, an expansion or a bot, or a number of players Dominion isn't for.
	 */
	fun prepare(newSeed: () -> Int = Random::nextInt): PreparedGame {
		if (players !in 1..6) throw BadSettings("A game is for 1 to 6 people connecting, not $players.")
		if (players + bots.size !in PLAYER_COUNTS) throw BadSettings("Dominion is for 2 to 6 players, not ${players + bots.size}.")
		val botKinds = reading { bots.map(BotKind::named) }
		checkExact()
		val choices = setupChoices()
		// Setting up the kingdom checks the choices too (a Bane that costs too much), which is the settings' fault, not a bug.
		return reading { PreparedGame(this, seed ?: newSeed(), kingdomNames(), pool(), botKinds, checkedLandscapeLimits(), choices) }
	}
}

/**
 * Who has to allow an undo, which takes back everyone's moves since the question undone. [FREE]:
 * nobody, the player just undoes. [MAJORITY]: more than half of the people in the game, the one
 * asking among them (so with 3, one other; with 4 or 5, two others). [UNANIMOUS]: everyone. Bots
 * have no say, so a game for one person against bots never asks. In JSON, each is its name in
 * lowercase (`@SerialName` on an enum's entries, as on a class).
 */
@Serializable
enum class UndoRule {
	@SerialName("free") FREE,
	@SerialName("majority") MAJORITY,
	@SerialName("unanimous") UNANIMOUS;

	/**
	 * How many of [people] have to allow an undo, the one asking included. (An enum can have
	 * functions, like a Java enum; `when` over its entries needs no `else`, since the compiler
	 * knows them all.)
	 */
	fun needed(people: Int): Int = when (this) {
		FREE -> 1
		MAJORITY -> people / 2 + 1
		UNANIMOUS -> people
	}
}

/** Settings that can't make a game ([GameSettings.prepare]), with why, to tell whoever gave them. */
class BadSettings(reason: String) : IllegalArgumentException(reason)

/** Runs [read], which reads names, giving a bad one (an IllegalArgumentException, from the parsers) as [BadSettings]. */
private inline fun <T> reading(read: () -> T): T = try {
	read()
} catch (e: BadSettings) {
	throw e
} catch (e: IllegalArgumentException) {
	throw BadSettings(e.message ?: "Those settings can't make a game.")
}

/**
 * A game [settings] set up, with the seed it's played with, ready to play: the kingdom ([setup])
 * and the bots' seats. Undo plays a game again from the start, so [newRandom] gives the same
 * numbers each time it's called.
 */
class PreparedGame internal constructor(
	val settings: GameSettings,
	val seed: Int,
	private val cards: KingdomNames,
	private val pool: Pool,
	private val bots: List<BotKind>,
	private val limits: LandscapeLimits = LandscapeLimits.NONE,
	private val choices: SetupChoices = SetupChoices.NONE,
) {
	/** The kingdom, its Events, Colonies and Shelters, and the extra piles, as the seed deals them. */
	val setup: Setup = setUp(Random(seed))

	init {
		// What's named for Obelisk can only be checked once the Supply exists, which a game builds: try one,
		// so a choice that can't be made (a pile not in the Supply) is refused now and not as the game starts.
		if (setup.pileChoices.isNotEmpty() || setup.boonChoices.isNotEmpty()) setup.game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), Random(seed))
	}

	/**
	 * The random numbers the game is played with, made from the seed: they pick the random kingdom
	 * cards, then seat the players and shuffle. Made again for each undo, which plays the game again
	 * from the start: so the setup is dealt again with them, to use the same numbers it did, and
	 * what's left of them seats and shuffles as it did.
	 */
	fun newRandom(): Random = Random(seed).also { setUp(it) }

	private fun setUp(random: Random) =
		setUp(cards, pool, settings.colonies, settings.shelters, random, limits, choices.extraPiles, choices.pileChoices, choices.boonChoices, settings.exact)

	/** The bots' seats, each with a new bot: "Bot", or with several, "Bot 1", "Bot 2". */
	fun botSeats(): List<Seat> = bots.mapIndexed { i, bot -> Seat(if (bots.size == 1) "Bot" else "Bot ${i + 1}", bot.make()) }

	/** The game, with [seats] in their order, played with [random] (from [newRandom]). */
	fun game(seats: List<Seat>, random: Random): Game = setup.game(seats, random)
}

/**
 * A game's setup, which can be dealt again until the game starts ([ClientMessage.Reroll]): the
 * [PreparedGame] now, and what to do for another. A game with a fixed seed has one kingdom, so
 * [reroll] refuses it. The game takes [prepared] when it starts, so a lambda that reads it then
 * (not a reference made earlier to the object it was) plays the kingdom last dealt.
 */
class Dealing(first: PreparedGame, private val newSeed: () -> Int = Random::nextInt) {
	var prepared: PreparedGame = first
		private set

	/** What a lobby shows: the kingdom dealt now, and its seed. */
	fun info(): SetupInfo = prepared.setup.info(prepared.seed)

	/** Deals another kingdom, and gives null; or, if the settings fix the seed, gives why not. */
	fun reroll(): String? {
		if (prepared.settings.seed != null) return "This game's seed is fixed, so it has one kingdom"
		if (prepared.settings.exact) return "This game's kingdom is exact, so it has only one"
		prepared = prepared.settings.prepare(newSeed)
		return null
	}
}

/** The bots that can be named, with --bot or in [GameSettings.bots]. */
internal enum class BotKind(val title: String, val make: () -> Decider) {
	BIG("Big Money bot", ::BigMoneyBot),
	BALANCED("Balanced bot", { HeuristicBot() });

	companion object {
		fun named(word: String): BotKind = entries.firstOrNull { it.name.equals(word, ignoreCase = true) }
			?: throw IllegalArgumentException("No bot called \"$word\". Try big or balanced.")
	}
}

/**
 * The kingdom, its Events, Landmarks and Projects, whether the game is with Colonies and with Shelters, and
 * the extra piles its cards asked for (Young Witch's Bane).
 */
class Setup(
	val kingdom: List<KingdomPile>,
	val events: List<Event>,
	val colonies: Boolean,
	val shelters: Boolean,
	val extraPiles: Map<GameRule.ExtraKingdomPile, KingdomPile>,
	val landmarks: List<Landmark> = emptyList(),
	/** The Supply piles named for the choices cards make at setup (Obelisk's), by name; the rest are left to chance. */
	val pileChoices: Map<GameRule.SupplyPileChoice, String> = emptyMap(),
	/** The Boons named for the choices of that kind (Druid's), by name; the rest are left to chance. */
	val boonChoices: Map<GameRule.BoonsSetAside, List<String>> = emptyMap(),
	val projects: List<Project> = emptyList(),
) {
	/** What's printed before the game, the Kingdom's names in [colors]. */
	fun describe(colors: NameColors) = "Kingdom: " + kingdom.joinToString { "${colors.paint(it.types, it.name)} ${it.printedCost}" } +
		(if (events.isEmpty()) "" else "\nEvents: " + events.joinToString { "${colors.paint(it)} ${it.cost}" }) +
		(if (landmarks.isEmpty()) "" else "\nLandmarks: " + landmarks.joinToString { colors.paint(it) }) +
		(if (projects.isEmpty()) "" else "\nProjects: " + projects.joinToString { "${colors.paint(it)} ${it.cost}" }) +
		extraPiles.entries.joinToString("") { (pile, card) -> "\n$pile: ${colors.paint(card.types, card.name)}" } +
		(if (colonies) "\nWith Platinum and Colony." else "") +
		if (shelters) "\nWith Shelters." else ""

	/** This setup as a client is told it, dealt from [seed]. */
	fun info(seed: Int) = SetupInfo(
		kingdom = kingdom.map { it.name },
		extraPiles = extraPiles.entries.associate { (rule, pile) -> rule.name to pile.name },
		colonies = colonies,
		shelters = shelters,
		events = events.map { it.name },
		landmarks = landmarks.map { it.name },
		projects = projects.map { it.name },
		seed = seed,
	)

	fun game(seats: List<Seat>, random: Random) =
		Game(
			seats, kingdom, random, usesColonies = colonies, usesShelters = shelters, extraPiles = extraPiles, events = events,
			landmarks = landmarks, pileChoices = pileChoices, boonChoices = boonChoices, projects = projects,
		)
}

/**
 * The kingdom, Events and Landmarks for [cards] and the rest at random from [pool], whether it's with
 * Colonies and with Shelters (if [colonies] or [shelters] doesn't say, by chance), and the extra
 * piles its cards ask for, chosen with [random]: those in [namedExtraPiles] are the cards named for
 * them ([chooseExtraPiles]), and aren't dealt into the kingdom at random. [pileChoices] are
 * the Supply piles named for Obelisk and [boonChoices] the Boons named for Druid, which the game checks and uses.
 *
 * With [exact], nothing is left to chance, so there's nothing to draw from [random]: the kingdom
 * must be named in full ([KINGDOM_SIZE] piles), as must every extra pile and Obelisk's pile, and
 * Colonies and Shelters are used only if [colonies] and [shelters] say so.
 *
 * @throws IllegalArgumentException if [exact] and something isn't named, or a choice can't be made.
 */
internal fun setUp(
	cards: KingdomNames,
	pool: Pool,
	colonies: Boolean?,
	shelters: Boolean?,
	random: Random,
	limits: LandscapeLimits = LandscapeLimits.NONE,
	namedExtraPiles: Map<GameRule.ExtraKingdomPile, KingdomPile> = emptyMap(),
	pileChoices: Map<GameRule.SupplyPileChoice, String> = emptyMap(),
	boonChoices: Map<GameRule.BoonsSetAside, List<String>> = emptyMap(),
	exact: Boolean = false,
): Setup {
	require(!exact || cards.piles.size >= KINGDOM_SIZE) {
		"--exact leaves nothing to chance, so all $KINGDOM_SIZE kingdom cards have to be named, but ${cards.piles.size} are."
	}
	// A card named for an extra pile is kept out of the random kingdom, which can't deal it too.
	// (With none named this leaves the pool as it was, so the same seed deals the same kingdom.)
	val dealt = buildKingdom(
		cards.piles, cards.landscapes, pool.piles - namedExtraPiles.values.toSet(), pool.events + pool.landmarks + pool.projects, random, limits = limits,
	)
	val kingdom = dealt.piles
	// Exact, they're off unless said: the kingdom isn't dealt, so there's no random card to roll for.
	val withColonies = colonies ?: if (exact) false else decideColonies(kingdom, PROSPERITY + PROSPERITY_FIRST_EDITION, random)
	val withShelters = shelters ?: if (exact) false else decideShelters(kingdom, random)
	val extraPiles = if (exact) {
		chooseExtraPiles(kingdom, emptyList(), random, namedExtraPiles, atRandom = false)
	} else {
		// From the same pool as the random kingdom cards; if none there will do, from every card.
		try {
			chooseExtraPiles(kingdom, pool.piles, random, namedExtraPiles)
		} catch (_: IllegalArgumentException) {
			chooseExtraPiles(kingdom, ALL_KINGDOM_CARDS, random, namedExtraPiles)
		}
	}
	if (exact) {
		val unnamed = unchosenSupplyPiles(kingdom + extraPiles.values, dealt.events, dealt.landmarks, pileChoices)
		require(unnamed.isEmpty()) { "Nothing is left to chance, so the ${unnamed.first()} has to be named: --setup, as Card:Choice." }
		val unnamedBoons = unchosenBoons(kingdom, boonChoices)
		require(unnamedBoons.isEmpty()) {
			val (rule, missing) = unnamedBoons.first()
			"Nothing is left to chance, so $missing more of the $rule have to be named: --setup, as Card:Choice, once for each."
		}
	}
	return Setup(kingdom, dealt.events, withColonies, withShelters, extraPiles, dealt.landmarks, pileChoices, boonChoices, dealt.projects)
}

/** Where random kingdom cards ([piles]), Events, Landmarks and Projects come from. */
class Pool(val piles: List<KingdomPile>, val events: List<Event>, val landmarks: List<Landmark> = emptyList(), val projects: List<Project> = emptyList())
