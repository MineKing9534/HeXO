package de.mineking.hexo.game.implementation.service.test.session

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.service.auth.ClientId
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.game.GameRepository
import de.mineking.hexo.game.implementation.service.session.InvalidSessionStateException
import de.mineking.hexo.game.implementation.service.session.ServerSession
import de.mineking.hexo.game.implementation.service.session.ServerSessionState
import de.mineking.hexo.game.implementation.service.session.SessionService
import de.mineking.hexo.game.implementation.service.session.SessionUpdate
import de.mineking.hexo.game.model.TimeControl
import de.mineking.hexo.game.model.game.FirstPlayer
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameMode
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.session.CellOccupiedError
import de.mineking.hexo.game.model.session.NoEmptySeatError
import de.mineking.hexo.game.model.session.NotYouTurnError
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.utils.socketio.server.SocketId
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.isSuccess
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ServerSessionTest {
    private class StorageFailure : RuntimeException()

    private val firstUser = User.Anonymous(ClientId("first"))
    private val secondUser = User.Anonymous(ClientId("second"))
    private val gameRepository = mockk<GameRepository>()
    private val service = mockk<SessionService>()

    init {
        every { service.gameRepository } returns gameRepository
        coEvery { service.emitSessionUpdate(any()) } just Runs
        coEvery { gameRepository.recordGame(any(), any(), any(), any(), any(), any(), any()) } just Runs
    }

    private suspend fun TestScope.createSession(
        startGame: Boolean = true,
        gameMode: GameMode = GameMode.Casual,
        firstPlayerOption: FirstPlayer = FirstPlayer.Host,
    ): ServerSession {
        val session = ServerSession(
            SessionId("session"),
            service,
            object : GameOptions {
                override val mode = gameMode
                override val visibility = GameVisibility.Public
                override val timeControl = TimeControl.Unlimited
                override val firstPlayer = firstPlayerOption
            },
            backgroundScope,
        )
        firstUser.run { session.join(SocketId("first")) }
        if (startGame) {
            secondUser.run { assertTrue(session.join(SocketId("second")).isSuccess()) }
            session.ready(firstUser)
            session.ready(secondUser)
        }
        return session
    }

    private suspend fun ServerSession.snapshot() = firstUser.run { toDto() }

    private suspend fun ServerSession.currentStarterColor(): CellOwner {
        val snapshot = snapshot()
        val state = assertIs<SessionStateDto.InGame>(snapshot.state)
        return snapshot.players.single { it.id == state.currentTurn.playerId }.color
    }

    private suspend fun ServerSession.ready(user: User) = user.run {
        withState<ServerSessionState.Lobby> { assertTrue(ready().isSuccess()) }
    }

    private suspend fun ServerSession.finish() {
        val players = listOf(firstUser, secondUser, secondUser, firstUser, firstUser, secondUser, secondUser)
        val coordinates = listOf(
            CellCoordinate(0, 0), CellCoordinate(1, 0),
            CellCoordinate(0, 1), CellCoordinate(1, 1),
            CellCoordinate(2, 0), CellCoordinate(2, 1),
            CellCoordinate(0, 2),
        )
        players.zip(coordinates).forEach { (user, coordinate) ->
            user.run {
                withState<ServerSessionState.InGame> {
                    assertTrue(placeTile(coordinate).isSuccess())
                }
            }
        }
        withState<ServerSessionState.InGame> {
            finishWith(GameFinishReason.Terminated, null)
        }
    }

    @Test
    fun `a game starts only after both players are ready`() = runTest {
        val session = createSession(startGame = false)
        val lobby = session.snapshot()
        assertTrue(assertIs<SessionStateDto.Lobby>(lobby.state).readyPlayerIds.isEmpty())
        assertEquals(1, lobby.players.size)
        assertNull(lobby.startedAt)
        assertNull(lobby.game)

        assertTrue(secondUser.run { session.join(SocketId("second")) }.isSuccess())

        val joined = session.snapshot()
        assertTrue(assertIs<SessionStateDto.Lobby>(joined.state).readyPlayerIds.isEmpty())
        assertEquals(2, joined.players.size)
        assertNull(joined.startedAt)
        assertNull(joined.game)

        session.ready(firstUser)

        val waiting = session.snapshot()
        assertEquals(listOf(joined.players[0].id), assertIs<SessionStateDto.Lobby>(waiting.state).readyPlayerIds)
        assertNull(waiting.startedAt)
        assertNull(waiting.game)

        session.ready(firstUser)
        assertEquals(waiting, session.snapshot(), "Repeated readiness must not change the snapshot")
        session.ready(secondUser)

        val started = session.snapshot()
        assertIs<SessionStateDto.InGame>(started.state)
        assertEquals(2, started.players.size)
        assertNotNull(started.startedAt)
        assertTrue(assertNotNull(started.game).moves.isEmpty())
    }

    @Test
    fun `a full session rejects a third player without changing its snapshot`() = runTest {
        val session = createSession()
        val before = session.snapshot()

        val result = User.Anonymous(ClientId("third")).run { session.join(SocketId("third")) }

        assertEquals(Result.Error(NoEmptySeatError), result)
        assertEquals(before, session.snapshot())
    }

    @Test
    fun `observing a lobby does not allocate a player seat`() = runTest {
        val session = createSession(startGame = false)
        val before = session.snapshot()

        secondUser.run { session.observe(SocketId("spectator")) }

        assertEquals(before, session.snapshot())
    }

    @Test
    fun `a legal move is recorded and advances the turn`() = runTest {
        val session = createSession()
        val before = session.snapshot()
        val coordinate = CellCoordinate(0, 0)

        firstUser.run {
            session.withState<ServerSessionState.InGame> { assertTrue(placeTile(coordinate).isSuccess()) }
        }

        val after = session.snapshot()
        val move = assertNotNull(after.game).moves.single()
        assertEquals(coordinate, move.coordinate)
        assertEquals(before.players[0].id, move.player)
        assertEquals(before.players[1].id, assertIs<SessionStateDto.InGame>(after.state).currentTurn.playerId)
    }

    @Test
    fun `playing out of turn is rejected without changing the game`() = runTest {
        val session = createSession()
        val before = session.snapshot()

        secondUser.run {
            session.withState<ServerSessionState.InGame> {
                assertEquals(Result.Error(NotYouTurnError), placeTile(CellCoordinate(0, 0)))
            }
        }

        assertEquals(before, session.snapshot())
    }

    @Test
    fun `playing on an occupied cell is rejected without changing the game`() = runTest {
        val session = createSession()
        val coordinate = CellCoordinate(0, 0)
        firstUser.run {
            session.withState<ServerSessionState.InGame> { assertTrue(placeTile(coordinate).isSuccess()) }
        }
        val before = session.snapshot()

        secondUser.run {
            session.withState<ServerSessionState.InGame> {
                assertEquals(Result.Error(CellOccupiedError), placeTile(coordinate))
            }
        }

        assertEquals(before, session.snapshot())
    }

    @Test
    fun `surrender finishes the game with the other player as winner`() = runTest {
        val session = createSession()
        val players = session.snapshot().players

        firstUser.run {
            session.withState<ServerSessionState.InGame> { assertTrue(surrender().isSuccess()) }
        }

        val finished = assertIs<SessionStateDto.Finished>(session.snapshot().state)
        assertEquals(players[1].id, finished.result.winnerId)
        assertEquals(GameFinishReasonDto.Surrender(players[0].id), finished.result.reason)
    }

    @Test
    fun `guest selection starts with the guest`() = runTest {
        val session = createSession(firstPlayerOption = FirstPlayer.Guest)

        assertEquals(CellOwner.O, session.currentStarterColor())
    }

    @Test
    fun `alternate selection flips the starter on rematches`() = runTest {
        val session = createSession(firstPlayerOption = FirstPlayer.Alternate)
        val firstStarter = session.currentStarterColor()
        session.withState<ServerSessionState.InGame> { session.finishWith(GameFinishReason.Terminated, null) }

        firstUser.run { session.withState<ServerSessionState.Finished> { val _ = acceptRematch() } }
        secondUser.run { session.withState<ServerSessionState.Finished> { val _ = acceptRematch() } }

        assertEquals(firstStarter.other, session.currentStarterColor())
    }

    @Test
    fun `a rematch starts only after both players accept`() = runTest {
        val session = createSession()
        session.finish()
        val previous = session.snapshot()

        firstUser.run {
            session.withState<ServerSessionState.Finished> { val _ = acceptRematch() }
        }
        val waiting = assertIs<SessionStateDto.Finished>(session.snapshot().state)
        assertEquals(listOf(previous.players[0].id), waiting.rematchAcceptedPlayerIds)

        secondUser.run {
            session.withState<ServerSessionState.Finished> { val _ = acceptRematch() }
        }
        val rematch = session.snapshot()
        assertIs<SessionStateDto.InGame>(rematch.state)
        val rematchGame = assertNotNull(rematch.game)
        assertNotEquals(assertNotNull(previous.game).id, rematchGame.id)
        assertTrue(rematchGame.moves.isEmpty())
        assertEquals(previous.players.map { it.id }, rematch.players.map { it.id })
    }

    @Test
    fun `finishing records the game before publishing its terminal state`() = runTest {
        val session = createSession()

        session.finish()

        coVerify(exactly = 1) {
            gameRepository.recordGame(
                any(),
                session.id,
                checkNotNull(session.startedAt),
                session.options,
                match { it.reason == GameFinishReason.Terminated && it.winner == null },
                match { it.size == 2 },
                match { it.size == 7 },
            )
        }
        coVerifyOrder {
            gameRepository.recordGame(any(), any(), any(), any(), any(), any(), any())
            service.emitSessionUpdate(match { it is SessionUpdate.Update && it.updateFor(firstUser).state is SessionStateDto.Finished })
        }
        assertIs<SessionStateDto.Finished>(session.snapshot().state)
    }

    @Test
    fun `testing games are persisted for session history`() = runTest {
        val session = createSession(gameMode = GameMode.Testing)

        session.finish()

        coVerify(exactly = 1) {
            gameRepository.recordGame(
                any(),
                session.id,
                any(),
                match { it.mode == GameMode.Testing },
                any(),
                match { it.size == 2 },
                match { it.size == 7 },
            )
        }
    }

    @Test
    fun `storage failure publishes a terminal game and rejects further moves`() = runTest {
        coEvery { gameRepository.recordGame(any(), any(), any(), any(), any(), any(), any()) } throws StorageFailure()
        val session = createSession()

        assertFailsWith<StorageFailure> { session.finish() }

        coVerify(exactly = 1) {
            service.emitSessionUpdate(match { it is SessionUpdate.Update && it.updateFor(firstUser).state is SessionStateDto.Finished })
        }
        assertIs<SessionStateDto.Finished>(session.snapshot().state)
        assertFailsWith<InvalidSessionStateException> {
            session.withState<ServerSessionState.InGame> { error("Game must not remain playable") }
        }
    }

    @Test
    fun `request cancellation does not interrupt persistence or terminal publication`() = runTest {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val completed = CompletableDeferred<Unit>()
        coEvery { gameRepository.recordGame(any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            entered.complete(Unit)
            release.await()
            completed.complete(Unit)
        }
        val session = createSession()

        val finish = launch { session.finish() }
        try {
            entered.await()
            coVerify(exactly = 0) {
                service.emitSessionUpdate(match { it is SessionUpdate.Update && it.updateFor(firstUser).state is SessionStateDto.Finished })
            }
            finish.cancel()
        } finally {
            release.complete(Unit)
        }
        finish.join()

        assertTrue(completed.isCompleted, "Persistence must complete despite request cancellation")
        coVerify(exactly = 1) {
            service.emitSessionUpdate(match { it is SessionUpdate.Update && it.updateFor(firstUser).state is SessionStateDto.Finished })
        }
        assertIs<SessionStateDto.Finished>(session.snapshot().state)
    }
}
