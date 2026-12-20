package de.mineking.hexo.utils.coroutines

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.produceIn

/** Merges streams sorted in natural order, preferring the first source on ties. */
fun <T : Comparable<T>> Flow<T>.mergeOrdered(other: Flow<T>): Flow<T> = flow {
    coroutineScope {
        val firstChannel = this@mergeOrdered.buffer(Channel.RENDEZVOUS).produceIn(this)
        val secondChannel = other.buffer(Channel.RENDEZVOUS).produceIn(this)

        try {
            var first = firstChannel.receiveOrNull()
            var second = secondChannel.receiveOrNull()

            while (first != null || second != null) {
                val useFirst = when {
                    first == null -> false
                    second == null -> true
                    else -> first <= second
                }

                if (useFirst) {
                    emit(checkNotNull(first))
                    first = firstChannel.receiveOrNull()
                } else {
                    emit(checkNotNull(second))
                    second = secondChannel.receiveOrNull()
                }
            }
        } finally {
            firstChannel.cancel()
            secondChannel.cancel()
        }
    }
}

private suspend fun <T> ReceiveChannel<T>.receiveOrNull(): T? {
    val result = receiveCatching()
    result.exceptionOrNull()?.let { throw it }
    return result.getOrNull()
}
