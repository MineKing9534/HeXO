package de.mineking.hexo.hds.implementation.test.session

import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.session.Session
import de.mineking.hexo.game.model.session.SessionChatDrawOfferStatus
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatSystemEvent
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.game.model.tournament.TournamentId
import de.mineking.hexo.game.model.tournament.TournamentMatchId
import de.mineking.hexo.hds.implementation.HdsApiClient
import de.mineking.hexo.hds.implementation.HdsHttpClient
import de.mineking.hexo.hds.implementation.Instant
import de.mineking.hexo.hds.implementation.game.FirstPlayerDto
import de.mineking.hexo.hds.implementation.game.GameFinishReasonDto
import de.mineking.hexo.hds.implementation.game.GameOptionsDto
import de.mineking.hexo.hds.implementation.game.PlayerTile
import de.mineking.hexo.hds.implementation.game.TournamentMatchSnapshotDto
import de.mineking.hexo.hds.implementation.session.SessionChatDto
import de.mineking.hexo.hds.implementation.session.SessionDto
import de.mineking.hexo.hds.implementation.session.SessionGameStateDto
import de.mineking.hexo.hds.implementation.session.SessionMoveDto
import de.mineking.hexo.hds.implementation.session.SessionPlayerDto
import de.mineking.hexo.hds.implementation.session.SessionStateDto
import de.mineking.hexo.hds.implementation.socket.GameStateUpdated
import de.mineking.hexo.hds.implementation.socket.HdsSocketClient
import de.mineking.hexo.hds.implementation.socket.HdsSocketEvent
import de.mineking.hexo.hds.implementation.socket.HdsSocketRequest
import de.mineking.hexo.hds.implementation.socket.Initialized
import de.mineking.hexo.hds.implementation.socket.SessionUpdated
import de.mineking.hexo.hds.implementation.socket.SessionWatchStarted
import de.mineking.hexo.hds.implementation.tournament.TournamentBracketDto
import de.mineking.hexo.utils.socketio.client.SocketIOConnection
import de.mineking.hexo.utils.socketio.client.SocketIOEvent
import de.mineking.hexo.utils.socketio.client.SocketListener
import de.mineking.hexo.utils.types.EntityState
import io.ktor.client.HttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlin.reflect.KType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class HdsSessionObservationBehaviorTest {
    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `draw offer timestamp stays stable across cell placements`() = runTest {
        val (client, socket) = createClient()
        try {
            val state = client.sessionRepository.observeSession(SESSION)
            backgroundScope.launch { state.collect {} }
            runCurrent()
            socket.emit(Initialized)
            socket.awaitWatchRequest()

            val now = Instant.fromEpochMilliseconds(0)
            val gameState = gameState(
                cells = listOf(SessionMoveDto(PLAYER, 0, 0)),
                currentTurnPlayerId = PLAYER,
            )
            socket.emit(
                SessionWatchStarted(
                    session = session().copy(
                        state = SessionStateDto.InGame(
                            gameId = GameId("game"),
                            createdAt = now,
                            startedAt = now,
                            drawRequesterPlayerId = PLAYER,
                            drawRequestAvailableAfterTurn = 0,
                        ),
                    ),
                    gameState = gameState,
                ),
            )
            state.first { it is EntityState.Data }
            val firstOffer = assertNotNull(
                assertIs<SessionState.Detailed.InGame>((state.value as EntityState.Data).value.state).drawOffer,
            )

            socket.emit(
                GameStateUpdated(
                    SESSION,
                    gameState.copy(
                        cells = gameState.cells.orEmpty() + SessionMoveDto(PLAYER, 1, 0),
                        turnCount = gameState.turnCount + 1,
                    ),
                ),
            )
            runCurrent()
            val secondOffer = assertNotNull(
                assertIs<SessionState.Detailed.InGame>((state.value as EntityState.Data).value.state).drawOffer,
            )

            assertEquals(firstOffer.timestamp, secondOffer.timestamp)
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `disconnected non-tournament session closes while retaining its last snapshot`() = runTest {
        val (client, socket) = createClient()
        try {
            val state = client.sessionRepository.observeSession(SESSION)
            val collection = backgroundScope.launch { state.collect {} }
            runCurrent()
            socket.emit(Initialized)
            socket.awaitWatchRequest()
            socket.emit(SessionWatchStarted(session(), gameState()))
            state.first { it is EntityState.Data }

            socket.emit(
                SessionUpdated(SESSION, SessionUpdated.PartialSessionDto(players = listOf(player(connected = false)))),
            )
            socket.awaitUnwatchRequest()
            val retained = state.value
            assertIs<EntityState.Data<Session>>(retained)
            assertEquals(SESSION, retained.value.id)
            assertTrue(assertIs<SessionState.Detailed.Closed>(retained.value.state).games.isEmpty())
            collection.cancel()
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `disconnected tournament session stays open until its game finishes`() = runTest {
        val (client, socket) = createClient()
        try {
            val state = client.sessionRepository.observeSession(SESSION)
            val collection = backgroundScope.launch { state.collect {} }
            runCurrent()
            socket.emit(Initialized)
            socket.awaitWatchRequest()
            socket.emit(SessionWatchStarted(session(tournament()), gameState()))
            state.first { it is EntityState.Data }

            socket.emit(
                SessionUpdated(SESSION, SessionUpdated.PartialSessionDto(players = listOf(player(connected = false)))),
            )
            assertTrue(socket.requests.none { it is HdsSocketRequest.UnwatchSession })
            assertIs<EntityState.Data<*>>(state.value)

            val now = Instant.fromEpochMilliseconds(1)
            socket.emit(
                SessionUpdated(
                    SESSION,
                    SessionUpdated.PartialSessionDto(
                        state = SessionStateDto.Finished(
                            gameId = GameId("game"),
                            createdAt = Instant.fromEpochMilliseconds(0),
                            startedAt = now,
                            finishedAt = now,
                            finishReason = GameFinishReasonDto.Terminated,
                            winningPlayerId = null,
                            rematchAcceptedPlayerIds = emptyList(),
                        ),
                    ),
                ),
            )
            socket.awaitUnwatchRequest()
            assertIs<EntityState.Data<*>>(state.value)
            collection.cancel()
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `terminal update without players retains the roster as disconnected`() = runTest {
        val (client, socket) = createClient()
        try {
            val state = client.sessionRepository.observeSession(SESSION)
            backgroundScope.launch { state.collect {} }
            runCurrent()
            socket.emit(Initialized)
            socket.awaitWatchRequest()

            val now = Instant.fromEpochMilliseconds(1)
            socket.emit(
                SessionWatchStarted(
                    session = session().copy(
                        state = SessionStateDto.InGame(
                            gameId = GameId("game"),
                            createdAt = Instant.fromEpochMilliseconds(0),
                            startedAt = now,
                            drawRequesterPlayerId = null,
                            drawRequestAvailableAfterTurn = 0,
                        ),
                    ),
                    gameState = gameState(
                        cells = listOf(SessionMoveDto(PLAYER, 0, 0)),
                        currentTurnPlayerId = PLAYER,
                    ),
                ),
            )
            state.first { it is EntityState.Data }

            socket.emit(
                SessionUpdated(
                    SESSION,
                    SessionUpdated.PartialSessionDto(
                        players = emptyList(),
                        state = SessionStateDto.Finished(
                            gameId = GameId("game"),
                            createdAt = Instant.fromEpochMilliseconds(0),
                            startedAt = now,
                            finishedAt = now,
                            finishReason = GameFinishReasonDto.Terminated,
                            winningPlayerId = null,
                            rematchAcceptedPlayerIds = emptyList(),
                        ),
                    ),
                ),
            )
            socket.awaitUnwatchRequest()

            val finalSession = assertIs<EntityState.Data<Session>>(state.value).value
            assertEquals(listOf(GameId("game")), assertIs<SessionState.Detailed.Closed>(finalSession.state).games.map { it.id })
            assertEquals(listOf(PLAYER), finalSession.players.map { it.id })
            assertTrue(finalSession.players.all { it.connectionStatus == SessionPlayerConnectionStatus.Disconnected })
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `terminal reconnect retains prior players and same-game tiles`() = runTest {
        val (client, socket) = createClient()
        try {
            val state = client.sessionRepository.observeSession(SESSION)
            backgroundScope.launch { state.collect {} }
            runCurrent()
            socket.emit(Initialized)
            socket.awaitWatchRequest()

            val now = Instant.fromEpochMilliseconds(1)
            socket.emit(
                SessionWatchStarted(
                    session = session().copy(
                        state = SessionStateDto.InGame(
                            gameId = GameId("game"),
                            createdAt = Instant.fromEpochMilliseconds(0),
                            startedAt = now,
                            drawRequesterPlayerId = null,
                            drawRequestAvailableAfterTurn = 0,
                        ),
                    ),
                    gameState = gameState(
                        cells = listOf(SessionMoveDto(PLAYER, 0, 0)),
                        currentTurnPlayerId = PLAYER,
                        playerTiles = mapOf(PLAYER to PlayerTile(1)),
                    ),
                ),
            )
            state.first { it is EntityState.Data }
            val previous = (state.value as EntityState.Data).value

            socket.reconnect(2L)
            socket.awaitWatchRequest(2)
            socket.emit(
                SessionWatchStarted(
                    session = session().copy(
                        players = emptyList(),
                        state = SessionStateDto.Finished(
                            gameId = GameId("game"),
                            createdAt = Instant.fromEpochMilliseconds(0),
                            startedAt = now,
                            finishedAt = now,
                            finishReason = GameFinishReasonDto.Terminated,
                            winningPlayerId = null,
                            rematchAcceptedPlayerIds = emptyList(),
                        ),
                    ),
                    gameState = gameState(cells = listOf(SessionMoveDto(PLAYER, 0, 0))),
                ),
            )
            socket.awaitUnwatchRequest()

            val finalSession = assertIs<EntityState.Data<Session>>(state.value).value
            assertEquals(listOf(GameId("game")), assertIs<SessionState.Detailed.Closed>(finalSession.state).games.map { it.id })
            assertEquals(previous.players.map { it.id }, finalSession.players.map { it.id })
            assertEquals(previous.players.map { it.color }, finalSession.players.map { it.color })
            assertTrue(finalSession.players.all { it.connectionStatus == SessionPlayerConnectionStatus.Disconnected })
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `invalid terminal reconnect preserves the pending draw message`() = runTest {
        val (client, socket) = createClient()
        try {
            val state = client.sessionRepository.observeSession(SESSION)
            backgroundScope.launch { state.collect {} }
            runCurrent()
            socket.emit(Initialized)
            socket.awaitWatchRequest()

            val now = Instant.fromEpochMilliseconds(1)
            socket.emit(
                SessionWatchStarted(
                    session = session().copy(
                        state = SessionStateDto.InGame(
                            gameId = GameId("game"),
                            createdAt = Instant.fromEpochMilliseconds(0),
                            startedAt = now,
                            drawRequesterPlayerId = PLAYER,
                            drawRequestAvailableAfterTurn = 0,
                        ),
                    ),
                    gameState = gameState(
                        cells = listOf(SessionMoveDto(PLAYER, 0, 0)),
                        currentTurnPlayerId = PLAYER,
                    ),
                ),
            )
            state.first { it is EntityState.Data }

            socket.reconnect(2L)
            socket.awaitWatchRequest(2)
            socket.emit(
                SessionWatchStarted(
                    session = session().copy(
                        players = emptyList(),
                        state = SessionStateDto.Finished(
                            gameId = GameId("game"),
                            createdAt = Instant.fromEpochMilliseconds(0),
                            startedAt = now,
                            finishedAt = now,
                            finishReason = GameFinishReasonDto.Terminated,
                            winningPlayerId = null,
                            rematchAcceptedPlayerIds = emptyList(),
                        ),
                    ),
                    gameState = gameState(cells = listOf(SessionMoveDto(PlayerId("missing"), 0, 0))),
                ),
            )
            socket.awaitUnwatchRequest()

            val finalSession = assertIs<EntityState.Data<Session>>(state.value).value
            assertTrue(assertIs<SessionState.Detailed.Closed>(finalSession.state).games.isEmpty())
            val message = assertIs<SessionChatMessage.System>(checkNotNull(finalSession.chat).messages.single())
            val offer = assertIs<SessionChatSystemEvent.DrawOffer>(message.event)
            assertEquals(SessionChatDrawOfferStatus.Pending, offer.status)
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `closed history accumulates rematches and deduplicates reconnect snapshots`() = runTest {
        val (client, socket) = createClient()
        try {
            val observed = client.sessionRepository.observeSession(SESSION)
            backgroundScope.launch { observed.collect {} }
            runCurrent()
            socket.emit(Initialized)
            socket.awaitWatchRequest()
            val first = session().copy(state = finished("first", 10))
            socket.emit(SessionWatchStarted(first, gameState(
                cells = listOf(SessionMoveDto(PLAYER, 0, 0)), currentTurnPlayerId = PLAYER,
            )))
            observed.first { it is EntityState.Data }
            socket.emit(SessionUpdated(SESSION, SessionUpdated.PartialSessionDto(state = finished("first", 10))))
            socket.emit(SessionUpdated(SESSION, SessionUpdated.PartialSessionDto(
                state = SessionStateDto.InGame(
                    GameId("second"), Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(20), null, 0,
                ),
            )))
            socket.emit(GameStateUpdated(SESSION, gameState(currentTurnPlayerId = PLAYER)))
            socket.emit(SessionUpdated(SESSION, SessionUpdated.PartialSessionDto(state = finished("second", 30))))
            runCurrent()

            socket.reconnect(2L)
            socket.awaitWatchRequest(2)
            socket.emit(SessionWatchStarted(session().copy(state = finished("first", 10)), gameState(
                cells = listOf(SessionMoveDto(PLAYER, 0, 0), SessionMoveDto(PLAYER, 1, 0)),
            )))
            socket.emit(SessionUpdated(SESSION, SessionUpdated.PartialSessionDto(players = emptyList())))
            socket.awaitUnwatchRequest()

            val closed = assertIs<EntityState.Data<Session>>(observed.value).value
            val games = assertIs<SessionState.Detailed.Closed>(closed.state).games
            assertEquals(listOf(GameId("second"), GameId("first")), games.map { it.id })
            games.forEach { game ->
                assertEquals(client.finishedGameRepository.urlOf(game.id), game.url)
                assertTrue(game.players.all { it.eloChange == null })
                assertSame(game.result.winner, game.players.single())
            }
            assertEquals(2, games.last().moveCount)
            val events = checkNotNull(closed.chat).messages.filterIsInstance<SessionChatMessage.System>()
                .mapNotNull { it.event as? SessionChatSystemEvent.GameEnded }
            assertEquals(listOf(GameId("first"), GameId("second")), events.map { it.game.id })
            assertEquals(2, events.first().game.moveCount)
            assertEquals(listOf(PLAYER), closed.players.map { it.id })
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `unfinished and aborted closures have no finished history`() = runTest {
        for (aborted in listOf(false, true)) {
            val (client, socket) = createClient()
            try {
                val observed = client.sessionRepository.observeSession(SESSION)
                backgroundScope.launch { observed.collect {} }
                runCurrent()
                socket.emit(Initialized)
                socket.awaitWatchRequest()
                val state = if (aborted) {
                    finished("aborted", 10).copy(
                        finishReason = GameFinishReasonDto.Aborted,
                        winningPlayerId = null,
                        abortedByPlayerId = PLAYER,
                    )
                } else {
                    SessionStateDto.InGame(
                        GameId("unfinished"), Instant.fromEpochMilliseconds(0), Instant.fromEpochMilliseconds(0), null, 0,
                    )
                }
                socket.emit(SessionWatchStarted(session().copy(state = state), gameState(currentTurnPlayerId = PLAYER)))
                observed.first { it is EntityState.Data }
                socket.emit(SessionUpdated(SESSION, SessionUpdated.PartialSessionDto(players = emptyList())))
                socket.awaitUnwatchRequest()
                val closed = assertIs<EntityState.Data<Session>>(observed.value).value
                assertTrue(assertIs<SessionState.Detailed.Closed>(closed.state).games.isEmpty())
                if (aborted) {
                    val event = assertIs<SessionChatSystemEvent.GameEnded>(
                        assertIs<SessionChatMessage.System>(checkNotNull(closed.chat).messages.single()).event,
                    )
                    val reason = assertIs<GameFinishReason.Aborted>(event.game.result.reason)
                    assertTrue(reason.abortingPlayer === event.game.players.single())
                    assertEquals(GameId("aborted"), event.game.id)
                } else {
                    assertTrue(checkNotNull(closed.chat).messages.isEmpty())
                }
            } finally {
                client.close()
            }
        }
    }

    private fun finished(id: String, finishedAt: Long) = SessionStateDto.Finished(
        gameId = GameId(id),
        createdAt = Instant.fromEpochMilliseconds(0),
        startedAt = Instant.fromEpochMilliseconds(0),
        finishedAt = Instant.fromEpochMilliseconds(finishedAt),
        finishReason = GameFinishReasonDto.SixInARow,
        winningPlayerId = PLAYER,
        rematchAcceptedPlayerIds = emptyList(),
    )

    private fun createClient(): Pair<HdsApiClient, FakeConnection> {
        val connection = FakeConnection()
        val client = HdsApiClient(
            HdsHttpClient("http://localhost", HttpClient(), HdsSocketClient(connection)),
        )
        return client to connection
    }

    private fun session(tournament: TournamentMatchSnapshotDto? = null) = SessionDto(
        id = SESSION,
        gameOptions = GameOptionsDto(
            rated = false,
            visibility = GameVisibility.Public,
            timeControl = TimeControl.Unlimited,
            firstPlayer = FirstPlayerDto.Host,
        ),
        players = listOf(player(connected = true)),
        tournament = tournament,
        state = SessionStateDto.Lobby(Instant.fromEpochMilliseconds(0)),
        chat = SessionChatDto(messages = emptyList(), displayNames = emptyMap()),
    )

    private fun player(connected: Boolean) = SessionPlayerDto(
        id = PLAYER,
        profileId = ProfileId("profile"),
        displayName = "Player",
        rating = SessionPlayerDto.Rating(1200, 0),
        ratingAdjustment = null,
        connection = if (connected) {
            SessionPlayerDto.SessionPlayerConnectionDto.Connected
        } else {
            SessionPlayerDto.SessionPlayerConnectionDto.Disconnected
        },
    )

    private fun gameState(
        cells: List<SessionMoveDto> = emptyList(),
        currentTurnPlayerId: PlayerId? = null,
        turnCount: Int = 0,
        playerTiles: Map<PlayerId, PlayerTile>? = null,
    ) = SessionGameStateDto(
        cells = cells,
        currentTurnPlayerId = currentTurnPlayerId,
        placementsRemaining = 0,
        turnCount = turnCount,
        currentTurnExpiresIn = null,
        playerTimeRemaining = emptyMap(),
        playerTiles = playerTiles,
    )

    private fun tournament() = TournamentMatchSnapshotDto(
        tournamentId = TournamentId("tournament"),
        tournamentName = "Tournament",
        matchId = TournamentMatchId("match"),
        bracket = TournamentBracketDto.Winners,
        round = 1,
        order = 1,
        bestOf = 1,
        currentGameNumber = 1,
        leftWins = 0,
        rightWins = 0,
        leftProfileId = ProfileId("profile"),
        rightProfileId = ProfileId("other"),
        leftDisplayName = "Player",
        rightDisplayName = "Other",
    )

    private class FakeConnection : SocketIOConnection<HdsSocketEvent, HdsSocketRequest> {
        override val format = Json
        override val connectionStarted = false
        override val connected = MutableStateFlow(true)
        override val connectionId = MutableStateFlow(1L)
        val requests = mutableListOf<HdsSocketRequest>()
        private val watchRequestCount = MutableStateFlow(0)
        private val watchRequested = CompletableDeferred<Unit>()
        private val unwatchRequested = CompletableDeferred<Unit>()
        private val listeners = mutableListOf<suspend (SocketIOEvent<HdsSocketEvent>) -> Unit>()

        override fun request(request: HdsSocketRequest, vararg raw: Any) {
            requests += request
            when (request) {
                is HdsSocketRequest.WatchSession -> {
                    watchRequestCount.value++
                    watchRequested.complete(Unit)
                }
                is HdsSocketRequest.UnwatchSession -> unwatchRequested.complete(Unit)
            }
        }

        override suspend fun <A : Any> requestAwait(
            request: HdsSocketRequest,
            vararg raw: Any,
            ack: DeserializationStrategy<A>,
        ): A = error("The HDS session watch uses an event acknowledgement")

        override fun listenAll(handler: suspend (SocketIOEvent<HdsSocketEvent>) -> Unit) = object : SocketListener {
            init {
                listeners += handler
            }

            override fun remove() {
                listeners -= handler
            }
        }

        override suspend fun awaitEvent(
            expected: KType,
            failOnOther: Boolean,
            matches: (HdsSocketEvent) -> Boolean,
        ): SocketIOEvent<HdsSocketEvent> = error("No direct event waits are expected")

        override fun connect(): Deferred<SocketIOConnection<HdsSocketEvent, HdsSocketRequest>> =
            CompletableDeferred(this)
        override fun disconnect() = Unit
        override suspend fun awaitServerDisconnect() = Unit
        override fun onServerDisconnect(block: () -> Unit) = Unit

        suspend fun emit(event: HdsSocketEvent) {
            val wrapped = SocketIOEvent(event, emptyArray(), connectionId.value)
            listeners.toList().forEach { it(wrapped) }
        }

        suspend fun reconnect(generation: Long) {
            connected.value = false
            yield()
            connectionId.value = generation
            connected.value = true
            emit(Initialized)
        }

        suspend fun awaitWatchRequest(count: Int = 1) {
            watchRequested.await()
            watchRequestCount.first { it >= count }
            assertEquals(count, requests.count { it is HdsSocketRequest.WatchSession })
        }

        suspend fun awaitUnwatchRequest() {
            unwatchRequested.await()
            assertTrue(requests.any { it is HdsSocketRequest.UnwatchSession })
        }
    }

    private companion object {
        val SESSION = SessionId("session")
        val PLAYER = PlayerId("player")
    }
}
