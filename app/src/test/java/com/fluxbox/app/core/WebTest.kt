package com.fluxbox.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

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

    @Test fun extractsHttpFallbackFromIntentUrl() {
        val intent = "intent://example.com/path#Intent;scheme=https;package=com.example;" +
            "S.browser_fallback_url=https%3A%2F%2Ffallback.example%2Ffile%3Fa%3D1%26b%3D2;end"
        assertEquals("https://fallback.example/file?a=1&b=2", IntentUrl.fallbackUrl(intent))
        assertEquals(
            "https://plain.example/x",
            IntentUrl.fallbackUrl("intent://x#Intent;scheme=https;S.browser_fallback_url=https://plain.example/x;end"),
        )
        assertEquals(
            "https://plus.example/?q=a+b",
            IntentUrl.fallbackUrl("intent://x#Intent;S.browser_fallback_url=https%3A%2F%2Fplus.example%2F%3Fq%3Da%2Bb;end"),
        )
    }

    @Test fun rejectsMissingOrUnsafeIntentFallback() {
        assertEquals(null, IntentUrl.fallbackUrl(null))
        assertEquals(null, IntentUrl.fallbackUrl("intent://example.com#Intent;scheme=https;end"))
        assertEquals(null, IntentUrl.fallbackUrl("https://example.com"))
        assertEquals(
            null,
            IntentUrl.fallbackUrl("intent://x#Intent;S.browser_fallback_url=javascript%3Aalert(1);end"),
        )
    }

    @Test fun detectsDirectDownloadableFilesOnly() {
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/video.MP4?token=1"))
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/movie.mkv"))
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/clip.webm#t=10"))
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/song.mp3"))
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/voice.m4a"))
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/book.pdf"))
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/archive.zip"))
        assertTrue(MediaDetector.isDownloadable("https://cdn.example/app.apk"))
        assertFalse(MediaDetector.isDownloadable("https://cdn.example/live.m3u8"))
        assertFalse(MediaDetector.isDownloadable("https://cdn.example/manifest.mpd"))
        assertFalse(MediaDetector.isDownloadable("https://cdn.example/page.html"))
        assertFalse(MediaDetector.isDownloadable("https://www.youtube.com/file.mp4"))
        assertFalse(MediaDetector.isDownloadable("https://rr1---sn.googlevideo.com/file.mp4"))
        assertFalse(MediaDetector.isDownloadable("file:///sdcard/a.mp4"))
    }

    @Test fun mediaCollectorIsThreadSafeAndDeduplicated() {
        val collector = MediaCollector()
        val pool = Executors.newFixedThreadPool(4)
        val jobs = (1..100).flatMap { i ->
            listOf("https://cdn.example/v$i.mp4", "https://cdn.example/v$i.mp4").map { url ->
                pool.submit { collector.offer(url) }
            }
        }
        jobs.forEach { it.get() }
        pool.shutdown()
        assertEquals(100, collector.count())
        assertEquals(100, collector.snapshot().distinct().size)
        collector.clear()
        assertEquals(0, collector.count())
    }

    @Test fun savesTabTitlesWithUrlsAndReadsLegacyList() {
        val tabs = listOf(
            TabData("https://a.example/x?q=1", "Judul \"A\" / \\ baris\nbaru"),
            TabData("https://b.example", "Emoji 😀"),
        )
        assertEquals(tabs, TabState.decode(TabState.encode(tabs)))
        assertEquals(
            listOf(TabData("https://a.example", ""), TabData("https://b.example/x", "")),
            TabState.decode("[\"https://a.example\",\"https:\\/\\/b.example\\/x\"]"),
        )
        assertEquals(emptyList<TabData>(), TabState.decode(null))
        assertEquals(emptyList<TabData>(), TabState.decode("bukan json"))
    }

    @Test fun buildsDesktopUserAgent() {
        val mobile = "Mozilla/5.0 (Linux; Android 14; Pixel; wv) AppleWebKit/537.36 Chrome/130 Mobile Safari/537.36"
        assertEquals(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 Chrome/130 Safari/537.36",
            desktopUserAgent(mobile),
        )
    }
}
