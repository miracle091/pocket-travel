package com.pockettravel.feature.map

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Coordinate e link nella ricerca, preferiti e posti che arrivano da altre app. */
@OptIn(ExperimentalCoroutinesApi::class)
class NavigationPlannerDestinationsTest : NavigationPlannerTestBase() {
    private fun TestScope.search(viewModel: NavigationPlannerViewModel, text: String): List<PlannerResult> {
        viewModel.setQuery(text)
        advanceTimeBy(300)
        runCurrent()
        return settled(viewModel.uiState).results
    }

    // --- Coordinate nella ricerca ---

    @Test
    fun `delle coordinate nella ricerca diventano la prima riga, con la regione che contiene il punto`() = runTest {
        val viewModel = viewModel()
        viewModel.load("r1")
        viewModel.startSearch(PlannerField.TO)

        val row = search(viewModel, "48,86 2,33").single()

        assertEquals(NavigationPlace("48.86000, 2.33000", 48.86, 2.33, "r2"), row.place)
        assertEquals(R.string.planner_type_coordinates, row.typeLabel)
        assertEquals("Francia", row.otherRegionName)
    }

    @Test
    fun `delle coordinate danno solo la riga del punto, senza cercare per nome`() = runTest {
        dao.rows += poiRow(1, "12 34", category = "museum", osmTag = "tourism=museum")
        val viewModel = viewModel()
        viewModel.load("r1")
        viewModel.startSearch(PlannerField.TO)

        val names = search(viewModel, "12 34").map { it.place.name }

        assertEquals(listOf("12.00000, 34.00000"), names)
    }

    @Test
    fun `un link di Google Maps da' la riga con il nome del posto e non cerca per nome`() = runTest {
        dao.rows += poiRow(1, "Eiffel", category = "museum", osmTag = "tourism=museum")
        val viewModel = viewModel()
        viewModel.load("r1")
        viewModel.startSearch(PlannerField.WAYPOINT)

        val rows = search(viewModel, "https://www.google.com/maps/place/Eiffel+Tower/@48.8583,2.2944,17z")

        assertEquals(listOf(NavigationPlace("Eiffel Tower", 48.8583, 2.2944, "r2")), rows.map { it.place })
    }

    @Test
    fun `un punto fuori da ogni regione va alla regione aperta`() = runTest {
        val viewModel = viewModel()
        viewModel.load("r2")
        viewModel.startSearch(PlannerField.TO)

        val row = search(viewModel, "-33.86, 151.21").single()

        assertEquals("r2", row.place.regionId)
        assertNull(row.otherRegionName)
    }

    @Test
    fun `un testo che non e' un punto non aggiunge la riga delle coordinate`() = runTest {
        val viewModel = viewModel()
        viewModel.load("r1")
        viewModel.startSearch(PlannerField.TO)

        assertEquals(emptyList<PlannerResult>(), search(viewModel, "https://esempio.it/pagina"))
    }

    // --- Preferiti ---

    @Test
    fun `un preferito si salva col nome scelto, compare nello stato e si toglie`() = runTest {
        val viewModel = viewModel()

        viewModel.saveFavorite(colosseo, "Alloggio")
        assertEquals(listOf(colosseo.copy(name = "Alloggio")), settled(viewModel.uiState).favorites)

        viewModel.removeFavorite(colosseo.copy(name = "Alloggio"))
        assertEquals(emptyList<NavigationPlace>(), settled(viewModel.uiState).favorites)
    }

    @Test
    fun `la destinazione salvata tra i preferiti prende il nome scelto`() = runTest {
        val viewModel = viewModel()
        val point = NavigationPlace("Punto sulla mappa", 41.89, 12.49, "r1")
        viewModel.setDestination(point)
        runCurrent()

        viewModel.saveFavorite(point, "  Alloggio ")

        assertEquals(point.copy(name = "Alloggio"), settled(viewModel.uiState).to)
    }

    @Test
    fun `salvare lo stesso punto cambia il nome invece di ripeterlo`() = runTest {
        val viewModel = viewModel()
        viewModel.saveFavorite(colosseo, "Alloggio")

        viewModel.saveFavorite(colosseo, "Da Marco")

        assertEquals(listOf(colosseo.copy(name = "Da Marco")), settled(viewModel.uiState).favorites)
    }

    @Test
    fun `un nome vuoto non si salva e i preferiti di regioni non installate non compaiono`() = runTest {
        val viewModel = viewModel()

        viewModel.saveFavorite(colosseo, "   ")
        viewModel.saveFavorite(NavigationPlace("Lontano", 1.0, 1.0, "r9"), "Lontano")

        assertEquals(emptyList<NavigationPlace>(), settled(viewModel.uiState).favorites)
    }

    @Test
    fun `i preferiti restano dopo la chiusura dell'app`() {
        FavoriteDestinations(files).save(duomo, "Alloggio")

        assertEquals(listOf(duomo.copy(name = "Alloggio")), FavoriteDestinations(files).places.value)
    }

    // --- Posti da altre app ---

    @Test
    fun `un geo con coordinate diventa la destinazione e apre l'anteprima`() = runTest {
        val viewModel = viewModel()

        val message = viewModel.openSharedPlace("geo:48.86,2.33")
        runCurrent()

        assertNull(message)
        assertEquals(NavigationPlace("48.86000, 2.33000", 48.86, 2.33, "r2"), settled(viewModel.uiState).to)
        assertNull(settled(viewModel.uiState).from)
    }

    @Test
    fun `un testo condiviso con un link di OpenStreetMap da' la destinazione`() = runTest {
        val viewModel = viewModel()

        viewModel.openSharedPlace("Guarda: https://www.openstreetmap.org/?mlat=45.46&mlon=9.19")

        assertEquals(NavigationPlace("45.46000, 9.19000", 45.46, 9.19, "r1"), settled(viewModel.uiState).to)
    }

    @Test
    fun `un geo che chiede di cercare un testo apre la ricerca della destinazione`() = runTest {
        val viewModel = viewModel()

        val message = viewModel.openSharedPlace("geo:0,0?q=Via%20Roma%201")

        assertNull(message)
        assertEquals(PlannerField.TO, settled(viewModel.uiState).searching)
        assertEquals("Via Roma 1", settled(viewModel.uiState).query)
        assertNull(settled(viewModel.uiState).to)
    }

    @Test
    fun `un link di HERE con solo l'id o un testo senza posto danno un messaggio e lasciano la destinazione com'e'`() = runTest {
        val viewModel = viewModel()

        assertEquals(R.string.shared_place_link_failed, viewModel.openSharedPlace("https://share.here.com/p/s-A"))
        assertEquals(R.string.shared_place_unreadable, viewModel.openSharedPlace("Ciao a tutti"))
        assertNull(settled(viewModel.uiState).to)
    }

    // --- Link brevi ---

    private val shortUrl = "https://maps.app.goo.gl/AbC123"
    private val louvrePoint = PlaceReading.Coordinates(48.86, 2.33, "Louvre")

    // Dopo l'attesa della ricerca, che parte quando il testo non cambia piu'.
    private fun TestScope.searched(viewModel: NavigationPlannerViewModel): PlannerUiState {
        advanceTimeBy(1_000)
        return settled(viewModel.uiState)
    }

    private fun TestScope.linkViewModel() = viewModel().apply { setSearchVisible(true) }

    private fun step(step: ShortLinkStep) = ShortLinkState(ShortLinkService.GOOGLE, step)

    @Test
    fun `senza consenso un link breve non contatta il servizio, e dopo Non ora si chiede alla prossima ricerca`() = runTest {
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = linkViewModel()
        viewModel.startSearch(PlannerField.TO)
        viewModel.setQuery(shortUrl)
        assertEquals(step(ShortLinkStep.ASK), searched(viewModel).shortLink)

        viewModel.declineShortLinks()
        assertEquals(step(ShortLinkStep.UNREAD), searched(viewModel).shortLink)
        viewModel.setQuery("https://goo.gl/maps/XyZ")
        assertEquals("la ricerca e' la stessa", step(ShortLinkStep.UNREAD), searched(viewModel).shortLink)
        assertNull(viewModel.openSharedPlace(shortUrl))
        assertEquals(step(ShortLinkStep.ASK), searched(viewModel).shortLink)

        assertEquals(emptyList<String>(), shortLinks.requests)
        assertFalse(NavigationPreferences(files).readShortLinks.value)
    }

    @Test
    fun `con Consenti il link incollato da' il suo punto, e la scelta resta`() = runTest {
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = linkViewModel()
        viewModel.startSearch(PlannerField.TO)
        viewModel.setQuery(shortUrl)
        searched(viewModel)

        viewModel.allowShortLinks()
        val state = searched(viewModel)

        assertEquals(listOf(louvre), state.results.map { it.place })
        assertNull(state.shortLink)
        assertNull("un link incollato si sceglie con un tocco", state.to)
        assertEquals(listOf(shortUrl), shortLinks.requests)
        assertTrue(NavigationPreferences(files).readShortLinks.value)
    }

    @Test
    fun `un link breve condiviso chiede il consenso e poi diventa la destinazione`() = runTest {
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = linkViewModel()

        assertNull(viewModel.openSharedPlace("Guarda qui\n$shortUrl?g_st=ic"))
        assertEquals(step(ShortLinkStep.ASK), searched(viewModel).shortLink)
        assertNull(searched(viewModel).to)
        viewModel.allowShortLinks()

        assertEquals(louvre, searched(viewModel).to)
        assertNull(searched(viewModel).searching)
    }

    @Test
    fun `un link breve che da' un nome lo cerca`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        shortLinks.answers[shortUrl] = PlaceReading.Search("Via Roma 1, Rimini")
        val viewModel = linkViewModel()

        viewModel.openSharedPlace(shortUrl)
        val state = searched(viewModel)

        assertEquals("Via Roma 1, Rimini", state.query)
        assertEquals(PlannerField.TO, state.searching)
        assertNull(state.shortLink)
    }

    @Test
    fun `senza rete il link breve si rilegge tornando sulla schermata, senza un posto no`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        val failing = "https://goo.gl/maps/XyZ"
        shortLinks.answers[failing] = PlaceReading.Unreadable
        val viewModel = viewModel()
        viewModel.startSearch(PlannerField.TO)

        listOf(shortUrl to step(ShortLinkStep.NO_NETWORK), failing to step(ShortLinkStep.FAILED)).forEach { (url, expected) ->
            viewModel.setQuery(url)
            repeat(2) {
                viewModel.setSearchVisible(false)
                searched(viewModel)
                viewModel.setSearchVisible(true)
                assertEquals(expected, searched(viewModel).shortLink)
            }
        }
        assertEquals(listOf(shortUrl, shortUrl, failing), shortLinks.requests)

        viewModel.setQuery("Louvre")
        assertNull(searched(viewModel).shortLink)
    }

    @Test
    fun `fuori dallo schermo un link breve non si chiede e la sua risposta non conta`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = viewModel()
        viewModel.openSharedPlace(shortUrl)
        searched(viewModel)
        assertEquals(emptyList<String>(), shortLinks.requests)

        val gate = CompletableDeferred<Unit>().also { shortLinks.gate = it }
        viewModel.setSearchVisible(true)
        searched(viewModel)
        assertEquals(listOf(shortUrl), shortLinks.requests)
        viewModel.setSearchVisible(false)
        gate.complete(Unit)

        assertNull(searched(viewModel).to)
    }

    @Test
    fun `la risposta a un link scartato non cambia la ricerca ne' la destinazione`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        listOf(louvrePoint, PlaceReading.Search("Via Roma"), PlaceReading.Unreadable).forEach { answer ->
            handle = SavedStateHandle()
            shortLinks.answers[shortUrl] = answer
            val viewModel = linkViewModel()
            val gate = CompletableDeferred<Unit>().also { shortLinks.gate = it }
            viewModel.openSharedPlace(shortUrl)
            searched(viewModel)

            viewModel.setQuery("Colosseo")
            gate.complete(Unit)
            runCurrent()
            assertEquals("Colosseo", searched(viewModel).query)
            assertNull(searched(viewModel).to)
            assertNull(searched(viewModel).shortLink)

            // Chiusa la ricerca con un'altra destinazione, resta quella.
            val second = CompletableDeferred<Unit>().also { shortLinks.gate = it }
            viewModel.openSharedPlace(shortUrl)
            searched(viewModel)
            viewModel.setDestination(colosseo)
            second.complete(Unit)
            val state = searched(viewModel)
            assertEquals(colosseo, state.to)
            assertEquals("", state.query)
            assertNull(state.searching)
            assertNull(state.shortLink)
            host?.clear()
        }
    }

    private fun NavigationPlannerViewModel.type(text: String) = (1..text.length).forEach { setQuery(text.take(it)) }

    @Test
    fun `un link scritto a mano si legge solo con Cerca`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = linkViewModel()
        viewModel.startSearch(PlannerField.TO)
        (shortUrl.length - 3..shortUrl.length).forEach { end ->
            viewModel.type(shortUrl.take(end))
            assertEquals(step(ShortLinkStep.TYPED), searched(viewModel).shortLink)
        }
        assertEquals(emptyList<String>(), shortLinks.requests)

        viewModel.submitSearch()

        assertEquals(listOf(louvre), searched(viewModel).results.map { it.place })
        assertNull(searched(viewModel).shortLink)
        assertEquals(listOf(shortUrl), shortLinks.requests)

        // Cambiato dopo Cerca, aspetta di nuovo; una ricerca nuova riparte da capo.
        viewModel.setQuery(shortUrl + "4")
        assertEquals(step(ShortLinkStep.TYPED), searched(viewModel).shortLink)
        viewModel.openSharedPlace(shortUrl)
        assertEquals(louvre, searched(viewModel).to)
        assertEquals(listOf(shortUrl, shortUrl), shortLinks.requests)
    }

    @Test
    fun `scrivendo un link a mano il consenso si chiede solo con Cerca`() = runTest {
        val viewModel = linkViewModel()
        viewModel.startSearch(PlannerField.TO)
        viewModel.type(shortUrl)
        assertEquals(step(ShortLinkStep.TYPED), searched(viewModel).shortLink)

        viewModel.submitSearch()

        assertEquals(step(ShortLinkStep.ASK), searched(viewModel).shortLink)
        assertEquals(emptyList<String>(), shortLinks.requests)
    }

    @Test
    fun `un link condiviso diventa la destinazione anche se lo schermo si spegne appena arriva la risposta`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        shortLinks.answers[shortUrl] = louvrePoint
        // Con un dispatcher suo, la ricerca della regione resta in attesa dopo la risposta.
        val viewModel = viewModel(io = StandardTestDispatcher(testScheduler)).apply { setSearchVisible(true) }
        val gate = CompletableDeferred<Unit>().also { shortLinks.gate = it }
        viewModel.openSharedPlace(shortUrl)
        searched(viewModel)

        gate.complete(Unit)
        viewModel.setSearchVisible(false)
        assertNull(searched(viewModel).to)
        viewModel.setSearchVisible(true)

        assertEquals(louvre, searched(viewModel).to)
    }

    @Test
    fun `la lettura finisce quando la riga del link e' pronta`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = viewModel(io = StandardTestDispatcher(testScheduler)).apply { setSearchVisible(true) }
        val gate = CompletableDeferred<Unit>().also { shortLinks.gate = it }
        viewModel.startSearch(PlannerField.TO)
        viewModel.setQuery(shortUrl)
        searched(viewModel)

        gate.complete(Unit)
        assertEquals("la riga aspetta la regione", step(ShortLinkStep.READING), viewModel.uiState.value.shortLink)

        val state = searched(viewModel)
        assertNull(state.shortLink)
        assertEquals(listOf(louvre), state.results.map { it.place })
    }

    @Test
    fun `un link cambiato, chiuso o nascosto prima dell'attesa non si chiede`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        val viewModel = linkViewModel()
        listOf<() -> Unit>(
            { viewModel.setQuery("Colosseo") },
            { viewModel.cancelSearch() },
            { viewModel.setSearchVisible(false) },
            { navigationPreferences.setReadShortLinks(false) },
        ).forEach { discard ->
            viewModel.startSearch(PlannerField.TO)
            viewModel.setQuery(shortUrl)
            advanceTimeBy(250)
            discard()
            searched(viewModel)
        }
        assertEquals(emptyList<String>(), shortLinks.requests)
    }

    @Test
    fun `tolto il consenso durante la lettura, la risposta non conta`() = runTest {
        listOf(louvrePoint, PlaceReading.Search("Via Roma"), PlaceReading.Unreadable).forEach { answer ->
            handle = SavedStateHandle()
            navigationPreferences.setReadShortLinks(true)
            shortLinks.answers[shortUrl] = answer
            val viewModel = linkViewModel()
            val gate = CompletableDeferred<Unit>().also { shortLinks.gate = it }
            viewModel.openSharedPlace(shortUrl)
            searched(viewModel)

            navigationPreferences.setReadShortLinks(false)
            gate.complete(Unit)

            val state = searched(viewModel)
            assertEquals(shortUrl, state.query)
            assertNull(state.to)
            assertEquals(step(ShortLinkStep.ASK), state.shortLink)
            host?.clear()
        }
    }

    @Test
    fun `una posizione nuova durante la lettura non chiede di nuovo il link`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        gps.permission = true
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = linkViewModel()
        val gate = CompletableDeferred<Unit>().also { shortLinks.gate = it }
        viewModel.startSearch(PlannerField.TO)
        viewModel.setQuery(shortUrl)
        searched(viewModel)

        gps.emit(fix())
        searched(viewModel)
        gate.complete(Unit)

        assertEquals(listOf(louvre), searched(viewModel).results.map { it.place })
        assertEquals(listOf(shortUrl), shortLinks.requests)
    }

    @Test
    fun `un link breve condiviso riparte dalla propria posizione, senza le tappe di prima`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        shortLinks.answers[shortUrl] = louvrePoint
        val viewModel = linkViewModel()
        viewModel.plan(colosseo)
        viewModel.startSearch(PlannerField.WAYPOINT)
        viewModel.choose(duomo)

        viewModel.openSharedPlace(shortUrl)
        val state = searched(viewModel)

        assertEquals(louvre, state.to)
        assertNull(state.from)
        assertEquals(emptyList<NavigationPlace>(), state.waypoints)
    }

    @Test
    fun `un link incollato con un nome da cercare trova i posti con quel nome`() = runTest {
        dao.rows += poiRow(1, "Colosseo")
        val viewModel = viewModel()
        viewModel.startSearch(PlannerField.TO)

        viewModel.setQuery("https://waze.com/ul?q=Colosseo")

        assertEquals(listOf("Colosseo"), searched(viewModel).results.map { it.place.name })
    }

    @Test
    fun `senza regioni un link breve condiviso non contatta il servizio`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        regions.installedRegions.value = emptyList()

        val viewModel = linkViewModel()
        assertEquals(R.string.shared_place_no_regions, viewModel.openSharedPlace(shortUrl))
        searched(viewModel)
        assertEquals(emptyList<String>(), shortLinks.requests)
    }

    @Test
    fun `senza rete Cerca riprova il link, letto una volta non lo chiede piu'`() = runTest {
        navigationPreferences.setReadShortLinks(true)
        val viewModel = linkViewModel()
        viewModel.startSearch(PlannerField.TO)
        viewModel.setQuery(shortUrl)
        assertEquals(step(ShortLinkStep.NO_NETWORK), searched(viewModel).shortLink)

        shortLinks.answers[shortUrl] = louvrePoint
        viewModel.submitSearch()
        assertEquals(listOf(louvre), searched(viewModel).results.map { it.place })

        viewModel.submitSearch()
        searched(viewModel)
        assertEquals(listOf(shortUrl, shortUrl), shortLinks.requests)
    }
}
