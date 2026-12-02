package com.pockettravel.feature.ai

import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import com.pockettravel.core.data.ConversationRepository
import com.pockettravel.core.data.ConversationSearchResult
import com.pockettravel.core.data.GuideSourceTarget
import com.pockettravel.core.data.IoDispatcher
import com.pockettravel.core.data.SavedConversation
import com.pockettravel.core.data.WEATHER_MIN_REFRESH_MILLIS
import com.pockettravel.core.data.crypto.HistoryKeys
import com.pockettravel.core.data.crypto.HistoryReader
import com.pockettravel.core.data.crypto.HistoryUnreadableException
import com.pockettravel.core.data.currentGuidesLanguage
import com.pockettravel.core.data.runCatchingCancellable
import com.pockettravel.core.sync.AppStatusClient
import com.pockettravel.core.sync.OnlineModelEntry
import com.pockettravel.feature.ai.di.AiPhotosDir
import com.pockettravel.feature.ai.llamacpp.ModelLoadException
import com.pockettravel.feature.ai.llamacpp.UnsupportedArchitectureException
import com.pockettravel.feature.ai.llamacpp.modelLoadErrorMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.SerializationException
import java.io.File
import java.io.InputStream
import javax.crypto.Cipher
import javax.inject.Inject

data class AiUiState(
    val mode: AiEngineMode,
    val isDeviceCapable: Boolean,
    val availableModels: List<LlmModelDefinition> = emptyList(),
    // Modelli della lista della fascia sopra quella del dispositivo: si scelgono con l'avviso "puo' essere lento".
    val modelsNeedingMoreRam: Set<String> = emptySet(),
    // RAM stimata dai metadati del GGUF (ModelRamEstimates), per id; assente finche' non e' letta o senza rete.
    val ramEstimates: Map<String, Long> = emptyMap(),
    val selectedModelId: String = "",
    // Modello scelto nell'elenco ma ancora da scaricare: selectedModelId resta quello in uso.
    val pendingModelId: String? = null,
    val isModelDownloaded: Boolean,
    // Modelli gia' sul dispositivo: se quello scelto non c'e', se ne propone uno di questi.
    val downloadedModelIds: Set<String> = emptySet(),
    val downloadProgress: Float? = null,
    val isApiKeyConfigured: Boolean,
    val onlineProvider: OnlineProvider = OnlineProvider.CHATGPT,
    // Scelta per il servizio corrente: "" = Automatico, altrimenti il nome del modello.
    val onlineModelSetting: String = "",
    // Modello in uso per ogni servizio, per la riga "Modello: ..." sotto il suo nome.
    val onlineModels: Map<OnlineProvider, String> = emptyMap(),
    // Modelli proposti per il servizio corrente (OnlineModelCatalog), Automatico per primo, senza quelli che la
    // chiave salvata non vede (OnlineModelAvailability).
    val onlineModelOptions: List<OnlineModelEntry> = emptyList(),
    // Gli altri modelli di chat del servizio corrente che la chiave salvata vede, proposti con "Altro modello".
    val onlineOtherModels: List<OnlineModelEntry> = emptyList(),
    val apiKeyInput: String = "",
    // Prova in corso della chiave scritta, ed esito dell'ultima (null: nessuna o gia' superata).
    val isCheckingApiKey: Boolean = false,
    val apiKeyCheck: ApiKeyCheck? = null,
    // ID dell'account per i servizi che lo vogliono nell'indirizzo (OnlineTerms.idField), salvato con la chiave.
    val accountIdInput: String = "",
    // Consenso a mandare ai servizi online i dati personali (AiSettingsStore.sharesPersonalData).
    val sharesPersonalData: Boolean = false,
    // Consenso a mandare le foto ai servizi online (AiSettingsStore.sendsPhotos).
    val sendsPhotos: Boolean = false,
    // Il modello online in uso accetta foto (OnlineModelCatalog.supportsVision): la barra mostra "Allega una foto".
    val canAttachPhoto: Boolean = false,
    // Il modello sul dispositivo scelto legge le foto (ha un mmproj e il telefono ha la RAM della sua fascia): vedi canReadPhotos.
    val canAttachLocalPhoto: Boolean = false,
    // L'mmproj del modello sul dispositivo scelto e' su disco: senza, la foto offre prima il suo download.
    val isMmprojDownloaded: Boolean = false,
    // Avanzamento (0-1) del download dell'mmproj; null se non e' in corso.
    val mmprojProgress: Float? = null,
    // La finestra "Scaricare il file per le foto?" e' aperta.
    val offersMmproj: Boolean = false,
    // Foto allegata alla prossima domanda, gia' pronta per il servizio (preparePhoto); null senza.
    val attachedPhoto: AttachedPhoto? = null,
    // L'ultima foto mandata nella conversazione, con la sua domanda (AttachedPhoto.question): si rimanda con i seguiti
    // finche' la conversazione resta aperta (cancelAsk la toglie), si mostra sopra la sua domanda (lastQuestionPhoto e
    // ShownTurn.photo), e non va nella cronologia.
    val askedPhoto: AttachedPhoto? = null,
    // La foto scelta si sta ancora riducendo (attachPhoto): Invia aspetta, o la domanda partirebbe senza.
    val isPreparingPhoto: Boolean = false,
    // Avviso alla prima foto, aperto finche' l'utente non sceglie Invia o Annulla (onPhotoConsent).
    val confirmsPhoto: Boolean = false,
    val benchmarkResult: BenchmarkResult? = null,
    val isBenchmarking: Boolean = false,
    val allBenchmarkResults: List<BenchmarkResult> = emptyList(),
    val showBenchmarkComparison: Boolean = false,
    val question: String = "",
    // Testo selezionato in un'altra app (foglio "Chiedi all'assistente"): va al modello con la domanda, non nella ricerca,
    // e con lui le domande di questo ViewModel non si salvano nella cronologia.
    val selectedText: SelectedText? = null,
    val isThinking: Boolean = false,
    // Il modello sul dispositivo si sta caricando in memoria (prima domanda dopo l'avvio o un cambio di modello).
    val isModelLoading: Boolean = false,
    // Testo della risposta scritto finora dal modello (con isThinking): vuoto prima del primo token.
    val streamingText: String = "",
    val answer: AssistantAnswer? = null,
    // Il modello che scrive la risposta in fondo (anche mentre arriva), per l'etichetta sotto il testo.
    val answerCredit: ModelCredit? = null,
    val askedQuestion: String? = null,
    // Riquadro di emergenza della domanda in fondo (askedQuestion): mostrato prima della risposta, null se non serve.
    val emergencyCard: EmergencyCardState? = null,
    // Le previsioni della risposta in fondo hanno piu' di WEATHER_MIN_REFRESH_MILLIS: si possono riscaricare con un tocco.
    val canRefreshForecast: Boolean = false,
    @StringRes val errorMessage: Int? = null,
    // Messaggio dell'app in fondo alla conversazione (cambio di modello, /model); null senza.
    val notice: ChatNotice? = null,
    // Con l'errore ai_error_daily_quota: il modello, l'ora in cui la quota torna e gli altri modelli da scegliere.
    val quota: ChatNotice.QuotaExhausted? = null,
    // Turni della conversazione aperta prima di quello in fondo (askedQuestion e answer).
    val earlierTurns: List<ShownTurn> = emptyList(),
    // La cronologia aperta sopra la schermata; null quando e' chiusa.
    val history: HistoryUiState? = null,
    // L'ultima cancellazione dalla cronologia non e' riuscita: la cronologia mostra l'errore.
    val historyDeleteFailed: Boolean = false,
    // Regione (nome) della conversazione ripresa in sola lettura perche' non piu' installata: niente domande nuove.
    val readOnlyRegion: String? = null,
    // La schermata mostra una conversazione ripresa dalla cronologia cifrata: la finestra e' protetta (FLAG_SECURE).
    val showsSavedContent: Boolean = false,
    // Conversazioni nella cronologia, per "Elimina la cronologia" nelle Impostazioni.
    val savedConversations: Int = 0,
    // "Importa da file" in corso, e il suo ultimo errore (mostrato sotto il pulsante).
    val isImportingModel: Boolean = false,
    @StringRes val importError: Int? = null,
)

/**
 * Un JPEG senza metadati (preparePhoto) e la domanda con cui e' partito, null finche' e' solo allegato; classe e non
 * ByteArray nello stato, per un confronto per riferimento esplicito.
 */
class AttachedPhoto(val jpeg: ByteArray, val question: String? = null) {
    fun askedWith(question: String) = AttachedPhoto(jpeg, question)
}

/** Un turno gia' concluso della conversazione mostrata; [credit] e' il modello che ha scritto la risposta. */
data class ShownTurn(val askedQuestion: String, val answer: AssistantAnswer, val credit: ModelCredit? = null, val photo: AttachedPhoto? = null)

/** La fascia di RAM di [definition]: dalla RAM stimata se c'e', altrimenti quella del catalogo. */
internal fun AiUiState.minRamTier(definition: LlmModelDefinition): RamTier =
    ramEstimates[definition.id]?.let(::minRamTierFor) ?: definition.minRamTier

/** Il modello di una risposta: [name] nell'etichetta "Generata da un modello IA", [url] la sua pagina. */
data class ModelCredit(val name: String, val url: String)

/**
 * Il modello che scrive le risposte con lo stato attuale: sul dispositivo quello scelto, online quello in uso per il
 * servizio. Null per un modello che il catalogo non conosce piu'.
 */
internal fun AiUiState.currentModelCredit(): ModelCredit? = when (mode) {
    AiEngineMode.ON_DEVICE -> onDeviceModelCredit(selectedModelId)
    AiEngineMode.ONLINE -> onlineModels[onlineProvider]?.let { ModelCredit(it, onlineProvider.modelsPageUrl) }
}

// La pagina dell'autore per i modelli ufficiali (pageUrl), altrimenti il repository HuggingFace da cui si scarica il file:
// per i modelli addestrati sulle guide quello di pockettravel.
internal fun onDeviceModelCredit(modelId: String): ModelCredit? =
    LlmModelCatalog.ALL.firstOrNull { it.id == modelId }?.let { ModelCredit(it.displayName, it.pageUrl ?: it.url.substringBefore("/resolve/")) }

/** La cronologia delle conversazioni, cifrata: si apre solo dopo la biometria. */
sealed interface HistoryUiState {
    data object Loading : HistoryUiState

    /** Biometria forte non configurata: le conversazioni non si salvano. */
    data object Unavailable : HistoryUiState

    /** Da sbloccare: [cipher] va nel CryptoObject del BiometricPrompt; null dopo un errore del Keystore (solo "Sblocca"). */
    class Locked(val cipher: Cipher?) : HistoryUiState

    /** Biometria cambiata o dati rovinati: le conversazioni salvate non si leggono piu', resta la cancellazione. */
    data object Invalidated : HistoryUiState

    /**
     * [query] e' il testo cercato; [results] i risultati (null con la ricerca vuota), solo in memoria; [searchFailed]
     * se l'ultima ricerca non e' riuscita (e' diverso da nessun risultato).
     */
    data class Unlocked(
        val conversations: List<SavedConversation>,
        val query: String = "",
        val results: List<ConversationSearchResult>? = null,
        val searchFailed: Boolean = false,
    ) : HistoryUiState
}

@HiltViewModel
@Suppress("LargeClass") // la schermata dell'assistente: domanda, conversazione, cronologia e ricerca
class AiAssistantViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val deviceAiCapability: DeviceAiCapability,
    private val modelManager: LlmModelManager,
    private val travelAssistant: TravelAssistant,
    private val engine: OnDeviceLlmEngine,
    private val aiSettingsStore: AiSettingsStore,
    private val modelDownloadScheduler: LlmModelDownloadScheduler,
    private val llmBenchmark: LlmBenchmark,
    private val appStatusClient: AppStatusClient,
    private val conversation: AssistantConversation,
    private val conversationRepository: ConversationRepository,
    private val historyAvailability: HistoryAvailability,
    private val onlineModelCatalog: OnlineModelCatalog,
    private val onlineModelAvailability: OnlineModelAvailability,
    private val onlineQuota: OnlineQuotaTracker,
    private val guideCitationResolver: GuideCitationResolver,
    private val emergencyCards: EmergencyCardProvider,
    private val answerKeepAlive: AnswerKeepAlive,
    private val modelRamEstimates: ModelRamEstimates,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @AiPhotosDir photosDir: File,
) : ViewModel() {

    private val onlineModelOptions = OnlineModelOptions(onlineModelCatalog, onlineModelAvailability, aiSettingsStore, viewModelScope)

    private val _uiState = MutableStateFlow(
        AiUiState(
            question = savedStateHandle.savedQuestion(),
            // Sotto i 3 GB il motore sul dispositivo non va nemmeno offerto come opzione
            // (DeviceAiCapability.isOnDeviceAiSupported): forzare Online qui evita che
            // un motore salvato in precedenza (o il default ON_DEVICE) resti selezionato su un
            // dispositivo che non puo' comunque usarlo.
            mode = if (deviceAiCapability.isOnDeviceAiSupported()) aiSettingsStore.engineMode() else AiEngineMode.ONLINE,
            isDeviceCapable = deviceAiCapability.isOnDeviceAiSupported(),
            // L'ordine di RamTier (INSUFFICIENTE < RIDOTTA < MINIMO < CONFORTEVOLE < AMPIA < PUNTA) e' significativo
            // qui: un dispositivo vede i modelli delle fasce inferiori e quelli della fascia subito sopra.
            availableModels = LlmModelCatalog.visibleFor(deviceAiCapability.ramTier(), currentGuidesLanguage()),
            modelsNeedingMoreRam = deviceAiCapability.ramTier().let { tier ->
                LlmModelCatalog.ALL.filter { LlmModelCatalog.needsMoreRam(it, tier) }.map { it.id }.toSet()
            },
            selectedModelId = aiSettingsStore.selectedModelId(),
            pendingModelId = aiSettingsStore.pendingModelId(),
            isModelDownloaded = modelManager.isDownloaded(aiSettingsStore.selectedModelDefinition()),
            downloadedModelIds = modelManager.downloadedModelIds.value,
            isApiKeyConfigured = aiSettingsStore.hasApiKey(),
            onlineProvider = aiSettingsStore.onlineProvider(),
            accountIdInput = aiSettingsStore.accountId(aiSettingsStore.onlineProvider()),
            onlineModelSetting = aiSettingsStore.onlineModelSetting(),
            sharesPersonalData = aiSettingsStore.sharesPersonalData(),
            sendsPhotos = aiSettingsStore.sendsPhotos(),
            benchmarkResult = aiSettingsStore.benchmarkResult(aiSettingsStore.selectedModelId()),
            allBenchmarkResults = aiSettingsStore.allBenchmarkResults(),
        ),
    )
    val uiState: StateFlow<AiUiState> = _uiState.asStateFlow()

    // Le foto sul dispositivo: l'offerta e il download dell'mmproj.
    internal val mmprojDownload = MmprojDownload(_uiState, aiSettingsStore, modelManager, modelDownloadScheduler, deviceAiCapability)

    init {
        savedStateHandle.keepQuestion(viewModelScope, _uiState)
        mmprojDownload.refresh()
        addCloseable(savedStateHandle.keepPhoto(viewModelScope, _uiState, photosDir, ioDispatcher))
        // "Ferma" della notifica della risposta in corso (AnswerService).
        viewModelScope.launch {
            answerKeepAlive.stopRequests.collect { stopAnswer() }
        }
        viewModelScope.launch {
            aiSettingsStore.engineModeFlow.collect { mode ->
                if (deviceAiCapability.isOnDeviceAiSupported() && mode != _uiState.value.mode) applyMode(mode)
            }
        }
        viewModelScope.launch {
            onlineModelOptions.changes.collect { updateOnlineModels() }
        }
        viewModelScope.launch {
            // Servizio o modello cambiati da un'altra schermata (la chat aperta mentre si cambiano nelle Impostazioni).
            aiSettingsStore.onlineChoiceFlow.collect { (provider, setting) ->
                when {
                    provider != _uiState.value.onlineProvider -> showProvider(provider)
                    setting != _uiState.value.onlineModelSetting -> _uiState.update { it.copy(onlineModelSetting = setting) }.also { updateOnlineModels() }
                }
            }
        }
        loadOnlineModels()
        // Il modello scaricato o eliminato da fuori (worker di download, pulizia dei file) aggiorna anche
        // isModelDownloaded, non solo la lista: letto una volta sola in costruzione resterebbe vecchio.
        viewModelScope.launch {
            modelManager.downloadedModelIds.collect { ids ->
                _uiState.update { it.copy(downloadedModelIds = ids, isModelDownloaded = aiSettingsStore.selectedModelId() in ids) }
                mmprojDownload.refresh()
            }
        }
        // La chiave puo' cambiare anche fuori da questa schermata (es. Impostazioni).
        viewModelScope.launch {
            aiSettingsStore.hasApiKeyFlow.collect { configured -> _uiState.update { it.copy(isApiKeyConfigured = configured) } }
        }
        observeModelDownload()
        viewModelScope.launch {
            engine.isLoadingModel.collect { loading -> _uiState.update { it.copy(isModelLoading = loading) } }
        }
        viewModelScope.launch {
            conversationRepository.count.collect { count -> _uiState.update { it.copy(savedConversations = count) } }
        }
        // Cronologia svuotata dalle Impostazioni (un altro ViewModel) con una conversazione salvata sulla schermata:
        // i turni dopo non si salverebbero piu', quindi se ne comincia una nuova.
        viewModelScope.launch {
            historyEmptied(conversationRepository.count) { conversation.shownId != null }.collect { newConversation() }
        }
        // Dimensione mostrata e spazio richiesto come quelli che il download verifichera' (LlmModelDownloadWorker):
        // un modello ricaricato con lo stesso nome puo' pesare diversamente da quanto scritto nell'APK.
        viewModelScope.launch {
            val published = runCatchingCancellable { appStatusClient.fetchAppStatus().aiModels }.getOrNull()
            if (published != null) {
                _uiState.update { state -> state.copy(availableModels = state.availableModels.map { it.withPublishedFingerprint(published) }) }
            }
            // Dopo le impronte pubblicate: un modello ricaricato puo' avere metadati diversi da quelli dell'APK.
            _uiState.estimateModelRam(deviceAiCapability.ramTier(), modelRamEstimates)
        }
    }

    // Osservato dall'init, non solo dopo aver premuto "Scarica": cosi' un download in corso
    // sopravvive a un kill di processo (WorkManager persiste il lavoro) e la UI ne mostra lo
    // stato reale alla riapertura dello schermo, invece di perdere il progresso perche' viveva
    // solo in viewModelScope.
    private fun observeModelDownload() {
        viewModelScope.launch {
            val failureGate = DownloadFailureGate()
            modelDownloadScheduler.observeDownload().collect { workInfo ->
                if (workInfo == null) return@collect
                // Lo stesso lavoro scarica anche l'mmproj: il suo avanzamento non e' quello del modello.
                if (LlmModelDownloadWorker.TAG_MMPROJ in workInfo.tags) {
                    mmprojDownload.onWork(workInfo)
                    return@collect
                }
                val reportsFailure = failureGate.reportsFailure(workInfo.state)
                when (workInfo.state) {
                    WorkInfo.State.RUNNING, WorkInfo.State.ENQUEUED -> _uiState.update { it.copy(downloadProgress = workInfo.downloadFraction()) }
                    WorkInfo.State.SUCCEEDED -> {
                        if (_uiState.value.selectedModelId != aiSettingsStore.selectedModelId()) engine.release()
                        _uiState.update { it.afterModelDownload(aiSettingsStore, modelManager) }
                    }
                    WorkInfo.State.FAILED -> if (reportsFailure) {
                        val message = downloadFailureMessage(workInfo.outputData.getString(LlmModelDownloadWorker.KEY_FAILURE_REASON))
                        _uiState.update { it.copy(downloadProgress = null, errorMessage = message) }
                    }
                    WorkInfo.State.CANCELLED -> _uiState.update { it.copy(downloadProgress = null) }
                    WorkInfo.State.BLOCKED -> Unit
                }
            }
        }
    }

    fun onModeChanged(mode: AiEngineMode) {
        aiSettingsStore.setEngineMode(mode)
        applyMode(mode)
    }

    // Anche per il motore cambiato dalle Impostazioni mentre questa schermata resta nello stack.
    private fun applyMode(mode: AiEngineMode) {
        cancelAsk()
        _uiState.update { it.copy(mode = mode, answer = null, askedQuestion = null, emergencyCard = null, errorMessage = null, notice = null) }
        loadOnlineModels()
    }

    fun onQuestionChanged(value: String) {
        _uiState.update { it.copy(question = limitedQuestion(value)) }
    }

    /**
     * Il testo selezionato in un'altra app ("Chiedi all'assistente"), ricevuto o modificato nel foglio. Da qui le domande
     * di questo ViewModel non si salvano nella cronologia.
     */
    fun onSelectedTextChanged(value: SelectedText) = _uiState.update { it.copy(selectedText = value) }

    fun onApiKeyInputChanged(value: String) {
        _uiState.update { it.copy(apiKeyInput = value, apiKeyCheck = it.apiKeyCheck.takeIf { check -> check != ApiKeyCheck.REJECTED }) }
    }

    fun onAccountIdInputChanged(value: String) {
        _uiState.update { it.copy(accountIdInput = value) }
    }

    /** Salva la chiave scritta dopo averla provata: una chiave rifiutata dal servizio non sostituisce quella salvata. */
    fun saveApiKey() {
        val key = _uiState.value.apiKeyInput.trim()
        if (key.isBlank() || _uiState.value.isCheckingApiKey) return
        val provider = aiSettingsStore.onlineProvider()
        val id = _uiState.value.accountIdInput
        val baseUrl = provider.baseUrlFor(id) ?: return
        _uiState.update { it.copy(isCheckingApiKey = true, apiKeyCheck = null) }
        viewModelScope.launch {
            val check = onlineModelOptions.checkKey(provider, key, baseUrl)
            // Servizio cambiato durante la prova: la chiave era per l'altro.
            if (aiSettingsStore.onlineProvider() != provider) {
                _uiState.update { it.copy(isCheckingApiKey = false) }
                return@launch
            }
            if (check == ApiKeyCheck.REJECTED) {
                _uiState.update { it.copy(isCheckingApiKey = false, apiKeyCheck = check) }
                return@launch
            }
            if (provider.terms.idField != null) aiSettingsStore.setAccountId(provider, id)
            aiSettingsStore.setApiKey(key)
            onlineModelOptions.forget(provider)
            _uiState.update { it.copy(isApiKeyConfigured = true, apiKeyInput = "", isCheckingApiKey = false, apiKeyCheck = check) }
            loadOnlineModels(refreshList = false)
        }
    }

    /** Cambiando servizio la chiave e' quella salvata per il nuovo, se c'e' (vedi AiSettingsStore.setOnlineProvider). */
    fun onProviderSelected(provider: OnlineProvider) {
        aiSettingsStore.setOnlineProvider(provider)
        showProvider(provider)
    }

    private fun showProvider(provider: OnlineProvider) {
        cancelAsk()
        _uiState.update {
            it.copy(onlineProvider = provider, accountIdInput = aiSettingsStore.accountId(provider), onlineModelSetting = aiSettingsStore.onlineModelSetting(provider), sendsPhotos = aiSettingsStore.sendsPhotos(provider), isApiKeyConfigured = aiSettingsStore.hasApiKey(), apiKeyCheck = null, answer = null, askedQuestion = null, emergencyCard = null, answerCredit = null)
        }
        updateOnlineModels()
    }

    /** Modello del servizio online: "" = Automatico, altrimenti il nome (uno dell'elenco o uno scritto a mano). */
    fun onOnlineModelChanged(setting: String) {
        val provider = _uiState.value.onlineProvider
        aiSettingsStore.setOnlineModelSetting(provider, setting)
        _uiState.update { it.copy(onlineModelSetting = setting) }
        updateOnlineModels()
    }

    fun onSharesPersonalDataChanged(enabled: Boolean) {
        aiSettingsStore.setSharesPersonalData(enabled)
        _uiState.update { it.copy(sharesPersonalData = enabled) }
    }

    fun onSendsPhotosChanged(enabled: Boolean) {
        aiSettingsStore.setSendsPhotos(_uiState.value.onlineProvider, enabled)
        _uiState.update { it.copy(sendsPhotos = enabled) }
    }

    /**
     * Una foto dalla galleria o dalla fotocamera, letta con [open] e ridotta per il servizio in uso; [discard] cancella
     * subito dopo la copia dell'app (lo scatto della fotocamera). Una foto illeggibile mostra un errore.
     */
    fun onPhotoChosen(open: () -> InputStream?, discard: () -> Unit = {}) {
        viewModelScope.launch { _uiState.attachPhoto(open, discard, ioDispatcher) }
    }

    fun onPhotoRemoved() = _uiState.update { it.copy(attachedPhoto = null) }

    /** La scelta nell'avviso alla prima foto: Invia accende "Invia le foto al servizio" e manda la domanda, Annulla la lascia. */
    fun onPhotoConsent(send: Boolean, regionId: String) {
        _uiState.update { it.copy(confirmsPhoto = false) }
        if (send) onSendsPhotosChanged(true).also { ask(regionId) }
    }

    // Solo con il motore Online, l'unico che usa l'elenco: con il motore sul dispositivo la chiave non si manda, nemmeno
    // per sapere quali modelli il suo account vede.
    private fun loadOnlineModels(refreshList: Boolean = true) {
        if (_uiState.value.mode != AiEngineMode.ONLINE) return
        if (refreshList) onlineModelOptions.refresh()
        onlineModelOptions.checkAvailability()
    }

    private fun updateOnlineModels() {
        _uiState.update { state ->
            val models = onlineModelOptions.modelPerProvider()
            state.copy(
                onlineModels = models,
                canAttachPhoto = models[state.onlineProvider]?.let { onlineModelCatalog.supportsVision(state.onlineProvider, it) } == true,
                onlineModelOptions = onlineModelOptions.options(state.onlineProvider),
                onlineOtherModels = onlineModelOptions.others(state.onlineProvider),
                // Elenco letto con la chiave salvata: la chiave funziona, l'avviso "non verificata" non serve piu'.
                apiKeyCheck = state.apiKeyCheck.takeUnless { it == ApiKeyCheck.NOT_VERIFIED && onlineModelOptions.isKeyChecked(state.onlineProvider) },
            )
        }
    }

    fun clearApiKey() {
        cancelAsk()
        aiSettingsStore.clearApiKey()
        onlineModelOptions.forget(_uiState.value.onlineProvider)
        _uiState.update { it.copy(isApiKeyConfigured = false, apiKeyCheck = null, answer = null, askedQuestion = null, emergencyCard = null, answerCredit = null) }
    }

    /** Cambia il modello selezionato senza scaricarlo: la UI mostra poi il pulsante di download
     *  per quello scelto. */
    fun onModelSelected(modelId: String) {
        if (_uiState.value.keepsModelInUse(modelId, modelManager::isDownloaded)) {
            if (_uiState.value.downloadProgress != null) cancelDownload()
            aiSettingsStore.setPendingModelId(modelId)
            _uiState.update { it.copy(pendingModelId = modelId, errorMessage = null) }
            return
        }
        if (_uiState.value.pendingModelId != null && _uiState.value.downloadProgress != null) cancelDownload()
        cancelAsk()
        val previousId = _uiState.value.selectedModelId
        aiSettingsStore.setSelectedModelId(modelId)
        if (previousId != modelId) {
            // Il motore in memoria (se creato) serve ancora il modello precedente: va rilasciato
            // subito, non solo quando il nuovo download finisce, altrimenti una domanda posta
            // durante il cambio riceverebbe una risposta dal modello sbagliato.
            viewModelScope.launch { engine.release() }
            // Il download in corso è del modello precedente: la percentuale non va mostrata su quello nuovo.
            if (_uiState.value.downloadProgress != null) cancelDownload()
        }
        val definition = aiSettingsStore.selectedModelDefinition()
        _uiState.update {
            it.copy(
                selectedModelId = modelId, pendingModelId = null,
                isModelDownloaded = modelManager.isDownloaded(definition),
                benchmarkResult = aiSettingsStore.benchmarkResult(modelId),
                answer = null, askedQuestion = null, emergencyCard = null, answerCredit = null,
                errorMessage = null,
            )
        }
        mmprojDownload.refresh()
    }

    /** Solo per il modello sul dispositivo attualmente scaricato: non ha senso misurare un modello
     *  non ancora presente sul dispositivo. */
    fun runBenchmark() {
        if (_uiState.value.isBenchmarking) return
        val modelId = _uiState.value.selectedModelId
        _uiState.update { it.copy(isBenchmarking = true, errorMessage = null) }
        viewModelScope.launch { _uiState.runBenchmark(llmBenchmark, aiSettingsStore, modelId) }
    }

    fun showBenchmarkComparison() {
        _uiState.update { it.copy(showBenchmarkComparison = true, allBenchmarkResults = aiSettingsStore.allBenchmarkResults()) }
    }

    fun hideBenchmarkComparison() {
        _uiState.update { it.copy(showBenchmarkComparison = false) }
    }

    fun downloadModel() {
        val definition = LlmModelCatalog.ALL.first { it.id == _uiState.value.listedModelId }
        val capable = deviceAiCapability.isOnDeviceAiSupported()
        val refused = _uiState.value.downloadRefusal(definition, capable, modelManager.availableStorageBytes())
        if (refused != null) {
            _uiState.value = refused
            return
        }
        _uiState.update { it.copy(downloadProgress = 0f, errorMessage = null) }
        modelDownloadScheduler.enqueueDownload(definition.id)
    }

    /** "Annulla" durante il download: il lavoro si ferma, il file parziale resta per riprendere. */
    fun cancelDownload() {
        modelDownloadScheduler.cancelDownload()
        _uiState.update { it.copy(downloadProgress = null) }
    }

    fun deleteModel() {
        // Prima di tutto: la generazione in corso tiene il lock del modello che releaseAndDelete aspetta.
        cancelAsk()
        viewModelScope.launch {
            engine.releaseAndDelete()
            _uiState.update { it.copy(isModelDownloaded = false, answer = null, askedQuestion = null, emergencyCard = null) }
        }
    }

    /** File del modello installato, da condividere con "Invia a un altro telefono"; null se non è scaricato. */
    fun sendableModelFile(definition: LlmModelDefinition): File? =
        modelManager.modelFile(definition).takeIf { modelManager.isDownloaded(definition) }

    /**
     * "Importa da file": [open] apre il file scelto, [displayName] e [sizeBytes] (0 se ignota) vengono dal selettore.
     * Un file riconosciuto si installa come dopo un download e diventa il modello scelto.
     */
    fun importModel(displayName: String?, sizeBytes: Long, open: () -> InputStream?) {
        if (_uiState.value.isImportingModel) return
        cancelAsk()
        _uiState.update { it.copy(isImportingModel = true, importError = null) }
        viewModelScope.launch {
            _uiState.importFrom(modelManager, engine, ioDispatcher, displayName, sizeBytes, open) { onModelSelected(it.id) }
        }
    }

    /**
     * Le sezioni della guida citate da [citations] sotto la risposta [answer], per fonte. Mancano le fonti di altro
     * tipo, quelle di una regione non più installata o di una sezione che non c'è più. Si cerca nella regione della
     * conversazione ripresa, altrimenti in [regionId].
     */
    suspend fun resolveGuideSources(regionId: String, citations: List<String>, answer: String): Map<String, GuideSourceTarget> {
        if (_uiState.value.readOnlyRegion != null) return emptyMap()
        return runCatchingCancellable {
            guideCitationResolver.resolveAll(conversation.regionId ?: regionId, citations, answer)
        }.getOrDefault(emptyMap())
    }

    // Richieste "portami a ..." per il Navigatore: un evento solo, consumato da chi apre la scheda.
    private val _navigationRequests = Channel<NavigationRequest>(Channel.BUFFERED)
    val navigationRequests: Flow<NavigationRequest> = _navigationRequests.receiveAsFlow()

    fun ask(regionId: String) {
        // Con una foto allegata si offre di nuovo il download; senza, la domanda parte con lo stato riletto.
        if (_uiState.value.lostMmproj(modelManager.isMmprojDownloaded(aiSettingsStore.selectedModelDefinition()))) {
            mmprojDownload.refresh()
            if (_uiState.value.attachedPhoto != null) return mmprojDownload.offer()
        }
        askNow(regionId)
    }

    private fun askNow(regionId: String) {
        val state = _uiState.value
        val question = state.question.trim()
        if (state.isPreparingPhoto || state.startingTurn(question) == null || handledOnDevice(question, regionId)) return
        // Il consenso letto dalle impostazioni, non dallo stato: le Impostazioni hanno un loro ViewModel, e "Invia le foto
        // al servizio" spento li' vale anche qui.
        if (_uiState.awaitsPhotoConsent(aiSettingsStore.sendsPhotos())) return

        resumeJob?.cancel()
        forecastJob?.cancel()
        // Con un testo selezionato ogni domanda sta da sola: un seguito si unirebbe a quella prima, senza il suo testo.
        val previous = if (state.selectedText != null) null else conversation.previousQuestion(state.mode)
        val photo = state.photoForQuestion(followUp = previous != null, consented = state.photoConsented(aiSettingsStore.sendsPhotos()))
        val attached = state.photoToSend(state.attachedPhoto)
        // Una conversazione ripresa resta nella sua regione, anche aperta dalla scheda IA di un'altra.
        val region = conversation.regionId ?: regionId
        // Subito, prima di ogni attesa: un secondo tocco su Invia trova la domanda gia' in corso.
        _uiState.update { it.startingTurn(question)?.copy(attachedPhoto = null, askedPhoto = attached?.askedWith(question) ?: it.askedPhoto) ?: it }
        // Il riquadro della domanda precedente e' un figlio del suo lavoro: va fermato, o sovrascriverebbe quello nuovo.
        askJob?.cancel()
        askedPhotoInFlight = attached
        askJob = viewModelScope.launch {
            // Pericolo per la vita: solo i numeri da chiamare. Il modello non aiuta e puo' inventare consigli medici.
            if (isLifeThreatening(question)) {
                _uiState.showEmergencyCard(emergencyCards, region, question, endsAnswer = true)
                return@launch
            }
            // Accanto alla ricerca e al modello, non prima: le allerte di una domanda su una catastrofe arrivano da
            // piu' fonti in rete, e il numero da chiamare non aspetta la risposta.
            launch { _uiState.showEmergencyCard(emergencyCards, region, question) }
            val answered = collectAnswer(region, question, state.mode, previous, photo) { answer ->
                // Dal foglio "Chiedi all'assistente" niente cronologia: domanda e risposta restano nel foglio.
                conversation.onAnswered(state.mode, region, state.selectedModelId, question, answer, save = state.selectedText == null, withPhoto = photo != null)
            }
            askedPhotoInFlight = null
            // Senza risposta la foto torna allegata: un turno fallito non e' un seguito, e la domanda dopo la perderebbe.
            if (!answered) restorePhoto(attached)
        }
    }

    /**
     * "Aggiorna le previsioni": rifa la domanda in fondo con le previsioni scaricate di nuovo, e la risposta nuova prende
     * il posto di quella vecchia, anche nella cronologia. Solo dopo WEATHER_MIN_REFRESH_MILLIS ([AiUiState.canRefreshForecast]).
     */
    fun refreshForecast(regionId: String) {
        val state = _uiState.value
        val asked = state.askedQuestion ?: return
        val answer = state.answer?.takeIf { state.canRefreshForecast && !state.isThinking } ?: return
        val region = conversation.regionId ?: regionId
        askedPhotoInFlight = null
        askJob = viewModelScope.launch {
            _uiState.update {
                it.copy(isThinking = true, errorMessage = null, canRefreshForecast = false, answer = null, answerCredit = it.currentModelCredit(), streamingText = "")
            }
            // La domanda gia' unita a quella prima se era un seguito (followUpQuestion): non c'e' un seguito da risolvere.
            // Con un modello con la cronologia vera il prompt ha la domanda scritta (refreshOf) e i turni prima di questo, che e' sostituito.
            collectAnswer(region, answer.question ?: asked, state.mode, previous = null, photo = state.photoToSend(state.askedPhoto)?.takeIf { state.photoConsented(aiSettingsStore.sendsPhotos()) }, refreshOf = asked) { refreshed ->
                conversation.onReplaced(region, state.selectedModelId, asked, refreshed)
            }
        }
    }

    private fun restorePhoto(attached: AttachedPhoto?) {
        if (attached != null) _uiState.update { if (it.attachedPhoto == null) it.copy(attachedPhoto = attached) else it }
    }

    // La risposta in arrivo nella schermata; [onDone] la registra nella conversazione. Falso se la risposta non e' arrivata.
    private suspend fun collectAnswer(region: String, question: String, mode: AiEngineMode, previous: String?, photo: AttachedPhoto?, refreshOf: String? = null, onDone: (AssistantAnswer) -> Unit): Boolean =
        try {
            answerKeepAlive.during {
                travelAssistant.ask(region, question, mode, previous, _uiState.value.selectedText?.text, photo?.jpeg, modelManager.mmprojFile(aiSettingsStore.selectedModelDefinition()), conversation.modelHistory(replacingLast = refreshOf != null), refreshOf ?: question).collect { progress ->
                    when (progress) {
                        is AssistantProgress.Partial -> _uiState.update { it.copy(streamingText = progress.text) }
                        is AssistantProgress.ModelSwitched -> _uiState.update { it.switchedModel(progress) }
                        is AssistantProgress.Done -> {
                            _uiState.update { it.copy(isThinking = false, streamingText = "", answer = progress.answer) }
                            onDone(progress.answer)
                            watchForecast(progress.answer)
                        }
                    }
                }
            }
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Errore a meta': il parziale si scarta, come l'errore sostituisce la risposta nella UI. Senza risposta
            // visibile nemmeno la base dei seguiti. Nel log il motore e il tipo d'errore con il messaggio (codice HTTP), mai
            // domanda o chiave: il messaggio di un JSON non valido riporterebbe un pezzo della risposta, che puo' citare la nota.
            val detail = if (error is SerializationException) "" else ": ${error.message}"
            Log.w(TAG, "Risposta non riuscita ($mode): ${error.javaClass.name}$detail")
            conversation.onFailed()
            _uiState.update { it.copy(isThinking = false, streamingText = "", errorMessage = askErrorMessage(error), notice = null, quota = onlineQuota.quotaNotice(error, it, System.currentTimeMillis())) }
            false
        }

    /**
     * Riconosciuti sul dispositivo con regole, anche con il motore online, e mai mandati al modello: "/model" e le
     * richieste "portami a ..." (destinazione e posizione non escono mai). Non sono domande: niente turno.
     */
    private fun handledOnDevice(question: String, regionId: String): Boolean {
        val command = parseModelCommand(question)
        // Nel foglio del testo selezionato nessuno apre il Navigatore: "portami a ..." resta una domanda.
        val navigation = if (command == null && _uiState.value.selectedText == null) parseNavigationRequest(question) else null
        when {
            command != null -> {
                // Con un nome vale come il pulsante: dopo la quota finita rifa' la domanda.
                val (notice, choice) = _uiState.value.let { it.modelCommandNotice(command, onlineQuota.exhaustedModels(it, System.currentTimeMillis())) }
                _uiState.update { it.copy(question = "", notice = notice) }
                choice?.let { onModelChoice(it, regionId) }
            }
            navigation != null -> {
                _uiState.update { it.copy(question = "", errorMessage = null) }
                _navigationRequests.trySend(navigation)
            }
        }
        return command != null || navigation != null
    }

    /**
     * Un pulsante di un messaggio dell'app: sceglie il modello e, dopo la quota finita, rifa' la domanda rimasta senza
     * risposta.
     */
    fun onModelChoice(choice: ModelChoice, regionId: String) {
        val retry = _uiState.value.takeUnless { it.isThinking }?.questionToRetry() ?: return
        val photo = _uiState.value.lastQuestionPhoto
        applyChoice(choice)
        _uiState.update { if (retry.isEmpty()) it.copy(notice = ChatNotice.ModelChosen(choice)) else it.copy(question = retry, attachedPhoto = photo) }
        if (retry.isNotEmpty()) ask(regionId)
    }

    // Il cambio di motore chiude la conversazione aperta (applyMode), come dalle impostazioni.
    private fun applyChoice(choice: ModelChoice) {
        choice.onlineSetting()?.let(::onOnlineModelChanged)
        choice.engineMode().takeIf { it != _uiState.value.mode }?.let(::onModeChanged)
    }

    // Accende "Aggiorna le previsioni" quando le previsioni della risposta superano il limite per luogo.
    private var forecastJob: Job? = null

    private fun watchForecast(answer: AssistantAnswer) {
        forecastJob?.cancel()
        val updatedAt = answer.forecast?.result?.updatedAtMillis ?: return
        forecastJob = viewModelScope.launch {
            delay(forecastRefreshDelayMillis(updatedAt, System.currentTimeMillis()))
            _uiState.update { it.copy(canRefreshForecast = true) }
        }
    }

    // La domanda in corso (generazione o richiesta online).
    private var askJob: Job? = null

    // La foto allegata alla domanda in corso: "Ferma" la rimette nel campo, come dopo un errore.
    private var askedPhotoInFlight: AttachedPhoto? = null

    // "Ferma" della notifica: interrompe solo la risposta di questo ViewModel, se c'e', e la segna come non riuscita.
    // Turni precedenti e conversazione restano; gli altri ViewModel (il servizio e' unico) non hanno niente da fermare.
    private fun stopAnswer() {
        val job = askJob?.takeIf { it.isActive } ?: return
        job.cancel()
        askJob = null
        restorePhoto(askedPhotoInFlight)
        askedPhotoInFlight = null
        forecastJob?.cancel()
        conversation.onFailed()
        _uiState.update { it.copy(isThinking = false, streamingText = "", canRefreshForecast = false) }
    }

    /** Chiude la conversazione aperta (si archivia) e svuota la schermata per una nuova. */
    fun newConversation() {
        cancelAsk()
        _uiState.update { it.copy(askedQuestion = null, emergencyCard = null, answer = null, errorMessage = null, notice = null) }
    }

    /**
     * Interrompe la domanda in corso, se c'e': chi la chiama sta per azzerare o cambiare la risposta, e
     * senza questo il testo parziale (o la risposta finale) ricomparirebbe dopo. Con la risposta finisce anche
     * la conversazione: un seguito non si riferisce a una risposta che non si vede piu'.
     */
    private fun cancelAsk() {
        resumeJob?.cancel()
        askJob?.cancel()
        askJob = null
        forecastJob?.cancel()
        conversation.end()
        _uiState.update {
            it.copy(
                isThinking = false,
                streamingText = "",
                earlierTurns = emptyList(),
                askedPhoto = null,
                readOnlyRegion = null,
                showsSavedContent = false,
                canRefreshForecast = false,
            )
        }
    }

    // La cronologia sbloccata: vive solo mentre la cronologia e' aperta.
    private var historyReader: HistoryReader? = null

    // Ogni apertura e chiusura della cronologia ne fa una nuova: un lavoro di quella prima non ne cambia piu' lo stato.
    private var historySession = 0

    // La ripresa in corso: una domanda o la fine della conversazione la annullano.
    private var resumeJob: Job? = null

    // La ricerca in corso nella cronologia.
    private var searchJob: Job? = null

    /** Apre la cronologia: senza biometria spiega perche' non c'e', altrimenti prepara lo sblocco. */
    fun openHistory() {
        dropHistoryReader()
        val session = ++historySession
        if (!historyAvailability.isAvailable()) {
            _uiState.update { it.copy(history = HistoryUiState.Unavailable) }
            return
        }
        _uiState.update { it.copy(history = HistoryUiState.Loading, historyDeleteFailed = false) }
        viewModelScope.launch {
            // Errore del Keystore (ProviderException): niente prompt, resta "Sblocca" per riprovare.
            val unlock = runCatchingCancellable { conversationRepository.prepareUnlock() }.getOrNull()
            val history = when (unlock) {
                null -> HistoryUiState.Locked(cipher = null)
                HistoryKeys.Unlock.Empty -> HistoryUiState.Unlocked(emptyList())
                HistoryKeys.Unlock.Invalidated -> HistoryUiState.Invalidated
                is HistoryKeys.Unlock.Ready -> HistoryUiState.Locked(unlock.cipher)
            }
            updateHistory(session, history)
        }
    }

    /** Biometria riuscita: [authenticatedCipher] e' il Cipher del CryptoObject restituito dal BiometricPrompt. */
    fun onHistoryUnlocked(authenticatedCipher: Cipher) {
        val session = historySession
        updateHistory(session, HistoryUiState.Loading)
        viewModelScope.launch {
            val reader = try {
                conversationRepository.completeUnlock(authenticatedCipher)
            } catch (error: CancellationException) {
                throw error
            } catch (_: HistoryUnreadableException) {
                // Chiave del Keystore cambiata o dati rovinati: riprovare darebbe lo stesso errore.
                updateHistory(session, HistoryUiState.Invalidated)
                return@launch
            } catch (_: Exception) {
                // Errore del Keystore: si puo' riprovare.
                updateHistory(session, HistoryUiState.Locked(cipher = null))
                return@launch
            }
            // Cronologia chiusa (o riaperta) durante lo sblocco: la chiave non resta in memoria.
            if (session != historySession || _uiState.value.history == null) return@launch
            historyReader = reader
            showHistoryList(session, reader)
        }
    }

    fun closeHistory() {
        dropHistoryReader()
        historySession++
        _uiState.update { it.copy(history = null, historyDeleteFailed = false) }
    }

    // Il lettore e l'indice di ricerca (testi in chiaro) vivono solo con la cronologia aperta.
    private fun dropHistoryReader() {
        historyReader = null
        searchJob?.cancel()
        conversationRepository.closeSearch()
    }

    /** Cerca [query] nelle conversazioni della cronologia sbloccata; una ricerca nuova annulla quella in corso. */
    fun searchHistory(query: String) {
        val reader = historyReader ?: return
        val session = historySession
        searchJob?.cancel()
        updateUnlocked(session) { it.copy(query = query, results = if (query.isBlank()) null else it.results, searchFailed = false) }
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            var failed = false
            val results = conversationRepository.searchOrNull(reader, query) {
                logSearchFailure(it)
                failed = true
            }
            updateUnlocked(session) { if (it.query == query) it.withSearch(results, failed) else it }
        }
    }

    /**
     * Riprende una conversazione della cronologia al posto di quella aperta: i suoi turni tornano sulla schermata e la
     * domanda dopo la continua. Se non c'e' piu', la conversazione aperta resta com'e'.
     */
    fun resumeConversation(id: String) {
        val reader = historyReader ?: return
        resumeJob?.cancel()
        resumeJob = viewModelScope.launch {
            val resumed = conversation.resume(reader, id)
            closeHistory()
            if (resumed == null) return@launch
            askJob?.cancel()
            askJob = null
            val shown = resumed.turns.map { turn ->
                ShownTurn(
                    turn.askedQuestion,
                    turn.toAnswer(),
                    onDeviceModelCredit(turn.modelId),
                )
            }
            _uiState.update {
                it.copy(
                    isThinking = false,
                    streamingText = "",
                    earlierTurns = shown.dropLast(1),
                    askedPhoto = null,
                    askedQuestion = shown.lastOrNull()?.askedQuestion,
                    emergencyCard = null,
                    answer = shown.lastOrNull()?.answer,
                    answerCredit = shown.lastOrNull()?.credit,
                    errorMessage = null,
                    readOnlyRegion = conversation.readOnlyRegionName,
                    showsSavedContent = conversation.showsSavedContent,
                )
            }
        }
    }

    /** Cancella una conversazione dalla cronologia; se e' quella aperta, la schermata si svuota. */
    fun deleteConversation(id: String) {
        val reader = historyReader ?: return
        val session = historySession
        if (conversation.shownId == id) newConversation()
        viewModelScope.launch {
            if (deleteOrReport { conversationRepository.delete(id) }) showHistoryList(session, reader)
        }
    }

    /** Cancella tutta la cronologia, senza sblocco (Impostazioni, o cronologia non piu' leggibile). */
    fun deleteHistory() {
        val session = historySession
        newConversation()
        viewModelScope.launch {
            if (deleteOrReport { conversationRepository.deleteAll() }) updateHistory(session, HistoryUiState.Unlocked(emptyList()))
        }
    }

    // Esegue una cancellazione; se non riesce lo segna nello stato (la cronologia resta com'e') e restituisce false.
    private suspend fun deleteOrReport(delete: suspend () -> Unit): Boolean {
        _uiState.update { it.copy(historyDeleteFailed = false) }
        return try {
            delete()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            _uiState.update { it.copy(historyDeleteFailed = true) }
            false
        }
    }

    // Dopo una cancellazione l'elenco si rilegge e la ricerca in corso si rifa' con la query di adesso.
    private suspend fun showHistoryList(session: Int, reader: HistoryReader) {
        val conversations = conversationRepository.list(reader)
        val ids = conversations.mapTo(HashSet()) { it.id }
        _uiState.update {
            val history = it.history
            if (session != historySession || history == null) {
                it
            } else {
                // I risultati di una conversazione cancellata escono subito, senza aspettare la ricerca rifatta.
                val unlocked = (history as? HistoryUiState.Unlocked)?.let { current ->
                    current.copy(conversations = conversations, results = current.results?.filter { r -> r.conversation.id in ids })
                }
                it.copy(history = unlocked ?: HistoryUiState.Unlocked(conversations))
            }
        }
        searchHistory((_uiState.value.history as? HistoryUiState.Unlocked)?.query.orEmpty())
    }

    private fun updateUnlocked(session: Int, transform: (HistoryUiState.Unlocked) -> HistoryUiState.Unlocked) {
        _uiState.update {
            val history = it.history
            if (session != historySession || history !is HistoryUiState.Unlocked) it else it.copy(history = transform(history))
        }
    }

    private fun updateHistory(session: Int, history: HistoryUiState) {
        _uiState.update { if (session != historySession || it.history == null) it else it.copy(history = history) }
    }

    override fun onCleared() {
        conversationRepository.closeSearch()
        conversation.end()
    }
}

/**
 * Emette quando le conversazioni salvate passano da qualcuna a zero mentre [shown] dice che la schermata ne mostra una
 * salvata. Il primo valore e' solo il punto di partenza: all'avvio e per una conversazione appena cominciata (ancora
 * non scritta) un conteggio a zero non e' uno svuotamento.
 */
internal fun historyEmptied(counts: Flow<Int>, shown: () -> Boolean): Flow<Unit> = flow {
    var previous: Int? = null
    counts.collect { count ->
        val before = previous
        previous = count
        if ((before ?: 0) > 0 && count == 0 && shown()) emit(Unit)
    }
}

private const val TAG = "AiAssistant"

/** Quanto manca perche' le previsioni scaricate a [updatedAtMillis] si possano riscaricare; 0 se si puo' gia'. */
internal fun forecastRefreshDelayMillis(updatedAtMillis: Long, nowMillis: Long): Long =
    (updatedAtMillis + WEATHER_MIN_REFRESH_MILLIS - nowMillis).coerceAtLeast(0)

/**
 * Lo stato all'invio di [question], o null se la domanda non puo' partire: vuota, con un'altra in corso o in una
 * conversazione aperta in sola lettura. Il turno concluso sale sopra la domanda nuova.
 */
internal fun AiUiState.startingTurn(question: String): AiUiState? {
    if (question.isBlank() || isThinking || readOnlyRegion != null) return null
    val done = askedQuestion?.let { asked -> answer?.let { ShownTurn(asked, it, answerCredit, lastQuestionPhoto) } }
    return copy(
        answerCredit = currentModelCredit(),
        isThinking = true,
        errorMessage = null,
        notice = null,
        earlierTurns = earlierTurns + listOfNotNull(done),
        askedQuestion = question,
        emergencyCard = null,
        canRefreshForecast = false,
        question = "",
        answer = null,
        streamingText = "",
    )
}

/** Lo stato col riquadro [card], se la domanda mostrata e' ancora [question]: un riquadro in ritardo non sostituisce quello di un'altra. */
internal fun AiUiState.withEmergencyCard(question: String, card: EmergencyCardState): AiUiState =
    if (askedQuestion == question) copy(emergencyCard = card) else this

// Il riquadro d'emergenza di [question]: i numeri subito, le allerte quando arrivano. Con [endsAnswer] (pericolo per la
// vita) il riquadro e' tutta la risposta: compare anche senza numeri e chiude l'attesa.
private suspend fun MutableStateFlow<AiUiState>.showEmergencyCard(
    cards: EmergencyCardProvider,
    region: String,
    question: String,
    endsAnswer: Boolean = false,
) {
    val numbers = cards.numbersFor(region, question)
    if (endsAnswer) {
        update { it.withEmergencyCard(question, EmergencyCardState(numbers)).copy(isThinking = false) }
    } else if (numbers != null) {
        update { it.withEmergencyCard(question, EmergencyCardState(numbers)) }
    }
    val alerts = cards.alertsFor(region, question) ?: return
    update { it.withEmergencyCard(question, EmergencyCardState(numbers, alerts)) }
}

/**
 * Messaggio per un errore di [AiAssistantViewModel.ask]: gli errori online riconosciuti e i modelli sul dispositivo che non
 * si caricano (file rovinato, memoria, architettura) hanno il loro, il resto quello generico.
 */
@StringRes
internal fun askErrorMessage(error: Exception): Int = when (error) {
    is OnlineModelNotFoundException -> R.string.ai_error_model
    is OnlineApiKeyRejectedException -> R.string.ai_error_key_rejected
    is OnlineCreditExhaustedException -> R.string.ai_error_credit
    is OnlineDailyQuotaException -> R.string.ai_error_daily_quota
    is OnlineServiceBusyException -> R.string.ai_error_busy
    is OnlineAnswerInterruptedException -> R.string.ai_error_interrupted
    is OnlineAnswerWrongLanguageException -> R.string.ai_error_wrong_language
    is OnlineAnswerEmptyException -> R.string.ai_error_empty_answer
    is UnsupportedArchitectureException -> R.string.ai_error_model_architecture
    is ModelLoadException -> modelLoadErrorMessage(error.reason)
    else -> R.string.ai_error_answer
}

/**
 * Lunghezza massima della domanda: circa il doppio della domanda piu' lunga dei dataset di addestramento (165 caratteri),
 * abbastanza per una domanda dettata con i dettagli. Un testo incollato piu' lungo rallenta la risposta e la peggiora:
 * i modelli non hanno mai visto domande cosi', e una domanda di seguito si unisce alla precedente.
 */
internal const val MAX_QUESTION_CHARS = 300

/** Da quanti caratteri il campo della domanda mostra il contatore. */
internal const val QUESTION_COUNTER_FROM = 250

/** [value] entro [MAX_QUESTION_CHARS], senza spezzare un carattere fatto di due unita' (un'emoji). */
internal fun limitedQuestion(value: String): String = cutWithoutSplitting(value, MAX_QUESTION_CHARS)

/** [value] entro [max] unita', senza spezzare un carattere fatto di due. */
internal fun cutWithoutSplitting(value: String, max: Int): String {
    if (value.length <= max) return value
    val end = if (Character.isHighSurrogate(value[max - 1])) max - 1 else max
    return value.take(end)
}
