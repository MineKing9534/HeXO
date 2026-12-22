package de.mineking.hexo.game.implementation.client.session

import de.mineking.hexo.game.implementation.client.HmdApiClient
import de.mineking.hexo.game.implementation.client.appendPathSegments
import de.mineking.hexo.game.implementation.client.createPaginated
import de.mineking.hexo.game.implementation.protocol.SessionDto
import de.mineking.hexo.game.implementation.protocol.SessionSocketCreateRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketJoinRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyListEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyRemovedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketLobbyUpdatedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSocketRequest
import de.mineking.hexo.game.implementation.protocol.SessionSocketUpdatedEvent
import de.mineking.hexo.game.implementation.protocol.SessionSummaryDto
import de.mineking.hexo.game.model.game.GameOptions
import de.mineking.hexo.game.model.session.JoinSessionError
import de.mineking.hexo.game.model.session.JoinedSession
import de.mineking.hexo.game.model.session.MutableSession
import de.mineking.hexo.game.model.session.MutableSessionRepository
import de.mineking.hexo.game.model.session.Session
import de.mineking.hexo.game.model.session.SessionFilter
import de.mineking.hexo.game.model.session.SessionId
import de.mineking.hexo.game.model.session.SessionNotFoundError
import de.mineking.hexo.game.model.session.SessionQueryError
import de.mineking.hexo.game.model.session.SessionSelector
import de.mineking.hexo.game.model.session.SessionSnapshot
import de.mineking.hexo.game.model.session.SessionState
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.types.EntityState
import de.mineking.hexo.utils.types.IError
import de.mineking.hexo.utils.types.QueryResultDto
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.isSuccess
import de.mineking.hexo.utils.types.map
import de.mineking.hexo.utils.types.mapError
import io.ktor.client.call.body
import io.ktor.client.request.parameter
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

internal typealias SessionSocketClient = AbstractSocketIOClient<SessionSocketEvent, SessionSocketRequest>

internal fun preferSessionSnapshot(current: SessionSnapshot?, session: SessionSnapshot): SessionSnapshot {
    val revision = (session as? BaseSessionSnapshotImpl)?.revision ?: Long.MIN_VALUE
    val previousRevision = (current as? BaseSessionSnapshotImpl)?.revision ?: Long.MIN_VALUE
    val downgrade = current is Session && session !is Session &&
        (current as? BaseSessionSnapshotImpl)?.access == (session as? BaseSessionSnapshotImpl)?.access

    return if (revision < previousRevision || (revision == previousRevision && downgrade)) {
        current ?: session
    } else {
        session
    }
}

internal class SessionRepositoryImpl(
    private val client: HmdApiClient,
    private val socket: SessionSocketClient? = client.createSocketClient<SessionSocketEvent, SessionSocketRequest>("/sessions"),
) : MutableSessionRepository {
    override val url = "${client.publicUrl}/sessions"
    override val sessions: StateFlow<List<SessionSnapshot>>
        field = MutableStateFlow(emptyList())

    private val requester = client.entityRequesterFactory.createEntityRequester<SessionId, Result<SessionSnapshot, SessionQueryError>>(
        client.coroutineScope,
    ) { id ->
        val response = client.request("/sessions") {
            appendPathSegments(id.value)
        }
        val data = response.body<Result<SessionDto, SessionQueryError>>()

        data.map { remember(SessionSnapshotImpl.of(client, it)) }
    }

    private val listRequester = client.entityRequesterFactory.createPaginated<Unit, SessionSnapshot, SessionFilter>(
        client = client,
        config = { _, filter ->
            appendPathSegments("sessions")
            parameter("rated", when (filter?.rated) {
                true -> "rated"
                false -> "unrated"
                null -> "all"
            })
        },
    ) { response ->
        response.body<QueryResultDto<SessionSummaryDto>>().map {
            val incoming = SessionSnapshotImpl.of(client, it)
            val preferred = remember(incoming)
            if (preferred.compareTo(incoming) == 0) preferred else incoming
        }
    }

    private val observationLock = SynchronizedObject()
    private val observations = mutableMapOf<SessionId, SessionObservation>()

    private fun observation(id: SessionId): SessionObservation = synchronized(observationLock) {
        observations.getOrPut(id) { createObservation(id) }
    }

    init {
        if (socket == null) {
            client.coroutineScope.launch {
                val _ = getSessions()
            }
        } else {
            socket.registerSessionListeners()
            client.coroutineScope.launch {
                client.prepareSocketAuthentication()
                val _ = socket.connect()
            }
        }
    }

    private fun SessionSocketClient.registerSessionListeners() {
        listen<SessionSocketLobbyListEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                val incoming = event.data.sessions.map { SessionSnapshotImpl.of(client, it) }
                sessions.update { known -> reconcileLobbyList(known, incoming) }
            }
        }
        listen<SessionSocketLobbyUpdatedEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                remember(SessionSnapshotImpl.of(client, event.data.session))
            }
        }
        listen<SessionSocketLobbyRemovedEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                sessions.update { known -> known.filterNot { it.id == event.data.id } }
            }
        }
        listen<SessionSocketUpdatedEvent> { event ->
            if (connected.value && connectionId.value == event.connectionId) {
                observation(event.data.session.id).update(event.connectionId, event.data.session)
            }
        }
    }

    private fun reconcileLobbyList(known: List<SessionSnapshot>, incoming: List<SessionSnapshot>): List<SessionSnapshot> {
        val previous = known.associateBy { it.id }
        val ordered = mutableListOf<SessionSnapshot>()
        val changedOrder = mutableListOf<SessionSnapshot>()

        for (session in incoming) {
            val preferred = preferSessionSnapshot(previous[session.id], session)
            if (preferred.compareTo(session) == 0) {
                ordered.add(preferred)
            } else {
                changedOrder.add(preferred)
            }
        }

        // The server order remains valid except where a newer cached snapshot changes the sort key.
        changedOrder.forEach { ordered.insertOrdered(it) }
        return ordered
    }

    private fun MutableList<SessionSnapshot>.insertOrdered(session: SessionSnapshot) {
        val index = binarySearch(session).let { if (it < 0) -it - 1 else it }
        add(index, session)
    }

    @IgnorableReturnValue
    private fun remember(session: SessionSnapshot): SessionSnapshot {
        return sessions.updateAndGet { known ->
            val preferred = preferSessionSnapshot(known.firstOrNull { it.id == session.id }, session)
            known.filterNot { it.id == session.id }.toMutableList().apply { insertOrdered(preferred) }
        }.first { it.id == session.id }
    }

    override fun createSession(options: GameOptions) = sessionOperation<SessionQueryError>(
        id = null,
        request = SessionSocketCreateRequest(options),
        mapQueryError = { it },
    )

    override fun joinSession(id: SessionId) = sessionOperation<JoinSessionError>(
        id = id,
        request = SessionSocketJoinRequest(id),
        mapQueryError = {
            when (it) {
                is SessionNotFoundError -> SessionNotFoundError
            }
        },
    )

    private inline fun <reified E : IError> sessionOperation(
        id: SessionId?,
        request: SessionSocketRequest,
        noinline mapQueryError: (SessionQueryError) -> E,
    ): StateFlow<EntityState<JoinedSession, E>> {
        val operation = client.coroutineScope.async(start = CoroutineStart.LAZY) {
            val socket = connectedSocket()
            val generation = socket.connectionId.value
            val known = id?.let(::observation)
            known?.start()
            val collector = client.coroutineScope.launch { known?.flow?.collect {} }
            try {
                val result = withTimeoutOrNull(10.seconds) {
                    socket.requestAwait<Result<SessionDto, E>>(request)
                } ?: error("Session operation timed out")
                return@async runAfterRequest(socket, generation, id, result, mapQueryError)
            } finally {
                collector.cancel()
            }
        }

        return flow { emitAll(operation.await()) }
            .catch { cause -> if (cause is CancellationException) throw cause else emit(EntityState.Failed(cause)) }
            .stateIn(client.coroutineScope, SharingStarted.WhileSubscribed(0), EntityState.Loading)
    }

    private suspend fun <E : IError> runAfterRequest(
        socket: SessionSocketClient,
        generation: Long,
        id: SessionId?,
        result: Result<SessionDto, E>,
        mapQueryError: (SessionQueryError) -> E,
    ): Flow<EntityState<JoinedSession, E>> {
        currentCoroutineContext().ensureActive()
        check(socket.connected.value && socket.connectionId.value == generation) {
            "Session connection is no longer current"
        }
        if (!result.isSuccess()) return flow { emit(EntityState.Error(result.error)) }
        if (id != null && result.value.id != id) error("Session acknowledgement changed session")
        val target = observation(result.value.id)
        target.acknowledge(generation, result.value)
        return target.joinedUpdates().map { it.mapError(mapQueryError) }
    }

    private suspend fun connectedSocket(): SessionSocketClient {
        val socket = checkNotNull(socket) { "Creating or joining sessions requires a SocketIO connection" }
        if (!socket.connectionStarted) {
            client.prepareSocketAuthentication()
        }
        socket.connect().await()
        socket.connected.first { it }
        return socket
    }

    override suspend fun getSessions(selector: SessionSelector) = listRequester.fetchPaginated(Unit, selector)

    override suspend fun getSession(id: SessionId) = requester.fetch(id)

    override fun observeSession(id: SessionId): StateFlow<EntityState<MutableSession, SessionQueryError>> =
        observation(id).also { it.start() }.flow

    private fun createObservation(id: SessionId) = SessionObservation(
        client,
        checkNotNull(socket) { "Cannot observe sessions without a SocketIO connection" },
        id,
        onUpdate = { remember(it) },
        // Retain terminal observations: an early terminal event may precede Create's ack.
        onClosed = { removeClosedLobby(id) },
    )

    private fun removeClosedLobby(id: SessionId) {
        sessions.update { known -> known.filterNot { it.id == id && it.state == SessionState.Lobby } }
    }
}
