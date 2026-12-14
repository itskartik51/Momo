package com.personal.momo.UI_Screens.Call

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class CallAudioDevice {
    EARPIECE,
    SPEAKER,
    WIRED,
    BLUETOOTH
}

/**
 * Dedicated Hardware Audio Controller for Momo VoIP (Native WebRTC).
 * - Manages Audio Focus (pauses background music/reels on call start, releases on stop)
 * - Clean Android 12+ setCommunicationDevice() routing (no deprecated speakerphone API clash)
 * - Route-drift guard via OnCommunicationDeviceChangedListener (blocks earpiece -> speaker jump)
 * - Real call-capable Bluetooth detection (SCO / BLE only; ignores media-only A2DP devices)
 * - Supports Speaker override even when Wired / Bluetooth headset is connected
 * - Proximity Screen-Off WakeLock during Voice Call Earpiece mode
 */
object AudioMan {
    var currentDevice by mutableStateOf(CallAudioDevice.EARPIECE)
    var isSpeakerOn by mutableStateOf(false)
    var isWiredConnected by mutableStateOf(false)
    var isBluetoothConnected by mutableStateOf(false)

    private var isActive = false
    private var isSpeakerRequested = false
    private var forceSpeakerOverExternal = false
    private var hadWiredConnected = false
    private var hadBluetoothConnected = false

    private var appContext: Context? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var communicationDeviceListener: Any? = null
    private var audioFocusRequest: Any? = null
    private var proximityWakeLock: PowerManager.WakeLock? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var debounceRunnable: Runnable? = null
    private var guardRunnable: Runnable? = null
    private val pendingRetryRunnables = mutableListOf<Runnable>()

    private var lastAutoCorrectTimestamp = 0L
    private var consecutiveAutoCorrects = 0

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener {
        // Focus loss/gain is managed cleanly by the system while call stays active
    }

    fun start(context: Context, defaultToSpeaker: Boolean = false) {
        val ctx = context.applicationContext
        appContext = ctx
        isActive = true
        isSpeakerRequested = defaultToSpeaker
        forceSpeakerOverExternal = false
        hadWiredConnected = false
        hadBluetoothConnected = false
        consecutiveAutoCorrects = 0

        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        requestCallAudioFocus(audioManager)

        try {
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        } catch (_: Exception) {}

        registerCallbacks(ctx)
        refreshAndRoute(ctx)
    }

    fun setSpeakerMode(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        appContext = ctx
        isSpeakerRequested = enabled
        if (!enabled) {
            forceSpeakerOverExternal = false
        }
        refreshAndRoute(ctx)
    }

    fun stop(context: Context) {
        val ctx = context.applicationContext
        isActive = false
        unregisterCallbacks(ctx)
        releaseProximityWakeLock()

        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (audioManager != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    audioManager.clearCommunicationDevice()
                } else {
                    try {
                        audioManager.stopBluetoothSco()
                        @Suppress("DEPRECATION")
                        audioManager.isBluetoothScoOn = false
                    } catch (_: Exception) {}
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = false
                }

                audioManager.isMicrophoneMute = false
                audioManager.mode = AudioManager.MODE_NORMAL
            } catch (_: Exception) {}

            abandonCallAudioFocus(audioManager)
        }

        isSpeakerRequested = false
        forceSpeakerOverExternal = false
        hadWiredConnected = false
        hadBluetoothConnected = false
        consecutiveAutoCorrects = 0
        currentDevice = CallAudioDevice.EARPIECE
        isSpeakerOn = false
        isWiredConnected = false
        isBluetoothConnected = false
        appContext = null
    }

    fun toggleSpeaker(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        consecutiveAutoCorrects = 0

        if (isWiredConnected || isBluetoothConnected) {
            forceSpeakerOverExternal = !forceSpeakerOverExternal
        } else {
            isSpeakerRequested = !isSpeakerRequested
        }
        refreshAndRoute(ctx)
    }

    private fun requestCallAudioFocus(audioManager: AudioManager) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
                )
            }
        } catch (_: Exception) {}
    }

    private fun abandonCallAudioFocus(audioManager: AudioManager) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                (audioFocusRequest as? AudioFocusRequest)?.let { req ->
                    audioManager.abandonAudioFocusRequest(req)
                }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (_: Exception) {}
    }

    private fun registerCallbacks(ctx: Context) {
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioDeviceCallback == null) {
            audioDeviceCallback = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    debounceRefresh(ctx)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    debounceRefresh(ctx)
                }
            }
            try {
                audioManager.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
            } catch (_: Exception) {}
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && communicationDeviceListener == null) {
            val listener = AudioManager.OnCommunicationDeviceChangedListener { activeDevice ->
                if (!isActive) return@OnCommunicationDeviceChangedListener
                val expectedMatch = when (currentDevice) {
                    CallAudioDevice.EARPIECE -> activeDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                    CallAudioDevice.SPEAKER -> activeDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    CallAudioDevice.WIRED -> activeDevice != null && isWiredDeviceType(activeDevice.type)
                    CallAudioDevice.BLUETOOTH -> activeDevice != null && isCallBluetoothDeviceType(activeDevice.type)
                }

                if (!expectedMatch) {
                    val now = System.currentTimeMillis()
                    if (now - lastAutoCorrectTimestamp > 2000L) {
                        consecutiveAutoCorrects = 0
                    }
                    if (consecutiveAutoCorrects < 4) {
                        consecutiveAutoCorrects++
                        lastAutoCorrectTimestamp = now
                        guardRunnable?.let { mainHandler.removeCallbacks(it) }
                        guardRunnable = Runnable {
                            if (isActive) {
                                refreshAndRoute(ctx)
                            }
                        }
                        mainHandler.postDelayed(guardRunnable!!, 140L)
                    }
                }
            }
            communicationDeviceListener = listener
            try {
                audioManager.addOnCommunicationDeviceChangedListener(ctx.mainExecutor, listener)
            } catch (_: Exception) {}
        }
    }

    private fun unregisterCallbacks(ctx: Context) {
        debounceRunnable?.let { mainHandler.removeCallbacks(it) }
        debounceRunnable = null
        guardRunnable?.let { mainHandler.removeCallbacks(it) }
        guardRunnable = null
        cancelPendingRetries()

        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioDeviceCallback != null) {
            try {
                audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
            } catch (_: Exception) {}
        }
        audioDeviceCallback = null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && communicationDeviceListener != null) {
            try {
                val listener = communicationDeviceListener as AudioManager.OnCommunicationDeviceChangedListener
                audioManager.removeOnCommunicationDeviceChangedListener(listener)
            } catch (_: Exception) {}
        }
        communicationDeviceListener = null
    }

    private fun cancelPendingRetries() {
        for (r in pendingRetryRunnables) {
            mainHandler.removeCallbacks(r)
        }
        pendingRetryRunnables.clear()
    }

    private fun debounceRefresh(ctx: Context) {
        debounceRunnable?.let { mainHandler.removeCallbacks(it) }
        debounceRunnable = Runnable {
            if (isActive) {
                refreshAndRoute(ctx)
            }
        }
        mainHandler.postDelayed(debounceRunnable!!, 220L)
    }

    private fun isWiredDeviceType(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && type == AudioDeviceInfo.TYPE_USB_HEADSET)
    }

    private fun isCallBluetoothDeviceType(type: Int): Boolean {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && type == AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    fun refreshAndRoute(context: Context) {
        val ctx = context.applicationContext
        if (!isActive) return
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return

        try {
            if (audioManager.mode != AudioManager.MODE_IN_COMMUNICATION) {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            }
        } catch (_: Exception) {}

        val outputs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        val commDevices = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                audioManager.availableCommunicationDevices
            } catch (_: Exception) {
                emptyList()
            }
        } else {
            emptyList()
        }

        val hasWired = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            commDevices.any { isWiredDeviceType(it.type) } || outputs.any { isWiredDeviceType(it.type) }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            outputs.any { isWiredDeviceType(it.type) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isWiredHeadsetOn
        }

        // Strict call-capable Bluetooth check (SCO / BLE Headset only; ignores media-only A2DP)
        val hasBt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            commDevices.any { isCallBluetoothDeviceType(it.type) } || outputs.any { isCallBluetoothDeviceType(it.type) }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            outputs.any { isCallBluetoothDeviceType(it.type) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.isBluetoothScoOn
        }

        // If user newly plugs in Wired/BT or unplugs all external devices, release manual speaker override
        val newlyConnectedWired = !hadWiredConnected && hasWired
        val newlyConnectedBt = !hadBluetoothConnected && hasBt
        if (newlyConnectedWired || newlyConnectedBt || (!hasWired && !hasBt)) {
            forceSpeakerOverExternal = false
        }
        hadWiredConnected = hasWired
        hadBluetoothConnected = hasBt

        isWiredConnected = hasWired
        isBluetoothConnected = hasBt

        cancelPendingRetries()

        // Priority: Explicit Speaker Override > Wired > Call-Capable Bluetooth > Speaker > Earpiece
        if ((hasWired || hasBt) && forceSpeakerOverExternal) {
            routeToSpeaker(audioManager)
        } else if (hasWired) {
            routeToWired(audioManager)
        } else if (hasBt) {
            routeToBluetooth(audioManager)
        } else if (isSpeakerRequested) {
            routeToSpeaker(audioManager)
        } else {
            routeToEarpiece(audioManager)
        }

        updateProximityWakeLock(ctx)

        // Keep notification route capsule in sync
        try {
            CallService.update(ctx)
        } catch (_: Exception) {}
    }

    private fun routeToWired(audioManager: AudioManager) {
        currentDevice = CallAudioDevice.WIRED
        isSpeakerOn = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val target = audioManager.availableCommunicationDevices.firstOrNull { isWiredDeviceType(it.type) }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                } else {
                    scheduleCommunicationRetry(audioManager, delaysMs = listOf(180L, 500L)) {
                        isWiredDeviceType(it.type)
                    }
                }
            } catch (_: Exception) {}
        } else {
            try {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
            } catch (_: Exception) {}
        }
    }

    private fun routeToBluetooth(audioManager: AudioManager) {
        currentDevice = CallAudioDevice.BLUETOOTH
        isSpeakerOn = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val target = audioManager.availableCommunicationDevices.firstOrNull { isCallBluetoothDeviceType(it.type) }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                } else {
                    // Multi-step retry for TWS earbuds that take ~0.5-1.5s to wake SCO/BLE profile
                    scheduleCommunicationRetry(audioManager, delaysMs = listOf(250L, 700L, 1400L)) {
                        isCallBluetoothDeviceType(it.type)
                    }
                }
            } catch (_: Exception) {}
        } else {
            try {
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
                audioManager.startBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = true
            } catch (_: Exception) {}
        }
    }

    private fun routeToSpeaker(audioManager: AudioManager) {
        currentDevice = CallAudioDevice.SPEAKER
        isSpeakerOn = true

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val target = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                }
            } catch (_: Exception) {}
        } else {
            try {
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = true
            } catch (_: Exception) {}
        }
    }

    private fun routeToEarpiece(audioManager: AudioManager) {
        currentDevice = CallAudioDevice.EARPIECE
        isSpeakerOn = false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val target = audioManager.availableCommunicationDevices.firstOrNull {
                    it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                if (target != null) {
                    audioManager.setCommunicationDevice(target)
                }
            } catch (_: Exception) {}
        } else {
            try {
                audioManager.stopBluetoothSco()
                @Suppress("DEPRECATION")
                audioManager.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                audioManager.isSpeakerphoneOn = false
            } catch (_: Exception) {}
        }
    }

    private fun scheduleCommunicationRetry(
        audioManager: AudioManager,
        delaysMs: List<Long>,
        predicate: (AudioDeviceInfo) -> Boolean
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        for (delayMs in delaysMs) {
            val r = Runnable {
                if (!isActive) return@Runnable
                try {
                    val active = audioManager.communicationDevice
                    if (active != null && predicate(active)) return@Runnable
                    val retryTarget = audioManager.availableCommunicationDevices.firstOrNull(predicate)
                    if (retryTarget != null) {
                        audioManager.setCommunicationDevice(retryTarget)
                    }
                } catch (_: Exception) {}
            }
            pendingRetryRunnables.add(r)
            mainHandler.postDelayed(r, delayMs)
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun updateProximityWakeLock(ctx: Context) {
        val shouldLock = isActive &&
            currentDevice == CallAudioDevice.EARPIECE &&
            !CallManager.isVideoMode

        if (shouldLock) {
            acquireProximityWakeLock(ctx)
        } else {
            releaseProximityWakeLock()
        }
    }

    private fun acquireProximityWakeLock(ctx: Context) {
        try {
            if (proximityWakeLock?.isHeld == true) return
            val powerManager = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            if (!powerManager.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) return

            if (proximityWakeLock == null) {
                proximityWakeLock = powerManager.newWakeLock(
                    PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                    "Momo:CallProximityLock"
                ).apply {
                    setReferenceCounted(false)
                }
            }
            proximityWakeLock?.acquire(4 * 60 * 60 * 1000L)
        } catch (_: Exception) {}
    }

    private fun releaseProximityWakeLock() {
        try {
            val wl = proximityWakeLock
            if (wl != null && wl.isHeld) {
                wl.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
            }
        } catch (_: Exception) {
            try {
                if (proximityWakeLock?.isHeld == true) {
                    proximityWakeLock?.release()
                }
            } catch (_: Exception) {}
        }
        proximityWakeLock = null
    }
}
