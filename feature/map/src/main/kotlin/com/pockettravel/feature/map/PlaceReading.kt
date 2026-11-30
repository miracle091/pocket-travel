package com.pockettravel.feature.map

/** Cosa si legge in un testo che puo' contenere un posto: coordinate, URI `geo:`, Plus Code o link di un servizio di mappe. */
sealed interface PlaceReading {
    /** Un punto, con il nome che il testo gli da' (null se non ne ha). */
    data class Coordinates(val latitude: Double, val longitude: Double, val name: String? = null) : PlaceReading {
        val point: RoutePoint get() = RoutePoint(latitude, longitude)
    }

    /** Un `geo:0,0?q=testo`: nessuna coordinata, un indirizzo o un nome da cercare. */
    data class Search(val text: String) : PlaceReading

    /**
     * Link che porta solo un codice. [url] e' il link senza parametri, da chiedere a [service] (ShortLinkExpander); senza
     * servizio (HERE con il solo id del posto) non si legge neanche con la rete.
     */
    data class ShortLink(val url: String, val service: ShortLinkService?) : PlaceReading

    data object Unreadable : PlaceReading
}

/** I servizi dei link brevi che si espandono con la rete; [displayName] e' il nome di chi riceve la richiesta. */
enum class ShortLinkService(val displayName: String) { GOOGLE("Google"), APPLE("Apple"), MAPY("Mapy") }
