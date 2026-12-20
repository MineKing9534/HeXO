package de.mineking.hexo.utils.socketio.client

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import kotlin.reflect.KType

interface SocketIORequester<Outgoing : Any> {
    val format: Json

    fun request(request: Outgoing, vararg raw: Any)

    suspend fun <A : Any> requestAwait(request: Outgoing, vararg raw: Any, ack: DeserializationStrategy<A>): A
}

interface SocketIOEventSource<Incoming : Any> {
    @IgnorableReturnValue
    fun listenAll(handler: suspend (SocketIOEvent<Incoming>) -> Unit): SocketListener

    suspend fun awaitEvent(
        expected: KType,
        failOnOther: Boolean,
        matches: (Incoming) -> Boolean,
    ): SocketIOEvent<Incoming>
}

interface SocketIOConnection<Incoming : Any, Outgoing : Any> : SocketIORequester<Outgoing>, SocketIOEventSource<Incoming> {
    val connectionStarted: Boolean
    val connected: StateFlow<Boolean>
    val connectionId: StateFlow<Long>

    fun connect(): Deferred<SocketIOConnection<Incoming, Outgoing>>
    fun disconnect()

    suspend fun awaitServerDisconnect()
    fun onServerDisconnect(block: () -> Unit)
}

@IgnorableReturnValue
suspend fun <Client : SocketIOConnection<*, *>> Client.connectAwait(): Client {
    connect().await()
    return this
}
