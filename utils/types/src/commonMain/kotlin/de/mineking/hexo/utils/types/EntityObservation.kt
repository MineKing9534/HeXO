package de.mineking.hexo.utils.types

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** A reducer's publication; terminal values survive cancellation and later subscriptions. */
data class ObservationUpdate<out T, out E : IError>(
    val state: EntityState<T, E>,
    val terminal: Boolean = false,
)

/** Shared publication and subscriber lifetime, independent of how an entity is refreshed. */
class EntityObservation<T, E : IError>(
    private val scope: CoroutineScope,
    private val onUpdate: (T) -> Unit = {},
    private val onClosed: () -> Unit = {},
) {
    private val lock = SynchronizedObject()
    private val state = MutableStateFlow<EntityState<T, E>>(EntityState.Loading)
    private val renewals = MutableStateFlow(0L)
    private val completion = CompletableDeferred<Unit>()
    private var terminal = false
    private var publicationVersion = 0L
    private var lifecycle: Job? = null
    private var cleanup: () -> Unit = {}

    val flow = state.asStateFlow()
    val closed get() = locked { terminal }
    val version get() = locked { publicationVersion }

    /** Serialize reducer and transport bookkeeping with publication and lifecycle cleanup. */
    @IgnorableReturnValue
    fun <R> locked(block: () -> R): R = synchronized(lock, block)

    /** Configure once; start only after the repository installs this observation. */
    fun manage(stopDelay: Duration = 5.seconds, onStop: () -> Unit = {}, run: suspend () -> Unit) {
        check(lifecycle == null)
        cleanup = onStop
        lifecycle = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val activity = combine(state.subscriptionCount, renewals) { count, _ -> count }
                subscriptionActivity(activity, stopDelay).onEach { active ->
                    // A renewed idle observation still needs cleanup even if it was already inactive.
                    if (!active) locked(cleanup)
                }.distinctUntilChanged().collectLatest { active ->
                    if (active) retryObservation(onFailure = ::failed) { run() }
                }
            } finally {
                locked(cleanup)
            }
        }
    }

    fun start() {
        lifecycle?.start()
    }

    /** Transient status must not discard reducer data or overwrite a terminal/newer publication. */
    fun status(value: EntityState<Nothing, E>, expectedVersion: Long? = null) = locked {
        if (!terminal && (expectedVersion == null || publicationVersion == expectedVersion)) state.value = value
    }

    fun failed(cause: Exception) = status(EntityState.Failed(cause))

    fun publish(update: ObservationUpdate<T, E>?) = locked {
        if (update == null || (terminal && !update.terminal)) return@locked
        publicationVersion++
        val closing = update.terminal && !terminal
        if (closing) terminal = true
        state.value = update.state
        if (closing) {
            // Release transport ownership before eviction can install a replacement observation.
            cleanup()
            lifecycle?.cancel()
            completion.complete(Unit)
        }
        (update.state as? EntityState.Data)?.value?.let(onUpdate)
        if (closing) onClosed()
    }

    /** Command flows finish on closure; the shared StateFlow itself retains its final value. */
    fun updates(): Flow<EntityState<T, E>> = channelFlow {
        val forwarding = launch(start = CoroutineStart.UNDISPATCHED) {
            flow.collect { send(it) }
        }
        completion.await()
        forwarding.cancelAndJoin()
        send(flow.value)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal fun subscriptionActivity(counts: Flow<Int>, stopDelay: Duration): Flow<Boolean> = counts.mapLatest { count ->
    if (count == 0) delay(stopDelay)
    count > 0
}

/** Retry observation reads/connects only; adapters own publication and successful-completion behavior. */
suspend fun <T> retryObservation(onFailure: (Exception) -> Unit, attempt: suspend () -> T): T {
    while (true) {
        @Suppress("TooGenericExceptionCaught")
        try {
            return attempt()
        } catch (cause: Exception) {
            currentCoroutineContext().ensureActive()
            onFailure(cause)
        }
        delay(1.seconds)
    }
}
