package de.mineking.hexo.game.implementation.client.session.test

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.implementation.client.AuthenticationControllerFactory
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.HmdHttpClient
import de.mineking.hexo.game.implementation.client.session.SessionObservation
import de.mineking.hexo.game.implementation.client.session.SessionRepositoryImpl
import de.mineking.hexo.game.implementation.protocol.FinishedGamePlayerDto
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.implementation.protocol.GameStateDto
import de.mineking.hexo.game.implementation.protocol.ProfileReferenceDto
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionChatMessageDto
import de.mineking.hexo.game.implementation.protocol.SessionChatSystemEventDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketCreateRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketUpdatedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketWatchRequest
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionTurnDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.JoinableSession
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.MutableSessionChat
import de.mineking.hexo.game.model.session.SessionChatMessage
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionChatSystemEvent
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.socketio.client.SocketIOConnection
import de.mineking.hexo.utils.socketio.client.SocketIOEvent
import de.mineking.hexo.utils.socketio.client.SocketListener
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.QueryResultDto
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.utils.types.limit
import de.mineking.hexo.utils.types.offset
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngineBase
import io.ktor.client.engine.HttpClientEngineConfig
import io.ktor.client.engine.callContext
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpProtocolVersion
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.date.GMTDate
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.InternalAPI
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlin.reflect.KType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Instant

class HmdSessionObservationBehaviorTest {
    @Test
    fun `older revisions do not regress a joined session and later snapshots preserve joined access`() = runTest {
        val client = createClient()
        try {
            val socket = FakeSessionSocket(sessionDto(revision = 2, access = SessionAccessDto.Joined(PLAYER)))
            val observation = observation(client, socket)
            observation.start()
            val active = backgroundScope.launch { observation.flow.collect {} }
            try {
                val initial = observation.flow.first { it is EntityState.Data }
                assertIs<JoinedSession>((initial as EntityState.Data).value)

                observation.update(
                    1,
                    sessionDto(revision = 1, access = SessionAccessDto.Spectator),
                )
                val afterStale = observation.flow.value
                val staleSession = assertIs<JoinedSession>((afterStale as EntityState.Data<*>).value)
                assertEquals(GameMode.Casual, staleSession.gameOptions.mode)

                observation.update(1, sessionDto(revision = 3, access = SessionAccessDto.Spectator))
                val afterCurrent = observation.flow.value
                assertIs<JoinedSession>((afterCurrent as EntityState.Data).value)
            } finally {
                active.cancel()
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun `removed lobby player can observe and rejoin with a new player id`() = runTest {
        val client = createClient()
        try {
            val original = sessionDto(revision = 2)
            val opponent = original.players.single().copy(id = PlayerId("opponent"), color = CellOwner.O)
            val joined = original.copy(players = original.players + opponent)
            val socket = FakeSessionSocket(joined)
            val observation = observation(client, socket)
            observation.start()
            val active = backgroundScope.launch { observation.flow.collect {} }
            try {
                val initial = observation.flow.first { it is EntityState.Data }
                assertEquals(PLAYER, assertIs<JoinedSession>((initial as EntityState.Data).value).self.id)

                val removed = joined.copy(
                    revision = 3,
                    access = SessionAccessDto.Joinable,
                    players = listOf(opponent),
                )
                observation.acknowledge(1, removed)
                val available = assertIs<JoinableSession>((observation.flow.value as EntityState.Data<*>).value)
                assertEquals(listOf(opponent.id), available.players.map { it.id })
                observation.acknowledge(1, joined)
                assertIs<JoinableSession>((observation.flow.value as EntityState.Data<*>).value)

                val newPlayer = original.players.single().copy(id = PlayerId("rejoined"))
                val rejoined = removed.copy(
                    revision = 4,
                    access = SessionAccessDto.Joined(newPlayer.id),
                    players = listOf(opponent, newPlayer),
                )
                observation.acknowledge(1, rejoined)
                val current = assertIs<JoinedSession>((observation.flow.value as EntityState.Data<*>).value)
                assertEquals(newPlayer.id, current.self.id)
                assertTrue(assertIs<SessionState.Detailed.Lobby>(current.state).readyPlayers.isEmpty())

                observation.acknowledge(1, joined)
                val afterStale = assertIs<JoinedSession>((observation.flow.value as EntityState.Data<*>).value)
                assertEquals(newPlayer.id, afterStale.self.id)
                observation.update(1, rejoined.copy(revision = 5, access = SessionAccessDto.Spectator))
                val afterCurrent = assertIs<JoinedSession>((observation.flow.value as EntityState.Data<*>).value)
                assertEquals(newPlayer.id, afterCurrent.self.id)
            } finally {
                active.cancel()
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun `finished remains active until a closed acknowledgement terminates observation`() = runTest {
        val client = createClient()
        try {
            val socket = FakeSessionSocket(
                sessionDto(revision = 1, state = inGame()),
            )
            var closedCalls = 0
            val observation = SessionObservation(client, socket, SESSION, {}, { closedCalls++ })
            observation.start()
            val active = backgroundScope.launch { observation.flow.collect {} }
            try {
                observation.flow.first { it is EntityState.Data }
                observation.update(
                    1,
                    sessionDto(
                        revision = 2,
                        state = SessionStateDto.Finished(RESULT, emptyList()),
                    ),
                )
                val retained = observation.flow.value
                assertIs<SessionState.Detailed.Finished>(assertIs<GameSession>((retained as EntityState.Data<*>).value).state)
                assertEquals(0, closedCalls)

                observation.acknowledge(
                    1,
                    sessionDto(revision = 3, state = SessionStateDto.Closed(emptyList())),
                )
                val refined = observation.flow.value
                val refinedSession = assertIs<JoinedSession>((refined as EntityState.Data<*>).value)
                assertIs<SessionState.Detailed.Closed>(refinedSession.state)
                assertEquals(1, closedCalls)

                observation.update(1, sessionDto(revision = 4, state = inGame()))
                observation.acknowledge(1, sessionDto(revision = 1))
                val afterIgnoredUpdate = (observation.flow.value as EntityState.Data<*>).value
                assertIs<SessionState.Detailed.Closed>((afterIgnoredUpdate as JoinedSession).state)
            } finally {
                active.cancel()
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun `closed snapshot retains joined access history and self contained game ended events`() = runTest {
        val client = createClient()
        try {
            val socket = FakeSessionSocket(sessionDto(revision = 1, state = inGame()))
            val observation = observation(client, socket)
            observation.start()
            val active = backgroundScope.launch { observation.flow.collect {} }
            try {
                observation.flow.first { it is EntityState.Data }
                val previous = sessionDto(revision = 1)
                val game = FinishedGameSnapshotDto(
                    id = GameId("archived"),
                    sessionId = SESSION,
                    startedAt = Instant.fromEpochMilliseconds(1),
                    options = previous.options,
                    result = RESULT,
                    players = previous.players.map { FinishedGamePlayerDto(it.id, it.profile, it.color) },
                    moveCount = 0,
                )
                observation.update(1, previous.copy(
                    revision = 2,
                    state = SessionStateDto.Closed(listOf(game)),
                    game = null,
                    players = emptyList(),
                    chat = SessionChatDto(messages = listOf(SessionChatMessageDto.System(
                        SessionChatMessageId("ended"),
                        Instant.fromEpochMilliseconds(2),
                        SessionChatSystemEventDto.GameEnded(game),
                    ))),
                ))
                val session = assertIs<JoinedSession>((observation.flow.value as EntityState.Data<*>).value)
                val history = assertIs<SessionState.Detailed.Closed>(session.state).games
                assertEquals(listOf(game.id), history.map { it.id })
                assertEquals(PLAYER, session.self.id)
                assertEquals(false, assertIs<MutableSessionChat>(session.chat).enabled)
                val event = assertIs<SessionChatSystemEvent.GameEnded>(
                    assertIs<SessionChatMessage.System>(session.chat!!.messages.single()).event,
                )
                assertEquals(game.id, event.game.id)
                assertEquals(event.game.players.single(), event.game.result.winner)
                observation.update(1, previous.copy(revision = 3))
                assertIs<SessionState.Detailed.Closed>((observation.flow.value as EntityState.Data<*>).value.let { it as JoinedSession }.state)
            } finally {
                active.cancel()
            }
        } finally {
            client.close()
        }
    }

    @Test
    fun `closed watch responses are published and evicted so later observations refetch`() = runTest {
        val client = createClient()
        try {
            val socket = FakeSessionSocket(sessionDto(revision = 2, state = SessionStateDto.Closed(emptyList())))
            val repository = SessionRepositoryImpl(client, socket)
            val first = repository.observeSession(SESSION)
            val terminal = first.first { it is EntityState.Data }
            assertIs<SessionState.Detailed.Closed>((terminal as EntityState.Data).value.state)
            assertTrue(repository.sessions.value.isEmpty())

            val second = repository.observeSession(SESSION)
            assertNotSame(first, second)
            second.first { it is EntityState.Data }
            assertEquals(2, socket.watches)
            assertTrue(repository.sessions.value.isEmpty())
            assertIs<SessionState.Detailed.Closed>((first.value as EntityState.Data).value.state)
        } finally {
            client.close()
        }
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `terminal event before create ack is refined without resurrecting cached sessions`() = runTest {
        val client = createClient()
        try {
            val initial = sessionDto(revision = 1)
            val socket = FakeSessionSocket(initial)
            val acknowledgement = CompletableDeferred<SessionDto>()
            socket.createAcknowledgement = acknowledgement
            val repository = SessionRepositoryImpl(client, socket)
            val operation = repository.createSession(initial.options)
            val result = async { operation.first { it is EntityState.Data } }
            socket.createRequested.await()
            socket.emit(SessionSocketUpdatedEvent(initial.copy(
                revision = 2,
                state = SessionStateDto.Closed(emptyList()),
                access = SessionAccessDto.Spectator,
                players = emptyList(),
            )))
            acknowledgement.complete(initial)
            val joined = assertIs<JoinedSession>((result.await() as EntityState.Data).value)
            assertIs<SessionState.Detailed.Closed>(joined.state)
            assertTrue(repository.sessions.value.isEmpty())
            assertEquals(0, socket.watches)

            val fresh = repository.observeSession(SESSION)
            val terminal = backgroundScope.launch { fresh.collect {} }
            fresh.first { it is EntityState.Data }
            runCurrent()
            assertEquals(1, socket.watches)
            terminal.cancel()
        } finally {
            client.close()
        }
    }

    @Test
    fun `closure arriving during the operation acknowledgement handoff is not lost`() = runTest {
        val client = createClient()
        try {
            val initial = sessionDto(revision = 1)
            val acknowledgement = CompletableDeferred<SessionDto>()
            val socket = FakeSessionSocket(initial)
            socket.createAcknowledgement = acknowledgement
            val repository = SessionRepositoryImpl(client, socket)
            val operation = repository.createSession(initial.options)
            val joined = async { operation.first { it is EntityState.Data } }
            socket.createRequested.await()

            val paused = CompletableDeferred<Unit>()
            val resume = CompletableDeferred<Unit>()
            val update = async {
                // Pause after the global handlers, before the operation's temporary listener.
                socket.emit(SessionSocketUpdatedEvent(initial.copy(revision = 2, state = SessionStateDto.Closed(emptyList())))) {
                    paused.complete(Unit)
                    resume.await()
                }
            }
            paused.await()
            acknowledgement.complete(initial)
            joined.await()
            val terminal = async {
                operation.first { it is EntityState.Data && it.value.state is SessionState.Detailed.Closed }
            }
            resume.complete(Unit)
            update.await()
            terminal.await()
            assertTrue(repository.sessions.value.isEmpty())
        } finally {
            client.close()
        }
    }

    @Test
    fun `closed operation acknowledgement terminates without acquiring a watch`() = runTest {
        val client = createClient()
        try {
            val closed = sessionDto(revision = 2, state = SessionStateDto.Closed(emptyList()))
            val socket = FakeSessionSocket(closed)
            val repository = SessionRepositoryImpl(client, socket)
            val operation = repository.createSession(closed.options)
            val terminal = operation.first { it is EntityState.Data }
            assertIs<SessionState.Detailed.Closed>((terminal as EntityState.Data).value.state)
            assertEquals(0, socket.watches)
            assertTrue(repository.sessions.value.isEmpty())
            repository.observeSession(SESSION).first { it is EntityState.Data }
            assertEquals(1, socket.watches)
        } finally {
            client.close()
        }
    }

    @Test
    fun `HTTP closed detail requests with a socket refetch without watching or caching`() = runTest {
        val initial = sessionDto(revision = 1)
        val game = FinishedGameSnapshotDto(
            GameId("archived"), SESSION, Instant.fromEpochMilliseconds(1), initial.options, RESULT,
            initial.players.map { FinishedGamePlayerDto(it.id, it.profile, it.color) }, 0,
        )
        val closed = sessionDto(revision = 2, state = SessionStateDto.Closed(listOf(game)))
        var detailRequests = 0
        val client = createClient { request ->
            if (request.url.encodedPath == "/sessions/${SESSION.value}") {
                detailRequests++
                Json.encodeToString<Result<SessionDto, SessionQueryError>>(Result.Success(closed))
            } else {
                """{"entries":[],"totalCount":0}"""
            }
        }
        try {
            val socket = FakeSessionSocket(sessionDto(revision = 1))
            val repository = SessionRepositoryImpl(client, socket)
            repeat(2) {
                val result = repository.getSession(SESSION)
                assertTrue(result.isSuccess())
                val state = assertIs<SessionState.Detailed.Closed>(result.value.state)
                assertEquals(listOf(game.id), state.games.map { it.id })
                assertTrue(repository.sessions.value.isEmpty())
            }
            assertEquals(2, detailRequests)
            assertEquals(0, socket.watches)

            val active = repository.observeSession(SESSION)
            val subscriber = backgroundScope.launch { active.collect {} }
            active.first { it is EntityState.Data }
            assertEquals(1, repository.sessions.value.size)
            assertTrue(repository.getSession(SESSION).isSuccess())
            assertIs<SessionState.Detailed.Closed>((active.value as EntityState.Data).value.state)
            assertTrue(repository.sessions.value.isEmpty())
            assertNotSame(active, repository.observeSession(SESSION))
            assertEquals(3, detailRequests)
            assertEquals(1, socket.watches)
            subscriber.cancel()
        } finally {
            client.close()
        }
    }

    @Test
    fun `late live HTTP response cannot reinsert a closed session into the lobby cache`() = runTest {
        val started = CompletableDeferred<Unit>()
        val response = CompletableDeferred<String>()
        val initial = sessionDto(revision = 1)
        val client = createClient { request ->
            if (request.url.encodedPath == "/sessions/${SESSION.value}") {
                started.complete(Unit)
                response.await()
            } else {
                """{"entries":[],"totalCount":0}"""
            }
        }
        try {
            val socket = FakeSessionSocket(initial)
            val repository = SessionRepositoryImpl(client, socket)
            val observed = repository.observeSession(SESSION)
            val subscriber = backgroundScope.launch { observed.collect {} }
            observed.first { it is EntityState.Data }
            val request = async { repository.getSession(SESSION) }
            started.await()
            socket.emit(SessionSocketUpdatedEvent(initial.copy(revision = 2, state = SessionStateDto.Closed(emptyList()))))
            assertTrue(repository.sessions.value.isEmpty())
            response.complete(Json.encodeToString<Result<SessionDto, SessionQueryError>>(Result.Success(initial)))
            assertTrue(request.await().isSuccess())
            assertTrue(repository.sessions.value.isEmpty())
            subscriber.cancel()
        } finally {
            client.close()
        }
    }

    @Test
    fun `late lobby page cannot reinsert a closed session into the cache`() = runTest {
        val started = CompletableDeferred<Unit>()
        val response = CompletableDeferred<String>()
        val initial = sessionDto(revision = 1)
        val client = createClient { request ->
            if (request.url.encodedPath == "/sessions" && request.url.parameters["offset"] == "100") {
                started.complete(Unit)
                response.await()
            } else {
                """{"entries":[],"totalCount":0}"""
            }
        }
        try {
            val socket = FakeSessionSocket(initial)
            val repository = SessionRepositoryImpl(client, socket)
            val observed = repository.observeSession(SESSION)
            val subscriber = backgroundScope.launch { observed.collect {} }
            observed.first { it is EntityState.Data }
            val request = async { repository.getSessions(Selector.offset(100).limit(1)).toList() }
            started.await()
            socket.emit(SessionSocketUpdatedEvent(initial.copy(revision = 2, state = SessionStateDto.Closed(emptyList()))))
            response.complete(Json.encodeToString(QueryResultDto(listOf(initial.toSummary()), 101)))
            assertEquals(1, request.await().size)
            assertTrue(repository.sessions.value.isEmpty())
            subscriber.cancel()
        } finally {
            client.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class, InternalAPI::class)
    private fun TestScope.createClient(
        response: suspend (HttpRequestData) -> String = { """{"entries":[],"totalCount":0}""" },
    ): HmdApiClient {
        val engine = object : HttpClientEngineBase("test") {
            override val dispatcher: CoroutineDispatcher = StandardTestDispatcher(testScheduler)
            override val config = HttpClientEngineConfig()

            override suspend fun execute(data: HttpRequestData) = HttpResponseData(
                statusCode = HttpStatusCode.OK,
                requestTime = GMTDate(),
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
                version = HttpProtocolVersion.HTTP_1_1,
                body = ByteReadChannel(response(data)),
                callContext = callContext(),
            )
        }
        return HmdApiClient(
            client = HmdHttpClient("http://localhost", HttpClient(engine) {
                install(ContentNegotiation) { json() }
            }, enableSocket = false),
            authenticationController = AuthenticationControllerFactory.None,
        )
    }

    private fun observation(client: HmdApiClient, socket: FakeSessionSocket) = SessionObservation(
        client = client,
        socket = socket,
        id = SESSION,
        onUpdate = {},
        onClosed = {},
    )

    private class FakeSessionSocket(initial: SessionDto) :
        AbstractSocketIOClient<SessionSocketEvent, SessionSocketRequest>() {
        private val initialResult = Result.Success(initial)
        var watches = 0
        var createAcknowledgement: CompletableDeferred<SessionDto>? = null
        val createRequested = CompletableDeferred<Unit>()
        private val listeners = mutableListOf<suspend (SocketIOEvent<SessionSocketEvent>) -> Unit>()

        suspend fun emit(event: SessionSocketEvent, beforeLastListener: suspend () -> Unit = {}) {
            val handlers = listeners.toList()
            handlers.forEachIndexed { index, listener ->
                if (index == handlers.lastIndex) beforeLastListener()
                listener(SocketIOEvent(event, emptyArray(), connectionId.value))
            }
        }

        override val format = Json
        override val connectionStarted = true
        override val connected = MutableStateFlow(true)
        override val connectionId = MutableStateFlow(1L)

        override fun request(request: SessionSocketRequest, vararg raw: Any) = Unit

        @Suppress("UNCHECKED_CAST")
        override suspend fun <A : Any> requestAwait(
            request: SessionSocketRequest,
            vararg raw: Any,
            ack: DeserializationStrategy<A>,
        ): A {
            if (request is SessionSocketWatchRequest) watches++
            if (request is SessionSocketCreateRequest) {
                createRequested.complete(Unit)
                createAcknowledgement?.let { return Result.Success(it.await()) as A }
            }
            return initialResult as A
        }

        override fun listenAll(handler: suspend (SocketIOEvent<SessionSocketEvent>) -> Unit): SocketListener {
            listeners.add(handler)
            return object : SocketListener {
                override fun remove() {
                    listeners.remove(handler)
                }
            }
        }

        override suspend fun awaitEvent(
            expected: KType,
            failOnOther: Boolean,
            matches: (SessionSocketEvent) -> Boolean,
        ): SocketIOEvent<SessionSocketEvent> = error("No socket events are expected in this test")

        override fun connect(): Deferred<SocketIOConnection<SessionSocketEvent, SessionSocketRequest>> =
            CompletableDeferred(this)
        override fun disconnect() = Unit
        override suspend fun awaitServerDisconnect() = Unit
        override fun onServerDisconnect(block: () -> Unit) = Unit
    }

    private fun sessionDto(
        revision: Long,
        access: SessionAccessDto = SessionAccessDto.Joined(PLAYER),
        state: SessionStateDto = SessionStateDto.Lobby(emptyList()),
        game: GameStateDto? = GameStateDto(GameId("game"), emptyList()),
    ) = SessionDto(
        id = SESSION,
        options = object : GameOptions {
            override val mode = GameMode.Casual
            override val visibility = GameVisibility.Public
            override val timeControl = TimeControl.Unlimited
            override val firstPlayer = FirstPlayer.Host
        },
        createdAt = Instant.fromEpochMilliseconds(0),
        startedAt = if (state is SessionStateDto.Game) Instant.fromEpochMilliseconds(1) else null,
        revision = revision,
        state = state,
        players = listOf(
            SessionPlayerDto(
                id = PLAYER,
                profile = ProfileReferenceDto(ProfileId("profile"), null, "Player", null),
                connectionStatus = SessionPlayerConnectionStatusDto.Connected,
                clock = null,
                color = CellOwner.X,
            ),
        ),
        game = game,
        access = access,
        chat = SessionChatDto(),
    )

    private fun inGame() = SessionStateDto.InGame(
        currentTurn = TURN,
        canAbort = true,
        canClaimWin = false,
        canOfferDraw = false,
        drawOffer = null,
    )

    private companion object {
        val SESSION = SessionId("session")
        val PLAYER = PlayerId("player")
        val TURN = SessionTurnDto(PLAYER, 1, null)
        val RESULT = GameResultDto(PLAYER, Duration.ZERO, GameFinishReasonDto.Regular(0))
    }
}
