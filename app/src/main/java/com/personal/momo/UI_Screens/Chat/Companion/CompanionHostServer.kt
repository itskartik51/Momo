package com.personal.momo.UI_Screens.Chat.Companion

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.personal.momo.Cache.CacheManager
import com.personal.momo.MainActivity
import com.personal.momo.UI_Screens.Chat.ChatEngine
import com.personal.momo.UI_Screens.Chat.ChatRepository
import com.personal.momo.UI_Screens.Chat.MomoStorage
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefWallpaperManager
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
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.spec.SecretKeySpec

data class PendingPairingRequest(
    val code: String,
    val guestDeviceHash: String,
    val expiresAt: Long,
    val failedAttempts: Int = 0
)

object CompanionHostServer {
    private const val PAIR_VALIDITY_MS = 60_000L
    private const val MAX_PAIR_ATTEMPTS = 3
    private const val LOCKOUT_MS = 60_000L
    private const val MAX_WALLPAPER_BYTES = 2 * 1024 * 1024
    private const val PAIR_CHANNEL_ID = "momo_companion_pair_channel"
    private const val PAIR_NOTIF_ID = 47921

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var isRunning = false

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    private var udpSocket: DatagramSocket? = null

    @Volatile
    private var activeGuestSocket: Socket? = null

    @Volatile
    private var activeGuestOut: DataOutputStream? = null

    @Volatile
    private var activeSessionKey: SecretKeySpec? = null

    @Volatile
    private var activePushJobs: List<Job> = emptyList()

    @Volatile
    private var pairingLockoutUntil: Long = 0L

    private val pendingGuestMediaIds = ConcurrentHashMap.newKeySet<String>()

    private val _pendingPairingFlow = MutableStateFlow<PendingPairingRequest?>(null)
    val pendingPairingFlow: StateFlow<PendingPairingRequest?> = _pendingPairingFlow.asStateFlow()

    private val _isGuestConnectedFlow = MutableStateFlow(false)
    val isGuestConnectedFlow: StateFlow<Boolean> = _isGuestConnectedFlow.asStateFlow()

    @Synchronized
    fun start(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        appContextRef = appContext
        if (isRunning) return
        isRunning = true

        scope.launch {
            ChatRepository.init(appContext)
            ChatEngine.startEngine(appContext)
            PrefNameManager.init(appContext)
            PrefProfileManager.init(appContext)
            PrefWallpaperManager.init(appContext)
        }

        startTcpListener(appContext)
        startUdpDiscoveryResponder()
    }

    @Synchronized
    fun stop() {
        isRunning = false
        clearPendingPairing()
        disconnectActiveGuest()
        runCatching { serverSocket?.close() }
        serverSocket = null
        runCatching { udpSocket?.close() }
        udpSocket = null
    }

    fun dismissPendingPairing() {
        clearPendingPairing()
    }

    private fun startTcpListener(appContext: Context) {
        scope.launch {
            while (isRunning) {
                try {
                    val ss = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(CompanionProtocol.TCP_PORT))
                    }
                    serverSocket = ss

                    while (isRunning && !ss.isClosed) {
                        val client = try {
                            ss.accept()
                        } catch (_: Exception) {
                            break
                        }
                        scope.launch {
                            handleClientSocket(appContext, client)
                        }
                    }
                } catch (_: Exception) {
                    delay(2000L)
                } finally {
                    runCatching { serverSocket?.close() }
                    serverSocket = null
                }
            }
        }
    }

    private fun startUdpDiscoveryResponder() {
        scope.launch {
            val bootKey = CompanionCrypto.deriveBootstrapKey()
            while (isRunning) {
                try {
                    val ds = DatagramSocket(null).apply {
                        reuseAddress = true
                        broadcast = true
                        bind(InetSocketAddress(CompanionProtocol.UDP_DISCOVERY_PORT))
                    }
                    udpSocket = ds
                    val buf = ByteArray(1024)

                    while (isRunning && !ds.isClosed) {
                        val packet = DatagramPacket(buf, buf.size)
                        ds.receive(packet)
                        try {
                            val encrypted = packet.data.copyOf(packet.length)
                            val plain = CompanionCrypto.decrypt(encrypted, bootKey)
                            val json = JSONObject(String(plain, Charsets.UTF_8))
                            if (json.optString("type") == "DISCOVER") {
                                val replyJson = JSONObject().apply {
                                    put("type", "DISCOVER_ACK")
                                    put("port", CompanionProtocol.TCP_PORT)
                                }
                                val replyEnc = CompanionCrypto.encrypt(
                                    replyJson.toString().toByteArray(Charsets.UTF_8),
                                    bootKey
                                )
                                val replyPacket = DatagramPacket(
                                    replyEnc,
                                    replyEnc.size,
                                    packet.address,
                                    packet.port
                                )
                                ds.send(replyPacket)
                            }
                        } catch (_: Exception) {
                        }
                    }
                } catch (_: Exception) {
                    delay(2500L)
                } finally {
                    runCatching { udpSocket?.close() }
                    udpSocket = null
                }
            }
        }
    }

    private suspend fun handleClientSocket(appContext: Context, socket: Socket) {
        val bootKey = CompanionCrypto.deriveBootstrapKey()
        var sessionKey: SecretKeySpec? = null
        var isAuthenticatedSession = false

        try {
            socket.tcpNoDelay = true
            socket.soTimeout = 12_000

            val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
            val out = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))

            while (isRunning && !socket.isClosed) {
                val frame = CompanionProtocol.readFrame(input, sessionKey ?: bootKey)

                if (!isAuthenticatedSession) {
                    if (frame !is CompanionFrame.JsonFrame) break
                    val msg = frame.json
                    when (msg.optString("type")) {
                        "PAIR_KNOCK" -> {
                            val guestHash = msg.optString("deviceHash", "").trim().lowercase()
                            if (guestHash.length != 64) break

                            val now = System.currentTimeMillis()
                            if (now < pairingLockoutUntil) {
                                CompanionProtocol.writeJsonFrame(
                                    out,
                                    JSONObject().apply {
                                        put("type", "PAIR_LOCKED")
                                        put("retryAfterMs", pairingLockoutUntil - now)
                                    },
                                    bootKey
                                )
                                break
                            }

                            val current = _pendingPairingFlow.value
                            val pending = if (
                                current != null &&
                                current.guestDeviceHash == guestHash &&
                                current.expiresAt > now + 5000L
                            ) {
                                current
                            } else {
                                val created = PendingPairingRequest(
                                    code = CompanionCrypto.generatePairingCode(6),
                                    guestDeviceHash = guestHash,
                                    expiresAt = now + PAIR_VALIDITY_MS
                                )
                                _pendingPairingFlow.value = created
                                showPairingNotification(appContext, created.code)
                                schedulePairingExpiry(created.expiresAt)
                                created
                            }

                            CompanionProtocol.writeJsonFrame(
                                out,
                                JSONObject().apply {
                                    put("type", "KNOCK_ACK")
                                    put("expiresAt", pending.expiresAt)
                                },
                                bootKey
                            )
                            socket.soTimeout = 65_000
                        }

                        "PAIR_VERIFY" -> {
                            val guestHash = msg.optString("deviceHash", "").trim().lowercase()
                            val enteredCode = msg.optString("code", "").trim().uppercase()
                            val pending = _pendingPairingFlow.value
                            val now = System.currentTimeMillis()

                            if (pending == null || now > pending.expiresAt || pending.guestDeviceHash != guestHash) {
                                clearPendingPairing()
                                CompanionProtocol.writeJsonFrame(
                                    out,
                                    JSONObject().apply {
                                        put("type", "PAIR_FAIL")
                                        put("reason", "EXPIRED")
                                    },
                                    bootKey
                                )
                                break
                            }

                            if (CompanionCrypto.constantTimeEquals(enteredCode, pending.code)) {
                                val token = CompanionCrypto.generateSessionToken()
                                val expiresAt = now + CompanionSessionStore.SESSION_DURATION_MILLIS
                                CompanionSessionStore.saveHostSession(appContext, token, guestHash, expiresAt)
                                clearPendingPairing()

                                CompanionProtocol.writeJsonFrame(
                                    out,
                                    JSONObject().apply {
                                        put("type", "PAIR_OK")
                                        put("token", token)
                                        put("expiresAt", expiresAt)
                                    },
                                    bootKey
                                )

                                sessionKey = CompanionCrypto.deriveSessionKey(token)
                                isAuthenticatedSession = true
                                socket.soTimeout = 10_000
                                attachActiveGuest(appContext, socket, out, sessionKey)
                            } else {
                                val attempts = pending.failedAttempts + 1
                                val left = (MAX_PAIR_ATTEMPTS - attempts).coerceAtLeast(0)
                                if (attempts >= MAX_PAIR_ATTEMPTS) {
                                    pairingLockoutUntil = now + LOCKOUT_MS
                                    clearPendingPairing()
                                    CompanionProtocol.writeJsonFrame(
                                        out,
                                        JSONObject().apply {
                                            put("type", "PAIR_FAIL")
                                            put("reason", "LOCKED")
                                            put("attemptsLeft", 0)
                                        },
                                        bootKey
                                    )
                                    break
                                } else {
                                    _pendingPairingFlow.value = pending.copy(failedAttempts = attempts)
                                    CompanionProtocol.writeJsonFrame(
                                        out,
                                        JSONObject().apply {
                                            put("type", "PAIR_FAIL")
                                            put("reason", "INVALID")
                                            put("attemptsLeft", left)
                                        },
                                        bootKey
                                    )
                                }
                            }
                        }

                        "AUTH_TOKEN" -> {
                            val guestHash = msg.optString("deviceHash", "").trim().lowercase()
                            val token = msg.optString("token", "").trim()
                            val saved = CompanionSessionStore.getHostSession(appContext)

                            if (
                                saved != null &&
                                saved.guestDeviceHash == guestHash &&
                                CompanionCrypto.constantTimeEquals(token, saved.token)
                            ) {
                                CompanionProtocol.writeJsonFrame(
                                    out,
                                    JSONObject().apply {
                                        put("type", "AUTH_OK")
                                        put("expiresAt", saved.expiresAt)
                                    },
                                    bootKey
                                )
                                sessionKey = CompanionCrypto.deriveSessionKey(saved.token)
                                isAuthenticatedSession = true
                                socket.soTimeout = 10_000
                                attachActiveGuest(appContext, socket, out, sessionKey)
                            } else {
                                CompanionProtocol.writeJsonFrame(
                                    out,
                                    JSONObject().apply {
                                        put("type", "AUTH_EXPIRED")
                                    },
                                    bootKey
                                )
                                break
                            }
                        }

                        else -> break
                    }
                } else {
                    val activeKey = sessionKey ?: break
                    handleAuthenticatedFrame(appContext, out, activeKey, frame)
                }
            }
        } catch (_: Exception) {
        } finally {
            if (isAuthenticatedSession && activeGuestSocket === socket) {
                disconnectActiveGuest()
            } else {
                runCatching { socket.close() }
            }
        }
    }

    @Synchronized
    private fun attachActiveGuest(
        appContext: Context,
        socket: Socket,
        out: DataOutputStream,
        key: SecretKeySpec
    ) {
        disconnectActiveGuest()
        activeGuestSocket = socket
        activeGuestOut = out
        activeSessionKey = key
        _isGuestConnectedFlow.value = true

        val jobs = mutableListOf<Job>()

        // Initial metadata + last 100 messages + avatars/wallpaper async
        jobs += scope.launch {
            sendMetaSync(appContext, out, key)
            sendSnapshot100(out, key)
            sendPresence(out, key)
            sendMediaProgress(out, key)
            sendAvatarsAndWallpaperAsync(appContext, out, key)
        }

        // Observe messagesFlow for real-time replication & pending guest media downloads
        jobs += scope.launch {
            var lastSignature = ""
            ChatRepository.messagesFlow.collect { allMessages ->
                if (activeGuestOut !== out) return@collect
                val last100 = allMessages.takeLast(CompanionProtocol.MAX_GUEST_MESSAGES)

                // Check if any media requested by Guest has finished downloading on Host
                for (msg in last100) {
                    if (msg.id in pendingGuestMediaIds && !msg.localPath.isNullOrBlank()) {
                        val file = MomoStorage.resolveLocalMediaFile(appContext, msg.localPath)
                        if (file != null && file.exists() && file.length() > 0L) {
                            pendingGuestMediaIds.remove(msg.id)
                            scope.launch {
                                sendMediaFileToGuest(out, key, msg.id, msg.mediaType == 2, file)
                            }
                        }
                    }
                }

                val arr = CompanionProtocol.serializeMessagesForGuest(last100)
                val sig = arr.toString()
                if (sig != lastSignature) {
                    lastSignature = sig
                    runCatching {
                        CompanionProtocol.writeJsonFrame(
                            out,
                            JSONObject().apply {
                                put("type", "SNAPSHOT_100")
                                put("messages", arr)
                            },
                            key
                        )
                    }
                }
            }
        }

        // Observe partner presence
        jobs += scope.launch {
            ChatEngine.partnerPresenceFlow.collect { presence ->
                if (activeGuestOut !== out) return@collect
                runCatching {
                    CompanionProtocol.writeJsonFrame(
                        out,
                        JSONObject().apply {
                            put("type", "PRESENCE_UPDATE")
                            put("inChat", presence.inChat)
                            put("lastSeen", presence.lastSeen)
                            put("isTyping", presence.isTyping)
                        },
                        key
                    )
                }
            }
        }

        // Observe media transfer progress
        jobs += scope.launch {
            ChatEngine.mediaProgressFlow.collect { progressMap ->
                if (activeGuestOut !== out) return@collect
                val pObj = JSONObject()
                for ((msgId, info) in progressMap) {
                    pObj.put(
                        msgId,
                        JSONObject().apply {
                            put("stage", info.stage)
                            put("progress", info.progress.toDouble())
                        }
                    )
                }
                runCatching {
                    CompanionProtocol.writeJsonFrame(
                        out,
                        JSONObject().apply {
                            put("type", "PROGRESS_UPDATE")
                            put("items", pObj)
                        },
                        key
                    )
                }
            }
        }

        // Keepalive ping loop
        jobs += scope.launch {
            while (isActive && activeGuestOut === out) {
                delay(3000L)
                val ok = runCatching {
                    CompanionProtocol.writeJsonFrame(
                        out,
                        JSONObject().apply { put("type", "PING") },
                        key
                    )
                }.isSuccess
                if (!ok) {
                    disconnectActiveGuest()
                    break
                }
            }
        }

        activePushJobs = jobs
    }

    @Synchronized
    private fun disconnectActiveGuest() {
        val ctx = appContextRef
        activePushJobs.forEach { it.cancel() }
        activePushJobs = emptyList()
        pendingGuestMediaIds.clear()
        runCatching { activeGuestSocket?.close() }
        activeGuestSocket = null
        activeGuestOut = null
        activeSessionKey = null
        _isGuestConnectedFlow.value = false
        if (ctx != null) {
            ChatEngine.setPresenceFromCompanion(ctx, guestInChat = false)
        }
    }

    private fun handleAuthenticatedFrame(
        appContext: Context,
        out: DataOutputStream,
        key: SecretKeySpec,
        frame: CompanionFrame
    ) {
        when (frame) {
            is CompanionFrame.JsonFrame -> {
                val json = frame.json
                when (json.optString("type")) {
                    "PING" -> {
                        runCatching {
                            CompanionProtocol.writeJsonFrame(
                                out,
                                JSONObject().apply { put("type", "PONG") },
                                key
                            )
                        }
                    }

                    "PONG" -> {}

                    "CMD_SEND" -> {
                        val text = json.optString("text", "")
                        val replyToId = json.optString("replyToId", "").takeIf { it.isNotEmpty() }
                        if (text.isNotBlank()) {
                            ChatEngine.sendMessage(
                                context = appContext,
                                text = text,
                                replyToId = replyToId,
                                replyToText = null,
                                replyToSenderId = null
                            )
                        }
                    }

                    "CMD_EDIT" -> {
                        val messageId = json.optString("messageId", "")
                        val newText = json.optString("newText", "")
                        if (messageId.isNotBlank() && newText.isNotBlank()) {
                            ChatEngine.editMessage(appContext, messageId, newText)
                        }
                    }

                    "CMD_UNSEND" -> {
                        val idsArr = json.optJSONArray("ids") ?: return
                        val ids = mutableSetOf<String>()
                        for (i in 0 until idsArr.length()) {
                            val id = idsArr.optString(i, "")
                            if (id.isNotBlank()) ids.add(id)
                        }
                        if (ids.isNotEmpty()) {
                            ChatEngine.unsendMessages(appContext, ids)
                        }
                    }

                    "CMD_DELETE_FOR_ME" -> {
                        val idsArr = json.optJSONArray("ids") ?: return
                        val ids = mutableSetOf<String>()
                        for (i in 0 until idsArr.length()) {
                            val id = idsArr.optString(i, "")
                            if (id.isNotBlank()) ids.add(id)
                        }
                        if (ids.isNotEmpty()) {
                            scope.launch {
                                ChatRepository.deleteMessages(appContext, ids)
                            }
                        }
                    }

                    "CMD_REACT" -> {
                        val messageId = json.optString("messageId", "")
                        val emoji = json.optString("emoji", "")
                        if (messageId.isNotBlank()) {
                            ChatEngine.setReaction(appContext, messageId, emoji)
                        }
                    }

                    "CMD_TYPING" -> {
                        val typing = json.optBoolean("typing", false)
                        ChatEngine.setTyping(appContext, typing)
                    }

                    "CMD_CHAT_ACTIVE" -> {
                        val active = json.optBoolean("active", false)
                        ChatEngine.setPresenceFromCompanion(appContext, guestInChat = active)
                    }

                    "CMD_MARK_READ" -> {
                        ChatEngine.markChatAsRead(appContext)
                    }

                    "CMD_DOWNLOAD_MEDIA" -> {
                        val messageId = json.optString("messageId", "")
                        if (messageId.isBlank()) return
                        val msg = ChatRepository.messagesFlow.value.find { it.id == messageId } ?: return
                        val existingFile = MomoStorage.resolveLocalMediaFile(appContext, msg.localPath)
                        if (existingFile != null && existingFile.exists() && existingFile.length() > 0L) {
                            scope.launch {
                                sendMediaFileToGuest(out, key, msg.id, msg.mediaType == 2, existingFile)
                            }
                        } else {
                            pendingGuestMediaIds.add(msg.id)
                            ChatEngine.downloadMediaMessage(appContext, msg)
                        }
                    }
                }
            }

            is CompanionFrame.BinaryFrame -> {
                val meta = frame.meta
                if (meta.optString("type") == "CMD_SEND_MEDIA") {
                    val mediaType = meta.optInt("mediaType", 1)
                    val caption = meta.optString("caption", "")
                    val replyToId = meta.optString("replyToId", "").takeIf { it.isNotEmpty() }
                    val ext = meta.optString("ext", if (mediaType == 2) "mp4" else "jpg")
                    val bytes = frame.data
                    if (bytes.isEmpty()) return

                    scope.launch {
                        try {
                            val dir = File(appContext.cacheDir, "companion_incoming").apply {
                                if (!exists()) mkdirs()
                            }
                            val tempFile = File(dir, "GUEST_${UUID.randomUUID().toString().take(8)}.$ext")
                            tempFile.writeBytes(bytes)
                            ChatEngine.sendMediaMessage(
                                context = appContext,
                                mediaUri = Uri.fromFile(tempFile),
                                mediaType = mediaType,
                                caption = caption,
                                replyToId = replyToId,
                                replyToText = null,
                                replyToSenderId = null
                            )
                            delay(20_000L)
                            runCatching { if (tempFile.exists()) tempFile.delete() }
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    private fun sendMetaSync(appContext: Context, out: DataOutputStream, key: SecretKeySpec) {
        val userId = CacheManager.getAppUserId(appContext)
        val partnerName = PrefNameManager.getPartnerDisplayName(appContext)
        val wallConfig = PrefWallpaperManager.configFlow.value
        runCatching {
            CompanionProtocol.writeJsonFrame(
                out,
                JSONObject().apply {
                    put("type", "META_SYNC")
                    put("appUserId", userId)
                    put("partnerName", partnerName)
                    put("wallFileId", wallConfig.fileId)
                    put("wallFocusX", wallConfig.focusX.toDouble())
                    put("wallFocusY", wallConfig.focusY.toDouble())
                    put("wallZoom", wallConfig.userZoom.toDouble())
                    put("wallDim", wallConfig.dimLevel.toDouble())
                },
                key
            )
        }
    }

    private fun sendSnapshot100(out: DataOutputStream, key: SecretKeySpec) {
        val last100 = ChatRepository.messagesFlow.value.takeLast(CompanionProtocol.MAX_GUEST_MESSAGES)
        runCatching {
            CompanionProtocol.writeJsonFrame(
                out,
                JSONObject().apply {
                    put("type", "SNAPSHOT_100")
                    put("messages", CompanionProtocol.serializeMessagesForGuest(last100))
                },
                key
            )
        }
    }

    private fun sendPresence(out: DataOutputStream, key: SecretKeySpec) {
        val presence = ChatEngine.partnerPresenceFlow.value
        runCatching {
            CompanionProtocol.writeJsonFrame(
                out,
                JSONObject().apply {
                    put("type", "PRESENCE_UPDATE")
                    put("inChat", presence.inChat)
                    put("lastSeen", presence.lastSeen)
                    put("isTyping", presence.isTyping)
                },
                key
            )
        }
    }

    private fun sendMediaProgress(out: DataOutputStream, key: SecretKeySpec) {
        val progressMap = ChatEngine.mediaProgressFlow.value
        if (progressMap.isEmpty()) return
        val pObj = JSONObject()
        for ((msgId, info) in progressMap) {
            pObj.put(
                msgId,
                JSONObject().apply {
                    put("stage", info.stage)
                    put("progress", info.progress.toDouble())
                }
            )
        }
        runCatching {
            CompanionProtocol.writeJsonFrame(
                out,
                JSONObject().apply {
                    put("type", "PROGRESS_UPDATE")
                    put("items", pObj)
                },
                key
            )
        }
    }

    private fun sendAvatarsAndWallpaperAsync(
        appContext: Context,
        out: DataOutputStream,
        key: SecretKeySpec
    ) {
        val myPath = PrefProfileManager.myAvatarUrlFlow.value
        if (myPath.isNotBlank()) {
            val file = File(myPath)
            if (file.exists() && file.length() in 1..MAX_WALLPAPER_BYTES) {
                runCatching {
                    CompanionProtocol.writeBinaryFrame(
                        out,
                        JSONObject().apply { put("type", "ASSET_MY_AVATAR") },
                        file.readBytes(),
                        key
                    )
                }
            }
        }

        val partnerPath = PrefProfileManager.partnerAvatarUrlFlow.value
        if (partnerPath.isNotBlank()) {
            val file = File(partnerPath)
            if (file.exists() && file.length() in 1..MAX_WALLPAPER_BYTES) {
                runCatching {
                    CompanionProtocol.writeBinaryFrame(
                        out,
                        JSONObject().apply { put("type", "ASSET_PARTNER_AVATAR") },
                        file.readBytes(),
                        key
                    )
                }
            }
        }

        val wallFile = PrefWallpaperManager.localFileFlow.value
        if (wallFile != null && wallFile.exists() && wallFile.length() in 1..MAX_WALLPAPER_BYTES) {
            runCatching {
                CompanionProtocol.writeBinaryFrame(
                    out,
                    JSONObject().apply { put("type", "ASSET_WALLPAPER") },
                    wallFile.readBytes(),
                    key
                )
            }
        }
    }

    private fun sendMediaFileToGuest(
        out: DataOutputStream,
        key: SecretKeySpec,
        messageId: String,
        isVideo: Boolean,
        file: File
    ) {
        if (!file.exists() || file.length() <= 0L || file.length() > CompanionProtocol.MAX_FRAME_BYTES - 4096) {
            return
        }
        runCatching {
            val bytes = file.readBytes()
            CompanionProtocol.writeBinaryFrame(
                out,
                JSONObject().apply {
                    put("type", "MEDIA_FILE")
                    put("messageId", messageId)
                    put("ext", if (isVideo) "mp4" else "jpg")
                },
                bytes,
                key
            )
        }
    }

    private fun schedulePairingExpiry(expiresAt: Long) {
        scope.launch {
            val waitMs = (expiresAt - System.currentTimeMillis()).coerceAtLeast(0L)
            delay(waitMs + 250L)
            val current = _pendingPairingFlow.value
            if (current != null && current.expiresAt <= System.currentTimeMillis()) {
                clearPendingPairing()
            }
        }
    }

    private fun clearPendingPairing() {
        _pendingPairingFlow.value = null
        appContextRef?.let { cancelPairingNotification(it) }
    }

    private fun showPairingNotification(context: Context, code: String) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    PAIR_CHANNEL_ID,
                    "Companion Pairing Code",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Shows temporary 6-letter pairing code when a device requests access"
                }
                nm.createNotificationChannel(channel)
            }

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = PendingIntent.getActivity(
                context,
                47922,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notif = NotificationCompat.Builder(context, PAIR_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("Pairing Request")
                .setContentText("Code: $code (valid for 60s)")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()

            nm.notify(PAIR_NOTIF_ID, notif)
        } catch (_: Exception) {
        }
    }

    private fun cancelPairingNotification(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(PAIR_NOTIF_ID)
        } catch (_: Exception) {
        }
    }
}
