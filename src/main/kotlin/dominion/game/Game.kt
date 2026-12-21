package dominion.game

import dominion.cards.Colony
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Platinum
import dominion.cards.Potion
import dominion.cards.Province
import dominion.cards.rulesOf
import dominion.cards.SHELTERS
import dominion.cards.Silver
import kotlin.random.Random

/** A player's own zones. Plain data: it doesn't know about the game it's in. */
class Player internal constructor(
	val id: PlayerId,
	val name: String,
	internal val decider: Decider,
) {
	val deck = Deck(id)
	val hand = Zone("hand", id, Visibility.OWNER, remindsOfAbilities = true)
	/**
	 * "from play", not "from your in play". `object : Zone(…) { … }` makes a one-off subclass on
	 * the spot (an object expression), here just to say how it reads.
	 */
	val inPlay: Zone = object : Zone("in play", id, remindsOfAbilities = true) {
		override fun describe(whose: String) = "play"
	}
	val discard = Zone("discard pile", id, Visibility.TOP_CARD)

	/** Where Reserve cards wait (Adventures). Cards on it are still this player's. */
	val tavernMat = PlayerMat("Tavern mat", id)

	/**
	 * What cards keep for this player that the engine doesn't track itself, a card's own mat among
	 * them (Island's). See [Extension].
	 */
	val extensions = Extensions()

	/**
	 * The States this player has (Nocturne), in the order taken. Changed only by
	 * [PlayerScope.takeState], [PlayerScope.returnState] and [PlayerScope.flipState].
	 */
	val states: List<State>
		field = mutableListOf<State>()

	internal fun addState(state: State) {
		states += state
	}

	internal fun removeState(state: State): Boolean = states.remove(state)

	internal fun replaceState(old: State, new: State) {
		states[states.indexOf(old)] = new
	}

	/** Victory point tokens taken so far (Bishop, Monument): each is worth 1 VP at the end. */
	var vpTokens = 0
		internal set

	/**
	 * Coffers tokens on this player's Coffers mat (Guilds' Coin tokens): each can be spent for
	 * +$1 at any time during their own turn. See [Game.coffersSpendableBy].
	 */
	var coffers = 0
		internal set

	/**
	 * Villager tokens on this player's Villagers mat (Renaissance): each can be spent for +1 Action
	 * at any time during their own Action phase. See [Game.villagersSpendableBy].
	 */
	var villagers = 0
		internal set

	/**
	 * Debt tokens (Empires): taken when buying a card or Event with Debt in its cost, or from a
	 * card (Capital). While they have any, they can't buy anything; they pay it off at $1 a token
	 * at any time during their own turn. See [Game.debtPayableBy].
	 */
	var debt = 0
		internal set

	override fun toString() = name
}

/**
 * The card on top of each Supply pile ([Supply.topCards]): a list of cards that knows what it is,
 * as a zone does, so a prompt choosing from it says "from the Supply" by itself (Lurker).
 *
 * `: List<Card> by cards` is class delegation: every `List` function (`size`, `filter`,
 * `map`, iterating) is passed on to [cards], so it's used like any list. What it adds is only
 * its type, which [describe] goes with. A list made from it (`topCards.filter { … }`) is a plain
 * list again, and doesn't name itself.
 */
class SupplyTopCards internal constructor(private val cards: List<Card>) : List<Card> by cards {
	/** How text names where these are: "the Supply", as a Supply pile does ([SupplyPile.describe]). */
	fun describe(): String = THE_SUPPLY
}

class Supply internal constructor(val piles: List<SupplyPile>) {
	/**
	 * The card on top of each pile that isn't empty, in Supply order. Only these can be bought,
	 * gained or chosen "from the Supply": the rest of a pile is out of reach (and in a split
	 * pile, like Knights, may be different cards).
	 */
	val topCards: SupplyTopCards get() = SupplyTopCards(piles.mapNotNull { it.top })

	/** The pile you could gain [def] from right now: the one with [def] on top. */
	fun pileFor(def: CardDef): SupplyPile? = piles.firstOrNull { it.top?.def == def }

	fun pileNamed(name: String): SupplyPile? = piles.firstOrNull { it.name == name }

	/**
	 * Which pile each card belongs to: the one it started in (Rules § IV, "Split piles"), which
	 * for a Ruins isn't named after it. Worked out once, while the piles are full.
	 */
	private val homes: Map<String, SupplyPile> = piles.flatMap { pile -> pile.map { it.def.name to pile } }.toMap()

	/**
	 * The pile a copy of [def] belongs to, for returning one (Ambassador): the one it started in,
	 * even if it's empty now, or else the pile named after it (one that started empty: Curses in a
	 * game of one). Null for cards that aren't from the Supply.
	 */
	fun homePileOf(def: CardDef): SupplyPile? = homes[def.name] ?: pileNamed(def.name)

	val emptyPileCount: Int get() = piles.count { it.isEmpty() }
}

/**
 * Marks [Game]'s own [Game.gain], [Game.trash] and [Game.discard]. They move cards, keeping
 * tracking and the log right, but set nothing off: no "when you gain / trash / discard"
 * abilities. Card code does those through [PlayerScope.gain], [PlayerScope.trash] and
 * [PlayerScope.discard] instead, which open the trigger window afterwards.
 *
 * This is Kotlin's opt-in requirement (the same mechanism as kotlinx.coroutines'
 * `@DelicateCoroutinesApi`): calling a marked function is a compile error unless the caller
 * says `@OptIn(BypassesTriggers::class)`. `internal` couldn't do this job, since card code is in
 * the same module as the engine. The routes in [PlayerScope] opt in, and so do the tests, which
 * use these to arrange a scenario (see build.gradle.kts).
 */
@RequiresOptIn(
	message = "Moves cards without setting off when-gain, when-trash or when-discard abilities. " +
		"Use PlayerScope's gain, trash or discard.",
	level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.FUNCTION)
annotation class BypassesTriggers

/** Why a card moved, for moves that set off abilities and so have routes of their own. */
private val SETS_OFF_ABILITIES = setOf(MoveReason.GAIN, MoveReason.TRASH, MoveReason.DISCARD)

/** How many players Dominion is for: 2 to 6. */
val PLAYER_COUNTS: IntRange = 2..6

/**
 * The root of all game state. Everything else is reachable from here, and nothing stores a
 * reference back to it: behavior that needs the game is handed it. Scopes and [Turn] do hold the
 * game, so the game never keeps one: it keeps the [TurnRecord] and makes a [Turn] when asked.
 * The players' deciders are outside this rule (a console player keeps the game to show it).
 * Tests check it after every card test and during bot games (`assertNothingPointsBack`).
 *
 * Every change to where a card is goes through the primitives below ([move], [draw], [gain],
 * [trash], [discard]). They are the one place that keeps card tracking (the Stop-Moving rule)
 * and the event log correct. Gaining, trashing and discarding also set off abilities, which is
 * [PlayerScope]'s job: see [BypassesTriggers].
 */
class Game(
	seats: List<Seat>,
	/** The Kingdom piles chosen for this game, without the extra piles ([cardChosenFor]). */
	val kingdom: List<KingdomPile>,
	private val random: Random = Random.Default,
	/**
	 * What each player starts with, if not the usual: 7 Coppers and 3 Estates, or with Shelters
	 * ([usesShelters]) the 3 Shelters instead of the Estates, and each Heirloom the kingdom brings
	 * ([GameRule.Heirloom]) instead of a Copper.
	 */
	startingDeck: List<CardDef>? = null,
	/**
	 * Whether this game is "with Colonies": Platinum and Colony piles in the Supply, and the game
	 * also ends when the Colonies run out. Setup decides it ([dominion.cli.decideColonies]).
	 */
	val usesColonies: Boolean = false,
	/**
	 * Whether this game is "with Shelters": each player starts with Hovel, Necropolis and
	 * Overgrown Estate instead of 3 Estates (Rules § "Special setup"). The Estate pile is the same
	 * size either way. Setup decides it ([dominion.cli.decideShelters]).
	 */
	val usesShelters: Boolean = false,
	/**
	 * The Kingdom pile chosen for each extra pile the cards in the game ask for (Young Witch's
	 * Bane, Ferryman's pile): see [GameRule.ExtraKingdomPile]. Setup chooses them at random
	 * ([dominion.cli.chooseExtraPiles]); there must be one for each, and none besides.
	 */
	val extraPiles: Map<GameRule.ExtraKingdomPile, KingdomPile> = emptyMap(),
	/**
	 * The Supply pile, by name, chosen for each [GameRule.SupplyPileChoice] the cards in the game ask
	 * for (Obelisk's pile): for a game that isn't left to chance. Unlike [extraPiles], there needn't
	 * be one for each: one left out is chosen at random by the card's setup. But there can be none
	 * for a rule no card in the game asks for, and the pile has to be in the Supply and allowed.
	 */
	private val pileChoices: Map<GameRule.SupplyPileChoice, String> = emptyMap(),
	/**
	 * The Boons, by name, to set aside for each [GameRule.BoonsSetAside] the cards in the game ask for
	 * (Druid's): for a game that isn't left to chance. Any number up to what's set aside can be
	 * named, and the rest are the top ones of the deck; but none for a rule no card in the game asks for.
	 */
	private val boonChoices: Map<GameRule.BoonsSetAside, List<String>> = emptyMap(),
	/** The Events in this game (Adventures), which can be bought as cards are. Setup chooses them with the kingdom. */
	val events: List<Event> = emptyList(),
	/** The Landmarks in this game (Empires), which give VP. Setup chooses them with the kingdom, as Events are. */
	val landmarks: List<Landmark> = emptyList(),
	/** The Projects in this game (Renaissance), which can be bought as Events are. Setup chooses them with the kingdom, as Events are. */
	val projects: List<Project> = emptyList(),
) {
	init {
		require(seats.size in PLAYER_COUNTS) { "Dominion is for 2 to 6 players" }
		require(kingdom.toSet().size == kingdom.size) { "Duplicate kingdom piles: $kingdom" }
	}

	val players: List<Player> = seats.mapIndexed { i, seat -> Player(PlayerId(i), seat.name, seat.decider) }
	val trash = Zone("trash", owner = null)

	/**
	 * Every card in this game, by [Card.id]: ids are 0, 1, 2… in the order the cards were made, so
	 * going through them is the same every game with the same seed. (A `HashMap` of cards would
	 * go in an order that can change from run to run, as `Card` has no hash of its own.)
	 */
	private val cards = ArrayList<Card>()

	/**
	 * Each different card the game has, in the order they first came up in setup: for
	 * [cardsInGame]. A pile only partly dealt (Ruins) adds every kind it could have had.
	 */
	private val cardKinds = LinkedHashSet<CardDef>()

	/** Where each card is right now, by [Card.id], like [cards]. Only [setLocation] writes it. */
	private val locations = ArrayList<Location>()

	/** Where [card] is, or null if it isn't one of this game's cards. */
	private fun locationOf(card: Card): Location? = if (cards.getOrNull(card.id) === card) locations[card.id] else null

	/** The only code that writes [locations]: for a card just made, it adds its first. */
	private fun setLocation(card: Card, location: Location) {
		if (card.id == locations.size) locations += location else locations[card.id] = location
	}

	/** What plays have set up to work for a while or happen later, until it ends. See [Ability]. */
	internal val abilities = Abilities()

	/** Who has a cube on each Project, in the order they bought it: changed only by [placeCube]. Cubes are never taken off. */
	private val projectCubes: Map<Project, MutableList<Player>> = projects.associateWith { mutableListOf() }

	/** What cards keep for the whole game that the engine doesn't track itself. See [Extension]. */
	val extensions = Extensions()

	val log: List<GameEvent>
		field = mutableListOf<GameEvent>()

	/**
	 * How deep each event in [log] is, by index: 0 for one at the top, 1 for one that happens because of an
	 * event at 0 (a play's instructions, a Reaction to it, a bought card's gain), and so on. For clients to
	 * show the log as a tree. See [loggedUnder].
	 */
	val logDepths: List<Int>
		field = mutableListOf<Int>()

	/** How deep an event recorded now is: how many [loggedUnder] blocks are running. */
	private var depth = 0

	/**
	 * Runs [block] with what it records logged one level under the event just recorded: the play, the buy,
	 * the Event, the Boon or Hex, the ability resolving, which happen because of it. A play's Reactions too,
	 * since they happen because of the play, before its instructions.
	 */
	internal suspend fun <T> loggedUnder(block: suspend () -> T): T {
		depth += 1
		try {
			return block()
		} finally {
			depth -= 1
		}
	}

	/**
	 * Each of the game's rules, with the name of the pile, Event or Landmark that brought it into
	 * the game: the first that names it, piles in kingdom order, then Events, then Landmarks. A pile
	 * brings its own ([KingdomPile.inGamesUsingThis]), then those of its cards' printed types
	 * ([rulesOf]: a Looter brings the Ruins); an Event or Landmark its own
	 * ([Landscape.inGamesUsingThis]: Tax, Arena). For the console's status ("All game: … (Footpad)").
	 *
	 * `buildMap { }` makes a map by running the block on a new mutable one, then hands it back
	 * read-only. Like `mutableMapOf`, it keeps the order entries were first put in.
	 */
	/**
	 * What's resolving now, innermost last: a card being played, an ability or Reaction resolving,
	 * an Event bought, a Boon or Hex received. Null in it is the engine itself, a response window's
	 * question. What asks a question is the last ([asker]), so a client can name it ("Remodel").
	 * `ArrayDeque` is Kotlin's own double-ended queue, used here as a stack, like Java's `ArrayDeque`.
	 */
	private val resolvingNow = ArrayDeque<CardShaped?>()

	/** What's asking any question asked now: what's resolving innermost, or null for the engine (the turn's own questions). */
	internal val asker: CardShaped? get() = resolvingNow.lastOrNull()

	/** Runs [block] with [thing] resolving, the [asker] of what it asks. `finally` takes it off however [block] ends. */
	internal suspend fun <T> resolving(thing: CardShaped?, block: suspend () -> T): T {
		resolvingNow.addLast(thing)
		try {
			return block()
		} finally {
			resolvingNow.removeLast()
		}
	}

	internal val rulesFrom: Map<GameRule, String> = buildMap {
		for (pile in kingdom + extraPiles.values) {
			for (rule in rulesOf(pile)) putIfAbsent(rule, pile.name)
		}
		for (landscape in events + landmarks + projects) {
			for (rule in landscape.inGamesUsingThis) putIfAbsent(rule, landscape.name)
		}
	}

	/**
	 * The VP on each Landmark: what its setup put there ([Landmark.vpPerPlayer]), less what's been
	 * taken, plus what's been moved there (Aqueduct).
	 */
	private val vpOnLandmarks: MutableMap<Landmark, Int> =
		landmarks.associateWithTo(LinkedHashMap()) { it.vpPerPlayer * seats.size }

	/** The VP on [landmark] now: none on one that isn't in this game. */
	fun vpOn(landmark: Landmark): Int = vpOnLandmarks[landmark] ?: 0

	/** Puts [amount] VP on [landmark], from the common pool. */
	internal fun addVp(landmark: Landmark, amount: Int) {
		require(landmark in vpOnLandmarks) { "$landmark isn't in this game" }
		vpOnLandmarks[landmark] = vpOn(landmark) + amount
	}

	/** Takes up to [most] VP from [landmark], and returns how many: all there are if fewer. */
	internal fun takeVp(landmark: Landmark, most: Int): Int {
		val taken = minOf(most, vpOn(landmark))
		if (taken > 0) vpOnLandmarks[landmark] = vpOn(landmark) - taken
		return taken
	}

	/**
	 * One of [choices], at random, by the game's own [random]: so a seed sets it, as it does the
	 * shuffles (Obelisk's pile, chosen at setup). Null for none.
	 */
	internal fun <T> atRandom(choices: List<T>): T? = choices.randomOrNull(random)

	/**
	 * What the cards in the game change for the whole game ("In games using this": Charlatan;
	 * a Looter's Ruins): the kingdom's, and those of the cards chosen for extra piles (a Bane with
	 * a setup rule, a Looter as Ferryman's pile).
	 * Each rule once, though several cards may name it (a pile they share). After [rulesFrom],
	 * since properties are set up in the order they're written.
	 */
	private val rules: List<GameRule> = rulesFrom.keys.toList()

	init {
		val asked = rules.filterIsInstance<GameRule.ExtraKingdomPile>().toSet()
		require(extraPiles.keys == asked) { "Extra piles chosen for ${extraPiles.keys}, but the cards in the game ask for $asked" }
		for ((rule, pile) in extraPiles) {
			require(rule.allows(pile) && pile !in kingdom) { "$pile can't be the $rule" }
		}
		require(extraPiles.values.toSet().size == extraPiles.size) { "Two extra piles the same: $extraPiles" }
		val askedChoices = rules.filterIsInstance<GameRule.SupplyPileChoice>().toSet()
		require(askedChoices.containsAll(pileChoices.keys)) { "Pile chosen for ${pileChoices.keys}, but the cards in the game ask for $askedChoices" }
		val askedBoons = rules.filterIsInstance<GameRule.BoonsSetAside>().toSet()
		require(askedBoons.containsAll(boonChoices.keys)) { "Boons chosen for ${boonChoices.keys}, but the cards in the game ask for $askedBoons" }
	}

	val supply: Supply = buildSupply(kingdom + extraPiles.filterKeys { it.inSupply }.values)

	// Checks every choice now that the Supply is built, rather than when a card first looks at it.
	init {
		pileChoices.keys.forEach(::pileChosenFor)
	}

	/**
	 * The Supply pile chosen for [rule] when the game was created, or null if none was (the card's
	 * setup then chooses by itself). The pile is checked: it must be in the Supply, and [rule] must allow it.
	 */
	fun pileChosenFor(rule: GameRule.SupplyPileChoice): SupplyPile? {
		val name = pileChoices[rule] ?: return null
		val pile = requireNotNull(supply.pileNamed(name)) { "$name can't be the $rule: it isn't in the Supply" }
		require(rule.allows(pile)) { "$name can't be the $rule" }
		return pile
	}

	/**
	 * The Boons chosen for [rule] when the game was created: none if none were, when the card's setup
	 * sets aside the top ones by itself. They're checked: each is a Boon of the game, named once, and
	 * there are no more than [rule] sets aside.
	 */
	fun boonsChosenFor(rule: GameRule.BoonsSetAside): List<Boon> {
		val names = boonChoices[rule].orEmpty()
		val chosen = names.map { name -> requireNotNull(boons?.all?.firstOrNull { it.name == name }) { "No Boon called $name in this game" } }
		require(chosen.size <= rule.count && chosen.toSet().size == chosen.size) { "$names can't be the $rule: it sets aside ${rule.count}, each different" }
		return chosen
	}

	/** The piles outside the Supply, each made for the rule that asked for it. */
	private val nonSupplyPiles: Map<GameRule, NonSupplyPile> = buildNonSupplyPiles()

	/**
	 * Which pile outside the Supply each card there belongs to, by name, for returning one (Trader
	 * returning a Reward). Worked out once, while those piles are full.
	 */
	private val nonSupplyHomes: Map<String, NonSupplyPile> =
		nonSupplyPiles.values.flatMap { pile -> pile.map { it.def.name to pile } }.toMap()

	/**
	 * Where each Boon is, in a game with a Fate card ([GameRule.BoonDeck]); null in other games.
	 * Made, and the deck shuffled, before the cards' setup runs, which may set some aside (Druid).
	 */
	val boons: BoonPlaces? = rules.filterIsInstance<GameRule.BoonDeck>().firstOrNull()?.let { BoonPlaces(it.boons, it.boons.shuffled(random)) }

	/** Where each Hex is, in a game with a Doom card ([GameRule.HexDeck]); null in other games. */
	val hexes: HexPlaces? = rules.filterIsInstance<GameRule.HexDeck>().firstOrNull()?.let { HexPlaces(it.hexes, it.hexes.shuffled(random)) }

	/** The States the game's cards may give out ([GameRule.IncludeStates]), in the order the rules list them. */
	val states: List<State> = rules.filterIsInstance<GameRule.IncludeStates>().flatMap { it.states }.distinct()

	/** Who has [state] now, if anyone: for one of a kind (Lost in the Woods), taken from whoever has it. */
	fun holderOf(state: State): Player? = players.firstOrNull { state in it.states }

	/** The Artifacts the game's cards may give out ([GameRule.IncludeArtifact]), in the order the rules list them. */
	val artifacts: List<Artifact> = rules.filterIsInstance<GameRule.IncludeArtifact>().map { it.artifact }.distinct()

	/** Who has each Artifact that someone has: changed only by [PlayerScope.takeArtifact]. */
	private val artifactHolders = mutableMapOf<Artifact, Player>()

	/** Who has [artifact] now, if anyone. */
	fun holderOf(artifact: Artifact): Player? = artifactHolders[artifact]

	/** The Artifacts [player] has, in the order of [artifacts]. */
	fun artifactsOf(player: Player): List<Artifact> = artifacts.filter { artifactHolders[it] == player }

	internal fun giveArtifact(artifact: Artifact, to: Player) {
		require(artifact in artifacts) { "$artifact isn't in this game" }
		artifactHolders[artifact] = to
	}

	/** [items] in a random order, by the game's own [random], so a seed sets it (the Boon deck, shuffled again). */
	internal fun <T> shuffled(items: List<T>): List<T> = items.shuffled(random)

	/** The piles outside the Supply (Joust's Rewards, Ferryman's pile), in the order the rules asked for them. */
	val pilesOutsideSupply: List<NonSupplyPile> get() = nonSupplyPiles.values.toList()

	/**
	 * The pile [rule] made, or null if no card in this game asks for it: a pile outside the Supply
	 * ([GameRule.PileOutsideSupply]), or an extra Kingdom pile ([GameRule.ExtraKingdomPile]),
	 * in the Supply or not.
	 */
	fun pile(rule: GameRule): Zone? = nonSupplyPiles[rule]
		?: (rule as? GameRule.ExtraKingdomPile)?.let { extraPiles[it] }?.let { supply.pileNamed(it.name) }
		?: (rule as? GameRule.ShuffledSupplyPile)?.takeIf { it in rules }?.let { supply.pileNamed(it.name) }

	/** The Kingdom pile chosen for [rule] (Young Witch's Bane), or null if no card in this game asks for one. */
	fun cardChosenFor(rule: GameRule.ExtraKingdomPile): KingdomPile? = extraPiles[rule]

	/**
	 * The extra-pile rules [pile] was chosen for at setup: Young Witch's Bane, Ferryman's pile.
	 * Each rule's name says what the pile is ("Bane"), so the display can mark it without knowing
	 * which cards ask for extra piles.
	 */
	fun extraPileRulesOf(pile: Zone): List<GameRule.ExtraKingdomPile> = extraPiles.keys.filter { pile(it) == pile }

	var turnNumber = 0
		private set
	var currentPlayer: Player = players.first()
		private set

	/** The record of the turn being played right now, or null between turns. */
	private var current: TurnRecord? = null

	/**
	 * The turn being played right now (for its actions, buys and $), or null between turns. A
	 * fresh view each time (see [Turn]): the game keeps only the [TurnRecord].
	 */
	val currentTurn: Turn? get() = current?.let { Turn(this, it) }

	/** Which turn is being played right now ([TurnRecord.number]), or null between turns. */
	internal val currentTurnNumber: Int? get() = current?.number

	init {
		for (rule in rules) if (rule is GameRule.Setup) with(rule) { runSetup() }
		val heirlooms = rules.filterIsInstance<GameRule.Heirloom>().map { it.card }
		for (player in players) {
			(startingDeck ?: (List(7 - heirlooms.size) { Copper } + heirlooms + if (usesShelters) SHELTERS else List(3) { Estate }))
				.forEach { createCard(it, player.deck) }
			shuffleDeck(player)
			// Drawn without `draw`, which can ask a question as the discard pile is shuffled (Star
			// Chart): there's no discard pile yet, so the top 5 are all there is to it.
			val hand = List(minOf(5, player.deck.size)) { player.deck.top!!.also { move(it, player.hand, reason = MoveReason.DRAW) } }
			if (hand.isNotEmpty()) record(GameEvent.Drew(player.id, hand.size))
		}
	}

	/**
	 * One of each card in this game: every card that can come up in it, since every card is made
	 * during setup and none after. Worked out once, here, after `init` has made the starting
	 * decks, and fixed from then on, so a pile that runs out (the Rewards all gained) still has its
	 * card here. In the order the cards were made: the Supply's piles, the piles outside it, then
	 * cards that are only in the starting decks (Heirlooms, Shelters). A shuffled pile only partly dealt
	 * (Ruins) has every kind it could have had here, so the list doesn't give away which kinds were
	 * left out. The `cards` command lists these, and naming a card suggests them.
	 */
	val cardsInGame: List<CardDef> = cardKinds.toList()

	/**
	 * Whether turns have a Night phase, between Buy and Clean-up: only "when Night cards are in the
	 * game" (Rules § IV, "Night cards"), counting those in piles outside the Supply (Exorcist's
	 * Ghosts). Without one, a turn goes as it always did, and so does its log.
	 */
	val hasNightPhase: Boolean = cardsInGame.any { it.isType(CardType.NIGHT) }

	fun player(id: PlayerId): Player = players[id.index]

	/** The other players, in turn order starting from the one on [player]'s left. */
	fun playersAfter(player: Player): List<Player> =
		(1 until players.size).map { players[(player.id.index + it) % players.size] }

	/** Whether it's [player]'s own turn right now. Between turns it's nobody's. */
	fun isTurnOf(player: Player): Boolean = current?.player == player

	/** The player whose turn comes just before [player]'s: turns pass to the left, so they sit on the right. */
	fun playerToTheRightOf(player: Player): Player = playersAfter(player).last()

	// ---- Turns and the end of the game ----

	/** How many empty Supply piles end the game: 3, or 4 with 5 or more players. */
	val emptyPilesToEnd: Int get() = if (players.size <= 4) 3 else 4

	/** Whether a cheat has ended the game ([endByCheat]). Like the piles running out, it ends the game at the end of the turn. */
	private var endedByCheat = false

	/**
	 * A cheat, for testing ([Answer.EndGame]): [by] ends the game, which is over as if a pile had run
	 * out, so when the turn being played is. (Undo replays the game from the start with the replies,
	 * the cheat among them, so it comes at the same point again.)
	 */
	internal fun endByCheat(by: PlayerId) {
		record(GameEvent.EndedByCheat(by))
		endedByCheat = true
	}

	/** Whether the game would end: the Provinces have run out, or the Colonies in a game with them, or [emptyPilesToEnd] Supply piles have. */
	private val endConditionsMet: Boolean
		get() = endedByCheat ||
			supply.pileNamed(Province.name)!!.isEmpty() ||
			supply.pileNamed(Colony.name)?.isEmpty() == true ||
			supply.emptyPileCount >= emptyPilesToEnd

	/**
	 * The extra round of turns after the game would have ended (Fleet), once it has begun: who has
	 * yet to take their turn in it, in order. Null before then.
	 */
	private var extraRound: ArrayDeque<Player>? = null

	/** Whether [player] would have a turn in an extra round after the game ends ([TurnAfterGameEnds]: Fleet). */
	private fun hasTurnAfterGameEnds(player: Player): Boolean = modifiers<TurnAfterGameEnds>(owner = player).isNotEmpty()

	/**
	 * Whether the game is over. It ends when the end conditions are met at the end of a turn
	 * ([endConditionsMet]); but if anyone would have a turn after it ends (Fleet), it goes on, and
	 * then it's over once the extra round's last turn has ended, whatever the piles say by then.
	 * Until then, what the turns set up for after them (extra turns) happens as usual.
	 */
	val isOver: Boolean
		get() {
			val round = extraRound ?: return endConditionsMet && players.none(::hasTurnAfterGameEnds)
			return round.isEmpty() && current == null
		}

	/**
	 * Every turn so far, in order, extra turns included, kept with what happened in it (who
	 * gained what, for Smugglers). A game is a few dozen turns, so keeping them all is cheap.
	 */
	private val turns = mutableListOf<TurnRecord>()

	/** Plays the current player's turn, and any extra turns after it; then it's the next player's. */
	suspend fun playTurn() {
		check(!isOver) { "The game is over" }
		if (extraRound == null && endConditionsMet) {
			// The game would end, but some players have a turn after it (Fleet): a round of those,
			// from the next player. Who's in it is decided now: buying Fleet in it changes nothing.
			val round = (listOf(currentPlayer) + playersAfter(currentPlayer)).filter(::hasTurnAfterGameEnds)
			record(GameEvent.ExtraRoundStarted(round.map { it.id }))
			extraRound = ArrayDeque(round)
		}
		val round = extraRound
		if (round != null) {
			takeTurn(round.removeFirst(), extra = false, inExtraRound = true)
			return
		}
		val player = currentPlayer
		takeTurn(player, extra = false)
		currentPlayer = playersAfter(player).first()
	}

	/**
	 * Takes one turn for [player], then resolves what happens between turns (Outpost's extra
	 * turn). An extra turn is taken through here too, so what *it* sets up for between turns
	 * resolves when it ends, before anything left over from the turn before.
	 */
	internal suspend fun takeTurn(player: Player, extra: Boolean, startedBy: Ability? = null, inExtraRound: Boolean = false) {
		turnNumber += 1
		currentPlayer = player
		val turn = beginTurn(player, startedBy)
		val before = cardKinds()
		// After it begins, so abilities set up for it (Possession's control) are working.
		record(GameEvent.TurnStarted(player.id, turnNumber, extra, controllerOf(player)?.id, inExtraRound))
		try {
			turn.take()
		} finally {
			current = null
		}
		record(GameEvent.TurnEnded(player.id, changesSince(before)))
		betweenTurns(player)
	}

	/**
	 * After [player]'s turn: abilities set up for between turns resolve, [player]'s first (the
	 * player who last had a turn counts as the current player). Not once the game is over.
	 */
	internal suspend fun betweenTurns(player: Player) = respondTo(Occurrence.TurnEnded(player))

	/**
	 * Who makes [player]'s decisions right now: themself, except on a turn of theirs another
	 * player controls (Possession), when it's that player. Every question card code asks goes
	 * through here ([PlayerScope]), and the decider is still told it's deciding for [player].
	 */
	internal fun deciderFor(player: Player): Decider = controllerOf(player)?.decider ?: player.decider

	/**
	 * How many Coffers tokens [player] could spend right now: all of them on their own turn, at
	 * any time in it (the 2022 rule; before, only in the Buy phase before buying), and none on
	 * anyone else's. A player Possessing [player] is asked [player]'s questions, so they spend
	 * [player]'s tokens, never their own (Possession 8).
	 */
	fun coffersSpendableBy(player: Player): Int = if (current?.player == player) player.coffers else 0

	/**
	 * How many Villager tokens [player] could spend right now: all of them during their own Action
	 * phase, at any time in it (in the middle of resolving a card too), and none otherwise. Under
	 * Possession, as with Coffers, the possessing player spends [player]'s, never their own
	 * (Possession 8). After Snowy Village they can still be spent, for nothing.
	 */
	fun villagersSpendableBy(player: Player): Int =
		if (current?.player == player && current?.phase == Phase.ACTION) player.villagers else 0

	/**
	 * How much Debt [player] could pay off right now: on their own turn, at any time in it (the
	 * 2024 rule; before, only in the Buy phase after playing Treasures), as much as they have
	 * and have $ for; none on anyone else's. As with Coffers, a player Possessing [player] can
	 * have them pay off theirs, but can't pay off their own then (Possession 8).
	 */
	fun debtPayableBy(player: Player): Int {
		val turn = current?.takeIf { it.player == player } ?: return 0
		return minOf(player.debt, turn.coins)
	}

	/**
	 * Who controls [player] right now, if someone else does ([PlayerControl]: Possession). Never
	 * [player] themself: Possession played alone would make it so, and then nothing changes.
	 */
	fun controllerOf(player: Player): Player? =
		modifiers<PlayerControl>().lastOrNull { it.controlled == player && it.controller != player }?.controller

	/** Whether the turn being played is the extra turn [turn] (see [Lifetime.DuringTurn]). */
	internal fun isPlaying(turn: ExtraTurn): Boolean = current?.let { it.startedBy === turn.ability } == true

	/**
	 * How many turns in a row [player] has just had, counting back from the latest: between
	 * turns, the one that just ended is included. 0 if the latest turn was someone else's.
	 */
	fun turnsInARow(player: Player): Int = turns.asReversed().takeWhile { it.player == player }.size

	/**
	 * [player]'s last completed turn, or null if they haven't had one: not the one going on now.
	 * Extra turns count (an Outpost turn is the last one); what happened since doesn't.
	 */
	fun lastTurnOf(player: Player): TurnRecord? = turns.lastOrNull { it.player == player && it !== current }

	/** Starts [player]'s turn. Separate from [playTurn] so tests can play cards in a turn of their own. */
	internal fun beginTurn(player: Player, startedBy: Ability? = null): Turn {
		val record = TurnRecord(player, number = turns.size + 1, startedBy)
		current = record
		turns += record
		return Turn(this, record)
	}

	/** Plays turns until the game ends (or [turnLimit] turns, as a guard against stalls). Returns each player's score. */
	suspend fun playToEnd(turnLimit: Int = 1000): Map<Player, Int> {
		while (!isOver && turnNumber < turnLimit) playTurn()
		return players.associateWith(::score)
	}

	/** The kinds of every card each player has, wherever they are: what a turn's [GameEvent.TurnEnded] compares with. */
	internal fun cardKinds(): Map<PlayerId, List<CardDef>> = players.associate { player -> player.id to cardsOf(player).map { it.def } }

	/**
	 * How the cards each player has changed since [before] ([cardKinds]), for those whose did: what's
	 * there now and wasn't then, and the other way round, copy for copy, in order of name.
	 */
	internal fun changesSince(before: Map<PlayerId, List<CardDef>>): List<CardsChanged> = cardKinds().mapNotNull { (player, now) ->
		val then = before.getValue(player)
		CardsChanged(player, now.withoutCopiesIn(then).sortedBy { it.name }, then.withoutCopiesIn(now).sortedBy { it.name })
			.takeUnless { it.isEmpty }
	}

	/**
	 * This list with one element taken out for each in [other]: [a, a, b] without [a] is [a, b]. (Kotlin's
	 * `-` on lists takes out every copy of each, as a set would.) `remove` takes out the first copy, and
	 * says whether it found one.
	 */
	private fun <T> List<T>.withoutCopiesIn(other: List<T>): List<T> {
		val left = other.toMutableList()
		return filterNot { left.remove(it) }
	}

	/** Every card [player] has, wherever it is. */
	fun cardsOf(player: Player): List<Card> =
		cards.filter { locations[it.id].zone.owner == player.id }

	fun score(player: Player): Int = ScoringScope(this, player).total()

	/** Where [player]'s [score] comes from, source by source: see [ScoringScope.sources]. */
	fun scoreSources(player: Player): List<ScoreSource> = ScoringScope(this, player).sources()

	/** The part of [player]'s [score] the Landmarks give when scoring. */
	fun scoreFromLandmarks(player: Player): Int = ScoringScope(this, player).fromLandmarks()

	// ---- Values other cards can change ----
	//
	// Rules code reads these values through the functions below, never straight off the card.
	// Each starts from what the card declares, then applies the modifiers in effect, oldest first
	// (Bridge, Coppersmith): see [Modifier]. Changes that come from a card being somewhere rather
	// than from a play (Highway while in play) will need adding here too.

	/**
	 * What [card] costs right now. Cost changes (Bridge) change only the $, which is never less
	 * than 0; the Potion and Debt in it are always as printed. Comparing costs takes every part:
	 * see [CostRelation].
	 */
	fun costOf(card: CardDef): Cost {
		// `fold` threads a value through a list: start with the printed cost, apply each change in turn.
		// Made fresh each time, not kept: the game holds nothing that points back at it.
		val queries = GameQueries(this)
		// `with(card) { … }` makes the card's member extensions (`ownCost`) callable on `queries`.
		val own = with(card) { queries.ownCost() }
		val coins = modifiers<CostChange>().fold(own) { soFar, change ->
			if (change.which.matches(this, card)) soFar - change.amount else soFar
		}
		return card.printedCost.copy(coins = maxOf(0, coins))
	}

	/**
	 * Whether [player] may buy [card] right now, cost aside: not while they have Debt (Rules §
	 * "Debt"), and not if the card says so (Grand Market) or this turn bans buying it (Contraband).
	 */
	fun canBuy(player: Player, card: CardDef): Boolean =
		player.debt == 0 &&
			with(card) { PlayerScope(this@Game, player).mayBuyThis() } &&
			modifiers<BuyBan>(owner = player).none { it.card == card } &&
			modifiers<CardBuyingBan>(owner = player).none { it.which.matches(this, card) }

	/**
	 * Whether [player] may buy [event] now, cost aside: not while they have Debt; one bought "once
	 * per turn" (Alms) only if it hasn't been this turn, and one bought "once per game" only if
	 * they've never bought it. Like a card, only in their own Buy phase, which the caller sees to.
	 */
	fun canBuy(player: Player, event: Event): Boolean = player.debt == 0 && when (event.limit) {
		Event.Limit.NONE -> true
		Event.Limit.ONCE_PER_TURN -> current?.eventsBought?.contains(event) != true
		Event.Limit.ONCE_PER_GAME -> turns.none { it.player == player && event in it.eventsBought }
	}

	/**
	 * Whether [player] may buy [project] now, cost aside: not while they have Debt, not once
	 * they've used both their cubes, and not one they have a cube on already. Like a card, only in
	 * their own Buy phase, which the caller sees to.
	 */
	fun canBuy(player: Player, project: Project): Boolean =
		player.debt == 0 && project in projects && player !in ownersOf(project) && projectsOf(player).size < Project.CUBES_PER_PLAYER

	/** The players with a cube on [project], in the order they bought it. */
	fun ownersOf(project: Project): List<Player> = projectCubes[project].orEmpty()

	/** The Projects [player] has a cube on, in the order of [projects]. */
	fun projectsOf(player: Player): List<Project> = projects.filter { player in ownersOf(it) }

	internal fun placeCube(project: Project, player: Player) {
		require(canBuy(player, project)) { "$player can't put a cube on $project" }
		projectCubes.getValue(project) += player
	}

	/** How much $ playing the Treasure [card] makes right now. */
	fun coinValueOf(card: Card): Int {
		val base = baseCoinValueOf(card.def) ?: error("${card.def} isn't a Treasure")
		return modifiers<CoinValueChange>().fold(base) { soFar, modifier -> modifier.change(card, soFar) }
	}

	/**
	 * What the Treasure [card] makes in this game before anything changes it this turn: its
	 * printed $, or what a rule gives it (a Curse with Charlatan: $1). Null if it isn't a Treasure.
	 */
	fun baseCoinValueOf(card: CardDef): Int? =
		(card as? Treasure)?.coinValue
			?: rules.firstNotNullOfOrNull { (it as? GameRule.AlsoTreasure)?.takeIf { rule -> rule.card == card }?.coins }

	// ---- What cards are ----
	//
	// A card's types in this game: the printed ones, plus what the kingdom adds. Rules code asks
	// these, or [CardQueries] in card code, never `def.isType` or `def is Treasure`: a Curse with
	// Charlatan is a Treasure, but its definition isn't one. (`def is Treasure` is still right for
	// using a Treasure's own members.) Every copy of a card has the same types, though they can
	// change with whose turn it is (Inheritance); when an effect changes some copies only, the
	// [Card] versions are where that goes.

	/** [card]'s types in this game right now, in printed order ("Treasure–Curse"). */
	fun typesOf(card: CardDef): Set<CardType> {
		val lasting = lastingTypesOf(card)
		// Inheritance: on the turns of a player whose Estate token is out, every Estate is also a
		// Command Action. Its pile's types stay the printed ones (Rules § IV, "Split piles").
		if (card == Estate && estatesAreActions()) return CardType.inPrintedOrder(lasting + CardType.ACTION + CardType.COMMAND)
		// What abilities add for now (Capitalism's Treasures).
		val added = modifiers<TypeAdded>().filter { card in it.cards }.map { it.type }
		if (added.isEmpty()) return lasting
		return CardType.inPrintedOrder(lasting + added)
	}

	/**
	 * [card]'s types for the whole game, in printed order: as printed, with those a rule of this
	 * game adds (a Curse with Charlatan), but not those that come and go during it (Inheritance's
	 * Estates). What a remote player is told once, with [typesOf] telling them what's different now.
	 */
	fun lastingTypesOf(card: CardDef): Set<CardType> {
		val added = rules.mapNotNull { rule ->
			when (rule) {
				is GameRule.AlsoTreasure -> CardType.TREASURE.takeIf { rule.card == card }
				is GameRule.GlobalAbilities, is GameRule.Setup, is GameRule.PileOutsideSupply, is GameRule.ExtraKingdomPile,
				is GameRule.SupplyPileChoice, is GameRule.BoonsSetAside, is GameRule.ShuffledSupplyPile, is GameRule.Heirloom, is GameRule.BoonDeck,
				is GameRule.HexDeck, is GameRule.IncludeStates, is GameRule.IncludeArtifact -> null
			}
		}
		if (added.isEmpty()) return card.types
		return CardType.inPrintedOrder(card.types + added)
	}

	fun typesOf(card: Card): Set<CardType> = typesOf(card.def)

	fun isType(card: CardDef, type: CardType): Boolean = type in typesOf(card)

	fun isType(card: Card, type: CardType): Boolean = type in typesOf(card)

	/**
	 * Whether [card] can be played: an Action or Treasure as printed, or one by a rule (a Curse
	 * with Charlatan) or for now (an Estate, with an Estate token out).
	 */
	fun isPlayable(card: Card): Boolean = card.def is Playable || isType(card, CardType.TREASURE) || isType(card, CardType.ACTION)

	// ---- Where cards are ----

	fun zoneOf(card: Card): Zone? = locationOf(card)?.zone

	/**
	 * Who has [card] right now. Derived from where it is, never stored: when Masquerade passes a
	 * card to another player, its owner changes with no extra bookkeeping.
	 */
	fun ownerOf(card: Card): Player? = zoneOf(card)?.owner?.let(::player)

	/** A handle to [card] where it is now, for an effect that may want to move it later. */
	fun track(card: Card): Tracked =
		Tracked(card, locationOf(card) ?: error("$card is not in any zone"))

	/**
	 * A handle to [card] that has lost track of it from the start: its location is a new one
	 * that [locations] never holds. For a card played where it is (Band of Misfits playing a card
	 * from the Supply): it never entered play, so "this" can't be moved.
	 */
	internal fun lostTrackOf(card: Card): Tracked =
		Tracked(card, Location(zoneOf(card) ?: error("$card is not in any zone")))

	/** True if [tracked]'s card hasn't moved, been covered on a deck, or been shuffled since. */
	fun isTrackable(tracked: Tracked): Boolean = locationOf(tracked.card) === tracked.location

	// ---- Primitives ----

	/**
	 * Moves a tracked card. Does nothing and returns false if the game has lost track of it
	 * (the Stop-Moving rule).
	 *
	 * Only for moves that set nothing off: drawing, playing, putting a card somewhere. Gaining,
	 * trashing and discarding have routes of their own that raise occurrences, so a move to the
	 * trash, or for one of those reasons, is refused. Putting a card into a discard pile is
	 * fine: that isn't discarding it.
	 *
	 * [to] is a zone (its top), or a place in a deck: `deck.onBottom`, `deck.under(2)`. [together]
	 * is how many cards are being moved at once, this one included (see [GameEvent.Moved.together]).
	 */
	fun move(tracked: Tracked, to: Destination, reason: MoveReason = MoveReason.PUT, together: Int = 1, lastOfGroup: Boolean = together == 1): Boolean {
		require(to.zone !== trash && reason !in SETS_OFF_ABILITIES) {
			"Moving $tracked to $to ($reason) would set off abilities: use PlayerScope's gain, trash or discard"
		}
		return relocate(tracked, to, reason, together, lastOfGroup)
	}

	/**
	 * Moves [card] from wherever it is right now. Use this for a card that was just chosen or
	 * revealed. If an effect holds on to a card across other things happening, it should hold a
	 * [Tracked] and use the other overload.
	 */
	fun move(card: Card, to: Destination, reason: MoveReason = MoveReason.PUT, together: Int = 1, lastOfGroup: Boolean = together == 1): Boolean =
		move(track(card), to, reason, together, lastOfGroup)

	/**
	 * Moves [cards] to [to] as one move (a whole deck into a hand: Donate), as [move] does each:
	 * a move is still recorded for each card, since each is tracked and seen on its own, but all
	 * with the same [GameEvent.Moved.together], which the log tells as one move of that many.
	 * [cards] is copied first, so it can be the zone they're moved out of. Returns the cards moved.
	 */
	fun moveAll(cards: Iterable<Card>, to: Destination, reason: MoveReason = MoveReason.PUT): List<Card> {
		val moving = cards.toList()
		val last = moving.indexOfLast { isTrackable(track(it)) }
		return moving.filterIndexed { i, card -> move(card, to, reason, together = moving.size, lastOfGroup = i == last) }
	}

	/**
	 * Draws up to [count] cards. When the deck runs out, the discard pile is shuffled to form a
	 * new deck; if both are empty, drawing stops early. A −1 Card token on the deck
	 * ([MinusCardToken]) takes the first card's place. Cards that draw until the hand has so many
	 * (Library) draw one at a time, so the token costs them a draw and they go on, and one whose
	 * hand is full already doesn't draw and leaves it, as the rules say.
	 */
	suspend fun draw(player: Player, count: Int = 1): List<Card> {
		if (count < 1) return emptyList()
		// The −1 Card token is removed in place of the first card, before any shuffle.
		val token = player.extensions.get<MinusCardToken>()
		val toDraw = if (token != null && token.onDeck) {
			token.onDeck = false
			record(GameEvent.MinusTokenChanged(player.id, MinusToken.CARD, on = false))
			count - 1
		} else {
			count
		}
		if (toDraw == 0) return emptyList()
		return moveFromDeck(player, toDraw, player.hand, MoveReason.DRAW).also { drawn ->
			if (drawn.isNotEmpty()) record(GameEvent.Drew(player.id, drawn.size))
		}
	}

	/**
	 * Gains a [def] from the Supply to [to] (the player's discard pile by default).
	 * Returns the gained card, or null if no Supply pile has one available.
	 */
	@BypassesTriggers
	fun gain(player: Player, def: CardDef, to: Destination = player.discard): Card? {
		val card = pileToGainFrom(def)?.top ?: return null
		return gain(player, card, to)
	}

	/**
	 * Gains a particular card from wherever it is: the Supply, or the trash (Lurker).
	 * Returns the card, or null if it couldn't be moved.
	 */
	@BypassesTriggers
	fun gain(player: Player, card: Card, to: Destination = player.discard): Card? {
		val dest = if (to === player.discard) card.def.gainedInsteadOfDiscardPile(player) ?: to else to
		return card.takeIf { relocate(track(it), dest, MoveReason.GAIN) }
	}

	// A function marked @BypassesTriggers may call others marked with it: the mark is its consent.
	@BypassesTriggers
	fun trash(tracked: Tracked, together: Int = 1): Boolean = relocate(tracked, trash, MoveReason.TRASH, together)

	/**
	 * The pile a copy of [def] belongs to, in the Supply or outside it (Ferryman's pile, the
	 * Rewards), even if it's empty: where returning one puts it. Null for a card from no pile.
	 */
	fun homePileOf(def: CardDef): Zone? = supply.homePileOf(def) ?: nonSupplyHomes[def.name]

	/**
	 * The pile a card named [def] is gained from: its Supply pile, or else a pile outside the
	 * Supply with one on top. Since a 2019 erratum, a card that names the card it gains can gain
	 * it from outside the Supply (Bandit Camp's Spoils; Rats from Ferryman's pile): Rules § III,
	 * "Gaining a card". Null if there's none to take.
	 */
	fun pileToGainFrom(def: CardDef): Zone? =
		supply.pileFor(def) ?: nonSupplyPiles.values.firstOrNull { it.top?.def == def }

	/** The [def] that could be taken from a pile right now: the top of its pile, in the Supply or not. */
	private fun takeableCopyOf(def: CardDef): Card? = pileToGainFrom(def)?.top

	/** Whether [card] could be exchanged for [other] now: see [exchange]. */
	fun canExchange(card: Tracked, other: CardDef): Boolean =
		isTrackable(card) && homePileOf(card.card.def) != null && takeableCopyOf(other) != null

	/**
	 * Exchanges [card] for [other] (Trader; "Exchanging"): [card] goes back to the pile it belongs
	 * to, wherever it is, and an [other] comes from its pile to [player]'s discard pile. That isn't
	 * gaining or losing a card, so nothing triggers. It happens only if both can: [card] hasn't
	 * been lost track of and has a pile, and there's an [other] to take. Returns whether it did.
	 */
	fun exchange(player: Player, card: Tracked, other: CardDef): Boolean {
		if (!canExchange(card, other)) return false
		// Chosen before the return, so a Silver exchanged for a Silver takes the one below it.
		val taken = takeableCopyOf(other)!!
		move(card, homePileOf(card.card.def)!!, reason = MoveReason.RETURN)
		move(taken, player.discard, reason = MoveReason.EXCHANGE)
		return true
	}

	/**
	 * "Return this to its pile" (Spoils, Madman): puts [card] on top of the pile it belongs to,
	 * in the Supply or not, unless it has been lost track of. False if it has no pile, or wasn't
	 * returned.
	 */
	fun returnToPile(card: Tracked): Boolean {
		val pile = homePileOf(card.card.def) ?: return false
		return move(card, pile, reason = MoveReason.RETURN)
	}

	/** Puts [card] back on top of the Supply pile it belongs to. False if it has none, or can't be moved. */
	fun returnToSupply(card: Card): Boolean {
		val pile = supply.homePileOf(card.def) ?: return false
		return move(card, pile, reason = MoveReason.RETURN)
	}

	/**
	 * The bottom card of [player]'s deck, which stays where it is (Pearl Diver). If the deck is
	 * empty, the discard pile is shuffled to form one first, as for drawing. Null if both are empty.
	 */
	internal suspend fun bottomOfDeck(player: Player): Card? {
		refillDeckIfEmpty(player)
		return player.deck.bottom
	}

	/**
	 * The top card of [player]'s deck, which stays where it is, for an effect that then trashes
	 * or discards it (Swindler, Sea Hag). If the deck is empty, the discard pile is shuffled to
	 * form one first, as for drawing. Null if both are empty.
	 */
	internal suspend fun topOfDeck(player: Player): Card? {
		refillDeckIfEmpty(player)
		return player.deck.top
	}

	@BypassesTriggers
	fun trash(card: Card): Boolean = trash(track(card))

	/**
	 * Discards a card to the discard pile of whoever has it now. [together] is how many cards are
	 * being discarded at once, this one included (see [GameEvent.Moved.together]), and
	 * [lastOfGroup] whether it's the last of them ([GameEvent.Moved.lastOfGroup]). Its default, true
	 * only for a card discarded alone, is the safe one: a card of a group not said to be last is
	 * seen only by its owner, rather than by everyone.
	 */
	@BypassesTriggers
	fun discard(tracked: Tracked, together: Int = 1, lastOfGroup: Boolean = together == 1): Boolean {
		val owner = tracked.zone.owner ?: error("Can't discard $tracked: it's not in a player's zone")
		return relocate(tracked, player(owner).discard, MoveReason.DISCARD, together, lastOfGroup)
	}

	@BypassesTriggers
	fun discard(card: Card): Boolean = discard(track(card))

	// ---- Internals ----

	internal fun record(event: GameEvent) {
		log += event
		logDepths += depth
	}

	/**
	 * Moves up to [count] cards from the top of [player]'s deck to [to], one at a time. Drawing,
	 * revealing and looking at cards all work this way: when the deck runs out, the discard pile
	 * is shuffled to form a new one (cards already taken aren't included).
	 */
	internal suspend fun moveFromDeck(player: Player, count: Int, to: Zone, reason: MoveReason): List<Card> {
		val moved = mutableListOf<Card>()
		repeat(count) {
			if (player.deck.isEmpty()) {
				if (player.discard.isEmpty()) return moved
				shuffleDiscardIntoDeck(player)
			}
			val card = player.deck.top!!
			move(card, to, reason = reason)
			moved += card
		}
		return moved
	}

	/** Every move ends up here: [move] for the ones that set nothing off, the fenced-off primitives for the rest. */
	private fun relocate(tracked: Tracked, to: Destination, reason: MoveReason, together: Int = 1, lastOfGroup: Boolean = together == 1): Boolean {
		if (!isTrackable(tracked)) return false
		val from = tracked.zone
		val fromBottom = from is Deck && from.size > 1 && from.bottom == tracked.card
		val fromTop = from.visibility == Visibility.TOP_CARD && from.top == tracked.card
		check(from.remove(tracked.card)) { "$tracked was tracked but not found in its zone" }
		place(tracked.card, to)
		record(GameEvent.Moved(tracked.card, from, to.zone, reason, to.placement, fromBottom, fromTop, together, lastOfGroup))
		return true
	}

	/** Before taking a card from an empty deck: the discard pile is shuffled to form a new one. */
	private suspend fun refillDeckIfEmpty(player: Player) {
		if (player.deck.isEmpty() && !player.discard.isEmpty()) shuffleDiscardIntoDeck(player)
	}

	/** Puts [card] in a zone, and loses track of the cards it covers there (on top of a deck). */
	private fun place(card: Card, to: Destination) {
		val zone = to.zone
		val covered = zone.insert(card, to.placement)
		setLocation(card, Location(zone))
		for (other in covered) setLocation(other, Location(zone))
	}

	/** Creates a new physical card. Used by setup, and by tests to arrange a scenario. */
	internal fun createCard(def: CardDef, zone: Zone): Card {
		val card = Card(cards.size, def)
		cards += card
		cardKinds += def
		place(card, zone)
		return card
	}

	private suspend fun shuffleDiscardIntoDeck(player: Player) {
		val count = player.discard.size
		val onTop = whenShuffling(player, player.discard.toList())
		for (card in player.discard) {
			player.discard.remove(card)
			// Deck is optimized for insertion at the top
			player.deck.insert(card, Placement.Top)
		}
		shuffleDeck(player, onTop)
		record(GameEvent.Shuffled(player.id, count, onTop.size))
	}

	/**
	 * What [player] does "when shuffling" [cards] (Star Chart), before they're shuffled: which of them
	 * go on top afterwards, the last on top. Taking them out, shuffling the rest and putting them on
	 * top moves nothing anyone sees: it's all inside the deck.
	 */
	private suspend fun whenShuffling(player: Player, cards: List<Card>): List<Card> {
		val shuffle = Shuffle(cards)
		respondTo(Occurrence.Shuffling(player, shuffle))
		return shuffle.onTop.toList()
	}

	/**
	 * Puts [cards] into [player]'s deck and shuffles it (Inn's Actions from the discard pile). It
	 * shuffles even with no cards to add. Every card in the deck is lost track of.
	 */
	suspend fun shuffleIntoDeck(player: Player, cards: List<Card>) {
		moveAll(cards, player.deck)
		val onTop = whenShuffling(player, player.deck.toList())
		shuffleDeck(player, onTop)
		record(GameEvent.Shuffled(player.id, player.deck.size, onTop.size))
	}

	/** Shuffling loses track of every card in the deck. [onTop] go on top after, the last on top. */
	private fun shuffleDeck(player: Player, onTop: List<Card> = emptyList()) {
		player.deck.shuffle(random)
		for (card in onTop) {
			player.deck.remove(card)
			player.deck.insert(card, Placement.Top)
		}
		for (card in player.deck) setLocation(card, Location(player.deck))
	}

	private fun buildSupply(kingdom: List<KingdomPile>): Supply {
		val playerCount = players.size
		val victoryPileSize = if (playerCount == 2) 8 else 12
		val provincePileSize = when (playerCount) {
			2 -> 8
			3, 4 -> 12
			5 -> 15
			else -> 18
		}
		val sizes = linkedMapOf<CardDef, Int>(
			Copper to 60 - 7 * playerCount,
			Silver to 40,
			Gold to 30,
		)
		if (usesColonies) sizes[Platinum] = 12
		if (kingdom.any { it.printedCost.potions > 0 }) sizes[Potion] = 16
		sizes[Estate] = victoryPileSize
		sizes[Duchy] = victoryPileSize
		sizes[Province] = provincePileSize
		if (usesColonies) sizes[Colony] = if (playerCount == 2) 8 else 12
		sizes[Curse] = 10 * (playerCount - 1)
		val basic = sizes.map { (def, size) -> SupplyPile(def.name, def.types).also { pile -> repeat(size) { createCard(def, pile) } } }
		// After the Curses: the shuffled piles the cards in the game add (Ruins), dealt from all
		// their cards. The rest are left out of the game.
		val added = rules.filterIsInstance<GameRule.ShuffledSupplyPile>().map { rule ->
			cardKinds += rule.kinds
			val dealt = rule.kinds.flatMap { def -> List(rule.copiesOfEach) { def } }.shuffled(random).take(rule.size(playerCount))
			// The Ruins all have the same types, which are the pile's (Rules § IV, "Pile type and cost").
			SupplyPile(rule.name, rule.kinds.first().types, Visibility.TOP_CARD).also { pile -> dealt.forEach { createCard(it, pile) } }
		}
		val kingdomPiles = kingdom.sortedWith(compareBy({ it.printedCost.coins }, { it.name })).map { kingdomPile ->
			val visibility = if (kingdomPile.shuffled) Visibility.TOP_CARD else Visibility.EVERYONE
			cardKinds += kingdomPile.kinds // in the pile's order, not the order they're dealt in
			SupplyPile(kingdomPile.name, kingdomPile.types, visibility).also { pile -> dealt(kingdomPile).forEach { createCard(it, pile) } }
		}
		return Supply(basic + added + kingdomPiles)
	}

	/**
	 * What's in [pile] for this game, shuffled if it's shuffled at setup (Knights), bottom card
	 * first: the order to put them on the pile in, since a zone's top is its last card.
	 */
	private fun dealt(pile: KingdomPile): List<CardDef> =
		pile.deal(players.size).let { if (pile.shuffled) it.shuffled(random) else it }.asReversed()

	/** The types of the card [defs] are all copies of, or null if they're several different cards. */
	private fun typesOfOne(defs: List<CardDef>): Set<CardType>? = defs.distinct().singleOrNull()?.types

	private fun buildNonSupplyPiles(): Map<GameRule, NonSupplyPile> {
		val piles = linkedMapOf<GameRule, NonSupplyPile>()
		for (rule in rules) {
			when (rule) {
				is GameRule.PileOutsideSupply -> {
					val defs = rule.cards(players.size)
					piles[rule] = NonSupplyPile(rule.name, typesOfOne(defs)).also { pile -> defs.forEach { createCard(it, pile) } }
				}
				is GameRule.ExtraKingdomPile -> if (!rule.inSupply) {
					val kingdomPile = extraPiles.getValue(rule)
					val defs = dealt(kingdomPile)
					piles[rule] = NonSupplyPile(kingdomPile.name, typesOfOne(defs)).also { pile -> defs.forEach { createCard(it, pile) } }
				}
				is GameRule.AlsoTreasure, is GameRule.GlobalAbilities, is GameRule.Setup, is GameRule.ShuffledSupplyPile,
				is GameRule.SupplyPileChoice, is GameRule.BoonsSetAside, is GameRule.Heirloom, is GameRule.BoonDeck, is GameRule.HexDeck,
				is GameRule.IncludeStates, is GameRule.IncludeArtifact -> {}
			}
		}
		return piles
	}
}
