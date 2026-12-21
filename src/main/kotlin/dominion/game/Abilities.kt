package dominion.game

import kotlin.reflect.KClass

/*
 * Abilities that last: what a play sets up to work for a while (Lighthouse's protection, Bridge's
 * cost change, Monkey's +1 Card on each gain) or to happen later (Caravan's +1 Card next turn).
 * The rules call these ongoing abilities and later abilities. Here they're one thing, an
 * [Ability], kept in one place, [Abilities].
 *
 * What a card does while it's in play (Royal Seal) and what a card gives everyone for the whole
 * game (Footpad's draw, Embargo's tokens) are said the same way and are [Ability]s too, though
 * nothing sets them up: the game works them out from the cards in play and its rules whenever
 * it looks ([Game.abilitiesInEffect]). So everything that reads abilities reads all of them alike.
 *
 * An ability has two independent parts, which card code says separately: how long it lasts, its
 * [Lifetime], said once by a block (`untilNextTurn { … }`); and what it does, its [Behavior], said
 * by the function called inside the block (`protectFromAttacks()`). So the two combine freely.
 */

/**
 * How long an [Ability] lasts, whatever it does.
 *
 * A sealed interface works like an enum whose cases can be different classes. Most cases here
 * are `data object`s, single values like enum constants, but [WhileRemains] carries the card it
 * watches. A `when` over a `Lifetime` must cover every case, as for an enum.
 */
sealed interface Lifetime {
	/** Until the end of the turn it was set up in, whoever's turn that is (Merchant, Bridge, Treasury). */
	data object ThisTurn : Lifetime

	/**
	 * Until its owner's next turn starts, on anyone's turn (Lighthouse, Monkey, Corsair). It ends
	 * before anything else happens in that turn, so it doesn't cover it.
	 */
	data object UntilNextTurn : Lifetime

	/**
	 * While [card] stays where it is, across turns (Blockade: while the gained card is set
	 * aside). It doesn't end as its owner's turn starts, and it stops the moment the card moves,
	 * even mid-turn: Watchtower trashing the card Blockade gained ends it at once. Also what's
	 * printed on a card for while it's in play (Royal Seal): see [CardDef.whileInPlay].
	 */
	class WhileRemains(val card: Tracked) : Lifetime

	/**
	 * While any cards remain in [zone], across turns (Archive: the cards it set aside). It ends
	 * once the zone is empty, and a Duration it keeps in play then leaves in that turn's Clean-up.
	 */
	class WhileAnyIn(val zone: Zone) : Lifetime

	/**
	 * No time limit. For an ability that happens once, at a moment still to come (Caravan's start
	 * of next turn, Outpost's extra turn), it lasts until it has happened. A game rule's abilities
	 * have it too ([GameRule.GlobalAbilities]: Footpad's draw), and so do abilities for the rest of
	 * the game ([Play.forRestOfGame]: Champion).
	 */
	data object Unlimited : Lifetime

	/**
	 * During one extra turn still to come, and only then: [turn] is the handle
	 * [Play.takeExtraTurn] gave (Possession's abilities on the possessed turn). It works for
	 * none of the turns before, and ends with that turn, or once that turn won't happen (its
	 * condition failed, or the game ended).
	 */
	class DuringTurn(val turn: ExtraTurn) : Lifetime
}

/**
 * An extra turn still to come, from [Play.takeExtraTurn], to set up abilities for:
 * `during(extraTurn) { … }`. Only a handle: the turn may never be taken. It's the ability that
 * will give the turn, which the turn remembers ([TurnRecord.startedBy]) when it's taken.
 */
class ExtraTurn internal constructor(internal val ability: Ability, val taker: Player)

/**
 * What an [Ability] does while it lasts. As the rules describe ongoing abilities, it either
 * changes how something works ([Modifier]) or it triggers on occurrences ([Triggered]).
 */
sealed interface Behavior

/**
 * Changes how something works while it lasts. Nothing asks a modifier anything: the game reads
 * the ones in effect wherever that thing is worked out ([Game.modifiers]). A new kind of change
 * is a new class here, plus the place that reads it.
 */
sealed interface Modifier : Behavior

/**
 * The cards [which] allows cost $[amount] less (Bridge: $1, any card; Quarry: $2, Action cards).
 * For everyone. Data, not code, so it can say what it does. See [Game.costOf].
 */
class CostChange(val amount: Int, val which: CardSpec) : Modifier

/** Treasures make what [change] says, given the $ so far (Coppersmith). See [Game.coinValueOf]. */
class CoinValueChange(val change: (card: Card, value: Int) -> Int) : Modifier

/**
 * The bonuses the owner gets are what [change] says, given each bonus and its amount so far
 * (Snowy Village: +Actions become 0). Effects are immediate, so bonuses already given aren't
 * touched, only later ones. See [Turn.adjustBonus].
 */
class BonusChange(val change: (bonus: Bonus, amount: Int) -> Int) : Modifier

/** The owner can't buy [card] (Contraband), though they may still gain it other ways. See [Game.canBuy]. */
class BuyBan(val card: CardDef) : Modifier

/** The owner's Clean-up draws [count] cards instead of 5 (Outpost). */
class CleanUpDraw(val count: Int) : Modifier

/**
 * The owner's Clean-up draws [count] more cards than it would otherwise (Expedition): after
 * Outpost's 3, 3 more. Several add up.
 */
class CleanUpExtraDraw(val count: Int) : Modifier

/**
 * The owner can't buy the cards [which] allows, though they may still gain them other ways, and
 * buy Events: any card on Mission's extra turn, Action cards while Deluded. See [Game.canBuy].
 */
class CardBuyingBan(val which: CardSpec = AnyCard) : Modifier

/**
 * [controller] makes [controlled]'s decisions, and gains what they would gain instead of them
 * (Possession, the only card that does either). See [Game.controllerOf].
 */
class PlayerControl(val controlled: Player, val controller: Player) : Modifier

/** Attacks other players play don't affect the owner (Lighthouse). See [Game.isProtectedFromAttacks]. */
data object AttackProtection : Modifier

/**
 * [cards] are also of [type] while it lasts (Capitalism: Action cards with +$ in their text are
 * also Treasures, during its owners' turns). The cards are named, not picked by a spec: a spec
 * would ask the cards' types, which this changes. See [Game.typesOf].
 */
class TypeAdded(val type: CardType, val cards: Set<CardDef>) : Modifier

/**
 * The owner has a turn in an extra round after the game would end (Fleet). See [Game.isOver].
 */
data object TurnAfterGameEnds : Modifier

/**
 * The first card [which] allows that [player] plays on their own turn follows [instead], not its
 * own instructions (Enchantress: an Action gives +1 Card and +1 Action). Only what playing it
 * does: the play still counts, Reactions to an Attack still happen first, and what other
 * abilities do after it is played still happens. Several replace the same play once. See
 * [Turn.instructionsFor].
 */
class FirstPlayReplaced(val player: Player, val which: CardSpec, val instead: Instructions) : Modifier

/**
 * Each time the owner plays a card [which] allows, they first get +[amount] [bonus], before the
 * card does anything, and before other players react to it if it's an Attack (Champion: +1 Action
 * for each Action card). It's a bonus, so Snowy Village's "+Actions give nothing" applies to it.
 */
class PlayBonus(val which: CardSpec, val bonus: Bonus, val amount: Int) : Modifier

/**
 * Triggers on occurrences. The trigger window asks every ability in effect for a response to
 * each occurrence, and this decides whether the occurrence sets it off. Its responses must
 * resolve: "you may" is a question inside what it does (Sailor).
 */
sealed interface Triggered : Behavior {
	/** Whether it ends as it resolves (Caravan's +1 Card next turn), rather than lasting (Monkey). */
	val once: Boolean

	/**
	 * What [resolver] must do because [occurrence] set off [ability] (the ability with this
	 * behavior), made with [Ability.response]; or null if it didn't. The resolver isn't always
	 * the owner: it's whoever does what the ability says (Corsair's victim trashes their Silver).
	 */
	fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response?
}

/**
 * At the start of the owner's next turn, [effect] happens (Caravan's +1 Card), as a play of its
 * card in that turn, so bonuses work as usual. Once.
 */
class AtStartOfTurn(private val effect: suspend Play.() -> Unit) : Triggered {
	override val once = true

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (!ability.isOwnersNextTurnStarting(occurrence, resolver, game)) return null
		return ability.response(game) {
			game.record(GameEvent.LaterAbilityResolved(ability.owner.id, ability.card))
			game.loggedUnder { ability.resolveAsPlay(game, effect) }
		}
	}
}

/**
 * At the start of the owner's next turn, they do [effect]: for an ability with no card to play it
 * as, an Event's. With [first], before anything else that happens at the start of that turn
 * (Donate), at [Occurrence.TurnStartingFirst]. Once.
 */
class AtStartOfNextTurn(private val first: Boolean, private val effect: suspend TriggerScope.() -> Unit) : Triggered {
	override val once = true

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (!ability.isOwnersNextTurnStarting(occurrence, resolver, game, first)) return null
		return ability.resolvedBy(ability.owner, game) { effect() }
	}
}

/**
 * At the start of each of the owner's turns, [effect] happens, as a play of its card in that turn
 * (Hireling's +1 Card). Not once: it lasts as long as the ability does, for the rest of the game
 * unless its card is lost track of. Set up during the start of a turn (a Hireling played then), it
 * starts with that turn, since the window looks for responses again after each one resolves
 * (Rules § "Play a card at the start of your turn").
 */
class AtStartOfEachTurn(private val effect: suspend Play.() -> Unit) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.TurnStarting || occurrence.player != ability.owner || resolver != ability.owner) return null
		return ability.response(game) {
			game.record(GameEvent.LaterAbilityResolved(ability.owner.id, ability.card, eachTurn = true))
			game.loggedUnder { ability.resolveAsPlay(game, effect) }
		}
	}
}

/**
 * At the start of the owner's next turn, they play the ability's card, set aside until then
 * (Farmhands: see [PlayerScope.playAtStartOfNextTurn]). The card is the ability's [Ability.handle],
 * so it's what the player sees when ordering it among other start-of-turn abilities, and two
 * set-aside copies of one card resolve without asking. Once.
 *
 * It needs the card where it was set aside: if something has moved it, there's nothing to play.
 * Nothing ties it to the card that set it aside, which isn't a Duration (and wasn't played).
 */
data object PlayAtStartOfTurn : Triggered {
	override val once = true

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (!ability.isOwnersNextTurnStarting(occurrence, resolver, game)) return null
		val card = ability.handle
		return ability.response(game, needs = listOf(card)) {
			TriggerScope(game, ability.owner, ability).playNow(card)
		}
	}
}

/**
 * At the end of the owner's Buy phase (Treasury), [effect] happens as a play of its card again,
 * with the same handle to it: so if the card has left play since, "this" can't be moved. At the
 * end of each Buy phase while it lasts, since a Villa can make a turn have several (Cavalry 3:
 * "end-of-Buy phase abilities … can trigger several times in a turn"); Treasury put onto the
 * deck the first time can't be moved the second.
 */
class AtEndOfBuyPhase(private val effect: suspend Play.() -> Unit) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.BuyPhaseEnded || occurrence.player != ability.owner || resolver != ability.owner) return null
		return ability.response(game) { ability.resolveAsPlay(game, effect) }
	}
}

/**
 * At the start of the owner's Clean-up (Alchemist), [effect] happens as a play of its card
 * again, with the same handle to it, like [AtEndOfBuyPhase]. Once.
 */
class AtStartOfCleanUp(private val effect: suspend Play.() -> Unit) : Triggered {
	override val once = true

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.CleanUpStarting || occurrence.player != ability.owner || resolver != ability.owner) return null
		return ability.response(game) { ability.resolveAsPlay(game, effect) }
	}
}

/**
 * At the end of the turn, after Clean-up's draw, [doneBy] does [effect] (Possession: the
 * possessed player's trashed cards go to their discard pile). Once. See [OngoingScope.atEndOfTurn].
 */
class AtEndOfTurn(private val doneBy: Player, private val effect: suspend TriggerScope.() -> Unit) : Triggered {
	override val once = true

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.TurnEnding || resolver != doneBy) return null
		return ability.resolvedBy(doneBy, game) { effect() }
	}
}

/**
 * At the start of each of [player]'s Buy phases, before they play Treasures, they do [effect]
 * (Arena). Not once: a game rule's, every turn. See [OngoingScope.atStartOfEachBuyPhase].
 */
class AtStartOfEachBuyPhase(private val player: Player, private val effect: suspend TriggerScope.() -> Unit) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.BuyPhaseStarting || occurrence.player != player || resolver != player) return null
		return ability.resolvedBy(player, game) { effect() }
	}
}

/**
 * At the end of each of [player]'s Buy phases, they do [effect] (Pageant), after what they set up
 * for the end of this Buy phase (Treasury) or not, in the order they choose. Not once: a
 * Project's, every turn. See [OngoingScope.atEndOfEachBuyPhase].
 */
class AtEndOfEachBuyPhase(private val player: Player, private val effect: suspend TriggerScope.() -> Unit) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.BuyPhaseEnded || occurrence.player != player || resolver != player) return null
		return ability.resolvedBy(player, game) { effect() }
	}
}

/**
 * At the start of each of [player]'s turns, they do [effect] (Lost in the Woods). Not once: a
 * State's, or a game rule's, every turn. See [OngoingScope.atStartOfEachTurn].
 */
class AtStartOfEachTurnOf(private val player: Player, private val effect: suspend TriggerScope.() -> Unit) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.TurnStarting || occurrence.player != player || resolver != player) return null
		return ability.resolvedBy(player, game) { effect() }
	}
}

/**
 * At the end of each of [player]'s turns, after Clean-up's draw, they do [effect] (Baths). Not
 * once, unlike [AtEndOfTurn]. See [OngoingScope.atEndOfEachTurn].
 */
class AtEndOfEachTurn(private val player: Player, private val effect: suspend TriggerScope.() -> Unit) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.TurnEnding || occurrence.player != player || resolver != player) return null
		return ability.resolvedBy(player, game) { effect() }
	}
}

/**
 * Right after the turn it was set up in, whoever's that was: [taker] takes an extra turn, if
 * [condition] still holds then (see [Play.takeExtraTurn]). Every after-turn ability in today's cards
 * is an extra turn. Once. The turn remembers this ability, which is how abilities set up for it
 * ([Lifetime.DuringTurn]) know it's theirs.
 */
class AfterTurn(
	internal val taker: Player,
	private val condition: Game.(taker: Player) -> Boolean,
) : Triggered {
	override val once = true

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		// The game ends at the end of a turn, and then nothing set up for between turns happens.
		// So it doesn't trigger then, and checks again as it resolves: it may have triggered
		// before another one's extra turn, and the game ended during that turn.
		if (occurrence !is Occurrence.TurnEnded || resolver != ability.owner || game.isOver) return null
		return ability.response(game) {
			if (!game.isOver && game.condition(taker)) game.takeTurn(taker, extra = true, startedBy = ability)
		}
	}
}

/**
 * When [gainer] gains a card that [condition] picks out (and bought it, if [onlyIfBought]; from
 * [from], if given), [doneBy] does [effect]: the owner for Monkey's +1 Card, the gainer for
 * Blockade's Curse. Whoever does it resolves it, so that's who the window asks. If it
 * [movesGainedCard] (Sailor plays it), it needs that card where it was gained to. See
 * [OngoingScope.whenGains].
 */
class WhenGains(
	private val gainer: Player,
	private val condition: PlayerScope.(gained: Tracked) -> Boolean,
	private val doneBy: Player,
	private val movesGainedCard: Boolean,
	private val onlyIfBought: Boolean,
	private val from: Zone?,
	/** Only the next time (Charm): see [OngoingScope.whenGains]. */
	override val once: Boolean,
	private val effect: suspend TriggerScope.(gained: Tracked) -> Unit,
) : Triggered {

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.CardGained || occurrence.gainer != gainer || resolver != doneBy) return null
		if (onlyIfBought && !occurrence.bought) return null
		if (from != null && occurrence.from !== from) return null
		if (!PlayerScope(game, doneBy).condition(occurrence.gained)) return null
		val needs = if (movesGainedCard) listOf(occurrence.gained) else emptyList()
		return ability.resolvedBy(doneBy, game, needs) { effect(occurrence.gained) }
	}
}

/**
 * When [buyer] buys a card that [condition] picks out, they do [effect] (Talisman's copy, Goons'
 * VP, an Embargo token's Curse): after buying it, before gaining it. Both are given the purchase:
 * what was bought, from which pile, and what it cost then. See [OngoingScope.whenBuys].
 */
class WhenBuys(
	private val buyer: Player,
	private val condition: PlayerScope.(purchase: Occurrence.CardBought) -> Boolean,
	private val effect: suspend TriggerScope.(purchase: Occurrence.CardBought) -> Unit,
) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.CardBought || occurrence.buyer != buyer || resolver != buyer) return null
		if (!PlayerScope(game, buyer).condition(occurrence)) return null
		return ability.resolvedBy(buyer, game) { effect(occurrence) }
	}
}

/**
 * When [player] shuffles, they do [effect] with what's being shuffled, before it's shuffled (Star
 * Chart). See [OngoingScope.whenShuffling].
 */
class WhenShuffles(private val player: Player, private val effect: suspend TriggerScope.(shuffle: Shuffle) -> Unit) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.Shuffling || occurrence.player != player || resolver != player) return null
		return ability.resolvedBy(player, game) { effect(occurrence.shuffle) }
	}
}

/**
 * When a card that [condition] picks out is trashed, by anyone or only by [trasher], [doneBy] does
 * [effect] to it (Possession: the possessed player's cards are set aside; Tomb: +1 VP). See
 * [OngoingScope.whenTrashed] and [OngoingScope.whenTrashes].
 */
class WhenTrashed(
	private val trasher: Player?,
	private val condition: PlayerScope.(trashed: Tracked, from: Zone) -> Boolean,
	private val doneBy: Player,
	private val movesTrashedCard: Boolean,
	private val effect: suspend TriggerScope.(trashed: Tracked) -> Unit,
) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.CardTrashed || resolver != doneBy) return null
		if (trasher != null && occurrence.trasher != trasher) return null
		if (!PlayerScope(game, doneBy).condition(occurrence.trashed, occurrence.from)) return null
		val needs = if (movesTrashedCard) listOf(occurrence.trashed) else emptyList()
		return ability.resolvedBy(doneBy, game, needs) { effect(occurrence.trashed) }
	}
}

/**
 * When [discarder] discards a card that [condition] picks out, they do [effect] to it (Herbalist).
 * See [OngoingScope.whenDiscards].
 */
class WhenDiscards(
	private val discarder: Player,
	private val condition: PlayerScope.(discarded: Tracked, from: Zone) -> Boolean,
	private val movesDiscardedCard: Boolean,
	private val effect: suspend TriggerScope.(discarded: Tracked) -> Unit,
) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.CardDiscarded || occurrence.discarder != discarder || resolver != discarder) return null
		if (!PlayerScope(game, discarder).condition(occurrence.discarded, occurrence.from)) return null
		val needs = if (movesDiscardedCard) listOf(occurrence.discarded) else emptyList()
		return ability.resolvedBy(discarder, game, needs) { effect(occurrence.discarded) }
	}
}

/**
 * After [playedBy] plays a card that [condition] picks out, they do [effect] to that play: Corsair
 * makes its victim trash it, Merchant gives +$1. [condition] is the trigger condition, so plays it
 * doesn't pick out don't set the ability off at all. See [OngoingScope.afterPlays].
 */
class AfterPlays(
	private val playedBy: Player,
	private val condition: Play.() -> Boolean,
	private val effect: suspend Play.() -> Unit,
) : Triggered {
	override val once = false

	override fun responseTo(ability: Ability, occurrence: Occurrence, resolver: Player, game: Game): Response? {
		if (occurrence !is Occurrence.CardPlayed || resolver != playedBy) return null
		val play = occurrence.play
		if (play.player != playedBy || !play.condition()) return null
		return ability.response(game) {
			ability.resolveLogged(game, playedBy) { play.effect() }
		}
	}
}

/**
 * An ability that works for a while or happens later. See the top of this file.
 *
 * Most are set up by a play. Those belong to the game, kept in [Abilities], not to the card:
 * [card] is only where they came from. The others nothing sets up or keeps: what a card does
 * while it's in play (Royal Seal), and what a game rule gives each player (Footpad's draw). The
 * game works those out afresh each time it looks ([Game.abilitiesInEffect]), so they come and go
 * with the card or the rule's tokens. [owner] is who set it up or has it ("you" on the card),
 * not necessarily who resolves it.
 *
 * **Tied to cards** (2025 rule). A Duration's abilities that outlast the turn are tied to it: if
 * the play that set them up loses track of it (it left play, or never entered it), they still
 * work for the rest of that turn, but nothing after it. A throne-room also ties its replays'
 * abilities to itself ([alsoRequire]). Until then, they keep the Duration, and the throne-room
 * that played it, in play through Clean-up ([keepsInPlay]).
 *
 * **Its code mustn't keep the game.** What it does is card code, in lambdas kept until the
 * ability ends, and a Kotlin lambda keeps everything it uses from outside it in fields of its
 * own. If it uses a scope (`this@effect`, or `game` or `player` from the block around it), it
 * keeps that scope, and the scope holds the game. So each lambda is given what it needs when it
 * runs, as its receiver (a [Play], a [TriggerScope], a [PlayerScope] for [WhenGains]' condition)
 * or a parameter ([AfterTurn]'s taker), and should use only those and plain values (cards,
 * players, numbers). Tests catch one that doesn't (`assertNothingPointsBack`).
 */
class Ability internal constructor(
	val owner: Player,
	/**
	 * Its card, as the play that set it up had it: a later play of it can only move it while it's
	 * still there. For an ability no play set up, the card it's about (Farmhands' set-aside card),
	 * or the card in play it's printed on (Royal Seal). Null for a game rule's (an Embargo
	 * token's), which isn't any card's.
	 */
	internal val source: Tracked?,
	val lifetime: Lifetime,
	/** What it does while it lasts. */
	internal val does: Behavior,
	/**
	 * The number of the turn it was set up in ([TurnRecord.number]), the only one a
	 * [Lifetime.ThisTurn] ability works in. A number, not the turn itself, so nothing here holds
	 * the game's turns.
	 */
	private val setUpIn: Int,
	/**
	 * What it does, in the card's own words (its `Phrases`, worded by the phrasebook), for the status's
	 * "In effect" lines ("+1 VP per Action card gained"): only where its behavior is code, which can't say.
	 * Null when the behavior says it ([CostChange]), or the card's name is enough (Caravan's next turn).
	 */
	val about: CardText? = null,
	/** What it's called, which players choose it by: its card's name, or a rule's own ("Embargo token"). */
	val name: String = source?.card?.def?.name ?: error("An ability that isn't a card's needs a name"),
	/**
	 * For one worked out afresh each time it's looked for ([Game.abilitiesInEffect]), what makes it
	 * the same ability each time, so the trigger window counts it once per occurrence. Null for
	 * one kept in [Abilities], which is the same object all along.
	 */
	private val sameAs: SameAbility? = null,
	/** What asks any question this asks as it resolves: its card's definition, or what said it (a State, a Landmark). */
	internal val asker: CardShaped? = source?.card?.def,
) {
	/** Whether it's kept in [Abilities] (a play set it up), rather than worked out afresh each time. */
	internal val isKept: Boolean get() = sameAs == null

	/**
	 * [source], for what only a card's ability does: be played as its card ([resolveAsPlay]), or
	 * play it (Farmhands). `checkNotNull` gives its argument back, typed as not null, or fails
	 * with the message.
	 */
	internal val handle: Tracked get() = checkNotNull(source) { "$name isn't a card's ability" }

	/** The card that set this up, or has it printed. Only for a card's ability: see [handle]. */
	val card: Card get() = handle.card

	/** Cards that must stay where they were for this to go on after the current turn. */
	private val tiedTo = mutableListOf<Tracked>()

	/** Cards this keeps in play through Clean-up while it has a turn still to come. */
	private val keeps = mutableListOf<Tracked>()

	/** See [keeps]. Read-only from outside: a `List` can't be changed through it. */
	internal val keepsInPlay: List<Tracked> get() = keeps

	init {
		// `is` checks the type, and inside the `if` Kotlin knows lifetime is a WhileRemains, so
		// `.card` needs no cast. This is called a smart cast.
		if (lifetime is Lifetime.WhileRemains) tiedTo += lifetime.card
	}

	/**
	 * Whether [occurrence] is the start of a turn of the owner's after the one this was set up in,
	 * and [resolver] is the owner: what "at the start of your next turn" waits for. A card played
	 * at the start of a turn (Farmhands' set-aside card) is played during that turn's start, but
	 * what it sets up for the start of the next turn mustn't happen in this one (Rules § "Play a
	 * card at the start of your turn").
	 */
	internal fun isOwnersNextTurnStarting(occurrence: Occurrence, resolver: Player, game: Game, first: Boolean = false): Boolean {
		// `as?` is a cast that gives null instead of failing, like Python's `x if isinstance(x, T) else None`.
		val starting = if (first) (occurrence as? Occurrence.TurnStartingFirst)?.player else (occurrence as? Occurrence.TurnStarting)?.player
		return starting == owner && resolver == owner && game.currentTurnNumber != setUpIn
	}

	/** Ties this to [handle]'s card as well: once that's lost track of, this ends with the turn. */
	fun alsoRequire(handle: Tracked) {
		tiedTo += handle
	}

	/** Keeps [handle]'s card in play through Clean-up while this has a turn still to come. */
	internal fun keepInPlay(handle: Tracked) {
		keeps += handle
	}

	/**
	 * Whether it works right now. A this-turn ability only works in the turn it was set up in,
	 * and one lasting while a card remains stops the moment that card (or its Duration) is lost
	 * track of. The others work until they're ended, so one whose Duration was lost track of
	 * still works for the rest of the turn.
	 */
	internal fun isInEffect(game: Game): Boolean = when (lifetime) {
		Lifetime.ThisTurn -> game.currentTurnNumber == setUpIn
		is Lifetime.WhileRemains -> tiedTo.all(game::isTrackable)
		is Lifetime.DuringTurn -> game.isPlaying(lifetime.turn)
		is Lifetime.WhileAnyIn -> !lifetime.zone.isEmpty()
		Lifetime.UntilNextTurn, Lifetime.Unlimited -> true
	}

	/**
	 * Whether it goes on after this turn: it isn't for this turn only, nothing it's tied to has
	 * been lost track of, if it's for an extra turn, that turn is still to come (the ability
	 * that gives it hasn't happened yet), and if it's while cards remain somewhere, some do.
	 */
	internal fun outlastsThisTurn(game: Game): Boolean =
		lifetime != Lifetime.ThisTurn && tiedTo.all(game::isTrackable) &&
			(lifetime !is Lifetime.DuringTurn || lifetime.turn.ability in game.abilities) &&
			(lifetime !is Lifetime.WhileAnyIn || !lifetime.zone.isEmpty())

	/**
	 * Whether resolving it before or after a copy's makes no difference: it goes on after
	 * resolving, or it keeps nothing in play. A Duration's own later ability does keep it there,
	 * so which of two resolves first decides which card stays (two Outposts).
	 */
	internal val orderCantMatter: Boolean get() = (does as? Triggered)?.once != true || keeps.isEmpty()

	/** Whether it ends as it resolves ([Triggered.once]). */
	internal val happensOnce: Boolean get() = (does as? Triggered)?.once == true

	/** What [resolver] must do because [occurrence] set this off, or null if it didn't (or this isn't [Triggered]). */
	internal fun responseTo(occurrence: Occurrence, resolver: Player, game: Game): Response? =
		(does as? Triggered)?.responseTo(this, occurrence, resolver, game)

	/**
	 * A response that does [resolve] for this ability, ending it first if it happens once. Ending
	 * it first means nothing it sets off can set it off again. See [Response.needs] for [needs].
	 */
	internal fun response(game: Game, needs: List<Tracked> = emptyList(), resolve: suspend () -> Unit) =
		Response(
			source?.card, mandatory = true, needs = needs, ability = sameAs ?: this, label = name,
			orderCantMatter = orderCantMatter, asker = asker,
		) {
			if ((does as? Triggered)?.once == true) game.abilities.remove(this)
			resolve()
		}

	/**
	 * A response in which [by] resolves this: the log says so, then [by] does [effect], in their
	 * [TriggerScope]. What most triggered behaviors do. See [response] for [needs].
	 */
	internal fun resolvedBy(by: Player, game: Game, needs: List<Tracked> = emptyList(), effect: suspend TriggerScope.() -> Unit) =
		response(game, needs) {
			resolveLogged(game, by) { TriggerScope(game, by, this).effect() }
		}

	/**
	 * Logs that [by] resolves this, naming its card. A rule's (an Embargo token's) logs nothing of
	 * its own: what it does (the Curse gained) says enough.
	 */
	internal fun recordResolved(game: Game, by: Player) {
		if (source != null) game.record(GameEvent.OngoingAbilityResolved(by.id, source.card))
	}

	/** Logs that [by] resolves this ([recordResolved]), then runs [block], logged under that line if there's one. */
	internal suspend fun resolveLogged(game: Game, by: Player, block: suspend () -> Unit) {
		recordResolved(game, by)
		if (source != null) game.loggedUnder { block() } else block()
	}

	/** Runs [effect] as a play of this ability's card, in its owner's turn. */
	internal suspend fun resolveAsPlay(game: Game, effect: suspend Play.() -> Unit) {
		val turn = game.currentTurn?.takeIf { it.player == owner } ?: error("$card's ability resolved outside $owner's turn")
		// A value of a function type with a receiver is called like an extension function.
		Play(turn, card, handle).effect()
	}
}

/**
 * Every ability set up and not yet ended, whoever set it up: the one place they're kept, and the
 * only code that changes the list. Plays add to it ([Play.atStartOfNextTurn], [Play.untilNextTurn]
 * and the rest); turns end what they should ([endAtStartOfTurn], [endOfTurn]). The game reads
 * them, with the abilities of cards in play and of its rules, through [Game.abilitiesInEffect].
 *
 * Like everything else the game keeps, it holds no reference to the game, so what needs to know
 * where cards are is handed it. That includes the code inside each ability: see [Ability].
 */
class Abilities internal constructor() {
	private val all = mutableListOf<Ability>()

	internal fun add(ability: Ability) {
		all += ability
	}

	/** Ends [ability] now: it happened once, or ended itself ("once this turn": Sailor). */
	internal fun remove(ability: Ability) {
		all.remove(ability)
		spent.remove(ability)
	}

	/**
	 * Once-only abilities that have triggered and not resolved yet: "the next time" has come, so
	 * nothing else can set them off (two Charms on one gain). See [Game.respondTo].
	 */
	private val spent = mutableSetOf<Ability>()

	/** Marks [ability] as triggered ([spent]). False if it already was, in a window still open. */
	internal fun spend(ability: Ability): Boolean = spent.add(ability)

	/** Its window has closed: whatever of [abilities] didn't resolve (it couldn't) can trigger again. */
	internal fun unspend(abilities: List<Ability>) {
		spent.removeAll(abilities.toSet())
	}

	internal fun isSpent(ability: Ability): Boolean = ability in spent

	/** Every ability working right now, oldest first. */
	internal fun inEffect(game: Game): List<Ability> = all.filter { it.isInEffect(game) }

	/**
	 * Whether [ability] hasn't ended, working right now or not. An `operator fun contains` is
	 * what `ability in abilities` calls.
	 */
	internal operator fun contains(ability: Ability): Boolean = ability in all

	/** Every one not yet ended, working right now or not, oldest first (the console's status). */
	internal fun toList(): List<Ability> = all.toList()

	/** Whether there are none at all, working or not. */
	internal fun isEmpty(): Boolean = all.isEmpty()

	/** At the very start of [player]'s turn, before anything else: what they set up until then ends. */
	internal fun endAtStartOfTurn(player: Player) {
		all.removeAll { it.owner == player && it.lifetime == Lifetime.UntilNextTurn }
	}

	/**
	 * At the very end of a turn: what was for this turn ends, and so does whatever was tied to a
	 * card that's been lost track of. Everyone's, not just the turn player's.
	 */
	internal fun endOfTurn(game: Game) {
		all.removeAll { !it.outlastsThisTurn(game) }
	}

	/**
	 * The cards in [player]'s play area that stay there through Clean-up: those that abilities with
	 * a turn still to come keep there (Durations, and throne-rooms that played them). Only while
	 * the card is still where it was when it was played: one that left play and came back is a
	 * new play, and isn't kept by the old one's abilities.
	 */
	internal fun keptInPlay(game: Game, player: Player): Set<Card> =
		all.filter { it.outlastsThisTurn(game) }
			.flatMap { it.keepsInPlay }
			.filter { game.isTrackable(it) && it.zone === player.inPlay }
			.mapTo(HashSet()) { it.card }
}

/**
 * Every ability working right now, whatever it came from: those set up and kept in [Abilities],
 * oldest first; then what's printed on each player's cards in play ([CardDef.whileInPlay]); then
 * what the game's rules give each player ([GameRule.GlobalAbilities]); then what each player's
 * tokens on Supply piles do ([PileTokens]); then what each player's States do ([State.whileHeld]).
 * The trigger window asks these
 * for responses, and [modifiers] reads them, so an ability works the same way wherever it's from.
 *
 * The last three kinds aren't kept anywhere: they're worked out now, from where the cards and
 * tokens are and what the rules say, so a card's abilities work exactly while it's in play, and a
 * rule's and a token's follow the tokens.
 */
internal fun Game.abilitiesInEffect(): List<Ability> {
	val printed = players.flatMap { player ->
		player.inPlay.flatMap { card ->
			val here = track(card)
			// `with(card.def)` makes the card's definition a receiver, so its member extension
			// `whileInPlay` can be called on the scope, as the window calls a Trigger's methods.
			abilitiesSaid(player, here, Lifetime.WhileRemains(here), card.def.name, from = card, asker = card.def) { with(card.def) { whileInPlay() } }
		}
	}
	// A `Map` can be gone through as entries, and `(rule, card)` takes each entry apart.
	// What a rule came from, as something that can ask (Mountain Pass): a Kingdom card, an Event or a Landmark.
	// `filterIsInstance` keeps the ones of a type: a split pile (Knights) isn't one card.
	val sources = (kingdom + extraPiles.values).filterIsInstance<CardShaped>() + events + landmarks + projects
	val fromRules = rulesFrom.flatMap { (rule, source) ->
		if (rule !is GameRule.GlobalAbilities) emptyList()
		else players.flatMap { player ->
			abilitiesSaid(player, null, Lifetime.Unlimited, rule.name ?: source, from = rule, asker = sources.find { it.name == source }, say = rule.setUp)
		}
	}
	// Each player's tokens on Supply piles, from where they are now (Pathfinding, Ferry, Plan).
	val fromTokens = players.flatMap { player ->
		player.extensions.get<PileTokens>()?.placed.orEmpty().flatMap { (token, pile) ->
			abilitiesSaid(player, null, Lifetime.Unlimited, token.label, from = token) { pileTokenAbility(token, pile) }
		}
	}
	// The States each player has (Deluded, Lost in the Woods), as they hold them now.
	val fromStates = players.flatMap { player ->
		player.states.flatMap { state ->
			abilitiesSaid(player, null, Lifetime.Unlimited, state.name, from = state, asker = state) { with(state) { whileHeld() } }
		}
	}
	// The Artifacts, from whoever has each now (Flag, Key).
	val fromArtifacts = artifacts.flatMap { artifact ->
		val holder = holderOf(artifact) ?: return@flatMap emptyList()
		abilitiesSaid(holder, null, Lifetime.Unlimited, artifact.name, from = artifact, asker = artifact) { with(artifact) { whileHeld() } }
	}
	// The Projects, for each player with a cube on one (Barracks, Canal).
	val fromProjects = projects.flatMap { project ->
		ownersOf(project).flatMap { owner ->
			abilitiesSaid(owner, null, Lifetime.Unlimited, project.name, from = project, asker = project) { with(project) { forOwners() } }
		}
	}
	return abilities.inEffect(this) + printed + fromRules + fromTokens + fromStates + fromArtifacts + fromProjects
}

/**
 * The abilities [say] says for [owner], worked out now ([Game.abilitiesInEffect]). [from] is what
 * they come from (the card in play, or the rule): with each one's subject, its kind and its place
 * among that subject's of that kind ([SameAbility]), it makes the same ability each time they're
 * worked out, for as long as [say] says the same ones of each kind for each subject, in the same
 * order. None may happen just once.
 */
private fun Game.abilitiesSaid(
	owner: Player,
	source: Tracked?,
	lifetime: Lifetime,
	name: String,
	from: Any,
	asker: CardShaped? = null,
	say: OngoingScope.() -> Unit,
): List<Ability> {
	val found = mutableListOf<Ability>()
	// How many have been said so far of each kind for each subject. `::class` gets a value's class,
	// as Java's getClass() does; a Pair of the two is the key.
	val saidFor = mutableMapOf<Pair<Any?, KClass<*>>, Int>()
	val now = currentTurnNumber ?: 0
	OngoingScope(this, owner, lifetime) { does, about, subject ->
		// "Once" works by taking the ability out of [Abilities] as it resolves, and this one was
		// never put in, so it would happen every time instead.
		check((does as? Triggered)?.once != true) { "$name: an ability worked out afresh each time can't happen just once" }
		val kind = does::class
		val index = saidFor.getOrDefault(subject to kind, 0)
		saidFor[subject to kind] = index + 1
		found += Ability(owner, source, lifetime, does, now, about, name, sameAs = SameAbility(from, owner, subject, kind, index), asker = asker)
	}.say()
	return found
}

/**
 * What makes an ability worked out afresh the same one each time: what it comes from (the card
 * in play, or the rule), whose it is, the subject it was said for ([OngoingScope.concerning]),
 * its kind (its [Behavior]'s class: a when-gain ability, a cost change), and its place among
 * those of its kind said for that subject.
 *
 * Its place is the one part that depends on what else is said: an ability that comes and goes
 * (Canal's, only during its owner's turns) shifts the place of each one of its kind said after
 * it. Of other kinds, it shifts none, so a cost change coming and going can't make a when-gain
 * ability look new. A trigger that comes and goes would make the later triggers of its kind look
 * new to a trigger window (resolving them again for an occurrence they'd already answered), so
 * it's said after the others of its kind, or inside [OngoingScope.concerning] for a subject of
 * its own.
 *
 * A `data class` gets `equals` and `hashCode` written from the properties in its constructor, so
 * two made separately with the same values are equal, which is what the trigger window's lookups
 * need. (`Triple` is one too, but its parts have no names.)
 */
internal data class SameAbility(val from: Any, val owner: Player, val subject: Any?, val kind: KClass<*>, val index: Int)

/**
 * The [T] modifiers in effect right now, oldest first; only [owner]'s, if given.
 *
 * Kotlin forgets type arguments when the program runs, so an ordinary function couldn't check
 * `as? T`. An `inline` function is copied into each call site, where T is known, and `reified`
 * says to use it there: `modifiers<CostChange>()` checks for CostChange.
 */
internal inline fun <reified T : Modifier> Game.modifiers(owner: Player? = null): List<T> =
	abilitiesInEffect().filter { owner == null || it.owner == owner }.mapNotNull { it.does as? T }

/** Whether an ability makes [player] unaffected by other players' Attacks right now (Lighthouse). */
internal fun Game.isProtectedFromAttacks(player: Player): Boolean = modifiers<AttackProtection>(player).isNotEmpty()

/**
 * What one play of a card left behind. [played] is the card as that play tracked it, so a card
 * that plays another and then moves it moves it only if it's still where the play left it:
 * Procession trashes the card it played twice, unless it left play when played. [laterAbilities]
 * is what a Duration set up that's tied to it: its own abilities, not those of cards it played in
 * turn. A throne-room looks at these to know whether to stay in play, and ties its replays'
 * abilities to itself (see [Play.playAsThroneRoom]).
 */
class PlayOutcome internal constructor(val played: Tracked, val laterAbilities: List<Ability>)
