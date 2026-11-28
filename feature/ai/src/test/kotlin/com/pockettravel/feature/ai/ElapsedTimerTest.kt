package com.pockettravel.feature.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class ElapsedTimerTest {
    // Orologio monotono finto; l'ora di sistema (che un cambio di fuso o la rete possono spostare) qui non c'entra.
    private var nanos = 5_000_000_000L

    @Test
    fun `la durata e la differenza dell'orologio monotono in millisecondi`() {
        val timer = ElapsedTimer { nanos }
        nanos += 1_500_000_000L
        assertEquals(1500L, timer.elapsedMs())
    }

    @Test
    fun `senza tempo trascorso la durata e zero`() {
        assertEquals(0L, ElapsedTimer { nanos }.elapsedMs())
    }
}
