package com.yan.familychat

import android.Manifest
import android.content.pm.PackageManager
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch
import org.webrtc.IceCandidate
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
fun NativeCallScreen(
    chatId: String,
    callerId: String,
    calleeId: String,
    mode: String,
    incomingCall: FamilyCall? = null,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val repository = remember { FirebaseCallRepository() }
    val scope = rememberCoroutineScope()
    val isIncoming = incomingCall != null
    var callId by remember { mutableStateOf(incomingCall?.id) }
    var status by remember { mutableStateOf("Preparing call…") }
    var error by remember { mutableStateOf("") }
    var micEnabled by remember { mutableStateOf(true) }
    var cameraEnabled by remember { mutableStateOf(mode == "video") }
    var localTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var remoteTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var engine by remember { mutableStateOf<NativeWebRtcCallEngine?>(null) }
    val queuedIce = remember { mutableStateListOf<IceCandidate>() }
    val pendingRemoteIce = remember { mutableStateListOf<IceCandidate>() }
    val receivedRemoteIceIds = remember { mutableSetOf<String>() }
    var remoteDescriptionSet by remember { mutableStateOf(false) }
    val permissions = if (mode == "video") arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.RECORD_AUDIO)
    var permissionsGranted by remember {
        mutableStateOf(permissions.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED })
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionsGranted = permissions.all { result[it] == true || ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }
        if (!permissionsGranted) error = "Call လုပ်ရန် Microphone နှင့် လိုအပ်ပါက Camera Permission ပေးပါ။"
    }

    LaunchedEffect(Unit) {
        if (!permissionsGranted) permissionLauncher.launch(permissions)
    }

    LaunchedEffect(permissionsGranted) {
        if (!permissionsGranted) return@LaunchedEffect
        try {
            CallForegroundService.start(context, mode)
            status = "Connecting…"
            val media = NativeWebRtcCallEngine(
                context = context,
                onIceCandidate = { candidate ->
                    scope.launch {
                        val currentId = callId
                        if (currentId == null) queuedIce.add(candidate)
                        else repository.addIceCandidate(currentId, !isIncoming, callerId, candidate.toFirestoreMap())
                    }
                },
                onConnectionState = { state -> status = when (state) {
                    "connected", "completed" -> "Connected"
                    "checking", "connecting" -> "Connecting…"
                    "disconnected" -> "Connection interrupted"
                    "failed" -> "Connection failed — network may require TURN"
                    "closed" -> "Call ended"
                    else -> state.replaceFirstChar { it.uppercase() }
                } },
                onRemoteVideoTrack = { track -> remoteTrack = track }
            )
            engine = media
            check(media.createPeerConnection()) { "Could not create WebRTC peer connection." }
            if (mode == "video") localTrack = media.startLocalVideo()
            if (isIncoming) {
                media.acceptOffer(incomingCall!!.offerSdp) { result ->
                    scope.launch {
                        result.fold(
                            onSuccess = { answer ->
                                try {
                                    remoteDescriptionSet = true
                                    pendingRemoteIce.toList().forEach { media.addRemoteIceCandidate(it) }
                                    pendingRemoteIce.clear()
                                    repository.acceptCall(incomingCall.id, answer)
                                    queuedIce.toList().forEach { repository.addIceCandidate(incomingCall.id, false, callerId, it.toFirestoreMap()) }
                                    queuedIce.clear()
                                    status = "Connecting…"
                                } catch (e: Exception) { error = e.localizedMessage ?: "Could not accept call." }
                            },
                            onFailure = { error = it.localizedMessage ?: "Could not answer call offer." }
                        )
                    }
                }
            } else {
                media.createOffer { result ->
                    scope.launch {
                        result.fold(
                            onSuccess = { offer ->
                                try {
                                    val id = repository.createOutgoingCall(chatId, callerId, calleeId, mode, offer)
                                    callId = id
                                    scope.launch {
                                        val pushQueued = IncomingCallNotifier.notify(id)
                                        if (!pushQueued) status = "Ringing… (incoming push unavailable)"
                                    }
                                    queuedIce.toList().forEach { repository.addIceCandidate(id, true, callerId, it.toFirestoreMap()) }
                                    queuedIce.clear()
                                    status = "Ringing…"
                                } catch (e: Exception) { error = e.localizedMessage ?: "Could not start call." }
                            },
                            onFailure = { error = it.localizedMessage ?: "Could not create call offer." }
                        )
                    }
                }
            }
        } catch (e: Exception) {
            error = e.localizedMessage ?: "Call initialization failed."
        }
    }

    LaunchedEffect(callId) {
        val id = callId ?: return@LaunchedEffect
        repository.observeCall(id).collect { call ->
            when (call?.status) {
                "active" -> {
                    status = "Connected"
                    val answer = call.answerSdp
                    if (!isIncoming && !answer.isNullOrBlank() && !remoteDescriptionSet) engine?.setRemoteAnswer(answer) { result ->
                        result.onSuccess {
                            remoteDescriptionSet = true
                            pendingRemoteIce.toList().forEach { engine?.addRemoteIceCandidate(it) }
                            pendingRemoteIce.clear()
                        }.onFailure { error = it.localizedMessage ?: "Could not apply call answer." }
                    }
                }
                "rejected" -> { status = "Call declined"; onClose() }
                "ended" -> { status = "Call ended"; onClose() }
                "ringing" -> status = "Ringing…"
            }
        }
    }

    LaunchedEffect(callId) {
        val id = callId ?: return@LaunchedEffect
        repository.observeIceCandidates(id, isIncoming).collect { candidates ->
            candidates.forEach { item ->
                val documentId = item["_id"] as? String ?: return@forEach
                if (!receivedRemoteIceIds.add(documentId)) return@forEach
                val data = item["candidate"] as? Map<*, *> ?: return@forEach
                val candidate = data["candidate"] as? String ?: return@forEach
                val mid = data["sdpMid"] as? String
                val line = (data["sdpMLineIndex"] as? Number)?.toInt() ?: 0
                val parsed = IceCandidate(mid, line, candidate)
                if (remoteDescriptionSet && engine != null) engine?.addRemoteIceCandidate(parsed)
                else pendingRemoteIce.add(parsed)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            engine?.close()
            engine = null
            CallForegroundService.stop(context)
        }
    }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF101B2B)) {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (mode == "video") "Video call" else "Voice call", color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(status, color = Color(0xFFB7C7D9))
                if (error.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(error, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (mode == "video") {
                Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    VideoSurface(track = remoteTrack, mirror = false, modifier = Modifier.fillMaxWidth().weight(1f))
                    VideoSurface(track = localTrack, mirror = true, modifier = Modifier.fillMaxWidth().height(150.dp))
                }
            } else {
                Box(Modifier.size(160.dp).background(Color(0xFF24415E), CircleShape), contentAlignment = Alignment.Center) {
                    Text("FC", color = Color.White, style = MaterialTheme.typography.displayMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledIconButton(onClick = {
                    micEnabled = !micEnabled
                    engine?.setMicrophoneEnabled(micEnabled)
                }, colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF34465C))) {
                    Icon(if (micEnabled) Icons.Default.Mic else Icons.Default.MicOff, contentDescription = "Toggle microphone", tint = Color.White)
                }
                if (mode == "video") FilledIconButton(onClick = {
                    cameraEnabled = !cameraEnabled
                    engine?.setCameraEnabled(cameraEnabled)
                    localTrack = engine?.localVideo
                }, colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF34465C))) {
                    Icon(if (cameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff, contentDescription = "Toggle camera", tint = Color.White)
                }
                FilledIconButton(
                    onClick = {
                        scope.launch {
                            callId?.let { runCatching { repository.updateStatus(it, "ended", callerId) } }
                            onClose()
                        }
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFCC3344)),
                    modifier = Modifier.size(64.dp)
                ) { Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White) }
            }
        }
    }
}

@Composable
private fun VideoSurface(track: VideoTrack?, mirror: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val renderer = remember { SurfaceViewRenderer(context) }
    val egl = remember { org.webrtc.EglBase.create() }
    DisposableEffect(renderer) {
        renderer.init(egl.eglBaseContext, null)
        renderer.setEnableHardwareScaler(true)
        renderer.setMirror(mirror)
        onDispose {
            renderer.release()
            egl.release()
        }
    }
    DisposableEffect(track, renderer) {
        track?.addSink(renderer)
        onDispose { track?.removeSink(renderer) }
    }
    AndroidView(
        factory = {
            renderer.apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            }
        },
        modifier = modifier.background(Color(0xFF26384D))
    )
}

private fun IceCandidate.toFirestoreMap(): Map<String, Any> = mapOf(
    "candidate" to sdp,
    "sdpMid" to (sdpMid ?: ""),
    "sdpMLineIndex" to sdpMLineIndex
)
