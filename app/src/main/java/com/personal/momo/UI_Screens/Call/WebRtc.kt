package com.personal.momo.UI_Screens.Call

import android.content.Context
import android.os.Handler
import android.os.Looper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Self-contained Native WebRTC Engine with Cloudflare TURN relay support & video-ready architecture.
 * Runs heavy WebRTC factory, TURN credential fetch, and SDP operations on a single background thread.
 */
object WebRtcEngine {

    private const val CLOUDFLARE_TURN_KEY_ID = "eea024a3176def60fe1500f151b3aaf9"
    private const val CLOUDFLARE_TURN_API_TOKEN = "7aaa03027d0e5926c1803d6a9c0cdeb78b8e6bed6b086eb9d64d8f67c8990124"
    private const val TURN_CACHE_DURATION_MS = 12 * 60 * 60 * 1000L // 12 hours

    private val mainHandler = Handler(Looper.getMainLooper())
    private val webrtcExecutor = Executors.newSingleThreadExecutor()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var eglBase: EglBase? = null

    private var peerConnection: PeerConnection? = null
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    @Volatile
    private var isFactoryInitialized = false
    private var isRemoteDescriptionSet = false
    private var isCallerRole = false
    private var isMutedState = false
    private var currentCallType: String = "audio"

    private var cachedTurnServers: List<PeerConnection.IceServer> = emptyList()
    private var turnCacheExpiryMs: Long = 0L

    private val pendingRemoteCandidates = CopyOnWriteArrayList<IceCandidate>()

    private var statsRunnable: Runnable? = null
    private var iceRestartRunnable: Runnable? = null

    private val defaultStunServers: List<PeerConnection.IceServer> = listOf(
        PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
        PeerConnection.IceServer.builder("stun:stun.cloudflare.com:3478").createIceServer()
    )

    // Signaling & State Callbacks
    var onLocalIceCandidate: ((sdpMid: String, sdpMLineIndex: Int, sdp: String) -> Unit)? = null
    var onLocalSdpCreated: ((type: String, sdp: String) -> Unit)? = null
    var onSdpError: ((stage: String, error: String) -> Unit)? = null
    var onIceStateChanged: ((state: PeerConnection.IceConnectionState) -> Unit)? = null
    var onPeerConnected: (() -> Unit)? = null
    var onPeerDisconnected: (() -> Unit)? = null
    var onLatencyUpdated: ((latencyMs: Int) -> Unit)? = null
    var onConnectionFailed: (() -> Unit)? = null

    // Future Video Call Hook (dormant during audio calls)
    var onRemoteVideoTrack: ((VideoTrack) -> Unit)? = null

    fun preWarmAsync(context: Context, enableVideoSupport: Boolean = false) {
        val appContext = context.applicationContext
        webrtcExecutor.execute {
            preWarmSync(appContext, enableVideoSupport)
            getTurnServersSync()
        }
    }

    @Synchronized
    private fun preWarmSync(appContext: Context, enableVideoSupport: Boolean = false): Boolean {
        if (isFactoryInitialized && peerConnectionFactory != null) return true
        return try {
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

    private fun getTurnServersSync(): List<PeerConnection.IceServer> {
        val now = System.currentTimeMillis()
        if (cachedTurnServers.isNotEmpty() && now < turnCacheExpiryMs) {
            return cachedTurnServers
        }

        return try {
            val url = "https://rtc.live.cloudflare.com/v1/turn/keys/$CLOUDFLARE_TURN_KEY_ID/credentials/generate-ice-servers"
            val requestBody = """{"ttl":86400}""".toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer $CLOUDFLARE_TURN_API_TOKEN")
                .addHeader("Content-Type", "application/json")
                .post(requestBody)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful || bodyStr.isBlank()) {
                    return cachedTurnServers
                }

                val root = JSONObject(bodyStr)
                val serversArray = root.optJSONArray("iceServers") ?: return cachedTurnServers
                val parsed = mutableListOf<PeerConnection.IceServer>()

                for (i in 0 until serversArray.length()) {
                    val item = serversArray.optJSONObject(i) ?: continue
                    val urlsArray = item.optJSONArray("urls") ?: continue
                    val urls = mutableListOf<String>()
                    for (j in 0 until urlsArray.length()) {
                        val u = urlsArray.optString(j)
                        if (u.isNotBlank()) urls.add(u)
                    }
                    if (urls.isEmpty()) continue

                    val username = item.optString("username", "")
                    val credential = item.optString("credential", "")
                    val builder = PeerConnection.IceServer.builder(urls)
                    if (username.isNotBlank()) builder.setUsername(username)
                    if (credential.isNotBlank()) builder.setPassword(credential)
                    parsed.add(builder.createIceServer())
                }

                if (parsed.isNotEmpty()) {
                    cachedTurnServers = parsed
                    turnCacheExpiryMs = now + TURN_CACHE_DURATION_MS
                }
                cachedTurnServers
            }
        } catch (_: Throwable) {
            cachedTurnServers
        }
    }

    fun getEglBaseContext(): EglBase.Context? = eglBase?.eglBaseContext

    fun startSession(
        context: Context,
        isCaller: Boolean,
        callType: String = "audio",
        onReady: (() -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        webrtcExecutor.execute {
            cleanupSessionInternal()
            isCallerRole = isCaller
            currentCallType = callType
            isRemoteDescriptionSet = false
            pendingRemoteCandidates.clear()

            if (!preWarmSync(appContext, enableVideoSupport = (callType == "video"))) {
                mainHandler.post { onError?.invoke("WebRTC Init Failed") }
                return@execute
            }

            val factory = peerConnectionFactory
            if (factory == null) {
                mainHandler.post { onError?.invoke("Factory Unavailable") }
                return@execute
            }

            try {
                val turnServers = getTurnServersSync()
                val iceServers = defaultStunServers + turnServers
                val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
                    sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
                    continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
                    iceTransportsType = PeerConnection.IceTransportsType.ALL
                }

                val pc = factory.createPeerConnection(rtcConfig, peerObserver)
                if (pc == null) {
                    mainHandler.post { onError?.invoke("PeerConnection Failed") }
                    return@execute
                }
                peerConnection = pc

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

                mainHandler.post { onReady?.invoke() }
            } catch (t: Throwable) {
                cleanupSessionInternal()
                mainHandler.post { onError?.invoke(t.localizedMessage ?: "Session Error") }
            }
        }
    }

    fun createAndSendOffer(iceRestart: Boolean = false) {
        webrtcExecutor.execute {
            val pc = peerConnection ?: return@execute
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

                        override fun onSetFailure(error: String?) {
                            mainHandler.post {
                                onSdpError?.invoke("SetOffer", error ?: "Failed")
                            }
                        }
                    }, offer)
                }

                override fun onCreateFailure(error: String?) {
                    mainHandler.post {
                        onSdpError?.invoke("CreateOffer", error ?: "Failed")
                    }
                }
            }, constraints)
        }
    }

    fun onRemoteOfferReceived(sdp: String) {
        webrtcExecutor.execute {
            val pc = peerConnection ?: return@execute
            val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, sdp)
            pc.setRemoteDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    isRemoteDescriptionSet = true
                    drainPendingRemoteCandidates()
                    createAndSendAnswerInternal()
                }

                override fun onSetFailure(error: String?) {
                    mainHandler.post {
                        onSdpError?.invoke("RemoteOffer", error ?: "Failed")
                    }
                }
            }, remoteOffer)
        }
    }

    private fun createAndSendAnswerInternal() {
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

                    override fun onSetFailure(error: String?) {
                        mainHandler.post {
                            onSdpError?.invoke("SetAnswer", error ?: "Failed")
                        }
                    }
                }, answer)
            }

            override fun onCreateFailure(error: String?) {
                mainHandler.post {
                    onSdpError?.invoke("CreateAnswer", error ?: "Failed")
                }
            }
        }, constraints)
    }

    fun onRemoteAnswerReceived(sdp: String) {
        webrtcExecutor.execute {
            val pc = peerConnection ?: return@execute
            val remoteAnswer = SessionDescription(SessionDescription.Type.ANSWER, sdp)
            pc.setRemoteDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    isRemoteDescriptionSet = true
                    drainPendingRemoteCandidates()
                }

                override fun onSetFailure(error: String?) {
                    mainHandler.post {
                        onSdpError?.invoke("RemoteAnswer", error ?: "Failed")
                    }
                }
            }, remoteAnswer)
        }
    }

    fun addRemoteIceCandidate(sdpMid: String, sdpMLineIndex: Int, sdp: String) {
        webrtcExecutor.execute {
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
        webrtcExecutor.execute {
            try {
                localAudioTrack?.setEnabled(!isMuted)
            } catch (_: Throwable) {}
        }
    }

    fun endSession() {
        webrtcExecutor.execute {
            cleanupSessionInternal()
        }
    }

    private fun cleanupSessionInternal() {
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
                webrtcExecutor.execute {
                    val pc = peerConnection ?: return@execute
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
                }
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
            createAndSendOffer(iceRestart = true)
        }
        iceRestartRunnable = runnable
        mainHandler.postDelayed(runnable, 3000L)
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
            val state = newState ?: return
            mainHandler.post {
                onIceStateChanged?.invoke(state)
            }

            when (state) {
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
                    mainHandler.post {
                        onConnectionFailed?.invoke()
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

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
            when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED -> {
                    cancelIceRestart()
                    startStatsPolling()
                    mainHandler.post {
                        onPeerConnected?.invoke()
                    }
                }
                PeerConnection.PeerConnectionState.FAILED -> {
                    mainHandler.post {
                        onConnectionFailed?.invoke()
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
