package com.yan.familychat

import android.content.Context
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
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.AudioTrack as WebRtcAudioTrack

/**
 * Native one-to-one WebRTC media engine.
 * Firestore signaling is handled by FirebaseCallRepository.
 * Call start methods must only be invoked after Android runtime permissions are granted.
 */
class NativeWebRtcCallEngine(
    context: Context,
    private val onIceCandidate: (IceCandidate) -> Unit,
    private val onConnectionState: (String) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack) -> Unit
) {
    private val appContext = context.applicationContext
    private val eglBase = EglBase.create()
    private val factory: PeerConnectionFactory
    private val audioSource: AudioSource
    private val localAudioTrack: AudioTrack
    private var videoSource: VideoSource? = null
    private var videoCapturer: VideoCapturer? = null
    private var localVideoTrack: VideoTrack? = null
    private var peerConnection: PeerConnection? = null
    private var isAudioEnabled = true
    private var isVideoEnabled = true

    val eglContext get() = eglBase.eglBaseContext
    val localVideo get() = localVideoTrack

    init {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext).createInitializationOptions()
        )
        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
        audioSource = factory.createAudioSource(MediaConstraints())
        localAudioTrack = factory.createAudioTrack("familychat_audio", audioSource)
        localAudioTrack.setEnabled(true)
    }

    fun createPeerConnection(): Boolean {
        if (peerConnection != null) return true
        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer()
        )
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }
        peerConnection = factory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) {
                onConnectionState(state.name.lowercase())
            }
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
            override fun onIceCandidate(candidate: IceCandidate) = onIceCandidate.invoke(candidate)
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
            override fun onAddStream(stream: org.webrtc.MediaStream) = Unit
            override fun onRemoveStream(stream: org.webrtc.MediaStream) = Unit
            override fun onDataChannel(channel: DataChannel) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver, mediaStreams: Array<out org.webrtc.MediaStream>) {
                (receiver.track() as? VideoTrack)?.let(onRemoteVideoTrack)
            }
            override fun onTrack(transceiver: org.webrtc.RtpTransceiver) {
                (transceiver.receiver.track() as? VideoTrack)?.let(onRemoteVideoTrack)
            }
        }) != null
        peerConnection?.addTrack(localAudioTrack, listOf("familychat_stream"))
        return peerConnection != null
    }

    fun startLocalVideo(width: Int = 1280, height: Int = 720, fps: Int = 24): VideoTrack? {
        if (localVideoTrack != null) return localVideoTrack
        val enumerator = Camera2Enumerator(appContext)
        val cameraName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: return null
        val capturer = enumerator.createCapturer(cameraName, null) ?: return null
        val textureHelper = SurfaceTextureHelper.create("FamilyChatCamera", eglBase.eglBaseContext)
        val source = factory.createVideoSource(capturer.isScreencast)
        capturer.initialize(textureHelper, appContext, source.capturerObserver)
        capturer.startCapture(width, height, fps)
        val track = factory.createVideoTrack("familychat_video", source)
        track.setEnabled(true)
        peerConnection?.addTrack(track, listOf("familychat_stream"))
        videoCapturer = capturer
        videoSource = source
        localVideoTrack = track
        return track
    }

    fun createOffer(callback: (Result<String>) -> Unit) {
        val pc = peerConnection ?: return callback(Result.failure(IllegalStateException("Peer connection is not ready")))
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(description: SessionDescription) {
                pc.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() = callback(Result.success(description.description))
                    override fun onSetFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
                    override fun onCreateSuccess(value: SessionDescription) = Unit
                    override fun onCreateFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
                }, description)
            }
            override fun onSetSuccess() = Unit
            override fun onSetFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
            override fun onCreateFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
        }, MediaConstraints())
    }

    fun acceptOffer(offerSdp: String, callback: (Result<String>) -> Unit) {
        val pc = peerConnection ?: return callback(Result.failure(IllegalStateException("Peer connection is not ready")))
        val offer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                pc.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(answer: SessionDescription) {
                        pc.setLocalDescription(object : SdpObserver {
                            override fun onSetSuccess() = callback(Result.success(answer.description))
                            override fun onSetFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
                            override fun onCreateSuccess(value: SessionDescription) = Unit
                            override fun onCreateFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
                        }, answer)
                    }
                    override fun onSetSuccess() = Unit
                    override fun onSetFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
                    override fun onCreateFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
                }, MediaConstraints())
            }
            override fun onSetFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
            override fun onCreateSuccess(value: SessionDescription) = Unit
            override fun onCreateFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
        }, offer)
    }

    fun setRemoteAnswer(answerSdp: String, callback: (Result<Unit>) -> Unit = {}) {
        val pc = peerConnection ?: return callback(Result.failure(IllegalStateException("Peer connection is not ready")))
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() = callback(Result.success(Unit))
            override fun onSetFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
            override fun onCreateSuccess(value: SessionDescription) = Unit
            override fun onCreateFailure(error: String) = callback(Result.failure(IllegalStateException(error)))
        }, SessionDescription(SessionDescription.Type.ANSWER, answerSdp))
    }

    fun addRemoteIceCandidate(candidate: IceCandidate) {
        peerConnection?.addIceCandidate(candidate)
    }

    fun setMicrophoneEnabled(enabled: Boolean) {
        isAudioEnabled = enabled
        localAudioTrack.setEnabled(enabled)
    }

    fun setCameraEnabled(enabled: Boolean) {
        isVideoEnabled = enabled
        localVideoTrack?.setEnabled(enabled)
        if (enabled && localVideoTrack == null) startLocalVideo()
    }

    fun close() {
        try { videoCapturer?.stopCapture() } catch (_: Exception) { }
        videoCapturer?.dispose()
        videoCapturer = null
        localVideoTrack?.dispose()
        localVideoTrack = null
        videoSource?.dispose()
        videoSource = null
        peerConnection?.close()
        peerConnection?.dispose()
        peerConnection = null
        localAudioTrack.dispose()
        audioSource.dispose()
        factory.dispose()
        eglBase.release()
    }
}
