package com.personal.momo.UI_Screens.Call

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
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
import org.webrtc.RtpParameters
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
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Self-contained Native WebRTC Engine:
 * - 100% Pure UDP Cloudflare TURN relay (zero TCP head-of-line blocking)
 * - H.264 #1 hardware codec lock (VP9 removed, VP8 kept only as last-resort backup)
 * - 960x540 @ 24fps capture with smooth 4-gear ladder (100 / 220 / 480 / 1100 kbps @ 24fps target)
 * - 3-Rule Smart System (dynamic baseline RTT, 3-zone hysteresis + pipe headroom, anti-oscillation cooldown)
 * - Verified RtpSender.setParameters() result handling with clean retry
 * - Audio-First VIP QoS with untouched voice clarity & zero-upload audio mute
 * - Live Android NetworkCallback watchdog + auto-retry for seamless Wi-Fi <-> Mobile Data handover
 */
object WebRtcEngine {

    private const val CLOUDFLARE_TURN_KEY_ID = "eea024a3176def60fe1500f151b3aaf9"
    private const val CLOUDFLARE_TURN_API_TOKEN = "7aaa03027d0e5926c1803d6a9c0cdeb78b8e6bed6b086eb9d64d8f67c8990124"
    private const val TURN_CACHE_DURATION_MS = 12 * 60 * 60 * 1000L // 12 hours
    private const val NATIVE_AUDIO_SAMPLE_RATE = 48_000

    // Crisp mobile video capture & SDP downlink cap
    private const val VIDEO_CAPTURE_WIDTH = 960
    private const val VIDEO_CAPTURE_HEIGHT = 540
    private const val VIDEO_CAPTURE_FPS = 24
    private const val VIDEO_SDP_CAP_KBPS = 1100

    // Adaptive Video Bitrate Floor & Audio Headroom Reserve
    private const val VIDEO_MIN_BITRATE_BPS = 45_000
    private const val AUDIO_RESERVE_BPS = 34_000

    // Polling, Reconnect & 3-Zone Dynamic Baseline Hysteresis
    private const val STATS_POLL_INTERVAL_MS = 1500L
    private const val GEAR_UP_STABLE_TICKS_REQUIRED = 5 // ~7.5 seconds of clean stability before stepping up
    private const val MODERATE_DOWN_TICKS_REQUIRED = 2 // ~3 seconds before dropping 1 step
    private const val RECOVERY_DEBOUNCE_MS = 1800L
    private const val RECONNECT_RETRY_INTERVAL_MS = 2800L
    private const val MAX_RECONNECT_RETRIES = 12

    private const val INITIAL_BASELINE_RTT_CAP_MS = 250.0
    private const val UPGRADE_EXTRA_RTT_LIMIT_MS = 25.0
    private const val MILD_DROP_EXTRA_RTT_MS = 45.0
    private const val MODERATE_DROP_EXTRA_RTT_MS = 100.0
    private const val SEVERE_DROP_EXTRA_RTT_MS = 170.0
    private const val FAILED_UPGRADE_WINDOW_MS = 15_000L
    private const val STABLE_COOLDOWN_RESET_MS = 35_000L
    private val GEAR_UP_COOLDOWN_STEPS_MS = longArrayOf(15_000L, 30_000L, 60_000L)

    private enum class VideoGear(
        val level: Int,
        val maxBitrateBps: Int,
        val maxFps: Int,
        val scaleDownBy: Double,
        val minUpgradeBudgetBps: Int,
        val degradation: RtpParameters.DegradationPreference
    ) {
        SURVIVAL(1, 100_000, 24, 3.75, 0, RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE),
        LOW(2, 220_000, 24, 2.0, 190_000, RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE),
        BALANCED(3, 480_000, 24, 1.5, 360_000, RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE),
        CRISP(4, 1_100_000, 24, 1.0, 650_000, RtpParameters.DegradationPreference.MAINTAIN_FRAMERATE);

        companion object {
            fun fromLevel(level: Int): VideoGear {
                return when (level.coerceIn(1, 4)) {
                    1 -> SURVIVAL
                    2 -> LOW
                    3 -> BALANCED
                    else -> CRISP
                }
            }
        }
    }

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
    private var localAudioSender: RtpSender? = null

    private var videoCapturer: VideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var localVideoSource: VideoSource? = null
    private var localVideoSender: RtpSender? = null

    private var currentVideoGear: VideoGear = VideoGear.CRISP
    private var currentVideoMaxBitrateBps: Int = VideoGear.CRISP.maxBitrateBps
    private var baselineRttMs: Double = 0.0
    private var stableUpTicks: Int = 0
    private var badDownTicks: Int = 0
    private var prevRemotePacketsLost: Long = -1L
    private var prevOutboundPacketsSent: Long = -1L
    private var prevInboundFramesDecoded: Long = -1L
    private var inboundFrozenTicks: Int = 0

    // Anti-oscillation cooldown state
    private var lastGearUpTimestampMs: Long = 0L
    private var gearUpCooldownUntilMs: Long = 0L
    private var failedGearUpCount: Int = 0
    private var lastAppliedGearStartMs: Long = 0L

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
    @Volatile
    private var currentCallType: String = "audio"

    private var cachedUdpTurnServers: List<PeerConnection.IceServer> = emptyList()
    private var turnCacheExpiryMs: Long = 0L

    private val pendingRemoteCandidates = CopyOnWriteArrayList<IceCandidate>()

    private var statsRunnable: Runnable? = null
    private var reconnectRetryRunnable: Runnable? = null
    private var reconnectRetryAttempts: Int = 0
    private var lastRecoveryTriggerMs: Long = 0L

    // Live Android Network Watchdog for Wi-Fi <-> Mobile Data handover
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var activeNetworkHandle: Long = -1L

    // Signaling & State Callbacks
    var onLocalIceCandidate: ((sdpMid: String, sdpMLineIndex: Int, sdp: String) -> Unit)? = null
    var onLocalSdpCreated: ((type: String, sdp: String) -> Unit)? = null
    var onIceStateChanged: ((state: PeerConnection.IceConnectionState) -> Unit)? = null
    var onPeerConnected: (() -> Unit)? = null
    var onPeerDisconnected: (() -> Unit)? = null
    var onLatencyUpdated: ((latencyMs: Int) -> Unit)? = null
    var onVideoQualityUpdated: ((outgoingP: Int, incomingP: Int) -> Unit)? = null
    var onConnectionFailed: (() -> Unit)? = null
    var onNetworkRecoveryNeeded: ((isCaller: Boolean, reason: String) -> Unit)? = null

    fun hasActiveSession(): Boolean = peerConnection != null

    fun preWarmAsync(context: Context, enableVideoSupport: Boolean = true) {
        val appContext = context.applicationContext
        webrtcExecutor.execute {
            preWarmSync(appContext)
            ensureUdpTurnServersCachedSync()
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

    private fun ensureUdpTurnServersCachedSync() {
        val now = System.currentTimeMillis()
        if (cachedUdpTurnServers.isNotEmpty() && now < turnCacheExpiryMs) {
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

                for (i in 0 until serversArray.length()) {
                    val item = serversArray.optJSONObject(i) ?: continue
                    val urlsArray = item.optJSONArray("urls") ?: continue
                    val username = item.optString("username", "")
                    val credential = item.optString("credential", "")

                    val udpUrls = mutableListOf<String>()
                    for (j in 0 until urlsArray.length()) {
                        val u = urlsArray.optString(j)
                        if ((u.startsWith("turn:") || u.startsWith("turns:")) &&
                            u.contains("transport=udp", ignoreCase = true)
                        ) {
                            udpUrls.add(u)
                        }
                    }

                    if (udpUrls.isNotEmpty()) {
                        val builder = PeerConnection.IceServer.builder(udpUrls)
                        if (username.isNotBlank()) builder.setUsername(username)
                        if (credential.isNotBlank()) builder.setPassword(credential)
                        udpTurnServers.add(builder.createIceServer())
                    }
                }

                if (udpTurnServers.isNotEmpty()) {
                    cachedUdpTurnServers = udpTurnServers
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
            resetAdaptiveBrainState()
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
                ensureUdpTurnServersCachedSync()
                val pc = factory.createPeerConnection(buildRtcConfig(cachedUdpTurnServers), peerObserver)
                if (pc == null) {
                    mainHandler.post { onError?.invoke("PeerConnection Failed") }
                    return@execute
                }
                peerConnection = pc

                val audioConstraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googHighpassFilter", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "false"))
                }

                localAudioSource = factory.createAudioSource(audioConstraints)
                localAudioTrack = factory.createAudioTrack("momo_audio_track", localAudioSource).apply {
                    setEnabled(!isMutedState)
                }

                localAudioTrack?.let { track ->
                    val sender = pc.addTrack(track, listOf("momo_media_stream"))
                    localAudioSender = sender
                    sender?.let { rtpSender ->
                        try {
                            val params = rtpSender.parameters
                            for (encoding in params.encodings) {
                                encoding.active = !isMutedState
                                encoding.minBitrateBps = 10_000
                                encoding.maxBitrateBps = 26_000
                                encoding.bitratePriority = 4.0
                                encoding.networkPriority = 3 // Priority.HIGH for VIP audio
                            }
                            rtpSender.setParameters(params)
                        } catch (_: Throwable) {}
                    }
                }

                if (callType == "video") {
                    attachLocalVideoInternal(appContext, factory, pc)
                }

                registerNetworkWatchdog(appContext)
                mainHandler.post { onReady?.invoke() }
            } catch (t: Throwable) {
                cleanupSessionInternal()
                mainHandler.post { onError?.invoke(t.localizedMessage ?: "Session Error") }
            }
        }
    }

    /**
     * Dynamically upgrades an active voice call to adaptive 540p video with lip-sync.
     */
    fun upgradeToVideoCall(context: Context, sendRenegotiationOffer: Boolean) {
        val appContext = context.applicationContext
        currentCallType = "video"
        webrtcExecutor.execute {
            resetAdaptiveBrainState()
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
                onVideoQualityUpdated?.invoke(0, 0)
            }
            if (pc != null && sendRenegotiationOffer) {
                createAndSendOfferInternal(pc, iceRestart = false)
            }
        }
    }

    private fun resetAdaptiveBrainState() {
        currentVideoGear = VideoGear.CRISP
        currentVideoMaxBitrateBps = VideoGear.CRISP.maxBitrateBps
        baselineRttMs = 0.0
        stableUpTicks = 0
        badDownTicks = 0
        prevRemotePacketsLost = -1L
        prevOutboundPacketsSent = -1L
        prevInboundFramesDecoded = -1L
        inboundFrozenTicks = 0
        lastGearUpTimestampMs = 0L
        gearUpCooldownUntilMs = 0L
        failedGearUpCount = 0
        lastAppliedGearStartMs = System.currentTimeMillis()
    }

    private fun resetBaselineAndCooldown() {
        baselineRttMs = 0.0
        stableUpTicks = 0
        badDownTicks = 0
        lastGearUpTimestampMs = 0L
        gearUpCooldownUntilMs = 0L
        failedGearUpCount = 0
        lastAppliedGearStartMs = System.currentTimeMillis()
    }

    private fun normalizeResolutionP(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 0
        val shortSide = minOf(width, height)
        return when {
            abs(shortSide - 1080) <= 16 -> 1080
            abs(shortSide - 720) <= 16 -> 720
            abs(shortSide - 540) <= 12 -> 540
            abs(shortSide - 480) <= 12 -> 480
            abs(shortSide - 360) <= 12 -> 360
            abs(shortSide - 270) <= 12 -> 270
            abs(shortSide - 180) <= 12 -> 180
            abs(shortSide - 144) <= 12 -> 144
            else -> shortSide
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

            // Capture at 960x540 @ 24fps for low CPU load, low latency, and crisp mobile clarity
            capturer.startCapture(VIDEO_CAPTURE_WIDTH, VIDEO_CAPTURE_HEIGHT, VIDEO_CAPTURE_FPS)

            val vTrack = factory.createVideoTrack("momo_video_track", vSource).apply {
                setEnabled(true)
            }

            val sender = pc.addTrack(vTrack, listOf("momo_media_stream"))
            sender?.let { rtpSender ->
                applyVideoSenderGear(rtpSender, VideoGear.CRISP, VideoGear.CRISP.maxBitrateBps)
            }

            videoCapturer = capturer
            surfaceTextureHelper = texHelper
            localVideoSource = vSource
            localVideoSender = sender
            currentVideoGear = VideoGear.CRISP
            currentVideoMaxBitrateBps = VideoGear.CRISP.maxBitrateBps
            lastAppliedGearStartMs = System.currentTimeMillis()

            mainHandler.post {
                isFrontCameraState = isFront
                isCameraEnabledState = true
                localVideoTrackState = vTrack
            }
        } catch (_: Throwable) {}
    }

    private fun applyVideoSenderGear(
        rtpSender: RtpSender,
        gear: VideoGear,
        targetMaxBitrateBps: Int
    ): Boolean {
        return try {
            val clampedMaxBps = targetMaxBitrateBps.coerceIn(VIDEO_MIN_BITRATE_BPS, gear.maxBitrateBps)
            val params = rtpSender.parameters
            params.degradationPreference = gear.degradation
            for (encoding in params.encodings) {
                encoding.minBitrateBps = VIDEO_MIN_BITRATE_BPS
                encoding.maxBitrateBps = clampedMaxBps
                encoding.maxFramerate = gear.maxFps
                encoding.scaleResolutionDownBy = gear.scaleDownBy
                encoding.bitratePriority = 1.0
                encoding.networkPriority = 1 // Priority.LOW so VIP audio always wins on congested towers
            }
            val applied = rtpSender.setParameters(params)
            if (applied) {
                currentVideoGear = gear
                currentVideoMaxBitrateBps = clampedMaxBps
            }
            applied
        } catch (_: Throwable) {
            false
        }
    }

    private fun adaptVideoGearForMetrics(
        rttMs: Int,
        packetLossPercent: Double,
        availableOutgoingBitrateBps: Int
    ) {
        val sender = localVideoSender ?: return
        if (currentCallType != "video") return

        val nowMs = System.currentTimeMillis()

        // 1. Track dynamic baseline RTT for the active network
        if (baselineRttMs <= 0.0) {
            baselineRttMs = rttMs.toDouble().coerceAtMost(INITIAL_BASELINE_RTT_CAP_MS)
        } else if (rttMs < baselineRttMs) {
            baselineRttMs = rttMs.toDouble()
        } else if (packetLossPercent < 0.5 && (rttMs - baselineRttMs) < MILD_DROP_EXTRA_RTT_MS) {
            baselineRttMs = (baselineRttMs + 0.15).coerceAtMost(rttMs.toDouble())
        }

        val extraDelayMs = (rttMs - baselineRttMs).coerceAtLeast(0.0)
        val hasPipeEstimate = availableOutgoingBitrateBps > 0
        val pipeVideoBudgetBps = if (hasPipeEstimate) {
            ((availableOutgoingBitrateBps - AUDIO_RESERVE_BPS) * 0.78)
                .roundToInt()
                .coerceAtLeast(VIDEO_MIN_BITRATE_BPS)
        } else {
            currentVideoGear.maxBitrateBps
        }

        // 2. Evaluate DROP zone target from extra delay, packet loss %, severe RTT ceiling, and pipe headroom
        var dropGear = when {
            extraDelayMs > SEVERE_DROP_EXTRA_RTT_MS || packetLossPercent > 6.0 || rttMs > 450 -> VideoGear.SURVIVAL
            extraDelayMs > MODERATE_DROP_EXTRA_RTT_MS || packetLossPercent > 3.0 || rttMs > 320 -> VideoGear.LOW
            extraDelayMs > MILD_DROP_EXTRA_RTT_MS || packetLossPercent > 1.0 -> VideoGear.BALANCED
            else -> VideoGear.CRISP
        }

        if (hasPipeEstimate) {
            val pipeDropGear = when {
                pipeVideoBudgetBps < 140_000 -> VideoGear.SURVIVAL
                pipeVideoBudgetBps < 280_000 -> VideoGear.LOW
                pipeVideoBudgetBps < 540_000 -> VideoGear.BALANCED
                else -> VideoGear.CRISP
            }
            if (pipeDropGear.level < dropGear.level) {
                dropGear = pipeDropGear
            }
        }

        // Reset backoff cooldown after sustained stability
        if (failedGearUpCount > 0 &&
            lastAppliedGearStartMs > 0L &&
            (nowMs - lastAppliedGearStartMs) >= STABLE_COOLDOWN_RESET_MS &&
            dropGear.level >= currentVideoGear.level
        ) {
            failedGearUpCount = 0
            gearUpCooldownUntilMs = 0L
        }

        // 3. 3-Zone Decision: Drop fast | Hold steady | Upgrade calmly with cooldown & headroom
        val previousGear = currentVideoGear
        var nextGear = previousGear
        var shouldTriggerCooldownOnDrop = false

        if (dropGear.level < previousGear.level) {
            stableUpTicks = 0
            badDownTicks++
            val isSevereDrop = extraDelayMs > SEVERE_DROP_EXTRA_RTT_MS ||
                packetLossPercent > 6.0 ||
                rttMs > 450 ||
                (previousGear.level - dropGear.level) >= 2
            if (isSevereDrop || badDownTicks >= MODERATE_DOWN_TICKS_REQUIRED) {
                nextGear = dropGear
                badDownTicks = 0
                shouldTriggerCooldownOnDrop = lastGearUpTimestampMs > 0L &&
                    (nowMs - lastGearUpTimestampMs) <= FAILED_UPGRADE_WINDOW_MS
            }
        } else {
            badDownTicks = 0
            if (previousGear.level < VideoGear.CRISP.level) {
                val candidateGear = VideoGear.fromLevel(previousGear.level + 1)
                val cooldownElapsed = nowMs >= gearUpCooldownUntilMs
                val nearBaseline = extraDelayMs <= UPGRADE_EXTRA_RTT_LIMIT_MS
                val cleanLoss = packetLossPercent <= 0.3
                val enoughHeadroom = hasPipeEstimate && pipeVideoBudgetBps >= candidateGear.minUpgradeBudgetBps

                if (cooldownElapsed && nearBaseline && cleanLoss && enoughHeadroom) {
                    stableUpTicks++
                    if (stableUpTicks >= GEAR_UP_STABLE_TICKS_REQUIRED) {
                        nextGear = candidateGear
                        stableUpTicks = 0
                    }
                } else {
                    // Hold zone
                    stableUpTicks = 0
                }
            } else {
                stableUpTicks = 0
            }
        }

        val targetMaxBps = if (hasPipeEstimate) {
            minOf(nextGear.maxBitrateBps, pipeVideoBudgetBps).coerceAtLeast(VIDEO_MIN_BITRATE_BPS)
        } else {
            nextGear.maxBitrateBps
        }

        val gearChanged = nextGear != previousGear
        val bitrateShiftedSignificantly = abs(targetMaxBps - currentVideoMaxBitrateBps) >= 50_000

        if (gearChanged || bitrateShiftedSignificantly) {
            val applied = applyVideoSenderGear(sender, nextGear, targetMaxBps)
            if (applied) {
                if (gearChanged) {
                    lastAppliedGearStartMs = nowMs
                    if (nextGear.level > previousGear.level) {
                        lastGearUpTimestampMs = nowMs
                    } else if (shouldTriggerCooldownOnDrop) {
                        val cooldownIdx = failedGearUpCount.coerceIn(0, GEAR_UP_COOLDOWN_STEPS_MS.lastIndex)
                        gearUpCooldownUntilMs = nowMs + GEAR_UP_COOLDOWN_STEPS_MS[cooldownIdx]
                        failedGearUpCount = (failedGearUpCount + 1).coerceAtMost(GEAR_UP_COOLDOWN_STEPS_MS.size)
                        lastGearUpTimestampMs = 0L
                    }
                }
            } else if (gearChanged) {
                // Retry smoothly on next stats tick without recording a false gear state
                if (nextGear.level < previousGear.level) {
                    badDownTicks = MODERATE_DOWN_TICKS_REQUIRED
                } else if (nextGear.level > previousGear.level) {
                    stableUpTicks = GEAR_UP_STABLE_TICKS_REQUIRED
                }
            }
        }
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
                val tunedSdp = tuneMediaSdp(rawOffer.description)
                val tunedOffer = SessionDescription(rawOffer.type, tunedSdp)
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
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
                val tunedSdp = tuneMediaSdp(rawAnswer.description)
                val tunedAnswer = SessionDescription(rawAnswer.type, tunedSdp)
                pc.setLocalDescription(object : SimpleSdpObserver() {
                    override fun onSetSuccess() {
                        mainHandler.post {
                            onLocalSdpCreated?.invoke("answer", tunedAnswer.description)
                        }
                    }
                }, tunedAnswer)
            }
        }, constraints)
    }

    private fun tuneMediaSdp(sdp: String): String {
        val lines = sdp.split("\r\n").toMutableList()
        var opusPayload: String? = null
        var rtpmapIndex = -1

        for (i in lines.indices) {
            val line = lines[i]
            if (opusPayload == null && line.startsWith("a=rtpmap:") && line.contains("opus/48000", ignoreCase = true)) {
                opusPayload = line.removePrefix("a=rtpmap:").substringBefore(" ")
                rtpmapIndex = i
                break
            }
        }

        // Audio SDP tuning: untouched natural voice clarity (DTX stays OFF; only explicit Mute stops audio upload)
        if (opusPayload != null && rtpmapIndex != -1) {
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
        }

        // Video SDP tuning: Lock H.264 #1, completely drop VP9 (+ its RTX), keep VP8 strictly as last emergency fallback
        prioritizeH264AndRemoveVp9(lines)

        // Cap incoming video bandwidth at 1100 kbps to match CRISP 540p gear cleanly
        val updatedVideoIdx = lines.indexOfFirst { it.startsWith("m=video ") }
        if (updatedVideoIdx != -1) {
            var existingBandwidthIdx = -1
            var insertIdx = updatedVideoIdx + 1
            for (i in (updatedVideoIdx + 1) until lines.size) {
                val l = lines[i]
                if (l.startsWith("m=")) break
                if (l.startsWith("c=")) {
                    insertIdx = i + 1
                }
                if (l.startsWith("b=AS:")) {
                    existingBandwidthIdx = i
                    break
                }
            }
            if (existingBandwidthIdx != -1) {
                lines[existingBandwidthIdx] = "b=AS:$VIDEO_SDP_CAP_KBPS"
            } else {
                lines.add(insertIdx, "b=AS:$VIDEO_SDP_CAP_KBPS")
            }
        }

        return lines.joinToString("\r\n")
    }

    private fun prioritizeH264AndRemoveVp9(lines: MutableList<String>) {
        val videoStart = lines.indexOfFirst { it.startsWith("m=video ") }
        if (videoStart == -1) return

        var videoEnd = lines.size
        for (i in (videoStart + 1) until lines.size) {
            if (lines[i].startsWith("m=")) {
                videoEnd = i
                break
            }
        }

        val mParts = lines[videoStart].trim().split(" ")
        if (mParts.size <= 3) return
        val headerPrefix = mParts.take(3)
        val allPayloadTypes = mParts.drop(3)

        val ptToCodec = mutableMapOf<String, String>()
        val rtxToApt = mutableMapOf<String, String>()

        for (i in (videoStart + 1) until videoEnd) {
            val line = lines[i]
            if (line.startsWith("a=rtpmap:")) {
                val rest = line.removePrefix("a=rtpmap:")
                val pt = rest.substringBefore(" ").trim()
                val codec = rest.substringAfter(" ", "").substringBefore("/").trim().uppercase()
                if (pt.isNotEmpty() && codec.isNotEmpty()) {
                    ptToCodec[pt] = codec
                }
            } else if (line.startsWith("a=fmtp:")) {
                val rest = line.removePrefix("a=fmtp:")
                val pt = rest.substringBefore(" ").trim()
                val params = rest.substringAfter(" ", "")
                val aptPart = params.split(";").map { it.trim() }.firstOrNull { it.startsWith("apt=") }
                if (aptPart != null && pt.isNotEmpty()) {
                    rtxToApt[pt] = aptPart.removePrefix("apt=").trim()
                }
            }
        }

        val baseVp9Pts = ptToCodec.filterValues { it == "VP9" }.keys
        val baseH264Pts = ptToCodec.filterValues { it == "H264" }.keys
        val baseVp8Pts = ptToCodec.filterValues { it == "VP8" }.keys

        // Safety guard: never strip codecs if neither H.264 nor VP8 exists in the SDP
        if (baseH264Pts.isEmpty() && baseVp8Pts.isEmpty()) return

        val removedPts = mutableSetOf<String>()
        removedPts.addAll(baseVp9Pts)
        for ((rtxPt, apt) in rtxToApt) {
            if (apt in baseVp9Pts) {
                removedPts.add(rtxPt)
            }
        }

        val h264Group = mutableListOf<String>()
        val vp8Group = mutableListOf<String>()
        val otherGroup = mutableListOf<String>()

        for (pt in allPayloadTypes) {
            if (pt in removedPts) continue
            val codec = ptToCodec[pt]
            val apt = rtxToApt[pt]
            when {
                pt in baseH264Pts || (codec == "RTX" && apt in baseH264Pts) -> h264Group.add(pt)
                pt in baseVp8Pts || (codec == "RTX" && apt in baseVp8Pts) -> vp8Group.add(pt)
                else -> otherGroup.add(pt)
            }
        }

        val reorderedPts = h264Group + otherGroup + vp8Group
        if (reorderedPts.isEmpty()) return

        lines[videoStart] = (headerPrefix + reorderedPts).joinToString(" ")

        if (removedPts.isNotEmpty()) {
            val iterator = lines.listIterator(videoStart + 1)
            var currentIndex = videoStart + 1
            while (iterator.hasNext() && currentIndex < videoEnd) {
                val line = iterator.next()
                currentIndex++
                val payloadToken = when {
                    line.startsWith("a=rtpmap:") -> line.removePrefix("a=rtpmap:").substringBefore(" ").trim()
                    line.startsWith("a=fmtp:") -> line.removePrefix("a=fmtp:").substringBefore(" ").trim()
                    line.startsWith("a=rtcp-fb:") -> line.removePrefix("a=rtcp-fb:").substringBefore(" ").trim()
                    else -> null
                }
                if (payloadToken != null && payloadToken in removedPts) {
                    iterator.remove()
                }
            }
        }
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

    /**
     * Explicit Mute stops outgoing audio track AND suspends audio RTP encoding so
     * muted microphone consumes zero uplink bandwidth during slow-speed calls.
     */
    fun setMute(isMuted: Boolean) {
        isMutedState = isMuted
        webrtcExecutor.execute {
            try {
                localAudioTrack?.setEnabled(!isMuted)
            } catch (_: Throwable) {}
            try {
                localAudioSender?.let { sender ->
                    val params = sender.parameters
                    for (encoding in params.encodings) {
                        encoding.active = !isMuted
                    }
                    sender.setParameters(params)
                }
            } catch (_: Throwable) {}
        }
    }

    fun endSession() {
        webrtcExecutor.execute {
            cleanupSessionInternal()
        }
    }

    private fun cleanupSessionInternal() {
        unregisterNetworkWatchdog()
        stopStatsPolling()
        cancelReconnectRetry()
        isRemoteDescriptionSet = false
        resetAdaptiveBrainState()
        pendingRemoteCandidates.clear()
        isMutedState = false
        lastRecoveryTriggerMs = 0L

        cleanupLocalVideoInternal(peerConnection)
        mainHandler.post {
            remoteVideoTrackState = null
            onVideoQualityUpdated?.invoke(0, 0)
        }

        localAudioSender = null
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

    private fun registerNetworkWatchdog(appContext: Context) {
        unregisterNetworkWatchdog()
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            activeNetworkHandle = -1L

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val handle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        network.networkHandle
                    } else {
                        network.hashCode().toLong()
                    }
                    if (activeNetworkHandle == -1L) {
                        activeNetworkHandle = handle
                        return
                    }
                    if (handle != activeNetworkHandle) {
                        activeNetworkHandle = handle
                        if (peerConnection != null) {
                            triggerNetworkRecovery(reason = "network_switch", startRetryLoop = true)
                        }
                    }
                }

                override fun onLost(network: Network) {
                    val handle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        network.networkHandle
                    } else {
                        network.hashCode().toLong()
                    }
                    if (activeNetworkHandle == handle) {
                        activeNetworkHandle = -2L
                        if (peerConnection != null) {
                            mainHandler.post {
                                onIceStateChanged?.invoke(PeerConnection.IceConnectionState.DISCONNECTED)
                            }
                        }
                    }
                }
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
            } else {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(request, callback)
            }
            connectivityManager = cm
            networkCallback = callback
        } catch (_: Throwable) {}
    }

    private fun unregisterNetworkWatchdog() {
        try {
            val cb = networkCallback
            if (cb != null) {
                connectivityManager?.unregisterNetworkCallback(cb)
            }
        } catch (_: Throwable) {}
        networkCallback = null
        connectivityManager = null
        activeNetworkHandle = -1L
    }

    private fun triggerNetworkRecovery(reason: String, startRetryLoop: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastRecoveryTriggerMs < RECOVERY_DEBOUNCE_MS) return
        lastRecoveryTriggerMs = now

        webrtcExecutor.execute {
            if (peerConnection == null) return@execute
            if (reason == "network_switch") {
                resetBaselineAndCooldown()
            }
            ensureUdpTurnServersCachedSync()
            mainHandler.post {
                onNetworkRecoveryNeeded?.invoke(isCallerRole, reason)
                if (startRetryLoop) {
                    scheduleReconnectRetry()
                }
            }
        }
    }

    private fun scheduleReconnectRetry(initialDelayMs: Long = RECONNECT_RETRY_INTERVAL_MS) {
        cancelReconnectRetry()
        val runnable = object : Runnable {
            override fun run() {
                if (peerConnection == null) {
                    cancelReconnectRetry()
                    return
                }
                if (reconnectRetryAttempts >= MAX_RECONNECT_RETRIES) {
                    cancelReconnectRetry()
                    return
                }
                reconnectRetryAttempts++
                lastRecoveryTriggerMs = System.currentTimeMillis()
                webrtcExecutor.execute {
                    if (peerConnection == null) return@execute
                    ensureUdpTurnServersCachedSync()
                    mainHandler.post {
                        onNetworkRecoveryNeeded?.invoke(isCallerRole, "retry_$reconnectRetryAttempts")
                    }
                }
                mainHandler.postDelayed(this, RECONNECT_RETRY_INTERVAL_MS)
            }
        }
        reconnectRetryRunnable = runnable
        mainHandler.postDelayed(runnable, initialDelayMs)
    }

    private fun cancelReconnectRetry() {
        reconnectRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        reconnectRetryRunnable = null
        reconnectRetryAttempts = 0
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
                            var availableOutgoingBitrateBps = 0
                            var fractionLostFromRemote: Double? = null
                            var totalRemoteLost: Long = -1L
                            var totalOutboundSent: Long = -1L
                            var outWidth = 0
                            var outHeight = 0
                            var inWidth = 0
                            var inHeight = 0
                            var inFramesDecoded = -1L

                            for (stats in report.statsMap.values) {
                                when (stats.type) {
                                    "candidate-pair" -> {
                                        val state = stats.members["state"] as? String
                                        val nominated = stats.members["nominated"] as? Boolean ?: false
                                        if (state == "succeeded" || nominated) {
                                            val rttSec = (stats.members["currentRoundTripTime"] as? Number)?.toDouble()
                                            if (rttSec != null && rttSec > 0.0) {
                                                rttMs = (rttSec * 1000.0).roundToInt().coerceAtLeast(1)
                                            }
                                            val availBps = (stats.members["availableOutgoingBitrate"] as? Number)?.toDouble()
                                            if (availBps != null && availBps > 0.0) {
                                                availableOutgoingBitrateBps = availBps.roundToInt()
                                            }
                                        }
                                    }
                                    "remote-inbound-rtp" -> {
                                        val kind = (stats.members["kind"] ?: stats.members["mediaType"]) as? String
                                        val isTargetKind = if (currentCallType == "video") {
                                            kind.equals("video", ignoreCase = true)
                                        } else {
                                            kind.equals("audio", ignoreCase = true)
                                        }
                                        if (isTargetKind || totalRemoteLost == -1L) {
                                            val fracLost = (stats.members["fractionLost"] as? Number)?.toDouble()
                                            if (fracLost != null && fracLost in 0.0..1.0) {
                                                fractionLostFromRemote = fracLost * 100.0
                                            }
                                            val lost = (stats.members["packetsLost"] as? Number)?.toLong()
                                            if (lost != null && lost >= 0L) {
                                                totalRemoteLost = lost
                                            }
                                        }
                                    }
                                    "outbound-rtp" -> {
                                        val kind = (stats.members["kind"] ?: stats.members["mediaType"]) as? String
                                        val isTargetKind = if (currentCallType == "video") {
                                            kind.equals("video", ignoreCase = true)
                                        } else {
                                            kind.equals("audio", ignoreCase = true)
                                        }
                                        if (isTargetKind || totalOutboundSent == -1L) {
                                            val sent = (stats.members["packetsSent"] as? Number)?.toLong()
                                            if (sent != null && sent >= 0L) {
                                                totalOutboundSent = sent
                                            }
                                        }
                                        if (currentCallType == "video" && kind.equals("video", ignoreCase = true)) {
                                            val w = (stats.members["frameWidth"] as? Number)?.toInt() ?: 0
                                            val h = (stats.members["frameHeight"] as? Number)?.toInt() ?: 0
                                            if (w > 0 && h > 0) {
                                                outWidth = w
                                                outHeight = h
                                            }
                                        }
                                    }
                                    "inbound-rtp" -> {
                                        val kind = (stats.members["kind"] ?: stats.members["mediaType"]) as? String
                                        if (currentCallType == "video" && kind.equals("video", ignoreCase = true)) {
                                            val w = (stats.members["frameWidth"] as? Number)?.toInt() ?: 0
                                            val h = (stats.members["frameHeight"] as? Number)?.toInt() ?: 0
                                            if (w > 0 && h > 0) {
                                                inWidth = w
                                                inHeight = h
                                            }
                                            val decoded = (stats.members["framesDecoded"] as? Number)?.toLong()
                                            if (decoded != null && decoded >= 0L) {
                                                inFramesDecoded = decoded
                                            }
                                        }
                                    }
                                }
                            }

                            var packetLossPercent = fractionLostFromRemote ?: 0.0
                            if (fractionLostFromRemote == null && totalRemoteLost >= 0L && totalOutboundSent >= 0L) {
                                if (prevRemotePacketsLost >= 0L && prevOutboundPacketsSent >= 0L) {
                                    val lostDelta = (totalRemoteLost - prevRemotePacketsLost).coerceAtLeast(0L)
                                    val sentDelta = (totalOutboundSent - prevOutboundPacketsSent).coerceAtLeast(0L)
                                    val totalDelta = sentDelta + lostDelta
                                    if (totalDelta > 0L) {
                                        packetLossPercent = (lostDelta.toDouble() / totalDelta.toDouble()) * 100.0
                                    }
                                }
                                prevRemotePacketsLost = totalRemoteLost
                                prevOutboundPacketsSent = totalOutboundSent
                            }

                            if (rttMs > 0) {
                                val rawOutP = normalizeResolutionP(outWidth, outHeight)
                                val rawInP = normalizeResolutionP(inWidth, inHeight)
                                webrtcExecutor.execute {
                                    adaptVideoGearForMetrics(
                                        rttMs = rttMs,
                                        packetLossPercent = packetLossPercent,
                                        availableOutgoingBitrateBps = availableOutgoingBitrateBps
                                    )
                                    val resolvedInP = if (currentCallType == "video" && rawInP > 0) {
                                        if (inFramesDecoded >= 0L) {
                                            if (prevInboundFramesDecoded >= 0L && inFramesDecoded == prevInboundFramesDecoded) {
                                                inboundFrozenTicks++
                                            } else {
                                                inboundFrozenTicks = 0
                                            }
                                            prevInboundFramesDecoded = inFramesDecoded
                                            if (inboundFrozenTicks >= 2) 0 else rawInP
                                        } else {
                                            rawInP
                                        }
                                    } else {
                                        prevInboundFramesDecoded = inFramesDecoded
                                        inboundFrozenTicks = 0
                                        0
                                    }
                                    mainHandler.post {
                                        onLatencyUpdated?.invoke(rttMs)
                                        val isVideoCall = currentCallType == "video"
                                        val effectiveOutP = if (isVideoCall && isCameraEnabledState && localVideoTrackState != null) {
                                            rawOutP
                                        } else {
                                            0
                                        }
                                        val effectiveInP = if (isVideoCall && remoteVideoTrackState != null) {
                                            resolvedInP
                                        } else {
                                            0
                                        }
                                        onVideoQualityUpdated?.invoke(effectiveOutP, effectiveInP)
                                    }
                                }
                            }
                        }
                    } catch (_: Throwable) {}
                }
                mainHandler.postDelayed(this, STATS_POLL_INTERVAL_MS)
            }
        }
        statsRunnable = runnable
        mainHandler.postDelayed(runnable, 500L)
    }

    private fun stopStatsPolling() {
        statsRunnable?.let { mainHandler.removeCallbacks(it) }
        statsRunnable = null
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
                    cancelReconnectRetry()
                    startStatsPolling()
                    mainHandler.post {
                        onPeerConnected?.invoke()
                    }
                }
                PeerConnection.IceConnectionState.DISCONNECTED -> {
                    scheduleReconnectRetry(initialDelayMs = 1200L)
                }
                PeerConnection.IceConnectionState.FAILED -> {
                    scheduleReconnectRetry(initialDelayMs = 600L)
                    mainHandler.post {
                        onConnectionFailed?.invoke()
                    }
                }
                PeerConnection.IceConnectionState.CLOSED -> {
                    stopStatsPolling()
                    cancelReconnectRetry()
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
                    cancelReconnectRetry()
                    startStatsPolling()
                    mainHandler.post {
                        onPeerConnected?.invoke()
                    }
                }
                PeerConnection.PeerConnectionState.FAILED -> {
                    scheduleReconnectRetry(initialDelayMs = 600L)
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
