package com.personal.momo.UI_Screens.Chat

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Call.CallManager
import com.personal.momo.UI_Screens.Chat.Preference.ChatSearchTopHeader
import com.personal.momo.UI_Screens.Chat.Preference.ChatWallpaperBackground
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefPlayer
import com.personal.momo.UI_Screens.Chat.Preference.PrefPlayerUpdate
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefSearchManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefWallpaperManager
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

private val DatePillBackgroundColor = Color(0xFF1B1C24).copy(alpha = 0.90f)

private val ScrollToBottomDoubleChevronIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ScrollToBottomDoubleChevron",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M7.41 6.59L12 11.17l4.59-4.58L18 8l-6 6-6-6 1.41-1.41zM7.41 12.59L12 17.17l4.59-4.58L18 14l-6 6-6-6 1.41-1.41z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

@Composable
fun ChatScreen(
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val currentUserId by CacheManager.appUserIdFlow.collectAsState()
    val fallbackAvatarUrl by CacheManager.avatarUrlFlow.collectAsState()

    val isMomo = currentUserId.equals("Momo", ignoreCase = true)
    val myCode = if (isMomo) 2 else 1

    val dynamicPartnerName by PrefNameManager.partnerDisplayNameFlow.collectAsState()
    val partnerDisplayName = dynamicPartnerName.ifBlank { if (isMomo) "Kanu" else "Momo" }

    val partnerChatAvatar by PrefProfileManager.partnerAvatarUrlFlow.collectAsState()
    val effectiveAvatarUrl = partnerChatAvatar.ifBlank { fallbackAvatarUrl }
    val myAvatarUrl by PrefProfileManager.myAvatarUrlFlow.collectAsState()

    val myStatuses by StatusEngine.myStatusesFlow.collectAsState()
    val partnerStatuses by StatusEngine.partnerStatusesFlow.collectAsState()
    val allActiveStatusIds = remember(myStatuses, partnerStatuses) {
        (myStatuses + partnerStatuses).flatMap { st ->
            val prefixed = if (st.id.startsWith("STATUS_")) st.id else "STATUS_${st.id}"
            listOf(st.id, prefixed)
        }.toSet()
    }

    val partnerPresence by ChatEngine.partnerPresenceFlow.collectAsState()
    val messagesList by ChatRepository.messagesFlow.collectAsState()
    val reversedMessages = remember(messagesList) { messagesList.asReversed() }
    val messageMap = remember(messagesList) { messagesList.associateBy { it.id } }
    val unreadIncomingCount = remember(messagesList, myCode) {
        messagesList.count { it.senderId != myCode && it.status < 3 }
    }

    // Direct Call / VC Permission Launcher for Top Header Icons
    var pendingHeaderCallAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val callPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (audioGranted) {
            pendingHeaderCallAction?.invoke()
        }
        pendingHeaderCallAction = null
    }

    fun launchHeaderCall(isVideo: Boolean) {
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasCamera = !isVideo || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        val startAction = {
            ChatEngine.setTyping(context, false)
            CallManager.startCall(
                context = context,
                callType = if (isVideo) "video" else "audio"
            )
        }

        if (hasAudio && hasCamera) {
            startAction()
        } else {
            pendingHeaderCallAction = startAction
            val permsToRequest = buildList {
                if (!hasAudio) add(Manifest.permission.RECORD_AUDIO)
                if (isVideo && !hasCamera) add(Manifest.permission.CAMERA)
            }.toTypedArray()
            callPermissionsLauncher.launch(permsToRequest)
        }
    }

    // Track initial history IDs synchronously so frame-0 entry animation triggers on live new messages
    val initialKnownIds = remember {
        messagesList.mapTo(mutableSetOf()) { it.id }
    }
    var hasCapturedBaseline by remember {
        mutableStateOf(messagesList.isNotEmpty())
    }
    var completedEntryAnimationIds by remember {
        mutableStateOf(emptySet<String>())
    }

    if (!hasCapturedBaseline && messagesList.isNotEmpty()) {
        initialKnownIds.addAll(messagesList.map { it.id })
        hasCapturedBaseline = true
    }

    LaunchedEffect(Unit) {
        if (!hasCapturedBaseline) {
            delay(200L)
            hasCapturedBaseline = true
        }
    }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    val showScrollToBottomButton by remember {
        derivedStateOf {
            reversedMessages.isNotEmpty() && listState.firstVisibleItemIndex >= 2
        }
    }

    var inputTextFieldValue by remember { mutableStateOf(TextFieldValue("")) }
    var replyingToMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessage?>(null) }

    // Synchronous height-compensation state for zero-jitter keyboard <-> emoji switching
    val rootHeightPrefKey = remember(configuration.orientation, configuration.screenHeightDp) {
        "root_height_px_${configuration.orientation}_${configuration.screenHeightDp}"
    }
    var maxRootHeightPx by remember(rootHeightPrefKey) {
        val sp = context.getSharedPreferences("momo_keyboard_prefs", Context.MODE_PRIVATE)
        mutableIntStateOf(sp.getInt(rootHeightPrefKey, 0))
    }
    var isKeyboardVisibleState by remember { mutableStateOf(false) }

    var isEmojiPickerOpen by rememberSaveable { mutableStateOf(false) }
    var isWaitingForImeToShow by remember { mutableStateOf(false) }
    var isWaitingForImeToHide by remember { mutableStateOf(false) }
    var cachedKeyboardHeightDp by remember {
        mutableFloatStateOf(KeyboardHeightHelper.getCachedKeyboardHeight(context))
    }

    var reactingMessageId by rememberSaveable { mutableStateOf<String?>(null) }
    var viewingReactionsMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var showScheduledMessagesDialog by rememberSaveable { mutableStateOf(false) }

    var isSearchMode by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var currentMatchIndex by rememberSaveable { mutableIntStateOf(0) }
    val searchEvalResult = remember(reversedMessages, searchQuery) {
        PrefSearchManager.evaluateSearch(reversedMessages, searchQuery)
    }
    val matchingMessageIds = searchEvalResult.matchingMessageIds

    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    var highlightTimerJob by remember { mutableStateOf<Job?>(null) }

    var selectedMessageIds by remember { mutableStateOf(setOf<String>()) }
    val isSelectionMode = selectedMessageIds.isNotEmpty()

    val selectedMessages = remember(selectedMessageIds, messagesList) {
        messagesList.filter { it.id in selectedMessageIds }
    }
    val canEdit = remember(selectedMessages, myCode) {
        selectedMessages.size == 1 &&
            selectedMessages.first().senderId == myCode &&
            selectedMessages.first().mediaType == 0
    }
    val canUnsend = remember(selectedMessages, myCode) {
        selectedMessages.isNotEmpty() && selectedMessages.all { it.senderId == myCode }
    }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var showFullScreenAvatar by remember { mutableStateOf(false) }
    var viewingSingleStatus by remember { mutableStateOf<StatusItem?>(null) }

    var tempCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }

    val imeBottom = WindowInsets.ime.getBottom(density)
    val navBarsBottom = WindowInsets.navigationBars.getBottom(density)

    LaunchedEffect(isWaitingForImeToShow) {
        if (isWaitingForImeToShow) {
            delay(550L)
            if (isWaitingForImeToShow) {
                isEmojiPickerOpen = false
                isWaitingForImeToShow = false
            }
        }
    }

    LaunchedEffect(isWaitingForImeToHide) {
        if (isWaitingForImeToHide) {
            delay(550L)
            if (isWaitingForImeToHide) {
                isWaitingForImeToHide = false
            }
        }
    }

    fun closeEmojiPickerImmediately() {
        isWaitingForImeToShow = false
        isWaitingForImeToHide = false
        isEmojiPickerOpen = false
    }

    fun scrollToAndHighlightMessage(targetMessageId: String, forceScrollEvenIfVisible: Boolean = false) {
        val targetIndex = reversedMessages.indexOfFirst { it.id == targetMessageId }
        if (targetIndex >= 0) {
            val listItemIndex = targetIndex + 1
            val isAlreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == listItemIndex }

            if (forceScrollEvenIfVisible || !isAlreadyVisible) {
                coroutineScope.launch {
                    val viewportHeight = listState.layoutInfo.viewportSize.height
                    val centerOffset = -(viewportHeight / 2 - with(density) { 36.dp.roundToPx() })
                    listState.animateScrollToItem(
                        index = listItemIndex,
                        scrollOffset = centerOffset
                    )
                }
            }

            highlightTimerJob?.cancel()
            highlightedMessageId = targetMessageId
            highlightTimerJob = coroutineScope.launch {
                delay(900L)
                if (highlightedMessageId == targetMessageId) {
                    highlightedMessageId = null
                }
            }
        }
    }

    fun exitSearchMode() {
        isSearchMode = false
        searchQuery = ""
        currentMatchIndex = 0
        highlightTimerJob?.cancel()
        highlightedMessageId = null
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    val stickyTopDateLabel by remember(reversedMessages, density) {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val visibleItems = layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty() || reversedMessages.isEmpty()) {
                null
            } else {
                val viewportTop = layoutInfo.viewportEndOffset
                val topZonePx = with(density) { 52.dp.roundToPx() }
                val pillHeightPx = with(density) { 38.dp.roundToPx() }

                val reachesTopOfScreen = visibleItems.any { it.offset + it.size >= viewportTop - topZonePx }
                if (!reachesTopOfScreen) {
                    null
                } else {
                    val hasInlinePillAtTop = visibleItems.any { itemInfo ->
                        val msgIdx = itemInfo.index - 1
                        val msg = if (msgIdx >= 0) reversedMessages.getOrNull(msgIdx) else null
                        val olderMsg = if (msgIdx >= 0) reversedMessages.getOrNull(msgIdx + 1) else null
                        val isFirstOfDay = msg != null && (olderMsg == null || !isSameDay(msg.timestamp, olderMsg.timestamp))
                        if (isFirstOfDay) {
                            val itemTopEdge = itemInfo.offset + itemInfo.size
                            itemTopEdge in (viewportTop - topZonePx)..(viewportTop + pillHeightPx)
                        } else {
                            false
                        }
                    }

                    if (hasInlinePillAtTop) {
                        null
                    } else {
                        val topItem = visibleItems
                            .filter { it.index > 0 && it.offset < viewportTop }
                            .maxByOrNull { it.index }
                            ?: visibleItems.filter { it.index > 0 }.maxByOrNull { it.index }

                        val topMsg = topItem?.let { reversedMessages.getOrNull(it.index - 1) }
                        topMsg?.let { formatChatDateHeader(it.timestamp) }
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        PrefNameManager.init(context)
        PrefProfileManager.init(context)
        PrefWallpaperManager.init(context)
        StatusEngine.startListening(context)
        ChatScheduleManager.revealDueMessages(context)

        if (PrefSearchManager.consumeOpenSearchOnLaunch()) {
            selectedMessageIds = emptySet()
            reactingMessageId = null
            closeEmojiPickerImmediately()
            isSearchMode = true
            searchQuery = ""
            currentMatchIndex = 0
        }
    }

    LaunchedEffect(allActiveStatusIds) {
        if (allActiveStatusIds.isNotEmpty()) {
            ChatRepository.purgeExpiredStatusQuotes(context, allActiveStatusIds)
        } else {
            delay(2000L)
            val latestStatuses = StatusEngine.myStatusesFlow.value + StatusEngine.partnerStatusesFlow.value
            if (latestStatuses.isEmpty()) {
                ChatRepository.purgeExpiredStatusQuotes(context, emptySet())
            }
        }
    }

    LaunchedEffect(inputTextFieldValue.text) {
        if (inputTextFieldValue.text.trim().isNotEmpty() && editingMessage == null) {
            ChatEngine.setTyping(context, true)
            delay(2500L)
            ChatEngine.setTyping(context, false)
        } else {
            ChatEngine.setTyping(context, false)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        if (success) {
            val photoUri = tempCameraUriString?.let { Uri.parse(it) }
            if (photoUri != null) {
                val caption = inputTextFieldValue.text.trim()
                ChatEngine.setTyping(context, false)
                ChatEngine.sendMediaMessage(
                    context = context,
                    mediaUri = photoUri,
                    mediaType = 1,
                    caption = caption,
                    replyToId = replyingToMessage?.id,
                    replyToText = replyingToMessage?.text,
                    replyToSenderId = replyingToMessage?.senderId
                )
                inputTextFieldValue = TextFieldValue("")
                replyingToMessage = null
                editingMessage = null
                coroutineScope.launch {
                    if (reversedMessages.isNotEmpty()) {
                        listState.animateScrollToItem(0)
                    }
                }
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val mimeType = context.contentResolver.getType(uri) ?: ""
            val isVideo = mimeType.startsWith("video", ignoreCase = true)
            val mediaType = if (isVideo) 2 else 1
            val caption = inputTextFieldValue.text.trim()

            ChatEngine.setTyping(context, false)
            ChatEngine.sendMediaMessage(
                context = context,
                mediaUri = uri,
                mediaType = mediaType,
                caption = caption,
                replyToId = replyingToMessage?.id,
                replyToText = replyingToMessage?.text,
                replyToSenderId = replyingToMessage?.senderId
            )
            inputTextFieldValue = TextFieldValue("")
            replyingToMessage = null
            editingMessage = null
            coroutineScope.launch {
                if (reversedMessages.isNotEmpty()) {
                    listState.animateScrollToItem(0)
                }
            }
        }
    }

    val bgColor = MaterialTheme.colorScheme.background
    val headerSurfaceColor = MaterialTheme.colorScheme.surface
    val isLightHeader = headerSurfaceColor.luminance() > 0.5f

    SideEffect {
        val window = (context as? Activity)?.window
        if (window != null) {
            val colorInt = bgColor.toArgb()
            window.setBackgroundDrawable(ColorDrawable(colorInt))
            window.decorView.setBackgroundColor(colorInt)
            @Suppress("DEPRECATION")
            window.statusBarColor = headerSurfaceColor.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = isLightHeader
        }
    }

    DisposableEffect(context, view) {
        val window = (context as? Activity)?.window
        @Suppress("DEPRECATION")
        val previousStatusBarColor = window?.statusBarColor
        val previousLightStatusBars = window?.let {
            WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars
        }

        onDispose {
            if (window != null) {
                if (previousStatusBarColor != null) {
                    @Suppress("DEPRECATION")
                    window.statusBarColor = previousStatusBarColor
                }
                if (previousLightStatusBars != null) {
                    WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = previousLightStatusBars
                }
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            ChatEngine.setChatScreenActive(context, true)
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    ChatEngine.setChatScreenActive(context, true)
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> {
                    ChatEngine.setTyping(context, false)
                    ChatEngine.setChatScreenActive(context, false)
                }
                else -> {}
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ChatEngine.setTyping(context, false)
            ChatEngine.setChatScreenActive(context, false)
        }
    }

    BackHandler {
        when {
            showScheduledMessagesDialog -> {
                showScheduledMessagesDialog = false
            }
            viewingReactionsMessage != null -> {
                viewingReactionsMessage = null
            }
            reactingMessageId != null -> {
                reactingMessageId = null
            }
            isEmojiPickerOpen -> {
                closeEmojiPickerImmediately()
            }
            viewingSingleStatus != null -> {
                viewingSingleStatus = null
            }
            showFullScreenAvatar -> {
                showFullScreenAvatar = false
            }
            showDeleteDialog -> {
                showDeleteDialog = false
            }
            isSelectionMode -> {
                selectedMessageIds = emptySet()
            }
            isSearchMode -> {
                if (isKeyboardVisibleState || imeBottom > 0) {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                } else {
                    exitSearchMode()
                }
            }
            editingMessage != null -> {
                editingMessage = null
                inputTextFieldValue = TextFieldValue("")
            }
            replyingToMessage != null -> {
                replyingToMessage = null
            }
            else -> {
                ChatEngine.setTyping(context, false)
                ChatEngine.setChatScreenActive(context, false)
                onBack()
            }
        }
    }

    LaunchedEffect(messagesList.size) {
        if (messagesList.isNotEmpty() && !isSelectionMode && !isSearchMode) {
            listState.animateScrollToItem(0)
        }
    }

    LaunchedEffect(partnerPresence.isTyping) {
        if (partnerPresence.isTyping && !isSelectionMode && !isSearchMode && listState.firstVisibleItemIndex <= 1) {
            listState.animateScrollToItem(0)
        }
    }

    if (showScheduledMessagesDialog) {
        ScheduledMessagesDialog(
            myCode = myCode,
            onDismiss = { showScheduledMessagesDialog = false }
        )
    }

    if (showDeleteDialog) {
        DeleteMessagesDialog(
            selectedCount = selectedMessageIds.size,
            canUnsend = canUnsend,
            onDismiss = {
                showDeleteDialog = false
            },
            onDeleteForMe = {
                val targets = selectedMessageIds
                selectedMessageIds = emptySet()
                showDeleteDialog = false
                coroutineScope.launch {
                    ChatRepository.deleteMessages(context, targets)
                }
            },
            onUnsend = {
                val targets = selectedMessageIds
                selectedMessageIds = emptySet()
                showDeleteDialog = false
                ChatEngine.unsendMessages(context, targets)
            }
        )
    }

    if (showFullScreenAvatar && !effectiveAvatarUrl.isNullOrBlank()) {
        PrefPlayer(
            mediaPath = effectiveAvatarUrl,
            isVideo = false,
            onDismiss = { showFullScreenAvatar = false }
        )
    }

    if (viewingSingleStatus != null) {
        val st = viewingSingleStatus!!
        val isOwn = st.senderId == myCode
        PrefPlayerUpdate(
            statuses = listOf(st),
            displayName = if (isOwn) "You" else partnerDisplayName,
            avatarUrl = if (isOwn) myAvatarUrl else effectiveAvatarUrl,
            isOwnStatus = isOwn,
            onReplySend = if (!isOwn) {
                { statusItem, replyText ->
                    val taggedStatusId = if (statusItem.id.startsWith("STATUS_")) statusItem.id else "STATUS_${statusItem.id}"
                    ChatEngine.sendMessage(
                        context = context,
                        text = replyText,
                        replyToId = taggedStatusId,
                        replyToText = statusItem.caption.ifBlank { if (statusItem.mediaType == 2) "Video" else "Photo" },
                        replyToSenderId = statusItem.senderId
                    )
                }
            } else null,
            onDismiss = { viewingSingleStatus = null }
        )
    }

    if (viewingReactionsMessage != null) {
        ReactionDetailsBottomSheet(
            message = viewingReactionsMessage!!,
            myCode = myCode,
            partnerDisplayName = partnerDisplayName,
            myAvatarUrl = myAvatarUrl,
            partnerAvatarUrl = effectiveAvatarUrl,
            onRemoveMyReaction = {
                ChatEngine.setReaction(context, viewingReactionsMessage!!.id, "")
            },
            onDismiss = { viewingReactionsMessage = null }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        val currentRootHeightPx = constraints.maxHeight
        if (currentRootHeightPx > maxRootHeightPx) {
            maxRootHeightPx = currentRootHeightPx
            SideEffect {
                context.getSharedPreferences("momo_keyboard_prefs", Context.MODE_PRIVATE)
                    .edit()
                    .putInt(rootHeightPrefKey, currentRootHeightPx)
                    .apply()
            }
        }

        val effectiveMaxRootHeightPx = maxOf(maxRootHeightPx, currentRootHeightPx)
        val osShrinkPx = (effectiveMaxRootHeightPx - currentRootHeightPx).coerceAtLeast(0)
        val liveKeyboardHeightPx = maxOf(osShrinkPx, imeBottom)
        val cachedKeyboardHeightPx = with(density) { cachedKeyboardHeightDp.dp.roundToPx() }
        val minKeyboardThresholdPx = navBarsBottom + with(density) { 120.dp.roundToPx() }
        val closedThresholdPx = navBarsBottom + with(density) { 24.dp.roundToPx() }
        val isKeyboardActuallyOpen = liveKeyboardHeightPx > minKeyboardThresholdPx

        SideEffect {
            if (isKeyboardVisibleState != isKeyboardActuallyOpen) {
                isKeyboardVisibleState = isKeyboardActuallyOpen
            }
        }

        // Measure settled exact Gboard height & release Overlap Hold once keyboard fully rises
        LaunchedEffect(liveKeyboardHeightPx) {
            if (liveKeyboardHeightPx > minKeyboardThresholdPx) {
                if (isWaitingForImeToShow && liveKeyboardHeightPx >= (cachedKeyboardHeightPx * 0.85f).toInt()) {
                    isEmojiPickerOpen = false
                    isWaitingForImeToShow = false
                } else if (!isWaitingForImeToHide && !isWaitingForImeToShow && isEmojiPickerOpen) {
                    isEmojiPickerOpen = false
                }

                if (!isWaitingForImeToHide) {
                    delay(120L)
                    val settledDp = with(density) { liveKeyboardHeightPx.toDp().value }
                    if (settledDp in 180f..520f && abs(cachedKeyboardHeightDp - settledDp) > 1f) {
                        cachedKeyboardHeightDp = settledDp
                        KeyboardHeightHelper.saveKeyboardHeight(context, settledDp)
                    }
                }
            } else if (liveKeyboardHeightPx <= closedThresholdPx) {
                if (isWaitingForImeToHide) {
                    isWaitingForImeToHide = false
                }
            }
        }

        // Synchronous height lock: osShrink + bottomSpace = cachedKeyboardHeight on every single frame
        val isPanelActive = reactingMessageId != null || isEmojiPickerOpen
        val bottomSpacePx = if (isPanelActive) {
            if (osShrinkPx > 0) {
                (cachedKeyboardHeightPx - osShrinkPx).coerceAtLeast(0)
            } else {
                maxOf(cachedKeyboardHeightPx, imeBottom)
            }
        } else {
            maxOf(imeBottom, navBarsBottom)
        }
        val bottomSpaceDp = with(density) { bottomSpacePx.toDp() }

        ChatWallpaperBackground(
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            if (isSearchMode) {
                ChatSearchTopHeader(
                    query = searchQuery,
                    onQueryChange = { newQuery ->
                        searchQuery = newQuery
                        if (newQuery.isEmpty()) {
                            currentMatchIndex = 0
                            highlightTimerJob?.cancel()
                            highlightedMessageId = null
                        } else {
                            val updatedEval = PrefSearchManager.evaluateSearch(
                                reversedMessages = reversedMessages,
                                query = newQuery
                            )
                            currentMatchIndex = updatedEval.initialMatchIndex
                            val targetMatchId = updatedEval.matchingMessageIds.getOrNull(updatedEval.initialMatchIndex)
                                ?: updatedEval.fallbackScrollMessageId
                            if (targetMatchId != null) {
                                scrollToAndHighlightMessage(
                                    targetMessageId = targetMatchId,
                                    forceScrollEvenIfVisible = true
                                )
                            } else {
                                highlightTimerJob?.cancel()
                                highlightedMessageId = null
                            }
                        }
                    },
                    totalMatches = matchingMessageIds.size,
                    currentMatchIndex = currentMatchIndex.coerceIn(0, (matchingMessageIds.size - 1).coerceAtLeast(0)),
                    onCloseSearch = {
                        exitSearchMode()
                    },
                    onNavigateOlder = {
                        if (matchingMessageIds.isNotEmpty() && currentMatchIndex < matchingMessageIds.lastIndex) {
                            val nextIndex = currentMatchIndex + 1
                            currentMatchIndex = nextIndex
                            scrollToAndHighlightMessage(
                                targetMessageId = matchingMessageIds[nextIndex],
                                forceScrollEvenIfVisible = true
                            )
                        }
                    },
                    onNavigateNewer = {
                        if (matchingMessageIds.isNotEmpty() && currentMatchIndex > 0) {
                            val prevIndex = currentMatchIndex - 1
                            currentMatchIndex = prevIndex
                            scrollToAndHighlightMessage(
                                targetMessageId = matchingMessageIds[prevIndex],
                                forceScrollEvenIfVisible = true
                            )
                        }
                    },
                    onSearchImeAction = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        val targetId = matchingMessageIds.getOrNull(currentMatchIndex)
                            ?: searchEvalResult.fallbackScrollMessageId
                        if (targetId != null) {
                            scrollToAndHighlightMessage(
                                targetMessageId = targetId,
                                forceScrollEvenIfVisible = true
                            )
                        }
                    }
                )
            } else if (isSelectionMode) {
                SelectionTopHeader(
                    selectedCount = selectedMessageIds.size,
                    canEdit = canEdit,
                    onClearSelection = { selectedMessageIds = emptySet() },
                    onCopy = {
                        ChatTool.copyMessagesToClipboard(context, messagesList, selectedMessageIds)
                        selectedMessageIds = emptySet()
                    },
                    onEdit = {
                        val target = selectedMessages.firstOrNull()
                        if (target != null) {
                            replyingToMessage = null
                            editingMessage = target
                            inputTextFieldValue = TextFieldValue(
                                text = target.text,
                                selection = TextRange(target.text.length)
                            )
                            selectedMessageIds = emptySet()
                        }
                    },
                    onDelete = {
                        showDeleteDialog = true
                    }
                )
            } else {
                ChatTopHeader(
                    partnerName = partnerDisplayName,
                    avatarUrl = effectiveAvatarUrl,
                    inChat = partnerPresence.inChat,
                    lastSeen = partnerPresence.lastSeen,
                    isTyping = partnerPresence.isTyping,
                    onAvatarClick = {
                        if (!effectiveAvatarUrl.isNullOrBlank()) {
                            showFullScreenAvatar = true
                        }
                    },
                    onBack = {
                        ChatEngine.setTyping(context, false)
                        ChatEngine.setChatScreenActive(context, false)
                        onBack()
                    },
                    onVideoCallClick = {
                        launchHeaderCall(isVideo = true)
                    },
                    onVoiceCallClick = {
                        launchHeaderCall(isVideo = false)
                    }
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clipToBounds()
            ) {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (reactingMessageId != null) {
                                reactingMessageId = null
                            }
                            if (isEmojiPickerOpen) {
                                closeEmojiPickerImmediately()
                            }
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        },
                    contentPadding = PaddingValues(top = 8.dp, bottom = 6.dp),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    item(key = "partner_typing_indicator") {
                        TypingIndicatorBubbleRow(
                            isVisible = partnerPresence.isTyping
                        )
                    }

                    itemsIndexed(reversedMessages, key = { _, message -> message.id }) { index, message ->
                        val isOutgoing = message.senderId == myCode
                        val isSelected = selectedMessageIds.contains(message.id)
                        val isHighlighted = message.id == highlightedMessageId
                        val shouldAnimateEntry = hasCapturedBaseline &&
                            index <= 2 &&
                            !initialKnownIds.contains(message.id) &&
                            !completedEntryAnimationIds.contains(message.id)
                        val replyToMsg = message.replyToId?.let { messageMap[it] }

                        val replyToStatus = remember(message.replyToId, myStatuses, partnerStatuses) {
                            val rid = message.replyToId
                            if (!rid.isNullOrBlank()) {
                                val rawId = rid.removePrefix("STATUS_")
                                partnerStatuses.find { it.id == rid || it.id == rawId }
                                    ?: myStatuses.find { it.id == rid || it.id == rawId }
                            } else null
                        }

                        val isStatusActive = replyToStatus != null

                        val prevChronologicalMsg = reversedMessages.getOrNull(index + 1)
                        val isFirstInDay = prevChronologicalMsg == null || !isSameDay(message.timestamp, prevChronologicalMsg.timestamp)
                        val isFirstInSenderGroup = isFirstInDay || prevChronologicalMsg?.senderId != message.senderId

                        val nextChronologicalMsg = reversedMessages.getOrNull(index - 1)
                        val isDayChangedToNext = nextChronologicalMsg == null || !isSameDay(message.timestamp, nextChronologicalMsg.timestamp)
                        val isNextSameSender = !isDayChangedToNext && nextChronologicalMsg?.senderId == message.senderId
                        val isNextSameGroup = isNextSameSender && (nextChronologicalMsg?.let { isSameMinute(message.timestamp, it.timestamp) } ?: false)
                        val isLastInGroup = !isNextSameGroup
                        val isLastInSenderGroup = !isNextSameSender

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(
                                    fadeInSpec = null,
                                    placementSpec = tween(
                                        durationMillis = 190,
                                        easing = FastOutSlowInEasing
                                    ),
                                    fadeOutSpec = tween(
                                        durationMillis = 150,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                        ) {
                            if (isFirstInDay) {
                                val dateHeaderText = remember(message.timestamp) {
                                    formatChatDateHeader(message.timestamp)
                                }
                                if (dateHeaderText.isNotEmpty()) {
                                    DateSeparatorPill(
                                        text = dateHeaderText,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                top = if (index == reversedMessages.lastIndex) 4.dp else 12.dp,
                                                bottom = 10.dp
                                            )
                                    )
                                }
                            }

                            MessageBubbleRow(
                                message = message,
                                replyToMessage = replyToMsg,
                                replyToStatus = replyToStatus,
                                isStatusActive = isStatusActive,
                                isOutgoing = isOutgoing,
                                isSelected = isSelected,
                                isHighlighted = isHighlighted,
                                isSelectionMode = isSelectionMode,
                                searchQuery = if (isSearchMode) searchQuery else "",
                                shouldAnimateEntry = shouldAnimateEntry,
                                onEntryAnimationFinished = { finishedId ->
                                    initialKnownIds.add(finishedId)
                                    completedEntryAnimationIds = completedEntryAnimationIds + finishedId
                                },
                                isFirstInSenderGroup = isFirstInSenderGroup,
                                isLastInGroup = isLastInGroup,
                                isLastInSenderGroup = isLastInSenderGroup,
                                myCode = myCode,
                                partnerDisplayName = partnerDisplayName,
                                onToggleSelect = { id ->
                                    if (isSearchMode) {
                                        exitSearchMode()
                                    }
                                    selectedMessageIds = if (selectedMessageIds.contains(id)) {
                                        selectedMessageIds - id
                                    } else {
                                        selectedMessageIds + id
                                    }
                                },
                                onSwipeToReply = { targetMsg ->
                                    if (isSearchMode) {
                                        exitSearchMode()
                                    }
                                    editingMessage = null
                                    replyingToMessage = targetMsg
                                },
                                onReplyClick = { targetReplyId ->
                                    val rawTargetId = targetReplyId.removePrefix("STATUS_")
                                    val foundStatus = partnerStatuses.find { it.id == targetReplyId || it.id == rawTargetId }
                                        ?: myStatuses.find { it.id == targetReplyId || it.id == rawTargetId }

                                    if (foundStatus != null) {
                                        viewingSingleStatus = foundStatus
                                    } else if (!targetReplyId.startsWith("STATUS_")) {
                                        scrollToAndHighlightMessage(targetMessageId = targetReplyId)
                                    }
                                },
                                onDoubleTapReact = { targetId ->
                                    if (isSearchMode) {
                                        exitSearchMode()
                                    }
                                    closeEmojiPickerImmediately()
                                    if (isKeyboardActuallyOpen) {
                                        keyboardController?.hide()
                                    }
                                    reactingMessageId = targetId

                                    coroutineScope.launch {
                                        val targetIndex = reversedMessages.indexOfFirst { it.id == targetId }
                                        if (targetIndex >= 0) {
                                            val listItemIndex = targetIndex + 1
                                            val visibleInfo = listState.layoutInfo.visibleItemsInfo.find { it.index == listItemIndex }
                                            if (visibleInfo != null) {
                                                val pickerTotalHeightPx = with(density) { (cachedKeyboardHeightDp + 48f).dp.roundToPx() }
                                                val currentBottomInsetPx = maxOf(liveKeyboardHeightPx, navBarsBottom)
                                                val deltaHeightPx = (pickerTotalHeightPx - currentBottomInsetPx).coerceAtLeast(0)

                                                if (visibleInfo.offset < deltaHeightPx) {
                                                    delay(50L)
                                                    listState.animateScrollToItem(
                                                        index = listItemIndex,
                                                        scrollOffset = with(density) { 10.dp.roundToPx() }
                                                    )
                                                } else {
                                                    delay(20L)
                                                    val desiredOffset = (visibleInfo.offset - deltaHeightPx).coerceAtLeast(0)
                                                    listState.scrollToItem(
                                                        index = listItemIndex,
                                                        scrollOffset = desiredOffset
                                                    )
                                                }
                                            }
                                        }
                                    }
                                },
                                onReactionBadgeClick = { targetMsg ->
                                    viewingReactionsMessage = targetMsg
                                }
                            )
                        }
                    }
                }

                StickyDateHeaderOverlay(
                    dateText = stickyTopDateLabel,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                )

                ScrollToBottomButton(
                    visible = showScrollToBottomButton,
                    unreadCount = unreadIncomingCount,
                    onClick = {
                        coroutineScope.launch {
                            listState.scrollToItem(0)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 13.dp, bottom = 10.dp)
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth()
            ) {
                if (reactingMessageId != null) {
                    ReactionPickerHeader(
                        onCancel = { reactingMessageId = null }
                    )
                } else {
                    ChatInputBar(
                        textFieldValue = inputTextFieldValue,
                        onTextFieldValueChange = { inputTextFieldValue = it },
                        isEmojiPickerOpen = isEmojiPickerOpen && !isWaitingForImeToShow,
                        onToggleEmojiPicker = {
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            if (isEmojiPickerOpen && !isWaitingForImeToShow) {
                                isWaitingForImeToHide = false
                                isWaitingForImeToShow = true
                                keyboardController?.show()
                            } else {
                                isWaitingForImeToShow = false
                                if (isKeyboardActuallyOpen) {
                                    isWaitingForImeToHide = true
                                }
                                isEmojiPickerOpen = true
                                keyboardController?.hide()
                            }
                        },
                        onInputClick = {
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            if (isEmojiPickerOpen) {
                                isWaitingForImeToHide = false
                                isWaitingForImeToShow = true
                            }
                        },
                        replyingToMessage = replyingToMessage,
                        onCancelReply = { replyingToMessage = null },
                        editingMessage = editingMessage,
                        onCancelEdit = {
                            editingMessage = null
                            inputTextFieldValue = TextFieldValue("")
                        },
                        myCode = myCode,
                        partnerDisplayName = partnerDisplayName,
                        onCameraClick = {
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            closeEmojiPickerImmediately()
                            val cacheFolder = File(context.cacheDir, "camera_captures").apply {
                                if (!exists()) mkdirs()
                            }
                            val photoFile = File(cacheFolder, "CAM_${System.currentTimeMillis()}.jpg")
                            val uri = FileProvider.getUriForFile(
                                context,
                                "${context.packageName}.provider",
                                photoFile
                            )
                            tempCameraUriString = uri.toString()
                            cameraLauncher.launch(uri)
                        },
                        onGalleryClick = {
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            closeEmojiPickerImmediately()
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        onStickerReceived = { stickerUri ->
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            ChatEngine.setTyping(context, false)
                            ChatEngine.sendStickerMessage(
                                context = context,
                                stickerUri = stickerUri,
                                replyToId = replyingToMessage?.id
                            )
                            replyingToMessage = null
                            editingMessage = null
                            coroutineScope.launch {
                                if (reversedMessages.isNotEmpty()) {
                                    listState.animateScrollToItem(0)
                                }
                            }
                        },
                        onScheduleSend = {
                            val cleanText = inputTextFieldValue.text.trim()
                            if (cleanText.isNotEmpty() && editingMessage == null) {
                                if (isSearchMode) {
                                    exitSearchMode()
                                }
                                ChatScheduleManager.openDateTimePicker(context) { scheduledTimestamp ->
                                    ChatEngine.setTyping(context, false)
                                    ChatEngine.sendMessage(
                                        context = context,
                                        text = cleanText,
                                        replyToId = replyingToMessage?.id,
                                        replyToText = null,
                                        replyToSenderId = null,
                                        scheduledTimestamp = scheduledTimestamp
                                    )
                                    inputTextFieldValue = TextFieldValue("")
                                    replyingToMessage = null
                                    coroutineScope.launch {
                                        if (reversedMessages.isNotEmpty()) {
                                            listState.animateScrollToItem(0)
                                        }
                                    }
                                }
                            }
                        },
                        onOpenScheduledMessages = {
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            closeEmojiPickerImmediately()
                            showScheduledMessagesDialog = true
                        },
                        onSend = {
                            val cleanText = inputTextFieldValue.text.trim()
                            if (cleanText.isNotEmpty()) {
                                if (isSearchMode) {
                                    exitSearchMode()
                                }
                                val activeEdit = editingMessage
                                if (activeEdit != null) {
                                    ChatEngine.editMessage(context, activeEdit.id, cleanText)
                                    editingMessage = null
                                    inputTextFieldValue = TextFieldValue("")
                                } else {
                                    ChatEngine.setTyping(context, false)
                                    ChatEngine.sendMessage(
                                        context = context,
                                        text = cleanText,
                                        replyToId = replyingToMessage?.id,
                                        replyToText = null,
                                        replyToSenderId = null
                                    )
                                    inputTextFieldValue = TextFieldValue("")
                                    replyingToMessage = null
                                    coroutineScope.launch {
                                        if (reversedMessages.isNotEmpty()) {
                                            listState.animateScrollToItem(0)
                                        }
                                    }
                                }
                            }
                        }
                    )
                }

                // Curtain-clipped dock: renders full-size picker without squashing while staying locked to bottomSpaceDp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(bottomSpaceDp)
                        .clipToBounds(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (reactingMessageId != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                        ) {
                            ChatEmojiPicker(
                                heightDp = cachedKeyboardHeightDp,
                                onEmojiClick = { emojiStr ->
                                    val targetId = reactingMessageId
                                    if (targetId != null) {
                                        ChatEngine.setReaction(context, targetId, emojiStr)
                                    }
                                    reactingMessageId = null
                                },
                                onBackspaceClick = {
                                    val targetId = reactingMessageId
                                    if (targetId != null) {
                                        ChatEngine.setReaction(context, targetId, "")
                                    }
                                    reactingMessageId = null
                                }
                            )
                        }
                    } else if (isEmojiPickerOpen) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                        ) {
                            ChatEmojiPicker(
                                heightDp = cachedKeyboardHeightDp,
                                onEmojiClick = { emojiStr ->
                                    val currentText = inputTextFieldValue.text
                                    val selection = inputTextFieldValue.selection
                                    val start = selection.min
                                    val end = selection.max
                                    val newText = currentText.replaceRange(start, end, emojiStr)
                                    val newCursor = start + emojiStr.length
                                    inputTextFieldValue = TextFieldValue(
                                        text = newText,
                                        selection = TextRange(newCursor)
                                    )
                                },
                                onBackspaceClick = {
                                    val currentText = inputTextFieldValue.text
                                    val selection = inputTextFieldValue.selection
                                    if (selection.min != selection.max) {
                                        val newText = currentText.removeRange(selection.min, selection.max)
                                        inputTextFieldValue = TextFieldValue(
                                            text = newText,
                                            selection = TextRange(selection.min)
                                        )
                                    } else if (selection.min > 0) {
                                        val cursor = selection.min
                                        val codePointBefore = Character.codePointBefore(currentText, cursor)
                                        val charCount = Character.charCount(codePointBefore)
                                        val newText = currentText.substring(0, cursor - charCount) + currentText.substring(cursor)
                                        inputTextFieldValue = TextFieldValue(
                                            text = newText,
                                            selection = TextRange(cursor - charCount)
                                        )
                                    }
                                },
                                onStickerClick = { stickerFile ->
                                    ChatEngine.setTyping(context, false)
                                    ChatEngine.sendStickerMessage(
                                        context = context,
                                        stickerFile = stickerFile,
                                        replyToId = replyingToMessage?.id
                                    )
                                    replyingToMessage = null
                                    editingMessage = null
                                    coroutineScope.launch {
                                        if (reversedMessages.isNotEmpty()) {
                                            listState.animateScrollToItem(0)
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScrollToBottomButton(
    visible: Boolean,
    unreadCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val buttonBgColor = if (isDarkTheme) Color(0xFF1F222B) else Color.White
    val buttonBorderColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    val iconTint = if (isDarkTheme) {
        Color.White.copy(alpha = 0.85f)
    } else {
        Color(0xFF1C1E26).copy(alpha = 0.82f)
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(durationMillis = 150)) + scaleIn(
            initialScale = 0.82f,
            animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing),
            transformOrigin = TransformOrigin.Center
        ),
        exit = fadeOut(animationSpec = tween(durationMillis = 120)) + scaleOut(
            targetScale = 0.82f,
            animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
            transformOrigin = TransformOrigin.Center
        ),
        modifier = modifier
    ) {
        Box(
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .size(38.dp)
                    .bounceClick(scaleDown = 0.90f) {
                        onClick()
                    },
                shape = CircleShape,
                color = buttonBgColor,
                border = BorderStroke(width = 0.8.dp, color = buttonBorderColor),
                shadowElevation = 3.dp
            ) {
                Box(
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ScrollToBottomDoubleChevronIcon,
                        contentDescription = "Scroll to bottom",
                        tint = iconTint,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            if (unreadCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset(y = (-8).dp)
                        .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                        .clip(CircleShape)
                        .background(MomoPrimaryGradient)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        lineHeight = 11.sp,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun StickyDateHeaderOverlay(
    dateText: String?,
    modifier: Modifier = Modifier
) {
    var displayedText by remember { mutableStateOf("") }
    if (!dateText.isNullOrEmpty()) {
        displayedText = dateText
    }

    AnimatedVisibility(
        visible = !dateText.isNullOrEmpty(),
        enter = fadeIn(animationSpec = tween(150)),
        exit = fadeOut(animationSpec = tween(150)),
        modifier = modifier
    ) {
        DateSeparatorPill(
            text = displayedText
        )
    }
}

@Composable
private fun DateSeparatorPill(
    text: String,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = DatePillBackgroundColor,
            shadowElevation = 2.dp
        ) {
            Text(
                text = text,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.75f),
                modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.5.dp),
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeight = 14.sp
                )
            )
        }
    }
}

private fun isSameDay(t1: Long, t2: Long): Boolean {
    if (t1 <= 0L || t2 <= 0L) return false
    return try {
        val d1 = Instant.ofEpochMilli(t1).atZone(ZoneId.systemDefault()).toLocalDate()
        val d2 = Instant.ofEpochMilli(t2).atZone(ZoneId.systemDefault()).toLocalDate()
        d1.isEqual(d2)
    } catch (_: Exception) {
        false
    }
}

private fun formatChatDateHeader(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return try {
        val msgDate = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
        val today = LocalDate.now()
        val daysDiff = ChronoUnit.DAYS.between(msgDate, today)

        when {
            msgDate.isEqual(today) -> "Today"
            msgDate.isEqual(today.minusDays(1)) -> "Yesterday"
            daysDiff in 2..6 -> {
                val dayFormatter = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
                msgDate.format(dayFormatter)
            }
            else -> {
                val dateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
                msgDate.format(dateFormatter)
            }
        }
    } catch (_: Exception) {
        ""
    }
}
