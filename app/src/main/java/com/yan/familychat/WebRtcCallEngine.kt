package com.yan.familychat

import android.content.Context
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Process-level holder so the peer connection survives rotation (the
 * activity/composition is recreated, the process is not). The call screen
 * reattaches its listener to the same engine instead of renegotiating.
 */
object ActiveCallSession {
    @Volatile var callId: String? = null
    @Volatile var engine: WebRtcCallEngine? = null

    fun clear(engine: WebRtcCallEngine) {
        if (this.engine === engine) {
            this.engine = null
            callId = null
        }
    }
}

/**
 * One-to-one WebRTC media engine with Firestore signaling.
 *
 * Signaling layout (rules: participants only, size-bounded):
 *   calls/{callId}/signaling/offer   {from, sdp, epoch, createdAt}   (caller)
 *   calls/{callId}/signaling/answer  {from, sdp, epoch, answerId, createdAt} (callee)
 *   calls/{callId}/candidates/{id}   {from, epoch, candidate, sdpMid, sdpMLineIndex, createdAt}
 *
 * Epoch increments whenever the caller renegotiates (ICE restart, process
 * recreation). Candidates carry the epoch they belong to; stale-epoch
 * candidates are ignored. If the callee recreates and answers again with
 * a new answerId, the caller renegotiates with a fresh epoch, which
 * converges both sides without glare (only the caller ever offers).
 *
 * Media is peer-to-peer; Cloudflare TURN relays only when ICE cannot find
 * a direct path. No LiveKit Cloud is involved, so calls work without VPN
 * wherever Firestore/FCM already work.
 */
class WebRtcCallEngine(
    context: Context,
    private val callId: String,
    private val localUid: String,
    private val isCaller: Boolean,
    private val mode: String,
    initialNoiseCancelEnabled: Boolean = true
) {
    /**
     * Noise-cancel toggle (Settings / call screen). Controls the WebRTC
     * audio-processing module (noise suppression, auto gain, high-pass,
     * typing-noise detection). Echo cancellation and the phone's hardware
     * AEC/NS stay on always. Note: org.webrtc exposes no public hook to
     * inject an external denoiser (e.g. RNNoise) into the capture path --
     * SamplesReadyCallback only receives a copy after native processing --
     * so this is hardware + WebRTC APM, not a neural denoiser.
     */
    @Volatile var noiseCancelEnabled: Boolean = initialNoiseCancelEnabled
        private set
    @Volatile private var micEnabledState: Boolean = true
    interface Listener {
        /** connecting / connected / disconnected / failed / closed */
        fun onIceState(state: String)
        fun onRemoteVideoTrack(track: VideoTrack?)
        fun onLocalVideoTrack(track: VideoTrack?, mirror: Boolean)
        /** Terminal media failure; [stage] is a stable diagnostic tag. */
        fun onError(stage: String, message: String)
    }

    @Volatile var listener: Listener? = null

    private val appContext = context.applicationContext
    private val db = FirebaseFirestore.getInstance()
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var capturing = false
    private var frontCamera = true

    private val registrations = mutableListOf<ListenerRegistration>()
    @Volatile private var closed = false
    @Volatile var isConnected = false
        private set
    @Volatile var remoteVideoTrack: VideoTrack? = null
        private set
    val localVideoTrack: VideoTrack? get() = videoTrack
    val localMirror: Boolean get() = frontCamera

    private var epoch = 1
    private var remoteEpoch = 0
    private var appliedAnswerId: String? = null
    private var hasRemoteDescription = false
    private val pendingCandidates = mutableListOf<Pair<Int, IceCandidate>>()
    private val seenCandidateIds = mutableSetOf<String>()
    private var iceRestartAttempts = 0
    private var renegotiating = false
    private var answeringEpoch = 0

    companion object {
        // Shared for the process lifetime: renderers and capturers must use
        // one EGL context, and releasing it while a renderer still exists
        // crashes. It is small and intentionally never released.
        val eglBase: EglBase by lazy { EglBase.create() }
        @Volatile private var factoryInitialized = false

        private fun ensureFactoryInitialized(context: Context) {
            if (factoryInitialized) return
            synchronized(this) {
                if (!factoryInitialized) {
                    PeerConnectionFactory.initialize(
                        PeerConnectionFactory.InitializationOptions.builder(context)
                            .createInitializationOptions()
                    )
                    factoryInitialized = true
                }
            }
        }
    }

    private fun callRef() = db.collection("calls").document(callId)

    private fun signalingError(e: Exception): Exception =
        if (e is FirebaseFirestoreException &&
            e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
        ) {
            IllegalStateException(
                "Call signaling ခွင့်ပြုချက် မရပါ။ Firebase Console မှာ Firestore rules အသစ် " +
                    "publish လုပ်ပြီးပြီလား စစ်ပေးပါ။ [stage: signaling_permission]"
            )
        } else e

    /**
     * Build the peer connection, capture local media and start signaling.
     * Caller: writes the offer before returning. Callee: listens for the
     * offer and answers when it arrives (the caller may still be writing).
     */
    suspend fun start(
        iceConfig: IceConfig,
        micEnabled: Boolean,
        cameraEnabled: Boolean,
        cameraPermissionGranted: Boolean
    ) {
        ensureFactoryInitialized(appContext)
        val adm = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        audioDeviceModule = adm
        val pcFactory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(
                DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
            )
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
        factory = pcFactory

        val config = PeerConnection.RTCConfiguration(iceConfig.servers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy =
                PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            iceTransportsType = PeerConnection.IceTransportsType.ALL
        }
        val pc = pcFactory.createPeerConnection(config, observer)
            ?: throw IllegalStateException("WebRTC peer connection ဖန်တီး၍ မရပါ။")
        peerConnection = pc

        val aSource = pcFactory.createAudioSource(audioConstraints(noiseCancelEnabled))
        audioSource = aSource
        val aTrack = pcFactory.createAudioTrack("audio0", aSource)
        micEnabledState = micEnabled
        aTrack.setEnabled(micEnabled)
        audioTrack = aTrack
        pc.addTrack(aTrack, listOf("stream0"))

        if (mode == "video") {
            val vSource = pcFactory.createVideoSource(false)
            videoSource = vSource
            val vTrack = pcFactory.createVideoTrack("video0", vSource)
            vTrack.setEnabled(cameraEnabled)
            videoTrack = vTrack
            pc.addTrack(vTrack, listOf("stream0"))
            setupCapturer(vSource)
            if (cameraEnabled && cameraPermissionGranted) startCapturing()
            listener?.onLocalVideoTrack(vTrack, frontCamera)
        }

        listenForCandidates()
        if (isCaller) {
            // Continue the epoch sequence if a previous process/session
            // already offered, so the callee treats this as renegotiation.
            val existing = try {
                callRef().collection("signaling").document("offer").get().await()
            } catch (e: Exception) {
                throw signalingError(e)
            }
            epoch = ((existing.getLong("epoch") ?: 0L).toInt() + 1).coerceAtLeast(1)
            listenForAnswer()
            createAndSendOffer(iceRestart = epoch > 1)
        } else {
            listenForOffer()
        }
    }

    private fun setupCapturer(vSource: VideoSource) {
        runCatching {
            val enumerator = Camera2Enumerator(appContext)
            val names = enumerator.deviceNames.toList()
            val chosen = names.firstOrNull { enumerator.isFrontFacing(it) }
                ?: names.firstOrNull()
                ?: return
            frontCamera = enumerator.isFrontFacing(chosen)
            val cam = enumerator.createCapturer(chosen, null) ?: return
            val helper = SurfaceTextureHelper.create("CaptureThread", eglBase.eglBaseContext)
            surfaceTextureHelper = helper
            cam.initialize(helper, appContext, vSource.capturerObserver)
            capturer = cam
        }
    }

    private fun startCapturing() {
        if (capturing) return
        runCatching {
            capturer?.startCapture(1280, 720, 30)
            capturing = true
        }
    }

    private fun stopCapturing() {
        if (!capturing) return
        runCatching { capturer?.stopCapture() }
        capturing = false
    }

    fun setMicEnabled(enabled: Boolean) {
        micEnabledState = enabled
        runCatching { audioTrack?.setEnabled(enabled) }
    }

    private fun audioConstraints(noiseCancel: Boolean): MediaConstraints =
        MediaConstraints().apply {
            fun opt(key: String, value: Boolean) =
                optional.add(MediaConstraints.KeyValuePair(key, value.toString()))
            // Echo cancellation always on (design point 1).
            opt("googEchoCancellation", true)
            opt("googEchoCancellation2", true)
            opt("googDAEchoCancellation", true)
            // Noise-cancel toggle: suppression + gain + high-pass. Turning
            // it off keeps music / ambient sound intact when sharing.
            opt("googNoiseSuppression", noiseCancel)
            opt("googNoiseSuppression2", noiseCancel)
            opt("googAutoGainControl", noiseCancel)
            opt("googAutoGainControl2", noiseCancel)
            opt("googHighpassFilter", noiseCancel)
            opt("googTypingNoiseDetection", noiseCancel)
        }

    /**
     * Toggle noise cancel mid-call without dropping it: build a fresh
     * audio source/track with the new APM constraints and swap it into
     * the existing sender (same kind, so no renegotiation). Returns
     * false if the swap was refused; the old track keeps running then.
     */
    fun setNoiseCancelEnabled(enabled: Boolean): Boolean {
        if (enabled == noiseCancelEnabled) return true
        val pcFactory = factory
        val pc = peerConnection
        if (pcFactory == null || pc == null) {
            noiseCancelEnabled = enabled
            return true
        }
        val newSource = pcFactory.createAudioSource(audioConstraints(enabled))
        val newTrack = pcFactory.createAudioTrack("audio0", newSource)
        newTrack.setEnabled(micEnabledState)
        val sender = pc.senders.firstOrNull { it.track()?.kind() == "audio" }
        val swapped = sender != null && runCatching {
            sender.replaceTrack(newTrack, false)
        }.getOrDefault(false)
        if (!swapped) {
            runCatching { newTrack.dispose() }
            runCatching { newSource.dispose() }
            return false
        }
        val oldTrack = audioTrack
        val oldSource = audioSource
        audioTrack = newTrack
        audioSource = newSource
        noiseCancelEnabled = enabled
        runCatching { oldTrack?.dispose() }
        runCatching { oldSource?.dispose() }
        return true
    }

    /** Returns false when there is no video track to toggle (audio call). */
    fun setCameraEnabled(enabled: Boolean, cameraPermissionGranted: Boolean): Boolean {
        val track = videoTrack ?: return false
        runCatching { track.setEnabled(enabled) }
        if (enabled && cameraPermissionGranted) startCapturing() else if (!enabled) stopCapturing()
        listener?.onLocalVideoTrack(if (enabled) track else null, frontCamera)
        return true
    }

    fun switchCamera() {
        val cam = capturer ?: return
        runCatching {
            cam.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                    frontCamera = isFrontCamera
                    listener?.onLocalVideoTrack(videoTrack, frontCamera)
                }
                override fun onCameraSwitchError(errorDescription: String?) = Unit
            })
        }
    }

    private fun offerConstraints(iceRestart: Boolean): MediaConstraints =
        MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(
                MediaConstraints.KeyValuePair(
                    "OfferToReceiveVideo", if (mode == "video") "true" else "false"
                )
            )
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }

    private suspend fun createAndSendOffer(iceRestart: Boolean) {
        val pc = peerConnection ?: return
        val offer = createSdp { observer -> pc.createOffer(observer, offerConstraints(iceRestart)) }
        setLocal(pc, offer)
        try {
            callRef().collection("signaling").document("offer").set(
                mapOf(
                    "from" to localUid,
                    "sdp" to offer.description,
                    "epoch" to epoch,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } catch (e: Exception) {
            throw signalingError(e)
        }
    }

    private fun listenForAnswer() {
        val registration = callRef().collection("signaling").document("answer")
            .addSnapshotListener { snapshot, error ->
                if (closed || error != null || snapshot == null || !snapshot.exists()) {
                    return@addSnapshotListener
                }
                val answerEpoch = (snapshot.getLong("epoch") ?: 0L).toInt()
                val sdp = snapshot.getString("sdp").orEmpty()
                val answerId = snapshot.getString("answerId").orEmpty()
                if (answerEpoch != epoch || sdp.isBlank()) return@addSnapshotListener
                if (answerId.isNotBlank() && answerId == appliedAnswerId) return@addSnapshotListener
                scope.launch {
                    if (closed) return@launch
                    if (hasRemoteDescription && appliedAnswerId != null) {
                        // Callee recreated (rotation/process death) and
                        // answered again: renegotiate with a fresh epoch.
                        renegotiate()
                        return@launch
                    }
                    runCatching {
                        val pc = peerConnection ?: return@launch
                        setRemote(pc, SessionDescription(SessionDescription.Type.ANSWER, sdp))
                        appliedAnswerId = answerId.ifBlank { "answer-$answerEpoch" }
                        hasRemoteDescription = true
                        remoteEpoch = answerEpoch
                        flushPendingCandidates()
                    }.onFailure {
                        if (!closed) listener?.onError(
                            "set_answer", "Answer လက်ခံ၍ မရပါ။ ${it.localizedMessage ?: ""}"
                        )
                    }
                }
            }
        registrations += registration
    }

    private fun listenForOffer() {
        val registration = callRef().collection("signaling").document("offer")
            .addSnapshotListener { snapshot, error ->
                if (closed) return@addSnapshotListener
                if (error != null) {
                    listener?.onError(
                        "signaling_permission",
                        "Call signaling ခွင့်ပြုချက် မရပါ။ Firebase Console မှာ Firestore " +
                            "rules အသစ် publish လုပ်ပြီးပြီလား စစ်ပေးပါ။"
                    )
                    return@addSnapshotListener
                }
                if (snapshot == null || !snapshot.exists()) return@addSnapshotListener
                val offerEpoch = (snapshot.getLong("epoch") ?: 0L).toInt()
                val sdp = snapshot.getString("sdp").orEmpty()
                if (sdp.isBlank() || offerEpoch < 1) return@addSnapshotListener
                if (offerEpoch == remoteEpoch && hasRemoteDescription) return@addSnapshotListener
                if (offerEpoch == answeringEpoch) return@addSnapshotListener
                answeringEpoch = offerEpoch
                scope.launch {
                    if (closed) return@launch
                    runCatching {
                        val pc = peerConnection ?: return@launch
                        epoch = offerEpoch
                        setRemote(pc, SessionDescription(SessionDescription.Type.OFFER, sdp))
                        hasRemoteDescription = true
                        remoteEpoch = offerEpoch
                        flushPendingCandidates()
                        val answer = createSdp { observer ->
                            pc.createAnswer(observer, offerConstraints(iceRestart = false))
                        }
                        setLocal(pc, answer)
                        callRef().collection("signaling").document("answer").set(
                            mapOf(
                                "from" to localUid,
                                "sdp" to answer.description,
                                "epoch" to offerEpoch,
                                "answerId" to UUID.randomUUID().toString(),
                                "createdAt" to FieldValue.serverTimestamp()
                            )
                        ).await()
                    }.onFailure {
                        answeringEpoch = 0
                        if (!closed) {
                            val mapped = signalingError(it as? Exception ?: Exception(it))
                            listener?.onError(
                                "signaling_answer",
                                mapped.localizedMessage ?: "Answer ပို့၍ မရပါ။"
                            )
                        }
                    }
                }
            }
        registrations += registration
    }

    private fun listenForCandidates() {
        val registration = callRef().collection("candidates")
            .addSnapshotListener { snapshot, error ->
                if (closed || error != null || snapshot == null) return@addSnapshotListener
                for (doc in snapshot.documents) {
                    if (!seenCandidateIds.add(doc.id)) continue
                    if (doc.getString("from") == localUid) continue
                    val candidateEpoch = (doc.getLong("epoch") ?: 0L).toInt()
                    val candidate = doc.getString("candidate").orEmpty()
                    if (candidate.isBlank()) continue
                    val ice = IceCandidate(
                        doc.getString("sdpMid").orEmpty(),
                        (doc.getLong("sdpMLineIndex") ?: 0L).toInt(),
                        candidate
                    )
                    if (hasRemoteDescription && candidateEpoch == remoteEpoch) {
                        runCatching { peerConnection?.addIceCandidate(ice) }
                    } else if (candidateEpoch >= remoteEpoch) {
                        pendingCandidates += candidateEpoch to ice
                    }
                }
            }
        registrations += registration
    }

    private fun flushPendingCandidates() {
        val ready = pendingCandidates.filter { it.first == remoteEpoch }
        pendingCandidates.removeAll { it.first <= remoteEpoch }
        ready.forEach { runCatching { peerConnection?.addIceCandidate(it.second) } }
    }

    /** Caller-only ICE restart / renegotiation with a fresh epoch. */
    private fun renegotiate() {
        if (!isCaller || closed || renegotiating) return
        if (iceRestartAttempts >= 3) {
            listener?.onError(
                "ice_failed",
                "ချိတ်ဆက်မှု မအောင်မြင်ပါ။ အင်တာနက် စစ်ပြီး ပြန်ခေါ်ပါ။ " +
                    "(TURN relay မရှိသေးရင် network အချို့မှာ မချိတ်နိုင်ပါ။)"
            )
            return
        }
        renegotiating = true
        iceRestartAttempts++
        scope.launch {
            delay(800)
            runCatching {
                if (closed) return@runCatching
                epoch++
                hasRemoteDescription = false
                appliedAnswerId = null
                pendingCandidates.removeAll { it.first < epoch }
                createAndSendOffer(iceRestart = true)
            }.onFailure {
                if (!closed) listener?.onError(
                    "ice_restart", it.localizedMessage ?: "ပြန်ချိတ်ဆက်၍ မရပါ။"
                )
            }
            renegotiating = false
        }
    }

    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
        override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
        override fun onAddStream(stream: MediaStream?) = Unit
        override fun onRemoveStream(stream: MediaStream?) = Unit
        override fun onDataChannel(channel: DataChannel?) = Unit
        override fun onRenegotiationNeeded() = Unit

        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {
            if (closed) return
            when (state) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> {
                    isConnected = true
                    iceRestartAttempts = 0
                    listener?.onIceState("connected")
                }
                PeerConnection.IceConnectionState.CHECKING ->
                    listener?.onIceState("connecting")
                PeerConnection.IceConnectionState.DISCONNECTED -> {
                    isConnected = false
                    listener?.onIceState("disconnected")
                    // Give ICE a grace period to recover on its own; the
                    // caller then restarts ICE with a fresh epoch.
                    scope.launch {
                        delay(8_000)
                        if (!closed && !isConnected && isCaller) renegotiate()
                    }
                }
                PeerConnection.IceConnectionState.FAILED -> {
                    isConnected = false
                    listener?.onIceState("failed")
                    if (isCaller) renegotiate()
                    // Callee waits: the caller's ICE restart arrives as a
                    // new-epoch offer, which listenForOffer answers.
                }
                PeerConnection.IceConnectionState.CLOSED ->
                    listener?.onIceState("closed")
                else -> Unit
            }
        }

        override fun onIceCandidate(candidate: IceCandidate?) {
            if (closed || candidate == null) return
            val candidateEpoch = epoch
            callRef().collection("candidates").add(
                mapOf(
                    "from" to localUid,
                    "epoch" to candidateEpoch,
                    "candidate" to candidate.sdp,
                    "sdpMid" to (candidate.sdpMid ?: ""),
                    "sdpMLineIndex" to candidate.sdpMLineIndex,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).addOnFailureListener { e ->
                if (!closed) {
                    val mapped = signalingError(e)
                    listener?.onError(
                        "signaling_candidate",
                        mapped.localizedMessage ?: "ICE candidate ပို့၍ မရပါ။"
                    )
                }
            }
        }

        override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
            val track = receiver?.track() ?: return
            if (track is VideoTrack) {
                remoteVideoTrack = track
                listener?.onRemoteVideoTrack(track)
            }
            // Remote audio plays through the audio device module directly.
        }
    }

    private suspend fun createSdp(
        create: (org.webrtc.SdpObserver) -> Unit
    ): SessionDescription = suspendCancellableCoroutine { continuation ->
        create(object : org.webrtc.SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp != null) continuation.resume(sdp)
                else continuation.resumeWithException(
                    IllegalStateException("SDP ဖန်တီး၍ မရပါ။")
                )
            }
            override fun onCreateFailure(error: String?) {
                continuation.resumeWithException(
                    IllegalStateException("SDP ဖန်တီး၍ မရပါ။ ${error ?: ""}")
                )
            }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String?) = Unit
        })
    }

    private suspend fun setLocal(pc: PeerConnection, sdp: SessionDescription) =
        suspendCancellableCoroutine<Unit> { continuation ->
            pc.setLocalDescription(object : org.webrtc.SdpObserver {
                override fun onCreateSuccess(s: SessionDescription?) = Unit
                override fun onCreateFailure(error: String?) = Unit
                override fun onSetSuccess() = continuation.resume(Unit)
                override fun onSetFailure(error: String?) {
                    continuation.resumeWithException(
                        IllegalStateException("Local SDP သတ်မှတ်၍ မရပါ။ ${error ?: ""}")
                    )
                }
            }, sdp)
        }

    private suspend fun setRemote(pc: PeerConnection, sdp: SessionDescription) =
        suspendCancellableCoroutine<Unit> { continuation ->
            pc.setRemoteDescription(object : org.webrtc.SdpObserver {
                override fun onCreateSuccess(s: SessionDescription?) = Unit
                override fun onCreateFailure(error: String?) = Unit
                override fun onSetSuccess() = continuation.resume(Unit)
                override fun onSetFailure(error: String?) {
                    continuation.resumeWithException(
                        IllegalStateException("Remote SDP လက်ခံ၍ မရပါ။ ${error ?: ""}")
                    )
                }
            }, sdp)
        }

    fun close() {
        if (closed) return
        closed = true
        isConnected = false
        registrations.forEach { runCatching { it.remove() } }
        registrations.clear()
        stopCapturing()
        runCatching { capturer?.dispose() }
        capturer = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        runCatching { audioTrack?.dispose() }
        runCatching { videoTrack?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { videoSource?.dispose() }
        audioTrack = null
        videoTrack = null
        audioSource = null
        videoSource = null
        remoteVideoTrack = null
        runCatching { factory?.dispose() }
        factory = null
        runCatching { audioDeviceModule?.release() }
        audioDeviceModule = null
        scope.cancel()
        ActiveCallSession.clear(this)
    }
}
