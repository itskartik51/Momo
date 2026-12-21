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
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

/**
 * Dedicated Video Call UI Stage:
 * - Full-screen remote video with clean gradient readability scrims (or minimalist camera-off icon)
 * - Calling / Ringing / Connecting avatar stage until remote video frames arrive
 * - Direct frameless sharp rectangular self-view camera preview that smoothly shifts
 *   only when overlapping measured top/bottom controls and returns to the exact
 *   user-preferred spot when controls hide.
 */
@Composable
internal fun VideoCallStage(
    remoteVideoTrack: VideoTrack?,
    localVideoTrack: VideoTrack?,
    isFrontCamera: Boolean,
    isCameraEnabled: Boolean,
    isPartnerCameraOn: Boolean = true,
    areVideoControlsVisible: Boolean,
    avatarUrl: String?,
    partnerDisplayName: String,
    callStatusText: String,
    screenWidthPx: Float,
    screenHeightPx: Float,
    topControlsHeightPx: Float = 0f,
    bottomControlsHeightPx: Float = 0f
) {
    val density = LocalDensity.current

    Box(modifier = Modifier.fillMaxSize()) {
        // 1. Full-Screen Remote Video (or minimalist camera-off stage / Avatar stage)
        if (remoteVideoTrack != null) {
            if (isPartnerCameraOn) {
                WebRtcVideoRenderer(
                    videoTrack = remoteVideoTrack,
                    mirror = false,
                    isOverlay = false,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF1E1F22)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.VideocamOff,
                        contentDescription = "Partner Camera Off",
                        tint = Color(0xFFB0B3B8),
                        modifier = Modifier.size(40.dp)
                    )
                }
            }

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
                    text = callStatusText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFF9E9E9E)
                )
            }
        }

        // 2. Direct Frameless Sharp Rectangular Self-View Camera Video
        if (localVideoTrack != null) {
            val pipWidthDp = 112.dp
            val pipHeightDp = 160.dp
            val pipWidthPx = with(density) { pipWidthDp.toPx() }
            val pipHeightPx = with(density) { pipHeightDp.toPx() }
            val marginPx = with(density) { 16.dp.toPx() }
            val controlsGapPx = with(density) { 12.dp.toPx() }

            // Full-screen free bounds when controls are hidden
            val freeMinY = marginPx
            val freeMaxY = (screenHeightPx - pipHeightPx - marginPx).coerceAtLeast(freeMinY)

            // Safe bounds derived from actual measured top bar & bottom control deck heights (+12.dp gap)
            val controlsTopSafeY = if (topControlsHeightPx > 0f) {
                (topControlsHeightPx + controlsGapPx).coerceAtLeast(freeMinY)
            } else {
                with(density) { 96.dp.toPx() }.coerceAtLeast(freeMinY)
            }
            val controlsBottomSafeY = if (bottomControlsHeightPx > 0f) {
                (screenHeightPx - bottomControlsHeightPx - controlsGapPx - pipHeightPx)
                    .coerceAtLeast(controlsTopSafeY)
            } else {
                (screenHeightPx - pipHeightPx - with(density) { 248.dp.toPx() })
                    .coerceAtLeast(controlsTopSafeY)
            }

            // Default position: Bottom-Right corner
            var userPreferredX by remember {
                mutableFloatStateOf((screenWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx))
            }
            var userPreferredY by remember {
                mutableFloatStateOf(freeMaxY)
            }
            var isDragging by remember { mutableStateOf(false) }

            val targetX = userPreferredX.coerceIn(
                marginPx,
                (screenWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx)
            )
            val targetY = if (isDragging) {
                userPreferredY.coerceIn(freeMinY, freeMaxY)
            } else if (areVideoControlsVisible) {
                userPreferredY.coerceIn(controlsTopSafeY, controlsBottomSafeY)
            } else {
                userPreferredY.coerceIn(freeMinY, freeMaxY)
            }

            val animatedX by animateFloatAsState(
                targetValue = targetX,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = if (isDragging) Spring.StiffnessHigh else Spring.StiffnessMediumLow
                ),
                label = "LocalSelfViewX"
            )
            val animatedY by animateFloatAsState(
                targetValue = targetY,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = if (isDragging) Spring.StiffnessHigh else Spring.StiffnessMediumLow
                ),
                label = "LocalSelfViewY"
            )

            Box(
                modifier = Modifier
                    .offset { IntOffset(animatedX.roundToInt(), animatedY.roundToInt()) }
                    .size(width = pipWidthDp, height = pipHeightDp)
                    .pointerInput(screenWidthPx, screenHeightPx) {
                        detectDragGestures(
                            onDragStart = {
                                isDragging = true
                            },
                            onDragEnd = {
                                isDragging = false
                                val midX = screenWidthPx / 2f
                                userPreferredX = if (userPreferredX + pipWidthPx / 2f < midX) {
                                    marginPx
                                } else {
                                    (screenWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx)
                                }
                                userPreferredY = userPreferredY.coerceIn(freeMinY, freeMaxY)
                            },
                            onDragCancel = {
                                isDragging = false
                            }
                        ) { change, dragAmount ->
                            change.consume()
                            userPreferredX = (userPreferredX + dragAmount.x).coerceIn(
                                marginPx,
                                (screenWidthPx - pipWidthPx - marginPx).coerceAtLeast(marginPx)
                            )
                            userPreferredY = (userPreferredY + dragAmount.y).coerceIn(freeMinY, freeMaxY)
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
                        Icon(
                            imageVector = Icons.Default.VideocamOff,
                            contentDescription = "Camera Off",
                            tint = Color(0xFFB0B3B8),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Single Native Android System Picture-in-Picture View:
 * - Full-bleed partner video with no bottom black strip (or minimalist camera-off icon)
 * - Clean live call timer / stage pill at top-left
 * - Plain white quality label at top-right (540p • 180p, no capsule)
 * - Plain white partner mic-off icon at bottom-left when partner is muted (no capsule)
 * - Sharp rectangular self-view preview in bottom-right corner
 * - Tapping PiP window triggers Android's native center Expand control
 */
@Composable
internal fun SystemPipVideoView(
    isVideoMode: Boolean,
    remoteVideoTrack: VideoTrack?,
    localVideoTrack: VideoTrack?,
    isFrontCamera: Boolean,
    isCameraEnabled: Boolean,
    avatarUrl: String?,
    partnerDisplayName: String
) {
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

    val pipStatusBadgeText = when {
        CallManager.isConnecting -> CallManager.connectionStage.removeSuffix("...").ifBlank { "Connecting" }
        CallManager.isPeerConnected -> formatCallDuration(secondsElapsed)
        else -> CallManager.connectionStage.removeSuffix("...").ifBlank { "Calling" }
    }

    val isPartnerMuted = CallManager.isPartnerMuted
    val isPartnerCameraOn = CallManager.isPartnerCameraOn
    val outQualityP = if (isCameraEnabled) CallManager.outgoingQualityP else 0
    val inQualityP = if (isPartnerCameraOn) CallManager.incomingQualityP else 0
    val showPipQuality = isVideoMode && CallManager.isPeerConnected &&
        (outQualityP > 0 || inQualityP > 0 || remoteVideoTrack != null || localVideoTrack != null)
    val pipOutLabel = if (outQualityP > 0) "${outQualityP}p" else "--"
    val pipInLabel = if (inQualityP > 0) "${inQualityP}p" else "--"
    val pipQualityText = "$pipOutLabel • $pipInLabel"

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121214))
    ) {
        val selfPipWidth = (maxWidth * 0.29f).coerceIn(34.dp, 76.dp)
        val selfPipHeight = (maxHeight * 0.29f).coerceIn(48.dp, 108.dp)

        // 1. Partner Video, minimalist camera-off stage, or Avatar
        if (isVideoMode && remoteVideoTrack != null) {
            if (isPartnerCameraOn) {
                WebRtcVideoRenderer(
                    videoTrack = remoteVideoTrack,
                    mirror = false,
                    isOverlay = false,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xFF1E1F22)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.VideocamOff,
                        contentDescription = "Partner Camera Off",
                        tint = Color(0xFFB0B3B8),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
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

        // 2. Top Row: Live Call Timer / Stage Pill (Left) + Plain Quality Text (Right)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = pipStatusBadgeText,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (showPipQuality) {
                Text(
                    text = pipQualityText,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.85f),
                            offset = Offset(0f, 1f),
                            blurRadius = 4f
                        )
                    ),
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }

        // 3. Bottom-Left Partner Mic-Off Indicator (only when partner is muted, no capsule)
        if (isPartnerMuted) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.MicOff,
                    contentDescription = null,
                    tint = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier
                        .offset(y = 1.dp)
                        .size(17.dp)
                )
                Icon(
                    imageVector = Icons.Default.MicOff,
                    contentDescription = "Partner Muted",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        // 4. Bottom-Right Sharp Rectangular Self-View inside System PiP
        if (isVideoMode && localVideoTrack != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(width = selfPipWidth, height = selfPipHeight)
                    .background(Color(0xFF1E1F22)),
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
                    Icon(
                        imageVector = Icons.Default.VideocamOff,
                        contentDescription = "Camera Off",
                        tint = Color(0xFFB0B3B8),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Compact Floating Pill shown when user minimizes an active Voice Call
 * (Video Calls use the single native Android System PiP directly).
 */
@Composable
fun FloatingCallPipOverlay(
    onExpand: () -> Unit,
    onEndCall: () -> Unit
) {
    val context = LocalContext.current
    val fallbackAvatarUrl by CacheManager.avatarUrlFlow.collectAsState()
    val partnerChatAvatar by PrefProfileManager.partnerAvatarUrlFlow.collectAsState()
    val avatarUrl = partnerChatAvatar.ifBlank { fallbackAvatarUrl }

    val currentUserId by CacheManager.appUserIdFlow.collectAsState()
    val dynamicPartnerName by PrefNameManager.partnerDisplayNameFlow.collectAsState()
    val partnerDisplayName = dynamicPartnerName.ifBlank {
        if (currentUserId.equals("Momo", ignoreCase = true)) "Kanu" else "Momo"
    }

    LaunchedEffect(Unit) {
        PrefNameManager.init(context)
        PrefProfileManager.init(context)
    }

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

    val voicePillSubtitle = when {
        CallManager.isConnecting -> CallManager.connectionStage.ifBlank { "Connecting..." }
        CallManager.isPeerConnected -> formatCallDuration(secondsElapsed)
        else -> CallManager.connectionStage.ifBlank { "Calling..." }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }

        val cardWidthDp = 168.dp
        val cardHeightDp = 64.dp
        val cardWidthPx = with(density) { cardWidthDp.toPx() }
        val cardHeightPx = with(density) { cardHeightDp.toPx() }
        val marginPx = with(density) { 14.dp.toPx() }
        val topSafePx = with(density) { 16.dp.toPx() }
        val bottomSafePx = with(density) { 24.dp.toPx() }

        var offsetX by remember { mutableFloatStateOf(screenWidthPx - cardWidthPx - marginPx) }
        var offsetY by remember { mutableFloatStateOf(with(density) { 52.dp.toPx() }) }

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
                .shadow(14.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1E1F22))
                .border(1.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
                .pointerInput(screenWidthPx, screenHeightPx) {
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
                            text = voicePillSubtitle,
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
