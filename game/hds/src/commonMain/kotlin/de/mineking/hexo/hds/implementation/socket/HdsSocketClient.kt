package de.mineking.hexo.hds.implementation.socket

import de.mineking.hexo.hds.implementation.HEXO_USER_AGENT
import de.mineking.hexo.hds.implementation.json
import de.mineking.hexo.utils.socketio.client.AbstractSocketIOClient
import de.mineking.hexo.utils.socketio.client.SocketIOClient
import de.mineking.hexo.utils.socketio.client.SocketIOConnection
import io.ktor.client.HttpClient
import io.ktor.http.Url
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid

@Serializable
internal data class AuthData(val deviceId: String, val ephemeralClientId: String, val versionHash: String) {
    companion object {
        const val DEFAULT_VERSION_HASH = "HeXO-Kotlin"
    }
}

data class HdsSocketOptions(
    val url: Url,
    val headers: Map<String, String?>,
    val query: Map<String, String>,
) {
    companion object {
        val DEFAULT_HEADERS = mapOf("User-Agent" to HEXO_USER_AGENT)
        val DEFAULT_QUERY_PARAMS = mapOf("skipVersionCheck" to "true")

        fun createDefault(url: String): HdsSocketOptions {
            return HdsSocketOptions(
                url = Url(url),
                headers = DEFAULT_HEADERS,
                query = DEFAULT_QUERY_PARAMS,
            )
        }
    }
}

class HdsSocketClient internal constructor(
    socket: SocketIOConnection<HdsSocketEvent, HdsSocketRequest>,
) : AbstractSocketIOClient<HdsSocketEvent, HdsSocketRequest>(),
    SocketIOConnection<HdsSocketEvent, HdsSocketRequest> by socket {
    private val initializedConnection = MutableStateFlow(0L)
    internal val readyConnections = combine(
        connected,
        connectionId,
        initializedConnection,
    ) { connected, connectionId, initialized ->
        connectionId.takeIf { connected && it != 0L && it == initialized }
    }.distinctUntilChanged()

    init {
        listen<Initialized> { event ->
            initializedConnection.value = event.connectionId
        }
    }

    internal fun isInitialized(connectionId: Long) =
        connected.value && this.connectionId.value == connectionId && initializedConnection.value == connectionId

    internal suspend fun awaitInitialized() {
        readyConnections.filterNotNull().first()
    }
}

internal fun createHdsSocket(
    client: HttpClient,
    options: HdsSocketOptions,
): HdsSocketClient {
    val authData = AuthData(
        deviceId = Uuid.random().toString(),
        ephemeralClientId = Uuid.random().toString(),
        versionHash = AuthData.DEFAULT_VERSION_HASH,
    )

    val socket = SocketIOClient<HdsSocketEvent, HdsSocketRequest>(
        client = client,
        url = options.url,
        query = options.query,
        headers = options.headers,
        connectionData = authData,
        format = json,
    )
    return HdsSocketClient(socket)
}
