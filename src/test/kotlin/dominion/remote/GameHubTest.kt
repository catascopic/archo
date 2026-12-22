package dominion.remote

import dominion.game.Game
import dominion.game.Seat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Games hosted by a [GameHub] over real sockets on this machine: created, listed, joined, come back
 * to, failing alone, and dropped. The players answer at random, as in [GameServerTest].
 */
class GameHubTest {
	private val listener = ServerSocket(0)

	/**
	 * Runs a hub on [listener] while [test] runs, given the hub's coroutine, then stops it. The hub
	 * runs on `Dispatchers.Default`, off the test's thread, which the clients hold up as they wait.
	 */
	private fun withHub(
		newGame: (PreparedGame, List<Seat>, Random) -> Game = { prepared, seats, random -> prepared.game(seats, random) },
		maxGames: Int = 50,
		abandonAfter: Duration = 30.minutes,
		keepAfterOver: Duration = 10.minutes,
		test: suspend CoroutineScope.(hub: Job) -> Unit,
	) = runBlocking {
		val hub = launch(Dispatchers.Default) {
			GameHub(
				listener, say = {}, turnLimit = 300, newGame = newGame,
				maxGames = maxGames, abandonAfter = abandonAfter, keepAfterOver = keepAfterOver,
			).run()
		}
		try {
			test(hub)
		} finally {
			hub.cancelAndJoin()
		}
	}

	private fun client() = TestClient(listener.localPort)

	/** Settings for a game for one person against a bot, dealt from [seed]. */
	private fun againstABot(seed: Int) = GameSettings(seed = seed, bots = listOf("big"))

	@Test
	fun `a player creates a game against a bot, and plays it`() = withHub {
		client().use { ann ->
			assertEquals(emptyList(), ann.menu("Ann"), "no games yet")
			ann.send(ClientMessage.CreateGame(againstABot(5)))
			assertEquals("Ann", ann.skipTo<ServerMessage.Seated>().name)
			val played = ann.playRandomly(Random(1))
			assertEquals(listOf("Ann", "Bot"), played.welcome.players.sorted())
			assertEquals(againstABot(5).prepare().setup.kingdom.map { it.name }.sorted(), played.welcome.kingdom.sorted(), "the game is the settings' game")
		}
	}

	@Test
	fun `people see the games as they change, join one, and can't join one that has started`() = withHub {
		val cy = client()
		cy.menu("Cy")
		val ann = client()
		ann.menu("Ann")
		ann.send(ClientMessage.CreateGame(GameSettings(seed = 6, players = 2)))
		ann.skipTo<ServerMessage.Seated>()
		val waiting = cy.gamesUntil { games -> games.singleOrNull()?.people == listOf("Ann") }.single()
		assertEquals(2, waiting.seats)
		assertTrue(!waiting.started)
		assertEquals(GameSettings(seed = 6, players = 2).prepare().setup.kingdom.map { it.name }, waiting.kingdom)

		val ben = client()
		assertEquals(listOf(waiting), ben.menu("Ben"))
		ben.send(ClientMessage.JoinGame(waiting.id))
		assertEquals("Ben", ben.skipTo<ServerMessage.Seated>().name)

		// Seated, the game has started: no one else can join it, and Cy is still choosing.
		assertEquals(listOf("Ann", "Ben"), cy.gamesUntil { games -> games.single().started }.single().people)
		cy.send(ClientMessage.JoinGame(waiting.id))
		cy.skipTo<ServerMessage.Error>()
		assertEquals(waiting.id, cy.skipTo<ServerMessage.Games>().games.single().id)

		val players = listOf(ann, ben).mapIndexed { i, client -> async(Dispatchers.IO) { client.use { it.playRandomly(Random(i)) } } }
		val (annPlayed, benPlayed) = players.map { it.await() }
		assertEquals(listOf("Ann", "Ben"), annPlayed.welcome.players.sorted())
		assertEquals(annPlayed.result.scores, benPlayed.result.scores)
		// Once it's over, it's gone from the list.
		cy.gamesUntil { it.isEmpty() }
		cy.close()
	}

	@Test
	fun `a game's creator chooses its kingdom, dealing another, and the game starts when they say so`() = withHub {
		val ann = client()
		ann.menu("Ann")
		ann.send(ClientMessage.CreateGame(GameSettings(players = 2, reroll = true)))
		ann.skipTo<ServerMessage.Seated>()
		val first = ann.skipTo<ServerMessage.Lobby>()
		assertEquals("Ann", first.creator)
		assertEquals(1, first.waitingFor)
		val dealt = checkNotNull(first.setup)
		assertEquals(10, dealt.kingdom.size)

		// Another kingdom can be dealt while someone is still to come.
		ann.send(ClientMessage.Reroll)
		val second = checkNotNull(ann.skipTo<ServerMessage.Lobby>().setup)
		assertNotEquals(dealt.seed, second.seed)

		val ben = client()
		val listed = ben.menu("Ben").single()
		assertEquals(second.kingdom, listed.kingdom, "the list shows the kingdom as dealt now")
		ben.send(ClientMessage.JoinGame(listed.id))
		ben.skipTo<ServerMessage.Seated>()
		val full = ben.skipTo<ServerMessage.Lobby>()
		assertEquals(0, full.waitingFor)
		assertEquals("Ann", full.creator)
		assertEquals(0, ann.skipTo<ServerMessage.Lobby>().waitingFor)

		// Only the creator chooses.
		ben.send(ClientMessage.Reroll)
		assertTrue("creator" in ben.skipTo<ServerMessage.Error>().reason)
		ben.send(ClientMessage.Start)
		ben.skipTo<ServerMessage.Error>()

		ann.send(ClientMessage.Reroll)
		val third = checkNotNull(ann.skipTo<ServerMessage.Lobby>().setup)
		assertEquals(third, ben.skipTo<ServerMessage.Lobby>().setup, "everyone is shown it")
		ann.send(ClientMessage.Start)

		val players = listOf(ann, ben).mapIndexed { i, client -> async(Dispatchers.IO) { client.use { it.playRandomly(Random(i)) } } }
		val (annPlayed, _) = players.map { it.await() }
		assertEquals(third.kingdom, annPlayed.welcome.kingdom, "the game is the one last dealt")
		assertEquals(third.extraPiles, annPlayed.welcome.extraPiles)
	}

	@Test
	fun `a kingdom settled before everyone has joined starts the game when they have`() = withHub {
		val ann = client()
		ann.menu("Ann")
		ann.send(ClientMessage.CreateGame(GameSettings(players = 2, reroll = true)))
		ann.skipTo<ServerMessage.Seated>()
		assertFalse(ann.skipTo<ServerMessage.Lobby>().settled)
		ann.send(ClientMessage.Start)
		val settled = ann.skipTo<ServerMessage.Lobby>()
		assertTrue(settled.settled)
		assertEquals(1, settled.waitingFor)
		ann.send(ClientMessage.Reroll) // too late: whoever joins has seen it in the list
		ann.skipTo<ServerMessage.Error>()

		val ben = client()
		ben.send(ClientMessage.JoinGame(ben.menu("Ben").single().id))
		val players = listOf(ann, ben).mapIndexed { i, client -> async(Dispatchers.IO) { client.use { it.playRandomly(Random(i)) } } }
		val (annPlayed, _) = players.map { it.await() }
		assertEquals(checkNotNull(settled.setup).kingdom, annPlayed.welcome.kingdom)
	}

	@Test
	fun `whoever is left chooses the kingdom if the creator leaves before settling it`() = withHub {
		val ann = client()
		ann.menu("Ann")
		ann.send(ClientMessage.CreateGame(GameSettings(players = 3, reroll = true)))
		ann.skipTo<ServerMessage.Seated>()
		val ben = client()
		ben.send(ClientMessage.JoinGame(ben.menu("Ben").single().id))
		assertEquals("Ann", ben.skipTo<ServerMessage.Lobby>().creator)
		ann.close()
		assertEquals("Ben", ben.skipTo<ServerMessage.Lobby>().creator)
		ben.send(ClientMessage.Start)
		assertTrue(ben.skipTo<ServerMessage.Lobby>().settled)
		ben.close()
	}

	@Test
	fun `a player who left a game goes back to it from the menu with their token`() = withHub {
		val ann = client()
		ann.menu("Ann")
		ann.send(ClientMessage.CreateGame(againstABot(5)))
		val token = ann.skipTo<ServerMessage.Seated>().token
		ann.skipTo<ServerMessage.Welcome>()
		ann.close()

		client().use { again ->
			assertEquals(listOf("Ann"), again.menu("Ann").single().people)
			again.send(ClientMessage.Hello(PROTOCOL_VERSION, token = "99.gone"))
			assertTrue(again.skipTo<ServerMessage.Error>().tokenRefused)
			again.skipTo<ServerMessage.Games>() // still at the menu
			again.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
			assertEquals(token, again.skipTo<ServerMessage.Seated>().token)
			again.playRandomly(Random(1))
		}
	}

	@Test
	fun `a fixed seed deals one kingdom, so it can't be dealt again`() = withHub {
		client().use { ann ->
			ann.menu("Ann")
			ann.send(ClientMessage.CreateGame(GameSettings(players = 2, seed = 4, reroll = true)))
			ann.skipTo<ServerMessage.Seated>()
			ann.skipTo<ServerMessage.Lobby>()
			ann.send(ClientMessage.Reroll)
			assertTrue("seed" in ann.skipTo<ServerMessage.Error>().reason)
		}
	}

	@Test
	fun `settings that can't make a game are refused, and the player chooses again`() = withHub {
		client().use { ann ->
			ann.menu("Ann")
			val bad = listOf(
				GameSettings(cards = listOf("Smithee"), bots = listOf("big")),
				GameSettings(bots = listOf("nobody")),
				GameSettings(players = 0, bots = listOf("big")),
				GameSettings(players = 1), // no one to play against
			)
			for (settings in bad) {
				ann.send(ClientMessage.CreateGame(settings))
				ann.skipTo<ServerMessage.Error>()
			}
			ann.send(ClientMessage.JoinGame(99))
			ann.skipTo<ServerMessage.Error>()
			ann.send(ClientMessage.Undo(1))
			ann.skipTo<ServerMessage.Error>()
			client().use { ben -> assertEquals(emptyList(), ben.menu("Ben"), "none of them made a game") }

			ann.send(ClientMessage.CreateGame(againstABot(7)))
			ann.skipTo<ServerMessage.Seated>()
			ann.playRandomly(Random(3))
		}
	}

	@Test
	fun `a token takes a player back to their own game, of several`() = withHub {
		val ben = async(Dispatchers.IO) {
			client().use { ben ->
				ben.menu("Ben")
				ben.send(ClientMessage.CreateGame(againstABot(9)))
				ben.skipTo<ServerMessage.Seated>()
				ben.playRandomly(Random(4))
			}
		}
		val first = client()
		first.menu("Ann")
		first.send(ClientMessage.CreateGame(againstABot(8)))
		val token = first.skipTo<ServerMessage.Seated>().token
		val welcome = first.skipTo<ServerMessage.Welcome>()
		first.skipTo<ServerMessage.Question>()

		client().use { second ->
			second.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
			assertEquals(ServerMessage.Seated("Ann", token), second.skipTo<ServerMessage.Seated>())
			assertEquals(welcome, second.next<ServerMessage.Welcome>(), "her own game, not Ben's")
			assertNull(first.receiveOrNullAfterClose(), "the old connection is closed")
			assertEquals(listOf("Ann", "Bot"), second.playRandomly(Random(5), welcome).welcome.players.sorted())
		}
		assertEquals(listOf("Ben", "Bot"), ben.await().welcome.players.sorted())
		first.close()

		// A token for no game here is refused, and the connection closed.
		for (token in listOf("$token-not", "99.x", "nonsense")) client().use { stranger ->
			stranger.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
			stranger.skipTo<ServerMessage.Error>()
			assertNull(stranger.receiveOrNullAfterClose())
		}
		// So is a name that's too long, before the games are sent.
		client().use { stranger ->
			stranger.send(ClientMessage.Hello(PROTOCOL_VERSION, name = "Bartholomew Smith"))
			assertEquals(ServerMessage.Error(nameTooLong), stranger.next<ServerMessage.Error>())
			assertNull(stranger.receiveOrNullAfterClose())
		}
	}

	@Test
	fun `a game that fails ends alone, and the others go on`() = withHub(
		newGame = { prepared, seats, random -> if (prepared.seed == 13) error("No game today") else prepared.game(seats, random) },
	) { hub ->
		// Ben's game has started, and waits for him, when Ann's fails.
		val ben = client()
		ben.menu("Ben")
		ben.send(ClientMessage.CreateGame(againstABot(14)))
		ben.skipTo<ServerMessage.Seated>()
		val welcome = ben.skipTo<ServerMessage.Welcome>()
		val question = ben.skipTo<ServerMessage.Question>()

		client().use { ann ->
			ann.menu("Ann")
			ann.send(ClientMessage.CreateGame(againstABot(13)))
			ann.skipTo<ServerMessage.Seated>()
			ann.skipTo<ServerMessage.Error>()
			assertNull(ann.receiveOrNullAfterClose(), "the connection is closed")
		}
		client().use { cy ->
			val games = cy.menu("Cy")
			assertTrue(games.none { "Ann" in it.people }, "the failed game is gone")
			assertTrue(games.any { "Ben" in it.people })
		}
		ben.use { assertTrue(it.playRandomly(Random(6), welcome, question).result.scores.isNotEmpty()) }
		assertTrue(hub.isActive, "the hub goes on")
	}

	@Test
	fun `a game is dropped when everyone leaves before it starts`() = withHub {
		val cy = client()
		cy.menu("Cy")
		client().use { ann ->
			ann.menu("Ann")
			ann.send(ClientMessage.CreateGame(GameSettings(seed = 10, players = 2)))
			ann.skipTo<ServerMessage.Seated>()
			cy.gamesUntil { games -> games.singleOrNull()?.people == listOf("Ann") }
		}
		cy.gamesUntil { it.isEmpty() }

		// A creator turned away by their own game (the bot has their name) leaves no one in it.
		client().use { bot ->
			bot.menu("Bot")
			bot.send(ClientMessage.CreateGame(againstABot(11)))
			bot.skipTo<ServerMessage.Error>()
			bot.gamesUntil { it.isEmpty() }
		}
		cy.gamesUntil { it.isEmpty() }
		cy.close()
	}
	@Test
	fun `a game everyone has left is ended after a while, unless someone comes back`() = withHub(abandonAfter = 500.milliseconds) {
		val cy = client()
		cy.menu("Cy")
		/** Creates a game against a bot as [name], and leaves at the first question, giving the token. */
		fun leaveAGame(name: String, seed: Int): String = client().use { player ->
			player.menu(name)
			player.send(ClientMessage.CreateGame(againstABot(seed)))
			val token = player.skipTo<ServerMessage.Seated>().token
			player.skipTo<ServerMessage.Question>()
			token
		}
		val annToken = leaveAGame("Ann", 20)
		val benToken = leaveAGame("Ben", 21)
		client().use { ben ->
			ben.send(ClientMessage.Hello(PROTOCOL_VERSION, token = benToken))
			ben.skipTo<ServerMessage.Seated>()
			cy.gamesUntil { games -> games.none { "Ann" in it.people } }
			Thread.sleep(1000) // twice as long as a game waits for those who left
			client().use { dee -> assertTrue(dee.menu("Dee").any { "Ben" in it.people }, "Ben came back in time") }
			assertTrue(ben.playRandomly(Random(7)).result.scores.isNotEmpty())
		}
		client().use { ann ->
			ann.send(ClientMessage.Hello(PROTOCOL_VERSION, token = annToken))
			ann.next<ServerMessage.Error>()
			assertNull(ann.receiveOrNullAfterClose(), "her game is gone")
		}
		cy.close()
	}

	@Test
	fun `a game that's over leaves the list, and is kept a while for its players to come back to the result`() =
		withHub(keepAfterOver = 2.seconds) {
			val ann = client()
			ann.menu("Ann")
			ann.send(ClientMessage.CreateGame(againstABot(22)))
			val token = ann.skipTo<ServerMessage.Seated>().token
			val played = ann.use { it.playRandomly(Random(8)) }
			client().use { cy -> assertEquals(emptyList(), cy.menu("Cy"), "not listed") }

			client().use { back ->
				back.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
				back.next<ServerMessage.Seated>()
				assertEquals(played.welcome, back.next<ServerMessage.Welcome>())
				assertEquals(played.result, back.skipTo<ServerMessage.GameOver>())
				assertNull(back.receiveOrNullAfterClose(), "and that's all")
			}
			// Then, after a while, it's gone.
			val deadline = System.currentTimeMillis() + 10_000
			while (true) {
				val answer = client().use { late ->
					late.send(ClientMessage.Hello(PROTOCOL_VERSION, token = token))
					late.receive()
				}
				if (answer is ServerMessage.Error) break
				if (System.currentTimeMillis() > deadline) fail("The game was kept too long")
				Thread.sleep(200)
			}
		}

	@Test
	fun `no more games than the limit are played at once, not counting those over`() = withHub(maxGames = 1) {
		val ann = client()
		ann.menu("Ann")
		ann.send(ClientMessage.CreateGame(againstABot(23)))
		ann.skipTo<ServerMessage.Seated>()
		client().use { ben ->
			ben.menu("Ben")
			ben.send(ClientMessage.CreateGame(againstABot(24)))
			ben.skipTo<ServerMessage.Error>()
			assertEquals(1, ben.skipTo<ServerMessage.Games>().games.size, "still at the list")

			ann.use { it.playRandomly(Random(9)) }
			ben.gamesUntil { it.isEmpty() }
			ben.send(ClientMessage.CreateGame(againstABot(24)))
			ben.skipTo<ServerMessage.Seated>()
			ben.playRandomly(Random(10))
		}
	}

	@Test
	fun `a line longer than the limit ends the connection`() = withHub {
		client().use { ann ->
			// The longest line taken: a hello, padded with spaces, which JSON allows.
			val hello = protocolJson.encodeToString<ClientMessage>(ClientMessage.Hello(PROTOCOL_VERSION, name = "Ann"))
			ann.sendLine(hello.padEnd(MAX_LINE))
			ann.next<ServerMessage.Games>()
			ann.sendLine("x".repeat(MAX_LINE + 1))
			ann.next<ServerMessage.Error>()
			assertNull(ann.receiveOrNullAfterClose())
		}
	}
}
