package com.personal.momo.UI_Screens.Chat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.momo.UI_Screens.Chat.Preference.PrefSearchManager
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

private val MomoCrimsonHighlightBase = Color(0xFFFF2E63)
private val TailExtensionWidth = 6.dp
private val BubbleCornerRadius = 17.dp

private const val TAG_URL = "MOMO_LINK_URL"
private const val TAG_MOBILE = "MOMO_MOBILE_NO"
private const val TAG_NUMBER = "MOMO_PLAIN_NO"

private val UrlPatternRegex = Regex(
    pattern = """(?i)\b(?:https?://|www\.)[^\s<>"{}|\\^`\[\]]+|\b(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+(?:com|in|org|net|io|co|me|app|dev|edu|gov|tv|xyz|info|biz|shop|store|live|online|site|tech|ai|link|to|gg|ly|be|gl|it)(?:/[^\s<>"{}|\\^`\[\]]*)?"""
)

private val NumberCandidateRegex = Regex(
    pattern = """(?<!\w)\+?\d[\d\s\-]{2,22}\d(?!\w)"""
)

internal class WhatsAppBubbleShape(
    private val isOutgoing: Boolean,
    private val hasTail: Boolean,
    private val cornerRadius: Dp = BubbleCornerRadius,
    private val tailWidth: Dp = TailExtensionWidth,
    private val tailHeight: Dp = 11.dp
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = size.width
        val h = size.height
        val tw = if (hasTail) with(density) { tailWidth.toPx() } else 0f
        val bodyWidth = (w - tw).coerceAtLeast(1f)
        val r = with(density) { cornerRadius.toPx() }.coerceAtMost(minOf(bodyWidth / 2f, h / 2f))
        val th = with(density) { tailHeight.toPx() }.coerceAtMost((h - r).coerceAtLeast(h * 0.35f))
        val tipR = with(density) { 2.2.dp.toPx() }

        val path = Path().apply {
            if (!hasTail) {
                addRoundRect(
                    androidx.compose.ui.geometry.RoundRect(
                        rect = Rect(0f, 0f, w, h),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r)
                    )
                )
            } else if (isOutgoing) {
                val right = w - tw
                moveTo(r, 0f)
                lineTo(w - tipR, 0f)
                quadraticBezierTo(w, 0f, w - (tipR * 0.35f), tipR * 1.25f)
                quadraticBezierTo(right + (tw * 0.22f), th * 0.55f, right, th)
                lineTo(right, h - r)
                arcTo(
                    rect = Rect(right - 2f * r, h - 2f * r, right, h),
                    startAngleDegrees = 0f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false
                )
                lineTo(r, h)
                arcTo(
                    rect = Rect(0f, h - 2f * r, 2f * r, h),
                    startAngleDegrees = 90f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false
                )
                lineTo(0f, r)
                arcTo(
                    rect = Rect(0f, 0f, 2f * r, 2f * r),
                    startAngleDegrees = 180f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false
                )
                close()
            } else {
                val left = tw
                moveTo(tipR, 0f)
                lineTo(w - r, 0f)
                arcTo(
                    rect = Rect(w - 2f * r, 0f, w, 2f * r),
                    startAngleDegrees = 270f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false
                )
                lineTo(w, h - r)
                arcTo(
                    rect = Rect(w - 2f * r, h - 2f * r, w, h),
                    startAngleDegrees = 0f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false
                )
                lineTo(left + r, h)
                arcTo(
                    rect = Rect(left, h - 2f * r, left + 2f * r, h),
                    startAngleDegrees = 90f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false
                )
                lineTo(left, th)
                quadraticBezierTo(left - (tw * 0.22f), th * 0.55f, tipR * 0.35f, tipR * 1.25f)
                quadraticBezierTo(0f, 0f, tipR, 0f)
                close()
            }
        }
        return Outline.Generic(path)
    }
}

@Composable
internal fun TypingIndicatorBubbleRow(
    isVisible: Boolean
) {
    val density = LocalDensity.current
    val maxBouncePx = with(density) { 4.2.dp.toPx() }
    val dotColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.68f)

    val typingBubbleShape = remember {
        WhatsAppBubbleShape(
            isOutgoing = false,
            hasTail = true
        )
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = fadeIn(
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing)
        ) + expandVertically(
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Bottom
        ) + scaleIn(
            initialScale = 0.82f,
            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
            transformOrigin = TransformOrigin(pivotFractionX = 0f, pivotFractionY = 1f)
        ),
        exit = fadeOut(
            animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)
        ) + shrinkVertically(
            animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Bottom
        ) + scaleOut(
            targetScale = 0.82f,
            animationSpec = tween(durationMillis = 170, easing = FastOutSlowInEasing),
            transformOrigin = TransformOrigin(pivotFractionX = 0f, pivotFractionY = 1f)
        )
    ) {
        val infiniteTransition = rememberInfiniteTransition(label = "WhatsAppTypingWave")
        val cycleProgress by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "TypingWaveCycle"
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 8.5.dp),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = typingBubbleShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                ),
                shadowElevation = 1.dp
            ) {
                Row(
                    modifier = Modifier
                        .padding(start = TailExtensionWidth)
                        .padding(horizontal = 15.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (dotIndex in 0 until 3) {
                        val phaseStart = dotIndex * 0.16f
                        val localPhase = ((cycleProgress - phaseStart + 1f) % 1f)
                        val wave = if (localPhase in 0f..0.52f) {
                            sin((localPhase / 0.52f) * PI).toFloat()
                        } else {
                            0f
                        }

                        Box(
                            modifier = Modifier
                                .size(7.5.dp)
                                .graphicsLayer {
                                    translationY = -maxBouncePx * wave
                                    val dotScale = 0.90f + (0.16f * wave)
                                    scaleX = dotScale
                                    scaleY = dotScale
                                    alpha = 0.45f + (0.55f * wave)
                                }
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MessageBubbleRow(
    message: ChatMessage,
    replyToMessage: ChatMessage? = null,
    replyToStatus: StatusItem? = null,
    isStatusActive: Boolean = true,
    isOutgoing: Boolean,
    isSelected: Boolean,
    isHighlighted: Boolean,
    isSelectionMode: Boolean,
    searchQuery: String = "",
    shouldAnimateEntry: Boolean = false,
    onEntryAnimationFinished: (String) -> Unit = {},
    isFirstInSenderGroup: Boolean = true,
    isLastInGroup: Boolean,
    isLastInSenderGroup: Boolean = isLastInGroup,
    isBottomMostMessage: Boolean = false,
    shouldAnimateEmoji: Boolean = false,
    isScrollSettled: Boolean = true,
    myCode: Int,
    partnerDisplayName: String,
    onToggleSelect: (String) -> Unit,
    onSwipeToReply: (ChatMessage) -> Unit,
    onReplyClick: (String) -> Unit,
    onDoubleTapReact: (String, Offset) -> Unit = { _, _ -> },
    onReactionBadgeClick: (ChatMessage) -> Unit = {},
    onOpenViewOnce: (String) -> Unit = {}
) {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val currentOnToggleSelect by rememberUpdatedState(onToggleSelect)
    val currentOnSwipeToReply by rememberUpdatedState(onSwipeToReply)
    val currentOnDoubleTapReact by rememberUpdatedState(onDoubleTapReact)
    val currentOnReactionBadgeClick by rememberUpdatedState(onReactionBadgeClick)

    var rowCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val triggerThresholdPx = with(density) { 45.dp.toPx() }
    val entrySlideOffsetPx = with(density) { 10.dp.toPx() }

    val offsetX = remember { Animatable(0f) }
    var isTriggered by remember { mutableStateOf(false) }

    LaunchedEffect(isSelectionMode) {
        if (isSelectionMode && offsetX.value != 0f) {
            offsetX.snapTo(0f)
            isTriggered = false
        }
    }

    // Frame-0 WhatsApp-style corner pop-in animation (spring scale + fade from bottom corner)
    val entryProgress = remember(message.id) {
        Animatable(if (shouldAnimateEntry) 0f else 1f)
    }

    LaunchedEffect(message.id) {
        if (entryProgress.value < 1f) {
            entryProgress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            onEntryAnimationFinished(message.id)
        }
    }

    val bubbleShape = remember(isOutgoing, isFirstInSenderGroup) {
        WhatsAppBubbleShape(
            isOutgoing = isOutgoing,
            hasTail = isFirstInSenderGroup
        )
    }

    val formattedTime = remember(message.timestamp) {
        formatBubbleTime(message.timestamp)
    }

    val selectionAlpha by animateFloatAsState(
        targetValue = if (isSelected) 0.20f else 0f,
        animationSpec = tween(
            durationMillis = if (isSelected) 60 else 80,
            easing = FastOutSlowInEasing
        ),
        label = "selectionAlphaAnimation"
    )

    val highlightAlpha by animateFloatAsState(
        targetValue = if (isHighlighted) 0.26f else 0f,
        animationSpec = tween(
            durationMillis = if (isHighlighted) 140 else 850,
            easing = FastOutSlowInEasing
        ),
        label = "quoteHighlightAlphaAnimation"
    )

    val combinedHighlightAlpha = maxOf(selectionAlpha, highlightAlpha)
    val rowBackgroundColor = if (combinedHighlightAlpha > 0.001f) {
        MomoCrimsonHighlightBase.copy(alpha = combinedHighlightAlpha)
    } else {
        Color.Transparent
    }

    val isStatusReply = isStatusActive && (replyToStatus != null || message.replyToId?.startsWith("STATUS_") == true)
    val hasReply = (replyToMessage != null) || isStatusReply

    val isViewOnce = ChatIsolate.isViewOnceMessage(message)
    val isSticker = message.mediaType == 3
    val isMedia = message.mediaType in 1..2
    val pureEmojiCount = remember(message.text, isMedia, isSticker, isViewOnce) {
        if (!isMedia && !isSticker && !isViewOnce) getPureEmojiCount(message.text) else 0
    }
    val isFloatingEmoji = !hasReply && !isMedia && !isSticker && !isViewOnce && (pureEmojiCount in 1..3)

    val hasReactions = !isViewOnce && message.reactions.isNotEmpty()
    val reactionBadgeOffsetY = if ((isSticker || isFloatingEmoji) && isLastInGroup) 21.dp else 19.5.dp
    val reactionTouchPadH = 14.dp
    val reactionTouchPadTop = 16.dp
    val baseBottomSpacing = when {
        isBottomMostMessage -> 5.dp
        isLastInSenderGroup -> 8.5.dp
        else -> 2.5.dp
    }
    val badgeBottomPad = when {
        isBottomMostMessage -> 3.dp
        isLastInSenderGroup -> 6.dp
        else -> 4.dp
    }
    val badgeBottomClearance = if (hasReactions) reactionBadgeOffsetY + badgeBottomPad else 0.dp
    val bottomSpacing = if (hasReactions) 0.dp else baseBottomSpacing

    val nonTailIndentStart = if (!isOutgoing && !isFirstInSenderGroup) TailExtensionWidth else 0.dp
    val nonTailIndentEnd = if (isOutgoing && !isFirstInSenderGroup) TailExtensionWidth else 0.dp

    val innerTailPadStart = if (!isOutgoing && isFirstInSenderGroup) TailExtensionWidth else 0.dp
    val innerTailPadEnd = if (isOutgoing && isFirstInSenderGroup) TailExtensionWidth else 0.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBackgroundColor)
            .onGloballyPositioned { rowCoords = it }
            .pointerInput(message.id, isSelectionMode, isViewOnce) {
                if (isSelectionMode || isViewOnce) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var isHorizontalDrag = false
                    var isDirectionLocked = false
                    var totalX = 0f
                    var totalY = 0f

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break

                            val dragX = change.position.x - change.previousPosition.x
                            val dragY = change.position.y - change.previousPosition.y

                            totalX += dragX
                            totalY += dragY

                            if (!isDirectionLocked) {
                                val absX = abs(totalX)
                                val absY = abs(totalY)
                                val touchSlop = viewConfiguration.touchSlop

                                if (absX > touchSlop || absY > touchSlop) {
                                    isDirectionLocked = true
                                    if (totalX > 0f && absX > absY * 1.6f) {
                                        isHorizontalDrag = true
                                    }
                                }
                            }

                            if (isHorizontalDrag) {
                                change.consume()
                                val current = offsetX.value
                                val newRaw = (current + dragX).coerceAtLeast(0f)
                                coroutineScope.launch {
                                    offsetX.snapTo(newRaw)
                                }
                                if (newRaw >= triggerThresholdPx && !isTriggered) {
                                    isTriggered = true
                                } else if (newRaw < triggerThresholdPx && isTriggered) {
                                    isTriggered = false
                                }
                            }
                        }
                    } finally {
                        if (isHorizontalDrag) {
                            val wasTriggered = isTriggered
                            if (wasTriggered) {
                                currentOnSwipeToReply(message)
                            }
                            coroutineScope.launch {
                                offsetX.animateTo(
                                    targetValue = 0f,
                                    animationSpec = tween(
                                        durationMillis = 180,
                                        easing = FastOutSlowInEasing
                                    )
                                )
                                isTriggered = false
                            }
                        }
                    }
                }
            }
            .pointerInput(message.id, isSelectionMode, isViewOnce) {
                detectChatTapGestures(
                    isSelectionMode = isSelectionMode,
                    onLongPress = {
                        currentOnToggleSelect(message.id)
                    },
                    onTap = {
                        if (isSelectionMode) {
                            currentOnToggleSelect(message.id)
                        }
                    },
                    onDoubleTap = if (!isSelectionMode && !isViewOnce) {
                        { tapOffset ->
                            val windowOffset = rowCoords?.localToWindow(tapOffset) ?: tapOffset
                            currentOnDoubleTapReact(message.id, windowOffset)
                        }
                    } else {
                        null
                    }
                )
            }
            .padding(start = 8.dp, end = 8.dp, top = 1.dp, bottom = bottomSpacing)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 14.dp)
                .size(0.dp)
                .wrapContentSize(unbounded = true, align = Alignment.Center)
                .graphicsLayer {
                    val raw = offsetX.value
                    val progress = (raw / triggerThresholdPx).coerceIn(0f, 1f)
                    scaleX = 0.45f + (0.55f * progress)
                    scaleY = 0.45f + (0.55f * progress)
                    alpha = progress
                    translationX = (raw * 0.18f)
                }
        ) {
            Icon(
                imageVector = ReplyIcon,
                contentDescription = "Reply",
                tint = if (isTriggered) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                },
                modifier = Modifier.size(20.dp)
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = nonTailIndentStart, end = nonTailIndentEnd)
                .graphicsLayer {
                    val raw = offsetX.value
                    val effective = if (raw <= triggerThresholdPx) {
                        raw
                    } else {
                        triggerThresholdPx + (raw - triggerThresholdPx) * 0.28f
                    }
                    translationX = effective
                },
            horizontalArrangement = if (isOutgoing) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isFloatingEmoji) {
                Box(
                    modifier = Modifier
                        .wrapContentSize()
                        .graphicsLayer {
                            val p = entryProgress.value
                            if (p != 1f) {
                                val scale = 0.72f + (0.28f * p)
                                scaleX = scale
                                scaleY = scale
                                alpha = (p * 1.6f).coerceIn(0f, 1f)
                                translationY = entrySlideOffsetPx * (1f - p).coerceAtLeast(0f)
                                transformOrigin = TransformOrigin(
                                    pivotFractionX = if (isOutgoing) 1f else 0f,
                                    pivotFractionY = 1f
                                )
                            }
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .align(if (isOutgoing) Alignment.TopEnd else Alignment.TopStart)
                            .padding(bottom = badgeBottomClearance)
                    ) {
                        FloatingEmojiContent(
                            text = message.text.trim(),
                            emojiCount = pureEmojiCount,
                            isOutgoing = isOutgoing,
                            isLastInGroup = isLastInGroup,
                            formattedTime = formattedTime,
                            status = message.status,
                            isEmojiPlayAllowed = shouldAnimateEmoji,
                            isScrollSettled = isScrollSettled
                        )
                    }

                    if (hasReactions) {
                        ReactionBadge(
                            messageId = message.id,
                            reactions = message.reactions,
                            isOutgoing = isOutgoing,
                            isSelectionMode = isSelectionMode,
                            touchPadHorizontal = reactionTouchPadH,
                            touchPadTop = reactionTouchPadTop,
                            touchPadBottom = badgeBottomPad,
                            onClick = { currentOnReactionBadgeClick(message) },
                            onToggleSelect = { currentOnToggleSelect(message.id) },
                            modifier = Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                        )
                    }
                }
            } else if (isSticker) {
                Box(
                    modifier = Modifier
                        .wrapContentSize()
                        .graphicsLayer {
                            val p = entryProgress.value
                            if (p != 1f) {
                                val scale = 0.75f + (0.25f * p)
                                scaleX = scale
                                scaleY = scale
                                alpha = (p * 1.6f).coerceIn(0f, 1f)
                                translationY = entrySlideOffsetPx * (1f - p).coerceAtLeast(0f)
                                transformOrigin = TransformOrigin(
                                    pivotFractionX = if (isOutgoing) 1f else 0f,
                                    pivotFractionY = 1f
                                )
                            }
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .align(if (isOutgoing) Alignment.TopEnd else Alignment.TopStart)
                            .padding(bottom = badgeBottomClearance)
                    ) {
                        StickerBubbleContent(
                            message = message,
                            replyToMessage = replyToMessage,
                            isOutgoing = isOutgoing,
                            isLastInGroup = isLastInGroup,
                            formattedTime = formattedTime,
                            myCode = myCode,
                            partnerDisplayName = partnerDisplayName,
                            isSelectionMode = isSelectionMode,
                            onToggleSelect = onToggleSelect,
                            onReplyClick = onReplyClick
                        )
                    }

                    if (hasReactions) {
                        ReactionBadge(
                            messageId = message.id,
                            reactions = message.reactions,
                            isOutgoing = isOutgoing,
                            isSelectionMode = isSelectionMode,
                            touchPadHorizontal = reactionTouchPadH,
                            touchPadTop = reactionTouchPadTop,
                            touchPadBottom = badgeBottomPad,
                            onClick = { currentOnReactionBadgeClick(message) },
                            onToggleSelect = { currentOnToggleSelect(message.id) },
                            modifier = Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .wrapContentSize()
                        .graphicsLayer {
                            val p = entryProgress.value
                            if (p != 1f) {
                                val scale = 0.78f + (0.22f * p)
                                scaleX = scale
                                scaleY = scale
                                alpha = (p * 1.6f).coerceIn(0f, 1f)
                                translationY = entrySlideOffsetPx * (1f - p).coerceAtLeast(0f)
                                transformOrigin = TransformOrigin(
                                    pivotFractionX = if (isOutgoing) 1f else 0f,
                                    pivotFractionY = 1f
                                )
                            }
                        }
                ) {
                    Surface(
                        modifier = Modifier
                            .align(if (isOutgoing) Alignment.TopEnd else Alignment.TopStart)
                            .padding(bottom = badgeBottomClearance)
                            .widthIn(max = 304.dp),
                        shape = bubbleShape,
                        color = if (isOutgoing) Color.Transparent else MaterialTheme.colorScheme.surface,
                        border = if (isOutgoing) null else BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                        ),
                        shadowElevation = 1.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .then(
                                    if (isOutgoing) Modifier.background(MomoPrimaryGradient) else Modifier
                                )
                                .padding(start = innerTailPadStart, end = innerTailPadEnd)
                        ) {
                            if (isViewOnce) {
                                ViewOnceBubbleContent(
                                    message = message,
                                    isOutgoing = isOutgoing,
                                    isLastInGroup = isLastInGroup,
                                    formattedTime = formattedTime,
                                    isSelectionMode = isSelectionMode,
                                    onToggleSelect = onToggleSelect,
                                    onOpenViewOnce = onOpenViewOnce
                                )
                            } else if (message.mediaType > 0) {
                                MediaBubbleMessageContent(
                                    message = message,
                                    replyToMessage = replyToMessage,
                                    isOutgoing = isOutgoing,
                                    isLastInGroup = isLastInGroup,
                                    formattedTime = formattedTime,
                                    myCode = myCode,
                                    partnerDisplayName = partnerDisplayName,
                                    bubbleShape = bubbleShape,
                                    isSelectionMode = isSelectionMode,
                                    searchQuery = searchQuery,
                                    onToggleSelect = onToggleSelect,
                                    onReplyClick = onReplyClick,
                                    onDoubleTapReact = onDoubleTapReact
                                )
                            } else {
                                BubbleMessageContent(
                                    message = message,
                                    replyToMessage = replyToMessage,
                                    replyToStatus = replyToStatus,
                                    isStatusReply = isStatusReply,
                                    isOutgoing = isOutgoing,
                                    isSelectionMode = isSelectionMode,
                                    searchQuery = searchQuery,
                                    isLastInGroup = isLastInGroup,
                                    formattedTime = formattedTime,
                                    myCode = myCode,
                                    partnerDisplayName = partnerDisplayName,
                                    onToggleSelect = onToggleSelect,
                                    onReplyClick = onReplyClick,
                                    onDoubleTapReact = onDoubleTapReact
                                )
                            }
                        }
                    }

                    if (hasReactions) {
                        ReactionBadge(
                            messageId = message.id,
                            reactions = message.reactions,
                            isOutgoing = isOutgoing,
                            isSelectionMode = isSelectionMode,
                            touchPadHorizontal = reactionTouchPadH,
                            touchPadTop = reactionTouchPadTop,
                            touchPadBottom = badgeBottomPad,
                            onClick = { currentOnReactionBadgeClick(message) },
                            onToggleSelect = { currentOnToggleSelect(message.id) },
                            modifier = Modifier
                                .align(if (isOutgoing) Alignment.BottomEnd else Alignment.BottomStart)
                                .offset(
                                    x = if (isOutgoing) 0.dp else (if (isFirstInSenderGroup) 4.dp else (-2).dp)
                                )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionBadge(
    messageId: String,
    reactions: Map<Int, String>,
    isOutgoing: Boolean,
    isSelectionMode: Boolean,
    touchPadHorizontal: Dp,
    touchPadTop: Dp,
    touchPadBottom: Dp,
    onClick: () -> Unit,
    onToggleSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val emojis = remember(reactions) { reactions.values.toList() }
    val distinctEmojis = remember(emojis) { emojis.distinct() }
    val isSingle = emojis.size == 1
    val isLightBg = MaterialTheme.colorScheme.background.luminance() > 0.5f

    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnToggleSelect by rememberUpdatedState(onToggleSelect)

    var previousReactions by remember(messageId) { mutableStateOf(reactions) }
    val popScale = remember(messageId) { Animatable(1f) }
    var isPressed by remember { mutableStateOf(false) }

    LaunchedEffect(reactions) {
        if (reactions != previousReactions) {
            previousReactions = reactions
            if (reactions.isNotEmpty()) {
                popScale.snapTo(0.62f)
                popScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.55f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = if (!isSelectionMode && isPressed) 0.90f else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "reactionBadgePressScale"
    )

    val badgeBgColor = if (isOutgoing) {
        Color(0xFF38101E)
    } else if (isLightBg) {
        MaterialTheme.colorScheme.surface
    } else {
        Color(0xFF222634)
    }

    val cutoutBorderColor = if (isLightBg) {
        MaterialTheme.colorScheme.background
    } else {
        Color(0xFF0D0E15)
    }

    val badgeText = when {
        isSingle -> emojis.first()
        distinctEmojis.size == 1 && emojis.size > 1 -> "${distinctEmojis[0]} 2"
        else -> distinctEmojis.joinToString(" ")
    }

    Box(
        modifier = modifier
            .pointerInput(messageId, isSelectionMode) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    if (!isSelectionMode) {
                        isPressed = true
                    }
                    try {
                        val upOrCancel = try {
                            withTimeout(viewConfiguration.longPressTimeoutMillis) {
                                waitForUpOrCancellation()
                            }
                        } catch (_: PointerEventTimeoutCancellationException) {
                            isPressed = false
                            currentOnToggleSelect()
                            do {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                            } while (event.changes.any { it.pressed })
                            return@awaitEachGesture
                        }
                        if (upOrCancel != null) {
                            upOrCancel.consume()
                            if (isSelectionMode) {
                                currentOnToggleSelect()
                            } else {
                                currentOnClick()
                            }
                        }
                    } finally {
                        isPressed = false
                    }
                }
            }
            .padding(
                start = touchPadHorizontal,
                end = touchPadHorizontal,
                top = touchPadTop,
                bottom = touchPadBottom
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .graphicsLayer {
                    val combinedScale = popScale.value * pressScale
                    scaleX = combinedScale
                    scaleY = combinedScale
                }
                .height(24.dp)
                .widthIn(min = 24.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(badgeBgColor)
                .border(
                    width = 1.5.dp,
                    color = cutoutBorderColor,
                    shape = RoundedCornerShape(12.dp)
                )
                .padding(horizontal = if (isSingle) 0.dp else 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = badgeText,
                fontSize = 13.5.sp,
                color = if (isLightBg && !isOutgoing) MaterialTheme.colorScheme.onSurface else Color.White,
                maxLines = 1,
                textAlign = TextAlign.Center,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
        }
    }
}

@Composable
internal fun StatusReplySnippet(
    title: String = "Reply to status",
    caption: String,
    accentColor: Color,
    isOutgoing: Boolean,
    isSelectionMode: Boolean = false,
    onClick: () -> Unit,
    onLongPress: () -> Unit = {}
) {
    val currentOnClick by rememberUpdatedState(onClick)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val isLightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
    val containerBg = if (isOutgoing) {
        OutgoingDeepRoseBg
    } else if (isLightSurface) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    } else {
        Color.Black.copy(alpha = 0.28f)
    }
    val captionColor = if (isOutgoing || !isLightSurface) {
        Color.White.copy(alpha = 0.85f)
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.80f)
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(11.dp))
            .background(containerBg)
            .pointerInput(title, caption, isSelectionMode) {
                detectChatTapGestures(
                    isSelectionMode = isSelectionMode,
                    onTap = { currentOnClick() },
                    onLongPress = { currentOnLongPress() }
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
                .padding(start = 9.dp, end = 10.dp, top = 6.dp, bottom = 6.dp)
                .widthIn(min = 120.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )

            Spacer(modifier = Modifier.height(2.5.dp))

            Text(
                text = caption.ifBlank { "Status" },
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = captionColor,
                lineHeight = 17.sp,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
        }
    }
}

@Composable
private fun FloatingEmojiContent(
    text: String,
    emojiCount: Int,
    isOutgoing: Boolean,
    isLastInGroup: Boolean,
    formattedTime: String,
    status: Int,
    isEmojiPlayAllowed: Boolean,
    isScrollSettled: Boolean
) {
    val emojiFontSize = when (emojiCount) {
        1 -> 50.sp
        2 -> 36.sp
        else -> 28.sp
    }
    val emojiLineHeight = when (emojiCount) {
        1 -> 56.sp
        2 -> 42.sp
        else -> 34.sp
    }

    Column(
        horizontalAlignment = if (isOutgoing) Alignment.End else Alignment.Start,
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        if (emojiCount == 1) {
            SingleAnimatedEmojiView(
                emoji = text,
                isPlayAllowed = isEmojiPlayAllowed,
                isScrollSettled = isScrollSettled,
                fallbackFontSize = emojiFontSize,
                fallbackLineHeight = emojiLineHeight
            )
        } else {
            Text(
                text = text,
                fontSize = emojiFontSize,
                lineHeight = emojiLineHeight,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                )
            )
        }

        if (isLastInGroup) {
            Spacer(modifier = Modifier.height(3.dp))

            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (isOutgoing) Color(0xFF2B0914).copy(alpha = 0.72f)
                        else Color(0xFF1B1C24).copy(alpha = 0.72f)
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = formattedTime,
                    fontSize = 11.5.sp,
                    color = Color.White.copy(alpha = 0.92f),
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )

                if (isOutgoing) {
                    BubbleStatusTicks(status = status)
                }
            }
        }
    }
}

@Composable
internal fun MessageTimestampRow(
    formattedTime: String,
    isOutgoing: Boolean,
    status: Int,
    modifier: Modifier = Modifier
) {
    val timeColor = if (isOutgoing) {
        Color.White.copy(alpha = 0.82f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
    }

    Row(
        modifier = modifier,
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
            BubbleStatusTicks(status = status)
        }
    }
}

@Composable
internal fun SmartMessageContentLayout(
    message: ChatMessage,
    isOutgoing: Boolean,
    isSelectionMode: Boolean,
    searchQuery: String,
    isLastInGroup: Boolean,
    formattedTime: String,
    onToggleSelect: (String) -> Unit,
    onDoubleTapReact: (String, Offset) -> Unit,
    modifier: Modifier = Modifier,
    padStart: Dp = 13.dp,
    padEnd: Dp = 13.dp,
    padTop: Dp = 8.dp,
    padBottom: Dp = 8.dp,
    timePadEnd: Dp = 12.dp,
    timePadBottom: Dp = 6.5.dp,
    horizontalGap: Dp = 8.dp,
    fillMaxWidth: Boolean = false,
    quoteContent: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val currentOnToggleSelect by rememberUpdatedState(onToggleSelect)
    val currentOnDoubleTapReact by rememberUpdatedState(onDoubleTapReact)

    var textCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var textLayoutResult by remember(message.id, message.text, searchQuery) {
        mutableStateOf<TextLayoutResult?>(null)
    }

    val textColor = if (isOutgoing) Color.White else MaterialTheme.colorScheme.onSurface

    val baseAnnotatedText = remember(message.text) {
        buildSmartMessageAnnotatedString(rawText = message.text)
    }
    val annotatedMessageText = remember(baseAnnotatedText, searchQuery, isOutgoing, isDarkTheme) {
        PrefSearchManager.applySearchHighlight(
            baseText = baseAnnotatedText,
            query = searchQuery,
            isOutgoing = isOutgoing,
            isDarkTheme = isDarkTheme
        )
    }

    val hasReply = quoteContent != null

    Layout(
        modifier = modifier,
        content = {
            if (quoteContent != null) {
                quoteContent()
            }

            Text(
                text = annotatedMessageText,
                fontSize = 16.sp,
                color = textColor,
                lineHeight = 21.5.sp,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                ),
                modifier = Modifier
                    .onGloballyPositioned { textCoords = it }
                    .pointerInput(message.id, annotatedMessageText, isSelectionMode) {
                        detectChatTapGestures(
                            isSelectionMode = isSelectionMode,
                            onLongPress = {
                                currentOnToggleSelect(message.id)
                            },
                            onDoubleTap = if (!isSelectionMode) {
                                { tapOffset ->
                                    val windowOffset = textCoords?.localToWindow(tapOffset) ?: tapOffset
                                    currentOnDoubleTapReact(message.id, windowOffset)
                                }
                            } else {
                                null
                            },
                            onTap = { tapOffset ->
                                if (isSelectionMode) {
                                    currentOnToggleSelect(message.id)
                                } else {
                                    val layout = textLayoutResult
                                    if (layout != null) {
                                        val charOffset = layout.getOffsetForPosition(tapOffset)

                                        val urlHit = annotatedMessageText
                                            .getStringAnnotations(tag = TAG_URL, start = charOffset, end = charOffset)
                                            .firstOrNull()
                                        val mobileHit = annotatedMessageText
                                            .getStringAnnotations(tag = TAG_MOBILE, start = charOffset, end = charOffset)
                                            .firstOrNull()
                                        val plainNumberHit = annotatedMessageText
                                            .getStringAnnotations(tag = TAG_NUMBER, start = charOffset, end = charOffset)
                                            .firstOrNull()

                                        if (urlHit != null) {
                                            openExternalUrl(context, urlHit.item)
                                        } else if (mobileHit != null) {
                                            copyTextSilently(context, mobileHit.item)
                                            openPhoneDialer(context, mobileHit.item)
                                        } else if (plainNumberHit != null) {
                                            copyTextWithFeedback(context, plainNumberHit.item)
                                        }
                                    }
                                }
                            }
                        )
                    },
                onTextLayout = { textLayoutResult = it }
            )

            if (isLastInGroup) {
                MessageTimestampRow(
                    formattedTime = formattedTime,
                    isOutgoing = isOutgoing,
                    status = message.status
                )
            }
        }
    ) { measurables, constraints ->
        val bubblePadStart = padStart.roundToPx()
        val bubblePadEnd = padEnd.roundToPx()
        val bubblePadTop = padTop.roundToPx()
        val bubblePadBottom = padBottom.roundToPx()

        val quoteMargin = 6.dp.roundToPx()
        val quoteSpacing = 5.5.dp.roundToPx()

        val timePadEndPx = timePadEnd.roundToPx()
        val timePadBottomPx = timePadBottom.roundToPx()
        val horizontalGapPx = horizontalGap.roundToPx()

        val maxTextWidth = (constraints.maxWidth - bubblePadStart - bubblePadEnd).coerceAtLeast(0)
        val maxQuoteWidth = (constraints.maxWidth - quoteMargin * 2).coerceAtLeast(0)

        var mIndex = 0
        val quoteMeasurable = if (hasReply) measurables[mIndex++] else null
        val textMeasurable = measurables[mIndex++]
        val timeMeasurable = if (isLastInGroup && measurables.size > mIndex) measurables[mIndex] else null

        val textPlaceable = textMeasurable.measure(
            constraints.copy(minWidth = 0, maxWidth = maxTextWidth, minHeight = 0)
        )

        val timePlaceable = timeMeasurable?.measure(
            constraints.copy(minWidth = 0, minHeight = 0)
        )

        val validLayout = textLayoutResult?.takeIf {
            it.lineCount > 0 &&
                it.layoutInput.text.text == message.text &&
                it.layoutInput.constraints.maxWidth == maxTextWidth
        }
        val lastLineRight = if (validLayout != null) {
            validLayout.getLineRight(validLayout.lineCount - 1).toInt()
        } else {
            textPlaceable.width
        }

        val timeWidth = timePlaceable?.width ?: 0
        val timeHeight = timePlaceable?.height ?: 0

        val inlineWidthNeeded = bubblePadStart + lastLineRight + horizontalGapPx + timeWidth + timePadEndPx
        val canFitInline = timePlaceable == null || inlineWidthNeeded <= constraints.maxWidth

        val textNeededWidth = if (canFitInline) {
            maxOf(textPlaceable.width, (inlineWidthNeeded - bubblePadStart - bubblePadEnd).coerceAtLeast(0))
        } else {
            maxOf(textPlaceable.width, (timeWidth + timePadEndPx - bubblePadEnd).coerceAtLeast(0))
        }

        val desiredQuoteWidth = if (hasReply) {
            val minQuoteWidth = (textNeededWidth + bubblePadStart + bubblePadEnd - quoteMargin * 2)
                .coerceAtLeast(150.dp.roundToPx())
            minOf(minQuoteWidth, maxQuoteWidth)
        } else 0

        val quotePlaceable = quoteMeasurable?.measure(
            constraints.copy(
                minWidth = desiredQuoteWidth,
                maxWidth = maxQuoteWidth,
                minHeight = 0
            )
        )

        val quoteWidth = quotePlaceable?.width ?: 0
        val quoteHeight = if (quotePlaceable != null) quotePlaceable.height + quoteSpacing else 0

        val baseBubbleWidth = if (hasReply) {
            maxOf(quoteWidth + quoteMargin * 2, textPlaceable.width + bubblePadStart + bubblePadEnd)
        } else {
            textPlaceable.width + bubblePadStart + bubblePadEnd
        }

        if (timePlaceable == null) {
            val totalWidth = if (fillMaxWidth) constraints.maxWidth else baseBubbleWidth
            val totalHeight = bubblePadTop + quoteHeight + textPlaceable.height + bubblePadBottom

            layout(totalWidth, totalHeight) {
                quotePlaceable?.placeRelative(quoteMargin, bubblePadTop)
                textPlaceable.placeRelative(bubblePadStart, bubblePadTop + quoteHeight)
            }
        } else if (canFitInline) {
            val computedWidth = maxOf(baseBubbleWidth, inlineWidthNeeded)
            val totalWidth = if (fillMaxWidth) constraints.maxWidth else computedWidth
            val totalHeight = bubblePadTop + quoteHeight + textPlaceable.height + bubblePadBottom

            layout(totalWidth, totalHeight) {
                quotePlaceable?.placeRelative(quoteMargin, bubblePadTop)
                textPlaceable.placeRelative(bubblePadStart, bubblePadTop + quoteHeight)

                val timeX = totalWidth - timeWidth - timePadEndPx
                val timeY = totalHeight - timeHeight - timePadBottomPx
                timePlaceable.placeRelative(timeX, timeY)
            }
        } else {
            val minTimeWidth = bubblePadStart + timeWidth + timePadEndPx
            val computedWidth = maxOf(baseBubbleWidth, minTimeWidth)
            val totalWidth = if (fillMaxWidth) constraints.maxWidth else computedWidth

            val extraBottomSpace = (timeHeight - (bubblePadBottom - timePadBottomPx)).coerceAtLeast(0) + 4.dp.roundToPx()
            val totalHeight = bubblePadTop + quoteHeight + textPlaceable.height + bubblePadBottom + extraBottomSpace

            layout(totalWidth, totalHeight) {
                quotePlaceable?.placeRelative(quoteMargin, bubblePadTop)
                textPlaceable.placeRelative(bubblePadStart, bubblePadTop + quoteHeight)

                val timeX = totalWidth - timeWidth - timePadEndPx
                val timeY = totalHeight - timeHeight - timePadBottomPx
                timePlaceable.placeRelative(timeX, timeY)
            }
        }
    }
}

@Composable
private fun BubbleMessageContent(
    message: ChatMessage,
    replyToMessage: ChatMessage?,
    replyToStatus: StatusItem? = null,
    isStatusReply: Boolean = false,
    isOutgoing: Boolean,
    isSelectionMode: Boolean = false,
    searchQuery: String = "",
    isLastInGroup: Boolean,
    formattedTime: String,
    myCode: Int,
    partnerDisplayName: String,
    onToggleSelect: (String) -> Unit = {},
    onReplyClick: (String) -> Unit,
    onDoubleTapReact: (String, Offset) -> Unit = { _, _ -> }
) {
    val statusQuoteTitle = remember(replyToStatus, myCode, partnerDisplayName, isOutgoing) {
        if (replyToStatus != null) {
            val ownerName = if (replyToStatus.senderId == myCode) "You" else partnerDisplayName
            "$ownerName • Status"
        } else {
            if (isOutgoing) "$partnerDisplayName • Status" else "You • Status"
        }
    }

    val statusQuoteAccentColor = remember(replyToStatus, myCode, isOutgoing) {
        if (replyToStatus != null) {
            if (replyToStatus.senderId == myCode) GlowingPinkAccent else AquaMintColor
        } else {
            if (isOutgoing) AquaMintColor else GlowingPinkAccent
        }
    }

    val statusQuoteCaption = remember(replyToStatus, message.replyToText) {
        if (replyToStatus != null) {
            if (replyToStatus.mediaType == 2) "🎥 Video" else "📷 Photo"
        } else {
            message.replyToText.orEmpty().ifBlank { "📷 Status" }
        }
    }

    val quoteContent: (@Composable () -> Unit)? = when {
        isStatusReply -> {
            {
                StatusReplySnippet(
                    title = statusQuoteTitle,
                    caption = statusQuoteCaption,
                    accentColor = statusQuoteAccentColor,
                    isOutgoing = isOutgoing,
                    isSelectionMode = isSelectionMode,
                    onClick = {
                        if (isSelectionMode) {
                            onToggleSelect(message.id)
                        } else {
                            onReplyClick(message.replyToId ?: replyToStatus?.id.orEmpty())
                        }
                    },
                    onLongPress = {
                        onToggleSelect(message.id)
                    }
                )
            }
        }
        replyToMessage != null -> {
            {
                QuotedReplySnippet(
                    replyMessage = replyToMessage,
                    myCode = myCode,
                    partnerDisplayName = partnerDisplayName,
                    isOutgoing = isOutgoing,
                    isSelectionMode = isSelectionMode,
                    onReplyClick = { replyId ->
                        if (isSelectionMode) {
                            onToggleSelect(message.id)
                        } else {
                            onReplyClick(replyId)
                        }
                    },
                    onLongPress = {
                        onToggleSelect(message.id)
                    }
                )
            }
        }
        else -> null
    }

    SmartMessageContentLayout(
        message = message,
        isOutgoing = isOutgoing,
        isSelectionMode = isSelectionMode,
        searchQuery = searchQuery,
        isLastInGroup = isLastInGroup,
        formattedTime = formattedTime,
        onToggleSelect = onToggleSelect,
        onDoubleTapReact = onDoubleTapReact,
        padStart = 13.dp,
        padEnd = 13.dp,
        padTop = if (quoteContent != null) 6.dp else 8.dp,
        padBottom = 8.dp,
        timePadEnd = 12.dp,
        timePadBottom = 6.5.dp,
        horizontalGap = 8.dp,
        fillMaxWidth = false,
        quoteContent = quoteContent
    )
}

private fun buildSmartMessageAnnotatedString(
    rawText: String
): AnnotatedString {
    if (rawText.isEmpty()) return AnnotatedString("")

    return buildAnnotatedString {
        append(rawText)

        val occupiedRanges = mutableListOf<IntRange>()

        // 1. Detect URLs (Links)
        for (match in UrlPatternRegex.findAll(rawText)) {
            val rawMatched = match.value
            val trimmedUrl = rawMatched.trimEnd('.', ',', ')', ']', '}', '!', '?', ';', ':')
            if (trimmedUrl.isEmpty()) continue

            val start = match.range.first
            val end = start + trimmedUrl.length
            occupiedRanges.add(start until end)

            val normalizedUrl = if (
                trimmedUrl.startsWith("http://", ignoreCase = true) ||
                trimmedUrl.startsWith("https://", ignoreCase = true)
            ) {
                trimmedUrl
            } else {
                "https://$trimmedUrl"
            }

            addStyle(
                style = SpanStyle(
                    fontWeight = FontWeight.Medium,
                    textDecoration = TextDecoration.Underline
                ),
                start = start,
                end = end
            )
            addStringAnnotation(
                tag = TAG_URL,
                annotation = normalizedUrl,
                start = start,
                end = end
            )
        }

        // 2. Detect Mobile Numbers (supports spaces & '-') vs Plain Numbers
        for (match in NumberCandidateRegex.findAll(rawText)) {
            val start = match.range.first
            val end = match.range.last + 1

            val overlapsUrl = occupiedRanges.any { range ->
                start <= range.last && end > range.first
            }
            if (overlapsUrl) continue

            val rawCandidate = match.value.trim()
            val normalizedMobile = extractIndianMobileNumber(rawCandidate)

            if (normalizedMobile != null) {
                addStyle(
                    style = SpanStyle(
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.Underline
                    ),
                    start = start,
                    end = end
                )
                addStringAnnotation(
                    tag = TAG_MOBILE,
                    annotation = normalizedMobile,
                    start = start,
                    end = end
                )
            } else {
                val digitsOnly = rawCandidate.filter { it.isDigit() }
                if (digitsOnly.length >= 4) {
                    addStringAnnotation(
                        tag = TAG_NUMBER,
                        annotation = rawCandidate,
                        start = start,
                        end = end
                    )
                }
            }
        }
    }
}

private fun extractIndianMobileNumber(candidate: String): String? {
    val compact = candidate.replace(" ", "").replace("-", "")
    if (compact.isEmpty()) return null

    val hasPlus91 = compact.startsWith("+91")
    val digits = compact.filter { it.isDigit() }

    val tenDigits = when {
        hasPlus91 && digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
        !hasPlus91 && digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
        !hasPlus91 && digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
        !hasPlus91 && digits.length == 10 -> digits
        else -> return null
    }

    val firstDigit = tenDigits.firstOrNull() ?: return null
    return if (firstDigit in listOf('6', '7', '8', '9')) tenDigits else null
}

private fun openExternalUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to open link", Toast.LENGTH_SHORT).show()
    }
}

private fun openPhoneDialer(context: Context, mobileNumber: String) {
    try {
        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$mobileNumber")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(dialIntent)
    } catch (_: Exception) {
        Toast.makeText(context, "Unable to open dialer", Toast.LENGTH_SHORT).show()
    }
}

private fun copyTextSilently(context: Context, text: String) {
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("Copied Number", text))
    } catch (_: Exception) {}
}

private fun copyTextWithFeedback(context: Context, text: String) {
    copyTextSilently(context, text)
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}
