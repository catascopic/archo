package dominion.game

/**
 * An Artifact (Renaissance): card-shaped, not a card, of which there's one of each. Whoever has
 * it keeps it in front of them, and its ability applies to them while they do (Rules § IV,
 * "States and Artifacts"). Taking one takes it from whoever has it, so at most one player does.
 *
 * Like a State, each is an immutable `object`, and who holds which the game keeps
 * ([Game.holderOf]). Its abilities are worked out from that each time the game looks
 * ([Game.abilitiesInEffect]), so they work exactly while it's held, and move with it.
 */
abstract class Artifact(override val name: String) : CardShaped {
	/**
	 * The abilities it gives whoever has it, said as a State's are ([State.whileHeld]): inside,
	 * `this` is an [OngoingScope] whose player is the holder.
	 */
	open fun OngoingScope.whileHeld() {}

	override fun toString() = name
}

// ---- Taking Artifacts: extensions of PlayerScope ----

/** The Artifacts this player has, in the order the game's cards list them. */
val PlayerScope.artifacts: List<Artifact> get() = game.artifactsOf(player)

/** Whether this player has [artifact]. */
fun PlayerScope.has(artifact: Artifact): Boolean = game.holderOf(artifact) == player

/** Takes [artifact], from whoever has it. Nothing if this player has it already. */
fun PlayerScope.takeArtifact(artifact: Artifact) {
	val from = game.holderOf(artifact)
	if (from == player) return
	game.giveArtifact(artifact, player)
	game.record(GameEvent.ArtifactTaken(player.id, artifact, from?.id))
}
