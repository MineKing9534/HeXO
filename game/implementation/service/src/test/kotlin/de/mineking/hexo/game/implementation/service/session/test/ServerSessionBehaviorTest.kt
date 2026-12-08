package de.mineking.hexo.game.implementation.service.session.test

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.database.DatabaseError
import de.mineking.hexo.database.DatabaseManager
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.service.auth.ClientId
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.game.GameRepository
import de.mineking.hexo.game.implementation.service.profile.ProfileRepository
import de.mineking.hexo.game.implementation.service.session.ServerSession
import de.mineking.hexo.game.implementation.service.session.ServerSessionState
import de.mineking.hexo.game.implementation.service.session.SessionService
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.session.NoEmptySeatError
import de.mineking.hexo.utils.socketio.server.SocketId
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.StringFormat
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ServerSessionBehaviorTest {
    @Test
    fun `joining fills two seats and starts a game without granting spectators a seat`() = runTest {
        val service = createService(backgroundScope)
        val firstUser = anonymousUser("first")
        val secondUser = anonymousUser("second")
        val spectator = anonymousUser("spectator")
        val session = createSession(service, firstUser)

        val secondJoin = secondUser.run { service.joinSession(session.id, socket("second")) }
        assertIs<Result.Success<ServerSession>>(secondJoin)
        firstUser.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }
        secondUser.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }

        val spectatorWatch = spectator.run { session.observe(socket("spectator")) }
        assertIs<Result.Success<Unit>>(spectatorWatch)
        assertIs<SessionStateDto.Lobby>(spectator.run { session.toDto() }.state)

        confirmReady(session, firstUser)
        confirmReady(session, secondUser)
        val snapshot = spectator.run { session.toDto() }
        assertIs<SessionStateDto.InGame>(snapshot.state)
        assertEquals(2, snapshot.players.size)
        assertEquals(SessionAccessDto.Spectator, snapshot.access)
        assertIs<SessionAccessDto.Joined>(firstUser.run { session.toDto() }.access)
        assertIs<SessionAccessDto.Joined>(secondUser.run { session.toDto() }.access)

        val thirdJoin = spectator.run { service.joinSession(session.id, socket("third")) }
        assertEquals(NoEmptySeatError, assertIs<Result.Error<*>>(thirdJoin).error)
    }

    @Test
    fun `joining after a lobby seat is vacated reuses the vacant color`() = runTest {
        val service = createService(backgroundScope)
        val departingUser = anonymousUser("departing")
        val remainingUser = anonymousUser("remaining")
        val joiningUser = anonymousUser("joining")
        val session = createSession(service, departingUser)
        assertIs<Result.Success<ServerSession>>(
            remainingUser.run { service.joinSession(session.id, socket("remaining")) },
        )

        departingUser.run { session.disconnect(initialSocket(departingUser)) }
        val result = joiningUser.run { service.joinSession(session.id, socket("joining")) }

        assertIs<Result.Success<ServerSession>>(result)
        remainingUser.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }
        joiningUser.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }
        val snapshot = joiningUser.run { session.toDto() }
        assertIs<SessionStateDto.InGame>(snapshot.state)
        assertEquals(2, snapshot.players.size)
        assertEquals(2, snapshot.players.map { it.color }.distinct().size)
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `reconnecting before disconnect expiry keeps the game active`() = runTest {
        val service = createService(backgroundScope)
        val firstUser = anonymousUser("first")
        val secondUser = anonymousUser("second")
        val session = createSession(service, firstUser)
        val secondJoin = secondUser.run { service.joinSession(session.id, socket("second")) }
        assertIs<Result.Success<ServerSession>>(secondJoin)
        confirmReady(session, firstUser)
        confirmReady(session, secondUser)

        firstUser.run { session.disconnect(initialSocket(firstUser)) }
        val orphanedPlayer = firstUser.run { session.toDto() }.players
            .single { it.color == CellOwner.entries.first() }
        assertEquals(SessionPlayerConnectionStatusDto.Orphaned, orphanedPlayer.connectionStatus)

        assertIs<Result.Success<Unit>>(firstUser.run { session.observe(socket("first-reconnected")) })
        advanceTimeBy(30.seconds)
        runCurrent()

        val snapshot = firstUser.run { session.toDto() }
        assertIs<SessionStateDto.InGame>(snapshot.state)
        assertEquals(
            SessionPlayerConnectionStatusDto.Connected,
            snapshot.players.single { it.color == CellOwner.entries.first() }.connectionStatus,
        )
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `disconnect expiry lets the connected player claim the win`() = runTest {
        val service = createService(backgroundScope)
        val disconnectedUser = anonymousUser("disconnected")
        val connectedUser = anonymousUser("connected")
        val session = createSession(service, disconnectedUser)
        val connectedJoin = connectedUser.run { service.joinSession(session.id, socket("connected")) }
        assertIs<Result.Success<ServerSession>>(connectedJoin)
        confirmReady(session, disconnectedUser)
        confirmReady(session, connectedUser)

        disconnectedUser.run { session.disconnect(initialSocket(disconnectedUser)) }
        advanceTimeBy(1.minutes)
        runCurrent()

        val disconnectedSnapshot = connectedUser.run { session.toDto() }
        val inGame = assertIs<SessionStateDto.InGame>(disconnectedSnapshot.state)
        assertTrue(inGame.canClaimWin)
        val claim = connectedUser.run {
            session.withState<ServerSessionState.InGame> { claimWin() }
        }
        assertIs<Result.Success<Unit>>(claim)

        val result = connectedUser.run { session.toDto() }
        val finished = assertIs<SessionStateDto.Finished>(result.state)
        val players = result.players
        val disconnectedPlayer = players.single { it.color == CellOwner.entries.first() }
        val connectedPlayer = players.single { it.color == CellOwner.entries[1] }

        assertTrue(inGame.canClaimWin)
        assertEquals(SessionPlayerConnectionStatusDto.Disconnected, disconnectedPlayer.connectionStatus)
        assertIs<Result.Success<ServerSession>>(service.getSession(session.id))
    }

    @Test
    fun `disconnecting the only lobby player closes and removes the session`() = runTest {
        val service = createService(backgroundScope)
        val user = anonymousUser("lobby-player")
        val session = createSession(service, user)

        user.run { session.disconnect(initialSocket(user)) }

        val finalSnapshot = user.run { session.toDto() }
        assertTrue(finalSnapshot.closed)
        assertTrue(finalSnapshot.players.isEmpty())
        assertIs<Result.Error<*>>(service.getSession(session.id))
    }

    @Test
    fun `lobby seat is retained until the last player connection disconnects`() = runTest {
        val service = createService(backgroundScope)
        val user = anonymousUser("lobby-player")
        val session = createSession(service, user)
        val otherConnection = socket("other-tab")
        assertIs<Result.Success<Unit>>(user.run { session.observe(otherConnection) })
        assertIs<Result.Success<Unit>>(user.run { session.sendMessage("Hello") })

        user.run { session.disconnect(initialSocket(user)) }
        val connected = user.run { session.toDto() }
        assertEquals(SessionPlayerConnectionStatusDto.Connected, connected.players.single().connectionStatus)
        assertEquals(false, connected.closed)
        assertIs<Result.Success<ServerSession>>(service.getSession(session.id))

        user.run { session.disconnect(otherConnection) }
        val closed = user.run { session.toDto() }
        assertTrue(closed.players.isEmpty())
        assertTrue(closed.closed)
        assertEquals(SessionChatParticipantTypeDto.Spectator, closed.chat.participants.single().type)
        assertEquals(1, closed.chat.messages.size)
        assertIs<Result.Error<*>>(service.getSession(session.id))
    }

    @Test
    fun `lobby readiness resets when an opponent loses their last connection`() = runTest {
        val service = createService(backgroundScope)
        val first = anonymousUser("first")
        val second = anonymousUser("second")
        val replacement = anonymousUser("replacement")
        val session = createSession(service, first)
        assertIs<Result.Success<ServerSession>>(second.run { service.joinSession(session.id, initialSocket(second)) })
        val otherTab = socket("second-other-tab")
        assertIs<Result.Success<Unit>>(second.run { session.observe(otherTab) })
        val firstId = first.run { session.toDto() }.players.first().id
        first.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }

        second.run { session.disconnect(initialSocket(second)) }
        val stillConnected = first.run { session.toDto() }
        assertEquals(listOf(firstId), assertIs<SessionStateDto.Lobby>(stillConnected.state).readyPlayerIds)

        second.run { session.disconnect(otherTab) }
        val disconnected = first.run { session.toDto() }
        assertTrue(assertIs<SessionStateDto.Lobby>(disconnected.state).readyPlayerIds.isEmpty())
        assertEquals(listOf(firstId), disconnected.players.map { it.id })

        assertIs<Result.Success<ServerSession>>(replacement.run {
            service.joinSession(session.id, initialSocket(replacement))
        })
        replacement.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }
        val waiting = first.run { session.toDto() }
        assertEquals(1, assertIs<SessionStateDto.Lobby>(waiting.state).readyPlayerIds.size)
        first.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }
        assertIs<SessionStateDto.InGame>(first.run { session.toDto() }.state)
    }

    private suspend fun createSession(service: SessionService, user: User.Anonymous): ServerSession {
        val result = user.run { service.createAndJoinSession(options, initialSocket(user)) }
        return assertIs<Result.Success<ServerSession>>(result).value
    }

    private suspend fun confirmReady(session: ServerSession, user: User.Anonymous) {
        user.run { session.withState<ServerSessionState.Lobby> { ready() } }
    }

    private fun createService(scope: kotlinx.coroutines.CoroutineScope) = SessionService(
        ProfileRepository(UnusedDatabaseManager),
        GameRepository(UnusedDatabaseManager),
        scope,
    )

    private fun anonymousUser(id: String) = User.Anonymous(ClientId(id))

    private fun socket(id: String) = SocketId(id)

    private fun initialSocket(user: User.Anonymous) = socket("${user.clientId.value}-initial")

    private val options = object : GameOptions {
        override val rated = false
        override val visibility = GameVisibility.Public
        override val timeControl = TimeControl.Unlimited
    }

    private object UnusedDatabaseManager : DatabaseManager {
        override val notificationFormat: StringFormat = Json

        override suspend fun <T> listen(
            type: DeserializationStrategy<T>,
            handler: suspend (T) -> Unit,
        ): Nothing = error("Database notifications are not used in session tests")

        @Suppress("UNCHECKED_CAST")
        override suspend fun <T> transaction(
            readOnly: Boolean,
            block: suspend Transaction.() -> T,
        ): Result<T, DatabaseError> = Result.Success(Unit as T)

        override fun close() = Unit
    }
}
