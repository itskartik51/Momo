package com.personal.momo.UI_Screens.Call

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.personal.momo.MainActivity

class CallService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var callerDisplayName: String = "Momo"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isServiceRunning = true
        acquireCpuWakeLock()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                isServiceRunning = true
                callerDisplayName = intent.getStringExtra(EXTRA_CALLER_NAME) ?: "Momo"
                promoteForegroundWithCurrentCapabilities()
            }
            ACTION_TOGGLE_MUTE -> {
                CallManager.toggleMute(this)
                updateNotification()
            }
            ACTION_TOGGLE_SPEAKER -> {
                AudioMan.toggleSpeaker(this)
                updateNotification()
            }
            ACTION_END_CALL -> {
                CallManager.endCall(this)
                stopForegroundAndSelf()
            }
            ACTION_UPDATE -> {
                if (isServiceRunning) {
                    promoteForegroundWithCurrentCapabilities()
                }
            }
            ACTION_STOP -> {
                stopForegroundAndSelf()
            }
        }
        return START_STICKY
    }

    private fun promoteForegroundWithCurrentCapabilities() {
        createNotificationChannel()
        val notification = buildCallNotification()

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val hasCameraPerm = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED

            if (CallManager.isVideoMode && hasCameraPerm) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
        } else {
            0
        }

        try {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                serviceType
            )
        } catch (_: Throwable) {
            try {
                val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                notificationManager?.notify(NOTIFICATION_ID, notification)
            } catch (_: Throwable) {}
        }
    }

    private fun updateNotification() {
        try {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val notification = buildCallNotification()
            notificationManager.notify(NOTIFICATION_ID, notification)
        } catch (_: Throwable) {}
    }

    private fun buildCallNotification(): Notification {
        val safeCallerName = callerDisplayName.ifBlank { "Momo" }
        val callerPerson = Person.Builder()
            .setName(safeCallerName)
            .setImportant(true)
            .build()

        val endCallPendingIntent = createServicePendingIntent(ACTION_END_CALL, 403)
        val mutePendingIntent = createServicePendingIntent(ACTION_TOGGLE_MUTE, 401)
        val speakerPendingIntent = createServicePendingIntent(ACTION_TOGGLE_SPEAKER, 402)

        val contentIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            400,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val isConnected = CallManager.isPeerConnected && CallManager.connectedAtTimestamp > 0L
        val statusText = when {
            isConnected && CallManager.isVideoMode -> "Ongoing video call"
            isConnected -> "Ongoing voice call"
            CallManager.connectionStage.isNotBlank() -> CallManager.connectionStage
            CallManager.isConnecting -> "Connecting..."
            else -> "Calling..."
        }

        val muteLabel = if (CallManager.isMuted) "Unmute" else "Mute"
        val audioRouteLabel = when (AudioMan.currentDevice) {
            CallAudioDevice.WIRED -> "Headphones"
            CallAudioDevice.BLUETOOTH -> "Bluetooth"
            CallAudioDevice.SPEAKER -> "Speaker On"
            CallAudioDevice.EARPIECE -> "Speaker"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(safeCallerName)
            .setContentText(statusText)
            .setContentIntent(contentPendingIntent)
            .setStyle(
                NotificationCompat.CallStyle.forOngoingCall(
                    callerPerson,
                    endCallPendingIntent
                )
            )
            .addAction(0, muteLabel, mutePendingIntent)
            .addAction(0, audioRouteLabel, speakerPendingIntent)
            .setColor(Color.parseColor("#1B8A5A"))
            .setOngoing(true)
            .setAutoCancel(false)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (isConnected) {
            builder
                .setUsesChronometer(true)
                .setWhen(CallManager.connectedAtTimestamp)
                .setShowWhen(true)
        } else {
            builder
                .setUsesChronometer(false)
                .setShowWhen(false)
        }

        return builder.build()
    }

    private fun createServicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, CallService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Active Voice & Video Call Controls",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Ongoing call bar with live controls"
                setShowBadge(true)
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireCpuWakeLock() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "momo:call_service_wakelock"
            )
            wakeLock?.acquire()
        } catch (_: Exception) {}
    }

    private fun releaseCpuWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {}
        wakeLock = null
    }

    private fun stopForegroundAndSelf() {
        isServiceRunning = false
        releaseCpuWakeLock()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {}
        stopSelf()
    }

    override fun onDestroy() {
        isServiceRunning = false
        releaseCpuWakeLock()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "momo_ongoing_call_v4"
        const val NOTIFICATION_ID = 9119

        const val ACTION_START = "com.personal.momo.action.START_CALL_SERVICE"
        const val ACTION_STOP = "com.personal.momo.action.STOP_CALL_SERVICE"
        const val ACTION_UPDATE = "com.personal.momo.action.UPDATE_CALL_SERVICE"
        const val ACTION_TOGGLE_MUTE = "com.personal.momo.action.TOGGLE_MUTE"
        const val ACTION_TOGGLE_SPEAKER = "com.personal.momo.action.TOGGLE_SPEAKER"
        const val ACTION_END_CALL = "com.personal.momo.action.END_CALL"

        const val EXTRA_CALLER_NAME = "extra_caller_name"

        @Volatile
        private var isServiceRunning = false

        fun start(context: Context, callerName: String) {
            val intent = Intent(context.applicationContext, CallService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_CALLER_NAME, callerName)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.applicationContext.startForegroundService(intent)
                } else {
                    context.applicationContext.startService(intent)
                }
            } catch (_: Exception) {}
        }

        fun update(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context.applicationContext, CallService::class.java).apply {
                action = ACTION_UPDATE
            }
            try {
                context.applicationContext.startService(intent)
            } catch (_: Exception) {}
        }

        fun stop(context: Context) {
            if (!isServiceRunning) return
            val intent = Intent(context.applicationContext, CallService::class.java).apply {
                action = ACTION_STOP
            }
            try {
                context.applicationContext.startService(intent)
            } catch (_: Exception) {
                try {
                    context.applicationContext.stopService(Intent(context.applicationContext, CallService::class.java))
                } catch (_: Exception) {}
            }
        }
    }
}
