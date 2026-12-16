package dominion.remote

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals

/** How a cost is written: only the parts that aren't 0, and `{"coins":0}` for nothing. */
class CostInfoTest {
	private fun written(cost: CostInfo) = protocolJson.encodeToString(cost)

	@Test
	fun `a part that is 0 is left out`() {
		assertEquals("""{"coins":4}""", written(CostInfo(4)))
		assertEquals("""{"coins":4,"potions":1}""", written(CostInfo(4, potions = 1)))
		assertEquals("""{"potions":1}""", written(CostInfo(0, potions = 1)))
		assertEquals("""{"debt":8}""", written(CostInfo(0, debt = 8)))
		assertEquals("""{"coins":4,"debt":3}""", written(CostInfo(4, debt = 3)))
	}

	@Test
	fun `a cost of nothing is still written, as no dollars`() {
		assertEquals("""{"coins":0}""", written(CostInfo(0)))
	}

	@Test
	fun `what is left out is read back as 0`() {
		for (cost in listOf(CostInfo(0), CostInfo(4), CostInfo(0, potions = 1), CostInfo(0, debt = 8), CostInfo(4, 1, 3))) {
			assertEquals(cost, protocolJson.decodeFromString<CostInfo>(written(cost)))
		}
		assertEquals(CostInfo(0), protocolJson.decodeFromString<CostInfo>("{}"))
	}
}
