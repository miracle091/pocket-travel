package com.pockettravel.core.sync

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pockettravel.core.data.alerts.Alert
import com.pockettravel.core.data.alerts.AlertKind
import com.pockettravel.core.data.alerts.AlertLevel
import com.pockettravel.core.data.alerts.AlertSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "it")
class AlertNotifierTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    // I termini di MeteoAlarm chiedono il titolo invariato insieme a quello riscritto.
    @Test
    fun `la notifica espansa ha anche il titolo originale di Meteoalarm`() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val title = "Yellow Wind Warning issued for Italy - Puglia"
        val alert = Alert(
            id = "1",
            source = AlertSource.METEOALARM,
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

        AlertNotifier(context).show(RegionAlertNotification("italia", "Italia", alert, otherAlerts = 0))

        val manager = context.getSystemService(NotificationManager::class.java)
        val extras = shadowOf(manager).allNotifications.single().extras
        val text = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        assertNotEquals("il titolo e' riscritto", title, text)
        assertEquals("$text\n$title", extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
    }
}
