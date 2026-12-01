package com.pockettravel.core.sync

import com.pockettravel.core.sync.testing.FakePublishedAtStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory

/** SignedFileCache con firme ECDSA vere e un sito finto che risponde 304 quando l'ETag e' quello attuale. */
class SignedFileCacheTest {

    private val url = "https://example.org/catalog/manifest.json"
    private var pair = newKeyPair()
    private val dir = createTempDirectory("pocket-travel-signed-file-cache-test").toFile()

    /** Le richieste viste dal sito: url e If-None-Match. */
    private val requested = mutableListOf<Pair<String, String?>>()
    private var body = file(100)
    private var etag = "\"a\""
    private var signature = sign(body)

    private fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun file(publishedAt: Long) = """{"publishedAt":$publishedAt}""".toByteArray()

    private fun sign(data: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(data); sign() }

    private fun publish(publishedAt: Long, newEtag: String) {
        body = file(publishedAt)
        etag = newEtag
        signature = sign(body)
    }

    private val client = OkHttpClient.Builder().addInterceptor(
        Interceptor { chain ->
            val request = chain.request()
            val ifNoneMatch = request.header("If-None-Match")
            requested += request.url.toString() to ifNoneMatch
            val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
            when {
                request.url.toString().endsWith(".sig") -> response.code(200).body(signature.toResponseBody())
                ifNoneMatch == etag -> response.code(304).body(ByteArray(0).toResponseBody())
                // Come una risposta letta dalla rete, che OkHttp accetta anche con caratteri non ASCII.
                else -> response.code(200).headers(Headers.Builder().addUnsafeNonAscii("ETag", etag).build()).body(body.toResponseBody())
            }.build()
        },
    ).build()

    private val cache = SignedFileCache(dir, client, ManifestSignatureVerifier(client, FakePublishedAtStore(), Dispatchers.IO), Dispatchers.IO)

    private fun fetch(parse: (ByteArray) -> String = { it.decodeToString() }): String = runBlocking {
        cache.fetch(url, httpError = { throw IOException("HTTP $it") }, emptyBody = { throw IOException("vuoto") }, parse = parse)
    }

    @Before
    fun setUp() {
        assumeTrue(BuildConfig.MANIFEST_URL_OVERRIDE.isEmpty())
        SyncConfig.useCatalog(CustomCatalog(url, Base64.getEncoder().encodeToString(pair.public.encoded)))
    }

    @After
    fun tearDown() {
        SyncConfig.useCatalog(null)
        dir.deleteRecursively()
    }

    @Test
    fun `la copia salvata si legge senza rete e solo se la firma passa`() {
        val read = { runBlocking { cache.saved(url) { it.decodeToString() } } }
        assertNull(read())

        fetch()
        requested.clear()
        assertEquals(body.decodeToString(), read())
        assertTrue(requested.isEmpty())

        dir.listFiles().orEmpty().single { it.name.endsWith(".json") }.writeBytes(file(200))
        assertNull(read())
    }

    @Test
    fun `il catalogo si interpreta sul dispatcher iniettato e non sul thread di chi chiama`() {
        val executor = Executors.newSingleThreadExecutor { Thread(it, "io-di-prova") }
        try {
            val threads = mutableListOf<String>()
            val ioCache = SignedFileCache(dir, client, ManifestSignatureVerifier(client, FakePublishedAtStore(), Dispatchers.IO), executor.asCoroutineDispatcher())
            // In modalita' debug delle coroutine il nome del thread finisce con " @coroutine#N".
            val parse = { bytes: ByteArray -> threads += Thread.currentThread().name.substringBefore(" @"); bytes.decodeToString() }
            runBlocking {
                // Primo giro: download; secondo: 304 e copia salvata.
                repeat(2) { ioCache.fetch(url, httpError = { throw IOException("HTTP $it") }, emptyBody = { throw IOException("vuoto") }, parse = parse) }
            }
            assertEquals(listOf("io-di-prova", "io-di-prova"), threads)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun `file non cambiato riusato con 304 senza scaricare la firma`() {
        assertEquals(body.decodeToString(), fetch())
        requested.clear()
        assertEquals(body.decodeToString(), fetch())
        assertEquals(listOf(url to etag), requested)
    }

    @Test
    fun `file cambiato riscaricato con la sua firma`() {
        fetch()
        publish(200, "\"b\"")
        requested.clear()
        assertEquals(file(200).decodeToString(), fetch())
        assertEquals(listOf(url to "\"a\"", "$url.sig" to null), requested)
        // La copia salvata ora e' quella nuova.
        requested.clear()
        fetch()
        assertEquals(listOf(url to "\"b\""), requested)
    }

    @Test
    fun `copia alterata sul telefono cancellata e riscaricata per intero`() {
        fetch()
        dir.listFiles().orEmpty().single { it.name.endsWith(".json") }.writeBytes(file(999))
        requested.clear()
        assertEquals(body.decodeToString(), fetch())
        assertEquals(listOf(url to "\"a\"", url to null, "$url.sig" to null), requested)
    }

    @Test
    fun `copia rifiutata dall'app riscaricata per intero`() {
        fetch()
        requested.clear()
        var first = true
        val result = fetch { bytes -> bytes.decodeToString().also { if (first) { first = false; error("regole nuove") } } }
        assertEquals(body.decodeToString(), result)
        assertEquals(listOf(url to "\"a\"", url to null, "$url.sig" to null), requested)
    }

    @Test
    fun `firma cambiata a contenuto uguale, con una chiave nuova, riscaricata per intero`() {
        fetch()
        pair = newKeyPair()
        SyncConfig.useCatalog(CustomCatalog(url, Base64.getEncoder().encodeToString(pair.public.encoded)))
        signature = sign(body)
        requested.clear()
        assertEquals(body.decodeToString(), fetch())
        assertEquals(listOf(url to "\"a\"", url to null, "$url.sig" to null), requested)
        // La firma salvata ora e' quella nuova: il controllo dopo non scarica nulla.
        requested.clear()
        fetch()
        assertEquals(listOf(url to "\"a\""), requested)
    }

    @Test
    fun `firma sbagliata rifiutata e nulla salvato`() {
        signature = sign(file(1))
        assertThrows(ManifestSignatureException::class.java) { fetch() }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `file, firma ed ETag salvati con un nome che non dipende dalla lunghezza dell'indirizzo`() {
        fetch()
        val names = dir.listFiles().orEmpty().map(File::getName)
        assertEquals(setOf("json", "sig", "etag"), names.map { it.substringAfterLast('.') }.toSet())
        assertTrue(names.all { it.substringBeforeLast('.').length == 64 })
    }

    @Test
    fun `copie di un catalogo usato prima cancellate alla prima lettura, le altre restano`() {
        fetch()
        val current = dir.listFiles().orEmpty().map(File::getName).toSet()
        // Copia di un catalogo usato prima.
        val old = File(dir, "${"0".repeat(64)}.json")
        // Una copia di app-status.json, del progetto con qualunque catalogo: il nome e' l'hash del suo indirizzo.
        val appStatus = File(dir, java.security.MessageDigest.getInstance("SHA-256").digest(SyncConfig.APP_STATUS_URL.toByteArray())
            .joinToString("") { "%02x".format(it) } + ".json").apply { writeText("{}") }
        old.writeText("{}")
        // Un processo nuovo dopo il riavvio: nuova istanza della cache.
        runBlocking {
            SignedFileCache(dir, client, ManifestSignatureVerifier(client, FakePublishedAtStore(), Dispatchers.IO), Dispatchers.IO)
                .fetch(url, httpError = { throw IOException("HTTP $it") }, emptyBody = { throw IOException("vuoto") }) { it }
        }
        assertEquals(current + appStatus.name, dir.listFiles().orEmpty().map(File::getName).toSet())
    }

    @Test
    fun `ETag che non si puo' rimandare non salvato, il controllo dopo scarica per intero e la copia si legge lo stesso`() {
        etag = "\"é\""
        fetch()
        requested.clear()
        assertEquals(body.decodeToString(), runBlocking { cache.saved(url) { it.decodeToString() } })
        assertEquals(body.decodeToString(), fetch())
        assertEquals(listOf(url to null, "$url.sig" to null), requested)
    }

    // La richiesta non vede l'annullamento, come una richiesta DNS senza risposta: il lucchetto si libera lo stesso.
    @Test
    fun `una richiesta annullata, del file o della firma, non blocca le letture dopo`() {
        listOf(url, "$url.sig").forEach { stuckUrl ->
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val stuck = client.newBuilder().apply {
                interceptors().add(0) { chain ->
                    if (chain.request().url.toString() == stuckUrl && started.count > 0) {
                        started.countDown()
                        release.await(BLOCK_SECONDS, TimeUnit.SECONDS)
                        throw IOException("sbloccata")
                    }
                    chain.proceed(chain.request())
                }
            }.build()
            val stuckCache = SignedFileCache(dir, stuck, ManifestSignatureVerifier(stuck, FakePublishedAtStore(), Dispatchers.IO), Dispatchers.IO)
            suspend fun read() = stuckCache.fetch(url, httpError = { throw IOException("HTTP $it") }, emptyBody = { throw IOException("vuoto") }) {
                it.decodeToString()
            }
            dir.listFiles().orEmpty().forEach(File::delete)
            try {
                runBlocking {
                    val first = launch { runCatching { read() } }
                    while (started.count > 0) delay(10)
                    val start = System.nanoTime()
                    first.cancelAndJoin()
                    assertEquals(body.decodeToString(), read())
                    assertTrue(stuckUrl, TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < BLOCK_SECONDS / 2)
                }
            } finally {
                release.countDown()
            }
        }
    }

    private companion object {
        const val BLOCK_SECONDS = 8L
    }
}
