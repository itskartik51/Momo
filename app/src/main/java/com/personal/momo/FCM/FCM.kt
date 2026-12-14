package com.personal.momo.FCM

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Call.CallManager
import com.personal.momo.UI_Screens.Chat.ChatEngine
import com.personal.momo.UI_Screens.Chat.ChatMessage
import com.personal.momo.UI_Screens.Chat.ChatRepository
import com.personal.momo.UI_Screens.Chat.ChatScheduleManager
import com.personal.momo.UI_Screens.Chat.Preference.ChatNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Locale

class MomoFirebaseMessagingService : FirebaseMessagingService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        ChatEngine.updateFCMToken(applicationContext, token)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)

        val data = remoteMessage.data
        if (data.isEmpty()) return

        // 1. High-Priority Call & Stealth Heartbeat Vibrate Routing
        when (data["type"]) {
            "incoming_call" -> {
                val caller = data["caller"] ?: return
                val receiver = data["receiver"] ?: ""
                val channel = data["channelName"] ?: "momo_private_voice_room"
                val callType = data["callType"] ?: "audio"
                val timestamp = data["timestamp"]?.toLongOrNull() ?: 0L

                CallManager.onFcmIncomingCall(
                    context = applicationContext,
                    caller = caller,
                    receiver = receiver,
                    channelName = channel,
                    timestamp = timestamp,
                    callType = callType
                )
                return
            }

            "call_ended" -> {
                CallManager.onFcmCallEnded(applicationContext)
                return
            }

            "vibrate_nudge" -> {
                val receiver = data["receiver"] ?: ""
                val timestamp = data["timestamp"]?.toLongOrNull() ?: 0L
                handleStealthHeartbeatVibrate(
                    context = applicationContext,
                    receiver = receiver,
                    timestamp = timestamp
                )
                return
            }
        }

        // 2. Chat Message Push Routing
        val messageId = data["id"] ?: return
        val senderCode = data["send"]?.toIntOrNull() ?: return
        val text = data["text"] ?: ""
        val timestamp = data["time"]?.toLongOrNull() ?: System.currentTimeMillis()
        val mType = data["mType"]?.toIntOrNull() ?: 0
        val fId = data["fId"]?.takeIf { it.isNotBlank() }
        val cKey = data["cKey"]?.takeIf { it.isNotBlank() }
        val cIv = data["cIv"]?.takeIf { it.isNotBlank() }
        val fSize = data["fSize"]?.toLongOrNull() ?: 0L
        val bPrev = data["bPrev"]?.takeIf { it.isNotBlank() }
        val rId = data["rId"]?.takeIf { it.isNotBlank() }
        val rText = data["rText"]?.takeIf { it.isNotBlank() }
        val rSend = data["rSend"]?.toIntOrNull()

        val myCode = ChatEngine.getMySenderCode(applicationContext)

        if (senderCode != myCode) {
            val isScheduledForFuture = timestamp > System.currentTimeMillis() + 1000L
            val activeNow = ChatEngine.isChatScreenActive()
            val initialDeliveryStatus = if (activeNow && !isScheduledForFuture) 3 else 2

            val incomingMessage = ChatMessage(
                id = messageId,
                senderId = senderCode,
                text = text,
                timestamp = timestamp,
                status = initialDeliveryStatus,
                replyToId = rId,
                replyToText = rText,
                replyToSenderId = rSend,
                mediaType = mType,
                fileId = fId,
                cryptoKey = cKey,
                cryptoIv = cIv,
                localPath = null,
                fileSize = fSize,
                blurPreview = bPrev
            )

            serviceScope.launch {
                ChatRepository.init(applicationContext)
                ChatRepository.saveMessage(applicationContext, incomingMessage)

                if (isScheduledForFuture) {
                    ChatScheduleManager.scheduleReveal(applicationContext, timestamp)
                } else if (!activeNow) {
                    ChatNotificationManager.onIncomingMessage(applicationContext, myCode)
                }
            }
        }
    }

    /**
     * Plays a silent ~1.16s heartbeat double-knock (dhak-dhak ... dhak-dhak) with zero
     * notification, zero sound, and zero screen wake-up, working even in Silent/DND mode.
     */
    @SuppressLint("InvalidWakeLockTag")
    private fun handleStealthHeartbeatVibrate(
        context: Context,
        receiver: String,
        timestamp: Long
    ) {
        if (CallManager.isCallActive || CallManager.isIncomingCall) return

        val myId = CacheManager.getAppUserId(context).lowercase(Locale.ROOT)
        if (receiver.isNotBlank() && !receiver.equals(myId, ignoreCase = true)) return

        // Drop stale nudges (> 45s old) so offline devices never buzz randomly later
        if (timestamp > 0L) {
            val ageMs = System.currentTimeMillis() - timestamp
            if (ageMs !in -120_000L..45_000L) return
        }

        // Brief CPU-only wake lock (never wakes screen) so full 1.16s pattern finishes while locked
        try {
            val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "momo:stealth_vibrate_wake"
            )
            wakeLock?.acquire(2_200L)
        } catch (_: Throwable) {}

        val vibrator: Vibrator = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator ?: return
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
            }
        } catch (_: Throwable) {
            return
        }

        if (!vibrator.hasVibrator()) return

        // Heartbeat double-knock: 110ms -> 90ms gap -> 150ms -> 450ms pause -> 110ms -> 90ms gap -> 160ms
        val timings = longArrayOf(0L, 110L, 90L, 150L, 450L, 110L, 90L, 160L)
        val amplitudes = intArrayOf(0, 220, 0, 255, 0, 220, 0, 255)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (vibrator.hasAmplitudeControl()) {
                    VibrationEffect.createWaveform(timings, amplitudes, -1)
                } else {
                    VibrationEffect.createWaveform(timings, -1)
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val vibrationAttributes = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_ALARM)
                        .build()
                    vibrator.vibrate(effect, vibrationAttributes)
                } else {
                    val audioAttributes = AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .build()
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(effect, audioAttributes)
                }
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        } catch (_: Throwable) {}
    }
}
