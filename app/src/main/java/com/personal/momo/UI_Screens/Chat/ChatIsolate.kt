package com.personal.momo.UI_Screens.Chat

import android.content.Context
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.google.firebase.database.MutableData
import com.google.firebase.database.Transaction
import com.google.firebase.database.ValueEventListener
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Companion.CompanionSessionStore
import com.personal.momo.UI_Screens.Chat.Media.MediaCompressor
import com.personal.momo.UI_Screens.Chat.Media.MediaCrypto
import com.personal.momo.UI_Screens.Chat.Preference.ChatNotificationManager
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.math.abs

internal data class ViewOnceViewerSession(
    val messageId: String,
    val localFile: File,
    val isVideo: Boolean,
    val caption: String
)

private data class ViewOnceRecord(
    val id: String,
    val senderId: Int,
    val mediaType: Int,
    val timestamp: Long,
    val status: Int,
    val state: String,
    val fileId: String? = null,
    val cryptoKey: String? = null,
    val cryptoIv: String? = null,
    val caption: String = "",
    val fileSize: Long = 0L
)

object ChatIsolate {
    const val MEDIA_TYPE_VIEW_ONCE_PHOTO = 4
    const val MEDIA_TYPE_VIEW_ONCE_VIDEO = 5
    const val MEDIA_TYPE_VIEW_ONCE_OPENED = 6

    private const val VIEW_ONCE_ID_PREFIX = "VO_"
    private const val RTDB_VIEW_ONCE_ROOT = "momo_chat/view_once"
    private const val STORAGE_VIEW_ONCE_FOLDER = "chat_view_once"
    private const val TEMP_DIR_NAME = "view_once_tmp"

    private const val STATE_SENDING = "SENDING"
    private const val STATE_UNOPENED = "UNOPENED"
    private const val STATE_OPENED = "OPENED"

    private const val PREFS_CLEANUP = "momo_view_once_cleanup_prefs"
    private const val KEY_PENDING_TASKS = "pending_cleanup_tasks"
    private const val KEY_DEFERRED_OPENED = "deferred_opened_cleanup"
    private const val KEY_TRACKED_TEMP_FILES = "tracked_temp_files"

    private const val TASK_STORAGE_DEL = "STORAGE_DEL|"
    private const val TASK_RTDB_DEL = "RTDB_DEL|"
    private const val TASK_RTDB_OPEN = "RTDB_OPEN|"

    private val isolateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database: FirebaseDatabase by lazy { FirebaseDatabase.getInstance() }
    private val storageRef by lazy { FirebaseStorage.getInstance().reference.child(STORAGE_VIEW_ONCE_FOLDER) }

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var isStarted = false

    @Volatile
    private var boundMyCode: Int = -1

    @Volatile
    private var isChatScreenOpen = false

    @Volatile
    private var isProcessingCleanupQueue = false

    private var viewOnceRef: DatabaseReference? = null
    private var viewOnceListener: ChildEventListener? = null
    private var connectedRef: DatabaseReference? = null
    private var connectedListener: ValueEventListener? = null

    private val recordsMap = ConcurrentHashMap<String, ViewOnceRecord>()
    private val notifiedIds = ConcurrentHashMap.newKeySet<String>()
    private val seenOpenedIdsInSession = ConcurrentHashMap.newKeySet<String>()
    private val activeOpeningIds = ConcurrentHashMap.newKeySet<String>()

    private val _isViewOnceArmedFlow = MutableStateFlow(false)
    val isViewOnceArmedFlow: StateFlow<Boolean> = _isViewOnceArmedFlow.asStateFlow()

    private val _viewOnceChatMessagesFlow = MutableStateFlow<List<ChatMessage>>(emptyList())
    val viewOnceChatMessagesFlow: StateFlow<List<ChatMessage>> = _viewOnceChatMessagesFlow.asStateFlow()

    private val _transferProgressFlow = MutableStateFlow>(emptyMap())
    val transferProgressFlow: StateFlow> = _transferProgressFlow.asStateFlow()

    private val _activeViewerFlow = MutableStateFlow<ViewOnceViewerSession?>(null)
    internal val activeViewerFlow: StateFlow<ViewOnceViewerSession?> = _activeViewerFlow.asStateFlow()

    fun isViewOnceMessage(message: ChatMessage): Boolean {
        return message.mediaType in MEDIA_TYPE_VIEW_ONCE_PHOTO..MEDIA_TYPE_VIEW_ONCE_OPENED ||
            message.id.startsWith(VIEW_ONCE_ID_PREFIX)
    }

    fun isViewOnceOpened(message: ChatMessage): Boolean {
        return message.mediaType == MEDIA_TYPE_VIEW_ONCE_OPENED
    }

    fun isViewOnceId(messageId: String): Boolean {
        return messageId.startsWith(VIEW_ONCE_ID_PREFIX) || recordsMap.containsKey(messageId)
    }

    fun toggleViewOnceArmed() {
        _isViewOnceArmedFlow.value = !_isViewOnceArmedFlow.value
    }

    fun resetViewOnceArmed() {
        _isViewOnceArmedFlow.value = false
    }

    fun consumeViewOnceArmed(): Boolean {
        val armed = _isViewOnceArmedFlow.value
        _isViewOnceArmedFlow.value = false
        return armed
    }

    fun start(context: Context) {
        if (CompanionSessionStore.isGuestMode) return

        val appContext = context.applicationContext
        appContextRef = appContext

        if (isStarted) {
            val currentCode = ChatEngine.getMySenderCode(appContext)
            if (boundMyCode != -1 && boundMyCode != currentCode) {
                bindViewOnceListener(appContext, currentCode)
            }
            isolateScope.launch {
                processPendingCleanupQueue(appContext)
            }
            return
        }
        isStarted = true

        isolateScope.launch {
            sweepAllLocalTempFiles(appContext)
            promoteDeferredOpenedToCleanupQueue(appContext)
            processPendingCleanupQueue(appContext)

            val initialCode = ChatEngine.getMySenderCode(appContext)
            bindViewOnceListener(appContext, initialCode)
            attachReconnectCleaner(appContext)

            CacheManager.appUserIdFlow.collect { userId ->
                val newCode = if (userId.equals("Momo", ignoreCase = true)) 2 else 1
                if (boundMyCode != newCode) {
                    recordsMap.clear()
                    seenOpenedIdsInSession.clear()
                    publishMessages()
                    bindViewOnceListener(appContext, newCode)
                }
            }
        }
    }

    fun onChatScreenEntered(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        appContextRef = appContext
        isChatScreenOpen = true

        if (!isStarted) {
            start(appContext)
        }

        val myCode = ChatEngine.getMySenderCode(appContext)
        val currentlyOpened = recordsMap.values.filter { it.state == STATE_OPENED }
        for (rec in currentlyOpened) {
            seenOpenedIdsInSession.add(rec.id)
            if (rec.senderId == myCode) {
                addDeferredOpenedCleanup(appContext, "$myCode/${rec.id}")
            }
        }

        isolateScope.launch {
            processPendingCleanupQueue(appContext)
        }
    }

    fun onChatScreenExited(context: Context) {
        val appContext = context.applicationContext
        isChatScreenOpen = false

        closeActiveViewer(appContext)

        if (CompanionSessionStore.isGuestMode) return

        val myCode = ChatEngine.getMySenderCode(appContext)
        val openedRecords = recordsMap.values.filter { it.state == STATE_OPENED }
        val rtdbPathsToDelete = mutableSetOf<String>()

        for (rec in openedRecords) {
            recordsMap.remove(rec.id)
            if (rec.senderId == myCode) {
                rtdbPathsToDelete.add("$myCode/${rec.id}")
            }
        }

        for (seenId in seenOpenedIdsInSession) {
            val rec = recordsMap[seenId]
            if (rec != null && rec.state == STATE_OPENED) {
                recordsMap.remove(seenId)
            }
        }
        seenOpenedIdsInSession.clear()
        publishMessages()

        isolateScope.launch {
            sweepAllLocalTempFiles(appContext)
            val deferred = consumeAllDeferredOpenedCleanups(appContext)
            rtdbPathsToDelete.addAll(deferred)
            if (rtdbPathsToDelete.isNotEmpty()) {
                enqueueCleanupTasks(
                    appContext,
                    rtdbPathsToDelete.map { "$TASK_RTDB_DEL$it" }
                )
            }
            processPendingCleanupQueue(appContext)
        }
    }

    fun sendViewOnceMedia(
        context: Context,
        mediaUri: Uri,
        mediaType: Int,
        caption: String = ""
    ) {
        if (CompanionSessionStore.isGuestMode) return
        if (mediaType != 1 && mediaType != 2) return

        val appContext = context.applicationContext
        appContextRef = appContext
        if (!isStarted) start(appContext)

        val myCode = ChatEngine.getMySenderCode(appContext)
        val partnerCode = ChatEngine.getPartnerSenderCode(appContext)
        val isVideo = mediaType == 2
        val voMediaType = if (isVideo) MEDIA_TYPE_VIEW_ONCE_VIDEO else MEDIA_TYPE_VIEW_ONCE_PHOTO
        val messageId = "${VIEW_ONCE_ID_PREFIX}${UUID.randomUUID()}"
        val fileId = "${VIEW_ONCE_ID_PREFIX}${UUID.randomUUID()}"
        val timestamp = System.currentTimeMillis()
        val cleanCaption = caption.trim()

        val sendingRecord = ViewOnceRecord(
            id = messageId,
            senderId = myCode,
            mediaType = voMediaType,
            timestamp = timestamp,
            status = 0,
            state = STATE_SENDING,
            fileId = fileId
        )
        recordsMap[messageId] = sendingRecord
        publishMessages()

        isolateScope.launch {
            var rawTempFile: File? = null
            var compressedTempFile: File? = null
            var encryptedTempFile: File? = null

            try {
                val tempDir = getTempDir(appContext)
                val ext = if (isVideo) "mp4" else "jpg"
                val rawFile = File(tempDir, "SEND_RAW_${fileId}.$ext")
                rawTempFile = rawFile
                trackTempFile(appContext, rawFile)

                appContext.contentResolver.openInputStream(mediaUri)?.use { input ->
                    FileOutputStream(rawFile).use { output ->
                        input.copyTo(output)
                    }
                } ?: throw IllegalArgumentException("Cannot open stream for view once URI")

                val fileToEncrypt = try {
                    if (isVideo) {
                        updateTransferProgress(messageId, "Compressing", 0f)
                        val comp = MediaCompressor.compressVideo(appContext, Uri.fromFile(rawFile)) { p ->
                            updateTransferProgress(messageId, "Compressing", p)
                        }
                        if (comp.exists() && comp.length() > 0L) {
                            compressedTempFile = comp
                            trackTempFile(appContext, comp)
                            safeDeleteAndUntrack(appContext, rawFile)
                            rawTempFile = null
                            comp
                        } else {
                            rawFile
                        }
                    } else {
                        updateTransferProgress(messageId, "Compressing", 0.2f)
                        val comp = MediaCompressor.compressImage(appContext, rawFile)
                        updateTransferProgress(messageId, "Compressing", 1f)
                        if (comp.exists() && comp.length() > 0L) {
                            compressedTempFile = comp
                            trackTempFile(appContext, comp)
                            safeDeleteAndUntrack(appContext, rawFile)
                            rawTempFile = null
                            comp
                        } else {
                            rawFile
                        }
                    }
                } catch (_: Exception) {
                    rawFile
                }

                val finalFileSize = fileToEncrypt.length()
                val encResult = MediaCrypto.encryptFile(appContext, fileToEncrypt)
                encryptedTempFile = encResult.encryptedFile
                trackTempFile(appContext, encResult.encryptedFile)

                safeDeleteAndUntrack(appContext, fileToEncrypt)
                if (fileToEncrypt == rawTempFile) rawTempFile = null
                if (fileToEncrypt == compressedTempFile) compressedTempFile = null

                updateTransferProgress(messageId, "Sending", 0f)
                val uploadResult = uploadEncryptedViewOnceBlob(
                    encryptedFile = encResult.encryptedFile,
                    fileId = fileId
                ) { p ->
                    updateTransferProgress(messageId, "Sending", p)
                }

                safeDeleteAndUntrack(appContext, encResult.encryptedFile)
                encryptedTempFile = null

                if (uploadResult.isFailure) {
                    recordsMap.remove(messageId)
                    publishMessages()
                    withContext(Dispatchers.Main) {
                        Toast.makeText(appContext, "Failed to send view once media", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                updateTransferProgress(messageId, "Sending", 1f)
                delay(140L)

                val receiverPayload = mutableMapOf<String, Any>(
                    "id" to messageId,
                    "send" to myCode,
                    "mType" to voMediaType,
                    "fId" to fileId,
                    "cKey" to encResult.base64Key,
                    "cIv" to encResult.base64Iv,
                    "fSize" to finalFileSize,
                    "time" to timestamp,
                    "state" to STATE_UNOPENED
                )
                if (cleanCaption.isNotEmpty()) {
                    receiverPayload["cap"] = cleanCaption
                }

                val senderSlipPayload = mapOf<String, Any>(
                    "id" to messageId,
                    "send" to myCode,
                    "mType" to voMediaType,
                    "fId" to fileId,
                    "time" to timestamp,
                    "state" to STATE_UNOPENED,
                    "status" to 1
                )

                val multiPathUpdates = mapOf<String, Any>(
                    "$partnerCode/$messageId" to receiverPayload,
                    "$myCode/$messageId" to senderSlipPayload
                )

                val dbWriteSuccess = writeMultiPathUpdates(multiPathUpdates)
                if (dbWriteSuccess) {
                    recordsMap[messageId] = sendingRecord.copy(
                        status = 1,
                        state = STATE_UNOPENED
                    )
                    publishMessages()
                } else {
                    enqueueCleanupTasks(appContext, listOf("$TASK_STORAGE_DEL$fileId"))
                    recordsMap.remove(messageId)
                    publishMessages()
                    processPendingCleanupQueue(appContext)
                    withContext(Dispatchers.Main) {
                        Toast.makeText(appContext, "Failed to send view once media", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                recordsMap.remove(messageId)
                publishMessages()
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, "Failed to send view once media", Toast.LENGTH_SHORT).show()
                }
            } finally {
                safeDeleteAndUntrack(appContext, rawTempFile)
                safeDeleteAndUntrack(appContext, compressedTempFile)
                safeDeleteAndUntrack(appContext, encryptedTempFile)
                clearTransferProgress(messageId)
            }
        }
    }

    fun openViewOnceMedia(context: Context, messageId: String) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        appContextRef = appContext

        val myCode = ChatEngine.getMySenderCode(appContext)
        val record = recordsMap[messageId] ?: return

        if (record.senderId == myCode || record.state != STATE_UNOPENED) return
        if (!activeOpeningIds.add(messageId)) return

        val fileId = record.fileId
        val cryptoKey = record.cryptoKey
        val cryptoIv = record.cryptoIv
        if (fileId.isNullOrBlank() || cryptoKey.isNullOrBlank() || cryptoIv.isNullOrBlank()) {
            activeOpeningIds.remove(messageId)
            return
        }

        val isVideo = record.mediaType == MEDIA_TYPE_VIEW_ONCE_VIDEO
        val ext = if (isVideo) "mp4" else "jpg"

        isolateScope.launch {
            val tempDir = getTempDir(appContext)
            val encTempFile = File(tempDir, "DL_ENC_${fileId}.enc")
            val decTempFile = File(tempDir, "VIEW_DEC_${fileId}.$ext")

            try {
                trackTempFile(appContext, encTempFile)
                updateTransferProgress(messageId, "Opening", 0f)

                val downloadResult = downloadEncryptedViewOnceBlob(
                    fileId = fileId,
                    targetFile = encTempFile
                ) { p ->
                    updateTransferProgress(messageId, "Opening", p)
                }

                if (downloadResult.isFailure || !encTempFile.exists() || encTempFile.length() <= 0L) {
                    safeDeleteAndUntrack(appContext, encTempFile)
                    val err = downloadResult.exceptionOrNull()
                    val isMissing = isObjectNotFoundError(err)
                    if (isMissing) {
                        recordsMap.remove(messageId)
                        publishMessages()
                        enqueueCleanupTasks(appContext, listOf("$TASK_RTDB_DEL$myCode/$messageId"))
                        processPendingCleanupQueue(appContext)
                    }
                    withContext(Dispatchers.Main) {
                        val msg = if (isMissing) "Media is no longer available" else "Unable to open. Check connection."
                        Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }

                trackTempFile(appContext, decTempFile)
                MediaCrypto.decryptFile(
                    context = appContext,
                    encryptedFile = encTempFile,
                    base64Key = cryptoKey,
                    base64Iv = cryptoIv,
                    destinationFile = decTempFile
                )
                safeDeleteAndUntrack(appContext, encTempFile)

                if (!decTempFile.exists() || decTempFile.length() <= 0L) {
                    safeDeleteAndUntrack(appContext, decTempFile)
                    return@launch
                }

                // Media decrypted and ready: immediately strip metadata from RAM & queue permanent server wipe
                val openedCaption = record.caption
                recordsMap[messageId] = record.copy(
                    mediaType = MEDIA_TYPE_VIEW_ONCE_OPENED,
                    state = STATE_OPENED,
                    status = 3,
                    fileId = null,
                    cryptoKey = null,
                    cryptoIv = null,
                    caption = "",
                    fileSize = 0L
                )
                seenOpenedIdsInSession.add(messageId)
                publishMessages()

                val cleanupTasks = listOf(
                    "$TASK_STORAGE_DEL$fileId",
                    "$TASK_RTDB_DEL$myCode/$messageId",
                    "$TASK_RTDB_OPEN${record.senderId}/$messageId"
                )
                enqueueCleanupTasks(appContext, cleanupTasks)

                isolateScope.launch {
                    processPendingCleanupQueue(appContext)
                }

                if (isChatScreenOpen) {
                    _activeViewerFlow.value = ViewOnceViewerSession(
                        messageId = messageId,
                        localFile = decTempFile,
                        isVideo = isVideo,
                        caption = openedCaption
                    )
                } else {
                    safeDeleteAndUntrack(appContext, decTempFile)
                    recordsMap.remove(messageId)
                    publishMessages()
                }
            } catch (e: Exception) {
                e.printStackTrace()
                safeDeleteAndUntrack(appContext, encTempFile)
                safeDeleteAndUntrack(appContext, decTempFile)
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, "Unable to open media", Toast.LENGTH_SHORT).show()
                }
            } finally {
                clearTransferProgress(messageId)
                activeOpeningIds.remove(messageId)
            }
        }
    }

    fun closeActiveViewer(context: Context) {
        val currentSession = _activeViewerFlow.value
        _activeViewerFlow.value = null
        val appContext = context.applicationContext

        isolateScope.launch {
            if (currentSession != null) {
                safeDeleteAndUntrack(appContext, currentSession.localFile)
            }
            sweepAllLocalTempFiles(appContext)
        }
    }

    fun unsendViewOnceMessages(context: Context, messageIds: Set<String>) {
        if (CompanionSessionStore.isGuestMode || messageIds.isEmpty()) return
        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)
        val partnerCode = ChatEngine.getPartnerSenderCode(appContext)

        val tasks = mutableListOf<String>()
        for (id in messageIds) {
            val rec = recordsMap.remove(id)
            seenOpenedIdsInSession.remove(id)
            removeDeferredOpenedCleanup(appContext, "$myCode/$id")

            if (rec != null && rec.senderId == myCode && rec.state != STATE_OPENED) {
                if (!rec.fileId.isNullOrBlank()) {
                    tasks.add("$TASK_STORAGE_DEL${rec.fileId}")
                }
                tasks.add("$TASK_RTDB_DEL$myCode/$id")
                tasks.add("$TASK_RTDB_DEL$partnerCode/$id")
            } else {
                tasks.add("$TASK_RTDB_DEL$myCode/$id")
            }
        }
        publishMessages()

        isolateScope.launch {
            if (tasks.isNotEmpty()) {
                enqueueCleanupTasks(appContext, tasks)
                processPendingCleanupQueue(appContext)
            }
        }
    }

    fun deleteViewOnceForMe(context: Context, messageIds: Set<String>) {
        if (CompanionSessionStore.isGuestMode || messageIds.isEmpty()) return
        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)

        val tasks = mutableListOf<String>()
        for (id in messageIds) {
            val rec = recordsMap.remove(id)
            seenOpenedIdsInSession.remove(id)
            removeDeferredOpenedCleanup(appContext, "$myCode/$id")

            if (rec == null) {
                tasks.add("$TASK_RTDB_DEL$myCode/$id")
            } else if (rec.senderId == myCode) {
                // Sender deleted for self: remove only sender slip; receiver keeps unopened media
                tasks.add("$TASK_RTDB_DEL$myCode/$id")
            } else {
                // Receiver deleted: if unopened, also wipe encrypted blob so nothing stays orphaned on Firebase
                if (rec.state == STATE_UNOPENED && !rec.fileId.isNullOrBlank()) {
                    tasks.add("$TASK_STORAGE_DEL${rec.fileId}")
                }
                tasks.add("$TASK_RTDB_DEL$myCode/$id")
            }
        }
        publishMessages()

        isolateScope.launch {
            if (tasks.isNotEmpty()) {
                enqueueCleanupTasks(appContext, tasks)
                processPendingCleanupQueue(appContext)
            }
        }
    }

    @Synchronized
    private fun bindViewOnceListener(context: Context, myCode: Int) {
        detachViewOnceListener()
        boundMyCode = myCode

        val ref = database.reference
            .child(RTDB_VIEW_ONCE_ROOT)
            .child(myCode.toString())

        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                handleRemoteSnapshot(context, myCode, snapshot, isNewAddition = true)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                handleRemoteSnapshot(context, myCode, snapshot, isNewAddition = false)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                val id = snapshot.key ?: return
                val existing = recordsMap[id]
                // Keep receiver's local RAM "Opened" card visible until they exit ChatScreen
                if (existing != null && existing.senderId != myCode && existing.state == STATE_OPENED && isChatScreenOpen) {
                    return
                }
                if (recordsMap.remove(id) != null) {
                    seenOpenedIdsInSession.remove(id)
                    publishMessages()
                }
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }

        viewOnceRef = ref
        viewOnceListener = listener
        ref.addChildEventListener(listener)
    }

    @Synchronized
    private fun detachViewOnceListener() {
        viewOnceListener?.let { viewOnceRef?.removeEventListener(it) }
        viewOnceListener = null
        viewOnceRef = null
    }

    private fun handleRemoteSnapshot(
        context: Context,
        myCode: Int,
        snapshot: DataSnapshot,
        isNewAddition: Boolean
    ) {
        val id = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return

        // Never resurrect an item that is already queued for deletion in our retry parchi
        if (isRtdbPathQueuedForDeletion(context, "$myCode/$id")) {
            isolateScope.launch { processPendingCleanupQueue(context) }
            return
        }

        val senderId = snapshot.child("send").getValue(Long::class.java)?.toInt() ?: return
        val rawMediaType = snapshot.child("mType").getValue(Long::class.java)?.toInt() ?: MEDIA_TYPE_VIEW_ONCE_PHOTO
        val timestamp = snapshot.child("time").getValue(Long::class.java) ?: System.currentTimeMillis()
        val state = snapshot.child("state").getValue(String::class.java) ?: STATE_UNOPENED
        val status = snapshot.child("status").getValue(Long::class.java)?.toInt() ?: if (state == STATE_OPENED) 3 else 1
        val fileId = snapshot.child("fId").getValue(String::class.java)
        val cryptoKey = snapshot.child("cKey").getValue(String::class.java)
        val cryptoIv = snapshot.child("cIv").getValue(String::class.java)
        val caption = snapshot.child("cap").getValue(String::class.java).orEmpty()
        val fileSize = snapshot.child("fSize").getValue(Long::class.java) ?: 0L

        val effectiveMediaType = if (state == STATE_OPENED) MEDIA_TYPE_VIEW_ONCE_OPENED else rawMediaType

        val record = ViewOnceRecord(
            id = id,
            senderId = senderId,
            mediaType = effectiveMediaType,
            timestamp = timestamp,
            status = status,
            state = state,
            fileId = if (state == STATE_OPENED) null else fileId,
            cryptoKey = if (state == STATE_OPENED || senderId == myCode) null else cryptoKey,
            cryptoIv = if (state == STATE_OPENED || senderId == myCode) null else cryptoIv,
            caption = if (state == STATE_OPENED || senderId == myCode) "" else caption,
            fileSize = if (state == STATE_OPENED) 0L else fileSize
        )

        recordsMap[id] = record
        publishMessages()

        if (senderId == myCode && state == STATE_OPENED && isChatScreenOpen) {
            seenOpenedIdsInSession.add(id)
            addDeferredOpenedCleanup(context, "$myCode/$id")
        }

        if (senderId != myCode && state == STATE_UNOPENED && isNewAddition) {
            markSenderSlipDelivered(senderId, id)
            if (!ChatEngine.isChatScreenActive() && notifiedIds.add(id)) {
                ChatNotificationManager.onIncomingMessage(context, myCode)
            }
        }
    }

    private fun markSenderSlipDelivered(senderCode: Int, messageId: String) {
        val slipRef = database.reference
            .child(RTDB_VIEW_ONCE_ROOT)
            .child(senderCode.toString())
            .child(messageId)

        slipRef.runTransaction(object : Transaction.Handler {
            override fun doTransaction(currentData: MutableData): Transaction.Result {
                if (currentData.value == null) {
                    return Transaction.abort()
                }
                val currentStatus = (currentData.child("status").value as? Long)?.toInt() ?: 1
                if (currentStatus < 2) {
                    currentData.child("status").value = 2
                }
                return Transaction.success(currentData)
            }

            override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {}
        })
    }

    private fun attachReconnectCleaner(context: Context) {
        val ref = database.getReference(".info/connected")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val isConnected = snapshot.getValue(Boolean::class.java) ?: false
                if (isConnected) {
                    isolateScope.launch {
                        processPendingCleanupQueue(context)
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        connectedRef = ref
        connectedListener = listener
        ref.addValueEventListener(listener)
    }

    private fun publishMessages() {
        val list = recordsMap.values
            .sortedBy { it.timestamp }
            .map { rec ->
                ChatMessage(
                    id = rec.id,
                    senderId = rec.senderId,
                    text = "",
                    timestamp = rec.timestamp,
                    status = rec.status,
                    mediaType = rec.mediaType,
                    fileId = rec.fileId,
                    fileSize = rec.fileSize
                )
            }
        _viewOnceChatMessagesFlow.value = list
    }

    private fun updateTransferProgress(messageId: String, stage: String, progress: Float) {
        _transferProgressFlow.value = _transferProgressFlow.value + (messageId to MediaTransferProgress(stage, progress))
    }

    private fun clearTransferProgress(messageId: String) {
        _transferProgressFlow.value = _transferProgressFlow.value - messageId
    }

    // ==================== PERSISTENT RETRY-PARCHI CLEANUP ENGINE ====================

    private fun getCleanupPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_CLEANUP, Context.MODE_PRIVATE)

    @Synchronized
    private fun enqueueCleanupTasks(context: Context, newTasks: List<String>) {
        if (newTasks.isEmpty()) return
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_PENDING_TASKS, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.addAll(newTasks)
        prefs.edit().putStringSet(KEY_PENDING_TASKS, current).apply()
    }

    @Synchronized
    private fun removeCleanupTask(context: Context, task: String) {
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_PENDING_TASKS, emptySet())?.toMutableSet() ?: return
        if (current.remove(task)) {
            prefs.edit().putStringSet(KEY_PENDING_TASKS, current).apply()
        }
    }

    @Synchronized
    private fun getPendingCleanupTasks(context: Context): List<String> {
        val prefs = getCleanupPrefs(context)
        return prefs.getStringSet(KEY_PENDING_TASKS, emptySet())?.toList() ?: emptyList()
    }

    @Synchronized
    private fun isRtdbPathQueuedForDeletion(context: Context, path: String): Boolean {
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_PENDING_TASKS, emptySet()) ?: return false
        return current.contains("$TASK_RTDB_DEL$path")
    }

    @Synchronized
    private fun addDeferredOpenedCleanup(context: Context, rtdbPath: String) {
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_DEFERRED_OPENED, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (current.add(rtdbPath)) {
            prefs.edit().putStringSet(KEY_DEFERRED_OPENED, current).apply()
        }
    }

    @Synchronized
    private fun removeDeferredOpenedCleanup(context: Context, rtdbPath: String) {
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_DEFERRED_OPENED, emptySet())?.toMutableSet() ?: return
        if (current.remove(rtdbPath)) {
            prefs.edit().putStringSet(KEY_DEFERRED_OPENED, current).apply()
        }
    }

    @Synchronized
    private fun consumeAllDeferredOpenedCleanups(context: Context): Set<String> {
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_DEFERRED_OPENED, emptySet())?.toSet() ?: emptySet()
        if (current.isNotEmpty()) {
            prefs.edit().remove(KEY_DEFERRED_OPENED).apply()
        }
        return current
    }

    @Synchronized
    private fun promoteDeferredOpenedToCleanupQueue(context: Context) {
        val deferred = consumeAllDeferredOpenedCleanups(context)
        if (deferred.isNotEmpty()) {
            enqueueCleanupTasks(context, deferred.map { "$TASK_RTDB_DEL$it" })
        }
    }

    private suspend fun processPendingCleanupQueue(context: Context) {
        if (isProcessingCleanupQueue) return
        isProcessingCleanupQueue = true
        try {
            val tasks = getPendingCleanupTasks(context)
            for (task in tasks) {
                val done = when {
                    task.startsWith(TASK_STORAGE_DEL) -> {
                        val fileId = task.removePrefix(TASK_STORAGE_DEL)
                        deleteStorageBlobSuspend(fileId)
                    }
                    task.startsWith(TASK_RTDB_DEL) -> {
                        val path = task.removePrefix(TASK_RTDB_DEL)
                        deleteRtdbPathSuspend(path)
                    }
                    task.startsWith(TASK_RTDB_OPEN) -> {
                        val path = task.removePrefix(TASK_RTDB_OPEN)
                        markSenderSlipOpenedSuspend(path)
                    }
                    else -> true
                }

                if (done) {
                    removeCleanupTask(context, task)
                }
            }
        } finally {
            isProcessingCleanupQueue = false
        }
    }

    // ==================== LOCAL PRIVATE TEMP FILE MANAGER ====================

    private fun getTempDir(context: Context): File {
        return File(context.applicationContext.cacheDir, TEMP_DIR_NAME).apply {
            if (!exists()) mkdirs()
        }
    }

    @Synchronized
    private fun trackTempFile(context: Context, file: File) {
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_TRACKED_TEMP_FILES, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (current.add(file.absolutePath)) {
            prefs.edit().putStringSet(KEY_TRACKED_TEMP_FILES, current).apply()
        }
    }

    @Synchronized
    private fun untrackTempFile(context: Context, file: File) {
        val prefs = getCleanupPrefs(context)
        val current = prefs.getStringSet(KEY_TRACKED_TEMP_FILES, emptySet())?.toMutableSet() ?: return
        if (current.remove(file.absolutePath)) {
            prefs.edit().putStringSet(KEY_TRACKED_TEMP_FILES, current).apply()
        }
    }

    private fun safeDeleteAndUntrack(context: Context, file: File?) {
        if (file == null) return
        try {
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {}
        untrackTempFile(context, file)
    }

    private fun sweepAllLocalTempFiles(context: Context) {
        val activePath = _activeViewerFlow.value?.localFile?.absolutePath
        try {
            val dir = File(context.applicationContext.cacheDir, TEMP_DIR_NAME)
            if (dir.exists()) {
                dir.listFiles()?.forEach { file ->
                    if (file.absolutePath != activePath) {
                        runCatching { file.delete() }
                    }
                }
            }
        } catch (_: Exception) {}

        synchronized(this) {
            val prefs = getCleanupPrefs(context)
            val tracked = prefs.getStringSet(KEY_TRACKED_TEMP_FILES, emptySet())?.toSet() ?: emptySet()
            val remaining = mutableSetOf<String>()
            for (path in tracked) {
                if (path == activePath) {
                    remaining.add(path)
                } else {
                    val f = File(path)
                    if (f.exists()) {
                        runCatching { f.delete() }
                    }
                    if (f.exists()) {
                        remaining.add(path)
                    }
                }
            }
            prefs.edit().putStringSet(KEY_TRACKED_TEMP_FILES, remaining).apply()
        }
    }

    // ==================== FIREBASE STORAGE & RTDB SUSPEND HELPERS ====================

    private suspend fun uploadEncryptedViewOnceBlob(
        encryptedFile: File,
        fileId: String,
        onProgress: ((Float) -> Unit)? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!encryptedFile.exists() || encryptedFile.length() == 0L) {
            return@withContext Result.failure(IllegalArgumentException("Encrypted file missing"))
        }
        val fileRef = storageRef.child("$fileId.enc")
        val uploadTask = fileRef.putFile(Uri.fromFile(encryptedFile))

        suspendCancellableCoroutine { continuation ->
            uploadTask.addOnProgressListener { snap ->
                val total = snap.totalByteCount
                if (total > 0L) {
                    onProgress?.invoke((snap.bytesTransferred.toFloat() / total).coerceIn(0f, 1f))
                }
            }
            uploadTask.addOnSuccessListener {
                if (continuation.isActive) continuation.resume(Result.success(fileId))
            }
            uploadTask.addOnFailureListener { ex ->
                if (continuation.isActive) continuation.resume(Result.failure(ex))
            }
            continuation.invokeOnCancellation {
                uploadTask.cancel()
            }
        }
    }

    private suspend fun downloadEncryptedViewOnceBlob(
        fileId: String,
        targetFile: File,
        onProgress: ((Float) -> Unit)? = null
    ): Result<File> = withContext(Dispatchers.IO) {
        val fileRef = storageRef.child("$fileId.enc")
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }
        val downloadTask = fileRef.getFile(targetFile)

        suspendCancellableCoroutine { continuation ->
            downloadTask.addOnProgressListener { snap ->
                val total = snap.totalByteCount
                if (total > 0L) {
                    onProgress?.invoke((snap.bytesTransferred.toFloat() / total).coerceIn(0f, 1f))
                }
            }
            downloadTask.addOnSuccessListener {
                if (continuation.isActive) continuation.resume(Result.success(targetFile))
            }
            downloadTask.addOnFailureListener { ex ->
                if (targetFile.exists()) runCatching { targetFile.delete() }
                if (continuation.isActive) continuation.resume(Result.failure(ex))
            }
            continuation.invokeOnCancellation {
                downloadTask.cancel()
                if (targetFile.exists()) runCatching { targetFile.delete() }
            }
        }
    }

    private suspend fun deleteStorageBlobSuspend(fileId: String): Boolean = withContext(Dispatchers.IO) {
        if (fileId.isBlank()) return@withContext true
        val fileRef = storageRef.child("$fileId.enc")
        suspendCancellableCoroutine { continuation ->
            fileRef.delete()
                .addOnSuccessListener {
                    if (continuation.isActive) continuation.resume(true)
                }
                .addOnFailureListener { ex ->
                    val alreadyGone = isObjectNotFoundError(ex)
                    if (continuation.isActive) continuation.resume(alreadyGone)
                }
        }
    }

    private suspend fun writeMultiPathUpdates(updates: Map<String, Any>): Boolean = withContext(Dispatchers.IO) {
        val rootRef = database.reference.child(RTDB_VIEW_ONCE_ROOT)
        suspendCancellableCoroutine { continuation ->
            rootRef.updateChildren(updates)
                .addOnSuccessListener {
                    if (continuation.isActive) continuation.resume(true)
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume(false)
                }
        }
    }

    private suspend fun deleteRtdbPathSuspend(relativePath: String): Boolean = withContext(Dispatchers.IO) {
        if (relativePath.isBlank()) return@withContext true
        val ref = database.reference.child(RTDB_VIEW_ONCE_ROOT).child(relativePath)
        suspendCancellableCoroutine { continuation ->
            ref.removeValue()
                .addOnSuccessListener {
                    if (continuation.isActive) continuation.resume(true)
                }
                .addOnFailureListener {
                    if (continuation.isActive) continuation.resume(false)
                }
        }
    }

    private suspend fun markSenderSlipOpenedSuspend(relativePath: String): Boolean = withContext(Dispatchers.IO) {
        if (relativePath.isBlank()) return@withContext true
        val ref = database.reference.child(RTDB_VIEW_ONCE_ROOT).child(relativePath)
        suspendCancellableCoroutine { continuation ->
            ref.runTransaction(object : Transaction.Handler {
                override fun doTransaction(currentData: MutableData): Transaction.Result {
                    if (currentData.value == null) {
                        // Sender already deleted/unsent their slip -> abort so it never reappears
                        return Transaction.abort()
                    }
                    currentData.child("state").value = STATE_OPENED
                    currentData.child("status").value = 3
                    currentData.child("fId").value = null
                    return Transaction.success(currentData)
                }

                override fun onComplete(error: DatabaseError?, committed: Boolean, currentData: DataSnapshot?) {
                    if (continuation.isActive) {
                        continuation.resume(error == null)
                    }
                }
            })
        }
    }

    private fun isObjectNotFoundError(error: Throwable?): Boolean {
        if (error is StorageException && error.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND) {
            return true
        }
        val msg = error?.message.orEmpty()
        return msg.contains("Object does not exist", ignoreCase = true) ||
            msg.contains("Not Found", ignoreCase = true)
    }
}

// ==================== WHATSAPP-STYLE VIEW ONCE UI COMPONENTS ====================

private val ViewerCloseBackIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ViewerCloseBack",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"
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

@Composable
internal fun ViewOnceCircleIcon(
    isOpened: Boolean,
    isArmedFilled: Boolean = false,
    tint: Color = Color.White,
    size: Dp = 20.dp
) {
    Box(
        modifier = Modifier
            .size(size)
            .then(
                if (isArmedFilled) {
                    Modifier
                        .clip(CircleShape)
                        .background(MomoPrimaryGradient)
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!isArmedFilled) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeWidthPx = 1.7.dp.toPx()
                val halfStroke = strokeWidthPx / 2f
                val diameter = (this.size.minDimension - strokeWidthPx).coerceAtLeast(1f)
                val topLeft = Offset(halfStroke, halfStroke)
                val arcSize = Size(diameter, diameter)
                val dashEffect = PathEffect.dashPathEffect(
                    floatArrayOf(2.6.dp.toPx(), 2.4.dp.toPx()),
                    0f
                )

                if (isOpened) {
                    drawArc(
                        color = tint,
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(
                            width = strokeWidthPx,
                            cap = StrokeCap.Round,
                            pathEffect = dashEffect
                        )
                    )
                } else {
                    // Left half solid arc + Right half dashed arc (classic WhatsApp View Once icon)
                    drawArc(
                        color = tint,
                        startAngle = 90f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(
                            width = strokeWidthPx,
                            cap = StrokeCap.Round
                        )
                    )
                    drawArc(
                        color = tint,
                        startAngle = 276f,
                        sweepAngle = 168f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(
                            width = strokeWidthPx,
                            cap = StrokeCap.Round,
                            pathEffect = dashEffect
                        )
                    )
                }
            }
        }

        if (!isOpened) {
            Text(
                text = "1",
                fontSize = (size.value * 0.56f).sp,
                fontWeight = FontWeight.Bold,
                color = if (isArmedFilled) Color.White else tint,
                textAlign = TextAlign.Center,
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
    onOpenViewOnce: () -> Unit
) {
    val progressMap by ChatIsolate.transferProgressFlow.collectAsState()
    val transferProgress = progressMap[message.id]

    val isOpened = message.mediaType == ChatIsolate.MEDIA_TYPE_VIEW_ONCE_OPENED
    val isVideo = message.mediaType == ChatIsolate.MEDIA_TYPE_VIEW_ONCE_VIDEO
    val canTapToOpen = !isOutgoing && !isOpened && transferProgress == null

    val currentOnToggleSelect by rememberUpdatedState(onToggleSelect)
    val currentOnOpenViewOnce by rememberUpdatedState(onOpenViewOnce)

    var isPressed by remember { mutableStateOf(false) }
    val pressScale by animateFloatAsState(
        targetValue = if (!isSelectionMode && canTapToOpen && isPressed) 0.96f else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "viewOnceBubblePressScale"
    )

    val primaryTint = if (isOutgoing) {
        if (isOpened) Color.White.copy(alpha = 0.72f) else Color.White
    } else {
        if (isOpened) {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
        } else {
            MaterialTheme.colorScheme.onSurface
        }
    }

    val labelText = when {
        isOpened -> "Opened"
        transferProgress != null && transferProgress.stage == "Compressing" -> "Preparing..."
        transferProgress != null && transferProgress.stage == "Sending" -> "Sending..."
        transferProgress != null && transferProgress.stage == "Opening" -> "Opening..."
        isVideo -> "Video"
        else -> "Photo"
    }

    Row(
        modifier = Modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .pointerInput(message.id, isSelectionMode, canTapToOpen) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    if (!isSelectionMode && canTapToOpen) {
                        isPressed = true
                    }
                    try {
                        val upOrCancel = try {
                            withTimeout(viewConfiguration.longPressTimeoutMillis) {
                                waitForUpOrCancellation()
                            }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            isPressed = false
                            currentOnToggleSelect(message.id)
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                            return@awaitEachGesture
                        }

                        if (upOrCancel != null) {
                            upOrCancel.consume()
                            if (isSelectionMode) {
                                currentOnToggleSelect(message.id)
                            } else if (canTapToOpen) {
                                currentOnOpenViewOnce()
                            }
                        }
                    } finally {
                        isPressed = false
                    }
                }
            }
            .padding(start = 13.dp, end = 12.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (transferProgress != null) {
            Box(
                modifier = Modifier.size(20.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { transferProgress.progress.coerceIn(0.08f, 1f) },
                    modifier = Modifier.size(18.dp),
                    color = primaryTint,
                    trackColor = primaryTint.copy(alpha = 0.24f),
                    strokeWidth = 2.dp
                )
            }
        } else {
            ViewOnceCircleIcon(
                isOpened = isOpened,
                isArmedFilled = false,
                tint = primaryTint,
                size = 20.dp
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = labelText,
            fontSize = 15.5.sp,
            fontWeight = if (isOpened) FontWeight.Normal else FontWeight.Medium,
            fontStyle = if (isOpened) FontStyle.Italic else FontStyle.Normal,
            color = primaryTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )

        if (isLastInGroup) {
            Spacer(modifier = Modifier.width(12.dp))
            MessageTimestampRow(
                formattedTime = formattedTime,
                isOutgoing = isOutgoing,
                status = message.status
            )
        }
    }
}

@Composable
internal fun ChatIsolateViewerHost(
    partnerDisplayName: String
) {
    val context = LocalContext.current
    val activeSession by ChatIsolate.activeViewerFlow.collectAsState()

    val session = activeSession ?: return
    ViewOnceMediaViewerDialog(
        session = session,
        senderDisplayName = partnerDisplayName,
        onDismiss = {
            ChatIsolate.closeActiveViewer(context)
        }
    )
}

@Composable
private fun ViewOnceMediaViewerDialog(
    session: ViewOnceViewerSession,
    senderDisplayName: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isVideoPlaying by remember(session.messageId) { mutableStateOf(session.isVideo) }
    var isVideoBuffering by remember(session.messageId) { mutableStateOf(session.isVideo) }
    var dragOffsetY by remember(session.messageId) { mutableFloatStateOf(0f) }

    val exoPlayer = remember(session.messageId, session.isVideo) {
        if (session.isVideo) {
            ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
                setMediaItem(MediaItem.fromUri(Uri.fromFile(session.localFile)))
                prepare()
            }
        } else {
            null
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) return@DisposableEffect onDispose {}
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

    // Immediately close & wipe decrypted media if user leaves app, switches tasks, or locks screen
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer?.pause()
                onDismiss()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler {
        exoPlayer?.pause()
        onDismiss()
    }

    val topGradient = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Black.copy(alpha = 0.72f),
                Color.Black.copy(alpha = 0.28f),
                Color.Transparent
            )
        )
    }

    val bottomGradient = remember {
        Brush.verticalGradient(
            colors = listOf(
                Color.Transparent,
                Color.Black.copy(alpha = 0.62f),
                Color.Black.copy(alpha = 0.84f)
            )
        )
    }

    Dialog(
        onDismissRequest = {
            exoPlayer?.pause()
            onDismiss()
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
                // Block screenshots, screen recording, and Recents thumbnail while View Once is open
                win.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                WindowCompat.setDecorFitsSystemWindows(win, false)
                win.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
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

            onDispose {
                dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .graphicsLayer {
                    translationY = dragOffsetY
                }
                .pointerInput(session.messageId, exoPlayer) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var isVerticalDrag = false
                        var totalY = 0f

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break

                            val deltaY = change.position.y - down.position.y
                            val deltaX = change.position.x - down.position.x

                            if (abs(deltaY) > 22f && abs(deltaY) > abs(deltaX)) {
                                isVerticalDrag = true
                                totalY = deltaY
                                dragOffsetY = deltaY
                                change.consume()
                            }
                        }

                        if (isVerticalDrag) {
                            if (abs(totalY) > 130.dp.toPx()) {
                                exoPlayer?.pause()
                                onDismiss()
                            } else {
                                dragOffsetY = 0f
                            }
                        } else if (!down.isConsumed && exoPlayer != null) {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                            } else {
                                exoPlayer.play()
                            }
                        }
                    }
                }
        ) {
            if (session.isVideo && exoPlayer != null) {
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
                    update = { view ->
                        if (view.player != exoPlayer) {
                            view.player = exoPlayer
                        }
                    }
                )

                if (isVideoBuffering) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.8.dp,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(40.dp)
                    )
                }

                AnimatedVisibility(
                    visible = !isVideoPlaying && !isVideoBuffering,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape)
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
            } else {
                val noCacheRequest = remember(session.localFile.absolutePath) {
                    ImageRequest.Builder(context)
                        .data(session.localFile)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .build()
                }
                AsyncImage(
                    model = noCacheRequest,
                    contentDescription = "View once photo",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }

            // Top bar: Back arrow + Sender Name + View Once badge (no save/share actions)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(topGradient)
                    .statusBarsPadding()
                    .padding(start = 10.dp, end = 16.dp, top = 10.dp, bottom = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .bounceClick(scaleDown = 0.92f) {
                            exoPlayer?.pause()
                            onDismiss()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ViewerCloseBackIcon,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = senderDisplayName,
                        fontSize = 16.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "View once",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.72f),
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }

                ViewOnceCircleIcon(
                    isOpened = false,
                    isArmedFilled = false,
                    tint = Color.White.copy(alpha = 0.90f),
                    size = 22.dp
                )
            }

            // Caption shown ONLY inside the player
            if (session.caption.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(bottomGradient)
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = session.caption,
                        fontSize = 15.5.sp,
                        lineHeight = 21.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }
        }
    }
}
