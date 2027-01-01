package com.example.webrtc

import android.content.Context
import android.media.AudioManager
import android.util.Log
import com.example.data.CameraFacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.Camera1Enumerator
import org.webrtc.Camera2Enumerator
import org.webrtc.CameraVideoCapturer
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule

private const val RTC_TAG = "LiveCamRTC"

enum class RtcLinkState {
    IDLE,
    CONNECTING,
    LIVE,
    DISCONNECTED,
    FAILED
}

data class SerializedCandidate(
    val sdpMid: String,
    val sdpMLineIndex: Int,
    val sdp: String
) {
    fun encode(): String = "$sdpMid|$sdpMLineIndex|$sdp"

    companion object {
        fun decode(raw: String): SerializedCandidate? {
            val first = raw.indexOf('|')
            if (first < 0) return null
            val second = raw.indexOf('|', first + 1)
            if (second < 0) return null
            val mid = raw.substring(0, first)
            val index = raw.substring(first + 1, second).toIntOrNull() ?: return null
            val sdp = raw.substring(second + 1)
            if (sdp.isBlank()) return null
            return SerializedCandidate(mid, index, sdp)
        }
    }
}

/**
 * Purely ephemeral, in-memory WebRTC Peer-to-Peer engine for clear live camera & mic streaming.
 * Zero files, zero recordings, zero buffers are ever written to disk.
 */
class WebRtcSessionManager(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val statsScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val eglBase: EglBase = EglBase.create()

    private val iceServers = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun3.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun4.l.google.com:19302").createIceServer()
    )

    private val peerConnectionFactory: PeerConnectionFactory by lazy {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()
        PeerConnectionFactory.builder()
            .setAudioDeviceModule(audioDeviceModule)
            .setVideoEncoderFactory(
                DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
            )
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()
    }

    private var peerConnection: PeerConnection? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var remoteAudioTrack: AudioTrack? = null

    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null

    private val seenRemoteCandidates = mutableSetOf<String>()
    private var remoteDescriptionSet = false
    private val pendingRemoteCandidates = mutableListOf<IceCandidate>()
    private var currentFacing: CameraFacing = CameraFacing.BACK
    private var statsJob: Job? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false

    private val _linkState = MutableStateFlow(RtcLinkState.IDLE)
    val linkState: StateFlow<RtcLinkState> = _linkState.asStateFlow()

    private val _audioLevel = MutableStateFlow(0f)
    val audioLevel: StateFlow<Float> = _audioLevel.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _currentFacingState = MutableStateFlow(CameraFacing.BACK)
    val currentFacingState: StateFlow<CameraFacing> = _currentFacingState.asStateFlow()

    fun attachLocalRenderer(renderer: SurfaceViewRenderer?) {
        localRenderer = renderer
        localVideoTrack?.let { track ->
            renderer?.let { track.addSink(it) }
        }
    }

    fun attachRemoteRenderer(renderer: SurfaceViewRenderer?) {
        remoteRenderer = renderer
        remoteVideoTrack?.let { track ->
            renderer?.let { track.addSink(it) }
        }
    }

    fun startHostSession(
        facing: CameraFacing,
        audioEnabled: Boolean,
        videoEnabled: Boolean,
        onLocalOffer: (String) -> Unit,
        onLocalCandidate: (String) -> Unit
    ) {
        stopSession()
        _linkState.value = RtcLinkState.CONNECTING
        _errorMessage.value = null
        currentFacing = facing
        _currentFacingState.value = facing
        configureAudioRouting(speakerOn = true, forCapture = true)

        val pc = createPeerConnection(onLocalCandidate) ?: run {
            _linkState.value = RtcLinkState.FAILED
            _errorMessage.value = "Could not initialize live WebRTC connection."
            return
        }
        peerConnection = pc

        // Audio track with echo cancellation, noise suppression, auto-gain for crystal-clear voice
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
        }
        val aSource = peerConnectionFactory.createAudioSource(audioConstraints)
        audioSource = aSource
        val aTrack = peerConnectionFactory.createAudioTrack("LC_AUDIO_0", aSource).apply {
            setEnabled(audioEnabled)
        }
        localAudioTrack = aTrack
        pc.addTrack(aTrack, listOf("LC_STREAM"))

        // Video track using Camera2 (fallback Camera1)
        val capturer = createCameraCapturer(facing)
        if (capturer != null) {
            videoCapturer = capturer
            val sth = SurfaceTextureHelper.create("LiveCamCapture", eglBase.eglBaseContext)
            surfaceTextureHelper = sth
            val vSource = peerConnectionFactory.createVideoSource(capturer.isScreencast)
            videoSource = vSource
            capturer.initialize(sth, appContext, vSource.capturerObserver)
            try {
                capturer.startCapture(1280, 720, 30)
            } catch (e: Exception) {
                Log.w(RTC_TAG, "720p capture fallback to 640x480: ${e.message}")
                runCatching { capturer.startCapture(640, 480, 24) }
            }
            val vTrack = peerConnectionFactory.createVideoTrack("LC_VIDEO_0", vSource).apply {
                setEnabled(videoEnabled)
            }
            localVideoTrack = vTrack
            localRenderer?.let { vTrack.addSink(it) }
            pc.addTrack(vTrack, listOf("LC_STREAM"))
        } else {
            _errorMessage.value = "No camera found — streaming live voice only."
        }

        val offerConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
        }
        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        onLocalOffer(desc.description)
                    }

                    override fun onSetFailure(error: String?) {
                        Log.e(RTC_TAG, "Host setLocalDescription failed: $error")
                        _linkState.value = RtcLinkState.FAILED
                        _errorMessage.value = error ?: "Failed to start live session"
                    }
                }, desc)
            }

            override fun onCreateFailure(error: String?) {
                Log.e(RTC_TAG, "Host createOffer failed: $error")
                _linkState.value = RtcLinkState.FAILED
                _errorMessage.value = error ?: "Failed to create live offer"
            }
        }, offerConstraints)

        startAudioStatsPolling(pc)
    }

    fun applyHostRemoteAnswer(answerSdp: String) {
        val pc = peerConnection ?: return
        if (remoteDescriptionSet) return
        val desc = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingCandidates(pc)
            }

            override fun onSetFailure(error: String?) {
                Log.e(RTC_TAG, "Host setRemoteDescription failed: $error")
            }
        }, desc)
    }

    fun startViewerSession(
        offerSdp: String,
        speakerOn: Boolean,
        onLocalAnswer: (String) -> Unit,
        onLocalCandidate: (String) -> Unit
    ) {
        stopSession()
        _linkState.value = RtcLinkState.CONNECTING
        _errorMessage.value = null
        configureAudioRouting(speakerOn = speakerOn, forCapture = false)

        val pc = createPeerConnection(onLocalCandidate) ?: run {
            _linkState.value = RtcLinkState.FAILED
            _errorMessage.value = "Could not initialize Monitor WebRTC connection."
            return
        }
        peerConnection = pc

        val offer = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                remoteDescriptionSet = true
                flushPendingCandidates(pc)
                val answerConstraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                }
                pc.createAnswer(object : SimpleSdpObserver() {
                    override fun onCreateSuccess(desc: SessionDescription?) {
                        if (desc == null) return
                        pc.setLocalDescription(object : SimpleSdpObserver() {
                            override fun onSetSuccess() {
                                onLocalAnswer(desc.description)
                            }

                            override fun onSetFailure(error: String?) {
                                Log.e(RTC_TAG, "Viewer setLocalDescription failed: $error")
                                _linkState.value = RtcLinkState.FAILED
                                _errorMessage.value = error ?: "Monitor answer failed"
                            }
                        }, desc)
                    }

                    override fun onCreateFailure(error: String?) {
                        Log.e(RTC_TAG, "Viewer createAnswer failed: $error")
                        _linkState.value = RtcLinkState.FAILED
                        _errorMessage.value = error ?: "Monitor failed to answer"
                    }
                }, answerConstraints)
            }

            override fun onSetFailure(error: String?) {
                Log.e(RTC_TAG, "Viewer setRemoteDescription failed: $error")
                _linkState.value = RtcLinkState.FAILED
                _errorMessage.value = error ?: "Invalid live stream offer"
            }
        }, offer)

        startAudioStatsPolling(pc)
    }

    fun addRemoteCandidates(encodedList: List<String>) {
        val pc = peerConnection ?: return
        for (raw in encodedList) {
            if (!seenRemoteCandidates.add(raw)) continue
            val decoded = SerializedCandidate.decode(raw) ?: continue
            val ice = IceCandidate(decoded.sdpMid, decoded.sdpMLineIndex, decoded.sdp)
            if (remoteDescriptionSet) {
                pc.addIceCandidate(ice)
            } else {
                pendingRemoteCandidates.add(ice)
            }
        }
    }

    private fun flushPendingCandidates(pc: PeerConnection) {
        if (pendingRemoteCandidates.isEmpty()) return
        pendingRemoteCandidates.forEach { pc.addIceCandidate(it) }
        pendingRemoteCandidates.clear()
    }

    fun setLocalAudioEnabled(enabled: Boolean) {
        localAudioTrack?.setEnabled(enabled)
    }

    fun setLocalVideoEnabled(enabled: Boolean) {
        localVideoTrack?.setEnabled(enabled)
    }

    fun setRemoteAudioEnabled(enabled: Boolean) {
        remoteAudioTrack?.setEnabled(enabled)
    }

    fun setSpeakerphone(speakerOn: Boolean) {
        runCatching {
            audioManager.isSpeakerphoneOn = speakerOn
        }
    }

    fun switchCamera(targetFacing: CameraFacing) {
        if (currentFacing == targetFacing) return
        val capturer = videoCapturer ?: return
        capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                currentFacing = if (isFrontCamera) CameraFacing.FRONT else CameraFacing.BACK
                _currentFacingState.value = currentFacing
            }

            override fun onCameraSwitchError(errorDescription: String?) {
                Log.w(RTC_TAG, "Camera switch failed: $errorDescription")
            }
        })
    }

    private fun createPeerConnection(onLocalCandidate: (String) -> Unit): PeerConnection? {
        val config = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }
        return peerConnectionFactory.createPeerConnection(config, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                val encoded = SerializedCandidate(
                    sdpMid = candidate.sdpMid ?: "0",
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    sdp = candidate.sdp
                ).encode()
                onLocalCandidate(encoded)
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTED -> _linkState.value = RtcLinkState.LIVE
                    PeerConnection.PeerConnectionState.CONNECTING -> _linkState.value = RtcLinkState.CONNECTING
                    PeerConnection.PeerConnectionState.DISCONNECTED -> _linkState.value = RtcLinkState.DISCONNECTED
                    PeerConnection.PeerConnectionState.FAILED -> _linkState.value = RtcLinkState.FAILED
                    PeerConnection.PeerConnectionState.CLOSED -> _linkState.value = RtcLinkState.IDLE
                    else -> Unit
                }
            }

            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track() ?: return
                if (track is VideoTrack) {
                    remoteVideoTrack = track
                    remoteRenderer?.let { track.addSink(it) }
                } else if (track is AudioTrack) {
                    remoteAudioTrack = track
                    track.setEnabled(true)
                }
            }

            override fun onSignalingChange(state: PeerConnection.SignalingState?) = Unit
            override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) = Unit
            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) = Unit
            override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(channel: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) = Unit
        })
    }

    private fun createCameraCapturer(facing: CameraFacing): CameraVideoCapturer? {
        val enumerator = if (Camera2Enumerator.isSupported(appContext)) {
            Camera2Enumerator(appContext)
        } else {
            Camera1Enumerator(true)
        }
        val wantFront = facing == CameraFacing.FRONT
        val preferred = enumerator.deviceNames.firstOrNull { name ->
            if (wantFront) enumerator.isFrontFacing(name) else enumerator.isBackFacing(name)
        }
        val fallback = enumerator.deviceNames.firstOrNull()
        val chosen = preferred ?: fallback ?: return null
        return enumerator.createCapturer(chosen, null)
    }

    private fun configureAudioRouting(speakerOn: Boolean, forCapture: Boolean) {
        runCatching {
            previousAudioMode = audioManager.mode
            previousSpeakerState = audioManager.isSpeakerphoneOn
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = if (forCapture) false else speakerOn
        }
    }

    private fun startAudioStatsPolling(pc: PeerConnection) {
        statsJob?.cancel()
        statsJob = statsScope.launch {
            while (isActive) {
                delay(180L)
                runCatching {
                    pc.getStats { report ->
                        var maxLevel = 0f
                        for (stat in report.statsMap.values) {
                            val members = stat.members
                            val audioLevelObj = members["audioLevel"]
                            if (audioLevelObj is Number) {
                                val lvl = audioLevelObj.toFloat().coerceIn(0f, 1f)
                                if (lvl > maxLevel) maxLevel = lvl
                            }
                        }
                        _audioLevel.value = maxLevel
                    }
                }
            }
        }
    }

    fun stopSession() {
        statsJob?.cancel()
        statsJob = null
        _audioLevel.value = 0f
        remoteDescriptionSet = false
        seenRemoteCandidates.clear()
        pendingRemoteCandidates.clear()

        runCatching {
            localRenderer?.let { localVideoTrack?.removeSink(it) }
            remoteRenderer?.let { remoteVideoTrack?.removeSink(it) }
        }
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { videoSource?.dispose() }
        videoSource = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { audioSource?.dispose() }
        audioSource = null
        remoteVideoTrack = null
        remoteAudioTrack = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        runCatching {
            audioManager.isSpeakerphoneOn = previousSpeakerState
            audioManager.mode = previousAudioMode
        }
        _linkState.value = RtcLinkState.IDLE
    }

    fun release() {
        stopSession()
        runCatching { peerConnectionFactory.dispose() }
        runCatching { eglBase.release() }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) = Unit
        override fun onSetFailure(error: String?) = Unit
    }
}
