package dominion.bots

import dominion.game.Decider

/**
 * A bot that plays "Big Money": it buys treasure, Victory cards near the end, and an occasional
 * Action from a short list (see [BigMoneyBuyRules]). Everything else it decides like [SimpleBot].
 *
 * `Decider by SimpleBot(...)` is interface delegation: Kotlin writes each Decider method for us,
 * forwarding the call to that SimpleBot. To make a choice differently, override just that method.
 */
class BigMoneyBot : Decider by SimpleBot(BigMoneyBuyRules)
