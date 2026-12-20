package de.mineking.hexo.game.model.session

import de.mineking.hexo.utils.coroutines.CombinedStateFlow
import de.mineking.hexo.utils.coroutines.awaitFirstSuccess
import de.mineking.hexo.utils.coroutines.firstSuccessOf
import de.mineking.hexo.utils.coroutines.mergeQueryResults
import de.mineking.hexo.utils.types.EntityRepository
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.QueryResult
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.SelectorFilter
import de.mineking.hexo.utils.types.adjustFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

@Serializable
sealed interface SessionQueryError : IError

@Serializable
data object SessionNotFoundError : SessionQueryError, JoinSessionError

data class SessionFilter(val rated: Boolean? = null) : SelectorFilter<SessionSnapshot>
typealias SessionSelector = Selector<SessionSnapshot, SessionFilter>

fun SessionSelector.rated(rated: Boolean?) = adjustFilter(::SessionFilter) { it.copy(rated = rated) }

interface SessionRepository : EntityRepository<SessionSnapshot, SessionId> {
    /** Known sessions in natural order: non-started first, then newest-created first. */
    val sessions: StateFlow<List<SessionSnapshot>>

    /** Returns sessions in natural order, applying pagination after ordering. */
    suspend fun getSessions(selector: SessionSelector = Selector): QueryResult<SessionSnapshot>
    suspend fun getSession(id: SessionId): Result<SessionSnapshot, SessionQueryError>
    fun observeSession(id: SessionId): StateFlow<EntityState<Session, SessionQueryError>>

    companion object Empty : SessionRepository {
        override val url = ""
        override val sessions = MutableStateFlow(emptyList<SessionSnapshot>()).asStateFlow()

        override suspend fun getSessions(selector: SessionSelector) = QueryResult.Empty
        override suspend fun getSession(id: SessionId) = Result.Error(SessionNotFoundError)
        override fun observeSession(id: SessionId) = MutableStateFlow(EntityState.Error(SessionNotFoundError)).asStateFlow()
    }
}

operator fun SessionRepository.plus(other: SessionRepository) = object : SessionRepository {
    override val url = this@plus.url
    override fun urlOf(id: SessionId) = this@plus.urlOf(id)

    override val sessions = CombinedStateFlow(this@plus.sessions, other.sessions) { first, second ->
        (first + second).distinctBy { it.id }.sorted()
    }

    override suspend fun getSessions(selector: SessionSelector): QueryResult<SessionSnapshot> {
        return mergeQueryResults(
            selector = selector,
            first = { this@plus.getSessions(it) },
            second = { other.getSessions(it) },
        )
    }

    override suspend fun getSession(id: SessionId) = awaitFirstSuccess(
        { this@plus.getSession(id) },
        { other.getSession(id) },
    )

    override fun observeSession(id: SessionId) = firstSuccessOf(
        { this@plus.observeSession(id) },
        { other.observeSession(id) },
    )
}
