package com.fluxbox.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CoreLogicTest {
    @Test fun segmentsCoverWholeFileWithoutOverlap() {
        val total = 10_000_003L
        val segments = Segmenter.plan(total, 8)
        assertEquals(8, segments.size)
        assertEquals(total, segments.sumOf { it.length })
        segments.zipWithNext { a, b -> assertEquals(a.end + 1, b.start) }
    }

    @Test fun smallFilesAndUnknownSizeUseOneSegment() {
        assertEquals(1, Segmenter.plan(1000, 8).size)
        assertEquals(-1L, Segmenter.plan(-1, 8).single().end)
        assertEquals(16, Segmenter.plan(1L shl 30, 99).size)
    }

    @Test fun parsesContentDisposition() {
        assertEquals("a b.pdf", HeaderParser.contentDispositionName("attachment; filename=\"a b.pdf\""))
        assertEquals("x.zip", HeaderParser.contentDispositionName("attachment; filename=x.zip"))
        assertEquals(
            "laporan ü.pdf",
            HeaderParser.contentDispositionName("attachment; filename=\"f.pdf\"; filename*=UTF-8''laporan%20%C3%BC.pdf"),
        )
        assertNull(HeaderParser.contentDispositionName("inline"))
    }

    @Test fun derivesSafeFileName() {
        assertEquals("my file.mp4", HeaderParser.fileName(null, "https://a.com/v/my%20file.mp4?x=1", null))
        assertEquals("unduhan.pdf", HeaderParser.fileName(null, "https://a.com/", "application/pdf"))
        assertEquals("passwd", HeaderParser.sanitize("../../etc/passwd"))
        assertTrue(HeaderParser.sanitize("a".repeat(300) + ".iso").endsWith(".iso"))
    }

    @Test fun renamesWhenFileExists() {
        val taken = setOf("a.txt", "a (1).txt")
        assertEquals("a (2).txt", HeaderParser.uniqueName("a.txt") { it in taken })
    }

    @Test fun parsesContentRange() {
        assertEquals(500L, HeaderParser.contentRangeTotal("bytes 0-0/500"))
        assertNull(HeaderParser.contentRangeTotal("bytes 0-0/*"))
        assertEquals(100L, HeaderParser.contentRangeStart("bytes 100-199/500"))
    }

    @Test fun findsLinksAndCategories() {
        assertEquals("https://x.io/a.zip", Links.firstUrl("lihat https://x.io/a.zip."))
        assertNull(Links.firstUrl("tanpa tautan"))
        assertEquals(Category.ARCHIVE, Category.of("a.ZIP"))
        assertEquals(Category.VIDEO, Category.of("tanpa", "video/mp4"))
    }

    @Test fun stateMachineRejectsInvalidTransitions() {
        val m = DownloadStateMachine
        assertEquals(DownloadStatus.RUNNING, m.next(DownloadStatus.QUEUED, DownloadEvent.START))
        assertEquals(DownloadStatus.QUEUED, m.next(DownloadStatus.FAILED, DownloadEvent.RESUME))
        assertNull(m.next(DownloadStatus.COMPLETED, DownloadEvent.PAUSE))
        assertNull(m.next(DownloadStatus.PAUSED, DownloadEvent.COMPLETE))
    }

    @Test fun backoffDoublesAndCaps() {
        val b = Backoff(1000, 5000, 5)
        assertEquals(listOf(1000L, 2000L, 4000L, 5000L), (1..4).map(b::delayFor))
    }

    @Test fun rateLimiterSpacesRequests() {
        var now = 0L
        val limiter = RateLimiter(1000) { now }
        assertEquals(500L, limiter.reserve(500))
        assertEquals(1000L, limiter.reserve(500))
        now = 1_000_000_000L
        assertEquals(500L, limiter.reserve(500))
        assertEquals(0L, RateLimiter(0).reserve(1_000_000))
    }

    @Test fun formatsSizesAndDurations() {
        assertEquals("512 B", Format.bytes(512, Locale.US))
        assertEquals("1.5 MB", Format.bytes(1_572_864, Locale.US))
        assertEquals("1:01:05", Format.duration(3665))
    }

    @Test fun remoteChangePolicyRetriesTwiceThenFallsBackToSingleStream() {
        val policy = RemoteChangePolicy()
        assertEquals(RemoteChangeAction.RETRY_FROM_ZERO, policy.onRemoteChanged())
        assertTrue(!policy.singleStream)
        assertEquals(RemoteChangeAction.RETRY_FROM_ZERO, policy.onRemoteChanged())
        assertTrue(!policy.singleStream)
        assertEquals(RemoteChangeAction.SINGLE_STREAM, policy.onRemoteChanged())
        assertTrue(policy.singleStream)
        assertEquals(RemoteChangeAction.FAIL, policy.onRemoteChanged())
    }

    @Test fun remoteChangePolicyResetClearsQuotaAndFallback() {
        val policy = RemoteChangePolicy()
        repeat(3) { policy.onRemoteChanged() }
        assertTrue(policy.singleStream)
        policy.reset()
        assertTrue(!policy.singleStream)
        assertEquals(RemoteChangeAction.RETRY_FROM_ZERO, policy.onRemoteChanged())
    }

    @Test fun diskBudgetCountsFinalCopyOnlyOnSameVolume() {
        assertEquals(300L, StorageBudget.neededBytes(total = 200, missing = 100, copyOnSameVolume = true))
        assertEquals(100L, StorageBudget.neededBytes(total = 200, missing = 100, copyOnSameVolume = false))
        assertEquals(0L, StorageBudget.neededBytes(total = -1, missing = -1, copyOnSameVolume = true))
        assertEquals(0L, StorageBudget.neededBytes(total = 0, missing = 0, copyOnSameVolume = true))
    }

    @Test fun destinationTreeOnPrimaryStorageSharesVolume() {
        assertTrue(StorageBudget.sameVolumeAsPart(null))
        assertTrue(StorageBudget.sameVolumeAsPart("content://com.android.externalstorage.documents/tree/primary%3ADownload"))
        assertFalse(StorageBudget.sameVolumeAsPart("content://com.android.externalstorage.documents/tree/1234-5678%3ADownload"))
        assertFalse(StorageBudget.sameVolumeAsPart("content://com.google.android.apps.docs.storage/tree/abc"))
    }
}
