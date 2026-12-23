package com.yan.familychat

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay

/** True when the user asked the system to remove animations. */
@Composable
internal fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * Press feedback (Yan, 2026-12-23): the element shrinks to 92% while
 * pressed and springs back on release — back key, FAB, send, etc.
 * Pass the same interactionSource to the button so both see the press.
 */
internal fun Modifier.pressScale(source: InteractionSource): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val reduce = rememberReduceMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduce) 0.92f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Rows that already played their entrance this process (no re-stagger on scroll). */
private val enteredRowIds = mutableSetOf<String>()

/**
 * Staggered fade/slide entrance, once per [key] per process — chat-list
 * rows on first load. Scrolling back does not replay it.
 */
internal fun Modifier.rowEntrance(key: String, index: Int): Modifier = composed {
    val reduce = rememberReduceMotion()
    var shown by remember(key) { mutableStateOf(reduce || key in enteredRowIds) }
    LaunchedEffect(key) {
        if (!shown) {
            delay((index.coerceAtMost(10) * 40).toLong())
            shown = true
            enteredRowIds += key
        }
    }
    val progress by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(280),
        label = "rowEntrance"
    )
    this.alpha(progress).graphicsLayer { translationY = (1f - progress) * 36f }
}

/** Small pop when a badge count appears/changes. */
internal fun Modifier.badgePop(count: Int): Modifier = composed {
    val reduce = rememberReduceMotion()
    var target by remember(count) { mutableStateOf(if (reduce) 1f else 0.4f) }
    LaunchedEffect(count) { target = 1f }
    val scale by animateFloatAsState(
        targetValue = target,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "badgePop"
    )
    graphicsLayer { scaleX = scale; scaleY = scale }
}

internal enum class OwnConnection { ONLINE, CONNECTING, OFFLINE }

/**
 * Own connectivity for the green dot next to "Family Chat" (Yan,
 * 2026-12-23 — "ကိုယ့်ဘက်က လိုင်းရမရသိချင်လို့"): green only when a
 * network is validated (real internet), amber when a network exists
 * but is not validated yet, gray when there is no network at all.
 * Updates live via NetworkCallback.
 */
@Composable
internal fun rememberOwnConnection(): OwnConnection {
    val context = LocalContext.current
    var state by remember { mutableStateOf(OwnConnection.CONNECTING) }
    DisposableEffect(context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE)
            as? ConnectivityManager
        fun evaluate() {
            state = runCatching {
                val network = cm?.activeNetwork
                val caps = network?.let { cm?.getNetworkCapabilities(it) }
                when {
                    caps == null -> OwnConnection.OFFLINE
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ->
                        OwnConnection.ONLINE
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ->
                        OwnConnection.CONNECTING
                    else -> OwnConnection.OFFLINE
                }
            }.getOrDefault(OwnConnection.CONNECTING)
        }
        evaluate()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = evaluate()
            override fun onLost(network: Network) = evaluate()
            override fun onCapabilitiesChanged(
                network: Network,
                caps: NetworkCapabilities
            ) = evaluate()
        }
        runCatching {
            cm?.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build(),
                callback
            )
        }
        onDispose { runCatching { cm?.unregisterNetworkCallback(callback) } }
    }
    return state
}
