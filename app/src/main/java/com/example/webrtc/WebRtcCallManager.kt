package com.example.webrtc

import android.content.Context
import android.media.AudioManager
import android.util.Log
import com.example.data.model.CallSession
import com.example.data.model.CallState
import com.example.data.model.CallType
import com.example.data.repository.CallAndStatusRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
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
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.UUID

data class ActiveCallUiState(
    val callId: String = "",
    val peerUid: String = "",
    val peerName: String = "",
    val groupId: String? = null,
    val callType: CallType = CallType.AUDIO,
    val isOutgoing: Boolean = true,
    val state: CallState = CallState.RINGING,
    val connectionLabel: String = "Connecting...",
    val durationSeconds: Long = 0L,
    val muted: Boolean = false,
    val speakerOn: Boolean = false,
    val bluetoothOn: Boolean = false,
    val cameraEnabled: Boolean = false,
    val usingFrontCamera: Boolean = true,
    val localVideoTrack: VideoTrack? = null,
    val remoteVideoTrack: VideoTrack? = null,
    val errorMessage: String? = null
)

class WebRtcCallManager(
    context: Context,
    private val callRepo: CallAndStatusRepository
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Main)
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    val eglBase: EglBase by lazy { EglBase.create() }
    private val factory: PeerConnectionFactory by lazy { createFactory() }

    private var peerConnection: PeerConnection? = null
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var localVideoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null

    private var sessionJob: Job? = null
    private var iceJob: Job? = null
    private var timerJob: Job? = null
    private val addedIceKeys = mutableSetOf<String>()
    private var activeMemberUids: List<String> = emptyList()
    private var activeCallType: CallType = CallType.AUDIO

    private val _callState = MutableStateFlow<ActiveCallUiState?>(null)
    val callState: StateFlow<ActiveCallUiState?> = _callState.asStateFlow()

    private fun createFactory(): PeerConnectionFactory {
        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(appContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        return PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
    }

    private fun iceServers(): List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer()
    )

    fun startOutgoingCall(
        myUid: String,
        myName: String,
        peerUid: String,
        peerName: String,
        callType: CallType,
        groupId: String? = null,
        groupMembers: List<String> = emptyList()
    ) {
        cleanupInternal()
        val callId = "call_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val isVideo = callType == CallType.VIDEO || callType == CallType.GROUP_VIDEO
        val members = if (groupMembers.isNotEmpty()) groupMembers else listOf(myUid, peerUid).distinct()
        activeMemberUids = members
        activeCallType = callType

        _callState.value = ActiveCallUiState(
            callId = callId,
            peerUid = peerUid,
            peerName = peerName,
            groupId = groupId,
            callType = callType,
            isOutgoing = true,
            state = CallState.RINGING,
            connectionLabel = "Calling...",
            speakerOn = isVideo,
            cameraEnabled = isVideo
        )
        configureAudioRouting(speaker = isVideo)

        val pc = buildPeerConnection(callId, myUid, isVideo) ?: run {
            _callState.value = _callState.value?.copy(errorMessage = "Unable to initialize WebRTC PeerConnection")
            return
        }
        peerConnection = pc

        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
        }

        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null) return
                pc.setLocalDescription(SimpleSdpObserver(), desc)
                scope.launch {
                    val res = callRepo.createCallSession(
                        callId = callId,
                        callerName = myName,
                        receiverId = peerUid,
                        receiverName = peerName,
                        memberUids = members,
                        callType = callType,
                        offerSdp = desc.description,
                        groupId = groupId
                    )
                    if (res.isFailure) {
                        _callState.value = _callState.value?.copy(
                            connectionLabel = "Signaling failed",
                            errorMessage = res.exceptionOrNull()?.localizedMessage
                        )
                    } else {
                        observeRemoteSignaling(callId, myUid, isCaller = true)
                    }
                }
            }

            override fun onCreateFailure(err: String?) {
                _callState.value = _callState.value?.copy(errorMessage = err ?: "Failed to create call offer")
            }
        }, constraints)
    }

    fun acceptIncomingCall(myUid: String, session: CallSession) {
        cleanupInternal()
        val callType = CallType.safeValueOf(session.callType)
        val isVideo = callType == CallType.VIDEO || callType == CallType.GROUP_VIDEO
        activeMemberUids = session.memberUids
        activeCallType = callType

        _callState.value = ActiveCallUiState(
            callId = session.id,
            peerUid = session.callerId,
            peerName = session.callerName,
            groupId = session.groupId,
            callType = callType,
            isOutgoing = false,
            state = CallState.ACTIVE,
            connectionLabel = "Connecting...",
            speakerOn = isVideo,
            cameraEnabled = isVideo
        )
        configureAudioRouting(speaker = isVideo)

        val pc = buildPeerConnection(session.id, myUid, isVideo) ?: return
        peerConnection = pc

        val offerSdp = session.offerSdp ?: return
        pc.setRemoteDescription(
            object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    val constraints = MediaConstraints().apply {
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                        mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                    }
                    pc.createAnswer(object : SimpleSdpObserver() {
                        override fun onCreateSuccess(answer: SessionDescription?) {
                            if (answer == null) return
                            pc.setLocalDescription(SimpleSdpObserver(), answer)
                            scope.launch {
                                callRepo.updateCallAnswer(session.id, answer.description)
                                observeRemoteSignaling(session.id, myUid, isCaller = false)
                            }
                        }
                    }, constraints)
                }
            },
            SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        )
    }

    fun rejectIncomingCall(session: CallSession) {
        scope.launch {
            callRepo.updateCallTerminalState(session.id, CallState.REJECTED, 0L)
            callRepo.logCallHistory(
                peerUid = session.callerId,
                peerName = session.callerName,
                direction = "INCOMING",
                callType = CallType.safeValueOf(session.callType),
                durationSeconds = 0L,
                state = CallState.REJECTED
            )
        }
    }

    fun endCall() {
        val current = _callState.value ?: return
        val finalState = if (current.durationSeconds > 0L) CallState.ENDED else {
            if (current.isOutgoing) CallState.MISSED else CallState.ENDED
        }
        scope.launch {
            callRepo.updateCallTerminalState(current.callId, finalState, current.durationSeconds)
            callRepo.logCallHistory(
                peerUid = current.peerUid,
                peerName = current.peerName,
                direction = if (current.isOutgoing) "OUTGOING" else "INCOMING",
                callType = current.callType,
                durationSeconds = current.durationSeconds,
                state = finalState
            )
        }
        cleanupInternal()
        _callState.value = null
    }

    fun toggleMute() {
        val current = _callState.value ?: return
        val next = !current.muted
        localAudioTrack?.setEnabled(!next)
        _callState.value = current.copy(muted = next)
    }

    fun toggleSpeaker() {
        val current = _callState.value ?: return
        val next = !current.speakerOn
        configureAudioRouting(speaker = next)
        _callState.value = current.copy(speakerOn = next)
    }

    fun toggleCamera() {
        val current = _callState.value ?: return
        val next = !current.cameraEnabled
        localVideoTrack?.setEnabled(next)
        _callState.value = current.copy(cameraEnabled = next)
    }

    fun switchCamera() {
        val capturer = videoCapturer ?: return
        val current = _callState.value ?: return
        capturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                _callState.value = _callState.value?.copy(usingFrontCamera = isFrontCamera)
            }
            override fun onCameraSwitchError(errorDescription: String?) {
                Log.w(TAG, "Switch camera error: $errorDescription")
            }
        })
        _callState.value = current.copy(usingFrontCamera = !current.usingFrontCamera)
    }

    private fun buildPeerConnection(callId: String, myUid: String, isVideo: Boolean): PeerConnection? {
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val pc = factory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onIceCandidate(candidate: IceCandidate?) {
                if (candidate == null) return
                scope.launch {
                    callRepo.addCallIceCandidate(
                        callId = callId,
                        memberUids = activeMemberUids,
                        sdpMid = candidate.sdpMid ?: "",
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidate = candidate.sdp
                    )
                }
            }

            override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
                val label = when (newState) {
                    PeerConnection.PeerConnectionState.CONNECTING -> "Connecting..."
                    PeerConnection.PeerConnectionState.CONNECTED -> {
                        startDurationTimer()
                        "Connected"
                    }
                    PeerConnection.PeerConnectionState.DISCONNECTED -> "Reconnecting..."
                    PeerConnection.PeerConnectionState.FAILED -> "Connection failed"
                    PeerConnection.PeerConnectionState.CLOSED -> "Call ended"
                    else -> "Connecting..."
                }
                _callState.value = _callState.value?.copy(
                    connectionLabel = label,
                    state = if (newState == PeerConnection.PeerConnectionState.CONNECTED) CallState.ACTIVE else (_callState.value?.state ?: CallState.RINGING)
                )
            }

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                val track = receiver?.track()
                if (track is VideoTrack) {
                    _callState.value = _callState.value?.copy(remoteVideoTrack = track)
                }
            }

            override fun onSignalingChange(p0: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(p0: PeerConnection.IceConnectionState?) {}
            override fun onIceConnectionReceivingChange(p0: Boolean) {}
            override fun onIceGatheringChange(p0: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidatesRemoved(p0: Array<out IceCandidate>?) {}
            override fun onAddStream(p0: MediaStream?) {}
            override fun onRemoveStream(p0: MediaStream?) {}
            override fun onDataChannel(p0: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
        }) ?: return null

        val audioSource = factory.createAudioSource(MediaConstraints())
        val audioTrack = factory.createAudioTrack("hello_audio_${UUID.randomUUID()}", audioSource)
        localAudioSource = audioSource
        localAudioTrack = audioTrack
        pc.addTrack(audioTrack, listOf("hello_stream"))

        if (isVideo) {
            setupLocalVideo(pc)
        }
        return pc
    }

    private fun setupLocalVideo(pc: PeerConnection) {
        val enumerator = Camera2Enumerator(appContext)
        val deviceName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            ?: enumerator.deviceNames.firstOrNull()
            ?: return
        val capturer = enumerator.createCapturer(deviceName, null) ?: return
        val helper = SurfaceTextureHelper.create("HelloCaptureThread", eglBase.eglBaseContext)
        val videoSource = factory.createVideoSource(capturer.isScreencast)
        capturer.initialize(helper, appContext, videoSource.capturerObserver)
        runCatching { capturer.startCapture(720, 1280, 30) }

        val videoTrack = factory.createVideoTrack("hello_video_${UUID.randomUUID()}", videoSource)
        videoTrack.setEnabled(true)
        pc.addTrack(videoTrack, listOf("hello_stream"))

        videoCapturer = capturer
        surfaceTextureHelper = helper
        localVideoSource = videoSource
        localVideoTrack = videoTrack
        _callState.value = _callState.value?.copy(localVideoTrack = videoTrack)
    }

    private fun observeRemoteSignaling(callId: String, myUid: String, isCaller: Boolean) {
        var appliedAnswer = false
        sessionJob?.cancel()
        sessionJob = scope.launch {
            callRepo.observeCallSession(callId).collect { session ->
                if (session == null) return@collect
                if (isCaller && !appliedAnswer && !session.answerSdp.isNullOrBlank()) {
                    appliedAnswer = true
                    peerConnection?.setRemoteDescription(
                        SimpleSdpObserver(),
                        SessionDescription(SessionDescription.Type.ANSWER, session.answerSdp)
                    )
                    _callState.value = _callState.value?.copy(
                        state = CallState.ACTIVE,
                        connectionLabel = "Connecting media..."
                    )
                }
                val remoteState = CallState.safeValueOf(session.state)
                if (remoteState in listOf(CallState.ENDED, CallState.REJECTED, CallState.MISSED)) {
                    val current = _callState.value
                    if (current != null) {
                        callRepo.logCallHistory(
                            peerUid = current.peerUid,
                            peerName = current.peerName,
                            direction = if (current.isOutgoing) "OUTGOING" else "INCOMING",
                            callType = current.callType,
                            durationSeconds = current.durationSeconds,
                            state = remoteState
                        )
                    }
                    cleanupInternal()
                    _callState.value = null
                }
            }
        }

        iceJob?.cancel()
        iceJob = scope.launch {
            callRepo.observeCallIceCandidates(callId, myUid).collect { candidates ->
                for (sig in candidates) {
                    if (sig.senderId != myUid && addedIceKeys.add(sig.id)) {
                        peerConnection?.addIceCandidate(
                            IceCandidate(sig.sdpMid, sig.sdpMLineIndex.toInt(), sig.candidate)
                        )
                    }
                }
            }
        }
    }

    private fun startDurationTimer() {
        if (timerJob != null) return
        timerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                _callState.value = _callState.value?.copy(
                    durationSeconds = (_callState.value?.durationSeconds ?: 0L) + 1L
                )
            }
        }
    }

    private fun configureAudioRouting(speaker: Boolean) {
        runCatching {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = speaker
        }
    }

    private fun cleanupInternal() {
        sessionJob?.cancel()
        sessionJob = null
        iceJob?.cancel()
        iceJob = null
        timerJob?.cancel()
        timerJob = null
        addedIceKeys.clear()
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        videoCapturer = null
        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { localVideoSource?.dispose() }
        localVideoSource = null
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { localAudioSource?.dispose() }
        localAudioSource = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
        runCatching {
            audioManager.mode = AudioManager.MODE_NORMAL
            @Suppress("DEPRECATION")
            audioManager.isSpeakerphoneOn = false
        }
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(err: String?) {
            Log.w(TAG, "SDP create error: $err")
        }
        override fun onSetFailure(err: String?) {
            Log.w(TAG, "SDP set error: $err")
        }
    }

    companion object {
        private const val TAG = "WebRtcCallManager"
    }
}
