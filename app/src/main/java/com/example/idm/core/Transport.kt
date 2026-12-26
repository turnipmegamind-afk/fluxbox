package com.example.idm.core

import java.io.Closeable
import java.io.IOException
import java.io.InputStream

interface HttpTransport {
    fun newCall(url: String, headers: Map<String, String>): HttpCall
}

interface HttpCall {
    /** Memblokir sampai header diterima. */
    fun execute(): HttpResponse

    /** Harus aman dipanggil dari thread lain. */
    fun cancel()
}

class HttpResponse(
    val code: Int,
    val finalUrl: String,
    val body: InputStream,
    private val headerLookup: (String) -> String?,
    private val onClose: () -> Unit = {},
) : Closeable {
    fun header(name: String): String? = headerLookup(name)
    override fun close() = onClose()
}

class HttpStatusException(val code: Int) : IOException("HTTP $code") {
    val isRetryable: Boolean get() = code == 408 || code == 429 || code >= 500
}

/** File di server berubah sehingga data lama tidak boleh disambung. */
class RemoteChangedException : IOException("File di server berubah")

class StorageException(cause: IOException) : IOException(cause.message, cause) {
    val isDiskFull: Boolean
        get() = cause?.message.orEmpty().let { "ENOSPC" in it || "No space" in it }
}
