package com.pockettravel.app.browser

import android.app.Application
import android.content.ComponentName
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.view.View
import android.view.ViewGroup
import android.webkit.FakeWebResourceError
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.pockettravel.app.R
import com.pockettravel.core.ui.PocketTravelTheme
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowNetworkCapabilities

/** Una pagina che un WebView recente carica in anticipo: isForMainFrame e' vero anche se la pagina visibile e' un'altra. */
internal val PREFETCH = mapOf("Sec-Purpose" to "prefetch")

internal const val URL = "https://example.org/pagina"
internal const val FIRST_URL = "https://example.org/prima"
internal const val OTHER_URL = "https://example.net/altra"
internal const val THIRD_URL = "https://example.net/terza"
internal const val IMAGE_URL = "https://example.org/immagine.png"
internal const val SOURCE = "Open-Meteo"
internal const val ANDROID_TITLE = "Pagina web non disponibile"
internal const val ANDROID_ERROR_PAGE = "\"chrome-error://chromewebdata/\""

/** Il browser dell'app con gli eventi veri del WebViewClient, per i test degli errori e di Indietro. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
abstract class InAppBrowserTestBase {
    @get:Rule
    val compose = createEmptyComposeRule()

    protected val application: Application = ApplicationProvider.getApplicationContext()
    protected lateinit var scenario: ActivityScenario<ComponentActivity>
    protected lateinit var webView: WebView
    protected var exits = 0

    @Before
    fun setUp() {
        shadowOf(application.packageManager).addActivityIfNotPresent(ComponentName(application, ComponentActivity::class.java))
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        showBrowser()
    }

    protected fun showBrowser() {
        setBrowser(URL)
        useCurrentWebView()
    }

    protected fun setBrowser(url: String) {
        scenario.onActivity { activity ->
            activity.setContent {
                PocketTravelTheme(darkTheme = false, dynamicColor = false) {
                    key(url) { InAppBrowserScreen(url, SOURCE, onBack = { exits++ }) }
                }
            }
        }
    }

    protected fun currentWebView(): WebView? {
        compose.waitForIdle()
        var view: WebView? = null
        scenario.onActivity { view = findWebView(it.window.decorView) }
        return view
    }

    /** Dopo Riprova o Indietro il WebView e' un altro. */
    protected fun useCurrentWebView() {
        webView = checkNotNull(currentWebView())
    }

    protected fun retry() {
        compose.onNodeWithText(text(R.string.regions_retry)).performClick()
        useCurrentWebView()
    }

    protected fun goBack() {
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @After
    fun tearDown() = scenario.close()

    protected fun redirectTo(fail: () -> Unit) {
        scenario.onActivity {
            shadowOf(webView).pushEntryToHistory(URL)
            openPage("Titolo del sito")
        }
        fail()
    }

    /** [href] è il risultato di location.href, in JSON; [empty] segue l'ordine degli eventi di WebView 113 senza una pagina. */
    protected fun failHttp(href: String, empty: Boolean = false) {
        setOnline(true)
        scenario.onActivity {
            shadowOf(webView).webViewClient.onReceivedHttpError(webView, request(true), null)
            shadowOf(webView).webViewClient.onPageStarted(webView, URL, null)
            if (empty) {
                finishPage(ANDROID_TITLE)
                shadowOf(webView).webViewClient.doUpdateVisitedHistory(webView, URL, false)
            } else {
                openPage(ANDROID_TITLE)
            }
            shadowOf(webView).lastEvaluatedJavascriptCallback.onReceiveValue(href)
        }
        compose.waitForIdle()
    }

    /** Il server chiude la connessione prima di aver mandato tutta la pagina. */
    protected fun interrupt(url: String) {
        val client = shadowOf(webView).webViewClient
        client.onPageStarted(webView, url, null)
        val error = FakeWebResourceError(WebViewClient.ERROR_UNKNOWN, "net::ERR_CONTENT_LENGTH_MISMATCH")
        client.onReceivedError(webView, request(true, url), error)
    }

    protected fun startDownload() {
        scenario.onActivity {
            shadowOf(webView).downloadListener?.onDownloadStart(OTHER_URL, "", "", "application/pdf", 1L)
        }
        compose.waitForIdle()
    }

    protected fun failCertificate(url: String, finishedBefore: String? = null, openedBefore: String? = null) {
        setOnline(true)
        val handler = Shadow.newInstanceOf(SslErrorHandler::class.java)
        scenario.onActivity {
            val error = SslError(SslError.SSL_EXPIRED, Shadow.newInstanceOf(SslCertificate::class.java), url)
            shadowOf(webView).webViewClient.onReceivedSslError(webView, handler, error)
            finishedBefore?.let { finishPage("Titolo del sito", it) }
            openedBefore?.let { shadowOf(webView).webViewClient.doUpdateVisitedHistory(webView, it, false) }
            if (url == IMAGE_URL) openPage("Titolo del sito") else finishPage("", url)
        }
        compose.waitForIdle()
        assertTrue(shadowOf(handler).wasCancelCalled())
    }

    protected fun failPage(mainFrame: Boolean, pageTitle: String = ANDROID_TITLE, url: String = URL) {
        scenario.onActivity {
            if (mainFrame) shadowOf(webView).webViewClient.onPageStarted(webView, url, null)
            shadowOf(webView).webViewClient.onReceivedError(webView, request(mainFrame, url), null)
            if (mainFrame) finishPage(pageTitle, url)
            openPage(pageTitle, url)
        }
        compose.waitForIdle()
    }

    /** La pagina entra nella cronologia e finisce di caricarsi; anche quella di errore di Android. */
    protected fun openPage(pageTitle: String, url: String = URL) {
        shadowOf(webView).webViewClient.doUpdateVisitedHistory(webView, url, false)
        finishPage(pageTitle, url)
    }

    protected fun finishPage(pageTitle: String, url: String = URL) {
        // Robolectric non permette di impostare il titolo della pagina.
        val titled = object : WebView(webView.context) {
            override fun getTitle() = pageTitle
            override fun copyBackForwardList() = webView.copyBackForwardList()
            override fun evaluateJavascript(script: String, callback: ValueCallback<String>?) =
                webView.evaluateJavascript(script, callback)
        }
        shadowOf(webView).webViewClient.onPageFinished(titled, url)
    }

    protected fun setOnline(online: Boolean) {
        val connectivity = application.getSystemService(ConnectivityManager::class.java)
        val capabilities = ShadowNetworkCapabilities.newInstance()
        if (online) {
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities)
    }

    protected val progressBar = hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate)

    protected fun text(id: Int) = application.getString(id)
}

internal fun findWebView(view: View): WebView? = when (view) {
    is WebView -> view
    is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findWebView(view.getChildAt(it)) }
    else -> null
}

internal fun request(
    mainFrame: Boolean,
    url: String = URL,
    headers: Map<String, String> = emptyMap(),
    gesture: Boolean = false,
) = object : WebResourceRequest {
    override fun getUrl(): Uri = Uri.parse(url)
    override fun isForMainFrame() = mainFrame
    override fun isRedirect() = false
    override fun hasGesture() = gesture
    override fun getMethod() = "GET"
    override fun getRequestHeaders() = headers
}
