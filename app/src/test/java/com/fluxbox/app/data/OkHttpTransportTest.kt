package com.fluxbox.app.data

import com.fluxbox.app.core.Backoff
import com.fluxbox.app.core.DownloadEngine
import com.fluxbox.app.core.ResumeState
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.URI
import java.util.concurrent.TimeUnit

class OkHttpTransportTest {
    @get:Rule val tmp = TemporaryFolder()
    private val data = ByteArray(2 * 1024 * 1024) { (it % 251).toByte() }

    private val ranged = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.path == "/go") return MockResponse().setResponseCode(302).setHeader("Location", "/file")
            val (from, to) = request.getHeader("Range")!!.removePrefix("bytes=").split("-").map { it.toInt() }
            return MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $from-$to/${data.size}")
                .setHeader("ETag", "\"abc\"")
                .setHeader("Content-Disposition", "attachment; filename=\"data.bin\"")
                .setBody(Buffer().write(data, from, to - from + 1))
        }
    }

    @Test fun followsRedirectAndDownloadsSegments() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = ranged
            server.start()
            val engine = DownloadEngine(OkHttpTransport(), Backoff(1, 2, 2))
            val headers = mapOf("Referer" to "https://ref.example/")
            val info = engine.probe(server.url("/go").toString(), headers)
            val file = File(tmp.root, "x.part")
            engine.download(info, headers, file, engine.plan(null, info, 4, file))

            assertArrayEquals(data, file.readBytes())
            val first = server.takeRequest()
            assertEquals("identity", first.getHeader("Accept-Encoding"))
            assertEquals("https://ref.example/", first.getHeader("Referer"))
        }
    }

    private fun crossHost(server: MockWebServer) = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.path == "/go") {
                return MockResponse().setResponseCode(302)
                    .setHeader("Location", "http://127.0.0.1:${server.port}/file")
            }
            val range = request.getHeader("Range") ?: return MockResponse().setResponseCode(200)
                .setHeader("Content-Length", "${data.size}")
            val (from, to) = range.removePrefix("bytes=").split("-").map { it.toInt() }
            return MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $from-$to/${data.size}")
                .setHeader("ETag", "\"abc\"")
                .setBody(Buffer().write(data, from, to - from + 1))
        }
    }

    @Test fun crossHostRedirectDoesNotSendCredentialsToNewHost() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.dispatcher = crossHost(server)
            val engine = DownloadEngine(OkHttpTransport(), Backoff(1, 2, 3))
            val headers = mapOf(
                "Cookie" to "sid=rahasia",
                "Authorization" to "Bearer token",
                "Referer" to "https://ref.example/",
            )
            val info = engine.probe(server.url("/go").toString(), headers)
            assertEquals("127.0.0.1", URI(info.finalUrl).host)
            val file = File(tmp.root, "cross.part")
            engine.download(info, headers, file, engine.plan(null, info, 4, file))
            assertArrayEquals(data, file.readBytes())

            val requests = List(server.requestCount) { server.takeRequest(1, TimeUnit.SECONDS)!! }
            assertEquals("sid=rahasia", requests.first().getHeader("Cookie"))
            requests.drop(1).forEach {
                assertNull(it.getHeader("Cookie"))
                assertNull(it.getHeader("Authorization"))
            }
            assertEquals("https://ref.example/", requests.last().getHeader("Referer"))
        }
    }

    @Test fun resumeAfterCrossHostRedirectDoesNotSendCredentials() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.dispatcher = crossHost(server)
            val engine = DownloadEngine(OkHttpTransport(), Backoff(1, 2, 3))
            val headers = mapOf("Cookie" to "sid=rahasia", "Authorization" to "Bearer token")
            val info = engine.probe(server.url("/go").toString(), headers)
            val probeCount = server.requestCount
            repeat(probeCount) { server.takeRequest(1, TimeUnit.SECONDS)!! }

            val file = File(tmp.root, "resume.part")
            val segments = engine.plan(null, info, 4, file)
            file.writeBytes(ByteArray(data.size))
            val previous = ResumeState(info.total, info.etag, info.lastModified, segments)
            val resumed = engine.plan(previous, info, 4, file)
            assertTrue(resumed.isNotEmpty())

            engine.download(info, headers, file, resumed)
            assertArrayEquals(data, file.readBytes())
            val requests = List(server.requestCount - probeCount) { server.takeRequest(1, TimeUnit.SECONDS)!! }
            assertTrue(requests.isNotEmpty())
            requests.forEach {
                assertNull(it.getHeader("Cookie"))
                assertNull(it.getHeader("Authorization"))
            }
        }
    }
}
