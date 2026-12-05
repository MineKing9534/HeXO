package de.mineking.hexo.web.components

import de.mineking.hexo.utils.types.QueryResult
import kotlinx.coroutines.flow.toList

/** Publishes a single summary, without exposing raw server exceptions to the user. */
fun Toaster.publishQueryErrors(
    result: QueryResult<*>,
    message: String = "Some sources failed; results may be incomplete.",
    key: String? = null,
) {
    if (result.errors.isNotEmpty()) {
        show(message, ToastKind.Warning, key = key)
    }
}

/** Collects first so failures from lazy pages are included. Fatal errors and cancellation propagate. */
suspend fun <T> QueryResult<T>.toListWithToasts(
    toaster: Toaster,
    errorMessage: String = "Some sources failed; results may be incomplete.",
    toastKey: String? = null,
): List<T> {
    val entries = toList()
    toaster.publishQueryErrors(this, errorMessage, toastKey)
    return entries
}
