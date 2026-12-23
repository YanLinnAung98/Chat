package com.yan.familychat

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.FlipCameraAndroid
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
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
    var noiseCancelOn by rememberSaveable(callSessionKey) {
        mutableStateOf(callPrefs.getBoolean("noise_cancel", true))
    }
    var cameraEnabled by rememberSaveable(callSessionKey) {
        mutableStateOf(mode == "video" && callPrefs.getBoolean("camera_default", true))
    }
    var speakerOn by rememberSaveable(callSessionKey) {
        mutableStateOf(
            when (callPrefs.getString("speaker_default", "auto")) {
                "speaker" -> true
                "earpiece" -> false
                else -> mode == "video"
            }
        )
    }
    // Reuse the process-level engine across rotation so the peer
    // connection (and the call) survives activity recreation.
    val existingEngine = ActiveCallSession.engine
        ?.takeIf { ActiveCallSession.callId == (incomingCall?.id ?: callId) }
    var engine by remember { mutableStateOf<WebRtcCallEngine?>(existingEngine) }
    var remoteVideoTrack by remember {
        mutableStateOf<VideoTrack?>(existingEngine?.remoteVideoTrack)
    }
    var localVideoTrack by remember {
        mutableStateOf<VideoTrack?>(existingEngine?.localVideoTrack)
    }
    var localMirror by remember { mutableStateOf(existingEngine?.localMirror ?: true) }
    var mediaConnected by remember { mutableStateOf(existingEngine?.isConnected == true) }
    var turnConfigured by remember { mutableStateOf<Boolean?>(null) }
    var closing by remember { mutableStateOf(false) }
    // Call tones fire at most once per call screen, whichever path ends it.
    var endedTonePlayed by remember { mutableStateOf(false) }
    var errorTonePlayed by remember { mutableStateOf(false) }
    fun playEndedToneOnce() {
        if (!endedTonePlayed && !errorTonePlayed) {
            endedTonePlayed = true
            AppSounds.playCallEnded(context)
        }
    }
    fun playErrorToneOnce() {
        if (!errorTonePlayed) {
            errorTonePlayed = true
            AppSounds.playError(context, callRelated = true)
        }
    }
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
        // Platform audio routing for the WebRTC audio device module; the
        // toggle reapplies on demand (e.g. after headset hot-plug).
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

    var audioFocusRequest by remember { mutableStateOf<AudioFocusRequest?>(null) }
    fun requestCallAudioFocus() {
        runCatching {
            val audioManager = context.getSystemService(AudioManager::class.java) ?: return
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                audioFocusRequest = request
                audioManager.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    null, AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
            }
        }
    }
    fun releaseCallAudioFocus() {
        runCatching {
            val audioManager = context.getSystemService(AudioManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(null)
            }
            audioFocusRequest = null
            audioManager.mode = AudioManager.MODE_NORMAL
        }
    }
    fun closeEngine() {
        val current = engine
        engine = null
        mediaConnected = false
        remoteVideoTrack = null
        localVideoTrack = null
        current?.listener = null
        current?.close()
        releaseCallAudioFocus()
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
            engine?.setCameraEnabled(true, cameraPermissionGranted = true)
        }
        pendingCameraEnable = false
        if (!permissionsGranted) {
            playErrorToneOnce()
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
        AppSounds.stopLoop(context)
        playEndedToneOnce()
        // Close the UI immediately; Firestore queues the write offline.
        val id = callId ?: if (isIncoming) null else outgoingCallId
        if (!localTerminal && id != null) {
            repository.updateStatusFireAndForget(id, "ended", localUid)
        }
        CallNotifications.cancelIncoming(context, callId)
        closeEngine()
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

    // Keep the screen on during a video call, and during audio calls too
    // when the user enabled that in Settings.
    val keepScreenOn = mode == "video" || callPrefs.getBoolean("keep_screen_on_call", false)
    DisposableEffect(keepScreenOn) {
        val window = (context as? ComponentActivity)?.window
        if (keepScreenOn) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    // Outgoing ringback: loops while the callee's phone is ringing, stops
    // the moment the call connects, errors, times out, or this screen goes
    // away. Incoming calls never play ringback.
    LaunchedEffect(isIncoming, callCreated, callActive, localTerminal, closing) {
        if (!isIncoming && callCreated && !callActive && !localTerminal && !closing) {
            applySpeakerRoute(speakerOn)
            AppSounds.startRingback(context, outgoingCallId)
        } else if (!isIncoming) {
            AppSounds.stopLoopForCall(context, outgoingCallId)
        }
    }

    // Connected tone exactly when media actually connects (not on
    // rotation restore, where media was already connected, and not merely
    // when the callee taps accept but ICE has not connected yet).
    var wasMediaConnected by remember { mutableStateOf(mediaConnected) }
    LaunchedEffect(mediaConnected) {
        if (mediaConnected && !wasMediaConnected) {
            AppSounds.stopLoop(context)
            AppSounds.playCallConnected(context)
        }
        wasMediaConnected = mediaConnected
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
            AppSounds.stopLoop(context)
            playEndedToneOnce()
            status = "ဖြေဆိုမှုမရှိပါ"
            repository.updateStatusFireAndForget(callId!!, "ended", localUid)
            CallForegroundService.stop(context)
            closeEngine()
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

    // Terminal media failure: keep the reason visible, end the shared
    // Firestore call so the peer is not left ringing/active.
    fun failCall(stage: String, message: String) {
        if (closing || localTerminal) return
        AppSounds.stopLoop(context)
        playErrorToneOnce()
        error = "$message [stage: $stage]"
        status = "ချိတ်ဆက်၍မရပါ"
        localTerminal = true
        val id = callId ?: if (isIncoming) incomingCall?.id else outgoingCallId
        if (id != null) {
            val terminalStatus = if (isIncoming && !callCreated) "rejected" else "ended"
            repository.updateStatusFireAndForget(id, terminalStatus, localUid)
        }
        CallNotifications.cancelIncoming(context, callId)
        closeEngine()
        CallForegroundService.stop(context)
    }

    fun attachEngineListener(eng: WebRtcCallEngine) {
        eng.listener = object : WebRtcCallEngine.Listener {
            override fun onIceState(state: String) {
                when (state) {
                    "connected" -> {
                        mediaConnected = true
                        peerJoined = true
                        reconnecting = false
                        AppSounds.stopLoop(context)
                        if (!callActive) {
                            callActive = true
                            if (activeSinceMillis <= 0L) {
                                activeSinceMillis = System.currentTimeMillis()
                            }
                        }
                        if (!localTerminal) status = "ချိတ်ဆက်ပြီးပါပြီ"
                    }
                    "connecting" -> {
                        if (!localTerminal && callActive) status = "ချိတ်ဆက်နေသည်…"
                    }
                    "disconnected", "failed" -> {
                        mediaConnected = false
                        if (!closing && !localTerminal && (peerJoined || callActive)) {
                            reconnecting = true
                            status = "ပြန်လည်ချိတ်ဆက်နေသည်…"
                        }
                    }
                    "closed" -> mediaConnected = false
                }
            }
            override fun onRemoteVideoTrack(track: VideoTrack?) {
                remoteVideoTrack = track
            }
            override fun onLocalVideoTrack(track: VideoTrack?, mirror: Boolean) {
                localVideoTrack = track
                localMirror = mirror
            }
            override fun onError(stage: String, message: String) {
                failCall(stage, message)
            }
        }
    }

    LaunchedEffect(permissionsGranted, callSessionKey) {
        if (!permissionsGranted || localUid.isBlank() || localTerminal) return@LaunchedEffect
        var stage = "prepare_call"
        try {
            // Old-version caller: no transport marker means their app
            // speaks LiveKit and can never join this WebRTC call. Reject
            // gracefully with an update message instead of hanging.
            if (isIncoming && incomingCall!!.transport != "webrtc-v1" && engine == null) {
                stage = "peer_version"
                throw IllegalStateException(
                    "တစ်ဖက်က app version အဟောင်း သုံးနေသည် (သို့) Firebase rules အသစ် " +
                        "publish မလုပ်ရသေးပါ။ နှစ်ဖက်လုံး v0.6.0 သို့ update လုပ်ပြီး ပြန်ခေါ်ပါ။"
                )
            }
            CallForegroundService.start(context, mode)
            requestCallAudioFocus()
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

            // Rotation restore: the engine survived in the process holder.
            val surviving = ActiveCallSession.engine
                ?.takeIf { ActiveCallSession.callId == id }
            if (surviving != null) {
                engine = surviving
                attachEngineListener(surviving)
                remoteVideoTrack = surviving.remoteVideoTrack
                localVideoTrack = surviving.localVideoTrack
                localMirror = surviving.localMirror
                mediaConnected = surviving.isConnected
                applySpeakerRoute(speakerOn)
                if (!localTerminal) status = when {
                    mediaConnected -> "ချိတ်ဆက်ပြီးပါပြီ"
                    isIncoming -> "ချိတ်ဆက်နေသည်…"
                    callActive -> "ချိတ်ဆက်နေသည်…"
                    else -> "ခေါ်ဆိုနေသည်…"
                }
                return@LaunchedEffect
            }

            status = "ချိတ်ဆက်နေသည်…"
            stage = "fetch_ice"
            val iceConfig = IceServerRepository.fetch(id)
            turnConfigured = iceConfig.turnConfigured
            val eng = WebRtcCallEngine(
                context = context.applicationContext,
                callId = id,
                localUid = localUid,
                isCaller = !isIncoming,
                mode = mode,
                initialNoiseCancelEnabled = noiseCancelOn
            )
            engine = eng
            ActiveCallSession.callId = id
            ActiveCallSession.engine = eng
            attachEngineListener(eng)
            stage = "connect_webrtc"
            eng.start(
                iceConfig = iceConfig,
                micEnabled = micEnabled,
                cameraEnabled = cameraEnabled,
                cameraPermissionGranted = cameraPermissionGranted
            )
            localVideoTrack = if (cameraEnabled) eng.localVideoTrack else null
            applySpeakerRoute(speakerOn)
            // Never claim "ချိတ်ဆက်ပြီးပါပြီ" before ICE actually connects.
            if (!localTerminal) status = when {
                mediaConnected -> "ချိတ်ဆက်ပြီးပါပြီ"
                isIncoming -> "ချိတ်ဆက်နေသည်…"
                callActive -> "ချိတ်ဆက်နေသည်…"
                else -> "ခေါ်ဆိုနေသည်…"
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            // A cancelled Compose effect is not a call failure. Never end the
            // shared Firestore call just because this screen/effect is recreated.
            throw e
        } catch (e: Exception) {
            failCall(
                stage,
                e.localizedMessage?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            )
        }
    }

    // Accepted but media never connects (old-version callee, unpublished
    // signaling rules, or strict NAT without TURN): fail with a clear
    // reason instead of spinning forever.
    LaunchedEffect(callActive, mediaConnected, localTerminal) {
        if (!callActive || mediaConnected || localTerminal || closing) return@LaunchedEffect
        delay(25_000)
        if (callActive && !mediaConnected && !localTerminal && !closing) {
            val hint = if (turnConfigured == false) {
                "TURN relay မရှိသေးပါ — Cloudflare TURN key secrets ထည့်ရန် လိုနိုင်သည်။"
            } else {
                "တစ်ဖက် app version (v0.6.0) နှင့် အင်တာနက် စစ်ပေးပါ။"
            }
            failCall("ice_connect", "အသံ/ရုပ် ချိတ်ဆက်၍ မရပါ။ $hint")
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
                    if (mediaConnected && !localTerminal && !reconnecting) status = "ချိတ်ဆက်ပြီးပါပြီ"
                    else if (!localTerminal && !reconnecting) status = "ချိတ်ဆက်နေသည်…"
                }
                "rejected" -> {
                    if (!closing && !localTerminal) {
                        status = "ငြင်းပယ်လိုက်သည်"
                        closing = true
                        AppSounds.stopLoop(context)
                        playEndedToneOnce()
                        closeEngine()
                        CallForegroundService.stop(context)
                        onClose()
                    }
                }
                "ended" -> {
                    if (!closing && !localTerminal) {
                        status = "ခေါ်ဆိုမှု ပြီးဆုံးပြီ"
                        closing = true
                        AppSounds.stopLoop(context)
                        playEndedToneOnce()
                        closeEngine()
                        CallForegroundService.stop(context)
                        onClose()
                    }
                }
            }
        }
    }

    val currentEngine by rememberUpdatedState(engine)
    val currentlyClosing by rememberUpdatedState(closing)
    DisposableEffect(Unit) {
        onDispose {
            AppSounds.stopLoop(context)
            if (currentlyClosing) {
                // Real hang-up: tear the peer connection down. Rotation
                // also disposes, but closing is false then and the engine
                // survives in ActiveCallSession for the recreated screen.
                currentEngine?.listener = null
                currentEngine?.close()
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
            } else {
                currentEngine?.listener = null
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
                if (mode == "video" && (remoteVideoTrack != null || localVideoTrack != null)) {
                    Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp)) {
                        // Remote full-screen; before it arrives, local
                        // preview full-screen so the caller can frame
                        // themselves while ringing.
                        WebRtcVideoSurface(
                            track = remoteVideoTrack ?: localVideoTrack,
                            mirror = remoteVideoTrack == null && localMirror,
                            modifier = Modifier.fillMaxSize().clip(MaterialTheme.shapes.large)
                        )
                        if (remoteVideoTrack != null && localVideoTrack != null) {
                            WebRtcVideoSurface(
                                track = localVideoTrack,
                                mirror = localMirror,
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
                        // Ringing pulse: expanding gold ring + gentle avatar
                        // breathing while waiting to connect; still once the
                        // call is active (no judder, transform-only).
                        val ringing = !callActive && !localTerminal
                        val pulse = rememberInfiniteTransition(label = "call-avatar-pulse")
                        val ringScale by pulse.animateFloat(
                            initialValue = 1f,
                            targetValue = 1.38f,
                            animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
                            label = "ring-scale"
                        )
                        val ringAlpha by pulse.animateFloat(
                            initialValue = 0.35f,
                            targetValue = 0f,
                            animationSpec = infiniteRepeatable(tween(1400), RepeatMode.Restart),
                            label = "ring-alpha"
                        )
                        val avatarScale by pulse.animateFloat(
                            initialValue = 1f,
                            targetValue = 1.045f,
                            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
                            label = "avatar-scale"
                        )
                        Box(contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.size(avatarSize)
                                    .graphicsLayer(
                                        scaleX = if (ringing) ringScale else 1f,
                                        scaleY = if (ringing) ringScale else 1f
                                    )
                                    .alpha(if (ringing) ringAlpha else 0f)
                                    .clip(CircleShape)
                                    .background(callGold)
                            )
                            Box(
                                Modifier.graphicsLayer(
                                    scaleX = if (ringing) avatarScale else 1f,
                                    scaleY = if (ringing) avatarScale else 1f
                                )
                            ) {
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
                    // Quick noise-cancel toggle (also in Settings). Swaps
                    // the audio track live; the call is not dropped.
                    if (noiseCancelOn) {
                        Button(
                            onClick = {
                                if (engine?.setNoiseCancelEnabled(false) ?: true) {
                                    noiseCancelOn = false
                                    callPrefs.edit().putBoolean("noise_cancel", false).apply()
                                }
                            },
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) { Text("🎚 Noise cancel ဖွင့်ထား") }
                    } else {
                        OutlinedButton(
                            onClick = {
                                if (engine?.setNoiseCancelEnabled(true) ?: true) {
                                    noiseCancelOn = true
                                    callPrefs.edit().putBoolean("noise_cancel", true).apply()
                                }
                            },
                            modifier = Modifier.heightIn(min = 44.dp)
                        ) { Text("🎚 Noise cancel ပိတ်ထား") }
                    }
                    Spacer(Modifier.height(10.dp))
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
                                engine?.setMicEnabled(micEnabled)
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
                                    // Works before connecting too: the state
                                    // is applied when the engine starts.
                                    if (!cameraEnabled && !cameraPermissionGranted) {
                                        pendingCameraEnable = true
                                        permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA))
                                    } else {
                                        cameraEnabled = !cameraEnabled
                                        if (cameraEnabled) CallForegroundService.start(context, "video")
                                        engine?.setCameraEnabled(
                                            cameraEnabled, cameraPermissionGranted
                                        )
                                        if (!cameraEnabled) localVideoTrack = null
                                        else if (localVideoTrack == null) {
                                            localVideoTrack = engine?.localVideoTrack
                                        }
                                    }
                                }
                            )
                            CallControlButton(
                                label = "ကင်မရာလှည့်",
                                icon = Icons.Default.FlipCameraAndroid,
                                containerColor = Color(0xFF34465C),
                                onClick = { engine?.switchCamera() }
                            )
                        }
                        CallControlButton(
                            label = "ချရန်",
                            icon = Icons.Default.CallEnd,
                            containerColor = Color(0xFFCC3344),
                            playTap = false,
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
    playTap: Boolean = true,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(64.dp)
    ) {
        FilledIconButton(
            onClick = {
                if (playTap) AppSounds.playTap(context)
                onClick()
            },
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
private fun WebRtcVideoSurface(
    track: VideoTrack?,
    mirror: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val renderer = remember { SurfaceViewRenderer(context) }
    DisposableEffect(renderer) {
        renderer.init(WebRtcCallEngine.eglBase.eglBaseContext, null)
        renderer.setEnableHardwareScaler(true)
        renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        onDispose { renderer.release() }
    }
    DisposableEffect(track, renderer) {
        track?.addSink(renderer)
        onDispose { track?.removeSink(renderer) }
    }
    SideEffect { renderer.setMirror(mirror) }
    AndroidView(factory = { renderer }, modifier = modifier.background(Color(0xFF26384D)))
}
