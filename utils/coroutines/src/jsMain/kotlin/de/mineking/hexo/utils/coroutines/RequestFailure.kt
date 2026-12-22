package de.mineking.hexo.utils.coroutines

// Ktor's fetch engine wraps network failures in Kotlin Error, which is not fatal on JavaScript.
internal actual fun Throwable.isFatalRequestFailure() = false
