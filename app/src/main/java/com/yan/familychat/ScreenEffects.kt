package com.yan.familychat

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Screen effects (Task 5): when a NEW single-emoji message arrives in
 * the open chat, a short effect plays once over the thread.
 *  ❤️ floating hearts · 🎉 confetti · 😂 shake · 🔥 rising flames ·
 *  🎂 balloons.
 * Incoming only (own sends do not trigger), never on initial load or
 * while scrolling history — the caller only fires this for messages
 * newer than everything known when the chat opened (same guard as the
 * received chime in ChatScreen). Drawn with Compose Canvas + emoji
 * glyphs, no assets, ~2.6s, touch passes through (no pointer input).
 * Respects the Settings toggle ("screen_effects") and the system
 * animator-duration-scale = 0 ("remove animations") setting, same as
 * motion emoji (Task 4).
 */
internal enum class ScreenEffect { HEARTS, CONFETTI, SHAKE, FLAMES, BALLOONS }

/** Exact single-emoji match; ❤ with or without variation selector. */
internal fun screenEffectFor(text: String): ScreenEffect? =
    when (text.trim().replace("\uFE0F", "")) {
        "\u2764" -> ScreenEffect.HEARTS
        "\uD83C\uDF89" -> ScreenEffect.CONFETTI
        "\uD83D\uDE02" -> ScreenEffect.SHAKE
        "\uD83D\uDD25" -> ScreenEffect.FLAMES
        "\uD83C\uDF82" -> ScreenEffect.BALLOONS
        else -> null
    }

internal fun screenEffectsEnabled(context: android.content.Context): Boolean {
    val prefs = context.getSharedPreferences(
        "family_chat_settings", android.content.Context.MODE_PRIVATE
    )
    if (!prefs.getBoolean("screen_effects", true)) return false
    val scale = runCatching {
        Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        )
    }.getOrDefault(1f)
    return scale != 0f
}

private class Particle(
    val xFraction: Float,
    val delay: Float,
    val speed: Float,
    val swayPhase: Float,
    val sizeSp: Float,
    val glyph: String,
    val color: Color,
    val spin: Float
)

private fun particlesFor(effect: ScreenEffect, seed: Long): List<Particle> {
    val rnd = Random(seed)
    val confettiColors = listOf(
        Color(0xFF2563EB), Color(0xFFEF4444), Color(0xFFF59E0B),
        Color(0xFF10B981), Color(0xFF8B5CF6), Color(0xFFEC4899)
    )
    val glyphs = when (effect) {
        ScreenEffect.HEARTS -> listOf("❤️", "💗", "💖")
        ScreenEffect.FLAMES -> listOf("🔥")
        ScreenEffect.BALLOONS -> listOf("🎈", "🎈", "🎂")
        ScreenEffect.SHAKE -> listOf("😂")
        ScreenEffect.CONFETTI -> listOf("")
    }
    val count = if (effect == ScreenEffect.CONFETTI) 70 else 22
    return List(count) { i ->
        Particle(
            xFraction = rnd.nextFloat(),
            delay = rnd.nextFloat() * 0.35f,
            speed = 0.75f + rnd.nextFloat() * 0.5f,
            swayPhase = rnd.nextFloat() * (2 * PI).toFloat(),
            sizeSp = 22f + rnd.nextFloat() * 22f,
            glyph = glyphs[i % glyphs.size],
            color = confettiColors[i % confettiColors.size],
            spin = rnd.nextFloat() * 360f
        )
    }
}

/**
 * Wraps [content]; when [effect] is non-null plays it once, then calls
 * [onFinished]. [effectKey] must change per trigger so a second
 * identical emoji replays. SHAKE offsets the content itself.
 */
@Composable
internal fun ScreenEffectHost(
    effect: ScreenEffect?,
    effectKey: String?,
    onFinished: () -> Unit,
    content: @Composable () -> Unit
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val progress = remember(effectKey) { Animatable(0f) }
    LaunchedEffect(effectKey) {
        if (effect != null) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(2600))
            onFinished()
        }
    }
    val p = progress.value
    val shakeX = if (effect == ScreenEffect.SHAKE && p in 0f..1f) {
        (sin(p * 40f) * 14f * (1f - p)).roundToInt()
    } else 0
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { boxSize = it }) {
        Box(Modifier.fillMaxSize().offset { IntOffset(shakeX, 0) }) { content() }
        if (effect != null && boxSize.width > 0 && p > 0f) {
            val particles = remember(effectKey) {
                particlesFor(effect, (effectKey ?: "").hashCode().toLong())
            }
            if (effect == ScreenEffect.CONFETTI) {
                Canvas(Modifier.fillMaxSize()) {
                    for (pt in particles) {
                        val t = ((p - pt.delay) / (1f - pt.delay)).coerceIn(0f, 1f)
                        if (t <= 0f) continue
                        val x = pt.xFraction * size.width +
                            sin(t * 6f + pt.swayPhase) * 24f
                        val y = -30f + t * pt.speed * (size.height + 60f)
                        val alpha = if (t > 0.8f) (1f - t) / 0.2f else 1f
                        val w = 9f + pt.sizeSp * 0.25f
                        drawRect(
                            color = pt.color.copy(alpha = alpha),
                            topLeft = Offset(x, y),
                            size = Size(w, w * 0.55f)
                        )
                    }
                }
            } else {
                val density = LocalDensity.current
                for (pt in particles) {
                    val t = ((p - pt.delay) / (1f - pt.delay)).coerceIn(0f, 1f)
                    if (t <= 0f) continue
                    // Rise from below the composer to above the top bar.
                    val yFraction = 1.05f - t * pt.speed * 1.15f
                    val xPx = pt.xFraction * boxSize.width +
                        sin(t * 5f + pt.swayPhase) * with(density) { 18.dp.toPx() }
                    val yPx = yFraction * boxSize.height
                    val alpha = when {
                        t < 0.12f -> t / 0.12f
                        t > 0.8f -> (1f - t) / 0.2f
                        else -> 1f
                    }
                    Text(
                        pt.glyph,
                        fontSize = pt.sizeSp.sp,
                        modifier = Modifier
                            .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                            .alpha(alpha.coerceIn(0f, 1f))
                            .graphicsLayer {
                                rotationZ = sin(t * 4f + pt.swayPhase) * 14f
                            }
                    )
                }
            }
        }
    }
}
