package de.mineking.hexo.utils.socketio.client

import com.piasy.kmp.socketio.socketio.Ack
import com.piasy.kmp.socketio.socketio.IO
import com.piasy.kmp.socketio.socketio.Socket
import com.piasy.kmp.xlog.Logging
import com.piasy.kmp.xlog.LoggingImpl
import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.client.HttpClient
import io.ktor.http.Url
import io.ktor.http.protocolWithAuthority
import io.ktor.utils.io.CancellationException
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SealedClassSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.encoding.AbstractDecoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.serializer
import kotlin.reflect.KClass
import kotlin.reflect.KType

private val logger = KotlinLogging.logger {}
private val errorHandler = CoroutineExceptionHandler { context, cause ->
    logger.error(cause) { "Socket.IO ${context[CoroutineName]?.name ?: "operation"} failed" }
}

class ConnectErrorException(override val message: String) : Exception(message)

class SocketIORequestException(message: String) : Exception(message)

class SocketIOEvent<out T : Any>(val data: T, val raw: Array<out Any>, val connectionId: Long = 0) {
    operator fun component1() = data
    operator fun component2() = raw
}

private sealed interface IncomingMessage<out T> {
    val connectionId: Long
}

private class IncomingPacket<T>(
    val serializer: DeserializationStrategy<T>,
    val args: Array<out Any>,
    override val connectionId: Long,
) : IncomingMessage<T>

private class ServerDisconnect(override val connectionId: Long) : IncomingMessage<Nothing>

interface SocketListener {
    fun remove()
}

@Suppress("FunctionNaming")
@OptIn(InternalSerializationApi::class)
inline fun <reified Incoming : Any, reified Outgoing : Any> SocketIOClient(
    client: HttpClient,
    url: Url,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String?> = emptyMap(),
    connectionData: Any = Unit,
    format: Json = Json,
) = SocketIOClient<Incoming, Outgoing>(
    incomingSerializer = format.serializersModule.serializer(Incoming::class) as SealedClassSerializer<Incoming>,
    client = client,
    url = url,
    query = query,
    headers = headers,
    connectionData = connectionData,
    format = format,
)

@OptIn(InternalSerializationApi::class)
class SocketIOClient<Incoming : Any, Outgoing : Any>(
    incomingSerializer: SealedClassSerializer<Incoming>,
    private val client: HttpClient,
    private val url: Url,
    private val query: Map<String, String> = emptyMap(),
    private val headers: Map<String, String?> = emptyMap(),
    private val connectionData: Any = Unit,
    override val format: Json,
) : AbstractSocketIOClient<Incoming, Outgoing>() {
    companion object {
        private const val SERVER_DISCONNECT_REASON = "io server disconnect"

        init {
            @Suppress("EmptyFunctionBlock")
            Logging.init(object : LoggingImpl {
                override fun debug() = false

                override fun debug(tag: String, content: String) {}
                override fun info(tag: String, content: String) {}
                override fun error(tag: String, content: String) = logger.error { "$tag $content" }
            })
        }
    }

    private val incomingSerializers = incomingSerializer.eventSerializers(format.serializersModule)

    private val job = SupervisorJob(client.coroutineContext[Job])
    private val scope = CoroutineScope(client.coroutineContext + job + errorHandler)

    private val incoming = Channel<IncomingMessage<Incoming>>(Channel.UNLIMITED)
    private val outgoing = Channel<Pair<SocketIOEvent<Outgoing>, Ack?>>(Channel.UNLIMITED)

    private val lock = SynchronizedObject()
    private var started = false
    private var serverDisconnectPending = false
    private var terminatedByServer = false
    private val pendingAcks = mutableSetOf<CompletableDeferred<*>>()

    private fun failAcknowledgements() {
        val pending = synchronized(lock) {
            pendingAcks.toList()
                .also { pendingAcks.clear() }
        }

        pending.forEach {
            it.completeExceptionally(IllegalStateException("Socket.IO disconnected"))
        }
    }

    private val handlers = mutableListOf<suspend (SocketIOEvent<Incoming>) -> Unit>()

    override val connectionStarted: Boolean
        get() = synchronized(lock) { started }

    override val connected: StateFlow<Boolean>
        field = MutableStateFlow(false)

    // Local transport generation, including reconnects; application readiness belongs to one generation.
    override val connectionId: StateFlow<Long>
        field = MutableStateFlow(0L)

    private val connection = CompletableDeferred<SocketIOClient<Incoming, Outgoing>>(job)
    private val serverDisconnect = CompletableDeferred<Unit>()

    override suspend fun awaitServerDisconnect() = serverDisconnect.await()

    override fun onServerDisconnect(block: () -> Unit) {
        serverDisconnect.invokeOnCompletion {
            if (it == null) block()
        }
    }

    init {
        connection.invokeOnCompletion { cause ->
            if (cause != null && job.isActive) disconnect()
        }
        job.invokeOnCompletion {
            synchronized(lock) { connected.value = false }
            incoming.cancel()
            outgoing.cancel()
        }
        // Snapshots and deltas must be dispatched in packet order.
        scope.launch(CoroutineName("receiver")) {
            for (message in incoming) {
                when (message) {
                    is IncomingPacket -> dispatchPacket(message)
                    is ServerDisconnect -> finishServerDisconnect(message.connectionId)
                }
            }
        }
    }

    @IgnorableReturnValue
    override fun request(request: Outgoing, vararg raw: Any) {
        val result = outgoing.trySend(SocketIOEvent(request, raw) to null)
        check(result.isSuccess)
    }

    override suspend fun <A : Any> requestAwait(request: Outgoing, vararg raw: Any, ack: DeserializationStrategy<A>): A {
        val result = CompletableDeferred<A>()
        synchronized(lock) {
            check(connected.value) { "Socket.IO is not connected" }
            pendingAcks += result
        }
        try {
            outgoing.send(SocketIOEvent(request, raw) to CoroutineAck(result, format, ack))
            return result.await()
        } finally {
            synchronized(lock) { pendingAcks -= result }
            result.cancel()
        }
    }

    @IgnorableReturnValue
    override fun listenAll(handler: suspend (SocketIOEvent<Incoming>) -> Unit): SocketListener {
        synchronized(lock) {
            handlers += handler
        }

        return object : SocketListener {
            override fun remove() {
                synchronized(lock) {
                    handlers -= handler
                }
            }
        }
    }

    override suspend fun awaitEvent(
        expected: KType,
        failOnOther: Boolean,
        matches: (Incoming) -> Boolean,
    ): SocketIOEvent<Incoming> {
        val result = CompletableDeferred<SocketIOEvent<Incoming>>(job)
        val listener = listenAll { event ->
            if (matches(event.data)) {
                result.complete(event)
            } else if (failOnOther) {
                result.completeExceptionally(UnexpectedSocketIOEventException(event, expected))
            }
        }

        try {
            return result.await()
        } finally {
            listener.remove()
            result.cancel()
        }
    }

    override fun connect(): Deferred<SocketIOClient<Incoming, Outgoing>> {
        synchronized(lock) {
            if (started) return connection
            started = true
        }
        @Suppress("TooGenericExceptionCaught")
        try {
            startConnection()
        } catch (cause: Exception) {
            connection.completeExceptionally(cause)
        }
        return connection
    }

    override fun disconnect() {
        failAcknowledgements()
        scope.cancel()
        connection.cancel()
        synchronized(lock) { connected.value = false }
        outgoing.cancel()
    }

    private fun startConnection() {
        if (!scope.isActive) return

        IO.socket(url.protocolWithAuthority, createOptions()) { socket ->
            if (!scope.isActive) {
                socket.close()
                return@socket
            }

            incomingSerializers.keys.forEach { name ->
                socket.on(name) { args -> receiveEvent(name, args) }
            }

            scope.launch(CoroutineName("sender")) {
                socket.openConnection()
                connection.await()
                sendOutgoing(socket)
            }.invokeOnCompletion { cause ->
                if (cause != null) {
                    connection.completeExceptionally(cause)
                    disconnect()
                }
                socket.close()
            }
        }
    }

    private fun createOptions() = IO.Options().also {
        it.forceNew = true
        it.httpClient = client
        it.transports = listOf("websocket")
        it.path = "${url.encodedPath.trimEnd('/')}/socket.io/"
        it.query = query.toMutableMap()
        it.extraHeaders = headers.mapValues { (_, value) -> listOfNotNull(value) }
        it.auth = format.encodeToJsonElement(
            serializer = format.serializersModule.serializer(connectionData::class),
            value = connectionData,
        ).jsonObject.mapValues { (_, value) -> value.jsonPrimitive.content }
    }

    private suspend fun sendOutgoing(socket: Socket) {
        for ((request, ack) in outgoing) {
            if (ack is CoroutineAck<*> && !ack.isActive) continue
            if (ack != null && !connected.value) {
                failAcknowledgements()
                continue
            }

            val serializer = format.serializersModule.serializer(request.data::class)
            val encoded = format.encodeToJsonElement(serializer, request.data)

            @Suppress("SpreadOperator")
            socket.emit(serializer.descriptor.serialName, encoded, *request.raw, *if (ack == null) emptyArray() else arrayOf(ack))
        }
    }

    private fun Socket.openConnection() {
        // Socket.IO emits connect for both the initial connection and reconnections.
        on(Socket.EVENT_CONNECT) { transportConnected() }

        on(Socket.EVENT_DISCONNECT) { args ->
            transportDisconnected(args.singleOrNull() == SERVER_DISCONNECT_REASON)
        }

        on(Socket.EVENT_CONNECT_ERROR) { args ->
            synchronized(lock) {
                this@SocketIOClient.connected.value = false
            }

            val message = when (val arg = args.singleOrNull()) {
                is Throwable -> arg.message.orEmpty()
                else -> arg?.toString().orEmpty()
            }
            connection.completeExceptionally(ConnectErrorException(message))
        }

        open()
    }

    internal fun receiveEvent(name: String, args: Array<out Any>) {
        synchronized(lock) {
            val generation = connectionId.value + if (connected.value || serverDisconnectPending) 0 else 1
            incoming.trySend(IncomingPacket(incomingSerializers.getValue(name), args, generation))
        }
    }

    internal fun transportConnected() {
        synchronized(lock) {
            if (serverDisconnectPending || terminatedByServer || !job.isActive) return
            connectionId.value += 1
            connected.value = true
        }
        connection.complete(this)
    }

    private fun finishServerDisconnect(generation: Long) {
        val terminate = synchronized(lock) {
            if (generation != connectionId.value || terminatedByServer || !serverDisconnectPending || !job.isActive) {
                false
            } else {
                serverDisconnectPending = false
                terminatedByServer = true
                true
            }
        }
        if (terminate) {
            serverDisconnect.complete(Unit)
            disconnect()
        }
    }

    internal fun transportDisconnected(byServer: Boolean) {
        failAcknowledgements()
        synchronized(lock) {
            connected.value = false
            if (byServer) {
                serverDisconnectPending = true
                // Do not cancel the receiver until preceding application packets have been dispatched.
                incoming.trySend(ServerDisconnect(connectionId.value))
            }
        }
    }

    private suspend fun dispatchPacket(packet: IncomingPacket<Incoming>) {
        // The transport can flush buffered events before emitting its connect callback.
        if (packet.connectionId > connectionId.value) {
            connectionId.first { it >= packet.connectionId }
        }
        if (packet.connectionId != connectionId.value) return

        @Suppress("TooGenericExceptionCaught")
        try {
            val parsed = format.decodeFromSocketIO(packet.serializer, packet.args)
            dispatchListeners(SocketIOEvent(parsed, packet.args, packet.connectionId))
        } catch (cause: Exception) {
            currentCoroutineContext().ensureActive()
            logger.error(cause) { "Socket.IO event failed" }
        }
    }

    private suspend fun dispatchListeners(data: SocketIOEvent<Incoming>) = supervisorScope {
        val listeners = synchronized(lock) { handlers.toList() }
        for (handler in listeners) {
            @Suppress("TooGenericExceptionCaught")
            try {
                handler(data)
            } catch (cause: CancellationException) {
                throw cause
            } catch (cause: Exception) {
                logger.error(cause) { "Socket.IO handler failed" }
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
@OptIn(ExperimentalSerializationApi::class)
fun <T : Any> SerializersModule.serializer(type: KClass<out T>) = serializer(type, emptyList(), false) as KSerializer<T>

@OptIn(InternalSerializationApi::class, ExperimentalSerializationApi::class)
internal fun <T : Any> SealedClassSerializer<T>.eventSerializers(module: SerializersModule): Map<String, DeserializationStrategy<T>> {
    // Polymorphic lookup needs the module for fallback; no payload is decoded here.
    val decoder = object : AbstractDecoder() {
        override val serializersModule = module
        override fun decodeElementIndex(descriptor: SerialDescriptor): Int = error("Only serializer lookup is supported")
    }
    return descriptor.getElementDescriptor(1).elementNames.associateWith { name ->
        checkNotNull(findPolymorphicSerializerOrNull(decoder, name)) {
            "No serializer found for Socket.IO event $name"
        }
    }
}

private const val SOCKET_IO_EXCEPTION_FIELD = "__socketIoException"

private fun <T> Json.decodeFromSocketIO(serializer: DeserializationStrategy<T>, args: Array<out Any>): T {
    val payload = when (val raw = args.firstOrNull()) {
        is String -> {
            @Serializable
            data class Message(val message: String)

            encodeToJsonElement(Message(raw))
        }
        is JsonElement -> raw
        null -> decodeFromString<JsonElement>("{}")
        else -> error("Unexpected event parameter type $raw")
    }

    if (payload is JsonObject) {
        val errorMessage = payload[SOCKET_IO_EXCEPTION_FIELD]
            ?.jsonPrimitive
            ?.contentOrNull

        if (errorMessage != null) throw SocketIORequestException(errorMessage)
    }

    return decodeFromJsonElement(serializer, payload)
}

private class CoroutineAck<T>(
    private val result: CompletableDeferred<T>,
    private val format: Json,
    private val serializer: DeserializationStrategy<T>,
) : Ack {
    val isActive get() = result.isActive

    override fun call(vararg args: Any) {
        if (!result.isActive) return
        runCatching { format.decodeFromSocketIO(serializer, args) }
            .onSuccess { result.complete(it) }
            .onFailure { result.completeExceptionally(it) }
    }
}

class UnexpectedSocketIOEventException(
    val event: SocketIOEvent<*>,
    val expected: KType,
) : RuntimeException("Expected event of type $expected, but got ${event.data::class}")
