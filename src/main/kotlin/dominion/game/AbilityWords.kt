package dominion.game

/**
 * What this ability does, in rich text with no capital ("receives {card:The Sea's Gift}", "{player:1} takes an extra
 * turn"): its card's own words ([Ability.about]) where it has them, else what its behavior says where that's data (a
 * cost reduction, a ban, an extra turn), else null, where it's code with no words. The status's "In effect" lines and
 * a response window (for an ability its card is no reminder of) both say it.
 */
internal fun Ability.whatItDoes(): String? = about?.let(Phrasebook::say) ?: whatItsBehaviorDoes(this)

/** What [ability]'s behavior does, where it's data that can say; null where it's code. */
private fun whatItsBehaviorDoes(ability: Ability): String? {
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
		TurnAfterGameEnds -> "${owner.token} has a turn in an extra round after the game ends"
		PlayAtStartOfTurn -> "play ${cardToken(ability.name)}"
		is CoinValueChange, is BonusChange, is FirstPlayReplaced, is TypeAdded, is WhenShuffles, is AtStartOfTurn, is AtStartOfNextTurn, is AtStartOfEachTurn, is AtEndOfBuyPhase, is AtStartOfCleanUp, is AtEndOfTurn,
		is AtStartOfEachBuyPhase, is AtEndOfEachBuyPhase, is AtStartOfEachTurnOf, is AtEndOfEachTurn, is WhenGains, is WhenBuys, is WhenDiscards, is WhenTrashed, is AfterPlays -> null
	}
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
