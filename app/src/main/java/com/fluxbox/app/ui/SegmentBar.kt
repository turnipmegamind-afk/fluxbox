package com.fluxbox.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fluxbox.app.core.DownloadStatus
import com.fluxbox.app.data.DownloadWithSegments

/** Satu bilah mewakili seluruh file. Tiap koneksi mengisi bagiannya sendiri dari kiri. */
@Composable
fun SegmentBar(item: DownloadWithSegments, height: Dp = 8.dp, modifier: Modifier = Modifier) {
    val download = item.download
    val color = LocalStatusColors.current.of(download.status)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val total = download.total
    val fraction = if (total > 0) (download.downloaded.toFloat() / total).coerceIn(0f, 1f) else 0f

    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) },
    ) {
        if (download.status == DownloadStatus.COMPLETED) {
            drawRect(color)
            return@Canvas
        }
        if (total <= 0 || item.segments.isEmpty()) {
            drawRect(track)
            return@Canvas
        }
        val gap = 2.dp.toPx()
        val segments = item.segments.sortedBy { it.position }
        segments.forEachIndexed { index, segment ->
            val x = size.width * segment.start / total
            val full = size.width * (segment.endByte - segment.start + 1) / total
            val width = (full - if (index == segments.lastIndex) 0f else gap).coerceAtLeast(1f)
            val done = (segment.downloaded.toFloat() / (segment.endByte - segment.start + 1)).coerceIn(0f, 1f)
            drawRect(track, Offset(x, 0f), Size(width, size.height))
            drawRect(color, Offset(x, 0f), Size(width * done, size.height))
        }
    }
}
