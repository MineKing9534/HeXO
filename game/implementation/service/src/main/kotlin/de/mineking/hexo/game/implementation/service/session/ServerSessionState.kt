package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.board.Board
import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.board.CellOwner
import de.mineking.hexo.board.GamePosition
import de.mineking.hexo.board.InternalBoardApi
import de.mineking.hexo.board.finalState
import de.mineking.hexo.board.findWinningLines
import de.mineking.hexo.board.isWithinPlacementRadius
import de.mineking.hexo.board.mutable
import de.mineking.hexo.board.plus
import de.mineking.hexo.game.implementation.protocol.DrawOfferDto
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDrawOfferStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionTurnDto
import de.mineking.hexo.game.implementation.protocol.types.GameFinishReasonDto
import de.mineking.hexo.game.implementation.protocol.types.GameResultDto
import de.mineking.hexo.game.implementation.service.GameClock
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.model.game.FinishedGameMove
import de.mineking.hexo.game.model.game.GameFinishReason
import de.mineking.hexo.game.model.game.GameId
import de.mineking.hexo.game.model.game.GameResult
import de.mineking.hexo.game.model.game.Player
import de.mineking.hexo.game.model.session.AbortError
import de.mineking.hexo.game.model.session.CellOccupiedError
import de.mineking.hexo.game.model.session.ClaimWinError
import de.mineking.hexo.game.model.session.DrawAgreementError
import de.mineking.hexo.game.model.session.NotYouTurnError
import de.mineking.hexo.game.model.session.PlaceTileError
import de.mineking.hexo.game.model.session.PlacementOutOfRangeError
import de.mineking.hexo.game.model.session.SessionChatMessageId
import de.mineking.hexo.game.model.session.SessionPlayerConnectionStatus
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
    abstract suspend fun toDto(viewer: ServerSessionPlayer?): SessionStateDto

    context(_: LockContext)
    open fun stop() = Unit

    context(_: LockContext)
    open fun onDisconnect(player: ServerSessionPlayer) = Unit

    class Closed(private val games: List<FinishedGameSnapshotDto>) : ServerSessionState() {
        context(_: LockContext)
        override suspend fun toDto(viewer: ServerSessionPlayer?) = SessionStateDto.Closed(games)
    }

    class Lobby(session: ServerSession, scope: CoroutineScope) : ServerSessionState() {
        private val confirmations = SessionPlayerConfirmations(session, this, scope)

        context(_: User, _: LockContext)
        suspend fun ready() = confirmations.confirm()

        context(_: LockContext)
        override fun stop() = confirmations.clear()

        context(_: LockContext)
        override fun onDisconnect(player: ServerSessionPlayer) = confirmations.clear()

        context(_: LockContext)
        override suspend fun toDto(viewer: ServerSessionPlayer?) = SessionStateDto.Lobby(
            readyPlayerIds = confirmations.players.map { it.id },
        )
    }

    sealed class GameServerSessionState : ServerSessionState() {
        abstract val id: GameId
        abstract val position: GamePosition<FinishedGameMove>
        abstract val gameClock: GameClock
    }

    class InGame(
        private val session: ServerSession,
        override val id: GameId,
        firstPlayer: CellOwner,
        private val clock: Clock,
        private val scope: CoroutineScope,
    ) : GameServerSessionState() {
        override var position = GamePosition.empty<FinishedGameMove>().let { empty ->
            empty.copy(nextTurn = empty.nextTurn.copy(player = firstPlayer))
        }
            private set
        override val gameClock = GameClock(session.options.timeControl, position.nextTurn.player)
        private var timeoutJob: Job? = null
        private var drawOffer: DrawOfferDto? = null
        private var drawOfferMessageId: SessionChatMessageId? = null
        private var drawRequestAvailableAfterTurn: Int = 0

        context(_: LockContext)
        fun start() = scheduleTimeout()

        context(_: LockContext)
        override fun stop() {
            timeoutJob?.cancel()
            timeoutJob = null
            gameClock.stop()
        }

        context(_: LockContext)
        fun resolveDrawOffer(reason: GameFinishReason) {
            val messageId = drawOfferMessageId ?: return
            val status = if (reason is GameFinishReason.DrawAgreement) {
                SessionChatDrawOfferStatusDto.Accepted
            } else {
                SessionChatDrawOfferStatusDto.Ended
            }
            session.resolveDrawOfferMessage(messageId, status)
            drawOfferMessageId = null
        }

        context(_: LockContext)
        private fun scheduleTimeout() {
            timeoutJob?.cancel()
            timeoutJob = null

            val remaining = gameClock.activePlayerTimeRemaining ?: return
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
            if (!gameClock.hasExpired) return gameClock.activePlayerTimeRemaining

            // Finishing must not cancel this coroutine while it publishes the update.
            timeoutJob = null
            expireIfNeeded()
            return null
        }

        @IgnorableReturnValue
        context(_: LockContext)
        suspend fun expireIfNeeded(): Boolean {
            if (!this.gameClock.hasExpired) return false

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
                position += FinishedGameMove(coordinate, player, clock.now())
                drawOfferMessageId?.let { session.resolveDrawOfferMessage(it, SessionChatDrawOfferStatusDto.Cancelled) }
                drawOfferMessageId = null
                drawOffer = null

                if (!board.checkWin(player)) {
                    if (position.nextTurn.player != player.color) {
                        gameClock.completeTurn(position.nextTurn.player)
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
        fun canClaimWin(player: ServerSessionPlayer?): Boolean {
            if (canAbort()) return false
            if (player?.connectionStatus != SessionPlayerConnectionStatus.Connected) return false
            return session.getPlayer { it != player }.connectionStatus == SessionPlayerConnectionStatus.Disconnected
        }

        context(user: User, _: LockContext)
        suspend fun claimWin(): Result<Unit, ClaimWinError> {
            if (expireIfNeeded()) throw InvalidSessionStateException()
            val player = session.currentPlayer()
            if (!canClaimWin(player)) return Result.Error(ClaimWinError)

            session.finishWith(GameFinishReason.Disconnect(session.getPlayer { it != player }), winner = player)
            return Result.Success(Unit)
        }

        context(_: LockContext)
        fun canAbort() = position.turns.size <= 3

        context(user: User, _: LockContext)
        suspend fun abort(): Result<Unit, AbortError> {
            if (!canAbort()) return Result.Error(AbortError)

            val player = session.currentPlayer()
            session.finishWith(GameFinishReason.Aborted(player), winner = null)

            return Result.Success(Unit)
        }

        context(user: User, _: LockContext)
        suspend fun requestDraw(): Result<Unit, DrawAgreementError> {
            if (expireIfNeeded()) throw InvalidSessionStateException()
            val player = try {
                session.currentPlayer()
            } catch (_: InvalidSessionStateException) {
                return Result.Error(DrawAgreementError.NotOpponent)
            }
            val offer = drawOffer
            if (offer == null && position.nextTurn.turn < drawRequestAvailableAfterTurn) {
                return Result.Error(DrawAgreementError.Cooldown)
            }
            if (offer?.offeringPlayerId == player.id) return Result.Error(DrawAgreementError.AlreadyOffered)

            return withContext(NonCancellable) {
                if (offer == null) {
                    val newOffer = DrawOfferDto(player.id, clock.now())
                    drawOffer = newOffer
                    drawOfferMessageId = session.addDrawOfferMessage(player.id, newOffer.timestamp)
                    session.onChanged()
                } else {
                    session.finishWith(GameFinishReason.DrawAgreement, winner = null)
                }
                Result.Success(Unit)
            }
        }

        context(user: User, _: LockContext)
        suspend fun declineDraw(): Result<Unit, DrawAgreementError> {
            if (expireIfNeeded()) throw InvalidSessionStateException()
            val offer = drawOffer ?: return Result.Error(DrawAgreementError.NoDrawOffer)
            val player = try {
                session.currentPlayer()
            } catch (_: InvalidSessionStateException) {
                return Result.Error(DrawAgreementError.NotOpponent)
            }
            if (player.id == offer.offeringPlayerId) return Result.Error(DrawAgreementError.NotOpponent)

            return withContext(NonCancellable) {
                drawOfferMessageId?.let { session.resolveDrawOfferMessage(it, SessionChatDrawOfferStatusDto.Declined) }
                drawOfferMessageId = null
                drawOffer = null
                drawRequestAvailableAfterTurn = position.nextTurn.turn + 7
                session.onChanged()
                Result.Success(Unit)
            }
        }

        context(_: LockContext)
        override suspend fun toDto(viewer: ServerSessionPlayer?) = SessionStateDto.InGame(
            currentTurn = SessionTurnDto(
                playerId = session.getPlayer { it.color == position.nextTurn.player }.id,
                placementsRemaining = position.nextTurn.placementsRemaining,
                remaining = gameClock.activePlayerTimeRemaining,
            ),
            canAbort = canAbort(),
            canClaimWin = canClaimWin(viewer),
            canOfferDraw = drawOffer == null && position.nextTurn.turn >= drawRequestAvailableAfterTurn,
            drawOffer = drawOffer,
        )
    }

    class Finished(
        private val session: ServerSession,
        override val id: GameId,
        override val position: GamePosition<FinishedGameMove>,
        override val gameClock: GameClock,
        private val result: GameResult,
        scope: CoroutineScope,
    ) : GameServerSessionState() {
        private val confirmations = SessionPlayerConfirmations(session, this, scope)

        context(_: User, _: LockContext)
        suspend fun acceptRematch() = confirmations.confirm()

        context(_: LockContext)
        override fun stop() = confirmations.clear()

        context(_: LockContext)
        override fun onDisconnect(player: ServerSessionPlayer) = confirmations.reset(player)

        context(_: LockContext)
        override suspend fun toDto(viewer: ServerSessionPlayer?) = SessionStateDto.Finished(
            result = result.toDto(),
            rematchAcceptedPlayerIds = confirmations.players.map { it.id },
        )
    }
}

internal fun GameResult.toDto() = GameResultDto(
    winnerId = winner?.id,
    duration = duration,
    reason = reason.toDto(),
)

internal fun GameFinishReason.toDto() = when (this) {
    is GameFinishReason.Regular -> GameFinishReasonDto.Regular(length)
    is GameFinishReason.Timeout -> GameFinishReasonDto.Timeout
    is GameFinishReason.Surrender -> GameFinishReasonDto.Surrender(surrenderingPlayer.id)
    is GameFinishReason.Disconnect -> GameFinishReasonDto.Disconnect(disconnectedPlayer.id)
    is GameFinishReason.DrawAgreement -> GameFinishReasonDto.DrawAgreement
    is GameFinishReason.Terminated -> GameFinishReasonDto.Terminated
    is GameFinishReason.Abandoned -> GameFinishReasonDto.Abandoned
    is GameFinishReason.Aborted -> GameFinishReasonDto.Aborted(abortingPlayer.id)
}
