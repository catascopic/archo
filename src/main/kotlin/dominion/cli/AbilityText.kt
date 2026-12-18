package dominion.cli

import dominion.game.Ability
import dominion.game.AfterPlays
import dominion.game.AfterTurn
import dominion.game.AtEndOfBuyPhase
import dominion.game.AtEndOfEachTurn
import dominion.game.AtEndOfTurn
import dominion.game.AtStartOfCleanUp
import dominion.game.AtStartOfEachBuyPhase
import dominion.game.AtStartOfEachTurnOf
import dominion.game.AtStartOfEachTurn
import dominion.game.AtStartOfNextTurn
import dominion.game.AtStartOfTurn
import dominion.game.AttackProtection
import dominion.game.Bonus
import dominion.game.BonusChange
import dominion.game.BuyBan
import dominion.game.CardBuyingBan
import dominion.game.CleanUpDraw
import dominion.game.CleanUpExtraDraw
import dominion.game.CoinValueChange
import dominion.game.CostChange
import dominion.game.FirstPlayReplaced
import dominion.game.Game
import dominion.game.GameRule
import dominion.game.Lifetime
import dominion.game.Modifier
import dominion.game.Phrasebook
import dominion.game.PlayAtStartOfTurn
import dominion.game.PileTokens
import dominion.game.PlayBonus
import dominion.game.PlayerControl
import dominion.game.SupplyPile
import dominion.game.WhenBuys
import dominion.game.WhenDiscards
import dominion.game.WhenGains
import dominion.game.WhenTrashed
import dominion.game.cardToken
import dominion.game.pluralOf
import dominion.game.possessive
import dominion.game.token

/**
 * The status's "In effect" lines, in rich text (`{card:Bridge}`, `{player:1}`), the same for everyone: the whole
 * game's rules, then what this turn's cards keep (War Chest's names), then the abilities set up, oldest first.
 * Everyone's, since another player's can matter to you (Lighthouse, Corsair). Players are always named, the one
 * looking too (a client shows its own player's name its own way), so no line needs a "you" to agree with.
 */
internal fun inEffect(game: Game): List<String> =
	game.rulesFrom.mapNotNull { (rule, source) -> describe(rule, source) } +
		game.currentTurn?.extensions?.shown().orEmpty().map { "This turn: ${it.capitalized()}" } +
		game.abilities.toList().map(::describe)

/**
 * One line for a rule [source] (a Kingdom pile's or an Event's name) brings to the whole game, or null for one that isn't worth a line:
 * a setup, done before the first turn, or a pile, which the Supply listing shows.
 */
internal fun describe(rule: GameRule, source: String): String? {
	val what = when (rule) {
		is GameRule.AlsoTreasure -> "${pluralOf(rule.card.token)} are also Treasures that make \$${rule.coins}"
		is GameRule.GlobalAbilities -> Phrasebook.say(rule.about)
		is GameRule.Setup, is GameRule.PileOutsideSupply, is GameRule.ExtraKingdomPile, is GameRule.SupplyPileChoice, is GameRule.BoonsSetAside, is GameRule.ShuffledSupplyPile,
		is GameRule.Heirloom, is GameRule.BoonDeck, is GameRule.HexDeck, is GameRule.States -> null
	}
	// `?.let { }` runs the block only when `what` isn't null; otherwise the result is null.
	return what?.let { "All game: ${it.capitalized()} (${cardToken(source)})" }
}

/**
 * One line of the status for [ability], in rich text: when it works, what it does, and whose card it came from.
 * "This turn: Cards cost $1 less (Alice's Bridge)", "Until Bob's next turn: Attacks don't affect Bob (Bob's
 * Lighthouse)", "At the start of Alice's next turn: Alice's Caravan".
 *
 * Only what it does can need the card's own words ([Ability.about]: its `Phrases`), where its behavior is a
 * lambda. The rest comes from the ability: when it works from its lifetime and kind, and what it
 * does from its behavior where that's data (a cost reduction, a ban), or else the card's name.
 */
internal fun describe(ability: Ability): String {
	val card = "${ability.owner.possessive} ${cardToken(ability.name)}"
	val what = ability.about?.let(Phrasebook::say) ?: whatItDoes(ability)
	return when {
		what == null -> "${whenItWorks(ability)}: $card"
		// The card is the one to play (Farmhands' set-aside card), so it's named once.
		ability.does == PlayAtStartOfTurn -> "${whenItWorks(ability)}: ${what.capitalized()}"
		else -> "${whenItWorks(ability)}: ${what.capitalized()} ($card)"
	}
}

/**
 * When it works. Abilities that happen at a moment say the moment; the others, which work for a
 * while, say how long.
 *
 * Neither `when` here has an `else`: each names every case, so a new kind of ability or lifetime
 * won't compile until it's worded. `is Modifier` covers all of those at once, and the triggered
 * kinds are listed one by one. Kotlin follows a sealed interface down into sealed interfaces
 * inside it to check that every case is covered.
 */
private fun whenItWorks(ability: Ability): String {
	val whose = ability.owner.possessive
	val lifetime = ability.lifetime
	return when (ability.does) {
		is AtStartOfTurn, PlayAtStartOfTurn -> "At the start of $whose next turn"
		is AtStartOfNextTurn -> "At the start of $whose next turn"
		is AtStartOfEachTurn ->
			if (lifetime is Lifetime.WhileAnyIn) "At the start of each of $whose turns, while cards remain ${lifetime.zone.name}"
			else "At the start of each of $whose turns"
		is AtStartOfEachTurnOf -> "At the start of each of $whose turns"
		is AtStartOfEachBuyPhase -> "At the start of each of $whose Buy phases"
		is AtEndOfBuyPhase -> "At the end of $whose Buy phase"
		is AtStartOfCleanUp -> "At the start of $whose Clean-up"
		is AtEndOfTurn ->
			if (lifetime is Lifetime.DuringTurn) "At the end of ${lifetime.turn.taker.possessive} extra turn"
			else "At the end of this turn"
		is AtEndOfEachTurn -> "At the end of each of $whose turns"
		is AfterTurn -> "After this turn"
		is Modifier, is WhenGains, is WhenBuys, is WhenDiscards, is WhenTrashed, is AfterPlays -> when (lifetime) {
			Lifetime.ThisTurn -> "This turn"
			Lifetime.UntilNextTurn -> "Until $whose next turn"
			is Lifetime.WhileRemains -> "While the ${lifetime.card.card.token} stays where it is"
			is Lifetime.DuringTurn -> "During ${lifetime.turn.taker.possessive} extra turn"
			is Lifetime.WhileAnyIn -> "While cards remain ${lifetime.zone.name}"
			Lifetime.Unlimited -> "From now on"
		}
	}
}

/** What it does, where its behavior can say; null where that's code, which only [Ability.about] can word. */
private fun whatItDoes(ability: Ability): String? {
	val owner = ability.owner
	return when (val does = ability.does) {
		AttackProtection -> "Attacks don't affect ${owner.token}"
		is CostChange -> "${does.which.noun(plural = true)} cost \$${does.amount} less"
		is BuyBan -> "${owner.token} can't buy ${does.card.token}"
		is CleanUpDraw -> "${owner.possessive} Clean-up draws ${does.count} cards"
		is CleanUpExtraDraw -> "${owner.possessive} Clean-up draws ${does.count} more cards"
		is CardBuyingBan -> "${owner.token} can't buy ${does.which.noun(plural = true)}"
		is PlayBonus -> "${owner.token} gets ${bonusText(does.bonus, does.amount)} before each ${does.which.noun(plural = false)} they play"
		is PlayerControl -> "${does.controller.token} makes ${does.controlled.possessive} decisions"
		is AfterTurn -> "${does.taker.token} takes an extra turn"
		PlayAtStartOfTurn -> "play ${cardToken(ability.name)}"
		is CoinValueChange, is BonusChange, is FirstPlayReplaced, is AtStartOfTurn, is AtStartOfNextTurn, is AtStartOfEachTurn, is AtEndOfBuyPhase, is AtStartOfCleanUp, is AtEndOfTurn,
		is AtStartOfEachBuyPhase, is AtStartOfEachTurnOf, is AtEndOfEachTurn, is WhenGains, is WhenBuys, is WhenDiscards, is WhenTrashed, is AfterPlays -> null
	}
}

/** Whose Adventures tokens are on [pile], for the Supply listing, in rich text: "{player:0}'s +1 Card token". */
internal fun pileTokenNotes(game: Game, pile: SupplyPile): List<String> = game.players.flatMap { player ->
	player.extensions.get<PileTokens>()?.on(pile).orEmpty().map { "${player.possessive} ${it.label}" }
}

/** "+1 Action", "+2 Cards", "+\$1". */
private fun bonusText(bonus: Bonus, amount: Int): String = when (bonus) {
	Bonus.COINS -> "+\$$amount"
	Bonus.CARDS -> "+$amount Card${if (amount == 1) "" else "s"}"
	Bonus.ACTIONS -> "+$amount Action${if (amount == 1) "" else "s"}"
	Bonus.BUYS -> "+$amount Buy${if (amount == 1) "" else "s"}"
}

/** `replaceFirstChar` changes only the first character, here to a capital: "you can't" to "You can't". */
internal fun String.capitalized() = replaceFirstChar { it.uppercaseChar() }
