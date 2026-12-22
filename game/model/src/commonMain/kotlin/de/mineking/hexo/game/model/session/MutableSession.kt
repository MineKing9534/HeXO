package de.mineking.hexo.game.model.session

import de.mineking.hexo.board.CellCoordinate
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
sealed interface PlaceTileError : IError

@Serializable
data object CellOccupiedError : PlaceTileError

@Serializable
data object NotYouTurnError : PlaceTileError

@Serializable
data object PlacementOutOfRangeError : PlaceTileError

@Serializable
data object AbortError : IError

@Serializable
data object ClaimWinError : IError

@Serializable
sealed interface DrawAgreementError : IError {
    @Serializable data object AlreadyOffered : DrawAgreementError
    @Serializable data object NoDrawOffer : DrawAgreementError
    @Serializable data object Cooldown : DrawAgreementError
    @Serializable data object NotOpponent : DrawAgreementError
}

interface MutableSession : Session {
    override val chat: MutableSessionChat?
}

interface JoinableSessionSnapshot : SessionSnapshot {
    suspend fun join(): StateFlow<EntityState<JoinedSession, JoinSessionError>>
}

interface JoinableSession : JoinableSessionSnapshot, MutableSession

sealed interface JoinedSessionState : SessionState.Detailed {
    interface Closed : JoinedSessionState, SessionState.Detailed.Closed

    interface Lobby : JoinedSessionState, SessionState.Detailed.Lobby {
        suspend fun ready(): Result<Unit, Nothing>
    }

    sealed interface Game : JoinedSessionState, SessionState.Game {
        interface InGame : Game, SessionState.Detailed.InGame {
            suspend fun placeTile(coordinate: CellCoordinate): Result<Unit, PlaceTileError>
            suspend fun surrender(): Result<Unit, Nothing>
            suspend fun abort(): Result<Unit, AbortError>
            suspend fun claimWin(): Result<Unit, ClaimWinError>

            suspend fun requestDraw(): Result<Unit, DrawAgreementError>
            suspend fun declineDraw(): Result<Unit, DrawAgreementError>
        }

        interface Finished : Game, SessionState.Detailed.Finished {
            suspend fun acceptRematch(): Result<Unit, Nothing>
        }
    }
}

interface JoinedSessionSnapshot : SessionSnapshot

interface JoinedSession : MutableSession, JoinedSessionSnapshot {
    val self: SessionPlayer
    override val state: JoinedSessionState
}

interface JoinedGameSession : GameSession, JoinedSession {
    override val self: GameSessionPlayer
    override val state: JoinedSessionState.Game
}

const val SESSION_CHAT_MAX_MESSAGE_LENGTH = 256

@Serializable
data object CannotSendMessageError : IError

interface MutableSessionChat : SessionChat {
    val enabled: Boolean
    suspend fun sendMessage(content: String): Result<Unit, CannotSendMessageError>
}
