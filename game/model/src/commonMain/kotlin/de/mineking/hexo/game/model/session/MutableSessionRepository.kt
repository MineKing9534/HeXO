package de.mineking.hexo.game.model.session

import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Result
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

@Serializable
sealed interface JoinSessionError : IError

@Serializable
data object NoEmptySeatError : JoinSessionError

@Serializable
data object AlreadyJoined : JoinSessionError

interface MutableSessionRepository : SessionRepository {
    override val sessions: StateFlow<List<SessionSnapshot>>

    override suspend fun getSessions(selector: SessionSelector): QueryResult<SessionSnapshot>
    override suspend fun getSession(id: SessionId): Result<SessionSnapshot, SessionQueryError>

    override fun observeSession(id: SessionId): StateFlow<EntityState<MutableSession, SessionQueryError>>

    /** Creates once per call, then observes the session. Technical failures are emitted as Failed. */
    fun createSession(options: GameOptions): StateFlow<EntityState<JoinedSession, SessionQueryError>>

    /** Joins once per call, then observes the session. Domain rejections are Error; technical failures are Failed. */
    fun joinSession(id: SessionId): StateFlow<EntityState<JoinedSession, JoinSessionError>>
}
