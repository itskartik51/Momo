package com.personal.momo.UI_Screens.Call

import android.content.Context
import android.util.Base64
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.RtcEngineConfig
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random

/**
 * 100% Self-Contained Agora RTC Engine for VoIP Audio Streaming.
 * Hardware audio routing is synchronized with AudioMan to prevent audio overrides.
 */
object AgoraCallEngine {
    private const val AGORA_APP_ID = "8eb2889c463d4389af35fd64113508bc"
    private const val AGORA_PRIMARY_CERTIFICATE = "5f3a23a8b85d4d7694951ff7cbb79a2d"

    private var rtcEngine: RtcEngine? = null

    var onJoinSuccess: ((channel: String?, uid: Int) -> Unit)? = null
    var onPeerJoined: ((uid: Int) -> Unit)? = null
    var onPeerOffline: ((uid: Int, reason: Int) -> Unit)? = null
    var onLatencyUpdated: ((latencyMs: Int) -> Unit)? = null
    var onErrorOccurred: ((err: Int) -> Unit)? = null
    var onConnectionFailed: ((reason: Int) -> Unit)? = null

    private val rtcEventHandler = object : IRtcEngineEventHandler() {
        override fun onJoinChannelSuccess(channel: String?, uid: Int, elapsed: Int) {
            onJoinSuccess?.invoke(channel, uid)
        }

        override fun onUserJoined(uid: Int, elapsed: Int) {
            onPeerJoined?.invoke(uid)
        }

        override fun onUserOffline(uid: Int, reason: Int) {
            onPeerOffline?.invoke(uid, reason)
        }

        override fun onRtcStats(stats: RtcStats?) {
            stats?.let {
                val latency = if (it.gatewayRtt > 0) it.gatewayRtt else it.lastmileDelay
                onLatencyUpdated?.invoke(latency)
            }
        }

        override fun onError(err: Int) {
            onErrorOccurred?.invoke(err)
        }

        override fun onConnectionStateChanged(state: Int, reason: Int) {
            if (state == 5) {
                onConnectionFailed?.invoke(reason)
            }
        }
    }

    fun initEngine(context: Context, onError: (String) -> Unit = {}): Boolean {
        if (rtcEngine == null) {
            try {
                val config = RtcEngineConfig().apply {
                    mContext = context.applicationContext
                    mAppId = AGORA_APP_ID
                    mEventHandler = rtcEventHandler
                }
                rtcEngine = RtcEngine.create(config)
                rtcEngine?.enableAudio()
                rtcEngine?.setChannelProfile(Constants.CHANNEL_PROFILE_COMMUNICATION)

                rtcEngine?.setAudioProfile(
                    Constants.AUDIO_PROFILE_SPEECH_STANDARD,
                    Constants.AUDIO_SCENARIO_DEFAULT
                )
                rtcEngine?.setDefaultAudioRoutetoSpeakerphone(false)
                return true
            } catch (e: Throwable) {
                onError(e.localizedMessage ?: "Engine Init Error")
                return false
            }
        }
        return true
    }

    fun preWarm(context: Context) {
        initEngine(context)
    }

    private fun buildToken(channelName: String, uid: Int = 0): String {
        return try {
            val currentTs = (System.currentTimeMillis() / 1000L).toInt()
            val privilegeTs = currentTs + 86400
            val salt = Random.nextInt(100000000) + 1
            val uidStr = if (uid == 0) "" else (uid.toLong() and 0xFFFFFFFFL).toString()

            val msgBuf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
            msgBuf.putInt(salt)
            msgBuf.putInt(privilegeTs)
            msgBuf.putShort(4.toShort())

            msgBuf.putShort(1.toShort())
            msgBuf.putInt(privilegeTs)
            msgBuf.putShort(2.toShort())
            msgBuf.putInt(privilegeTs)
            msgBuf.putShort(3.toShort())
            msgBuf.putInt(privilegeTs)
            msgBuf.putShort(4.toShort())
            msgBuf.putInt(privilegeTs)

            val msgBytes = ByteArray(msgBuf.position())
            msgBuf.flip()
            msgBuf.get(msgBytes)

            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(AGORA_PRIMARY_CERTIFICATE.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            mac.update(AGORA_APP_ID.toByteArray(Charsets.UTF_8))
            mac.update(channelName.toByteArray(Charsets.UTF_8))
            mac.update(uidStr.toByteArray(Charsets.UTF_8))
            mac.update(msgBytes)
            val signature = mac.doFinal()

            val crcChannel = (CRC32().apply { update(channelName.toByteArray(Charsets.UTF_8)) }.value and 0xFFFFFFFFL).toInt()
            val crcUid = (CRC32().apply { update(uidStr.toByteArray(Charsets.UTF_8)) }.value and 0xFFFFFFFFL).toInt()

            val contentBuf = ByteBuffer.allocate(2 + signature.size + 4 + 4 + 2 + msgBytes.size).order(ByteOrder.LITTLE_ENDIAN)
            contentBuf.putShort(signature.size.toShort())
            contentBuf.put(signature)
            contentBuf.putInt(crcChannel)
            contentBuf.putInt(crcUid)
            contentBuf.putShort(msgBytes.size.toShort())
            contentBuf.put(msgBytes)

            val base64 = Base64.encodeToString(contentBuf.array(), Base64.NO_WRAP)
            "006$AGORA_APP_ID$base64"
        } catch (_: Exception) {
            ""
        }
    }

    fun joinRoom(channelName: String, uid: Int = 0): Boolean {
        return try {
            val engine = rtcEngine ?: return false
            val token = buildToken(channelName, uid)
            val options = ChannelMediaOptions().apply {
                channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION
                clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
                autoSubscribeAudio = true
                publishMicrophoneTrack = true
            }
            engine.joinChannel(token, channelName, uid, options) == 0
        } catch (_: Throwable) {
            false
        }
    }

    fun leaveRoom() {
        try {
            rtcEngine?.leaveChannel()
        } catch (_: Throwable) {}
    }

    fun setMute(isMuted: Boolean) {
        try {
            rtcEngine?.muteLocalAudioStream(isMuted)
        } catch (_: Throwable) {}
    }

    fun setSpeakerphone(enabled: Boolean) {
        try {
            rtcEngine?.setEnableSpeakerphone(enabled)
        } catch (_: Throwable) {}
    }
}
