package com.pockettravel.feature.ai

import com.pockettravel.core.data.testing.InMemoryPreferencesFactory
import com.pockettravel.core.sync.OnlineModelsClient
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import kotlin.io.path.createTempDirectory

// Una chiave nuova si prova prima di salvarla: solo un rifiuto del servizio la scarta.
class ApiKeyCheckTest {

    private val folder = createTempDirectory("api-key-check-test").toFile()

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    private fun TestScope.options(): OnlineModelOptions {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val client = object : OnlineModelsClient {
            override suspend fun fetchOnlineModels(): ByteArray = throw IOException("non usato")
        }
        return OnlineModelOptions(
            OnlineModelCatalog(bundledOnlineModels(), folder.resolve("online-models.json"), client, dispatcher),
            OnlineModelAvailability(OkHttpClient(), Json, dispatcher),
            AiSettingsStore(InMemoryPreferencesFactory(), folder) { RamTier.MINIMO },
            this,
        )
    }

    private suspend fun TestScope.check(response: MockResponse): ApiKeyCheck = MockWebServer().use { server ->
        server.enqueue(response)
        options().checkKey(OnlineProvider.MISTRAL, "k", server.url("/v1").toString())
    }

    @Test
    fun `una chiave che vede l'elenco dei modelli e' accettata`() = runTest {
        assertEquals(ApiKeyCheck.ACCEPTED, check(MockResponse().setBody("""{"data": [{"id": "m"}]}""")))
    }

    @Test
    fun `401 e 403 rifiutano la chiave`() = runTest {
        assertEquals(ApiKeyCheck.REJECTED, check(MockResponse().setResponseCode(401)))
        assertEquals(ApiKeyCheck.REJECTED, check(MockResponse().setResponseCode(403)))
    }

    @Test
    fun `il 400 di Gemini per una chiave sbagliata la rifiuta`() = runTest {
        val body = """{"error": {"code": 400, "status": "INVALID_ARGUMENT", "details": [{"reason": "API_KEY_INVALID"}]}}"""
        assertEquals(ApiKeyCheck.REJECTED, check(MockResponse().setResponseCode(400).setBody(body)))
        assertEquals(ApiKeyCheck.NOT_VERIFIED, check(MockResponse().setResponseCode(400).setBody("""{"error": "altro"}""")))
    }

    @Test
    fun `un errore del servizio lascia la chiave non verificata, non rifiutata`() = runTest {
        assertEquals(ApiKeyCheck.NOT_VERIFIED, check(MockResponse().setResponseCode(500)))
        assertEquals(ApiKeyCheck.NOT_VERIFIED, check(MockResponse().setBody("non json")))
    }

    @Test
    fun `senza rete la chiave e' non verificata`() = runTest {
        val server = MockWebServer().apply { start() }
        val base = server.url("/v1").toString()
        server.shutdown()
        assertEquals(ApiKeyCheck.NOT_VERIFIED, options().checkKey(OnlineProvider.MISTRAL, "k", base))
    }

    @Test
    fun `un servizio senza elenco dei modelli non si puo' provare e la chiave vale`() = runTest {
        assertEquals(ApiKeyCheck.ACCEPTED, options().checkKey(OnlineProvider.CLOUDFLARE, "k", "http://127.0.0.1:1/v1"))
    }
}
