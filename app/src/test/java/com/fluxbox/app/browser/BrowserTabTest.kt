package com.fluxbox.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserTabTest {
    @Test fun downloadOnlyPopupUsesOpenerPageAsReferer() {
        val popup = Tab(1, "about:blank")
        popup.openerUrl = "https://site.example/page"
        assertEquals("https://site.example/page", popup.refererForDownload())
        assertTrue(popup.closeAfterDownload())
    }

    @Test fun popupThatShowedAPageStaysOpen() {
        val popup = Tab(2, "https://site.example/opened")
        popup.openerUrl = "https://site.example/page"
        popup.shownPage = true
        assertEquals("https://site.example/opened", popup.refererForDownload())
        assertFalse(popup.closeAfterDownload())
    }

    @Test fun normalTabUsesItsOwnUrlAndStaysOpen() {
        val tab = Tab(3, "https://site.example/file.zip")
        assertNull(tab.openerUrl)
        assertEquals("https://site.example/file.zip", tab.refererForDownload())
        assertFalse(tab.closeAfterDownload())
    }

    @Test fun popupCloseSelectsOpenerTabByIdNotByPosition() {
        assertEquals(0, TabSelection.openerIndex(listOf(10L, 20L), 10L))
        assertEquals(2, TabSelection.openerIndex(listOf(10L, 20L, 30L), 30L))
        assertNull(TabSelection.openerIndex(listOf(10L, 20L), 99L))
        assertNull(TabSelection.openerIndex(listOf(10L, 20L), null))
    }
}
