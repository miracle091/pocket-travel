package com.pockettravel.app.browser

import android.net.http.SslCertificate
import android.net.http.SslError
import android.webkit.FakeWebResourceError
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebBackForwardList
import android.webkit.WebHistoryItem
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import com.pockettravel.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow

/** La schermata di errore del browser dell'app al posto di quella di Android, con gli eventi veri del WebViewClient. */
class InAppBrowserScreenTest : InAppBrowserTestBase() {
    @Test
    fun `senza rete dice che il dispositivo e' offline, tiene il nome della fonte e chiude il WebView`() {
        setOnline(false)
        failPage(mainFrame = true)

        compose.onNodeWithText(text(R.string.browser_offline)).assertIsDisplayed()
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
        compose.onNodeWithText(ANDROID_TITLE).assertDoesNotExist()
        compose.onNode(progressBar).assertDoesNotExist()
        assertNull(currentWebView())
        assertTrue(shadowOf(webView).wasDestroyCalled())
    }

    @Test
    fun `con la rete dice che la pagina non e' disponibile`() {
        setOnline(true)
        failPage(mainFrame = true)

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
    }

    @Test
    fun `un'immagine che non si carica non nasconde la pagina`() {
        setOnline(false)
        failPage(mainFrame = false, pageTitle = "Titolo del sito")

        compose.onNodeWithText(text(R.string.browser_offline)).assertDoesNotExist()
        compose.onNodeWithText("Titolo del sito").assertIsDisplayed()
        assertNotNull(currentWebView())
    }

    // Android rifiuta la connessione senza chiamare onReceivedError, e lascia la pagina vuota.
    @Test
    fun `con un certificato non valido la pagina si rifiuta e non e' disponibile`() {
        failCertificate(URL)

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
    }

    @Test
    fun `il certificato non valido di un'immagine non nasconde la pagina`() {
        failCertificate(IMAGE_URL)

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        assertNotNull(currentWebView())
    }

    @Test
    fun `gli eventi in ritardo del WebView chiuso non contano`() {
        setOnline(false)
        failPage(mainFrame = true, url = OTHER_URL)
        scenario.onActivity {
            shadowOf(webView).webViewClient.onPageStarted(webView, URL, null)
            openPage("Titolo del sito")
        }
        compose.onNodeWithText(text(R.string.browser_offline)).assertIsDisplayed()
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
        compose.onNode(progressBar).assertDoesNotExist()

        scenario.recreate()
        showBrowser()
        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `chiudendo l'avviso di Navigazione sicura resta la pagina di prima`() {
        setOnline(true)
        val unsafe = FakeWebResourceError(WebViewClient.ERROR_UNSAFE_RESOURCE)
        scenario.onActivity {
            openPage("Titolo del sito")
            shadowOf(webView).webViewClient.onReceivedError(webView, request(true), unsafe)
        }

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        assertNotNull(currentWebView())
    }

    @Test
    fun `un errore HTTP senza pagina non mostra la pagina di errore di Android`() {
        failHttp(ANDROID_ERROR_PAGE, empty = true)

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
        assertNull(currentWebView())
    }

    @Test
    fun `un errore HTTP con una pagina mostra quella del sito`() {
        failHttp("\"$URL?da=chrome-error:\"")

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText(ANDROID_TITLE).assertIsDisplayed()
        assertNotNull(currentWebView())
    }

    /** Il precaricamento fallisce; la schermata dell'app aspetta la fine della pagina, poi legge [href] (JSON). */
    private fun failPreload(href: String, headerName: String = "service-worker-navigation-preload") {
        val client = shadowOf(webView).webViewClient
        scenario.onActivity {
            client.onPageStarted(webView, URL, null)
            client.onReceivedError(webView, request(true, headers = mapOf(headerName to "true")), null)
        }
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.browser_offline)).assertDoesNotExist()
        scenario.onActivity {
            openPage("Titolo del sito")
            shadowOf(webView).lastEvaluatedJavascriptCallback.onReceiveValue(href)
        }
        compose.waitForIdle()
    }

    @Test
    fun `un precaricamento fallito con la copia in cache del service worker lascia la pagina del sito`() {
        setOnline(true)
        failPreload("\"$URL\"")

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText("Titolo del sito").assertIsDisplayed()
        assertNotNull(currentWebView())
    }

    @Test
    fun `un precaricamento fallito senza copia in cache mostra la schermata dell'app`() {
        setOnline(true)
        failPreload(ANDROID_ERROR_PAGE)

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
        assertNull(currentWebView())
    }

    @Test
    fun `un precaricamento fallito senza copia in cache e senza rete dice che il dispositivo e' offline`() {
        setOnline(false)
        failPreload(ANDROID_ERROR_PAGE)

        compose.onNodeWithText(text(R.string.browser_offline)).assertIsDisplayed()
        assertNull(currentWebView())
    }

    @Test
    fun `un precaricamento fallito si controlla anche se la pagina finisce prima di lasciare quella di prima`() {
        setOnline(true)
        val client = shadowOf(webView).webViewClient
        scenario.onActivity {
            openPage("Prima pagina", FIRST_URL)
            client.onPageStarted(webView, URL, null)
            client.onReceivedError(
                webView,
                request(true, headers = mapOf("Service-Worker-Navigation-Preload" to "true")),
                null,
            )
            // Sul WebView 133 la fine della pagina puo' arrivare mentre location.href e' ancora la pagina di prima.
            finishPage("Titolo del sito")
            val onFinish = shadowOf(webView).lastEvaluatedJavascriptCallback
            onFinish?.onReceiveValue("\"$FIRST_URL\"")
            client.doUpdateVisitedHistory(webView, URL, false)
            val onHistory = shadowOf(webView).lastEvaluatedJavascriptCallback
            assertNotSame(onFinish, onHistory)
            onHistory.onReceiveValue(ANDROID_ERROR_PAGE)
        }
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        assertNull(currentWebView())
    }

    @Test
    fun `la prima pagina che finisce prima di aprire la copia in cache del service worker non mostra la schermata`() {
        setOnline(true)
        val client = shadowOf(webView).webViewClient
        scenario.onActivity {
            client.onPageStarted(webView, URL, null)
            client.onReceivedError(
                webView,
                request(true, headers = mapOf("Service-Worker-Navigation-Preload" to "true")),
                null,
            )
            finishPage("")
        }
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()

        scenario.onActivity {
            openPage("Titolo del sito")
            shadowOf(webView).lastEvaluatedJavascriptCallback.onReceiveValue("\"$URL\"")
        }
        compose.waitForIdle()
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText("Titolo del sito").assertIsDisplayed()
    }

    @Test
    fun `un errore della pagina senza l'intestazione del precaricamento si mostra subito`() {
        setOnline(true)
        scenario.onActivity {
            val client = shadowOf(webView).webViewClient
            client.onPageStarted(webView, URL, null)
            client.onReceivedError(webView, request(true, headers = mapOf("Accept" to "text/html")), null)
        }
        compose.waitForIdle()

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    @Test
    fun `se la prima pagina finisce senza aprirsi non resta bianca`() {
        scenario.onActivity { finishPage("") }
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    @Test
    fun `un link che non apre niente lascia la pagina`() {
        scenario.onActivity {
            openPage("Titolo del sito")
            finishPage("Titolo del sito", OTHER_URL)
        }

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        assertNotNull(currentWebView())
    }

    @Test
    fun `un file scaricato da un link non copre la pagina`() {
        scenario.onActivity { openPage("Titolo del sito") }
        startDownload()

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        assertNotNull(currentWebView())
    }

    // Dopo destroy() la cronologia di Android non e' nulla: e' vuota, ma con l'indice 0.
    @Test
    fun `la risposta su un errore HTTP arrivata dopo la chiusura del WebView non chiude l'app`() {
        val client = shadowOf(webView).webViewClient
        scenario.onActivity {
            val closed = object : WebView(it) {
                override fun copyBackForwardList() = object : WebBackForwardList() {
                    override fun getCurrentItem(): WebHistoryItem? = null
                    override fun getCurrentIndex() = 0
                    override fun getItemAtIndex(index: Int): WebHistoryItem? = null
                    override fun getSize() = 0
                    override fun clone() = this
                }
                override fun evaluateJavascript(script: String, callback: ValueCallback<String>?) =
                    webView.evaluateJavascript(script, callback)
            }
            client.onReceivedHttpError(closed, request(true), null)
            client.doUpdateVisitedHistory(closed, URL, false)
            client.onPageFinished(closed, URL)
            shadowOf(webView).lastEvaluatedJavascriptCallback.onReceiveValue(ANDROID_ERROR_PAGE)
        }

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    // Un server che manda meno testo del previsto: in WebView 113 la pagina entra nella cronologia solo dopo la fine.
    @Test
    fun `se il server interrompe la pagina la schermata di errore compare subito`() {
        setOnline(true)
        scenario.onActivity {
            openPage("Titolo del sito")
            interrupt(OTHER_URL)
        }
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
        compose.onNode(progressBar).assertDoesNotExist()
        assertNull(currentWebView())

        // Gli eventi della pagina che si apre dopo la fine arrivano quando il WebView e' chiuso.
        scenario.onActivity {
            finishPage("Titolo del sito", OTHER_URL)
            shadowOf(webView).webViewClient.onPageStarted(webView, OTHER_URL, null)
            shadowOf(webView).webViewClient.doUpdateVisitedHistory(webView, OTHER_URL, false)
        }
        compose.onNodeWithText(SOURCE).assertIsDisplayed()
        compose.onNode(progressBar).assertDoesNotExist()
        retry()
        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)
    }

    // Lo stesso ordine di una ricarica che non riesce: il testo arrivato non resta, ma nemmeno la pagina di Android.
    @Test
    fun `se la rete cade mentre si carica una pagina aperta dice che il dispositivo e' offline`() {
        setOnline(false)
        scenario.onActivity {
            val client = shadowOf(webView).webViewClient
            client.onPageStarted(webView, URL, null)
            client.doUpdateVisitedHistory(webView, URL, false)
            client.onPageStarted(webView, URL, null)
            client.onReceivedError(webView, request(true), null)
        }

        compose.onNodeWithText(text(R.string.browser_offline)).assertIsDisplayed()
        assertNull(currentWebView())
    }

    @Test
    fun `un errore HTTP interrotto prima del testo non mostra la pagina di errore di Android`() {
        setOnline(true)
        scenario.onActivity {
            shadowOf(webView).webViewClient.onReceivedHttpError(webView, request(true), null)
            interrupt(URL)
            finishPage("")
        }

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        assertNull(currentWebView())
    }

    @Test
    fun `la fine di un'altra pagina non nasconde un certificato non valido`() {
        scenario.onActivity { openPage("Titolo del sito") }
        failCertificate(OTHER_URL, finishedBefore = URL)

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        retry()
        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `una pagina caricata in anticipo che non si apre lascia quella visibile`() {
        setOnline(false)
        scenario.onActivity {
            openPage("Titolo del sito")
            val client = shadowOf(webView).webViewClient
            client.onPageStarted(webView, OTHER_URL, null)
            client.onReceivedError(webView, request(true, OTHER_URL, PREFETCH), null)
            finishPage("Titolo del sito", OTHER_URL)
        }
        assertPageStays()

        // Se poi si apre davvero e non riesce, l'errore si vede.
        failPage(mainFrame = true, url = OTHER_URL)
        compose.onNodeWithText(text(R.string.browser_offline)).assertIsDisplayed()
    }

    @Test
    fun `il caricamento in anticipo si riconosce anche con l'intestazione in minuscolo`() {
        setOnline(false)
        scenario.onActivity {
            openPage("Titolo del sito")
            val client = shadowOf(webView).webViewClient
            client.onPageStarted(webView, OTHER_URL, null)
            client.onReceivedError(webView, request(true, OTHER_URL, mapOf("sec-purpose" to "prefetch")), null)
            finishPage("Titolo del sito", OTHER_URL)
        }
        assertPageStays()
    }

    @Test
    fun `una pagina caricata in anticipo che non si apre non nasconde il certificato non valido della pagina`() {
        scenario.onActivity {
            openPage("Titolo del sito")
            val client = shadowOf(webView).webViewClient
            val error = SslError(SslError.SSL_EXPIRED, Shadow.newInstanceOf(SslCertificate::class.java), OTHER_URL)
            client.onReceivedSslError(webView, Shadow.newInstanceOf(SslErrorHandler::class.java), error)
            client.onReceivedError(webView, request(true, OTHER_URL, PREFETCH), null)
            finishPage("Titolo del sito", OTHER_URL)
            finishPage("Titolo del sito", OTHER_URL)
        }
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    @Test
    fun `una risposta in ritardo su un errore HTTP non vale per la pagina dopo`() {
        scenario.onActivity {
            val client = shadowOf(webView).webViewClient
            client.onReceivedHttpError(webView, request(true), null)
            openPage("Titolo del sito")
            val late = shadowOf(webView).lastEvaluatedJavascriptCallback
            client.onReceivedHttpError(webView, request(true, OTHER_URL), null)
            late.onReceiveValue(ANDROID_ERROR_PAGE)
        }
        assertPageStays()
    }

    @Test
    fun `l'errore HTTP di una pagina caricata in anticipo non nasconde quello della pagina`() {
        scenario.onActivity {
            val client = shadowOf(webView).webViewClient
            client.onReceivedHttpError(webView, request(true), null)
            client.onReceivedHttpError(webView, request(true, OTHER_URL, PREFETCH), null)
            finishPage(ANDROID_TITLE)
            shadowOf(webView).lastEvaluatedJavascriptCallback.onReceiveValue(ANDROID_ERROR_PAGE)
        }
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    @Test
    fun `se la stessa pagina finisce due volte l'errore HTTP si controlla ogni volta`() {
        scenario.onActivity {
            shadowOf(webView).webViewClient.onReceivedHttpError(webView, request(true), null)
            openPage("Titolo del sito")
            val first = shadowOf(webView).lastEvaluatedJavascriptCallback
            first.onReceiveValue("\"$URL\"")
            finishPage(ANDROID_TITLE)
            val second = shadowOf(webView).lastEvaluatedJavascriptCallback
            assertNotSame(first, second)
            second.onReceiveValue(ANDROID_ERROR_PAGE)
        }
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    @Test
    fun `un'immagine rifiutata e poi toccata non copre la pagina se il caricamento si annulla`() {
        failCertificate(IMAGE_URL)
        scenario.onActivity {
            shadowOf(webView).webViewClient.shouldOverrideUrlLoading(webView, request(true, IMAGE_URL))
            finishPage("Titolo del sito", IMAGE_URL)
        }
        assertPageStays()

        failCertificate(OTHER_URL)
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    @Test
    fun `un altro indirizzo nella cronologia non nasconde un certificato non valido`() {
        scenario.onActivity { openPage("Titolo del sito") }
        failCertificate(OTHER_URL, openedBefore = "$URL#sezione")

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    private fun assertPageStays() {
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.browser_offline)).assertDoesNotExist()
        compose.onNodeWithText("Titolo del sito").assertIsDisplayed()
        compose.onNode(progressBar).assertDoesNotExist()
        assertNotNull(currentWebView())
    }

    @Test
    fun `un'immagine rifiutata che poi si apre come pagina resta visibile`() {
        failCertificate(IMAGE_URL)
        scenario.onActivity { openPage("Immagine", IMAGE_URL) }

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText("Immagine").assertIsDisplayed()
    }

    // Un WebView recente risponde con l'indirizzo della pagina di prima: per un errore di rete non si chiede.
    @Test
    fun `se un link non si apre la schermata di errore compare subito`() {
        setOnline(false)
        scenario.onActivity {
            openPage("Titolo del sito")
            val client = shadowOf(webView).webViewClient
            client.onPageStarted(webView, OTHER_URL, null)
            client.onReceivedError(webView, request(true, OTHER_URL), null)
        }

        compose.onNodeWithText(text(R.string.browser_offline)).assertIsDisplayed()
        assertNull(currentWebView())
        assertNull(shadowOf(webView).lastEvaluatedJavascriptCallback)
    }

    @Test
    fun `se un errore HTTP ha una pagina senza script resta quella del sito`() {
        failHttp("null")

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        compose.onNodeWithText(ANDROID_TITLE).assertIsDisplayed()
    }

    @Test
    fun `riconosce anche la pagina di errore di un WebView vecchio`() {
        failHttp("\"data:text/html,chromewebdata\"")

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
    }

    @Test
    fun `se una pagina aperta non si ricarica dice che il dispositivo e' offline`() {
        setOnline(false)
        scenario.onActivity {
            openPage("Titolo del sito")
            // Il sito cambia indirizzo senza caricare una pagina.
            shadowOf(webView).webViewClient.doUpdateVisitedHistory(webView, OTHER_URL, false)
        }
        failPage(mainFrame = true, url = OTHER_URL)

        compose.onNodeWithText(text(R.string.browser_offline)).assertIsDisplayed()
    }

    @Test
    fun `la fine di un'altra pagina non nasconde un errore HTTP`() {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(URL)
            val client = shadowOf(webView).webViewClient
            client.doUpdateVisitedHistory(webView, URL, false)
            client.onReceivedHttpError(webView, request(true, OTHER_URL), null)
            finishPage("Titolo del sito")
            assertNull(shadowOf(webView).lastEvaluatedJavascriptCallback)
            finishPage(ANDROID_TITLE, OTHER_URL)
            shadowOf(webView).lastEvaluatedJavascriptCallback.onReceiveValue(ANDROID_ERROR_PAGE)
        }
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()

        retry()
        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `un errore HTTP di un'immagine non si controlla`() {
        scenario.onActivity {
            shadowOf(webView).webViewClient.onReceivedHttpError(webView, request(false), null)
            openPage("Titolo del sito")
            assertNull(shadowOf(webView).lastEvaluatedJavascriptCallback)
        }
    }

    @Test
    fun `un indirizzo non sicuro non si apre`() {
        setBrowser("javascript:alert(1)")

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        assertNull(currentWebView())
    }
}
