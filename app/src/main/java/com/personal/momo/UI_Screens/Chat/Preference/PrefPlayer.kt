package com.personal.momo.UI_Screens.Chat.Preference

import android.app.Activity
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.personal.momo.UI_Screens.Chat.StatusItem
import com.personal.momo.UI_Screens.Chat.ViewOnceCircleIcon
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.isActive
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val PlayerAccentColor = Color(0xFFFF2E63)

private val BottomOverlayGradient = Brush.verticalGradient(
    colors = listOf(
        Color.Transparent,
        Color.Black.copy(alpha = 0.28f),
        Color.Black.copy(alpha = 0.55f)
    )
)

private val BackArrowIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "BackArrow",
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

private val PlayIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Play",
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

private val PauseIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Pause",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M6 19h4V5H6v14zm8-14v14h4V5h-4z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

@Composable
fun PrefPlayer(
    mediaUri: Uri? = null,
    mediaPath: String? = null,
    mediaFile: File? = null,
    isVideo: Boolean = false,
    caption: String? = null,
    isViewOnce: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    // Keep host Activity protected while View Once media is on screen
    DisposableEffect(context, isViewOnce) {
        if (!isViewOnce) return@DisposableEffect onDispose {}
        val activityWindow = (context as? Activity)?.window
        val hadSecureFlag = activityWindow?.let {
            (it.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        } ?: false
        activityWindow?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (activityWindow != null && !hadSecureFlag) {
                activityWindow.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    // Auto-close and trigger cleanup if user switches app or locks screen during View Once
    DisposableEffect(lifecycleOwner, isViewOnce) {
        if (!isViewOnce) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                currentOnDismiss()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    BackHandler {
        currentOnDismiss()
    }

    val resolvedUri = remember(mediaUri, mediaPath, mediaFile) {
        when {
            mediaUri != null -> mediaUri
            mediaFile != null && mediaFile.exists() -> Uri.fromFile(mediaFile)
            !mediaPath.isNullOrBlank() -> {
                if (mediaPath.startsWith("http://") || mediaPath.startsWith("https://") || mediaPath.startsWith("content://")) {
                    Uri.parse(mediaPath)
                } else {
                    val localFile = File(mediaPath)
                    if (localFile.exists()) Uri.fromFile(localFile) else Uri.parse(mediaPath)
                }
            }
            else -> null
        }
    }

    val cleanCaption = remember(caption) {
        caption?.trim().orEmpty()
    }

    var areControlsVisible by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = { currentOnDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        SideEffect {
            var dialogWindow = (dialogView as? DialogWindowProvider)?.window
            var currentParent = dialogView.parent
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
                if (isViewOnce) {
                    dialogWindow.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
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
                val controller = WindowCompat.getInsetsController(dialogWindow, dialogView)
                controller.isAppearanceLightStatusBars = false
                controller.isAppearanceLightNavigationBars = false
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (isVideo) {
                VideoPlayerContent(
                    uri = resolvedUri,
                    caption = cleanCaption,
                    isViewOnce = isViewOnce,
                    controlsVisible = areControlsVisible,
                    onToggleControls = { areControlsVisible = !areControlsVisible }
                )
            } else {
                PhotoViewerContent(
                    mediaTarget = resolvedUri ?: mediaPath ?: mediaFile,
                    isViewOnce = isViewOnce,
                    onToggleControls = { areControlsVisible = !areControlsVisible }
                )

                if (cleanCaption.isNotEmpty()) {
                    AnimatedVisibility(
                        visible = areControlsVisible,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(BottomOverlayGradient)
                                .navigationBarsPadding()
                                .padding(start = 18.dp, end = 18.dp, top = 26.dp, bottom = 12.dp)
                        ) {
                            ExpandableCaptionText(
                                caption = cleanCaption,
                                isViewOnce = isViewOnce
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = areControlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Row(
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(top = 16.dp, start = 16.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.65f))
                            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                            .bounceClick(scaleDown = 0.94f) {
                                currentOnDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = BackArrowIcon,
                            contentDescription = "Back",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    if (isViewOnce) {
                        Spacer(modifier = Modifier.width(10.dp))

                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(18.dp))
                                .padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ViewOnceCircleIcon(
                                tint = Color.White,
                                isFilled = false,
                                showNumber = true,
                                size = 16.dp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isVideo) "View once video" else "View once photo",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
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
}

@Composable
fun PrefPlayer(
    statuses: List<StatusItem>,
    displayName: String,
    avatarUrl: String?,
    isOwnStatus: Boolean,
    initialIndex: Int = 0,
    onReplySend: ((status: StatusItem, replyText: String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    PrefStatusPlayer(
        statuses = statuses,
        displayName = displayName,
        avatarUrl = avatarUrl,
        isOwnStatus = isOwnStatus,
        initialIndex = initialIndex,
        onReplySend = onReplySend,
        onDismiss = onDismiss
    )
}

@Composable
private fun ExpandableCaptionText(
    caption: String,
    isViewOnce: Boolean,
    modifier: Modifier = Modifier
) {
    var isExpanded by remember(caption) { mutableStateOf(false) }
    var canExpand by remember(caption) { mutableStateOf(false) }
    val scrollState = rememberScrollState()

    Text(
        text = caption,
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        color = Color.White.copy(alpha = 0.94f),
        maxLines = if (isViewOnce && isExpanded) Int.MAX_VALUE else 3,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { layoutResult ->
            if (!isExpanded && layoutResult.hasVisualOverflow) {
                canExpand = true
            }
        },
        style = TextStyle(
            platformStyle = PlatformTextStyle(includeFontPadding = false)
        ),
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isViewOnce && (canExpand || isExpanded)) {
                    Modifier
                        .then(
                            if (isExpanded) {
                                Modifier
                                    .heightIn(max = 220.dp)
                                    .verticalScroll(scrollState)
                            } else {
                                Modifier
                            }
                        )
                        .bounceClick(scaleDown = 0.98f) {
                            isExpanded = !isExpanded
                        }
                } else {
                    Modifier
                }
            )
    )
}

@Composable
private fun PhotoViewerContent(
    mediaTarget: Any?,
    isViewOnce: Boolean,
    onToggleControls: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val imageModel = remember(mediaTarget, isViewOnce) {
        if (isViewOnce && mediaTarget != null) {
            ImageRequest.Builder(context)
                .data(mediaTarget)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .diskCachePolicy(CachePolicy.DISABLED)
                .build()
        } else {
            mediaTarget
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.05f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                            offset = Offset.Zero
                        }
                    },
                    onTap = {
                        onToggleControls()
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = newScale
                    if (newScale > 1f) {
                        offset += pan
                    } else {
                        offset = Offset.Zero
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = imageModel,
            contentDescription = "Photo Preview",
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = offset.x
                    translationY = offset.y
                },
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun VideoPlayerContent(
    uri: Uri?,
    caption: String,
    isViewOnce: Boolean,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var progressFraction by remember { mutableFloatStateOf(0f) }
    var displayedSeconds by remember { mutableLongStateOf(0L) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    var pendingSeekTargetMs by remember { mutableStateOf<Long?>(null) }
    var pendingSeekDeadlineMs by remember { mutableLongStateOf(0L) }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    val readyDuration = exoPlayer.duration.coerceAtLeast(0L)
                    if (readyDuration > 0L) {
                        durationMs = readyDuration
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                    pendingSeekTargetMs = null
                    pendingSeekDeadlineMs = 0L
                    val endedDuration = exoPlayer.duration.coerceAtLeast(durationMs).coerceAtLeast(0L)
                    durationMs = endedDuration
                    progressFraction = 1f
                    displayedSeconds = endedDuration / 1000L
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.pause()
            exoPlayer.release()
        }
    }

    DisposableEffect(exoPlayer, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(uri) {
        if (uri != null) {
            pendingSeekTargetMs = null
            pendingSeekDeadlineMs = 0L
            progressFraction = 0f
            displayedSeconds = 0L
            durationMs = 0L
            exoPlayer.setMediaItem(MediaItem.fromUri(uri))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, isDraggingSlider) {
        if (!isPlaying || isDraggingSlider) return@LaunchedEffect
        while (isActive) {
            withFrameMillis { frameMs ->
                val total = durationMs.takeIf { it > 0L } ?: exoPlayer.duration.coerceAtLeast(0L)
                if (total > 0L && total != durationMs) {
                    durationMs = total
                }

                val rawPos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val pendingTarget = pendingSeekTargetMs
                val effectivePos = if (pendingTarget != null) {
                    if (pendingSeekDeadlineMs == 0L) {
                        pendingSeekDeadlineMs = frameMs + 350L
                    }
                    if (abs(rawPos - pendingTarget) <= 250L || frameMs >= pendingSeekDeadlineMs) {
                        pendingSeekTargetMs = null
                        pendingSeekDeadlineMs = 0L
                        rawPos
                    } else {
                        pendingTarget
                    }
                } else {
                    rawPos
                }

                if (total > 0L) {
                    val clampedPos = effectivePos.coerceIn(0L, total)
                    progressFraction = (clampedPos.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    val secs = clampedPos / 1000L
                    if (secs != displayedSeconds) {
                        displayedSeconds = secs
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onToggleControls() }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        if (uri != null) {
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
                update = { view ->
                    if (view.player != exoPlayer) {
                        view.player = exoPlayer
                    }
                }
            )
        }

        if (isBuffering) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.size(44.dp)
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && !isBuffering,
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
                        if (isPlaying) {
                            exoPlayer.pause()
                        } else {
                            if (exoPlayer.playbackState == Player.STATE_ENDED ||
                                (durationMs > 0L && progressFraction >= 0.995f)
                            ) {
                                pendingSeekTargetMs = null
                                pendingSeekDeadlineMs = 0L
                                exoPlayer.seekTo(0L)
                                progressFraction = 0f
                                displayedSeconds = 0L
                            }
                            exoPlayer.play()
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) PauseIcon else PlayIcon,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(32.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !isBuffering,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(BottomOverlayGradient)
                    .navigationBarsPadding()
                    .padding(
                        start = 18.dp,
                        end = 18.dp,
                        top = if (caption.isNotEmpty()) 26.dp else 22.dp,
                        bottom = 8.dp
                    )
            ) {
                if (caption.isNotEmpty()) {
                    ExpandableCaptionText(
                        caption = caption,
                        isViewOnce = isViewOnce
                    )

                    Spacer(modifier = Modifier.height(6.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatDuration(displayedSeconds * 1000L),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.92f),
                        style = TextStyle(
                            fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    WhatsAppSeekBar(
                        durationMs = durationMs,
                        isDragging = isDraggingSlider,
                        progressProvider = { progressFraction },
                        onDragStart = { fraction ->
                            isDraggingSlider = true
                            progressFraction = fraction
                            displayedSeconds = ((fraction * durationMs).roundToLong().coerceIn(0L, durationMs)) / 1000L
                        },
                        onDragChange = { fraction ->
                            progressFraction = fraction
                            displayedSeconds = ((fraction * durationMs).roundToLong().coerceIn(0L, durationMs)) / 1000L
                        },
                        onDragEnd = { fraction, shouldSeek ->
                            if (shouldSeek && durationMs > 0L) {
                                val targetMs = (fraction * durationMs).roundToLong().coerceIn(0L, durationMs)
                                pendingSeekTargetMs = targetMs
                                pendingSeekDeadlineMs = 0L
                                progressFraction = fraction
                                displayedSeconds = targetMs / 1000L
                                exoPlayer.seekTo(targetMs)
                            }
                            isDraggingSlider = false
                        },
                        modifier = Modifier.weight(1f)
                    )

                    Spacer(modifier = Modifier.width(8.dp))

                    Text(
                        text = formatDuration(durationMs),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White.copy(alpha = 0.92f),
                        style = TextStyle(
                            fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun WhatsAppSeekBar(
    durationMs: Long,
    isDragging: Boolean,
    progressProvider: () -> Float,
    onDragStart: (Float) -> Unit,
    onDragChange: (Float) -> Unit,
    onDragEnd: (Float, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val thumbPaddingPx = with(density) { 8.dp.toPx() }
    val trackHeightPx = with(density) { 3.dp.toPx() }
    val baseThumbRadiusPx = with(density) { 6.dp.toPx() }

    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.25f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "seekThumbScale"
    )

    val currentDurationMs by rememberUpdatedState(durationMs)
    val currentOnDragStart by rememberUpdatedState(onDragStart)
    val currentOnDragChange by rememberUpdatedState(onDragChange)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)

    val inactiveTrackColor = Color.White.copy(alpha = 0.75f)

    Canvas(
        modifier = modifier
            .height(32.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    if (currentDurationMs <= 0L || size.width <= 0) return@awaitEachGesture
                    down.consume()

                    var latestFraction = computeSeekFraction(
                        touchX = down.position.x,
                        totalWidth = size.width.toFloat(),
                        thumbPaddingPx = thumbPaddingPx
                    )
                    currentOnDragStart(latestFraction)

                    var completedNormally = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                completedNormally = true
                                break
                            }
                            change.consume()
                            latestFraction = computeSeekFraction(
                                touchX = change.position.x,
                                totalWidth = size.width.toFloat(),
                                thumbPaddingPx = thumbPaddingPx
                            )
                            currentOnDragChange(latestFraction)
                        }
                    } finally {
                        currentOnDragEnd(latestFraction, completedNormally)
                    }
                }
            }
    ) {
        val centerY = size.height / 2f
        val trackStartX = thumbPaddingPx
        val trackEndX = (size.width - thumbPaddingPx).coerceAtLeast(trackStartX)
        val trackWidth = trackEndX - trackStartX
        val activeFraction = progressProvider().coerceIn(0f, 1f)
        val thumbX = trackStartX + (trackWidth * activeFraction)

        drawLine(
            color = inactiveTrackColor,
            start = Offset(trackStartX, centerY),
            end = Offset(trackEndX, centerY),
            strokeWidth = trackHeightPx,
            cap = StrokeCap.Round
        )

        if (thumbX > trackStartX) {
            drawLine(
                color = PlayerAccentColor,
                start = Offset(trackStartX, centerY),
                end = Offset(thumbX, centerY),
                strokeWidth = trackHeightPx,
                cap = StrokeCap.Round
            )
        }

        drawCircle(
            color = PlayerAccentColor,
            radius = baseThumbRadiusPx * thumbScale,
            center = Offset(thumbX, centerY)
        )
    }
}

private fun computeSeekFraction(
    touchX: Float,
    totalWidth: Float,
    thumbPaddingPx: Float
): Float {
    val trackStart = thumbPaddingPx
    val trackEnd = (totalWidth - thumbPaddingPx).coerceAtLeast(trackStart)
    val trackWidth = trackEnd - trackStart
    return if (trackWidth <= 0f) 0f else ((touchX - trackStart) / trackWidth).coerceIn(0f, 1f)
}

private fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.ENGLISH, "%02d:%02d", minutes, seconds)
}
