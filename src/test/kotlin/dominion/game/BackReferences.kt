package dominion.game

import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import kotlin.test.fail

/**
 * Checks the rule that nothing the game holds refers back to it: from [game], follows every
 * reference its state holds (zones, cards, turns, abilities, and the code abilities keep, since a
 * Kotlin lambda keeps what it uses in fields of its own), and fails if any of them leads back to
 * the game, or to a scope or [Turn], which hold the game.
 *
 * The players' deciders aren't followed: they're the players, not game state, and a console
 * player keeps the game to show it.
 *
 * It reads fields with Java reflection, which tests may do; game code never should.
 */
fun assertNothingPointsBack(game: Game) {
    // Each object reached, with how it was reached, for the failure message.
    val pathTo = IdentityHashMap<Any, String>()
    val toVisit = ArrayDeque<Any>()

    fun reach(value: Any?, path: String) {
        if (value == null || pathTo.containsKey(value)) return
        if (value === game || value is PlayerScope || value is OngoingScope || value is Turn || value is ScoringScope) {
            fail("$path refers back to the game (${value.javaClass.simpleName})")
        }
        pathTo[value] = path
        toVisit += value
    }

    for (field in fieldsOf(game.javaClass)) reach(field.get(game), "game.${field.name}")
    while (toVisit.isNotEmpty()) {
        val current = toVisit.removeFirst()
        val path = pathTo.getValue(current)
        when (current) {
            is Decider -> {}
            is Map<*, *> -> current.entries.forEachIndexed { i, (key, value) ->
                reach(key, "$path{key $i}")
                reach(value, "$path[$key]")
            }
            is Iterable<*> -> current.forEachIndexed { i, element -> reach(element, "$path[$i]") }
            is Array<*> -> current.forEachIndexed { i, element -> reach(element, "$path[$i]") }
            else -> if (isOurs(current.javaClass)) {
                for (field in fieldsOf(current.javaClass)) reach(field.get(current), "$path.${field.name}")
            }
        }
    }
}

/** Our own classes, including the classes Kotlin makes for lambdas written in our code. */
private fun isOurs(type: Class<*>): Boolean = type.name.startsWith("dominion.")

/** Every instance field of [type] and of its superclasses that are ours, made readable. */
private fun fieldsOf(type: Class<*>): List<java.lang.reflect.Field> =
    generateSequence(type) { it.superclass }
        .takeWhile(::isOurs)
        .flatMap { it.declaredFields.asSequence() }
        .filterNot { Modifier.isStatic(it.modifiers) }
        .onEach { it.isAccessible = true }
        .toList()
