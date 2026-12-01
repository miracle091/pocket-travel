package com.pockettravel.core.sync

import com.pockettravel.core.data.IoDispatcher
import com.pockettravel.core.data.executeCancellable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.KeyFactory
import java.security.Signature
import java.security.SignatureException
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/** Firma mancante o non valida: il file scaricato non e' quello pubblicato dal sito, va trattato come un fetch fallito. */
open class ManifestSignatureException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Firma valida, ma il file e' piu' vecchio dell'ultimo accettato ([checkPublishedAt]). */
class OlderPublishedFileException(message: String) : ManifestSignatureException(message)

/**
 * Verifica ECDSA P-256 / SHA-256 della firma DER ([signature]) di [content] con la chiave pubblica
 * [publicKeyBase64] (X.509 SubjectPublicKeyInfo in base64). Lancia [ManifestSignatureException] se la firma
 * non corrisponde, e' malformata o la chiave non e' leggibile: mai un esito "nessun dato".
 */
internal fun verifyManifestSignature(publicKeyBase64: String, content: ByteArray, signature: ByteArray) {
    val valid = try {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64.trim())))
        Signature.getInstance("SHA256withECDSA").run {
            initVerify(key)
            update(content)
            verify(signature)
        }
    } catch (error: SignatureException) {
        false
    } catch (error: java.security.GeneralSecurityException) {
        throw ManifestSignatureException("Chiave pubblica del catalogo non valida", error)
    } catch (error: IllegalArgumentException) {
        throw ManifestSignatureException("Chiave pubblica del catalogo non valida", error)
    }
    if (!valid) throw ManifestSignatureException("Firma non valida")
}

/**
 * Controlla la firma di manifest.json, transit.json, address-grid.json, app-status.json e online-models.json prima che vengano
 * interpretati: accanto a ogni file il sito pubblica `<stesso url>.sig`, scaricata con lo stesso OkHttpClient e
 * ammessa solo sugli host di [SyncConfig.ALLOWED_MANIFEST_HOSTS]. Con un catalogo di debug
 * (BuildConfig.MANIFEST_URL_OVERRIDE, solo debug) non si verifica nulla, cosi' un server locale continua a funzionare.
 * Dopo la firma controlla anche `publishedAt` (vedi [checkPublishedAt]): niente ritorno a file piu' vecchi.
 */
@Singleton
class ManifestSignatureVerifier @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val publishedAtStore: PublishedAtStore,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    /**
     * Scarica `<url>.sig` e verifica [content]; IOException se il sito non risponde, [ManifestSignatureException] se la
     * firma non va. Restituisce la firma verificata, null con un catalogo di debug (nessuna verifica).
     */
    suspend fun verify(url: String, content: ByteArray): ByteArray? {
        if (!enabled()) return null
        val signature = fetchSignature(url)
        verifyManifestSignature(publicKeyFor(url), content, signature)
        checkPublishedAt(publishedAtStore, fileKind(url), content)
        return signature
    }

    /** Come [verify] con una firma gia' scaricata insieme a [content] (la copia di [SignedFileCache]): niente rete. */
    fun verifyWith(url: String, content: ByteArray, signature: ByteArray) {
        if (!enabled()) return
        verifyManifestSignature(publicKeyFor(url), content, signature)
        checkPublishedAt(publishedAtStore, fileKind(url), content)
    }

    /**
     * Come [verify] per un file gia' su disco ([file], scaricato da [url]). La firma verificata resta accanto
     * al file (`<file>.sig`): la cache per versione (AddressGridClient, TransitClient) lo riusa senza rete.
     */
    suspend fun verifyFile(url: String, file: File) {
        if (!enabled()) return
        val content = withContext(ioDispatcher) { file.readBytes() }
        val cached = File(file.path + ".sig")
        if (cached.isFile && runCatching { verifyManifestSignature(publicKeyFor(url), content, cached.readBytes()) }.isSuccess) {
            checkPublishedAt(publishedAtStore, fileKind(url), content)
            return
        }
        val signature = fetchSignature(url)
        verifyManifestSignature(publicKeyFor(url), content, signature)
        // Prima di tenere la firma in cache: un file troppo vecchio non deve restare accanto alla sua firma.
        checkPublishedAt(publishedAtStore, fileKind(url), content)
        withContext(ioDispatcher) { cached.writeBytes(signature) }
    }

    // Solo con un catalogo di debug non si verifica; altrimenti ogni errore (chiave illeggibile
    // compresa) e' un'eccezione, mai un "via libera".
    // Nome del file nell'url (manifest.json, ...): chiave dell'ultimo publishedAt accettato.
    // app-status.json del progetto ha un posto solo suo: un file di un altro catalogo con lo stesso nome non lo
    // tocca, altrimenti una data molto avanti bloccherebbe per sempre gli avvisi di aggiornamento.
    // Lo stesso vale per online-models.json ed exchange-rates.json.
    private fun fileKind(url: String): String {
        val name = URI(url).path.substringAfterLast('/')
        return if (name in PROJECT_KINDS && url !in PROJECT_URLS) "catalog:$name" else name
    }

    private fun enabled(): Boolean = BuildConfig.MANIFEST_URL_OVERRIDE.isEmpty()

    // app-status.json (versioni dell'app e dei modelli), online-models.json ed exchange-rates.json vengono sempre dal progetto,
    // anche con un altro catalogo.
    private fun publicKeyFor(url: String): String =
        if (url in PROJECT_URLS) SyncConfig.OFFICIAL_PUBLIC_KEY else SyncConfig.MANIFEST_PUBLIC_KEY

    private suspend fun fetchSignature(url: String): ByteArray {
        val host = URI(url).host
        require(host in SyncConfig.ALLOWED_MANIFEST_HOSTS) { "Host non ammesso per la firma: $host" }
        return okHttpClient.newCall(Request.Builder().url("$url.sig").build()).executeCancellable(ioDispatcher) { response ->
            if (!response.isSuccessful) throw signatureHttpError(url, response.code)
            response.body.readBodyAtMost(MAX_SIGNATURE_BYTES).also { if (it.isEmpty()) throw ManifestSignatureException("Firma vuota ($url.sig)") }
        }
    }

    // Errori temporanei del server: IOException, cosi' i worker riprovano; una firma assente (404) no.
    private fun signatureHttpError(url: String, code: Int): Exception =
        if (isRetryableHttpStatus(code)) {
            IOException("Signature fetch failed: HTTP $code")
        } else {
            ManifestSignatureException("Firma non disponibile ($url.sig): HTTP $code")
        }

    internal companion object {
        /** Chiave di app-status.json nel PublishedAtStore: resta anche al cambio di catalogo. */
        const val APP_STATUS_KIND = "app-status.json"
        const val ONLINE_MODELS_KIND = "online-models.json"
        const val EXCHANGE_RATES_KIND = "exchange-rates.json"

        /** File che vengono sempre dal progetto, firmati con la sua chiave, qualunque sia il catalogo. */
        val PROJECT_KINDS = setOf(APP_STATUS_KIND, ONLINE_MODELS_KIND, EXCHANGE_RATES_KIND)
        private val PROJECT_URLS = setOf(SyncConfig.appStatusUrl, SyncConfig.ONLINE_MODELS_URL, SyncConfig.EXCHANGE_RATES_URL)
    }
}
