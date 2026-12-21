package dominion.remote

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PublicAddressTest {
	@Test
	fun `the service's answer is the address, around what the line ends with`() {
		assertEquals("203.0.113.7", PublicAddress.addressIn("203.0.113.7\n"))
	}

	@Test
	fun `an answer that isn't an IPv4 address is none`() {
		for (answer in listOf("", "<html>Too many requests</html>", "203.0.113", "203.0.113.256", "203.0.113.7.1", "2001:db8::1", "a.b.c.d")) {
			assertNull(PublicAddress.addressIn(answer), answer)
		}
	}

	@Test
	fun `the port is said only when it isn't the one the client assumes`() {
		assertEquals("203.0.113.7", PublicAddress.joinAddress("203.0.113.7", DEFAULT_PORT))
		assertEquals("203.0.113.7:2000", PublicAddress.joinAddress("203.0.113.7", 2000))
	}
}
