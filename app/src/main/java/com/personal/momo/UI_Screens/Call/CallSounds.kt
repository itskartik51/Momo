package com.personal.momo.UI_Screens.Call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper

object CallSounds {
    private var toneGenerator: ToneGenerator? = null
    private var incomingRingtone: Ringtone? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var busyReleaseRunnable: Runnable? = null

    fun startDialTone() {
        try {
            stopDialTone()
            // Strictly uses STREAM_VOICE_CALL to obey AudioMan's hardware routing without speaker leakage
            toneGenerator = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70)
            toneGenerator?.startTone(ToneGenerator.TONE_SUP_RINGTONE)
        } catch (_: Exception) {}
    }

    /**
     * Plays a short native carrier-style busy/declined beep (tu-tu-tu) on the active call route.
     */
    fun playBusyTone(durationMs: Int = 1600) {
        try {
            stopDialTone()
            toneGenerator = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70)
            toneGenerator?.startTone(ToneGenerator.TONE_SUP_BUSY, durationMs)
            val releaseRunnable = Runnable {
                stopDialTone()
            }
            busyReleaseRunnable = releaseRunnable
            mainHandler.postDelayed(releaseRunnable, durationMs + 150L)
        } catch (_: Exception) {}
    }

    fun stopDialTone() {
        busyReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        busyReleaseRunnable = null
        try {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        } catch (_: Exception) {}
        toneGenerator = null
    }

    fun startIncomingRingtone(context: Context) {
        try {
            stopIncomingRingtone()
            val appCtx = context.applicationContext
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val ringtone = RingtoneManager.getRingtone(appCtx, uri)
            if (ringtone != null) {
                ringtone.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    ringtone.isLooping = true
                }
                ringtone.play()
                incomingRingtone = ringtone
            }
        } catch (_: Exception) {}
    }

    fun stopIncomingRingtone() {
        try {
            incomingRingtone?.stop()
        } catch (_: Exception) {}
        incomingRingtone = null
    }

    fun releaseAll() {
        stopDialTone()
        stopIncomingRingtone()
    }
}
