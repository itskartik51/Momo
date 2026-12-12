package com.personal.momo.UI_Screens.Call

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

/**
 * Dedicated Video Call UI Stage:
 * - Full-screen remote video with clean gradient readability scrims
 * - Direct frameless rectangular self-view camera preview (no border/frame/rounded clipping)
 */
@Composable
internal fun VideoCallStage(
    remoteVideoTrack: VideoTrack?,
    localVideoTrack: VideoTrack?,
    isFrontCamera: Boolean,
    isCameraEnabled: Boolean,
    areVideoControlsVisible: Boolean,
    avatarUrl: String?,
    partnerDisplayName: String,
    screenWidthPx: Float,
    screenHeightPx: Float
) {
    val density = LocalDensity.current

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Full-Screen Remote Video (or Connecting Video Avatar Stage)
        if (remoteVideoTrack != null) {
            WebRtcVideoRenderer(
                videoTrack = remoteVideoTrack,
                mirror = false,
                isOverlay = false,
                modifier = Modifier.fillMaxSize()
            )

            if (areVideoControlsVisible) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                            )
                        )
                )
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 104.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(116.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF242529))
                        .border(2.dp, Color(0xFF383A40), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (!avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = "Avatar",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = partnerDisplayName,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "Connecting video...",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF9E9E9E)
                )
            }
        }

        // 2. Direct Frameless Rectangular Self-View Camera Video (No border, no frame, no rounded corners)
        if (localVideoTrack != null) {
            val pipWidthDp = 112.dp
            val pipHeightDp = 160.dp
            val pipWidthPx = with(density) { pipWidthDp.toPx() }
            val pipHeightPx = with(density) { pipHeightDp.toPx() }
            val marginPx = with(density) { 16.dp.toPx() }
            val topSafePx = with(density) { 96.dp.toPx() }
            val bottomSafePx = with(density) { if (areVideoControlsVisible) 210.dp.toPx() else 36.dp.toPx() }

            var offsetX by remember { mutableFloatStateOf(screenWidthPx - pipWidthPx - marginPx) }
            var offsetY by remember { mutableFloatStateOf(topSafePx) }

            val clampedX = offsetX.coerceIn(marginPx, (screenWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx))
            val clampedY = offsetY.coerceIn(topSafePx, (screenHeightPx - pipHeightPx - bottomSafePx).coerceAtLeast(topSafePx))

            val animatedX by animateFloatAsState(
                targetValue = clampedX,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "LocalSelfViewX"
            )
            val animatedY by animateFloatAsState(
                targetValue = clampedY,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "LocalSelfViewY"
            )

            Box(
                modifier = Modifier
                    .offset { IntOffset(animatedX.roundToInt(), animatedY.roundToInt()) }
                    .size(width = pipWidthDp, height = pipHeightDp)
                    .pointerInput(screenWidthPx, screenHeightPx) {
                        detectDragGestures(
                            onDragEnd = {
                                val midX = screenWidthPx / 2f
                                offsetX = if (offsetX + pipWidthPx / 2f < midX) {
                                    marginPx
                                } else {
                                    screenWidthPx - pipWidthPx - marginPx
                                }
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            offsetX += dragAmount.x
                            offsetY += dragAmount.y
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isCameraEnabled) {
                    WebRtcVideoRenderer(
                        videoTrack = localVideoTrack,
                        mirror = isFrontCamera,
                        isOverlay = true,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF1E1F22)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.VideocamOff,
                                contentDescription = "Camera Off",
                                tint = Color(0xFFB0B3B8),
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Camera Off",
                                fontSize = 11.sp,
                                color = Color(0xFFB0B3B8)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * System Picture-in-Picture view when pressing Home during an active Video Call.
 */
@Composable
internal fun SystemPipVideoView(
    isVideoMode: Boolean,
    remoteVideoTrack: VideoTrack?,
    avatarUrl: String?,
    partnerDisplayName: String
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121214)),
        contentAlignment = Alignment.Center
    ) {
        if (isVideoMode && remoteVideoTrack != null) {
            WebRtcVideoRenderer(
                videoTrack = remoteVideoTrack,
                mirror = false,
                isOverlay = false,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF242529)),
                    contentAlignment = Alignment.Center
                ) {
                    if (!avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = "Partner",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = partnerDisplayName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            }
        }
    }
}

/**
 * Draggable Floating Mini-Window (In-App Picture-in-Picture) shown when user minimizes
 * an active Voice or Video call so they can browse chats while the call stays live.
 */
@Composable
fun FloatingCallPipOverlay(
    onExpand: () -> Unit,
    onEndCall: () -> Unit
) {
    val avatarUrl by CacheManager.avatarUrlFlow.collectAsState()
    val currentUserId by CacheManager.appUserIdFlow.collectAsState()
    val partnerDisplayName = if (currentUserId.equals("Momo", ignoreCase = true)) "Kanu" else "Momo"
    val isVideoMode = CallManager.isVideoMode
    val remoteVideoTrack = WebRtcEngine.remoteVideoTrackState

    var secondsElapsed by remember { mutableIntStateOf(0) }
    LaunchedEffect(CallManager.isPeerConnected, CallManager.connectedAtTimestamp) {
        if (CallManager.isPeerConnected) {
            val baseElapsed = if (CallManager.connectedAtTimestamp > 0L) {
                ((System.currentTimeMillis() - CallManager.connectedAtTimestamp) / 1000L).toInt().coerceAtLeast(0)
            } else {
                0
            }
            secondsElapsed = baseElapsed
            while (true) {
                delay(1000L)
                secondsElapsed++
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }

        val cardWidthDp = if (isVideoMode) 124.dp else 168.dp
        val cardHeightDp = if (isVideoMode) 176.dp else 64.dp
        val cardWidthPx = with(density) { cardWidthDp.toPx() }
        val cardHeightPx = with(density) { cardHeightDp.toPx() }
        val marginPx = with(density) { 14.dp.toPx() }
        val topSafePx = with(density) { 52.dp.toPx() }
        val bottomSafePx = with(density) { 88.dp.toPx() }

        var offsetX by remember(isVideoMode) { mutableFloatStateOf(screenWidthPx - cardWidthPx - marginPx) }
        var offsetY by remember(isVideoMode) { mutableFloatStateOf(topSafePx) }

        val clampedX = offsetX.coerceIn(marginPx, (screenWidthPx - cardWidthPx - marginPx).coerceAtLeast(marginPx))
        val clampedY = offsetY.coerceIn(topSafePx, (screenHeightPx - cardHeightPx - bottomSafePx).coerceAtLeast(topSafePx))

        val animatedX by animateFloatAsState(
            targetValue = clampedX,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "FloatingPipX"
        )
        val animatedY by animateFloatAsState(
            targetValue = clampedY,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "FloatingPipY"
        )

        Box(
            modifier = Modifier
                .offset { IntOffset(animatedX.roundToInt(), animatedY.roundToInt()) }
                .size(width = cardWidthDp, height = cardHeightDp)
                .then(
                    if (isVideoMode) {
                        Modifier.background(Color(0xFF1E1F22))
                    } else {
                        Modifier
                            .shadow(14.dp, RoundedCornerShape(20.dp))
                            .clip(RoundedCornerShape(20.dp))
                            .background(Color(0xFF1E1F22))
                            .border(1.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
                    }
                )
                .pointerInput(screenWidthPx, screenHeightPx, isVideoMode) {
                    detectDragGestures(
                        onDragEnd = {
                            val midX = screenWidthPx / 2f
                            offsetX = if (offsetX + cardWidthPx / 2f < midX) {
                                marginPx
                            } else {
                                screenWidthPx - cardWidthPx - marginPx
                            }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        offsetX += dragAmount.x
                        offsetY += dragAmount.y
                    }
                }
                .clickable { onExpand() }
        ) {
            if (isVideoMode) {
                if (remoteVideoTrack != null) {
                    WebRtcVideoRenderer(
                        videoTrack = remoteVideoTrack,
                        mirror = false,
                        isOverlay = true,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!avatarUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = avatarUrl,
                                contentDescription = "Partner",
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                }

                // Bottom Overlay Strip on Video Mini-Card
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.65f))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = if (CallManager.isPeerConnected) formatCallDuration(secondsElapsed) else "Live",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Icon(
                        imageVector = Icons.Default.OpenInFull,
                        contentDescription = "Expand",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            } else {
                // Compact Floating Pill for Voice Call
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF2C2D32)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (!avatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = avatarUrl,
                                    contentDescription = "Partner",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                        }

                        Column {
                            Text(
                                text = partnerDisplayName,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (CallManager.isPeerConnected) {
                                    formatCallDuration(secondsElapsed)
                                } else {
                                    "Ringing..."
                                },
                                fontSize = 11.sp,
                                color = Color(0xFF50FF8A),
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFE53935))
                            .bounceClick(scaleDown = 0.90f) {
                                onEndCall()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "End Call",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun WebRtcVideoRenderer(
    videoTrack: VideoTrack,
    mirror: Boolean,
    isOverlay: Boolean,
    modifier: Modifier = Modifier
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                val eglContext = WebRtcEngine.getEglBaseContext()
                if (eglContext != null) {
                    init(eglContext, null)
                }
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setEnableHardwareScaler(true)
                setZOrderMediaOverlay(isOverlay)
                setMirror(mirror)
                videoTrack.addSink(this)
                tag = videoTrack
            }
        },
        update = { renderer ->
            renderer.setMirror(mirror)
            val previousTrack = renderer.tag as? VideoTrack
            if (previousTrack != videoTrack) {
                try {
                    previousTrack?.removeSink(renderer)
                } catch (_: Throwable) {}
                try {
                    videoTrack.addSink(renderer)
                } catch (_: Throwable) {}
                renderer.tag = videoTrack
            }
        },
        onRelease = { renderer ->
            val previousTrack = renderer.tag as? VideoTrack
            try {
                previousTrack?.removeSink(renderer)
            } catch (_: Throwable) {}
            renderer.tag = null
            try {
                renderer.release()
            } catch (_: Throwable) {}
        }
    )
}
