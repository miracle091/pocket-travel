package com.pockettravel.feature.ai

import android.content.Context
import android.content.res.Configuration
import android.location.Location
import com.pockettravel.core.data.CarRoute
import com.pockettravel.core.data.CarRouteCalculator
import com.pockettravel.core.data.CityRepository
import com.pockettravel.core.data.CitySection
import com.pockettravel.core.data.ConversationTurn
import com.pockettravel.core.data.DefaultDispatcher
import com.pockettravel.core.data.EmergencyNumbers
import com.pockettravel.core.data.EmergencyNumbersRepository
import com.pockettravel.core.data.FtsCorpusStats
import com.pockettravel.core.data.FtsMatchInfo
import com.pockettravel.core.data.GENERAL_GUIDE_REGION_ID
import com.pockettravel.core.data.GuideCategory
import com.pockettravel.core.data.GuideRepository
import com.pockettravel.core.data.GuideSection
import com.pockettravel.core.data.GuideSourceSite
import com.pockettravel.core.data.GuideTerm
import com.pockettravel.core.data.GuideTermRepository
import com.pockettravel.core.data.LastKnownPosition
import com.pockettravel.core.data.NationalityPreferences
import com.pockettravel.core.data.Note
import com.pockettravel.core.data.NoteRepository
import com.pockettravel.core.data.Poi
import com.pockettravel.core.data.PoiRepository
import com.pockettravel.core.data.RegionRepository
import com.pockettravel.core.data.TransitBoard
import com.pockettravel.core.data.TransitMode
import com.pockettravel.core.data.TransitRepository
import com.pockettravel.core.data.bm25Score
import com.pockettravel.core.data.currentGuidesLanguage
import com.pockettravel.core.data.db.CityCoordinates
import com.pockettravel.core.data.displayName
import com.pockettravel.core.data.guideCategoryOrNull
import com.pockettravel.core.data.guideSourceSiteOf
import com.pockettravel.core.data.guideSourceUrlWithoutAudience
import com.pockettravel.core.data.isGuideSectionFor
import com.pockettravel.core.data.officialSourceFor
import com.pockettravel.core.data.poiCategory
import com.pockettravel.core.data.termLinks
import com.pockettravel.core.data.urlFor
import com.pockettravel.core.data.vaccination.Trip
import com.pockettravel.core.data.vaccination.TripPurpose
import com.pockettravel.core.data.vaccination.VaccinationPreferences
import com.pockettravel.core.data.vaccination.VaccinationRepository
import com.pockettravel.core.data.vaccination.toSummaryText
import com.pockettravel.core.poi.PoiCategory
import com.pockettravel.core.ui.PlaceWeather
import com.pockettravel.core.ui.label
import com.pockettravel.feature.ai.llamacpp.HistoryTurn
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.Normalizer
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class AssistantAnswer(
    val text: String,
    val sourceCitations: List<String>,
    val showOfficialSourceBanner: Boolean,
    val officialSourceUrl: String? = null,
    // La domanda a cui risponde, con quella prima se era un seguito (followUpQuestion): la base del seguito dopo.
    val question: String? = null,
    // Citta' e nazione nominate nella domanda: lo stato della conversazione.
    val cities: List<String> = emptyList(),
    val destination: String? = null,
    // Le previsioni nel contesto, mostrate nel riquadro meteo sotto la risposta; null senza. Non si salvano nella cronologia.
    val forecast: PlaceWeather? = null,
    // I termini locali delle sezioni citate, toccabili nel testo della risposta. Non si salvano nella cronologia.
    val terms: List<GuideTerm> = emptyList(),
    // Online: il controllo sulla risposta ha tolto o segnato link o numeri che non vengono dalle guide. Non si salva nella cronologia.
    val partsChanged: Boolean = false,
    // Le categorie che la guida del luogo ha e la risposta non ha citato, per le domande suggerite sotto di lei. Si salvano
    // nella cronologia (ConversationTurn) e tornano alla ripresa.
    val suggestedQuestionCategories: List<GuideCategory> = emptyList(),
)

/** La risposta di un turno ripreso dalla cronologia, con citta', destinazione e argomenti delle domande suggerite. */
internal fun ConversationTurn.toAnswer() = AssistantAnswer(
    answer, citations, showOfficialSourceBanner, officialSourceUrl, question,
    cities = cities,
    destination = destination,
    suggestedQuestionCategories = suggestedQuestionCategories.mapNotNull(::guideCategoryOrNull),
)

/** Avanzamento di una risposta: il testo scritto finora, poi la risposta definitiva. */
sealed interface AssistantProgress {
    data class Partial(val text: String) : AssistantProgress
    data class Done(val answer: AssistantAnswer) : AssistantProgress

    /** Online in Automatico: la quota giornaliera di [from] e' finita (torna a [resetAtMillis]), risponde [to]. */
    data class ModelSwitched(val from: String, val to: String, val resetAtMillis: Long, val daily: Boolean = true) : AssistantProgress
}

/**
 * Orchestrazione dell'assistente nei due motori: "Sul dispositivo" usa la scelta del contesto sulle
 * guide della nazione e delle città in region.db (ricerca full-text come CONTESTO del prompt sul dispositivo),
 * più la nota personale più pertinente se ce n'è una e, per le domande su cosa c'è "qui vicino" o sui mezzi
 * pubblici, i POI e le prossime partenze attorno all'ultima posizione nota, e per la distanza tra due citta' quella
 * calcolata dalle coordinate (e su strada con la rete stradale scaricata); "Online" invia la domanda e lo stesso
 * contesto a un servizio esterno con la chiave personale dell'utente, un blocco per sezione citato nella risposta
 * (buildOnlineContext); nota, POI vicini, mezzi pubblici, citta' delle previsioni dalla posizione,
 * vaccinazioni e sezioni per nazionalita' solo con l'interruttore "Invia dati personali al servizio". Con entrambi i motori, le sezioni trovate su dogane, salute o sicurezza
 * attivano il banner "Verifica sempre sulla fonte ufficiale" con link diretto alla fonte pertinente.
 */
class TravelAssistant @Inject constructor(
    private val guideRepository: GuideRepository,
    private val guideTermRepository: GuideTermRepository,
    private val cityRepository: CityRepository,
    private val noteRepository: NoteRepository,
    private val engine: OnDeviceLlmEngine,
    private val onlineLlmClient: OnlineLlmClient,
    private val onlineModelCatalog: OnlineModelCatalog,
    private val onlineQuota: OnlineQuotaTracker,
    private val aiSettingsStore: AiSettingsStore,
    private val nationalityPreferences: NationalityPreferences,
    private val regionRepository: RegionRepository,
    private val vaccinationRepository: VaccinationRepository,
    private val vaccinationPreferences: VaccinationPreferences,
    private val emergencyNumbersRepository: EmergencyNumbersRepository,
    private val poiRepository: PoiRepository,
    private val lastKnownPosition: LastKnownPosition,
    private val transitRepository: TransitRepository,
    private val carRouteCalculator: CarRouteCalculator,
    @param:ApplicationContext private val context: Context,
    private val wordListsOverride: WordListsOverride,
    private val forecastSections: ForecastSections,
    private val alertsSections: AlertsSections,
    @DefaultDispatcher private val defaultDispatcher: CoroutineDispatcher,
) {
    /**
     * La risposta come flusso, con i due motori: una serie di [AssistantProgress.Partial] (testo accumulato, al massimo
     * uno ogni PARTIAL_INTERVAL_MS) e in fondo [AssistantProgress.Done] con citazioni e banner.
     * Gli errori escono dal flusso (anche a meta': il chiamante decide che farne del parziale); la cancellazione
     * del collector ferma la generazione. Se [askedQuestion] e' il seguito di [previousQuestion] (resolveQuestion), ricerca e
     * prompt usano le due unite (followUpQuestion): i modelli sono addestrati su un turno solo. Il [selectedText] di un'altra
     * app e' il contesto sul dispositivo; online va in testa al contesto e sostituisce la domanda nella ricerca delle sezioni.
     * [photo]: un JPEG gia' pulito (preparePhoto), solo ai modelli che accettano foto; sul dispositivo va al modello con
     * il suo [mmproj].
     * [history]: i turni di prima della conversazione (domanda come scritta e risposta). Solo con un modello con
     * [LlmModelDefinition.historyInContext], sul dispositivo e senza foto ne' testo selezionato, restano nel contesto del modello e
     * la domanda del prompt e' quella scritta ([typedQuestion], o [askedQuestion]) e non l'unione con quella prima, che serve
     * solo alla ricerca; per gli altri modelli [history] non conta.
     */
    fun ask(
        regionId: String,
        askedQuestion: String,
        mode: AiEngineMode,
        previousQuestion: String? = null,
        selectedText: String? = null,
        photo: ByteArray? = null,
        mmproj: File? = null,
        history: List<HistoryTurn> = emptyList(),
        typedQuestion: String = askedQuestion,
    ): Flow<AssistantProgress> = flow {
        // Lingua dell'interfaccia: prompt, testo di ripiego e citazioni (le guide installate la seguono).
        val language = currentGuidesLanguage()
        val cityNames = cityRepository.cityNamesFor(regionId)
        // Nota, posizione, partenza e nazionalita' escono dal telefono solo con il consenso (interruttore nelle impostazioni dell'assistente).
        val sharePersonal = mode == AiEngineMode.ON_DEVICE || aiSettingsStore.sharesPersonalData()
        // Senza consenso, online niente sezioni scelte per nazionalita' (#for-nationality): ne rivelerebbero una.
        val nationality = nationalityPreferences.nationality.value.takeIf { sharePersonal }
        val question = resolveQuestion(regionId, askedQuestion, previousQuestion, cityNames, language, nationality)
        // Online, con un testo selezionato le sezioni si cercano con il testo, entro il limite della domanda: "Cosa significa?"
        // da sola trovava sezioni a caso. Sul dispositivo il contesto e' solo il testo (planOnDevice): nessuna sezione.
        val searched = searchedText(question, selectedText)
        // Le citta' nominate nella domanda: le sezioni delle citta' candidate sono solo le loro (due per "quanto dista X da Y").
        val cities = namedCities(searched, cityNames, language)
        val city = cities.singleOrNull()
        val askedGroups = questionGroups(searched)
        // Sul dispositivo, quando le liste di parole non riconoscono la categoria, la sceglie il modello (modelQuestionCategory).
        val modelPicks = modelPicksCategory(mode, selectedText) && wordListsOverride.enabled() && askedGroups.isEmpty()
        val modelGroups = if (modelPicks) setOfNotNull(modelQuestionCategory(engine, question, language)) else emptySet()
        val search = searchSections(regionId, searched, cities, language, askedGroups, modelGroups, if (mode == AiEngineMode.ONLINE) ONLINE_MAX_SECTIONS else MAX_SECTIONS, nationality)
        val sections = if (selectedTextOnly(mode, selectedText)) emptyList() else search.sections
        val regulatedMatch = sections.firstOrNull { !it.fromGeneralGuide && it.isRegulatedTopic() }
        // Per Viaggiare Sicuri il banner apre la pagina della nazione nominata nella domanda, o di quella della regione.
        val destination = regulatedMatch?.let { search.country?.code ?: regionRepository.installed(regionId)?.countryCode }
        // Con la rete (o un'ultima risposta ancora valida), le previsioni per le domande di previsione, in entrambi i motori.
        // Previsioni, allerte della regione (domande su una catastrofe) e percorso in auto tra due citta' nominate sono
        // indipendenti e ognuno ha la sua attesa: si calcolano insieme, non uno dopo l'altro.
        val (forecast, alerts, distance) = coroutineScope {
            val forecastJob = async {
                forecastSections.forQuestion(
                    ForecastQuery(
                        regionId, question, previousQuestion, modelGroups, cities, cityNames, search.country != null, language,
                        usePosition = sharePersonal,
                    ),
                )
            }
            val alertsJob = async { alertsSections.forQuestion(regionId, question, language) }
            val distanceJob = async { cityDistanceSection(regionId, cities, question, language) }
            Triple(forecastJob.await(), alertsJob.await(), distanceJob.await())
        }

        val contextSections = contextSections(regionId, searched, language, search, listOfNotNull(forecast?.section, alerts), distance, personalSections(sharePersonal, selectedText))
        val guideCategories = guideCategoriesFor(cityRepository, guideRepository, regionId, cities.firstOrNull())
        val withSource = { answer: AssistantAnswer ->
            answer.copy(
                question = question,
                cities = cities,
                destination = search.country?.name,
                showOfficialSourceBanner = regulatedMatch != null,
                officialSourceUrl = regulatedMatch?.let { officialSourceFor(it.category, nationalityPreferences.nationality.value)?.forLanguage(language)?.urlFor(destination) },
                forecast = forecast?.weather,
            ).withCited(contextSections, search.terms, guideCategories)
        }
        val focus = focusStems(search.baseQuery, city)
        when (mode) {
            AiEngineMode.ON_DEVICE -> {
                val input = photoInput(photo, mmproj)
                val modelHistory = historyForModel(aiSettingsStore.selectedModelDefinition(), history, withPhoto = input != null, selectedText = selectedText)
                val plan = planOnDevice(question, contextSections, language, focus, selectedText, withPhoto = input != null, history = modelHistory, typedQuestion = typedQuestion)
                var text = ""
                engine.generateStream(plan.prompt, input, modelHistory).accumulated(PARTIAL_INTERVAL_MS).collect {
                    text = it
                    emit(AssistantProgress.Partial(withoutPartialMarkup(it)))
                }
                // Come online: una risposta vuota e' un errore, non va mostrata ne' salvata in cronologia.
                if (text.isBlank()) error("Il modello sul dispositivo non ha generato una risposta")
                emit(AssistantProgress.Done(withSource(AssistantAnswer(text, plan.citations, showOfficialSourceBanner = false)).forPhoto(input != null)))
            }
            AiEngineMode.ONLINE -> emitAll(askOnline(question, language, contextSections, focus, sharePersonal, selectedText, photo).progress(withSource))
        }
        // Nomi da riconoscere, query e paragrafi da normalizzare: lavoro di CPU fuori dal main thread del chiamante.
    }.flowOn(defaultDispatcher)

    /**
     * Lo stesso contesto per i due motori: [leading] (previsioni e allerte), le sezioni calcolate e quelle della ricerca.
     * I POI vicini e i mezzi pubblici vengono dalla posizione esatta, le vaccinazioni dalla partenza o dalla nazionalita':
     * solo con [sharePersonal].
     */
    private suspend fun contextSections(
        regionId: String,
        question: String,
        language: String,
        search: SectionSearch,
        leading: List<AssistantSection>,
        distance: AssistantSection?,
        sharePersonal: Boolean,
    ): List<AssistantSection> {
        val emergency = emergencySection(search.country?.regionIds?.first() ?: regionId, question, language)
        return leading + listOfNotNull(
            distance,
            if (sharePersonal) vaccinationSection(regionId, question, language, search.country) else null,
            emergency,
            if (sharePersonal) nearbyPoiSection(regionId, question, language) else null,
            if (sharePersonal) transitSection(regionId, question, language) else null,
        ) + (emergency?.let { withoutEmergencyLine(search.sections, it.body) } ?: search.sections)
    }

    /**
     * La domanda da cercare e da mandare al modello: [question] unita a [previous] (followUpQuestion) se ne e' il
     * seguito, cioe' se comincia come un seguito (isFollowUpQuestion) oppure non nomina citta' e la ricerca nelle
     * guide non trova niente con le sue parole.
     */
    private suspend fun resolveQuestion(
        regionId: String,
        question: String,
        previous: String?,
        cityNames: List<String>,
        language: String,
        nationality: String?,
    ): String {
        if (previous == null) return question
        val followUp = isFollowUpQuestion(question) || namedCities(question, cityNames, language).isEmpty() &&
            buildFtsQuery(question, regionId).let { query ->
                query.isBlank() ||
                    guideRepository.searchCandidates(regionId, query).none { isGuideSectionFor(it.first.sourceUrl, nationality) } &&
                    cityRepository.candidates(regionId, query, emptyList()).isEmpty()
            }
        return if (followUp) followUpQuestion(previous, question, cityNames, language, regionId) else question
    }

    /**
     * Le sezioni del contesto per [question], con la query FTS della domanda (da cui vengono le radici dei paragrafi) e la
     * nazione nominata. Una nazione diversa da quella della regione, senza citta' nominate, fa cercare nella sua guida al
     * posto di quella della regione e delle sue citta' (namedPlace), senza il suo nome nella query come per le citta'.
     * Con le liste di parole (CategoryWords.kt) la ricerca usa la query allargata, anche con le parole della categoria
     * scelta dal modello ([modelGroups]); storia, clima e periodi delle liste o del modello valgono come domanda di storia
     * o clima (le sezioni di Wikipedia non si abbassano). Un termine locale nominato nella domanda («cos'è il cebiche?») entra
     * per primo con la voce di Wikipedia che lo spiega, prima delle sezioni trovate dalla ricerca.
     * [askedGroups]: le categorie delle liste di parole nella domanda (questionGroups).
     */
    private suspend fun searchSections(
        regionId: String,
        question: String,
        cities: List<String>,
        language: String,
        askedGroups: Set<String>,
        modelGroups: Set<String>,
        maxSections: Int,
        nationality: String?,
    ): SectionSearch {
        val country = if (cities.isEmpty()) namedPlace(question, regionId, language) else null
        val city = cities.singleOrNull()
        val wordLists = wordListsOverride.enabled()
        // Con le parole della categoria non serve ripiegare sul nome della citta' quando la domanda non ha altre parole
        // ("Where to eat in Collesano?"): il nome vincerebbe sulle sezioni dove compare piu' spesso.
        val topicBase = buildFtsQuery(question, regionId, city ?: country?.name, keepCityWords = !wordLists || (askedGroups + modelGroups).isEmpty())
        val topicQuery = withCategoryWords(topicBase, question, language, wordLists, modelGroups)
        val topicMatches = if (topicQuery.isBlank() || country != null) emptyList() else cityRepository.candidates(regionId, topicQuery, cities)
        // Nessuna sezione della citta' nominata con le parole della domanda: si cerca anche il suo nome.
        val withCityName = city != null && topicQuery.isNotBlank() && topicMatches.isEmpty()
        val baseQuery = if (withCityName) buildFtsQuery(question, regionId) else topicBase
        val ftsQuery = withCategoryWords(baseQuery, question, language, wordLists, modelGroups)
        val terms = guideTermRepository.termsFor(country?.regionIds ?: listOf(regionId))
        val term = namedTerm(question, terms)?.toAssistantSection(language)
        if (ftsQuery.isBlank()) return SectionSearch(listOfNotNull(term), baseQuery, country, terms)
        val sections = rankSections(
            guideRepository.searchCandidates(country?.regionIds ?: listOf(regionId), ftsQuery).filter { isGuideSectionFor(it.first.sourceUrl, nationality) },
            if (withCityName) cityRepository.candidates(regionId, ftsQuery, cities) else topicMatches,
            maxSections,
            countryFirst = cities.isEmpty(),
            historyOrClimate = isHistoryOrClimateSearch(question, wordLists, modelGroups),
            language = language,
            generalGuideMatches = guideRepository.searchCandidates(GENERAL_GUIDE_REGION_ID, ftsQuery),
            generalQuestion = isGeneralTravelQuestion(question),
            comparePhrases = questionPhrases(baseQuery, modelGroups),
        )
        val groups = (askedGroups + modelGroups).takeIf { wordLists }.orEmpty()
        val found = cityRepository.withClimateFirst(regionId, sections, cities.firstOrNull() ?: country?.name, groups, language, maxSections)
        return SectionSearch((listOfNotNull(term) + found).take(maxSections), baseQuery, country, terms)
    }

    // [terms]: i termini locali della regione o della nazione, da cercare nelle sezioni citate dalla risposta.
    private class SectionSearch(val sections: List<AssistantSection>, val baseQuery: String, val country: NamedPlace?, val terms: List<GuideTerm>)

    /** Prompt per il modello sul dispositivo e fonti da citare: calcolati dal contesto, non dalla risposta. */
    private class OnDevicePlan(val prompt: String, val citations: List<String>)

    private suspend fun planOnDevice(
        question: String,
        sections: List<AssistantSection>,
        language: String,
        focusStems: Set<String>,
        selectedText: String?,
        withPhoto: Boolean = false,
        history: List<HistoryTurn> = emptyList(),
        typedQuestion: String = question,
    ): OnDevicePlan {
        // Con una foto niente contesto, come nel test sul dispositivo: col contesto delle guide il modello cercava la
        // risposta li' e rifiutava ("il contesto non contiene..."), senza guardare la foto.
        if (withPhoto) return OnDevicePlan(PromptTemplates.photoPrompt(question, language), emptyList())
        val note = noteRepository.relevantNote(question)
        // Con un testo selezionato il contesto e' solo il testo: con le sezioni della guida lo 0.8B le scambiava per il testo e
        // inventava (il messaggio di un host sull'arrivo diventava una descrizione della Provenza); senza, lo spiega.
        val context = if (selectedText.isNullOrBlank()) buildOnDeviceContext(sections, note, language = language, focusStems = focusStems) else ""
        val promptContext = if (selectedText.isNullOrBlank()) context.ifBlank { PromptTemplates.emptyContext(language) } else contextWithSelectedText(context, selectedText, language)
        val prompt = promptWithHistory(history, question, typedQuestion) {
            PromptTemplates.onDevicePrompt(promptContext, it, language, aiSettingsStore.selectedModelDefinition().userInstructionsOnly)
        }
        return OnDevicePlan(prompt, citedSections(sections, context).map { it.citation })
    }

    /**
     * Per una domanda sulla distanza o sul tempo di viaggio tra due citta' nominate ([cities]), la distanza in linea
     * d'aria dalle loro coordinate e, con la rete stradale della regione scaricata, il percorso in auto calcolato sul
     * dispositivo (al massimo CAR_ROUTE_TIMEOUT_MILLIS, poi solo la linea d'aria). Le guide riportano i km solo per
     * alcune coppie. Null senza le coordinate di una delle due (cities.db vecchio), e per il solo tempo di viaggio
     * senza percorso in auto: la linea d'aria non lo dice.
     */
    private suspend fun cityDistanceSection(regionId: String, cities: List<String>, question: String, language: String): AssistantSection? {
        val distance = isDistanceQuestion(question)
        val coordinates = if (cities.size == 2 && (distance || isTravelTimeQuestion(question))) {
            cities.mapNotNull { cityRepository.coordinatesFor(regionId, it) }
        } else {
            emptyList()
        }
        if (coordinates.size != 2) return null
        val (a, b) = coordinates
        val car = withTimeoutOrNull(CAR_ROUTE_TIMEOUT_MILLIS) { carRouteCalculator.carRoute(regionId, a, b) }
        return if (car == null && !distance) null else distanceSection(cities[0], cities[1], a, b, car, language)
    }

    /**
     * Per una domanda sui vaccini, l'esito calcolato per il viaggio verso la nazione della regione dalla partenza
     * scelta nella schermata Vaccinazioni (altrimenti dalla nazionalita')
     * (stesso testo che il dataset di training mette nel contesto), prima delle sezioni della guida: cosi' il
     * modello sul dispositivo non deve indovinare obblighi e consigli. Null se la domanda non parla di vaccini, se mancano
     * la partenza o il codice paese della regione, se coincidono, o se il pacchetto guide non ha i dati delle vaccinazioni.
     */
    private suspend fun vaccinationSection(regionId: String, question: String, language: String, country: NamedPlace?): AssistantSection? {
        if (!isVaccinationQuestion(question)) return null
        // La destinazione e' la nazione nominata nella domanda, se c'e' (la sua regione solo se ne ha una), o quella della regione.
        val destination = country?.code ?: regionRepository.installed(regionId)?.countryCode ?: return null
        val departure = vaccinationPreferences.departure ?: nationalityPreferences.nationality.value ?: return null
        if (departure.equals(destination, ignoreCase = true)) return null
        val destinationRegion = if (country == null) regionId else country.regionIds.singleOrNull()
        val trip = Trip(departure = departure, destination = destination, destinationRegion = destinationRegion, purpose = tripPurposeOf(question))
        val result = vaccinationRepository.evaluate(trip) ?: return null
        return AssistantSection(
            body = result.toSummaryText(trip, language),
            category = GuideCategory.SALUTE,
            citation = if (language == "en") "Source: Travel.gc.ca, TravelHealthPro (vaccinations)" else "Fonte: Travel.gc.ca, TravelHealthPro (vaccinazioni)",
        )
    }

    /**
     * Per una domanda sulle emergenze, i numeri di emergenza della regione (stessa riga dei Fatti rapidi), prima delle
     * sezioni della guida: cosi' arrivano al modello anche se la ricerca non classifica quella sezione. Null se la
     * domanda non parla di emergenze o se la regione non ha numeri (nessun numero centralizzato o pacchetto guide vecchio).
     */
    private suspend fun emergencySection(regionId: String, question: String, language: String): AssistantSection? {
        val numbers = (if (isEmergencyQuestion(question)) emergencyNumbersRepository.forRegion(regionId) else null) ?: return null
        return AssistantSection(
            body = emergencyNumbersContext(numbers, language),
            category = GuideCategory.FATTI_RAPIDI,
            citation = if (language == "en") "Source: emergency numbers (Travel.gc.ca, Wikipedia, Wikidata, gov.uk)" else "Fonte: numeri di emergenza (Travel.gc.ca, Wikipedia, Wikidata, gov.uk)",
        )
    }

    /**
     * Per una domanda su cosa c'è "qui vicino", i POI della regione attorno all'ultima posizione nota al dispositivo, prima
     * delle sezioni della guida. Null se la domanda non lo chiede, senza permesso di posizione, se la posizione ha più di
     * 15 minuti (l'utente potrebbe essere altrove) o se attorno non c'è nessun POI della regione.
     */
    private suspend fun nearbyPoiSection(regionId: String, question: String, language: String): AssistantSection? {
        if (!isNearbyQuestion(question)) return null
        val (latitude, longitude) = lastKnownPosition.get(maxAgeMillis = NEARBY_MAX_AGE_MILLIS) ?: return null
        val nearby = poiRepository.nearby(listOf(regionId), latitude, longitude)
        val distances = FloatArray(1)
        val pois = nearby.pois.take(NEARBY_CONTEXT_MAX).map { poi ->
            Location.distanceBetween(latitude, longitude, poi.latitude, poi.longitude, distances)
            poi to distances[0].toInt()
        }
        // Le etichette nella lingua del prompt, che può differire da quella del Context dell'applicazione.
        val resources = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }).resources
        val body = nearbyPoiContext(pois, nearby.radiusMeters, { resources.getString(it.label()) }, language) ?: return null
        return AssistantSection(
            body = body,
            category = GuideCategory.DA_SAPERE,
            // ODbL: va indicata la fonte dei dati OpenStreetMap.
            citation = if (language == "en") "Source: © OpenStreetMap contributors (points of interest nearby)" else "Fonte: © contributori di OpenStreetMap (punti di interesse vicini)",
        )
    }

    /**
     * Per una domanda sui mezzi pubblici, il tabellone delle fermate vicine all'ultima posizione nota (al più 15 minuti
     * fa), dagli orari GTFS installati per la regione. Null se la domanda non ne parla, senza posizione o senza fermate vicine.
     */
    private suspend fun transitSection(regionId: String, question: String, language: String): AssistantSection? {
        if (!isTransitQuestion(question)) return null
        val (latitude, longitude) = lastKnownPosition.get(maxAgeMillis = NEARBY_MAX_AGE_MILLIS) ?: return null
        val board = transitRepository.board(regionId, latitude, longitude)
        val body = transitContext(board, language) ?: return null
        val feeds = when (board) {
            is TransitBoard.Departures -> board.feeds
            is TransitBoard.Expired -> board.feeds
            TransitBoard.NoStops -> emptyList()
        }.joinToString(", ") { "${it.name} (${it.attribution})" }
        return AssistantSection(
            body = body,
            category = GuideCategory.TRASPORTI,
            citation = if (language == "en") "Source: timetables of $feeds" else "Fonte: orari di $feeds",
        )
    }

    /**
     * [models]: il modello scelto, o in Automatico i candidati in ordine (automaticCandidates). La quota giornaliera finita
     * di uno passa la domanda al successivo e lo dice (ModelSwitched); uno gia' esaurito oggi si salta senza richiesta,
     * tranne l'ultimo, che decide il servizio. L'errore dell'ultimo arriva al chiamante.
     */
    private inner class OnlineAnswer(
        private val provider: OnlineProvider,
        private val models: List<String>,
        private val citations: List<String>,
        private val guard: OnlineAnswerGuard,
        private val text: (model: String) -> Flow<String>,
    ) {
        // Come sul dispositivo: il testo accumulato al massimo ogni PARTIAL_INTERVAL_MS, poi la risposta con le fonti mandate al servizio.
        fun progress(withSource: (AssistantAnswer) -> AssistantAnswer): Flow<AssistantProgress> = flow {
            var answer = ""
            var raw = ""
            var index = 0
            while (true) {
                val model = models[index]
                try {
                    val known = onlineQuota.exhaustion(provider, model, System.currentTimeMillis())
                    if (index < models.lastIndex && known != null) {
                        throw OnlineDailyQuotaException("Quota giornaliera gia' finita", model, resetAtMillis = known.resetAtMillis, daily = known.daily)
                    }
                    text(model).accumulated(PARTIAL_INTERVAL_MS).collect {
                        raw = withoutContextTags(it)
                        answer = guard.check(withoutPartialMarkup(raw)).text
                        emit(AssistantProgress.Partial(answer))
                    }
                    break
                } catch (quota: OnlineDailyQuotaException) {
                    val resetAt = onlineQuota.markExhausted(provider, model, System.currentTimeMillis(), quota.resetAtMillis, quota.daily)
                    if (index == models.lastIndex) throw quota
                    index++
                    emit(AssistantProgress.ModelSwitched(model, models[index], resetAt, quota.daily))
                }
            }
            // Una risposta che il controllo svuota del tutto finisce in OnlineAnswerEmptyException, non qui.
            if (raw.isBlank()) error("Il servizio online non ha restituito una risposta")
            val final = guard.check(raw, final = true)
            val finished = AssistantAnswer(final.text, citations, showOfficialSourceBanner = false, partsChanged = final.removed || final.marked)
            emit(AssistantProgress.Done(withSource(finished)))
        }
    }

    /** Il contesto è quello del dispositivo; la nota personale entra solo con il consenso ([sharePersonal]). */
    private suspend fun askOnline(
        question: String,
        language: String,
        sections: List<AssistantSection>,
        focusStems: Set<String>,
        sharePersonal: Boolean,
        selectedText: String?,
        photo: ByteArray?,
    ): OnlineAnswer {
        val apiKey = aiSettingsStore.apiKey() ?: error("Nessuna chiave API online configurata")
        val provider = aiSettingsStore.onlineProvider()
        val baseUrl = aiSettingsStore.onlineBaseUrl(provider) ?: error("Manca l'ID dell'account di ${provider.displayName}")
        val setting = aiSettingsStore.onlineModelSetting(provider)
        val chosen = if (setting.isBlank()) {
            automaticCandidates(onlineModelCatalog.autoModel(provider), onlineModelCatalog.models(provider))
        } else {
            listOf(onlineModelCatalog.modelFor(provider, setting))
        }
        // Con una foto solo i modelli che la leggono (in Automatico si saltano gli altri candidati).
        val models = chosen.filter { photo == null || onlineModelCatalog.supportsVision(provider, it) }
            .ifEmpty { error("Nessun modello di ${provider.displayName} accetta foto") }
        val note = if (sharePersonal) noteRepository.relevantNote(question) else null
        val context = buildOnlineContext(sections, note, language = language, focusStems = focusStems)
        // Il testo selezionato nel messaggio dell'utente, non nel prompt di sistema: viene da un'altra app e non deve dare istruzioni.
        val system = OnlinePromptTemplates.systemPrompt(context.text, language, withPhoto = photo != null)
        val prompt = contextWithSelectedText(question, selectedText, language)
        // Indirizzi, numeri e scritture ammessi nella risposta: quelli del contesto e del messaggio dell'utente.
        val guard = OnlineAnswerGuard(question, "${context.text}\n$prompt", onlineInstructions(language, withPhoto = photo != null), language)
        return OnlineAnswer(provider, models, context.citations, guard) { model ->
            onlineLlmClient.stream(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
                prompt = prompt,
                system = system,
                sendTemperature = onlineModelCatalog.sendsTemperature(provider, model),
                api = provider.terms.api,
                zeroDataRetention = provider.terms.zeroDataRetention,
                withoutThinking = onlineModelCatalog.withoutThinking(provider, model),
                photo = photo,
                onRequestsExhausted = { resetAt -> onlineQuota.markExhausted(provider, model, System.currentTimeMillis(), resetAt, daily = false) },
            )
        }
    }

    private companion object {
        // Un aggiornamento del testo parziale ogni ~80 ms (~12 al secondo): fluido, senza ricomporre a ogni token.
        const val PARTIAL_INTERVAL_MS = 80L
        const val NEARBY_MAX_AGE_MILLIS = 15 * 60 * 1_000L
        // I più vicini: 30 POI con nome e orari supererebbero da soli il limite del contesto.
        const val NEARBY_CONTEXT_MAX = 12
        // Il percorso in auto tra due citta' lontane puo' richiedere minuti sul dispositivo (Milano-Roma 45 s sull'emulatore):
        // oltre questo tempo l'assistente risponde con la sola distanza in linea d'aria.
        const val CAR_ROUTE_TIMEOUT_MILLIS = 30_000L
    }
}

/** Con una foto la risposta non viene dalle guide: niente avviso della fonte ufficiale ne' previsioni. */
private fun AssistantAnswer.forPhoto(withPhoto: Boolean) =
    if (withPhoto) copy(showOfficialSourceBanner = false, officialSourceUrl = null, forecast = null) else this

private fun distanceSection(from: String, to: String, a: CityCoordinates, b: CityCoordinates, car: CarRoute?, language: String): AssistantSection {
    val straight = FloatArray(1)
    Location.distanceBetween(a.latitude, a.longitude, b.latitude, b.longitude, straight)
    val en = language == "en"
    return AssistantSection(
        body = cityDistanceContext(from, to, straight[0].toDouble(), car, language),
        category = GuideCategory.TRASPORTI,
        citation = when {
            car != null && en -> "Source: route calculated on the device with BRouter, © OpenStreetMap contributors"
            car != null -> "Fonte: percorso calcolato sul dispositivo con BRouter, © contributori di OpenStreetMap"
            en -> "Source: coordinates of the cities from Wikidata (straight-line distance)"
            else -> "Fonte: coordinate delle città da Wikidata (distanza in linea d'aria)"
        },
    )
}

private val vaccinationWords = Regex("""vaccin|febbre gialla|yellow fever|polio|meningococc|meningitis|profilassi|certificat|hajj|umrah""", RegexOption.IGNORE_CASE)

/** True se la domanda parla di vaccini o certificati sanitari (italiano o inglese). */
internal fun isVaccinationQuestion(question: String): Boolean = vaccinationWords.containsMatchIn(question)

private val emergencyWords = Regex("""emergenz|ambulanz|polizia|pompier|vigili del fuoco|soccors|emergency|ambulance|police|fire brigade|fire department""", RegexOption.IGNORE_CASE)

/** True se la domanda parla di emergenze o di polizia, ambulanza, pompieri (italiano o inglese). */
internal fun isEmergencyQuestion(question: String): Boolean = emergencyWords.containsMatchIn(question)

/**
 * La riga dei numeri di emergenza per il contesto, uguale a quella dei Fatti rapidi della guida (la pipeline dei
 * contenuti la scrive con emergencyNumbersLine; gli esempi di training la copiano: da cambiare insieme).
 * "Generale" solo se la regione ha un numero unico.
 */
internal fun emergencyNumbersContext(numbers: EmergencyNumbers, language: String): String {
    val en = language == "en"
    val parts = buildList {
        numbers.general?.let { add("${if (en) "General" else "Generale"} $it") }
        add("${if (en) "Police" else "Polizia"} ${numbers.police}")
        add("${if (en) "Ambulance" else "Ambulanza"} ${numbers.ambulance}")
        add("${if (en) "Fire" else "Vigili del fuoco"} ${numbers.fire}")
    }
    return "${if (en) "Emergency numbers" else "Numeri di emergenza"}: ${parts.joinToString(", ")}"
}

/**
 * [sections] senza la riga dei numeri di emergenza [line] nei Fatti rapidi, quando e' gia' in testa al contesto: il
 * modello la vede una volta sola, come negli esempi di training (generate_sft.py --emergency).
 */
internal fun withoutEmergencyLine(sections: List<AssistantSection>, line: String): List<AssistantSection> =
    sections.map { section ->
        if (section.category != GuideCategory.FATTI_RAPIDI) section
        else section.copy(body = section.body.lines().filterNot { it.trim() == line }.joinToString("\n"))
    }.filter { it.body.isNotBlank() }

private val pilgrimageWords = Regex("""hajj|umrah""", RegexOption.IGNORE_CASE)

/** Hajj o Umrah nella domanda: senza lo scopo del viaggio il motore non mostra il MenACWY obbligatorio per i pellegrini. */
internal fun tripPurposeOf(question: String): TripPurpose? =
    if (pilgrimageWords.containsMatchIn(question)) TripPurpose.HAJJ_UMRAH else null

// "vicino a <luogo>" no: chiede di un altro posto, non della posizione dell'utente.
private val nearbyWords = Regex(
    """qui vicino|vicino a me|qui intorno|qui attorno|nei dintorni|nelle vicinanze|pi(ù|u'|u) vicin|near me|nearby|nearest|closest|around here|close by""",
    RegexOption.IGNORE_CASE,
)

// Radici di parole di storia o clima (word_lists.txt).
private val historyClimateWords = WordLists.historyClimateWords

/**
 * True se la domanda parla di storia o di clima (italiano o inglese). Senza, le sezioni Storia e Clima di Wikipedia
 * contano poco nella classifica (rankSections): lunghe e piene di nomi di luoghi, altrimenti scavalcherebbero le
 * sezioni pratiche della citta' (misurato con tools/data-pipeline/scripts/eval_retrieval.py).
 */
internal fun isHistoryOrClimateQuestion(question: String): Boolean = historyClimateWords.containsMatchIn(question)

// "piu' vicina a Roma", "nearest pharmacy to the station": il riferimento e' un altro posto. "a me", "to me" restano vicino.
private val nearOtherPlace = Regex(
    """(pi(ù|u'|u) vicin\p{L}*|nearest|closest)(\s+\p{L}+){0,2}?\s+(a|ad|al|alla|allo|all'|ai|agli|alle|da|to|from)\s+(?!(me|noi|us|here|qui)\b)\p{L}""",
    RegexOption.IGNORE_CASE,
)

/** True se la domanda chiede cosa c'è attorno alla posizione dell'utente (italiano o inglese). */
internal fun isNearbyQuestion(question: String): Boolean =
    nearbyWords.containsMatchIn(question) && (nearOtherPlace.find(question) == null || hereWords.containsMatchIn(question))

// Parole che legano comunque la domanda alla posizione dell'utente, anche con un altro posto nominato.
private val hereWords = Regex("""qui vicino|vicino a me|qui intorno|qui attorno|near me|around here""", RegexOption.IGNORE_CASE)

/**
 * Le sezioni entrate nel contesto (selectContext ne lascia fuori quando lo spazio finisce): solo di quelle si citano le
 * fonti. Una sezione c'e' se l'inizio di uno dei suoi paragrafi compare nel contesto.
 */
internal fun citedSections(sections: List<AssistantSection>, context: String): List<AssistantSection> =
    sections.filter { section -> section.body.lines().any { it.isNotBlank() && it.take(CITATION_PROBE_CHARS) in context } }

private const val CITATION_PROBE_CHARS = 60

/** I termini di [terms] nominati nel testo di [sections] (le sezioni citate dalla risposta), per nome o alias. */
// Gli argomenti della guida di [city], o della nazione senza citta', per le domande suggerite sotto la risposta.
private suspend fun guideCategoriesFor(cities: CityRepository, guides: GuideRepository, regionId: String, city: String?): List<GuideCategory> {
    val categories = city?.let { place -> cities.sectionsFor(regionId, place).map { it.category } }
    return (categories ?: guides.sectionsFor(regionId).map { it.category }).distinct()
}

// I termini locali delle sezioni citate e, per le domande suggerite, gli argomenti [guideCategories] della guida che la risposta non cita.
private fun AssistantAnswer.withCited(
    sections: List<AssistantSection>,
    terms: List<GuideTerm>,
    guideCategories: List<GuideCategory>,
): AssistantAnswer {
    val cited = sections.filter { it.citation in sourceCitations }
    return copy(terms = citedTerms(cited, terms), suggestedQuestionCategories = guideCategories - cited.map { it.category }.toSet())
}

internal fun citedTerms(sections: List<AssistantSection>, terms: List<GuideTerm>): List<GuideTerm> =
    termLinks(sections.map { it.body }, terms).flatten().map { it.second }.distinct()

/**
 * Testo dei POI vicini per il contesto: un'intestazione col raggio di ricerca, poi una riga per categoria ([label], al
 * plurale) con i nomi nella lingua del prompt, la distanza in metri ([pois] già in ordine di distanza) e gli orari OSM se
 * ci sono. Le categorie seguono il loro POI più vicino. Null se non c'è nessun POI.
 */
internal fun nearbyPoiContext(pois: List<Pair<Poi, Int>>, radiusMeters: Int, label: (PoiCategory) -> String, language: String): String? {
    if (pois.isEmpty()) return null
    val header = if (language == "en") "Points of interest within $radiusMeters m of your position:" else "Punti di interesse entro $radiusMeters m dalla tua posizione:"
    val hours = if (language == "en") "hours" else "orari"
    val lines = pois.groupBy { (poi, _) -> poi.poiCategory() }.map { (category, group) ->
        label(category) + ": " + group.joinToString(", ") { (poi, meters) ->
            poi.displayName(language) + " (" + listOfNotNull("$meters m", poi.openingHours?.let { "$hours $it" }).joinToString(", ") + ")"
        }
    }
    return (listOf(header) + lines).joinToString("\n")
}

private val transitWords = Regex(
    """\b(autobus|bus|tram|metro|metropolitana|treno|treni|filobus|traghetto|ferry|train|subway)\b|partenz|prossima corsa|departure|timetable""",
    RegexOption.IGNORE_CASE,
)

/** True se la domanda parla di mezzi pubblici o partenze (italiano o inglese). */
internal fun isTransitQuestion(question: String): Boolean = transitWords.containsMatchIn(question)

private const val TRANSIT_PROMPT_ROWS = 10

/**
 * Testo del tabellone delle fermate vicine per il contesto: le prossime partenze (ora della rete, minuti da adesso, mezzo,
 * linea e direzione), oppure che non ce ne sono o che gli orari sono scaduti; in fondo le reti scadute accanto a quelle
 * valide. Null se vicino non c'è nessuna fermata. I
 * nomi dei mezzi sono il vocabolario del prompt, non le etichette della mappa: gli esempi di training di generate_sft.py
 * --nearby (tools/data-pipeline/scripts/sft_nearby.py) copiano questo testo, da cambiare insieme.
 */
internal fun transitContext(board: TransitBoard, language: String): String? {
    val en = language == "en"
    return when (board) {
        TransitBoard.NoStops -> null
        is TransitBoard.Expired -> if (en) {
            "The installed public transport timetables expired on ${board.validUntil}."
        } else {
            "Gli orari dei mezzi pubblici installati sono scaduti il ${board.validUntil.format(DateTimeFormatter.ofPattern("d/M/yyyy"))}."
        }
        is TransitBoard.Departures -> {
            val lines = if (board.items.isEmpty()) {
                listOf(if (en) "No departures in the next hours from the stops nearby." else "Nessuna partenza nelle prossime ore dalle fermate qui vicino.")
            } else {
                val header = if (en) "Next departures from the stops nearby:" else "Prossime partenze dalle fermate qui vicino:"
                // Una riga per partenza, anche le successive di ogni linea, come negli esempi di training; al massimo
                // TRANSIT_PROMPT_ROWS: nelle fermate affollate il tabellone ha decine di linee, troppe per il prompt.
                val rows = board.items.flatMap { listOf(it) + it.later }.sortedBy { it.inMinutes }.take(TRANSIT_PROMPT_ROWS)
                listOf(header) + rows.map { departure ->
                    val time = "%02d:%02d".format(Locale.ROOT, departure.minuteOfDay / 60, departure.minuteOfDay % 60)
                    val wait = if (en) "in ${departure.inMinutes} min" else "tra ${departure.inMinutes} min"
                    val direction = departure.headsign?.let { if (en) " to $it" else " per $it" }.orEmpty()
                    val estimated = if (!departure.estimated) "" else if (en) " (estimated time)" else " (orario stimato)"
                    "$time ($wait) ${departure.mode.promptName(en)} ${departure.line}$direction$estimated"
                }
            }
            // Reti con fermate vicine ma orari scaduti: le loro partenze mancano dall'elenco, il modello lo deve sapere.
            (lines + board.expired.map { expiredFeedLine(it, en) }).joinToString("\n")
        }
    }
}

private fun expiredFeedLine(board: TransitBoard.Expired, en: Boolean): String {
    val name = board.feeds.firstOrNull()?.name
    return if (en) {
        "The timetables of ${name ?: "another network"} expired on ${board.validUntil}: " +
            if (board.estimated) "its departures are estimated from the previous week." else "its departures are not listed."
    } else {
        "Gli orari di ${name ?: "un'altra rete"} sono scaduti il ${board.validUntil.format(DateTimeFormatter.ofPattern("d/M/yyyy"))}: " +
            if (board.estimated) "le sue partenze sono stimate dalla settimana precedente." else "le sue partenze non sono nell'elenco."
    }
}

// "dista", "distante", "distanza", "lontana", "km", "how far", "miles"; il tempo di viaggio a parte (travelTimeWords).
private val distanceWords = Regex(
    """\b(dist(a|ano|ante|anti|anza|anze)|distance|distant|lontan\p{L}*|chilometri|km|far|kilomet\p{L}*|miles?)\b""",
    RegexOption.IGNORE_CASE,
)

// Solo il viaggio: "quanto tempo serve per visitare", "how long should I stay" chiedono quanto restare.
private val travelTimeWords = Regex(
    """quanto ci (si )?(vuole|mette)|quanto tempo (serve|ci vuole|ci si mette) per (andare|arrivare)|""" +
        """how long (does|is|will) (it take|the (trip|drive|journey))""",
    RegexOption.IGNORE_CASE,
)

/** True se la domanda chiede quanto e' lontano un posto (italiano o inglese). */
internal fun isDistanceQuestion(question: String): Boolean = distanceWords.containsMatchIn(question)

/** True se la domanda chiede quanto dura il viaggio (italiano o inglese). */
internal fun isTravelTimeQuestion(question: String): Boolean = travelTimeWords.containsMatchIn(question)

/**
 * Testo della distanza tra due citta' per il contesto: in linea d'aria dalle coordinate ([straightMeters]) e, se c'e',
 * il percorso in auto calcolato con la rete stradale scaricata ([car]); senza percorso, che su strada e' di piu'. Gli
 * esempi di training di generate_sft.py --distances (distance_context) copiano questo testo, da cambiare insieme.
 */
internal fun cityDistanceContext(from: String, to: String, straightMeters: Double, car: CarRoute?, language: String): String {
    val en = language == "en"
    val a = spokenCityName(from)
    val b = spokenCityName(to)
    val air = if (en) "$a and $b are ${kilometres(straightMeters)} km apart in a straight line." else "$a e $b distano ${kilometres(straightMeters)} km in linea d'aria."
    val road = when {
        car != null && en -> "By car the route is ${kilometres(car.distanceMeters)} km, about ${travelTime(car.durationSeconds)}."
        car != null -> "In auto il percorso è di ${kilometres(car.distanceMeters)} km, circa ${travelTime(car.durationSeconds)}."
        en -> "By road the distance is longer."
        else -> "Su strada la distanza è maggiore."
    }
    return "$air $road"
}

private fun kilometres(meters: Double): Long = maxOf(1L, Math.round(meters / METERS_PER_KM))

// "45 min", "2 h", "1 h 35 min": uguale in italiano e in inglese.
private fun travelTime(seconds: Double): String {
    val minutes = maxOf(1L, Math.round(seconds / SECONDS_PER_MINUTE))
    val hours = minutes / MINUTES_PER_HOUR
    val rest = minutes % MINUTES_PER_HOUR
    return when {
        hours == 0L -> "$rest min"
        rest == 0L -> "$hours h"
        else -> "$hours h $rest min"
    }
}

private const val METERS_PER_KM = 1000.0
private const val SECONDS_PER_MINUTE = 60.0
private const val MINUTES_PER_HOUR = 60L

private fun TransitMode.promptName(en: Boolean): String = when (this) {
    TransitMode.TRAM -> "Tram"
    TransitMode.METRO -> "Metro"
    TransitMode.TRAIN -> if (en) "Train" else "Treno"
    TransitMode.BUS -> if (en) "Bus" else "Autobus"
    TransitMode.TROLLEYBUS -> if (en) "Trolleybus" else "Filobus"
    TransitMode.FERRY -> if (en) "Ferry" else "Traghetto"
    TransitMode.CABLE -> if (en) "Cable car" else "Funivia"
    TransitMode.MONORAIL -> if (en) "Monorail" else "Monorotaia"
    TransitMode.OTHER -> if (en) "Line" else "Linea"
}

/** Sezione di contesto per il prompt, dalla guida della nazione o da quella di una città. */
internal data class AssistantSection(
    val body: String,
    val category: GuideCategory,
    val citation: String,
    // Sezione della guida generale: non riguarda il paese, quindi non accende il banner delle fonti ufficiali.
    val fromGeneralGuide: Boolean = false,
    // Sezione trovata dalla ricerca nelle guide; false per quelle calcolate dall'app (previsioni, allerte, distanze, POI...).
    val fromSearch: Boolean = false,
)

/**
 * True per le sezioni che fanno mostrare il banner "Verifica sempre sulla fonte ufficiale". Con SICUREZZA il banner
 * compare nell'84% delle domande sulla sicurezza invece del 18% (88% invece del 25% in inglese), e nel 16% delle
 * altre domande invece del 10% (20% invece del 7% in inglese): misurato sulle guide pubblicate di cinque paesi
 * con la ricerca di tools/data-pipeline/scripts/eval_retrieval.py, il 2026-10-09.
 */
internal fun AssistantSection.isRegulatedTopic(): Boolean =
    category == GuideCategory.DOGANE || category == GuideCategory.SALUTE || category == GuideCategory.SICUREZZA

// CC BY-SA 4.0 (e la OGL-Canada per travel.gc.ca, la OGL v3.0 per gov.uk) impone di indicare la fonte: titolo + link alla pagina originale, non
// solo il nome del sito.
private fun GuideSection.toAssistantSection(language: String) = AssistantSection(
    body = body,
    category = category,
    citation = citation(language),
    fromGeneralGuide = regionId == GENERAL_GUIDE_REGION_ID,
    fromSearch = true,
)

/** La fonte sotto la risposta per questa sezione; resolveGuideCitation la ricostruisce per risalire alla sezione da una fonte salvata. */
internal fun GuideSection.citation(language: String): String {
    val site = when (guideSourceSiteOf(sourceUrl)) {
        GuideSourceSite.WIKIVOYAGE -> "Wikivoyage"
        GuideSourceSite.WIKIPEDIA -> "Wikipedia"
        GuideSourceSite.TRAVEL_GC_CA -> if (language == "en") "Government of Canada (travel.gc.ca)" else "Governo del Canada (travel.gc.ca)"
        GuideSourceSite.FCDO -> if (language == "en") "UK government (gov.uk)" else "Governo del Regno Unito (gov.uk)"
    }
    val url = guideSourceUrlWithoutAudience(sourceUrl)
    return if (language == "en") "Source: $site, section $title — $url" else "Fonte: $site, sezione $title — $url"
}

// La voce di Wikipedia del termine: categoria DA_SAPERE, che non accende il banner delle fonti ufficiali.
private fun GuideTerm.toAssistantSection(language: String): AssistantSection {
    val citation = if (language == "en") "Source: Wikipedia, article $title — $sourceUrl" else "Fonte: Wikipedia, voce $title — $sourceUrl"
    return AssistantSection(body = summary, category = GuideCategory.DA_SAPERE, citation = citation, fromSearch = true)
}

private fun CitySection.toAssistantSection(language: String) =
    AssistantSection(body = body, category = category, citation = citation(language), fromSearch = true)

// Storia e Clima delle citta' vengono dalla voce di Wikipedia, il resto da Wikivoyage: il sito si legge dal link.
internal fun CitySection.citation(language: String): String {
    val site = if (sourceUrl.substringAfter("://").substringBefore('/').endsWith("wikipedia.org")) "Wikipedia" else "Wikivoyage"
    return if (language == "en") "Source: $site, section $title ($city) — $sourceUrl" else "Fonte: $site, sezione $title ($city) — $sourceUrl"
}

/**
 * Unisce i candidati della guida della nazione e delle guide delle città in un'unica classifica BM25 con le statistiche
 * delle due tabelle sommate (FtsCorpusStats: con quelle di ognuna una parola qualunque varrebbe molto di più nelle
 * poche sezioni della nazione che nelle centinaia delle città), tenendo solo le [limit] sezioni migliori in totale.
 * Con [countryFirst] true (la domanda non nomina una città) le sezioni della nazione vengono prima di quelle delle città,
 * con false (la nomina) dopo: senza il nome della città nella query (buildFtsQuery) le sezioni della nazione
 * scavalcherebbero le sue con le parole generiche della domanda ("treno", "musei"); con null conta solo il punteggio.
 * Senza [historyOrClimate] (isHistoryOrClimateQuestion) Storia e Clima valgono WIKIPEDIA_OFF_TOPIC_WEIGHT.
 * Dei candidati della guida generale [generalGuideMatches] conta solo il migliore, senza togliere posto alle sezioni della
 * regione: in testa, come sezione in più, se supera di generalGuideFirstRatio volte la migliore della regione e la domanda non
 * nomina una città ([countryFirst] non false), oppure da sola se la regione non trova nulla; altrimenti non entra. Con
 * [generalQuestion] (isGeneralTravelQuestion: "all'estero", "abroad") e nelle guide italiane basta che superi la migliore della regione. Mai in
 * fondo come riempitivo: una pagina generale debole porta il modello fuori tema (su "Quali piatti tipici devo assaggiare a
 * San Marino?" la pagina Salute, trovata per "mangia", faceva rispondere con una frase sull'igiene).
 * Con [comparePhrases] il confronto con la guida generale conta solo le prime frasi della query: le parole della categoria
 * scelta dal modello (modelQuestionCategory), in fondo, scelgono le sezioni della regione ma non decidono se la guida
 * generale va in testa (alzerebbero la regione: "Where should I keep my wallet on crowded buses?" scelta "transport").
 * La ricerca (con buildFtsQuery, namedCities, focusStems, withGeneralGuideShare, selectContext e
 * withGeneralGuideAfterFirstSection) e' replicata in tools/data-pipeline/scripts/eval_retrieval.py, che la misura su dati
 * pubblicati: va cambiata insieme.
 */
internal fun rankSections(
    guideMatches: List<Pair<GuideSection, FtsMatchInfo>>,
    cityMatches: List<Pair<CitySection, FtsMatchInfo>>,
    limit: Int,
    countryFirst: Boolean? = null,
    historyOrClimate: Boolean = true,
    language: String = "it",
    generalGuideMatches: List<Pair<GuideSection, FtsMatchInfo>> = emptyList(),
    generalQuestion: Boolean = false,
    comparePhrases: Int? = null,
): List<AssistantSection> {
    // Le righe della guida generale stanno in guide_sections: stesse statistiche della guida della regione.
    val tables = listOfNotNull((guideMatches + generalGuideMatches).firstOrNull()?.second, cityMatches.firstOrNull()?.second)
    if (tables.isEmpty()) return emptyList()
    val stats = FtsCorpusStats.of(tables)
    val cityWeight = { category: GuideCategory ->
        if (!historyOrClimate && category in WIKIPEDIA_CATEGORIES) WIKIPEDIA_OFF_TOPIC_WEIGHT else 1.0
    }
    val compared = { info: FtsMatchInfo -> bm25Score(info, stats, comparePhrases ?: info.phraseCount) }
    val ranked = guideMatches.map { (section, info) ->
        RankedSection(section.toAssistantSection(language), bm25Score(info, stats), fromCountry = true, compareScore = compared(info))
    } + cityMatches.map { (section, info) ->
        val weight = cityWeight(section.category)
        RankedSection(section.toAssistantSection(language), bm25Score(info, stats) * weight, fromCountry = false, compareScore = compared(info) * weight)
    }
    val top = ranked
        .sortedWith(compareBy<RankedSection> { countryFirst != null && it.fromCountry != countryFirst }.thenByDescending { it.score })
        .take(limit)
    val world = generalGuideMatches.map { (section, info) -> RankedSection(section.toAssistantSection(language), compared(info), fromCountry = true) }
        .maxByOrNull { it.score }
    return when {
        world == null -> top
        top.isEmpty() || countryFirst != false && world.score > generalGuideFirstRatio(language, generalQuestion) * top.maxOf { it.compareScore } -> listOf(world) + top
        else -> top
    }.map { it.section }
}

// Quanto la sezione della guida generale deve superare la migliore della regione per andare in testa, nelle guide inglesi
// (generalGuideFirstRatio). Misurato con eval_retrieval.py il 2026-10-11: con 2 le domande generali la trovano nel 77% dei
// casi, sempre in testa, e le sei serie su regione e citta' non perdono piu' di un punto. Messa anche in fondo nei posti liberi non
// cambiava quelle percentuali, ma portava nel contesto pagine deboli che i modelli citavano fuori tema; al posto della
// terza sezione le domande sul paese perderebbero fino a 7 punti.
private const val GENERAL_GUIDE_FIRST_RATIO = 2.0

/**
 * GENERAL_GUIDE_FIRST_RATIO, oppure 1 (basta superare la migliore della regione) con [generalQuestion] e nelle guide
 * italiane. In italiano, con le liste di parole, le sezioni della regione hanno punteggi piu' alti e con 2 le domande
 * generali restavano senza la pagina nel 27% dei casi (20 rifiuti del modello 0.8B su 160, misurati con
 * eval_retrieval.py --contexts ed eval_gguf.py --contexts; con 1 sono 5). Costo: in circa l'1,5% delle domande sul paese
 * la sezione del paese esce dal contesto, senza piu' rifiuti.
 */
private fun generalGuideFirstRatio(language: String, generalQuestion: Boolean) =
    if (generalQuestion || language == "it") 1.0 else GENERAL_GUIDE_FIRST_RATIO

// Parole che dicono che la domanda non riguarda la nazione aperta ma il viaggio in generale.
private val generalTravelWords = Regex("""\b(ester[oi]|in viaggio|viaggiando|abroad|overseas|travell?ing)\b""", RegexOption.IGNORE_CASE)

/** True se [question] chiede del viaggio in generale ("Cosa faccio se perdo il passaporto all'estero?"). */
internal fun isGeneralTravelQuestion(question: String): Boolean = generalTravelWords.containsMatchIn(question)

private class RankedSection(val section: AssistantSection, val score: Double, val fromCountry: Boolean, val compareScore: Double = score)

// Sezioni delle citta' da Wikipedia, e il loro peso quando la domanda non parla di storia o clima: restano candidate
// (se non c'e' altro), ma non scavalcano le sezioni pratiche.
private val WIKIPEDIA_CATEGORIES = setOf(GuideCategory.STORIA, GuideCategory.CLIMA)
private const val WIKIPEDIA_OFF_TOPIC_WEIGHT = 0.1
private const val MAX_SECTIONS = 3
private const val ONLINE_MAX_SECTIONS = 6

/**
 * True se una domanda di clima, periodi o previsioni ([groups]) senza citta' nominata non ha trovato una sezione Clima
 * ([sections]): molte guide delle nazioni non ne hanno ("Quando conviene andare a Malta?"), e si usa quella della capitale.
 */
internal fun wantsCapitalClimate(groups: Set<String>, sections: List<AssistantSection>): Boolean =
    groups.any { it in CLIMATE_GROUPS } && sections.none { it.category == GuideCategory.CLIMA }

private val CLIMATE_GROUPS = setOf("CLIMA", "PERIODI", "METEO")

/**
 * [sections] con in testa la sezione Clima trovata, per le domande solo di clima, periodi o previsioni ([groups]): in coda,
 * dopo sezioni lunghe come "Do", non entrerebbe nel contesto. Se il Clima manca, [capitalClimate] in testa per ogni domanda
 * di clima, anche con altri gruppi ("When is the best time to visit Malta?"). Com'e' per le altre domande: con altri
 * gruppi un Clima gia' trovato in testa toglierebbe il primo posto alla sezione attesa (misura di eval_retrieval.py).
 */
internal fun climateFirst(
    groups: Set<String>,
    sections: List<AssistantSection>,
    capitalClimate: AssistantSection?,
    limit: Int = MAX_SECTIONS,
): List<AssistantSection> {
    val onlyClimate = groups.isNotEmpty() && groups.all { it in CLIMATE_GROUPS }
    val found = sections.firstOrNull { it.category == GuideCategory.CLIMA }?.takeIf { onlyClimate }
    val climate = (found ?: capitalClimate).takeIf { groups.any { it in CLIMATE_GROUPS } }
    return climate?.let { (listOf(it) + (sections - it)).take(limit) } ?: sections
}

/**
 * [sections] con la sezione Clima in testa (climateFirst); quando la domanda non nomina un luogo ([place] null) e
 * wantsCapitalClimate, quella della capitale della regione (capitalFor), se ce l'ha.
 */
private suspend fun CityRepository.withClimateFirst(
    regionId: String,
    sections: List<AssistantSection>,
    place: String?,
    groups: Set<String>,
    language: String,
    limit: Int,
): List<AssistantSection> {
    val capitalClimate = if (place == null && wantsCapitalClimate(groups, sections)) {
        capitalFor(regionId)?.let { capital -> sectionsFor(regionId, capital).firstOrNull { it.category == GuideCategory.CLIMA } }
    } else {
        null
    }
    return climateFirst(groups, sections, capitalClimate?.toAssistantSection(language), limit)
}

/** Candidati delle guide delle citta' [cities] (di ognuna, per "quanto dista X da Y"), o di tutte se e' vuota. */
private suspend fun CityRepository.candidates(regionId: String, ftsQuery: String, cities: List<String>) =
    cities.ifEmpty { listOf(null) }.flatMap { searchCandidates(regionId, ftsQuery, it) }

/** Nome della citta' come lo scrive chi chiede: senza il disambiguatore di Wikivoyage ("Porto (Portogallo)"). */
private fun spokenCityName(city: String): String = city.substringBefore(" (").trim()

// Minuscolo, senza accenti e con le parole separate da un solo spazio, anche agli estremi: "Forlì" e "forli"
// coincidono e "Bra" non si trova dentro "Braga".
private val combiningMarks = Regex("""\p{Mn}+""")
internal val nonWord = Regex("""[^\p{L}\p{N}]+""")

/** [text] in minuscolo e senza accenti ("Città" -> "citta"), come confronta l'indice FTS (unicode61). */
internal fun folded(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(combiningMarks, "")

private fun normalizedWords(text: String): String =
    folded(text).split(nonWord).filter { it.isNotEmpty() }.joinToString(" ", prefix = " ", postfix = " ")

// Nomi piu' corti (es. "Ne", "Lu") sono quasi sempre parole comuni nella domanda, non la citta'.
private const val MIN_CITY_NAME_CHARS = 3

// Prima del nome di una citta' scritto in minuscolo ("a forli", "to porto"). Senza, una parola comune uguale al nome
// di una citta' di una sola parola non e' la citta': "mobile data" (Mobile), "mi sento male" (Male'), "split the bill".
// In inglese niente "a": e' l'articolo ("a nice beach").
private val italianArticles = setOf("il", "lo", "la", "i", "gli", "le", "l")

private val articulatedPrepositions = setOf(
    "del", "dello", "della", "dei", "degli", "delle", "dell",
    "al", "allo", "alla", "ai", "agli", "alle", "all",
    "dal", "dallo", "dalla", "dai", "dagli", "dalle", "dall",
    "nel", "nello", "nella", "nei", "negli", "nelle", "nell",
    "sul", "sullo", "sulla", "sui", "sugli", "sulle", "sull",
)

private val placePrepositions = mapOf(
    "it" to setOf("a", "ad", "di", "da", "in", "per", "verso", "vicino"),
    "en" to setOf("in", "to", "from", "near", "around", "at", "of", "visit", "visiting"),
)

// "La Valletta" nominata come "della Valletta": in italiano l'articolo del nome ([name], normalizzato) si fonde con la
// preposizione che lo precede.
private fun namedWithoutArticle(name: String, foldedTokens: List<String>): Boolean {
    val nameWords = name.split(' ')
    val rest = nameWords.drop(1)
    return nameWords.first() in italianArticles && rest.isNotEmpty() &&
        (1..foldedTokens.size - rest.size).any { i -> foldedTokens.subList(i, i + rest.size) == rest && foldedTokens[i - 1] in articulatedPrepositions }
}

// I nomi delle citta' normalizzati una volta: un elenco grande (l'Italia ne ha migliaia) si ripulirebbe da capo a ogni domanda.
private class FoldedCityNames(val cities: List<String>, val names: List<String>)

@Volatile private var foldedCityNamesCache: FoldedCityNames? = null

private fun foldedCityNames(cities: List<String>): List<String> {
    foldedCityNamesCache?.takeIf { it.cities == cities }?.let { return it.names }
    val names = cities.map { normalizedWords(spokenCityName(it)).trim() }
    foldedCityNamesCache = FoldedCityNames(cities.toList(), names)
    return names
}

/**
 * Le citta' di [cities] nominate in [question] come parole intere, dal nome piu' lungo; un nome compreso in uno piu'
 * lungo gia' trovato non conta ("Porto" in "Porto Santo"). Un nome di una sola parola conta solo con l'iniziale
 * maiuscola o dopo una preposizione di luogo della lingua [language].
 */
internal fun namedCities(question: String, cities: List<String>, language: String = "it"): List<String> {
    val words = normalizedWords(question)
    val tokens = question.split(nonWord).filter { it.isNotEmpty() }
    val foldedTokens = tokens.map(::folded)
    val prepositions = placePrepositions[language] ?: placePrepositions.getValue("en")
    fun namedAsPlace(name: String) = foldedTokens.indices.any { i ->
        foldedTokens[i] == name && (tokens[i].first().isUpperCase() || foldedTokens.getOrNull(i - 1) in prepositions)
    }
    val foldedNames = foldedCityNames(cities)
    val found = cities.filterIndexed { i, city ->
        val name = foldedNames[i]
        spokenCityName(city).length >= MIN_CITY_NAME_CHARS &&
            ((" $name " in words && (' ' in name || namedAsPlace(name))) || (language == "it" && namedWithoutArticle(name, foldedTokens)))
    }.sortedByDescending { spokenCityName(it).length }
    return found.fold(emptyList()) { kept, city ->
        val name = normalizedWords(spokenCityName(city))
        if (kept.any { name in normalizedWords(spokenCityName(it)) }) kept else kept + city
    }
}

/**
 * Il termine di [terms] nominato in [question] come parole intere, senza accenti né maiuscole; col nome più lungo se sono
 * più d'uno, a parità di lunghezza il nome di un termine prima di un alias ("Ruisleipä" prima dell'alias di "Finnish rye bread").
 */
internal fun namedTerm(question: String, terms: List<GuideTerm>): GuideTerm? {
    val words = normalizedWords(question)
    return terms.flatMap { term -> (listOf(term.term) + term.aliases).mapIndexed { i, name -> Triple(term, normalizedWords(name), i == 0) } }
        .filter { (_, name, _) -> name.isNotBlank() && name in words }
        .maxWithOrNull(compareBy({ it.second.length }, { it.third }))?.first
}

// Parole con cui comincia il seguito di una domanda ("E per quanto tempo?", "Ma a Lisbona?", "And in winter?").
// Con uno spazio o una virgola dopo: "E'" (e' accentata scritta con l'apostrofo) apre una domanda nuova.
private val followUpStart = Regex("""^\s*(e|ed|ma|anche|invece|and|but|also|what about|how about)[\s,]""", RegexOption.IGNORE_CASE)

// Parole del seguito che non dicono di cosa si chiede, oltre a questionStopwords ("E a Lisbona invece?").
private val followUpWords = setOf("invece", "allora", "then", "instead")

/** True se [question] comincia come il seguito di una domanda (italiano o inglese). */
internal fun isFollowUpQuestion(question: String): Boolean = followUpStart.containsMatchIn(question)

/**
 * La domanda da cercare e da mandare al modello per il seguito [question] di [previous]. Se il seguito nomina solo
 * un'altra citta' di [cities] ("E a Lisbona?" dopo "Cosa vedere a Roma?"), la domanda prima con la citta' cambiata;
 * se nomina una citta' e chiede anche altro, il seguito da solo; altrimenti le due domande di fila. Con [regionId] (la
 * regione aperta) un seguito che nomina un'altra nazione e nessuna citta' ("E in Giappone?") fa lo stesso con la citta' o
 * la nazione della domanda prima: unite, la citta' della domanda prima toglierebbe la ricerca nella nazione (namedPlace).
 */
internal fun followUpQuestion(previous: String, question: String, cities: List<String>, language: String = "it", regionId: String? = null): String {
    val newCities = namedCities(question, cities, language)
    val country = regionId?.takeIf { newCities.isEmpty() }?.let { namedPlace(question, it, language) }
    if (country != null) return countryFollowUp(previous, question, country.name, cities, language, regionId)
    val newCity = newCities.singleOrNull()
    val oldCity = namedCities(previous, cities, language).singleOrNull()
    val replaced = if (newCity != null && oldCity != null) replaceCity(previous, oldCity, spokenCityName(newCity)) else previous
    return when {
        newCities.isEmpty() -> "$previous $question"
        asksMoreThanPlaces(question, newCities) -> question
        newCity != null && newCity == oldCity -> previous
        replaced == previous -> "$previous $question"
        else -> replaced
    }
}

/** followUpQuestion per un seguito che nomina la nazione [country]: la domanda prima con il luogo cambiato, se ne ha uno. */
private fun countryFollowUp(previous: String, question: String, country: String, cities: List<String>, language: String, regionId: String): String {
    val oldPlace = namedCities(previous, cities, language).singleOrNull() ?: namedPlace(previous, regionId, language)?.name
    return when {
        asksMoreThanPlaces(question, listOf(country)) -> question
        oldPlace == null -> "$previous $question"
        else -> replaceCity(previous, oldPlace, country)
    }
}

private val wordWithMarks = Regex("""[\p{L}\p{N}\p{M}]+""")

/**
 * [text] con il primo nome di [city] sostituito da [replacement], cercato come namedCities: parole intere, senza
 * badare a maiuscole e accenti ("a Forli" trova "Forlì", "trasporto" non contiene "Porto").
 */
private fun replaceCity(text: String, city: String, replacement: String): String {
    val name = normalizedWords(spokenCityName(city)).trim().split(' ')
    val tokens = wordWithMarks.findAll(text).toList()
    val start = tokens.indices.firstOrNull { i ->
        i + name.size <= tokens.size && name.indices.all { folded(tokens[i + it].value) == name[it] }
    } ?: return text
    return text.replaceRange(tokens[start].range.first, tokens[start + name.size - 1].range.last + 1, replacement)
}

/** True se [question] ha parole di contenuto oltre ai nomi delle citta' [cities] ("dove si mangia" in "E a Porto dove si mangia?"). */
private fun asksMoreThanPlaces(question: String, cities: List<String>): Boolean {
    val cityWords = cities.flatMap { normalizedWords(spokenCityName(it)).trim().split(' ') }.toSet()
    return question.split(nonWord).map(::folded)
        .any { it.length >= MIN_CONTENT_WORD_CHARS && it !in questionStopwords && it !in followUpWords && it !in cityWords }
}

/**
 * La nota piu' vicina alla domanda, se ha in comune una parola di contenuto (sharesContentWord). Ricerca sulla domanda
 * in linguaggio naturale, non sulla ftsQuery (sintassi OR specifica delle guide): NoteRepository.search conta anche
 * parole come "per" o "come", che da sole non rendono pertinente una nota.
 */
private suspend fun NoteRepository.relevantNote(question: String): Note? =
    search(question, limit = NOTE_CANDIDATES).firstOrNull { sharesContentWord(question, "${it.title} ${it.body}") }

/**
 * True se [question] e [text] hanno in comune una parola di contenuto: lunga almeno MIN_CONTENT_WORD_CHARS, non in
 * questionStopwords e non in noteIgnoredWords.
 */
internal fun sharesContentWord(question: String, text: String): Boolean {
    val questionWords = question.split(nonWord).map(::folded)
        .filter { it.length >= MIN_CONTENT_WORD_CHARS && it !in questionStopwords && it !in noteIgnoredWords }.toSet()
    return questionWords.isNotEmpty() && text.split(nonWord).any { folded(it) in questionWords }
}

// Fuori da questionStopwords perche' sono nei titoli delle sezioni ("Dove mangiare"), ma non rendono pertinente una nota.
private val noteIgnoredWords = setOf("cosa", "dove", "come")

// Note candidate di NoteRepository.search tra cui cercare la prima con una parola di contenuto in comune.
private const val NOTE_CANDIDATES = 5

private const val STEM_CHARS = 5

// Lunghezza minima di una parola perche' conti come contenuto della domanda.
private const val MIN_CONTENT_WORD_CHARS = 4

/**
 * Radici (prime 5 lettere, senza accenti) delle parole della domanda in [ftsQuery], senza quelle della citta'
 * nominata [city]: scelgono i paragrafi di una sezione troppo lunga per il contesto ("estate" trova anche "estati").
 */
internal fun focusStems(ftsQuery: String, city: String?): Set<String> {
    val cityStems = city?.let { normalizedWords(spokenCityName(it)).split(' ').filter { w -> w.length >= MIN_CONTENT_WORD_CHARS }.map { w -> w.take(STEM_CHARS) } }.orEmpty()
    // Le parole corte tra virgolette ("tip", "sim") sarebbero radici di altre parole ("tipico", "simile"): non scelgono paragrafi.
    return ftsQuery.split(" OR ").filter { it.isNotBlank() && !(it.startsWith('"') && it.length - 2 < STEM_CHARS) }
        .map { folded(it.removeSuffix("*").trim('"')).take(STEM_CHARS) }.toSet() - cityStems.toSet()
}

/**
 * Corpo del contesto RAG: le sezioni migliori più, se c'è, la nota personale più pertinente alla
 * domanda, etichettata "Nota personale:" — nello stesso limite di caratteri del contesto, non in
 * aggiunta (vedi truncateContext). Le sezioni entrano in ordine (selectContext): con [focusStems] una sezione
 * troppo lunga lascia i paragrafi che parlano della domanda invece del solo inizio.
 */
// La nota ha uno spazio suo (fino a NOTE_MAX_CHARS) dentro maxChars: messa dopo le sezioni, un
// contesto lungo la taglierebbe via tutta, proprio l'informazione piu' personale.
private const val NOTE_MAX_CHARS = 500

internal fun buildOnDeviceContext(
    sections: List<AssistantSection>,
    note: Note?,
    maxChars: Int = 2_000,
    language: String = "it",
    focusStems: Set<String> = emptySet(),
): String {
    // Etichetta nella lingua del prompt: i modelli inglesi la vedono cosi' nel training (generate_sft_dataset_en.py).
    val label = if (language == "en") "Personal note" else "Nota personale"
    // Il testo delle guide e delle note non e' fidato: niente ordini all'assistente ne' etichette del template.
    val noteText = note?.let {
        truncateContext(withoutInjectedInstructionsAndLabels("$label: ${it.title}\n${it.body}"), NOTE_MAX_CHARS)
    }
    val sectionsBudget = (maxChars - (noteText?.let { it.length + 2 } ?: 0)).coerceAtLeast(0)
    val clean = sections.map { it.copy(body = withoutInjectedInstructionsAndLabels(it.body)) }
    val shared = withGeneralGuideShare(clean, focusStems, sectionsBudget)
    val parts = contextParts(shared.map { it.body }, focusStems, sectionsBudget).map { (index, part) -> shared[index] to part }
    val sectionsText = truncateContext(withGeneralGuideAfterFirstSection(parts).joinToString("\n\n") { it.second }, sectionsBudget)
    return listOfNotNull(sectionsText.takeIf { it.isNotBlank() }, noteText).joinToString("\n\n")
}

// I modelli online hanno contesti molto piu' larghi di quelli sul dispositivo: circa 2000 token invece di 500.
internal const val ONLINE_MAX_CHARS = 8_000

/** Il contesto per i modelli online: [text] in blocchi marcati con la fonte, [citations] delle sezioni che ci sono entrate. */
internal class OnlineContext(val text: String, val citations: List<String>)

/**
 * Come [buildOnDeviceContext], ma con un blocco per sezione (OnlinePromptTemplates.contextBlock) e il budget [maxChars]
 * che comprende i marcatori. La nota ha il suo spazio (NOTE_MAX_CHARS) e va in fondo; senza [note] non c'e' nessun blocco.
 */
internal fun buildOnlineContext(
    sections: List<AssistantSection>,
    note: Note?,
    maxChars: Int = ONLINE_MAX_CHARS,
    language: String = "it",
    focusStems: Set<String> = emptySet(),
): OnlineContext {
    val noteBlock = note?.let {
        val label = if (language == "en") "Personal note" else "Nota personale"
        OnlinePromptTemplates.contextBlock(label, truncateContext("${it.title}\n${it.body}", NOTE_MAX_CHARS), language)
    }
    var remaining = maxChars - (noteBlock?.let { it.length + 2 } ?: 0)
    val blocks = mutableListOf<Pair<AssistantSection, String>>()
    for (section in withGeneralGuideShare(sections, focusStems, remaining)) {
        val source = OnlinePromptTemplates.sourceOf(section.citation)
        val budget = remaining - OnlinePromptTemplates.contextBlock(source, "", language).length
        if (budget < MIN_SECTION_CHARS) break
        val part = relevantParagraphs(withoutInjectedInstructions(section.body), focusStems, budget)
        if (part.isNotBlank()) {
            val block = OnlinePromptTemplates.contextBlock(source, part, language)
            blocks += section to block
            remaining -= block.length + 2
        }
    }
    // Le fonti restano nell'ordine della ricerca, come nel motore sul dispositivo (citedSections).
    val text = (withGeneralGuideAfterFirstSection(blocks).map { it.second } + listOfNotNull(noteBlock)).joinToString("\n\n")
    return OnlineContext(text, blocks.map { it.first.citation })
}

// Sotto questo spazio residuo una sezione in piu' sarebbe solo un frammento.
private const val MIN_SECTION_CHARS = 50

// Quota massima del contesto per la pagina della guida generale quando dopo vengono altre sezioni: lunga, prendeva tutto
// lo spazio rimasto e la sezione del paese trovata dalla ricerca restava fuori dal contesto.
internal const val GENERAL_GUIDE_SHARE = 0.7

/**
 * [sections] con la prima pagina della guida generale, in qualunque posto, ridotta ai paragrafi con piu' radici [focusStems]
 * che stanno in GENERAL_GUIDE_SHARE di [budget] (relevantParagraphs), se dopo vengono altre sezioni; altrimenti [sections]
 * com'e'. Le sezioni prima della pagina (previsioni, allerte, distanze, vaccinazioni, numeri di emergenza, POI, mezzi
 * pubblici) restano intere. [budget] e' lo spazio di tutte le sezioni del contesto, non quello rimasto dopo le sezioni
 * che precedono la pagina: se queste sono lunghe, selectContext e buildOnlineContext la riducono ancora a quello che resta.
 */
internal fun withGeneralGuideShare(sections: List<AssistantSection>, focusStems: Set<String>, budget: Int): List<AssistantSection> {
    val index = sections.indexOfFirst { it.fromGeneralGuide }
    if (index < 0 || index == sections.lastIndex) return sections
    val share = (budget * GENERAL_GUIDE_SHARE).toInt()
    val page = sections[index]
    return sections.take(index) + page.copy(body = relevantParagraphs(page.body, focusStems, share)) + sections.drop(index + 1)
}

/**
 * [parts] (sezione e testo entrato nel contesto, nell'ordine in cui si e' riempito lo spazio) con la prima pagina della
 * guida generale subito dopo la prima sezione della ricerca che non e' della guida generale, e le altre pagine della guida
 * generale dopo le sezioni della ricerca; le sezioni calcolate restano in testa. Lo spazio e i paragrafi restano quelli
 * scelti prima: cambia solo l'ordine. In testa, la pagina lunga fa rispondere il modello solo con lei anche quando la
 * risposta era nella sezione del paese: misurato col modello 2B, a parita' di rifiuti, la sezione del paese usata in 16
 * risposte su 33 invece di 9 nelle domande di controllo italiane.
 */
internal fun <T> withGeneralGuideAfterFirstSection(parts: List<Pair<AssistantSection, T>>): List<Pair<AssistantSection, T>> {
    val (searched, computed) = parts.partition { it.first.fromSearch }
    val (general, others) = searched.partition { it.first.fromGeneralGuide }
    if (general.isEmpty() || others.isEmpty()) return parts
    return computed + others.first() + general.first() + others.drop(1) + general.drop(1)
}

/**
 * Le sezioni [bodies], in ordine di rilevanza, unite da riga vuota entro [maxChars]: ognuna prende dallo spazio
 * rimasto quello che le serve, intera se ci sta, altrimenti i paragrafi con piu' radici [focusStems] (relevantParagraphs).
 */
internal fun selectContext(bodies: List<String>, focusStems: Set<String>, maxChars: Int): String =
    truncateContext(contextParts(bodies, focusStems, maxChars).joinToString("\n\n") { it.second }, maxChars)

/** [selectContext] sezione per sezione: (indice in [bodies], testo entrato nel contesto). */
internal fun contextParts(bodies: List<String>, focusStems: Set<String>, maxChars: Int): List<Pair<Int, String>> {
    val parts = mutableListOf<Pair<Int, String>>()
    var remaining = maxChars
    for ((index, body) in bodies.withIndex()) {
        if (remaining < MIN_SECTION_CHARS) break
        val part = relevantParagraphs(body, focusStems, remaining)
        if (part.isNotBlank()) {
            parts += index to part
            remaining -= part.length + 2
        }
    }
    return parts
}

/**
 * [body] se sta in [budget]; altrimenti i suoi paragrafi (righe) con piu' radici [focusStems], a parita' i primi,
 * finche' ci stanno, rimessi nell'ordine del testo. Un solo paragrafo troppo lungo: il suo inizio, a frase intera.
 */
internal fun relevantParagraphs(body: String, focusStems: Set<String>, budget: Int): String {
    if (body.length <= budget) return body
    val paragraphs = body.lines().filter { it.isNotBlank() }
    val hits = paragraphs.map { p -> folded(p).let { text -> focusStems.count { it in text } } }
    val kept = mutableListOf<Int>()
    var used = 0
    for (i in paragraphs.indices.sortedWith(compareByDescending<Int> { hits[it] }.thenBy { it })) {
        val cost = paragraphs[i].length + 1
        if (used + cost <= budget) {
            kept += i
            used += cost
        }
    }
    return if (kept.isEmpty()) cutAtSentence(body, budget) else kept.sorted().joinToString("\n") { paragraphs[it] }
}

/**
 * FTS4 MATCH non tollera bene una domanda in linguaggio naturale così com'è (punteggiatura,
 * parole troppo corte che sono quasi sempre rumore): si tengono solo i token di almeno 4
 * lettere/cifre, uniti con OR per allargare il richiamo invece di richiederli tutti. Si scartano
 * anche i token che fanno parte del nome della regione (es. "marino" per "san-marino"): il filtro
 * per regionId in searchInRegion restringe gia' alla regione giusta, quindi in query sono solo
 * rumore che compare in ogni sezione e confonde il ranking per rilevanza. Per la stessa ragione si
 * scartano le parole della citta' nominata [city] (le sezioni candidate sono gia' solo sue: rara
 * nella tabella, peserebbe piu' della domanda), salvo che restino solo quelle, e le parole
 * interrogative o di servizio (questionStopwords). Le parole di almeno 5 lettere si cercano per
 * prefisso (ftsPrefix): l'indice non ha radici, e "mangia" deve trovare "Dove mangiare".
 */
internal fun buildFtsQuery(question: String, regionId: String, city: String? = null, keepCityWords: Boolean = true): String {
    val regionNameTokens = regionId.split(nonWord).map { it.lowercase() }.toSet()
    val words = question
        // Parole divise come le divide l'indice (unicode61): "dell'isola" e' "dell" e "isola", non "dellisola".
        .split(nonWord)
        // minuscolo: FTS riconosce AND/OR/NOT/NEAR come operatori solo in maiuscolo, e il confronto dei
        // termini ignora comunque maiuscole e minuscole
        .map { it.lowercase() }
        .filter { it.length >= MIN_CONTENT_WORD_CHARS && it !in regionNameTokens && folded(it) !in questionStopwords }
    val cityWords = city?.let { normalizedWords(spokenCityName(it)).split(' ').toSet() }.orEmpty()
    val phrases = shortQueryTerms.filter { " $it " in normalizedWords(question) }.map { "\"$it\"" }
    return (words.filter { folded(it) !in cityWords }.ifEmpty { if (keepCityWords) words else emptyList() }.map(::ftsPrefix) + phrases)
        .distinct()
        .joinToString(" OR ")
}

// Parole ed espressioni sotto le 4 lettere che buildFtsQuery altrimenti scarta: si cercano tra virgolette, come frase
// ("jet lag" e' la pagina della guida generale Jet lag, non "jet" e "lag" ovunque; "tip" la pagina Tipping).
private val shortQueryTerms = listOf("jet lag", "wi fi", "tip", "tips", "sim", "atm", "first aid", "pronto soccorso")

/**
 * [word] come prefisso FTS ("piatti" -> "piatt*", che trova anche "piatto"): le prime 5 lettere, 6 dalle parole di
 * 8 ("passaporto" -> "passap*", non "passa*" che trova "passare"); intera sotto le 5 ("roma" non trova "romantico").
 */
private fun ftsPrefix(word: String): String = when {
    word.length < STEM_CHARS -> word
    word.length < LONG_WORD_CHARS -> word.take(STEM_CHARS) + "*"
    else -> word.take(STEM_CHARS + 1) + "*"
}

private const val LONG_WORD_CHARS = 8

// Parole della domanda (senza accenti) che compaiono in quasi ogni sezione e non dicono di cosa si parla (word_lists.txt).
private val questionStopwords = WordLists.questionStopwords

// maxChars di default ~2000 = ~500 token (stima 4 caratteri/token) per il chunk RAG.
internal fun truncateContext(context: String, maxChars: Int = 2_000): String = cutAtSentence(context, maxChars)

/**
 * [text] entro [maxChars], tagliato dopo l'ultima frase intera (".", "!", "?", "…" seguiti da uno spazio, o fine riga) se
 * ne resta piu' di meta', altrimenti all'ultimo spazio; a meta' parola solo senza spazi. Il modello copiava la frase
 * spezzata ("…sono bassi; i"). Replica: cut_at_sentence in eval_retrieval.py.
 */
private fun cutAtSentence(text: String, maxChars: Int): String {
    if (text.length <= maxChars) return text
    val probe = text.take(maxChars + 1)
    val sentenceEnd = SENTENCE_CUT.findAll(probe).map { it.range.last + 1 }.lastOrNull { it <= maxChars }?.takeIf { it > maxChars / 2 }
    val cut = sentenceEnd ?: probe.indexOfLast { it == ' ' || it == '\n' }.takeIf { it > 0 }
    return cut?.let { text.take(it).trimEnd() } ?: text.take(maxChars)
}

private val SENTENCE_CUT = Regex("[.!?…](?=\\s|$)|\n")

/** Con un testo selezionato niente posizione e vaccinazioni: le sceglierebbe il testo di un'altra app, non la domanda. */
private fun personalSections(sharePersonal: Boolean, selectedText: String?): Boolean = sharePersonal && selectedText.isNullOrBlank()

/** Il testo con cui si cercano le sezioni: il testo selezionato, entro il limite della domanda, o la domanda. */
private fun searchedText(question: String, selectedText: String?): String = selectedText?.takeIf { it.isNotBlank() }?.let(::limitedQuestion) ?: question

/** Sul dispositivo, con un testo selezionato il contesto e' solo il testo: nessuna sezione della guida. */
private fun selectedTextOnly(mode: AiEngineMode, selectedText: String?): Boolean = mode == AiEngineMode.ON_DEVICE && !selectedText.isNullOrBlank()

/** Sul dispositivo e senza testo selezionato il modello puo' scegliere la categoria della domanda (modelQuestionCategory). */
private fun modelPicksCategory(mode: AiEngineMode, selectedText: String?): Boolean = mode == AiEngineMode.ON_DEVICE && selectedText.isNullOrBlank()
