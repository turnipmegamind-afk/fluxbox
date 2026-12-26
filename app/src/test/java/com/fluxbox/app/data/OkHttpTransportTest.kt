package com.fluxbox.app.data

import com.fluxbox.app.core.Backoff
import com.fluxbox.app.core.DownloadEngine
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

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
}
