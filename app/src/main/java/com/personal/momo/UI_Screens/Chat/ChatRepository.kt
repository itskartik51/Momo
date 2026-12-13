package com.personal.momo.UI_Screens.Chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import com.personal.momo.UI_Screens.Chat.Companion.CompanionClient
import com.personal.momo.UI_Screens.Chat.Companion.CompanionSessionStore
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

/**
 * Central storage and directory manager for Momo Chat.
 * Paths:
 * Android/media/com.personal.momo/Momo/
 *   ├── Chat/
 *   │   └── momo_chat_history.json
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

object ChatRepository {
    private const val FILE_NAME = "momo_chat_history.json"
    private val mutex = Mutex()

    private val allMessages = ArrayList<ChatMessage>()
    private val _messagesFlow = MutableStateFlow(emptyList<ChatMessage>())
    val messagesFlow: StateFlow<List<ChatMessage>> = _messagesFlow.asStateFlow()

    private val _scheduledMessagesFlow = MutableStateFlow(emptyList<ChatMessage>())
    val scheduledMessagesFlow: StateFlow<List<ChatMessage>> = _scheduledMessagesFlow.asStateFlow()

    @Volatile
    private var isInitialized = false

    @Volatile
    private var hasUnreadableExistingFile = false

    private fun computeVisibleMessagesLocked(): List<ChatMessage> {
        val now = System.currentTimeMillis()
        return allMessages.filter { msg -> msg.timestamp <= now }
    }

    private fun computeScheduledOutgoingMessagesLocked(context: Context): List<ChatMessage> {
        val now = System.currentTimeMillis()
        val myCode = ChatEngine.getMySenderCode(context)
        return allMessages
            .filter { msg -> msg.senderId == myCode && msg.timestamp > now }
            .sortedBy { it.timestamp }
    }

    private fun publishVisibleMessagesLocked(context: Context) {
        _messagesFlow.value = computeVisibleMessagesLocked()
        _scheduledMessagesFlow.value = computeScheduledOutgoingMessagesLocked(context)
        val now = System.currentTimeMillis()
        val nextScheduledTime = allMessages
            .firstOrNull { it.timestamp > now }
            ?.timestamp

        if (nextScheduledTime != null) {
            ChatScheduleManager.scheduleReveal(context, nextScheduledTime)
        }
    }

    // [COMPANION] RAM-only state helpers for Guest mode (never touches disk)
    fun setGuestMessagesInMemory(messages: List<ChatMessage>) {
        val now = System.currentTimeMillis()
        _messagesFlow.value = messages.filter { it.timestamp <= now }
    }

    fun updateGuestMessageLocalPathInMemory(messageId: String, localPath: String) {
        val current = _messagesFlow.value
        val idx = current.indexOfFirst { it.id == messageId }
        if (idx >= 0) {
            val updated = current.toMutableList()
            updated[idx] = updated[idx].copy(localPath = localPath)
            _messagesFlow.value = updated
        }
    }

    fun clearGuestMessagesInMemory() {
        _messagesFlow.value = emptyList()
        _scheduledMessagesFlow.value = emptyList()
    }

    suspend fun init(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        if (isInitialized) return
        loadMessages(context.applicationContext)
    }

    suspend fun refreshVisibleMessages(context: Context): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext emptyList()
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)
            val previousIds = _messagesFlow.value.mapTo(HashSet()) { it.id }
            val updatedVisible = computeVisibleMessagesLocked()
            _messagesFlow.value = updatedVisible
            _scheduledMessagesFlow.value = computeScheduledOutgoingMessagesLocked(appContext)
            updatedVisible.filter { it.id !in previousIds }
        }
    }

    suspend fun getNextScheduledTimestamp(context: Context): Long? = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext null
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)
            val now = System.currentTimeMillis()
            allMessages.firstOrNull { it.timestamp > now }?.timestamp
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

    private fun ensureLoadedLocked(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        if (isInitialized) return

        val file = File(MomoStorage.getChatDir(context), FILE_NAME)
        if (!file.exists()) {
            hasUnreadableExistingFile = false
            allMessages.clear()
            _messagesFlow.value = emptyList()
            _scheduledMessagesFlow.value = emptyList()
            isInitialized = true
            return
        }

        try {
            val content = file.readText().trim()
            if (content.isEmpty() || content == "[]") {
                hasUnreadableExistingFile = false
                allMessages.clear()
                _messagesFlow.value = emptyList()
                _scheduledMessagesFlow.value = emptyList()
                isInitialized = true
                return
            }

            val list = parseMessagesFromJson(content)
            hasUnreadableExistingFile = false

            val validIds = list.map { it.id }.toSet()
            var hadOrphanQuotes = false
            for (i in list.indices) {
                val msg = list[i]
                if (msg.replyToId != null && !msg.replyToId.startsWith("STATUS_") && msg.replyToId !in validIds) {
                    list[i] = msg.copy(
                        replyToId = null,
                        replyToText = null,
                        replyToSenderId = null
                    )
                    hadOrphanQuotes = true
                }
            }

            if (hadOrphanQuotes) {
                writeMessagesToFile(context, list)
            }

            allMessages.clear()
            allMessages.addAll(list)
            publishVisibleMessagesLocked(context)
            isInitialized = true
        } catch (e: Exception) {
            e.printStackTrace()
            if (file.exists() && file.length() > 0L) {
                hasUnreadableExistingFile = true
            }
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
                    return@withLock Result.failure(Exception("Backup file not found in Chat folder"))
                }
                if (!file.canRead()) {
                    return@withLock Result.failure(SecurityException("Permission denied by Android storage"))
                }

                val content = file.readText()
                val importedList = parseMessagesFromJson(content)
                if (importedList.isEmpty()) {
                    return@withLock Result.failure(Exception("No messages found in backup file"))
                }

                val mergedList = mergeAndSaveMessagesLocked(appContext, importedList)
                Result.success(mergedList.size)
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
                } ?: return@withLock Result.failure(Exception("Unable to read selected file"))

                val importedList = parseMessagesFromJson(content)
                if (importedList.isEmpty()) {
                    return@withLock Result.failure(Exception("No messages found in selected file"))
                }

                val mergedList = mergeAndSaveMessagesLocked(appContext, importedList)
                Result.success(mergedList.size)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }

    private fun mergeAndSaveMessagesLocked(
        appContext: Context,
        importedList: List<ChatMessage>
    ): List<ChatMessage> {
        val mergedById = LinkedHashMap<String, ChatMessage>()
        for (msg in importedList) {
            mergedById[msg.id] = msg
        }
        for (existing in allMessages) {
            val prev = mergedById[existing.id]
            if (prev == null) {
                mergedById[existing.id] = existing
            } else {
                val resolvedStatus = maxOf(prev.status, existing.status)
                val mergedReactions = if (existing.reactions.isNotEmpty()) existing.reactions else prev.reactions
                mergedById[existing.id] = prev.copy(
                    status = resolvedStatus,
                    reactions = mergedReactions
                )
            }
        }

        val finalList = mergedById.values.sortedBy { it.timestamp }
        val targetFile = File(MomoStorage.getChatDir(appContext), FILE_NAME)
        if (targetFile.exists() && !targetFile.canWrite()) {
            runCatching { targetFile.delete() }
        }

        hasUnreadableExistingFile = false
        writeMessagesToFile(appContext, finalList)
        allMessages.clear()
        allMessages.addAll(finalList)
        publishVisibleMessagesLocked(appContext)
        isInitialized = true
        return finalList
    }

    suspend fun purgeExpiredStatusQuotes(context: Context, activeStatusIds: Set<String>) = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            var modified = false

            for (i in allMessages.indices) {
                val msg = allMessages[i]
                if (msg.replyToId != null && msg.replyToId.startsWith("STATUS_")) {
                    if (msg.replyToId !in activeStatusIds) {
                        allMessages[i] = msg.copy(
                            replyToId = null,
                            replyToText = null,
                            replyToSenderId = null
                        )
                        modified = true
                    }
                }
            }

            if (modified) {
                writeMessagesToFile(appContext, allMessages)
                publishVisibleMessagesLocked(appContext)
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

            val existingIndex = allMessages.indexOfFirst { it.id == message.id }

            if (existingIndex >= 0) {
                val existing = allMessages[existingIndex]
                val resolvedStatus = maxOf(existing.status, message.status)
                val mergedReactions = if (message.reactions.isNotEmpty()) message.reactions else existing.reactions
                allMessages[existingIndex] = message.copy(
                    status = resolvedStatus,
                    reactions = mergedReactions
                )
            } else {
                allMessages.add(message)
            }

            allMessages.sortBy { it.timestamp }
            writeMessagesToFile(appContext, allMessages)
            publishVisibleMessagesLocked(appContext)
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

            val index = allMessages.indexOfFirst { it.id == messageId }

            if (index >= 0) {
                val existing = allMessages[index]
                val updatedReactions = existing.reactions.toMutableMap()

                if (emoji.isBlank() || updatedReactions[senderId] == emoji) {
                    updatedReactions.remove(senderId)
                } else {
                    updatedReactions[senderId] = emoji
                }

                if (updatedReactions != existing.reactions) {
                    allMessages[index] = existing.copy(reactions = updatedReactions)
                    writeMessagesToFile(appContext, allMessages)
                    publishVisibleMessagesLocked(appContext)
                }
                true
            } else {
                false
            }
        }
    }

    suspend fun editMessageText(context: Context, messageId: String, newText: String): Boolean = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext false
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val index = allMessages.indexOfFirst { it.id == messageId }

            if (index >= 0) {
                val existing = allMessages[index]
                if (existing.text != newText) {
                    allMessages[index] = existing.copy(text = newText)
                    writeMessagesToFile(appContext, allMessages)
                    publishVisibleMessagesLocked(appContext)
                }
                true
            } else {
                false
            }
        }
    }

    suspend fun updateMessageStatus(context: Context, messageId: String, newStatus: Int): Boolean = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext false
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val index = allMessages.indexOfFirst { it.id == messageId }

            if (index >= 0) {
                val existing = allMessages[index]
                if (newStatus > existing.status) {
                    allMessages[index] = existing.copy(status = newStatus)
                    writeMessagesToFile(appContext, allMessages)
                    publishVisibleMessagesLocked(appContext)
                }
                true
            } else {
                false
            }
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
        mutex.withLock {
            val appContext = context.applicationContext
            ensureLoadedLocked(appContext)

            val wasRemoved = allMessages.removeAll { it.id in messageIds }

            var quotesPurged = false
            for (i in allMessages.indices) {
                val msg = allMessages[i]
                if (msg.replyToId != null && msg.replyToId in messageIds) {
                    allMessages[i] = msg.copy(
                        replyToId = null,
                        replyToText = null,
                        replyToSenderId = null
                    )
                    quotesPurged = true
                }
            }

            if (wasRemoved || quotesPurged) {
                writeMessagesToFile(appContext, allMessages)
                publishVisibleMessagesLocked(appContext)
            }
        }
    }

    suspend fun getPendingMessages(): List<ChatMessage> = withContext(Dispatchers.IO) {
        if (CompanionSessionStore.isGuestMode) return@withContext emptyList()
        mutex.withLock {
            allMessages.filter { it.status == 0 }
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

            for (i in allMessages.indices) {
                val msg = allMessages[i]
                if (msg.senderId != mySenderId && msg.status < 3 && msg.timestamp <= now) {
                    allMessages[i] = msg.copy(status = 3)
                    updatedMessageIds.add(msg.id)
                    hasModifications = true
                }
            }

            if (hasModifications) {
                writeMessagesToFile(appContext, allMessages)
                publishVisibleMessagesLocked(appContext)
            }
            updatedMessageIds
        }
    }

    private fun writeMessagesToFile(context: Context, messages: List<ChatMessage>) {
        if (CompanionSessionStore.isGuestMode) return
        try {
            val file = File(MomoStorage.getChatDir(context), FILE_NAME)
            if (hasUnreadableExistingFile && file.exists() && file.length() > 0L) {
                return
            }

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

            file.writeText(rootArray.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
