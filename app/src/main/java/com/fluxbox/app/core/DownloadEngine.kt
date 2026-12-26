package com.fluxbox.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLongArray

data class RemoteInfo(
    val finalUrl: String,
    val total: Long,
    val acceptsRanges: Boolean,
    val etag: String?,
    val lastModified: String?,
    val disposition: String?,
    val mime: String?,
    /** Host berbeda atau skema turun dari https ke http, jadi kredensial tidak boleh ikut. */
    val stripCredentials: Boolean = false,
) {
    /** Validator untuk If-Range. ETag lemah tidak boleh dipakai. */
    val validator: String? get() = etag?.takeUnless { it.startsWith("W/") } ?: lastModified
}

data class ResumeState(
    val total: Long,
    val etag: String?,
    val lastModified: String?,
    val segments: List<Segment>,
)

class DownloadEngine(
    private val transport: HttpTransport,
    private val backoff: Backoff = Backoff(),
    private val checkpointMillis: Long = 500,
) {
    /** Memeriksa server dengan GET satu byte, karena banyak server salah menjawab HEAD. */
    suspend fun probe(url: String, headers: Map<String, String>): RemoteInfo = retrying({ false }) {
        request(url, headers + ("Range" to "bytes=0-0")) { response ->
            val total = when (response.code) {
                206 -> HeaderParser.contentRangeTotal(response.header("Content-Range")) ?: -1
                200 -> response.header("Content-Length")?.toLongOrNull() ?: -1
                // File kosong: rentang 0-0 tidak bisa dipenuhi.
                416 -> HeaderParser.contentRangeTotal(response.header("Content-Range"))
                    ?.takeIf { it == 0L } ?: throw HttpStatusException(416)
                else -> throw HttpStatusException(response.code)
            }
            RemoteInfo(
                finalUrl = response.finalUrl,
                total = total,
                acceptsRanges = response.code == 206 && total > 0,
                etag = response.header("ETag"),
                lastModified = response.header("Last-Modified"),
                disposition = response.header("Content-Disposition"),
                mime = response.header("Content-Type")?.substringBefore(';')?.trim(),
                stripCredentials = shouldStripCredentials(url, response.finalUrl),
            )
        }
    }

    /** Memakai segmen lama hanya bila server dan file sementara masih cocok. */
    fun plan(previous: ResumeState?, info: RemoteInfo, connections: Int, file: File): List<Segment> {
        if (previous != null && canResume(previous, info, file)) return previous.segments
        file.delete()
        return if (info.acceptsRanges) Segmenter.plan(info.total, connections)
        else listOf(Segment(0, 0, if (info.total > 0) info.total - 1 else -1))
    }

    private fun canResume(previous: ResumeState, info: RemoteInfo, file: File): Boolean {
        if (!info.acceptsRanges || previous.segments.isEmpty() || previous.total != info.total) return false
        if (previous.etag != info.etag) return false
        if (previous.etag == null && previous.lastModified != info.lastModified) return false
        val written = previous.segments.maxOf { if (it.downloaded > 0) it.start + it.downloaded else 0 }
        return file.exists() && file.length() >= written
    }

    suspend fun download(
        info: RemoteInfo,
        headers: Map<String, String>,
        file: File,
        segments: List<Segment>,
        limiters: List<RateLimiter> = emptyList(),
        onCheckpoint: suspend (List<Segment>) -> Unit = {},
    ) {
        val segmentHeaders = if (info.stripCredentials) {
            headers.filterKeys { it.lowercase() !in CREDENTIAL_HEADERS }
        } else headers
        val progress = AtomicLongArray(segments.size)
        segments.forEachIndexed { i, s -> progress.set(i, if (info.acceptsRanges) s.downloaded else 0) }
        fun snapshot() = segments.mapIndexed { i, s -> s.copy(downloaded = progress.get(i)) }

        storage {
            file.parentFile?.mkdirs()
            RandomAccessFile(file, "rw").use { if (info.acceptsRanges) it.setLength(info.total) else it.setLength(0) }
        }

        // Disinkronkan sebelum offset disimpan, agar database tidak mendahului isi file.
        suspend fun checkpoint() {
            val current = snapshot()
            withContext(Dispatchers.IO) { storage { RandomAccessFile(file, "rw").use { it.fd.sync() } } }
            onCheckpoint(current)
        }

        try {
            coroutineScope {
                val ticker = launch {
                    while (true) {
                        delay(checkpointMillis)
                        checkpoint()
                    }
                }
                segments.indices.map { i ->
                    async { fetchSegment(info, segmentHeaders, file, segments[i], i, progress, limiters) }
                }.awaitAll()
                ticker.cancel()
            }
        } finally {
            withContext(NonCancellable) { runCatching { checkpoint() } }
        }

        if (info.total >= 0 && file.length() != info.total) {
            throw IOException("Ukuran akhir tidak cocok: ${file.length()} dari ${info.total}")
        }
    }

    private suspend fun fetchSegment(
        info: RemoteInfo,
        headers: Map<String, String>,
        file: File,
        segment: Segment,
        i: Int,
        progress: AtomicLongArray,
        limiters: List<RateLimiter>,
    ) {
        if (segment.length >= 0 && progress.get(i) >= segment.length) return
        var last = progress.get(i)
        retrying({ (progress.get(i) > last).also { last = progress.get(i) } }) {
            // Tanpa Range, percobaan ulang harus mulai dari nol.
            if (!info.acceptsRanges) progress.set(i, 0)
            val position = segment.start + progress.get(i)
            val requestHeaders = if (info.acceptsRanges) {
                buildMap {
                    putAll(headers)
                    put("Range", "bytes=$position-${segment.end}")
                    info.validator?.let { put("If-Range", it) }
                }
            } else headers

            request(info.finalUrl, requestHeaders) { response ->
                if (info.acceptsRanges) {
                    if (response.code == 200) throw RemoteChangedException()
                    if (response.code != 206) throw HttpStatusException(response.code)
                    if (HeaderParser.contentRangeStart(response.header("Content-Range")) != position) {
                        throw IOException("Content-Range tidak sesuai permintaan")
                    }
                } else if (response.code != 200) {
                    throw HttpStatusException(response.code)
                }
                copy(response, file, segment, i, progress, limiters)
            }
        }
    }

    private suspend fun copy(
        response: HttpResponse,
        file: File,
        segment: Segment,
        i: Int,
        progress: AtomicLongArray,
        limiters: List<RateLimiter>,
    ) = coroutineScope {
        val output = storage { RandomAccessFile(file, "rw") }
        output.use {
            storage { output.seek(segment.start + progress.get(i)) }
            val buffer = ByteArray(BUFFER)
            while (true) {
                ensureActive()
                val left = if (segment.length < 0) Long.MAX_VALUE else segment.length - progress.get(i)
                if (left <= 0) break
                val limit = limiters.map { it.bytesPerSecond }.filter { it > 0 }.minOrNull()
                val chunk = if (limit == null) BUFFER else (limit / 10).coerceIn(1024, BUFFER.toLong()).toInt()
                val read = response.body.read(buffer, 0, minOf(chunk.toLong(), left).toInt())
                if (read < 0) {
                    if (segment.length >= 0) throw IOException("Koneksi terputus sebelum selesai")
                    break
                }
                limiters.forEach { it.acquire(read) }
                storage { output.write(buffer, 0, read) }
                progress.addAndGet(i, read.toLong())
            }
        }
    }

    /** Membatalkan panggilan jaringan yang sedang memblokir bila coroutine dibatalkan. */
    private suspend fun <T> request(
        url: String,
        headers: Map<String, String>,
        block: suspend (HttpResponse) -> T,
    ): T = coroutineScope {
        val call = transport.newCall(url, headers)
        var finished = false
        val watcher = launch(Dispatchers.Default) {
            try {
                awaitCancellation()
            } finally {
                if (!finished) call.cancel()
            }
        }
        try {
            withContext(Dispatchers.IO) { call.execute().use { block(it) } }
                .also { finished = true }
        } finally {
            watcher.cancel()
        }
    }

    private suspend fun <T> retrying(madeProgress: () -> Boolean, block: suspend () -> T): T = coroutineScope {
        var attempt = 0
        while (true) {
            try {
                return@coroutineScope block()
            } catch (e: IOException) {
                ensureActive()
                val fatal = e is StorageException || e is RemoteChangedException ||
                    (e is HttpStatusException && !e.isRetryable)
                if (fatal) throw e
                if (madeProgress()) attempt = 0
                if (++attempt > backoff.maxRetries) throw e
                delay(backoff.delayFor(attempt))
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("tidak tercapai")
    }

    private inline fun <T> storage(block: () -> T): T = try {
        block()
    } catch (e: IOException) {
        throw StorageException(e)
    }

    companion object {
        private const val BUFFER = 64 * 1024
        private val CREDENTIAL_HEADERS = setOf("cookie", "authorization")

        private fun shouldStripCredentials(origin: String, finalUrl: String): Boolean =
            runCatching {
                val a = URI(origin)
                val b = URI(finalUrl)
                val sameHost = a.host != null && a.host.equals(b.host, ignoreCase = true)
                val downgraded = a.scheme.equals("https", ignoreCase = true) &&
                    !b.scheme.equals("https", ignoreCase = true)
                !sameHost || downgraded
            }.getOrDefault(true)

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
