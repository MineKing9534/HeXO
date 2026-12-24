package de.mineking.hexo.game.implementation.service.session

import de.mineking.hexo.database.NanoId
import de.mineking.hexo.database.NanoIdConfig
import de.mineking.hexo.game.implementation.protocol.FinishedGameSnapshotDto
import de.mineking.hexo.game.implementation.protocol.SessionAccessDto
import de.mineking.hexo.game.implementation.protocol.SessionChatDto
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerConnectionStatusDto
import de.mineking.hexo.game.implementation.protocol.SessionPlayerDto
import de.mineking.hexo.game.implementation.protocol.SessionStateDto
import de.mineking.hexo.game.implementation.protocol.SessionSummaryDto
import de.mineking.hexo.game.implementation.service.auth.User
import de.mineking.hexo.game.implementation.service.game.GameRepository
import de.mineking.hexo.game.implementation.service.profile.ProfileRepository
import de.mineking.hexo.game.model.game.GameMode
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
import kotlin.collections.map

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
        var id: SessionId
        do {
            id = SessionId(NanoId.generate("s", NanoIdConfig.Short).value)
        } while (id in sessions)

        val session = ServerSession(
            id = id,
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
        val summaries = ArrayList<SessionSummaryDto>(current.size)
        val rated = selector.filter?.rated
        for (session in current) {
            if (session.options.visibility != GameVisibility.Public || (rated != null && (session.options.mode == GameMode.Rated) != rated)) continue
            session.toSummary()?.let { summaries.add(it) }
        }
        summaries.sort()

        val offset = (selector.offset ?: 0).coerceAtMost(summaries.size)
        val end = offset + minOf(selector.limit ?: Int.MAX_VALUE, summaries.size - offset)
        return QueryResultDto(
            entries = summaries.subList(offset, end),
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

    context(_: User)
    suspend fun getSessionDto(id: SessionId): Result<SessionDto, SessionQueryError> {
        val live = findSession(id)
        if (live != null) return Result.Success(live.toDto())
        return reconstructClosedSession(id, gameRepository.getSessionHistory(id))
            .successIfNotNullOrElse(SessionNotFoundError)
    }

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

private fun reconstructClosedSession(id: SessionId, games: List<FinishedGameSnapshotDto>): SessionDto? {
    val latest = games.firstOrNull() ?: return null
    return SessionDto(
        id = id,
        options = latest.options,
        // Session creation time is not stored; use the earliest recorded game start.
        createdAt = games.minOf { it.startedAt },
        startedAt = latest.startedAt,
        revision = 0,
        state = SessionStateDto.Closed(games),
        players = latest.players.map {
            SessionPlayerDto(it.id, it.profile, SessionPlayerConnectionStatusDto.Disconnected, null, it.color)
        },
        game = null,
        access = SessionAccessDto.Spectator,
        chat = SessionChatDto(),
    )
}
