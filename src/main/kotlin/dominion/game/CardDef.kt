package dominion.game

/**
 * Dominion's card types, declared as they came into the game: the Base set's, then each later
 * set's in turn.
 *
 * The order they're printed in on a card is another one, kept in a list of its own
 * ([PRINTED_ORDER]): "Action–Duration–Attack" (Blockade), "Action–Attack–Knight–Victory" (Dame
 * Josephine), "Victory–Reaction" (Tunnel). It isn't the order they came in, nor is Victory always
 * last, but every card printed with several types agrees on one order. Use [inPrintedOrder] to
 * order some.
 */
enum class CardType(private val label: String) {
	// The Base set's.
	ACTION("Action"),
	TREASURE("Treasure"),
	VICTORY("Victory"),
	CURSE("Curse"),
	ATTACK("Attack"),

	/** From Seaside, but as common as the Base set's. */
	DURATION("Duration"),

	/** In the Base set too (Moat), and after Victory: "Victory–Reaction" (Tunnel). */
	REACTION("Reaction"),

	/** Cornucopia: Tournament's cards, in the Prize pile outside the Supply. */
	PRIZE("Prize"),

	/** Dark Ages: a pile every player gains from with Looters (Cultist). */
	RUINS("Ruins"),

	/** Dark Ages: what starts the game instead of the Estates (Hovel), after Reaction: "Reaction–Shelter". */
	SHELTER("Shelter"),

	/** Dark Ages: puts the Ruins pile in the game (Cultist). */
	LOOTER("Looter"),

	/** Empires: cards that gather VP tokens on their own pile (Temple). No rules of its own. */
	GATHERING("Gathering"),

	/** Dark Ages: the ten different cards of the Knights pile, before Victory: "Action–Attack–Knight–Victory". */
	KNIGHT("Knight"),

	/** Adventures (Distant Lands, a preview), before Victory: "Action–Reserve–Victory". */
	RESERVE("Reserve"),

	/** Adventures: exchanged for the next card in its line when discarded from play (Page), after Attack: "Action–Attack–Traveller". */
	TRAVELLER("Traveller"),

	/** The 2019 errata: plays other cards, and can't play Commands itself, so it can't loop (Band of Misfits). */
	COMMAND("Command"),

	/** Cornucopia and Guilds' 2nd edition: Joust's cards, in the Reward pile outside the Supply. */
	REWARD("Reward"),

	/** Empires: the cards in the Castles pile, which some Castles count. Printed after Victory: "Treasure–Victory–Castle". */
	CASTLE("Castle"),

	/**
	 * Nocturne: played in the Night phase, after the Buy phase (Monastery). Not an Action, so
	 * nothing that's about Actions touches it. Printed after Action and before Duration:
	 * "Action–Night–Attack" (Werewolf), "Night–Duration" (Ghost Town).
	 */
	NIGHT("Night"),

	/** Nocturne: the three cards Exorcist can gain (Imp, Ghost, Will-o'-Wisp), printed last: "Night–Duration–Spirit". */
	SPIRIT("Spirit"),

	/**
	 * Nocturne: the three cards Necromancer's setup puts in the trash (Zombie Apprentice, Zombie
	 * Mason, Zombie Spy). They belong to no pile. Printed last: "Action–Zombie".
	 */
	ZOMBIE("Zombie"),

	/**
	 * Nocturne: a card a Kingdom card puts in every starting deck instead of a Copper (Pasture),
	 * belonging to no pile. See [GameRule.Heirloom]. Printed last: "Treasure–Victory–Heirloom".
	 */
	HEIRLOOM("Heirloom"),

	/**
	 * Nocturne: cards that receive Boons (Bard), which bring the Boon deck into the game. Printed
	 * last: "Treasure–Attack–Fate" (Idol).
	 */
	FATE("Fate"),

	/**
	 * Nocturne: cards that give out Hexes (Skulk), which bring the Hex deck, and the States the Hexes
	 * give, into the game. Printed last: "Action–Night–Attack–Doom" (Werewolf).
	 */
	DOOM("Doom");

	override fun toString() = label

	/** Where this type is printed on a card: before the types with a higher one. See [PRINTED_ORDER]. */
	val precedence: Int get() = PRINTED_ORDER.indexOf(this)

	companion object {
		/**
		 * Every type, in the order they're printed on a card. A new type goes in its place here too
		 * (Night between Treasure and Duration). In the companion object, rather than given to each entry, because an entry
		 * can't refer to the ones declared after it.
		 */
		private val PRINTED_ORDER = listOf(
			ACTION, TREASURE, NIGHT, DURATION, ATTACK, TRAVELLER, RESERVE, KNIGHT, VICTORY, CASTLE, CURSE,
			REACTION, COMMAND, PRIZE, REWARD, RUINS, SHELTER, LOOTER, GATHERING, SPIRIT, ZOMBIE,
			HEIRLOOM, FATE, DOOM,
		)

		init {
			check(PRINTED_ORDER.toSet() == entries.toSet() && PRINTED_ORDER.size == entries.size) {
				"PRINTED_ORDER must list every card type once"
			}
		}

		/** [types] in the order they're printed on a card. */
		fun inPrintedOrder(types: Iterable<CardType>): Set<CardType> = types.sortedBy { it.precedence }.toCollection(LinkedHashSet())
	}
}

/**
 * The immutable definition of a card: its printed name, cost and rules.
 *
 * There is exactly one `CardDef` per card name, usually a Kotlin `object`. The physical copies
 * in a game are [Card]s that point at their definition, so two Silvers
 * share one `CardDef` but are still distinct objects.
 *
 * What a card can *do* comes from the capability interfaces it implements ([Action],
 * [Treasure], [Victory], [AttackReaction], …). A card can combine any of them, the way
 * Dominion's types combine. [types] is derived from those interfaces plus any purely
 * descriptive [extraTypes] (Attack, Curse, …), so the two can never disagree.
 */
abstract class CardDef(
	override val name: String,
	/** The $ in the printed cost. */
	coins: Int,
	vararg extraTypes: CardType,
	/**
	 * Whether a Potion is part of the cost (Alchemy: Golem costs $4 and a Potion). A parameter
	 * after a `vararg` can only be given by name: `potion = true`.
	 */
	potion: Boolean = false,
	/** The Debt in the cost (Empires: City Quarter costs 8 Debt and no $; Fortune $8 and 8 Debt). Given by name too: `debt = 8`. */
	debt: Int = 0,
) : CardShaped {
	/**
	 * The cost printed on the card, $, Potion and Debt. The three come to the constructor
	 * separately, so that a card is declared as it reads (`CardDef("Familiar", 3, potion =
	 * true)`), and are kept as one [Cost]: the parameters have no `val`, so they're only for
	 * making this. Rules code should ask `game.costOf(card)` instead, which applies cost changes
	 * (Bridge, Highway, …) to the $; this is only its starting point.
	 */
	val printedCost: Cost = Cost(coins, if (potion) 1 else 0, debt)

	val types: Set<CardType> by lazy {
		val found = buildSet {
			if (this@CardDef is Action) add(CardType.ACTION)
			if (this@CardDef is Treasure) add(CardType.TREASURE)
			if (this@CardDef is Night) add(CardType.NIGHT)
			if (this@CardDef is Victory) add(CardType.VICTORY)
			if (this@CardDef is AttackReaction || this@CardDef is GainReaction) add(CardType.REACTION)
			addAll(extraTypes)
		}
		CardType.inPrintedOrder(found)
	}

	/**
	 * Whether this card has [type] as printed. In a game, ask the game instead
	 * (`game.isType(card, type)`, or `card.isTreasure` in card code): what's in the kingdom can
	 * add types (Charlatan makes Curses Treasures).
	 */
	fun isType(type: CardType) = type in types

	/**
	 * Whether the printed cost is one of [coins] and has no Potion or Debt in it: "costing $2 or
	 * $3" is `printedCostIn(2..3)`, which a card costing $2P isn't. For setup, which looks at the
	 * cards themselves (Young Witch's Bane); in a game, costs change (Bridge), so ask the game instead.
	 */
	fun printedCostIn(coins: IntRange): Boolean = printedCost.onlyCoinsIn(coins)

	/**
	 * What this card costs before anything else changes it: the printed cost, unless the card's
	 * own text changes it (Peddler: less in a Buy phase). Inside, `this` answers questions about
	 * the game. Rules code asks `game.costOf(card)`, which starts here, then applies the changes
	 * in effect (Bridge), then rounds up to 0.
	 */
	open fun CardQueries.ownCost(): Int = printedCost.coins

	/**
	 * Whether the scope's player may buy this right now, cost aside (Grand Market: not with a
	 * Copper in play). Gaining it some other way is still allowed. Rules code asks
	 * `game.canBuy(player, card)`.
	 */
	open fun PlayerScope.mayBuyThis(): Boolean = true

	/**
	 * Where this card goes when [gainer] gains it to their discard pile, if somewhere else (Nomad
	 * Camp: their deck). Only the discard pile is replaced: a gain that names another place wins,
	 * and when-gain abilities can still move it afterwards. It isn't a when-gain ability, just
	 * where the card goes, so nothing responds to it ("Gain to your hand/deck").
	 */
	open fun gainedInsteadOfDiscardPile(gainer: Player): Destination? = null

	/**
	 * What this card does while it's in play, said as a play says abilities that last
	 * (`whenGains`, `whenBuys`): Royal Seal lets each card you gain then go onto your deck.
	 * Inside, `player` is whoever has it in play. Nothing sets these up:
	 * the game works them out from the cards in play whenever it looks ([Game.abilitiesInEffect]),
	 * so they work exactly while the card is in play. Once one has triggered, though, it still
	 * resolves after the card leaves (the Mint gained trashes Royal Seal first).
	 *
	 * Say here only which abilities there are. What sets each one off goes in its condition,
	 * which is checked as it's asked: worked out here, it would be stale by then. None can happen
	 * just once, or end itself (`endThisAbility`): nothing keeps them, so there's nothing to end.
	 */
	open fun OngoingScope.whileInPlay() {}

	override fun toString() = name
}

/**
 * Something a card changes for the whole game, wherever the cards it's about are, when it's in
 * the game. See [KingdomPile.inGamesUsingThis]. More kinds will come with the cards that need them
 * (Hexes for the Doom cards).
 */
sealed interface GameRule {
	/**
	 * [card] is also a Treasure that makes [coins] when played (Charlatan: Curses make $1). It
	 * keeps its other types and abilities; playing it just makes its $.
	 */
	data class AlsoTreasure(val card: CardDef, val coins: Int) : GameRule

	/**
	 * What the card's "Setup:" says, done once as the game is set up, before anyone's first hand
	 * is dealt (Trade Route: a token on each Victory pile). Inside, `this` is the game.
	 */
	class Setup(private val setUp: Game.() -> Unit) : GameRule {
		internal fun Game.runSetup() = setUp()
	}

	/**
	 * Abilities that aren't any card's, which the card gives every player for the whole game
	 * (Footpad's draw, Embargo's tokens). [setUp] says them as a play says abilities that last
	 * (`whenGains`, `whenBuys`), with `player` as each player in turn. Like a card's abilities
	 * while in play ([CardDef.whileInPlay]), they're worked out afresh whenever the game looks, so
	 * they can follow the game as it is: one per Embargo token. The game tells one from the next by
	 * what it's said for and its place among those, so say each thing's abilities inside
	 * `concerning(it)` (Embargo: `concerning(pile)`), always in the same order: then another
	 * thing's coming or going changes nothing for the rest. As with [CardDef.whileInPlay], none can
	 * happen just once. Read the game without changing it here (`extensions.get<T>()`, not
	 * `getOrPut`): the game looks often, on every cost.
	 *
	 * [name] is what a player chooses them by among other abilities, by default the card's name.
	 * [about] says what they do, in the card's own words, for the status's "In effect" lines.
	 */
	class GlobalAbilities(
		val about: CardText,
		internal val name: String? = null,
		internal val setUp: OngoingScope.() -> Unit,
	) : GameRule

	/**
	 * A pile of non-Kingdom cards outside the Supply (Joust's Rewards): [cards] says what's in it
	 * for a game of so many players. Only a card that says to gain from it can (Rules § III,
	 * "Gaining a card"), and it never counts as an empty Supply pile. Cards find it with
	 * `game.pile(rule)`. Several cards can use one pile: each names the same rule.
	 */
	class PileOutsideSupply(val name: String, val cards: (players: Int) -> List<CardDef>) : GameRule {
		/** A pile of [size] copies of [card], named after it: Spoils's pile of 15 Spoils. */
		constructor(card: CardDef, size: Int) : this(card.name, { List(size) { card } })

		override fun toString() = name
	}

	/**
	 * A pile of non-Kingdom cards added to the Supply by the cards that use it (Dark Ages' Ruins,
	 * for the Looters): [copiesOfEach] of each of [kinds], shuffled, of which the top [size] for a
	 * game of so many players make the pile, and the rest are left out of the game. Only its top
	 * card is ever seen (Rules § IV, "Split piles"). Otherwise it's a Supply pile like any other:
	 * it can be bought from, and counts when it's empty. Its cards belong to it, though none is
	 * named after it. Cards gain from it with `gainFrom(rule)`.
	 */
	class ShuffledSupplyPile(
		val name: String,
		val kinds: List<CardDef>,
		val copiesOfEach: Int,
		val size: (players: Int) -> Int,
	) : GameRule {
		override fun toString() = name
	}

	/**
	 * "Setup: choose an unused Kingdom card pile costing $2 or $3": [allows] says which piles
	 * can be chosen, by what's printed on their Randomizers (Young Witch's Bane: costing $2 or $3;
	 * later Approaching Army's: an Attack). With [inSupply] the pile is added to the Supply (the Bane);
	 * without, it's put outside it, where only a card that says so gains from it (Ferryman). The
	 * game is told which pile was chosen when it's created ([Game]'s `extraPiles`,
	 * chosen at random by [dominion.cli.chooseExtraPiles]); cards ask `game.cardChosenFor(rule)`.
	 * That pile is in the game, so its own setup happens too (Rules § I, "Special setup").
	 */
	class ExtraKingdomPile(val name: String, val inSupply: Boolean, val allows: (KingdomPile) -> Boolean) : GameRule {
		override fun toString() = name
	}

	/**
	 * "Setup: choose a Supply pile" (Obelisk: an Action pile): [allows] says which of the Supply's
	 * piles can be chosen. Unlike [ExtraKingdomPile] it adds no pile: the choice is among those the
	 * game has (the Ruins too), so it's made by name, once the Supply is built. The game is told the
	 * choice when it's created ([Game]'s `pileChoices`), and a card asks `game.pileChosenFor(rule)`;
	 * when nothing is chosen, the card's own setup can pick at random. Unlike an extra pile, a choice
	 * is optional, so a game needs none to be made.
	 */
	class SupplyPileChoice(val name: String, val allows: (SupplyPile) -> Boolean) : GameRule {
		override fun toString() = name
	}

	/**
	 * "Setup: set aside [count] Boons" (Druid): normally the top ones of the shuffled Boons. The
	 * game can be told which to set aside instead ([Game]'s `boonChoices`), by their names, as
	 * many as [count] or fewer, and the rest are the top ones; a card asks `game.boonsChosenFor(rule)`.
	 */
	class BoonsSetAside(val name: String, val count: Int) : GameRule {
		override fun toString() = name
	}

	/**
	 * "Heirloom: [card]" (Nocturne: Shepherd's Pasture): every player starts with [card] instead of
	 * one of their 7 Coppers (Rules § I, "Special setup"). An Heirloom belongs to no pile, as a
	 * Shelter doesn't, so nothing can return or exchange one. A `data class`, so two rules for the
	 * same card are one.
	 */
	data class Heirloom(val card: CardDef) : GameRule

	/**
	 * The Boon deck (Nocturne): [boons], shuffled face down, which "receive a Boon" takes from. The
	 * Fate type brings it (Rules § I, "Special setup"). See [BoonPlaces].
	 */
	class BoonDeck(val boons: List<Boon>) : GameRule {
		override fun toString() = "Boons"
	}

	/**
	 * The Hex deck (Nocturne): [hexes], shuffled face down, which "receive a Hex" takes from. The
	 * Doom type brings it (Rules § I, "Special setup"). See [HexPlaces].
	 */
	class HexDeck(val hexes: List<Hex>) : GameRule {
		override fun toString() = "Hexes"
	}

	/**
	 * [states] are kept available, for the game's cards to give out (Rules § I, "Special setup"):
	 * the Doom type brings Deluded/Envious and Miserable/Twice Miserable, and Fool Lost in the Woods.
	 * Nothing is set up: a State is taken as it's needed ([PlayerScope.takeState]).
	 */
	class States(val states: List<State>) : GameRule {
		override fun toString() = "States"
	}

	/**
	 * [artifact] is kept available, for the game's cards to give out (Renaissance: Flag Bearer
	 * brings the Flag, and Border Guard brings Lantern and Horn, one rule each). Nothing is set
	 * up: nobody has it until a card gives it ([PlayerScope.takeArtifact]).
	 *
	 * Inside `GameRule`, a plain `Artifact` would mean this class itself, so the Artifact it
	 * brings is named in full.
	 */
	class Artifact(val artifact: dominion.game.Artifact) : GameRule {
		override fun toString() = "$artifact"
	}
}

/** A card that does something when played: Actions and Treasures. */
interface Playable {
	/**
	 * What happens when this card is played. Inside, `this` is the [Play]: everything the card
	 * can do (`plusCards(3)`, `gain(Silver)`, `attack { … }`, …) is available without a prefix.
	 */
	suspend fun Play.effect()
}

interface Action : Playable

/**
 * A Night card (Nocturne): played in the Night phase, after the Buy phase, as many as you like,
 * using no Action. Playing one is like playing any other card. A card can be an Action and a
 * Night card at once (Werewolf), and then it's both in every phase (Rules § IV, "Night cards").
 */
interface Night : Playable

interface Treasure : Playable {
	/**
	 * The $ value printed on the card. It's declared rather than written into [effect] so that
	 * other cards can change it (Envious: "Silver and Gold make $1 this turn"; Coppersmith).
	 */
	val coinValue: Int

	/** What most Treasures do. Treasures with more to them (Bank, Venture) override this. */
	override suspend fun Play.effect() {
		produceCoins()
	}
}

/** Anything worth VP at the end of the game: Victory cards, but also Curses. */
interface Scored {
	/**
	 * The VP printed on the card, for cards worth a fixed amount (Estate: 1, Curse: -1). Cards
	 * whose worth depends on something else override [worth] instead.
	 */
	val victoryPoints: Int get() = 0

	/**
	 * What [card], one copy of this card, is worth to the [player] who has it. Inside,
	 * `this` is the scope: all that player's cards and where they are (Gardens counts them,
	 * Distant Lands checks where it is).
	 */
	fun ScoringScope.worth(card: Card): Int = victoryPoints
}

/** A card with the Victory type. */
interface Victory : Scored

/**
 * A card with an ability that responds to something happening: a Reaction in hand (Moat,
 * Watchtower), or an ability of the card the occurrence is about ("when you gain this": Border
 * Village). A card's abilities while in play (Royal Seal) aren't said here, but as abilities that
 * last: see [CardDef.whileInPlay].
 *
 * The trigger window ([respondTo]) asks each player's cards in hand and in play,
 * and the cards the occurrence is about, for the response they offer right now. There's one
 * method per kind of occurrence, each offering nothing by default, so a card overrides only the
 * ones it cares about. Inside, it decides whether it applies: whose occurrence, and where the
 * card has to be.
 *
 * Each method is about [card], one copy of this card, and the scope's player. It's called again
 * every time anything in the window resolves, and says whether the ability triggers *now*, from
 * the current state. Once a once-only response has been offered, though, its ability has
 * triggered, and the window keeps it on offer until it resolves, whatever the method says later.
 * What it can still do then goes in [Response.needs]: a when-trash ability that takes the card
 * back (Fortress) has nothing left to do once something else has moved it. A Reaction revealed
 * from hand isn't once-only, so it's
 * offered only while the method offers it: a Moat isn't offered once you're protected, a
 * Watchtower once the gained card has moved. A card with a choice to make (Watchtower: trash
 * it, or put it onto your deck) makes it inside its one [Response].
 *
 * Adding a kind of occurrence means adding a method here, and a branch in the window that the
 * compiler insists on.
 */
interface Trigger {
	/** Another player (or this one) has just played an Attack, which hasn't done anything yet. */
	fun PlayerScope.onAttackPlayed(occurrence: Occurrence.AttackPlayed, card: Card): Response? = null

	/**
	 * A card has just been played and has resolved (Royal Carriage, Coin of the Realm: "after you
	 * play an Action card"). After each play: Throne Room's two plays are two of these.
	 */
	fun PlayerScope.onCardPlayed(occurrence: Occurrence.CardPlayed, card: Card): Response? = null

	/** Someone has just bought a card, and hasn't gained it yet (for "when you buy this"). */
	fun PlayerScope.onCardBought(occurrence: Occurrence.CardBought, card: Card): Response? = null

	/** Someone has just gained a card, which is where it was gained to. */
	fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? = null

	/**
	 * Someone has just trashed a card (Fortress: "when you trash this"; Market Square: "when one
	 * of your cards is trashed"). If one effect trashed several, they're all in the trash by now.
	 */
	fun PlayerScope.onCardTrashed(occurrence: Occurrence.CardTrashed, card: Card): Response? = null

	/**
	 * Someone has just discarded a card (Tunnel: "when you discard this"; Alchemist: "when you
	 * discard this from play"). If one effect discarded several, they're all discarded by now.
	 */
	fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: Card): Response? = null

	/** Someone has just revealed cards, [card] perhaps among them (Patron: "when something causes you to reveal this"). */
	fun PlayerScope.onCardsRevealed(occurrence: Occurrence.CardsRevealed, card: Card): Response? = null

	/**
	 * A turn is starting. (Durations don't need this: what they set up is asked for separately.
	 * It's for cards that do something at the start of every turn while somewhere.)
	 */
	fun PlayerScope.onTurnStarting(occurrence: Occurrence.TurnStarting, card: Card): Response? = null

	/** A player's Buy phase is ending (Wine Merchant: "at the end of your Buy phase"). */
	fun PlayerScope.onBuyPhaseEnded(occurrence: Occurrence.BuyPhaseEnded, card: Card): Response? = null
}

/**
 * A Reaction revealed from hand when another player plays an Attack (Moat, Diplomat). This is
 * a convenience: it writes [Trigger.onAttackPlayed] for you from [canReveal] and [reactToAttack].
 * Cards that leave the hand to react (Beggar, Guard Dog, Horse Traders) are plain [Trigger]s:
 * they can't be used again for the same Attack, and don't protect.
 */
interface AttackReaction : Trigger {
	/** Whether this can be revealed right now. Diplomat needs a hand of 5 or more cards. */
	fun PlayerScope.canReveal(attack: Play): Boolean = true

	/** Called after the player reveals this card. Return true to be unaffected by [attack]. */
	suspend fun PlayerScope.reactToAttack(attack: Play): Boolean

	override fun PlayerScope.onAttackPlayed(occurrence: Occurrence.AttackPlayed, card: Card): Response? {
		val attack = occurrence.attack
		return if (player != attack.player && card in hand && canReveal(attack)) {
			// A Reaction can be revealed again and again (Secret Chamber), so it isn't once only.
			Response(card, oncePerOccurrence = false) {
				reveal(card)
				if (reactToAttack(attack)) attack.protect(player)
			}
		} else {
			null
		}
	}
}

/**
 * "When another player plays an Attack card, you may first play this from your hand" (Guard Dog,
 * Caravan Guard): a Reaction that plays itself (Rules § "Reaction that plays itself"). It's
 * played before the Attack does anything, uses no Action, and is discarded in that turn's
 * Clean-up, unless it's a Duration with something still to come. Several can be played against
 * one Attack, one drawn by another included. It doesn't protect its player.
 */
interface PlaysItselfOnAttack : Trigger {
	/** "From your hand": so it needs to be still there when it resolves, as Pirate does. */
	override fun PlayerScope.onAttackPlayed(occurrence: Occurrence.AttackPlayed, card: Card): Response? =
		if (occurrence.attack.player != player && card in hand) {
			val inHand = game.track(card)
			Response(card, needs = listOf(inHand)) { playNow(inHand) }
		} else {
			null
		}
}

/**
 * A Reaction revealed from hand when its owner gains a card (Watchtower). A convenience like
 * [AttackReaction], for [Trigger.onCardGained]. Inside, `this` is the gaining player's scope.
 */
interface GainReaction : Trigger {
	/**
	 * Whether this can be revealed right now. By default, while the gained card is still where
	 * it was gained to: once something has moved it, revealing couldn't do anything.
	 */
	fun PlayerScope.canReveal(gained: Tracked): Boolean = game.isTrackable(gained)

	/** Called after the player reveals this card. */
	suspend fun PlayerScope.reactToGain(gained: Tracked)

	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? {
		// In hand when asked: so a Watchtower gained to the hand can react to its own gain.
		if (player != occurrence.gainer || card !in hand || !canReveal(occurrence.gained)) return null
		return Response(card, oncePerOccurrence = false) {
			reveal(card)
			reactToGain(occurrence.gained)
		}
	}
}

/**
 * A card you may overpay for when you buy it: its cost is printed with a "+" ("$4+", Herald),
 * which nothing else that looks at its cost sees. How much is chosen while paying, before it's
 * bought; its overpay ability, [whenOverpaid], is then a when-gain ability for the gain that
 * buying it leads to, and only if something was overpaid. Gaining it any other way gives none
 * (Rules § IV, "Overpaying").
 */
interface Overpay : Trigger {
	/**
	 * Whether the overpay ability moves this card (Infirmary plays itself). Then once something
	 * else has moved it (Watchtower), it can't, so it isn't offered. As [WhenGainThis.movesThis].
	 */
	val overpayMovesThis: Boolean get() = false

	/** The overpay ability. Inside, `this` is the buyer's scope, [card] is this card, and [overpaid], as a cost ("$2", "$0P": a Potion can be overpaid too), isn't $0. */
	suspend fun PlayerScope.whenOverpaid(card: Tracked, overpaid: Cost)

	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? =
		if (occurrence.gained.card == card && occurrence.gainer == player && occurrence.overpaid != Cost.ZERO) {
			val gained = occurrence.gained
			val overpaid = occurrence.overpaid
			Response(card, mandatory = true, needs = if (overpayMovesThis) listOf(gained) else emptyList()) {
				whenOverpaid(gained, overpaid)
			}
		} else {
			null
		}
}

/**
 * A card with a "when you gain this" ability (Mint, Border Village). A convenience like
 * [GainReaction]: it writes [Trigger.onCardGained] for you, which gets three things right that
 * are easy to miss. Only the player who gained this card resolves it: the window asks every
 * player about the gained card. It must happen unless it's [optional]. And it happens wherever
 * the card is now (Watchtower may have trashed it first), unless it moves the card itself
 * ([movesThis]).
 */
interface WhenGainThis : Trigger {
	/**
	 * Whether the ability moves this card and does nothing else (Berserker plays it). Then once
	 * something else has moved it, the ability can't do anything, so it isn't offered. Not Villa:
	 * moved first, it stays, but its +1 Action and going back to the Action phase still happen. An interface can't
	 * hold a value, so this is a getter with a default; a card changes it with
	 * `override val movesThis = true`.
	 */
	val movesThis: Boolean get() = false

	/**
	 * Whether the whole ability is a "you may" (Trail: "you may play it"): then it's a response
	 * the player may decline, as Moat is. Most must happen, so the default is false. One whose
	 * "may" is a choice inside it, where choosing nothing declines (Farmhands, Inn, Souk), isn't
	 * optional here: that would ask twice.
	 */
	val optional: Boolean get() = false

	/** The ability. Inside, `this` is the gaining player's scope, and [card] is this card. */
	suspend fun PlayerScope.whenGainThis(card: Tracked)

	override fun PlayerScope.onCardGained(occurrence: Occurrence.CardGained, card: Card): Response? {
		if (occurrence.gained.card != card || player != occurrence.gainer || !occurrence.itsWhenGainTriggers) return null
		val gained = occurrence.gained
		return Response(card, mandatory = !optional, needs = if (movesThis) listOf(gained) else emptyList()) {
			whenGainThis(gained)
		}
	}
}

/**
 * A card with a "when you discard this" ability (Tunnel, Weaver). A convenience like
 * [WhenGainThis], for [Trigger.onCardDiscarded]: only the player who discarded this card resolves
 * it, and only for this card. It's never offered in anyone's Clean-up: every such card says
 * "other than in Clean-up", and the rules say it of them all ("When you discard this"). An
 * ability "when you discard this from play" (Alchemist) is another kind, which works in Clean-up.
 * Every one says "you may", so by default it's [optional].
 */
interface WhenDiscardThis : Trigger {
	/** As for [WhenGainThis.movesThis]: playing it moves it (Weaver), so then it needs to be where it was discarded. */
	val movesThis: Boolean get() = false

	/** As for [WhenGainThis.optional], but true by default: every one we have says "you may". */
	val optional: Boolean get() = true

	/** The ability. Inside, `this` is the discarding player's scope, and [card] is this card. */
	suspend fun PlayerScope.whenDiscardThis(card: Tracked)

	override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: Card): Response? {
		if (occurrence.discarded.card != card || player != occurrence.discarder || isCleanUp) return null
		val discarded = occurrence.discarded
		return Response(card, mandatory = !optional, needs = if (movesThis) listOf(discarded) else emptyList()) {
			whenDiscardThis(discarded)
		}
	}
}

/**
 * A card with a "when you discard this from play" ability that has to happen (Capital: +6 Debt).
 * Unlike [WhenDiscardThis], it works in Clean-up, which is when such cards are usually discarded,
 * and only for a discard from play, by the player who discards it. It's the discard that does
 * it, not the play: a Capital played twice (Crown) still gives Debt once, and one taken out of play
 * before Clean-up (Mint, Counterfeit) gives none. As for [WhenGainThis], it needs nothing of the
 * card afterwards, so another ability moving it first (Herbalist) doesn't stop it.
 */
interface WhenDiscardThisFromPlay : Trigger {
	/** The ability. Inside, `this` is the discarding player's scope, and [card] is this card. */
	suspend fun PlayerScope.whenDiscardThisFromPlay(card: Tracked)

	override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: Card): Response? {
		val discarded = occurrence.discarded
		if (discarded.card != card || player != occurrence.discarder || occurrence.from !== inPlay) return null
		return Response(card, mandatory = true) { whenDiscardThisFromPlay(discarded) }
	}
}

/**
 * A Traveller (Adventures: Page, Peasant, and the upgrades in their lines): "When you discard this
 * from play, you may exchange it for [upgrade]". From play only, in Clean-up or not, and only by
 * the player who discards it. It's offered only while the exchange could happen: the card is
 * still in the discard pile it went to (another when-discard ability that moved it first means it
 * can't be exchanged), and there's an [upgrade] in its pile ("Exchanging"). Exchanging isn't
 * gaining, so nothing triggers.
 */
interface Traveller : Trigger {
	/** What this is exchanged for: the next card in its line (Page's Treasure Hunter). */
	val upgrade: CardDef

	override fun PlayerScope.onCardDiscarded(occurrence: Occurrence.CardDiscarded, card: Card): Response? {
		val discarded = occurrence.discarded
		if (discarded.card != card || player != occurrence.discarder || occurrence.from !== inPlay) return null
		if (!game.canExchange(discarded, upgrade)) return null
		return Response(card, needs = listOf(discarded)) { exchange(discarded, upgrade) }
	}
}

/**
 * A card with a "when you trash this" ability (Nomads). A convenience like [WhenGainThis], for
 * [Trigger.onCardTrashed]: only the player who trashed this card resolves it, even if it wasn't
 * theirs (trashed from the Supply by Lurker, it's still you who trashed it, as for Fortress). As
 * for gains, most must happen, so it isn't [optional] by default, and it works in Clean-up too.
 */
interface WhenTrashThis : Trigger {
	/** As for [WhenGainThis.movesThis]: whether it moves this card out of the trash (Fortress). */
	val movesThis: Boolean get() = false

	/** As for [WhenGainThis.optional]. */
	val optional: Boolean get() = false

	/** The ability. Inside, `this` is the trashing player's scope, and [card] is this card. */
	suspend fun PlayerScope.whenTrashThis(card: Tracked)

	override fun PlayerScope.onCardTrashed(occurrence: Occurrence.CardTrashed, card: Card): Response? {
		if (occurrence.trashed.card != card || player != occurrence.trasher) return null
		val trashed = occurrence.trashed
		return Response(card, mandatory = !optional, needs = if (movesThis) listOf(trashed) else emptyList()) {
			whenTrashThis(trashed)
		}
	}
}

/**
 * A card that does the same thing when you gain it and when you trash it (Nomads, Rocks,
 * Crumbling Castle): one ability, [whenGainOrTrashThis], for both. Neither moves the card or is a
 * "you may". Both interfaces it extends declare [movesThis] and [optional], so a card with both
 * would have to say them again; this says them once.
 */
interface WhenGainOrTrashThis : WhenGainThis, WhenTrashThis {
	override val movesThis: Boolean get() = false
	override val optional: Boolean get() = false

	/** The ability. Inside, `this` is the scope of whoever gained or trashed it, and [card] is this card. */
	suspend fun PlayerScope.whenGainOrTrashThis(card: Tracked)

	override suspend fun PlayerScope.whenGainThis(card: Tracked) = whenGainOrTrashThis(card)

	override suspend fun PlayerScope.whenTrashThis(card: Tracked) = whenGainOrTrashThis(card)
}
