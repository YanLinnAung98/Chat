package com.yan.familychat

import android.Manifest
import android.content.pm.PackageManager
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
import com.google.firebase.auth.FirebaseAuth
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.launch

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
    val localUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var callId by remember { mutableStateOf(incomingCall?.id) }
    var status by remember { mutableStateOf("Preparing secure call…") }
    var error by remember { mutableStateOf("") }
    val callPrefs = remember { context.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE) }
    var micEnabled by remember { mutableStateOf(true) }
    var cameraEnabled by remember { mutableStateOf(mode == "video" && callPrefs.getBoolean("camera_default", false)) }
    var remoteVideoTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var localVideoTrack by remember { mutableStateOf<VideoTrack?>(null) }
    var room by remember { mutableStateOf<Room?>(null) }
    var roomConnected by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val permissions = if (mode == "video" && cameraEnabled) {
        arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
    } else {
        arrayOf(Manifest.permission.RECORD_AUDIO)
    }
    var cameraPermissionGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var pendingCameraEnable by remember { mutableStateOf(false) }
    var permissionsGranted by remember {
        mutableStateOf(permissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        })
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionsGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        cameraPermissionGranted = result[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (mode == "video" && cameraEnabled && !cameraPermissionGranted) cameraEnabled = false
        if (pendingCameraEnable && cameraPermissionGranted) {
            cameraEnabled = true
            scope.launch {
                runCatching {
                    room?.localParticipant?.setCameraEnabled(true)
                    localVideoTrack = room?.localParticipant
                        ?.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                }
            }
        }
        pendingCameraEnable = false
        if (!permissionsGranted) error = "Call အတွက် Microphone နှင့် လိုအပ်ပါက Camera Permission ပေးပါ။"
    }

    fun endCall() {
        if (closing) return
        closing = true
        scope.launch {
            callId?.let { runCatching { repository.updateStatus(it, "ended", localUid) } }
            onClose()
        }
    }

    LaunchedEffect(Unit) {
        if (!permissionsGranted) permissionLauncher.launch(permissions)
    }

    LaunchedEffect(permissionsGranted) {
        if (!permissionsGranted || localUid.isBlank()) return@LaunchedEffect
        var createdRoom: Room? = null
        try {
            CallForegroundService.start(context, mode)
            status = "Preparing call…"
            val id = if (isIncoming) {
                incomingCall!!.id.also {
                    repository.acceptCall(it)
                    callId = it
                }
            } else {
                require(localUid == callerId) { "Signed-in account နှင့် Caller မကိုက်ညီပါ။" }
                repository.createOutgoingCall(chatId, callerId, calleeId, mode).also {
                    callId = it
                    status = "Calling…"
                    scope.launch {
                        if (!IncomingCallNotifier.notify(it)) {
                            // The call itself still works when the recipient has the app open.
                        }
                    }
                }
            }

            status = "Requesting secure room access…"
            val credentials = LiveKitTokenRepository.fetch(id)
            val liveRoom = LiveKit.create(appContext = context.applicationContext)
            createdRoom = liveRoom
            room = liveRoom

            scope.launch {
                liveRoom.events.collect { event ->
                    when (event) {
                        is RoomEvent.TrackSubscribed -> {
                            if (event.track is VideoTrack) remoteVideoTrack = event.track as VideoTrack
                        }
                        is RoomEvent.TrackUnsubscribed -> {
                            if (event.track == remoteVideoTrack) remoteVideoTrack = null
                        }
                        else -> Unit
                    }
                }
            }

            status = "Connecting to LiveKit…"
            liveRoom.connect(credentials.serverUrl, credentials.participantToken)
            roomConnected = true
            liveRoom.localParticipant.setMicrophoneEnabled(true)
            if (mode == "video" && cameraEnabled) {
                liveRoom.localParticipant.setCameraEnabled(true)
                localVideoTrack = liveRoom.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
            }
            status = "Connected"
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A cancelled Compose effect is not a call failure. Never end the
            // shared Firestore call just because this screen/effect is recreated.
            throw e
        } catch (e: Exception) {
            error = e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            roomConnected = false
            status = "Unable to connect — call is still open"
            // Keep the shared call active/ringing so the other phone does not
            // silently navigate back to chat. Show this device's error locally;
            // the user can explicitly end the call with the hang-up button.
            createdRoom?.disconnect()
            createdRoom?.release()
            room = null
            CallForegroundService.stop(context)
        }
    }

    LaunchedEffect(callId) {
        val id = callId ?: return@LaunchedEffect
        repository.observeCall(id).collect { call ->
            when (call?.status) {
                "active" -> if (roomConnected) status = "Connected"
                "rejected" -> {
                    status = "Call declined"
                    if (!closing) {
                        closing = true
                        onClose()
                    }
                }
                "ended" -> {
                    status = "Call ended"
                    if (!closing) {
                        closing = true
                        onClose()
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            room?.disconnect()
            room?.release()
            room = null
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
                if (room != null && remoteVideoTrack != null) {
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        LiveKitVideoSurface(
                            room = room!!,
                            track = remoteVideoTrack,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (localVideoTrack != null) {
                            LiveKitVideoSurface(
                                room = room!!,
                                track = localVideoTrack,
                                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp).size(width = 112.dp, height = 160.dp)
                            )
                        }
                    }
                } else {
                    Box(
                        Modifier.fillMaxWidth().weight(1f).background(Color(0xFF26384D)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Waiting for video…", color = Color.White)
                    }
                }
            } else {
                Box(Modifier.size(160.dp).background(Color(0xFF24415E), CircleShape), contentAlignment = Alignment.Center) {
                    Text("FC", color = Color.White, style = MaterialTheme.typography.displayMedium)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledIconButton(
                    onClick = {
                        micEnabled = !micEnabled
                        scope.launch { runCatching { room?.localParticipant?.setMicrophoneEnabled(micEnabled) } }
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF34465C))
                ) {
                    Icon(if (micEnabled) Icons.Default.Mic else Icons.Default.MicOff, contentDescription = "Toggle microphone", tint = Color.White)
                }
                if (mode == "video") FilledIconButton(
                    enabled = room != null,
                    onClick = {
                        if (!cameraEnabled && !cameraPermissionGranted) {
                            pendingCameraEnable = true
                            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                        } else {
                            cameraEnabled = !cameraEnabled
                            scope.launch {
                                runCatching {
                                    room?.localParticipant?.setCameraEnabled(cameraEnabled)
                                    localVideoTrack = if (cameraEnabled) {
                                        room?.localParticipant?.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                                    } else null
                                }
                            }
                        }
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF34465C))
                ) {
                    Icon(if (cameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff, contentDescription = "Toggle camera", tint = Color.White)
                }
                FilledIconButton(
                    onClick = { endCall() },
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFFCC3344)),
                    modifier = Modifier.size(64.dp)
                ) {
                    Icon(Icons.Default.CallEnd, contentDescription = "End call", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun LiveKitVideoSurface(
    room: Room,
    track: VideoTrack?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val renderer = remember(room) { TextureViewRenderer(context) }
    DisposableEffect(room, renderer) {
        room.initVideoRenderer(renderer)
        onDispose {
            track?.removeRenderer(renderer)
            renderer.release()
        }
    }
    DisposableEffect(track, renderer) {
        track?.addRenderer(renderer)
        onDispose { track?.removeRenderer(renderer) }
    }
    AndroidView(factory = { renderer }, modifier = modifier.background(Color(0xFF26384D)))
}