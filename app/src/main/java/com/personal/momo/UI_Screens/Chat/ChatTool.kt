package com.personal.momo.UI_Screens.Chat

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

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

/**
 * Pre-computed UI metadata per message row so status/typing updates never re-parse
 * dates or recalculate sender/minute bubble grouping during scroll.
 */
internal data class ChatDisplayItem(
    val message: ChatMessage,
    val isFirstInDay: Boolean,
    val isFirstInSenderGroup: Boolean,
    val isLastInGroup: Boolean,
    val isLastInSenderGroup: Boolean,
    val dateHeaderText: String
)

internal suspend fun PointerInputScope.detectChatTapGestures(
    onTap: ((Offset) -> Unit)? = null,
    onDoubleTap: ((Offset) -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    shouldDelaySingleTap: (Offset) -> Boolean = { true }
) {
    var lastTapUpTimeMs = 0L
    var lastTapPosition = Offset.Zero
    val doubleTapSlopPx = 48.dp.toPx()

    awaitEachGesture {
        val firstDown = awaitFirstDown(requireUnconsumed = true)
        val firstDownPos = firstDown.position
        val touchSlop = viewConfiguration.touchSlop
        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

        val isPotentialSecondTap = onDoubleTap != null &&
            ChatTool.isWithinDoubleTapWindow(lastTapUpTimeMs, firstDown.uptimeMillis) &&
            (firstDownPos - lastTapPosition).getDistance() <= doubleTapSlopPx

        var firstUp: PointerInputChange? = null
        var cancelled = false
        var longPressed = false

        if (onLongPress != null && !isPotentialSecondTap) {
            try {
                withTimeout(longPressTimeoutMs) {
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == firstDown.id }
                        if (change == null || change.isConsumed) {
                            cancelled = true
                            break
                        }
                        if (!change.pressed) {
                            firstUp = change
                            break
                        }
                        if ((change.position - firstDownPos).getDistance() > touchSlop) {
                            cancelled = true
                            break
                        }
                    }
                }
            } catch (_: PointerEventTimeoutCancellationException) {
                longPressed = true
                lastTapUpTimeMs = 0L
                lastTapPosition = Offset.Zero
                onLongPress()
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == firstDown.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                }
            }
        } else {
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == firstDown.id }
                if (change == null || change.isConsumed) {
                    cancelled = true
                    break
                }
                if (!change.pressed) {
                    firstUp = change
                    break
                }
                if ((change.position - firstDownPos).getDistance() > touchSlop) {
                    cancelled = true
                    break
                }
            }
        }

        if (longPressed || cancelled) return@awaitEachGesture
        val up = firstUp ?: return@awaitEachGesture
        if (up.isConsumed) return@awaitEachGesture

        up.consume()

        if (isPotentialSecondTap) {
            lastTapUpTimeMs = 0L
            lastTapPosition = Offset.Zero
            onDoubleTap?.invoke(up.position)
            return@awaitEachGesture
        }

        if (onDoubleTap == null) {
            onTap?.invoke(up.position)
            return@awaitEachGesture
        }

        val shouldWait = onTap != null && shouldDelaySingleTap(up.position)
        if (!shouldWait) {
            lastTapUpTimeMs = up.uptimeMillis
            lastTapPosition = up.position
            onTap?.invoke(up.position)
            return@awaitEachGesture
        }

        val secondDown = withTimeoutOrNull(ChatTool.DOUBLE_TAP_TIMEOUT_MS) {
            awaitFirstDown(requireUnconsumed = true)
        }

        if (secondDown == null) {
            lastTapUpTimeMs = 0L
            lastTapPosition = Offset.Zero
            onTap?.invoke(up.position)
            return@awaitEachGesture
        }

        val secondDownWithinWindow = ChatTool.isWithinDoubleTapWindow(up.uptimeMillis, secondDown.uptimeMillis)
        val secondDownWithinSlop = (secondDown.position - up.position).getDistance() <= doubleTapSlopPx

        if (!secondDownWithinWindow || !secondDownWithinSlop) {
            lastTapUpTimeMs = 0L
            lastTapPosition = Offset.Zero
            onTap?.invoke(up.position)

            var freshUp: PointerInputChange? = null
            var freshCancelled = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == secondDown.id }
                if (change == null || change.isConsumed) {
                    freshCancelled = true
                    break
                }
                if (!change.pressed) {
                    freshUp = change
                    break
                }
                if ((change.position - secondDown.position).getDistance() > touchSlop) {
                    freshCancelled = true
                    break
                }
            }
            if (!freshCancelled && freshUp != null && !freshUp.isConsumed) {
                freshUp.consume()
                lastTapUpTimeMs = freshUp.uptimeMillis
                lastTapPosition = freshUp.position
                onTap?.invoke(freshUp.position)
            }
            return@awaitEachGesture
        }

        var secondUp: PointerInputChange? = null
        var secondCancelled = false
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == secondDown.id }
            if (change == null || change.isConsumed) {
                secondCancelled = true
                break
            }
            if (!change.pressed) {
                secondUp = change
                break
            }
            if ((change.position - secondDown.position).getDistance() > touchSlop) {
                secondCancelled = true
                break
            }
        }

        lastTapUpTimeMs = 0L
        lastTapPosition = Offset.Zero

        if (!secondCancelled && secondUp != null && !secondUp.isConsumed) {
            secondUp.consume()
            onDoubleTap(secondUp.position)
        }
    }
}

object ChatTool {

    const val DOUBLE_TAP_TIMEOUT_MS = 350L

    fun selectMessage(selectedIds: Set<String>, messageId: String): Set<String> {
        return if (selectedIds.contains(messageId)) {
            selectedIds
        } else {
            selectedIds + messageId
        }
    }

    fun toggleMessageSelection(selectedIds: Set<String>, messageId: String): Set<String> {
        return if (selectedIds.contains(messageId)) {
            selectedIds - messageId
        } else {
            selectedIds + messageId
        }
    }

    fun isWithinDoubleTapWindow(lastTapTimeMs: Long, currentTapTimeMs: Long): Boolean {
        return lastTapTimeMs > 0L &&
            currentTapTimeMs >= lastTapTimeMs &&
            (currentTapTimeMs - lastTapTimeMs) <= DOUBLE_TAP_TIMEOUT_MS
    }

    internal fun buildReversedDisplayItems(chronologicalMessages: List<ChatMessage>): List<ChatDisplayItem> {
        val count = chronologicalMessages.size
        if (count == 0) return emptyList()

        val zoneId = ZoneId.systemDefault()
        val today = LocalDate.now(zoneId)
        val yesterday = today.minusDays(1)
        val dayFormatter = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
        val dateFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

        val localDates = Array<LocalDate?>(count) { idx ->
            val ts = chronologicalMessages[idx].timestamp
            if (ts > 0L) {
                runCatching { Instant.ofEpochMilli(ts).atZone(zoneId).toLocalDate() }.getOrNull()
            } else null
        }

        val reversedResult = ArrayList<ChatDisplayItem>(count)
        for (revIdx in 0 until count) {
            val origIdx = count - 1 - revIdx
            val msg = chronologicalMessages[origIdx]
            val msgDate = localDates[origIdx]

            val olderOrigIdx = origIdx - 1
            val olderMsg = if (olderOrigIdx >= 0) chronologicalMessages[olderOrigIdx] else null
            val olderDate = if (olderOrigIdx >= 0) localDates[olderOrigIdx] else null

            val isFirstInDay = olderMsg == null ||
                msgDate == null ||
                olderDate == null ||
                !msgDate.isEqual(olderDate)

            val isFirstInSenderGroup = isFirstInDay || olderMsg?.senderId != msg.senderId

            val newerOrigIdx = origIdx + 1
            val newerMsg = if (newerOrigIdx < count) chronologicalMessages[newerOrigIdx] else null
            val newerDate = if (newerOrigIdx < count) localDates[newerOrigIdx] else null

            val isDayChangedToNext = newerMsg == null ||
                msgDate == null ||
                newerDate == null ||
                !msgDate.isEqual(newerDate)

            val isNextSameSender = !isDayChangedToNext && newerMsg?.senderId == msg.senderId
            val isNextSameGroup = isNextSameSender &&
                (newerMsg != null && isSameMinute(msg.timestamp, newerMsg.timestamp))

            val isLastInGroup = !isNextSameGroup
            val isLastInSenderGroup = !isNextSameSender

            val headerText = if (isFirstInDay && msgDate != null) {
                val daysDiff = ChronoUnit.DAYS.between(msgDate, today)
                when {
                    msgDate.isEqual(today) -> "Today"
                    msgDate.isEqual(yesterday) -> "Yesterday"
                    daysDiff in 2..6 -> msgDate.format(dayFormatter)
                    else -> msgDate.format(dateFormatter)
                }
            } else {
                ""
            }

            reversedResult.add(
                ChatDisplayItem(
                    message = msg,
                    isFirstInDay = isFirstInDay,
                    isFirstInSenderGroup = isFirstInSenderGroup,
                    isLastInGroup = isLastInGroup,
                    isLastInSenderGroup = isLastInSenderGroup,
                    dateHeaderText = headerText
                )
            )
        }

        return reversedResult
    }

    fun copyMessagesToClipboard(
        context: Context,
        messages: List<ChatMessage>,
        selectedIds: Set<String>
    ) {
        val selectedMessages = messages
            .filter { it.id in selectedIds }
            .sortedBy { it.timestamp }

        if (selectedMessages.isEmpty()) return

        val textToCopy = selectedMessages.joinToString(separator = "\n") { it.text }

        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = ClipData.newPlainText("Copied Messages", textToCopy)
        clipboard?.setPrimaryClip(clip)

        val toastText = if (selectedMessages.size > 1) {
            "${selectedMessages.size} messages copied"
        } else {
            "Message copied"
        }
        Toast.makeText(context, toastText, Toast.LENGTH_SHORT).show()
    }

    fun canEditSelection(selectedMessages: List<ChatMessage>, myCode: Int): Boolean {
        return selectedMessages.size == 1 &&
            selectedMessages.first().senderId == myCode &&
            selectedMessages.first().mediaType == 0
    }

    fun canUnsendSelection(selectedMessages: List<ChatMessage>, myCode: Int): Boolean {
        return selectedMessages.isNotEmpty() && selectedMessages.all { it.senderId == myCode }
    }

    fun hasCallPermissions(context: Context, isVideo: Boolean): Boolean {
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasCamera = !isVideo || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        return hasAudio && hasCamera
    }

    fun requiredCallPermissions(context: Context, isVideo: Boolean): Array<String> {
        val hasAudio = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val hasCamera = !isVideo || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        return buildList {
            if (!hasAudio) add(Manifest.permission.RECORD_AUDIO)
            if (isVideo && !hasCamera) add(Manifest.permission.CAMERA)
        }.toTypedArray()
    }

    fun createCameraCaptureUri(context: Context): Uri {
        val cacheFolder = File(context.cacheDir, "camera_captures").apply {
            if (!exists()) mkdirs()
        }
        val photoFile = File(cacheFolder, "CAM_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.provider",
            photoFile
        )
    }

    fun insertEmojiAtSelection(currentValue: TextFieldValue, emojiStr: String): TextFieldValue {
        val currentText = currentValue.text
        val selection = currentValue.selection
        val start = selection.min
        val end = selection.max
        val newText = currentText.replaceRange(start, end, emojiStr)
        val newCursor = start + emojiStr.length
        return TextFieldValue(
            text = newText,
            selection = TextRange(newCursor)
        )
    }

    fun deletePreviousGraphemeOrSelection(currentValue: TextFieldValue): TextFieldValue {
        val currentText = currentValue.text
        val selection = currentValue.selection
        return if (selection.min != selection.max) {
            val newText = currentText.removeRange(selection.min, selection.max)
            TextFieldValue(
                text = newText,
                selection = TextRange(selection.min)
            )
        } else if (selection.min > 0) {
            val cursor = selection.min
            val codePointBefore = Character.codePointBefore(currentText, cursor)
            val charCount = Character.charCount(codePointBefore)
            val newText = currentText.substring(0, cursor - charCount) + currentText.substring(cursor)
            TextFieldValue(
                text = newText,
                selection = TextRange(cursor - charCount)
            )
        } else {
            currentValue
        }
    }

    fun resolveReplyToStatus(
        replyToId: String?,
        myStatuses: List<StatusItem>,
        partnerStatuses: List<StatusItem>
    ): StatusItem? {
        if (replyToId.isNullOrBlank()) return null
        val rawId = replyToId.removePrefix("STATUS_")
        return partnerStatuses.find { it.id == replyToId || it.id == rawId }
            ?: myStatuses.find { it.id == replyToId || it.id == rawId }
    }

    suspend fun scrollToCenterItem(
        listState: LazyListState,
        listItemIndex: Int,
        centerPaddingPx: Int
    ) {
        val viewportHeight = listState.layoutInfo.viewportSize.height
        val centerOffset = -(viewportHeight / 2 - centerPaddingPx)
        listState.animateScrollToItem(
            index = listItemIndex,
            scrollOffset = centerOffset
        )
    }

    suspend fun adjustScrollForReactionPicker(
        listState: LazyListState,
        listItemIndex: Int,
        pickerTotalHeightPx: Int,
        currentBottomInsetPx: Int,
        topPaddingPx: Int
    ) {
        val visibleInfo = listState.layoutInfo.visibleItemsInfo.find { it.index == listItemIndex } ?: return
        val deltaHeightPx = (pickerTotalHeightPx - currentBottomInsetPx).coerceAtLeast(0)

        if (visibleInfo.offset < deltaHeightPx) {
            delay(50L)
            listState.animateScrollToItem(
                index = listItemIndex,
                scrollOffset = topPaddingPx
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

    internal fun computeStickyTopDateLabel(
        layoutInfo: LazyListLayoutInfo,
        reversedDisplayItems: List<ChatDisplayItem>,
        topZonePx: Int,
        pillHeightPx: Int
    ): String? {
        val visibleItems = layoutInfo.visibleItemsInfo
        if (visibleItems.isEmpty() || reversedDisplayItems.isEmpty()) {
            return null
        }

        val viewportTop = layoutInfo.viewportEndOffset
        val reachesTopOfScreen = visibleItems.any { it.offset + it.size >= viewportTop - topZonePx }
        if (!reachesTopOfScreen) {
            return null
        }

        val hasInlinePillAtTop = visibleItems.any { itemInfo ->
            val msgIdx = itemInfo.index - 1
            val displayItem = if (msgIdx >= 0) reversedDisplayItems.getOrNull(msgIdx) else null
            if (displayItem != null && displayItem.isFirstInDay) {
                val itemTopEdge = itemInfo.offset + itemInfo.size
                itemTopEdge in (viewportTop - topZonePx)..(viewportTop + pillHeightPx)
            } else {
                false
            }
        }

        if (hasInlinePillAtTop) {
            return null
        }

        val topItem = visibleItems
            .filter { it.index > 0 && it.offset < viewportTop }
            .maxByOrNull { it.index }
            ?: visibleItems.filter { it.index > 0 }.maxByOrNull { it.index }

        val topDisplayItem = topItem?.let { reversedDisplayItems.getOrNull(it.index - 1) }
        return topDisplayItem?.let { formatChatDateHeader(it.message.timestamp) }
    }

    fun isSameDay(t1: Long, t2: Long): Boolean {
        if (t1 <= 0L || t2 <= 0L) return false
        return try {
            val d1 = Instant.ofEpochMilli(t1).atZone(ZoneId.systemDefault()).toLocalDate()
            val d2 = Instant.ofEpochMilli(t2).atZone(ZoneId.systemDefault()).toLocalDate()
            d1.isEqual(d2)
        } catch (_: Exception) {
            false
        }
    }

    fun formatChatDateHeader(timestamp: Long): String {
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
}

@Composable
internal fun ScrollToBottomButton(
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
internal fun StickyDateHeaderOverlay(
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
internal fun DateSeparatorPill(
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

@Composable
fun DeleteMessagesDialog(
    selectedCount: Int,
    canUnsend: Boolean = false,
    onDismiss: () -> Unit,
    onDeleteForMe: () -> Unit,
    onUnsend: () -> Unit = {}
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            ),
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 22.dp)
            ) {
                Text(
                    text = if (selectedCount > 1) "Delete $selectedCount messages?" else "Delete Message?",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = if (canUnsend) {
                        "Would you like to unsend this message for everyone or delete it from your chat?"
                    } else {
                        "Are you sure you want to delete this message from your chat? This action cannot be undone."
                    },
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .bounceClick(scaleDown = 0.94f) {
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Cancel",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (canUnsend) {
                        Spacer(modifier = Modifier.width(6.dp))

                        Box(
                            modifier = Modifier
                                .bounceClick(scaleDown = 0.94f) {
                                    onUnsend()
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Unsend",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                style = TextStyle(
                                    brush = MomoPrimaryGradient
                                )
                            )
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MomoPrimaryGradient)
                                .bounceClick(scaleDown = 0.94f) {
                                    onDeleteForMe()
                                }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Delete",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(10.dp))

                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MomoPrimaryGradient)
                                .bounceClick(scaleDown = 0.94f) {
                                    onDeleteForMe()
                                }
                                .padding(horizontal = 22.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Delete",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }
    }
}
