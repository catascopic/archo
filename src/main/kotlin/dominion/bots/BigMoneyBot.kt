package dominion.bots

import dominion.game.Decider

/**
 * A bot that plays "Big Money": it buys treasure, Victory cards near the end, and an occasional
 * Action from a short list (see [BigMoneyBuyRules]). Everything else it decides like [HeuristicBot].
 *
 * `Decider by HeuristicBot(...)` is interface delegation: Kotlin writes each Decider method for us,
 * forwarding the call to that HeuristicBot. To make a choice differently, override just that method.
 */
class BigMoneyBot : Decider by HeuristicBot(BigMoneyBuyRules)
