package com.personal.momo.UI_Screens.Call

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.telephony.TelephonyManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import org.webrtc.PeerConnection
import java.util.Locale

/**
 * Pure Coordinator: Connects UI, AudioMan, WebRtcEngine, FirestoreCallService, FCM Wake-Up,
 * WhatsApp-style Calling -> Ringing -> Connecting / On another call / Declined handshakes,
 * Native Missed Call notifications, Two-Way Voice <-> Video Switch, live mute/camera sync,
 * and Wi-Fi <-> Mobile Data handover.
 */
object CallManager {
    var isCallActive by mutableStateOf(false)
    var isIncomingCall by mutableStateOf(false)
    var isConnecting by mutableStateOf(false)
    var isPeerConnected by mutableStateOf(false)
    var isVideoMode by mutableStateOf(false)
    var isCallMinimized by mutableStateOf(false)
    var connectionStage by mutableStateOf("Calling...")

    // Two-Way Mode Switch States ("video" / "audio" / null)
    var incomingModeSwitchRequest by mutableStateOf<String?>(null)
    var isWaitingForModeSwitch by mutableStateOf(false)
    var modeSwitchFeedbackMessage by mutableStateOf<String?>(null)

    var incomingCallerName by mutableStateOf("Momo")
    var currentChannelName by mutableStateOf("momo_private_voice_room")
    var currentCallType by mutableStateOf("audio")
    var latencyMs by mutableIntStateOf(0)
    var outgoingQualityP by mutableIntStateOf(0)
    var incomingQualityP by mutableIntStateOf(0)
    var isMuted by mutableStateOf(false)
    var isPartnerMuted by mutableStateOf(false)
    var isPartnerCameraOn by mutableStateOf(true)

    private var activeCallerCode: Int = 1
    private var isLocalCaller: Boolean = false
    private var isCallSignalSent: Boolean = false
    private var isSessionReadyForOffer: Boolean = false
    private var isOfferDispatched: Boolean = false
    private var isSignalingListening: Boolean = false
    private var isTerminalNoticeActive: Boolean = false
    private var lastHandledCallTimestamp: Long = 0L
    var connectedAtTimestamp: Long = 0L
    private var appContext: Context? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var feedbackClearRunnable: Runnable? = null
    private var terminalDismissRunnable: Runnable? = null
    private var pendingRecoveryDispatchRunnable: Runnable? = null

    private const val STALE_FCM_CALL_EXPIRY_MS = 60_000L
    private const val CLOCK_SKEW_TOLERANCE_MS = 120_000L

    init {
        WebRtcEngine.onLocalSdpCreated = { type, sdp ->
            if (type == "offer") {
                FirestoreCallService.sendSdpOffer(sdp)
            } else if (type == "answer") {
                FirestoreCallService.sendSdpAnswer(sdp)
            }
        }

        WebRtcEngine.onLocalIceCandidate = { sdpMid, sdpMLineIndex, sdp ->
            FirestoreCallService.sendIceCandidate(isLocalCaller, sdpMid, sdpMLineIndex, sdp)
        }

        WebRtcEngine.onIceStateChanged = { state ->
            if (isCallActive && !isPeerConnected && !isTerminalNoticeActive) {
                when (state) {
                    PeerConnection.IceConnectionState.DISCONNECTED,
                    PeerConnection.IceConnectionState.FAILED -> {
                        connectionStage = "Reconnecting..."
                    }
                    else -> {
                        if (isConnecting) {
                            connectionStage = "Connecting..."
                        }
                    }
                }
            } else if (isCallActive && isPeerConnected && !isTerminalNoticeActive &&
                (state == PeerConnection.IceConnectionState.DISCONNECTED || state == PeerConnection.IceConnectionState.FAILED)
            ) {
                isConnecting = true
                connectionStage = "Reconnecting..."
            }
        }

        WebRtcEngine.onNetworkRecoveryNeeded = { isCaller, reason ->
            if (isCallActive && !isTerminalNoticeActive) {
                val ctx = appContext
                if (isPeerConnected || isConnecting) {
                    isConnecting = true
                    connectionStage = "Reconnecting..."
                    ctx?.let {
                        try {
                            CallService.update(it)
                        } catch (_: Exception) {}
                    }
                }

                if (reason == "network_switch" || reason.startsWith("retry_")) {
                    FirestoreCallService.refreshRealtimeConnection()
                }

                cancelPendingRecoveryDispatch()
                val dispatchRunnable = Runnable {
                    if (!isCallActive || isTerminalNoticeActive) return@Runnable
                    if (isCaller) {
                        FirestoreCallService.clearReconnectRequest()
                        FirestoreCallService.clearIceCandidates()
                        WebRtcEngine.createAndSendOffer(iceRestart = true)
                    } else if (ctx != null) {
                        val myId = CacheManager.getAppUserId(ctx).lowercase(Locale.ROOT)
                        FirestoreCallService.sendReconnectRequest(myId)
                    }
                }
                pendingRecoveryDispatchRunnable = dispatchRunnable
                mainHandler.postDelayed(dispatchRunnable, 260L)
            }
        }

        WebRtcEngine.onPeerConnected = {
            if (isCallActive && !isTerminalNoticeActive) {
                cancelPendingRecoveryDispatch()
                isConnecting = false
                isPeerConnected = true
                connectionStage = ""
                if (connectedAtTimestamp == 0L) {
                    connectedAtTimestamp = System.currentTimeMillis()
                }
                CallSounds.stopDialTone()
                FirestoreCallService.updateCallStatus("connected")
                appContext?.let {
                    AudioMan.refreshAndRoute(it)
                    try {
                        CallService.update(it)
                    } catch (_: Exception) {}
                }
            }
        }

        WebRtcEngine.onPeerDisconnected = {
            isPeerConnected = false
        }

        WebRtcEngine.onLatencyUpdated = { latency ->
            if (latency > 0) latencyMs = latency
        }

        WebRtcEngine.onVideoQualityUpdated = { outP, inP ->
            outgoingQualityP = if (WebRtcEngine.isCameraEnabledState) outP else 0
            incomingQualityP = if (isPartnerCameraOn) inP else 0
        }

        WebRtcEngine.onConnectionFailed = {
            CallSounds.stopDialTone()
        }
    }

    /**
     * Delegates stealth heartbeat shout nudges to ShoutManager.
     */
    fun sendVibrateNudge(context: Context): Boolean = ShoutManager.sendShout(context)

    private fun cancelPendingRecoveryDispatch() {
        pendingRecoveryDispatchRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingRecoveryDispatchRunnable = null
    }

    private fun resolvePartnerId(context: Context): String {
        val myId = CacheManager.getAppUserId(context).lowercase(Locale.ROOT)
        return if (myId == "kanu") "momo" else "kanu"
    }

    private fun startMuteStateObserver(context: Context) {
        val partnerId = resolvePartnerId(context)
        FirestoreCallService.startMuteStateListener(
            partnerUserId = partnerId,
            onPartnerMuteChanged = { muted ->
                isPartnerMuted = if (isCallActive && !isTerminalNoticeActive) muted else false
            }
        )
    }

    private fun startCamStateObserver(context: Context) {
        val partnerId = resolvePartnerId(context)
        FirestoreCallService.startCamStateListener(
            partnerUserId = partnerId,
            onPartnerCamChanged = { cameraOn ->
                isPartnerCameraOn = if (isCallActive && !isTerminalNoticeActive) cameraOn else true
                if (!cameraOn) {
                    incomingQualityP = 0
                }
            }
        )
    }

    private fun startReconnectObserver(context: Context) {
        val myId = CacheManager.getAppUserId(context).lowercase(Locale.ROOT)
        FirestoreCallService.startReconnectListener(
            myUserId = myId,
            onRemoteReconnectRequested = { _, _ ->
                if (isCallActive && isLocalCaller && !isTerminalNoticeActive) {
                    isConnecting = true
                    connectionStage = "Reconnecting..."
                    FirestoreCallService.clearReconnectRequest()
                    FirestoreCallService.clearIceCandidates()
                    WebRtcEngine.createAndSendOffer(iceRestart = true)
                    appContext?.let {
                        try {
                            CallService.update(it)
                        } catch (_: Exception) {}
                    }
                }
            }
        )
    }

    private fun isAppInForeground(context: Context): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val myPkg = context.packageName
            am.runningAppProcesses?.any {
                it.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND &&
                    it.processName == myPkg
            } == true
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Checks whether the device is currently busy on a normal SIM call (READ_PHONE_STATE)
     * or another VoIP/WhatsApp call (AudioManager mode).
     */
    private fun isDeviceBusyOnAnotherCall(context: Context): Boolean {
        if (isCallActive) return true

        val ctx = context.applicationContext
        try {
            val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val mode = audioManager?.mode ?: AudioManager.MODE_NORMAL
            if (mode == AudioManager.MODE_IN_CALL ||
                mode == AudioManager.MODE_IN_COMMUNICATION ||
                mode == AudioManager.MODE_RINGTONE
            ) {
                return true
            }
        } catch (_: Exception) {}

        val hasPhoneStatePerm = ContextCompat.checkSelfPermission(
            ctx,
            Manifest.permission.READ_PHONE_STATE
        ) == PackageManager.PERMISSION_GRANTED

        if (hasPhoneStatePerm) {
            try {
                val telephonyManager = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                @Suppress("DEPRECATION")
                val state = telephonyManager?.callState ?: TelephonyManager.CALL_STATE_IDLE
                if (state == TelephonyManager.CALL_STATE_OFFHOOK || state == TelephonyManager.CALL_STATE_RINGING) {
                    return true
                }
            } catch (_: Exception) {}
        }

        return false
    }

    private fun cancelTerminalDismiss() {
        terminalDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        terminalDismissRunnable = null
        isTerminalNoticeActive = false
    }

    private fun showTerminalCallStatusAndDismiss(context: Context, statusLabel: String, delayMs: Long) {
        if (!isCallActive || isTerminalNoticeActive) return
        val ctx = context.applicationContext
        cancelPendingRecoveryDispatch()
        isTerminalNoticeActive = true
        isConnecting = false
        isPeerConnected = false
        isPartnerMuted = false
        isPartnerCameraOn = true
        connectionStage = statusLabel

        WebRtcEngine.endSession()
        FirestoreCallService.stopWebRtcSignaling()
        FirestoreCallService.stopModeSwitchListener()
        FirestoreCallService.stopReconnectListener()
        FirestoreCallService.stopMuteStateListener()
        FirestoreCallService.stopCamStateListener()
        CallSounds.playBusyTone(durationMs = (delayMs - 300L).toInt().coerceAtLeast(1000))
        try {
            CallService.update(ctx)
        } catch (_: Exception) {}

        val runnable = Runnable {
            leaveCallSilently(ctx)
        }
        terminalDismissRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun showTemporaryFeedback(message: String) {
        feedbackClearRunnable?.let { mainHandler.removeCallbacks(it) }
        modeSwitchFeedbackMessage = message
        val runnable = Runnable {
            modeSwitchFeedbackMessage = null
        }
        feedbackClearRunnable = runnable
        mainHandler.postDelayed(runnable, 2800L)
    }

    private fun startModeSwitchObserver(context: Context) {
        val myId = CacheManager.getAppUserId(context).lowercase(Locale.ROOT)
        FirestoreCallService.startModeSwitchListener(
            myUserId = myId,
            onIncomingModeRequest = { _, targetMode ->
                if (isCallActive) {
                    isCallMinimized = false
                    incomingModeSwitchRequest = targetMode
                    CallActivity.launch(context)
                }
            },
            onModeSwitchResponse = { targetMode, status ->
                if (!isCallActive) return@startModeSwitchListener
                when (status) {
                    "accepted" -> {
                        isWaitingForModeSwitch = false
                        incomingModeSwitchRequest = null
                        if (targetMode == "video" && !isVideoMode) {
                            applyVideoModeLocally(context, sendRenegotiationOffer = true)
                        }
                    }
                    "declined" -> {
                        isWaitingForModeSwitch = false
                        incomingModeSwitchRequest = null
                        showTemporaryFeedback("Video switch declined")
                        FirestoreCallService.clearModeSwitch()
                    }
                    "applied" -> {
                        isWaitingForModeSwitch = false
                        incomingModeSwitchRequest = null
                        if (targetMode == "audio" && isVideoMode) {
                            applyAudioModeLocally(context, sendRenegotiationOffer = false)
                        }
                    }
                }
            }
        )
    }

    fun requestSwitchToVideo(context: Context) {
        if (!isCallActive || isVideoMode || isWaitingForModeSwitch) return
        val myId = CacheManager.getAppUserId(context).lowercase(Locale.ROOT)
        isWaitingForModeSwitch = true
        FirestoreCallService.sendModeSwitchRequest(
            requester = myId,
            targetMode = "video",
            status = "pending"
        )
    }

    fun acceptIncomingVideoSwitch(context: Context) {
        incomingModeSwitchRequest = null
        FirestoreCallService.respondModeSwitchRequest("accepted")
        applyVideoModeLocally(context, sendRenegotiationOffer = false)
    }

    fun declineIncomingVideoSwitch() {
        incomingModeSwitchRequest = null
        FirestoreCallService.respondModeSwitchRequest("declined")
    }

    fun switchToVoiceCall(context: Context) {
        if (!isCallActive || !isVideoMode) return
        val myId = CacheManager.getAppUserId(context).lowercase(Locale.ROOT)
        incomingModeSwitchRequest = null
        isWaitingForModeSwitch = false
        FirestoreCallService.sendModeSwitchRequest(
            requester = myId,
            targetMode = "audio",
            status = "applied"
        )
        applyAudioModeLocally(context, sendRenegotiationOffer = true)
    }

    private fun applyVideoModeLocally(context: Context, sendRenegotiationOffer: Boolean) {
        val ctx = context.applicationContext
        val myId = CacheManager.getAppUserId(ctx).lowercase(Locale.ROOT)
        currentCallType = "video"
        isVideoMode = true
        isPartnerCameraOn = true
        AudioMan.setSpeakerMode(ctx, true)
        FirestoreCallService.updateCamState(myId, true)
        WebRtcEngine.upgradeToVideoCall(ctx, sendRenegotiationOffer = sendRenegotiationOffer)
        try {
            CallService.update(ctx)
        } catch (_: Exception) {}
    }

    private fun applyAudioModeLocally(context: Context, sendRenegotiationOffer: Boolean) {
        val ctx = context.applicationContext
        val myId = CacheManager.getAppUserId(ctx).lowercase(Locale.ROOT)
        currentCallType = "audio"
        isVideoMode = false
        isPartnerCameraOn = true
        outgoingQualityP = 0
        incomingQualityP = 0
        AudioMan.setSpeakerMode(ctx, false)
        FirestoreCallService.updateCamState(myId, true)
        WebRtcEngine.downgradeToVoiceCall(sendRenegotiationOffer = sendRenegotiationOffer)
        try {
            CallService.update(ctx)
        } catch (_: Exception) {}
    }

    fun minimizeCall() {
        if (isCallActive) {
            isCallMinimized = true
        }
    }

    fun expandCall() {
        isCallMinimized = false
    }

    private fun tryDispatchPreOffer() {
        if (isLocalCaller && isCallSignalSent && isSessionReadyForOffer && !isOfferDispatched && !isTerminalNoticeActive) {
            isOfferDispatched = true
            FirestoreCallService.startWebRtcSignaling(
                isCaller = true,
                onRemoteOffer = { offerSdp ->
                    WebRtcEngine.onRemoteOfferReceived(offerSdp)
                },
                onRemoteAnswer = { answerSdp ->
                    WebRtcEngine.onRemoteAnswerReceived(answerSdp)
                },
                onRemoteIceCandidate = { sdpMid, sdpMLineIndex, sdp ->
                    WebRtcEngine.addRemoteIceCandidate(sdpMid, sdpMLineIndex, sdp)
                }
            )
            WebRtcEngine.createAndSendOffer()
        }
    }

    fun toggleMute(context: Context? = null) {
        isMuted = !isMuted
        WebRtcEngine.setMute(isMuted)
        val ctx = context ?: appContext
        ctx?.let {
            if (isCallActive && !isTerminalNoticeActive) {
                val myId = CacheManager.getAppUserId(it).lowercase(Locale.ROOT)
                FirestoreCallService.updateMuteState(myId, isMuted)
            }
            try {
                CallService.update(it)
            } catch (_: Exception) {}
        }
    }

    fun toggleCamera(context: Context? = null) {
        setCameraEnabled(!WebRtcEngine.isCameraEnabledState, context)
    }

    fun setCameraEnabled(enabled: Boolean, context: Context? = null) {
        WebRtcEngine.setCameraEnabled(enabled)
        if (!enabled) {
            outgoingQualityP = 0
        }
        val ctx = context ?: appContext
        ctx?.let {
            if (isCallActive && !isTerminalNoticeActive) {
                val myId = CacheManager.getAppUserId(it).lowercase(Locale.ROOT)
                FirestoreCallService.updateCamState(myId, enabled)
            }
        }
    }

    private fun handleIncomingCallInternal(
        ctx: Context,
        caller: String,
        channel: String,
        timestamp: Long,
        callType: String
    ) {
        if (timestamp > 0L && timestamp == lastHandledCallTimestamp) return
        if (isIncomingCall) return

        val fallbackCallerDisplay = if (caller.equals("kanu", ignoreCase = true)) "Kanu" else "Momo"
        val callerDisplay = PrefNameManager.getPartnerDisplayName(ctx).ifBlank { fallbackCallerDisplay }
        val callerCode = if (caller.equals("kanu", ignoreCase = true)) 1 else 2

        if (isDeviceBusyOnAnotherCall(ctx)) {
            if (timestamp > 0L) lastHandledCallTimestamp = timestamp
            FirestoreCallService.updateCallStatus("busy")
            FirestoreCallService.logCall(
                if (timestamp > 0L) timestamp else System.currentTimeMillis(),
                callerCode,
                0
            )
            IncomingCallNotifier.showMissedCall(ctx, callerDisplay, callType)
            return
        }

        if (timestamp > 0L) lastHandledCallTimestamp = timestamp
        incomingCallerName = callerDisplay
        activeCallerCode = callerCode
        currentChannelName = channel
        currentCallType = callType
        isVideoMode = (callType == "video")
        isCallMinimized = false
        isLocalCaller = false
        isIncomingCall = true

        WebRtcEngine.preWarmAsync(ctx, enableVideoSupport = true)
        IncomingCallNotifier.show(ctx, incomingCallerName, callType)
        FirestoreCallService.updateCallStatus("ringing")

        if (isAppInForeground(ctx)) {
            CallActivity.launch(ctx, action = IncomingCallNotifier.ACTION_INCOMING_CALL)
        }
    }

    fun onFcmIncomingCall(
        context: Context,
        caller: String,
        receiver: String,
        channelName: String,
        timestamp: Long,
        callType: String = "audio"
    ) {
        val ctx = context.applicationContext
        appContext = ctx

        val myId = CacheManager.getAppUserId(ctx).lowercase(Locale.ROOT)
        if (receiver.isNotBlank() && !receiver.equals(myId, ignoreCase = true)) return

        val ageMs = System.currentTimeMillis() - timestamp
        val isFresh = timestamp == 0L || ageMs in -CLOCK_SKEW_TOLERANCE_MS..STALE_FCM_CALL_EXPIRY_MS
        if (!isFresh) return

        handleIncomingCallInternal(
            ctx = ctx,
            caller = caller,
            channel = channelName,
            timestamp = timestamp,
            callType = callType
        )

        if (!isSignalingListening) {
            startSignalingListener(ctx)
        }
    }

    fun onFcmCallEnded(context: Context) {
        val ctx = context.applicationContext
        val wasUnansweredIncoming = isIncomingCall
        val missedCaller = incomingCallerName
        val missedType = currentCallType

        CallSounds.releaseAll()
        IncomingCallNotifier.cancel(ctx)
        CallService.stop(ctx)

        if (wasUnansweredIncoming) {
            isIncomingCall = false
            IncomingCallNotifier.showMissedCall(ctx, missedCaller, missedType)
        }
        if (isCallActive && !isTerminalNoticeActive) {
            leaveCallSilently(ctx)
        }
        isIncomingCall = false
    }

    fun startSignalingListener(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (isSignalingListening && (isCallActive || isIncomingCall)) {
            return
        }
        isSignalingListening = true
        val myId = CacheManager.getAppUserId(ctx).lowercase(Locale.ROOT)

        FirestoreCallService.startSignalingListener(
            myUserId = myId,
            onIncomingCall = { caller, channel, timestamp, callType ->
                handleIncomingCallInternal(
                    ctx = ctx,
                    caller = caller,
                    channel = channel,
                    timestamp = timestamp,
                    callType = callType
                )
            },
            onCallRinging = {
                if (isCallActive && isLocalCaller && !isConnecting && !isPeerConnected && !isTerminalNoticeActive) {
                    connectionStage = "Ringing..."
                    AudioMan.refreshAndRoute(ctx)
                    CallSounds.startDialTone()
                    try {
                        CallService.update(ctx)
                    } catch (_: Exception) {}
                }
            },
            onCallAccepted = {
                if (isCallActive && isLocalCaller && !isTerminalNoticeActive) {
                    CallSounds.stopDialTone()
                    IncomingCallNotifier.cancel(ctx)
                    isConnecting = true
                    connectionStage = "Connecting..."

                    if (!WebRtcEngine.hasActiveSession()) {
                        WebRtcEngine.startSession(
                            context = ctx,
                            isCaller = true,
                            callType = currentCallType,
                            onReady = {
                                isSessionReadyForOffer = true
                                isCallSignalSent = true
                                AudioMan.refreshAndRoute(ctx)
                                tryDispatchPreOffer()
                            }
                        )
                    } else {
                        tryDispatchPreOffer()
                    }

                    AudioMan.refreshAndRoute(ctx)
                    try {
                        CallService.update(ctx)
                    } catch (_: Exception) {}
                }
            },
            onCallConnected = {
                CallSounds.releaseAll()
                IncomingCallNotifier.cancel(ctx)
                if (isCallActive && !isTerminalNoticeActive) {
                    isConnecting = false
                    isPeerConnected = true
                    connectionStage = ""
                    if (connectedAtTimestamp == 0L) {
                        connectedAtTimestamp = System.currentTimeMillis()
                    }
                    if (!FirestoreCallService.hasMuteStateListener()) {
                        startMuteStateObserver(ctx)
                    }
                    if (!FirestoreCallService.hasCamStateListener()) {
                        startCamStateObserver(ctx)
                    }
                    AudioMan.refreshAndRoute(ctx)
                    try {
                        CallService.update(ctx)
                    } catch (_: Exception) {}
                }
            },
            onCallDeclined = {
                if (isCallActive && isLocalCaller && !isPeerConnected) {
                    showTerminalCallStatusAndDismiss(
                        context = ctx,
                        statusLabel = "Declined",
                        delayMs = 2000L
                    )
                }
            },
            onCallBusy = {
                if (isCallActive && isLocalCaller && !isPeerConnected) {
                    showTerminalCallStatusAndDismiss(
                        context = ctx,
                        statusLabel = "On another call",
                        delayMs = 2500L
                    )
                }
            },
            onCallEnded = {
                val wasUnansweredIncoming = isIncomingCall
                val missedCaller = incomingCallerName
                val missedType = currentCallType

                CallSounds.releaseAll()
                IncomingCallNotifier.cancel(ctx)

                if (wasUnansweredIncoming) {
                    isIncomingCall = false
                    IncomingCallNotifier.showMissedCall(ctx, missedCaller, missedType)
                }
                if (isCallActive && !isTerminalNoticeActive) {
                    CallService.stop(ctx)
                    leaveCallSilently(ctx)
                }
                isIncomingCall = false
            }
        )

        ShoutManager.startListener(ctx)
    }

    fun stopSignalingListener() {
        isSignalingListening = false
        cancelTerminalDismiss()
        cancelPendingRecoveryDispatch()
        CallSounds.releaseAll()
        ShoutManager.stopListener()
        FirestoreCallService.stopSignalingListener()
    }

    fun startCall(
        context: Context,
        channelName: String = "momo_private_voice_room",
        callType: String = "audio"
    ) {
        if (isCallActive || isIncomingCall) return

        val ctx = context.applicationContext
        appContext = ctx
        cancelTerminalDismiss()
        cancelPendingRecoveryDispatch()
        IncomingCallNotifier.clearMissedCalls(ctx)

        isLocalCaller = true
        isCallSignalSent = false
        isSessionReadyForOffer = false
        isOfferDispatched = false
        currentCallType = callType
        isVideoMode = (callType == "video")
        isCallMinimized = false
        incomingModeSwitchRequest = null
        isWaitingForModeSwitch = false
        modeSwitchFeedbackMessage = null
        isMuted = false
        isPartnerMuted = false
        isPartnerCameraOn = true
        latencyMs = 120
        outgoingQualityP = 0
        incomingQualityP = 0
        currentChannelName = channelName
        isCallActive = true
        isConnecting = false
        isPeerConnected = false
        connectionStage = "Calling..."
        connectedAtTimestamp = 0L

        val myId = CacheManager.getAppUserId(ctx).lowercase(Locale.ROOT)
        val targetId = resolvePartnerId(ctx)
        val partnerDisplayName = PrefNameManager.getPartnerDisplayName(ctx)
            .ifBlank { if (myId == "kanu") "Momo" else "Kanu" }
        activeCallerCode = if (myId == "kanu") 1 else 2

        AudioMan.start(ctx, defaultToSpeaker = (callType == "video"))
        CallService.start(ctx, partnerDisplayName)
        CallActivity.launch(ctx)
        startModeSwitchObserver(ctx)
        startReconnectObserver(ctx)
        startMuteStateObserver(ctx)
        startCamStateObserver(ctx)

        WebRtcEngine.startSession(
            context = ctx,
            isCaller = true,
            callType = callType,
            onReady = {
                isSessionReadyForOffer = true
                AudioMan.refreshAndRoute(ctx)
                tryDispatchPreOffer()
            }
        )

        FirestoreCallService.sendCallSignal(
            caller = myId,
            receiver = targetId,
            channelName = channelName,
            timestamp = System.currentTimeMillis(),
            callType = callType,
            onSuccess = {
                isCallSignalSent = true
                if (isCallActive && !isTerminalNoticeActive) {
                    FirestoreCallService.updateMuteState(myId, isMuted)
                    if (isVideoMode) {
                        FirestoreCallService.updateCamState(myId, WebRtcEngine.isCameraEnabledState)
                    }
                }
                tryDispatchPreOffer()
            },
            onFailure = {
                CallSounds.stopDialTone()
                CallService.stop(ctx)
                AudioMan.stop(ctx)
                WebRtcEngine.endSession()
                FirestoreCallService.stopReconnectListener()
                FirestoreCallService.stopMuteStateListener()
                FirestoreCallService.stopCamStateListener()
                isCallActive = false
                isPartnerMuted = false
                isPartnerCameraOn = true
                outgoingQualityP = 0
                incomingQualityP = 0
            }
        )
    }

    fun acceptIncomingCall(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        cancelTerminalDismiss()
        cancelPendingRecoveryDispatch()
        IncomingCallNotifier.cancel(ctx)
        IncomingCallNotifier.clearMissedCalls(ctx)
        CallSounds.stopIncomingRingtone()
        isLocalCaller = false
        isIncomingCall = false
        isCallActive = true
        isCallMinimized = false
        isVideoMode = (currentCallType == "video")
        incomingModeSwitchRequest = null
        isWaitingForModeSwitch = false
        modeSwitchFeedbackMessage = null
        isConnecting = true
        connectionStage = "Connecting..."
        isMuted = false
        isPartnerMuted = false
        isPartnerCameraOn = true
        latencyMs = 120
        outgoingQualityP = 0
        incomingQualityP = 0

        val myId = CacheManager.getAppUserId(ctx).lowercase(Locale.ROOT)
        FirestoreCallService.updateCallStatus("accepted")
        FirestoreCallService.updateMuteState(myId, false)
        if (isVideoMode) {
            FirestoreCallService.updateCamState(myId, true)
        }
        startModeSwitchObserver(ctx)
        startReconnectObserver(ctx)
        startMuteStateObserver(ctx)
        startCamStateObserver(ctx)

        AudioMan.start(ctx, defaultToSpeaker = (currentCallType == "video"))
        WebRtcEngine.startSession(
            context = ctx,
            isCaller = false,
            callType = currentCallType,
            onReady = {
                AudioMan.refreshAndRoute(ctx)
                FirestoreCallService.startWebRtcSignaling(
                    isCaller = false,
                    onRemoteOffer = { offerSdp ->
                        WebRtcEngine.onRemoteOfferReceived(offerSdp)
                    },
                    onRemoteAnswer = { answerSdp ->
                        WebRtcEngine.onRemoteAnswerReceived(answerSdp)
                    },
                    onRemoteIceCandidate = { sdpMid, sdpMLineIndex, sdp ->
                        WebRtcEngine.addRemoteIceCandidate(sdpMid, sdpMLineIndex, sdp)
                    }
                )
            }
        )

        CallService.start(ctx, incomingCallerName)
    }

    fun declineIncomingCall(context: Context) {
        val ctx = context.applicationContext
        cancelPendingRecoveryDispatch()
        IncomingCallNotifier.cancel(ctx)
        CallService.stop(ctx)
        CallSounds.stopIncomingRingtone()
        isIncomingCall = false
        isVideoMode = false
        isCallMinimized = false
        isPartnerMuted = false
        isPartnerCameraOn = true

        val cutTimestamp = System.currentTimeMillis()
        FirestoreCallService.logCall(cutTimestamp, activeCallerCode, 0)
        FirestoreCallService.stopWebRtcSignaling()
        FirestoreCallService.stopModeSwitchListener()
        FirestoreCallService.stopReconnectListener()
        FirestoreCallService.stopMuteStateListener()
        FirestoreCallService.stopCamStateListener()
        FirestoreCallService.updateCallStatus("declined")

        AudioMan.stop(ctx)
        WebRtcEngine.endSession()
    }

    fun endCall(context: Context) {
        val ctx = context.applicationContext
        val wasShowingTerminal = isTerminalNoticeActive
        cancelTerminalDismiss()
        cancelPendingRecoveryDispatch()

        IncomingCallNotifier.cancel(ctx)
        CallService.stop(ctx)
        CallSounds.releaseAll()

        if (!wasShowingTerminal) {
            if (isPeerConnected && connectedAtTimestamp > 0L) {
                val durationSeconds = ((System.currentTimeMillis() - connectedAtTimestamp) / 1000).toInt()
                val finalDuration = if (durationSeconds > 0) durationSeconds else 1
                FirestoreCallService.logCall(connectedAtTimestamp, activeCallerCode, finalDuration)
            } else {
                val cutTimestamp = System.currentTimeMillis()
                FirestoreCallService.logCall(cutTimestamp, activeCallerCode, 0)
            }
            FirestoreCallService.updateCallStatus("ended")
        }

        AudioMan.stop(ctx)
        WebRtcEngine.endSession()
        FirestoreCallService.stopWebRtcSignaling()
        FirestoreCallService.stopModeSwitchListener()
        FirestoreCallService.stopReconnectListener()
        FirestoreCallService.stopMuteStateListener()
        FirestoreCallService.stopCamStateListener()

        isCallActive = false
        isConnecting = false
        isPeerConnected = false
        isVideoMode = false
        isCallMinimized = false
        incomingModeSwitchRequest = null
        isWaitingForModeSwitch = false
        modeSwitchFeedbackMessage = null
        isPartnerMuted = false
        isPartnerCameraOn = true
        connectionStage = ""
        connectedAtTimestamp = 0L
        latencyMs = 0
        outgoingQualityP = 0
        incomingQualityP = 0
    }

    fun resetAudioAndCallState(context: Context) {
        val ctx = context.applicationContext
        cancelTerminalDismiss()
        cancelPendingRecoveryDispatch()
        IncomingCallNotifier.cancel(ctx)
        CallService.stop(ctx)
        CallSounds.releaseAll()
        AudioMan.stop(ctx)
        WebRtcEngine.endSession()
        FirestoreCallService.stopWebRtcSignaling()
        FirestoreCallService.stopModeSwitchListener()
        FirestoreCallService.stopReconnectListener()
        FirestoreCallService.stopMuteStateListener()
        FirestoreCallService.stopCamStateListener()
        FirestoreCallService.updateCallStatus("ended")

        isCallActive = false
        isIncomingCall = false
        isConnecting = false
        isPeerConnected = false
        isVideoMode = false
        isCallMinimized = false
        incomingModeSwitchRequest = null
        isWaitingForModeSwitch = false
        modeSwitchFeedbackMessage = null
        isMuted = false
        isPartnerMuted = false
        isPartnerCameraOn = true
        connectionStage = ""
        connectedAtTimestamp = 0L
        latencyMs = 0
        outgoingQualityP = 0
        incomingQualityP = 0
    }

    private fun leaveCallSilently(context: Context) {
        val ctx = context.applicationContext
        cancelTerminalDismiss()
        cancelPendingRecoveryDispatch()
        IncomingCallNotifier.cancel(ctx)
        CallService.stop(ctx)
        CallSounds.releaseAll()
        AudioMan.stop(ctx)
        WebRtcEngine.endSession()
        FirestoreCallService.stopWebRtcSignaling()
        FirestoreCallService.stopModeSwitchListener()
        FirestoreCallService.stopReconnectListener()
        FirestoreCallService.stopMuteStateListener()
        FirestoreCallService.stopCamStateListener()

        isCallActive = false
        isConnecting = false
        isPeerConnected = false
        isVideoMode = false
        isCallMinimized = false
        incomingModeSwitchRequest = null
        isWaitingForModeSwitch = false
        modeSwitchFeedbackMessage = null
        isPartnerMuted = false
        isPartnerCameraOn = true
        connectionStage = ""
        connectedAtTimestamp = 0L
        latencyMs = 0
        outgoingQualityP = 0
        incomingQualityP = 0
    }

    fun observeCallLogs(onLogsUpdated: (List<CallLogItem>) -> Unit) =
        FirestoreCallService.observeCallLogs(onLogsUpdated)

    fun observeCallLogsWithLongest(
        onLogsUpdated: (logs: List<CallLogItem>, longestCall: CallLogItem?) -> Unit
    ) = FirestoreCallService.observeCallLogsWithLongest(onLogsUpdated)
}

@Composable
fun CallScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val fallbackAvatarUrl by CacheManager.avatarUrlFlow.collectAsState()
    val partnerChatAvatar by PrefProfileManager.partnerAvatarUrlFlow.collectAsState()
    val effectiveAvatarUrl = partnerChatAvatar.ifBlank { fallbackAvatarUrl }

    val callLogs = remember { mutableStateListOf<CallLogItem>() }
    var longestCall by remember { mutableStateOf<CallLogItem?>(null) }

    val currentUserId by CacheManager.appUserIdFlow.collectAsState()
    val isMomo = currentUserId.equals("Momo", ignoreCase = true)
    val dynamicPartnerName by PrefNameManager.partnerDisplayNameFlow.collectAsState()
    val partnerDisplayName = dynamicPartnerName.ifBlank { if (isMomo) "Kanu" else "Momo" }

    LaunchedEffect(Unit) {
        PrefNameManager.init(context)
        PrefProfileManager.init(context)
    }

    BackHandler {
        onBack()
    }

    var pendingCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (audioGranted) {
            pendingCallAction?.invoke()
        }
        pendingCallAction = null
    }

    fun executeWithCallPermissions(requireCamera: Boolean, action: () -> Unit) {
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val hasCamera = !requireCamera || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (hasAudio && hasCamera) {
            action()
        } else {
            pendingCallAction = action
            val permsToRequest = buildList {
                if (!hasAudio) add(Manifest.permission.RECORD_AUDIO)
                if (requireCamera && !hasCamera) add(Manifest.permission.CAMERA)
            }.toTypedArray()
            permissionsLauncher.launch(permsToRequest)
        }
    }

    DisposableEffect(Unit) {
        val logsListener = CallManager.observeCallLogsWithLongest { updatedList, updatedLongest ->
            callLogs.clear()
            callLogs.addAll(updatedList)
            longestCall = updatedLongest
        }
        onDispose {
            logsListener.remove()
        }
    }

    CallHubView(
        avatarUrl = effectiveAvatarUrl,
        partnerName = partnerDisplayName,
        currentUserId = currentUserId,
        callLogs = callLogs,
        longestCall = longestCall,
        onSendVibrateNudge = {
            ShoutManager.sendShout(context)
        },
        onStartVideoCall = {
            executeWithCallPermissions(requireCamera = true) {
                CallManager.startCall(context, callType = "video")
            }
        },
        onStartVoiceCall = {
            executeWithCallPermissions(requireCamera = false) {
                CallManager.startCall(context, callType = "audio")
            }
        }
    )
}

@Composable
fun CallHubScreen(onBack: () -> Unit) = CallScreen(onBack = onBack)

@Composable
private fun CallHubView(
    avatarUrl: String?,
    partnerName: String,
    currentUserId: String,
    callLogs: List<CallLogItem>,
    longestCall: CallLogItem?,
    onSendVibrateNudge: () -> Boolean,
    onStartVideoCall: () -> Unit,
    onStartVoiceCall: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 18.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 12.dp, bottom = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Text(
                text = "MomoCall",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1
            )
        }

        DialerCard(
            avatarUrl = avatarUrl,
            partnerName = partnerName,
            onSendVibrateNudge = onSendVibrateNudge,
            onStartVideoCall = onStartVideoCall,
            onStartVoiceCall = onStartVoiceCall
        )

        Spacer(modifier = Modifier.height(16.dp))

        CallLogSection(
            callLogs = callLogs,
            longestCall = longestCall,
            currentUserId = currentUserId,
            partnerName = partnerName,
            modifier = Modifier.weight(1f)
        )
    }
}
