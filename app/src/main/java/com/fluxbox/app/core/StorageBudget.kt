package com.fluxbox.app.core

/** Perkiraan ruang yang dibutuhkan sebelum unduhan dimulai. */
object StorageBudget {
    /** [missing] byte untuk mengunduh, ditambah salinan akhir bila tujuan satu volume dengan file sementara. */
    fun neededBytes(total: Long, missing: Long, copyOnSameVolume: Boolean): Long {
        if (total <= 0) return 0
        val remaining = missing.coerceAtLeast(0)
        return if (copyOnSameVolume) remaining + total else remaining
    }

    /** Folder tujuan di volume utama (sama dengan folder .part), atau folder bawaan Download. */
    fun sameVolumeAsPart(treeUri: String?): Boolean {
        if (treeUri == null) return true
        val trim = treeUri.trim()
        if (trim.startsWith("content://com.android.providers.downloads.documents/")) return true
        val prefix = "content://com.android.externalstorage.documents/tree/"
        if (!trim.startsWith(prefix)) return false
        val encoded = trim.removePrefix(prefix).substringBefore('/')
        val decoded = runCatching { java.net.URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(encoded)
        return decoded.substringBefore(':') == "primary"
    }
}
