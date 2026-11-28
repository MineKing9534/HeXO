package de.mineking.hexo.utils.socketio.client

import kotlinx.serialization.serializer
import kotlin.reflect.typeOf

abstract class AbstractSocketIOClient<Incoming : Any, Outgoing : Any> : SocketIOConnection<Incoming, Outgoing> {
    suspend inline fun <reified A : Any> requestAwait(request: Outgoing, vararg raw: Any): A =
        requestAwait(request, raw = raw, ack = format.serializersModule.serializer<A>())

    @IgnorableReturnValue
    inline fun <reified T : Incoming> listen(noinline handler: suspend (SocketIOEvent<T>) -> Unit): SocketListener = listenAll {
        if (it.data !is T) return@listenAll
        handler(SocketIOEvent(it.data, it.raw, it.connectionId))
    }

    suspend inline fun <reified T : Incoming> await(failOnOther: Boolean): SocketIOEvent<T> {
        val event = awaitEvent(typeOf<T>(), failOnOther) { it is T }
        return SocketIOEvent(event.data as T, event.raw, event.connectionId)
    }
}
