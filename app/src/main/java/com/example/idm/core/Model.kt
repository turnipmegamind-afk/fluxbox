package com.example.idm.core

/** Bagian file yang dikerjakan satu koneksi. [end] inklusif, -1 bila ukuran tidak diketahui. */
data class Segment(val index: Int, val start: Long, val end: Long, val downloaded: Long = 0) {
    val length: Long get() = if (end < 0) -1 else end - start + 1
    val isComplete: Boolean get() = end >= 0 && downloaded >= length
}

object Segmenter {
    const val MAX_CONNECTIONS = 16
    const val MIN_SEGMENT_BYTES = 256L * 1024

    fun plan(total: Long, connections: Int, minSegment: Long = MIN_SEGMENT_BYTES): List<Segment> {
        if (total <= 0) return listOf(Segment(0, 0, -1))
        val bySize = (total / minSegment).coerceAtLeast(1)
        val count = minOf(connections.coerceIn(1, MAX_CONNECTIONS).toLong(), bySize).toInt()
        val base = total / count
        return List(count) { i ->
            val start = i * base
            val end = if (i == count - 1) total - 1 else start + base - 1
            Segment(i, start, end)
        }
    }
}

enum class DownloadStatus { QUEUED, RUNNING, PAUSED, SCHEDULED, COMPLETED, FAILED }

enum class DownloadEvent { START, PAUSE, RESUME, COMPLETE, FAIL, INTERRUPT, FIRE }

object DownloadStateMachine {
    /** Mengembalikan status baru, atau null bila transisi tidak sah. */
    fun next(from: DownloadStatus, event: DownloadEvent): DownloadStatus? = when (event) {
        DownloadEvent.START -> DownloadStatus.RUNNING.takeIf { from == DownloadStatus.QUEUED }
        DownloadEvent.PAUSE -> DownloadStatus.PAUSED.takeIf {
            from == DownloadStatus.QUEUED || from == DownloadStatus.RUNNING || from == DownloadStatus.SCHEDULED
        }
        DownloadEvent.RESUME -> DownloadStatus.QUEUED.takeIf {
            from == DownloadStatus.PAUSED || from == DownloadStatus.FAILED || from == DownloadStatus.SCHEDULED
        }
        DownloadEvent.COMPLETE -> DownloadStatus.COMPLETED.takeIf { from == DownloadStatus.RUNNING }
        DownloadEvent.FAIL -> DownloadStatus.FAILED.takeIf { from == DownloadStatus.RUNNING }
        DownloadEvent.INTERRUPT -> DownloadStatus.QUEUED.takeIf { from == DownloadStatus.RUNNING }
        DownloadEvent.FIRE -> DownloadStatus.QUEUED.takeIf { from == DownloadStatus.SCHEDULED }
    }
}

enum class Category { VIDEO, AUDIO, DOCUMENT, ARCHIVE, APP, OTHER;
    companion object {
        private val byExtension = mapOf(
            VIDEO to "mp4 mkv webm avi mov flv m4v 3gp ts",
            AUDIO to "mp3 m4a aac flac wav ogg opus",
            DOCUMENT to "pdf doc docx xls xlsx ppt pptx txt epub csv odt",
            ARCHIVE to "zip rar 7z tar gz bz2 xz iso",
            APP to "apk apks xapk aab exe msi dmg deb",
        ).flatMap { (category, list) -> list.split(" ").map { it to category } }.toMap()

        fun of(fileName: String, mime: String? = null): Category =
            byExtension[fileName.substringAfterLast('.', "").lowercase()]
                ?: when (mime?.substringBefore('/')) {
                    "video" -> VIDEO
                    "audio" -> AUDIO
                    "text" -> DOCUMENT
                    else -> OTHER
                }
    }
}
