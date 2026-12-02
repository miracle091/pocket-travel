package com.pockettravel.app.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.http.SslError
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebBackForwardList
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import com.pockettravel.app.R
import com.pockettravel.core.ui.AppIcons
import com.pockettravel.core.ui.EmptyState
import com.pockettravel.core.ui.isSafeWebUrl
import com.pockettravel.feature.map.AndroidConnectivityChecker
import com.pockettravel.core.ui.R as UiR

private enum class PageError { OFFLINE, UNAVAILABLE }

/**
 * Lo stato di un WebView. Dopo un errore non cambia più: quel WebView si chiude, e i suoi eventi in ritardo non contano.
 * Lo stesso dopo [close], quando Indietro apre la pagina di prima in un altro WebView.
 * [sourceTitle] è il titolo finché il sito non ne dà uno.
 */
private class BrowserPage(
    private val sourceTitle: String,
    private val onUrl: (String) -> Unit,
    private val onFailed: (pages: List<String>) -> Unit,
    private val onTapped: () -> Unit,
) {
    var title by mutableStateOf(sourceTitle)
        private set
    var isLoading by mutableStateOf(true)
        private set
    var error by mutableStateOf<PageError?>(null)
        private set
    var opened = false
        private set
    private var closed = false

    fun close() {
        closed = true
    }

    fun onStarted() {
        if (error == null) isLoading = true
    }

    fun onOpened(url: String) {
        if (error == null && !closed) {
            opened = true
            onUrl(url)
        }
    }

    fun onLinkTapped() {
        if (error == null && !closed) onTapped()
    }

    fun onFinished(pageTitle: String?) {
        isLoading = false
        if (error == null && opened && !pageTitle.isNullOrBlank()) title = pageTitle
    }

    /** [url] è la pagina da riaprire con Riprova, [pages] le pagine del WebView, dove torna Indietro. */
    fun onError(newError: PageError, url: String? = null, pages: List<String> = emptyList()) {
        if (error == null && !closed) {
            url?.let(onUrl)
            onFailed(pages)
            error = newError
            title = sourceTitle
            isLoading = false
        }
    }
}

// Sostituisce le Chrome Custom Tabs per le fonti ufficiali del registro (Farnesina, OMS, Agenzia
// delle Dogane) e per la sorgente Wikivoyage di ogni sezione guida, cosi' questi link restano
// dentro l'app. Il tasto Indietro di sistema torna alla pagina precedente dentro il sito, se
// possibile, prima di uscire dalla schermata.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InAppBrowserScreen(url: String, title: String, onBack: () -> Unit) {
    // Sopravvive alla ricreazione del WebView per rotazione/cambio config: si riparte dalla pagina
    // corrente invece che da quella iniziale.
    var currentUrl by rememberSaveable { mutableStateOf(url) }
    // Le pagine dei WebView chiusi dopo un errore, dalla piu' vecchia.
    var earlier by remember { mutableStateOf(emptyList<String>()) }
    // Le pagine riaperte con Indietro dopo un errore, ognuna con quella che non si apriva. Se una rimanda da sola alla
    // sua, non torna in earlier: Indietro la riaprirebbe senza fine.
    var reopened by remember { mutableStateOf(emptySet<Pair<String, String>>()) }
    // Ogni tentativo ha il suo WebView: dopo un errore non resta una pagina attiva sotto la schermata.
    var attempt by remember { mutableIntStateOf(0) }
    val page = remember(attempt) {
        BrowserPage(
            sourceTitle = title,
            // Un sito puo' usare un indirizzo che l'app poi non riapre, con un modulo o senza caricare una pagina.
            onUrl = { if (isSafeWebUrl(it)) currentUrl = it },
            onFailed = { pages ->
                val before = pages.dropLastWhile { it == currentUrl || it to currentUrl in reopened }
                earlier = (earlier + before).dropLastWhile { it == currentUrl }
            },
            // Se poi non si apre una pagina, e' per il link toccato: la pagina riaperta non rimanda da sola.
            onTapped = { reopened = emptySet() },
        )
    }
    var webView by remember { mutableStateOf<WebView?>(null) }

    BackHandler {
        val view = webView
        when {
            page.error == null && view?.canGoBack() == true -> view.goBack()
            earlier.isNotEmpty() -> {
                reopened = if (page.error == null) emptySet() else reopened + (earlier.last() to currentUrl)
                page.close()
                currentUrl = earlier.last()
                earlier = earlier.dropLast(1)
                attempt++
            }
            else -> onBack()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(page.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = AppIcons.Back, contentDescription = stringResource(UiR.string.back))
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
            if (page.isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            page.error?.let { PageErrorState(it, onRetry = { attempt++ }) } ?: key(attempt) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().weight(1f),
                    factory = { context ->
                        browserWebView(context, page).also {
                            webView = it
                            if (isSafeWebUrl(currentUrl)) it.loadUrl(currentUrl) else page.onError(PageError.UNAVAILABLE)
                        }
                    },
                    // Libera il WebView (renderer, JS, memoria) quando la schermata esce dalla composizione.
                    onRelease = {
                        if (webView === it) webView = null
                        it.destroy()
                    },
                )
            }
        }
    }
}

// JavaScript serve ai siti delle fonti; nessuna addJavascriptInterface, quindi le pagine non
// raggiungono codice dell'app.
@SuppressLint("SetJavaScriptEnabled")
private fun browserWebView(context: Context, page: BrowserPage) =
    WebView(context).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // Le pagine non devono leggere file locali ne' content provider dell'app.
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webViewClient = BrowserClient(page)
        // L'app non salva file: se al posto della pagina c'e' un download, la pagina non si apre.
        setDownloadListener { _, _, _, _, _ -> if (!page.opened) page.onError(PageError.UNAVAILABLE) }
    }

private class BrowserClient(private val page: BrowserPage) : WebViewClient() {
    private var refusedUrl: String? = null
    private var httpErrorUrl: String? = null
    private var preloadErrorUrl: String? = null

    // Blocca ogni schema diverso da http/https (intent:, market:, content:, file:,
    // javascript:...), anche nei reindirizzamenti: l'indirizzo iniziale viene da
    // database scaricati e dai siti, non e' fidato.
    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        // Un nuovo caricamento: se il certificato non e' ancora valido, onReceivedSslError arriva di nuovo.
        if (request.isForMainFrame && url == refusedUrl) refusedUrl = null
        val safe = isSafeWebUrl(url)
        if (safe && request.isForMainFrame && request.hasGesture()) page.onLinkTapped()
        return !safe
    }

    override fun onPageStarted(view: WebView, startedUrl: String, favicon: Bitmap?) = page.onStarted()

    // Arriva quando un indirizzo entra nella cronologia, anche per la pagina di errore di Android o senza caricare una
    // pagina; non per un caricamento annullato o un link bloccato (mailto:).
    override fun doUpdateVisitedHistory(view: WebView, openedUrl: String, isReload: Boolean) {
        // Di solito una pagina rifiutata non arriva qui: l'indirizzo era di un'altra risorsa, per esempio un'immagine.
        if (openedUrl == refusedUrl) refusedUrl = null
        page.onOpened(openedUrl)
        // Con la copia in cache del service worker l'indirizzo e' quello del sito; senza, e' la pagina di errore.
        // Si legge qui e non alla fine della pagina, che sul WebView 133 puo' arrivare prima, con la pagina di prima.
        if (openedUrl == preloadErrorUrl) {
            view.evaluateJavascript("location.href") { href ->
                if (openedUrl == preloadErrorUrl && ERROR_PAGES.any(href::startsWith)) {
                    page.onError(pageErrorFor(view.context), openedUrl, view.pages())
                }
            }
        }
    }

    // Solo la pagina intera: un'immagine che non si carica non la nasconde. Vale anche se la connessione cade a meta':
    // fino a qui gli eventi non bastano sempre a distinguere una pagina interrotta da una ricarica non riuscita, che
    // lascia la pagina di errore di Android.
    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError?) {
        // ERROR_UNSAFE_RESOURCE arriva quando si chiude l'avviso di Navigazione sicura, dopo il ritorno alla pagina
        // di prima.
        if (request.isForPage() && error?.errorCode != ERROR_UNSAFE_RESOURCE) {
            // Se il precaricamento di un service worker fallisce, il sito puo' servire lo stesso una copia in cache: lo
            // dice location.href quando la pagina entra nella cronologia, e la schermata dell'app non deve coprirla.
            if (request.isPreload()) {
                preloadErrorUrl = request.url.toString()
                return
            }
            page.onError(pageErrorFor(view.context), request.url.toString(), view.pages())
        }
    }

    // Un errore HTTP (404, 500) mostra la pagina del sito; se e' vuota, Android ne mostra una sua e chiama
    // onReceivedError solo se la risposta si interrompe.
    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse?) {
        if (request.isForPage()) httpErrorUrl = request.url.toString()
    }

    // Un certificato non valido si rifiuta sempre. Per la pagina intera Android non chiama onReceivedError e lascia la
    // pagina di prima, o vuota se e' la prima: lo si vede in onPageFinished, con lo stesso indirizzo.
    override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
        handler.cancel()
        refusedUrl = error.url
    }

    override fun onPageFinished(view: WebView, loadedUrl: String) {
        when (loadedUrl) {
            refusedUrl -> page.onError(PageError.UNAVAILABLE, loadedUrl, view.pages())
            // Puo' finire prima un'altra pagina, quella di prima del link: si controlla solo quella dell'errore.
            // La stessa puo' finire due volte, se si ricarica: si controlla ogni volta.
            httpErrorUrl -> view.evaluateJavascript("location.href") { href ->
                // Se intanto un'altra pagina ha dato un errore HTTP, la risposta puo' essere la sua.
                if (loadedUrl == httpErrorUrl && ERROR_PAGES.any(href::startsWith)) {
                    page.onError(PageError.UNAVAILABLE, loadedUrl, view.pages())
                }
            }
            // Lo controlla doUpdateVisitedHistory: qui la copia in cache del service worker puo' non essere ancora aperta.
            // Limite: se il service worker poi non apre niente (risposta 204), la prima pagina resta bianca.
            preloadErrorUrl -> Unit
            // Finito senza aprire niente, per esempio con un 204: resterebbe una pagina bianca.
            else -> if (!page.opened) page.onError(PageError.UNAVAILABLE)
        }
        page.onFinished(view.title)
    }

    // Senza, Android chiude anche l'app quando chiude il processo della pagina, per esempio per poca memoria.
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
        page.onError(PageError.UNAVAILABLE, pages = view.pages())
        return true
    }

    // Un WebView recente puo' caricare in anticipo la pagina di un link (Sec-Purpose: prefetch). isForMainFrame e' vero
    // anche li', ma la pagina visibile e' un'altra.
    private fun WebResourceRequest.isForPage() =
        isForMainFrame && requestHeaders.orEmpty().keys.none { it.equals("Sec-Purpose", ignoreCase = true) }

    private fun WebResourceRequest.isPreload() =
        requestHeaders.orEmpty().keys.any { it.equals("Service-Worker-Navigation-Preload", ignoreCase = true) }

    // Un evento puo' arrivare quando il WebView e' gia' chiuso: la cronologia e' vuota, ma con l'indice 0.
    private fun WebView.pages(): List<String> {
        val list: WebBackForwardList? = copyBackForwardList()
        return list?.run { (0..currentIndex).mapNotNull { getItemAtIndex(it)?.url }.filter(::isSafeWebUrl) }.orEmpty()
    }
}

// L'indirizzo che la pagina di errore di Android vede come proprio, in JSON: in WebView 113 e in quelli vecchi.
private val ERROR_PAGES = listOf("\"chrome-error:", "\"data:text/html,chromewebdata")

private fun pageErrorFor(context: Context): PageError {
    val online = AndroidConnectivityChecker(context.getSystemService(ConnectivityManager::class.java)).isOnline()
    return if (online) PageError.UNAVAILABLE else PageError.OFFLINE
}

@Composable
private fun PageErrorState(error: PageError, onRetry: () -> Unit) {
    val offline = error == PageError.OFFLINE
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        EmptyState(
            icon = if (offline) AppIcons.OfflineWifi else AppIcons.Error,
            title = stringResource(if (offline) R.string.updates_offline_title else R.string.browser_unavailable_title),
            subtitle = stringResource(if (offline) R.string.browser_offline else R.string.browser_unavailable),
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .semantics { liveRegion = LiveRegionMode.Polite },
            action = { FilledTonalButton(onClick = onRetry) { Text(stringResource(R.string.regions_retry)) } },
        )
    }
}
