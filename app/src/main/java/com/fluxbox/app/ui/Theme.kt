package com.fluxbox.app.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.fluxbox.app.core.DownloadStatus
import com.fluxbox.app.data.ThemeMode

/** Warna hanya dipakai untuk menyatakan keadaan unduhan. */
data class StatusColors(val running: Color, val paused: Color, val done: Color, val failed: Color, val idle: Color) {
    fun of(status: DownloadStatus) = when (status) {
        DownloadStatus.RUNNING -> running
        DownloadStatus.PAUSED -> paused
        DownloadStatus.COMPLETED -> done
        DownloadStatus.FAILED -> failed
        DownloadStatus.QUEUED, DownloadStatus.SCHEDULED -> idle
    }
}

private val LightStatus = StatusColors(
    Color(0xFF1849C6), Color(0xFF9A5B00), Color(0xFF1B7347), Color(0xFFB3261E), Color(0xFF66707A),
)
private val DarkStatus = StatusColors(
    Color(0xFF8AAEFF), Color(0xFFF0B45A), Color(0xFF6FCF97), Color(0xFFFF8A80), Color(0xFF9AA5B1),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

private val Light = lightColorScheme(
    primary = Color(0xFF1849C6), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE4F7), onPrimaryContainer = Color(0xFF0B245F),
    secondaryContainer = Color(0xFFE5E9ED), onSecondaryContainer = Color(0xFF17202A),
    background = Color(0xFFFBFCFC), onBackground = Color(0xFF17202A),
    surface = Color(0xFFFBFCFC), onSurface = Color(0xFF17202A),
    surfaceVariant = Color(0xFFE5E9ED), onSurfaceVariant = Color(0xFF55606B),
    surfaceContainer = Color(0xFFF0F2F4), surfaceContainerHigh = Color(0xFFEAEDF0),
    surfaceContainerLow = Color(0xFFF4F6F7), surfaceContainerHighest = Color(0xFFE5E9ED),
    outline = Color(0xFF87919B), outlineVariant = Color(0xFFDDE2E6),
    error = Color(0xFFB3261E),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8AAEFF), onPrimary = Color(0xFF07215C),
    primaryContainer = Color(0xFF1C366F), onPrimaryContainer = Color(0xFFDCE4F7),
    secondaryContainer = Color(0xFF2B333B), onSecondaryContainer = Color(0xFFE3E7EB),
    background = Color(0xFF13171C), onBackground = Color(0xFFE3E7EB),
    surface = Color(0xFF13171C), onSurface = Color(0xFFE3E7EB),
    surfaceVariant = Color(0xFF2B333B), onSurfaceVariant = Color(0xFFA9B3BD),
    surfaceContainer = Color(0xFF1B2127), surfaceContainerHigh = Color(0xFF222930),
    surfaceContainerLow = Color(0xFF171C22), surfaceContainerHighest = Color(0xFF2B333B),
    outline = Color(0xFF6E7882), outlineVariant = Color(0xFF2B333B),
    error = Color(0xFFFF8A80),
)

// Angka selebar sama agar kecepatan dan ukuran tidak bergoyang saat berubah.
private fun TextStyle.tabular() = copy(fontFeatureSettings = "tnum")

private val Type = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyMedium = bodyMedium.tabular(),
        bodySmall = bodySmall.tabular(),
    )
}

private val Corners = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

@Composable
fun FluxboxTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = Corners, content = content)
    }
}
