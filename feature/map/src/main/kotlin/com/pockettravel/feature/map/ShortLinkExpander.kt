package com.pockettravel.feature.map

import com.pockettravel.core.data.IoDispatcher
import com.pockettravel.core.data.executeCancellable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Chiede a un servizio di mappe dove porta un suo link breve. Si chiama solo con il consenso (NavigationPreferences.readShortLinks). */
interface ShortLinkExpander {
    /** Il posto o il nome da cercare; [link] stesso se la rete manca, [PlaceReading.Unreadable] se la risposta non ha un posto. */
    suspend fun expand(link: PlaceReading.ShortLink): PlaceReading
}

/** Lo stato del link breve scritto nella ricerca, con il servizio che lo legge. */
data class ShortLinkState(val service: ShortLinkService, val step: ShortLinkStep)

/** [TYPED]: scritto a mano, si legge con Cerca; [ASK]: si chiede il consenso; [UNREAD]: non letto, senza consenso; [NO_NETWORK]: non letto, senza rete, e Cerca riprova; [FAILED]: la risposta non ha un posto. */
enum class ShortLinkStep { TYPED, ASK, READING, UNREAD, NO_NETWORK, FAILED }

/**
 * [ShortLinkExpander] con OkHttp, senza cookie ne' cache. I redirect si seguono a mano, perche' l'indirizzo di arrivo basta
 * quasi sempre e non va aperto: Google porterebbe alla pagina del consenso ai cookie, e poi a una pagina il cui centro e' la
 * posizione di chi chiede, non il posto. Solo di Apple si legge la pagina, che ha il punto nei meta tag.
 */
class HttpShortLinkExpander @Inject constructor(
    okHttpClient: OkHttpClient,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) : ShortLinkExpander {
    private val client = okHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    override suspend fun expand(link: PlaceReading.ShortLink): PlaceReading {
        val service = link.service ?: return link
        return try {
            withTimeoutOrNull(TOTAL_TIMEOUT_MILLIS) { follow(link, service) } ?: link
        } catch (_: IOException) {
            link
        } catch (_: SecurityException) {
            // Alcune versioni di Android lasciano togliere la rete a un'app: vale come rete assente.
            link
        }
    }

    private suspend fun follow(link: PlaceReading.ShortLink, service: ShortLinkService): PlaceReading {
        var reading: PlaceReading = link
        repeat(MAX_REQUESTS) {
            val next = reading as? PlaceReading.ShortLink ?: return reading
            // MAPY_HOST accetta anche nomi che OkHttp rifiuta.
            val answer = next.url.toHttpUrlOrNull()?.let { fetch(it, readsPage = service == ShortLinkService.APPLE) }
            reading = answer?.redirect?.let { readRedirect(it, service) } ?: readApplePage(answer?.page.orEmpty())
        }
        return reading.takeUnless { it is PlaceReading.ShortLink } ?: PlaceReading.Unreadable
    }

    private suspend fun fetch(url: HttpUrl, readsPage: Boolean): Answer =
        client.newCall(Request.Builder().url(url).header("User-Agent", APP_USER_AGENT).build())
            .executeCancellable(ioDispatcher) { readAnswer(url, it, readsPage) }
}

private class Answer(val redirect: HttpUrl?, val page: String)

private fun readAnswer(url: HttpUrl, response: Response, readsPage: Boolean): Answer {
    // Un errore temporaneo vale come rete assente: si puo' riprovare.
    if (response.code == HTTP_TOO_MANY_REQUESTS || response.code >= HTTP_SERVER_ERROR) throw IOException("risposta ${response.code}")
    val redirect = if (response.isRedirect) response.header("Location")?.let(url::resolve) else null
    return Answer(redirect, if (readsPage && response.isSuccessful) response.peekBody(MAX_PAGE_BYTES).string() else "")
}

// Dove porta un redirect: un posto, un nome da cercare o, come link breve, il prossimo indirizzo da chiedere.
private fun readRedirect(redirect: HttpUrl, service: ShortLinkService): PlaceReading {
    val url = redirect.newBuilder().fragment(null).build()
    val trusted = url.isHttps && url.port == HTTPS_PORT && isHostOf(service, url.host)
    val reading = if (trusted) readPlace(url.toString()) else PlaceReading.Unreadable
    return when {
        // Un link al posto del nome farebbe partire da solo un'altra espansione.
        reading is PlaceReading.Search && looksLikeLink(reading.text) -> PlaceReading.Unreadable
        reading is PlaceReading.ShortLink && reading.service != service -> PlaceReading.Unreadable
        // La pagina di un posto di Apple ha il punto; degli altri servizi la pagina non si apre.
        trusted && reading == PlaceReading.Unreadable && service == ShortLinkService.APPLE -> PlaceReading.ShortLink(url.toString(), service)
        else -> reading
    }
}

private fun readApplePage(page: String): PlaceReading {
    val latitude = APPLE_LATITUDE.find(page)?.groupValues?.get(1)
    val longitude = APPLE_LONGITUDE.find(page)?.groupValues?.get(1)
    // Da readPlace, con gli stessi controlli di un testo incollato.
    return if (latitude == null || longitude == null) PlaceReading.Unreadable else readPlace("$latitude,$longitude")
}

private val APPLE_LATITUDE = Regex("place:location:latitude\"\\s+content=\"(-?\\d{1,3}\\.\\d+)\"")
private val APPLE_LONGITUDE = Regex("place:location:longitude\"\\s+content=\"(-?\\d{1,3}\\.\\d+)\"")

private const val MAX_REQUESTS = 5
private const val CALL_TIMEOUT_SECONDS = 5L
private const val TOTAL_TIMEOUT_MILLIS = 10_000L
private const val HTTPS_PORT = 443
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val HTTP_SERVER_ERROR = 500

/** La pagina di Apple e' di circa 34 KB, con i meta tag nell'intestazione. */
private const val MAX_PAGE_BYTES = 256L * 1024
