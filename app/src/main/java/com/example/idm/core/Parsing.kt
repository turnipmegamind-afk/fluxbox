package com.example.idm.core

import java.net.URLDecoder
import java.util.Locale

object HeaderParser {
    private val extended = Regex("""filename\*\s*=\s*([\w-]+)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
    private val quoted = Regex("""filename\s*=\s*"((?:\\.|[^"\\])*)"""", RegexOption.IGNORE_CASE)
    private val token = Regex("""filename\s*=\s*([^;"\s]+)""", RegexOption.IGNORE_CASE)

    private val mimeExtensions = mapOf(
        "video/mp4" to "mp4", "video/webm" to "webm", "video/x-matroska" to "mkv",
        "audio/mpeg" to "mp3", "audio/mp4" to "m4a", "audio/ogg" to "ogg",
        "application/pdf" to "pdf", "application/zip" to "zip", "application/gzip" to "gz",
        "application/vnd.android.package-archive" to "apk", "image/jpeg" to "jpg",
        "image/png" to "png", "text/plain" to "txt", "text/html" to "html",
    )

    fun contentDispositionName(value: String?): String? {
        if (value == null) return null
        extended.find(value)?.let { m ->
            val raw = m.groupValues[2].trim().replace("+", "%2B")
            runCatching { URLDecoder.decode(raw, m.groupValues[1]) }.getOrNull()?.let { return it }
        }
        quoted.find(value)?.let { return it.groupValues[1].replace(Regex("""\\(.)"""), "$1") }
        return token.find(value)?.groupValues?.get(1)
    }

    /** Total ukuran dari "bytes 0-0/1234", atau null bila tidak diketahui. */
    fun contentRangeTotal(value: String?): Long? = value?.substringAfter('/', "")?.trim()?.toLongOrNull()

    fun contentRangeStart(value: String?): Long? =
        value?.removePrefix("bytes")?.trim()?.substringBefore('-')?.toLongOrNull()

    fun fileName(disposition: String?, url: String, mime: String?): String {
        val fromUrl = url.substringBefore('#').substringBefore('?')
            .substringAfter("://").substringAfter('/', "").substringAfterLast('/')
            .let { runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrDefault(it) }
        var name = sanitize(contentDispositionName(disposition)?.takeIf { it.isNotBlank() } ?: fromUrl)
        if ('.' !in name) {
            mimeExtensions[mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)]?.let { name = "$name.$it" }
        }
        return name
    }

    fun sanitize(name: String): String {
        val clean = name.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("""[\u0000-\u001f:*?"<>|]"""), "_")
            .trim().trim('.')
        if (clean.isEmpty()) return "unduhan"
        if (clean.length <= 120) return clean
        val ext = clean.substringAfterLast('.', "").take(10)
        return if (ext.isEmpty()) clean.take(120) else clean.take(119 - ext.length) + "." + ext
    }

    fun uniqueName(name: String, exists: (String) -> Boolean): String {
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 1
        while (exists("$stem ($n)$ext")) n++
        return "$stem ($n)$ext"
    }
}

object Links {
    private val url = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    fun firstUrl(text: String?): String? = text?.let { url.find(it)?.value?.trimEnd('.', ',', ')', ']') }
}

object Format {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB")

    fun bytes(value: Long, locale: Locale = Locale.getDefault()): String {
        var size = value.coerceAtLeast(0).toDouble()
        var unit = 0
        while (size >= 1024 && unit < units.lastIndex) {
            size /= 1024
            unit++
        }
        return if (unit == 0) "${size.toLong()} B" else String.format(locale, "%.1f %s", size, units[unit])
    }

    fun duration(seconds: Long): String {
        val h = seconds / 3600
        val m = seconds % 3600 / 60
        val s = seconds % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}
