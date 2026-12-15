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

interface JoinableSessionSnapshot : SessionSnapshot {
    suspend fun join(): StateFlow<EntityState<JoinedSession, JoinSessionError>>
}

interface JoinableSession : JoinableSessionSnapshot, Session

sealed interface JoinedSessionState : SessionState.Detailed {
    sealed interface Game : JoinedSessionState, SessionState.Game {
        interface InGame : Game, SessionState.Detailed.InGame {
            suspend fun placeTile(coordinate: CellCoordinate): Result<Unit, PlaceTileError>
            suspend fun surrender(): Result<Unit, Nothing>
            suspend fun abort(): Result<Unit, AbortError>
        }

        interface Finished : Game, SessionState.Detailed.Finished {
            suspend fun acceptRematch(): Result<Unit, Nothing>
        }
    }
}

interface JoinedSession : Session {
    val self: SessionPlayer
    override val state: JoinedSessionState
}

interface JoinedGameSession : GameSession, JoinedSession {
    override val self: GameSessionPlayer
    override val state: JoinedSessionState.Game
}
