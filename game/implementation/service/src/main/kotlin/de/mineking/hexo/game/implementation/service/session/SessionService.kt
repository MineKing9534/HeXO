package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.database.NanoId
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionSummaryDto
import de.mineking.hexo.game.implementation.protocol.toSummary
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.game.GameRepository
import de.mineking.hexo.game.implementation.service.profile.ProfileRepository
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.game.GameVisibility
import de.mineking.hexo.game.model.session.JoinSessionError
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.game.model.session.SessionSelector
import de.mineking.hexo.utils.socketio.server.SocketId
import de.mineking.hexo.utils.types.QueryResultDto
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.Selector
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.utils.types.map
import de.mineking.hexo.utils.types.successIfNotNullOrElse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SessionService(
    val profileRepository: ProfileRepository,
    val gameRepository: GameRepository,
    private val coroutineScope: CoroutineScope,
) {
    private val lock = Mutex()
    private val sessions = mutableMapOf<SessionId, ServerSession>()

    val updates: SharedFlow<SessionUpdate>
        field = MutableSharedFlow<SessionUpdate>()

    internal suspend fun emitSessionUpdate(update: SessionUpdate) {
        updates.emit(update)
    }

    private suspend fun createSession(
        options: GameOptions,
        configure: suspend ServerSession.() -> Unit,
    ): Result<ServerSession, Nothing> = lock.withLock {
        val session = ServerSession(
            id = SessionId(NanoId.generate("s").value),
            service = this,
            options = options,
            scope = coroutineScope,
        )

        configure(session)
        sessions[session.id] = session

        return Result.Success(session)
    }

    context(user: User)
    suspend fun createAndJoinSession(options: GameOptions, connection: SocketId) = createSession(options) {
        val result = join(connection)
        check(result.isSuccess())
    }

    context(user: User)
    suspend fun getSessions(selector: SessionSelector = Selector): QueryResultDto<SessionSummaryDto> {
        val current = lock.withLock { sessions.values.toList() }
        val summaries = current
            .filter { selector.filter?.rated == null || it.options.rated == selector.filter?.rated }
            .filter { it.options.visibility == GameVisibility.Public }
            .map { it.toDto().toSummary() }
            .sorted()

        return QueryResultDto(
            entries = summaries.drop(selector.offset ?: 0).take(selector.limit ?: Int.MAX_VALUE),
            totalCount = summaries.size,
        )
    }

    internal suspend fun removeSession(session: ServerSession) {
        val removed = lock.withLock {
            if (sessions[session.id] !== session) return@withLock false
            sessions.remove(session.id)
            true
        }
        if (removed && session.options.visibility == GameVisibility.Public) {
            updates.emit(SessionUpdate.LobbyRemoved(session.id))
        }
    }

    private suspend fun findSession(id: SessionId) = lock.withLock { sessions[id] }

    suspend fun getSession(id: SessionId): Result<ServerSession, SessionQueryError> =
        findSession(id).successIfNotNullOrElse(SessionNotFoundError)

    context(user: User)
    suspend fun joinSession(id: SessionId, connection: SocketId): Result<ServerSession, JoinSessionError> {
        val session = findSession(id)
            ?: return Result.Error(SessionNotFoundError)

        return session.join(connection).map { session }
    }

    context(_: User)
    suspend fun disconnect(connection: SocketId) {
        val sessions = lock.withLock { sessions.values.toList() }
        sessions.forEach { it.disconnect(connection) }
    }
}

internal sealed interface SessionUpdate {
    val sessionId: SessionId

    data class LobbyRemoved(override val sessionId: SessionId) : SessionUpdate
    data class Update(
        override val sessionId: SessionId,
        val spectator: SessionDto,
        val players: Map<SessionMemberId, SessionDto>,
    ) : SessionUpdate {
        fun updateFor(user: User) = players[user.sessionMemberId] ?: spectator
    }

    data class LobbyUpdated(
        override val sessionId: SessionId,
        val spectator: SessionSummaryDto,
        val players: Map<SessionMemberId, SessionSummaryDto>,
    ) : SessionUpdate {
        fun updateFor(user: User) = players[user.sessionMemberId] ?: spectator
    }
}
