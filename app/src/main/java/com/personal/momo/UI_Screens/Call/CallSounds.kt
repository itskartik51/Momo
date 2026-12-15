package com.personal.momo.UI_Screens.Call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

object CallSounds {
    private var toneGenerator: ToneGenerator? = null
    private var incomingRingtone: Ringtone? = null
    private var heartbeatTrack: AudioTrack? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var busyReleaseRunnable: Runnable? = null
    private var heartbeatReleaseRunnable: Runnable? = null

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

    /**
     * Synthesizes and plays a warm 1.16s heartbeat ("lub-dub ... lub-dub") in exact sync
     * with the motor vibration pattern (110ms -> 90ms -> 150ms -> 450ms -> 110ms -> 90ms -> 160ms).
     * Uses Call Ringtone volume in Normal mode, and automatically falls back to Media volume
     * when the phone is on Silent/Vibrate mode.
     */
    fun playHeartbeatCue(context: Context) {
        val appCtx = context.applicationContext
        val audioManager = appCtx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        val ringVolume = audioManager?.getStreamVolume(AudioManager.STREAM_RING) ?: 1
        val useMediaFallback = (ringerMode != AudioManager.RINGER_MODE_NORMAL) || (ringVolume <= 0)

        if (useMediaFallback) {
            val mediaVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
            if (mediaVolume <= 0) return
        }

        val gain = if (useMediaFallback) 0.58f else 0.82f

        Thread {
            try {
                val sampleRate = 22050
                val pcmData = generateHeartbeatPcm(sampleRate = sampleRate, gain = gain)
                startHeartbeatTrack(
                    pcmData = pcmData,
                    sampleRate = sampleRate,
                    useMediaFallback = useMediaFallback
                )
            } catch (_: Throwable) {}
        }.start()
    }

    @Synchronized
    private fun startHeartbeatTrack(
        pcmData: ShortArray,
        sampleRate: Int,
        useMediaFallback: Boolean
    ) {
        stopHeartbeatCue()

        val audioAttributes = if (useMediaFallback) {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        } else {
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        }

        val audioFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(audioAttributes)
            .setAudioFormat(audioFormat)
            .setBufferSizeInBytes(pcmData.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(pcmData, 0, pcmData.size)
        track.play()
        heartbeatTrack = track

        val releaseRunnable = Runnable {
            stopHeartbeatCue()
        }
        heartbeatReleaseRunnable = releaseRunnable
        mainHandler.postDelayed(releaseRunnable, 1350L)
    }

    @Synchronized
    fun stopHeartbeatCue() {
        heartbeatReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        heartbeatReleaseRunnable = null
        try {
            heartbeatTrack?.stop()
        } catch (_: Throwable) {}
        try {
            heartbeatTrack?.release()
        } catch (_: Throwable) {}
        heartbeatTrack = null
    }

    private fun generateHeartbeatPcm(sampleRate: Int, gain: Float): ShortArray {
        val totalDurationMs = 1200
        val totalSamples = (sampleRate * totalDurationMs) / 1000
        val buffer = ShortArray(totalSamples)

        fun addPulse(
            startMs: Int,
            durationMs: Int,
            startFreq: Double,
            endFreq: Double,
            weight: Double
        ) {
            val startSample = (startMs * sampleRate) / 1000
            val lengthSamples = (durationMs * sampleRate) / 1000
            var phase1 = 0.0
            var phase2 = 0.0
            var phase3 = 0.0

            for (i in 0 until lengthSamples) {
                val idx = startSample + i
                if (idx >= totalSamples) break

                val t = i.toDouble() / lengthSamples.toDouble()
                val attack = if (t < 0.14) t / 0.14 else 1.0
                val decay = (1.0 - t) * exp(-1.5 * t)
                val envelope = attack * decay * 1.35

                val freq = startFreq + (endFreq - startFreq) * t
                phase1 += (2.0 * PI * freq) / sampleRate
                phase2 += (2.0 * PI * (freq * 2.0)) / sampleRate
                phase3 += (2.0 * PI * (freq * 3.1)) / sampleRate

                val fundamental = sin(phase1) * 0.62
                val warmHarmonic = sin(phase2) * 0.30
                val chestPunch = sin(phase3) * 0.14 * exp(-6.0 * t)

                val sampleVal = (fundamental + warmHarmonic + chestPunch) *
                    envelope * weight * gain * Short.MAX_VALUE

                val combined = buffer[idx].toInt() + sampleVal.toInt()
                buffer[idx] = combined.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }

        // Exact sync with motor timings: 110ms -> 90ms gap -> 150ms -> 450ms pause -> 110ms -> 90ms gap -> 160ms
        addPulse(startMs = 0, durationMs = 110, startFreq = 72.0, endFreq = 48.0, weight = 0.88)
        addPulse(startMs = 200, durationMs = 150, startFreq = 84.0, endFreq = 52.0, weight = 1.00)
        addPulse(startMs = 800, durationMs = 110, startFreq = 72.0, endFreq = 48.0, weight = 0.88)
        addPulse(startMs = 1000, durationMs = 160, startFreq = 84.0, endFreq = 52.0, weight = 1.00)

        return buffer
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
        stopHeartbeatCue()
    }
}
