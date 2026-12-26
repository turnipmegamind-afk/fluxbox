package com.fluxbox.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTest {
    private fun resolve(text: String) = Address.resolve(text, SearchEngine.DUCKDUCKGO)

    @Test fun opensAddressesDirectly() {
        assertEquals("https://github.com", resolve(" github.com "))
        assertEquals("http://a.io/x", resolve("http://a.io/x"))
        assertEquals("https://192.168.1.1:8080/a", resolve("192.168.1.1:8080/a"))
        assertEquals("https://localhost:3000", resolve("localhost:3000"))
    }

    @Test fun searchesEverythingElse() {
        assertEquals("https://duckduckgo.com/?q=cuaca+hari+ini", resolve("cuaca hari ini"))
        assertEquals("https://duckduckgo.com/?q=kotlin", resolve("kotlin"))
        assertEquals("https://duckduckgo.com/?q=versi+2.5", resolve("versi 2.5"))
        assertEquals("https://duckduckgo.com/?q=javascript%3Aalert%281%29", resolve("javascript:alert(1)"))
    }

    @Test fun blocksSubdomainsButNotLookalikes() {
        assertTrue(AdBlock.isBlocked("stats.g.doubleclick.net"))
        assertFalse(AdBlock.isBlocked("notdoubleclick.net"))
        assertFalse(AdBlock.isBlocked("google.com"))
        assertFalse(AdBlock.isBlocked(null))
    }

    @Test fun buildsDesktopUserAgent() {
        val mobile = "Mozilla/5.0 (Linux; Android 14; Pixel; wv) AppleWebKit/537.36 Chrome/130 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/130 Safari/537.36",
            desktopUserAgent(mobile),
        )
    }
}
