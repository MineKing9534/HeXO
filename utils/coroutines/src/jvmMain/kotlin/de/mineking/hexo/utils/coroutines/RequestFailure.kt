package de.mineking.hexo.utils.coroutines

internal actual fun Throwable.isFatalRequestFailure(): Boolean = this is Error
