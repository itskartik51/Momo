package com.personal.momo.UI_Screens.Chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import com.google.firebase.messaging.FirebaseMessaging
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Companion.CompanionClient
import com.personal.momo.UI_Screens.Chat.Companion.CompanionSessionStore
import com.personal.momo.UI_Screens.Chat.Media.FirebaseMediaManager
import com.personal.momo.UI_Screens.Chat.Media.MediaCompressor
import com.personal.momo.UI_Screens.Chat.Media.MediaCrypto
import com.personal.momo.UI_Screens.Chat.Preference.ChatNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class PartnerPresence(
    val inChat: Boolean = false,
    val lastSeen: Long = 0L,
    val isTyping: Boolean = false
)

data class MediaTransferProgress(
    val stage: String,
    val progress: Float
)

object ChatEngine {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database: FirebaseDatabase by lazy { FirebaseDatabase.getInstance() }

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var isEngineRunning = false

    @Volatile
    private var isChatScreenActive = false

    // [COMPANION] Tracks whether connected Guest device currently has ChatScreen open
    @Volatile
    private var isCompanionGuestInChat = false

    @Volatile
    private var boundMyCode: Int = -1

    private var inboxRef: DatabaseReference? = null
    private var inboxListener: ChildEventListener? = null

    private var receiptsRef: DatabaseReference? = null
    private var receiptsListener: ChildEventListener? = null

    private var syncRef: DatabaseReference? = null
    private var syncListener: ChildEventListener? = null

    private var partnerPresenceRef: DatabaseReference? = null
    private var partnerPresenceListener: ValueEventListener? = null

    private val _partnerPresenceFlow = MutableStateFlow(PartnerPresence())
    val partnerPresenceFlow: StateFlow<PartnerPresence> = _partnerPresenceFlow.asStateFlow()

    private val _mediaProgressFlow = MutableStateFlow(mapOf<String, MediaTransferProgress>())
    val mediaProgressFlow = _mediaProgressFlow.asStateFlow()

    fun isChatScreenActive(): Boolean = isChatScreenActive || isCompanionGuestInChat

    // [COMPANION] Guest RAM flow updaters
    fun applyGuestPartnerPresence(presence: PartnerPresence) {
        _partnerPresenceFlow.value = presence
    }

    fun applyGuestMediaProgress(progressMap: Map<String, MediaTransferProgress>) {
        _mediaProgressFlow.value = progressMap
    }

    // [COMPANION] Host presence sync when Guest opens or closes ChatScreen
    fun setPresenceFromCompanion(context: Context, guestInChat: Boolean) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        appContextRef = appContext
        val wasEffective = isChatScreenActive || isCompanionGuestInChat
        isCompanionGuestInChat = guestInChat
        val nowEffective = isChatScreenActive || isCompanionGuestInChat

        val myCode = getMySenderCode(appContext)
        val presenceRef = database.reference
            .child("momo_chat")
            .child("presence")
            .child(myCode.toString())

        if (nowEffective) {
            ChatNotificationManager.clearNotifications(appContext)
            val disconnectUpdates = mapOf<String, Any>(
                "inChat" to false,
                "isTyping" to false,
                "lastSeen" to ServerValue.TIMESTAMP
            )
            presenceRef.onDisconnect().updateChildren(disconnectUpdates)
            presenceRef.updateChildren(
                mapOf<String, Any>(
                    "inChat" to true,
                    "lastSeen" to ServerValue.TIMESTAMP
                )
            )
            if (guestInChat) {
                markChatAsRead(appContext)
            }
        } else {
            presenceRef.onDisconnect().cancel()
            presenceRef.child("inChat").onDisconnect().setValue(false)
            presenceRef.child("isTyping").onDisconnect().setValue(false)
            if (wasEffective) {
                presenceRef.updateChildren(
                    mapOf<String, Any>(
                        "inChat" to false,
                        "isTyping" to false,
                        "lastSeen" to ServerValue.TIMESTAMP
                    )
                )
            } else {
                presenceRef.child("inChat").setValue(false)
                presenceRef.child("isTyping").setValue(false)
            }
        }
    }

    fun getMySenderCode(context: Context? = appContextRef): Int {
        val currentUserId = if (context != null) {
            CacheManager.getAppUserId(context.applicationContext)
        } else {
            CacheManager.appUserIdFlow.value
        }
        return if (currentUserId.equals("Momo", ignoreCase = true)) 2 else 1
    }

    fun getPartnerSenderCode(context: Context? = appContextRef): Int {
        return if (getMySenderCode(context) == 1) 2 else 1
    }

    fun updateMediaProgress(messageId: String, stage: String, progress: Float) {
        _mediaProgressFlow.value = _mediaProgressFlow.value + (messageId to MediaTransferProgress(stage, progress))
    }

    fun clearMediaProgress(messageId: String) {
        _mediaProgressFlow.value = _mediaProgressFlow.value - messageId
    }

    fun updateFCMToken(context: Context, explicitToken: String? = null) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        val myCode = getMySenderCode(appContext)

        if (!explicitToken.isNullOrBlank()) {
            database.reference
                .child("momo_chat")
                .child("fcm_tokens")
                .child(myCode.toString())
                .setValue(explicitToken)
            return
        }

        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                if (!token.isNullOrBlank()) {
                    database.reference
                        .child("momo_chat")
                        .child("fcm_tokens")
                        .child(myCode.toString())
                        .setValue(token)
                }
            }
        } catch (_: Exception) {}
    }

    fun startEngine(context: Context) {
        // [COMPANION] Guest mode never connects to Firebase
        if (CompanionSessionStore.isGuestMode) return

        val appContext = context.applicationContext
        appContextRef = appContext

        CacheManager.getAppUserId(appContext)
        MomoStorage.getStickersDir(appContext)

        if (isEngineRunning) {
            val currentCode = getMySenderCode(appContext)
            if (boundMyCode != -1 && boundMyCode != currentCode) {
                bindUserListeners(appContext, currentCode)
            }
            ChatIsolate.start(appContext)
            return
        }
        isEngineRunning = true

        engineScope.launch {
            ChatRepository.init(appContext)
            ChatScheduleManager.revealDueMessages(appContext)
            ChatIsolate.start(appContext)
            val initialCode = getMySenderCode(appContext)
            bindUserListeners(appContext, initialCode)
            listenForNetworkReconnect(appContext)

            CacheManager.appUserIdFlow.collect { userId ->
                val newCode = if (userId.equals("Momo", ignoreCase = true)) 2 else 1
                if (boundMyCode != newCode) {
                    bindUserListeners(appContext, newCode)
                }
            }
        }
    }

    @Synchronized
    private fun bindUserListeners(context: Context, myCode: Int) {
        detachUserListeners()
        boundMyCode = myCode
        val partnerCode = if (myCode == 1) 2 else 1

        syncMyPresenceWithCurrentState(myCode)
        listenToPartnerPresence(partnerCode)
        listenForIncomingMessages(context, myCode, partnerCode)
        listenForReceipts(context, myCode)
        listenForSyncActions(context, myCode)
        updateFCMToken(context)
    }

    @Synchronized
    private fun detachUserListeners() {
        inboxListener?.let { inboxRef?.removeEventListener(it) }
        inboxListener = null
        inboxRef = null

        receiptsListener?.let { receiptsRef?.removeEventListener(it) }
        receiptsListener = null
        receiptsRef = null

        syncListener?.let { syncRef?.removeEventListener(it) }
        syncListener = null
        syncRef = null

        partnerPresenceListener?.let { partnerPresenceRef?.removeEventListener(it) }
        partnerPresenceListener = null
        partnerPresenceRef = null
    }

    private fun syncMyPresenceWithCurrentState(myCode: Int = getMySenderCode()) {
        val presenceRef = database.reference
            .child("momo_chat")
            .child("presence")
            .child(myCode.toString())

        if (isChatScreenActive || isCompanionGuestInChat) {
            val disconnectUpdates = mapOf<String, Any>(
                "inChat" to false,
                "isTyping" to false,
                "lastSeen" to ServerValue.TIMESTAMP
            )
            presenceRef.onDisconnect().updateChildren(disconnectUpdates)

            val activeUpdates = mapOf<String, Any>(
                "inChat" to true,
                "lastSeen" to ServerValue.TIMESTAMP
            )
            presenceRef.updateChildren(activeUpdates)
        } else {
            presenceRef.onDisconnect().cancel()
            presenceRef.child("inChat").onDisconnect().setValue(false)
            presenceRef.child("isTyping").onDisconnect().setValue(false)
            presenceRef.child("inChat").setValue(false)
            presenceRef.child("isTyping").setValue(false)
        }
    }

    private fun listenToPartnerPresence(partnerCode: Int) {
        val ref = database.reference
            .child("momo_chat")
            .child("presence")
            .child(partnerCode.toString())

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val inChat = snapshot.child("inChat").getValue(Boolean::class.java) ?: false
                val lastSeen = snapshot.child("lastSeen").getValue(Long::class.java) ?: 0L
                val isTyping = snapshot.child("isTyping").getValue(Boolean::class.java) ?: false
                _partnerPresenceFlow.value = PartnerPresence(
                    inChat = inChat,
                    lastSeen = lastSeen,
                    isTyping = isTyping
                )
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        partnerPresenceRef = ref
        partnerPresenceListener = listener
        ref.addValueEventListener(listener)
    }

    fun setChatScreenActive(context: Context, active: Boolean) {
        if (CompanionSessionStore.isGuestMode) {
            isChatScreenActive = active
            CompanionClient.sendChatActive(active)
            if (active) {
                CompanionClient.sendMarkRead()
            }
            return
        }

        val appContext = context.applicationContext
        appContextRef = appContext
        val wasEffective = isChatScreenActive || isCompanionGuestInChat
        isChatScreenActive = active
        val nowEffective = isChatScreenActive || isCompanionGuestInChat

        val myCode = getMySenderCode(appContext)
        val presenceRef = database.reference
            .child("momo_chat")
            .child("presence")
            .child(myCode.toString())

        if (nowEffective) {
            ChatNotificationManager.clearNotifications(appContext)

            val disconnectUpdates = mapOf<String, Any>(
                "inChat" to false,
                "isTyping" to false,
                "lastSeen" to ServerValue.TIMESTAMP
            )
            presenceRef.onDisconnect().updateChildren(disconnectUpdates)

            val activeUpdates = mapOf<String, Any>(
                "inChat" to true,
                "lastSeen" to ServerValue.TIMESTAMP
            )
            presenceRef.updateChildren(activeUpdates)
            if (active) {
                markChatAsRead(appContext)
            }
        } else {
            presenceRef.onDisconnect().cancel()
            presenceRef.child("inChat").onDisconnect().setValue(false)
            presenceRef.child("isTyping").onDisconnect().setValue(false)

            if (wasEffective) {
                val inactiveUpdates = mapOf<String, Any>(
                    "inChat" to false,
                    "isTyping" to false,
                    "lastSeen" to ServerValue.TIMESTAMP
                )
                presenceRef.updateChildren(inactiveUpdates)
            } else {
                presenceRef.child("inChat").setValue(false)
                presenceRef.child("isTyping").setValue(false)
            }
        }
    }

    fun setTyping(context: Context, typing: Boolean) {
        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendTyping(typing)
            return
        }

        val appContext = context.applicationContext
        val myCode = getMySenderCode(appContext)
        val presenceRef = database.reference
            .child("momo_chat")
            .child("presence")
            .child(myCode.toString())
        presenceRef.child("isTyping").setValue(typing)
    }

    fun sendMessage(
        context: Context,
        text: String,
        replyToId: String? = null,
        replyToText: String? = null,
        replyToSenderId: Int? = null,
        scheduledTimestamp: Long? = null
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendTextMessage(cleanText, replyToId)
            return
        }

        val appContext = context.applicationContext
        appContextRef = appContext

        val myCode = getMySenderCode(appContext)
        val partnerCode = getPartnerSenderCode(appContext)
        val messageId = UUID.randomUUID().toString()
        val timestamp = scheduledTimestamp ?: System.currentTimeMillis()

        val pendingMessage = ChatMessage(
            id = messageId,
            senderId = myCode,
            text = cleanText,
            timestamp = timestamp,
            status = 0,
            replyToId = replyToId,
            replyToText = null,
            replyToSenderId = null
        )

        engineScope.launch {
            ChatRepository.saveMessage(appContext, pendingMessage)
            pushToFirebaseQueue(appContext, pendingMessage, partnerCode)
        }
    }

    fun editMessage(
        context: Context,
        messageId: String,
        newText: String
    ) {
        val cleanText = newText.trim()
        if (cleanText.isEmpty()) return

        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendEditMessage(messageId, cleanText)
            return
        }

        val appContext = context.applicationContext
        val partnerCode = getPartnerSenderCode(appContext)

        engineScope.launch {
            val edited = ChatRepository.editMessageText(appContext, messageId, cleanText)
            if (edited) {
                val syncQueueRef = database.reference
                    .child("momo_chat")
                    .child("sync")
                    .child(partnerCode.toString())
                    .push()

                val payload = mapOf<String, Any>(
                    "action" to "EDIT",
                    "id" to messageId,
                    "text" to cleanText,
                    "time" to ServerValue.TIMESTAMP
                )

                syncQueueRef.setValue(payload)
            }
        }
    }

    fun unsendMessages(
        context: Context,
        messageIds: Set<String>
    ) {
        if (messageIds.isEmpty()) return

        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendUnsendMessages(messageIds)
            return
        }

        val appContext = context.applicationContext
        val partnerCode = getPartnerSenderCode(appContext)

        engineScope.launch {
            ChatRepository.deleteMessages(appContext, messageIds)

            for (msgId in messageIds) {
                // Remove from pending delivery queue if receiver has not pulled it yet
                database.reference
                    .child("momo_chat")
                    .child("messages")
                    .child(partnerCode.toString())
                    .child(msgId)
                    .removeValue()

                val syncQueueRef = database.reference
                    .child("momo_chat")
                    .child("sync")
                    .child(partnerCode.toString())
                    .push()

                val payload = mapOf<String, Any>(
                    "action" to "DELETE",
                    "id" to msgId,
                    "time" to ServerValue.TIMESTAMP
                )

                syncQueueRef.setValue(payload)
            }
        }
    }

    fun setReaction(
        context: Context,
        messageId: String,
        emoji: String
    ) {
        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendReaction(messageId, emoji)
            return
        }

        val appContext = context.applicationContext
        appContextRef = appContext
        val myCode = getMySenderCode(appContext)
        val partnerCode = getPartnerSenderCode(appContext)

        engineScope.launch {
            ChatRepository.updateMessageReaction(appContext, messageId, myCode, emoji)

            val syncQueueRef = database.reference
                .child("momo_chat")
                .child("sync")
                .child(partnerCode.toString())
                .push()

            val payload = mapOf<String, Any>(
                "action" to "REACT",
                "id" to messageId,
                "senderId" to myCode,
                "emoji" to emoji,
                "time" to ServerValue.TIMESTAMP
            )

            syncQueueRef.setValue(payload)
        }
    }

    /**
     * Sends a sticker (mediaType = 3) from either an existing local sticker file
     * or a keyboard/content URI (such as Gboard sticker insertion).
     * Deduplicates via SHA-256 hash so repeated stickers never create duplicate files.
     */
    fun sendStickerMessage(
        context: Context,
        stickerUri: Uri? = null,
        stickerFile: File? = null,
        replyToId: String? = null
    ) {
        if (CompanionSessionStore.isGuestMode) return
        if (stickerUri == null && (stickerFile == null || !stickerFile.exists())) return

        val appContext = context.applicationContext
        appContextRef = appContext

        val myCode = getMySenderCode(appContext)
        val partnerCode = getPartnerSenderCode(appContext)
        val messageId = UUID.randomUUID().toString()
        val timestamp = System.currentTimeMillis()

        engineScope.launch {
            try {
                val rawBytes: ByteArray = when {
                    stickerFile != null && stickerFile.exists() -> stickerFile.readBytes()
                    stickerUri != null -> {
                        appContext.contentResolver.openInputStream(stickerUri)?.use { input ->
                            input.readBytes()
                        } ?: throw IllegalArgumentException("Cannot open stream for stickerUri: $stickerUri")
                    }
                    else -> return@launch
                }

                if (rawBytes.isEmpty()) return@launch

                val normalizedBytes = normalizeToWebpBytesIfNeeded(rawBytes)
                val (dedupFile, stickerFileId) = MomoStorage.saveOrGetDeduplicatedSticker(
                    context = appContext,
                    stickerBytes = normalizedBytes
                )
                val relativeLocalPath = "Media/Stickers/${dedupFile.name}"

                val pendingMessage = ChatMessage(
                    id = messageId,
                    senderId = myCode,
                    text = "",
                    timestamp = timestamp,
                    status = 0,
                    replyToId = replyToId,
                    replyToText = null,
                    replyToSenderId = null,
                    mediaType = 3,
                    fileId = stickerFileId,
                    cryptoKey = null,
                    cryptoIv = null,
                    localPath = relativeLocalPath,
                    fileSize = dedupFile.length(),
                    blurPreview = null
                )
                ChatRepository.saveMessage(appContext, pendingMessage)

                val encResult = MediaCrypto.encryptFile(appContext, dedupFile)
                val readyMessage = pendingMessage.copy(
                    cryptoKey = encResult.base64Key,
                    cryptoIv = encResult.base64Iv
                )
                ChatRepository.saveMessage(appContext, readyMessage)

                val uploadResult = FirebaseMediaManager.uploadEncryptedMedia(
                    encryptedFile = encResult.encryptedFile,
                    fileId = stickerFileId
                )

                if (encResult.encryptedFile.exists()) {
                    encResult.encryptedFile.delete()
                }

                if (uploadResult.isSuccess) {
                    pushToFirebaseQueue(appContext, readyMessage, partnerCode)
                } else {
                    uploadResult.exceptionOrNull()?.printStackTrace()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    private fun normalizeToWebpBytesIfNeeded(rawBytes: ByteArray): ByteArray {
        val isWebp = rawBytes.size >= 12 &&
            rawBytes[0] == 'R'.code.toByte() &&
            rawBytes[1] == 'I'.code.toByte() &&
            rawBytes[2] == 'F'.code.toByte() &&
            rawBytes[3] == 'F'.code.toByte() &&
            rawBytes[8] == 'W'.code.toByte() &&
            rawBytes[9] == 'E'.code.toByte() &&
            rawBytes[10] == 'B'.code.toByte() &&
            rawBytes[11] == 'P'.code.toByte()

        val isGif = rawBytes.size >= 6 &&
            rawBytes[0] == 'G'.code.toByte() &&
            rawBytes[1] == 'I'.code.toByte() &&
            rawBytes[2] == 'F'.code.toByte()

        if (isWebp || isGif) {
            return rawBytes
        }

        return try {
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes
            val maxDim = 512
            val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
                val scale = maxDim.toFloat() / maxOf(decoded.width, decoded.height).toFloat()
                val newW = (decoded.width * scale).toInt().coerceAtLeast(1)
                val newH = (decoded.height * scale).toInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(decoded, newW, newH, true).also {
                    if (it != decoded) decoded.recycle()
                }
            } else {
                decoded
            }

            val out = ByteArrayOutputStream()
            @Suppress("DEPRECATION")
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                Bitmap.CompressFormat.WEBP
            }
            scaled.compress(format, 88, out)
            scaled.recycle()
            out.toByteArray().takeIf { it.isNotEmpty() } ?: rawBytes
        } catch (_: Exception) {
            rawBytes
        }
    }

    fun sendMediaMessage(
        context: Context,
        mediaUri: Uri,
        mediaType: Int,
        caption: String = "",
        replyToId: String? = null,
        replyToText: String? = null,
        replyToSenderId: Int? = null
    ) {
        if (mediaType == 3) {
            sendStickerMessage(
                context = context,
                stickerUri = mediaUri,
                replyToId = replyToId
            )
            return
        }

        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendMediaMessage(
                context = context,
                mediaUri = mediaUri,
                mediaType = mediaType,
                caption = caption,
                replyToId = replyToId
            )
            return
        }

        val appContext = context.applicationContext
        appContextRef = appContext

        val myCode = getMySenderCode(appContext)
        val partnerCode = getPartnerSenderCode(appContext)
        val messageId = UUID.randomUUID().toString()
        val fileId = UUID.randomUUID().toString()
        val timestamp = System.currentTimeMillis()
        val cleanCaption = caption.trim()

        engineScope.launch {
            try {
                val isVideo = mediaType == 2
                val extension = if (isVideo) "mp4" else "jpg"
                val permanentFileName = "MEDIA_${UUID.randomUUID().toString().take(8)}.$extension"
                val targetDir = if (isVideo) MomoStorage.getVideosSentDir(appContext) else MomoStorage.getPhotosSentDir(appContext)
                val permanentLocalFile = File(targetDir, permanentFileName)
                val relativeLocalPath = if (isVideo) "Media/Videos/Sent/$permanentFileName" else "Media/Photos/Sent/$permanentFileName"

                context.contentResolver.openInputStream(mediaUri)?.use { input ->
                    FileOutputStream(permanentLocalFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: throw IllegalArgumentException("Cannot open stream for mediaUri: $mediaUri")

                val initialBlurPreview = MediaCompressor.generateBlurThumbnail(
                    file = permanentLocalFile,
                    isVideo = isVideo
                )

                val pendingMessage = ChatMessage(
                    id = messageId,
                    senderId = myCode,
                    text = cleanCaption,
                    timestamp = timestamp,
                    status = 0,
                    replyToId = replyToId,
                    replyToText = null,
                    replyToSenderId = null,
                    mediaType = mediaType,
                    fileId = fileId,
                    cryptoKey = null,
                    cryptoIv = null,
                    localPath = relativeLocalPath,
                    fileSize = permanentLocalFile.length(),
                    blurPreview = initialBlurPreview
                )
                ChatRepository.saveMessage(appContext, pendingMessage)

                val fileToEncrypt = try {
                    if (isVideo) {
                        updateMediaProgress(messageId, "Compressing", 0f)
                        val compressed = MediaCompressor.compressVideo(appContext, Uri.fromFile(permanentLocalFile)) { progress ->
                            updateMediaProgress(messageId, "Compressing", progress)
                        }
                        if (compressed.exists() && compressed.length() > 0L) {
                            compressed.copyTo(permanentLocalFile, overwrite = true)
                            compressed.delete()
                        }
                        permanentLocalFile
                    } else {
                        updateMediaProgress(messageId, "Compressing", 0.15f)
                        val compressed = MediaCompressor.compressImage(appContext, permanentLocalFile)
                        updateMediaProgress(messageId, "Compressing", 1f)
                        if (compressed.exists() && compressed.length() > 0L) {
                            compressed.copyTo(permanentLocalFile, overwrite = true)
                            compressed.delete()
                        }
                        permanentLocalFile
                    }
                } catch (compEx: Exception) {
                    compEx.printStackTrace()
                    permanentLocalFile
                }

                val finalFileSize = fileToEncrypt.length()
                val finalBlurPreview = initialBlurPreview ?: MediaCompressor.generateBlurThumbnail(
                    file = fileToEncrypt,
                    isVideo = isVideo
                )

                val encResult = MediaCrypto.encryptFile(appContext, fileToEncrypt)

                val readyMessage = pendingMessage.copy(
                    cryptoKey = encResult.base64Key,
                    cryptoIv = encResult.base64Iv,
                    fileSize = finalFileSize,
                    blurPreview = finalBlurPreview
                )
                ChatRepository.saveMessage(appContext, readyMessage)

                updateMediaProgress(messageId, "Sending", 0f)
                val uploadResult = FirebaseMediaManager.uploadEncryptedMedia(
                    encryptedFile = encResult.encryptedFile,
                    fileId = fileId
                ) { progress ->
                    updateMediaProgress(messageId, "Sending", progress)
                }

                if (encResult.encryptedFile.exists()) {
                    encResult.encryptedFile.delete()
                }

                if (uploadResult.isSuccess) {
                    updateMediaProgress(messageId, "Sending", 1f)
                    delay(200L)
                    pushToFirebaseQueue(appContext, readyMessage, partnerCode)
                } else {
                    uploadResult.exceptionOrNull()?.printStackTrace()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                clearMediaProgress(messageId)
            }
        }
    }

    private fun pushToFirebaseQueue(context: Context, message: ChatMessage, receiverCode: Int) {
        val payload = mutableMapOf<String, Any>(
            "id" to message.id,
            "send" to message.senderId,
            "text" to message.text,
            "time" to message.timestamp,
            "status" to 1
        )

        if (!message.replyToId.isNullOrEmpty()) {
            payload["rId"] = message.replyToId
        }

        if (message.mediaType > 0) {
            payload["mType"] = message.mediaType
            message.fileId?.let { payload["fId"] = it }
            message.cryptoKey?.let { payload["cKey"] = it }
            message.cryptoIv?.let { payload["cIv"] = it }
            if (message.fileSize > 0L) {
                payload["fSize"] = message.fileSize
            }
            if (!message.blurPreview.isNullOrEmpty()) {
                payload["bPrev"] = message.blurPreview
            }
        }

        val queueRef = database.reference
            .child("momo_chat")
            .child("messages")
            .child(receiverCode.toString())
            .child(message.id)

        queueRef.setValue(payload).addOnSuccessListener {
            engineScope.launch {
                ChatRepository.updateMessageStatus(context, message.id, 1)
            }
        }
    }

    private fun listenForIncomingMessages(context: Context, myCode: Int, partnerCode: Int) {
        val ref = database.reference
            .child("momo_chat")
            .child("messages")
            .child(myCode.toString())

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val messageId = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
                val senderCode = snapshot.child("send").getValue(Long::class.java)?.toInt() ?: partnerCode

                if (senderCode == myCode) {
                    snapshot.ref.removeValue()
                    return
                }

                val text = snapshot.child("text").getValue(String::class.java) ?: ""
                val timestamp = snapshot.child("time").getValue(Long::class.java)?.toLong() ?: System.currentTimeMillis()

                val replyToId = snapshot.child("rId").getValue(String::class.java)
                    ?: snapshot.child("replyToId").getValue(String::class.java)

                val mType = snapshot.child("mType").getValue(Long::class.java)?.toInt()
                    ?: snapshot.child("mediaType").getValue(Long::class.java)?.toInt() ?: 0
                val fId = snapshot.child("fId").getValue(String::class.java)
                    ?: snapshot.child("fileId").getValue(String::class.java)
                val cKey = snapshot.child("cKey").getValue(String::class.java)
                    ?: snapshot.child("cryptoKey").getValue(String::class.java)
                val cIv = snapshot.child("cIv").getValue(String::class.java)
                    ?: snapshot.child("cryptoIv").getValue(String::class.java)
                val fSize = snapshot.child("fSize").getValue(Long::class.java)
                    ?: snapshot.child("fileSize").getValue(Long::class.java) ?: 0L
                val bPrev = snapshot.child("bPrev").getValue(String::class.java)
                    ?: snapshot.child("blurPreview").getValue(String::class.java)

                val isScheduledForFuture = timestamp > System.currentTimeMillis() + 1000L
                val activeNow = isChatScreenActive || isCompanionGuestInChat
                val initialDeliveryStatus = if (activeNow && !isScheduledForFuture) 3 else 2

                val existingStickerFile = if (mType == 3) {
                    MomoStorage.findStickerFileById(context, fId)
                } else null

                val preResolvedLocalPath = existingStickerFile?.let { "Media/Stickers/${it.name}" }

                val incomingMessage = ChatMessage(
                    id = messageId,
                    senderId = senderCode,
                    text = text,
                    timestamp = timestamp,
                    status = initialDeliveryStatus,
                    replyToId = replyToId,
                    replyToText = null,
                    replyToSenderId = null,
                    mediaType = mType,
                    fileId = fId,
                    cryptoKey = cKey,
                    cryptoIv = cIv,
                    localPath = preResolvedLocalPath,
                    fileSize = fSize,
                    blurPreview = bPrev
                )

                engineScope.launch {
                    ChatRepository.saveMessage(context, incomingMessage)
                    snapshot.ref.removeValue()
                    sendReceipt(senderCode, messageId, initialDeliveryStatus)

                    if (mType == 3 && !fId.isNullOrEmpty()) {
                        if (existingStickerFile != null) {
                            FirebaseMediaManager.deleteMediaFromFirebase(fId)
                        } else {
                            downloadMediaMessage(context, incomingMessage)
                        }
                    }

                    if (isScheduledForFuture) {
                        ChatScheduleManager.scheduleReveal(context, timestamp)
                    } else if (!activeNow) {
                        ChatNotificationManager.onIncomingMessage(context, myCode)
                    }
                }
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        inboxRef = ref
        inboxListener = listener
        ref.addChildEventListener(listener)
    }

    private fun listenForSyncActions(context: Context, myCode: Int) {
        val ref = database.reference
            .child("momo_chat")
            .child("sync")
            .child(myCode.toString())

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val action = snapshot.child("action").getValue(String::class.java)
                val messageId = snapshot.child("id").getValue(String::class.java)

                if (!messageId.isNullOrEmpty()) {
                    engineScope.launch {
                        when (action) {
                            "DELETE" -> {
                                ChatRepository.deleteMessages(context, setOf(messageId))
                            }
                            "EDIT" -> {
                                val newText = snapshot.child("text").getValue(String::class.java) ?: ""
                                ChatRepository.editMessageText(context, messageId, newText)
                            }
                            "REACT" -> {
                                val partnerCode = if (myCode == 1) 2 else 1
                                val senderId = snapshot.child("senderId").getValue(Long::class.java)?.toInt() ?: partnerCode
                                val emoji = snapshot.child("emoji").getValue(String::class.java) ?: ""
                                ChatRepository.updateMessageReaction(context, messageId, senderId, emoji)
                            }
                        }
                        snapshot.ref.removeValue()
                    }
                } else {
                    snapshot.ref.removeValue()
                }
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        syncRef = ref
        syncListener = listener
        ref.addChildEventListener(listener)
    }

    fun downloadMediaMessage(context: Context, message: ChatMessage) {
        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendDownloadMedia(message.id)
            return
        }

        val appContext = context.applicationContext
        val fileId = message.fileId ?: return
        val cryptoKey = message.cryptoKey ?: return
        val cryptoIv = message.cryptoIv ?: return

        if (message.mediaType == 3) {
            val alreadySavedSticker = MomoStorage.findStickerFileById(appContext, fileId)
            if (alreadySavedSticker != null) {
                engineScope.launch {
                    ChatRepository.saveMessage(
                        appContext,
                        message.copy(localPath = "Media/Stickers/${alreadySavedSticker.name}")
                    )
                    FirebaseMediaManager.deleteMediaFromFirebase(fileId)
                }
                return
            }
        }

        if (_mediaProgressFlow.value.containsKey(message.id)) return

        engineScope.launch {
            val cacheFolder = File(appContext.cacheDir, "media_cache").apply {
                if (!exists()) mkdirs()
            }
            val tempEncFile = File(cacheFolder, "TEMP_${fileId}.enc")

            try {
                updateMediaProgress(message.id, "Downloading", 0f)
                val downloadResult = FirebaseMediaManager.downloadEncryptedMedia(
                    fileId = fileId,
                    targetFile = tempEncFile
                ) { progress ->
                    updateMediaProgress(message.id, "Downloading", progress)
                }

                if (downloadResult.isSuccess) {
                    updateMediaProgress(message.id, "Downloading", 1f)
                    delay(180L)

                    val isSticker = message.mediaType == 3
                    val isVideo = message.mediaType == 2
                    val extension = when {
                        isSticker -> "webp"
                        isVideo -> "mp4"
                        else -> "jpg"
                    }
                    val fileName = if (isSticker) {
                        if (fileId.endsWith(".webp", ignoreCase = true)) fileId else "$fileId.webp"
                    } else {
                        "MEDIA_${UUID.randomUUID().toString().take(8)}.$extension"
                    }
                    val targetDir = when {
                        isSticker -> MomoStorage.getStickersDir(appContext)
                        isVideo -> MomoStorage.getVideosDir(appContext)
                        else -> MomoStorage.getPhotosDir(appContext)
                    }
                    val targetFile = File(targetDir, fileName)
                    val relativeLocalPath = when {
                        isSticker -> "Media/Stickers/$fileName"
                        isVideo -> "Media/Videos/$fileName"
                        else -> "Media/Photos/$fileName"
                    }

                    MediaCrypto.decryptFile(
                        context = appContext,
                        encryptedFile = tempEncFile,
                        base64Key = cryptoKey,
                        base64Iv = cryptoIv,
                        destinationFile = targetFile
                    )

                    ChatRepository.saveMessage(
                        appContext,
                        message.copy(localPath = relativeLocalPath)
                    )

                    FirebaseMediaManager.deleteMediaFromFirebase(fileId)
                } else {
                    downloadResult.exceptionOrNull()?.printStackTrace()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                if (tempEncFile.exists()) {
                    tempEncFile.delete()
                }
                clearMediaProgress(message.id)
            }
        }
    }

    private fun listenForReceipts(context: Context, myCode: Int) {
        val ref = database.reference
            .child("momo_chat")
            .child("receipts")
            .child(myCode.toString())

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                handleReceiptSnapshot(context, snapshot)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                handleReceiptSnapshot(context, snapshot)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        receiptsRef = ref
        receiptsListener = listener
        ref.addChildEventListener(listener)
    }

    private fun handleReceiptSnapshot(context: Context, snapshot: DataSnapshot) {
        val messageId = snapshot.key ?: return
        val newStatus = snapshot.getValue(Long::class.java)?.toInt() ?: return

        engineScope.launch {
            var updated = ChatRepository.updateMessageStatus(context, messageId, newStatus)
            if (!updated) {
                delay(150L)
                updated = ChatRepository.updateMessageStatus(context, messageId, newStatus)
            }
            snapshot.ref.removeValue()
        }
    }

    fun markChatAsRead(context: Context) {
        if (CompanionSessionStore.isGuestMode) {
            CompanionClient.sendMarkRead()
            return
        }

        val appContext = context.applicationContext
        appContextRef = appContext
        val myCode = getMySenderCode(appContext)
        val partnerCode = getPartnerSenderCode(appContext)

        ChatNotificationManager.clearNotifications(appContext)

        engineScope.launch {
            val readMessageIds = ChatRepository.markIncomingMessagesAsRead(appContext, myCode)
            for (msgId in readMessageIds) {
                sendReceipt(partnerCode, msgId, 3)
            }
        }
    }

    private fun sendReceipt(targetSenderCode: Int, messageId: String, status: Int) {
        database.reference
            .child("momo_chat")
            .child("receipts")
            .child(targetSenderCode.toString())
            .child(messageId)
            .setValue(status)
    }

    private fun listenForNetworkReconnect(context: Context) {
        val connectedRef = database.getReference(".info/connected")
        connectedRef.addValueEventListener(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val isConnected = snapshot.getValue(Boolean::class.java) ?: false
                if (isConnected) {
                    val myCode = getMySenderCode(context)
                    syncMyPresenceWithCurrentState(myCode)
                    retryPendingMessages(context)
                    updateFCMToken(context)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun retryPendingMessages(context: Context) {
        val partnerCode = getPartnerSenderCode(context)
        engineScope.launch {
            val pendingList = ChatRepository.getPendingMessages()
            for (message in pendingList) {
                if (message.mediaType == 0) {
                    pushToFirebaseQueue(context, message, partnerCode)
                } else if (!message.fileId.isNullOrEmpty() && !message.cryptoKey.isNullOrEmpty() && !message.cryptoIv.isNullOrEmpty()) {
                    pushToFirebaseQueue(context, message, partnerCode)
                }
            }
        }
    }
}
