package com.personal.momo.UI_Screens.Chat

import android.app.Activity
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.personal.momo.UI_Screens.Chat.Preference.ChatNotificationManager
import com.personal.momo.UI_Screens.MomoPrimaryGradient
import com.personal.momo.UI_Screens.MomoRedLight
import com.personal.momo.UI_Screens.bounceClick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Calendar
import java.util.Locale

private val SchedulePopupSurfaceColor = Color(0xFF1E1F22)
private val ScheduleItemCardColor = Color(0xFF27292E)
private val DeleteConfirmSurfaceColor = Color(0xFF2B2D31)

private val ScheduleClockHeaderIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ScheduleClockHeaderIcon",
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

private val ScheduleClosePopupIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ScheduleClosePopupIcon",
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

private val ScheduleItemDeleteIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ScheduleItemDeleteIcon",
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

object ChatScheduleManager {
    private const val ALARM_REQUEST_CODE = 7412
    private val scheduleScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var activeRevealJob: Job? = null

    @Volatile
    private var scheduledTargetMillis: Long = Long.MAX_VALUE

    private tailrec fun Context.findActivity(): Activity? {
        return when (this) {
            is Activity -> this
            is ContextWrapper -> baseContext.findActivity()
            else -> null
        }
    }

    /**
     * Opens Android's native DatePickerDialog followed immediately by TimePickerDialog.
     * Invokes [onScheduled] with the selected future timestamp in milliseconds.
     */
    fun openDateTimePicker(
        context: Context,
        onScheduled: (Long) -> Unit
    ) {
        val activity = context.findActivity() ?: return
        val appContext = activity.applicationContext
        val nowCal = Calendar.getInstance()

        val datePickerDialog = DatePickerDialog(
            activity,
            { _, selectedYear, selectedMonth, selectedDayOfMonth ->
                val currentCal = Calendar.getInstance()
                val timePickerDialog = TimePickerDialog(
                    activity,
                    { _, selectedHourOfDay, selectedMinute ->
                        val targetCal = Calendar.getInstance().apply {
                            set(Calendar.YEAR, selectedYear)
                            set(Calendar.MONTH, selectedMonth)
                            set(Calendar.DAY_OF_MONTH, selectedDayOfMonth)
                            set(Calendar.HOUR_OF_DAY, selectedHourOfDay)
                            set(Calendar.MINUTE, selectedMinute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }

                        val targetMillis = targetCal.timeInMillis
                        if (targetMillis <= System.currentTimeMillis()) {
                            Toast.makeText(
                                appContext,
                                "Please select a future time",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            onScheduled(targetMillis)
                        }
                    },
                    currentCal.get(Calendar.HOUR_OF_DAY),
                    currentCal.get(Calendar.MINUTE),
                    DateFormat.is24HourFormat(activity)
                )
                if (!activity.isFinishing && !activity.isDestroyed) {
                    timePickerDialog.show()
                }
            },
            nowCal.get(Calendar.YEAR),
            nowCal.get(Calendar.MONTH),
            nowCal.get(Calendar.DAY_OF_MONTH)
        )

        datePickerDialog.datePicker.minDate = System.currentTimeMillis() - 1000L
        if (!activity.isFinishing && !activity.isDestroyed) {
            datePickerDialog.show()
        }
    }

    /**
     * Arms both an in-process timer (for instant millisecond reveal while foregrounded)
     * and a system AlarmManager exact alarm (for background/doze wake-up).
     */
    fun scheduleReveal(context: Context, triggerAtMillis: Long) {
        val appContext = context.applicationContext
        val now = System.currentTimeMillis()
        if (triggerAtMillis <= now) {
            scheduleScope.launch {
                revealDueMessages(appContext)
            }
            return
        }

        if (triggerAtMillis < scheduledTargetMillis || activeRevealJob?.isActive != true) {
            scheduledTargetMillis = triggerAtMillis
            activeRevealJob?.cancel()
            activeRevealJob = scheduleScope.launch {
                val waitMs = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
                delay(waitMs)
                scheduledTargetMillis = Long.MAX_VALUE
                revealDueMessages(appContext)
            }
        }

        armSystemAlarm(appContext, triggerAtMillis)
    }

    private fun armSystemAlarm(appContext: Context, triggerAtMillis: Long) {
        try {
            val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(appContext, ChatScheduleAlarmReceiver::class.java).apply {
                action = ChatScheduleAlarmReceiver.ACTION_REVEAL_SCHEDULED_MESSAGE
            }
            val pendingIntent = PendingIntent.getBroadcast(
                appContext,
                ALARM_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                alarmManager.canScheduleExactAlarms()
            } else {
                true
            }

            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            } else {
                alarmManager.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    triggerAtMillis,
                    pendingIntent
                )
            }
        } catch (_: Exception) {}
    }

    suspend fun revealDueMessages(context: Context) {
        val appContext = context.applicationContext
        ChatRepository.init(appContext)
        val newlyRevealed = ChatRepository.refreshVisibleMessages(appContext)

        if (newlyRevealed.isNotEmpty()) {
            val myCode = ChatEngine.getMySenderCode(appContext)
            val hasIncomingRevealed = newlyRevealed.any { it.senderId != myCode }

            if (hasIncomingRevealed) {
                val activeNow = ChatEngine.isChatScreenActive()
                if (activeNow) {
                    ChatEngine.markChatAsRead(appContext)
                } else {
                    ChatNotificationManager.onIncomingMessage(appContext, myCode)
                }
            }
        }

        val nextTimestamp = ChatRepository.getNextScheduledTimestamp(appContext)
        if (nextTimestamp != null) {
            scheduleReveal(appContext, nextTimestamp)
        }
    }
}

class ChatScheduleAlarmReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REVEAL_SCHEDULED_MESSAGE = "com.personal.momo.ACTION_REVEAL_SCHEDULED_MESSAGE"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val appContext = context.applicationContext
        val pendingResult = goAsync()

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                ChatScheduleManager.revealDueMessages(appContext)
            } finally {
                pendingResult.finish()
            }
        }
    }
}

@Composable
fun ScheduledMessagesDialog(
    myCode: Int,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val allScheduledOutgoing by ChatRepository.scheduledMessagesFlow.collectAsState()
    var currentTimeMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var messagePendingDelete by remember { mutableStateOf<ChatMessage?>(null) }
    var copiedNoticeTrigger by remember { mutableIntStateOf(0) }
    var showCopiedNotice by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(1000L)
            currentTimeMillis = System.currentTimeMillis()
        }
    }

    LaunchedEffect(copiedNoticeTrigger) {
        if (copiedNoticeTrigger > 0) {
            showCopiedNotice = true
            delay(1800L)
            showCopiedNotice = false
        }
    }

    val scheduledMessages = remember(allScheduledOutgoing, myCode, currentTimeMillis) {
        allScheduledOutgoing
            .filter { it.senderId == myCode && it.timestamp > currentTimeMillis }
            .sortedBy { it.timestamp }
    }

    if (messagePendingDelete != null) {
        val targetMsg = messagePendingDelete!!
        DeleteScheduledMessageDialog(
            onDismiss = { messagePendingDelete = null },
            onConfirmDelete = {
                messagePendingDelete = null
                ChatEngine.unsendMessages(context, setOf(targetMsg.id))
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = RoundedCornerShape(22.dp),
            color = SchedulePopupSurfaceColor,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
            shadowElevation = 14.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MomoPrimaryGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = ScheduleClockHeaderIcon,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        Text(
                            text = "Scheduled Messages",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.07f))
                            .bounceClick(scaleDown = 0.94f) {
                                onDismiss()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = ScheduleClosePopupIcon,
                            contentDescription = "Close",
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Fixed-height container showing 2 cards at once, scrollable for additional messages
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp)
                ) {
                    if (scheduledMessages.isEmpty()) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = ScheduleClockHeaderIcon,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.28f),
                                modifier = Modifier.size(34.dp)
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                text = "No scheduled messages",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.52f)
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(vertical = 2.dp)
                        ) {
                            items(
                                items = scheduledMessages,
                                key = { it.id }
                            ) { msg ->
                                ScheduledMessageCard(
                                    message = msg,
                                    onCopyMessage = {
                                        copiedNoticeTrigger++
                                    },
                                    onDeleteClick = {
                                        messagePendingDelete = msg
                                    }
                                )
                            }
                        }
                    }

                    androidx.compose.animation.AnimatedVisibility(
                        visible = showCopiedNotice,
                        enter = fadeIn(animationSpec = tween(160)),
                        exit = fadeOut(animationSpec = tween(180)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 6.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF141518).copy(alpha = 0.96f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                            shadowElevation = 8.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(MomoPrimaryGradient),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }

                                Spacer(modifier = Modifier.width(7.dp))

                                Text(
                                    text = "Scheduled message copied",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduledMessageCard(
    message: ChatMessage,
    onCopyMessage: () -> Unit,
    onDeleteClick: () -> Unit
) {
    val context = LocalContext.current
    val formattedDateTime = remember(message.timestamp) {
        formatScheduledDateTime(message.timestamp)
    }

    val previewContent = remember(message.text, message.mediaType) {
        when (message.mediaType) {
            1 -> if (message.text.isNotBlank()) "Photo: ${message.text}" else "Photo"
            2 -> if (message.text.isNotBlank()) "Video: ${message.text}" else "Video"
            3 -> "Sticker"
            else -> message.text
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = ScheduleItemCardColor,
        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.07f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = ScheduleClockHeaderIcon,
                        contentDescription = "Scheduled Time",
                        tint = MomoRedLight,
                        modifier = Modifier.size(15.dp)
                    )

                    Spacer(modifier = Modifier.width(6.dp))

                    Text(
                        text = formattedDateTime,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.78f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            platformStyle = PlatformTextStyle(includeFontPadding = false)
                        )
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.06f))
                        .bounceClick(scaleDown = 0.90f) {
                            onDeleteClick()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = ScheduleItemDeleteIcon,
                        contentDescription = "Delete Scheduled Message",
                        tint = Color.White.copy(alpha = 0.75f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        val fullTextToCopy = message.text.ifBlank { previewContent }
                        copyScheduledTextToClipboard(context, fullTextToCopy)
                        onCopyMessage()
                    }
                    .padding(vertical = 2.dp)
            ) {
                EmojiText(
                    text = previewContent,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    color = Color.White.copy(alpha = 0.94f),
                    style = TextStyle(
                        platformStyle = PlatformTextStyle(includeFontPadding = false)
                    )
                )
            }
        }
    }
}

private fun copyScheduledTextToClipboard(context: Context, text: String) {
    if (text.isBlank()) return
    try {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = ClipData.newPlainText("Scheduled Message", text)
        clipboard?.setPrimaryClip(clip)
    } catch (_: Exception) {}
}

@Composable
private fun DeleteScheduledMessageDialog(
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            shape = RoundedCornerShape(24.dp),
            color = DeleteConfirmSurfaceColor,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 22.dp)
            ) {
                Text(
                    text = "Delete Message?",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Are you sure you want to delete this message from your chat? This action cannot be undone.",
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    color = Color.White.copy(alpha = 0.68f)
                )

                Spacer(modifier = Modifier.height(22.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .bounceClick(scaleDown = 0.94f) {
                                onDismiss()
                            }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Cancel",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.82f)
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MomoPrimaryGradient)
                            .bounceClick(scaleDown = 0.94f) {
                                onConfirmDelete()
                            }
                            .padding(horizontal = 22.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Delete",
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}

private fun formatScheduledDateTime(timestamp: Long): String {
    if (timestamp <= 0L) return ""
    return try {
        val dt = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
        val formatter = DateTimeFormatter.ofPattern("d MMM yyyy, hh:mm a", Locale.ENGLISH)
        dt.format(formatter)
    } catch (_: Exception) {
        ""
    }
}
