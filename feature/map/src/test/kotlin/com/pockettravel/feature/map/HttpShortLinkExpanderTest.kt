package com.pockettravel.feature.map

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Le risposte hanno la forma registrata il 2026-11-30 da ogni servizio, con posti noti.
class HttpShortLinkExpanderTest {
    private val dispatcher = StandardTestDispatcher()
    private val requests = mutableListOf<Request>()
    private val redirects = mutableMapOf<String, String>()
    private val pages = mutableMapOf<String, String>()
    private var failure: Exception? = null
    private var errorCode = 404

    // Cookie e redirect automatici accesi: deve spegnerli HttpShortLinkExpander. L'intercettore risponde prima di OkHttp,
    // quindi si controlla la configurazione.
    private val someCookies = object : CookieJar {
        override fun loadForRequest(url: HttpUrl) = emptyList<Cookie>()
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
    }

    private val client = OkHttpClient.Builder().cookieJar(someCookies).addInterceptor { chain ->
        assertFalse(chain.followRedirects)
        assertFalse(chain.followSslRedirects)
        assertSame(CookieJar.NO_COOKIES, chain.cookieJar)
        val request = chain.request()
        requests += request
        failure?.let { throw it }
        val url = request.url.toString()
        val location = redirects[url]
        val page = pages[url]
        val code = when {
            location != null -> 302
            page != null -> 200
            else -> errorCode
        }
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("")
            .apply { if (location != null) header("Location", location).header("Set-Cookie", "id=1") }
            .body(page.orEmpty().toResponseBody())
            .build()
    }.build()

    private val google = PlaceReading.ShortLink("https://maps.app.goo.gl/AbC123", ShortLinkService.GOOGLE)
    private val apple = PlaceReading.ShortLink("https://maps.apple/p/.AbC~123", ShortLinkService.APPLE)
    private val mapy = PlaceReading.ShortLink("https://mapy.cz/s/abcdef", ShortLinkService.MAPY)

    private suspend fun expand(link: PlaceReading.ShortLink) = HttpShortLinkExpander(client, dispatcher).expand(link)

    private fun urls() = requests.map { it.url.toString() }

    @Test
    fun `Google da' il punto nel primo redirect, che non si apre`() = runTest(dispatcher) {
        redirects[google.url] = "https://www.google.com/maps/place/Eiffel+Tower/@48.86,2.30,17z/data=!3m1!4b1!4m6!3m5!1s0x1:0x2!8m2!3d48.8584!4d2.2945?entry=tts"

        assertEquals(PlaceReading.Coordinates(48.8584, 2.2945, "Eiffel Tower"), expand(google))
        assertEquals(listOf(google.url), urls())
    }

    @Test
    fun `un link di Google con solo il nome da' la ricerca, senza aprire la pagina`() = runTest(dispatcher) {
        redirects[google.url] = "https://maps.google.com?q=Via+Roma+1,+Rimini&ftid=0x1:0x2&entry=gps"

        assertEquals(PlaceReading.Search("Via Roma 1, Rimini"), expand(google))
        assertEquals(listOf(google.url), urls())
    }

    @Test
    fun `Apple ha il punto nei meta tag della pagina`() = runTest(dispatcher) {
        val place = "https://maps.apple.com/place?place-id=I348&_provider=9902"
        redirects[apple.url] = place
        pages[place] = "<meta property=\"place:location:latitude\" content=\"41.8902\"/><meta property=\"place:location:longitude\" content=\"12.4922\"/>"

        assertEquals(PlaceReading.Coordinates(41.8902, 12.4922), expand(apple))
        assertEquals(listOf(apple.url, place), urls())
    }

    @Test
    fun `una pagina di Apple senza punto o con un punto fuori intervallo non si legge`() = runTest(dispatcher) {
        pages[apple.url] = "<html></html>"
        assertEquals(PlaceReading.Unreadable, expand(apple))

        pages[apple.url] = "<meta property=\"place:location:latitude\" content=\"95.5\"/><meta property=\"place:location:longitude\" content=\"12.5\"/>"
        assertEquals(PlaceReading.Unreadable, expand(apple))
    }

    @Test
    fun `Mapy passa da mapy_cz a mapy_com prima del punto`() = runTest(dispatcher) {
        redirects[mapy.url] = "https://mapy.com/s/abcdef"
        redirects["https://mapy.com/s/abcdef"] = "/zakladni?x=14.4&y=50.0&z=18&source=coor&id=14.4208%2C50.0875"

        assertEquals(PlaceReading.Coordinates(50.0875, 14.4208), expand(mapy))
        assertEquals(listOf(mapy.url, "https://mapy.com/s/abcdef"), urls())
    }

    @Test
    fun `un percorso, un errore o una pagina senza redirect non si leggono`() = runTest(dispatcher) {
        redirects[mapy.url] = "https://mapy.com/en/letecka?planovani-trasy&rc=99jz&x=19.9&y=50.0&z=16"
        assertEquals(PlaceReading.Unreadable, expand(mapy))

        assertEquals(PlaceReading.Unreadable, expand(google))
        // Il centro della pagina di Google e' la posizione di chi chiede: non si usa.
        pages[google.url] = "center=43.45%2C11.85 place:location:latitude\" content=\"43.45\" place:location:longitude\" content=\"11.85\""
        assertEquals(PlaceReading.Unreadable, expand(google))
    }

    @Test
    fun `un redirect fuori dal servizio o senza https non si legge e non si segue`() = runTest(dispatcher) {
        listOf(
            "https://www.openstreetmap.org/?mlat=43.6&mlon=1.44",
            "https://mapy.cz/s/abcdef",
            "https://maps.app.goo.gl.esempio.it/AbC123",
            "http://maps.app.goo.gl/XyZ",
            "https://maps.app.goo.gl:8443/XyZ",
            "http://www.google.com/maps/@43.6,1.44,15z",
        ).forEach { target ->
            requests.clear()
            redirects[google.url] = target
            assertEquals(target, PlaceReading.Unreadable, expand(google))
            assertEquals(target, listOf(google.url), urls())
        }
    }

    @Test
    fun `un nome che e' a sua volta un link non si cerca, cosi' non parte un'altra espansione`() = runTest(dispatcher) {
        redirects[mapy.url] = "https://mapy.com/zakladni?q=https%3A%2F%2Fmaps.app.goo.gl%2FXyZ"
        assertEquals(PlaceReading.Unreadable, expand(mapy))

        redirects[google.url] = "https://www.google.com/maps?q=https%3A%2F%2Fmapy.cz%2Fs%2Fabcdef"
        assertEquals(PlaceReading.Unreadable, expand(google))
        assertEquals(listOf(mapy.url, google.url), urls())
    }

    @Test
    fun `un link nel frammento non fa aprire la pagina di Google`() = runTest(dispatcher) {
        redirects[google.url] = "https://www.google.com/maps# https://goo.gl/x"

        assertEquals(PlaceReading.Unreadable, expand(google))
        assertEquals(listOf(google.url), urls())
    }

    @Test
    fun `al piu' cinque richieste, senza cookie e con lo User-Agent dell'app`() = runTest(dispatcher) {
        redirects[google.url] = google.url

        assertEquals(PlaceReading.Unreadable, expand(google))
        assertEquals(5, requests.size)
        requests.forEach { assertEquals(APP_USER_AGENT, it.header("User-Agent")) }
    }

    @Test
    fun `un errore temporaneo del servizio vale come rete assente`() = runTest(dispatcher) {
        listOf(429, 500, 503).forEach {
            errorCode = it
            assertEquals("$it", google, expand(google))
        }
    }

    @Test
    fun `una chiamata bloccata, come sul DNS, non trattiene l'annullamento ne' il tempo massimo`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val blocked = OkHttpClient.Builder().addInterceptor { chain ->
            started.countDown()
            release.await(BLOCK_SECONDS, TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("").body("".toResponseBody()).build()
        }.build()
        try {
            runBlocking {
                val reading = launch { HttpShortLinkExpander(blocked, Dispatchers.IO).expand(google) }
                while (!started.await(0, TimeUnit.SECONDS)) kotlinx.coroutines.delay(10)
                val before = System.nanoTime()
                withTimeout(TimeUnit.SECONDS.toMillis(BLOCK_SECONDS * 2)) { reading.cancelAndJoin() }
                assertEquals("annullata subito", 0, TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - before) / (BLOCK_SECONDS - 1))
            }
            // Il tempo di runTest e' virtuale: i 10 secondi passano subito, la chiamata resta bloccata.
            val before = System.nanoTime()
            runTest { assertEquals(google, HttpShortLinkExpander(blocked, Dispatchers.IO).expand(google)) }
            assertEquals("finita al tempo massimo", 0, TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - before) / (BLOCK_SECONDS - 1))
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `senza rete torna il link, senza un servizio non si chiede niente`() = runTest(dispatcher) {
        // SecurityException: la rete tolta all'app da alcune versioni di Android.
        listOf(IOException("rete assente"), SecurityException("rete negata")).forEach {
            failure = it
            assertEquals(google, expand(google))
        }

        requests.clear()
        val here = PlaceReading.ShortLink("https://share.here.com/p/s-A", service = null)
        assertEquals(here, expand(here))
        assertEquals(emptyList<Request>(), requests)
    }

    @Test
    fun `un host di Mapy non valido non si legge e non si contatta`() = runTest(dispatcher) {
        listOf("https://xn--.mapy.cz/s/abc", "https://${"a".repeat(64)}.mapy.cz/s/abc").forEach { text ->
            val link = readPlace(text) as PlaceReading.ShortLink
            assertEquals(text, PlaceReading.Unreadable, expand(link))
        }
        assertEquals(emptyList<Request>(), requests)
    }

    // Solo per Apple si apre la pagina di un redirect senza posto: deve restare sui suoi domini.
    @Test
    fun `un redirect di Apple fuori dai suoi domini o senza https non si segue`() = runTest(dispatcher) {
        listOf(
            "http://192.168.1.1/",
            "https://example.com/",
            "http://maps.apple.com/place",
            "https://maps.apple.com:8443/place",
        ).forEach { target ->
            requests.clear()
            redirects[apple.url] = target
            assertEquals(target, PlaceReading.Unreadable, expand(apple))
            assertEquals(target, listOf(apple.url), urls())
        }
    }

    @Test
    fun `della pagina di Apple si leggono solo i primi 256 KB`() = runTest(dispatcher) {
        val meta = "<meta property=\"place:location:latitude\" content=\"41.8902\"/><meta property=\"place:location:longitude\" content=\"12.4922\"/>"
        pages[apple.url] = " ".repeat(256 * 1024) + meta
        assertEquals(PlaceReading.Unreadable, expand(apple))
    }

    private companion object {
        const val BLOCK_SECONDS = 4L
    }
}
