package com.personal.momo.UI_Screens.Call

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.personal.momo.UI_Screens.Chat.EmojiText
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DialerShoutIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DialerShoutIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M9 13c2.21 0 4-1.79 4-4s-1.79-4-4-4-4 1.79-4 4 1.79 4 4 4zm0 2c-2.67 0-8 1.34-8 4v2h16v-2c0-2.66-5.33-4-8-4zm7.76-9.64l-1.68 1.69c.84 1.18.84 2.71 0 3.89l1.68 1.69c2.02-2.02 2.02-5.07 0-7.27zM20.07 2l-1.63 1.63c2.77 3.02 2.77 7.56 0 10.74L20.07 16c3.9-3.89 3.91-9.95 0-14z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val DialerVideoIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DialerVideoIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M17 10.5V7c0-.55-.45-1-1-1H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.55 0 1-.45 1-1v-3.5l4 4v-11l-4 4z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val DialerVoiceIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DialerVoiceIcon",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M6.62 10.79c1.44 2.83 3.76 5.14 6.59 6.59l2.2-2.2c.27-.27.67-.36 1.02-.24 1.12.37 2.33.57 3.57.57.55 0 1 .45 1 1V20c0 .55-.45 1-1 1-9.39 0-17-7.61-17-17 0-.55.45-1 1-1h3.5c.55 0 1 .45 1 1 0 1.25.2 2.45.57 3.57.11.35.03.74-.25 1.02l-2.2 2.2z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

@Composable
fun DialerCard(
    avatarUrl: String?,
    partnerName: String,
    onSendVibrateNudge: () -> Boolean = { false },
    onStartVideoCall: () -> Unit,
    onStartVoiceCall: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    var isNudgeCoolingDown by remember { mutableStateOf(false) }
    var isShoutPressed by remember { mutableStateOf(false) }
    val pulseScale = remember { Animatable(1f) }

    val shoutButtonScale by animateFloatAsState(
        targetValue = if (isShoutPressed) 0.94f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "ShoutButtonScale"
    )

    suspend fun playHeartbeatPulse() {
        // First double-knock: lub (110ms) -> 90ms gap -> dub (150ms)
        pulseScale.animateTo(1.22f, tween(90, easing = FastOutSlowInEasing))
        pulseScale.animateTo(0.96f, tween(110, easing = FastOutSlowInEasing))
        pulseScale.animateTo(1.28f, tween(110, easing = FastOutSlowInEasing))
        pulseScale.animateTo(1.0f, tween(140, easing = FastOutSlowInEasing))
        delay(350L)
        // Second double-knock: lub (110ms) -> 90ms gap -> dub (160ms)
        pulseScale.animateTo(1.22f, tween(90, easing = FastOutSlowInEasing))
        pulseScale.animateTo(0.96f, tween(110, easing = FastOutSlowInEasing))
        pulseScale.animateTo(1.28f, tween(110, easing = FastOutSlowInEasing))
        pulseScale.animateTo(1.0f, tween(140, easing = FastOutSlowInEasing))
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        ),
        tonalElevation = 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left: Non-clickable Profile Avatar + Partner Name
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .border(
                            width = 1.2.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (!avatarUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = avatarUrl,
                            contentDescription = "$partnerName Avatar",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                EmojiText(
                    text = partnerName,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeight = 21.sp
                    )
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Right: (Shout Icon) | (VC Icon) | (Call Icon)
            // Single Tap = Send shout to partner; 500ms Hold = Local self-test on own device
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .graphicsLayer {
                            scaleX = shoutButtonScale
                            scaleY = shoutButtonScale
                        }
                        .clip(CircleShape)
                        .pointerInput(isNudgeCoolingDown) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                isShoutPressed = true
                                var holdTriggered = false

                                val holdJob = coroutineScope.launch {
                                    delay(500L)
                                    holdTriggered = true
                                    isShoutPressed = false
                                    ShoutManager.testLocalShout(context)
                                    playHeartbeatPulse()
                                }

                                val up = waitForUpOrCancellation()
                                holdJob.cancel()
                                isShoutPressed = false

                                if (up != null && !holdTriggered && !isNudgeCoolingDown) {
                                    val sent = onSendVibrateNudge()
                                    if (sent) {
                                        isNudgeCoolingDown = true
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        coroutineScope.launch {
                                            playHeartbeatPulse()
                                            delay(2750L)
                                            isNudgeCoolingDown = false
                                        }
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = DialerShoutIcon,
                        contentDescription = "Send Heartbeat Shout",
                        tint = if (isNudgeCoolingDown) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = pulseScale.value
                                scaleY = pulseScale.value
                            }
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f))
                )

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .bounceClick(scaleDown = 0.88f) {
                            onStartVideoCall()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = DialerVideoIcon,
                        contentDescription = "Start Video Call",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.50f))
                )

                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .bounceClick(scaleDown = 0.88f) {
                            onStartVoiceCall()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = DialerVoiceIcon,
                        contentDescription = "Start Voice Call",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }
    }
}
