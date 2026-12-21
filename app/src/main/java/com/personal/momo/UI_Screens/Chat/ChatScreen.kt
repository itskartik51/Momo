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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs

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
    val viewOnceMessages by ChatIsolate.viewOnceMessagesFlow.collectAsState()
    val viewOnceRecords by ChatIsolate.viewOnceRecordsFlow.collectAsState()
    val activeViewOnceViewer by ChatIsolate.activeViewerFlow.collectAsState()
    val hasMoreOlderMessages by ChatRepository.hasMoreOlderMessagesFlow.collectAsState()

    val combinedMessages = remember(messagesList, viewOnceMessages) {
        if (viewOnceMessages.isEmpty()) {
            messagesList
        } else {
            (messagesList + viewOnceMessages).sortedBy { it.timestamp }
        }
    }
    val reversedDisplayItems = remember(combinedMessages) {
        ChatTool.buildReversedDisplayItems(combinedMessages)
    }
    val messageMap = remember(combinedMessages) { combinedMessages.associateBy { it.id } }
    val unreadIncomingCount = remember(combinedMessages, myCode) {
        combinedMessages.count { it.senderId != myCode && it.status < 3 }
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
        val startAction = {
            ChatEngine.setTyping(context, false)
            CallManager.startCall(
                context = context,
                callType = if (isVideo) "video" else "audio"
            )
        }

        if (ChatTool.hasCallPermissions(context, isVideo)) {
            startAction()
        } else {
            pendingHeaderCallAction = startAction
            callPermissionsLauncher.launch(ChatTool.requiredCallPermissions(context, isVideo))
        }
    }

    // Track initial history IDs synchronously so frame-0 entry animation triggers on live new messages
    val initialKnownIds = remember {
        combinedMessages.mapTo(mutableSetOf()) { it.id }
    }
    var hasCapturedBaseline by remember {
        mutableStateOf(combinedMessages.isNotEmpty())
    }
    var completedEntryAnimationIds by remember {
        mutableStateOf(emptySet<String>())
    }

    if (!hasCapturedBaseline && combinedMessages.isNotEmpty()) {
        initialKnownIds.addAll(combinedMessages.map { it.id })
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
    var isLoadingOlderPage by remember { mutableStateOf(false) }
    var previousNewestMessageId by remember { mutableStateOf(combinedMessages.lastOrNull()?.id) }

    // Active lifecycle & scroll-settle tracking for zero-background-load single animated emojis
    var isChatResumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    var isScrollSettled by remember { mutableStateOf(true) }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .collect { scrolling ->
                if (scrolling) {
                    isScrollSettled = false
                } else {
                    delay(120L)
                    isScrollSettled = true
                }
            }
    }

    val activeAnimatedEmojiIds by remember(reversedDisplayItems, messageMap, allActiveStatusIds, isChatResumed) {
        derivedStateOf {
            if (!isChatResumed) return@derivedStateOf emptySet<String>()
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty()) return@derivedStateOf emptySet<String>()

            val activeIds = LinkedHashSet<String>(AnimatedEmojiCache.MAX_CONCURRENT_ANIMATIONS)
            val sortedVisible = visibleItems.sortedBy { it.index }
            for (itemInfo in sortedVisible) {
                val msgIdx = itemInfo.index - 1
                if (msgIdx < 0) continue
                val displayItem = reversedDisplayItems.getOrNull(msgIdx) ?: continue
                val msg = displayItem.message
                if (msg.mediaType != 0 || ChatIsolate.isViewOnceMessage(msg)) continue
                val hasReplyToMsg = msg.replyToId != null && messageMap.containsKey(msg.replyToId)
                val hasActiveStatusReply = msg.replyToId != null && msg.replyToId in allActiveStatusIds
                if (hasReplyToMsg || hasActiveStatusReply) continue
                if (getPureEmojiCount(msg.text) == 1) {
                    activeIds.add(msg.id)
                    if (activeIds.size >= AnimatedEmojiCache.MAX_CONCURRENT_ANIMATIONS) {
                        break
                    }
                }
            }
            activeIds
        }
    }

    // Silent upward pre-fetch: loads next 100 older messages 25 items before reaching the top edge
    val shouldPreFetchOlder by remember(reversedDisplayItems.size, hasMoreOlderMessages) {
        derivedStateOf {
            hasMoreOlderMessages &&
                reversedDisplayItems.isNotEmpty() &&
                listState.firstVisibleItemIndex >= (reversedDisplayItems.size - 25).coerceAtLeast(0)
        }
    }

    LaunchedEffect(shouldPreFetchOlder, isLoadingOlderPage) {
        if (shouldPreFetchOlder && !isLoadingOlderPage) {
            isLoadingOlderPage = true
            try {
                ChatRepository.loadOlderPage(context, ChatRepository.PAGE_CHUNK_SIZE)
            } finally {
                isLoadingOlderPage = false
            }
        }
    }

    val hasDisplayItems = reversedDisplayItems.isNotEmpty()
    val showScrollToBottomButton by remember(listState, hasDisplayItems) {
        derivedStateOf {
            hasDisplayItems && listState.firstVisibleItemIndex >= 2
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

    var capsuleMessageId by remember { mutableStateOf<String?>(null) }
    var capsuleTapWindowOffset by remember { mutableStateOf(Offset.Zero) }
    var rootLayoutCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var chatViewportTopInWindow by remember { mutableFloatStateOf(0f) }
    var chatViewportBottomInWindow by remember { mutableFloatStateOf(0f) }

    var reactingMessageId by rememberSaveable { mutableStateOf<String?>(null) }
    var viewingReactionsMessageId by rememberSaveable { mutableStateOf<String?>(null) }
    var showScheduledMessagesDialog by rememberSaveable { mutableStateOf(false) }

    var isSearchMode by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var currentMatchIndex by rememberSaveable { mutableIntStateOf(0) }
    var matchingMessageIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var fallbackSearchMessageId by remember { mutableStateOf<String?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    var highlightedMessageId by remember { mutableStateOf<String?>(null) }
    var highlightTimerJob by remember { mutableStateOf<Job?>(null) }

    var selectedMessageIds by remember { mutableStateOf(setOf<String>()) }
    val isSelectionMode = selectedMessageIds.isNotEmpty()

    LaunchedEffect(combinedMessages) {
        if (selectedMessageIds.isNotEmpty()) {
            val validIds = combinedMessages.mapTo(HashSet()) { it.id }
            val pruned = selectedMessageIds.filterTo(HashSet()) { it in validIds }
            if (pruned.size != selectedMessageIds.size) {
                selectedMessageIds = pruned
            }
        }
    }

    val selectedMessages = remember(selectedMessageIds, combinedMessages) {
        combinedMessages.filter { it.id in selectedMessageIds }
    }
    val canEdit = remember(selectedMessages, myCode) {
        ChatTool.canEditSelection(selectedMessages, myCode)
    }
    val canUnsend = remember(selectedMessages, myCode, viewOnceRecords) {
        ChatTool.canUnsendSelection(selectedMessages, myCode) &&
            selectedMessages.none { msg ->
                ChatIsolate.isViewOnceMessage(msg) &&
                    viewOnceRecords[msg.id]?.state == ViewOnceState.OPENED
            }
    }

    var showDeleteDialog by remember { mutableStateOf(false) }
    var showFullScreenAvatar by remember { mutableStateOf(false) }
    var viewingSingleStatus by remember { mutableStateOf<StatusItem?>(null) }

    var tempCameraUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingPreviewMediaUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingPreviewMediaType by rememberSaveable { mutableIntStateOf(1) }
    var pendingPreviewInitialCaption by rememberSaveable { mutableStateOf("") }
    var pendingPreviewFromCamera by rememberSaveable { mutableStateOf(false) }

    val imeBottom = WindowInsets.ime.getBottom(density)
    val navBarsBottom = WindowInsets.navigationBars.getBottom(density)

    val liveViewingMessage = viewingReactionsMessageId?.let { messageMap[it] }

    LaunchedEffect(viewingReactionsMessageId, liveViewingMessage?.reactions?.isNotEmpty()) {
        val targetId = viewingReactionsMessageId
        if (targetId != null && (liveViewingMessage == null || liveViewingMessage.reactions.isEmpty())) {
            viewingReactionsMessageId = null
        }
    }

    // Auto-dismiss floating reaction capsule on first pixel of chat scroll
    LaunchedEffect(capsuleMessageId) {
        if (capsuleMessageId != null) {
            snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
                .drop(1)
                .collect {
                    capsuleMessageId = null
                }
        }
    }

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

    fun exitSearchMode() {
        searchJob?.cancel()
        isSearchMode = false
        searchQuery = ""
        currentMatchIndex = 0
        matchingMessageIds = emptyList()
        fallbackSearchMessageId = null
        highlightTimerJob?.cancel()
        highlightedMessageId = null
        focusManager.clearFocus()
        keyboardController?.hide()
    }

    fun toggleSelection(id: String) {
        if (isSearchMode) {
            exitSearchMode()
        }
        if (capsuleMessageId != null) {
            capsuleMessageId = null
        }
        if (reactingMessageId != null) {
            reactingMessageId = null
        }
        if (viewingReactionsMessageId != null) {
            viewingReactionsMessageId = null
        }
        if (isEmojiPickerOpen) {
            closeEmojiPickerImmediately()
        }
        selectedMessageIds = ChatTool.toggleMessageSelection(selectedMessageIds, id)
    }

    fun applyReactionSelection(targetId: String, emojiStr: String) {
        val currentMyReaction = messageMap[targetId]?.reactions?.get(myCode)
        if (ReactionFrequencyHelper.emojisMatch(emojiStr, currentMyReaction)) {
            ChatEngine.setReaction(context, targetId, "")
            ReactionFrequencyHelper.removeReaction(context, targetId)
        } else {
            ChatEngine.setReaction(context, targetId, emojiStr)
            ReactionFrequencyHelper.recordReaction(context, targetId, emojiStr)
        }
    }

    fun clearStaleBarsForDeleted(deletedIds: Set<String>) {
        if (capsuleMessageId in deletedIds) {
            capsuleMessageId = null
        }
        if (reactingMessageId in deletedIds) {
            reactingMessageId = null
        }
        if (viewingReactionsMessageId in deletedIds) {
            viewingReactionsMessageId = null
        }
        if (replyingToMessage?.id in deletedIds) {
            replyingToMessage = null
        }
        if (editingMessage?.id in deletedIds) {
            editingMessage = null
            inputTextFieldValue = TextFieldValue("")
        }
    }

    fun scrollToAndHighlightMessage(targetMessageId: String, forceScrollEvenIfVisible: Boolean = false) {
        coroutineScope.launch {
            val loaded = ChatRepository.ensureMessageLoadedInWindow(context, targetMessageId)
            if (!loaded) return@launch
            withFrameNanos { }

            val latestCombined = (ChatRepository.messagesFlow.value + ChatIsolate.viewOnceMessagesFlow.value)
                .sortedBy { it.timestamp }
            val latestItems = ChatTool.buildReversedDisplayItems(latestCombined)
            val targetIndex = latestItems.indexOfFirst { it.message.id == targetMessageId }
            if (targetIndex >= 0) {
                val listItemIndex = targetIndex + 1
                val isAlreadyVisible = listState.layoutInfo.visibleItemsInfo.any { it.index == listItemIndex }

                if (forceScrollEvenIfVisible || !isAlreadyVisible) {
                    ChatTool.scrollToCenterItem(
                        listState = listState,
                        listItemIndex = listItemIndex,
                        centerPaddingPx = with(density) { 36.dp.roundToPx() }
                    )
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
    }

    val stickyTopDateLabel by remember(reversedDisplayItems, density) {
        derivedStateOf {
            ChatTool.computeStickyTopDateLabel(
                layoutInfo = listState.layoutInfo,
                reversedDisplayItems = reversedDisplayItems,
                topZonePx = with(density) { 52.dp.roundToPx() },
                pillHeightPx = with(density) { 38.dp.roundToPx() }
            )
        }
    }

    LaunchedEffect(Unit) {
        ChatRepository.init(context)
        PrefNameManager.init(context)
        PrefProfileManager.init(context)
        PrefWallpaperManager.init(context)
        StatusEngine.startListening(context)
        ChatScheduleManager.revealDueMessages(context)

        if (PrefSearchManager.consumeOpenSearchOnLaunch()) {
            selectedMessageIds = emptySet()
            capsuleMessageId = null
            reactingMessageId = null
            viewingReactionsMessageId = null
            closeEmojiPickerImmediately()
            isSearchMode = true
            searchQuery = ""
            currentMatchIndex = 0
            matchingMessageIds = emptyList()
            fallbackSearchMessageId = null
        }
    }

    // Release expanded RAM pages & transient thumbnail/emoji caches when leaving ChatScreen
    DisposableEffect(Unit) {
        onDispose {
            MediaRenderCache.trimMemory()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                ChatRepository.trimRamWindowToLatest(
                    context = context.applicationContext,
                    keepCount = ChatRepository.DEFAULT_RAM_WINDOW_SIZE
                )
            }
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
                ChatEngine.setTyping(context, false)
                pendingPreviewFromCamera = true
                pendingPreviewMediaType = 1
                pendingPreviewInitialCaption = inputTextFieldValue.text
                pendingPreviewMediaUriString = photoUri.toString()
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

            ChatEngine.setTyping(context, false)
            pendingPreviewFromCamera = false
            pendingPreviewMediaType = mediaType
            pendingPreviewInitialCaption = inputTextFieldValue.text
            pendingPreviewMediaUriString = uri.toString()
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
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = isLightHeader
        }
    }

    DisposableEffect(context, view) {
        val window = (context as? Activity)?.window
        val previousLightStatusBars = window?.let {
            WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars
        }

        onDispose {
            if (window != null && previousLightStatusBars != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = previousLightStatusBars
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            isChatResumed = true
            ChatEngine.setChatScreenActive(context, true)
            ChatIsolate.onChatScreenEntered(context)
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isChatResumed = true
                    ChatEngine.setChatScreenActive(context, true)
                    ChatIsolate.onChatScreenEntered(context)
                }
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> {
                    isChatResumed = false
                    ChatEngine.setTyping(context, false)
                    ChatEngine.setChatScreenActive(context, false)
                    if (event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY) {
                        ChatIsolate.onChatScreenExited(context)
                    }
                }
                else -> {}
            }
        }

        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            isChatResumed = false
            lifecycleOwner.lifecycle.removeObserver(observer)
            ChatEngine.setTyping(context, false)
            ChatEngine.setChatScreenActive(context, false)
            ChatIsolate.onChatScreenExited(context)
        }
    }

    BackHandler {
        when {
            activeViewOnceViewer != null -> {
                ChatIsolate.closeActiveViewer(context)
            }
            showScheduledMessagesDialog -> {
                showScheduledMessagesDialog = false
            }
            viewingReactionsMessageId != null -> {
                viewingReactionsMessageId = null
            }
            capsuleMessageId != null -> {
                capsuleMessageId = null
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
                ChatIsolate.onChatScreenExited(context)
                onBack()
            }
        }
    }

    // Only auto-scroll to bottom when a NEW message arrives at the bottom (not when older chunks prepend at top!)
    val currentNewestMessageId = combinedMessages.lastOrNull()?.id
    LaunchedEffect(currentNewestMessageId) {
        if (currentNewestMessageId != null &&
            currentNewestMessageId != previousNewestMessageId &&
            !isSelectionMode &&
            !isSearchMode
        ) {
            listState.animateScrollToItem(0)
        }
        previousNewestMessageId = currentNewestMessageId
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
                clearStaleBarsForDeleted(targets)
                val viewOnceIds = targets.filterTo(mutableSetOf()) { id ->
                    messageMap[id]?.let { ChatIsolate.isViewOnceMessage(it) } == true
                }
                val normalIds = targets - viewOnceIds
                if (viewOnceIds.isNotEmpty()) {
                    ChatIsolate.deleteViewOnceMessagesForMe(context, viewOnceIds)
                }
                if (normalIds.isNotEmpty()) {
                    coroutineScope.launch {
                        ChatRepository.deleteMessages(context, normalIds)
                    }
                }
            },
            onUnsend = {
                val targets = selectedMessageIds
                selectedMessageIds = emptySet()
                showDeleteDialog = false
                clearStaleBarsForDeleted(targets)
                val viewOnceIds = targets.filterTo(mutableSetOf()) { id ->
                    messageMap[id]?.let { ChatIsolate.isViewOnceMessage(it) } == true
                }
                val normalIds = targets - viewOnceIds
                if (viewOnceIds.isNotEmpty()) {
                    ChatIsolate.unsendViewOnceMessages(context, viewOnceIds)
                }
                if (normalIds.isNotEmpty()) {
                    ChatEngine.unsendMessages(context, normalIds)
                }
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
                        replyToText = if (statusItem.mediaType == 2) "Video" else "Photo",
                        replyToSenderId = statusItem.senderId
                    )
                }
            } else null,
            onDismiss = { viewingSingleStatus = null }
        )
    }

    activeViewOnceViewer?.let { viewer ->
        ViewOnceMediaViewer(
            viewer = viewer,
            onDismiss = {
                ChatIsolate.closeActiveViewer(context)
            }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .onGloballyPositioned { rootLayoutCoordinates = it }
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

        // Match WhatsApp's resting input bar height on gesture navigation while keeping 3-button nav safe
        val isGestureNav = navBarsBottom in 1..with(density) { 36.dp.roundToPx() }
        val restingBottomPx = if (isGestureNav) {
            (navBarsBottom - with(density) { 4.dp.roundToPx() }).coerceAtLeast(with(density) { 16.dp.roundToPx() })
        } else {
            navBarsBottom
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
            maxOf(imeBottom, restingBottomPx)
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
                        searchJob?.cancel()
                        if (newQuery.isEmpty()) {
                            currentMatchIndex = 0
                            matchingMessageIds = emptyList()
                            fallbackSearchMessageId = null
                            highlightTimerJob?.cancel()
                            highlightedMessageId = null
                        } else {
                            searchJob = coroutineScope.launch {
                                val updatedEval = ChatRepository.searchAllHistory(
                                    context = context,
                                    query = newQuery
                                )
                                matchingMessageIds = updatedEval.matchingMessageIds
                                fallbackSearchMessageId = updatedEval.fallbackScrollMessageId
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
                            ?: fallbackSearchMessageId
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
                        val normalIds = selectedMessageIds.filterTo(mutableSetOf()) { id ->
                            messageMap[id]?.let { !ChatIsolate.isViewOnceMessage(it) } == true
                        }
                        if (normalIds.isNotEmpty()) {
                            ChatTool.copyMessagesToClipboard(context, messagesList, normalIds)
                        }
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
                        ChatIsolate.onChatScreenExited(context)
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
                    .onGloballyPositioned { coords ->
                        val top = coords.positionInWindow().y
                        chatViewportTopInWindow = top
                        chatViewportBottomInWindow = top + coords.size.height
                    }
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
                            if (capsuleMessageId != null) {
                                capsuleMessageId = null
                            }
                            if (reactingMessageId != null) {
                                reactingMessageId = null
                            }
                            if (isEmojiPickerOpen) {
                                closeEmojiPickerImmediately()
                            }
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        },
                    contentPadding = PaddingValues(top = 8.dp, bottom = 0.dp),
                    verticalArrangement = Arrangement.Bottom
                ) {
                    item(key = "partner_typing_indicator") {
                        TypingIndicatorBubbleRow(
                            isVisible = partnerPresence.isTyping
                        )
                    }

                    itemsIndexed(reversedDisplayItems, key = { _, item -> item.message.id }) { index, displayItem ->
                        val message = displayItem.message
                        val isOutgoing = message.senderId == myCode
                        val isSelected = selectedMessageIds.contains(message.id)
                        val isHighlighted = message.id == highlightedMessageId
                        val shouldAnimateEntry = hasCapturedBaseline &&
                            index <= 2 &&
                            !initialKnownIds.contains(message.id) &&
                            !completedEntryAnimationIds.contains(message.id)
                        val replyToMsg = message.replyToId?.let { messageMap[it] }

                        val replyToStatus = remember(message.replyToId, myStatuses, partnerStatuses) {
                            ChatTool.resolveReplyToStatus(message.replyToId, myStatuses, partnerStatuses)
                        }

                        val isStatusActive = replyToStatus != null

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem(
                                    fadeInSpec = null,
                                    placementSpec = null,
                                    fadeOutSpec = tween(
                                        durationMillis = 150,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                        ) {
                            if (displayItem.isFirstInDay && displayItem.dateHeaderText.isNotEmpty()) {
                                DateSeparatorPill(
                                    text = displayItem.dateHeaderText,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            top = if (index == reversedDisplayItems.lastIndex) 4.dp else 12.dp,
                                            bottom = 10.dp
                                        )
                                )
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
                                isFirstInSenderGroup = displayItem.isFirstInSenderGroup,
                                isLastInGroup = displayItem.isLastInGroup,
                                isLastInSenderGroup = displayItem.isLastInSenderGroup,
                                isBottomMostMessage = (index == 0 && !partnerPresence.isTyping),
                                shouldAnimateEmoji = (message.id in activeAnimatedEmojiIds),
                                isScrollSettled = isScrollSettled,
                                myCode = myCode,
                                partnerDisplayName = partnerDisplayName,
                                onToggleSelect = { id ->
                                    toggleSelection(id)
                                },
                                onSwipeToReply = { targetMsg ->
                                    if (!isSelectionMode && !ChatIsolate.isViewOnceMessage(targetMsg)) {
                                        if (isSearchMode) {
                                            exitSearchMode()
                                        }
                                        capsuleMessageId = null
                                        editingMessage = null
                                        replyingToMessage = targetMsg
                                    }
                                },
                                onReplyClick = { targetReplyId ->
                                    if (isSelectionMode) {
                                        toggleSelection(message.id)
                                    } else {
                                        capsuleMessageId = null
                                        val foundStatus = ChatTool.resolveReplyToStatus(
                                            replyToId = targetReplyId,
                                            myStatuses = myStatuses,
                                            partnerStatuses = partnerStatuses
                                        )

                                        if (foundStatus != null) {
                                            viewingSingleStatus = foundStatus
                                        } else if (!targetReplyId.startsWith("STATUS_")) {
                                            scrollToAndHighlightMessage(targetMessageId = targetReplyId)
                                        }
                                    }
                                },
                                onDoubleTapReact = { targetId, tapWindowOffset ->
                                    val targetMsg = messageMap[targetId]
                                    if (!isSelectionMode && (targetMsg == null || !ChatIsolate.isViewOnceMessage(targetMsg))) {
                                        if (isSearchMode) {
                                            exitSearchMode()
                                        }
                                        reactingMessageId = null
                                        viewingReactionsMessageId = null
                                        closeEmojiPickerImmediately()
                                        capsuleTapWindowOffset = tapWindowOffset
                                        capsuleMessageId = targetId
                                    }
                                },
                                onReactionBadgeClick = { targetMsg ->
                                    if (isSelectionMode) {
                                        toggleSelection(targetMsg.id)
                                    } else {
                                        capsuleMessageId = null
                                        viewingReactionsMessageId = targetMsg.id
                                    }
                                },
                                onOpenViewOnce = { targetId ->
                                    capsuleMessageId = null
                                    ChatIsolate.openViewOnceMedia(context, targetId)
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
                        capsuleMessageId = null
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
                            capsuleMessageId = null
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
                            capsuleMessageId = null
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
                            capsuleMessageId = null
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            closeEmojiPickerImmediately()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            val uri = ChatTool.createCameraCaptureUri(context)
                            tempCameraUriString = uri.toString()
                            cameraLauncher.launch(uri)
                        },
                        onGalleryClick = {
                            capsuleMessageId = null
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            closeEmojiPickerImmediately()
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            galleryLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        onStickerReceived = { stickerUri ->
                            capsuleMessageId = null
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
                                if (reversedDisplayItems.isNotEmpty()) {
                                    listState.animateScrollToItem(0)
                                }
                            }
                        },
                        onScheduleSend = {
                            val cleanText = inputTextFieldValue.text.trim()
                            if (cleanText.isNotEmpty() && editingMessage == null) {
                                capsuleMessageId = null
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
                                        if (reversedDisplayItems.isNotEmpty()) {
                                            listState.animateScrollToItem(0)
                                        }
                                    }
                                }
                            }
                        },
                        onOpenScheduledMessages = {
                            capsuleMessageId = null
                            if (isSearchMode) {
                                exitSearchMode()
                            }
                            closeEmojiPickerImmediately()
                            showScheduledMessagesDialog = true
                        },
                        onSend = {
                            val cleanText = inputTextFieldValue.text.trim()
                            if (cleanText.isNotEmpty()) {
                                capsuleMessageId = null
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
                                        if (reversedDisplayItems.isNotEmpty()) {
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
                                recordToTypingRecents = false,
                                onEmojiClick = { emojiStr ->
                                    val targetId = reactingMessageId
                                    if (targetId != null) {
                                        applyReactionSelection(targetId, emojiStr)
                                    }
                                    reactingMessageId = null
                                },
                                onBackspaceClick = null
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
                                recordToTypingRecents = true,
                                onEmojiClick = { emojiStr ->
                                    inputTextFieldValue = ChatTool.insertEmojiAtSelection(
                                        currentValue = inputTextFieldValue,
                                        emojiStr = emojiStr
                                    )
                                },
                                onBackspaceClick = {
                                    inputTextFieldValue = ChatTool.deletePreviousGraphemeOrSelection(
                                        currentValue = inputTextFieldValue
                                    )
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
                                        if (reversedDisplayItems.isNotEmpty()) {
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

        val activeCapsuleMessage = capsuleMessageId?.let { messageMap[it] }
        if (activeCapsuleMessage != null) {
            val rootOriginInWindow = rootLayoutCoordinates?.positionInWindow() ?: Offset.Zero
            val viewportTopInRoot = (chatViewportTopInWindow - rootOriginInWindow.y).coerceAtLeast(0f)
            val viewportBottomInRoot = if (chatViewportBottomInWindow > 0f) {
                (chatViewportBottomInWindow - rootOriginInWindow.y).coerceAtLeast(viewportTopInRoot)
            } else {
                currentRootHeightPx.toFloat()
            }
            val tapInRoot = Offset(
                x = capsuleTapWindowOffset.x - rootOriginInWindow.x,
                y = capsuleTapWindowOffset.y - rootOriginInWindow.y
            )
            val safetyPadPx = with(density) { 6.dp.toPx() }

            ReactionCapsuleOverlay(
                messageId = activeCapsuleMessage.id,
                currentMyReaction = activeCapsuleMessage.reactions[myCode],
                isOutgoing = activeCapsuleMessage.senderId == myCode,
                tapOffsetInContainer = tapInRoot,
                containerWidthPx = constraints.maxWidth,
                containerHeightPx = constraints.maxHeight,
                topSafeBoundaryPx = viewportTopInRoot + safetyPadPx,
                bottomSafeBoundaryPx = (viewportBottomInRoot - safetyPadPx).coerceAtLeast(viewportTopInRoot + safetyPadPx),
                onEmojiSelect = { emojiStr ->
                    applyReactionSelection(activeCapsuleMessage.id, emojiStr)
                    capsuleMessageId = null
                },
                onPlusClick = {
                    val targetId = activeCapsuleMessage.id
                    capsuleMessageId = null
                    closeEmojiPickerImmediately()
                    if (isKeyboardActuallyOpen) {
                        keyboardController?.hide()
                    }
                    reactingMessageId = targetId
                    coroutineScope.launch {
                        val targetIndex = reversedDisplayItems.indexOfFirst { it.message.id == targetId }
                        if (targetIndex >= 0) {
                            ChatTool.adjustScrollForReactionPicker(
                                listState = listState,
                                listItemIndex = targetIndex + 1,
                                pickerTotalHeightPx = with(density) { (cachedKeyboardHeightDp + 48f).dp.roundToPx() },
                                currentBottomInsetPx = maxOf(liveKeyboardHeightPx, navBarsBottom),
                                topPaddingPx = with(density) { 10.dp.roundToPx() }
                            )
                        }
                    }
                },
                onDismiss = {
                    capsuleMessageId = null
                }
            )
        }

        ReactionDetailsBottomSheet(
            visible = liveViewingMessage != null && liveViewingMessage.reactions.isNotEmpty(),
            message = liveViewingMessage,
            myCode = myCode,
            partnerDisplayName = partnerDisplayName,
            myAvatarUrl = myAvatarUrl,
            partnerAvatarUrl = effectiveAvatarUrl,
            onRemoveMyReaction = { targetId ->
                ChatEngine.setReaction(context, targetId, "")
                ReactionFrequencyHelper.removeReaction(context, targetId)
            },
            onDismiss = { viewingReactionsMessageId = null }
        )

        val previewUriString = pendingPreviewMediaUriString
        if (previewUriString != null) {
            ChatMediaPreview(
                mediaUri = Uri.parse(previewUriString),
                mediaType = pendingPreviewMediaType,
                initialCaption = pendingPreviewInitialCaption,
                onBackToGallery = {
                    val fromCamera = pendingPreviewFromCamera
                    pendingPreviewMediaUriString = null
                    pendingPreviewInitialCaption = ""
                    pendingPreviewFromCamera = false
                    if (fromCamera) {
                        val uri = ChatTool.createCameraCaptureUri(context)
                        tempCameraUriString = uri.toString()
                        cameraLauncher.launch(uri)
                    } else {
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    }
                },
                onSend = { caption ->
                    val uri = Uri.parse(previewUriString)
                    val mediaType = pendingPreviewMediaType
                    val sendAsViewOnce = ChatIsolate.isViewOnceArmedFlow.value
                    pendingPreviewMediaUriString = null
                    pendingPreviewInitialCaption = ""
                    pendingPreviewFromCamera = false
                    ChatEngine.setTyping(context, false)
                    if (sendAsViewOnce) {
                        ChatIsolate.sendViewOnceMedia(
                            context = context,
                            mediaUri = uri,
                            mediaType = mediaType,
                            caption = caption.trim()
                        )
                    } else {
                        ChatEngine.sendMediaMessage(
                            context = context,
                            mediaUri = uri,
                            mediaType = mediaType,
                            caption = caption.trim(),
                            replyToId = replyingToMessage?.id,
                            replyToText = replyingToMessage?.text,
                            replyToSenderId = replyingToMessage?.senderId
                        )
                    }
                    inputTextFieldValue = TextFieldValue("")
                    replyingToMessage = null
                    editingMessage = null
                    coroutineScope.launch {
                        if (reversedDisplayItems.isNotEmpty()) {
                            listState.animateScrollToItem(0)
                        }
                    }
                }
            )
        }
    }
}
