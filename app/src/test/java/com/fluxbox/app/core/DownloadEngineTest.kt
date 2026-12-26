package com.fluxbox.app.core

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private class FakeServer(
    var data: ByteArray,
    var etag: String = "\"v1\"",
    val ranges: Boolean = true,
) : HttpTransport {
    val requests = CopyOnWriteArrayList<Map<String, String>>()
    val failuresLeft = AtomicInteger(0)
    var cutAfter = -1
    var status: Int? = null
    var finalUrl: String? = null

    override fun newCall(url: String, headers: Map<String, String>) = object : HttpCall {
        override fun cancel() = Unit
        override fun execute(): HttpResponse {
            requests += headers
            status?.let { return respond(it, ByteArray(0), emptyMap()) }
            val range = headers["Range"]
            val ifRange = headers["If-Range"]
            if (!ranges || range == null || (ifRange != null && ifRange != etag)) {
                return respond(200, data, mapOf("Content-Length" to "${data.size}", "ETag" to etag))
            }
            val (from, to) = range.removePrefix("bytes=").split("-").map { it.toInt() }
            var body = data.copyOfRange(from, to + 1)
            if (to > 0 && cutAfter >= 0 && failuresLeft.getAndDecrement() > 0) {
                body = body.copyOf(minOf(cutAfter, body.size))
            }
            return respond(206, body, mapOf("Content-Range" to "bytes $from-$to/${data.size}", "ETag" to etag))
        }

        private fun respond(code: Int, body: ByteArray, h: Map<String, String>) =
            HttpResponse(code, finalUrl ?: url, object : FilterInputStream(ByteArrayInputStream(body)) {}, h::get)
    }
}

class DownloadEngineTest {
    @get:Rule val tmp = TemporaryFolder()

    private val data = ByteArray(3 * 1024 * 1024) { (it * 31 + it / 7).toByte() }
    private fun engine(server: FakeServer) = DownloadEngine(server, Backoff(1, 2, 3), 20)

    private suspend fun run(engine: DownloadEngine, file: File, connections: Int = 4) {
        val info = engine.probe("http://x/f", emptyMap())
        engine.download(info, emptyMap(), file, engine.plan(null, info, connections, file))
    }

    @Test fun downloadsInParallelSegments() = runBlocking {
        val server = FakeServer(data)
        val file = File(tmp.root, "a.part")
        run(engine(server), file)
        assertArrayEquals(data, file.readBytes())
        assertEquals(5, server.requests.size) // 1 pemeriksaan + 4 segmen
    }

    @Test fun fallsBackToSingleStream() = runBlocking {
        val server = FakeServer(data, ranges = false)
        val file = File(tmp.root, "b.part")
        run(engine(server), file, 8)
        assertArrayEquals(data, file.readBytes())
        assertEquals(2, server.requests.size)
    }

    @Test fun retriesFromLastByteAfterDrop() = runBlocking {
        val server = FakeServer(data).apply { cutAfter = 1000; failuresLeft.set(2) }
        val file = File(tmp.root, "c.part")
        run(engine(server), file)
        assertArrayEquals(data, file.readBytes())
        assertTrue(server.requests.size > 5)
    }

    @Test fun resumesAfterCancel() = runBlocking {
        val server = FakeServer(data)
        val engine = engine(server)
        val file = File(tmp.root, "d.part")
        val info = engine.probe("http://x/f", emptyMap())
        var saved = engine.plan(null, info, 4, file)
        val job = launch {
            engine.download(info, emptyMap(), file, saved, listOf(RateLimiter(2_000_000))) { saved = it }
        }
        delay(400)
        job.cancelAndJoin()
        val done = saved.sumOf { it.downloaded }
        assertTrue("sebagian terunduh: $done", done > 0 && done < data.size)

        val previous = ResumeState(info.total, info.etag, info.lastModified, saved)
        val resumed = engine.plan(previous, info, 4, file)
        assertEquals(done, resumed.sumOf { it.downloaded })
        engine.download(info, emptyMap(), file, resumed)
        assertArrayEquals(data, file.readBytes())
    }

    @Test fun restartsWhenEtagChanges() = runBlocking {
        val server = FakeServer(data)
        val engine = engine(server)
        val file = File(tmp.root, "e.part").apply { writeBytes(ByteArray(data.size)) }
        val info = engine.probe("http://x/f", emptyMap())
        val stale = ResumeState(info.total, "\"lama\"", null, listOf(Segment(0, 0, data.size - 1L, 500)))
        assertEquals(0L, engine.plan(stale, info, 4, file).sumOf { it.downloaded })
    }

    @Test fun detectsFileChangedMidDownload() {
        val server = FakeServer(data)
        val engine = engine(server)
        val file = File(tmp.root, "f.part")
        assertThrows(RemoteChangedException::class.java) {
            runBlocking {
                val info = engine.probe("http://x/f", emptyMap())
                server.etag = "\"v2\""
                engine.download(info, emptyMap(), file, engine.plan(null, info, 4, file))
            }
        }
    }

    @Test fun clientErrorsAreNotRetried() {
        val server = FakeServer(data).apply { status = 404 }
        assertThrows(HttpStatusException::class.java) {
            runBlocking { engine(server).probe("http://x/f", emptyMap()) }
        }
        assertEquals(1, server.requests.size)
    }

    @Test fun serverErrorsAreRetriedThenFail() {
        val server = FakeServer(data).apply { status = 503 }
        assertThrows(IOException::class.java) {
            runBlocking { engine(server).probe("http://x/f", emptyMap()) }
        }
        assertEquals(4, server.requests.size)
    }

    @Test fun computesSha256() {
        val file = tmp.newFile().apply { writeText("abc") }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", DownloadEngine.sha256(file))
    }

    @Test fun stripsCredentialsOnHttpsToHttpDowngradeOfSameHost() = runBlocking {
        val server = FakeServer(data).apply { finalUrl = "http://x/f" }
        val engine = engine(server)
        val headers = mapOf(
            "Cookie" to "sid=rahasia",
            "Authorization" to "Bearer token",
            "Referer" to "https://x/page",
        )
        val info = engine.probe("https://x/f", headers)
        assertEquals("http://x/f", info.finalUrl)
        val file = File(tmp.root, "downgrade.part")
        engine.download(info, headers, file, engine.plan(null, info, 4, file))
        assertArrayEquals(data, file.readBytes())
        server.requests.drop(1).forEach {
            assertNull(it["Cookie"])
            assertNull(it["Authorization"])
        }
        assertEquals("https://x/page", server.requests.last()["Referer"])
    }
}
