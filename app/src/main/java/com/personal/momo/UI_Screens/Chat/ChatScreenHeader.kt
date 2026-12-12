package com.personal.momo.UI_Screens.Chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val ArrowBackIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ArrowBack",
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

internal val CopyIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ContentCopy",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

internal val EditMessageIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "EditMessage",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04c.39-.39.39-1.02 0-1.41l-2.34-2.34c-.39-.39-1.02-.39-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

internal val DeleteIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DeleteOutline",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val VideoCallHeaderIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "VideoCallHeader",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M17 10.5V7c0-.55-.45-1-1-1H4c-.55 0-1 .45-1 1v10c0 .55.45 1 1 1h12c.55 0 1-.45 1-1v-3.5l4 4v-11l-4 4zM15 16H5V8h10v8z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

private val VoiceCallHeaderIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "VoiceCallHeader",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).addPath(
        pathData = PathParser().parsePathString(
            "M6.54 5c.06.89.21 1.76.45 2.59l-1.2 1.2c-.41-1.2-.67-2.47-.76-3.79h1.51m9.86 12.02c.85.24 1.72.39 2.6.45v1.49c-1.32-.09-2.59-.35-3.8-.75l1.2-1.19M7.5 3H4c-.55 0-1 .45-1 1 0 9.39 7.61 17 17 17 .55 0 1-.45 1-1v-3.49c0-.55-.45-1-1-1-1.24 0-2.45-.2-3.57-.57-.1-.04-.21-.05-.31-.05-.26 0-.51.1-.71.29l-2.2 2.2c-2.83-1.45-5.15-3.76-6.59-6.59l2.2-2.2c.28-.28.36-.67.25-1.02C8.7 6.45 8.5 5.25 8.5 4c0-.55-.45-1-1-1z"
        ).toNodes(),
        fill = SolidColor(Color.White)
    ).build()
}

data class LastSeenDetails(
    val prefix: String,
    val time: String
)

@Composable
internal fun SelectionTopHeader(
    selectedCount: Int,
    canEdit: Boolean,
    onClearSelection: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.94f) {
                        onClearSelection()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = ArrowBackIcon,
                    contentDescription = "Cancel Selection",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Text(
                text = "$selectedCount",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.weight(1f))

            if (canEdit) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .bounceClick(scaleDown = 0.94f) {
                            onEdit()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = EditMessageIcon,
                        contentDescription = "Edit Message",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(21.dp)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))
            }

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.94f) {
                        onCopy()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = CopyIcon,
                    contentDescription = "Copy Messages",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(21.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.94f) {
                        onDelete()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = DeleteIcon,
                    contentDescription = "Delete Messages",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
internal fun ChatTopHeader(
    partnerName: String,
    avatarUrl: String?,
    inChat: Boolean,
    lastSeen: Long,
    isTyping: Boolean,
    onAvatarClick: () -> Unit,
    onBack: () -> Unit,
    onVideoCallClick: () -> Unit = {},
    onVoiceCallClick: () -> Unit = {}
) {
    val onlineSubtitleColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
    val offlineSubtitleColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.94f) {
                        onBack()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = ArrowBackIcon,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        shape = CircleShape
                    )
                    .bounceClick(scaleDown = 0.94f) {
                        onAvatarClick()
                    },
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
                } else {
                    Icon(
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.Center
            ) {
                EmojiText(
                    text = partnerName,
                    fontSize = 17.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeight = 21.sp
                    )
                )

                Spacer(modifier = Modifier.height(2.dp))

                if (inChat) {
                    Text(
                        text = "online",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Normal,
                        color = onlineSubtitleColor,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            lineHeight = 16.sp
                        )
                    )
                } else {
                    val lastSeenDetails = remember(lastSeen) { getLastSeenDetails(lastSeen) }

                    if (lastSeenDetails != null) {
                        var showPrefix by remember(lastSeen) { mutableStateOf(true) }

                        LaunchedEffect(lastSeen, inChat) {
                            if (!inChat) {
                                showPrefix = true
                                delay(2500L)
                                showPrefix = false
                            }
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AnimatedVisibility(
                                visible = showPrefix,
                                enter = fadeIn(tween(200)) + expandHorizontally(
                                    animationSpec = tween(300),
                                    expandFrom = Alignment.Start
                                ),
                                exit = fadeOut(tween(250)) +
                                    shrinkHorizontally(
                                        animationSpec = tween(400, easing = FastOutSlowInEasing),
                                        shrinkTowards = Alignment.Start
                                    ) +
                                    slideOutHorizontally(
                                        targetOffsetX = { -it },
                                        animationSpec = tween(400, easing = FastOutSlowInEasing)
                                    )
                            ) {
                                Text(
                                    text = lastSeenDetails.prefix,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Normal,
                                    color = offlineSubtitleColor,
                                    maxLines = 1,
                                    style = TextStyle(
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        lineHeight = 16.sp
                                    )
                                )
                            }

                            Text(
                                text = lastSeenDetails.time,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Normal,
                                color = offlineSubtitleColor,
                                maxLines = 1,
                                style = TextStyle(
                                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                                    lineHeight = 16.sp
                                )
                            )
                        }
                    } else {
                        Text(
                            text = "offline",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Normal,
                            color = offlineSubtitleColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                platformStyle = PlatformTextStyle(includeFontPadding = false),
                                lineHeight = 16.sp
                            )
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            // Video Call Icon (WhatsApp style)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.90f) {
                        onVideoCallClick()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = VideoCallHeaderIcon,
                    contentDescription = "Video Call",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp)
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            // Voice Call Icon (WhatsApp style)
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .bounceClick(scaleDown = 0.90f) {
                        onVoiceCallClick()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = VoiceCallHeaderIcon,
                    contentDescription = "Voice Call",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(24.5.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))
        }
    }
}

private fun getLastSeenDetails(timestamp: Long): LastSeenDetails? {
    if (timestamp <= 0L) return null
    return try {
        val dt = LocalDateTime.ofInstant(
            Instant.ofEpochMilli(timestamp),
            ZoneId.systemDefault()
        )
        val today = LocalDate.now()
        val targetDate = dt.toLocalDate()
        val timeStr = dt.format(DateTimeFormatter.ofPattern("hh:mm a", Locale.ENGLISH))

        val prefixStr = when (targetDate) {
            today -> "last seen today at "
            today.minusDays(1) -> "last seen yesterday at "
            else -> "last seen ${dt.format(DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH))} at "
        }
        LastSeenDetails(prefix = prefixStr, time = timeStr)
    } catch (_: Exception) {
        null
    }
}
