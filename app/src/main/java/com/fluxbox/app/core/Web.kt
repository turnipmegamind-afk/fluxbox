package com.fluxbox.app.core

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder

enum class SearchEngine(val label: String, private val template: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    BING("Bing", "https://www.bing.com/search?q=");

    fun query(text: String): String = template + URLEncoder.encode(text, "UTF-8")
}

object Address {
    private val host = Regex("""^(localhost|(\d{1,3}\.){3}\d{1,3}|[^\s/?#.:]+(\.[^\s/?#.:]+)*\.\p{L}{2,})(:\d{1,5})?([/?#].*)?$""")

    /** Teks dari bar alamat menjadi URL: alamat dibuka langsung, selain itu dicari. */
    fun resolve(input: String, engine: SearchEngine): String {
        val text = input.trim()
        return when {
            text.isEmpty() -> ""
            text.startsWith("http://", true) || text.startsWith("https://", true) -> text
            host.matches(text) -> "https://$text"
            else -> engine.query(text)
        }
    }
}

/** Daftar pendek jaringan iklan dan pelacak. Bukan pengganti filter list lengkap. */
object AdBlock {
    private val blocked = setOf(
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
        "adservice.google.com", "googletagservices.com", "amazon-adsystem.com", "adnxs.com", "adsrvr.org",
        "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "popads.net", "popcash.net",
        "propellerads.com", "adsterra.com", "exoclick.com", "juicyads.com", "mgid.com", "revcontent.com",
        "pubmatic.com", "rubiconproject.com", "openx.net", "smartadserver.com", "scorecardresearch.com",
        "hotjar.com", "onclickads.net", "adcash.com", "clickadu.com", "hilltopads.net",
    )

    fun isBlocked(hostName: String?): Boolean {
        var name = hostName?.lowercase() ?: return false
        while (true) {
            if (name in blocked) return true
            if ('.' !in name) return false
            name = name.substringAfter('.')
        }
    }
}

object MediaDetector {
    private val extensions = setOf("mp4", "mkv", "webm", "mp3", "m4a", "pdf", "zip", "apk")
    private val excludedHosts = listOf("youtube.com", "youtu.be", "googlevideo.com")

    fun isDownloadable(raw: String): Boolean {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false
        val host = uri.host?.lowercase() ?: return false
        if (excludedHosts.any { host == it || host.endsWith(".$it") }) return false
        val path = uri.path?.lowercase() ?: return false
        return path.substringAfterLast('.', "") in extensions
    }
}

class MediaCollector {
    private val items = LinkedHashSet<String>()
    private val lock = Any()

    fun offer(raw: String): Boolean = synchronized(lock) {
        MediaDetector.isDownloadable(raw) && items.add(raw)
    }

    fun clear() = synchronized(lock) { items.clear() }

    fun count(): Int = synchronized(lock) { items.size }

    fun snapshot(): List<String> = synchronized(lock) { items.toList() }
}

data class TabData(val url: String, val title: String)

object TabState {
    fun encode(tabs: List<TabData>): String =
        tabs.joinToString(separator = ",", prefix = "[", postfix = "]") { tab ->
            "{\"url\":${quote(tab.url)},\"title\":${quote(tab.title)}}"
        }

    fun decode(raw: String?): List<TabData> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        return runCatching { Parser(text).read() }.getOrDefault(emptyList())
    }

    private fun quote(value: String): String = buildString {
        append('"')
        for (c in value) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
        append('"')
    }

    private class Parser(private val src: String) {
        private var pos = 0

        fun read(): List<TabData> {
            skip()
            expect('[')
            val result = mutableListOf<TabData>()
            skip()
            if (peek() == ']') {
                pos++
                return finish(result)
            }
            while (true) {
                skip()
                result += when (peek()) {
                    '"' -> TabData(string(), "")
                    '{' -> obj()
                    else -> throw IllegalArgumentException()
                }
                skip()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return finish(result)
                    }
                    else -> throw IllegalArgumentException()
                }
            }
        }

        private fun finish(result: List<TabData>): List<TabData> {
            skip()
            if (pos != src.length) throw IllegalArgumentException()
            return result
        }

        private fun obj(): TabData {
            expect('{')
            var url = ""
            var title = ""
            skip()
            if (peek() == '}') {
                pos++
                return TabData(url, title)
            }
            while (true) {
                skip()
                val key = string()
                skip()
                expect(':')
                skip()
                val value = string()
                when (key) {
                    "url" -> url = value
                    "title" -> title = value
                }
                skip()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return TabData(url, title)
                    }
                    else -> throw IllegalArgumentException()
                }
            }
        }

        private fun string(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (pos >= src.length) throw IllegalArgumentException()
                when (val c = src[pos++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException()
                        when (val e = src[pos++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException()
                                out.append(src.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException()
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun expect(c: Char) {
            if (peek() != c) throw IllegalArgumentException()
            pos++
        }

        private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'

        private fun skip() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}

object IntentUrl {
    private const val KEY = "S.browser_fallback_url="

    fun fallbackUrl(raw: String?): String? {
        val fragment = raw?.substringAfter('#', "") ?: return null
        if (!fragment.startsWith("Intent;")) return null
        val encoded = fragment.split(';').firstOrNull { it.startsWith(KEY) }?.removePrefix(KEY) ?: return null
        val url = runCatching { URLDecoder.decode(encoded.replace("+", "%2B"), "UTF-8") }.getOrNull() ?: return null
        return url.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) }
    }
}

fun desktopUserAgent(mobile: String): String =
    mobile.replace(Regex("""\(Linux; Android[^)]*\)"""), "(X11; Linux x86_64)").replace(" Mobile ", " ")
