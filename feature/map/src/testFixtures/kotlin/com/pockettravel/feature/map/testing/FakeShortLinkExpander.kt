package com.pockettravel.feature.map.testing

import com.pockettravel.feature.map.PlaceReading
import com.pockettravel.feature.map.ShortLinkExpander
import kotlinx.coroutines.CompletableDeferred

/** [ShortLinkExpander] in memoria: risponde con [answers] per indirizzo (il link stesso, come senza rete, se manca) e registra [requests]. */
class FakeShortLinkExpander : ShortLinkExpander {
    val answers = mutableMapOf<String, PlaceReading>()
    val requests = mutableListOf<String>()

    /** Se non e' null, la risposta aspetta che lo si sblocchi. */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun expand(link: PlaceReading.ShortLink): PlaceReading {
        requests += link.url
        gate?.await()
        return answers[link.url] ?: link
    }
}
