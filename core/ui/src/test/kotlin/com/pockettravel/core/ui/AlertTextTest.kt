package com.pockettravel.core.ui

import com.pockettravel.core.data.alerts.Alert
import com.pockettravel.core.data.alerts.AlertKind
import com.pockettravel.core.data.alerts.AlertLevel
import com.pockettravel.core.data.alerts.AlertSource
import com.pockettravel.core.data.alerts.NationalEventType
import com.pockettravel.core.data.alerts.NationalHazard
import com.pockettravel.core.data.alerts.WarningColor
import com.pockettravel.core.data.alerts.WeatherHazard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlertTextTest {

    @Test
    fun `il livello del vulcano si legge dal codice evento di GeoNet`() {
        assertEquals(3, volcanoLevel("VAL3"))
        assertNull(volcanoLevel("VALd"))
        assertNull(volcanoLevel("EQ"))
    }

    // getValue lancerebbe nel worker delle notifiche per una voce nuova senza testo.
    @Test
    fun `ogni voce degli enum delle allerte ha il suo testo`() {
        assertEquals(WarningColor.entries.toSet(), COLOR_NAMES.keys)
        assertEquals(WeatherHazard.entries.toSet(), HAZARD_NAMES.keys)
        assertEquals(NationalHazard.entries.toSet(), NATIONAL_HAZARDS.keys)
        assertEquals(NationalEventType.entries.toSet(), NATIONAL_TYPES.keys)
    }

    // I termini di MeteoAlarm chiedono il testo invariato accanto a quello riscritto.
    @Test
    fun `un titolo di Meteoalarm riscritto porta con se' l'originale`() {
        val title = "Yellow Wind Warning issued for Italy - Puglia"
        assertEquals(title, AlertText.originalTitle(alert(AlertSource.METEOALARM, title), "Allerta gialla per vento"))
    }

    @Test
    fun `l'originale non si ripete se il titolo non e' riscritto, ne' per le altre fonti`() {
        val title = "Severe weather"
        assertNull(AlertText.originalTitle(alert(AlertSource.METEOALARM, title), title))
        assertNull(AlertText.originalTitle(alert(AlertSource.USGS, "M 5.1 - Malfa, Italy"), "Terremoto di magnitudo 5,1"))
    }

    private fun alert(source: AlertSource, title: String) = Alert(
        id = "1",
        source = source,
        kind = AlertKind.WEATHER,
        level = AlertLevel.LOW,
        sourceLevel = null,
        title = title,
        details = null,
        startsAt = null,
        endsAt = null,
        area = null,
        areaName = null,
        url = null,
    )
}
