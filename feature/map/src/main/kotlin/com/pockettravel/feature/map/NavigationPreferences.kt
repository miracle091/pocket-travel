package com.pockettravel.feature.map

import androidx.core.content.edit
import com.pockettravel.core.data.PreferencesFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Preferenze del Navigatore, dalle Impostazioni. */
@Singleton
class NavigationPreferences @Inject constructor(preferences: PreferencesFactory) {
    private val prefs = preferences.open("navigation")

    private val _stopGpsOnArrival = MutableStateFlow(prefs.getBoolean(KEY_STOP_GPS_ON_ARRIVAL, true))

    /**
     * All'arrivo la navigazione si chiude e il GPS si spegne da solo, anche con l'app in background (risparmia
     * batteria). Spento, la navigazione resta aperta col GPS acceso finche' non si tocca "Termina": utile se la
     * destinazione e' un punto di passaggio o se l'arrivo scatta qualche metro prima.
     */
    val stopGpsOnArrival: StateFlow<Boolean> = _stopGpsOnArrival.asStateFlow()

    fun setStopGpsOnArrival(stop: Boolean) {
        prefs.edit { putBoolean(KEY_STOP_GPS_ON_ARRIVAL, stop) }
        _stopGpsOnArrival.value = stop
    }

    private val _walkingHaptics = MutableStateFlow(prefs.getBoolean(KEY_WALKING_HAPTICS, true))

    /** Vibrazione leggera alle svolte e all'arrivo nella navigazione a piedi (NavigationHaptics). */
    val walkingHaptics: StateFlow<Boolean> = _walkingHaptics.asStateFlow()

    fun setWalkingHaptics(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_WALKING_HAPTICS, enabled) }
        _walkingHaptics.value = enabled
    }

    private val _voiceGuidance = MutableStateFlow(prefs.getBoolean(KEY_VOICE_GUIDANCE, true))

    /** Indicazioni dette a voce durante la navigazione, con la voce di sistema installata (NavigationAnnouncer). */
    val voiceGuidance: StateFlow<Boolean> = _voiceGuidance.asStateFlow()

    fun setVoiceGuidance(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_VOICE_GUIDANCE, enabled) }
        _voiceGuidance.value = enabled
    }

    private val _readShortLinks = MutableStateFlow(prefs.getBoolean(KEY_READ_SHORT_LINKS, false))

    /** Consenso a chiedere ai servizi di mappe dove portano i loro link brevi (ShortLinkExpander); spento finche' non si da'. */
    val readShortLinks: StateFlow<Boolean> = _readShortLinks.asStateFlow()

    fun setReadShortLinks(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_READ_SHORT_LINKS, enabled) }
        _readShortLinks.value = enabled
    }

    private val _avoid = MutableStateFlow(RouteAvoid.decode(prefs.getString(KEY_AVOID, null)))

    /** Cosa evitare nei percorsi, dalle Impostazioni: il valore di partenza di ogni percorso, che l'anteprima cambia per quel percorso. */
    val avoid: StateFlow<Set<RouteAvoid>> = _avoid.asStateFlow()

    fun setAvoid(avoid: Set<RouteAvoid>) {
        prefs.edit { putString(KEY_AVOID, RouteAvoid.encode(avoid)) }
        _avoid.value = avoid
    }

    /**
     * La navigazione in corso, salvata su disco finche' non si chiude: se il sistema chiude l'app (anche a schermo
     * spento), alla riapertura il Navigatore propone di riprenderla, sia dalle app recenti sia dall'icona.
     */
    fun saveActiveNavigation(navigation: ActiveNavigation) {
        prefs.edit {
            putString(KEY_NAVIGATION_PLACE, RecentDestinations.encode(listOf(navigation.place)))
            putString(KEY_NAVIGATION_REGION, navigation.regionId)
            putString(KEY_NAVIGATION_MODE, navigation.mode.name)
            putLong(KEY_NAVIGATION_ARRIVE_BY, navigation.arriveByEpochMinute ?: -1L)
            putLong(KEY_NAVIGATION_STARTED, navigation.startedAtMillis)
            putString(KEY_NAVIGATION_TRIP, navigation.toCatch?.let(TripToCatch::encode))
            putString(KEY_NAVIGATION_AVOID, RouteAvoid.encode(navigation.avoid))
            putString(KEY_NAVIGATION_WAYPOINTS, RecentDestinations.encode(navigation.waypoints))
        }
    }

    /** La navigazione salvata, se c'e' e non e' troppo vecchia (dopo [ACTIVE_NAVIGATION_MAX_AGE_MILLIS] non ha piu' senso riprenderla). */
    fun activeNavigation(now: Long = System.currentTimeMillis()): ActiveNavigation? {
        val place = RecentDestinations.decode(prefs.getString(KEY_NAVIGATION_PLACE, null)).firstOrNull() ?: return null
        val started = prefs.getLong(KEY_NAVIGATION_STARTED, 0L)
        if (now - started > ACTIVE_NAVIGATION_MAX_AGE_MILLIS) {
            clearActiveNavigation()
            return null
        }
        return ActiveNavigation(
            regionId = prefs.getString(KEY_NAVIGATION_REGION, null) ?: place.regionId,
            place = place,
            mode = prefs.getString(KEY_NAVIGATION_MODE, null)?.let { name -> RouteProfile.entries.firstOrNull { it.name == name } } ?: RouteProfile.WALK,
            arriveByEpochMinute = prefs.getLong(KEY_NAVIGATION_ARRIVE_BY, -1L).takeIf { it >= 0 },
            startedAtMillis = started,
            toCatch = TripToCatch.decode(prefs.getString(KEY_NAVIGATION_TRIP, null)),
            avoid = RouteAvoid.decode(prefs.getString(KEY_NAVIGATION_AVOID, null)),
            waypoints = RecentDestinations.decode(prefs.getString(KEY_NAVIGATION_WAYPOINTS, null)),
        )
    }

    fun clearActiveNavigation() = prefs.edit {
        remove(KEY_NAVIGATION_PLACE)
        remove(KEY_NAVIGATION_REGION)
        remove(KEY_NAVIGATION_MODE)
        remove(KEY_NAVIGATION_ARRIVE_BY)
        remove(KEY_NAVIGATION_STARTED)
        remove(KEY_NAVIGATION_TRIP)
        remove(KEY_NAVIGATION_AVOID)
        remove(KEY_NAVIGATION_WAYPOINTS)
    }

    private companion object {
        const val KEY_NAVIGATION_PLACE = "guidance_place"
        const val KEY_NAVIGATION_REGION = "guidance_region"
        const val KEY_NAVIGATION_MODE = "guidance_mode"
        const val KEY_NAVIGATION_ARRIVE_BY = "guidance_arrive_by"
        const val KEY_NAVIGATION_STARTED = "guidance_started"
        const val KEY_NAVIGATION_TRIP = "guidance_trip"
        const val KEY_NAVIGATION_AVOID = "guidance_avoid"
        const val KEY_NAVIGATION_WAYPOINTS = "guidance_waypoints"
        const val ACTIVE_NAVIGATION_MAX_AGE_MILLIS = 12 * 60 * 60 * 1000L
        const val KEY_STOP_GPS_ON_ARRIVAL = "stop_gps_on_arrival"
        const val KEY_WALKING_HAPTICS = "walking_haptics"
        const val KEY_VOICE_GUIDANCE = "voice_guidance"
        const val KEY_AVOID = "avoid"
        const val KEY_READ_SHORT_LINKS = "read_short_links"
    }
}

/** Una navigazione avviata e non ancora chiusa (vedi [NavigationPreferences.saveActiveNavigation]). */
data class ActiveNavigation(
    val regionId: String,
    val place: NavigationPlace,
    val mode: RouteProfile,
    // Ora di arrivo scelta, in minuti dall'epoca come ora locale (null se si e' partiti senza).
    val arriveByEpochMinute: Long?,
    val startedAtMillis: Long,
    // "Raggiungi la fermata": la corsa da prendere, per riprendere anche il passaggio alla successiva.
    val toCatch: TripToCatch? = null,
    // Cosa evitare, scelto nell'anteprima: vale anche per i ricalcoli.
    val avoid: Set<RouteAvoid> = emptySet(),
    // Le tappe non ancora raggiunte, in ordine.
    val waypoints: List<NavigationPlace> = emptyList(),
)
