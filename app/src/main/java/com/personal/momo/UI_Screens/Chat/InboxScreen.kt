package com.personal.momo.UI_Screens.Chat

import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Preference.ChatPreferenceMenuAction
import com.personal.momo.UI_Screens.Chat.Preference.ChatPreferenceOption
import com.personal.momo.UI_Screens.Chat.Preference.NotificationModeAppliedToast
import com.personal.momo.UI_Screens.Chat.Preference.PrefCountDialog
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameDialog
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefNotificationDialog
import com.personal.momo.UI_Screens.Chat.Preference.PrefPlayer
import com.personal.momo.UI_Screens.Chat.Preference.PrefPlayerUpdate
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileDialog
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefSearchManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefWallpaperDialog
import com.personal.momo.UI_Screens.Chat.Preference.PrefWallpaperManager
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.MomoRedLight
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private val InboxPendingClockIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InboxPendingClock",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val InboxPhotoCameraIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InboxPhotoCameraIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M9 2L7.17 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2h-3.17L15 2H9zm3 15c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val InboxVideoCameraIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InboxVideoCameraIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M17 10.5V7c0-.55-.45-1-1-1H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.55 0 1-.45 1-1v-3.5l4 4v-11l-4 4z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val InboxStickerIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InboxStickerIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M18.5 3h-13C4.12 3 3 4.12 3 5.5v13C3 19.88 4.12 21 5.5 21H14l7-7V5.5C21 4.12 19.88 3 18.5 3zM9 9.5c.83 0 1.5.67 1.5 1.5s-.67 1.5-1.5 1.5-1.5-.67-1.5-1.5.67-1.5 1.5-1.5zm3 6.5c-1.84 0-3.41-1.08-4.13-2.64h8.26c-.72 1.56-2.29 2.64-4.13 2.64zm3-3.5c-.83 0-1.5-.67-1.5-1.5s.67-1.5 1.5-1.5 1.5.67 1.5 1.5-.67 1.5-1.5 1.5zm-1.5 6.75V15c0-.83.67-1.5 1.5-1.5h4.25L13.5 19.25z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val PlusIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Plus",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val InboxDoubleTickIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InboxDoubleTick",
        defaultWidth = 21.5.dp,
        defaultHeight = 16.5.dp,
        viewportWidth = 31.6f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).addPath(
        pathData = PathParser().parsePathString(
            "M15.52 15.09L16.6 16.17 27.19 5.59 28.6 7 16.6 19 14.1 16.5z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

@Composable
fun InboxScreen(
    onChatClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentUserId by CacheManager.appUserIdFlow.collectAsState()
    val fallbackAvatarUrl by CacheManager.avatarUrlFlow.collectAsState()
    val messages by ChatRepository.messagesFlow.collectAsState()
    val partnerPresence by ChatEngine.partnerPresenceFlow.collectAsState()

    val isMomo = currentUserId.equals("Momo", ignoreCase = true)
    val mySenderCode = if (isMomo) 2 else 1

    val dynamicPartnerName by PrefNameManager.partnerDisplayNameFlow.collectAsState()
    val partnerDisplayName = dynamicPartnerName.ifBlank { if (isMomo) "Kanu" else "Momo" }

    val partnerChatAvatar by PrefProfileManager.partnerAvatarUrlFlow.collectAsState()
    val effectiveAvatarUrl = partnerChatAvatar.ifBlank { fallbackAvatarUrl }

    val myAvatarUrl by PrefProfileManager.myAvatarUrlFlow.collectAsState()

    val myStatuses by StatusEngine.myStatusesFlow.collectAsState()
    val partnerStatuses by StatusEngine.partnerStatusesFlow.collectAsState()

    var showMessageCountDialog by remember { mutableStateOf(false) }
    var showNotificationDialog by remember { mutableStateOf(false) }
    var showBackgroundDialog by remember { mutableStateOf(false) }
    var showEditNameDialog by remember { mutableStateOf(false) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var showFullScreenAvatar by remember { mutableStateOf(false) }

    var viewingMyStatus by remember { mutableStateOf(false) }
    var viewingPartnerStatus by remember { mutableStateOf(false) }
    var isUploadingStatus by remember { mutableStateOf(false) }
    var isAddRevealed by remember { mutableStateOf(false) }

    var pendingStatusMediaUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingStatusMediaType by rememberSaveable { mutableIntStateOf(1) }

    var toastMessage by remember { mutableStateOf<String?>(null) }
    var toastTriggerKey by remember { mutableIntStateOf(0) }

    val statusMediaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val mimeType = context.contentResolver.getType(uri).orEmpty()
            val isVideo = mimeType.startsWith("video", ignoreCase = true)
            pendingStatusMediaType = if (isVideo) 2 else 1
            pendingStatusMediaUriString = uri.toString()
        }
    }

    LaunchedEffect(Unit) {
        ChatEngine.startEngine(context)
        StatusEngine.startListening(context)
        PrefNameManager.init(context)
        PrefProfileManager.init(context)
        PrefWallpaperManager.init(context)
    }

    LaunchedEffect(toastTriggerKey) {
        if (toastMessage != null) {
            delay(2000L)
            toastMessage = null
        }
    }

    if (showMessageCountDialog) {
        PrefCountDialog(
            messages = messages,
            mySenderCode = mySenderCode,
            onDismiss = { showMessageCountDialog = false }
        )
    }

    if (showNotificationDialog) {
        PrefNotificationDialog(
            onDismiss = { showNotificationDialog = false },
            onModeApplied = { selectedMode ->
                showNotificationDialog = false
                toastMessage = selectedMode.appliedToastText
                toastTriggerKey++
            }
        )
    }

    if (showBackgroundDialog) {
        PrefWallpaperDialog(
            partnerDisplayName = partnerDisplayName,
            onDismiss = { showBackgroundDialog = false },
            onWallpaperApplied = { appliedText ->
                showBackgroundDialog = false
                toastMessage = appliedText
                toastTriggerKey++
            }
        )
    }

    if (showEditNameDialog) {
        PrefNameDialog(
            initialName = partnerDisplayName,
            onDismiss = { showEditNameDialog = false },
            onNameSaved = {
                showEditNameDialog = false
                toastMessage = "Name updated"
                toastTriggerKey++
            }
        )
    }

    if (showProfileDialog) {
        PrefProfileDialog(
            onDismiss = { showProfileDialog = false }
        )
    }

    if (showFullScreenAvatar && !effectiveAvatarUrl.isNullOrBlank()) {
        PrefPlayer(
            mediaPath = effectiveAvatarUrl,
            isVideo = false,
            onDismiss = { showFullScreenAvatar = false }
        )
    }

    if (viewingMyStatus && myStatuses.isNotEmpty()) {
        PrefPlayerUpdate(
            statuses = myStatuses,
            displayName = "You",
            avatarUrl = myAvatarUrl,
            isOwnStatus = true,
            onDismiss = { viewingMyStatus = false }
        )
    }

    if (viewingPartnerStatus && partnerStatuses.isNotEmpty()) {
        PrefPlayerUpdate(
            statuses = partnerStatuses,
            displayName = partnerDisplayName,
            avatarUrl = effectiveAvatarUrl,
            isOwnStatus = false,
            onReplySend = { status, replyText ->
                val taggedStatusId = if (status.id.startsWith("STATUS_")) status.id else "STATUS_${status.id}"
                ChatEngine.sendMessage(
                    context = context,
                    text = replyText,
                    replyToId = taggedStatusId,
                    replyToText = if (status.mediaType == 2) "Video" else "Photo",
                    replyToSenderId = status.senderId
                )
            },
            onDismiss = { viewingPartnerStatus = false }
        )
    }

    val statusPreviewUriString = pendingStatusMediaUriString
    if (statusPreviewUriString != null) {
        Dialog(
            onDismissRequest = {
                pendingStatusMediaUriString = null
            },
            properties = DialogProperties(
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            val dialogView = LocalView.current
            SideEffect {
                var currentParent = dialogView.parent
                var dialogWindow = (dialogView as? DialogWindowProvider)?.window
                while (dialogWindow == null && currentParent != null) {
                    if (currentParent is DialogWindowProvider) {
                        dialogWindow = currentParent.window
                        break
                    }
                    currentParent = currentParent.parent
                }
                if (dialogWindow != null) {
                    WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
                    dialogWindow.setLayout(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    dialogWindow.setBackgroundDrawable(ColorDrawable(AndroidColor.BLACK))
                    dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
                    dialogWindow.clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION)
                    dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                    @Suppress("DEPRECATION")
                    dialogWindow.statusBarColor = AndroidColor.TRANSPARENT
                    @Suppress("DEPRECATION")
                    dialogWindow.navigationBarColor = AndroidColor.TRANSPARENT
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        dialogWindow.isNavigationBarContrastEnforced = false
                        dialogWindow.isStatusBarContrastEnforced = false
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val attrs = dialogWindow.attributes
                        if (attrs.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                            attrs.layoutInDisplayCutoutMode =
                                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                            dialogWindow.attributes = attrs
                        }
                    }
                    dialogWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                    val controller = WindowCompat.getInsetsController(dialogWindow, dialogView)
                    controller.isAppearanceLightStatusBars = false
                    controller.isAppearanceLightNavigationBars = false
                }
            }

            ChatMediaPreview(
                mediaUri = Uri.parse(statusPreviewUriString),
                mediaType = pendingStatusMediaType,
                initialCaption = "",
                onBackToGallery = {
                    pendingStatusMediaUriString = null
                    statusMediaPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                onSend = { caption ->
                    val uri = Uri.parse(statusPreviewUriString)
                    val isVideo = pendingStatusMediaType == 2
                    pendingStatusMediaUriString = null
                    StatusEngine.uploadStatus(
                        context = context,
                        mediaUri = uri,
                        isVideo = isVideo,
                        caption = caption.trim(),
                        onProgress = { isUploadingStatus = it },
                        onComplete = { isUploadingStatus = false }
                    )
                }
            )
        }
    }

    val lastMsg = messages.lastOrNull()
    val lastMsgMediaType = lastMsg?.mediaType ?: 0
    val lastMessageText = remember(lastMsg) {
        when {
            lastMsg == null -> "Tap to start chatting"
            lastMsg.mediaType == 1 -> lastMsg.text.ifBlank { "Photo" }
            lastMsg.mediaType == 2 -> lastMsg.text.ifBlank { "Video" }
            lastMsg.mediaType == 3 -> "Sticker"
            else -> lastMsg.text.ifBlank { "Tap to start chatting" }
        }
    }

    val lastTimestamp = lastMsg?.timestamp ?: 0L
    val isOutgoing = lastMsg != null && lastMsg.senderId == mySenderCode
    val deliveryStatus = lastMsg?.status ?: -1
    val unreadCount = remember(messages, mySenderCode) {
        messages.count { it.senderId != mySenderCode && it.status < 3 }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "MomoChat",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .bounceClick(scaleDown = 0.94f) {
                                PrefSearchManager.requestOpenSearchOnChatLaunch()
                                onChatClick()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    ChatPreferenceMenuAction(
                        onOptionSelected = { option ->
                            when (option) {
                                ChatPreferenceOption.MESSAGE_COUNT -> {
                                    showMessageCountDialog = true
                                }
                                ChatPreferenceOption.NOTIFICATION -> {
                                    showNotificationDialog = true
                                }
                                ChatPreferenceOption.BACKGROUND -> {
                                    showBackgroundDialog = true
                                }
                                ChatPreferenceOption.EDIT_NAME -> {
                                    showEditNameDialog = true
                                }
                                ChatPreferenceOption.PROFILE -> {
                                    showProfileDialog = true
                                }
                                else -> {}
                            }
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = "Updates",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )

            MyStatusRow(
                myAvatarUrl = myAvatarUrl,
                statuses = myStatuses,
                isUploading = isUploadingStatus,
                isAddRevealed = isAddRevealed,
                onRevealChange = { isAddRevealed = it },
                onAddClick = {
                    isAddRevealed = false
                    statusMediaPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                onViewStatus = { viewingMyStatus = true }
            )

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Chats",
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )

            InboxChatRow(
                partnerName = partnerDisplayName,
                avatarUrl = effectiveAvatarUrl,
                partnerStatuses = partnerStatuses,
                lastMessage = lastMessageText,
                lastMessageMediaType = lastMsgMediaType,
                timestamp = lastTimestamp,
                isOutgoing = isOutgoing,
                deliveryStatus = deliveryStatus,
                unreadCount = unreadCount,
                isPartnerTyping = partnerPresence.isTyping,
                onAvatarClick = {
                    if (partnerStatuses.isNotEmpty()) {
                        viewingPartnerStatus = true
                    } else if (!effectiveAvatarUrl.isNullOrBlank()) {
                        showFullScreenAvatar = true
                    }
                },
                onClick = onChatClick
            )
        }

        NotificationModeAppliedToast(
            message = toastMessage,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 88.dp)
        )
    }
}

@Composable
private fun MyStatusRow(
    myAvatarUrl: String?,
    statuses: List<StatusItem>,
    isUploading: Boolean,
    isAddRevealed: Boolean,
    onRevealChange: (Boolean) -> Unit,
    onAddClick: () -> Unit,
    onViewStatus: () -> Unit
) {
    val hasStatus = statuses.isNotEmpty()
    val latestStatus = statuses.lastOrNull()

    val draggableState = rememberDraggableState { delta ->
        if (hasStatus) {
            if (delta < -14f) {
                onRevealChange(true)
            } else if (delta > 14f) {
                onRevealChange(false)
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .draggable(
                state = draggableState,
                orientation = Orientation.Horizontal,
                enabled = hasStatus
            )
            .clickable {
                if (!hasStatus) {
                    onAddClick()
                } else {
                    if (isAddRevealed) {
                        onRevealChange(false)
                    } else {
                        onViewStatus()
                    }
                }
            },
        color = MaterialTheme.colorScheme.background
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(60.dp),
                contentAlignment = Alignment.Center
            ) {
                SegmentedStatusRing(
                    statusCount = statuses.size,
                    ringGap = 2.5.dp,
                    strokeWidth = 2.5.dp
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                shape = CircleShape
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!myAvatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = myAvatarUrl,
                                contentDescription = "My Avatar",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(28.dp)
                            )
                        }

                        if (isUploading) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.55f)),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Color.White,
                                    strokeWidth = 2.5.dp
                                )
                            }
                        }
                    }
                }

                if (!hasStatus && !isUploading) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(MomoPrimaryGradient)
                            .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = PlusIcon,
                            contentDescription = "Add Update",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = if (hasStatus) "You" else "Add update",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeight = 21.sp
                    )
                )

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = if (hasStatus && latestStatus != null) {
                        formatStatusTime(latestStatus.timestamp)
                    } else {
                        "Disappears after 24 hours"
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeight = 17.sp
                    )
                )
            }

            AnimatedVisibility(
                visible = isAddRevealed && hasStatus,
                enter = slideInHorizontally(
                    initialOffsetX = { it },
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
                ) + fadeIn(animationSpec = tween(200)),
                exit = slideOutHorizontally(
                    targetOffsetX = { it },
                    animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                ) + fadeOut(animationSpec = tween(180))
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 10.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(MomoPrimaryGradient)
                        .bounceClick(scaleDown = 0.94f) {
                            onAddClick()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = PlusIcon,
                        contentDescription = "Add More Updates",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InboxChatRow(
    partnerName: String,
    avatarUrl: String?,
    partnerStatuses: List<StatusItem>,
    lastMessage: String,
    lastMessageMediaType: Int = 0,
    timestamp: Long,
    isOutgoing: Boolean,
    deliveryStatus: Int,
    unreadCount: Int,
    isPartnerTyping: Boolean,
    onAvatarClick: () -> Unit,
    onClick: () -> Unit
) {
    val formattedTime = remember(timestamp) {
        formatChatTimestamp(timestamp)
    }
    val subtitleColor = if (unreadCount > 0) {
        MaterialTheme.colorScheme.onBackground.copy(alpha = 0.88f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onClick()
            },
        color = MaterialTheme.colorScheme.background
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(60.dp),
                contentAlignment = Alignment.Center
            ) {
                SegmentedStatusRing(
                    statusCount = partnerStatuses.size,
                    ringGap = 2.5.dp,
                    strokeWidth = 2.5.dp
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                                shape = CircleShape
                            )
                            .clickable {
                                onAvatarClick()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (!avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = avatarUrl,
                                contentDescription = "Partner Avatar",
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = "Avatar Fallback",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                EmojiText(
                    text = partnerName,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeight = 21.sp
                    )
                )

                Spacer(modifier = Modifier.height(3.5.dp))

                if (isPartnerTyping) {
                    Text(
                        text = "typing...",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            brush = MomoPrimaryGradient,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeight = 19.sp
                        )
                    )
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isOutgoing && deliveryStatus in 0..3) {
                            MessageStatusTicks(status = deliveryStatus)
                            Spacer(modifier = Modifier.width(5.dp))
                        }

                        when (lastMessageMediaType) {
                            1 -> {
                                Icon(
                                    imageVector = InboxPhotoCameraIcon,
                                    contentDescription = "Photo",
                                    tint = subtitleColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.5.dp))
                            }
                            2 -> {
                                Icon(
                                    imageVector = InboxVideoCameraIcon,
                                    contentDescription = "Video",
                                    tint = subtitleColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.5.dp))
                            }
                            3 -> {
                                Icon(
                                    imageVector = InboxStickerIcon,
                                    contentDescription = "Sticker",
                                    tint = subtitleColor,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.5.dp))
                            }
                        }

                        EmojiText(
                            text = lastMessage,
                            fontSize = 14.5.sp,
                            fontWeight = if (unreadCount > 0) FontWeight.Medium else FontWeight.Normal,
                            color = subtitleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                lineHeight = 19.sp
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.Center
            ) {
                if (formattedTime.isNotEmpty()) {
                    Text(
                        text = formattedTime,
                        fontSize = 12.5.sp,
                        fontWeight = if (unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (unreadCount > 0)
                            MomoRedLight
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }

                Spacer(modifier = Modifier.height(5.dp))

                if (unreadCount > 0) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 21.dp, minHeight = 21.dp)
                            .clip(CircleShape)
                            .background(MomoPrimaryGradient)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (unreadCount > 99) "99+" else unreadCount.toString(),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            lineHeight = 12.sp
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.height(21.dp))
                }
            }
        }
    }
}

@Composable
private fun MessageStatusTicks(status: Int) {
    when (status) {
        0 -> {
            Icon(
                imageVector = InboxPendingClockIcon,
                contentDescription = "Pending",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(15.5.dp)
            )
        }
        1 -> {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Sent",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.70f),
                modifier = Modifier.size(16.5.dp)
            )
        }
        2 -> {
            Icon(
                imageVector = InboxDoubleTickIcon,
                contentDescription = "Delivered",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.70f),
                modifier = Modifier.size(width = 21.5.dp, height = 16.5.dp)
            )
        }
        3 -> {
            Icon(
                imageVector = InboxDoubleTickIcon,
                contentDescription = "Read",
                tint = AquaMintColor,
                modifier = Modifier.size(width = 21.5.dp, height = 16.5.dp)
            )
        }
    }
}

private fun formatChatTimestamp(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return try {
        val msgDateTime = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(timestamp),
            ZoneId.systemDefault()
        )
        val msgDate = msgDateTime.toLocalDate()
        val today = LocalDate.now()

        if (msgDate.isEqual(today)) {
            val timeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
            msgDateTime.format(timeFormatter).lowercase(Locale.ENGLISH)
        } else {
            val currentSunday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
            val currentSaturday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SATURDAY))

            val isCurrentWeek = !msgDate.isBefore(currentSunday) && !msgDate.isAfter(currentSaturday)

            if (isCurrentWeek) {
                val dayFormatter = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
                msgDate.format(dayFormatter)
            } else {
                val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yy", Locale.ENGLISH)
                msgDate.format(dateFormatter)
            }
        }
    } catch (_: Exception) {
        ""
    }
}
