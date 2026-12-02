package com.pockettravel.app.browser

import android.webkit.ValueCallback
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import com.pockettravel.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Le pagine che aprono Indietro, Riprova e la rotazione, anche dopo un errore. */
class InAppBrowserBackTest : InAppBrowserTestBase() {
    @Test
    fun `Riprova apre la pagina in un altro WebView`() {
        setOnline(false)
        failPage(mainFrame = true, url = "$URL#sezione")
        val old = webView
        retry()

        assertNotSame(old, webView)
        assertEquals("$URL#sezione", shadowOf(webView).lastLoadedUrl)
        compose.onNode(progressBar).assertExists()
        scenario.onActivity { openPage("Titolo del sito") }
        compose.onNodeWithText(text(R.string.browser_offline)).assertDoesNotExist()
        compose.onNodeWithText("Titolo del sito").assertIsDisplayed()
        compose.onNode(progressBar).assertDoesNotExist()
    }

    @Test
    fun `dopo un link con il certificato non valido Riprova lo riapre e Indietro torna alle pagine di prima`() {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(FIRST_URL)
            shadowOf(webView).pushEntryToHistory(URL)
            openPage("Titolo del sito")
        }
        failCertificate(OTHER_URL)
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        retry()
        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)
        failCertificate(OTHER_URL)

        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
        goBack()
        useCurrentWebView()
        assertEquals(FIRST_URL, shadowOf(webView).lastLoadedUrl)
        assertEquals(0, exits)
        goBack()
        assertEquals(1, exits)
    }

    // Dopo un errore di rete la pagina di errore di Android entra nella cronologia, con l'indirizzo che non si apre.
    @Test
    fun `dopo un link senza rete Indietro salta la pagina che non si apre`() {
        setOnline(false)
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(URL)
            openPage("Titolo del sito")
            shadowOf(webView).pushEntryToHistory(OTHER_URL)
        }
        failPage(mainFrame = true, url = OTHER_URL)
        goBack()
        useCurrentWebView()

        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `Indietro senza errore torna indietro nel sito`() {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(FIRST_URL)
            shadowOf(webView).pushEntryToHistory(URL)
            openPage("Titolo del sito")
        }
        goBack()

        assertEquals(1, shadowOf(webView).goBackInvocations)
        assertEquals(0, exits)
        compose.onNode(progressBar).assertDoesNotExist()
    }

    @Test
    fun `se Riprova scarica un file la pagina non e' disponibile`() {
        setOnline(false)
        failPage(mainFrame = true)
        retry()
        startDownload()

        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()
        compose.onNode(progressBar).assertDoesNotExist()
    }

    @Test
    fun `dopo un link bloccato la rotazione riapre la pagina`() {
        scenario.onActivity {
            openPage("Titolo del sito")
            shadowOf(webView).webViewClient.onPageFinished(webView, "mailto:info@example.org")
        }
        compose.waitForIdle()
        scenario.recreate()
        showBrowser()

        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertDoesNotExist()
    }

    @Test
    fun `se Android chiude il processo della pagina l'app resta aperta e Riprova la riapre`() {
        val old = webView
        scenario.onActivity {
            openPage("Titolo del sito")
            assertTrue(shadowOf(old).webViewClient.onRenderProcessGone(old, null))
        }
        compose.onNodeWithText(text(R.string.browser_unavailable_title)).assertIsDisplayed()

        retry()
        assertNotSame(old, webView)
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `Riprova e la rotazione non usano l'indirizzo di un modulo che l'app non riapre`() {
        setOnline(true)
        scenario.onActivity { openPage("Titolo del sito") }
        failPage(mainFrame = true, url = "$OTHER_URL?a=<b>")
        retry()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)

        scenario.recreate()
        showBrowser()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `se la pagina di prima si era aperta Indietro non la salta`() {
        redirectTo { failCertificate(OTHER_URL) }
        retry()
        scenario.onActivity { openPage("Altro titolo", OTHER_URL) }
        goBack()
        useCurrentWebView()

        redirectTo { failCertificate(OTHER_URL) }
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
        assertEquals(0, exits)
    }

    @Test
    fun `dopo una pagina aperta Indietro non salta piu' quella di prima`() {
        scenario.onActivity { shadowOf(webView).pushEntryToHistory(FIRST_URL) }
        redirectTo { failCertificate(OTHER_URL) }
        goBack()
        useCurrentWebView()
        redirectTo { failCertificate(THIRD_URL) }
        retry()
        scenario.onActivity { openPage("Altro titolo", THIRD_URL) }
        goBack()
        useCurrentWebView()

        redirectTo { failCertificate(OTHER_URL) }
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `Indietro esce anche con due rimandi di seguito`() {
        fun redirectTwice(vararg pages: String) {
            scenario.onActivity {
                pages.forEach { shadowOf(webView).pushEntryToHistory(it) }
                openPage("Titolo del sito", pages.last())
            }
            failCertificate(OTHER_URL)
        }
        redirectTwice(FIRST_URL, URL)
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
        redirectTwice(URL)
        goBack()
        useCurrentWebView()
        assertEquals(FIRST_URL, shadowOf(webView).lastLoadedUrl)
        redirectTwice(FIRST_URL, URL)
        goBack()
        assertEquals(1, exits)
    }

    @Test
    fun `dopo la chiusura del processo Indietro torna alla pagina di prima`() {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(FIRST_URL)
            shadowOf(webView).pushEntryToHistory(URL)
            openPage("Titolo del sito")
            shadowOf(webView).webViewClient.onRenderProcessGone(webView, null)
        }
        goBack()
        useCurrentWebView()

        assertEquals(FIRST_URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `Riprova e Indietro saltano gli indirizzi che l'app non apre`() {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(FIRST_URL)
            shadowOf(webView).pushEntryToHistory("about:blank")
            shadowOf(webView).pushEntryToHistory(OTHER_URL)
            openPage("Titolo del sito", OTHER_URL)
            openPage("Titolo del sito", "$OTHER_URL?a=<b>")
            shadowOf(webView).webViewClient.onRenderProcessGone(webView, null)
        }
        retry()
        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)
        goBack()
        useCurrentWebView()
        assertEquals(FIRST_URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `la rotazione riapre la pagina corrente e non la prima`() {
        scenario.onActivity { openPage("Titolo del sito", OTHER_URL) }
        compose.waitForIdle()
        scenario.recreate()
        showBrowser()

        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)
    }

    // Il WebView nuovo nasce prima che quello vecchio si chiuda.
    @Test
    fun `se Indietro cambia WebView il tocco dopo usa la cronologia di quello nuovo`() {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(URL)
            openPage("Titolo del sito")
        }
        failCertificate(OTHER_URL)
        retry()
        scenario.onActivity { openPage("Altro titolo", OTHER_URL) }
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)

        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(URL)
            shadowOf(webView).pushEntryToHistory(FIRST_URL)
            openPage("Titolo del sito", FIRST_URL)
        }
        goBack()
        assertEquals(1, shadowOf(webView).goBackInvocations)
        assertEquals(0, exits)
    }

    @Test
    fun `se la prima pagina rimanda sempre a una che non si apre Indietro esce`() {
        redirectTo { failPage(mainFrame = true, url = OTHER_URL) }
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)

        redirectTo { failPage(mainFrame = true, url = OTHER_URL) }
        goBack()
        assertEquals(1, exits)
    }

    // Cosi' nella cronologia di WebView 113 dopo location.href: c'e' anche la pagina che non si apre.
    @Test
    fun `Indietro esce anche se la pagina che non si apre e' nella cronologia`() {
        val fail = {
            scenario.onActivity { shadowOf(webView).pushEntryToHistory(OTHER_URL) }
            failPage(mainFrame = true, url = OTHER_URL)
        }
        redirectTo(fail)
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)

        redirectTo(fail)
        goBack()
        assertEquals(1, exits)
    }

    @Test
    fun `se il rimando ha un certificato non valido Indietro esce`() {
        redirectTo { failCertificate(OTHER_URL) }
        goBack()
        useCurrentWebView()

        redirectTo { failCertificate(OTHER_URL) }
        goBack()
        assertEquals(1, exits)
    }

    /** Apre la pagina, carica [link] e poi non si apre [OTHER_URL], dove porta il link. */
    private fun followLink(link: String, mainFrame: Boolean = true, gesture: Boolean = true) {
        redirectTo {
            scenario.onActivity {
                shadowOf(webView).webViewClient.shouldOverrideUrlLoading(webView, request(mainFrame, link, gesture = gesture))
            }
            failPage(mainFrame = true, url = OTHER_URL)
        }
    }

    @Test
    fun `se si tocca di nuovo un link che non si apre Indietro torna ancora alla pagina`() {
        repeat(3) {
            followLink(OTHER_URL)
            goBack()
            useCurrentWebView()
            assertEquals(URL, shadowOf(webView).lastLoadedUrl)
            assertEquals(0, exits)
        }
    }

    @Test
    fun `se si tocca un link che rimanda a una pagina gia' non aperta Indietro torna alla pagina`() {
        followLink(OTHER_URL)
        goBack()
        useCurrentWebView()

        followLink(THIRD_URL)
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
        assertEquals(0, exits)
    }

    @Test
    fun `senza toccare un link della pagina Indietro esce ancora`() {
        val notTapped = listOf(
            { followLink(OTHER_URL, gesture = false) },
            { followLink(THIRD_URL, mainFrame = false) },
            { followLink("mailto:info@example.org") },
        )
        notTapped.forEachIndexed { index, follow ->
            if (index > 0) {
                setBrowser("$URL?$index")
                useCurrentWebView()
            }
            redirectTo { failPage(mainFrame = true, url = OTHER_URL) }
            goBack()
            useCurrentWebView()
            follow()
            goBack()
            assertEquals(index + 1, exits)
        }
    }

    // FIRST_URL rimanda da sola a URL, che rimanda da sola a OTHER_URL.
    @Test
    fun `un tocco arrivato dopo l'errore non fa riaprire le pagine che rimandano`() {
        fun open(vararg pages: String) {
            scenario.onActivity { pages.forEach { shadowOf(webView).pushEntryToHistory(it) } }
            redirectTo { failPage(mainFrame = true, url = OTHER_URL) }
        }
        open(FIRST_URL)
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)

        val old = webView
        open()
        scenario.onActivity {
            shadowOf(old).webViewClient.shouldOverrideUrlLoading(old, request(true, THIRD_URL, gesture = true))
        }
        goBack()
        useCurrentWebView()
        assertEquals(FIRST_URL, shadowOf(webView).lastLoadedUrl)

        open(FIRST_URL)
        goBack()
        assertEquals(1, exits)
    }

    // La risposta di location.href puo' arrivare dopo che Indietro ha chiuso il WebView.
    @Test
    fun `un controllo arrivato dopo Indietro non cambia la pagina riaperta`() {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(URL)
            openPage("Titolo del sito")
            shadowOf(webView).pushEntryToHistory(OTHER_URL)
            openPage("Altro titolo", OTHER_URL)
        }
        failCertificate(THIRD_URL)
        goBack()
        useCurrentWebView()
        assertEquals(OTHER_URL, shadowOf(webView).lastLoadedUrl)

        lateinit var late: ValueCallback<String>
        scenario.onActivity {
            val client = shadowOf(webView).webViewClient
            client.onPageStarted(webView, OTHER_URL, null)
            client.onReceivedError(
                webView,
                request(true, OTHER_URL, mapOf("Service-Worker-Navigation-Preload" to "true")),
                null,
            )
            client.doUpdateVisitedHistory(webView, OTHER_URL, false)
            late = checkNotNull(shadowOf(webView).lastEvaluatedJavascriptCallback)
        }
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)

        scenario.onActivity { late.onReceiveValue(ANDROID_ERROR_PAGE) }
        compose.waitForIdle()
        scenario.recreate()
        showBrowser()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
    }

    @Test
    fun `se dopo Indietro non si apre un'altra pagina Indietro torna ancora a quella di prima`() {
        redirectTo { failCertificate(OTHER_URL) }
        goBack()
        useCurrentWebView()

        redirectTo { failCertificate(FIRST_URL) }
        goBack()
        useCurrentWebView()
        assertEquals(URL, shadowOf(webView).lastLoadedUrl)
        assertEquals(0, exits)
    }
}
