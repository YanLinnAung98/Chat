package com.yan.familychat

import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.rememberLottieComposition
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Motion emoji (Task 4): a message that is only 1-3 emoji renders large
 * with no bubble (existing behaviour) and now animates with Noto
 * Animated Emoji Lottie files.
 *
 * Verified live 2026-12-23: the official download pattern is
 * https://fonts.gstatic.com/s/e/notoemoji/latest/<codepoints>/lottie.json
 * where <codepoints> is lowercase hex joined with "_" (e.g. 2764_fe0f,
 * 1f602, 1f44d_1f3fd all return 200). Some sequences have no animation
 * (e.g. ZWJ family 1f468_200d_1f469_200d_1f467 returns 404); those, and
 * any offline failure, fall back to the static device-font emoji with a
 * small bounce. Message type stays 'text'; nothing is stored in the
 * database. Animation files are cached on disk (see [loadNotoLottie]).
 *
 * Plays once when a NEW message arrives (created < 2 minutes ago and
 * not yet played this process) and again on tap; never loops. Respects
 * the system animator-duration-scale = 0 ("remove animations") setting.
 * Credit: "Noto Emoji Animation, CC BY 4.0" (also shown in Settings).
 */

// Message ids already auto-played this process, so scrolling back or
// recomposing never replays an arrival animation.
private val playedEmojiMessageIds = LinkedHashSet<String>()

private fun markPlayed(messageId: String): Boolean {
    synchronized(playedEmojiMessageIds) {
        if (!playedEmojiMessageIds.add(messageId)) return false
        while (playedEmojiMessageIds.size > 200) {
            playedEmojiMessageIds.remove(playedEmojiMessageIds.first())
        }
        return true
    }
}

/** Split emoji-only text into units (ZWJ/modifier/VS/flag aware). */
internal fun splitEmojiUnits(text: String): List<String> {
    val trimmed = text.trim()
    val units = mutableListOf<String>()
    var index = 0
    while (index < trimmed.length) {
        val cp = Character.codePointAt(trimmed, index)
        if (Character.isWhitespace(cp)) {
            index += Character.charCount(cp)
            continue
        }
        val start = index
        index += Character.charCount(cp)
        // Regional-indicator flag pair.
        if (cp in 0x1F1E6..0x1F1FF && index < trimmed.length) {
            val next = Character.codePointAt(trimmed, index)
            if (next in 0x1F1E6..0x1F1FF) index += Character.charCount(next)
        }
        // Attach variation selectors, skin tones, keycap marks and
        // ZWJ-joined following emoji to the same unit.
        while (index < trimmed.length) {
            val next = Character.codePointAt(trimmed, index)
            when {
                next == 0xFE0F || next == 0xFE0E || next == 0x20E3 ||
                    next in 0x1F3FB..0x1F3FF ->
                    index += Character.charCount(next)
                next == 0x200D && index + 1 < trimmed.length -> {
                    index += Character.charCount(next)
                    val joined = Character.codePointAt(trimmed, index)
                    index += Character.charCount(joined)
                }
                else -> break
            }
        }
        units += trimmed.substring(start, index)
    }
    return units
}

/** "❤️" -> "2764_fe0f", "👍🏽" -> "1f44d_1f3fd". */
internal fun notoCodepointPath(unit: String): String {
    val parts = mutableListOf<String>()
    var index = 0
    while (index < unit.length) {
        val cp = Character.codePointAt(unit, index)
        index += Character.charCount(cp)
        parts += cp.toString(16)
    }
    return parts.joinToString("_")
}

private const val NOTO_BASE =
    "https://fonts.gstatic.com/s/e/notoemoji/latest"
private const val MAX_LOTTIE_BYTES = 512 * 1024
private const val MAX_CACHE_BYTES = 8L * 1024 * 1024

/**
 * Load a Noto Lottie JSON from the disk cache, downloading it first if
 * needed. Returns null when no animation exists (404), the device is
 * offline, or the file is implausibly large — caller shows the static
 * emoji instead. 404s are negative-cached for 7 days so unsupported
 * emoji do not refetch on every view. Cache is pruned to ~8 MB.
 */
private suspend fun loadNotoLottie(
    cacheDir: File,
    codepointPath: String
): String? = withContext(Dispatchers.IO) {
    val dir = File(cacheDir, "noto-emoji")
    val file = File(dir, "$codepointPath.json")
    val miss = File(dir, "$codepointPath.miss")
    try {
        if (file.isFile && file.length() in 1..MAX_LOTTIE_BYTES.toLong()) {
            file.setLastModified(System.currentTimeMillis())
            return@withContext file.readText()
        }
        if (miss.isFile &&
            System.currentTimeMillis() - miss.lastModified() <
            7L * 24 * 60 * 60 * 1000
        ) {
            return@withContext null
        }
        dir.mkdirs()
        val connection = URL("$NOTO_BASE/$codepointPath/lottie.json")
            .openConnection() as HttpURLConnection
        connection.connectTimeout = 4000
        connection.readTimeout = 6000
        connection.instanceFollowRedirects = true
        try {
            if (connection.responseCode != 200) {
                if (connection.responseCode == 404) {
                    miss.writeText("404")
                }
                return@withContext null
            }
            val bytes = connection.inputStream.use { it.readBytes() }
            if (bytes.isEmpty() || bytes.size > MAX_LOTTIE_BYTES) {
                return@withContext null
            }
            val json = bytes.decodeToString()
            if (!json.contains("\"layers\"")) return@withContext null
            file.writeText(json)
            miss.delete()
            pruneEmojiCache(dir)
            json
        } finally {
            connection.disconnect()
        }
    } catch (e: Exception) {
        null
    }
}

private fun pruneEmojiCache(dir: File) {
    val files = dir.listFiles()?.filter { it.isFile } ?: return
    var total = files.sumOf { it.length() }
    if (total <= MAX_CACHE_BYTES) return
    for (file in files.sortedBy { it.lastModified() }) {
        if (total <= MAX_CACHE_BYTES) break
        total -= file.length()
        file.delete()
    }
}

@Composable
internal fun AnimatedEmojiMessage(
    text: String,
    messageId: String,
    createdAtMillis: Long,
    replayKey: Int
) {
    val context = LocalContext.current
    val units = remember(text) { splitEmojiUnits(text) }
    // Auto-play only for a genuinely new arrival, once per process.
    val autoPlay = remember(messageId) {
        val age = System.currentTimeMillis() - createdAtMillis
        createdAtMillis > 0 && age in -60_000..120_000 &&
            markPlayed(messageId)
    }
    val reduceMotion = remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
    Row {
        units.forEachIndexed { i, unit ->
            AnimatedEmojiUnit(
                unit = unit,
                autoPlay = autoPlay && !reduceMotion,
                replayKey = if (reduceMotion) 0 else replayKey,
                delayMs = i * 120L
            )
        }
    }
}

@Composable
private fun AnimatedEmojiUnit(
    unit: String,
    autoPlay: Boolean,
    replayKey: Int,
    delayMs: Long
) {
    val context = LocalContext.current
    val codepointPath = remember(unit) { notoCodepointPath(unit) }
    // null = still loading, "" = no animation (404/offline), else JSON.
    val lottieJson by produceState<String?>(null, codepointPath) {
        value = loadNotoLottie(context.cacheDir, codepointPath) ?: ""
    }
    var playing by remember(unit) { mutableStateOf(false) }
    var playCount by remember(unit) { mutableStateOf(0) }
    val scale = remember(unit) { Animatable(1f) }

    LaunchedEffect(autoPlay, replayKey) {
        if (!autoPlay && replayKey == 0) return@LaunchedEffect
        if (delayMs > 0) delay(delayMs)
        playCount++
        playing = true
    }

    val composition by rememberLottieComposition(
        LottieCompositionSpec.JsonString(lottieJson.orEmpty())
    )

    LaunchedEffect(playing, playCount, lottieJson, composition) {
        if (!playing) return@LaunchedEffect
        when {
            // Animation ready: play it once, then back to static.
            !lottieJson.isNullOrEmpty() && composition != null -> {
                delay(composition!!.duration.toLong().coerceIn(300, 6000) + 120)
                playing = false
            }
            // No animation exists / offline: small bounce instead.
            lottieJson == "" -> {
                scale.animateTo(1.25f, tween(140))
                scale.animateTo(0.92f, tween(120))
                scale.animateTo(1f, tween(160))
                playing = false
            }
            // Still loading: give the download a chance, then bounce.
            else -> {
                delay(4000)
                if (playing && lottieJson == null) {
                    scale.animateTo(1.25f, tween(140))
                    scale.animateTo(1f, tween(180))
                    playing = false
                }
            }
        }
    }

    Box(Modifier.size(64.dp)) {
        if (playing && !lottieJson.isNullOrEmpty() && composition != null) {
            // key(playCount) restarts the animation from frame 0 on tap.
            androidx.compose.runtime.key(playCount) {
                LottieAnimation(
                    composition = composition,
                    iterations = 1,
                    modifier = Modifier.size(64.dp)
                )
            }
        } else {
            Text(
                unit,
                fontSize = 56.sp,
                lineHeight = 64.sp,
                modifier = Modifier.graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
            )
        }
    }
}
