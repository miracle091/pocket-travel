package com.pockettravel.core.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class InstallQueueTest {
    @Test
    fun `la seconda installazione parte solo quando la prima e finita`() = runTest {
        val queue = InstallQueue()
        val events = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()

        launch {
            queue.run {
                events += "prima: inizio"
                release.await()
                events += "prima: fine"
            }
        }
        launch { queue.run { events += "seconda: inizio" } }

        advanceUntilIdle()
        assertEquals(listOf("prima: inizio"), events)

        release.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("prima: inizio", "prima: fine", "seconda: inizio"), events)
    }

    @Test
    fun `un errore della prima installazione non blocca la coda`() = runTest {
        val queue = InstallQueue()
        runCatching { queue.run { error("fallita") } }
        assertEquals(7, queue.run { 7 })
    }
}
