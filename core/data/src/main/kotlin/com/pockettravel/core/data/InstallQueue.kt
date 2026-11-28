package com.pockettravel.core.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Mette in fila le installazioni: una alla volta, nell'ordine in cui arrivano. */
internal class InstallQueue {
    private val lock = Mutex()

    suspend fun <T> run(block: suspend () -> T): T = lock.withLock { block() }
}
