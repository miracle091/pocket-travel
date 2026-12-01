package com.pockettravel.feature.ai

import com.pockettravel.core.sync.AiModelManifestEntry
import com.pockettravel.core.sync.SegmentedDownload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory

// download() prende un LlmModelDefinition intero (non solo url/sha256 sciolti) apposta per poter
// costruire qui una definizione di test che punta al MockWebServer, verificando un'impronta reale
// senza scaricare centinaia di MB da un repo HuggingFace vero.
class LlmModelManagerTest {

    private val server = MockWebServer()
    private lateinit var modelManager: FileLlmModelManager
    private lateinit var modelsDir: File

    // sha256/url sono placeholder qui: ogni test li sovrascrive con .copy() secondo cosa vuole
    // verificare (impronta attesa reale, url del MockWebServer, ecc).
    private val testDefinition = LlmModelDefinition(
        id = "test-model",
        displayName = "Test Model",
        url = "",
        fileName = "test-model.gguf",
        sha256 = "",
        sizeBytes = 0L,
        minRamTier = RamTier.MINIMO,
    )

    @Before
    fun setUp() {
        server.start()
        modelsDir = createTempDirectory("pocket-travel-llm-test").toFile()
        modelManager = FileLlmModelManager(OkHttpClient(), modelsDir, AiModelCoordinator(), Dispatchers.IO)
    }

    @After
    fun tearDown() {
        server.shutdown()
        modelsDir.deleteRecursively()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    @Test
    fun `scarica il modello e lo installa quando il checksum corrisponde`() = runBlocking {
        val content = "modello finto per il test".repeat(100)
        server.enqueue(MockResponse().setResponseCode(200).setBody(content))
        val definition = testDefinition.copy(url = server.url("/model").toString(), sha256 = sha256Hex(content.toByteArray()))

        modelManager.download(definition) { _, _ -> }

        assertEquals(content, modelManager.modelFile(definition).readText())
        assertFalse(File(modelsDir, "${definition.fileName}.part").exists())
    }

    @Test
    fun `un checksum diverso da quello atteso blocca l'installazione`() = runBlocking {
        val content = "contenuto scaricato"
        server.enqueue(MockResponse().setResponseCode(200).setBody(content))
        val wrongSha256 = sha256Hex("contenuto diverso".toByteArray())
        val definition = testDefinition.copy(url = server.url("/model").toString(), sha256 = wrongSha256)

        try {
            modelManager.download(definition) { _, _ -> }
            fail("un checksum sbagliato deve bloccare l'installazione del modello")
        } catch (_: ModelIntegrityException) {
            // atteso
        }

        assertFalse("il modello non deve essere installato se il checksum non corrisponde", modelManager.isDownloaded(definition))
        assertFalse(File(modelsDir, "${definition.fileName}.part").exists())
    }

    @Test
    fun `riprende un download parziale con Range e Content-Range`() = runBlocking {
        val fullText = "0123456789ABCDEF".repeat(10)
        val alreadyDownloaded = fullText.substring(0, 60)
        val remaining = fullText.substring(60)
        val definition = testDefinition.copy(url = server.url("/model").toString(), sha256 = sha256Hex(fullText.toByteArray()))
        File(modelsDir, "${definition.fileName}.part").writeBytes(alreadyDownloaded.toByteArray())

        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 60-${fullText.length - 1}/${fullText.length}")
                .setBody(remaining),
        )

        modelManager.download(definition) { _, _ -> }

        assertEquals(fullText, modelManager.modelFile(definition).readText())
        val request = server.takeRequest()
        assertEquals("bytes=60-", request.getHeader("Range"))
    }

    @Test
    fun `il parziale di un'altra versione del file non viene ripreso ma riscaricato da zero`() = runBlocking {
        val oldText = "vecchia versione del modello"
        val newText = "nuova versione del modello, ricaricata con lo stesso nome"
        val oldDefinition = testDefinition.copy(url = server.url("/model").toString(), sha256 = sha256Hex(oldText.toByteArray()))
        // Download della versione vecchia interrotto a meta'.
        server.enqueue(MockResponse().setResponseCode(500))
        runCatching { modelManager.download(oldDefinition) { _, _ -> } }
        File(modelsDir, "${oldDefinition.fileName}.part").writeBytes(oldText.substring(0, 10).toByteArray())
        server.takeRequest()

        val newDefinition = oldDefinition.copy(sha256 = sha256Hex(newText.toByteArray()))
        server.enqueue(MockResponse().setBody(newText))

        modelManager.download(newDefinition) { _, _ -> }

        assertEquals(newText, modelManager.modelFile(newDefinition).readText())
        assertEquals(null, server.takeRequest().getHeader("Range"))
    }

    @Test
    fun `un download oltre la dimensione attesa si interrompe e cancella il parziale`() = runBlocking {
        val content = "0123456789".repeat(20)
        val definition = testDefinition.copy(
            url = server.url("/model").toString(),
            sha256 = sha256Hex(content.toByteArray()),
            sizeBytes = content.length - 1L,
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody(content))

        try {
            modelManager.download(definition) { _, _ -> }
            fail("un file piu' grande di sizeBytes deve interrompere il download")
        } catch (_: ModelDownloadFailedException) {
            // atteso
        }

        assertFalse(File(modelsDir, "${definition.fileName}.part").exists())
        assertFalse(modelManager.isDownloaded(definition))
    }

    @Test
    fun `il limite di dimensione conta anche i byte del parziale ripreso`() = runBlocking {
        val fullText = "0123456789ABCDEF".repeat(10)
        val definition = testDefinition.copy(
            url = server.url("/model").toString(),
            sha256 = sha256Hex(fullText.toByteArray()),
            sizeBytes = fullText.length - 1L,
        )
        File(modelsDir, "${definition.fileName}.part").writeBytes(fullText.substring(0, 60).toByteArray())
        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes 60-${fullText.length - 1}/${fullText.length}")
                .setBody(fullText.substring(60)),
        )

        try {
            modelManager.download(definition) { _, _ -> }
            fail("parziale + risposta oltre sizeBytes deve interrompere il download")
        } catch (_: ModelDownloadFailedException) {
            // atteso
        }

        assertFalse(File(modelsDir, "${definition.fileName}.part").exists())
    }

    @Test
    fun `un errore 404 e' permanente`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))
        val definition = testDefinition.copy(url = server.url("/model").toString())

        try {
            modelManager.download(definition) { _, _ -> }
            fail("un 404 deve essere un errore permanente")
        } catch (_: ModelDownloadFailedException) {
            // atteso
        }
    }

    @Test
    fun `un errore 500 non e' permanente ed e' quindi ritentabile`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500))
        val definition = testDefinition.copy(url = server.url("/model").toString())

        try {
            modelManager.download(definition) { _, _ -> }
            fail("un 500 deve restare un errore transitorio ritentabile, non permanente")
        } catch (_: ModelDownloadFailedException) {
            fail("un 500 non deve essere trattato come permanente")
        } catch (_: IOException) {
            // atteso: errore transitorio, il worker chiamante puo' ritentare
        }
    }

    @Test
    fun `selectAndDownload tiene il modello precedente durante il download e lo elimina a download verificato`() = runBlocking {
        val oldDefinition = testDefinition.copy(id = "old-model", fileName = "old-model.gguf")
        File(modelsDir, oldDefinition.fileName).writeText("vecchio modello installato")

        val newContent = "nuovo modello"
        server.enqueue(MockResponse().setResponseCode(200).setBody(newContent))
        val newDefinition = testDefinition.copy(
            id = "new-model",
            fileName = "new-model.gguf",
            url = server.url("/model").toString(),
            sha256 = sha256Hex(newContent.toByteArray()),
        )

        var oldPresentWhileDownloading = false
        var newPresentAtSwitch = false
        modelManager.selectAndDownload(
            newDefinition,
            currentlyInstalled = oldDefinition,
            onInstalled = { newPresentAtSwitch = modelManager.modelFile(newDefinition).isFile },
        ) { _, _ ->
            oldPresentWhileDownloading = modelManager.isDownloaded(oldDefinition)
        }

        assertTrue("il vecchio modello deve restare finche' il nuovo non e' scaricato", oldPresentWhileDownloading)
        assertTrue("il cambio di modello deve trovare il nuovo file gia' installato", newPresentAtSwitch)
        assertFalse("il vecchio modello deve essere eliminato dopo lo switch", modelManager.isDownloaded(oldDefinition))
        assertEquals(newContent, modelManager.modelFile(newDefinition).readText())
    }

    @Test
    fun `selectAndDownload con il download fallito lascia installato il modello precedente`() = runBlocking {
        val oldDefinition = testDefinition.copy(id = "old-model", fileName = "old-model.gguf")
        File(modelsDir, oldDefinition.fileName).writeText("vecchio modello installato")
        server.enqueue(MockResponse().setResponseCode(404))
        val newDefinition = testDefinition.copy(
            id = "new-model",
            fileName = "new-model.gguf",
            url = server.url("/model").toString(),
            sha256 = sha256Hex("nuovo modello".toByteArray()),
        )

        runCatching { modelManager.selectAndDownload(newDefinition, currentlyInstalled = oldDefinition) { _, _ -> } }

        assertTrue(modelManager.isDownloaded(oldDefinition))
        assertFalse(modelManager.isDownloaded(newDefinition))
    }

    // Annulla e subito Scarica: il worker vecchio e' ancora nella lettura di rete (corpo lento) quando parte il nuovo.
    @Test
    fun `due download dello stesso modello uno dopo l'altro non si mescolano nel parziale`() = runBlocking {
        val content = "0123456789ABCDEF".repeat(2_500)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val start = request.getHeader("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                val body = Buffer().write(content.toByteArray().copyOfRange(start ?: 0, content.length))
                val response = if (start == null) {
                    MockResponse().setResponseCode(200)
                } else {
                    MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes $start-${content.length - 1}/${content.length}")
                }
                return response.setBody(body).throttleBody(4_000, 100, TimeUnit.MILLISECONDS)
            }
        }
        val definition = testDefinition.copy(
            url = server.url("/model").toString(),
            sha256 = sha256Hex(content.toByteArray()),
            sizeBytes = content.length.toLong(),
        )
        val part = File(modelsDir, "${definition.fileName}.part")

        val first = launch(Dispatchers.IO) { modelManager.download(definition) { _, _ -> } }
        withTimeout(10_000) { while (part.length() == 0L) delay(10) }
        first.cancel()
        val second = launch(Dispatchers.IO) { modelManager.download(definition) { _, _ -> } }
        withTimeout(20_000) { second.join() }

        assertTrue(first.isCancelled)
        assertEquals(content, modelManager.modelFile(definition).readText())
    }

    @Test
    fun `deleteOrphanedFiles elimina i file fuori dal catalogo dei modelli e conserva modelli e il download del modello scelto`() {
        val catalogModel = LlmModelCatalog.ALL.first()
        val selected = LlmModelCatalog.ALL.last()
        val installed = File(modelsDir, catalogModel.fileName).apply { writeText("modello installato") }
        val installedSha = File(modelsDir, "${catalogModel.fileName}.sha256").apply { writeText("a".repeat(64)) }
        val partial = File(modelsDir, "${selected.fileName}.part").apply { writeText("download a meta'") }
        val oldLiteRt = File(modelsDir, "qwen3_0_6b_mixed_int4.litertlm").apply { writeText("vecchio formato") }
        val oldLiteRtPart = File(modelsDir, "qwen3_4b_mixed_int4.litertlm.part").apply { writeText("vecchio parziale") }

        modelManager.deleteOrphanedFiles(selected)

        assertTrue(installed.exists())
        assertTrue(installedSha.exists())
        assertTrue(partial.exists())
        assertFalse(oldLiteRt.exists())
        assertFalse(oldLiteRtPart.exists())
    }

    @Test
    fun `deleteOrphanedFiles elimina il parziale di un modello abbandonato`() {
        val selected = LlmModelCatalog.ALL.last()
        val abandoned = LlmModelCatalog.ALL.first { it.id != selected.id }
        val abandonedPart = File(modelsDir, "${abandoned.fileName}.part").apply { writeText("parziale abbandonato") }

        modelManager.deleteOrphanedFiles(selected)

        assertFalse(abandonedPart.exists())
    }

    @Test
    fun `download elimina il parziale di un altro modello e salva lo sha256 verificato`() = runBlocking {
        val content = "nuovo modello"
        server.enqueue(MockResponse().setResponseCode(200).setBody(content))
        val definition = testDefinition.copy(url = server.url("/model").toString(), sha256 = sha256Hex(content.toByteArray()))
        val abandoned = LlmModelCatalog.ALL.first()
        val abandonedPart = File(modelsDir, "${abandoned.fileName}.part").apply { writeText("parziale abbandonato") }

        modelManager.download(definition) { _, _ -> }

        assertFalse(abandonedPart.exists())
        assertEquals(definition.sha256, modelManager.installedSha256(definition))
        assertEquals(definition.sha256, File(modelsDir, "${definition.fileName}.sha256").readText())
    }

    @Test
    fun `installedSha256 e' nullo senza modello`() = runBlocking {
        assertNull(modelManager.installedSha256(testDefinition))
    }

    @Test
    fun `installedSha256 di un'installazione senza sha salvato lo calcola e lo salva`() = runBlocking {
        val content = "modello scaricato da una versione precedente"
        File(modelsDir, testDefinition.fileName).writeText(content)

        val sha = modelManager.installedSha256(testDefinition)

        assertEquals(sha256Hex(content.toByteArray()), sha)
        assertEquals(sha, File(modelsDir, "${testDefinition.fileName}.sha256").readText())
    }

    @Test
    fun `chi ha la versione precedente con lo stesso id vede l'aggiornamento anche se cambia solo lo sha256`() = runBlocking {
        val oldContent = "modello v7"
        val newContent = "modello v8"
        val definition = testDefinition.copy(url = server.url("/model").toString(), sha256 = sha256Hex(oldContent.toByteArray()))
        server.enqueue(MockResponse().setResponseCode(200).setBody(oldContent))
        modelManager.download(definition) { _, _ -> }

        val installed = requireNotNull(modelManager.installedSha256(definition))
        val remote = AiModelManifestEntry(definition.id, definition.id, sha256Hex(newContent.toByteArray()), newContent.length.toLong())

        assertTrue(isAiModelUpdateAvailable(installed, remote))
    }

    @Test
    fun `il file col nome della versione prima resta il modello installato, da aggiornare`() = runBlocking {
        val model = LlmModelCatalog.ALL.first { it.previousFileName != null }
        val previousName = requireNotNull(model.previousFileName)
        val previous = File(modelsDir, previousName).apply { writeText("modello v11") }
        File(modelsDir, "$previousName.sha256").writeText("a".repeat(64))

        modelManager.deleteOrphanedFiles(model)

        assertTrue(previous.exists())
        assertTrue(modelManager.isDownloaded(model))
        assertEquals(previous, modelManager.modelFile(model))
        val installed = requireNotNull(modelManager.installedSha256(model))
        assertTrue(isAiModelUpdateAvailable(installed, AiModelManifestEntry(model.id, model.fileName, requireNotNull(model.sha256), model.sizeBytes)))
    }

    @Test
    fun `il download della versione nuova elimina il file col nome di prima`() = runBlocking {
        val content = "modello v12"
        server.enqueue(MockResponse().setResponseCode(200).setBody(content))
        val definition = testDefinition.copy(
            url = server.url("/model").toString(), sha256 = sha256Hex(content.toByteArray()), previousFileName = "test-model-v11.gguf",
        )
        val previous = File(modelsDir, "test-model-v11.gguf").apply { writeText("modello v11") }
        val previousSha = File(modelsDir, "test-model-v11.gguf.sha256").apply { writeText("a".repeat(64)) }

        modelManager.download(definition) { _, _ -> }

        assertFalse(previous.exists())
        assertFalse(previousSha.exists())
        assertEquals(File(modelsDir, definition.fileName), modelManager.modelFile(definition))
        assertEquals(content, modelManager.modelFile(definition).readText())
        assertEquals(definition.sha256, modelManager.installedSha256(definition))
    }

    @Test
    fun `delete elimina anche lo sha256 salvato`() = runBlocking {
        val content = "modello"
        server.enqueue(MockResponse().setResponseCode(200).setBody(content))
        val definition = testDefinition.copy(url = server.url("/model").toString(), sha256 = sha256Hex(content.toByteArray()))
        modelManager.download(definition) { _, _ -> }

        modelManager.delete(definition)

        assertFalse(File(modelsDir, "${definition.fileName}.sha256").exists())
        assertNull(modelManager.installedSha256(definition))
    }

    @Test
    fun `un parziale gia' completo non fa nessuna richiesta e viene solo verificato`() = runBlocking {
        val content = "0123456789ABCDEF".repeat(10)
        val definition = testDefinition.copy(
            url = server.url("/model").toString(),
            sha256 = sha256Hex(content.toByteArray()),
            sizeBytes = content.length.toLong(),
        )
        File(modelsDir, "${definition.fileName}.part").writeBytes(content.toByteArray())

        modelManager.download(definition) { _, _ -> }

        assertEquals(0, server.requestCount)
        assertEquals(content, modelManager.modelFile(definition).readText())
    }

    @Test
    fun `un parziale completo ma corrotto viene scartato col checksum non valido`() = runBlocking {
        val content = "0123456789ABCDEF".repeat(10)
        val definition = testDefinition.copy(
            url = server.url("/model").toString(),
            sha256 = sha256Hex("altro contenuto".toByteArray()),
            sizeBytes = content.length.toLong(),
        )
        File(modelsDir, "${definition.fileName}.part").writeBytes(content.toByteArray())

        try {
            modelManager.download(definition) { _, _ -> }
            fail("un parziale completo con sha256 sbagliato deve dare ModelIntegrityException")
        } catch (_: ModelIntegrityException) {
            // atteso
        }

        assertEquals(0, server.requestCount)
        assertFalse(File(modelsDir, "${definition.fileName}.part").exists())
    }

    @Test
    fun `un modello grande si scarica a segmenti e si installa`() = runBlocking {
        val data = ByteArray(5000) { (it * 7).toByte() }
        server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): MockResponse {
                val range = request.getHeader("Range") ?: return MockResponse().setBody(okio.Buffer().write(data))
                val (first, last) = Regex("bytes=([0-9]+)-([0-9]+)").matchEntire(range).let { checkNotNull(it) }.destructured.let { it.component1().toInt() to it.component2().toInt() }
                return MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes $first-$last/${data.size}")
                    .setBody(okio.Buffer().write(data, first, last - first + 1))
            }
        }
        modelManager.segmentedDownload = SegmentedDownload(OkHttpClient(), Dispatchers.IO, segmentBytes = 1000, parallelism = 2, minBytes = 100)
        val definition = testDefinition.copy(url = server.url("/model").toString(), sha256 = sha256Hex(data), sizeBytes = data.size.toLong())

        modelManager.download(definition) { _, _ -> }

        assertTrue(data.contentEquals(modelManager.modelFile(definition).readBytes()))
        assertFalse(File(modelsDir, "${definition.fileName}.part").exists())
        assertFalse(File(modelsDir, "${definition.fileName}.part.map").exists())
    }
}
