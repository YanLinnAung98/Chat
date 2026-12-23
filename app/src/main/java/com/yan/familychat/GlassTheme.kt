package com.yan.familychat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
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
internal val LocalGlassDark = compositionLocalOf { false }

/** True when Liquid Glass style is active. */
@Composable
internal fun isGlass(): Boolean = LocalAppStyle.current == "glass"

/** Glass fill colour (translucent) for bars/cards/buttons. */
@Composable
internal fun glassFill(strong: Boolean = false): Color {
    val dark = LocalGlassDark.current
    return if (dark) Color.White.copy(alpha = if (strong) 0.16f else 0.10f)
    else Color.White.copy(alpha = if (strong) 0.55f else 0.38f)
}

@Composable
internal fun glassBorder(): Color =
    if (LocalGlassDark.current) Color.White.copy(alpha = 0.28f)
    else Color.White.copy(alpha = 0.75f)

/**
 * Real glass surface matching the design shown to Yan: translucent
 * gradient fill (brighter at the top = specular edge), 1dp light
 * border, rounded corners. No-op in Classic style so Classic stays
 * pixel-identical.
 */
@Composable
internal fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(24.dp),
    strong: Boolean = false
): Modifier {
    if (LocalAppStyle.current != "glass") return this
    val dark = LocalGlassDark.current
    val top = if (dark) Color.White.copy(alpha = if (strong) 0.20f else 0.14f)
              else Color.White.copy(alpha = if (strong) 0.62f else 0.48f)
    val bottom = if (dark) Color.White.copy(alpha = 0.06f)
                 else Color.White.copy(alpha = 0.26f)
    return this.clip(shape)
        .background(Brush.verticalGradient(listOf(top, bottom)), shape)
        .border(1.dp, glassBorder(), shape)
}

internal fun glassScheme(base: ColorScheme, darkMode: Boolean): ColorScheme =
    if (!darkMode) base.copy(
        background = Color.Transparent,
        surface = Color.White.copy(alpha = 0.55f),
        surfaceVariant = Color.White.copy(alpha = 0.42f),
        surfaceBright = Color.White.copy(alpha = 0.62f),
        surfaceDim = Color.White.copy(alpha = 0.35f),
        surfaceContainerLowest = Color.White.copy(alpha = 0.62f),
        surfaceContainerLow = Color.White.copy(alpha = 0.50f),
        // Dialogs/menus/sheets sit on surfaceContainer(High): nearly
        // opaque so background text never shows through (Yan screenshot
        // 2026-12-23: "လူရှာရန်" dialog unreadable over chat rows).
        surfaceContainer = Color.White.copy(alpha = 0.94f),
        surfaceContainerHigh = Color.White.copy(alpha = 0.96f),
        surfaceContainerHighest = Color.White.copy(alpha = 0.97f),
        primaryContainer = Color(0xFFDBEAFE).copy(alpha = 0.65f),
        secondaryContainer = Color.White.copy(alpha = 0.45f),
        outlineVariant = Color.White.copy(alpha = 0.65f),
        outline = Color(0xFF6B7280).copy(alpha = 0.55f),
        scrim = Color.Black.copy(alpha = 0.55f)
    ) else base.copy(
        background = Color.Transparent,
        surface = Color.White.copy(alpha = 0.10f),
        surfaceVariant = Color.White.copy(alpha = 0.08f),
        surfaceBright = Color.White.copy(alpha = 0.16f),
        surfaceDim = Color.White.copy(alpha = 0.06f),
        surfaceContainerLowest = Color(0xFF0B1026).copy(alpha = 0.55f),
        surfaceContainerLow = Color.White.copy(alpha = 0.09f),
        surfaceContainer = Color(0xFF1E2233).copy(alpha = 0.96f),
        surfaceContainerHigh = Color(0xFF232840).copy(alpha = 0.97f),
        surfaceContainerHighest = Color(0xFF2A3050).copy(alpha = 0.98f),
        primaryContainer = Color(0xFF1E3A5F).copy(alpha = 0.65f),
        secondaryContainer = Color(0xFF1F2937).copy(alpha = 0.50f),
        outlineVariant = Color.White.copy(alpha = 0.28f),
        outline = Color(0xFF9CA3AF).copy(alpha = 0.55f),
        scrim = Color.Black.copy(alpha = 0.65f)
    )

/** Soft gradient + colour blobs matching the design shown to Yan. */
@Composable
internal fun GlassBackground(
    darkMode: Boolean,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    // Always composed (even in Classic) so switching style does not
    // dispose/recreate the whole screen tree — that restart caused
    // ghost double-render, white flash and list reloads on switch.
    if (!enabled) {
        Box(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) { content() }
        return
    }
    val stops = if (!darkMode) listOf(
        Color(0xFFA8C8FF), Color(0xFFD6B8FF), Color(0xFFFFB8D1), Color(0xFFFFE3B3)
    ) else listOf(
        Color(0xFF0B1026), Color(0xFF1B1140), Color(0xFF2B0F2E), Color(0xFF0D1B2E)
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
