package com.personal.momo.UI_Screens.Call

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import com.personal.momo.Cache.CacheManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefNameManager
import com.personal.momo.UI_Screens.Chat.Preference.PrefProfileManager
import com.personal.momo.UI_Screens.MomoTheme
import kotlinx.coroutines.delay

class CallActivity : ComponentActivity() {

    private val isSystemPipModeState = mutableStateOf(false)
    private val pendingIntentState = mutableStateOf<Intent?>(null)
    private var lastFullScreenSourceRect: Rect? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        configureLockScreenVisibility()
        CacheManager.init(applicationContext)
        PrefNameManager.init(applicationContext)
        PrefProfileManager.init(applicationContext)
        CallManager.startSignalingListener(applicationContext)

        pendingIntentState.value = intent

        setContent {
            MomoTheme {
                val isSystemPipMode by isSystemPipModeState
                val pendingIntent by pendingIntentState
                val fallbackAvatarUrl by CacheManager.avatarUrlFlow.collectAsState()
                val partnerChatAvatar by PrefProfileManager.partnerAvatarUrlFlow.collectAsState()
                val effectiveAvatarUrl = partnerChatAvatar.ifBlank { fallbackAvatarUrl }
                val rootView = LocalView.current

                var hasObservedCallSession by remember {
                    mutableStateOf(CallManager.isCallActive || CallManager.isIncomingCall)
                }
                var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { results ->
                    val audioGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
                        ContextCompat.checkSelfPermission(
                            this@CallActivity,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                    if (audioGranted) {
                        pendingPermissionAction?.invoke()
                    } else if (!CallManager.isCallActive && !CallManager.isIncomingCall) {
                        finishAndRemoveTask()
                    }
                    pendingPermissionAction = null
                }

                fun executeWithCallPermissions(requireCamera: Boolean, action: () -> Unit) {
                    val hasAudio = ContextCompat.checkSelfPermission(
                        this@CallActivity,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    val hasCamera = !requireCamera || ContextCompat.checkSelfPermission(
                        this@CallActivity,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED

                    if (hasAudio && hasCamera) {
                        action()
                    } else {
                        pendingPermissionAction = action
                        val perms = buildList {
                            if (!hasAudio) add(Manifest.permission.RECORD_AUDIO)
                            if (requireCamera && !hasCamera) add(Manifest.permission.CAMERA)
                        }.toTypedArray()
                        permissionLauncher.launch(perms)
                    }
                }

                // Keep transparent edge-to-edge dark call system bars consistently without affecting MainActivity's theme
                SideEffect {
                    WindowCompat.setDecorFitsSystemWindows(window, false)
                    @Suppress("DEPRECATION")
                    window.statusBarColor = Color.TRANSPARENT
                    @Suppress("DEPRECATION")
                    window.navigationBarColor = Color.TRANSPARENT
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        window.isNavigationBarContrastEnforced = false
                        window.isStatusBarContrastEnforced = false
                    }
                    WindowCompat.getInsetsController(window, rootView).apply {
                        isAppearanceLightStatusBars = false
                        isAppearanceLightNavigationBars = false
                    }
                }

                // Keep screen awake while ringing or in an active call
                LaunchedEffect(CallManager.isIncomingCall, CallManager.isCallActive) {
                    if (CallManager.isIncomingCall || CallManager.isCallActive) {
                        hasObservedCallSession = true
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                // Sync Android System PiP params & exact full-screen sourceRectHint to suppress app-icon overlay
                val isVideoCallRunning = CallManager.isCallActive && CallManager.isVideoMode
                DisposableEffect(rootView, isVideoCallRunning) {
                    val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                        if (!isSystemPipModeState.value) {
                            syncSystemPipParams(isVideoCallRunning)
                        }
                    }
                    rootView.addOnLayoutChangeListener(layoutListener)
                    if (!isSystemPipModeState.value) {
                        syncSystemPipParams(isVideoCallRunning)
                    }
                    onDispose {
                        rootView.removeOnLayoutChangeListener(layoutListener)
                    }
                }

                // Handle notification / launcher intents cleanly
                LaunchedEffect(pendingIntent) {
                    val incoming = pendingIntent ?: return@LaunchedEffect
                    pendingIntentState.value = null
                    when (incoming.action) {
                        IncomingCallNotifier.ACTION_ACCEPT -> {
                            incoming.action = null
                            executeWithCallPermissions(requireCamera = false) {
                                CallManager.acceptIncomingCall(this@CallActivity)
                            }
                        }
                        IncomingCallNotifier.ACTION_CALL_BACK -> {
                            val targetCallType = incoming.getStringExtra(IncomingCallNotifier.EXTRA_CALL_TYPE) ?: "audio"
                            IncomingCallNotifier.clearMissedCalls(this@CallActivity)
                            incoming.action = null
                            val wantsVideo = (targetCallType == "video")
                            executeWithCallPermissions(requireCamera = wantsVideo) {
                                val hasCam = ContextCompat.checkSelfPermission(
                                    this@CallActivity,
                                    Manifest.permission.CAMERA
                                ) == PackageManager.PERMISSION_GRANTED
                                val effectiveType = if (wantsVideo && hasCam) "video" else "audio"
                                CallManager.startCall(this@CallActivity, callType = effectiveType)
                            }
                        }
                        IncomingCallNotifier.ACTION_INCOMING_CALL -> {
                            incoming.action = null
                        }
                    }
                }

                // Automatically close CallActivity task once call ends (leaves MainActivity untouched)
                LaunchedEffect(
                    CallManager.isCallActive,
                    CallManager.isIncomingCall,
                    pendingPermissionAction
                ) {
                    if (!CallManager.isCallActive && !CallManager.isIncomingCall && pendingPermissionAction == null) {
                        if (!hasObservedCallSession) {
                            delay(450L)
                        }
                        if (!CallManager.isCallActive && !CallManager.isIncomingCall && pendingPermissionAction == null) {
                            finishAndRemoveTask()
                        }
                    }
                }

                // Pressing Back on Incoming Call moves CallActivity behind while keeping notification ringing
                BackHandler(enabled = CallManager.isIncomingCall && !isSystemPipMode) {
                    moveTaskToBack(true)
                }

                when {
                    CallManager.isIncomingCall -> {
                        IncomingCallView(
                            avatarUrl = effectiveAvatarUrl,
                            callerName = CallManager.incomingCallerName,
                            onAccept = {
                                executeWithCallPermissions(requireCamera = false) {
                                    CallManager.acceptIncomingCall(this@CallActivity)
                                }
                            },
                            onDecline = {
                                CallManager.declineIncomingCall(this@CallActivity)
                                finishAndRemoveTask()
                            }
                        )
                    }
                    CallManager.isCallActive -> {
                        ActiveCallScreen(
                            isSystemPipMode = isSystemPipMode,
                            onEndCall = {
                                CallManager.endCall(this@CallActivity)
                                finishAndRemoveTask()
                            },
                            onMinimizeCall = {
                                if (CallManager.isVideoMode) {
                                    if (!enterVideoSystemPip()) {
                                        CallManager.minimizeCall()
                                        finish()
                                    }
                                } else {
                                    // Voice call minimize: return directly to previous screen in MainActivity
                                    CallManager.minimizeCall()
                                    finish()
                                }
                            }
                        )
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(androidx.compose.ui.graphics.Color(0xFF121214))
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        CallManager.expandCall()
        pendingIntentState.value = intent
    }

    private fun computePipSourceRect(): Rect? {
        if (isSystemPipModeState.value) {
            return lastFullScreenSourceRect
        }
        val decor = window?.decorView ?: return lastFullScreenSourceRect
        val width = decor.width
        val height = decor.height
        if (width <= 0 || height <= 0) return lastFullScreenSourceRect

        val targetRatio = 9f / 16f
        val currentRatio = width.toFloat() / height.toFloat()

        val computed = if (currentRatio < targetRatio) {
            val targetHeight = (width / targetRatio).toInt().coerceAtMost(height)
            val top = ((height - targetHeight) / 2).coerceAtLeast(0)
            Rect(0, top, width, top + targetHeight)
        } else {
            val targetWidth = (height * targetRatio).toInt().coerceAtMost(width)
            val left = ((width - targetWidth) / 2).coerceAtLeast(0)
            Rect(left, 0, left + targetWidth, height)
        }
        lastFullScreenSourceRect = computed
        return computed
    }

    private fun buildVideoPipParams(autoEnter: Boolean): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(9, 16))
        computePipSourceRect()?.let { rect ->
            builder.setSourceRectHint(rect)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setSeamlessResizeEnabled(true)
            builder.setAutoEnterEnabled(autoEnter)
        }
        return builder.build()
    }

    private fun syncSystemPipParams(isVideoCallRunning: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val params = buildVideoPipParams(autoEnter = isVideoCallRunning)
                if (params != null) {
                    setPictureInPictureParams(params)
                }
            } catch (_: Throwable) {}
        }
    }

    private fun enterVideoSystemPip(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            CallManager.isCallActive &&
            CallManager.isVideoMode
        ) {
            try {
                val params = buildVideoPipParams(autoEnter = true) ?: return false
                CallManager.minimizeCall()
                return enterPictureInPictureMode(params)
            } catch (_: Throwable) {}
        }
        return false
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        enterVideoSystemPip()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isSystemPipModeState.value = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            CallManager.minimizeCall()
        } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            CallManager.expandCall()
        } else {
            CallManager.minimizeCall()
        }
    }

    private fun configureLockScreenVisibility() {
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
    }

    companion object {
        fun launch(context: Context, action: String? = null, callType: String? = null) {
            val intent = Intent(context.applicationContext, CallActivity::class.java).apply {
                if (!action.isNullOrBlank()) {
                    this.action = action
                }
                if (!callType.isNullOrBlank()) {
                    putExtra(IncomingCallNotifier.EXTRA_CALL_TYPE, callType)
                }
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            try {
                context.applicationContext.startActivity(intent)
            } catch (_: Throwable) {}
        }
    }
}
