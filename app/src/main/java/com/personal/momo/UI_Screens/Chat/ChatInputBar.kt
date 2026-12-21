package com.personal.momo.UI_Screens.Chat

import android.net.Uri
import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.group
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.MomoRedLight
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

private val InputSmileIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InputSmile",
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

private val InputKeyboardIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InputKeyboard",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M20 5H4c-1.1 0-1.99.9-1.99 2L2 17c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm-9 3h2v2h-2V8zm0 3h2v2h-2v-2zM8 8h2v2H8V8zm0 3h2v2H8v-2zm-1 2H5v-2h2v2zm0-3H5V8h2v2zm9 7H8v-2h8v2zm0-4h-2v-2h2v2zm0-3h-2V8h2v2zm3 3h-2v-2h2v2zm0-3h-2V8h2v2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val AttachClipIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "AttachClip",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        group(rotate = 45f, pivotX = 12f, pivotY = 12f) {
            addPath(
                pathData = PathParser().parsePathString(
                    "M16.5 6v11.5c0 2.21-1.79 4-4 4s-4-1.79-4-4V5c0-1.38 1.12-2.5 2.5-2.5s2.5 1.12 2.5 2.5v10.5c0 .55-.45 1-1 1s-1-.45-1-1V6H10v9.5c0 1.38 1.12 2.5 2.5 2.5s2.5-1.12 2.5-2.5V5c0-2.21-1.79-4-4-4S7 2.79 7 5v12.5c0 3.04 2.46 5.5 5.5 5.5s5.5-2.46 5.5-5.5V6h-1.5z"
                ).toNodes(),
                fill = SolidColor(Color.White)
            )
        }
    }.build()
}

private val CameraOutlinedIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "CameraOutlined",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M20 4h-3.17L15 2H9L7.17 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2zm0 14H4V6h4.05l1.83-2h4.24l1.83 2H20v12zM12 7c-2.76 0-5 2.24-5 5s2.24 5 5 5 5-2.24 5-5-2.24-5-5-5zm0 8c-1.65 0-3-1.35-3-3s1.35-3 3-3 3 1.35 3 3-1.35 3-3 3z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val SendIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Send",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val CloseIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Close",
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

private val InputPlayIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "InputPlay",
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
private fun rememberAdaptiveInputColors(): Pair<Color, Color> {
    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val containerColor = MaterialTheme.colorScheme.surface
    val borderColor = if (isDarkTheme) {
        Color(0xFF2B2F3C)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    return containerColor to borderColor
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatInputBar(
    textFieldValue: TextFieldValue,
    onTextFieldValueChange: (TextFieldValue) -> Unit,
    isEmojiPickerOpen: Boolean = false,
    onToggleEmojiPicker: () -> Unit = {},
    onInputClick: () -> Unit = {},
    replyingToMessage: ChatMessage?,
    onCancelReply: () -> Unit,
    editingMessage: ChatMessage? = null,
    onCancelEdit: () -> Unit = {},
    myCode: Int,
    partnerDisplayName: String,
    onCameraClick: () -> Unit,
    onGalleryClick: () -> Unit,
    onStickerReceived: (Uri) -> Unit = {},
    onScheduleSend: () -> Unit = {},
    onOpenScheduledMessages: () -> Unit = {},
    onSend: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val (inputSurfaceColor, _) = rememberAdaptiveInputColors()

    // Compose 1.7 TextFieldState is required so EditorInfo advertises image/* MIME types to Gboard
    val textFieldState = rememberTextFieldState(initialText = textFieldValue.text)
    val currentTextFieldValue by rememberUpdatedState(textFieldValue)
    val currentOnTextFieldValueChange by rememberUpdatedState(onTextFieldValueChange)
    val pendingEmittedToParent = remember { ArrayDeque<TextFieldValue>() }
    var pendingKeyboardShow by remember { mutableStateOf(false) }

    LaunchedEffect(isEmojiPickerOpen, pendingKeyboardShow) {
        if (!isEmojiPickerOpen && pendingKeyboardShow) {
            pendingKeyboardShow = false
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    LaunchedEffect(textFieldValue) {
        val matchedIndex = pendingEmittedToParent.indexOfLast { it == textFieldValue }
        if (matchedIndex >= 0) {
            repeat(matchedIndex + 1) {
                if (pendingEmittedToParent.isNotEmpty()) {
                    pendingEmittedToParent.removeFirst()
                }
            }
            return@LaunchedEffect
        }
        pendingEmittedToParent.clear()

        val currentStateText = textFieldState.text.toString()
        val currentSelection = textFieldState.selection
        if (currentStateText != textFieldValue.text || currentSelection != textFieldValue.selection) {
            textFieldState.edit {
                val oldText = toString()
                val newText = textFieldValue.text
                if (oldText != newText) {
                    var prefixLen = 0
                    val minLen = minOf(oldText.length, newText.length)
                    while (prefixLen < minLen && oldText[prefixLen] == newText[prefixLen]) {
                        prefixLen++
                    }
                    var oldEnd = oldText.length
                    var newEnd = newText.length
                    while (oldEnd > prefixLen && newEnd > prefixLen && oldText[oldEnd - 1] == newText[newEnd - 1]) {
                        oldEnd--
                        newEnd--
                    }
                    if (prefixLen > 0 && Character.isHighSurrogate(oldText[prefixLen - 1])) {
                        prefixLen--
                    }
                    while (oldEnd < oldText.length && Character.isLowSurrogate(oldText[oldEnd])) {
                        oldEnd++
                        newEnd++
                    }
                    replace(prefixLen, oldEnd, newText.substring(prefixLen, newEnd))
                }
                val safeStart = textFieldValue.selection.start.coerceIn(0, length)
                val safeEnd = textFieldValue.selection.end.coerceIn(0, length)
                selection = TextRange(safeStart, safeEnd)
            }
        }
    }

    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() to textFieldState.selection }
            .collect { (newText, newSel) ->
                val latestParent = currentTextFieldValue
                if (newText != latestParent.text || newSel != latestParent.selection) {
                    val updated = TextFieldValue(
                        text = newText,
                        selection = newSel
                    )
                    if (pendingEmittedToParent.size >= 12) {
                        pendingEmittedToParent.removeFirst()
                    }
                    pendingEmittedToParent.addLast(updated)
                    currentOnTextFieldValueChange(updated)
                }
            }
    }

    // Receives stickers/GIFs inserted directly from Gboard and sends them immediately
    val stickerContentReceiver = remember(context, onStickerReceived) {
        ReceiveContentListener { transferableContent ->
            if (!transferableContent.hasMediaType(MediaType.Image)) {
                return@ReceiveContentListener transferableContent
            }
            transferableContent.consume { item ->
                val uri = item.uri
                if (uri != null) {
                    try {
                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        if (bytes != null && bytes.isNotEmpty()) {
                            val cacheDir = File(context.cacheDir, "keyboard_stickers").apply {
                                if (!exists()) mkdirs()
                            }
                            val tempFile = File(cacheDir, "KB_STK_${UUID.randomUUID().toString().take(8)}.webp")
                            tempFile.writeBytes(bytes)
                            onStickerReceived(Uri.fromFile(tempFile))
                            true
                        } else {
                            false
                        }
                    } catch (_: Exception) {
                        false
                    }
                } else {
                    false
                }
            }
        }
    }

    LaunchedEffect(replyingToMessage, editingMessage) {
        if (replyingToMessage != null || editingMessage != null) {
            focusRequester.requestFocus()
        }
    }

    var isSendPressed by remember { mutableStateOf(false) }
    var lastEmptyTapElapsedMs by remember { mutableLongStateOf(0L) }
    val sendButtonScale by animateFloatAsState(
        targetValue = if (isSendPressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "SendButtonScale"
    )

    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        AnimatedVisibility(
            visible = editingMessage != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            editingMessage?.let { targetMessage ->
                EditPreviewBar(
                    message = targetMessage,
                    onCancelEdit = onCancelEdit
                )
            }
        }

        AnimatedVisibility(
            visible = replyingToMessage != null && editingMessage == null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            replyingToMessage?.let { targetMessage ->
                ReplyPreviewBar(
                    message = targetMessage,
                    myCode = myCode,
                    partnerDisplayName = partnerDisplayName,
                    onCancelReply = onCancelReply
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Single borderless WhatsApp-style capsule
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp, max = 120.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(inputSurfaceColor)
                    .padding(
                        start = 10.dp,
                        end = if (textFieldValue.text.isEmpty() && editingMessage == null) 12.dp else 16.dp,
                        top = 7.dp,
                        bottom = 7.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .bounceClick(scaleDown = 0.90f) {
                            if (isEmojiPickerOpen) {
                                pendingKeyboardShow = true
                            }
                            onToggleEmojiPicker()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isEmojiPickerOpen) InputKeyboardIcon else InputSmileIcon,
                        contentDescription = if (isEmojiPickerOpen) "Keyboard" else "Emoji",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (textFieldValue.text.isEmpty()) {
                        Text(
                            text = if (editingMessage != null) "Edit message" else "Message",
                            fontSize = 16.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false)
                            )
                        )
                    }

                    BasicTextField(
                        state = textFieldState,
                        readOnly = isEmojiPickerOpen,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .contentReceiver(stickerContentReceiver),
                        textStyle = TextStyle(
                            fontSize = 16.5.sp,
                            lineHeight = 21.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        ),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            autoCorrectEnabled = true,
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Default
                        ),
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 5),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)
                    )

                    if (isEmojiPickerOpen) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    pendingKeyboardShow = true
                                    onInputClick()
                                }
                        )
                    }
                }

                if (textFieldValue.text.isEmpty() && editingMessage == null) {
                    Spacer(modifier = Modifier.width(4.dp))

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .bounceClick(scaleDown = 0.90f) {
                                onGalleryClick()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AttachClipIcon,
                            contentDescription = "Attach Media",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .bounceClick(scaleDown = 0.90f) {
                                onCameraClick()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = CameraOutlinedIcon,
                            contentDescription = "Camera",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(7.dp))

            // Send Button:
            // - Non-empty input: Tap = immediate send, 1.0s Hold (no vibration) = Schedule Picker
            // - Empty input: Double tap within 350ms = Open Scheduled Messages popup
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .graphicsLayer {
                        scaleX = sendButtonScale
                        scaleY = sendButtonScale
                    }
                    .clip(CircleShape)
                    .background(MomoPrimaryGradient)
                    .pointerInput(editingMessage != null, textFieldValue.text.isNotBlank()) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            isSendPressed = true
                            val hasTypedText = textFieldValue.text.trim().isNotEmpty()
                            val isEditing = editingMessage != null
                            val canSchedule = !isEditing && hasTypedText
                            var holdTriggered = false

                            val holdJob = if (canSchedule) {
                                coroutineScope.launch {
                                    delay(1000L)
                                    holdTriggered = true
                                    isSendPressed = false
                                    onScheduleSend()
                                }
                            } else {
                                null
                            }

                            val up = waitForUpOrCancellation()
                            holdJob?.cancel()
                            isSendPressed = false

                            if (up != null && !holdTriggered) {
                                if (!hasTypedText && !isEditing) {
                                    val nowElapsed = SystemClock.elapsedRealtime()
                                    if (lastEmptyTapElapsedMs > 0L && (nowElapsed - lastEmptyTapElapsedMs) <= 350L) {
                                        lastEmptyTapElapsedMs = 0L
                                        onOpenScheduledMessages()
                                    } else {
                                        lastEmptyTapElapsedMs = nowElapsed
                                    }
                                } else {
                                    lastEmptyTapElapsedMs = 0L
                                    onSend()
                                }
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = SendIcon,
                    contentDescription = "Send",
                    tint = Color.White,
                    modifier = Modifier
                        .size(20.dp)
                        .padding(start = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun EditPreviewBar(
    message: ChatMessage,
    onCancelEdit: () -> Unit
) {
    val (inputSurfaceColor, inputBorderColor) = rememberAdaptiveInputColors()

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
        shape = RoundedCornerShape(14.dp),
        color = inputSurfaceColor,
        border = BorderStroke(
            width = 0.8.dp,
            color = inputBorderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(MomoPrimaryGradient)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Editing message",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MomoRedLight,
                    maxLines = 1,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )

                Spacer(modifier = Modifier.height(2.5.dp))

                EmojiText(
                    text = message.text.ifBlank { if (message.mediaType == 2) "Video" else "Photo" },
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    lineHeight = 17.sp,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Box(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.94f) {
                        onCancelEdit()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CloseIcon,
                    contentDescription = "Cancel Edit",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun ReplyPreviewBar(
    message: ChatMessage,
    myCode: Int,
    partnerDisplayName: String,
    onCancelReply: () -> Unit
) {
    val context = LocalContext.current
    val (inputSurfaceColor, inputBorderColor) = rememberAdaptiveInputColors()
    val isLightSurface = MaterialTheme.colorScheme.background.luminance() >= 0.5f

    val isMyMessage = message.senderId == myCode
    val accentColor = when {
        isMyMessage -> MomoRedLight
        isLightSurface -> Color(0xFF00897B)
        else -> AquaMintColor
    }
    val senderName = if (isMyMessage) "You" else partnerDisplayName

    val isSticker = message.mediaType == 3
    val isMedia = message.mediaType > 0
    val previewText = when {
        message.mediaType == 3 -> "Sticker"
        message.mediaType == 1 -> if (message.text.isNotBlank()) "Photo: ${message.text}" else "Photo"
        message.mediaType == 2 -> if (message.text.isNotBlank()) "Video: ${message.text}" else "Video"
        else -> message.text.ifBlank { "Message" }
    }

    val mediaFile = remember(message.localPath, message.fileId) {
        val path = message.localPath
        if (!path.isNullOrBlank()) {
            MediaRenderCache.getFile(path) ?: run {
                val resolved = MomoStorage.resolveLocalMediaFile(context, path)
                if (resolved != null) MediaRenderCache.putFile(path, resolved)
                resolved
            }
        } else if (isSticker) {
            MomoStorage.findStickerFileById(context, message.fileId)
        } else {
            null
        }
    }

    val blurBitmap = remember(message.blurPreview) {
        val b64 = message.blurPreview
        if (b64.isNullOrBlank()) null
        else {
            MediaRenderCache.getBlurBitmap(b64) ?: run {
                val decoded = decodeBlurPreviewBitmap(b64)
                if (decoded != null) MediaRenderCache.putBlurBitmap(b64, decoded)
                decoded
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
        shape = RoundedCornerShape(14.dp),
        color = inputSurfaceColor,
        border = BorderStroke(
            width = 0.8.dp,
            color = inputBorderColor
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .background(accentColor)
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = senderName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )

                Spacer(modifier = Modifier.height(2.5.dp))

                EmojiText(
                    text = previewText,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.82f),
                    lineHeight = 17.sp,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }

            if (isMedia) {
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(40.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (isSticker) Color.Transparent else Color.Black.copy(alpha = 0.35f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (mediaFile != null || blurBitmap != null) {
                        AsyncImage(
                            model = mediaFile ?: blurBitmap,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = if (isSticker) ContentScale.Fit else ContentScale.Crop
                        )
                    }

                    if (message.mediaType == 2) {
                        Box(
                            modifier = Modifier
                                .size(19.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = InputPlayIcon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.94f) {
                        onCancelReply()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CloseIcon,
                    contentDescription = "Cancel Reply",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}
