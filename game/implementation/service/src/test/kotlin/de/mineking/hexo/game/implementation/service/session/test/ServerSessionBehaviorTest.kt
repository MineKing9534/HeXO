package de.mineking.hexo.game.implementation.service.session.test

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.database.DatabaseError
import de.mineking.hexo.database.DatabaseManager
import de.mineking.hexo.database.Transaction
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionChatMessageDto
import de.mineking.hexo.game.implementation.protocol.SessionChatParticipantTypeDto
import de.mineking.hexo.game.implementation.protocol.SessionChatSystemEventDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.service.auth.ClientId
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.game.GameRepository
import de.mineking.hexo.game.implementation.service.profile.ProfileRepository
import de.mineking.hexo.game.implementation.service.session.ServerSession
import de.mineking.hexo.game.implementation.service.session.ServerSessionState
import de.mineking.hexo.game.implementation.service.session.SessionService
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.session.NoEmptySeatError
import de.mineking.hexo.game.model.session.rated
import de.mineking.hexo.utils.socketio.server.SocketId
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.limit
import de.mineking.hexo.utils.types.offset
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
import kotlin.test.assertNull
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
        connectedUser.run {
            session.withState<ServerSessionState.InGame> {
                assertIs<Result.Success<Unit>>(claimWin())
            }
        }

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
        assertTrue(finalSnapshot.players.isEmpty())
        assertTrue(assertIs<SessionStateDto.Closed>(finalSnapshot.state).games.isEmpty())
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
        assertIs<SessionStateDto.Lobby>(connected.state)
        assertIs<Result.Success<ServerSession>>(service.getSession(session.id))

        user.run { session.disconnect(otherConnection) }
        val closed = user.run { session.toDto() }
        assertTrue(closed.players.isEmpty())
        assertIs<SessionStateDto.Closed>(closed.state)
        assertEquals(SessionChatParticipantTypeDto.Spectator, closed.chat.participants.single().type)
        assertEquals(1, closed.chat.messages.size)
        assertIs<Result.Error<*>>(service.getSession(session.id))
    }

    @Test
    fun `closed history includes every archived rematch and chat contains game snapshots`() = runTest {
        val service = createService(backgroundScope)
        val first = anonymousUser("first")
        val second = anonymousUser("second")
        val session = createSession(service, first)
        assertIs<Result.Success<ServerSession>>(second.run { service.joinSession(session.id, initialSocket(second)) })
        confirmReady(session, first)
        confirmReady(session, second)

        playUntilUnabortable(session, first, second)
        first.run { session.withState<ServerSessionState.InGame> { val _ = surrender() } }
        val firstGame = checkNotNull(first.run { session.toDto() }.game).id
        first.run { session.withState<ServerSessionState.Finished> { val _ = acceptRematch() } }
        second.run { session.withState<ServerSessionState.Finished> { val _ = acceptRematch() } }
        playUntilUnabortable(session, first, second)
        second.run { session.withState<ServerSessionState.InGame> { val _ = surrender() } }
        val secondGame = checkNotNull(first.run { session.toDto() }.game).id

        first.run { session.disconnect(initialSocket(first)) }
        second.run { session.disconnect(initialSocket(second)) }
        val snapshot = first.run { session.toDto() }
        val history = assertIs<SessionStateDto.Closed>(snapshot.state).games
        assertEquals(listOf(secondGame, firstGame), history.map { it.id })
        assertTrue(history.all { it.sessionId == session.id && it.players.size == 2 && it.moveCount == 7 })
        val events = snapshot.chat.messages.filterIsInstance<SessionChatMessageDto.System>()
            .mapNotNull { it.event as? SessionChatSystemEventDto.GameEnded }
        assertEquals(history.reversed(), events.map { it.game })
        assertIs<Result.Error<*>>(service.getSession(session.id))
    }

    @Test
    fun `aborted games have chat snapshots but are not archived in closed history`() = runTest {
        val service = createService(backgroundScope)
        val first = anonymousUser("first")
        val second = anonymousUser("second")
        val session = createSession(service, first)
        assertIs<Result.Success<ServerSession>>(second.run { service.joinSession(session.id, initialSocket(second)) })
        confirmReady(session, first)
        confirmReady(session, second)
        first.run { session.withState<ServerSessionState.InGame> { val _ = abort() } }
        first.run { session.disconnect(initialSocket(first)) }
        second.run { session.disconnect(initialSocket(second)) }

        val snapshot = first.run { session.toDto() }
        assertTrue(assertIs<SessionStateDto.Closed>(snapshot.state).games.isEmpty())
        val event = assertIs<SessionChatSystemEventDto.GameEnded>(
            snapshot.chat.messages.filterIsInstance<SessionChatMessageDto.System>().single().event,
        )
        assertIs<GameFinishReasonDto.Aborted>(event.game.result.reason)
        assertEquals(session.id, event.game.sessionId)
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

    @Test
    fun `direct summaries match full snapshots throughout the session lifecycle`() = runTest {
        val service = createService(backgroundScope)
        val first = anonymousUser("first")
        val second = anonymousUser("second")
        val spectator = anonymousUser("spectator")
        val session = createSession(service, first)

        suspend fun assertSummaries() {
            for (viewer in listOf(first, second, spectator)) {
                viewer.run { assertEquals(session.toDto().toSummary(), session.toSummary()) }
            }
        }

        assertSummaries()
        assertIs<Result.Success<ServerSession>>(second.run { service.joinSession(session.id, initialSocket(second)) })
        assertSummaries()
        confirmReady(session, first)
        confirmReady(session, second)
        assertSummaries()
        first.run { session.withState<ServerSessionState.InGame> { val _ = surrender() } }
        assertSummaries()
        first.run { session.disconnect(initialSocket(first)) }
        assertSummaries()
        second.run { session.disconnect(initialSocket(second)) }
        assertNull(spectator.run { session.toSummary() })
    }

    @Test
    fun `lobby summaries retain filtering ordering pagination and total count`() = runTest {
        val service = createService(backgroundScope)
        val viewer = anonymousUser("viewer")
        val waiting = createSession(service, anonymousUser("waiting"))
        val rated = createSession(service, anonymousUser("rated"), object : GameOptions by options {
            override val mode = GameMode.Rated
        })
        val _ = createSession(service, anonymousUser("private"), object : GameOptions by options {
            override val visibility = GameVisibility.Private
        })
        val first = anonymousUser("playing-first")
        val second = anonymousUser("playing-second")
        val playing = createSession(service, first)
        assertIs<Result.Success<ServerSession>>(second.run { service.joinSession(playing.id, initialSocket(second)) })
        confirmReady(playing, first)
        confirmReady(playing, second)

        val expected = viewer.run { listOf(waiting, rated, playing).map { it.toDto().toSummary() }.sorted() }
        val page = viewer.run { service.getSessions(Selector.offset(1).limit(1).rated(null)) }
        assertEquals(expected.size, page.totalCount)
        assertEquals(expected.subList(1, 2), page.entries)
        val filtered = viewer.run { service.getSessions(Selector.rated(false)) }
        assertEquals(2, filtered.totalCount)
        assertEquals(expected.filterNot { it.options.mode == GameMode.Rated }, filtered.entries)
        assertTrue(viewer.run { service.getSessions(Selector.offset(100).rated(null)) }.entries.isEmpty())
    }

    private suspend fun createSession(
        service: SessionService,
        user: User.Anonymous,
        gameOptions: GameOptions = options,
    ): ServerSession {
        val result = user.run { service.createAndJoinSession(gameOptions, initialSocket(user)) }
        return assertIs<Result.Success<ServerSession>>(result).value
    }

    private suspend fun confirmReady(session: ServerSession, user: User.Anonymous) {
        user.run { session.withState<ServerSessionState.Lobby> { val _ = ready() } }
    }

    private suspend fun playUntilUnabortable(session: ServerSession, first: User.Anonymous, second: User.Anonymous) {
        val players = listOf(first, second, second, first, first, second, second)
        val coordinates = listOf(
            CellCoordinate(0, 0), CellCoordinate(1, 0),
            CellCoordinate(0, 1), CellCoordinate(1, 1),
            CellCoordinate(2, 0), CellCoordinate(2, 1),
            CellCoordinate(0, 2),
        )

        players.zip(coordinates).forEach { (user, coordinate) ->
            user.run {
                session.withState<ServerSessionState.InGame> {
                    assertIs<Result.Success<Unit>>(placeTile(coordinate))
                }
            }
        }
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
        override val mode = GameMode.Casual
        override val visibility = GameVisibility.Public
        override val timeControl = TimeControl.Unlimited
        override val firstPlayer = FirstPlayer.Host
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
