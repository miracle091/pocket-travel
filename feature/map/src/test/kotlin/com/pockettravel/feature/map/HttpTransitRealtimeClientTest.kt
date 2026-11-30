package com.pockettravel.feature.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InterruptedIOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Una chiamata che resta bloccata e non vede l'annullamento, come una richiesta DNS senza risposta.
class HttpTransitRealtimeClientTest {
    private val started = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val client = HttpTransitRealtimeClient(
        OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            release.await(BLOCK_SECONDS, TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("").body("".toResponseBody()).build()
        }.build(),
        Dispatchers.IO,
    )

    @After
    fun unblock() = release.countDown()

    private fun secondsSince(start: Long) = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start)

    @Test
    fun `una chiamata bloccata non trattiene l'annullamento`() = runBlocking {
        // Qui conta solo il tempo, non con quale errore finisce il download.
        val download = launch { runCatching { client.fetch(URL) } }
        while (started.count > 0) delay(10)

        val start = System.nanoTime()
        download.cancelAndJoin()

        assertTrue(secondsSince(start) < BLOCK_SECONDS - 1)
    }

    @Test
    fun `una chiamata bloccata finisce al tempo massimo, come un errore di rete`() = runTest {
        // Il tempo di runTest e' virtuale: i 30 secondi passano subito, la chiamata resta bloccata.
        val start = System.nanoTime()
        val error = runCatching { client.fetch(URL) }.exceptionOrNull()

        assertTrue("$error", error is InterruptedIOException)
        assertTrue(secondsSince(start) < BLOCK_SECONDS - 1)
    }

    private companion object {
        const val URL = "https://rt.example/feed.pb"
        const val BLOCK_SECONDS = 4L
    }
}
