package com.pockettravel.feature.map

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Response

/**
 * Esegue la chiamata su [dispatcher] e ne legge la risposta con [read]. Annullata, torna subito: `cancel()` di OkHttp non
 * interrompe una richiesta DNS, e `execute()` resterebbe bloccato fino alla risposta.
 */
internal suspend fun <T> Call.executeCancellable(dispatcher: CoroutineDispatcher, read: (Response) -> T): T =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { cancel() }
        dispatcher.asExecutor().execute { continuation.resumeWith(runCatching { execute().use(read) }) }
    }
