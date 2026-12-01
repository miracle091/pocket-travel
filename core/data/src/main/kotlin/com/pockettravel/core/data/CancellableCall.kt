package com.pockettravel.core.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Response
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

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
 * Come [executeCancellable], ma restituisce la risposta appena arrivano le intestazioni: la chiude chi chiama. Per i
 * corpi lunghi, che si leggono un pezzo alla volta.
 */
suspend fun Call.awaitResponse(dispatcher: CoroutineDispatcher): Response =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        dispatcher.asExecutor().execute {
            runCatching { execute() }.fold(
                onSuccess = { continuation.resume(it) { _, response, _ -> response.close() } },
                onFailure = continuation::resumeWithException,
            )
        }
    }

/**
 * [executeCancellable] con un tempo massimo che vale anche durante una richiesta DNS, a differenza di quello di OkHttp.
 * Scaduto, e' un errore di rete.
 */
suspend fun <T : Any> Call.executeWithin(seconds: Long, dispatcher: CoroutineDispatcher, read: (Response) -> T): T =
    withTimeoutOrNull(TimeUnit.SECONDS.toMillis(seconds)) { executeCancellable(dispatcher, read) }
        ?: throw InterruptedIOException("timeout")
