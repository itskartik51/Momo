package com.personal.momo.UI_Screens.Call

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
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
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.roundToInt

/**
 * Self-contained Native WebRTC Engine (STUN-only default, optional TURN slot, video-ready architecture).
 * Currently runs audio-only; EglBase & VideoTrack hooks are built-in for seamless future video calling.
 */
object WebRtcEngine {

    private val mainHandler = Handler(Looper.getMainLooper())

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var eglBase: EglBase? = null

    private var peerConnection: PeerConnection? = null
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    private var isFactoryInitialized = false
    private var isRemoteDescriptionSet = false
    private var isCallerRole = false
    private var isMutedState = false
    private var currentCallType: String = "audio"

    private val pendingRemoteCandidates = CopyOnWriteArrayList<IceCandidate>()

    private var statsRunnable: Runnable? = null
    private var iceRestartRunnable: Runnable? = null

    // Optional TURN config slot (left empty for STUN-only zero-account operation)
    private val optionalTurnServers: List<PeerConnection.IceServer> = emptyList()

    private val defaultStunServers: List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()
    )

    // Signaling & State Callbacks
    var onLocalIceCandidate: ((sdpMid: String, sdpMLineIndex: Int, sdp: String) -> Unit)? = null
    var onLocalSdpCreated: ((type: String, sdp: String) -> Unit)? = null
    var onPeerConnected: (() -> Unit)? = null
    var onPeerDisconnected: (() -> Unit)? = null
    var onLatencyUpdated: ((latencyMs: Int) -> Unit)? = null
    var onConnectionFailed: (() -> Unit)? = null

    // Future Video Call Hook (dormant during audio calls)
    var onRemoteVideoTrack: ((VideoTrack) -> Unit)? = null

    @Synchronized
    fun preWarm(context: Context, enableVideoSupport: Boolean = false): Boolean {
        if (isFactoryInitialized && peerConnectionFactory != null) return true
        return try {
            val appContext = context.applicationContext
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )

            audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule()

            val factoryBuilder = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)

            if (enableVideoSupport) {
                val egl = EglBase.create()
                eglBase = egl
                factoryBuilder
                    .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                    .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))
            }

            peerConnectionFactory = factoryBuilder.createPeerConnectionFactory()
            isFactoryInitialized = true
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun getEglBaseContext(): EglBase.Context? = eglBase?.eglBaseContext

    @Synchronized
    fun startSession(
        context: Context,
        isCaller: Boolean,
        callType: String = "audio"
    ): Boolean {
        endSession()
        isCallerRole = isCaller
        currentCallType = callType
        isRemoteDescriptionSet = false
        pendingRemoteCandidates.clear()

        if (!preWarm(context, enableVideoSupport = (callType == "video"))) {
            return false
        }

        val factory = peerConnectionFactory ?: return false

        return try {
            val iceServers = defaultStunServers + optionalTurnServers
            val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
                sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                iceTransportsType = PeerConnection.IceTransportsType.ALL
            }

            peerConnection = factory.createPeerConnection(rtcConfig, peerObserver)
            val pc = peerConnection ?: return false

            val audioConstraints = MediaConstraints().apply {
                mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
                mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            }

            localAudioSource = factory.createAudioSource(audioConstraints)
            localAudioTrack = factory.createAudioTrack("momo_audio_track", localAudioSource).apply {
                setEnabled(!isMutedState)
            }

            localAudioTrack?.let { track ->
                pc.addTrack(track, listOf("momo_media_stream"))
            }

            true
        } catch (_: Throwable) {
            endSession()
            false
        }
    }

    fun createAndSendOffer(iceRestart: Boolean = false) {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(
                MediaConstraints.KeyValuePair(
                    "OfferToReceiveVideo",
                    if (currentCallType == "video") "true" else "false"
                )
            )
            if (iceRestart) {
                mandatory.add(MediaConstraints.KeyValuePair("IceRestart", "true"))
            }
        }

        pc.createOffer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                val offer = desc ?: return
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        mainHandler.post {
                            onLocalSdpCreated?.invoke("offer", offer.description)
                        }
                    }
                }, offer)
            }
        }, constraints)
    }

    fun onRemoteOfferReceived(sdp: String) {
        val pc = peerConnection ?: return
        val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, sdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                isRemoteDescriptionSet = true
                drainPendingRemoteCandidates()
                createAndSendAnswer()
            }
        }, remoteOffer)
    }

    private fun createAndSendAnswer() {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(
                MediaConstraints.KeyValuePair(
                    "OfferToReceiveVideo",
                    if (currentCallType == "video") "true" else "false"
                )
            )
        }

        pc.createAnswer(object : SimpleSdpObserver() {
            override fun onCreateSuccess(desc: SessionDescription?) {
                val answer = desc ?: return
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        mainHandler.post {
                            onLocalSdpCreated?.invoke("answer", answer.description)
                        }
                    }
                }, answer)
            }
        }, constraints)
    }

    fun onRemoteAnswerReceived(sdp: String) {
        val pc = peerConnection ?: return
        val remoteAnswer = SessionDescription(SessionDescription.Type.ANSWER, sdp)
        pc.setRemoteDescription(object : SimpleSdpObserver() {
            override fun onSetSuccess() {
                isRemoteDescriptionSet = true
                drainPendingRemoteCandidates()
            }
        }, remoteAnswer)
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, sdp: String) {
        val candidate = IceCandidate(sdpMid, sdpMLineIndex, sdp)
        val pc = peerConnection
        if (pc != null && isRemoteDescriptionSet) {
            try {
                pc.addIceCandidate(candidate)
            } catch (_: Throwable) {}
        } else {
            pendingRemoteCandidates.add(candidate)
        }
    }

    private fun drainPendingRemoteCandidates() {
        val pc = peerConnection ?: return
        val iterator = pendingRemoteCandidates.iterator()
        while (iterator.hasNext()) {
            val candidate = iterator.next()
            try {
                pc.addIceCandidate(candidate)
            } catch (_: Throwable) {}
        }
        pendingRemoteCandidates.clear()
    }

    fun setMute(isMuted: Boolean) {
        isMutedState = isMuted
        try {
            localAudioTrack?.setEnabled(!isMuted)
        } catch (_: Throwable) {}
    }

    @Synchronized
    fun endSession() {
        stopStatsPolling()
        cancelIceRestart()
        isRemoteDescriptionSet = false
        pendingRemoteCandidates.clear()
        isMutedState = false

        try {
            localAudioTrack?.setEnabled(false)
            localAudioTrack?.dispose()
        } catch (_: Throwable) {}
        localAudioTrack = null

        try {
            localAudioSource?.dispose()
        } catch (_: Throwable) {}
        localAudioSource = null

        try {
            peerConnection?.close()
            peerConnection?.dispose()
        } catch (_: Throwable) {}
        peerConnection = null
    }

    private fun startStatsPolling() {
        stopStatsPolling()
        val runnable = object : Runnable {
            override fun run() {
                val pc = peerConnection ?: return
                try {
                    pc.getStats { report ->
                        var rttMs = 0
                        for (stats in report.statsMap.values) {
                            if (stats.type == "candidate-pair") {
                                val state = stats.members["state"] as? String
                                val nominated = stats.members["nominated"] as? Boolean ?: false
                                if (state == "succeeded" || nominated) {
                                    val rttSec = (stats.members["currentRoundTripTime"] as? Number)?.toDouble()
                                    if (rttSec != null && rttSec > 0.0) {
                                        rttMs = (rttSec * 1000.0).roundToInt().coerceAtLeast(1)
                                        break
                                    }
                                }
                            }
                        }
                        if (rttMs > 0) {
                            mainHandler.post {
                                onLatencyUpdated?.invoke(rttMs)
                            }
                        }
                    }
                } catch (_: Throwable) {}
                mainHandler.postDelayed(this, 2000L)
            }
        }
        statsRunnable = runnable
        mainHandler.postDelayed(runnable, 1500L)
    }

    private fun stopStatsPolling() {
        statsRunnable?.let { mainHandler.removeCallbacks(it) }
        statsRunnable = null
    }

    private fun scheduleIceRestartIfCaller() {
        if (!isCallerRole) return
        cancelIceRestart()
        val runnable = Runnable {
            if (peerConnection != null) {
                createAndSendOffer(iceRestart = true)
            }
        }
        iceRestartRunnable = runnable
        mainHandler.postDelayed(runnable, 2500L)
    }

    private fun cancelIceRestart() {
        iceRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        iceRestartRunnable = null
    }

    private val peerObserver = object : PeerConnection.Observer {
        override fun onIceCandidate(candidate: IceCandidate?) {
            val c = candidate ?: return
            mainHandler.post {
                onLocalIceCandidate?.invoke(c.sdpMid ?: "", c.sdpMLineIndex, c.sdp ?: "")
            }
        }

        override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
            when (newState) {
                PeerConnection.IceConnectionState.CONNECTED,
                PeerConnection.IceConnectionState.COMPLETED -> {
                    cancelIceRestart()
                    startStatsPolling()
                    mainHandler.post {
                        onPeerConnected?.invoke()
                    }
                }
                PeerConnection.IceConnectionState.DISCONNECTED -> {
                    scheduleIceRestartIfCaller()
                }
                PeerConnection.IceConnectionState.FAILED -> {
                    if (isCallerRole) {
                        scheduleIceRestartIfCaller()
                    } else {
                        mainHandler.post {
                            onConnectionFailed?.invoke()
                        }
                    }
                }
                PeerConnection.IceConnectionState.CLOSED -> {
                    stopStatsPolling()
                    mainHandler.post {
                        onPeerDisconnected?.invoke()
                    }
                }
                else -> {}
            }
        }

        override fun onTrack(transceiver: RtpTransceiver?) {
            val track = transceiver?.receiver?.track()
            if (track is VideoTrack) {
                mainHandler.post {
                    onRemoteVideoTrack?.invoke(track)
                }
            }
        }

        override fun onSignalingChange(newState: PeerConnection.SignalingState?) {}
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) {}
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
        override fun onAddStream(stream: MediaStream?) {}
        override fun onRemoveStream(stream: MediaStream?) {}
        override fun onDataChannel(dataChannel: DataChannel?) {}
        override fun onRenegotiationNeeded() {}
        override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {}
    }

    private open class SimpleSdpObserver : SdpObserver {
        override fun onCreateSuccess(desc: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(error: String?) {}
        override fun onSetFailure(error: String?) {}
    }
}
