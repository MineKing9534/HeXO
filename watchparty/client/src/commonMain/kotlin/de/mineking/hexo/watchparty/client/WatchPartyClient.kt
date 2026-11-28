package de.mineking.hexo.watchparty.client

import de.mineking.hexo.utils.socketio.client.SocketIOClient
import de.mineking.hexo.utils.socketio.client.connectAwait
import de.mineking.hexo.utils.types.EntityNotFoundException
import de.mineking.hexo.utils.types.Result
import de.mineking.hexo.utils.types.map
import de.mineking.hexo.utils.types.orThrow
import de.mineking.hexo.watchparty.model.WatchPartyConnectionId
import de.mineking.hexo.watchparty.model.WatchPartyId
import de.mineking.hexo.watchparty.model.WatchPartyNotFoundError
import de.mineking.hexo.watchparty.protocol.WatchPartyClosedResponse
import de.mineking.hexo.watchparty.protocol.WatchPartyConnectData
import de.mineking.hexo.watchparty.protocol.WatchPartyCreatedResponse
import de.mineking.hexo.watchparty.protocol.WatchPartyDto
import de.mineking.hexo.watchparty.protocol.WatchPartyRequest
import de.mineking.hexo.watchparty.protocol.WatchPartyResponse
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.KotlinxWebsocketSerializationConverter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json

private val logger = KotlinLogging.logger {}
private val json = Json { allowStructuredMapKeys = true }

class WatchPartyClient(
    internal val publicUrl: String,
    internal val apiUrl: String,
    private val httpClient: HttpClient = HttpClient {
        install(WebSockets) {
            contentConverter = KotlinxWebsocketSerializationConverter(json)
        }

        install(ContentNegotiation) {
            json(json)
        }
    },
) {
    suspend fun createWatchParty(): WatchPartyId {
        val response = httpClient.post("${apiUrl.trimEnd('/')}/watchparties")
        check(response.status.isSuccess()) { "Failed to create watchparty: ${response.status}" }

        return response.body<WatchPartyCreatedResponse>().id
    }

    suspend fun getWatchParty(id: WatchPartyId): Result<WatchPartyView, WatchPartyNotFoundError> {
        val response = httpClient.get("${apiUrl.trimEnd('/')}/watchparties/${id.value}")
        return response.body<Result<WatchPartyDto, WatchPartyNotFoundError>>()
            .map { WatchPartyView(this, it) }
    }

    suspend fun connectWatchParty(
        id: WatchPartyId,
        detachOnClose: Boolean,
        connectionId: WatchPartyConnectionId? = null,
    ): Result<WatchParty, WatchPartyNotFoundError> {
        val socket = SocketIOClient<WatchPartyResponse, WatchPartyRequest>(
            client = httpClient,
            url = Url("${apiUrl.trimEnd('/')}/watchparties"),
            connectionData = WatchPartyConnectData(
                watchPartyId = id,
                connectionId = connectionId ?: WatchPartyConnectionId.generate(),
                detachOnClose = detachOnClose,
            ),
            format = json,
        )

        val lock = SynchronizedObject()
        val lifetime = SupervisorJob(httpClient.coroutineContext[Job])

        val initial = CompletableDeferred<WatchParty>(lifetime)
        var watchParty: WatchParty? = null

        lifetime.invokeOnCompletion {
            socket.disconnect()
            synchronized(lock) { watchParty }?.onClosed(WatchPartyCloseReason(closedByServer = false))
        }

        socket.listen<WatchPartyDto> { event ->
            synchronized(lock) {
                if (!lifetime.isActive) return@listen
                val party = watchParty ?: WatchParty(this, socket, event.data).also {
                    watchParty = it
                    it.onClose { lifetime.cancel() }
                }
                party.onData(event.data)
                initial.complete(party)
            }
        }

        socket.onServerDisconnect {
            initial.completeExceptionally(WatchPartyRequestException("Socket.IO disconnected before watchparty initialization"))
            synchronized(lock) { watchParty }?.onClosed(WatchPartyCloseReason(closedByServer = true))
            lifetime.cancel()
        }

        socket.listen<WatchPartyClosedResponse> { event ->
            initial.completeExceptionally(WatchPartyRequestException(event.data.message))
            synchronized(lock) { watchParty }?.onClosed(WatchPartyCloseReason(closedByServer = true))
            lifetime.cancel()
        }

        @Suppress("TooGenericExceptionCaught")
        try {
            socket.connectAwait()
            return Result.Success(initial.await())
        } catch (cause: CancellationException) {
            lifetime.cancel()
            throw cause
        } catch (cause: Exception) {
            lifetime.cancel()
            currentCoroutineContext().ensureActive()
            logger.warn(cause) { "Failed to connect to watchparty ${id.value}" }
            return Result.Error(WatchPartyNotFoundError)
        }
    }
}

suspend fun WatchPartyClient.createAndConnectWatchParty(detachOnClose: Boolean, connectionId: WatchPartyConnectionId? = null): WatchParty {
    val id = createWatchParty()
    return connectWatchParty(id, detachOnClose, connectionId)
        .orThrow { EntityNotFoundException("Could not connect to the created watchparty") }
}
