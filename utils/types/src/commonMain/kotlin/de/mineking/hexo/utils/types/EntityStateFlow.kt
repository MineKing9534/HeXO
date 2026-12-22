package de.mineking.hexo.utils.types

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow

private val logger = KotlinLogging.logger {}

private fun logLoadFailure(cause: Throwable) {
    logger.error(cause) { "Failed to load entity" }
}

suspend fun <T, E : IError> MutableStateFlow<EntityState<T, E>>.loadResult(
    onFailure: (Throwable) -> Unit = ::logLoadFailure,
    request: suspend () -> Result<T, E>,
) {
    value = EntityState.Loading
    value = de.mineking.hexo.utils.types.loadResult(onFailure, request)
}

@Suppress("TooGenericExceptionCaught")
suspend fun <T, E : IError> loadResult(
    onFailure: (Throwable) -> Unit = ::logLoadFailure,
    request: suspend () -> Result<T, E>,
): EntityState<T, E> = try {
    val result = request()
    currentCoroutineContext().ensureActive()
    when (result) {
        is Result.Success -> EntityState.Data(result.value)
        is Result.Error -> EntityState.Error(result.error)
    }
} catch (cause: Throwable) {
    currentCoroutineContext().ensureActive()
    onFailure(cause)
    EntityState.Failed(cause)
}

suspend fun <T> loadValue(
    onFailure: (Throwable) -> Unit = ::logLoadFailure,
    request: suspend () -> T,
): EntityState<T, Nothing> = loadResult(onFailure) { Result.Success(request()) }
