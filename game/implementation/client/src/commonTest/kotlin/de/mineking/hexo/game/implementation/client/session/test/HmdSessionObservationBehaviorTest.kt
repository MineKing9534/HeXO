package de.mineking.hexo.game.implementation.client.session.test

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.implementation.client.AuthenticationControllerFactory
import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.HmdHttpClient
import de.mineking.hexo.game.implementation.client.session.SessionObservation
import de.mineking.hexo.game.implementation.protocol.GameStateDto
import de.mineking.hexo.game.implementation.protocol.ProfileReferenceDto
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionTurnDto
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.game.PlayerId
import de.mineking.hexo.game.model.profile.ProfileId
import de.mineking.hexo.game.model.session.GameSession
import de.mineking.hexo.game.model.session.JoinableSession
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.socketio.client.SocketIOConnection
import de.mineking.hexo.utils.socketio.client.SocketIOEvent
import de.mineking.hexo.utils.socketio.client.SocketListener
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.Result
import io.ktor.client.HttpClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlin.reflect.KType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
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
                    sessionDto(revision = 1, ratedOption = false, access = SessionAccessDto.Spectator),
                )
                val afterStale = observation.flow.value
                val staleSession = assertIs<JoinedSession>((afterStale as EntityState.Data<*>).value)
                assertTrue(staleSession.gameOptions.rated)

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
    fun `terminal acknowledgement can refine an incomplete terminal snapshot`() = runTest {
        val client = createClient()
        try {
            val socket = FakeSessionSocket(
                sessionDto(revision = 1, state = inGame(), closed = false),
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
                        closed = true,
                        game = null,
                    ),
                )
                val retained = observation.flow.value
                assertIs<GameSession>((retained as EntityState.Data<*>).value)

                observation.acknowledge(
                    1,
                    sessionDto(revision = 3, state = SessionStateDto.Finished(RESULT, emptyList()), closed = true),
                )
                val refined = observation.flow.value
                val refinedSession = assertIs<GameSession>((refined as EntityState.Data<*>).value)
                assertIs<SessionState.Detailed.Finished>(refinedSession.state)
                assertEquals(1, closedCalls)

                observation.update(1, sessionDto(revision = 4, state = inGame(), closed = false))
                val afterIgnoredUpdate = (observation.flow.value as EntityState.Data<*>).value
                assertIs<SessionState.Detailed.Finished>((afterIgnoredUpdate as GameSession).state)
            } finally {
                active.cancel()
            }
        } finally {
            client.close()
        }
    }

    private fun createClient() = HmdApiClient(
        client = HmdHttpClient("http://localhost", HttpClient(), enableSocket = false),
        authenticationController = AuthenticationControllerFactory.None,
    )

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
        ): A = initialResult as A

        override fun listenAll(handler: suspend (SocketIOEvent<SessionSocketEvent>) -> Unit) = object : SocketListener {
            override fun remove() = Unit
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
        ratedOption: Boolean = true,
        access: SessionAccessDto = SessionAccessDto.Joined(PLAYER),
        state: SessionStateDto = SessionStateDto.Lobby(emptyList()),
        closed: Boolean = false,
        game: GameStateDto? = GameStateDto(emptyList()),
    ) = SessionDto(
        id = SESSION,
        options = object : GameOptions {
            override val rated = ratedOption
            override val visibility = GameVisibility.Public
            override val timeControl = TimeControl.Unlimited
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
        closed = closed,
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
