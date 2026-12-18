package dominion.bots

import dominion.cards.Locusts
import dominion.game.about
import dominion.game.CardDef
import dominion.cards.Copper
import dominion.cards.Curse
import dominion.cards.Duchy
import dominion.cards.Estate
import dominion.cards.Gold
import dominion.cards.Province
import dominion.cards.Silver
import dominion.game.AnyCard
import dominion.game.CardChoice
import dominion.game.Game
import dominion.game.Purpose
import dominion.game.Seat
import dominion.game.GainLimit
import dominion.game.TreasureCard
import dominion.game.chosen
import dominion.game.put
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

/** Trashing a card to gain a better one (Remodel, Upgrade, Mine): the bot values the trade. */
class HeuristicBotTradeTest {
	private val game = Game(listOf(Seat("A", HeuristicBot()), Seat("B", HeuristicBot())), kingdom = emptyList(), random = Random(0))
	private val bot = game.players[0]

	/** What the bot trashes from a hand of [hand] for [thenGain]; [optional] like Mine, otherwise like Remodel. */
	private fun trades(thenGain: GainLimit, vararg hand: CardDef, optional: Boolean = false): CardDef? = runBlocking {
		val options = game.put(bot.hand, *hand)
		val choice = CardChoice("Trash a card", Purpose.TRASH, options, if (optional) 0 else 1, 1, thenGain = thenGain)
		HeuristicBot().chooseCards(game, bot, choice).chosen().singleOrNull()?.def
	}

	private val remodel = GainLimit(+2)
	private val upgrade = GainLimit(+1, exact = true)
	private val mine = GainLimit(+3, gains = TreasureCard)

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
	private fun GainLimit.allowedFor(trashed: CardDef) =
		game.supply.topCards.map { it.def }.filter { allows(game, trashed, it) }.toSet()

	@Test
	fun `GainLimit allows cards by the trashed card's cost, then its spec`() {
		assertEquals(setOf<CardDef>(Copper, Curse, Estate), remodel.allowedFor(Copper))
		assertEquals(setOf<CardDef>(Silver), upgrade.allowedFor(Estate))
		assertEquals(setOf<CardDef>(Copper, Silver, Gold), mine.allowedFor(Silver), "Treasures only: not Estate or Duchy")
		val cheaperSharingAType = GainLimit.cheaper(gainsFor = { trashed ->
			AnyCard.where(Locusts.Phrases.SHARING.about(card = trashed)) { gained -> trashed.types.any(gained::isType) }
		})
		assertEquals(setOf<CardDef>(Estate), cheaperSharingAType.allowedFor(Duchy), "Locusts: a cheaper Victory card")
	}
}
