package com.personal.momo.UI_Screens.Call

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay

@Composable
fun ActiveCallScreen(
    onEndCall: () -> Unit,
    onMinimizeCall: () -> Unit = { CallManager.minimizeCall() },
    isSystemPipMode: Boolean = false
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
    var isHoldActive by remember { mutableStateOf(false) }

    // Confirmation Popups ("video" or "audio")
    var confirmSwitchTarget by remember { mutableStateOf<String?>(null) }

    // Auto-hide controls in Video Call mode
    var areVideoControlsVisible by remember { mutableStateOf(true) }
    var controlsTouchCounter by remember { mutableIntStateOf(0) }

    // Measured pixel heights of top bar and bottom control deck for accurate self-view positioning
    var topControlsHeightPx by remember { mutableFloatStateOf(0f) }
    var bottomControlsHeightPx by remember { mutableFloatStateOf(0f) }

    // Back press minimizes call into System PiP (Video) or floating pill (Voice)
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
    val isPartnerMuted = CallManager.isPartnerMuted
    val isPartnerCameraOn = CallManager.isPartnerCameraOn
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

    // System Picture-in-Picture (handled cleanly by CallScreenVC.kt)
    if (isSystemPipMode) {
        SystemPipVideoView(
            isVideoMode = isVideoMode,
            remoteVideoTrack = remoteVideoTrack,
            localVideoTrack = localVideoTrack,
            isFrontCamera = isFrontCamera,
            isCameraEnabled = isCameraEnabled,
            avatarUrl = avatarUrl,
            partnerDisplayName = partnerDisplayName
        )
        return
    }

    val callStatusText = when {
        !isVideoMode && isHoldActive -> "Call on Hold"
        CallManager.isConnecting -> CallManager.connectionStage.ifBlank { "Connecting..." }
        CallManager.isPeerConnected -> {
            if (isVideoMode && remoteVideoTrack == null) {
                "Connecting..."
            } else {
                formatCallDuration(secondsElapsed)
            }
        }
        else -> CallManager.connectionStage.ifBlank { "Calling..." }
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

    val outQualityP = if (isCameraEnabled) CallManager.outgoingQualityP else 0
    val inQualityP = if (isPartnerCameraOn) CallManager.incomingQualityP else 0
    val showQualityCapsule = isVideoMode && CallManager.isPeerConnected &&
        (outQualityP > 0 || inQualityP > 0 || remoteVideoTrack != null || localVideoTrack != null)
    val outQualityLabel = if (outQualityP > 0) "${outQualityP}p" else "--"
    val inQualityLabel = if (inQualityP > 0) "${inQualityP}p" else "--"
    val videoQualityCapsuleText = "↑ $outQualityLabel • ↓ $inQualityLabel"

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
    val topBarItemSize = 34.dp
    val topBarBgColor = Color(0xFF242529).copy(alpha = 0.88f)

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

        // 1. Primary Stage: Dedicated VC View (CallScreenVC.kt) OR Voice Call Avatar Stage
        if (isVideoMode) {
            VideoCallStage(
                remoteVideoTrack = remoteVideoTrack,
                localVideoTrack = localVideoTrack,
                isFrontCamera = isFrontCamera,
                isCameraEnabled = isCameraEnabled,
                isPartnerCameraOn = isPartnerCameraOn,
                areVideoControlsVisible = areVideoControlsVisible,
                avatarUrl = avatarUrl,
                partnerDisplayName = partnerDisplayName,
                callStatusText = callStatusText,
                screenWidthPx = screenWidthPx,
                screenHeightPx = screenHeightPx,
                topControlsHeightPx = topControlsHeightPx,
                bottomControlsHeightPx = bottomControlsHeightPx
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Top,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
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
                    text = callStatusText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (isHoldActive) Color(0xFFFF9800) else Color(0xFF9E9E9E)
                )
            }
        }

        // 2. Top Bar (Uniform 34.dp circles & capsules: v + Quality | Partner & Timer | Partner MicOff + Speaker + Latency)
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
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        if (coords.size.height > 0) {
                            val measured = coords.size.height.toFloat()
                            if (topControlsHeightPx != measured) {
                                topControlsHeightPx = measured
                            }
                        }
                    }
                    .statusBarsPadding()
                    .padding(top = 12.dp, start = 12.dp, end = 12.dp)
            ) {
                // Left Slot: Minimize Button (34.dp) + Quality Capsule (34.dp height) centered between v and Timer
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(topBarItemSize)
                            .clip(CircleShape)
                            .background(topBarBgColor)
                            .bounceClick(scaleDown = 0.90f) {
                                onMinimizeCall()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.KeyboardArrowDown,
                            contentDescription = "Minimize Call",
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    if (showQualityCapsule) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(topBarItemSize)
                                    .clip(RoundedCornerShape(50.dp))
                                    .background(topBarBgColor)
                                    .padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = videoQualityCapsuleText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                // True Screen-Center Partner Name + Timer once remote video is active
                if (isVideoMode && remoteVideoTrack != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .widthIn(max = 110.dp)
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = partnerDisplayName,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = callStatusText,
                            fontSize = 12.sp,
                            color = Color(0xFFD0D3D8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right Slot: Partner Mic-Off (34.dp, only when muted) + Speaker (34.dp, video mode) + Latency Pill (34.dp height)
                Box(
                    contentAlignment = Alignment.CenterEnd,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isPartnerMuted) {
                            Box(
                                modifier = Modifier
                                    .size(topBarItemSize)
                                    .clip(CircleShape)
                                    .background(topBarBgColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MicOff,
                                    contentDescription = "Partner Muted",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        if (isVideoMode) {
                            val audioIcon = when (AudioMan.currentDevice) {
                                CallAudioDevice.WIRED -> Icons.Default.Headset
                                CallAudioDevice.BLUETOOTH -> Icons.Default.Bluetooth
                                else -> Icons.Default.VolumeUp
                            }
                            val isAudioHighlighted = AudioMan.isSpeakerOn
                            Box(
                                modifier = Modifier
                                    .size(topBarItemSize)
                                    .clip(CircleShape)
                                    .background(
                                        if (isAudioHighlighted) Color.White else topBarBgColor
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
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .height(topBarItemSize)
                                .clip(RoundedCornerShape(50.dp))
                                .background(topBarBgColor)
                                .padding(horizontal = 7.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Text(
                                text = "${if (latency > 0) latency else 120} ms",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFFB0B3B8),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // 3. Status Banner (Waiting for partner approval or Declined notice)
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

        // 4. Bottom Control Deck (4-Button Symmetric Row + Red End Call Pill)
        AnimatedVisibility(
            visible = !isVideoMode || areVideoControlsVisible,
            enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        if (coords.size.height > 0) {
                            val measured = coords.size.height.toFloat()
                            if (bottomControlsHeightPx != measured) {
                                bottomControlsHeightPx = measured
                            }
                        }
                    }
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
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
                                // VOICE CALL: 4 Buttons -> Mute | Hold | Speaker/Audio | Video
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

                                val audioBtnIcon = when (AudioMan.currentDevice) {
                                    CallAudioDevice.WIRED -> Icons.Default.Headset
                                    CallAudioDevice.BLUETOOTH -> Icons.Default.Bluetooth
                                    else -> Icons.Default.VolumeUp
                                }
                                val audioBtnLabel = when (AudioMan.currentDevice) {
                                    CallAudioDevice.WIRED -> "Headset"
                                    CallAudioDevice.BLUETOOTH -> "Bluetooth"
                                    else -> "Speaker"
                                }
                                CallDeckActionButton(
                                    icon = audioBtnIcon,
                                    label = audioBtnLabel,
                                    isActive = AudioMan.isSpeakerOn,
                                    activeBg = activeCircleBg,
                                    activeTint = activeCircleTint,
                                    inactiveBg = inactiveCircleBg,
                                    inactiveTint = inactiveCircleTint,
                                    onClick = { AudioMan.toggleSpeaker(context) }
                                )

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
                                        CallManager.toggleCamera(context)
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
        }

        // 5. Local Confirmation Popup ("Switch to video call?" / "Switch to voice call?")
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
                positiveBrush = if (isSwitchingToVideo) MomoPrimaryGradient else SolidColor(Color.White),
                positiveTextColor = if (isSwitchingToVideo) Color.White else Color(0xFF121214),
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

        // 6. Incoming Partner Video Switch Request Popup
        if (incomingModeRequest == "video") {
            CallModeConfirmationOverlay(
                title = "$partnerDisplayName wants to switch to video call",
                subtitle = "Accept to turn on your camera and switch to video.",
                positiveLabel = "Accept",
                negativeLabel = "Decline",
                positiveBrush = MomoPrimaryGradient,
                positiveTextColor = Color.White,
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
    positiveBrush: Brush,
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
                            .background(positiveBrush)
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

internal fun formatCallDuration(totalSeconds: Int): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}
