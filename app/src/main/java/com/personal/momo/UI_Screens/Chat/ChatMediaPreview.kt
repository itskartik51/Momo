package com.personal.momo.UI_Screens.Chat

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

private val PreviewBackArrowIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PreviewBackArrow",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val PreviewPlayIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PreviewPlay",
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

private val PreviewSmileIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PreviewSmile",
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

private val PreviewKeyboardIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PreviewKeyboard",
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

private val PreviewSendIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "PreviewSend",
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

@Composable
internal fun ChatMediaPreview(
    mediaUri: Uri,
    mediaType: Int,
    initialCaption: String = "",
    onBackToGallery: () -> Unit,
    onSend: (String) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val configuration = LocalConfiguration.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val isViewOnceArmed by ChatIsolate.isViewOnceArmedFlow.collectAsState()
    var showViewOnceToastPill by remember(mediaUri) { mutableStateOf(false) }
    var viewOnceToggleTrigger by remember(mediaUri) { mutableIntStateOf(0) }

    DisposableEffect(mediaUri) {
        onDispose {
            ChatIsolate.resetViewOnceArmed()
        }
    }

    LaunchedEffect(viewOnceToggleTrigger) {
        if (viewOnceToggleTrigger > 0 && isViewOnceArmed) {
            showViewOnceToastPill = true
            delay(1800L)
            showViewOnceToastPill = false
        } else {
            showViewOnceToastPill = false
        }
    }

    var captionFieldValue by remember(mediaUri) {
        mutableStateOf(
            TextFieldValue(
                text = initialCaption,
                selection = TextRange(initialCaption.length)
            )
        )
    }
    var actionDispatched by remember(mediaUri) { mutableStateOf(false) }

    // Read-only lookup of keyboard/root metrics managed by ChatScreen (no duplicate pref writes)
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

    val imeBottom = WindowInsets.ime.getBottom(density)
    val navBarsBottom = WindowInsets.navigationBars.getBottom(density)
    val statusBarsTop = WindowInsets.statusBars.getTop(density)

    var videoFrameBitmap by remember(mediaUri, mediaType) { mutableStateOf<Bitmap?>(null) }
    var isVideoFrameLoading by remember(mediaUri, mediaType) { mutableStateOf(mediaType == 2) }

    var isVideoPlaying by remember(mediaUri, mediaType) { mutableStateOf(false) }
    var isVideoBuffering by remember(mediaUri, mediaType) { mutableStateOf(false) }
    var isPlayWhenReady by remember(mediaUri, mediaType) { mutableStateOf(false) }
    var hasRenderedFirstFrame by remember(mediaUri, mediaType) { mutableStateOf(false) }

    val exoPlayer = remember(mediaUri, mediaType) {
        if (mediaType == 2) {
            ExoPlayer.Builder(context).build().apply {
                repeatMode = Player.REPEAT_MODE_OFF
                playWhenReady = false
                setMediaItem(MediaItem.fromUri(mediaUri))
                prepare()
            }
        } else {
            null
        }
    }

    DisposableEffect(exoPlayer) {
        if (exoPlayer == null) {
            return@DisposableEffect onDispose {}
        }
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isVideoPlaying = playing
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                isPlayWhenReady = playWhenReady
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isVideoBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) {
                    isVideoPlaying = false
                    isVideoBuffering = false
                    isPlayWhenReady = false
                    exoPlayer.pause()
                }
            }

            override fun onRenderedFirstFrame() {
                hasRenderedFirstFrame = true
            }

            override fun onPlayerError(error: PlaybackException) {
                isVideoPlaying = false
                isVideoBuffering = false
                isPlayWhenReady = false
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        if (exoPlayer == null) {
            return@DisposableEffect onDispose {}
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP,
                Lifecycle.Event.ON_DESTROY -> {
                    exoPlayer.pause()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    fun toggleVideoPlayback() {
        val player = exoPlayer ?: return
        if (actionDispatched) return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE) {
                player.prepare()
            }
            val duration = player.duration.coerceAtLeast(0L)
            if (player.playbackState == Player.STATE_ENDED ||
                (duration > 0L && player.currentPosition >= duration - 100L)
            ) {
                player.seekTo(0L)
            }
            player.play()
        }
    }

    LaunchedEffect(mediaUri, mediaType) {
        if (mediaType == 2) {
            isVideoFrameLoading = true
            val decoded = withContext(Dispatchers.IO) {
                extractVideoPreviewFrame(context, mediaUri)
            }
            videoFrameBitmap = decoded
            isVideoFrameLoading = false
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

    SideEffect {
        val window = (context as? Activity)?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }

    DisposableEffect(context, view) {
        val window = (context as? Activity)?.window
        val previousLightStatusBars = window?.let {
            WindowCompat.getInsetsController(it, view).isAppearanceLightStatusBars
        }
        val previousLightNavBars = window?.let {
            WindowCompat.getInsetsController(it, view).isAppearanceLightNavigationBars
        }
        onDispose {
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                if (previousLightStatusBars != null) {
                    controller.isAppearanceLightStatusBars = previousLightStatusBars
                }
                if (previousLightNavBars != null) {
                    controller.isAppearanceLightNavigationBars = previousLightNavBars
                }
            }
        }
    }

    BackHandler {
        when {
            isEmojiPickerOpen -> {
                closeEmojiPickerImmediately()
            }
            isKeyboardVisibleState || imeBottom > 0 -> {
                focusManager.clearFocus()
                keyboardController?.hide()
            }
            else -> {
                if (!actionDispatched) {
                    actionDispatched = true
                    exoPlayer?.pause()
                    ChatIsolate.resetViewOnceArmed()
                    onBackToGallery()
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures { }
            }
    ) {
        val currentRootHeightPx = constraints.maxHeight
        if (currentRootHeightPx > maxRootHeightPx) {
            maxRootHeightPx = currentRootHeightPx
        }

        val effectiveMaxRootHeightPx = maxOf(maxRootHeightPx, currentRootHeightPx)
        val osShrinkPx = (effectiveMaxRootHeightPx - currentRootHeightPx).coerceAtLeast(0)
        val liveKeyboardHeightPx = maxOf(osShrinkPx, imeBottom)
        val cachedKeyboardHeightPx = with(density) { cachedKeyboardHeightDp.dp.roundToPx() }
        val minKeyboardThresholdPx = navBarsBottom + with(density) { 120.dp.roundToPx() }
        val closedThresholdPx = navBarsBottom + with(density) { 24.dp.roundToPx() }
        val roundingTolerancePx = with(density) { 2.dp.roundToPx() }
        val minReleaseHeightPx = (cachedKeyboardHeightPx - roundingTolerancePx)
            .coerceAtLeast(minKeyboardThresholdPx)
        val isKeyboardActuallyOpen = liveKeyboardHeightPx > minKeyboardThresholdPx

        SideEffect {
            if (isKeyboardVisibleState != isKeyboardActuallyOpen) {
                isKeyboardVisibleState = isKeyboardActuallyOpen
            }
        }

        // Keep emoji dock locked until IME reaches full cached height to avoid mid-transition drop/jerk
        LaunchedEffect(liveKeyboardHeightPx, cachedKeyboardHeightPx, isWaitingForImeToShow) {
            if (liveKeyboardHeightPx > minKeyboardThresholdPx) {
                if (isWaitingForImeToShow && liveKeyboardHeightPx >= minReleaseHeightPx) {
                    isEmojiPickerOpen = false
                    isWaitingForImeToShow = false
                } else if (!isWaitingForImeToHide && !isWaitingForImeToShow && isEmojiPickerOpen) {
                    isEmojiPickerOpen = false
                }

                if (!isWaitingForImeToHide) {
                    delay(160L)
                    val settledDp = with(density) { liveKeyboardHeightPx.toDp().value }
                    if (settledDp in 180f..520f && abs(cachedKeyboardHeightDp - settledDp) > 1f) {
                        cachedKeyboardHeightDp = settledDp
                    }
                    if (isWaitingForImeToShow) {
                        isEmojiPickerOpen = false
                        isWaitingForImeToShow = false
                    }
                }
            } else if (liveKeyboardHeightPx <= closedThresholdPx) {
                if (isWaitingForImeToHide) {
                    isWaitingForImeToHide = false
                }
            }
        }

        val isGestureNav = navBarsBottom in 1..with(density) { 36.dp.roundToPx() }
        val restingBottomPx = if (isGestureNav) {
            (navBarsBottom - with(density) { 4.dp.roundToPx() }).coerceAtLeast(with(density) { 16.dp.roundToPx() })
        } else {
            navBarsBottom
        }

        val isPanelActive = isEmojiPickerOpen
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

        // Locked full-screen dimensions so photo/video and Play button NEVER move up when keyboard or emoji opens
        val fullHeightDp = with(density) { effectiveMaxRootHeightPx.toDp() }
        val fixedMediaTopPadDp = with(density) { statusBarsTop.toDp() } + 8.dp
        val fixedMediaBottomPadDp = with(density) { restingBottomPx.toDp() } + 62.dp

        // 1. Frozen Media Canvas (pinned to Top with full resting height)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .height(fullHeightDp)
                .background(Color.Black)
                .padding(top = fixedMediaTopPadDp, bottom = fixedMediaBottomPadDp)
                .pointerInput(exoPlayer, isKeyboardActuallyOpen, isEmojiPickerOpen) {
                    if (exoPlayer != null) {
                        detectTapGestures(
                            onTap = {
                                if (!isKeyboardActuallyOpen && !isEmojiPickerOpen) {
                                    toggleVideoPlayback()
                                }
                            }
                        )
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (mediaType == 2 && exoPlayer != null) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            player = exoPlayer
                        }
                    },
                    update = { playerView ->
                        if (playerView.player != exoPlayer) {
                            playerView.player = exoPlayer
                        }
                    }
                )

                val frame = videoFrameBitmap
                if (!hasRenderedFirstFrame && frame != null) {
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = "Selected video preview",
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                }

                val isBufferingActive = isVideoBuffering && isPlayWhenReady && !isVideoPlaying
                if (isBufferingActive || (!hasRenderedFirstFrame && frame == null && isVideoFrameLoading)) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(38.dp),
                        color = Color.White.copy(alpha = 0.88f),
                        strokeWidth = 2.8.dp
                    )
                }

                AnimatedVisibility(
                    visible = !isVideoPlaying && !isBufferingActive && (hasRenderedFirstFrame || !isVideoFrameLoading),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                            .border(1.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                            .bounceClick(scaleDown = 0.94f) {
                                toggleVideoPlayback()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = PreviewPlayIcon,
                            contentDescription = "Play video",
                            tint = Color.White,
                            modifier = Modifier
                                .size(32.dp)
                                .padding(start = 2.dp)
                        )
                    }
                }
            } else {
                AsyncImage(
                    model = mediaUri,
                    contentDescription = "Selected photo preview",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }
        }

        // Tap anywhere on the media to dismiss keyboard / emoji picker (and pause playing video) cleanly
        if (isKeyboardActuallyOpen || isEmojiPickerOpen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.16f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        exoPlayer?.pause()
                        closeEmojiPickerImmediately()
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
            )
        }

        // 2. Fixed Top-Left Back Button (returns to gallery picker or camera)
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 10.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.48f))
                .bounceClick(scaleDown = 0.90f) {
                    if (!actionDispatched) {
                        actionDispatched = true
                        exoPlayer?.pause()
                        closeEmojiPickerImmediately()
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        ChatIsolate.resetViewOnceArmed()
                        onBackToGallery()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = PreviewBackArrowIcon,
                contentDescription = "Back",
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }

        // 3. Bottom Caption Bar + Curtain-Clipped Emoji Picker Dock
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.62f)
                        )
                    )
                ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AnimatedVisibility(
                visible = showViewOnceToastPill,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1B1C24).copy(alpha = 0.92f))
                        .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (mediaType == 2) "Video set to view once" else "Photo set to view once",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }

            MediaPreviewCaptionBar(
                textFieldValue = captionFieldValue,
                onTextFieldValueChange = { captionFieldValue = it },
                isEmojiPickerOpen = isEmojiPickerOpen && !isWaitingForImeToShow,
                isViewOnceArmed = isViewOnceArmed,
                onToggleViewOnce = {
                    ChatIsolate.toggleViewOnceArmed()
                    viewOnceToggleTrigger++
                },
                onToggleEmojiPicker = {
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
                    if (isEmojiPickerOpen) {
                        isWaitingForImeToHide = false
                        isWaitingForImeToShow = true
                    }
                },
                onSend = {
                    if (!actionDispatched) {
                        actionDispatched = true
                        exoPlayer?.pause()
                        closeEmojiPickerImmediately()
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        onSend(captionFieldValue.text)
                    }
                }
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(bottomSpaceDp)
                    .clipToBounds(),
                contentAlignment = Alignment.TopCenter
            ) {
                if (isEmojiPickerOpen) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .wrapContentHeight(align = Alignment.Top, unbounded = true)
                    ) {
                        ChatEmojiPicker(
                            heightDp = cachedKeyboardHeightDp,
                            recordToTypingRecents = true,
                            onEmojiClick = { emojiStr ->
                                captionFieldValue = ChatTool.insertEmojiAtSelection(
                                    currentValue = captionFieldValue,
                                    emojiStr = emojiStr
                                )
                            },
                            onBackspaceClick = {
                                captionFieldValue = ChatTool.deletePreviousGraphemeOrSelection(
                                    currentValue = captionFieldValue
                                )
                            },
                            onStickerClick = null
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaPreviewCaptionBar(
    textFieldValue: TextFieldValue,
    onTextFieldValueChange: (TextFieldValue) -> Unit,
    isEmojiPickerOpen: Boolean,
    isViewOnceArmed: Boolean,
    onToggleViewOnce: () -> Unit,
    onToggleEmojiPicker: () -> Unit,
    onInputClick: () -> Unit,
    onSend: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val inputSurfaceColor = MaterialTheme.colorScheme.surface

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp, max = 120.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(inputSurfaceColor)
                .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.90f) {
                        focusRequester.requestFocus()
                        onToggleEmojiPicker()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isEmojiPickerOpen) PreviewKeyboardIcon else PreviewSmileIcon,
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
                        text = "Add a caption...",
                        fontSize = 16.5.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }

                BasicTextField(
                    value = textFieldValue,
                    onValueChange = onTextFieldValueChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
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
                    maxLines = 5,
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
                                onInputClick()
                                focusRequester.requestFocus()
                                keyboardController?.show()
                            }
                    )
                }
            }

            Spacer(modifier = Modifier.width(6.dp))

            // WhatsApp-style View Once toggle on the right inside caption bar
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.90f) {
                        onToggleViewOnce()
                    },
                contentAlignment = Alignment.Center
            ) {
                ViewOnceCircleIcon(
                    isOpened = false,
                    isArmedFilled = isViewOnceArmed,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.80f),
                    size = 22.dp
                )
            }
        }

        Spacer(modifier = Modifier.width(7.dp))

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MomoPrimaryGradient)
                .bounceClick(scaleDown = 0.94f) {
                    onSend()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = PreviewSendIcon,
                contentDescription = "Send",
                tint = Color.White,
                modifier = Modifier
                    .size(20.dp)
                    .padding(start = 2.dp)
            )
        }
    }
}

private fun extractVideoPreviewFrame(context: Context, videoUri: Uri): Bitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, videoUri)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            retriever.getScaledFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 1280, 1280)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(-1L)
        } else {
            retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(-1L)
        }
    } catch (_: Exception) {
        null
    } finally {
        try {
            retriever.release()
        } catch (_: Exception) {}
    }
}
