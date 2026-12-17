package com.personal.momo.UI_Screens.Chat

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.personal.momo.UI_Screens.MomoRedLight
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val AquaMintColor = Color(0xFF43CEA2)
internal val GlowingPinkAccent = Color(0xFFFFC2D1)
internal val OutgoingDeepRoseBg = Color(0xFF5E081E).copy(alpha = 0.42f)
internal val HighlightFlashColor = Color(0x2825D366)

internal val ReplyIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Reply",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M10 9V5l-7 7 7 7v-4.1c5 0 8.5 1.6 11 5.1-1-5-4-10-11-11z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val QuotePlayIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "QuotePlay",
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

private val QuoteCameraIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "QuoteCameraIcon",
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

private val QuoteVideoIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "QuoteVideoIcon",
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

private val QuoteStickerIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "QuoteStickerIcon",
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

internal val CloseReactionIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CloseReaction",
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

private val WhatsAppDoubleTickIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "WhatsAppDoubleTick",
        defaultWidth = 19.dp,
        defaultHeight = 14.5.dp,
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
internal fun ReactionPickerHeader(
    onCancel: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = Color(0xFF171922),
        border = BorderStroke(width = 1.dp, color = Color(0xFF262936))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "React to message",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.90f),
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )

            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.88f) {
                        onCancel()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CloseReactionIcon,
                    contentDescription = "Cancel",
                    tint = Color.White.copy(alpha = 0.70f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun ReactionDetailsBottomSheet(
    visible: Boolean,
    message: ChatMessage?,
    myCode: Int,
    partnerDisplayName: String,
    myAvatarUrl: String?,
    partnerAvatarUrl: String?,
    onRemoveMyReaction: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    val currentVisible by rememberUpdatedState(visible)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnRemoveMyReaction by rememberUpdatedState(onRemoveMyReaction)

    var cachedMessage by remember { mutableStateOf<ChatMessage?>(null) }
    if (visible && message != null && message.reactions.isNotEmpty()) {
        cachedMessage = message
    }

    var isMounted by remember { mutableStateOf(false) }
    var sheetHeightPx by remember { mutableIntStateOf(0) }
    val progress = remember { Animatable(0f) }

    LaunchedEffect(visible) {
        if (visible && message != null && message.reactions.isNotEmpty()) {
            isMounted = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
            )
        } else if (isMounted) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing)
            )
            isMounted = false
            cachedMessage = null
        }
    }

    val displayedMessage = cachedMessage
    if (!isMounted || displayedMessage == null) return

    val fallbackSheetHeightPx = with(density) { 220.dp.toPx() }
    val effectiveSheetHeightPx = if (sheetHeightPx > 0) sheetHeightPx.toFloat() else fallbackSheetHeightPx
    val currentEffectiveSheetHeightPx by rememberUpdatedState(effectiveSheetHeightPx)

    val partnerCode = if (myCode == 1) 2 else 1
    val myReactionEmoji = displayedMessage.reactions[myCode]
    val partnerReactionEmoji = displayedMessage.reactions[partnerCode]

    val sheetBgColor = MaterialTheme.colorScheme.surface
    val handleColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val avatarFallbackBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val primaryTextColor = MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.48f * progress.value))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (currentVisible) {
                        currentOnDismiss()
                    }
                }
        )

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .onSizeChanged { sheetHeightPx = it.height }
                .graphicsLayer {
                    translationY = effectiveSheetHeightPx * (1f - progress.value)
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .pointerInput(Unit) {
                    var lastDragDelta = 0f
                    detectVerticalDragGestures(
                        onDragStart = {
                            lastDragDelta = 0f
                        },
                        onVerticalDrag = { change, dragAmount ->
                            change.consume()
                            lastDragDelta = dragAmount
                            val targetProgress = (progress.value - (dragAmount / currentEffectiveSheetHeightPx))
                                .coerceIn(0f, 1f)
                            coroutineScope.launch {
                                progress.snapTo(targetProgress)
                            }
                        },
                        onDragEnd = {
                            if (progress.value < 0.68f || lastDragDelta > 18f) {
                                currentOnDismiss()
                            } else {
                                coroutineScope.launch {
                                    progress.animateTo(
                                        targetValue = 1f,
                                        animationSpec = spring(
                                            dampingRatio = 0.85f,
                                            stiffness = Spring.StiffnessMedium
                                        )
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            coroutineScope.launch {
                                progress.animateTo(
                                    targetValue = 1f,
                                    animationSpec = spring(
                                        dampingRatio = 0.85f,
                                        stiffness = Spring.StiffnessMedium
                                    )
                                )
                            }
                        }
                    )
                },
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = sheetBgColor
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(top = 10.dp, bottom = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(handleColor)
                )

                Spacer(modifier = Modifier.height(10.dp))

                if (!myReactionEmoji.isNullOrBlank()) {
                    val myRowInteraction = remember { MutableInteractionSource() }
                    val isMyRowPressed by myRowInteraction.collectIsPressedAsState()
                    val myRowScale by animateFloatAsState(
                        targetValue = if (isMyRowPressed) 0.98f else 1f,
                        animationSpec = tween(durationMillis = 85),
                        label = "reactionMyRowScale"
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = myRowScale
                                scaleY = myRowScale
                            }
                            .clickable(
                                interactionSource = myRowInteraction,
                                indication = null
                            ) {
                                if (currentVisible) {
                                    currentOnRemoveMyReaction(displayedMessage.id)
                                    currentOnDismiss()
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(avatarFallbackBg),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!myAvatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = myAvatarUrl,
                                    contentDescription = "My Avatar",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Text(
                                    text = "Y",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryTextColor,
                                    style = TextStyle(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "You",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = primaryTextColor,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Tap to remove",
                                fontSize = 13.sp,
                                color = secondaryTextColor,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                        }

                        Text(
                            text = myReactionEmoji,
                            fontSize = 24.sp,
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            )
                        )
                    }
                }

                if (!partnerReactionEmoji.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(avatarFallbackBg),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!partnerAvatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = partnerAvatarUrl,
                                    contentDescription = "Partner Avatar",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            } else {
                                Text(
                                    text = partnerDisplayName.take(1).uppercase(Locale.ENGLISH),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = primaryTextColor,
                                    style = TextStyle(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = partnerDisplayName,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = primaryTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                        }

                        Text(
                            text = partnerReactionEmoji,
                            fontSize = 24.sp,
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

@Composable
internal fun QuotedReplySnippet(
    replyMessage: ChatMessage,
    myCode: Int,
    partnerDisplayName: String,
    isOutgoing: Boolean,
    isSelectionMode: Boolean = false,
    onReplyClick: (String) -> Unit,
    onLongPress: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentOnReplyClick by rememberUpdatedState(onReplyClick)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val isReplyFromMe = replyMessage.senderId == myCode
    val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f

    val accentColor = when {
        isReplyFromMe && (isOutgoing || !isLightSurface) -> GlowingPinkAccent
        isReplyFromMe -> MomoRedLight
        !isOutgoing && isLightSurface -> Color(0xFF00897B)
        else -> AquaMintColor
    }
    val senderTitle = if (isReplyFromMe) "You" else partnerDisplayName

    val isMedia = replyMessage.mediaType > 0
    val previewText = when (replyMessage.mediaType) {
        1 -> replyMessage.text.ifBlank { "Photo" }
        2 -> replyMessage.text.ifBlank { "Video" }
        3 -> "Sticker"
        else -> replyMessage.text.ifBlank { "Message" }
    }

    val mediaFile = remember(replyMessage.localPath) {
        val path = replyMessage.localPath
        if (path.isNullOrBlank()) null
        else {
            MediaRenderCache.getFile(path) ?: run {
                val resolved = MomoStorage.resolveLocalMediaFile(context, path)
                if (resolved != null) MediaRenderCache.putFile(path, resolved)
                resolved
            }
        }
    }

    val blurBitmap = remember(replyMessage.blurPreview) {
        val b64 = replyMessage.blurPreview
        if (b64.isNullOrBlank()) null
        else {
            MediaRenderCache.getBlurBitmap(b64) ?: run {
                val decoded = decodeBlurPreviewBitmap(b64)
                if (decoded != null) MediaRenderCache.putBlurBitmap(b64, decoded)
                decoded
            }
        }
    }

    val containerBg = if (isOutgoing) {
        OutgoingDeepRoseBg
    } else if (isLightSurface) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    } else {
        Color.Black.copy(alpha = 0.28f)
    }

    val previewTextColor = if (isOutgoing || !isLightSurface) {
        Color.White.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(11.dp))
            .background(containerBg)
            .pointerInput(replyMessage.id, isSelectionMode) {
                detectChatTapGestures(
                    isSelectionMode = isSelectionMode,
                    onTap = {
                        currentOnReplyClick(replyMessage.id)
                    },
                    onLongPress = {
                        currentOnLongPress()
                    }
                )
            }
            .height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(accentColor)
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 9.dp, end = if (isMedia) 6.dp else 10.dp, top = 6.dp, bottom = 6.dp)
                .widthIn(min = 120.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = senderTitle,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )

            Spacer(modifier = Modifier.height(2.5.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (replyMessage.mediaType) {
                    1 -> {
                        Icon(
                            imageVector = QuoteCameraIcon,
                            contentDescription = "Photo",
                            tint = previewTextColor,
                            modifier = Modifier.size(14.5.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    2 -> {
                        Icon(
                            imageVector = QuoteVideoIcon,
                            contentDescription = "Video",
                            tint = previewTextColor,
                            modifier = Modifier.size(14.5.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    3 -> {
                        Icon(
                            imageVector = QuoteStickerIcon,
                            contentDescription = "Sticker",
                            tint = previewTextColor,
                            modifier = Modifier.size(14.5.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                }

                Text(
                    text = previewText,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = previewTextColor,
                    lineHeight = 17.sp,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }

        if (isMedia) {
            Box(
                modifier = Modifier
                    .padding(end = 5.dp, top = 5.dp, bottom = 5.dp)
                    .size(42.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center
            ) {
                if (mediaFile != null || blurBitmap != null) {
                    AsyncImage(
                        model = mediaFile ?: blurBitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }

                if (replyMessage.mediaType == 2) {
                    Box(
                        modifier = Modifier
                            .size(19.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = QuotePlayIcon,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BubbleStatusTicks(status: Int) {
    val defaultTickColor = Color.White.copy(alpha = 0.82f)
    val readTickAquaMint = AquaMintColor

    Box(
        modifier = Modifier.width(19.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        when (status) {
            0 -> {
                Icon(
                    imageVector = Icons.Outlined.Schedule,
                    contentDescription = "Pending",
                    tint = defaultTickColor,
                    modifier = Modifier.size(14.5.dp)
                )
            }
            1 -> {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Sent",
                    tint = defaultTickColor,
                    modifier = Modifier.size(14.5.dp)
                )
            }
            2 -> {
                Icon(
                    imageVector = WhatsAppDoubleTickIcon,
                    contentDescription = "Delivered",
                    tint = defaultTickColor,
                    modifier = Modifier.size(width = 19.dp, height = 14.5.dp)
                )
            }
            3 -> {
                Icon(
                    imageVector = WhatsAppDoubleTickIcon,
                    contentDescription = "Read",
                    tint = readTickAquaMint,
                    modifier = Modifier.size(width = 19.dp, height = 14.5.dp)
                )
            }
        }
    }
}

internal fun isSameMinute(t1: Long, t2: Long): Boolean {
    if (t1 <= 0L || t2 <= 0L) return false
    return try {
        val dt1 = LocalDateTime.ofInstant(Instant.ofEpochMilli(t1), ZoneId.systemDefault())
        val dt2 = LocalDateTime.ofInstant(Instant.ofEpochMilli(t2), ZoneId.systemDefault())
        dt1.year == dt2.year &&
            dt1.dayOfYear == dt2.dayOfYear &&
            dt1.hour == dt2.hour &&
            dt1.minute == dt2.minute
    } catch (_: Exception) {
        false
    }
}

internal fun formatBubbleTime(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return try {
        val dt = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(timestamp),
            ZoneId.systemDefault()
        )
        val formatter = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
        dt.format(formatter).lowercase(Locale.ENGLISH)
    } catch (_: Exception) {
        ""
    }
}

internal fun getPureEmojiCount(text: String): Int {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return 0
    var count = 0
    var i = 0
    val len = trimmed.length
    while (i < len) {
        val cp = trimmed.codePointAt(i)
        val charCount = Character.charCount(cp)

        if (Character.isWhitespace(cp)) {
            i += charCount
            continue
        }

        if (!isEmojiCodePoint(cp)) {
            return 0
        }

        count++
        i += charCount

        while (i < len) {
            val nextCp = trimmed.codePointAt(i)
            val nextCharCount = Character.charCount(nextCp)
            if (isEmojiModifierOrJoiner(nextCp)) {
                i += nextCharCount
                if (nextCp == 0x200D && i < len) {
                    val joinedCp = trimmed.codePointAt(i)
                    i += Character.charCount(joinedCp)
                }
            } else if (nextCp in 0x1F1E6..0x1F1FF && cp in 0x1F1E6..0x1F1FF) {
                i += nextCharCount
                break
            } else {
                break
            }
        }
    }
    return count
}

private fun isEmojiCodePoint(cp: Int): Boolean {
    return (cp in 0x1F600..0x1F64F) ||
        (cp in 0x1F300..0x1F5FF) ||
        (cp in 0x1F680..0x1F6FF) ||
        (cp in 0x1F700..0x1F77F) ||
        (cp in 0x1F780..0x1F7FF) ||
        (cp in 0x1F800..0x1F8FF) ||
        (cp in 0x1F900..0x1F9FF) ||
        (cp in 0x1FA00..0x1FA6F) ||
        (cp in 0x1FA70..0x1FAFF) ||
        (cp in 0x2600..0x26FF) ||
        (cp in 0x2700..0x27BF) ||
        (cp in 0x2300..0x23FF) ||
        (cp in 0x2B50..0x2B55) ||
        (cp in 0x203C..0x2049) ||
        (cp in 0x2194..0x21AA) ||
        (cp in 0x2934..0x2935) ||
        (cp in 0x3297..0x3299) ||
        (cp in 0x1F1E6..0x1F1FF)
}

private fun isEmojiModifierOrJoiner(cp: Int): Boolean {
    return cp == 0x200D ||
        (cp in 0xFE00..0xFE0F) ||
        (cp in 0x1F3FB..0x1F3FF) ||
        (cp in 0xE0020..0xE007F) ||
        cp == 0x20E3
}
