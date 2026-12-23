package com.yan.familychat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Liquid Glass style (Yan, 2026-12-23): selectable in Settings → Theme.
 * "classic" keeps the mockup white/blue look pixel-identical; "glass"
 * puts a soft colour-gradient backdrop behind translucent surfaces.
 * Android has no true backdrop-blur for arbitrary content without extra
 * libraries, so glass surfaces are translucent white/dark over a blurred-
 * looking gradient (soft radial colour blobs). Text stays dark-on-light
 * (or light-on-dark) for Burmese readability.
 */
internal val LocalAppStyle = compositionLocalOf { "classic" }

internal fun glassScheme(base: ColorScheme, darkMode: Boolean): ColorScheme =
    if (!darkMode) base.copy(
        background = Color.Transparent,
        surface = Color.White.copy(alpha = 0.55f),
        surfaceVariant = Color.White.copy(alpha = 0.42f),
        surfaceBright = Color.White.copy(alpha = 0.62f),
        surfaceDim = Color.White.copy(alpha = 0.35f),
        surfaceContainerLowest = Color.White.copy(alpha = 0.62f),
        surfaceContainerLow = Color.White.copy(alpha = 0.50f),
        surfaceContainer = Color.White.copy(alpha = 0.45f),
        surfaceContainerHigh = Color.White.copy(alpha = 0.40f),
        surfaceContainerHighest = Color.White.copy(alpha = 0.36f),
        primaryContainer = Color(0xFFDBEAFE).copy(alpha = 0.65f),
        secondaryContainer = Color.White.copy(alpha = 0.45f),
        outlineVariant = Color.White.copy(alpha = 0.65f),
        outline = Color(0xFF6B7280).copy(alpha = 0.55f)
    ) else base.copy(
        background = Color.Transparent,
        surface = Color(0xFF0F172A).copy(alpha = 0.52f),
        surfaceVariant = Color(0xFF1E293B).copy(alpha = 0.45f),
        surfaceBright = Color(0xFF1E293B).copy(alpha = 0.58f),
        surfaceDim = Color(0xFF0B1220).copy(alpha = 0.42f),
        surfaceContainerLowest = Color(0xFF0B1220).copy(alpha = 0.60f),
        surfaceContainerLow = Color(0xFF111827).copy(alpha = 0.52f),
        surfaceContainer = Color(0xFF111827).copy(alpha = 0.48f),
        surfaceContainerHigh = Color(0xFF1F2937).copy(alpha = 0.45f),
        surfaceContainerHighest = Color(0xFF374151).copy(alpha = 0.45f),
        primaryContainer = Color(0xFF1E3A5F).copy(alpha = 0.65f),
        secondaryContainer = Color(0xFF1F2937).copy(alpha = 0.50f),
        outlineVariant = Color.White.copy(alpha = 0.22f),
        outline = Color(0xFF9CA3AF).copy(alpha = 0.55f)
    )

/** Soft gradient + colour blobs matching the design shown to Yan. */
@Composable
internal fun GlassBackground(darkMode: Boolean, content: @Composable () -> Unit) {
    val stops = if (!darkMode) listOf(
        Color(0xFFA8C8FF), Color(0xFFD6B8FF), Color(0xFFFFB8D1), Color(0xFFFFE3B3)
    ) else listOf(
        Color(0xFF0B1E3F), Color(0xFF2A1B4E), Color(0xFF4A1638), Color(0xFF3A2A10)
    )
    val blobs = if (!darkMode) listOf(
        Color(0xFF5B8CFF), Color(0xFFFF7AB8), Color(0xFF7BE0C3)
    ) else listOf(
        Color(0xFF2563EB), Color(0xFFDB2777), Color(0xFF0D9488)
    )
    Box(
        Modifier.fillMaxSize().background(
            Brush.linearGradient(stops, start = Offset.Zero, end = Offset(900f, 1600f))
        )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.maxDimension * 0.55f
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(blobs[0].copy(alpha = 0.55f), Color.Transparent),
                    center = Offset(size.width * 0.05f, size.height * 0.02f), radius = r
                ), radius = r, center = Offset(size.width * 0.05f, size.height * 0.02f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(blobs[1].copy(alpha = 0.50f), Color.Transparent),
                    center = Offset(size.width * 1.02f, size.height * 0.82f), radius = r
                ), radius = r, center = Offset(size.width * 1.02f, size.height * 0.82f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(blobs[2].copy(alpha = 0.45f), Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 1.02f), radius = r * 0.8f
                ), radius = r * 0.8f, center = Offset(size.width * 0.18f, size.height * 1.02f)
            )
        }
        content()
    }
}
