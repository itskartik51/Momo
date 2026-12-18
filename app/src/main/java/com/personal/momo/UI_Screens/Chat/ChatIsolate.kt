package com.personal.momo.UI_Screens.Chat

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.personal.momo.UI_Screens.Chat.Preference.PrefPlayer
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

enum class ViewOnceState { SENDING, UNOPENED, DOWNLOADING, OPENED }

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

    private const val RTDB_ROOT = "momo_chat/view_once"
    private const val TEMP_DIR_NAME = "view_once_tmp"

    // Stores only random IDs for retry cleanup & crash-leftover Opened slips (no media, keys, or captions)
    private const val CLEANUP_PREFS = "momo_isolate_cleanup_prefs"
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
    private val prefLock = Any()

    @Volatile private var isStarted = false
    @Volatile private var boundMyCode: Int = -1
    @Volatile private var isChatScreenOpen = false

    private var inboxRef: DatabaseReference? = null
    private var inboxListener: ChildEventListener? = null
    private var statusRef: DatabaseReference? = null
    private var statusListener: ChildEventListener? = null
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

    fun isViewOnceMessage(message: ChatMessage): Boolean =
        message.mediaType == MEDIA_TYPE_VIEW_ONCE_PHOTO ||
            message.mediaType == MEDIA_TYPE_VIEW_ONCE_VIDEO

    fun isViewOnceOpened(messageId: String): Boolean =
        _viewOnceRecordsFlow.value[messageId]?.state == ViewOnceState.OPENED

    fun setViewOnceArmed(armed: Boolean) { _isViewOnceArmedFlow.value = armed }
    fun resetViewOnceArmed() { _isViewOnceArmedFlow.value = false }

    private fun voRef(vararg parts: String): DatabaseReference {
        var ref = database.reference.child(RTDB_ROOT)
        for (p in parts) ref = ref.child(p)
        return ref
    }

    fun start(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext

        if (isStarted) {
            val currentCode = ChatEngine.getMySenderCode(appContext)
            if (boundMyCode != -1 && boundMyCode != currentCode) bindListeners(appContext, currentCode)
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
            bindListeners(appContext, ChatEngine.getMySenderCode(appContext))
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
        isChatScreenOpen = true
        start(appContext)

        val myCode = ChatEngine.getMySenderCode(appContext)
        synchronized(stateLock) {
            recordsMap.values
                .filter { it.senderId == myCode && it.state == ViewOnceState.OPENED }
                .forEach { updatePrefSet(appContext, KEY_SEEN_OPENED_SLIPS, "$myCode|${it.id}", add = true) }
        }
        isolateScope.launch {
            sweepTempFilesIfIdle(appContext)
            flushPendingCleanupTasks(appContext)
        }
    }

    fun onChatScreenExited(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        isChatScreenOpen = false
        closeActiveViewer(appContext)

        val myCode = ChatEngine.getMySenderCode(appContext)
        val senderOpenedIds = mutableListOf<String>()

        synchronized(stateLock) {
            val it = recordsMap.entries.iterator()
            while (it.hasNext()) {
                val rec = it.next().value
                if (rec.state == ViewOnceState.OPENED) {
                    if (rec.senderId == myCode) senderOpenedIds.add(rec.id)
                    locallyDismissedIds.add(rec.id)
                    it.remove()
                }
            }
            publishRecordsLocked()
        }

        senderOpenedIds.forEach { id ->
            updatePrefSet(appContext, KEY_SEEN_OPENED_SLIPS, "$myCode|$id", add = false)
            updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_STATUS|$myCode|$id", add = true)
        }
        isolateScope.launch {
            sweepTempFilesIfIdle(appContext)
            flushPendingCleanupTasks(appContext)
        }
    }

    fun sendViewOnceMedia(context: Context, mediaUri: Uri, mediaType: Int, caption: String = "") {
        resetViewOnceArmed()
        if (CompanionSessionStore.isGuestMode) return

        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)
        val partnerCode = ChatEngine.getPartnerSenderCode(appContext)
        val isVideo = mediaType == 2 || mediaType == MEDIA_TYPE_VIEW_ONCE_VIDEO
        val voMediaType = if (isVideo) MEDIA_TYPE_VIEW_ONCE_VIDEO else MEDIA_TYPE_VIEW_ONCE_PHOTO
        val messageId = "VO_${UUID.randomUUID()}"
        val timestamp = System.currentTimeMillis()
        val cleanCaption = caption.trim()

        // Sender RAM record stores zero caption, zero keys, zero localPath
        putRecord(ViewOnceRecord(messageId, myCode, voMediaType, timestamp, ViewOnceState.SENDING, 0))
        updateProgress(messageId, 0.05f)

        isolateScope.launch {
            var stage = "Reading"
            var rawTemp: File? = null
            var compressedTemp: File? = null
            var encryptedTemp: File? = null

            try {
                val ext = if (isVideo) "mp4" else "jpg"
                rawTemp = File(getTempDir(appContext), "RAW_${messageId}.$ext")
                val inputStream = appContext.contentResolver.openInputStream(mediaUri)
                    ?: throw IllegalArgumentException("Cannot open media stream")
                inputStream.use { input ->
                    FileOutputStream(rawTemp).use { output -> input.copyTo(output) }
                }
                if (!rawTemp.exists() || rawTemp.length() <= 0L) {
                    throw IllegalStateException("Copied media file is empty")
                }
                deleteCameraCaptureIfTemporary(appContext, mediaUri)

                // Compress with fallback to rawTemp so send never fails on compression quirk
                stage = "Compressing"
                val fileToEncrypt = try {
                    val compressed = if (isVideo) {
                        MediaCompressor.compressVideo(appContext, Uri.fromFile(rawTemp)) { p ->
                            updateProgress(messageId, (0.05f + p * 0.40f).coerceIn(0.05f, 0.45f))
                        }
                    } else {
                        updateProgress(messageId, 0.20f)
                        MediaCompressor.compressImage(appContext, rawTemp)
                    }
                    if (compressed.exists() && compressed.length() > 0L) {
                        compressedTemp = compressed
                        compressed
                    } else {
                        safeDelete(compressed)
                        rawTemp
                    }
                } catch (compEx: Exception) {
                    compEx.printStackTrace()
                    rawTemp
                }

                val finalSize = fileToEncrypt.length()
                updateProgress(messageId, 0.50f)

                stage = "Encrypting"
                val enc = MediaCrypto.encryptFile(appContext, fileToEncrypt)
                encryptedTemp = enc.encryptedFile
                safeDelete(compressedTemp); compressedTemp = null
                safeDelete(rawTemp); rawTemp = null

                stage = "Uploading"
                val upload = FirebaseMediaManager.uploadEncryptedViewOnceMedia(encryptedTemp, messageId) { p ->
                    updateProgress(messageId, (0.50f + p * 0.48f).coerceIn(0.50f, 0.98f))
                }
                safeDelete(encryptedTemp); encryptedTemp = null
                if (upload.isFailure) throw upload.exceptionOrNull() ?: IllegalStateException("Upload failed")

                stage = "Saving"
                val inboxPayload = mutableMapOf<String, Any>(
                    "id" to messageId,
                    "send" to myCode,
                    "mType" to voMediaType,
                    "cKey" to enc.base64Key,
                    "cIv" to enc.base64Iv,
                    "fSize" to finalSize,
                    "time" to timestamp
                ).apply { if (cleanCaption.isNotEmpty()) put("cap", cleanCaption) }

                val inboxResult = setRtdbValue(voRef("inbox", partnerCode.toString(), messageId), inboxPayload)
                if (inboxResult.isFailure) {
                    updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_STORAGE|$messageId", add = true)
                    flushPendingCleanupTasks(appContext)
                    throw inboxResult.exceptionOrNull() ?: IllegalStateException("Metadata delivery failed")
                }

                // Minimal sender status slip (no keys, no caption, no media)
                setRtdbValue(
                    voRef("status", myCode.toString(), messageId),
                    mapOf<String, Any>(
                        "id" to messageId,
                        "send" to myCode,
                        "mType" to voMediaType,
                        "time" to timestamp,
                        "state" to "sent",
                        "delivered" to false
                    )
                )

                synchronized(stateLock) {
                    val current = recordsMap[messageId]
                    if (current != null && !locallyDismissedIds.contains(messageId)) {
                        val nextState = if (current.state == ViewOnceState.OPENED) ViewOnceState.OPENED else ViewOnceState.UNOPENED
                        recordsMap[messageId] = current.copy(state = nextState, status = maxOf(current.status, 1))
                        publishRecordsLocked()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
                removeRecord(messageId)
                val detail = e.localizedMessage?.take(90) ?: e.javaClass.simpleName
                withContext(Dispatchers.Main) {
                    Toast.makeText(appContext, "View once failed ($stage): $detail", Toast.LENGTH_LONG).show()
                }
            } finally {
                safeDelete(rawTemp)
                safeDelete(compressedTemp)
                safeDelete(encryptedTemp)
                clearProgress(messageId)
            }
        }
    }

    fun openViewOnceMedia(context: Context, messageId: String) {
        if (CompanionSessionStore.isGuestMode) return
        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)

        val record = synchronized(stateLock) {
            val existing = recordsMap[messageId] ?: return
            if (existing.senderId == myCode || existing.state != ViewOnceState.UNOPENED) return
            recordsMap[messageId] = existing.copy(state = ViewOnceState.DOWNLOADING)
            publishRecordsLocked()
            existing
        }

        val cKey = record.cryptoKey
        val cIv = record.cryptoIv
        if (cKey.isNullOrBlank() || cIv.isNullOrBlank()) {
            removeRecord(messageId)
            return
        }

        updateProgress(messageId, 0.05f)

        isolateScope.launch {
            val tempDir = getTempDir(appContext)
            val tempEnc = File(tempDir, "ENC_${messageId}.enc")
            val ext = if (record.mediaType == MEDIA_TYPE_VIEW_ONCE_VIDEO) "mp4" else "jpg"
            val decryptedFile = File(tempDir, "VIEW_${messageId}.$ext")

            try {
                val download = FirebaseMediaManager.downloadEncryptedViewOnceMedia(messageId, tempEnc) { p ->
                    updateProgress(messageId, (0.05f + p * 0.85f).coerceIn(0.05f, 0.90f))
                }
                if (download.isFailure) {
                    val err = download.exceptionOrNull()
                    val isGone = err is StorageException && err.errorCode == StorageException.ERROR_OBJECT_NOT_FOUND
                    if (isGone) {
                        removeRecord(messageId)
                        updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_INBOX|$myCode|$messageId", add = true)
                        flushPendingCleanupTasks(appContext)
                        showToast(appContext, "This media is no longer available")
                    } else {
                        revertToUnopened(messageId)
                        showToast(appContext, "Unable to open media. Check connection.")
                    }
                    return@launch
                }

                updateProgress(messageId, 0.95f)
                MediaCrypto.decryptFile(appContext, tempEnc, cKey, cIv, decryptedFile)
                safeDelete(tempEnc)

                if (!decryptedFile.exists() || decryptedFile.length() <= 0L || !isChatScreenOpen) {
                    safeDelete(decryptedFile)
                    revertToUnopened(messageId)
                    return@launch
                }

                // Mark OPENED and strip keys + caption from RAM before opening viewer
                val viewerCaption = record.caption
                synchronized(stateLock) {
                    recordsMap[messageId]?.let { current ->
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

                _activeViewerFlow.value = ActiveViewOnceViewer(messageId, record.mediaType, decryptedFile, viewerCaption)

                updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_STORAGE|$messageId", add = true)
                updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_INBOX|$myCode|$messageId", add = true)
                updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_MARK_OPENED|${record.senderId}|$messageId", add = true)
                flushPendingCleanupTasks(appContext)
            } catch (e: Exception) {
                e.printStackTrace()
                safeDelete(decryptedFile)
                revertToUnopened(messageId)
                showToast(appContext, "Unable to open media")
            } finally {
                safeDelete(tempEnc)
                clearProgress(messageId)
            }
        }
    }

    fun closeActiveViewer(context: Context) {
        val current = _activeViewerFlow.value
        _activeViewerFlow.value = null
        safeDelete(current?.mediaFile)
        val appContext = context.applicationContext
        isolateScope.launch { sweepTempFilesIfIdle(appContext) }
    }

    fun unsendViewOnceMessages(context: Context, messageIds: Set<String>) {
        if (CompanionSessionStore.isGuestMode || messageIds.isEmpty()) return
        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)
        val partnerCode = ChatEngine.getPartnerSenderCode(appContext)

        val validIds = mutableListOf<String>()
        synchronized(stateLock) {
            for (id in messageIds) {
                val rec = recordsMap[id] ?: continue
                if (rec.senderId == myCode && rec.state != ViewOnceState.OPENED) {
                    validIds.add(id)
                    locallyDismissedIds.add(id)
                    recordsMap.remove(id)
                }
            }
            if (validIds.isNotEmpty()) publishRecordsLocked()
        }
        if (validIds.isEmpty()) return

        for (id in validIds) {
            updatePrefSet(appContext, KEY_SEEN_OPENED_SLIPS, "$myCode|$id", add = false)
            updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_STORAGE|$id", add = true)
            updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_INBOX|$partnerCode|$id", add = true)
            updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_STATUS|$myCode|$id", add = true)
        }
        isolateScope.launch { flushPendingCleanupTasks(appContext) }
    }

    fun deleteViewOnceMessagesForMe(context: Context, messageIds: Set<String>) {
        if (CompanionSessionStore.isGuestMode || messageIds.isEmpty()) return
        val appContext = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(appContext)

        val senderIds = mutableListOf<String>()
        val receiverUnopenedIds = mutableListOf<String>()

        synchronized(stateLock) {
            var changed = false
            for (id in messageIds) {
                val rec = recordsMap.remove(id) ?: continue
                changed = true
                locallyDismissedIds.add(id)
                if (rec.senderId == myCode) senderIds.add(id)
                else if (rec.state != ViewOnceState.OPENED) receiverUnopenedIds.add(id)
            }
            if (changed) publishRecordsLocked()
        }

        for (id in senderIds) {
            updatePrefSet(appContext, KEY_SEEN_OPENED_SLIPS, "$myCode|$id", add = false)
            updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_STATUS|$myCode|$id", add = true)
        }
        for (id in receiverUnopenedIds) {
            updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_STORAGE|$id", add = true)
            updatePrefSet(appContext, KEY_PENDING_TASKS, "$TASK_DELETE_INBOX|$myCode|$id", add = true)
        }
        if (senderIds.isNotEmpty() || receiverUnopenedIds.isNotEmpty()) {
            isolateScope.launch { flushPendingCleanupTasks(appContext) }
        }
    }

    @Synchronized
    private fun bindListeners(context: Context, myCode: Int) {
        inboxListener?.let { inboxRef?.removeEventListener(it) }
        statusListener?.let { statusRef?.removeEventListener(it) }
        boundMyCode = myCode
        val partnerCode = if (myCode == 1) 2 else 1

        val inRef = voRef("inbox", myCode.toString())
        val inListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) =
                handleIncomingInboxSnapshot(context, myCode, partnerCode, snapshot)
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) =
                handleIncomingInboxSnapshot(context, myCode, partnerCode, snapshot)
            override fun onChildRemoved(snapshot: DataSnapshot) {
                val id = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
                synchronized(stateLock) {
                    val existing = recordsMap[id]
                    if (existing != null && existing.senderId != myCode && existing.state != ViewOnceState.OPENED) {
                        recordsMap.remove(id)
                        publishRecordsLocked()
                    }
                }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        inboxRef = inRef; inboxListener = inListener
        inRef.addChildEventListener(inListener)

        val stRef = voRef("status", myCode.toString())
        val stListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) =
                handleSenderStatusSnapshot(context, myCode, snapshot)
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) =
                handleSenderStatusSnapshot(context, myCode, snapshot)
            override fun onChildRemoved(snapshot: DataSnapshot) {
                val id = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
                synchronized(stateLock) {
                    val existing = recordsMap[id]
                    if (existing != null && existing.senderId == myCode && existing.state != ViewOnceState.SENDING) {
                        recordsMap.remove(id)
                        publishRecordsLocked()
                    }
                }
            }
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        statusRef = stRef; statusListener = stListener
        stRef.addChildEventListener(stListener)
    }

    private fun attachReconnectListener(context: Context) {
        if (connectedListener != null) return
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.getValue(Boolean::class.java) == true) {
                    isolateScope.launch { flushPendingCleanupTasks(context) }
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        connectedListener = listener
        database.getReference(".info/connected").addValueEventListener(listener)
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

        val shouldNotify: Boolean
        synchronized(stateLock) {
            val existing = recordsMap[messageId]
            if (existing?.state == ViewOnceState.OPENED || existing?.state == ViewOnceState.DOWNLOADING) return
            shouldNotify = existing == null && notifiedIncomingIds.add(messageId)
            recordsMap[messageId] = ViewOnceRecord(
                id = messageId,
                senderId = senderCode,
                mediaType = snapshot.child("mType").getValue(Long::class.java)?.toInt() ?: MEDIA_TYPE_VIEW_ONCE_PHOTO,
                timestamp = snapshot.child("time").getValue(Long::class.java) ?: System.currentTimeMillis(),
                state = ViewOnceState.UNOPENED,
                status = 2,
                cryptoKey = snapshot.child("cKey").getValue(String::class.java),
                cryptoIv = snapshot.child("cIv").getValue(String::class.java),
                caption = snapshot.child("cap").getValue(String::class.java) ?: "",
                fileSize = snapshot.child("fSize").getValue(Long::class.java) ?: 0L
            )
            publishRecordsLocked()
        }

        voRef("status", senderCode.toString(), messageId).addListenerForSingleValueEvent(
            object : ValueEventListener {
                override fun onDataChange(slip: DataSnapshot) {
                    if (slip.exists() && slip.child("delivered").getValue(Boolean::class.java) != true) {
                        slip.ref.child("delivered").setValue(true)
                    }
                }
                override fun onCancelled(error: DatabaseError) {}
            }
        )

        if (shouldNotify && !ChatEngine.isChatScreenActive()) {
            ChatNotificationManager.onIncomingMessage(context, myCode)
        }
    }

    private fun handleSenderStatusSnapshot(context: Context, myCode: Int, snapshot: DataSnapshot) {
        val messageId = snapshot.child("id").getValue(String::class.java) ?: snapshot.key ?: return
        if (locallyDismissedIds.contains(messageId)) return

        val isOpened = (snapshot.child("state").getValue(String::class.java) ?: "sent").equals("opened", ignoreCase = true)
        if (isOpened && isPrefSetContains(context, KEY_PENDING_TASKS, "$TASK_DELETE_STATUS|$myCode|$messageId")) return

        val delivered = snapshot.child("delivered").getValue(Boolean::class.java) ?: false
        val targetState = if (isOpened) ViewOnceState.OPENED else ViewOnceState.UNOPENED
        val targetStatus = when {
            isOpened -> 3
            delivered -> 2
            else -> 1
        }

        synchronized(stateLock) {
            if (recordsMap[messageId]?.state == ViewOnceState.SENDING && !isOpened) return
            recordsMap[messageId] = ViewOnceRecord(
                id = messageId,
                senderId = myCode,
                mediaType = snapshot.child("mType").getValue(Long::class.java)?.toInt() ?: MEDIA_TYPE_VIEW_ONCE_PHOTO,
                timestamp = snapshot.child("time").getValue(Long::class.java) ?: System.currentTimeMillis(),
                state = targetState,
                status = targetStatus
            )
            publishRecordsLocked()
        }

        if (isOpened && isChatScreenOpen) {
            updatePrefSet(context, KEY_SEEN_OPENED_SLIPS, "$myCode|$messageId", add = true)
        }
    }

    private fun putRecord(record: ViewOnceRecord) = synchronized(stateLock) {
        recordsMap[record.id] = record
        publishRecordsLocked()
    }

    private fun removeRecord(messageId: String) = synchronized(stateLock) {
        if (recordsMap.remove(messageId) != null) publishRecordsLocked()
    }

    private fun revertToUnopened(messageId: String) = synchronized(stateLock) {
        recordsMap[messageId]?.takeIf { it.state == ViewOnceState.DOWNLOADING }?.let {
            recordsMap[messageId] = it.copy(state = ViewOnceState.UNOPENED)
            publishRecordsLocked()
        }
    }

    private fun clearRamState() = synchronized(stateLock) {
        recordsMap.clear()
        locallyDismissedIds.clear()
        notifiedIncomingIds.clear()
        publishRecordsLocked()
    }

    private fun publishRecordsLocked() {
        val snapshotMap = LinkedHashMap(recordsMap)
        _viewOnceRecordsFlow.value = snapshotMap
        _viewOnceMessagesFlow.value = snapshotMap.values
            .sortedBy { it.timestamp }
            .map { ChatMessage(it.id, it.senderId, "", it.timestamp, it.status, mediaType = it.mediaType, fileSize = it.fileSize) }
    }

    private fun updateProgress(messageId: String, progress: Float) {
        _viewOnceProgressFlow.value = _viewOnceProgressFlow.value + (messageId to progress.coerceIn(0f, 1f))
    }

    private fun clearProgress(messageId: String) {
        _viewOnceProgressFlow.value = _viewOnceProgressFlow.value - messageId
    }

    // --- Persistent Retry Queue ("Parchi") & Temp Cleanup ---

    private fun getCleanupPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(CLEANUP_PREFS, Context.MODE_PRIVATE)

    private fun updatePrefSet(context: Context, key: String, token: String, add: Boolean) {
        val prefs = getCleanupPrefs(context)
        synchronized(prefLock) {
            val updated = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
            if (if (add) updated.add(token) else updated.remove(token)) {
                prefs.edit().putStringSet(key, updated).apply()
            }
        }
    }

    private fun isPrefSetContains(context: Context, key: String, token: String): Boolean =
        synchronized(prefLock) { getCleanupPrefs(context).getStringSet(key, emptySet())?.contains(token) == true }

    private fun promoteCrashLeftoverSeenSlips(context: Context) {
        val leftovers = synchronized(prefLock) {
            val prefs = getCleanupPrefs(context)
            val saved = prefs.getStringSet(KEY_SEEN_OPENED_SLIPS, emptySet())?.toSet() ?: emptySet()
            if (saved.isNotEmpty()) prefs.edit().remove(KEY_SEEN_OPENED_SLIPS).apply()
            saved
        }
        leftovers.forEach { token ->
            val parts = token.split("|")
            if (parts.size == 2) {
                locallyDismissedIds.add(parts[1])
                updatePrefSet(context, KEY_PENDING_TASKS, "$TASK_DELETE_STATUS|${parts[0]}|${parts[1]}", add = true)
            }
        }
    }

    private suspend fun flushPendingCleanupTasks(context: Context) {
        if (CompanionSessionStore.isGuestMode) return
        cleanupMutex.withLock {
            val tasks = synchronized(prefLock) {
                getCleanupPrefs(context).getStringSet(KEY_PENDING_TASKS, emptySet())?.toList() ?: emptyList()
            }
            for (token in tasks) {
                if (executeCleanupTask(token)) {
                    updatePrefSet(context, KEY_PENDING_TASKS, token, add = false)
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
                val id = parts.getOrNull(2) ?: return true
                removeRtdbValue(voRef("inbox", userCode, id))
            }
            TASK_DELETE_STATUS -> {
                val userCode = parts.getOrNull(1) ?: return true
                val id = parts.getOrNull(2) ?: return true
                removeRtdbValue(voRef("status", userCode, id))
            }
            TASK_MARK_OPENED -> {
                val senderCode = parts.getOrNull(1) ?: return true
                val id = parts.getOrNull(2) ?: return true
                markSenderSlipOpenedIfExists(senderCode, id)
            }
            else -> true
        }
    }

    private suspend fun setRtdbValue(ref: DatabaseReference, value: Any): Result<Boolean> =
        suspendCancellableCoroutine { cont ->
            ref.setValue(value)
                .addOnSuccessListener { if (cont.isActive) cont.resume(Result.success(true)) }
                .addOnFailureListener { e -> if (cont.isActive) cont.resume(Result.failure(e)) }
        }

    private suspend fun removeRtdbValue(ref: DatabaseReference): Boolean =
        suspendCancellableCoroutine { cont ->
            ref.removeValue()
                .addOnSuccessListener { if (cont.isActive) cont.resume(true) }
                .addOnFailureListener { if (cont.isActive) cont.resume(false) }
        }

    private suspend fun markSenderSlipOpenedIfExists(senderCode: String, messageId: String): Boolean =
        suspendCancellableCoroutine { cont ->
            val slipRef = voRef("status", senderCode, messageId)
            slipRef.addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    if (!snapshot.exists()) {
                        if (cont.isActive) cont.resume(true)
                        return
                    }
                    slipRef.updateChildren(mapOf<String, Any>("state" to "opened", "delivered" to true))
                        .addOnSuccessListener { if (cont.isActive) cont.resume(true) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(false) }
                }
                override fun onCancelled(error: DatabaseError) {
                    if (cont.isActive) cont.resume(false)
                }
            })
        }

    private fun getTempDir(context: Context): File =
        File(context.applicationContext.cacheDir, TEMP_DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun sweepTempFilesIfIdle(context: Context) {
        val activeFilePath = _activeViewerFlow.value?.mediaFile?.absolutePath
        val activeIds = _viewOnceProgressFlow.value.keys
        runCatching {
            getTempDir(context).listFiles()?.forEach { file ->
                if (file.absolutePath != activeFilePath && activeIds.none { file.name.contains(it) }) {
                    runCatching { file.delete() }
                }
            }
        }
    }

    private fun safeDelete(file: File?) {
        if (file != null) runCatching { if (file.exists()) file.delete() }
    }

    private fun deleteCameraCaptureIfTemporary(context: Context, uri: Uri) {
        runCatching {
            val cameraDir = File(context.cacheDir, "camera_captures")
            val lastSeg = uri.lastPathSegment ?: return
            val candidate = File(cameraDir, lastSeg)
            if (candidate.exists() && candidate.canonicalPath.startsWith(cameraDir.canonicalPath)) {
                candidate.delete()
            }
        }
    }

    private suspend fun showToast(context: Context, msg: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }
}

// =========================================================================
// COMPACT UI HOOKS (reuses MessageBubbleRow, MessageTimestampRow & PrefPlayer)
// =========================================================================

@Composable
internal fun ViewOnceCircleIcon(
    tint: Color,
    isFilled: Boolean = false,
    showNumber: Boolean = true,
    size: Dp = 22.dp,
    numberColor: Color = tint
) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 1.8.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)
            if (isFilled) {
                drawCircle(color = tint, radius = this.size.minDimension / 2f)
            } else {
                drawArc(tint, -90f, 180f, false, topLeft, arcSize, style = Stroke(strokePx, cap = StrokeCap.Round))
                for (start in listOf(108f, 148f, 188f, 228f)) {
                    drawArc(tint, start, 22f, false, topLeft, arcSize, style = Stroke(strokePx, cap = StrokeCap.Round))
                }
            }
        }
        if (showNumber) {
            Text(
                text = "1",
                fontSize = (size.value * 0.50f).sp,
                fontWeight = FontWeight.Bold,
                color = numberColor,
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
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

    val state = recordsMap[message.id]?.state ?: ViewOnceState.UNOPENED
    val isVideo = message.mediaType == ChatIsolate.MEDIA_TYPE_VIEW_ONCE_VIDEO
    val isOpened = state == ViewOnceState.OPENED
    val isBusy = state == ViewOnceState.SENDING || state == ViewOnceState.DOWNLOADING
    val transferProgress = progressMap[message.id]

    val currentOnToggleSelect by rememberUpdatedState(onToggleSelect)
    val currentOnOpenViewOnce by rememberUpdatedState(onOpenViewOnce)

    val primaryColor = if (isOutgoing) {
        if (isOpened) Color.White.copy(alpha = 0.68f) else Color.White
    } else {
        if (isOpened) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.68f)
        else MaterialTheme.colorScheme.onSurface
    }

    val labelText = when {
        isOpened -> "Opened"
        isVideo -> "Video"
        else -> "Photo"
    }

    Row(
        modifier = Modifier
            .pointerInput(message.id, isSelectionMode, isOutgoing, state) {
                detectChatTapGestures(
                    isSelectionMode = isSelectionMode,
                    onLongPress = { currentOnToggleSelect(message.id) },
                    onTap = {
                        if (isSelectionMode) currentOnToggleSelect(message.id)
                        else if (!isOutgoing && state == ViewOnceState.UNOPENED) currentOnOpenViewOnce(message.id)
                    }
                )
            }
            .padding(start = 13.dp, end = if (isLastInGroup) 12.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.size(22.dp), contentAlignment = Alignment.Center) {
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
                    ViewOnceCircleIcon(tint = primaryColor, isFilled = false, showNumber = !isOpened, size = 21.dp)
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
                style = TextStyle(platformStyle = PlatformTextStyle(includeFontPadding = false))
            )
        }

        if (isLastInGroup) {
            Spacer(modifier = Modifier.width(8.dp))
            MessageTimestampRow(
                formattedTime = formattedTime,
                isOutgoing = isOutgoing,
                status = message.status,
                modifier = Modifier
                    .align(Alignment.Bottom)
                    .padding(bottom = 6.5.dp)
            )
        }
    }
}

@Composable
internal fun ViewOnceMediaViewer(
    viewer: ActiveViewOnceViewer,
    onDismiss: () -> Unit
) {
    PrefPlayer(
        mediaFile = viewer.mediaFile,
        isVideo = viewer.mediaType == ChatIsolate.MEDIA_TYPE_VIEW_ONCE_VIDEO,
        caption = viewer.caption,
        isViewOnce = true,
        onDismiss = onDismiss
    )
}
