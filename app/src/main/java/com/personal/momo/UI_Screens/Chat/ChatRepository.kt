package com.personal.momo.UI_Screens.Chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.personal.momo.UI_Screens.Chat.Companion.CompanionClient
import com.personal.momo.UI_Screens.Chat.Companion.CompanionSessionStore
import com.personal.momo.UI_Screens.Chat.Preference.PrefSearchManager
import com.personal.momo.UI_Screens.Chat.Preference.SearchEvaluationResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Central storage and directory manager for Momo Chat.
 * Paths:
 * Android/media/com.personal.momo/Momo/
 *   ├── Chat/
 *   │   ├── momo_chat_history.json          (Hot active file: 300..500 visible messages)
 *   │   └── chat_1_(01-10-26_11-11-26).json (Warm/Cold archive files: up to 3,000 messages each)
 *   └── Media/
 *       ├── Photos/
 *       │   └── Sent/
 *       ├── Videos/
 *       │   └── Sent/
 *       ├── Stickers/
 *       │   └── .nomedia
 *       ├── Wallpapers/
 *       │   └── .nomedia
 *       └── Updates/
 */
object MomoStorage {
    private val CanonicalStickerNameRegex = Regex("^STK_[0-9a-f]{64}\\.webp$")
    internal val ArchiveChunkFileRegex = Regex("""^chat_(\d+)_\((\d{2}-\d{2}-\d{2})_(\d{2}-\d{2}-\d{2})\)\.json$""")

    fun getMomoDir(context: Context): File {
        val mediaDirs = context.externalMediaDirs
        val base = mediaDirs.firstOrNull() ?: context.filesDir
        val momoDir = File(base, "Momo")
        if (!momoDir.exists()) momoDir.mkdirs()
        return momoDir
    }

    fun ensureNoMediaFile(dir: File) {
        try {
            if (!dir.exists()) dir.mkdirs()
            val noMediaFile = File(dir, ".nomedia")
            if (!noMediaFile.exists()) {
                noMediaFile.createNewFile()
            }
        } catch (_: Exception) {}
    }

    fun getChatDir(context: Context): File = File(getMomoDir(context), "Chat").apply {
        if (!exists()) mkdirs()
    }

    fun getChatArchiveFiles(context: Context): List<File> {
        val chatDir = getChatDir(context)
        val files = chatDir.listFiles() ?: return emptyList()
        return files.mapNotNull { file ->
            if (!file.isFile) return@mapNotNull null
            val match = ArchiveChunkFileRegex.matchEntire(file.name) ?: return@mapNotNull null
            val index = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            index to file
        }.sortedBy { it.first }.map { it.second }
    }

    fun getPhotosDir(context: Context): File = File(getMomoDir(context), "Media/Photos").apply {
        if (!exists()) mkdirs()
    }

    fun getPhotosSentDir(context: Context): File = File(getPhotosDir(context), "Sent").apply {
        if (!exists()) mkdirs()
    }

    fun getVideosDir(context: Context): File = File(getMomoDir(context), "Media/Videos").apply {
        if (!exists()) mkdirs()
    }

    fun getVideosSentDir(context: Context): File = File(getVideosDir(context), "Sent").apply {
        if (!exists()) mkdirs()
    }

    fun getStickersDir(context: Context): File = File(getMomoDir(context), "Media/Stickers").apply {
        if (!exists()) mkdirs()
        ensureNoMediaFile(this)
    }

    fun getUpdatesDir(context: Context): File = File(getMomoDir(context), "Media/Updates").apply {
        if (!exists()) mkdirs()
    }

    fun computeSha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val hashBytes = digest.digest(bytes)
        return hashBytes.joinToString("") { "%02x".format(it) }
    }

    fun normalizeStickerBytes(rawBytes: ByteArray): ByteArray {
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

    /**
     * WhatsApp-style SHA-256 deduplication:
     * Identical sticker bytes always resolve to the same STK_<hash>.webp file
     * without saving duplicates on disk.
     */
    fun saveOrGetDeduplicatedSticker(context: Context, stickerBytes: ByteArray): Pair<File, String> {
        val hash = computeSha256(stickerBytes)
        val stickerFileId = "STK_$hash"
        val stickersDir = getStickersDir(context)
        val targetFile = File(stickersDir, "$stickerFileId.webp")
        if (!targetFile.exists() || targetFile.length() <= 0L) {
            targetFile.writeBytes(stickerBytes)
        }
        return targetFile to stickerFileId
    }

    /**
     * Automatically converts any externally pasted sticker files inside Media/Stickers/
     * to canonical STK_<sha256>.webp names and removes duplicates/originals so
     * sending them later never creates a second copy.
     */
    fun normalizeExternalStickers(context: Context) {
        try {
            val stickersDir = getStickersDir(context)
            val files = stickersDir.listFiles() ?: return
            for (file in files) {
                if (!file.isFile || file.name.startsWith(".") || file.name.endsWith(".tmp")) continue
                if (file.length() <= 0L) continue
                if (CanonicalStickerNameRegex.matches(file.name)) continue

                try {
                    val rawBytes = file.readBytes()
                    if (rawBytes.isEmpty()) continue
                    val normalizedBytes = normalizeStickerBytes(rawBytes)
                    val (dedupFile, _) = saveOrGetDeduplicatedSticker(context, normalizedBytes)
                    if (file.absolutePath != dedupFile.absolutePath && dedupFile.exists() && dedupFile.length() > 0L) {
                        file.delete()
                    }
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }

    fun findStickerFileById(context: Context, fileId: String?): File? {
        if (fileId.isNullOrBlank()) return null
        val stickersDir = getStickersDir(context)
        val fileName = if (fileId.endsWith(".webp", ignoreCase = true)) fileId else "$fileId.webp"
        val candidate = File(stickersDir, fileName)
        return if (candidate.exists() && candidate.length() > 0L) candidate else null
    }

    fun getSavedStickers(context: Context): List<File> {
        normalizeExternalStickers(context)
        val stickersDir = getStickersDir(context)
        return stickersDir.listFiles()
            ?.filter { it.isFile && !it.name.startsWith(".") && !it.name.endsWith(".tmp") && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }

    fun saveStatusMediaToUpdates(
        context: Context,
        sourceFile: File,
        statusId: String,
        isVideo: Boolean
    ): Boolean {
        return try {
            if (!sourceFile.exists() || sourceFile.length() <= 0L) return false
            val updatesDir = getUpdatesDir(context)
            val ext = if (isVideo) "mp4" else "jpg"
            val prefix = if (isVideo) "VID" else "IMG"
            val safeId = statusId.ifBlank { System.currentTimeMillis().toString() }
            val targetFile = File(updatesDir, "${prefix}_${safeId}.$ext")

            if (targetFile.exists() && targetFile.length() > 0L) return true
            sourceFile.copyTo(targetFile, overwrite = true)
            targetFile.exists() && targetFile.length() > 0L
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun resolveLocalMediaFile(context: Context, localPath: String?): File? {
        if (localPath.isNullOrBlank()) return null

        val directFile = File(localPath)
        if (directFile.isAbsolute && directFile.exists() && directFile.length() > 0L) return directFile

        if (CompanionSessionStore.isGuestMode) return null

        val fileInMomo = File(getMomoDir(context), localPath)
        if (fileInMomo.exists() && fileInMomo.length() > 0L) return fileInMomo

        if (!localPath.contains("/") && !localPath.contains("\\")) {
            val candidateSticker = File(getStickersDir(context), localPath)
            if (candidateSticker.exists() && candidateSticker.length() > 0L) return candidateSticker

            val candidateSentPhoto = File(getPhotosSentDir(context), localPath)
            if (candidateSentPhoto.exists() && candidateSentPhoto.length() > 0L) return candidateSentPhoto

            val candidateRecvPhoto = File(getPhotosDir(context), localPath)
            if (candidateRecvPhoto.exists() && candidateRecvPhoto.length() > 0L) return candidateRecvPhoto

            val candidateSentVideo = File(getVideosSentDir(context), localPath)
            if (candidateSentVideo.exists() && candidateSentVideo.length() > 0L) return candidateSentVideo

            val candidateRecvVideo = File(getVideosDir(context), localPath)
            if (candidateRecvVideo.exists() && candidateRecvVideo.length() > 0L) return candidateRecvVideo

            val candidateUpdates = File(getUpdatesDir(context), localPath)
            if (candidateUpdates.exists() && candidateUpdates.length() > 0L) return candidateUpdates
        }

        if (directFile.exists() && directFile.length() > 0L) return directFile

        return null
    }
}

/**
 * Optimized Message Model:
 * mediaType: 0 = Text, 1 = Photo, 2 = Video, 3 = Sticker
 */
data class ChatMessage(
    val id: String,
    val senderId: Int,
    val text: String,
    val timestamp: Long,
    val status: Int,
    val replyToId: String? = null,
    val replyToText: String? = null,
    val replyToSenderId: Int? = null,
    val mediaType: Int = 0,
    val fileId: String? = null,
    val cryptoKey: String? = null,
    val cryptoIv: String? = null,
    val localPath: String? = null,
    val fileSize: Long = 0L,
    val blurPreview: String? = null,
    val reactions: Map<Int, String> = emptyMap()
)

data class ChatMessageStats(
    val totalCount: Int = 0,
    val kanuCount: Int = 0,
    val momoCount: Int = 0
)

private data class ArchiveChunkMeta(
    val index: Int,
    val file: File,
    val totalCount: Int,
    val kanuCount: Int,
    val momoCount: Int,
    val startTimestamp: Long,
    val endTimestamp: Long
)

object ChatRepository {
    private const val FILE_NAME = "momo_chat_history.json"
    internal const val DEFAULT_RAM_WINDOW_SIZE = 100
    internal const val PAGE_CHUNK_SIZE = 100
    private const val HOT_MAX_VISIBLE = 500
    private const val HOT_KEEP_VISIBLE = 300
    private const val ARCHIVE_MAX_MESSAGES = 3000

    private val mutex = Mutex()
    private val archiveDateFormatter = DateTimeFormatter.ofPattern("dd-MM-yy", Locale.ENGLISH)

    // Hot active file messages (max ~500 visible + any future scheduled messages)
    private val hotMessages = ArrayList<ChatMessage>()

    // Lightweight metadata for Cold/Warm archive files on disk (does not hold message objects)
    private val archiveMetas = ArrayList<ArchiveChunkMeta>()

    // Single-slot parsed archive cache so scrolling upward through one 3,000-msg file does not re-parse it repeatedly
    private var cachedArchiveFilePath: String? = null
    private var cachedArchiveMessages: List<ChatMessage> = emptyList()

    // Active RAM window exposed to ChatScreen (starts at latest 100 visible messages)
    private val ramWindowMessages = ArrayList<ChatMessage>()
    private var targetRamWindowSize = DEFAULT_RAM_WINDOW_SIZE

    private val _messagesFlow = MutableStateFlow(emptyList<ChatMessage>())
    val messagesFlow: StateFlow<List<ChatMessage>> = _messagesFlow.asStateFlow()

    private val _scheduledMessagesFlow = MutableStateFlow(emptyList<ChatMessage>())
    val scheduledMessagesFlow: StateFlow<List<ChatMessage>> = _scheduledMessagesFlow.asStateFlow()

    private val _messageStatsFlow = MutableStateFlow(ChatMessageStats())
    val messageStatsFlow: StateFlow<ChatMessageStats> = _messageStatsFlow.asStateFlow()

    private val _hasMoreOlderMessagesFlow = MutableStateFlow(false)
    val hasMoreOlderMessagesFlow: StateFlow<Boolean> = _hasMoreOlderMessagesFlow.asStateFlow()

    @Volatile
    private var isInitialized = false

    @Volatile
    private var hasUnreadableExistingFile = false

    private fun formatArchiveDateToken(timestamp: Long): String {
        val safeTs = if (timestamp > 0L) timestamp else System.currentTimeMillis()
        return Instant.ofEpochMilli(safeTs)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
            .format(archiveDateFormatter)
    }

    private fun buildArchiveFile(context: Context, index: Int, messages: List<ChatMessage>): File {
        val startTs = messages.firstOrNull()?.timestamp ?: System.currentTimeMillis()
        val endTs = messages.lastOrNull()?.timestamp ?: startTs
        val startStr = formatArchiveDateToken(startTs)
        val endStr = formatArchiveDateToken(endTs)
        return File(MomoStorage.getChatDir(context), "chat_${index}_(${startStr}_${endStr}).json")
    }

    private fun readArchiveChunkLocked(file: File): List<ChatMessage> {
        if (cachedArchiveFilePath == file.absolutePath && cachedArchiveMessages.isNotEmpty()) {
            return cachedArchiveMessages
        }
        val parsed = if (file.exists() && file.length() > 0L) {
            runCatching { parseMessagesFromJson(file.readText()) }.getOrDefault(ArrayList())
        } else {
            emptyList()
        }
        cachedArchiveFilePath = file.absolutePath
        cachedArchiveMessages = parsed
        return parsed
    }

    private fun invalidateArchiveCacheFor(file: File?) {
        if (file == null || cachedArchiveFilePath == file.absolutePath) {
            cachedArchiveFilePath = null
            cachedArchiveMessages = emptyList()
        }
    }

    private fun rebuildStatsLocked(now: Long = System.currentTimeMillis()) {
        var total = 0
        var kanu = 0
        var momo = 0

        for (meta in archiveMetas) {
            total += meta.totalCount
            kanu += meta.kanuCount
            momo += meta.momoCount
        }

        for (msg in hotMessages) {
            if (msg.timestamp <= now) {
                total++
                if (msg.senderId == 2) momo++ else kanu++
            }
        }

        _messageStatsFlow.value = ChatMessageStats(
            totalCount = total,
            kanuCount = kanu,
            momoCount = momo
        )
    }

    private fun rebuildRamWindowLocked(context: Context, desiredCount: Int = targetRamWindowSize) {
        val now = System.currentTimeMillis()
        val totalArchiveCount = archiveMetas.sumOf { it.totalCount }
        val hotVisible = hotMessages.filter { it.timestamp <= now }
        val totalVisibleAvailable = totalArchiveCount + hotVisible.size

        if (totalVisibleAvailable == 0) {
            ramWindowMessages.clear()
            _messagesFlow.value = emptyList()
            _hasMoreOlderMessagesFlow.value = false
            return
        }

        val minWindow = minOf(DEFAULT_RAM_WINDOW_SIZE, totalVisibleAvailable)
        val clampedDesired = desiredCount.coerceIn(minWindow, totalVisibleAvailable)
        val result = ArrayList<ChatMessage>(clampedDesired)

        if (hotVisible.size >= clampedDesired) {
            result.addAll(hotVisible.subList(hotVisible.size - clampedDesired, hotVisible.size))
        } else {
            var remainingNeeded = clampedDesired - hotVisible.size
            val olderChunks = ArrayList<List<ChatMessage>>()

            for (i in archiveMetas.indices.reversed()) {
                if (remainingNeeded <= 0) break
                val meta = archiveMetas[i]
                val chunkMsgs = readArchiveChunkLocked(meta.file)
                if (chunkMsgs.isEmpty()) continue

                if (chunkMsgs.size <= remainingNeeded) {
                    olderChunks.add(chunkMsgs)
                    remainingNeeded -= chunkMsgs.size
                } else {
                    olderChunks.add(chunkMsgs.subList(chunkMsgs.size - remainingNeeded, chunkMsgs.size))
                    remainingNeeded = 0
                }
            }

            for (i in olderChunks.indices.reversed()) {
                result.addAll(olderChunks[i])
            }
            result.addAll(hotVisible)
        }

        ramWindowMessages.clear()
        ramWindowMessages.addAll(result)
        _messagesFlow.value = ArrayList(ramWindowMessages)
        _hasMoreOlderMessagesFlow.value = ramWindowMessages.size < totalVisibleAvailable
    }

    private fun publishStateLocked(context: Context) {
        val now = System.currentTimeMillis()
        rebuildStatsLocked(now)
        rebuildRamWindowLocked(context, maxOf(targetRamWindowSize, ramWindowMessages.size))

        val myCode = ChatEngine.getMySenderCode(context)
        _scheduledMessagesFlow.value = hotMessages
            .filter { msg -> msg.senderId == myCode && msg.timestamp > now }
            .sortedBy { it.timestamp }

        val nextScheduledTime = hotMessages
            .firstOrNull { it.timestamp > now }
            ?.timestamp

        if (nextScheduledTime != null) {
            ChatScheduleManager.scheduleReveal(context, nextScheduledTime)
        }
    }

    /**
     * Enforces the 3-layer Hot -> Warm -> Cold rollover policy:
     * - When visible messages in Hot exceed or reach 500, moves oldest overflow messages
     *   (in 200-message rollover increments or full migration chunks) into Archive files
     *   capped at 3,000 messages each, leaving latest 300 visible messages in Hot.
     */
    private fun enforceHotArchiveRolloverLocked(context: Context): Boolean {
        if (hasUnreadableExistingFile) return false
        val now = System.currentTimeMillis()
        val visibleHot = hotMessages.filter { it.timestamp <= now }
        if (visibleHot.size < HOT_MAX_VISIBLE) return false

        val futureHot = hotMessages.filter { it.timestamp > now }
        val overflowCount = visibleHot.size - HOT_KEEP_VISIBLE
        if (overflowCount <= 0) return false

        val overflowBatch = ArrayList(visibleHot.subList(0, overflowCount))
        val remainingHot = ArrayList<ChatMessage>(HOT_KEEP_VISIBLE + futureHot.size).apply {
            addAll(visibleHot.subList(overflowCount, visibleHot.size))
            addAll(futureHot)
            sortBy { it.timestamp }
        }

        var cursor = 0
        while (cursor < overflowBatch.size) {
            val lastMeta = archiveMetas.lastOrNull()
            if (lastMeta != null && lastMeta.totalCount < ARCHIVE_MAX_MESSAGES) {
                val spaceLeft = ARCHIVE_MAX_MESSAGES - lastMeta.totalCount
                val takeCount = minOf(spaceLeft, overflowBatch.size - cursor)
                val slice = overflowBatch.subList(cursor, cursor + takeCount)
                cursor += takeCount

                val existingMsgs = readArchiveChunkLocked(lastMeta.file)
                val merged = ArrayList<ChatMessage>(existingMsgs.size + slice.size).apply {
                    addAll(existingMsgs)
                    addAll(slice)
                    sortBy { it.timestamp }
                }

                val newFile = buildArchiveFile(context, lastMeta.index, merged)
                if (!writeMessagesAtomic(newFile, merged)) {
                    return false
                }
                if (lastMeta.file.absolutePath != newFile.absolutePath && lastMeta.file.exists()) {
                    runCatching { lastMeta.file.delete() }
                }
                invalidateArchiveCacheFor(lastMeta.file)
                invalidateArchiveCacheFor(newFile)
                archiveMetas[archiveMetas.lastIndex] = createChunkMeta(lastMeta.index, newFile, merged)
            } else {
                val nextIndex = (archiveMetas.maxOfOrNull { it.index } ?: 0) + 1
                val takeCount = minOf(ARCHIVE_MAX_MESSAGES, overflowBatch.size - cursor)
                val slice = ArrayList(overflowBatch.subList(cursor, cursor + takeCount))
                cursor += takeCount

                val newFile = buildArchiveFile(context, nextIndex, slice)
                if (!writeMessagesAtomic(newFile, slice)) {
                    return false
                }
                invalidateArchiveCacheFor(newFile)
                archiveMetas.add(createChunkMeta(nextIndex, newFile, slice))
            }
        }

        val hotFile = File(MomoStorage.getChatDir(context), FILE_NAME)
        if (!writeMessagesAtomic(hotFile, remainingHot)) {
            return false
        }

        hotMessages.clear()
        hotMessages.addAll(remainingHot)
        return true
    }

    private fun createChunkMeta(index: Int, file: File, messages: List<ChatMessage>): ArchiveChunkMeta {
        var kanu = 0
        var momo = 0
        for (m in messages) {
            if (m.senderId == 2) momo++ else kanu++
        }
        return ArchiveChunkMeta(
            index = index,
            file = file,
            totalCount = messages.size,
            kanuCount = kanu,
            momoCount = momo,
            startTimestamp = messages.firstOrNull()?.timestamp ?: 0L,
            endTimestamp = messages.lastOrNull()?.timestamp ?: 0L
        )
    }

    // [COMPANION] RAM-only state helpers for Guest mode (never touches disk)
    fun setGuestMessagesInMemory(messages: List<ChatMessage>) {
        val now = System.currentTimeMillis()
        val visible = messages.filter { it.timestamp <= now }
        var kanu = 0
        var momo = 0
        for (m in visible) {
            if (m.senderId == 2) momo++ else kanu++
        }
        _messageStatsFlow.value = ChatMessageStats(
            totalCount = visible.size,
            kanuCount = kanu,
            momoCount = momo
        )
        ramWindowMessages.clear()
        ramWindowMessages.addAll(visible)
        _messagesFlow.value = visible
        _hasMoreOlderMessagesFlow.value = false
    }

    fun updateGuestMessageLocalPathInMemory(messageId: String, localPath: String) {
        val current = _messagesFlow.value
        val idx = current.indexOfFirst { it.id == messageId }
        if (idx >= 0) {
            val updated = current.toMutableList()
            updated[idx] = updated[idx].copy(localPath = localPath)
            ramWindowMessages.clear()
            ramWindowMessages.addAll(updated)
            _messagesFlow.value = updated
        }
    }

    fun clearGuestMessagesInMemory() {
        ramWindowMessages.clear()
        _messagesFlow.value = emptyList()
        _scheduledMessagesFlow.value = emptyList()
        _messageStatsFlow.value = ChatMessageStats()
        _hasMoreOlderMessagesFlow.value = false
    }

    suspend fun init(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        if (isInitialized) return
        loadMessages(context.applicationContext)
    }

    /**
     * Loads the next older page of [pageSize] messages from disk into the RAM window
     * when the user scrolls upward toward the top of loaded messages.
     */
    suspend fun loadOlderPage(context: Context, pageSize: Int = PAGE_CHUNK_SIZE): Int = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext 0
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)
            val beforeCount = ramWindowMessages.size
            targetRamWindowSize = maxOf(targetRamWindowSize, beforeCount) + pageSize
            rebuildRamWindowLocked(appContext, targetRamWindowSize)
            (ramWindowMessages.size - beforeCount).coerceAtLeast(0)
        }
    }

    /**
     * Trims the RAM window back to the latest [keepCount] messages when ChatScreen exits,
     * freeing memory while keeping all messages safe on disk.
     */
    suspend fun trimRamWindowToLatest(
        context: Context,
        keepCount: Int = DEFAULT_RAM_WINDOW_SIZE
    ) = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext
        if (ChatEngine.isChatScreenActive()) return@withContext
        mutex.withLock {
            if (ChatEngine.isChatScreenActive()) return@withLock
            val appContext = context.applicationContext
            if (!isInitialized) return@withLock
            targetRamWindowSize = keepCount
            cachedArchiveFilePath = null
            cachedArchiveMessages = emptyList()
            rebuildRamWindowLocked(appContext, keepCount)
        }
    }

    /**
     * Ensures [targetMessageId] is loaded inside the active RAM window (expanding the window
     * down to that message + a 30-message context buffer if it lives in an older archive chunk).
     */
    suspend fun ensureMessageLoadedInWindow(
        context: Context,
        targetMessageId: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) {
            return@withContext _messagesFlow.value.any { it.id == targetMessageId }
        }
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            if (ramWindowMessages.any { it.id == targetMessageId }) {
                return@withLock true
            }

            val now = System.currentTimeMillis()
            val hotVisible = hotMessages.filter { it.timestamp <= now }
            val hotIdx = hotVisible.indexOfFirst { it.id == targetMessageId }
            if (hotIdx >= 0) {
                val neededFromTail = (hotVisible.size - hotIdx) + 30
                targetRamWindowSize = maxOf(targetRamWindowSize, neededFromTail)
                rebuildRamWindowLocked(appContext, targetRamWindowSize)
                return@withLock ramWindowMessages.any { it.id == targetMessageId }
            }

            var messagesAfterArchive = hotVisible.size
            for (i in archiveMetas.indices.reversed()) {
                val meta = archiveMetas[i]
                val chunkMsgs = readArchiveChunkLocked(meta.file)
                val idxInChunk = chunkMsgs.indexOfFirst { it.id == targetMessageId }
                if (idxInChunk >= 0) {
                    val neededFromTail = messagesAfterArchive + (chunkMsgs.size - idxInChunk) + 30
                    targetRamWindowSize = maxOf(targetRamWindowSize, neededFromTail)
                    rebuildRamWindowLocked(appContext, targetRamWindowSize)
                    return@withLock ramWindowMessages.any { it.id == targetMessageId }
                }
                messagesAfterArchive += chunkMsgs.size
            }

            false
        }
    }

    /**
     * Searches across the entire chat history (Hot + all Archive chunks) for both text
     * and natural date queries without loading all chunks permanently into UI state.
     */
    suspend fun searchAllHistory(
        context: Context,
        query: String
    ): SearchEvaluationResult = withContext(Dispatchers.IO) {
        if (query.isEmpty()) {
            return@withContext SearchEvaluationResult(
                matchingMessageIds = emptyList(),
                initialMatchIndex = 0,
                fallbackScrollMessageId = null,
                isDateSearch = false
            )
        }

        if (CompanionSessionStore.isGuestMode) {
            return@withContext PrefSearchManager.evaluateSearch(
                reversedMessages = _messagesFlow.value.asReversed(),
                query = query
            )
        }

        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)
            val now = System.currentTimeMillis()
            val hotVisible = hotMessages.filter { it.timestamp <= now }

            val totalCount = archiveMetas.sumOf { it.totalCount } + hotVisible.size
            val reversedAll = ArrayList<ChatMessage>(totalCount)

            for (i in hotVisible.indices.reversed()) {
                reversedAll.add(hotVisible[i])
            }
            for (i in archiveMetas.indices.reversed()) {
                val chunk = readArchiveChunkLocked(archiveMetas[i].file)
                for (j in chunk.indices.reversed()) {
                    reversedAll.add(chunk[j])
                }
            }

            PrefSearchManager.evaluateSearch(
                reversedMessages = reversedAll,
                query = query
            )
        }
    }

    suspend fun refreshVisibleMessages(context: Context): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext emptyList()
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)
            val previousIds = ramWindowMessages.mapTo(HashSet()) { it.id }
            enforceHotArchiveRolloverLocked(appContext)
            publishStateLocked(appContext)
            ramWindowMessages.filter { it.id !in previousIds }
        }
    }

    suspend fun getNextScheduledTimestamp(context: Context): Long? = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext null
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)
            val now = System.currentTimeMillis()
            hotMessages.firstOrNull { it.timestamp > now }?.timestamp
        }
    }

    private fun parseMessagesFromJson(content: String): ArrayList<ChatMessage> {
        val trimmed = content.trim()
        if (trimmed.isEmpty() || trimmed == "[]") {
            return ArrayList()
        }

        val jsonArray = JSONArray(trimmed)
        val list = ArrayList<ChatMessage>(jsonArray.length())

        for (i in 0 until jsonArray.length()) {
            val tuple = jsonArray.optJSONArray(i) ?: continue
            val rawLength = tuple.length()
            if (rawLength >= 5) {
                val lastIndex = rawLength - 1
                val hasReactionObj = lastIndex >= 5 && tuple.optJSONObject(lastIndex) != null
                var reactions = emptyMap<Int, String>()

                if (hasReactionObj) {
                    val rObj = tuple.getJSONObject(lastIndex)
                    val rMap = mutableMapOf<Int, String>()
                    val keys = rObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = rObj.optString(k, "")
                        val kInt = k.toIntOrNull()
                        if (kInt != null && v.isNotEmpty()) {
                            rMap[kInt] = v
                        }
                    }
                    reactions = rMap
                }

                val effectiveLength = if (hasReactionObj) rawLength - 1 else rawLength
                val isOldSchema = effectiveLength == 15 || effectiveLength == 8

                val replyToId = if (effectiveLength > 5 && !tuple.isNull(5)) {
                    tuple.optString(5).takeIf { it.isNotEmpty() }
                } else null

                val replyToText = if (isOldSchema && effectiveLength > 6 && !tuple.isNull(6)) {
                    tuple.optString(6).takeIf { it.isNotEmpty() }
                } else null

                val replyToSenderId = if (isOldSchema && effectiveLength > 7 && !tuple.isNull(7)) {
                    tuple.optInt(7).takeIf { it > 0 }
                } else null

                val mediaOffset = if (isOldSchema) 8 else 6

                val mediaType = if (effectiveLength > mediaOffset && !tuple.isNull(mediaOffset)) {
                    tuple.optInt(mediaOffset, 0)
                } else 0

                val fileId = if (effectiveLength > mediaOffset + 1 && !tuple.isNull(mediaOffset + 1)) {
                    tuple.optString(mediaOffset + 1).takeIf { it.isNotEmpty() }
                } else null

                val cryptoKey = if (effectiveLength > mediaOffset + 2 && !tuple.isNull(mediaOffset + 2)) {
                    tuple.optString(mediaOffset + 2).takeIf { it.isNotEmpty() }
                } else null

                val cryptoIv = if (effectiveLength > mediaOffset + 3 && !tuple.isNull(mediaOffset + 3)) {
                    tuple.optString(mediaOffset + 3).takeIf { it.isNotEmpty() }
                } else null

                val localPath = if (effectiveLength > mediaOffset + 4 && !tuple.isNull(mediaOffset + 4)) {
                    tuple.optString(mediaOffset + 4).takeIf { it.isNotEmpty() }
                } else null

                val fileSize = if (effectiveLength > mediaOffset + 5 && !tuple.isNull(mediaOffset + 5)) {
                    tuple.optLong(mediaOffset + 5, 0L)
                } else 0L

                val blurPreview = if (effectiveLength > mediaOffset + 6 && !tuple.isNull(mediaOffset + 6)) {
                    tuple.optString(mediaOffset + 6).takeIf { it.isNotEmpty() }
                } else null

                list.add(
                    ChatMessage(
                        id = tuple.optString(0, ""),
                        senderId = tuple.optInt(1, 1),
                        text = tuple.optString(2, ""),
                        timestamp = tuple.optLong(3, 0L),
                        status = tuple.optInt(4, 0),
                        replyToId = replyToId,
                        replyToText = replyToText,
                        replyToSenderId = replyToSenderId,
                        mediaType = mediaType,
                        fileId = fileId,
                        cryptoKey = cryptoKey,
                        cryptoIv = cryptoIv,
                        localPath = localPath,
                        fileSize = fileSize,
                        blurPreview = blurPreview,
                        reactions = reactions
                    )
                )
            }
        }

        list.sortBy { it.timestamp }
        return list
    }

    private fun scanArchiveMetasLocked(context: Context) {
        archiveMetas.clear()
        cachedArchiveFilePath = null
        cachedArchiveMessages = emptyList()

        val files = MomoStorage.getChatArchiveFiles(context)
        for (file in files) {
            val match = MomoStorage.ArchiveChunkFileRegex.matchEntire(file.name) ?: continue
            val index = match.groupValues[1].toIntOrNull() ?: continue
            val parsed = runCatching { parseMessagesFromJson(file.readText()) }.getOrNull() ?: continue
            if (parsed.isEmpty()) continue
            archiveMetas.add(createChunkMeta(index, file, parsed))
        }
    }

    private fun ensureLoadedLocked(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        if (isInitialized) return

        scanArchiveMetasLocked(context)

        val file = File(MomoStorage.getChatDir(context), FILE_NAME)
        if (!file.exists()) {
            hasUnreadableExistingFile = false
            hotMessages.clear()
            publishStateLocked(context)
            isInitialized = true
            return
        }

        try {
            val content = file.readText().trim()
            if (content.isEmpty() || content == "[]") {
                hasUnreadableExistingFile = false
                hotMessages.clear()
                publishStateLocked(context)
                isInitialized = true
                return
            }

            val list = parseMessagesFromJson(content)
            hasUnreadableExistingFile = false

            hotMessages.clear()
            hotMessages.addAll(list)

            // Automatically migrate/rollover large single file (e.g., 8,000+ messages) into 3,000-msg chunks
            enforceHotArchiveRolloverLocked(context)
            publishStateLocked(context)
            isInitialized = true
        } catch (e: Exception) {
            e.printStackTrace()
            if (file.exists() && file.length() > 0L) {
                hasUnreadableExistingFile = true
            }
            publishStateLocked(context)
            isInitialized = true
        }
    }

    suspend fun restoreFromDefaultFile(context: Context): Result<Int> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) {
            return@withContext Result.failure(Exception("Unavailable in Companion mode"))
        }
        mutex.withLock {
            try {
                val appContext = context.applicationContext
                val file = File(MomoStorage.getChatDir(appContext), FILE_NAME)
                if (!file.exists() || file.length() <= 0L) {
                    return@withContext Result.failure(Exception("Backup file not found in Chat folder"))
                }
                if (!file.canRead()) {
                    return@withContext Result.failure(SecurityException("Permission denied by Android storage"))
                }

                val content = file.readText()
                val importedList = parseMessagesFromJson(content)
                if (importedList.isEmpty()) {
                    return@withContext Result.failure(Exception("No messages found in backup file"))
                }

                val totalRestored = mergeAndRebuildAllStorageLocked(appContext, importedList)
                Result.success(totalRestored)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    suspend fun restoreFromUri(context: Context, uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) {
            return@withContext Result.failure(Exception("Unavailable in Companion mode"))
        }
        mutex.withLock {
            try {
                val appContext = context.applicationContext
                val content = appContext.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                    it.readText()
                } ?: return@withContext Result.failure(Exception("Unable to read selected file"))

                val importedList = parseMessagesFromJson(content)
                if (importedList.isEmpty()) {
                    return@withContext Result.failure(Exception("No messages found in selected file"))
                }

                val totalRestored = mergeAndRebuildAllStorageLocked(appContext, importedList)
                Result.success(totalRestored)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private fun mergeAndRebuildAllStorageLocked(
        appContext: Context,
        importedList: List<ChatMessage>
    ): Int {
        scanArchiveMetasLocked(appContext)
        val mergedById = LinkedHashMap<String, ChatMessage>()

        for (meta in archiveMetas) {
            for (msg in readArchiveChunkLocked(meta.file)) {
                mergedById[msg.id] = msg
            }
        }
        for (msg in hotMessages) {
            mergedById[msg.id] = msg
        }

        for (msg in importedList) {
            val existing = mergedById[msg.id]
            if (existing == null) {
                mergedById[msg.id] = msg
            } else {
                val resolvedStatus = maxOf(existing.status, msg.status)
                val mergedReactions = if (existing.reactions.isNotEmpty()) existing.reactions else msg.reactions
                mergedById[msg.id] = msg.copy(
                    status = resolvedStatus,
                    reactions = mergedReactions,
                    localPath = existing.localPath ?: msg.localPath
                )
            }
        }

        val allSorted = mergedById.values.sortedBy { it.timestamp }
        val now = System.currentTimeMillis()
        val visibleAll = allSorted.filter { it.timestamp <= now }
        val futureAll = allSorted.filter { it.timestamp > now }

        val oldArchiveFiles = archiveMetas.map { it.file }
        val newArchiveMetas = ArrayList<ArchiveChunkMeta>()
        val newHot = ArrayList<ChatMessage>()

        if (visibleAll.size >= HOT_MAX_VISIBLE) {
            val archiveTotal = visibleAll.size - HOT_KEEP_VISIBLE
            var cursor = 0
            var idx = 1
            while (cursor < archiveTotal) {
                val end = minOf(cursor + ARCHIVE_MAX_MESSAGES, archiveTotal)
                val slice = ArrayList(visibleAll.subList(cursor, end))
                val file = buildArchiveFile(appContext, idx, slice)
                if (writeMessagesAtomic(file, slice)) {
                    newArchiveMetas.add(createChunkMeta(idx, file, slice))
                }
                cursor = end
                idx++
            }
            newHot.addAll(visibleAll.subList(archiveTotal, visibleAll.size))
        } else {
            newHot.addAll(visibleAll)
        }
        newHot.addAll(futureAll)
        newHot.sortBy { it.timestamp }

        val newArchivePaths = newArchiveMetas.mapTo(HashSet()) { it.file.absolutePath }
        for (oldFile in oldArchiveFiles) {
            if (oldFile.absolutePath !in newArchivePaths && oldFile.exists()) {
                runCatching { oldFile.delete() }
            }
        }

        val hotFile = File(MomoStorage.getChatDir(appContext), FILE_NAME)
        if (hotFile.exists() && !hotFile.canWrite()) {
            runCatching { hotFile.delete() }
        }

        hasUnreadableExistingFile = false
        writeMessagesAtomic(hotFile, newHot)

        archiveMetas.clear()
        archiveMetas.addAll(newArchiveMetas)
        cachedArchiveFilePath = null
        cachedArchiveMessages = emptyList()

        hotMessages.clear()
        hotMessages.addAll(newHot)

        publishStateLocked(appContext)
        isInitialized = true
        return allSorted.size
    }

    suspend fun purgeExpiredStatusQuotes(context: Context, activeStatusIds: Set<String>) = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            var hotModified = false
            for (i in hotMessages.indices) {
                val msg = hotMessages[i]
                if (msg.replyToId != null && msg.replyToId.startsWith("STATUS_")) {
                    if (msg.replyToId !in activeStatusIds) {
                        hotMessages[i] = msg.copy(
                            replyToId = null,
                            replyToText = null,
                            replyToSenderId = null
                        )
                        hotModified = true
                    }
                }
            }

            if (hotModified) {
                writeHotMessagesLocked(appContext)
                publishStateLocked(appContext)
            }
        }
    }

    suspend fun loadMessages(context: Context): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext _messagesFlow.value
        mutex.withLock {
            isInitialized = false
            ensureLoadedLocked(context.applicationContext)
            _messagesFlow.value
        }
    }

    suspend fun saveMessage(context: Context, message: ChatMessage) = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val existingHotIndex = hotMessages.indexOfFirst { it.id == message.id }
            if (existingHotIndex >= 0) {
                val existing = hotMessages[existingHotIndex]
                val resolvedStatus = maxOf(existing.status, message.status)
                val mergedReactions = if (message.reactions.isNotEmpty()) message.reactions else existing.reactions
                hotMessages[existingHotIndex] = message.copy(
                    status = resolvedStatus,
                    reactions = mergedReactions
                )
                hotMessages.sortBy { it.timestamp }
                enforceHotArchiveRolloverLocked(appContext)
                writeHotMessagesLocked(appContext)
                publishStateLocked(appContext)
                return@withLock
            }

            // Check if this is an update (e.g. media download localPath) for an older archived message
            for (i in archiveMetas.indices.reversed()) {
                val meta = archiveMetas[i]
                val chunkMsgs = readArchiveChunkLocked(meta.file)
                val idxInChunk = chunkMsgs.indexOfFirst { it.id == message.id }
                if (idxInChunk >= 0) {
                    val existing = chunkMsgs[idxInChunk]
                    val resolvedStatus = maxOf(existing.status, message.status)
                    val mergedReactions = if (message.reactions.isNotEmpty()) message.reactions else existing.reactions
                    val updatedList = chunkMsgs.toMutableList()
                    updatedList[idxInChunk] = message.copy(
                        status = resolvedStatus,
                        reactions = mergedReactions
                    )
                    if (writeMessagesAtomic(meta.file, updatedList)) {
                        invalidateArchiveCacheFor(meta.file)
                        archiveMetas[i] = createChunkMeta(meta.index, meta.file, updatedList)
                        publishStateLocked(appContext)
                    }
                    return@withLock
                }
            }

            // Brand new message -> append to Hot active file
            hotMessages.add(message)
            hotMessages.sortBy { it.timestamp }
            val rolledOver = enforceHotArchiveRolloverLocked(appContext)
            if (!rolledOver) {
                writeHotMessagesLocked(appContext)
            }
            publishStateLocked(appContext)
        }
    }

    suspend fun updateMessageReaction(
        context: Context,
        messageId: String,
        senderId: Int,
        emoji: String
    ): Boolean = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext false
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val hotIndex = hotMessages.indexOfFirst { it.id == messageId }
            if (hotIndex >= 0) {
                val existing = hotMessages[hotIndex]
                val updatedReactions = existing.reactions.toMutableMap()
                if (emoji.isBlank() || updatedReactions[senderId] == emoji) {
                    updatedReactions.remove(senderId)
                } else {
                    updatedReactions[senderId] = emoji
                }

                if (updatedReactions != existing.reactions) {
                    hotMessages[hotIndex] = existing.copy(reactions = updatedReactions)
                    writeHotMessagesLocked(appContext)
                    publishStateLocked(appContext)
                }
                return@withLock true
            }

            for (i in archiveMetas.indices.reversed()) {
                val meta = archiveMetas[i]
                val chunkMsgs = readArchiveChunkLocked(meta.file)
                val idxInChunk = chunkMsgs.indexOfFirst { it.id == messageId }
                if (idxInChunk >= 0) {
                    val existing = chunkMsgs[idxInChunk]
                    val updatedReactions = existing.reactions.toMutableMap()
                    if (emoji.isBlank() || updatedReactions[senderId] == emoji) {
                        updatedReactions.remove(senderId)
                    } else {
                        updatedReactions[senderId] = emoji
                    }

                    if (updatedReactions != existing.reactions) {
                        val updatedList = chunkMsgs.toMutableList()
                        updatedList[idxInChunk] = existing.copy(reactions = updatedReactions)
                        if (writeMessagesAtomic(meta.file, updatedList)) {
                            invalidateArchiveCacheFor(meta.file)
                            publishStateLocked(appContext)
                        }
                    }
                    return@withLock true
                }
            }

            false
        }
    }

    suspend fun editMessageText(context: Context, messageId: String, newText: String): Boolean = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext false
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val hotIndex = hotMessages.indexOfFirst { it.id == messageId }
            if (hotIndex >= 0) {
                val existing = hotMessages[hotIndex]
                if (existing.text != newText) {
                    hotMessages[hotIndex] = existing.copy(text = newText)
                    writeHotMessagesLocked(appContext)
                    publishStateLocked(appContext)
                }
                return@withLock true
            }

            for (i in archiveMetas.indices.reversed()) {
                val meta = archiveMetas[i]
                val chunkMsgs = readArchiveChunkLocked(meta.file)
                val idxInChunk = chunkMsgs.indexOfFirst { it.id == messageId }
                if (idxInChunk >= 0) {
                    val existing = chunkMsgs[idxInChunk]
                    if (existing.text != newText) {
                        val updatedList = chunkMsgs.toMutableList()
                        updatedList[idxInChunk] = existing.copy(text = newText)
                        if (writeMessagesAtomic(meta.file, updatedList)) {
                            invalidateArchiveCacheFor(meta.file)
                            publishStateLocked(appContext)
                        }
                    }
                    return@withLock true
                }
            }

            false
        }
    }

    suspend fun updateMessageStatus(context: Context, messageId: String, newStatus: Int): Boolean = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext false
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val hotIndex = hotMessages.indexOfFirst { it.id == messageId }
            if (hotIndex >= 0) {
                val existing = hotMessages[hotIndex]
                if (newStatus > existing.status) {
                    hotMessages[hotIndex] = existing.copy(status = newStatus)
                    writeHotMessagesLocked(appContext)
                    publishStateLocked(appContext)
                }
                return@withLock true
            }

            for (i in archiveMetas.indices.reversed()) {
                val meta = archiveMetas[i]
                val chunkMsgs = readArchiveChunkLocked(meta.file)
                val idxInChunk = chunkMsgs.indexOfFirst { it.id == messageId }
                if (idxInChunk >= 0) {
                    val existing = chunkMsgs[idxInChunk]
                    if (newStatus > existing.status) {
                        val updatedList = chunkMsgs.toMutableList()
                        updatedList[idxInChunk] = existing.copy(status = newStatus)
                        if (writeMessagesAtomic(meta.file, updatedList)) {
                            invalidateArchiveCacheFor(meta.file)
                            publishStateLocked(appContext)
                        }
                    }
                    return@withLock true
                }
            }

            false
        }
    }

    suspend fun deleteMessages(context: Context, messageIds: Set<String>) = withContext(Dispatchers.IO) {
        // [COMPANION] Forward Delete-For-Me action from Guest to Host
        if (CompanionSessionStore.isGuestMode) {
            if (messageIds.isNotEmpty()) {
                CompanionClient.sendDeleteForMe(messageIds)
            }
            return@withContext
        }
        if (messageIds.isEmpty()) return@withContext

        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            var hotChanged = hotMessages.removeAll { it.id in messageIds }
            for (i in hotMessages.indices) {
                val msg = hotMessages[i]
                if (msg.replyToId != null && msg.replyToId in messageIds) {
                    hotMessages[i] = msg.copy(
                        replyToId = null,
                        replyToText = null,
                        replyToSenderId = null
                    )
                    hotChanged = true
                }
            }
            if (hotChanged) {
                writeHotMessagesLocked(appContext)
            }

            var anyArchiveChanged = false
            val updatedMetas = ArrayList<ArchiveChunkMeta>(archiveMetas.size)

            for (meta in archiveMetas) {
                val chunkMsgs = readArchiveChunkLocked(meta.file)
                val filtered = ArrayList<ChatMessage>(chunkMsgs.size)
                var chunkModified = false

                for (msg in chunkMsgs) {
                    if (msg.id in messageIds) {
                        chunkModified = true
                        continue
                    }
                    if (msg.replyToId != null && msg.replyToId in messageIds) {
                        filtered.add(
                            msg.copy(
                                replyToId = null,
                                replyToText = null,
                                replyToSenderId = null
                            )
                        )
                        chunkModified = true
                    } else {
                        filtered.add(msg)
                    }
                }

                if (!chunkModified) {
                    updatedMetas.add(meta)
                } else {
                    anyArchiveChanged = true
                    invalidateArchiveCacheFor(meta.file)
                    if (filtered.isEmpty()) {
                        if (meta.file.exists()) {
                            runCatching { meta.file.delete() }
                        }
                    } else {
                        val newFile = buildArchiveFile(appContext, meta.index, filtered)
                        if (writeMessagesAtomic(newFile, filtered)) {
                            if (meta.file.absolutePath != newFile.absolutePath && meta.file.exists()) {
                                runCatching { meta.file.delete() }
                            }
                            updatedMetas.add(createChunkMeta(meta.index, newFile, filtered))
                        } else {
                            updatedMetas.add(meta)
                        }
                    }
                }
            }

            if (anyArchiveChanged) {
                archiveMetas.clear()
                archiveMetas.addAll(updatedMetas)
            }

            if (hotChanged || anyArchiveChanged) {
                publishStateLocked(appContext)
            }
        }
    }

    suspend fun getPendingMessages(): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext emptyList()
        mutex.withLock {
            hotMessages.filter { it.status == 0 }
        }
    }

    suspend fun markIncomingMessagesAsRead(context: Context, mySenderId: Int): List<String> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext emptyList()
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val now = System.currentTimeMillis()
            val updatedMessageIds = mutableListOf<String>()
            var hasModifications = false

            for (i in hotMessages.indices) {
                val msg = hotMessages[i]
                if (msg.senderId != mySenderId && msg.status < 3 && msg.timestamp <= now) {
                    hotMessages[i] = msg.copy(status = 3)
                    updatedMessageIds.add(msg.id)
                    hasModifications = true
                }
            }

            if (hasModifications) {
                writeHotMessagesLocked(appContext)
                publishStateLocked(appContext)
            }
            updatedMessageIds
        }
    }

    private fun writeHotMessagesLocked(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        val file = File(MomoStorage.getChatDir(context), FILE_NAME)
        if (hasUnreadableExistingFile && file.exists() && file.length() > 0L) {
            return
        }
        writeMessagesAtomic(file, hotMessages)
    }

    private fun writeMessagesAtomic(targetFile: File, messages: List<ChatMessage>): Boolean {
        return try {
            val rootArray = JSONArray()
            for (msg in messages) {
                val tuple = JSONArray()
                tuple.put(msg.id)
                tuple.put(msg.senderId)
                tuple.put(msg.text)
                tuple.put(msg.timestamp)
                tuple.put(msg.status)

                val hasReply = !msg.replyToId.isNullOrEmpty()
                val hasMedia = msg.mediaType > 0 || !msg.fileId.isNullOrEmpty() || !msg.localPath.isNullOrEmpty()

                if (hasReply || hasMedia) {
                    tuple.put(msg.replyToId ?: JSONObject.NULL)

                    if (hasMedia) {
                        tuple.put(msg.mediaType)
                        tuple.put(msg.fileId ?: JSONObject.NULL)
                        tuple.put(msg.cryptoKey ?: JSONObject.NULL)
                        tuple.put(msg.cryptoIv ?: JSONObject.NULL)
                        tuple.put(msg.localPath ?: JSONObject.NULL)
                        tuple.put(msg.fileSize)
                        tuple.put(msg.blurPreview ?: JSONObject.NULL)
                    }
                }

                if (msg.reactions.isNotEmpty()) {
                    val rObj = JSONObject()
                    for ((sId, emoji) in msg.reactions) {
                        rObj.put(sId.toString(), emoji)
                    }
                    tuple.put(rObj)
                }

                rootArray.put(tuple)
            }

            val serialized = rootArray.toString()
            val parentDir = targetFile.parentFile
            if (parentDir != null && !parentDir.exists()) {
                parentDir.mkdirs()
            }

            val tempFile = File(parentDir, "${targetFile.name}.tmp")
            tempFile.writeText(serialized)
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                targetFile.writeText(serialized)
                runCatching { tempFile.delete() }
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }
}
