package com.personal.momo.UI_Screens.Chat.Companion

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.personal.momo.Cache.CacheManager
import com.personal.momo.MainActivity

class CompanionHostService : Service() {

    companion object {
        private const val CHANNEL_ID = "momo_companion_host_service"
        private const val NOTIFICATION_ID = 47920

        fun startService(context: Context) {
            if (CompanionSessionStore.isGuestMode) return
            val appContext = context.applicationContext
            val intent = Intent(appContext, CompanionHostService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (_: Exception) {
                CompanionHostServer.start(appContext)
            }
        }

        fun stopService(context: Context) {
            val appContext = context.applicationContext
            CompanionHostServer.stop()
            runCatching {
                appContext.stopService(Intent(appContext, CompanionHostService::class.java))
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startAsForegroundCompat()
        CompanionHostServer.start(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForegroundCompat()
        CompanionHostServer.start(applicationContext)
        return START_STICKY
    }

    override fun onDestroy() {
        CompanionHostServer.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startAsForegroundCompat() {
        val notification = buildServiceNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            try {
                startForeground(NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }
    }

    private fun buildServiceNotification(): Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Companion Link",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Keeps local Hotspot companion link available in background"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            47923,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Momo")
            .setContentText("Local companion ready")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }
}

class CompanionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val appContext = context.applicationContext
            val isVerifiedHost = !CacheManager.getVerifiedDeviceHash(appContext).isNullOrBlank()
            if (isVerifiedHost && CompanionSessionStore.hasActiveHostSession(appContext)) {
                CompanionHostService.startService(appContext)
            }
        }
    }
}
