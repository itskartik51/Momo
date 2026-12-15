package com.personal.momo.UI_Screens.Call

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.personal.momo.UI_Screens.Chat.ChatEngine
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Standalone Stealth Heartbeat Shout Manager:
 * - Backward-compatible with existing RTDB path ('calls/vibrate_nudge') and FCM type ('vibrate_nudge').
 * - Dual-path delivery: live RTDB listener (~0.2s when app is open) + High-Priority FCM (when app is killed/locked).
 * - Speaker-tuned 1.16s heartbeat waveform ("lub-dub ... lub-dub") for both vibrator motor and speaker audio
 *   with automatic Ringtone -> Media stream fallback in Silent/Vibrate mode.
 */
object ShoutManager {
    private val rtdb: FirebaseDatabase by lazy { FirebaseDatabase.getInstance() }
    private val shoutRef by lazy { rtdb.getReference("calls/vibrate_nudge") }
    private var shoutListener: ValueEventListener? = null

    private var heartbeatTrack: AudioTrack? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var heartbeatReleaseRunnable: Runnable? = null

    private var lastShoutSentMs: Long = 0L
    private var lastHandledShoutTimestamp: Long = 0L
    private var lastShoutExecutedMs: Long = 0L

    private const val SHOUT_COOLDOWN_MS = 4_000L
    private const val SHOUT_DEDUP_WINDOW_MS = 2_000L
    private const val STALE_SHOUT_EXPIRY_MS = 45_000L
    private const val CLOCK_SKEW_TOLERANCE_MS = 120_000L

    /**
     * Dispatches a heartbeat shout nudge to the partner device.
     */
    fun sendShout(context: Context): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastShoutSentMs < SHOUT_COOLDOWN_MS) return false
        lastShoutSentMs = now

        val ctx = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(ctx)
        val myId = if (myCode == 2) "momo" else "kanu"
        val targetId = if (myCode == 2) "kanu" else "momo"

        val payload = hashMapOf<String, Any>(
            "sender" to myId,
            "receiver" to targetId,
            "timestamp" to now
        )
        shoutRef.setValue(payload)
        return true
    }

    /**
     * Triggers the exact heartbeat audio + motor vibration locally on this device
     * without sending anything to Firebase (used by 500ms hold self-test).
     */
    fun testLocalShout(context: Context) {
        val ctx = context.applicationContext
        executeHeartbeatEffects(ctx)
    }

    /**
     * Starts the live RTDB observer for instant heartbeat shout delivery while the app is open.
     */
    fun startListener(context: Context) {
        stopListener()
        val ctx = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(ctx)
        val expectedMyId = if (myCode == 2) "momo" else "kanu"

        var isInitialSnapshot = true
        var lastObservedTimestamp = 0L

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val wasInitial = isInitialSnapshot
                isInitialSnapshot = false
                if (!snapshot.exists()) return

                val sender = snapshot.child("sender").getValue(String::class.java) ?: ""
                val receiver = snapshot.child("receiver").getValue(String::class.java) ?: ""
                val ts = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L

                if (ts <= 0L || ts <= lastObservedTimestamp) return
                if (sender.equals(expectedMyId, ignoreCase = true)) return
                if (receiver.isNotBlank() && !receiver.equals(expectedMyId, ignoreCase = true)) return

                // Ignore stale nudge already sitting in RTDB when the app first attaches
                if (wasInitial && (System.currentTimeMillis() - ts) > 5_000L) {
                    lastObservedTimestamp = ts
                    return
                }

                lastObservedTimestamp = ts
                onIncomingShout(
                    context = ctx,
                    receiver = receiver,
                    timestamp = ts
                )
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        shoutListener = listener
        shoutRef.addValueEventListener(listener)
    }

    fun stopListener() {
        shoutListener?.let { shoutRef.removeEventListener(it) }
        shoutListener = null
        stopHeartbeatAudio()
    }

    /**
     * Unified, deduplicated receiver invoked by both the live RTDB listener and
     * MomoFirebaseMessagingService ('vibrate_nudge' data push).
     */
    @Synchronized
    fun onIncomingShout(
        context: Context,
        receiver: String,
        timestamp: Long
    ) {
        if (CallManager.isCallActive || CallManager.isIncomingCall) return

        val ctx = context.applicationContext
        val myCode = ChatEngine.getMySenderCode(ctx)
        val expectedId = if (myCode == 2) "momo" else "kanu"
        if (receiver.isNotBlank() && !receiver.equals(expectedId, ignoreCase = true)) return

        val now = System.currentTimeMillis()
        if (timestamp > 0L) {
            val ageMs = now - timestamp
            if (ageMs !in -CLOCK_SKEW_TOLERANCE_MS..STALE_SHOUT_EXPIRY_MS) return
            if (timestamp <= lastHandledShoutTimestamp) return
        }
        if (now - lastShoutExecutedMs < SHOUT_DEDUP_WINDOW_MS) return

        if (timestamp > 0L) {
            lastHandledShoutTimestamp = timestamp
        }
        lastShoutExecutedMs = now

        executeHeartbeatEffects(ctx)
    }

    @SuppressLint("InvalidWakeLockTag")
    private fun executeHeartbeatEffects(ctx: Context) {
        // Brief CPU-only wake lock (never wakes screen) so full 1.16s vibration & sound finish while locked
        try {
            val powerManager = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "momo:stealth_shout_wake"
            )
            wakeLock?.acquire(2_200L)
        } catch (_: Throwable) {}

        // 1. Play synchronized 1.16s speaker-tuned heartbeat audio ("lub-dub ... lub-dub")
        playHeartbeatAudio(ctx)

        // 2. Trigger synchronized 1.16s motor vibration waveform
        triggerHeartbeatMotor(ctx)
    }

    private fun triggerHeartbeatMotor(context: Context) {
        val vibrator: Vibrator = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                manager?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
        } catch (_: Throwable) {
            return
        }

        if (!vibrator.hasVibrator()) return

        // Exact 1.16s double-knock timings: 110ms -> 90ms gap -> 150ms -> 450ms pause -> 110ms -> 90ms gap -> 160ms
        val timings = longArrayOf(0L, 110L, 90L, 150L, 450L, 110L, 90L, 160L)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = VibrationEffect.createWaveform(timings, -1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val vibrationAttributes = VibrationAttributes.Builder()
                        .setUsage(VibrationAttributes.USAGE_NOTIFICATION)
                        .build()
                    vibrator.vibrate(effect, vibrationAttributes)
                } else {
                    val audioAttributes = AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .build()
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(effect, audioAttributes)
                }
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(timings, -1)
            }
        } catch (_: Throwable) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(timings, -1))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(timings, -1)
                }
            } catch (_: Throwable) {}
        }
    }

    /**
     * Synthesizes and plays a loud, warm 1.16s heartbeat ("lub-dub ... lub-dub") tuned for small
     * mobile speakers (112–384 Hz warm harmonics + soft limiter). Uses Call Ringtone volume in
     * Normal mode and automatically falls back to Media volume when on Silent/Vibrate mode.
     */
    private fun playHeartbeatAudio(context: Context) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        val ringVolume = audioManager?.getStreamVolume(AudioManager.STREAM_RING) ?: 1
        val useMediaFallback = (ringerMode != AudioManager.RINGER_MODE_NORMAL) || (ringVolume <= 0)

        if (useMediaFallback) {
            val mediaVolume = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
            if (mediaVolume <= 0) return
        }

        val gain = if (useMediaFallback) 0.92f else 0.98f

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
        stopHeartbeatAudio()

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
            stopHeartbeatAudio()
        }
        heartbeatReleaseRunnable = releaseRunnable
        mainHandler.postDelayed(releaseRunnable, 1350L)
    }

    @Synchronized
    fun stopHeartbeatAudio() {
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

    private fun softLimit(x: Double): Double {
        return x / (1.0 + 0.30 * abs(x))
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
                val attack = if (t < 0.08) t / 0.08 else 1.0
                val sustainDecay = (1.0 - t * 0.72) * exp(-0.85 * t)
                val envelope = attack * sustainDecay

                val freq = startFreq + (endFreq - startFreq) * t
                phase1 += (2.0 * PI * freq) / sampleRate
                phase2 += (2.0 * PI * (freq * 2.0)) / sampleRate
                phase3 += (2.0 * PI * (freq * 3.0)) / sampleRate

                // Layered harmonics tuned for small mobile speakers (112-384 Hz)
                val fundamental = sin(phase1) * 0.52
                val warmBody = sin(phase2) * 0.68
                val chestPunch = sin(phase3) * 0.38 * exp(-3.6 * t)

                val shapedWave = softLimit((fundamental + warmBody + chestPunch) * envelope * weight * 1.45)
                val sampleVal = shapedWave * gain * Short.MAX_VALUE

                val combined = buffer[idx].toInt() + sampleVal.toInt()
                buffer[idx] = combined.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }

        // Exact sync with motor timings: 110ms -> 90ms gap -> 150ms -> 450ms pause -> 110ms -> 90ms gap -> 160ms
        addPulse(startMs = 0, durationMs = 110, startFreq = 112.0, endFreq = 68.0, weight = 0.92)
        addPulse(startMs = 200, durationMs = 150, startFreq = 128.0, endFreq = 74.0, weight = 1.00)
        addPulse(startMs = 800, durationMs = 110, startFreq = 112.0, endFreq = 68.0, weight = 0.92)
        addPulse(startMs = 1000, durationMs = 160, startFreq = 128.0, endFreq = 74.0, weight = 1.00)

        return buffer
    }
}
