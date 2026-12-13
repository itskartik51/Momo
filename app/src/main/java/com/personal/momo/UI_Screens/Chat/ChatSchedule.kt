package com.personal.momo.UI_Screens.Chat

import android.app.Activity
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import android.widget.Toast
import com.personal.momo.UI_Screens.Chat.Preference.ChatNotificationManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar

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
            val activeNow = ChatEngine.isChatScreenActive()
            if (activeNow) {
                ChatEngine.markChatAsRead(appContext)
            } else {
                val myCode = ChatEngine.getMySenderCode(appContext)
                ChatNotificationManager.onIncomingMessage(appContext, myCode)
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
