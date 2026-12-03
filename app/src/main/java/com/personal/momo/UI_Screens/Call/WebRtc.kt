package com.personal.momo.UI_Screens.Call

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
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
import org.webrtc.RtpSender
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Self-contained Native WebRTC Engine:
 * - 100% Pure UDP Cloudflare TURN first (TCP fallback only if UDP is blocked)
 * - DSCP Voice QoS Priority + 20ms framing & 10-26 kbps adaptive audio bitrate
 * - Seamless mid-call Voice <-> Video track attachment with RTCP lip-sync
 */
object WebRtcEngine {

    private const val CLOUDFLARE_TURN_KEY_ID = "eea024a3176def60fe1500f151b3aaf9"
    private const val CLOUDFLARE_TURN_API_TOKEN = "7aaa03027d0e5926c1803d6a9c0cdeb78b8e6bed6b086eb9d64d8f67c8990124"
    private const val TURN_CACHE_DURATION_MS = 12 * 60 * 60 * 1000L // 12 hours
    private const val NATIVE_AUDIO_SAMPLE_RATE = 48_000
    private const val UDP_BLOCK_FALLBACK_TIMEOUT_MS = 4_500L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val webrtcExecutor = Executors.newSingleThreadExecutor()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .writeTimeout(4, TimeUnit.SECONDS)
            .build()
    }

    private var peerConnectionFactory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var eglBase: EglBase? = null

    private var peerConnection: PeerConnection? = null
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    private var videoCapturer: VideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var localVideoSource: VideoSource? = null
    private var localVideoSender: RtpSender? = null

    // Reactive Compose Video Tracks for Live Renderers
    var localVideoTrackState by mutableStateOf<VideoTrack?>(null)
    var remoteVideoTrackState by mutableStateOf<VideoTrack?>(null)
    var isFrontCameraState by mutableStateOf(true)
    var isCameraEnabledState by mutableStateOf(true)

    @Volatile
    private var isFactoryInitialized = false
    private var isRemoteDescriptionSet = false
    private var isCallerRole = false
    private var isMutedState = false
    private var isConnectedOnce = false
    private var isTcpFallbackActivated = false
    private var currentCallType: String = "audio"

    private var cachedUdpTurnServers: List<PeerConnection.IceServer> = emptyList()
    private var cachedTcpTurnServers: List<PeerConnection.IceServer> = emptyList()
    private var turnCacheExpiryMs: Long = 0L

    private val pendingRemoteCandidates = CopyOnWriteArrayList<IceCandidate>()

    private var statsRunnable: Runnable? = null
    private var iceRestartRunnable: Runnable? = null
    private var tcpFallbackRunnable: Runnable? = null

    // Signaling & State Callbacks
    var onLocalIceCandidate: ((sdpMid: String, sdpMLineIndex: Int, sdp: String) -> Unit)? = null
    var onLocalSdpCreated: ((type: String, sdp: String) -> Unit)? = null
    var onIceStateChanged: ((state: PeerConnection.IceConnectionState) -> Unit)? = null
    var onPeerConnected: (() -> Unit)? = null
    var onPeerDisconnected: (() -> Unit)? = null
    var onLatencyUpdated: ((latencyMs: Int) -> Unit)? = null
    var onConnectionFailed: (() -> Unit)? = null

    fun hasActiveSession(): Boolean = peerConnection != null

    fun preWarmAsync(context: Context, enableVideoSupport: Boolean = true) {
        val appContext = context.applicationContext
        webrtcExecutor.execute {
            preWarmSync(appContext)
            ensureTurnServersCachedSync()
        }
    }

    @Synchronized
    private fun preWarmSync(appContext: Context): Boolean {
        if (isFactoryInitialized && peerConnectionFactory != null) return true
        return try {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(appContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )

            audioDeviceModule = JavaAudioDeviceModule.builder(appContext)
                .setInputSampleRate(NATIVE_AUDIO_SAMPLE_RATE)
                .setOutputSampleRate(NATIVE_AUDIO_SAMPLE_RATE)
                .setUseHardwareAcousticEchoCanceler(true)
                .setUseHardwareNoiseSuppressor(true)
                .createAudioDeviceModule()

            val egl = EglBase.create()
            eglBase = egl

            val factoryBuilder = PeerConnectionFactory.builder()
                .setAudioDeviceModule(audioDeviceModule)
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(egl.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(egl.eglBaseContext))

            peerConnectionFactory = factoryBuilder.createPeerConnectionFactory()
            isFactoryInitialized = true
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun ensureTurnServersCachedSync() {
        val now = System.currentTimeMillis()
        if ((cachedUdpTurnServers.isNotEmpty() || cachedTcpTurnServers.isNotEmpty()) && now < turnCacheExpiryMs) {
            return
        }

        try {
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
                if (!response.isSuccessful || bodyStr.isBlank()) return

                val root = JSONObject(bodyStr)
                val serversArray = root.optJSONArray("iceServers") ?: return
                val udpTurnServers = mutableListOf<PeerConnection.IceServer>()
                val tcpFallbackServers = mutableListOf<PeerConnection.IceServer>()

                for (i in 0 until serversArray.length()) {
                    val item = serversArray.optJSONObject(i) ?: continue
                    val urlsArray = item.optJSONArray("urls") ?: continue
                    val username = item.optString("username", "")
                    val credential = item.optString("credential", "")

                    val udpUrls = mutableListOf<String>()
                    val tcpUrls = mutableListOf<String>()

                    for (j in 0 until urlsArray.length()) {
                        val u = urlsArray.optString(j)
                        if (u.startsWith("turn:") || u.startsWith("turns:")) {
                            if (u.contains("transport=udp", ignoreCase = true)) {
                                udpUrls.add(u)
                            } else {
                                tcpUrls.add(u)
                            }
                        }
                    }

                    if (udpUrls.isNotEmpty()) {
                        val builder = PeerConnection.IceServer.builder(udpUrls)
                        if (username.isNotBlank()) builder.setUsername(username)
                        if (credential.isNotBlank()) builder.setPassword(credential)
                        udpTurnServers.add(builder.createIceServer())
                    }

                    if (tcpUrls.isNotEmpty()) {
                        val builder = PeerConnection.IceServer.builder(tcpUrls)
                        if (username.isNotBlank()) builder.setUsername(username)
                        if (credential.isNotBlank()) builder.setPassword(credential)
                        tcpFallbackServers.add(builder.createIceServer())
                    }
                }

                if (udpTurnServers.isNotEmpty() || tcpFallbackServers.isNotEmpty()) {
                    cachedUdpTurnServers = udpTurnServers
                    cachedTcpTurnServers = tcpFallbackServers
                    turnCacheExpiryMs = now + TURN_CACHE_DURATION_MS
                }
            }
        } catch (_: Throwable) {}
    }

    private fun buildRtcConfig(iceServers: List<PeerConnection.IceServer>): PeerConnection.RTCConfiguration {
        return PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = PeerConnection.IceTransportsType.RELAY
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            enableDscp = true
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
            isConnectedOnce = false
            isTcpFallbackActivated = false
            pendingRemoteCandidates.clear()

            if (!preWarmSync(appContext)) {
                mainHandler.post { onError?.invoke("Init Failed") }
                return@execute
            }

            val factory = peerConnectionFactory
            if (factory == null) {
                mainHandler.post { onError?.invoke("Factory Unavailable") }
                return@execute
            }

            try {
                ensureTurnServersCachedSync()
                val initialServers = if (cachedUdpTurnServers.isNotEmpty()) {
                    cachedUdpTurnServers
                } else {
                    isTcpFallbackActivated = true
                    cachedTcpTurnServers
                }

                val pc = factory.createPeerConnection(buildRtcConfig(initialServers), peerObserver)
                if (pc == null) {
                    mainHandler.post { onError?.invoke("PeerConnection Failed") }
                    return@execute
                }
                peerConnection = pc

                val audioConstraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "false"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "false"))
                }

                localAudioSource = factory.createAudioSource(audioConstraints)
                localAudioTrack = factory.createAudioTrack("momo_audio_track", localAudioSource).apply {
                    setEnabled(!isMutedState)
                }

                localAudioTrack?.let { track ->
                    val sender = pc.addTrack(track, listOf("momo_media_stream"))
                    sender?.let { rtpSender ->
                        try {
                            val params = rtpSender.parameters
                            for (encoding in params.encodings) {
                                encoding.minBitrateBps = 10_000
                                encoding.maxBitrateBps = 26_000
                            }
                            rtpSender.parameters = params
                        } catch (_: Throwable) {}
                    }
                }

                if (callType == "video") {
                    attachLocalVideoInternal(appContext, factory, pc)
                }

                mainHandler.post { onReady?.invoke() }
            } catch (t: Throwable) {
                cleanupSessionInternal()
                mainHandler.post { onError?.invoke(t.localizedMessage ?: "Session Error") }
            }
        }
    }

    /**
     * Dynamically upgrades an active voice call to video with lip-sync and renegotiation.
     */
    fun upgradeToVideoCall(context: Context, sendRenegotiationOffer: Boolean) {
        val appContext = context.applicationContext
        currentCallType = "video"
        webrtcExecutor.execute {
            val factory = peerConnectionFactory ?: return@execute
            val pc = peerConnection ?: return@execute
            if (localVideoTrackState == null) {
                attachLocalVideoInternal(appContext, factory, pc)
            }
            if (sendRenegotiationOffer) {
                createAndSendOfferInternal(pc, iceRestart = false)
            }
        }
    }

    /**
     * Cleanly stops camera capture and downgrades back to voice-only mode without dropping audio.
     */
    fun downgradeToVoiceCall(sendRenegotiationOffer: Boolean) {
        currentCallType = "audio"
        webrtcExecutor.execute {
            val pc = peerConnection
            cleanupLocalVideoInternal(pc)
            mainHandler.post {
                remoteVideoTrackState = null
            }
            if (pc != null && sendRenegotiationOffer) {
                createAndSendOfferInternal(pc, iceRestart = false)
            }
        }
    }

    private fun attachLocalVideoInternal(
        appContext: Context,
        factory: PeerConnectionFactory,
        pc: PeerConnection
    ) {
        val eglContext = eglBase?.eglBaseContext ?: return
        try {
            val enumerator = Camera2Enumerator(appContext)
            val deviceNames = enumerator.deviceNames
            val frontCam = deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
            val chosenCam = frontCam ?: deviceNames.firstOrNull() ?: return
            val isFront = enumerator.isFrontFacing(chosenCam)

            val capturer = enumerator.createCapturer(chosenCam, null) ?: return
            val texHelper = SurfaceTextureHelper.create("MomoVideoCapture", eglContext)
            val vSource = factory.createVideoSource(capturer.isScreencast)
            capturer.initialize(texHelper, appContext, vSource.capturerObserver)
            capturer.startCapture(640, 480, 24)

            val vTrack = factory.createVideoTrack("momo_video_track", vSource).apply {
                setEnabled(true)
            }

            val sender = pc.addTrack(vTrack, listOf("momo_media_stream"))
            sender?.let { rtpSender ->
                try {
                    val params = rtpSender.parameters
                    for (encoding in params.encodings) {
                        encoding.minBitrateBps = 150_000
                        encoding.maxBitrateBps = 850_000
                        encoding.maxFramerate = 24
                    }
                    rtpSender.parameters = params
                } catch (_: Throwable) {}
            }

            videoCapturer = capturer
            surfaceTextureHelper = texHelper
            localVideoSource = vSource
            localVideoSender = sender

            mainHandler.post {
                isFrontCameraState = isFront
                isCameraEnabledState = true
                localVideoTrackState = vTrack
            }
        } catch (_: Throwable) {}
    }

    private fun cleanupLocalVideoInternal(pc: PeerConnection?) {
        try {
            localVideoSender?.let { sender ->
                pc?.removeTrack(sender)
            }
        } catch (_: Throwable) {}
        localVideoSender = null

        val trackToDispose = localVideoTrackState
        mainHandler.post {
            localVideoTrackState = null
            isCameraEnabledState = true
        }
        try {
            trackToDispose?.setEnabled(false)
            trackToDispose?.dispose()
        } catch (_: Throwable) {}

        try {
            videoCapturer?.stopCapture()
        } catch (_: Throwable) {}
        try {
            videoCapturer?.dispose()
        } catch (_: Throwable) {}
        videoCapturer = null

        try {
            localVideoSource?.dispose()
        } catch (_: Throwable) {}
        localVideoSource = null

        try {
            surfaceTextureHelper?.dispose()
        } catch (_: Throwable) {}
        surfaceTextureHelper = null
    }

    fun flipCamera() {
        webrtcExecutor.execute {
            val camCapturer = videoCapturer as? CameraVideoCapturer ?: return@execute
            try {
                camCapturer.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
                    override fun onCameraSwitchDone(isFrontCamera: Boolean) {
                        mainHandler.post {
                            isFrontCameraState = isFrontCamera
                        }
                    }

                    override fun onCameraSwitchError(errorDescription: String?) {}
                })
            } catch (_: Throwable) {}
        }
    }

    fun setCameraEnabled(enabled: Boolean) {
        isCameraEnabledState = enabled
        webrtcExecutor.execute {
            try {
                localVideoTrackState?.setEnabled(enabled)
            } catch (_: Throwable) {}
        }
    }

    fun createAndSendOffer(iceRestart: Boolean = false) {
        webrtcExecutor.execute {
            val pc = peerConnection ?: return@execute
            createAndSendOfferInternal(pc, iceRestart)
        }
    }

    private fun createAndSendOfferInternal(pc: PeerConnection, iceRestart: Boolean) {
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
                val rawOffer = desc ?: return
                val tunedSdp = tuneOpusAudio(rawOffer.description)
                val tunedOffer = SessionDescription(rawOffer.type, tunedSdp)
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        if (!iceRestart && !isConnectedOnce) {
                            scheduleTcpFallbackIfUdpBlocked()
                        }
                        mainHandler.post {
                            onLocalSdpCreated?.invoke("offer", tunedOffer.description)
                        }
                    }
                }, tunedOffer)
            }
        }, constraints)
    }

    fun onRemoteOfferReceived(sdp: String) {
        webrtcExecutor.execute {
            val pc = peerConnection ?: return@execute
            if (sdp.contains("m=video", ignoreCase = true) && currentCallType != "video") {
                currentCallType = "video"
            }
            val remoteOffer = SessionDescription(SessionDescription.Type.OFFER, sdp)
            pc.setRemoteDescription(object : SimpleSdpObserver() {
                override fun onSetSuccess() {
                    isRemoteDescriptionSet = true
                    drainPendingRemoteCandidates()
                    createAndSendAnswerInternal()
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
                val rawAnswer = desc ?: return
                val tunedSdp = tuneOpusAudio(rawAnswer.description)
                val tunedAnswer = SessionDescription(rawAnswer.type, tunedSdp)
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        if (!isConnectedOnce) {
                            scheduleTcpFallbackIfUdpBlocked()
                        }
                        mainHandler.post {
                            onLocalSdpCreated?.invoke("answer", tunedAnswer.description)
                        }
                    }
                }, tunedAnswer)
            }
        }, constraints)
    }

    private fun scheduleTcpFallbackIfUdpBlocked() {
        if (isConnectedOnce || isTcpFallbackActivated || cachedTcpTurnServers.isEmpty()) return
        cancelTcpFallback()
        val runnable = Runnable {
            activateTcpFallbackInternal()
        }
        tcpFallbackRunnable = runnable
        mainHandler.postDelayed(runnable, UDP_BLOCK_FALLBACK_TIMEOUT_MS)
    }

    private fun cancelTcpFallback() {
        tcpFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        tcpFallbackRunnable = null
    }

    private fun activateTcpFallbackInternal(): Boolean {
        if (isConnectedOnce || isTcpFallbackActivated || cachedTcpTurnServers.isEmpty()) return false
        isTcpFallbackActivated = true
        cancelTcpFallback()

        webrtcExecutor.execute {
            val pc = peerConnection ?: return@execute
            try {
                val combinedServers = cachedUdpTurnServers + cachedTcpTurnServers
                pc.setConfiguration(buildRtcConfig(combinedServers))
                if (isCallerRole) {
                    createAndSendOfferInternal(pc, iceRestart = true)
                }
            } catch (_: Throwable) {}
        }
        return true
    }

    private fun tuneOpusAudio(sdp: String): String {
        val lines = sdp.split("\r\n").toMutableList()
        var opusPayload: String? = null
        var rtpmapIndex = -1

        for (i in lines.indices) {
            val line = lines[i]
            if (line.startsWith("a=rtpmap:") && line.contains("opus/48000", ignoreCase = true)) {
                opusPayload = line.removePrefix("a=rtpmap:").substringBefore(" ")
                rtpmapIndex = i
                break
            }
        }
        if (opusPayload == null || rtpmapIndex == -1) return sdp

        val desiredParams = linkedMapOf(
            "minptime" to "20",
            "useinbandfec" to "1",
            "usedtx" to "0",
            "stereo" to "0",
            "sprop-stereo" to "0",
            "maxplaybackrate" to "48000",
            "maxaveragebitrate" to "26000"
        )

        val fmtpPrefix = "a=fmtp:$opusPayload "
        var fmtpIndex = -1
        for (i in lines.indices) {
            if (lines[i].startsWith(fmtpPrefix)) {
                fmtpIndex = i
                break
            }
        }

        if (fmtpIndex != -1) {
            val existingMap = linkedMapOf<String, String>()
            val existingParts = lines[fmtpIndex].removePrefix(fmtpPrefix).split(";")
            for (part in existingParts) {
                val trimmed = part.trim()
                if (trimmed.contains("=")) {
                    val key = trimmed.substringBefore("=").trim()
                    val value = trimmed.substringAfter("=").trim()
                    existingMap[key] = value
                }
            }
            existingMap.putAll(desiredParams)
            val merged = existingMap.entries.joinToString(";") { "${it.key}=${it.value}" }
            lines[fmtpIndex] = "$fmtpPrefix$merged"
        } else {
            val formatted = desiredParams.entries.joinToString(";") { "${it.key}=${it.value}" }
            lines.add(rtpmapIndex + 1, "$fmtpPrefix$formatted")
        }

        return lines.joinToString("\r\n")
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
        cancelTcpFallback()
        isRemoteDescriptionSet = false
        isConnectedOnce = false
        isTcpFallbackActivated = false
        pendingRemoteCandidates.clear()
        isMutedState = false

        cleanupLocalVideoInternal(peerConnection)
        mainHandler.post {
            remoteVideoTrackState = null
        }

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
                                            if (nominated) break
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
                mainHandler.postDelayed(this, 1500L)
            }
        }
        statsRunnable = runnable
        mainHandler.postDelayed(runnable, 500L)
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
                    isConnectedOnce = true
                    cancelTcpFallback()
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
                    if (!activateTcpFallbackInternal()) {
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

        override fun onConnectionChange(newState: PeerConnection.PeerConnectionState?) {
            when (newState) {
                PeerConnection.PeerConnectionState.CONNECTED -> {
                    isConnectedOnce = true
                    cancelTcpFallback()
                    cancelIceRestart()
                    startStatsPolling()
                    mainHandler.post {
                        onPeerConnected?.invoke()
                    }
                }
                PeerConnection.PeerConnectionState.FAILED -> {
                    if (!activateTcpFallbackInternal()) {
                        mainHandler.post {
                            onConnectionFailed?.invoke()
                        }
                    }
                }
                else -> {}
            }
        }

        override fun onTrack(transceiver: RtpTransceiver?) {
            val track = transceiver?.receiver?.track()
            if (track is VideoTrack) {
                mainHandler.post {
                    remoteVideoTrackState = track
                }
            }
        }

        override fun onRemoveTrack(receiver: RtpReceiver?) {
            val track = receiver?.track()
            if (track is VideoTrack) {
                mainHandler.post {
                    if (remoteVideoTrackState == track) {
                        remoteVideoTrackState = null
                    }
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
