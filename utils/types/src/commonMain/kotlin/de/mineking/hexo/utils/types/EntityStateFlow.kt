package de.mineking.hexo.utils.types

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow

suspend fun <T, E : IError> MutableStateFlow<EntityState<T, E>>.loadResult(
    onFailure: (Throwable) -> Unit = {},
    request: suspend () -> Result<T, E>,
) {
    value = EntityState.Loading
    value = de.mineking.hexo.utils.types.loadResult(onFailure, request)
}

@Suppress("TooGenericExceptionCaught")
suspend fun <T, E : IError> loadResult(
    onFailure: (Throwable) -> Unit = {},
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
    onFailure: (Throwable) -> Unit = {},
    request: suspend () -> T,
): EntityState<T, Nothing> = loadResult(onFailure) { Result.Success(request()) }
