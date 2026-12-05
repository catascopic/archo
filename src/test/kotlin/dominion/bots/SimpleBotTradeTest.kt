package dominion.bots

import dominion.card.CardDef
import dominion.card.CardType
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Province
import dominion.cards.Silver
import dominion.game.CardChoice
import dominion.game.CostRelation
import dominion.game.Game
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.ThenGain
import dominion.game.put
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Trashing a card to gain a better one (Remodel, Upgrade, Mine): the bot values the trade. */
class SimpleBotTradeTest {
    private val game = Game(listOf(Seat("A", SimpleBot()), Seat("B", SimpleBot())), kingdom = emptyList(), random = Random(0))
    private val bot = game.players[0]

    /** What the bot trashes from a hand of [hand] for [thenGain]; [optional] like Mine, otherwise like Remodel. */
    private fun trades(thenGain: ThenGain, vararg hand: CardDef, optional: Boolean = false): CardDef? = runBlocking {
        val options = game.put(bot.hand, *hand)
        val choice = CardChoice("Trash a card", Purpose.TRASH, options, if (optional) 0 else 1, 1, thenGain = thenGain)
        SimpleBot().chooseCards(game, bot, choice).singleOrNull()?.def
    }

    private val remodel = ThenGain(+2)
    private val upgrade = ThenGain(+1, CostRelation.EXACTLY)
    private val mine = ThenGain(+3, description = "a Treasure") { _, gained -> gained.isType(CardType.TREASURE) }

    @Test
    fun `Remodel turns Gold into a Province`() {
        assertEquals(Gold, trades(remodel, Copper, Estate, Gold))
    }

    @Test
    fun `without Gold, Remodel turns an Estate into a Silver rather than lose money`() {
        assertEquals(Estate, trades(remodel, Copper, Silver, Estate))
    }

    @Test
    fun `Upgrade needs a card at exactly $1 more, so Gold is no use`() {
        assertEquals(Estate, trades(upgrade, Gold, Estate))
    }

    @Test
    fun `Mine upgrades the Treasure that gains the most`() {
        assertEquals(Silver, trades(mine, Copper, Silver, optional = true), "Silver to Gold beats Copper to Silver")
    }

    @Test
    fun `an optional trade that doesn't help isn't made`() {
        assertNull(trades(mine, Gold, optional = true), "Gold can only become Gold")
    }

    @Test
    fun `a compulsory trade is made even when nothing helps`() {
        assertEquals(Province, trades(remodel, Province), "a Province can only become a Province")
    }

    @Test
    fun `when no trade helps, a compulsory one gives up the cheapest card`() {
        // Gold to Gold (Upgrade has no $7 card) loses 50; Silver to a $4 card the bot doesn't want loses 10.
        assertEquals(Silver, trades(upgrade, Gold, Silver))
    }

    /** The Supply cards trashing [trashed] would allow gaining. */
    private fun ThenGain.allowedFor(trashed: CardDef) =
        game.supply.topCards.map { it.def }.filter { allows(trashed, it, game::costOf) }.toSet()

    @Test
    fun `ThenGain allows cards by the trashed card's cost, then its condition`() {
        assertEquals(setOf<CardDef>(Copper, Curse, Estate), remodel.allowedFor(Copper))
        assertEquals(setOf<CardDef>(Silver), upgrade.allowedFor(Estate))
        assertEquals(setOf<CardDef>(Copper, Silver, Gold), mine.allowedFor(Silver), "Treasures only: not Estate or Duchy")
        val cheaperSharingAType = ThenGain(0, CostRelation.LESS) { trashed, gained -> trashed.types.any(gained::isType) }
        assertEquals(setOf<CardDef>(Estate), cheaperSharingAType.allowedFor(Duchy), "Locusts: a cheaper Victory card")
    }
}
