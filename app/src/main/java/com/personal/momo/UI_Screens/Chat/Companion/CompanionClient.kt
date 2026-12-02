package com.personal.momo.UI_Screens.Chat.Companion

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.ChatEngine
import com.personal.momo.UI_Screens.Chat.ChatRepository
import com.personal.momo.UI_Screens.Chat.MediaTransferProgress
import com.personal.momo.UI_Screens.Chat.PartnerPresence
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefWallpaperManager
import com.personal.momo.UI_Screens.Chat.Preference.WallpaperConfig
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
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.spec.SecretKeySpec

enum class CompanionClientState {
    IDLE,
    PAIRING_INPUT,
    WAITING_HOST,
    CONNECTED,
    SESSION_EXPIRED
}

object CompanionClient {
    private const val VOLATILE_ROOT_DIR = "companion_volatile_media"
    private const val MAX_SEND_MEDIA_BYTES = 24 * 1024 * 1024

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionStateFlow = MutableStateFlow(CompanionClientState.IDLE)
    val connectionStateFlow: StateFlow<CompanionClientState> = _connectionStateFlow.asStateFlow()

    private val _pairingErrorFlow = MutableStateFlow<String?>(null)
    val pairingErrorFlow: StateFlow<String?> = _pairingErrorFlow.asStateFlow()

    private val _isVerifyingCodeFlow = MutableStateFlow(false)
    val isVerifyingCodeFlow: StateFlow<Boolean> = _isVerifyingCodeFlow.asStateFlow()

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var activeDeviceHash: String = ""

    @Volatile
    private var pairingSocket: Socket? = null

    @Volatile
    private var pairingInput: DataInputStream? = null

    @Volatile
    private var pairingOut: DataOutputStream? = null

    @Volatile
    private var sessionSocket: Socket? = null

    @Volatile
    private var sessionOut: DataOutputStream? = null

    @Volatile
    private var sessionKey: SecretKeySpec? = null

    @Volatile
    private var sessionLoopJob: Job? = null

    @Volatile
    private var pingJob: Job? = null

    @Volatile
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var volatileSessionDir: File? = null

    @Volatile
    private var cachedWallpaperConfig: WallpaperConfig = WallpaperConfig()

    @Volatile
    private var cachedMyAvatarPath: String = ""

    @Volatile
    private var cachedPartnerAvatarPath: String = ""

    private val downloadedVolatilePaths = ConcurrentHashMap<String, String>()

    suspend fun probeHostOnHotspot(context: Context, deviceHash: String): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        appContextRef = appContext
        activeDeviceHash = deviceHash.lowercase()
        closePairingSocket()

        val candidates = discoverHostIps(appContext)
        val bootKey = CompanionCrypto.deriveBootstrapKey()

        for (ip in candidates) {
            val sock = Socket()
            try {
                sock.connect(InetSocketAddress(ip, CompanionProtocol.TCP_PORT), 650)
                sock.tcpNoDelay = true
                sock.soTimeout = 2500

                val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
                val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

                CompanionProtocol.writeJsonFrame(
                    out,
                    JSONObject().apply {
                        put("type", "PAIR_KNOCK")
                        put("deviceHash", activeDeviceHash)
                    },
                    bootKey
                )

                val frame = CompanionProtocol.readFrame(input, bootKey)
                if (frame is CompanionFrame.JsonFrame && frame.json.optString("type") == "KNOCK_ACK") {
                    sock.soTimeout = 65_000
                    pairingSocket = sock
                    pairingInput = input
                    pairingOut = out
                    _pairingErrorFlow.value = null
                    _connectionStateFlow.value = CompanionClientState.PAIRING_INPUT
                    return@withContext true
                }
                runCatching { sock.close() }
            } catch (_: Exception) {
                runCatching { sock.close() }
            }
        }
        false
    }

    fun submitPairingCode(context: Context, deviceHash: String, rawCode: String) {
        val code = rawCode.trim().uppercase()
        if (code.length != 6) {
            _pairingErrorFlow.value = "Enter 6-character code"
            return
        }
        val appContext = context.applicationContext
        appContextRef = appContext
        activeDeviceHash = deviceHash.lowercase()

        if (_isVerifyingCodeFlow.value) return
        _isVerifyingCodeFlow.value = true
        _pairingErrorFlow.value = null

        scope.launch {
            val bootKey = CompanionCrypto.deriveBootstrapKey()
            try {
                var sock = pairingSocket
                var input = pairingInput
                var out = pairingOut

                if (sock == null || sock.isClosed || input == null || out == null) {
                    val reProbed = probeHostOnHotspot(appContext, activeDeviceHash)
                    if (!reProbed) {
                        _pairingErrorFlow.value = "Host not found on Hotspot"
                        _isVerifyingCodeFlow.value = false
                        return@launch
                    }
                    sock = pairingSocket
                    input = pairingInput
                    out = pairingOut
                }

                if (sock == null || input == null || out == null) {
                    _pairingErrorFlow.value = "Connection lost"
                    _isVerifyingCodeFlow.value = false
                    return@launch
                }

                sock.soTimeout = 8_000
                CompanionProtocol.writeJsonFrame(
                    out,
                    JSONObject().apply {
                        put("type", "PAIR_VERIFY")
                        put("deviceHash", activeDeviceHash)
                        put("code", code)
                    },
                    bootKey
                )

                val frame = CompanionProtocol.readFrame(input, bootKey)
                if (frame is CompanionFrame.JsonFrame) {
                    val json = frame.json
                    when (json.optString("type")) {
                        "PAIR_OK" -> {
                            val token = json.optString("token", "")
                            val expiresAt = json.optLong("expiresAt", 0L)
                            if (token.isNotBlank() && expiresAt > System.currentTimeMillis()) {
                                CompanionSessionStore.saveGuestSession(appContext, token, expiresAt)
                                CompanionSessionStore.enterGuestMode()

                                val activeSocket = sock
                                val activeInput = input
                                val activeOut = out
                                pairingSocket = null
                                pairingInput = null
                                pairingOut = null
                                _isVerifyingCodeFlow.value = false
                                _pairingErrorFlow.value = null

                                val sKey = CompanionCrypto.deriveSessionKey(token)
                                registerNetworkLossMonitor(appContext)
                                runConnectedSocketLoop(appContext, activeSocket, activeInput, activeOut, sKey)
                                startGuestSession(appContext, activeDeviceHash)
                                return@launch
                            }
                        }

                        "PAIR_FAIL" -> {
                            val reason = json.optString("reason", "INVALID")
                            val left = json.optInt("attemptsLeft", 0)
                            when (reason) {
                                "EXPIRED" -> {
                                    closePairingSocket()
                                    _pairingErrorFlow.value = "Code expired. Reopen app to retry."
                                }
                                "LOCKED" -> {
                                    closePairingSocket()
                                    _pairingErrorFlow.value = "Too many wrong tries. Wait 1 minute."
                                }
                                else -> {
                                    _pairingErrorFlow.value = "Incorrect code ($left tries left)"
                                }
                            }
                        }

                        else -> {
                            closePairingSocket()
                            _pairingErrorFlow.value = "Pairing rejected"
                        }
                    }
                }
            } catch (_: Exception) {
                closePairingSocket()
                _pairingErrorFlow.value = "Host disconnected"
            } finally {
                _isVerifyingCodeFlow.value = false
            }
        }
    }

    fun cancelPairing() {
        closePairingSocket()
        _pairingErrorFlow.value = null
        _isVerifyingCodeFlow.value = false
        _connectionStateFlow.value = CompanionClientState.IDLE
    }

    fun startGuestSession(context: Context, deviceHash: String) {
        val appContext = context.applicationContext
        appContextRef = appContext
        activeDeviceHash = deviceHash.lowercase()

        val saved = CompanionSessionStore.getGuestSession(appContext)
        if (saved == null) {
            wipeGuestRamAndVolatile(appContext)
            _connectionStateFlow.value = CompanionClientState.SESSION_EXPIRED
            return
        }

        CompanionSessionStore.enterGuestMode()
        registerNetworkLossMonitor(appContext)

        if (sessionLoopJob?.isActive == true) return
        if (_connectionStateFlow.value != CompanionClientState.CONNECTED) {
            _connectionStateFlow.value = CompanionClientState.WAITING_HOST
        }

        sessionLoopJob = scope.launch {
            val bootKey = CompanionCrypto.deriveBootstrapKey()

            while (isActive) {
                val currentSaved = CompanionSessionStore.getGuestSession(appContext)
                if (currentSaved == null) {
                    wipeGuestRamAndVolatile(appContext)
                    _connectionStateFlow.value = CompanionClientState.SESSION_EXPIRED
                    break
                }

                if (_connectionStateFlow.value == CompanionClientState.CONNECTED) {
                    delay(1000L)
                    continue
                }

                val candidates = discoverHostIps(appContext)
                var connectedOnce = false

                for (ip in candidates) {
                    if (!isActive) break
                    val sock = Socket()
                    try {
                        sock.connect(InetSocketAddress(ip, CompanionProtocol.TCP_PORT), 650)
                        sock.tcpNoDelay = true
                        sock.soTimeout = 4000

                        val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
                        val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

                        CompanionProtocol.writeJsonFrame(
                            out,
                            JSONObject().apply {
                                put("type", "AUTH_TOKEN")
                                put("deviceHash", activeDeviceHash)
                                put("token", currentSaved.first)
                            },
                            bootKey
                        )

                        val reply = CompanionProtocol.readFrame(input, bootKey)
                        if (reply is CompanionFrame.JsonFrame) {
                            when (reply.json.optString("type")) {
                                "AUTH_OK" -> {
                                    val newExpiry = reply.json.optLong("expiresAt", currentSaved.second)
                                    if (newExpiry > System.currentTimeMillis()) {
                                        CompanionSessionStore.saveGuestSession(appContext, currentSaved.first, newExpiry)
                                    }
                                    val sKey = CompanionCrypto.deriveSessionKey(currentSaved.first)
                                    connectedOnce = true
                                    runConnectedSocketLoop(appContext, sock, input, out, sKey)
                                    break
                                }

                                "AUTH_EXPIRED" -> {
                                    runCatching { sock.close() }
                                    CompanionSessionStore.clearGuestSession(appContext)
                                    wipeGuestRamAndVolatile(appContext)
                                    _connectionStateFlow.value = CompanionClientState.SESSION_EXPIRED
                                    return@launch
                                }

                                else -> runCatching { sock.close() }
                            }
                        } else {
                            runCatching { sock.close() }
                        }
                    } catch (_: Exception) {
                        runCatching { sock.close() }
                    }
                }

                if (!connectedOnce) {
                    delay(1500L)
                } else {
                    delay(600L)
                }
            }
        }
    }

    fun stopGuestSession(context: Context) {
        val appContext = context.applicationContext
        unregisterNetworkLossMonitor(appContext)
        sessionLoopJob?.cancel()
        sessionLoopJob = null
        pingJob?.cancel()
        pingJob = null
        closePairingSocket()
        runCatching { sessionSocket?.close() }
        sessionSocket = null
        sessionOut = null
        sessionKey = null
        wipeGuestRamAndVolatile(appContext)
        if (_connectionStateFlow.value != CompanionClientState.SESSION_EXPIRED) {
            _connectionStateFlow.value = CompanionClientState.IDLE
        }
    }

    fun clearVolatileMedia(context: Context) {
        downloadedVolatilePaths.clear()
        volatileSessionDir = null
        runCatching {
            val root = File(context.applicationContext.cacheDir, VOLATILE_ROOT_DIR)
            if (root.exists()) {
                root.deleteRecursively()
            }
        }
    }

    private suspend fun runConnectedSocketLoop(
        appContext: Context,
        sock: Socket,
        input: DataInputStream,
        out: DataOutputStream,
        key: SecretKeySpec
    ) {
        try {
            clearVolatileMedia(appContext)
            volatileSessionDir = File(
                File(appContext.cacheDir, VOLATILE_ROOT_DIR),
                "S_${UUID.randomUUID().toString().take(8)}"
            ).apply { mkdirs() }

            sock.soTimeout = 10_000
            sessionSocket = sock
            sessionOut = out
            sessionKey = key
            _connectionStateFlow.value = CompanionClientState.CONNECTED

            pingJob?.cancel()
            pingJob = scope.launch {
                while (isActive && sessionSocket === sock) {
                    delay(3000L)
                    val ok = runCatching {
                        CompanionProtocol.writeJsonFrame(
                            out,
                            JSONObject().apply { put("type", "PING") },
                            key
                        )
                    }.isSuccess
                    if (!ok) {
                        runCatching { sock.close() }
                        break
                    }
                }
            }

            while (!sock.isClosed) {
                val frame = CompanionProtocol.readFrame(input, key)
                handleIncomingHostFrame(appContext, out, key, frame)
            }
        } catch (_: Exception) {
        } finally {
            pingJob?.cancel()
            pingJob = null
            runCatching { sock.close() }
            if (sessionSocket === sock) {
                sessionSocket = null
                sessionOut = null
                sessionKey = null
            }
            wipeGuestRamAndVolatile(appContext)
            if (_connectionStateFlow.value != CompanionClientState.SESSION_EXPIRED) {
                _connectionStateFlow.value = CompanionClientState.WAITING_HOST
            }
        }
    }

    private fun handleIncomingHostFrame(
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

                    "META_SYNC" -> {
                        val userId = json.optString("appUserId", "Kanu")
                        val partnerName = json.optString("partnerName", "")
                        CacheManager.setGuestUserIdInMemory(userId)
                        PrefNameManager.applyGuestPartnerNameInMemory(partnerName)
                        cachedWallpaperConfig = WallpaperConfig(
                            fileId = json.optString("wallFileId", ""),
                            focusX = json.optDouble("wallFocusX", 0.5).toFloat(),
                            focusY = json.optDouble("wallFocusY", 0.5).toFloat(),
                            userZoom = json.optDouble("wallZoom", 1.0).toFloat(),
                            dimLevel = json.optDouble("wallDim", 0.35).toFloat()
                        )
                    }

                    "SNAPSHOT_100" -> {
                        val arr = json.optJSONArray("messages") ?: return
                        val parsed = CompanionProtocol.deserializeMessagesForGuest(arr, downloadedVolatilePaths)
                        ChatRepository.setGuestMessagesInMemory(parsed)
                    }

                    "PRESENCE_UPDATE" -> {
                        val presence = PartnerPresence(
                            inChat = json.optBoolean("inChat", false),
                            lastSeen = json.optLong("lastSeen", 0L),
                            isTyping = json.optBoolean("isTyping", false)
                        )
                        ChatEngine.applyGuestPartnerPresence(presence)
                    }

                    "PROGRESS_UPDATE" -> {
                        val items = json.optJSONObject("items")
                        val map = mutableMapOf<String, MediaTransferProgress>()
                        if (items != null) {
                            val keys = items.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val item = items.optJSONObject(k) ?: continue
                                map[k] = MediaTransferProgress(
                                    stage = item.optString("stage", "Loading"),
                                    progress = item.optDouble("progress", 0.0).toFloat()
                                )
                            }
                        }
                        ChatEngine.applyGuestMediaProgress(map)
                    }
                }
            }

            is CompanionFrame.BinaryFrame -> {
                val meta = frame.meta
                val dir = volatileSessionDir ?: return
                if (!dir.exists()) dir.mkdirs()

                when (meta.optString("type")) {
                    "MEDIA_FILE" -> {
                        val messageId = meta.optString("messageId", "")
                        val ext = meta.optString("ext", "jpg")
                        if (messageId.isBlank() || frame.data.isEmpty()) return
                        val target = File(dir, "G_${messageId}.$ext")
                        runCatching {
                            target.writeBytes(frame.data)
                            downloadedVolatilePaths[messageId] = target.absolutePath
                            ChatRepository.updateGuestMessageLocalPathInMemory(messageId, target.absolutePath)
                        }
                    }

                    "ASSET_MY_AVATAR" -> {
                        if (frame.data.isEmpty()) return
                        val target = File(dir, "my_avatar.jpg")
                        runCatching {
                            target.writeBytes(frame.data)
                            cachedMyAvatarPath = target.absolutePath
                            PrefProfileManager.applyGuestAvatarsInMemory(cachedMyAvatarPath, cachedPartnerAvatarPath)
                        }
                    }

                    "ASSET_PARTNER_AVATAR" -> {
                        if (frame.data.isEmpty()) return
                        val target = File(dir, "partner_avatar.jpg")
                        runCatching {
                            target.writeBytes(frame.data)
                            cachedPartnerAvatarPath = target.absolutePath
                            PrefProfileManager.applyGuestAvatarsInMemory(cachedMyAvatarPath, cachedPartnerAvatarPath)
                        }
                    }

                    "ASSET_WALLPAPER" -> {
                        if (frame.data.isEmpty()) return
                        val target = File(dir, "chat_wallpaper.jpg")
                        runCatching {
                            target.writeBytes(frame.data)
                            PrefWallpaperManager.applyGuestWallpaperInMemory(cachedWallpaperConfig, target)
                        }
                    }
                }
            }
        }
    }

    private fun wipeGuestRamAndVolatile(context: Context) {
        ChatRepository.clearGuestMessagesInMemory()
        ChatEngine.applyGuestPartnerPresence(PartnerPresence())
        ChatEngine.applyGuestMediaProgress(emptyMap())
        CacheManager.setGuestUserIdInMemory(null)
        PrefNameManager.applyGuestPartnerNameInMemory("")
        cachedMyAvatarPath = ""
        cachedPartnerAvatarPath = ""
        PrefProfileManager.applyGuestAvatarsInMemory("", "")
        cachedWallpaperConfig = WallpaperConfig()
        PrefWallpaperManager.applyGuestWallpaperInMemory(WallpaperConfig(), null)
        clearVolatileMedia(context)
    }

    private fun sendCommandJson(payload: JSONObject) {
        val out = sessionOut ?: return
        val key = sessionKey ?: return
        scope.launch {
            val ok = runCatching {
                CompanionProtocol.writeJsonFrame(out, payload, key)
            }.isSuccess
            if (!ok) {
                runCatching { sessionSocket?.close() }
            }
        }
    }

    fun sendTextMessage(text: String, replyToId: String?) {
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_SEND")
                put("text", text)
                if (!replyToId.isNullOrEmpty()) put("replyToId", replyToId)
            }
        )
    }

    fun sendEditMessage(messageId: String, newText: String) {
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_EDIT")
                put("messageId", messageId)
                put("newText", newText)
            }
        )
    }

    fun sendUnsendMessages(messageIds: Set<String>) {
        val arr = JSONArray()
        messageIds.forEach { arr.put(it) }
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_UNSEND")
                put("ids", arr)
            }
        )
    }

    fun sendDeleteForMe(messageIds: Set<String>) {
        val arr = JSONArray()
        messageIds.forEach { arr.put(it) }
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_DELETE_FOR_ME")
                put("ids", arr)
            }
        )
    }

    fun sendReaction(messageId: String, emoji: String) {
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_REACT")
                put("messageId", messageId)
                put("emoji", emoji)
            }
        )
    }

    fun sendTyping(typing: Boolean) {
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_TYPING")
                put("typing", typing)
            }
        )
    }

    fun sendChatActive(active: Boolean) {
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_CHAT_ACTIVE")
                put("active", active)
            }
        )
    }

    fun sendMarkRead() {
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_MARK_READ")
            }
        )
    }

    fun sendDownloadMedia(messageId: String) {
        sendCommandJson(
            JSONObject().apply {
                put("type", "CMD_DOWNLOAD_MEDIA")
                put("messageId", messageId)
            }
        )
    }

    fun sendMediaMessage(
        context: Context,
        mediaUri: Uri,
        mediaType: Int,
        caption: String,
        replyToId: String?
    ) {
        val out = sessionOut ?: return
        val key = sessionKey ?: return
        val appContext = context.applicationContext

        scope.launch {
            try {
                val bytes = appContext.contentResolver.openInputStream(mediaUri)?.use { stream ->
                    val data = stream.readBytes()
                    if (data.size > MAX_SEND_MEDIA_BYTES) null else data
                } ?: return@launch

                val ext = if (mediaType == 2) "mp4" else "jpg"
                CompanionProtocol.writeBinaryFrame(
                    out,
                    JSONObject().apply {
                        put("type", "CMD_SEND_MEDIA")
                        put("mediaType", mediaType)
                        put("caption", caption.trim())
                        put("ext", ext)
                        if (!replyToId.isNullOrEmpty()) put("replyToId", replyToId)
                    },
                    bytes,
                    key
                )
            } catch (_: Exception) {
            }
        }
    }

    private fun closePairingSocket() {
        runCatching { pairingSocket?.close() }
        pairingSocket = null
        pairingInput = null
        pairingOut = null
    }

    private fun registerNetworkLossMonitor(context: Context) {
        if (networkCallback != null) return
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()

            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onLost(network: Network) {
                    runCatching { sessionSocket?.close() }
                    appContextRef?.let { ctx ->
                        wipeGuestRamAndVolatile(ctx)
                    }
                    if (_connectionStateFlow.value == CompanionClientState.CONNECTED) {
                        _connectionStateFlow.value = CompanionClientState.WAITING_HOST
                    }
                }
            }
            cm.registerNetworkCallback(request, cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkLossMonitor(context: Context) {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            cm?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
    }

    private fun discoverHostIps(context: Context): List<String> {
        val ordered = LinkedHashSet<String>()
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null) {
                val networks = buildList {
                    cm.activeNetwork?.let { add(it) }
                    @Suppress("DEPRECATION")
                    cm.allNetworks.forEach { if (!contains(it)) add(it) }
                }

                for (net in networks) {
                    val caps = cm.getNetworkCapabilities(net) ?: continue
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                    val props = cm.getLinkProperties(net) ?: continue

                    // 1. Default IPv4 gateway (Host device on Android Hotspot)
                    for (route in props.routes) {
                        val gw = route.gateway
                        if (gw is Inet4Address && !gw.isLoopbackAddress && !gw.isAnyLocalAddress) {
                            gw.hostAddress?.let { ordered.add(it) }
                        }
                    }

                    // 2. Derived .1 address on the Wi-Fi IPv4 subnet
                    for (la in props.linkAddresses) {
                        val addr = la.address
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            val parts = addr.hostAddress?.split(".")
                            if (parts != null && parts.size == 4) {
                                ordered.add("${parts[0]}.${parts[1]}.${parts[2]}.1")
                            }
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        // 3. Fast UDP broadcast discovery fallback (for shared Wi-Fi routers)
        discoverViaUdp()?.let { ordered.add(it) }

        return ordered.toList()
    }

    private fun discoverViaUdp(): String? {
        val bootKey = CompanionCrypto.deriveBootstrapKey()
        var ds: DatagramSocket? = null
        return try {
            ds = DatagramSocket().apply {
                broadcast = true
                soTimeout = 450
            }
            val probeJson = JSONObject().apply { put("type", "DISCOVER") }
            val enc = CompanionCrypto.encrypt(probeJson.toString().toByteArray(Charsets.UTF_8), bootKey)
            val sendPacket = DatagramPacket(
                enc,
                enc.size,
                InetAddress.getByName("255.255.255.255"),
                CompanionProtocol.UDP_DISCOVERY_PORT
            )
            ds.send(sendPacket)

            val recvBuf = ByteArray(512)
            val recvPacket = DatagramPacket(recvBuf, recvBuf.size)
            ds.receive(recvPacket)

            val plain = CompanionCrypto.decrypt(recvPacket.data.copyOf(recvPacket.length), bootKey)
            val reply = JSONObject(String(plain, Charsets.UTF_8))
            if (reply.optString("type") == "DISCOVER_ACK") {
                recvPacket.address?.hostAddress
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { ds?.close() }
        }
    }
}
