package de.mineking.hexo.game.implementation.service.session.test

import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.database.DatabaseError
import de.mineking.hexo.database.DatabaseManager
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.service.auth.ClientId
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.profile.ProfileRepository
import de.mineking.hexo.game.implementation.service.session.ServerSession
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

        val spectatorWatch = spectator.run { session.observe(socket("spectator")) }
        assertIs<Result.Success<Unit>>(spectatorWatch)

        val publication = session.publication()
        val snapshot = publication.forUser(spectator)
        assertIs<SessionStateDto.InGame>(snapshot.state)
        assertEquals(2, snapshot.players.size)
        assertEquals(SessionAccessDto.Spectator, snapshot.access)
        assertIs<SessionAccessDto.Joined>(publication.forUser(firstUser).access)
        assertIs<SessionAccessDto.Joined>(publication.forUser(secondUser).access)

        val thirdJoin = spectator.run { service.joinSession(session.id, socket("third")) }
        assertEquals(NoEmptySeatError, assertIs<Result.Error<*>>(thirdJoin).error)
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

        firstUser.run { session.disconnect(initialSocket(firstUser)) }
        val orphanedPlayer = session.publication().forUser(firstUser).players
            .single { it.color == CellOwner.entries.first() }
        assertEquals(SessionPlayerConnectionStatusDto.Orphaned, orphanedPlayer.connectionStatus)

        assertIs<Result.Success<Unit>>(firstUser.run { session.observe(socket("first-reconnected")) })
        advanceTimeBy(30.seconds)
        runCurrent()

        val snapshot = session.publication().forUser(firstUser)
        assertIs<SessionStateDto.InGame>(snapshot.state)
        assertEquals(
            SessionPlayerConnectionStatusDto.Connected,
            snapshot.players.single { it.color == CellOwner.entries.first() }.connectionStatus,
        )
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `disconnect expiry awards the game to the connected player`() = runTest {
        val service = createService(backgroundScope)
        val disconnectedUser = anonymousUser("disconnected")
        val connectedUser = anonymousUser("connected")
        val session = createSession(service, disconnectedUser)
        val connectedJoin = connectedUser.run { service.joinSession(session.id, socket("connected")) }
        assertIs<Result.Success<ServerSession>>(connectedJoin)

        disconnectedUser.run { session.disconnect(initialSocket(disconnectedUser)) }
        advanceTimeBy(30.seconds)
        runCurrent()

        val result = session.publication().forUser(connectedUser)
        val finished = assertIs<SessionStateDto.Finished>(result.state)
        val players = result.players
        val disconnectedPlayer = players.single { it.color == CellOwner.entries.first() }
        val connectedPlayer = players.single { it.color == CellOwner.entries[1] }

        assertEquals(connectedPlayer.id, finished.result.winnerId)
        assertEquals(GameFinishReasonDto.Disconnect(disconnectedPlayer.id), finished.result.reason)
        assertEquals(SessionPlayerConnectionStatusDto.Disconnected, disconnectedPlayer.connectionStatus)
        assertIs<Result.Success<ServerSession>>(service.getSession(session.id))
    }

    @Test
    fun `disconnecting the only lobby player closes and removes the session`() = runTest {
        val service = createService(backgroundScope)
        val user = anonymousUser("lobby-player")
        val session = createSession(service, user)

        user.run { session.disconnect(initialSocket(user)) }

        val finalSnapshot = session.publication().forUser(user)
        assertTrue(finalSnapshot.closed)
        assertEquals(SessionPlayerConnectionStatusDto.Disconnected, finalSnapshot.players.single().connectionStatus)
        assertIs<Result.Error<*>>(service.getSession(session.id))
    }

    private suspend fun createSession(service: SessionService, user: User.Anonymous): ServerSession {
        val result = user.run { service.createAndJoinSession(options, initialSocket(user)) }
        return assertIs<Result.Success<ServerSession>>(result).value
    }

    private fun createService(scope: kotlinx.coroutines.CoroutineScope) = SessionService(
        ProfileRepository(UnusedDatabaseManager),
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

        override suspend fun <T> transaction(
            readOnly: Boolean,
            block: suspend Transaction.() -> T,
        ): Result<T, DatabaseError> = error("Database transactions are not used for anonymous sessions")

        override fun close() = Unit
    }
}
