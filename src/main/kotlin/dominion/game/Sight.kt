package dominion.game

/**
 * What one player sees of the game's events, as they'd see it at the table: a move of a card they
 * couldn't see becomes an [GameEvent.UnseenMove], with no card in it, so nothing built from what
 * this gives (the log's text, or what's sent to a remote player) can say which card it was.
 * Everything else that's recorded is open to everyone: plays, reveals, buys, tokens.
 *
 * A player sees which card moved if they could see it where it was or where it went: in a zone
 * open to everyone, in one of their own that only they see (their hand), or on top of a discard
 * pile, the only card there anyone sees: of several discarded at once, only the last, which lands on top. So a
 * gained card is seen (the Supply is open), a drawn one only by the one drawing it, and a card
 * put from the hand onto the deck (Artisan) only by its owner.
 *
 * With no [viewer], it's what someone watching sees: only what's open to everyone.
 *
 * It must be given every event, in order, as they happen: during a turn someone else controls
 * (Possession), the controller sees whatever the player whose turn it is sees (Possession's
 * entry), and only the turn's start says who that is.
 */
class Sight(val viewer: PlayerId?) {
	/** The player whose turn someone else controls right now, and who that is. */
	private var controlled: Pair<PlayerId, PlayerId>? = null

	/** [event] as [viewer] sees it. */
	fun see(event: GameEvent): GameEvent = when (event) {
		is GameEvent.TurnStarted -> event.also { controlled = event.controlledBy?.let { controller -> event.player to controller } }
		is GameEvent.Moved -> if (seesWhich(event)) event else event.unseen()
		else -> event
	}

	/**
	 * The card on top of a discard pile is seen: a card discarded alone, or the last of several
	 * discarded at once, which is the one left on top. Not a whole deck put there (Chancellor).
	 */
	private fun seesWhich(move: GameEvent.Moved): Boolean =
		seesInto(move.from) || seesInto(move.to) ||
			move.fromTop ||
			move.to.visibility == Visibility.TOP_CARD && move.placement == Placement.Top &&
				(move.together == 1 || move.lastOfGroup && move.reason == MoveReason.DISCARD)

	/** Whether [viewer] sees every card in [zone] right now: what the view of the table shows them. */
	fun seesInto(zone: Zone): Boolean = when (zone.visibility) {
		Visibility.EVERYONE -> true
		Visibility.OWNER -> viewer != null && zone.owner != null && (viewer == zone.owner || controlled == zone.owner to viewer)
		Visibility.TOP_CARD, Visibility.NOBODY -> false
	}

	private fun GameEvent.Moved.unseen() = GameEvent.UnseenMove(from, to, reason, placement, fromBottom, fromTop, together)
}
