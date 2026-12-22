package com.yan.familychat

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.Room
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun NativeCallScreen(
    chatId: String,
    callerId: String,
    calleeId: String,
    mode: String,
    incomingCall: FamilyCall? = null,
    peerName: String = "",
    peerPhotoUrl: String = "",
    // Unique per call attempt (supplied by the caller) so saveable state from
    // a previous call in the same activity is never reused for a new call.
    callSessionKey: String = incomingCall?.id ?: "outgoing",
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val repository = remember { FirebaseCallRepository() }
    val scope = rememberCoroutineScope()
    val isIncoming = incomingCall != null
    val localUid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    // Saveable so rotation/process recreation reuses the same Firestore call
    // document instead of creating (and ringing) a second one.
    var callId by rememberSaveable(callSessionKey) { mutableStateOf(incomingCall?.id) }
    var callCreated by rememberSaveable(callSessionKey) { mutableStateOf(false) }
    val outgoingCallId by rememberSaveable(callSessionKey) {
        mutableStateOf(UUID.randomUUID().toString())
    }
    var status by remember { mutableStateOf("ပြင်ဆင်နေသည်…") }
    var error by remember { mutableStateOf("") }
    // Local terminal state (no-answer / connect failure): keep the screen up
    // showing the reason instead of the Firestore observer closing it.
    var localTerminal by rememberSaveable(callSessionKey) { mutableStateOf(false) }
    var callActive by rememberSaveable(callSessionKey) { mutableStateOf(false) }
    var activeSinceMillis by rememberSaveable(callSessionKey) { mutableLongStateOf(0L) }
    var peerJoined by remember { mutableStateOf(false) }
    var reconnecting by remember { mutableStateOf(false) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val callPrefs = remember { context.getSharedPreferences("family_chat_settings", android.content.Context.MODE_PRIVATE) }
    var micEnabled by rememberSaveable(callSessionKey) { mutableStateOf(true) }
    var cameraEnabled by rememberSaveable(callSessionKey) {
        mutableStateOf(mode == "video" && callPrefs.getBoolean("camera_default", true))
    }
    var speakerOn by rememberSaveable(callSessionKey) { mutableStateOf(mode == "video") }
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

    fun applySpeakerRoute(on: Boolean) {
        // Platform audio routing. LiveKit's audio handler may re-select a
        // device on headset hot-plug; the toggle reapplies on demand.
        runCatching {
            val audioManager = context.getSystemService(AudioManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val wantedType = if (on) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                val device = audioManager.availableCommunicationDevices
                    .firstOrNull { it.type == wantedType }
                if (device != null) audioManager.setCommunicationDevice(device)
                else if (!on) audioManager.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = on
            }
        }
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
            // Restart the FGS so it can now claim the camera type legally.
            CallForegroundService.start(context, "video")
            scope.launch {
                runCatching {
                    room?.localParticipant?.setCameraEnabled(true)
                    localVideoTrack = room?.localParticipant
                        ?.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                }
            }
        }
        pendingCameraEnable = false
        if (!permissionsGranted) {
            error = "Call အတွက် Microphone နှင့် လိုအပ်ပါက Camera Permission ပေးပါ။"
            localTerminal = true
            // Do not leave the peer ringing/active when we cannot join.
            val id = callId ?: if (isIncoming) null else outgoingCallId
            if (isIncoming && id != null) {
                repository.updateStatusFireAndForget(id, "rejected", localUid)
                CallNotifications.cancelIncoming(context, id)
            }
        }
    }

    fun endCall() {
        if (closing) return
        closing = true
        // Close the UI immediately; Firestore queues the write offline.
        val id = callId ?: if (isIncoming) null else outgoingCallId
        if (!localTerminal && id != null) {
            repository.updateStatusFireAndForget(id, "ended", localUid)
        }
        CallNotifications.cancelIncoming(context, callId)
        CallForegroundService.stop(context)
        onClose()
    }

    BackHandler { endCall() }

    // Busy signalling + notification cleanup while this screen is up.
    DisposableEffect(Unit) {
        val thisCallId = incomingCall?.id ?: outgoingCallId
        AppForegroundState.inCall = true
        AppForegroundState.activeCallId = thisCallId
        if (isIncoming) CallNotifications.cancelIncoming(context, incomingCall?.id)
        onDispose {
            // Only clear if a newer call screen has not already taken over
            // (rotation disposes the old composition around recreation).
            if (AppForegroundState.activeCallId == thisCallId) {
                AppForegroundState.activeCallId = null
                AppForegroundState.inCall = false
            }
        }
    }

    // Keep the screen on during a video call.
    DisposableEffect(mode) {
        val window = (context as? ComponentActivity)?.window
        if (mode == "video") window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    LaunchedEffect(Unit) {
        if (!permissionsGranted) permissionLauncher.launch(permissions)
    }

    // Caller ring timeout: 45 seconds without an answer ends the call.
    LaunchedEffect(callId, isIncoming) {
        if (isIncoming || callId == null) return@LaunchedEffect
        delay(45_000)
        if (!callActive && !closing && !localTerminal) {
            localTerminal = true
            status = "ဖြေဆိုမှုမရှိပါ"
            repository.updateStatusFireAndForget(callId!!, "ended", localUid)
            CallForegroundService.stop(context)
            room?.disconnect()
            roomConnected = false
        }
    }

    // Call duration ticker once the call is active.
    LaunchedEffect(activeSinceMillis) {
        if (activeSinceMillis <= 0L) return@LaunchedEffect
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(500)
        }
    }

    LaunchedEffect(permissionsGranted, callSessionKey) {
        if (!permissionsGranted || localUid.isBlank() || localTerminal) return@LaunchedEffect
        var createdRoom: Room? = null
        var stage = "prepare_call"
        try {
            CallForegroundService.start(context, mode)
            status = "ပြင်ဆင်နေသည်…"
            val id = if (isIncoming) {
                incomingCall!!.id.also {
                    if (!callCreated) {
                        stage = "accept_call"
                        repository.acceptCall(it)
                        callCreated = true
                    }
                    callId = it
                }
            } else {
                require(localUid == callerId) { "Signed-in account နှင့် Caller မကိုက်ညီပါ။" }
                if (callCreated && callId != null) {
                    callId!!
                } else {
                    stage = "create_call"
                    repository.createOutgoingCall(chatId, callerId, calleeId, mode, outgoingCallId).also {
                        callId = it
                        callCreated = true
                        status = "ခေါ်ဆိုနေသည်…"
                        scope.launch {
                            if (!IncomingCallNotifier.notify(it)) {
                                // The call itself still works when the recipient has the app open.
                            }
                        }
                    }
                }
            }

            status = "ချိတ်ဆက်နေသည်…"
            stage = "fetch_token"
            val credentials = LiveKitTokenRepository.fetch(id)
            val liveRoom = LiveKit.create(appContext = context.applicationContext)
            createdRoom = liveRoom
            room = liveRoom

            status = "ချိတ်ဆက်နေသည်…"
            stage = "connect_room"
            liveRoom.connect(credentials.serverUrl, credentials.participantToken)
            roomConnected = true
            liveRoom.localParticipant.setMicrophoneEnabled(micEnabled)
            if (mode == "video" && cameraEnabled) {
                liveRoom.localParticipant.setCameraEnabled(true)
                localVideoTrack = liveRoom.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
            }
            applySpeakerRoute(speakerOn)
            // Never claim "ချိတ်ဆက်ပြီးပါပြီ" before the callee accepts / joins.
            status = when {
                peerJoined || callActive -> "ချိတ်ဆက်ပြီးပါပြီ"
                isIncoming -> "ချိတ်ဆက်နေသည်…"
                else -> "ခေါ်ဆိုနေသည်…"
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A cancelled Compose effect is not a call failure. Never end the
            // shared Firestore call just because this screen/effect is recreated.
            throw e
        } catch (e: Exception) {
            error = (e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName) +
                " [stage: " + stage + "]"
            roomConnected = false
            status = "ချိတ်ဆက်၍မရပါ"
            localTerminal = true
            // End/reject the shared call so the peer is not left ringing or
            // active; the local error stays visible until the user closes.
            val id = callId ?: if (isIncoming) incomingCall?.id else outgoingCallId
            if (id != null) {
                val terminalStatus = if (isIncoming && !callCreated) "rejected" else "ended"
                repository.updateStatusFireAndForget(id, terminalStatus, localUid)
            }
            CallNotifications.cancelIncoming(context, callId)
            createdRoom?.disconnect()
            createdRoom?.release()
            room = null
            CallForegroundService.stop(context)
        }
    }

    // LiveKit room events, collected for the lifetime of the current room.
    LaunchedEffect(room) {
        val currentRoom = room ?: return@LaunchedEffect
        currentRoom.events.collect { event ->
            when (event) {
                is RoomEvent.TrackSubscribed -> {
                    if (event.track is VideoTrack) remoteVideoTrack = event.track as VideoTrack
                }
                is RoomEvent.TrackUnsubscribed -> {
                    if (event.track == remoteVideoTrack) remoteVideoTrack = null
                }
                is RoomEvent.ParticipantConnected -> {
                    peerJoined = true
                    if (!callActive) {
                        callActive = true
                        if (activeSinceMillis <= 0L) activeSinceMillis = System.currentTimeMillis()
                    }
                    if (!localTerminal) status = "ချိတ်ဆက်ပြီးပါပြီ"
                }
                is RoomEvent.ParticipantDisconnected -> {
                    // Peer left an established call: end and close. Ignore
                    // disconnects before the peer ever joined (reconnect
                    // replays can also surface these).
                    if ((peerJoined || callActive) && !closing && !localTerminal) {
                        peerJoined = false
                        status = "ပြန်လည်ချိတ်ဆက်နေသည်…"
                        // A full LiveKit reconnect replays ParticipantDisconnected
                        // for everyone before Reconnecting/Reconnected, so wait
                        // briefly and only close if the peer does not return.
                        // (A real hang-up also ends the Firestore call, which
                        // closes this screen immediately via the observer.)
                        scope.launch {
                            delay(6_000)
                            if (!peerJoined && !closing && !localTerminal) {
                                status = "ခေါ်ဆိုမှု ပြီးဆုံးပြီ"
                                closing = true
                                callId?.let { repository.updateStatusFireAndForget(it, "ended", localUid) }
                                CallForegroundService.stop(context)
                                onClose()
                            }
                        }
                    }
                }
                is RoomEvent.Reconnecting -> {
                    reconnecting = true
                    if (!localTerminal) status = "ပြန်လည်ချိတ်ဆက်နေသည်…"
                }
                is RoomEvent.Reconnected -> {
                    reconnecting = false
                    if (!localTerminal) {
                        status = if (peerJoined || callActive) "ချိတ်ဆက်ပြီးပါပြီ"
                        else if (isIncoming) "ချိတ်ဆက်နေသည်…" else "ခေါ်ဆိုနေသည်…"
                    }
                }
                is RoomEvent.Disconnected -> {
                    roomConnected = false
                    if (!closing && !localTerminal) {
                        // Unexpected drop: end the shared call, keep the
                        // reason visible instead of vanishing silently.
                        localTerminal = true
                        status = "ချိတ်ဆက်မှု ပြတ်တောက်သွားသည်"
                        callId?.let { repository.updateStatusFireAndForget(it, "ended", localUid) }
                        CallForegroundService.stop(context)
                    }
                }
                else -> Unit
            }
        }
    }

    LaunchedEffect(callId) {
        val id = callId ?: return@LaunchedEffect
        repository.observeCall(id).collect { call ->
            when (call?.status) {
                "active" -> {
                    if (!callActive) {
                        callActive = true
                        if (activeSinceMillis <= 0L) activeSinceMillis = System.currentTimeMillis()
                    }
                    if (roomConnected && !localTerminal && !reconnecting) status = "ချိတ်ဆက်ပြီးပါပြီ"
                }
                "rejected" -> {
                    if (!closing && !localTerminal) {
                        status = "ငြင်းပယ်လိုက်သည်"
                        closing = true
                        CallForegroundService.stop(context)
                        onClose()
                    }
                }
                "ended" -> {
                    if (!closing && !localTerminal) {
                        status = "ခေါ်ဆိုမှု ပြီးဆုံးပြီ"
                        closing = true
                        CallForegroundService.stop(context)
                        onClose()
                    }
                }
            }
        }
    }

    val currentRoom by rememberUpdatedState(room)
    DisposableEffect(Unit) {
        onDispose {
            currentRoom?.disconnect()
            currentRoom?.release()
            CallForegroundService.stop(context)
            runCatching {
                val audioManager = context.getSystemService(AudioManager::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    audioManager?.clearCommunicationDevice()
                } else {
                    @Suppress("DEPRECATION")
                    audioManager?.isSpeakerphoneOn = false
                }
            }
        }
    }

    val durationText = if (callActive && activeSinceMillis > 0L) {
        val totalSeconds = ((nowMillis - activeSinceMillis) / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%02d:%02d".format(minutes, seconds)
    } else ""

    val callGold = Color(0xFFE3B341)
    val callMutedText = Color(0xFFB7C7D9)
    val displayStatus = if (durationText.isNotBlank() && status == "ချိတ်ဆက်ပြီးပါပြီ") {
        "ချိတ်ဆက်ပြီးပါပြီ · $durationText"
    } else {
        status
    }

    Surface(Modifier.fillMaxSize(), color = Color(0xFF0C1622)) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            // Landscape (rotated video call): compact header/avatar so the
            // video area and controls always fit without scrolling.
            val isLandscape = maxWidth > maxHeight
            Column(
                Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = if (isLandscape) 12.dp else 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (mode == "video") "Video ခေါ်ဆိုမှု" else "အသံ ခေါ်ဆိုမှု",
                        color = callGold,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (peerName.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            peerName,
                            color = Color.White,
                            style = if (isLandscape) MaterialTheme.typography.headlineSmall
                            else MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(displayStatus, color = callMutedText, style = MaterialTheme.typography.bodyMedium)
                    if (error.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(error, color = Color(0xFFFF8A80), style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (mode == "video" && room != null && remoteVideoTrack != null) {
                    Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)) {
                        LiveKitVideoSurface(
                            room = room!!,
                            track = remoteVideoTrack,
                            modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.large)
                        )
                        if (localVideoTrack != null) {
                            LiveKitVideoSurface(
                                room = room!!,
                                track = localVideoTrack,
                                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp)
                                    .size(
                                        width = if (isLandscape) 84.dp else 112.dp,
                                        height = if (isLandscape) 112.dp else 160.dp
                                    )
                                    .clip(MaterialTheme.shapes.medium)
                                    .border(1.dp, callGold.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
                            )
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(vertical = 12.dp)
                    ) {
                        val avatarSize = if (isLandscape) 72.dp else 160.dp
                        if (peerPhotoUrl.isNotBlank()) {
                            AsyncImage(
                                model = peerPhotoUrl,
                                contentDescription = peerName.ifBlank { "ခေါ်ဆိုနေသူ" },
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(avatarSize).clip(CircleShape)
                                    .border(3.dp, callGold, CircleShape)
                            )
                        } else {
                            Box(
                                Modifier.size(avatarSize).clip(CircleShape)
                                    .background(Color(0xFF24415E))
                                    .border(3.dp, callGold, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    peerName.trim().take(1).uppercase().ifBlank { "?" },
                                    color = Color.White,
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        if (mode == "video") {
                            Spacer(Modifier.height(12.dp))
                            Text("Video ကို စောင့်နေသည်…", color = callMutedText)
                        }
                    }
                }
                if (localTerminal) {
                    Button(
                        onClick = { endCall() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                    ) {
                        Text("ပိတ်ရန်")
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        CallControlButton(
                            label = if (micEnabled) "အသံပိတ်ရန်" else "အသံဖွင့်ရန်",
                            icon = if (micEnabled) Icons.Default.Mic else Icons.Default.MicOff,
                            containerColor = if (micEnabled) Color(0xFF34465C) else Color(0xFF8C1D18),
                            onClick = {
                                micEnabled = !micEnabled
                                scope.launch {
                                    runCatching { room?.localParticipant?.setMicrophoneEnabled(micEnabled) }
                                }
                            }
                        )
                        CallControlButton(
                            label = "စပီကာ",
                            icon = if (speakerOn) Icons.Default.VolumeUp else Icons.Default.VolumeDown,
                            containerColor = if (speakerOn) callGold else Color(0xFF34465C),
                            contentColor = if (speakerOn) Color(0xFF17324D) else Color.White,
                            onClick = {
                                speakerOn = !speakerOn
                                applySpeakerRoute(speakerOn)
                            }
                        )
                        if (mode == "video") {
                            CallControlButton(
                                label = if (cameraEnabled) "ကင်မရာပိတ်ရန်" else "ကင်မရာဖွင့်ရန်",
                                icon = if (cameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                containerColor = if (cameraEnabled) Color(0xFF34465C) else Color(0xFF8C1D18),
                                onClick = {
                                    // Works before connecting too: the state is
                                    // applied when the room joins.
                                    if (!cameraEnabled && !cameraPermissionGranted) {
                                        pendingCameraEnable = true
                                        permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                                    } else {
                                        cameraEnabled = !cameraEnabled
                                        if (cameraEnabled) CallForegroundService.start(context, "video")
                                        scope.launch {
                                            runCatching {
                                                room?.localParticipant?.setCameraEnabled(cameraEnabled)
                                                localVideoTrack = if (cameraEnabled) {
                                                    room?.localParticipant
                                                        ?.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
                                                } else null
                                            }
                                        }
                                    }
                                }
                            )
                        }
                        CallControlButton(
                            label = "ချရန်",
                            icon = Icons.Default.CallEnd,
                            containerColor = Color(0xFFCC3344),
                            onClick = { endCall() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CallControlButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    containerColor: Color,
    contentColor: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(70.dp)
    ) {
        FilledIconButton(
            onClick = onClick,
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = containerColor,
                contentColor = contentColor
            )
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            color = Color(0xFFD7E2EE),
            style = MaterialTheme.typography.labelSmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            maxLines = 2
        )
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
