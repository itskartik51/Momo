package com.personal.momo.FCM

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.personal.momo.UI_Screens.Call.CallManager
import com.personal.momo.UI_Screens.Call.ShoutManager
import com.personal.momo.UI_Screens.Chat.ChatEngine
import com.personal.momo.UI_Screens.Chat.ChatMessage
import com.personal.momo.UI_Screens.Chat.ChatRepository
import com.personal.momo.UI_Screens.Chat.ChatScheduleManager
import com.personal.momo.UI_Screens.Chat.Preference.ChatNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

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

        // 1. High-Priority Call & Stealth Heartbeat Shout Routing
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
                ShoutManager.onIncomingShout(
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
}
