package com.personal.momo.UI_Screens.Chat

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.storage.StorageException
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Companion.CompanionSessionStore
import com.personal.momo.UI_Screens.Chat.Media.FirebaseMediaManager
import com.personal.momo.UI_Screens.Chat.Media.MediaCompressor
import com.personal.momo.UI_Screens.Chat.Media.MediaCrypto
import com.personal.momo.UI_Screens.Chat.Preference.ChatNotificationManager
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

enum class ViewOnceState {
    SENDING,
    UNOPENED,
    DOWNLOADING,
    OPENED
}

data class ViewOnceRecord(
    val id: String,
    val senderId: Int,
    val mediaType: Int,
    val timestamp: Long,
    val state: ViewOnceState,
    val status: Int,
    val cryptoKey: String? = null,
    val cryptoIv: String? = null,
    val caption: String = "",
    val fileSize: Long = 0L
)

data class ActiveViewOnceViewer(
    val messageId: String,
    val mediaType: Int,
    val mediaFile: File,
    val caption: String
)

object ChatIsolate {

    const val MEDIA_TYPE_VIEW_ONCE_PHOTO = 4
    const val MEDIA_TYPE_VIEW_ONCE_VIDEO = 5

    private const val RTDB_VIEW_ONCE_ROOT = "momo_chat/view_once"
    private const val TEMP_DIR_NAME = "view_once_tmp"

    // Stores ONLY random IDs for retry cleanup & crash-leftover Opened slips (never media, keys, or captions)
    private const val CLEANUP_PREFS_NAME = "momo_isolate_cleanup_prefs"
    private const val KEY_PENDING_TASKS = "pending_cleanup_tasks"
    private const val KEY_SEEN_OPENED_SLIPS = "seen_opened_sender_slips"

    private const val TASK_DELETE_STORAGE = "DEL_STORAGE"
    private const val TASK_DELETE_INBOX = "DEL_INBOX"
    private const val TASK_DELETE_STATUS = "DEL_STATUS"
    private const val TASK_MARK_OPENED = "MARK_OPENED"

    private val isolateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database: FirebaseDatabase by lazy { FirebaseDatabase.getInstance() }
    private val cleanupMutex = Mutex()
    private val stateLock = Any()

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var isStarted = false

    @Volatile
    private var boundMyCode: Int = -1

    @Volatile
    private var isChatScreenOpen = false

    private var inboxRef: DatabaseReference? = null
    private var inboxListener: ChildEventListener? = null

    private var statusRef: DatabaseReference? = null
    private var statusListener: ChildEventListener? = null

    private var connectedRef: DatabaseReference? = null
    private var connectedListener: ValueEventListener? = null

    private val recordsMap = LinkedHashMap<String, ViewOnceRecord>()
    private val notifiedIncomingIds = ConcurrentHashMap.newKeySet<String>()
    private val locallyDismissedIds = ConcurrentHashMap.newKeySet<String>()

    private val _isViewOnceArmedFlow = MutableStateFlow(false)
    val isViewOnceArmedFlow: StateFlow<Boolean> = _isViewOnceArmedFlow.asStateFlow()

    private val _viewOnceRecordsFlow = MutableStateFlow(emptyMap<String, ViewOnceRecord>())
    val viewOnceRecordsFlow = _viewOnceRecordsFlow.asStateFlow()

    private val _viewOnceMessagesFlow = MutableStateFlow(emptyList<ChatMessage>())
    val viewOnceMessagesFlow: StateFlow<List<ChatMessage>> = _viewOnceMessagesFlow.asStateFlow()

    private val _activeViewerFlow = MutableStateFlow<ActiveViewOnceViewer?>(null)
    val activeViewerFlow: StateFlow<ActiveViewOnceViewer?> = _activeViewerFlow.asStateFlow()

    private val _viewOnceProgressFlow = MutableStateFlow(emptyMap<String, Float>())
    val viewOnceProgressFlow = _viewOnceProgressFlow.asStateFlow()

    fun isViewOnceMessage(message: ChatMessage): Boolean {
        return message.mediaType == MEDIA_TYPE_VIEW_ONCE_PHOTO ||
            message.mediaType == MEDIA_TYPE_VIEW_ONCE_VIDEO
    }

    fun isViewOnceOpened(messageId: String): Boolean {
        return _viewOnceRecordsFlow.value[messageId]?.state == ViewOnceState.OPENED
    }

    fun setViewOnceArmed(armed: Boolean) {
        _isViewOnceArmedFlow.value = armed
    }

    fun resetViewOnceArmed() {
        _isViewOnceArmedFlow.value = false
    }

    fun start(context: Context) {
        if (CompanionSessionStore.isGuestMode) return

        val appContext = context.applicationContext
        appContextRef = appContext

        if (isStarted) {
            val currentCode = ChatEngine.getMySenderCode(appContext)
            if (boundMyCode != -1 && boundMyCode != currentCode) {
                bindListeners(appContext, currentCode)
            }
            isolateScope.launch {
                sweepTempFilesIfIdle(appContext)
                flushPendingCleanupTasks(appContext)
            }
            return
        }
        isStarted = true

        isolateScope.launch {
            sweepTempFilesIfIdle(appContext)
            promoteCrashLeftoverSeenSlips(appContext)
            flushPendingCleanupTasks(appContext)

            val initialCode = ChatEngine.getMySenderCode(appContext)
            bindListeners(appContext, initialCode)
            attachReconnectListener(appContext)

            CacheManager.appUserIdFlow.collect { userId ->
                val newCode = if (userId.equals("Momo", ignoreCase = true)) 2 else 1
                if (boundMyCode != newCode) {
                    clearRamState()
                    bindListeners(appContext, newCode)
                }
            }
        }
    }

    fun onChatScreenEntered(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        appContextRef = appContext
        isChatScreenOpen = true
        start(appContext)

        val myCode = ChatEngine.getMySenderCode(appContext)
        synchronized(stateLock) {
            for (record in recordsMap.values) {
                if (record.senderId == myCode && record.state == ViewOnceState.OPENED) {
                    addSeenOpenedSlip(appContext, myCode, record.id)
                }
            }
        }

        isolateScope.launch {
            sweepTempFilesIfIdle(appContext)
            flushPendingCleanupTasks(appContext)
        }
    }

    fun onChatScreenExited(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        appContextRef = appContext
        isChatScreenOpen = false

        closeActiveViewer(appContext)

        val myCode = ChatEngine.getMySenderCode(appContext)
        val senderOpenedIdsToClear = mutableListOf<String>()

        synchronized(stateLock) {
            val iterator = recordsMap.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val rec = entry.value
                if (rec.state == ViewOnceState.OPENED) {
                    if (rec.senderId == myCode) {
                        senderOpenedIdsToClear.add(rec.id)
                    }
                    locallyDismissedIds.add(rec.id)
                    iterator.remove()
                }
            }
            publishRecordsLocked()
        }

        for (id in senderOpenedIdsToClear) {
            removeSeenOpenedSlip(appContext, myCode, id)
            enqueueCleanupTask(appContext, "$TASK_DELETE_STATUS|$myCode|$id")
        }

        isolateScope.launch {
            sweepTempFilesIfIdle(appContext)
            flushPendingCleanupTasks(appContext)
        }
    }

    fun sendViewOnceMedia(
        context: Context,
        mediaUri: Uri,
        mediaType: Int,
        caption: String = ""
    ) {
        resetViewOnceArmed()
        if (CompanionSessionStore.isGuestMode) return

        val appContext = context.applicationContext
        appContextRef = appContext

        val myCode = ChatEngine.getMySenderCode(appContext)
        val partnerCode = ChatEngine.getPartnerSenderCode(appContext)
        val isVideo = mediaType == 2 || mediaType == MEDIA_TYPE_VIEW_ONCE_VIDEO
        val voMediaType = if (isVideo) MEDIA_TYPE_VIEW_ONCE_VIDEO else MEDIA_TYPE_VIEW_ONCE_PHOTO
        val messageId = "VO_${UUID.randomUUID()}"
        val timestamp = System.currentTimeMillis()
        val cleanCaption = caption.trim()

        // Sender RAM record holds zero caption, zero keys, zero localPath
        val sendingRecord = ViewOnceRecord(
            id = messageId,
            senderId = myCode,
            mediaType = voMediaType,
            timestamp = timestamp,
            state = ViewOnceState.SENDING,
            status = 0
        )
        putRecord(sendingRecord)
        updateProgress(messageId, 0.05f)

        isolateScope.launch {
            var currentStage = "Reading"
            var rawTempFile: File? = null
            var compressedTempFile: File? = null
            var encryptedTempFile: File? = null

            try {
                // 1. Copy mediaUri once into private temp file (prevents Photo Picker multi-read failures)
                val ext = if (isVideo) "mp4" else "jpg"
                val tempDir = getTempDir(appContext)
                val localRawFile = File(tempDir, "RAW_${messageId}.$ext")
                rawTempFile = localRawFile

                val inputStream = context.contentResolver.openInputStream(mediaUri)
                    ?: appContext.contentResolver.openInputStream(mediaUri)
                    ?: throw IllegalArgumentException("Cannot open media stream")

                inputStream.use { input ->
                    FileOutputStream(localRawFile).use { output ->
                        input.copyTo(output)
                    }
                }

                if (!localRawFile.exists() || localRawFile.length() <= 0L) {
                    throw IllegalStateException("Copied media file is empty")
                }

                // Clean camera capture temp file once copied to private temp dir
                deleteCameraCaptureIfTemporary(appContext, mediaUri)

                // 2. Compress with graceful fallback to localRawFile (matching ChatEngine)
                currentStage = "Compressing"
                val fileToEncrypt = try {
                    val compressed = if (isVideo) {
                        MediaCompressor.compressVideo(appContext, Uri.fromFile(localRawFile)) { p ->
                            updateProgress(messageId, (0.05f + p * 0.40f).coerceIn(0.05f, 0.45f))
                        }
                    } else {
                        updateProgress(messageId, 0.20f)
                        MediaCompressor.compressImage(appContext, localRawFile)
                    }
                    if (compressed.exists() && compressed.length() > 0L) {
                        compressedTempFile = compressed
                        compressed
                    } else {
                        safeDeleteFile(compressed)
                        localRawFile
                    }
                } catch (compEx: Exception) {
                    compEx.printStackTrace()
                    localRawFile
                }

                val finalFileSize = fileToEncrypt.length()
                updateProgress(messageId, 0.50f)

                // 3. Encrypt file
                currentStage = "Encrypting"
                val encryptionResult = MediaCrypto.encryptFile(appContext, fileToEncrypt)
                encryptedTempFile = encryptionResult.encryptedFile

                // Wipe unencrypted temp files immediately after encryption
                safeDeleteFile(compressedTempFile)
                compressedTempFile = null
                safeDeleteFile(rawTempFile)
                rawTempFile = null

                // 4. Upload encrypted blob to isolated Firebase Storage folder
                currentStage = "Uploading"
                val uploadResult = FirebaseMediaManager.uploadEncryptedViewOnceMedia(
                    encryptedFile = encryptedTempFile,
                    fileId = messageId
                ) { p ->
                    updateProgress(messageId, (0.50f + p * 0.48f).coerceIn(0.50f, 0.98f))
                }

                // Wipe encrypted temp file immediately after upload attempt
                safeDeleteFile(encryptedTempFile)
                encryptedTempFile = null

                if (uploadResult.isFailure) {
                    throw uploadResult.exceptionOrNull() ?: IllegalStateException("Upload failed")
                }

                // 5. Write encrypted media keys + caption ONLY to receiver's inbox node
                currentStage = "Saving"
                val inboxPayload = mutableMapOf<String, Any>(
                    "id" to messageId,
                    "send" to myCode,
                    "mType" to voMediaType,
                    "cKey" to encryptionResult.base64Key,
                    "cIv" to encryptionResult.base64Iv,
                    "fSize" to finalFileSize,
                    "time" to timestamp
                )
                if (cleanCaption.isNotEmpty()) {
                    inboxPayload["cap"] = cleanCaption
                }

                val inboxResult = setRtdbValueSuspend(
                    database.reference
                        .child(RTDB_VIEW_ONCE_ROOT)
                        .child("inbox")
                        .child(partnerCode.toString())
                        .child(messageId),
                    inboxPayload
                )

                if (inboxResult.isFailure) {
                    enqueueCleanupTask(appContext, "$TASK_DELETE_STORAGE|$messageId")
                    flushPendingCleanupTasks(appContext)
                    throw inboxResult.exceptionOrNull() ?: IllegalStateException("Failed to deliver metadata")
                }

                // 6. Write minimal status slip ONLY (no keys, no caption, no media) for sender
                val statusPayload = mapOf<String, Any>(
                    "id" to messageId,
                    "send" to myCode,
                    "mType" to voMediaType,
                    "time" to timestamp,
                    "state" to "sent",
                    "delivered" to false
                )
                setRtdbValueSuspend(
                    database.reference
                        .child(RTDB_VIEW_ONCE_ROOT)
                        .child("status")
                        .child(myCode.toString())
                        .child(messageId),
                    statusPayload
                )

                synchronized(stateLock) {
                    val current = recordsMap[messageId]
                    if (current != null && !locallyDismissedIds.contains(messageId)) {
                        val nextState = if (current.state == ViewOnceState.OPENED) {
                            ViewOnceState.OPENED
                        } else {
                            ViewOnceState.UNOPENED
                        }
                        recordsMap[messageId] = current.copy(
                            state = nextState,
                            status = maxOf(current.status, 1)
                        )
                        publishRecordsLocked()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                removeRecord(messageId)
                val detail = e.localizedMessage?.take(90) ?: e.javaClass.simpleName
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        appContext,
                        "View once failed ($currentStage): $detail",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                safeDeleteFile(rawTempFile)
                safeDeleteFile(compressedTempFile)
                safeDeleteFile(encryptedTempFile)
                clearProgress(messageId)
            }
        }
    }

    fun openViewOnceMedia(context: Context, messageId: String) {
        if (CompanionSessionStore.isGuestMode) return

        val appContext = context.applicationContext
        appContextRef = appContext
        val myCode = ChatEngine.getMySenderCode(appContext)

        val record = synchronized(stateLock) {
            val existing = recordsMap[messageId] ?: return
            if (existing.senderId == myCode) return
            if (existing.state != ViewOnceState.UNOPENED) return
            recordsMap[messageId] = existing.copy(state = ViewOnceState.DOWNLOADING)
            publishRecordsLocked()
            existing
        }

        val cryptoKey = record.cryptoKey
        val cryptoIv = record.cryptoIv
        if (cryptoKey.isNullOrBlank() || cryptoIv.isNullOrBlank()) {
            removeRecord(messageId)
            return
        }

        updateProgress(messageId, 0.05f)

        isolateScope.launch {
            val tempDir = getTempDir(appContext)
            val tempEncFile = File(tempDir, "ENC_${messageId}.enc")
            val ext = if (record.mediaType == MEDIA_TYPE_VIEW_ONCE_VIDEO) "mp4" else "jpg"
            val decryptedFile = File(tempDir, "VIEW_${messageId}.$ext")

            try {
                val downloadResult = FirebaseMediaManager.downloadEncryptedViewOnceMedia(
                    fileId = messageId,
                    targetFile = tempEncFile
                ) { p ->
                    updateProgress(messageId, (0.05f + p * 0.85f).coerceIn(0.05f, 0.90f))
                }

                if (downloadResult.isFailure) {
                    val err = downloadResult.exceptionOrNull()
                    val isGone = err is StorageException && err.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND
                    if (isGone) {
                        removeRecord(messageId)
                        enqueueCleanupTask(appContext, "$TASK_DELETE_INBOX|$myCode|$messageId")
                        flushPendingCleanupTasks(appContext)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(appContext, "This media is no longer available", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        revertToUnopened(messageId)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(appContext, "Unable to open media. Check connection.", Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@launch
                }

                updateProgress(messageId, 0.95f)
                MediaCrypto.decryptFile(
                    context = appContext,
                    encryptedFile = tempEncFile,
                    base64Key = cryptoKey,
                    base64Iv = cryptoIv,
                    destinationFile = decryptedFile
                )

                safeDeleteFile(tempEncFile)

                if (!decryptedFile.exists() || decryptedFile.length() <= 0L) {
                    safeDeleteFile(decryptedFile)
                    revertToUnopened(messageId)
                    return@launch
                }

                // If user already left ChatScreen while downloading, wipe immediately and keep unopened
                if (!isChatScreenOpen) {
                    safeDeleteFile(decryptedFile)
                    revertToUnopened(messageId)
                    return@launch
                }

                // Lock card as OPENED in RAM and strip keys + caption from RAM record
                val viewerCaption = record.caption
                synchronized(stateLock) {
                    val current = recordsMap[messageId]
                    if (current != null) {
                        recordsMap[messageId] = current.copy(
                            state = ViewOnceState.OPENED,
                            status = 3,
                            cryptoKey = null,
                            cryptoIv = null,
                            caption = ""
                        )
                        publishRecordsLocked()
                    }
                }

                // Launch secure fullscreen viewer
                _activeViewerFlow.value = ActiveViewOnceViewer(
                    messageId = messageId,
                    mediaType = record.mediaType,
                    mediaFile = decryptedFile,
                    caption = viewerCaption
                )

                // Permanent server deletion + sender Opened notification via persistent retry queue
                enqueueCleanupTask(appContext, "$TASK_DELETE_STORAGE|$messageId")
                enqueueCleanupTask(appContext, "$TASK_DELETE_INBOX|$myCode|$messageId")
                enqueueCleanupTask(appContext, "$TASK_MARK_OPENED|${record.senderId}|$messageId")
                flushPendingCleanupTasks(appContext)
            } catch (e: Exception) {
                e.printStackTrace()
                safeDeleteFile(decryptedFile)
                revertToUnopened(messageId)
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, "Unable to open media", Toast.LENGTH_SHORT).show()
                }
            } finally {
                safeDeleteFile(tempEncFile)
                clearProgress(messageId)
            }
        }
    }

    fun closeActiveViewer(context: Context) {
        val currentViewer = _activeViewerFlow.value
        _activeViewerFlow.value = null
        if (currentViewer != null) {
            safeDeleteFile(currentViewer.mediaFile)
        }
        val appContext = context.applicationContext
        isolateScope.launch {
            sweepTempFilesIfIdle(appContext)
        }
    }

    fun unsendViewOnceMessages(context: Context, messageIds: Set<String>) {
        if (CompanionSessionStore.isGuestMode || messageIds.isEmpty()) return

        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)
        val partnerCode = ChatEngine.getPartnerSenderCode(appContext)

        val validIdsToUnsend = mutableListOf<String>()
        synchronized(stateLock) {
            for (id in messageIds) {
                val rec = recordsMap[id] ?: continue
                if (rec.senderId == myCode && rec.state != ViewOnceState.OPENED) {
                    validIdsToUnsend.add(id)
                    locallyDismissedIds.add(id)
                    recordsMap.remove(id)
                }
            }
            if (validIdsToUnsend.isNotEmpty()) {
                publishRecordsLocked()
            }
        }

        if (validIdsToUnsend.isEmpty()) return

        for (id in validIdsToUnsend) {
            removeSeenOpenedSlip(appContext, myCode, id)
            enqueueCleanupTask(appContext, "$TASK_DELETE_STORAGE|$id")
            enqueueCleanupTask(appContext, "$TASK_DELETE_INBOX|$partnerCode|$id")
            enqueueCleanupTask(appContext, "$TASK_DELETE_STATUS|$myCode|$id")
        }

        isolateScope.launch {
            flushPendingCleanupTasks(appContext)
        }
    }

    fun deleteViewOnceMessagesForMe(context: Context, messageIds: Set<String>) {
        if (CompanionSessionStore.isGuestMode || messageIds.isEmpty()) return

        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)

        val senderIdsDeleted = mutableListOf<String>()
        val receiverUnopenedIdsDeleted = mutableListOf<String>()

        synchronized(stateLock) {
            var changed = false
            for (id in messageIds) {
                val rec = recordsMap.remove(id) ?: continue
                changed = true
                locallyDismissedIds.add(id)
                if (rec.senderId == myCode) {
                    senderIdsDeleted.add(id)
                } else if (rec.state != ViewOnceState.OPENED) {
                    receiverUnopenedIdsDeleted.add(id)
                }
            }
            if (changed) {
                publishRecordsLocked()
            }
        }

        for (id in senderIdsDeleted) {
            removeSeenOpenedSlip(appContext, myCode, id)
            // Deletes only sender's status slip; receiver's inbox & storage stay intact until receiver opens it
            enqueueCleanupTask(appContext, "$TASK_DELETE_STATUS|$myCode|$id")
        }

        for (id in receiverUnopenedIdsDeleted) {
            // Receiver deleted without opening: wipe inbox + storage so no orphan encrypted blob stays on server
            enqueueCleanupTask(appContext, "$TASK_DELETE_STORAGE|$id")
            enqueueCleanupTask(appContext, "$TASK_DELETE_INBOX|$myCode|$id")
        }

        if (senderIdsDeleted.isNotEmpty() || receiverUnopenedIdsDeleted.isNotEmpty()) {
            isolateScope.launch {
                flushPendingCleanupTasks(appContext)
            }
        }
    }

    @Synchronized
    private fun bindListeners(context: Context, myCode: Int) {
        detachListeners()
        boundMyCode = myCode
        val partnerCode = if (myCode == 1) 2 else 1

        // 1. Listen to Receiver Inbox (momo_chat/view_once/inbox/{myCode})
        val inRef = database.reference
            .child(RTDB_VIEW_ONCE_ROOT)
            .child("inbox")
            .child(myCode.toString())

        val inListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                handleIncomingInboxSnapshot(context, myCode, partnerCode, snapshot)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                handleIncomingInboxSnapshot(context, myCode, partnerCode, snapshot)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val messageId = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
                synchronized(stateLock) {
                    val existing = recordsMap[messageId]
                    // Keep receiver's OPENED card in RAM until they exit ChatScreen; remove if unsent while unopened
                    if (existing != null && existing.senderId != myCode && existing.state != ViewOnceState.OPENED) {
                        recordsMap.remove(messageId)
                        publishRecordsLocked()
                    }
                }
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        inboxRef = inRef
        inboxListener = inListener
        inRef.addChildEventListener(inListener)

        // 2. Listen to Sender Status Slips (momo_chat/view_once/status/{myCode})
        val stRef = database.reference
            .child(RTDB_VIEW_ONCE_ROOT)
            .child("status")
            .child(myCode.toString())

        val stListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                handleSenderStatusSnapshot(context, myCode, snapshot)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                handleSenderStatusSnapshot(context, myCode, snapshot)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val messageId = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
                synchronized(stateLock) {
                    val existing = recordsMap[messageId]
                    if (existing != null && existing.senderId == myCode && existing.state != ViewOnceState.SENDING) {
                        recordsMap.remove(messageId)
                        publishRecordsLocked()
                    }
                }
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        statusRef = stRef
        statusListener = stListener
        stRef.addChildEventListener(stListener)
    }

    @Synchronized
    private fun detachListeners() {
        inboxListener?.let { inboxRef?.removeEventListener(it) }
        inboxListener = null
        inboxRef = null

        statusListener?.let { statusRef?.removeEventListener(it) }
        statusListener = null
        statusRef = null
    }

    private fun attachReconnectListener(context: Context) {
        if (connectedListener != null) return
        val ref = database.getReference(".info/connected")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val isConnected = snapshot.getValue(Boolean::class.java) ?: false
                if (isConnected) {
                    isolateScope.launch {
                        flushPendingCleanupTasks(context)
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        connectedRef = ref
        connectedListener = listener
        ref.addValueEventListener(listener)
    }

    private fun handleIncomingInboxSnapshot(
        context: Context,
        myCode: Int,
        partnerCode: Int,
        snapshot: DataSnapshot
    ) {
        val messageId = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
        if (locallyDismissedIds.contains(messageId)) return

        val senderCode = snapshot.child("send").getValue(Long::class.java)?.toInt() ?: partnerCode
        if (senderCode == myCode) {
            snapshot.ref.removeValue()
            return
        }

        val mType = snapshot.child("mType").getValue(Long::class.java)?.toInt() ?: MEDIA_TYPE_VIEW_ONCE_PHOTO
        val cKey = snapshot.child("cKey").getValue(String::class.java)
        val cIv = snapshot.child("cIv").getValue(String::class.java)
        val caption = snapshot.child("cap").getValue(String::class.java) ?: ""
        val fSize = snapshot.child("fSize").getValue(Long::class.java) ?: 0L
        val timestamp = snapshot.child("time").getValue(Long::class.java) ?: System.currentTimeMillis()

        val shouldNotify: Boolean
        synchronized(stateLock) {
            val existing = recordsMap[messageId]
            if (existing?.state == ViewOnceState.OPENED || existing?.state == ViewOnceState.DOWNLOADING) {
                return
            }
            shouldNotify = existing == null && notifiedIncomingIds.add(messageId)
            recordsMap[messageId] = ViewOnceRecord(
                id = messageId,
                senderId = senderCode,
                mediaType = mType,
                timestamp = timestamp,
                state = ViewOnceState.UNOPENED,
                status = 2,
                cryptoKey = cKey,
                cryptoIv = cIv,
                caption = caption,
                fileSize = fSize
            )
            publishRecordsLocked()
        }

        // Update sender's slip to delivered ONLY if sender's slip still exists
        markSenderSlipDeliveredIfPresent(senderCode, messageId)

        if (shouldNotify && !ChatEngine.isChatScreenActive()) {
            ChatNotificationManager.onIncomingMessage(context, myCode)
        }
    }

    private fun handleSenderStatusSnapshot(
        context: Context,
        myCode: Int,
        snapshot: DataSnapshot
    ) {
        val messageId = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
        if (locallyDismissedIds.contains(messageId)) return

        val mType = snapshot.child("mType").getValue(Long::class.java)?.toInt() ?: MEDIA_TYPE_VIEW_ONCE_PHOTO
        val timestamp = snapshot.child("time").getValue(Long::class.java) ?: System.currentTimeMillis()
        val stateStr = snapshot.child("state").getValue(String::class.java) ?: "sent"
        val delivered = snapshot.child("delivered").getValue(Boolean::class.java) ?: false

        val isOpened = stateStr.equals("opened", ignoreCase = true)
        val targetState = if (isOpened) ViewOnceState.OPENED else ViewOnceState.UNOPENED
        val targetStatus = when {
            isOpened -> 3
            delivered -> 2
            else -> 1
        }

        // If crash-leftover checker already saw this Opened slip in an earlier session, wipe it instead of showing
        if (isOpened && isTaskQueued(context, "$TASK_DELETE_STATUS|$myCode|$messageId")) {
            return
        }

        synchronized(stateLock) {
            val existing = recordsMap[messageId]
            if (existing?.state == ViewOnceState.SENDING && !isOpened) {
                return
            }
            recordsMap[messageId] = ViewOnceRecord(
                id = messageId,
                senderId = myCode,
                mediaType = mType,
                timestamp = timestamp,
                state = targetState,
                status = targetStatus
            )
            publishRecordsLocked()
        }

        if (isOpened && isChatScreenOpen) {
            addSeenOpenedSlip(context, myCode, messageId)
        }
    }

    private fun markSenderSlipDeliveredIfPresent(senderCode: Int, messageId: String) {
        val slipRef = database.reference
            .child(RTDB_VIEW_ONCE_ROOT)
            .child("status")
            .child(senderCode.toString())
            .child(messageId)

        slipRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.exists()) {
                    val alreadyDelivered = snapshot.child("delivered").getValue(Boolean::class.java) ?: false
                    if (!alreadyDelivered) {
                        slipRef.child("delivered").setValue(true)
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun putRecord(record: ViewOnceRecord) {
        synchronized(stateLock) {
            recordsMap[record.id] = record
            publishRecordsLocked()
        }
    }

    private fun removeRecord(messageId: String) {
        synchronized(stateLock) {
            if (recordsMap.remove(messageId) != null) {
                publishRecordsLocked()
            }
        }
    }

    private fun revertToUnopened(messageId: String) {
        synchronized(stateLock) {
            val existing = recordsMap[messageId] ?: return
            if (existing.state == ViewOnceState.DOWNLOADING) {
                recordsMap[messageId] = existing.copy(state = ViewOnceState.UNOPENED)
                publishRecordsLocked()
            }
        }
    }

    private fun clearRamState() {
        synchronized(stateLock) {
            recordsMap.clear()
            locallyDismissedIds.clear()
            notifiedIncomingIds.clear()
            publishRecordsLocked()
        }
    }

    private fun publishRecordsLocked() {
        val snapshotMap = LinkedHashMap(recordsMap)
        _viewOnceRecordsFlow.value = snapshotMap
        _viewOnceMessagesFlow.value = snapshotMap.values
            .sortedBy { it.timestamp }
            .map { rec ->
                ChatMessage(
                    id = rec.id,
                    senderId = rec.senderId,
                    text = "",
                    timestamp = rec.timestamp,
                    status = rec.status,
                    mediaType = rec.mediaType,
                    fileSize = rec.fileSize
                )
            }
    }

    private fun updateProgress(messageId: String, progress: Float) {
        _viewOnceProgressFlow.value = _viewOnceProgressFlow.value + (messageId to progress.coerceIn(0f, 1f))
    }

    private fun clearProgress(messageId: String) {
        _viewOnceProgressFlow.value = _viewOnceProgressFlow.value - messageId
    }

    // --- Persistent Retry Queue ("Parchi") & Auto-Checker ---

    private fun getCleanupPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(CLEANUP_PREFS_NAME, Context.MODE_PRIVATE)

    private fun enqueueCleanupTask(context: Context, taskToken: String) {
        val prefs = getCleanupPrefs(context)
        synchronized(CLEANUP_PREFS_NAME) {
            val current = prefs.getStringSet(KEY_PENDING_TASKS, emptySet())?.toMutableSet() ?: mutableSetOf()
            if (current.add(taskToken)) {
                prefs.edit().putStringSet(KEY_PENDING_TASKS, current).apply()
            }
        }
    }

    private fun removeCleanupTask(context: Context, taskToken: String) {
        val prefs = getCleanupPrefs(context)
        synchronized(CLEANUP_PREFS_NAME) {
            val current = prefs.getStringSet(KEY_PENDING_TASKS, emptySet())?.toMutableSet() ?: return
            if (current.remove(taskToken)) {
                prefs.edit().putStringSet(KEY_PENDING_TASKS, current).apply()
            }
        }
    }

    private fun isTaskQueued(context: Context, taskToken: String): Boolean {
        val prefs = getCleanupPrefs(context)
        synchronized(CLEANUP_PREFS_NAME) {
            return prefs.getStringSet(KEY_PENDING_TASKS, emptySet())?.contains(taskToken) == true
        }
    }

    private fun addSeenOpenedSlip(context: Context, myCode: Int, messageId: String) {
        val prefs = getCleanupPrefs(context)
        val token = "$myCode|$messageId"
        synchronized(CLEANUP_PREFS_NAME) {
            val current = prefs.getStringSet(KEY_SEEN_OPENED_SLIPS, emptySet())?.toMutableSet() ?: mutableSetOf()
            if (current.add(token)) {
                prefs.edit().putStringSet(KEY_SEEN_OPENED_SLIPS, current).apply()
            }
        }
    }

    private fun removeSeenOpenedSlip(context: Context, myCode: Int, messageId: String) {
        val prefs = getCleanupPrefs(context)
        val token = "$myCode|$messageId"
        synchronized(CLEANUP_PREFS_NAME) {
            val current = prefs.getStringSet(KEY_SEEN_OPENED_SLIPS, emptySet())?.toMutableSet() ?: return
            if (current.remove(token)) {
                prefs.edit().putStringSet(KEY_SEEN_OPENED_SLIPS, current).apply()
            }
        }
    }

    private fun promoteCrashLeftoverSeenSlips(context: Context) {
        val prefs = getCleanupPrefs(context)
        val leftovers: Set<String>
        synchronized(CLEANUP_PREFS_NAME) {
            leftovers = prefs.getStringSet(KEY_SEEN_OPENED_SLIPS, emptySet())?.toSet() ?: emptySet()
            if (leftovers.isNotEmpty()) {
                prefs.edit().remove(KEY_SEEN_OPENED_SLIPS).apply()
            }
        }

        for (token in leftovers) {
            val parts = token.split("|")
            if (parts.size == 2) {
                val userCode = parts[0]
                val msgId = parts[1]
                locallyDismissedIds.add(msgId)
                enqueueCleanupTask(context, "$TASK_DELETE_STATUS|$userCode|$msgId")
            }
        }
    }

    private suspend fun flushPendingCleanupTasks(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        cleanupMutex.withLock {
            val prefs = getCleanupPrefs(context)
            val snapshotTasks = synchronized(CLEANUP_PREFS_NAME) {
                prefs.getStringSet(KEY_PENDING_TASKS, emptySet())?.toList() ?: emptyList()
            }
            if (snapshotTasks.isEmpty()) return

            for (token in snapshotTasks) {
                val succeeded = executeCleanupTask(token)
                if (succeeded) {
                    removeCleanupTask(context, token)
                }
            }
        }
    }

    private suspend fun executeCleanupTask(token: String): Boolean {
        val parts = token.split("|")
        return when (parts.firstOrNull()) {
            TASK_DELETE_STORAGE -> {
                val fileId = parts.getOrNull(1) ?: return true
                FirebaseMediaManager.deleteViewOnceMediaFromFirebase(fileId).isSuccess
            }
            TASK_DELETE_INBOX -> {
                val userCode = parts.getOrNull(1) ?: return true
                val messageId = parts.getOrNull(2) ?: return true
                removeRtdbValueSuspend(
                    database.reference
                        .child(RTDB_VIEW_ONCE_ROOT)
                        .child("inbox")
                        .child(userCode)
                        .child(messageId)
                )
            }
            TASK_DELETE_STATUS -> {
                val userCode = parts.getOrNull(1) ?: return true
                val messageId = parts.getOrNull(2) ?: return true
                removeRtdbValueSuspend(
                    database.reference
                        .child(RTDB_VIEW_ONCE_ROOT)
                        .child("status")
                        .child(userCode)
                        .child(messageId)
                )
            }
            TASK_MARK_OPENED -> {
                val senderCode = parts.getOrNull(1) ?: return true
                val messageId = parts.getOrNull(2) ?: return true
                markSenderSlipOpenedIfExistsSuspend(senderCode, messageId)
            }
            else -> true
        }
    }

    private suspend fun setRtdbValueSuspend(ref: DatabaseReference, value: Any): Result<Boolean> =
        suspendCancellableCoroutine { continuation ->
            ref.setValue(value)
                .addOnSuccessListener {
                    if (continuation.isActive) continuation.resume(Result.success(true))
                }
                .addOnFailureListener { exception ->
                    if (continuation.isActive) continuation.resume(Result.failure(exception))
                }
        }

    private suspend fun removeRtdbValueSuspend(ref: DatabaseReference): Boolean =
        suspendCancellableCoroutine { continuation ->
            ref.removeValue()
                .addOnSuccessListener {
                    if (continuation.isActive) continuation.resume(true)
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume(false)
                }
        }

    private suspend fun markSenderSlipOpenedIfExistsSuspend(senderCode: String, messageId: String): Boolean =
        suspendCancellableCoroutine { continuation ->
            val slipRef = database.reference
                .child(RTDB_VIEW_ONCE_ROOT)
                .child("status")
                .child(senderCode)
                .child(messageId)

            slipRef.addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (!snapshot.exists()) {
                        // Sender deleted slip for themselves or unsent it -> do not recreate
                        if (continuation.isActive) continuation.resume(true)
                        return
                    }
                    slipRef.updateChildren(
                        mapOf<String, Any>(
                            "state" to "opened",
                            "delivered" to true
                        )
                    ).addOnSuccessListener {
                        if (continuation.isActive) continuation.resume(true)
                    }.addOnFailureListener {
                        if (continuation.isActive) continuation.resume(false)
                    }
                }

                override fun onCancelled(error: DatabaseError) {
                    if (continuation.isActive) continuation.resume(false)
                }
            })
        }

    // --- Private Temp Storage Helpers ---

    private fun getTempDir(context: Context): File {
        return File(context.applicationContext.cacheDir, TEMP_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    private fun sweepTempFilesIfIdle(context: Context) {
        val activeFilePath = _activeViewerFlow.value?.mediaFile?.absolutePath
        val activeTransferIds = _viewOnceProgressFlow.value.keys
        try {
            val dir = getTempDir(context)
            dir.listFiles()?.forEach { file ->
                val isProtected = file.absolutePath == activeFilePath ||
                    activeTransferIds.any { id -> file.name.contains(id) }
                if (!isProtected) {
                    runCatching { file.delete() }
                }
            }
        } catch (_: Exception) {}
    }

    private fun safeDeleteFile(file: File?) {
        if (file == null) return
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {}
    }

    private fun deleteCameraCaptureIfTemporary(context: Context, uri: Uri) {
        try {
            val cameraDir = File(context.cacheDir, "camera_captures")
            val lastSeg = uri.lastPathSegment ?: return
            val candidate = File(cameraDir, lastSeg)
            if (candidate.exists() && candidate.canonicalPath.startsWith(cameraDir.canonicalPath)) {
                candidate.delete()
            }
        } catch (_: Exception) {}
    }
}

// =========================================================================
// UI COMPONENTS (WhatsApp-style View Once Badge, Bubble & Secure Viewer)
// =========================================================================

private val ViewerCloseIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ViewerClose",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val ViewerPlayIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ViewerPlay",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M8 5v14l11-7z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

/**
 * WhatsApp-style half-solid / half-dashed "1" circle icon.
 * Used in ChatMediaPreview toggle, ChatScreenMessage bubble, and Viewer header.
 */
@Composable
internal fun ViewOnceCircleIcon(
    tint: Color,
    isFilled: Boolean = false,
    showNumber: Boolean = true,
    size: Dp = 22.dp,
    numberColor: Color = tint
) {
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 1.8.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)

            if (isFilled) {
                drawCircle(
                    color = tint,
                    radius = (this.size.minDimension / 2f)
                )
            } else {
                // Right half solid arc (-90 to +90)
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
                // Left half dashed segments (90 to 270)
                val dashAngles = listOf(108f, 148f, 188f, 228f)
                for (start in dashAngles) {
                    drawArc(
                        color = tint,
                        startAngle = start,
                        sweepAngle = 22f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokePx, cap = StrokeCap.Round)
                    )
                }
            }
        }

        if (showNumber) {
            Text(
                text = "1",
                fontSize = (size.value * 0.50f).sp,
                fontWeight = FontWeight.Bold,
                color = numberColor,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
        }
    }
}

@Composable
internal fun ViewOnceBubbleContent(
    message: ChatMessage,
    isOutgoing: Boolean,
    isLastInGroup: Boolean,
    formattedTime: String,
    isSelectionMode: Boolean,
    onToggleSelect: (String) -> Unit,
    onOpenViewOnce: (String) -> Unit
) {
    val recordsMap by ChatIsolate.viewOnceRecordsFlow.collectAsState()
    val progressMap by ChatIsolate.viewOnceProgressFlow.collectAsState()

    val record = recordsMap[message.id]
    val state = record?.state ?: ViewOnceState.UNOPENED
    val isVideo = message.mediaType == ChatIsolate.MEDIA_TYPE_VIEW_ONCE_VIDEO
    val isOpened = state == ViewOnceState.OPENED
    val isBusy = state == ViewOnceState.SENDING || state == ViewOnceState.DOWNLOADING
    val transferProgress = progressMap[message.id]

    val currentOnToggleSelect by rememberUpdatedState(onToggleSelect)
    val currentOnOpenViewOnce by rememberUpdatedState(onOpenViewOnce)

    val primaryColor = if (isOutgoing) {
        if (isOpened) Color.White.copy(alpha = 0.68f) else Color.White
    } else {
        if (isOpened) {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    }

    val labelText = when {
        isOpened -> "Opened"
        isVideo -> "Video"
        else -> "Photo"
    }

    val timeColor = if (isOutgoing) {
        Color.White.copy(alpha = 0.80f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
    }

    Row(
        modifier = Modifier
            .pointerInput(message.id, isSelectionMode, isOutgoing, state) {
                detectChatTapGestures(
                    isSelectionMode = isSelectionMode,
                    onLongPress = {
                        currentOnToggleSelect(message.id)
                    },
                    onTap = {
                        if (isSelectionMode) {
                            currentOnToggleSelect(message.id)
                        } else if (!isOutgoing && state == ViewOnceState.UNOPENED) {
                            currentOnOpenViewOnce(message.id)
                        }
                    }
                )
            }
            .padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(22.dp),
            contentAlignment = Alignment.Center
        ) {
            if (isBusy) {
                if (transferProgress != null && transferProgress > 0f) {
                    CircularProgressIndicator(
                        progress = { transferProgress.coerceIn(0f, 1f) },
                        modifier = Modifier.size(20.dp),
                        color = primaryColor,
                        strokeWidth = 2.dp
                    )
                } else {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = primaryColor,
                        strokeWidth = 2.dp
                    )
                }
            } else {
                ViewOnceCircleIcon(
                    tint = primaryColor,
                    isFilled = false,
                    showNumber = !isOpened,
                    size = 21.dp
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = labelText,
            fontSize = 15.5.sp,
            fontWeight = if (isOpened) FontWeight.Normal else FontWeight.Medium,
            fontStyle = if (isOpened) FontStyle.Italic else FontStyle.Normal,
            color = primaryColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )

        if (isLastInGroup) {
            Spacer(modifier = Modifier.width(12.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = formattedTime,
                    fontSize = 11.5.sp,
                    color = timeColor,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )

                if (isOutgoing) {
                    BubbleStatusTicks(status = message.status)
                }
            }
        }
    }
}

@Composable
internal fun ViewOnceMediaViewer(
    viewer: ActiveViewOnceViewer,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    val isVideo = viewer.mediaType == ChatIsolate.MEDIA_TYPE_VIEW_ONCE_VIDEO
    var isVideoPlaying by remember(viewer.messageId) { mutableStateOf(isVideo) }
    var isVideoBuffering by remember(viewer.messageId) { mutableStateOf(isVideo) }
    var isCaptionExpanded by remember(viewer.messageId) { mutableStateOf(false) }

    val exoPlayer = remember(viewer.messageId, isVideo) {
        if (isVideo) {
            ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(Uri.fromFile(viewer.mediaFile)))
                prepare()
                playWhenReady = true
            }
        } else {
            null
        }
    }

    // Protect host Activity window with FLAG_SECURE while viewer is active
    DisposableEffect(context) {
        val activityWindow = (context as? Activity)?.window
        val hadSecureFlag = activityWindow?.let {
            (it.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        } ?: false
        activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        onDispose {
            if (activityWindow != null && !hadSecureFlag) {
                activityWindow.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isVideoPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isVideoBuffering = playbackState == Player.STATE_BUFFERING
            }

            override fun onPlayerError(error: PlaybackException) {
                isVideoPlaying = false
                isVideoBuffering = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Auto-close & wipe immediately if user switches apps or locks screen
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer?.pause()
                currentOnDismiss()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler {
        exoPlayer?.pause()
        currentOnDismiss()
    }

    Dialog(
        onDismissRequest = {
            exoPlayer?.pause()
            currentOnDismiss()
        },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        DisposableEffect(dialogView) {
            var currentParent = dialogView.parent
            var dialogWindow = (dialogView as? DialogWindowProvider)?.window
            while (dialogWindow == null && currentParent != null) {
                if (currentParent is DialogWindowProvider) {
                    dialogWindow = currentParent.window
                    break
                }
                currentParent = currentParent.parent
            }

            dialogWindow?.let { win ->
                WindowCompat.setDecorFitsSystemWindows(win, false)
                win.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                win.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                @Suppress("DEPRECATION")
                win.statusBarColor = android.graphics.Color.TRANSPARENT
                @Suppress("DEPRECATION")
                win.navigationBarColor = android.graphics.Color.TRANSPARENT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    win.isNavigationBarContrastEnforced = false
                    win.isStatusBarContrastEnforced = false
                }
                WindowCompat.getInsetsController(win, win.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }

            onDispose {}
        }

        val noCacheImageRequest = remember(viewer.mediaFile.absolutePath, isVideo) {
            if (!isVideo) {
                ImageRequest.Builder(context)
                    .data(viewer.mediaFile)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .build()
            } else {
                null
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(exoPlayer) {
                    if (exoPlayer != null) {
                        detectTapGestures(
                            onTap = {
                                if (exoPlayer.isPlaying) {
                                    exoPlayer.pause()
                                } else {
                                    exoPlayer.play()
                                }
                            }
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (isVideo && exoPlayer != null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            player = exoPlayer
                        }
                    },
                    update = { playerView ->
                        if (playerView.player != exoPlayer) {
                            playerView.player = exoPlayer
                        }
                    }
                )

                if (isVideoBuffering) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.8.dp,
                        modifier = Modifier.size(40.dp)
                    )
                }

                AnimatedVisibility(
                    visible = !isVideoPlaying && !isVideoBuffering,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .size(60.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                            .bounceClick(scaleDown = 0.94f) {
                                exoPlayer.play()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ViewerPlayIcon,
                            contentDescription = "Play",
                            tint = Color.White,
                            modifier = Modifier
                                .size(30.dp)
                                .padding(start = 2.dp)
                        )
                    }
                }
            } else if (noCacheImageRequest != null) {
                AsyncImage(
                    model = noCacheImageRequest,
                    contentDescription = "View once photo",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }

            // Top Header (Close button + View Once indicator)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.68f),
                                Color.Transparent
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .bounceClick(scaleDown = 0.94f) {
                            exoPlayer?.pause()
                            currentOnDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ViewerCloseIcon,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ViewOnceCircleIcon(
                        tint = Color.White,
                        isFilled = false,
                        showNumber = true,
                        size = 17.dp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isVideo) "View once video" else "View once photo",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }

            // Bottom Caption Overlay (shown ONLY inside this player)
            if (viewer.caption.isNotBlank()) {
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.72f),
                                    Color.Black.copy(alpha = 0.85f)
                                )
                            )
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                ) {
                    Text(
                        text = viewer.caption,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        lineHeight = 21.sp,
                        maxLines = if (isCaptionExpanded) Int.MAX_VALUE else 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (isCaptionExpanded) {
                                    Modifier
                                        .heightIn(max = 220.dp)
                                        .verticalScroll(scrollState)
                                } else {
                                    Modifier
                                }
                            )
                            .bounceClick(scaleDown = 0.98f) {
                                isCaptionExpanded = !isCaptionExpanded
                            }
                    )
                }
            }
        }
    }
}
