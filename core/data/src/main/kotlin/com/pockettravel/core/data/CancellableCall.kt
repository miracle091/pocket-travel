package com.pockettravel.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Response
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

/**
 * Esegue la chiamata su [dispatcher] e ne legge la risposta con [read]. Annullata, torna subito: `cancel()` di OkHttp non
 * interrompe una richiesta DNS, e `execute()` resterebbe bloccato fino alla risposta.
 */
suspend fun <T> Call.executeCancellable(dispatcher: CoroutineDispatcher, read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        dispatcher.asExecutor().execute { continuation.resumeWith(runCatching { execute().use(read) }) }
    }

/**
 * [executeCancellable] con un tempo massimo che vale anche durante una richiesta DNS, a differenza di quello di OkHttp.
 * Scaduto, e' un errore di rete.
 */
suspend fun <T : Any> Call.executeWithin(seconds: Long, dispatcher: CoroutineDispatcher, read: (Response) -> T): T =
    withTimeoutOrNull(TimeUnit.SECONDS.toMillis(seconds)) { executeCancellable(dispatcher, read) }
        ?: throw InterruptedIOException("timeout")
