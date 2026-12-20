@file:Suppress("MatchingDeclarationName")

package de.mineking.hexo.utils.coroutines

import kotlinx.coroutines.sync.Mutex
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

object LockContext

@OptIn(ExperimentalContracts::class)
suspend inline fun <T> Mutex.withLock(action: context(LockContext) () -> T): T {
    contract {
        callsInPlace(action, InvocationKind.EXACTLY_ONCE)
    }

    lock()
    return try {
        context(LockContext) {
            action()
        }
    } finally {
        unlock()
    }
}
