package com.pockettravel.core.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Caratteri che URI rifiuta e i browser accettano: valgono solo dopo l'host.
class WebUrlCaratteriTest {

    @Test
    fun `i caratteri che i browser accettano vanno bene dopo l'host`() {
        listOf(
            "https://esempio.it/?a=1|2", "https://esempio.it/?a={b}", "https://esempio.it/a|b", "https://esempio.it/#x|y",
            "https://esempio.it/[a]", "https://esempio.it/?a[0]=1", "https://esempio.it?x={y}", "https://münchen.de/?a=1|2",
            "http://[::1]/?a=|", "https://esempio.it:8080/?a=|", "https://esempio.it/?a=^`",
            "https://utente:segreto@esempio.it/?a=|", "https://esempio.it/a%7Cb|", "HTTPS://esempio.it/{x}",
            "https://esempio.it/#//altro.it/|",
        ).forEach { assertTrue(it, isSafeWebUrl(it)) }
    }

    @Test
    fun `gli stessi caratteri nell'host non vanno bene`() {
        listOf(
            "https://esempio|.it/", "https://{esempio}.it/", "https://esempio.it{/", "https://buono.it|@cattivo.it/",
            "https://[::1/|", "https://esempio.it:80{/", "https://?a=|", "https://#|", "https:///x|",
            "https://esempio^.it/", "https://esempio`.it/", "https://esempio.it]/",
        ).forEach { assertFalse(it, isSafeWebUrl(it)) }
    }

    @Test
    fun `gli altri schemi restano scartati anche con i caratteri nuovi`() {
        listOf(
            "javascript:alert(1)//|", "javascript://esempio.it/%0Aalert({a:1})", "intent://esempio.it/#Intent;S.x={y};end",
            "file:///etc/hosts?|", "content://com.esempio/{x}", "data:text/html,{x}|", "market://details?id=|",
            "about:blank#|", "https:esempio.it|", "//esempio.it/|", "java\nscript://x/|", "ht|tp://esempio.it/",
            "https|://esempio.it/", "ftp://esempio.it/|", "https:esempio.it//x|",
        ).forEach { assertFalse(it, isSafeWebUrl(it)) }
    }

    @Test
    fun `i trucchi con barra rovesciata, spazi e caratteri vietati restano scartati`() {
        listOf(
            "https://buono.it\\@cattivo.it/|", "https:\\\\cattivo.it/|", "https://esempio.it/a b|", "https://esempio.it/<x>|",
            "https://esempio.it/\"|", "https://esempio.it/\\|", "https://esempio.it/%zz|", "https://esempio.it/\n|",
            "https://esempio.it/|%", "https://esem pio.it/|", "https://esempio.it/\t|",
        ).forEach { assertFalse(it, isSafeWebUrl(it)) }
    }

    @Test
    fun `un dominio internazionale non valido resta scartato`() {
        assertFalse(isSafeWebUrl("https://mün chen.de/?a=|"))
        assertFalse(isSafeWebUrl("https://münchen_.de/?a=|"))
    }

    @Test
    fun `safeWebUrl lascia l'indirizzo com'e'`() {
        assertEquals("https://esempio.it/?a={b}", safeWebUrl("esempio.it/?a={b}"))
        assertEquals("http://esempio.it/a|b[1]", safeWebUrl("http://esempio.it/a|b[1]"))
        assertEquals("https://esempio.it/a%7Cb", safeWebUrl("esempio.it/a%7Cb"))
    }

    @Test
    fun `safeWebUrl scarta gli altri schemi e gli host con i caratteri nuovi`() {
        assertNull(safeWebUrl("javascript:alert({a:1})"))
        assertNull(safeWebUrl("esempio|.it/"))
        assertNull(safeWebUrl("{esempio}.it/x"))
    }
}
