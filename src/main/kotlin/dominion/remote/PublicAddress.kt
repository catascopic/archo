package dominion.remote

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * This machine's address as the internet sees it, for a host to tell their friends: asked of a
 * public service (ipify), which answers with the address alone. Only `dominion hub --show-address`
 * asks, so the server never contacts anything outside unless told to.
 */
object PublicAddress {
	private const val SERVICE = "https://api.ipify.org"

	/** The address, or null if the service couldn't be reached in a few seconds or answered with something else. */
	fun lookUp(): String? = try {
		// java.net.http is Java's own HTTP client (Java 11 and later): no library needed.
		val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
		val request = HttpRequest.newBuilder(URI(SERVICE)).timeout(Duration.ofSeconds(5)).build()
		val response = client.send(request, HttpResponse.BodyHandlers.ofString())
		if (response.statusCode() == 200) addressIn(response.body()) else null
	} catch (e: Exception) {
		null
	}

	/** The IPv4 address the service's answer is, or null if it's anything else (an error page). */
	internal fun addressIn(answer: String): String? {
		val address = answer.trim()
		val parts = address.split(".")
		val valid = parts.size == 4 && parts.all { part -> part.isNotEmpty() && part.length <= 3 && part.all { it.isDigit() } && part.toInt() <= 255 }
		return address.takeIf { valid }
	}

	/** What players type to join: the address, with the port only if it isn't the one the client assumes. */
	fun joinAddress(address: String, port: Int): String = if (port == DEFAULT_PORT) address else "$address:$port"
}
