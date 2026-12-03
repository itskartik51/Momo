package com.personal.momo.UI_Screens.Call

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import kotlin.math.roundToInt

@Composable
fun ActiveCallScreen(
    onEndCall: () -> Unit,
    onMinimizeCall: () -> Unit = { CallManager.minimizeCall() },
    isSystemPipMode: Boolean = false
) {
    val context = LocalContext.current
    val avatarUrl by CacheManager.avatarUrlFlow.collectAsState()
    val currentUserId by CacheManager.appUserIdFlow.collectAsState()
    val partnerDisplayName = if (currentUserId.equals("Momo", ignoreCase = true)) "Kanu" else "Momo"

    var secondsElapsed by remember { mutableIntStateOf(0) }
    var isHoldActive by remember { mutableStateOf(false) }

    // Confirmation Popups ("video" or "audio")
    var confirmSwitchTarget by remember { mutableStateOf<String?>(null) }

    // WhatsApp-style auto-hide controls in Video Call mode
    var areVideoControlsVisible by remember { mutableStateOf(true) }
    var controlsTouchCounter by remember { mutableIntStateOf(0) }

    // Back press minimizes call into floating mini-window instead of cutting the call
    BackHandler(enabled = !isSystemPipMode) {
        if (confirmSwitchTarget != null) {
            confirmSwitchTarget = null
        } else {
            onMinimizeCall()
        }
    }

    var pendingCameraAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingCameraAction?.invoke()
        }
        pendingCameraAction = null
    }

    fun executeWithCameraPermission(action: () -> Unit) {
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            action()
        } else {
            pendingCameraAction = action
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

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

    val isVideoMode = CallManager.isVideoMode
    val incomingModeRequest = CallManager.incomingModeSwitchRequest

    // Auto-hide controls after 3.5 seconds when in Video mode & no popup is open
    LaunchedEffect(
        isVideoMode,
        areVideoControlsVisible,
        controlsTouchCounter,
        confirmSwitchTarget,
        incomingModeRequest
    ) {
        if (isVideoMode && areVideoControlsVisible && confirmSwitchTarget == null && incomingModeRequest == null) {
            delay(3500L)
            areVideoControlsVisible = false
        } else if (!isVideoMode) {
            areVideoControlsVisible = true
        }
    }

    val remoteVideoTrack = WebRtcEngine.remoteVideoTrackState
    val localVideoTrack = WebRtcEngine.localVideoTrackState
    val isFrontCamera = WebRtcEngine.isFrontCameraState
    val isCameraEnabled = WebRtcEngine.isCameraEnabledState

    // System Picture-in-Picture (when user presses Home during active video call)
    if (isSystemPipMode) {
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
        return
    }

    val latency = CallManager.latencyMs
    val dotColor by animateColorAsState(
        targetValue = when {
            latency <= 180 -> Color(0xFF4CAF50)
            latency <= 350 -> Color(0xFFFFC107)
            else -> Color(0xFFF44336)
        },
        animationSpec = tween(300),
        label = "LatencyColor"
    )

    // Subtle ambient pulse for Voice Mode avatar
    val pulseTransition = rememberInfiniteTransition(label = "AvatarPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = if (CallManager.isPeerConnected) 1.05f else 1.14f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PulseScale"
    )
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.28f,
        targetValue = 0.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "PulseAlpha"
    )

    val activeCircleBg = Color.White
    val activeCircleTint = Color(0xFF1E1F22)
    val inactiveCircleBg = Color(0xFF2C2D32)
    val inactiveCircleTint = Color.White

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121214))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (isVideoMode) {
                    areVideoControlsVisible = !areVideoControlsVisible
                    controlsTouchCounter++
                }
            }
    ) {
        val density = LocalDensity.current
        val screenWidthPx = with(density) { maxWidth.toPx() }
        val screenHeightPx = with(density) { maxHeight.toPx() }

        // 1. Background Layer: Remote Video (in Video Mode) OR Ambient Avatar Profile
        if (isVideoMode && remoteVideoTrack != null) {
            WebRtcVideoRenderer(
                videoTrack = remoteVideoTrack,
                mirror = false,
                isOverlay = false,
                modifier = Modifier.fillMaxSize()
            )

            // Subtle top & bottom gradient scrims for crisp readability over live video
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
            // Voice Call (or waiting for remote video frame) Avatar Stage
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 104.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Box(
                        modifier = Modifier
                            .size(124.dp)
                            .graphicsLayer {
                                scaleX = pulseScale
                                scaleY = pulseScale
                                alpha = pulseAlpha
                            }
                            .clip(CircleShape)
                            .background(Color(0xFF50FF8A))
                    )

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
                    text = when {
                        isHoldActive -> "Call on Hold"
                        isVideoMode && remoteVideoTrack == null -> "Connecting video..."
                        CallManager.isPeerConnected -> formatCallDuration(secondsElapsed)
                        CallManager.isConnecting -> CallManager.connectionStage.ifBlank { "Connecting..." }
                        else -> "Ringing..."
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isHoldActive) Color(0xFFFF9800) else Color(0xFF9E9E9E)
                )
            }
        }

        // 2. Draggable Local Camera Preview Card (Video Mode)
        if (isVideoMode && localVideoTrack != null) {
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
                label = "LocalPipX"
            )
            val animatedY by animateFloatAsState(
                targetValue = clampedY,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "LocalPipY"
            )

            Box(
                modifier = Modifier
                    .offset { IntOffset(animatedX.roundToInt(), animatedY.roundToInt()) }
                    .size(width = pipWidthDp, height = pipHeightDp)
                    .shadow(10.dp, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF1E1F22))
                    .border(1.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(18.dp))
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
                        cornerRadiusDp = 18.dp,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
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

        // 3. Top Bar (Minimize Button + Caller Info in Video Mode + Latency & Audio Pill)
        AnimatedVisibility(
            visible = !isVideoMode || areVideoControlsVisible,
            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { -it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 42.dp, start = 16.dp, end = 16.dp)
            ) {
                // Minimize to Floating PiP Button
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF242529).copy(alpha = 0.88f))
                        .bounceClick(scaleDown = 0.90f) {
                            onMinimizeCall()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Minimize Call",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // In Video Mode, show Partner Name + Live Timer in Top Center
                if (isVideoMode) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = partnerDisplayName,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Text(
                            text = if (CallManager.isPeerConnected) {
                                formatCallDuration(secondsElapsed)
                            } else {
                                "Connecting..."
                            },
                            fontSize = 12.sp,
                            color = Color(0xFFD0D3D8)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.width(8.dp))
                }

                // Right Capsules: Audio Route Toggle (in Video Mode) + Latency Pill
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isVideoMode) {
                        val audioIcon = when {
                            AudioMan.isWiredConnected -> Icons.Default.Headset
                            AudioMan.isBluetoothConnected -> Icons.Default.Bluetooth
                            else -> Icons.Default.VolumeUp
                        }
                        val isAudioHighlighted = AudioMan.isSpeakerOn || AudioMan.isWiredConnected || AudioMan.isBluetoothConnected
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isAudioHighlighted) Color.White else Color(0xFF242529).copy(alpha = 0.88f)
                                )
                                .bounceClick(scaleDown = 0.90f) {
                                    controlsTouchCounter++
                                    AudioMan.toggleSpeaker(context)
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = audioIcon,
                                contentDescription = "Audio Output",
                                tint = if (isAudioHighlighted) Color(0xFF1E1F22) else Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(50.dp))
                            .background(Color(0xFF242529).copy(alpha = 0.88f))
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Text(
                            text = "${if (latency > 0) latency else 120} ms",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFB0B3B8)
                        )
                    }
                }
            }
        }

        // 4. Status Banner (Waiting for partner approval or Declined notice)
        val statusNotice = when {
            CallManager.isWaitingForModeSwitch -> "Requesting video call..."
            !CallManager.modeSwitchFeedbackMessage.isNullOrBlank() -> CallManager.modeSwitchFeedbackMessage
            else -> null
        }
        if (statusNotice != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(50.dp))
                    .background(Color(0xFF242529).copy(alpha = 0.94f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(50.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = statusNotice,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }
        }

        // 5. Bottom Control Deck (4-Button Symmetric Row + Red End Call Pill)
        AnimatedVisibility(
            visible = !isVideoMode || areVideoControlsVisible,
            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Surface(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 24.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(32.dp),
                color = Color(0xFF1E1F22).copy(alpha = if (isVideoMode) 0.92f else 1f),
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(animationSpec = tween(260))
                        .padding(horizontal = 12.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isVideoMode) {
                            // VOICE CALL: 4 Buttons -> Mute | Hold | Speaker | Video
                            val isMicActive = CallManager.isMuted
                            CallDeckActionButton(
                                icon = if (isMicActive) Icons.Default.MicOff else Icons.Default.Mic,
                                label = if (isMicActive) "Unmute" else "Mute",
                                isActive = isMicActive,
                                activeBg = activeCircleBg,
                                activeTint = activeCircleTint,
                                inactiveBg = inactiveCircleBg,
                                inactiveTint = inactiveCircleTint,
                                onClick = { CallManager.toggleMute(context) }
                            )

                            CallDeckActionButton(
                                icon = Icons.Default.Pause,
                                label = "Hold",
                                isActive = isHoldActive,
                                activeBg = activeCircleBg,
                                activeTint = activeCircleTint,
                                inactiveBg = inactiveCircleBg,
                                inactiveTint = inactiveCircleTint,
                                onClick = { isHoldActive = !isHoldActive }
                            )

                            when {
                                AudioMan.isWiredConnected -> {
                                    CallDeckActionButton(
                                        icon = Icons.Default.Headset,
                                        label = "Headset",
                                        isActive = false,
                                        activeBg = activeCircleBg,
                                        activeTint = activeCircleTint,
                                        inactiveBg = inactiveCircleBg,
                                        inactiveTint = inactiveCircleTint,
                                        onClick = {}
                                    )
                                }
                                AudioMan.isBluetoothConnected -> {
                                    CallDeckActionButton(
                                        icon = Icons.Default.Bluetooth,
                                        label = "Bluetooth",
                                        isActive = false,
                                        activeBg = activeCircleBg,
                                        activeTint = activeCircleTint,
                                        inactiveBg = inactiveCircleBg,
                                        inactiveTint = inactiveCircleTint,
                                        onClick = {}
                                    )
                                }
                                else -> {
                                    val isSpeakerActive = AudioMan.isSpeakerOn
                                    CallDeckActionButton(
                                        icon = Icons.Default.VolumeUp,
                                        label = "Speaker",
                                        isActive = isSpeakerActive,
                                        activeBg = activeCircleBg,
                                        activeTint = activeCircleTint,
                                        inactiveBg = inactiveCircleBg,
                                        inactiveTint = inactiveCircleTint,
                                        onClick = { AudioMan.toggleSpeaker(context) }
                                    )
                                }
                            }

                            // 4th Option: Switch to Video Call Popup Trigger
                            CallDeckActionButton(
                                icon = Icons.Default.Videocam,
                                label = "Video",
                                isActive = CallManager.isWaitingForModeSwitch,
                                activeBg = activeCircleBg,
                                activeTint = activeCircleTint,
                                inactiveBg = inactiveCircleBg,
                                inactiveTint = inactiveCircleTint,
                                onClick = {
                                    confirmSwitchTarget = "video"
                                }
                            )
                        } else {
                            // VIDEO CALL: 4 Buttons -> Flip | Cam Off | Mute | Voice
                            CallDeckActionButton(
                                icon = Icons.Default.FlipCameraAndroid,
                                label = "Flip",
                                isActive = false,
                                activeBg = activeCircleBg,
                                activeTint = activeCircleTint,
                                inactiveBg = inactiveCircleBg,
                                inactiveTint = inactiveCircleTint,
                                onClick = {
                                    controlsTouchCounter++
                                    WebRtcEngine.flipCamera()
                                }
                            )

                            CallDeckActionButton(
                                icon = if (isCameraEnabled) Icons.Default.Videocam else Icons.Default.VideocamOff,
                                label = if (isCameraEnabled) "Cam Off" else "Cam On",
                                isActive = !isCameraEnabled,
                                activeBg = activeCircleBg,
                                activeTint = activeCircleTint,
                                inactiveBg = inactiveCircleBg,
                                inactiveTint = inactiveCircleTint,
                                onClick = {
                                    controlsTouchCounter++
                                    WebRtcEngine.setCameraEnabled(!isCameraEnabled)
                                }
                            )

                            val isMicActive = CallManager.isMuted
                            CallDeckActionButton(
                                icon = if (isMicActive) Icons.Default.MicOff else Icons.Default.Mic,
                                label = if (isMicActive) "Unmute" else "Mute",
                                isActive = isMicActive,
                                activeBg = activeCircleBg,
                                activeTint = activeCircleTint,
                                inactiveBg = inactiveCircleBg,
                                inactiveTint = inactiveCircleTint,
                                onClick = {
                                    controlsTouchCounter++
                                    CallManager.toggleMute(context)
                                }
                            )

                            // 4th Option: Switch Back to Audio Call Popup Trigger
                            CallDeckActionButton(
                                icon = Icons.Default.Call,
                                label = "Voice",
                                isActive = false,
                                activeBg = activeCircleBg,
                                activeTint = activeCircleTint,
                                inactiveBg = inactiveCircleBg,
                                inactiveTint = inactiveCircleTint,
                                onClick = {
                                    controlsTouchCounter++
                                    confirmSwitchTarget = "audio"
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))

                    // Centered Red Pill End Call Button
                    Box(
                        modifier = Modifier
                            .width(148.dp)
                            .height(52.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(Color(0xFFE53935))
                            .bounceClick(scaleDown = 0.92f) {
                                onEndCall()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CallEnd,
                            contentDescription = "End Call",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }
        }

        // 6. Local Confirmation Popup ("Switch to video call?" / "Switch to voice call?")
        if (confirmSwitchTarget != null) {
            val target = confirmSwitchTarget!!
            val isSwitchingToVideo = target == "video"
            CallModeConfirmationOverlay(
                title = if (isSwitchingToVideo) "Switch to video call?" else "Switch to voice call?",
                subtitle = if (isSwitchingToVideo) {
                    "$partnerDisplayName will receive a request to turn on video."
                } else {
                    "Your camera will turn off and call will continue in audio mode."
                },
                positiveLabel = "Switch",
                positiveColor = if (isSwitchingToVideo) Color(0xFF50FF8A) else Color.White,
                positiveTextColor = Color(0xFF121214),
                onDismiss = { confirmSwitchTarget = null },
                onConfirm = {
                    confirmSwitchTarget = null
                    if (isSwitchingToVideo) {
                        executeWithCameraPermission {
                            CallManager.requestSwitchToVideo(context)
                        }
                    } else {
                        CallManager.switchToVoiceCall(context)
                    }
                }
            )
        }

        // 7. Incoming Partner Video Switch Request Popup
        if (incomingModeRequest == "video") {
            CallModeConfirmationOverlay(
                title = "$partnerDisplayName wants to switch to video call",
                subtitle = "Accept to turn on your camera and switch to video.",
                positiveLabel = "Accept",
                negativeLabel = "Decline",
                positiveColor = Color(0xFF50FF8A),
                positiveTextColor = Color(0xFF121214),
                onDismiss = {
                    CallManager.declineIncomingVideoSwitch()
                },
                onConfirm = {
                    executeWithCameraPermission {
                        CallManager.acceptIncomingVideoSwitch(context)
                    }
                }
            )
        }
    }
}

/**
 * Draggable Floating Mini-Window (In-App Picture-in-Picture) shown when user presses Back
 * during an active Voice or Video call so they can browse chats while the call stays live.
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
                .shadow(14.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF1E1F22))
                .border(1.5.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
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
                        cornerRadiusDp = 20.dp,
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
private fun CallDeckActionButton(
    icon: ImageVector,
    label: String,
    isActive: Boolean,
    activeBg: Color,
    activeTint: Color,
    inactiveBg: Color,
    inactiveTint: Color,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(if (isActive) activeBg else inactiveBg)
                .bounceClick(scaleDown = 0.88f) {
                    onClick()
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (isActive) activeTint else inactiveTint,
                modifier = Modifier.size(25.dp)
            )
        }
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = Color(0xFFB0B3B8),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CallModeConfirmationOverlay(
    title: String,
    subtitle: String,
    positiveLabel: String,
    negativeLabel: String = "Cancel",
    positiveColor: Color,
    positiveTextColor: Color,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onDismiss() },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {},
            shape = RoundedCornerShape(26.dp),
            color = Color(0xFF1E1F22),
            tonalElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF2C2D32)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Videocam,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    color = Color(0xFFB0B3B8),
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(Color(0xFF2C2D32))
                            .bounceClick(scaleDown = 0.93f) {
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = negativeLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(50.dp))
                            .background(positiveColor)
                            .bounceClick(scaleDown = 0.93f) {
                                onConfirm()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = positiveLabel,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = positiveTextColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WebRtcVideoRenderer(
    videoTrack: VideoTrack,
    mirror: Boolean,
    isOverlay: Boolean,
    cornerRadiusDp: Dp = 0.dp,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val cornerRadiusPx = with(density) { cornerRadiusDp.toPx() }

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
                if (cornerRadiusPx > 0f) {
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(view: View, outline: Outline) {
                            outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                        }
                    }
                    clipToOutline = true
                }
                videoTrack.addSink(this)
                tag = videoTrack
            }
        },
        update = { renderer ->
            renderer.setMirror(mirror)
            if (cornerRadiusPx > 0f) {
                renderer.outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, cornerRadiusPx)
                    }
                }
                renderer.clipToOutline = true
            } else {
                renderer.clipToOutline = false
            }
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

private fun formatCallDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
