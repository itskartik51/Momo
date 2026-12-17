package com.personal.momo.UI_Screens.Chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

object KeyboardHeightHelper {
    private const val PREFS_NAME = "momo_keyboard_prefs"
    private const val KEY_HEIGHT = "cached_keyboard_height_dp"
    const val DEFAULT_KEYBOARD_HEIGHT_DP = 305f

    fun getCachedKeyboardHeight(context: Context): Float {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return sp.getFloat(KEY_HEIGHT, DEFAULT_KEYBOARD_HEIGHT_DP)
    }

    fun saveKeyboardHeight(context: Context, heightDp: Float) {
        if (heightDp in 180f..520f) {
            val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (sp.getFloat(KEY_HEIGHT, 0f) != heightDp) {
                sp.edit().putFloat(KEY_HEIGHT, heightDp).apply()
            }
        }
    }
}

object RecentEmojiHelper {
    private const val PREFS_NAME = "momo_recent_emojis"
    private const val KEY_RECENTS = "recent_emojis_csv"
    private const val MAX_RECENTS = 36

    fun getRecentEmojis(context: Context): List<String> {
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val csv = sp.getString(KEY_RECENTS, "") ?: ""
        if (csv.isBlank()) return emptyList()
        return csv.split(",").filter { it.isNotBlank() }
    }

    fun recordEmoji(context: Context, emojiStr: String) {
        if (emojiStr.isBlank()) return
        val current = getRecentEmojis(context).toMutableList()
        current.remove(emojiStr)
        current.add(0, emojiStr)
        val trimmed = current.take(MAX_RECENTS)
        val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().putString(KEY_RECENTS, trimmed.joinToString(",")).apply()
    }
}

object ReactionFrequencyHelper {
    private const val PREFS_NAME = "momo_reaction_frequency"
    private const val KEY_HISTORY = "last_50_reactions_history"
    private const val MAX_HISTORY = 50
    private const val ENTRY_SEPARATOR = "\u001F"
    private const val PAIR_SEPARATOR = "\u001E"

    private val FIXED_CAPSULE_EMOJIS = listOf("❤️", "😘", "👍", "😎")
    private val BACKUP_CAPSULE_EMOJIS = listOf("😂", "😮", "😢", "🙏", "🔥", "😍", "👏", "🥰")

    private fun normalizeEmoji(emoji: String): String {
        return emoji.trim().replace("\uFE0F", "")
    }

    fun emojisMatch(first: String?, second: String?): Boolean {
        if (first.isNullOrBlank() || second.isNullOrBlank()) return false
        return first.trim() == second.trim() || normalizeEmoji(first) == normalizeEmoji(second)
    }

    private fun loadHistory(context: Context): MutableList<Pair<String, String>> {
        return try {
            val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = sp.getString(KEY_HISTORY, "") ?: ""
            if (raw.isBlank()) return mutableListOf()
            raw.split(ENTRY_SEPARATOR)
                .mapNotNull { entry ->
                    val parts = entry.split(PAIR_SEPARATOR)
                    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                        parts[0] to parts[1]
                    } else null
                }
                .toMutableList()
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    private fun saveHistory(context: Context, history: List<Pair<String, String>>) {
        try {
            val trimmed = history.takeLast(MAX_HISTORY)
            val encoded = trimmed.joinToString(ENTRY_SEPARATOR) { (msgId, emoji) ->
                val safeId = msgId.replace(ENTRY_SEPARATOR, "").replace(PAIR_SEPARATOR, "")
                val safeEmoji = emoji.replace(ENTRY_SEPARATOR, "").replace(PAIR_SEPARATOR, "")
                "$safeId$PAIR_SEPARATOR$safeEmoji"
            }
            val sp = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            sp.edit().putString(KEY_HISTORY, encoded).apply()
        } catch (_: Exception) {}
    }

    fun recordReaction(context: Context, messageId: String, emojiStr: String) {
        if (messageId.isBlank() || emojiStr.isBlank()) return
        val history = loadHistory(context)
        history.removeAll { it.first == messageId }
        history.add(messageId to emojiStr)
        saveHistory(context, history)
    }

    fun removeReaction(context: Context, messageId: String) {
        if (messageId.isBlank()) return
        val history = loadHistory(context)
        val removed = history.removeAll { it.first == messageId }
        if (removed) {
            saveHistory(context, history)
        }
    }

    fun getFrequentEmojis(context: Context): List<String> {
        val history = loadHistory(context)
        if (history.isEmpty()) return emptyList()

        val counts = HashMap<String, Int>()
        val lastSeenIndex = HashMap<String, Int>()
        val displayForm = HashMap<String, String>()

        history.forEachIndexed { index, (_, emoji) ->
            val key = normalizeEmoji(emoji)
            counts[key] = (counts[key] ?: 0) + 1
            lastSeenIndex[key] = index
            displayForm[key] = emoji
        }

        return counts.keys
            .sortedWith(
                compareByDescending<String> { counts[it] ?: 0 }
                    .thenByDescending { lastSeenIndex[it] ?: -1 }
            )
            .mapNotNull { displayForm[it] }
    }

    fun buildCapsuleEmojis(
        context: Context,
        currentMyReaction: String?,
        maxCount: Int = 12
    ): List<String> {
        val result = ArrayList<String>(maxCount)
        val seenKeys = HashSet<String>(maxCount)

        fun addUnique(emoji: String) {
            val key = normalizeEmoji(emoji)
            if (result.size < maxCount && key.isNotEmpty() && seenKeys.add(key)) {
                result.add(emoji)
            }
        }

        FIXED_CAPSULE_EMOJIS.forEach { addUnique(it) }

        val activeReaction = currentMyReaction?.takeIf { it.isNotBlank() }
        if (activeReaction != null && !seenKeys.contains(normalizeEmoji(activeReaction))) {
            addUnique(activeReaction)
        }

        getFrequentEmojis(context).forEach { addUnique(it) }
        BACKUP_CAPSULE_EMOJIS.forEach { addUnique(it) }

        return result
    }
}

fun deleteLastCharacterOrEmoji(text: String): String {
    if (text.isEmpty()) return ""
    return try {
        val codePointCount = text.codePointCount(0, text.length)
        if (codePointCount <= 1) return ""
        val offset = text.offsetByCodePoints(0, codePointCount - 1)
        text.substring(0, offset)
    } catch (_: Exception) {
        text.dropLast(1)
    }
}

@Composable
internal fun EmojiText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    style: TextStyle = TextStyle.Default,
    onTextLayout: (TextLayoutResult) -> Unit = {}
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = fontSize,
        fontWeight = fontWeight,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = overflow,
        style = style,
        onTextLayout = onTextLayout
    )
}

private val CapsulePlusIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CapsulePlus",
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

@Composable
internal fun ReactionCapsuleOverlay(
    messageId: String,
    currentMyReaction: String?,
    isOutgoing: Boolean,
    tapOffsetInContainer: Offset,
    containerWidthPx: Int,
    containerHeightPx: Int,
    topSafeBoundaryPx: Float,
    bottomSafeBoundaryPx: Float,
    onEmojiSelect: (String) -> Unit,
    onPlusClick: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val capsuleBgColor = if (isDarkTheme) Color(0xFF1F272B) else Color.White
    val capsuleBorderColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.08f)
    } else {
        Color.Black.copy(alpha = 0.07f)
    }
    val selectedCircleColor = if (isDarkTheme) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color.Black.copy(alpha = 0.09f)
    }
    val plusCircleBgColor = if (isDarkTheme) {
        Color(0xFF333A3E)
    } else {
        Color(0xFFE9EDEF)
    }
    val plusIconTint = if (isDarkTheme) {
        Color.White.copy(alpha = 0.88f)
    } else {
        Color(0xFF3B4A54)
    }

    val capsuleEmojis = remember(messageId, currentMyReaction) {
        ReactionFrequencyHelper.buildCapsuleEmojis(
            context = context,
            currentMyReaction = currentMyReaction,
            maxCount = 12
        )
    }

    val capsuleHeightDp = 50.dp
    val sideMarginDp = 10.dp
    val gapAboveTapPx = with(density) { 14.dp.toPx() }
    val gapBelowTapPx = with(density) { 18.dp.toPx() }
    val sideMarginPx = with(density) { sideMarginDp.toPx() }
    val screenAvailableWidthDp = with(density) { containerWidthPx.toDp() } - (sideMarginDp * 2) - 4.dp
    val visibleEmojiStripWidthDp = (screenAvailableWidthDp - 52.dp).coerceIn(180.dp, 244.dp)
    val emojiSlotWidthDp = visibleEmojiStripWidthDp / 6f

    val estimatedWidthPx = with(density) { (visibleEmojiStripWidthDp + 52.dp).roundToPx() }
    val estimatedHeightPx = with(density) { capsuleHeightDp.roundToPx() }

    var measuredSize by remember(messageId) {
        mutableStateOf(IntSize(estimatedWidthPx, estimatedHeightPx))
    }

    val capsuleProgress = remember(messageId) { Animatable(0f) }
    LaunchedEffect(messageId) {
        capsuleProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 155, easing = FastOutSlowInEasing)
        )
    }

    val scrollState = rememberScrollState()

    val effectiveWidthPx = if (measuredSize.width > 0) measuredSize.width else estimatedWidthPx
    val effectiveHeightPx = if (measuredSize.height > 0) measuredSize.height else estimatedHeightPx

    val targetX = if (isOutgoing) {
        (containerWidthPx - effectiveWidthPx - sideMarginPx)
    } else {
        sideMarginPx
    }.coerceIn(
        sideMarginPx,
        (containerWidthPx - effectiveWidthPx - sideMarginPx).coerceAtLeast(sideMarginPx)
    )

    val aboveTapY = tapOffsetInContainer.y - effectiveHeightPx - gapAboveTapPx
    val rawTargetY = if (aboveTapY >= topSafeBoundaryPx) {
        aboveTapY
    } else {
        tapOffsetInContainer.y + gapBelowTapPx
    }
    val maxAllowedY = (bottomSafeBoundaryPx - effectiveHeightPx).coerceAtLeast(topSafeBoundaryPx)
    val targetY = rawTargetY.coerceIn(topSafeBoundaryPx, maxAllowedY)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(messageId) {
                detectTapGestures(
                    onTap = { onDismiss() },
                    onLongPress = { onDismiss() }
                )
            }
    ) {
        Surface(
            modifier = Modifier
                .offset {
                    IntOffset(
                        x = targetX.roundToInt(),
                        y = targetY.roundToInt()
                    )
                }
                .onSizeChanged { measuredSize = it }
                .graphicsLayer {
                    val p = capsuleProgress.value
                    val s = 0.80f + (0.20f * p)
                    scaleX = s
                    scaleY = s
                    alpha = (p * 1.35f).coerceIn(0f, 1f)
                    transformOrigin = TransformOrigin(
                        pivotFractionX = if (isOutgoing) 0.90f else 0.10f,
                        pivotFractionY = 1f
                    )
                }
                .height(capsuleHeightDp)
                .pointerInput(messageId) {
                    detectTapGestures(onTap = {})
                },
            shape = CircleShape,
            color = capsuleBgColor,
            border = BorderStroke(width = 0.8.dp, color = capsuleBorderColor),
            shadowElevation = 8.dp
        ) {
            Row(
                modifier = Modifier.padding(start = 7.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(visibleEmojiStripWidthDp)
                        .height(capsuleHeightDp)
                        .clipToBounds()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val fadeWidthPx = 18.dp.toPx()
                            val w = size.width
                            if (w > fadeWidthPx * 2f) {
                                if (scrollState.value > 0) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Transparent, Color.Black),
                                            startX = 0f,
                                            endX = fadeWidthPx
                                        ),
                                        topLeft = Offset(0f, 0f),
                                        size = Size(fadeWidthPx, size.height),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                                if (scrollState.value < scrollState.maxValue) {
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Black, Color.Transparent),
                                            startX = w - fadeWidthPx,
                                            endX = w
                                        ),
                                        topLeft = Offset(w - fadeWidthPx, 0f),
                                        size = Size(fadeWidthPx, size.height),
                                        blendMode = BlendMode.DstIn
                                    )
                                }
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(scrollState),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        capsuleEmojis.forEachIndexed { index, emojiStr ->
                            val isSelected = ReactionFrequencyHelper.emojisMatch(emojiStr, currentMyReaction)
                            CapsuleEmojiCell(
                                messageId = messageId,
                                index = index,
                                emoji = emojiStr,
                                isSelected = isSelected,
                                selectedCircleColor = selectedCircleColor,
                                slotWidthDp = emojiSlotWidthDp,
                                onClick = { onEmojiSelect(emojiStr) }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(4.dp))

                val plusInteraction = remember { MutableInteractionSource() }
                val isPlusPressed by plusInteraction.collectIsPressedAsState()
                val plusScale by animateFloatAsState(
                    targetValue = if (isPlusPressed) 0.86f else 1f,
                    animationSpec = tween(durationMillis = 90),
                    label = "capsulePlusScale"
                )

                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .graphicsLayer {
                            scaleX = plusScale
                            scaleY = plusScale
                        }
                        .clip(CircleShape)
                        .background(plusCircleBgColor)
                        .clickable(
                            interactionSource = plusInteraction,
                            indication = null
                        ) {
                            onPlusClick()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = CapsulePlusIcon,
                        contentDescription = "More reactions",
                        tint = plusIconTint,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CapsuleEmojiCell(
    messageId: String,
    index: Int,
    emoji: String,
    isSelected: Boolean,
    selectedCircleColor: Color,
    slotWidthDp: androidx.compose.ui.unit.Dp,
    onClick: () -> Unit
) {
    val shouldStagger = index < 6
    val waveScale = remember(messageId, index) {
        Animatable(if (shouldStagger) 0.35f else 1f)
    }

    LaunchedEffect(messageId, index) {
        if (shouldStagger) {
            delay(index * 22L)
            waveScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.65f,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.82f else 1f,
        animationSpec = tween(durationMillis = 85),
        label = "capsuleEmojiPress"
    )

    Box(
        modifier = Modifier
            .width(slotWidthDp)
            .height(44.dp)
            .graphicsLayer {
                val combinedScale = waveScale.value * pressScale
                scaleX = combinedScale
                scaleY = combinedScale
                alpha = if (shouldStagger) {
                    ((waveScale.value - 0.2f) / 0.8f).coerceIn(0f, 1f)
                } else 1f
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null
            ) {
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        if (isSelected) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(selectedCircleColor)
            )
        }

        Text(
            text = emoji,
            fontSize = 26.sp,
            textAlign = TextAlign.Center,
            style = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false)
            )
        )
    }
}

private val StickerTabIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "StickerTabIcon",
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

private val RecentClockIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "RecentClock",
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

private val TabSmileIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabSmile",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 18c-4.41 0-8-3.59-8-8s3.59-8 8-8 8 3.59 8 8-3.59 8-8 8zm3.5-9c.83 0 1.5-.67 1.5-1.5S16.33 8 15.5 8 14 8.67 14 9.5s.67 1.5 1.5 1.5zm-7 0c.83 0 1.5-.67 1.5-1.5S9.33 8 8.5 8 7 8.67 7 9.5 7.67 11 8.5 11zm3.5 6.5c2.33 0 4.31-1.46 5.11-3.5H6.89c.8 2.04 2.78 3.5 5.11 3.5z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val TabAnimalsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabAnimals",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M4.5 11c1.38 0 2.5-1.12 2.5-2.5S5.88 6 4.5 6 2 7.12 2 8.5 3.12 11 4.5 11zm15 0c1.38 0 2.5-1.12 2.5-2.5S20.88 6 19.5 6 17 7.12 17 8.5s1.12 2.5 2.5 2.5zm-11-4C9.88 7 11 5.88 11 4.5S9.88 2 8.5 2 6 3.12 6 4.5 7.12 7 8.5 7zm7 0c1.38 0 2.5-1.12 2.5-2.5S16.88 2 15.5 2 13 3.12 13 4.5s1.12 2.5 2.5 2.5zM12 9.5c-3.04 0-5.5 2.46-5.5 5.5 0 2.76 1.84 5 4.5 5.4v1.6h2v-1.6c2.66-.4 4.5-2.64 4.5-5.4 0-3.04-2.46-5.5-5.5-5.5z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val TabFoodIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabFood",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M18.06 22.99h1.66c.84 0 1.53-.64 1.63-1.46L23 5.05h-5V1h-1.97v4.05h-4.97l.3 2.34c1.71.47 3.31 1.32 4.27 2.26 1.44 1.42 2.43 2.89 2.43 5.29v8.05zM1 21.99V21h15v.99c0 .55-.45 1-1 1H2c-.55 0-1-.45-1-1zm15-4H1v-2c0-2.21 3.58-4 8-4s8 1.79 8 4v2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val TabActivityIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabActivity",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 3.09c2.8.49 5 2.68 5.5 5.47L15 12l-2-2.5V5.09zM5.5 13.56c.49-2.8 2.68-5 5.47-5.5L12 9.9l-2 2.1-4.5 1.56zm.53 2.94L9 15l2 2.1v4.81c-2.8-.49-5-2.68-5.47-5.41zm7.97 4.41V16.9l2-2 3 1.5c-.49 2.76-2.68 4.96-5 5.51z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val TabTravelIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabTravel",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M18.92 6.01C18.72 5.42 18.16 5 17.5 5h-11c-.66 0-1.21.42-1.42 1.01L3 12v8c0 .55.45 1 1 1h1c.55 0 1-.45 1-1v-1h12v1c0 .55.45 1 1 1h1c.55 0 1-.45 1-1v-8l-2.08-5.99zM6.5 16c-.83 0-1.5-.67-1.5-1.5S5.67 13 6.5 13s1.5.67 1.5 1.5S7.33 16 6.5 16zm11 0c-.83 0-1.5-.67-1.5-1.5s.67-1.5 1.5-1.5 1.5.67 1.5 1.5-.67 1.5-1.5 1.5zM5 11l1.5-4.5h11L19 11H5z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val TabObjectsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabObjects",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M9 21c0 .55.45 1 1 1h4c.55 0 1-.45 1-1v-1H9v1zm3-19C8.14 2 5 5.14 5 9c0 2.38 1.19 4.47 3 5.74V17c0 .55.45 1 1 1h6c.55 0 1-.45 1-1v-2.26c1.81-1.27 3-3.36 3-5.74 0-3.86-3.14-7-7-7z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val TabSymbolsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabSymbols",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val TabFlagsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "TabFlags",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M14.4 6L14 4H5v17h2v-7h5.6l.4 2h7V6z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val EmojiBackspaceIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "EmojiBackspace",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M22 3H7c-.69 0-1.23.35-1.59.88L0 12l5.41 8.11c.36.53.9.89 1.59.89h15c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm-3 12.59L17.59 17 14 13.41 10.41 17 9 15.59 12.59 12 9 8.41 10.41 7 14 10.59 17.59 7 19 8.41 15.41 12 19 15.59z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private data class NativeEmojiCategory(
    val title: String,
    val icon: ImageVector,
    val emojis: List<String>
)

private val CategoryTabsMeta = listOf(
    "Recent" to RecentClockIcon,
    "Smileys & People" to TabSmileIcon,
    "Animals & Nature" to TabAnimalsIcon,
    "Food & Drink" to TabFoodIcon,
    "Activity" to TabActivityIcon,
    "Travel & Places" to TabTravelIcon,
    "Objects" to TabObjectsIcon,
    "Symbols" to TabSymbolsIcon,
    "Flags" to TabFlagsIcon
)

private object NativeEmojiStore {
    val smileys: List<String> = listOf(
        "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂", "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩", "😘", "😗",
        "😚", "😙", "😋", "😛", "😜", "🤪", "😝", "🤑", "🤗", "🤭", "🤫", "🤔", "🤐", "🤨", "😐", "😑", "😶", "😏",
        "😒", "🙄", "😬", "🤥", "😌", "😔", "😪", "🤤", "😴", "😷", "🤒", "🤕", "🤢", "🤮", "🤧", "🥵", "🥶", "🥴",
        "😵", "🤯", "🤠", "🥳", "🥸", "😎", "🤓", "🧐", "😕", "😟", "🙁", "😮", "😯", "😲", "😳", "🥺", "😦", "😧",
        "😨", "😰", "😥", "😢", "😭", "😱", "😖", "😣", "😞", "😓", "😩", "😫", "🥱", "😤", "😡", "😠", "🤬", "😈",
        "👿", "💀", "💩", "🤡", "👹", "👺", "👻", "👽", "👾", "🤖", "😺", "😸", "😹", "😻", "😼", "😽", "🙀", "😿",
        "😾", "🙈", "🙉", "🙊", "💋", "💌", "💘", "💝", "💖", "💗", "💓", "💞", "💕", "💟", "❣️", "💔", "❤️", "🧡",
        "💛", "💚", "💙", "💜", "🤎", "🖤", "🤍", "💯", "💢", "💥", "💫", "💦", "💨", "🕳️", "💣", "💬", "🗨️", "🗯️",
        "💭", "💤", "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤌", "🤏", "✌️", "🤞", "🫰", "🤟", "🤘", "🤙", "👈", "👉",
        "👆", "🖕", "👇", "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜", "👏", "🙌", "🫶", "👐", "🤲", "🤝", "🙏", "🫂",
        "✍️", "💅", "🤳", "💪", "🦵", "🦶", "👂", "👃", "🧠", "👀", "👁️", "👅", "👄"
    )

    val animals: List<String> = listOf(
        "🐶", "🐱", "🐭", "🐹", "🐰", "🦊", "🐻", "🐼", "🐻‍❄️", "🐨", "🐯", "🦁", "🐮", "🐷", "🐽", "🐸", "🐵", "🐒",
        "🐔", "🐧", "🐦", "🐤", "🐣", "🐥", "🦆", "🦅", "🦉", "🦇", "🐺", "🐗", "🐴", "🦄", "🐝", "🐛", "🦋", "🐌",
        "🐞", "🐜", "🦟", "🦗", "🕷️", "🕸️", "🦂", "🐢", "🐍", "🦎", "🦖", "🦕", "🐙", "🦑", "🦐", "🦞", "🦀", "🐡",
        "🐠", "🐟", "🐬", "🐳", "🐋", "🦈", "🐊", "🐅", "🐆", "🦓", "🦍", "🦧", "🐘", "🦛", "🦏", "🐪", "🐫", "🦒",
        "🦘", "🐃", "🐂", "🐄", "🐎", "🐖", "🐏", "🐑", "🦙", "🐐", "🦌", "🐕", "🐩", "🦮", "🐈", "🐈‍⬛", "🐓", "🦃",
        "🦚", "🦜", "🦢", "🦩", "🕊️", "🐇", "🦝", "🦨", "🦡", "🦦", "🦥", "🐁", "🐀", "🐿️", "🦔", "🐾", "🐉", "🐲",
        "🌵", "🎄", "🌲", "🌳", "🌴", "🌱", "🌿", "☘️", "🍀", "🎍", "🪴", "🎋", "🍃", "🍂", "🍁", "🍄", "🌾", "💐",
        "🌷", "🌹", "🥀", "🌺", "🌸", "🌼", "🌻", "🌞", "🌝", "🌛", "🌚", "🌕", "🌖", "🌗", "🌘", "🌑", "🌒", "🌓",
        "🌔", "🌙", "🌎", "🌍", "🌏", "🪐", "⭐", "🌟", "✨", "⚡", "☄️", "💥", "🔥", "🌪️", "🌈", "☀️", "🌤️", "⛅",
        "🌥️", "☁️", "🌦️", "🌧️", "🌨️", "🌩️", "❄️", "☃️", "⛄", "🌬️", "💨", "💧", "💦", "☔", "🌊"
    )

    val food: List<String> = listOf(
        "🍏", "🍎", "🍐", "🍊", "🍋", "🍌", "🍉", "🍇", "🍓", "🫐", "🍈", "🍒", "🍑", "🥭", "🍍", "🥥", "🥝", "🍅",
        "🍆", "🥑", "🥦", "🥬", "🥒", "🌶️", "🫑", "🌽", "🥕", "🫒", "🧄", "🧅", "🥔", "🍠", "🥐", "🥯", "🍞", "🥖",
        "🥨", "🧀", "🥚", "🍳", "🧈", "🥞", "🧇", "🥓", "🥩", "🍗", "🍖", "🌭", "🍔", "🍟", "🍕", "🫓", "🥪", "🥙",
        "🧆", "🌮", "🌯", "🫔", "🥗", "🥘", "🫕", "🥫", "🍝", "🍜", "🍲", "🍛", "🍣", "🍱", "🥟", "🦪", "🍤", "🍙",
        "🍚", "🍘", "🍥", "🥠", "🥮", "🍢", "🍡", "🍧", "🍨", "🍦", "🥧", "🧁", "🍰", "🎂", "🍮", "🍭", "🍬", "🍫",
        "🍿", "🍩", "🍪", "🌰", "🥜", "🍯", "🥛", "🍼", "🫖", "☕", "🍵", "🧃", "🥤", "🧋", "🍶", "🍺", "🍻", "🥂",
        "🍷", "🥃", "🍸", "🍹", "🧉", "🍾", "🧊", "🥄", "🍴", "🍽️", "🥣", "🥡", "🥢", "🧂"
    )

    val activity: List<String> = listOf(
        "⚽", "🏀", "🏈", "⚾", "🥎", "🎾", "🏐", "🏉", "🥏", "🎱", "🪀", "🏓", "🏸", "🏒", "🏑", "🥍", "🏏", "🪃",
        "🥅", "⛳", "🪁", "🏹", "🎣", "🤿", "🥊", "🥋", "🎽", "🛹", "🛼", "🛷", "⛸️", "🎿", "⛷️", "🏂", "🪂", "🏋️",
        "🤼", "🤸", "⛹️", "🤺", "🤾", "🏌️", "🏇", "🧘", "🏄", "🏊", "🤽", "🚣", "🧗", "🚵", "🚴", "🏆", "🥇", "🥈",
        "🥉", "🏅", "🎖️", "🏵️", "🎗️", "🎫", "🎟️", "🎪", "🤹", "🎭", "🩰", "🎨", "🎬", "🎤", "🎧", "🎼", "🎹", "🥁",
        "🎷", "🎺", "🪗", "🎸", "🪕", "🎻", "🎲", "♟️", "🎯", "🎳", "🎮", "🎰", "🧩"
    )

    val travel: List<String> = listOf(
        "🚗", "🚕", "🚙", "🚌", "🚎", "🏎️", "🚓", "🚑", "🚒", "🚐", "🛻", "🚚", "🚛", "🚜", "🛴", "🚲", "🛵", "🏍️",
        "🛺", "🚨", "🚔", "🚍", "🚘", "🚖", "🚡", "🚠", "🚟", "🚃", "🚋", "🚞", "🚝", "🚄", "🚅", "🚈", "🚂", "🚆",
        "🚇", "🚊", "🚉", "🚁", "🛩️", "✈️", "🛫", "🛬", "🪂", "💺", "🛰️", "🚀", "🛸", "🛶", "⛵", "🚤", "🛥️", "🛳️",
        "⛴️", "🚢", "⚓", "🛟", "⛽", "🚧", "🚦", "🚥", "🚏", "🗺️", "🗿", "🗽", "🗼", "🏰", "🏯", "🏟️", "🎡", "🎢",
        "🎠", "⛲", "🏖️", "🏝️", "🏜️", "🌋", "⛰️", "🏔️", "🗻", "🏕️", "⛺", "🛖", "🏠", "🏡", "🏘️", "🏚️", "🏗️", "🏢",
        "🏬", "🏣", "🏤", "🏥", "🏦", "🏨", "🏪", "🏫", "🏩", "💒", "🏛️", "⛪", "🕌", "🛕", "🕍", "⛩️", "🕋"
    )

    val objects: List<String> = listOf(
        "⌚", "📱", "📲", "💻", "⌨️", "🖥️", "🖨️", "🖱️", "🕹️", "💽", "💾", "💿", "📀", "📼", "📷", "📸", "📹", "🎥",
        "📽️", "🎞️", "📞", "☎️", "📟", "📠", "📺", "📻", "🎙️", "🎚️", "🎛️", "🧭", "⏱️", "⏲️", "⏰", "🕰️", "⌛", "⏳",
        "📡", "🔋", "🪫", "🔌", "💡", "🔦", "🕯️", "🧯", "🗑️", "🪣", "🛒", "💷", "💶", "💵", "💴", "💰", "🪙", "💳",
        "💎", "⚖️", "🪜", "🧰", "🪛", "🔧", "🔨", "⚒️", "🛠️", "⛏️", "🪚", "🔩", "⚙️", "🧱", "⛓️", "🧲", "🔫", "💣",
        "🧨", "🪓", "🔪", "🗡️", "⚔️", "🛡️", "🚬", "⚰️", "🪦", "⚱️", "🏺", "🔮", "📿", "🧿", "💈", "⚗️", "🔭", "🔬",
        "🩹", "🩺", "🩻", "🩼", "💊", "💉", "🩸", "🧬", "🦠", "🧫", "🧪", "🌡️", "🧹", "🪠", "🧺", "🧻", "🚽", "🚰",
        "🚿", "🛁", "🧼", "🪥", "🪒", "🧽", "🧴", "🗝️", "🔑", "🔐", "🔏", "🔒", "🔓", "🔔", "🔕", "📢", "📣", "🔍", "🔎"
    )

    val symbols: List<String> = listOf(
        "❤️", "🧡", "💛", "💚", "💙", "💜", "🤎", "🖤", "🤍", "💔", "❣️", "💕", "💞", "💓", "💗", "💖", "💘", "💝",
        "💟", "☮️", "✝️", "☪️", "🕉️", "☸️", "✡️", "🔯", "🕎", "☯️", "☦️", "🛐", "⛎", "♈", "♉", "♊", "♋", "♌",
        "♍", "♎", "♏", "♐", "♑", "♒", "♓", "🆔", "⚛️", "☢️", "☣️", "📴", "📳", "🈶", "🈚", "🈸", "🈺", "🈷️", "✴️",
        "🆚", "💮", "🉐", "㊙️", "㊗️", "🈴", "🈵", "🈹", "🈲", "🅰️", "🅱️", "🆎", "🆑", "🅾️", "🆘", "❌", "⭕", "🛑",
        "⛔", "📛", "🚫", "💯", "💢", "♨️", "🚷", "🚯", "🚳", "🚱", "🔞", "📵", "🚭", "❗", "❕", "❓", "❔", "‼️",
        "⁉️", "🔅", "🔆", "〽️", "⚠️", "🚸", "🔱", "⚜️", "🔰", "♻️", "✅", "🈯", "💹", "❇️", "✳️", "❎", "🌐", "💠",
        "Ⓜ️", "🌀", "💤", "🏧", "🚾", "♿", "🅿️", "🛗", "🈳", "🈂️", "🛂", "🛃", "🛄", "🛅", "🚹", "🚺", "🚼", "🚻",
        "🚮", "🎦", "📶", "🈁", "🔣", "ℹ️", "🔤", "🔡", "🔠", "🔢", "#️⃣", "*️⃣", "0️⃣", "1️⃣", "2️⃣", "3️⃣", "4️⃣",
        "5️⃣", "6️⃣", "7️⃣", "8️⃣", "9️⃣", "🔟", "🔲", "🔳", "🔴", "🟠", "🟡", "🟢", "🔵", "🟣", "🟤", "⚫", "⚪",
        "🟥", "🟧", "🟨", "🟩", "🟦", "🟪", "🟫", "⬛", "⬜", "🔈", "🔉", "🔊", "🔇", "🔔", "🔕", "📣", "📢", "💬",
        "💭", "🗯️", "♠️", "♣️", "♥️", "♦️", "🃏", "🎴", "🀄"
    )

    val flags: List<String> = listOf(
        "🏁", "🚩", "🎌", "🏴", "🏳️", "🏳️‍🌈", "🏳️‍⚧️", "🏴‍☠️", "🇮🇳", "🇺🇸", "🇬🇧", "🇨🇦", "🇦🇺", "🇩🇪", "🇫🇷", "🇯🇵",
        "🇰🇷", "🇨🇳", "🇷🇺", "🇧🇷", "🇿🇦", "🇮🇹", "🇪🇸", "🇳🇿", "🇸🇬", "🇦🇪", "🇸🇦", "🇮🇱", "🇹🇷", "🇪🇬", "🇲🇽", "🇦🇷",
        "🇦🇹", "🇧🇪", "🇨🇭", "🇩🇰", "🇫🇮", "🇬🇷", "🇮🇪", "🇳🇱", "🇳🇴", "🇵🇱", "🇵🇹", "🇸🇪", "🇹🇭", "🇻🇳", "🇲🇾", "🇵🇭",
        "🇮🇩", "🇵🇰", "🇧🇩", "🇳🇵", "🇱🇰", "🇲🇻", "🇧🇹", "🇦🇫", "🇶🇦", "🇰🇼", "🇴🇲", "🇧🇭", "🇯🇴", "🇱🇧", "🇮🇶", "🇮🇷"
    )
}

private val CuratedCategories: List<NativeEmojiCategory> = listOf(
    NativeEmojiCategory("Smileys & People", TabSmileIcon, NativeEmojiStore.smileys),
    NativeEmojiCategory("Animals & Nature", TabAnimalsIcon, NativeEmojiStore.animals),
    NativeEmojiCategory("Food & Drink", TabFoodIcon, NativeEmojiStore.food),
    NativeEmojiCategory("Activity", TabActivityIcon, NativeEmojiStore.activity),
    NativeEmojiCategory("Travel & Places", TabTravelIcon, NativeEmojiStore.travel),
    NativeEmojiCategory("Objects", TabObjectsIcon, NativeEmojiStore.objects),
    NativeEmojiCategory("Symbols", TabSymbolsIcon, NativeEmojiStore.symbols),
    NativeEmojiCategory("Flags", TabFlagsIcon, NativeEmojiStore.flags)
)

private fun hasAllFilesAccess(): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else {
        true
    }
}

private fun requestAllFilesAccess(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (_: Exception) {}
        }
    }
}

@Composable
fun ChatEmojiPicker(
    heightDp: Float,
    onEmojiClick: (String) -> Unit,
    onBackspaceClick: () -> Unit,
    onStickerClick: ((File) -> Unit)? = null,
    recordToTypingRecents: Boolean = (onStickerClick != null)
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val pickerBgColor = if (isDarkTheme) Color(0xFF12141A) else MaterialTheme.colorScheme.surface
    val pillContainerColor = if (isDarkTheme) Color(0xFF1F222B) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val pillActiveBgColor = if (isDarkTheme) Color(0xFF323644) else Color.White
    val bottomBarBgColor = if (isDarkTheme) Color(0xFF161820) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f)
    val iconActiveTint = if (isDarkTheme) Color.White else Color(0xFF111318)
    val iconInactiveTint = if (isDarkTheme) Color.White.copy(alpha = 0.48f) else Color(0xFF111318).copy(alpha = 0.45f)

    val stickersEnabled = onStickerClick != null
    val pageCount = if (stickersEnabled) 2 else 1
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })

    var selectedCategoryIndex by remember { mutableIntStateOf(0) }
    var isProgrammaticScroll by remember { mutableStateOf(false) }
    // Snapshot frozen for the entire time the picker stays open; updates only after closing and reopening
    val recentEmojis = remember { RecentEmojiHelper.getRecentEmojis(context) }
    var savedStickers by remember { mutableStateOf<List<File>>(emptyList()) }
    var askedStoragePermissionOnce by remember { mutableStateOf(false) }

    val emojiListState = rememberLazyListState(initialFirstVisibleItemIndex = 0)
    val stickerLoader = remember(context) { MediaRenderCache.getStickerImageLoader(context) }

    suspend fun reloadStickersFromFolder() {
        val loaded = withContext(Dispatchers.IO) {
            MomoStorage.getSavedStickers(context)
        }
        savedStickers = loaded
    }

    LaunchedEffect(stickersEnabled, pagerState.currentPage) {
        if (stickersEnabled) {
            if (pagerState.currentPage == 1 && !hasAllFilesAccess() && !askedStoragePermissionOnce) {
                askedStoragePermissionOnce = true
                requestAllFilesAccess(context)
            }
            reloadStickersFromFolder()
        }
    }

    // Re-scan sticker folder automatically when returning from Settings or File Manager
    DisposableEffect(lifecycleOwner, stickersEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && stickersEnabled) {
                coroutineScope.launch {
                    reloadStickersFromFolder()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(emojiListState) {
        snapshotFlow { emojiListState.firstVisibleItemIndex }
            .collect { visibleIndex ->
                if (!isProgrammaticScroll) {
                    val targetTab = visibleIndex.coerceIn(0, CategoryTabsMeta.lastIndex)
                    if (selectedCategoryIndex != targetTab) {
                        selectedCategoryIndex = targetTab
                    }
                }
            }
    }

    // Outer height matches WindowInsets.ime 1:1 so switching keyboard <-> emoji never shifts the input bar
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .background(pickerBgColor)
            .navigationBarsPadding()
    ) {
        // 1. WhatsApp-style Top Bar: Centered Pill (Emoji | Sticker) + Top-Right Backspace
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 10.dp)
        ) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(pillContainerColor)
                    .padding(3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                val isEmojiTabSelected = pagerState.currentPage == 0
                val emojiPillBg by animateColorAsState(
                    targetValue = if (isEmojiTabSelected) pillActiveBgColor else Color.Transparent,
                    animationSpec = tween(durationMillis = 160),
                    label = "EmojiPillBg"
                )
                val emojiTabScale by animateFloatAsState(
                    targetValue = if (isEmojiTabSelected) 1.06f else 1.0f,
                    animationSpec = tween(durationMillis = 160),
                    label = "EmojiTabScale"
                )

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(emojiPillBg)
                        .bounceClick(scaleDown = 0.92f) {
                            coroutineScope.launch {
                                pagerState.animateScrollToPage(0)
                            }
                        }
                        .padding(horizontal = 18.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = TabSmileIcon,
                        contentDescription = "Emojis",
                        tint = if (isEmojiTabSelected) iconActiveTint else iconInactiveTint,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer {
                                scaleX = emojiTabScale
                                scaleY = emojiTabScale
                            }
                    )
                }

                if (stickersEnabled) {
                    val isStickerTabSelected = pagerState.currentPage == 1
                    val stickerPillBg by animateColorAsState(
                        targetValue = if (isStickerTabSelected) pillActiveBgColor else Color.Transparent,
                        animationSpec = tween(durationMillis = 160),
                        label = "StickerPillBg"
                    )
                    val stickerTabScale by animateFloatAsState(
                        targetValue = if (isStickerTabSelected) 1.06f else 1.0f,
                        animationSpec = tween(durationMillis = 160),
                        label = "StickerTabScale"
                    )

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(stickerPillBg)
                            .bounceClick(scaleDown = 0.92f) {
                                coroutineScope.launch {
                                    pagerState.animateScrollToPage(1)
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = StickerTabIcon,
                            contentDescription = "Stickers",
                            tint = if (isStickerTabSelected) iconActiveTint else iconInactiveTint,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer {
                                    scaleX = stickerTabScale
                                    scaleY = stickerTabScale
                                }
                        )
                    }
                }
            }

            if (pagerState.currentPage == 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .size(38.dp)
                        .clip(CircleShape)
                        .bounceClick(scaleDown = 0.88f) {
                            onBackspaceClick()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = EmojiBackspaceIcon,
                        contentDescription = "Backspace",
                        tint = iconActiveTint.copy(alpha = 0.88f),
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }

        // 2. Swipeable Content Area (Page 0 = Exact 9-column WhatsApp Emojis, Page 1 = 5-column Stickers)
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) { page ->
            if (page == 0) {
                LazyColumn(
                    state = emojiListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp)
                ) {
                    item(key = "section_recent") {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "Recent",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = iconInactiveTint,
                                modifier = Modifier.padding(top = 4.dp, bottom = 5.dp, start = 4.dp)
                            )

                            if (recentEmojis.isNotEmpty()) {
                                val recentRows = remember(recentEmojis) { recentEmojis.chunked(9) }
                                recentRows.forEach { rowEmojis ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        rowEmojis.forEach { emojiStr ->
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .aspectRatio(1f)
                                                    .bounceClick(scaleDown = 0.88f) {
                                                        onEmojiClick(emojiStr)
                                                        if (recordToTypingRecents) {
                                                            RecentEmojiHelper.recordEmoji(context, emojiStr)
                                                        }
                                                    },
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = emojiStr,
                                                    fontSize = 28.sp,
                                                    textAlign = TextAlign.Center,
                                                    style = TextStyle(
                                                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                    )
                                                )
                                            }
                                        }
                                        val emptySlots = 9 - rowEmojis.size
                                        repeat(emptySlots) {
                                            Spacer(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .aspectRatio(1f)
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = "No recent emojis",
                                    fontSize = 12.sp,
                                    color = iconInactiveTint.copy(alpha = 0.75f),
                                    modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 10.dp)
                                )
                            }
                        }
                    }

                    itemsIndexed(CuratedCategories, key = { _, cat -> cat.title }) { _, category ->
                        val categoryRows = remember(category.emojis) { category.emojis.chunked(9) }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                        ) {
                            Text(
                                text = category.title,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = iconInactiveTint,
                                modifier = Modifier.padding(top = 10.dp, bottom = 5.dp, start = 4.dp)
                            )

                            categoryRows.forEach { rowEmojis ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    rowEmojis.forEach { emojiStr ->
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                                .bounceClick(scaleDown = 0.88f) {
                                                    onEmojiClick(emojiStr)
                                                    if (recordToTypingRecents) {
                                                        RecentEmojiHelper.recordEmoji(context, emojiStr)
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = emojiStr,
                                                fontSize = 28.sp,
                                                textAlign = TextAlign.Center,
                                                style = TextStyle(
                                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                                )
                                            )
                                        }
                                    }
                                    val emptySlots = 9 - rowEmojis.size
                                    repeat(emptySlots) {
                                        Spacer(
                                            modifier = Modifier
                                                .weight(1f)
                                                .aspectRatio(1f)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            } else {
                // Exact WhatsApp sticker density: 5 stickers per row
                if (savedStickers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .bounceClick(scaleDown = 0.96f) {
                                if (!hasAllFilesAccess()) {
                                    requestAllFilesAccess(context)
                                } else {
                                    coroutineScope.launch {
                                        reloadStickersFromFolder()
                                    }
                                }
                            }
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No stickers found",
                            fontSize = 13.5.sp,
                            color = iconInactiveTint,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(5),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(savedStickers, key = { it.absolutePath }) { stickerFile ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .bounceClick(scaleDown = 0.90f) {
                                        onStickerClick?.invoke(stickerFile)
                                    }
                                    .padding(2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                AsyncImage(
                                    model = stickerFile,
                                    imageLoader = stickerLoader,
                                    contentDescription = "Sticker",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Full-Width Bottom Category Pill Bar (evenly spans edge-to-edge like WhatsApp)
        if (pagerState.currentPage == 0) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .background(bottomBarBgColor)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CategoryTabsMeta.forEachIndexed { index, (title, icon) ->
                    val isSelected = selectedCategoryIndex == index
                    val pillColor by animateColorAsState(
                        targetValue = if (isSelected) pillActiveBgColor else Color.Transparent,
                        animationSpec = tween(durationMillis = 150),
                        label = "CategoryPillBg"
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (isSelected) 1.08f else 1.0f,
                        animationSpec = tween(durationMillis = 150),
                        label = "CategoryIconScale"
                    )

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .bounceClick(scaleDown = 0.90f) {
                                selectedCategoryIndex = index
                                isProgrammaticScroll = true
                                coroutineScope.launch {
                                    emojiListState.animateScrollToItem(index)
                                    isProgrammaticScroll = false
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(pillColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = title,
                                tint = if (isSelected) iconActiveTint else iconInactiveTint,
                                modifier = Modifier
                                    .size(21.dp)
                                    .graphicsLayer {
                                        scaleX = iconScale
                                        scaleY = iconScale
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}
