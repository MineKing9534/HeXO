package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.board.Board
import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.board.InternalBoardApi
import de.mineking.hexo.board.finalState
import de.mineking.hexo.board.findWinningLines
import de.mineking.hexo.board.isWithinPlacementRadius
import de.mineking.hexo.board.mutable
import de.mineking.hexo.board.plus
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionTurnDto
import de.mineking.hexo.game.implementation.protocol.canAbortHmdSession
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.implementation.service.GameClock
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameMove
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.session.AbortError
import de.mineking.hexo.game.model.session.CellOccupiedError
import de.mineking.hexo.game.model.session.NotYouTurnError
import de.mineking.hexo.game.model.session.PlaceTileError
import de.mineking.hexo.game.model.session.PlacementOutOfRangeError
import de.mineking.hexo.utils.coroutines.LockContext
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration

internal sealed class ServerSessionState {
    context(_: LockContext)
    abstract suspend fun toDto(): SessionStateDto

    object Lobby : ServerSessionState() {
        context(_: LockContext)
        override suspend fun toDto() = SessionStateDto.Lobby
    }

    sealed class GameServerSessionState : ServerSessionState() {
        abstract val position: GamePosition<GameMove>
        abstract val clock: GameClock
    }

    class InGame(private val session: ServerSession, clock: Clock, private val scope: CoroutineScope) : GameServerSessionState() {
        override var position = GamePosition.empty<GameMove>()
            private set
        override val clock = GameClock(session.options.timeControl, position.nextTurn.player, clock = clock)
        private var timeoutJob: Job? = null

        context(_: LockContext)
        fun start() = scheduleTimeout()

        context(_: LockContext)
        fun stop() {
            timeoutJob?.cancel()
            timeoutJob = null
            clock.stop()
        }

        context(_: LockContext)
        private fun scheduleTimeout() {
            timeoutJob?.cancel()
            timeoutJob = null

            val remaining = clock.activePlayerTimeRemaining ?: return
            val turn = position.nextTurn.turn

            timeoutJob = scope.launch {
                var waitTime = remaining
                while (true) {
                    delay(waitTime)
                    waitTime = session.withUnchangedState { checkTimeout(turn) } ?: return@launch
                }
            }
        }

        context(_: LockContext)
        private suspend fun checkTimeout(turn: Int): Duration? {
            if (position.nextTurn.turn != turn) return null
            if (!clock.hasExpired) return clock.activePlayerTimeRemaining

            // Finishing must not cancel this coroutine while it publishes the update.
            timeoutJob = null
            expireIfNeeded()
            return null
        }

        @IgnorableReturnValue
        context(_: LockContext)
        suspend fun expireIfNeeded(): Boolean {
            if (!this.clock.hasExpired) return false

            session.finishWith(GameFinishReason.Timeout, session.getPlayer { it.color != position.nextTurn.player })
            return true
        }

        @OptIn(InternalBoardApi::class)
        context(user: User, _: LockContext)
        suspend fun placeTile(coordinate: CellCoordinate): Result<Unit, PlaceTileError> {
            if (expireIfNeeded()) throw InvalidSessionStateException()
            val player = session.currentPlayer()
            if (player.color != position.nextTurn.player) return Result.Error(NotYouTurnError)

            val board = position.finalState.mutable()
            if (board.cells[coordinate]?.owner != null) return Result.Error(CellOccupiedError)
            if (!board.isWithinPlacementRadius(coordinate)) return Result.Error(PlacementOutOfRangeError)

            // Once committed, settle the clocks/result and publish the snapshot despite request cancellation.
            withContext(NonCancellable) {
                board[coordinate].owner = player.color
                position += GameMove(coordinate, player)

                if (!board.checkWin(player)) {
                    if (position.nextTurn.player != player.color) {
                        clock.completeTurn(position.nextTurn.player)
                        scheduleTimeout()
                    }
                    session.onChanged()
                }
            }

            return Result.Success(Unit)
        }

        context(_: LockContext)
        private suspend fun Board.checkWin(player: Player): Boolean {
            val winningLines = findWinningLines()
            if (winningLines.isEmpty()) return false

            check(winningLines.all { cells[it.start]?.owner == player.color })
            val length = winningLines.maxOf { it.length }

            session.finishWith(GameFinishReason.Regular(length), player)
            return true
        }

        context(user: User, _: LockContext)
        suspend fun surrender(): Result<Unit, Nothing> {
            val player = session.currentPlayer()
            val other = session.getPlayer { it != player }

            session.finishWith(GameFinishReason.Surrender(player), winner = other)

            return Result.Success(Unit)
        }

        context(_: LockContext)
        fun canAbort() = position.canAbortHmdSession()

        context(user: User, _: LockContext)
        suspend fun abort(): Result<Unit, AbortError> {
            if (!canAbort()) return Result.Error(AbortError)

            val player = session.currentPlayer()
            session.finishWith(GameFinishReason.Aborted(player), winner = null)

            return Result.Success(Unit)
        }

        context(_: LockContext)
        override suspend fun toDto() = SessionStateDto.InGame(
            currentTurn = SessionTurnDto(
                playerId = session.getPlayer { it.color == position.nextTurn.player }.id,
                placementsRemaining = position.nextTurn.placementsRemaining,
                expiresAt = clock.expiresAt,
            ),
        )
    }

    class Finished(
        private val session: ServerSession,
        override val position: GamePosition<GameMove>,
        override val clock: GameClock,
        private val result: GameResult,
    ) : GameServerSessionState() {
        private val rematchAcceptedPlayers = mutableSetOf<Player>()

        context(user: User, _: LockContext)
        suspend fun acceptRematch(): Result<Unit, Nothing> {
            val player = session.currentPlayer()
            rematchAcceptedPlayers += player

            if (rematchAcceptedPlayers.size == 2) {
                session.startNewGame()
            }
            session.onChanged()

            return Result.Success(Unit)
        }

        context(_: LockContext)
        override suspend fun toDto() = SessionStateDto.Finished(
            result = GameResultDto(
                winnerId = result.winner?.id,
                duration = result.duration,
                reason = result.reason.toDto(),
            ),
            rematchAcceptedPlayerIds = rematchAcceptedPlayers.map { it.id },
        )

        private fun GameFinishReason.toDto() = when (this) {
            is GameFinishReason.Regular -> GameFinishReasonDto.Regular(length)
            is GameFinishReason.Timeout -> GameFinishReasonDto.Timeout
            is GameFinishReason.Surrender -> GameFinishReasonDto.Surrender(surrenderingPlayer.id)
            is GameFinishReason.Disconnect -> GameFinishReasonDto.Disconnect(disconnectedPlayer.id)
            is GameFinishReason.DrawAgreement -> GameFinishReasonDto.DrawAgreement
            is GameFinishReason.Terminated -> GameFinishReasonDto.Terminated
            is GameFinishReason.Aborted -> GameFinishReasonDto.Aborted(abortingPlayer.id)
        }
    }
}
