package com.personal.momo.UI_Screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.momo.UI_Screens.Call.CallManager
import com.personal.momo.UI_Screens.Call.CallScreen
import com.personal.momo.UI_Screens.Chat.ChatEngine
import com.personal.momo.UI_Screens.Chat.ChatMediaPreview
import com.personal.momo.UI_Screens.Chat.ChatScreen
import com.personal.momo.UI_Screens.Chat.Companion.CompanionGuestCallUnavailableScreen
import com.personal.momo.UI_Screens.Chat.Companion.CompanionSessionStore
import com.personal.momo.UI_Screens.Chat.InboxScreen
import com.personal.momo.UI_Screens.Chat.StatusEngine
import kotlinx.coroutines.launch

private val ChatTabIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ChatTabIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M20 2H4c-1.1 0-2 .9-2 2v18l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val CallTabIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CallTabIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M6.62 10.79c1.44 2.83 3.76 5.14 6.59 6.59l2.2-2.2c.27-.27.67-.36 1.02-.24 1.12.37 2.33.57 3.57.57.55 0 1 .45 1 1V20c0 .55-.45 1-1 1-9.39 0-17-7.61-17-17 0-.55.45-1 1-1h3.5c.55 0 1 .45 1 1 0 1.25.2 2.45.57 3.57.11.35.03.74-.25 1.02l-2.2 2.2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val DarkGlassDockBackgroundBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xEE2A2C38),
        Color(0xF5181922)
    )
)

private val DarkGlassDockBorderBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.24f),
        Color.White.copy(alpha = 0.08f)
    )
)

private val LightGlassDockBackgroundBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xFAFFFFFF),
        Color(0xF2F3F4F8)
    )
)

private val LightGlassDockBorderBrush = Brush.verticalGradient(
    colors = listOf(
        Color.Black.copy(alpha = 0.08f),
        Color.Black.copy(alpha = 0.14f)
    )
)

@Composable
fun WindowScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isGuestMode by CompanionSessionStore.isGuestModeFlow.collectAsState()
    val pagerState = rememberPagerState(
        initialPage = 0,
        pageCount = { 2 }
    )

    var isInChatDetail by remember { mutableStateOf(false) }
    var isUploadingStatus by remember { mutableStateOf(false) }
    var pendingStatusMediaUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingStatusMediaType by rememberSaveable { mutableIntStateOf(1) }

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

    val statusPreviewUriString = pendingStatusMediaUriString

    LaunchedEffect(Unit) {
        if (!CompanionSessionStore.isGuestMode) {
            ChatEngine.startEngine(context)
        }
    }

    BackHandler(
        enabled = statusPreviewUriString == null &&
            (isGuestMode || (!CallManager.isIncomingCall && (!CallManager.isCallActive || CallManager.isCallMinimized)))
    ) {
        if (isInChatDetail) {
            isInChatDetail = false
        } else if (pagerState.currentPage != 0) {
            coroutineScope.launch {
                pagerState.animateScrollToPage(0)
            }
        } else {
            onBack()
        }
    }

    if (!isGuestMode && (CallManager.isIncomingCall || (CallManager.isCallActive && !CallManager.isCallMinimized))) {
        CallScreen(onBack = onBack)
    } else {
        if (isInChatDetail) {
            ChatScreen(
                onBack = { isInChatDetail = false }
            )
        } else {
            val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
            val dockSurfaceColor = if (isDarkTheme) Color(0xF2181920) else Color(0xF5FFFFFF)
            val dockBackgroundBrush = if (isDarkTheme) DarkGlassDockBackgroundBrush else LightGlassDockBackgroundBrush
            val dockBorderBrush = if (isDarkTheme) DarkGlassDockBorderBrush else LightGlassDockBorderBrush
            val unselectedTabContentColor = if (isDarkTheme) {
                Color.White.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = statusPreviewUriString == null,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        0 -> {
                            InboxScreen(
                                onChatClick = {
                                    isInChatDetail = true
                                },
                                isUploadingStatus = isUploadingStatus,
                                onPickStatusMedia = {
                                    statusMediaPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                                    )
                                }
                            )
                        }
                        1 -> {
                            // [COMPANION] Show Host-only info card on Call tab when running in Guest mode
                            if (isGuestMode) {
                                CompanionGuestCallUnavailableScreen(
                                    onBackToChat = {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(0)
                                        }
                                    }
                                )
                            } else {
                                CallScreen(
                                    onBack = {
                                        coroutineScope.launch {
                                            pagerState.animateScrollToPage(0)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                if (statusPreviewUriString == null) {
                    val scrollProgress = (pagerState.currentPage.toFloat() + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
                    val targetChatFraction = (1f - scrollProgress).coerceIn(0f, 1f)
                    val targetCallFraction = scrollProgress.coerceIn(0f, 1f)

                    val chatPopFraction by animateFloatAsState(
                        targetValue = targetChatFraction,
                        animationSpec = spring(
                            dampingRatio = 0.62f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "ChatPopFraction"
                    )

                    val callPopFraction by animateFloatAsState(
                        targetValue = targetCallFraction,
                        animationSpec = spring(
                            dampingRatio = 0.62f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "CallPopFraction"
                    )

                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(bottom = 18.dp)
                            .width(196.dp)
                            .height(58.dp),
                        shape = RoundedCornerShape(30.dp),
                        color = dockSurfaceColor,
                        border = BorderStroke(1.2.dp, dockBorderBrush),
                        shadowElevation = if (isDarkTheme) 10.dp else 8.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(dockBackgroundBrush)
                                .padding(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val isChatSelected = scrollProgress < 0.5f
                                val chatContentColor = lerp(
                                    start = unselectedTabContentColor,
                                    stop = Color.White,
                                    fraction = chatPopFraction.coerceIn(0f, 1f)
                                )
                                val chatIconScale = 0.88f + 0.12f * chatPopFraction

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(26.dp))
                                        .bounceClick(scaleDown = 0.94f) {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(0)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (chatPopFraction > 0.01f) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val pillScale = 0.35f + 0.65f * chatPopFraction
                                                    scaleX = pillScale
                                                    scaleY = pillScale
                                                    alpha = chatPopFraction.coerceIn(0f, 1f)
                                                }
                                                .clip(RoundedCornerShape(26.dp))
                                                .background(MomoPrimaryGradient)
                                        )
                                    }

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = chatIconScale
                                            scaleY = chatIconScale
                                        }
                                    ) {
                                        Icon(
                                            imageVector = ChatTabIcon,
                                            contentDescription = "Chat",
                                            tint = chatContentColor,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "Chat",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isChatSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = chatContentColor,
                                            style = TextStyle(
                                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                                            )
                                        )
                                    }
                                }

                                val isCallSelected = scrollProgress >= 0.5f
                                val callContentColor = lerp(
                                    start = unselectedTabContentColor,
                                    stop = Color.White,
                                    fraction = callPopFraction.coerceIn(0f, 1f)
                                )
                                val callIconScale = 0.88f + 0.12f * callPopFraction

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(26.dp))
                                        .bounceClick(scaleDown = 0.94f) {
                                            coroutineScope.launch {
                                                pagerState.animateScrollToPage(1)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (callPopFraction > 0.01f) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    val pillScale = 0.35f + 0.65f * callPopFraction
                                                    scaleX = pillScale
                                                    scaleY = pillScale
                                                    alpha = callPopFraction.coerceIn(0f, 1f)
                                                }
                                                .clip(RoundedCornerShape(26.dp))
                                                .background(MomoPrimaryGradient)
                                        )
                                    }

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier.graphicsLayer {
                                            scaleX = callIconScale
                                            scaleY = callIconScale
                                        }
                                    ) {
                                        Icon(
                                            imageVector = CallTabIcon,
                                            contentDescription = "Call",
                                            tint = callContentColor,
                                            modifier = Modifier.size(19.dp)
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "Call",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (isCallSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = callContentColor,
                                            style = TextStyle(
                                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (statusPreviewUriString != null) {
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
        }
    }
}
