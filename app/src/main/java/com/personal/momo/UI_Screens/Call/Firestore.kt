package com.personal.momo.UI_Screens.Call

import android.os.Handler
import android.os.Looper
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.util.Locale

data class CallLogItem(
    val id: String = "",
    val timestamp: Long = 0L,
    val callerCode: Int = 1, // 1: Kanu, 2: Momo
    val durationSeconds: Int = 0 // 0 = Missed/Declined
)

/**
 * Hybrid Signaling & Logging Architecture:
 * - Realtime Database (RTDB): Dedicated WebSocket for instant calling state handshakes
 *   (calling -> ringing -> accepted -> connected / declined / busy / ended), bidirectional
 *   WebRTC SDP/ICE renegotiation, live Voice <-> Video switch, live mute/camera state sync,
 *   and network handover reconnect signals.
 * - Firestore: Document 'App/call_logs' storing latest 100 call records plus 'longest_call' record.
 */
object FirestoreCallService {
    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val rtdb: FirebaseDatabase by lazy { FirebaseDatabase.getInstance() }
    private val mainHandler = Handler(Looper.getMainLooper())

    private val signalRef by lazy { rtdb.getReference("calls/current_call") }
    private var signalListener: ValueEventListener? = null

    private var offerListener: ValueEventListener? = null
    private var answerListener: ValueEventListener? = null
    private var remoteCandidatesListener: ChildEventListener? = null
    private var remoteCandidatesNodeName: String? = null
    private var modeSwitchListener: ValueEventListener? = null
    private var reconnectListener: ValueEventListener? = null
    private var muteStateListener: ValueEventListener? = null
    private var muteStateRef: DatabaseReference? = null
    private var camStateListener: ValueEventListener? = null
    private var camStateRef: DatabaseReference? = null

    private var lastSentOfferSdp: String = ""
    private var lastSentAnswerSdp: String = ""
    private var lastRealtimeRefreshMs: Long = 0L

    private const val APP_COLLECTION = "App"
    private const val CALL_LOGS_DOCUMENT = "call_logs"
    private const val LONGEST_CALL_KEY = "longest_call"
    private const val MAX_CALL_LOGS = 100
    private const val STALE_CALL_EXPIRY_MS = 60_000L
    private const val CLOCK_SKEW_TOLERANCE_MS = 120_000L
    private const val RTDB_REFRESH_DEBOUNCE_MS = 1500L

    fun hasMuteStateListener(): Boolean = muteStateListener != null

    fun hasCamStateListener(): Boolean = camStateListener != null

    fun sendCallSignal(
        caller: String,
        receiver: String,
        channelName: String,
        timestamp: Long,
        callType: String = "audio",
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        lastSentOfferSdp = ""
        lastSentAnswerSdp = ""

        val payload = hashMapOf<String, Any>(
            "caller" to caller,
            "receiver" to receiver,
            "channelName" to channelName,
            "callType" to callType,
            "status" to "calling",
            "timestamp" to timestamp
        )

        signalRef.setValue(payload)
            .addOnSuccessListener { onSuccess() }
            .addOnFailureListener { onFailure(it) }
    }

    fun updateCallStatus(status: String) {
        signalRef.child("status").setValue(status)
        if (status == "ended" || status == "declined" || status == "busy") {
            clearWebRtcPayload()
        }
    }

    fun updateMuteState(userId: String, isMuted: Boolean) {
        val normalizedId = userId.trim().lowercase(Locale.ROOT)
        if (normalizedId.isBlank()) return
        signalRef.child("muteState").child(normalizedId).setValue(isMuted)
    }

    fun startMuteStateListener(
        partnerUserId: String,
        onPartnerMuteChanged: (isMuted: Boolean) -> Unit
    ) {
        stopMuteStateListener()
        val normalizedPartnerId = partnerUserId.trim().lowercase(Locale.ROOT)
        if (normalizedPartnerId.isBlank()) return

        val ref = signalRef.child("muteState").child(normalizedPartnerId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val partnerMuted = snapshot.getValue(Boolean::class.java) ?: false
                onPartnerMuteChanged(partnerMuted)
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        muteStateRef = ref
        muteStateListener = listener
        ref.addValueEventListener(listener)
    }

    fun stopMuteStateListener() {
        val listener = muteStateListener
        val ref = muteStateRef
        if (listener != null && ref != null) {
            ref.removeEventListener(listener)
        }
        muteStateListener = null
        muteStateRef = null
    }

    fun updateCamState(userId: String, isCameraOn: Boolean) {
        val normalizedId = userId.trim().lowercase(Locale.ROOT)
        if (normalizedId.isBlank()) return
        signalRef.child("camState").child(normalizedId).setValue(isCameraOn)
    }

    fun startCamStateListener(
        partnerUserId: String,
        onPartnerCamChanged: (isCameraOn: Boolean) -> Unit
    ) {
        stopCamStateListener()
        val normalizedPartnerId = partnerUserId.trim().lowercase(Locale.ROOT)
        if (normalizedPartnerId.isBlank()) return

        val ref = signalRef.child("camState").child(normalizedPartnerId)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val partnerCameraOn = snapshot.getValue(Boolean::class.java) ?: true
                onPartnerCamChanged(partnerCameraOn)
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        camStateRef = ref
        camStateListener = listener
        ref.addValueEventListener(listener)
    }

    fun stopCamStateListener() {
        val listener = camStateListener
        val ref = camStateRef
        if (listener != null && ref != null) {
            ref.removeEventListener(listener)
        }
        camStateListener = null
        camStateRef = null
    }

    fun sendSdpOffer(sdp: String) {
        lastSentOfferSdp = sdp
        signalRef.child("offer").setValue(sdp)
    }

    fun sendSdpAnswer(sdp: String) {
        lastSentAnswerSdp = sdp
        signalRef.child("answer").setValue(sdp)
    }

    fun sendIceCandidate(isCaller: Boolean, sdpMid: String, sdpMLineIndex: Int, sdp: String) {
        val node = if (isCaller) "callerCandidates" else "calleeCandidates"
        val candidateMap = hashMapOf<String, Any>(
            "sdpMid" to sdpMid,
            "sdpMLineIndex" to sdpMLineIndex,
            "sdp" to sdp
        )
        signalRef.child(node).push().setValue(candidateMap)
    }

    /**
     * Forces Firebase RTDB to drop a dead Wi-Fi/Cellular WebSocket immediately and bind
     * to the newly active network interface during mid-call handovers.
     */
    fun refreshRealtimeConnection() {
        val now = System.currentTimeMillis()
        if (now - lastRealtimeRefreshMs < RTDB_REFRESH_DEBOUNCE_MS) return
        lastRealtimeRefreshMs = now
        try {
            rtdb.goOffline()
            mainHandler.postDelayed({
                try {
                    rtdb.goOnline()
                } catch (_: Throwable) {}
            }, 180L)
        } catch (_: Throwable) {}
    }

    /**
     * Clears stale Wi-Fi/Cellular ICE candidates before dispatching a fresh ICE-restart offer.
     */
    fun clearIceCandidates() {
        signalRef.child("callerCandidates").removeValue()
        signalRef.child("calleeCandidates").removeValue()
    }

    fun sendReconnectRequest(requester: String) {
        val payload = hashMapOf<String, Any>(
            "requester" to requester,
            "timestamp" to System.currentTimeMillis()
        )
        signalRef.child("reconnectRequest").setValue(payload)
    }

    fun clearReconnectRequest() {
        signalRef.child("reconnectRequest").removeValue()
    }

    fun startReconnectListener(
        myUserId: String,
        onRemoteReconnectRequested: (requester: String, timestamp: Long) -> Unit
    ) {
        stopReconnectListener()
        var lastHandledTimestamp = 0L

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) return
                val requester = snapshot.child("requester").getValue(String::class.java) ?: ""
                val ts = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L
                if (requester.isBlank() || requester.equals(myUserId, ignoreCase = true)) return
                if (ts <= 0L || ts <= lastHandledTimestamp) return
                lastHandledTimestamp = ts
                onRemoteReconnectRequested(requester, ts)
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        reconnectListener = listener
        signalRef.child("reconnectRequest").addValueEventListener(listener)
    }

    fun stopReconnectListener() {
        reconnectListener?.let { signalRef.child("reconnectRequest").removeEventListener(it) }
        reconnectListener = null
    }

    fun sendModeSwitchRequest(requester: String, targetMode: String, status: String = "pending") {
        val payload = hashMapOf<String, Any>(
            "requester" to requester,
            "targetMode" to targetMode,
            "status" to status,
            "timestamp" to System.currentTimeMillis()
        )
        signalRef.child("modeSwitch").setValue(payload)
    }

    fun respondModeSwitchRequest(status: String) {
        signalRef.child("modeSwitch").child("status").setValue(status)
    }

    fun clearModeSwitch() {
        signalRef.child("modeSwitch").removeValue()
    }

    fun startModeSwitchListener(
        myUserId: String,
        onIncomingModeRequest: (requester: String, targetMode: String) -> Unit,
        onModeSwitchResponse: (targetMode: String, status: String) -> Unit
    ) {
        stopModeSwitchListener()
        var lastHandledKey = ""

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) return
                val requester = snapshot.child("requester").getValue(String::class.java) ?: ""
                val targetMode = snapshot.child("targetMode").getValue(String::class.java) ?: ""
                val status = snapshot.child("status").getValue(String::class.java) ?: ""
                val ts = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L

                val dedupKey = "${requester}_${targetMode}_${status}_${ts}"
                if (dedupKey == lastHandledKey) return
                lastHandledKey = dedupKey

                if (!requester.equals(myUserId, ignoreCase = true) && status == "pending") {
                    onIncomingModeRequest(requester, targetMode)
                } else if (status == "accepted" || status == "declined" || status == "applied") {
                    onModeSwitchResponse(targetMode, status)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        modeSwitchListener = listener
        signalRef.child("modeSwitch").addValueEventListener(listener)
    }

    fun stopModeSwitchListener() {
        modeSwitchListener?.let { signalRef.child("modeSwitch").removeEventListener(it) }
        modeSwitchListener = null
    }

    /**
     * Bidirectional SDP & ICE signaling so either party can initiate mid-call Video/Audio renegotiation.
     */
    fun startWebRtcSignaling(
        isCaller: Boolean,
        onRemoteOffer: (String) -> Unit,
        onRemoteAnswer: (String) -> Unit,
        onRemoteIceCandidate: (sdpMid: String, sdpMLineIndex: Int, sdp: String) -> Unit
    ) {
        stopWebRtcSignaling()

        var lastProcessedOffer = ""
        val offListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val sdp = snapshot.getValue(String::class.java) ?: ""
                if (sdp.isNotBlank() && sdp != lastSentOfferSdp && sdp != lastProcessedOffer) {
                    lastProcessedOffer = sdp
                    onRemoteOffer(sdp)
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        offerListener = offListener
        signalRef.child("offer").addValueEventListener(offListener)

        var lastProcessedAnswer = ""
        val ansListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val sdp = snapshot.getValue(String::class.java) ?: ""
                if (sdp.isNotBlank() && sdp != lastSentAnswerSdp && sdp != lastProcessedAnswer) {
                    lastProcessedAnswer = sdp
                    onRemoteAnswer(sdp)
                }
            }
            override fun onCancelled(error: DatabaseError) {}
        }
        answerListener = ansListener
        signalRef.child("answer").addValueEventListener(ansListener)

        val remoteNode = if (isCaller) "calleeCandidates" else "callerCandidates"
        remoteCandidatesNodeName = remoteNode
        val candListener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val sdpMid = snapshot.child("sdpMid").getValue(String::class.java) ?: ""
                val sdpMLineIndex = snapshot.child("sdpMLineIndex").getValue(Long::class.java)?.toInt() ?: 0
                val sdp = snapshot.child("sdp").getValue(String::class.java) ?: ""
                if (sdp.isNotBlank()) {
                    onRemoteIceCandidate(sdpMid, sdpMLineIndex, sdp)
                }
            }
            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onChildRemoved(snapshot: DataSnapshot) {}
            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        remoteCandidatesListener = candListener
        signalRef.child(remoteNode).addChildEventListener(candListener)
    }

    fun stopWebRtcSignaling() {
        offerListener?.let { signalRef.child("offer").removeEventListener(it) }
        offerListener = null

        answerListener?.let { signalRef.child("answer").removeEventListener(it) }
        answerListener = null

        val node = remoteCandidatesNodeName
        if (node != null && remoteCandidatesListener != null) {
            signalRef.child(node).removeEventListener(remoteCandidatesListener!!)
        }
        remoteCandidatesListener = null
        remoteCandidatesNodeName = null
    }

    fun clearWebRtcPayload() {
        lastSentOfferSdp = ""
        lastSentAnswerSdp = ""
        signalRef.child("offer").removeValue()
        signalRef.child("answer").removeValue()
        signalRef.child("callerCandidates").removeValue()
        signalRef.child("calleeCandidates").removeValue()
        signalRef.child("modeSwitch").removeValue()
        signalRef.child("reconnectRequest").removeValue()
        signalRef.child("muteState").removeValue()
        signalRef.child("camState").removeValue()
    }

    fun startSignalingListener(
        myUserId: String,
        onIncomingCall: (caller: String, channel: String, timestamp: Long, callType: String) -> Unit,
        onCallRinging: () -> Unit = {},
        onCallAccepted: () -> Unit,
        onCallConnected: () -> Unit,
        onCallDeclined: () -> Unit = {},
        onCallBusy: () -> Unit = {},
        onCallEnded: () -> Unit
    ) {
        // Detach only the previous call-status listener so active call observers keep running
        signalListener?.let {
            signalRef.removeEventListener(it)
            signalListener = null
        }

        var lastStatus = ""
        var lastTimestamp = 0L

        signalListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) return

                val caller = snapshot.child("caller").getValue(String::class.java) ?: ""
                val receiver = snapshot.child("receiver").getValue(String::class.java) ?: ""
                val channel = snapshot.child("channelName").getValue(String::class.java) ?: ""
                val callType = snapshot.child("callType").getValue(String::class.java) ?: "audio"
                val status = snapshot.child("status").getValue(String::class.java) ?: ""
                val timestamp = snapshot.child("timestamp").getValue(Long::class.java) ?: 0L

                if (status == lastStatus && timestamp == lastTimestamp) return
                lastStatus = status
                lastTimestamp = timestamp

                val ageMs = System.currentTimeMillis() - timestamp
                val isFreshCall = timestamp == 0L || ageMs in -CLOCK_SKEW_TOLERANCE_MS..STALE_CALL_EXPIRY_MS

                when (status) {
                    "calling" -> {
                        if (receiver.equals(myUserId, ignoreCase = true) && isFreshCall) {
                            onIncomingCall(caller, channel, timestamp, callType)
                        }
                    }
                    "ringing" -> {
                        if (caller.equals(myUserId, ignoreCase = true) && isFreshCall) {
                            onCallRinging()
                        }
                    }
                    "accepted" -> {
                        if (caller.equals(myUserId, ignoreCase = true) && isFreshCall) {
                            onCallAccepted()
                        }
                    }
                    "connected" -> {
                        onCallConnected()
                    }
                    "declined" -> {
                        if (caller.equals(myUserId, ignoreCase = true) && isFreshCall) {
                            onCallDeclined()
                        } else {
                            onCallEnded()
                        }
                    }
                    "busy" -> {
                        if (caller.equals(myUserId, ignoreCase = true) && isFreshCall) {
                            onCallBusy()
                        } else {
                            onCallEnded()
                        }
                    }
                    "ended" -> {
                        onCallEnded()
                    }
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }

        signalRef.addValueEventListener(signalListener as ValueEventListener)
    }

    fun stopSignalingListener() {
        stopWebRtcSignaling()
        stopModeSwitchListener()
        stopReconnectListener()
        stopMuteStateListener()
        stopCamStateListener()
        signalListener?.let {
            signalRef.removeEventListener(it)
            signalListener = null
        }
    }

    /**
     * Logs a call entry, keeps max 100 latest call logs in Firestore, and preserves/updates
     * the all-time 'longest_call' record even when regular logs exceed 100 entries.
     */
    fun logCall(timestamp: Long, callerCode: Int, durationSeconds: Int) {
        val docRef = firestore.collection(APP_COLLECTION).document(CALL_LOGS_DOCUMENT)
        val newKey = timestamp.toString()

        docRef.get()
            .addOnSuccessListener { snapshot ->
                val rawData = snapshot?.data ?: emptyMap<String, Any>()

                val regularEntries = mutableMapOf<String, CallLogItem>()
                for ((key, value) in rawData) {
                    if (key == LONGEST_CALL_KEY) continue
                    val ts = key.toLongOrNull() ?: continue
                    val list = value as? List<*> ?: continue
                    val code = (list.getOrNull(0) as? Number)?.toInt() ?: 1
                    val dur = (list.getOrNull(1) as? Number)?.toInt() ?: 0
                    regularEntries[key] = CallLogItem(
                        id = key,
                        timestamp = ts,
                        callerCode = code,
                        durationSeconds = dur
                    )
                }

                regularEntries[newKey] = CallLogItem(
                    id = newKey,
                    timestamp = timestamp,
                    callerCode = callerCode,
                    durationSeconds = durationSeconds
                )

                val storedLongest = parseLongestCall(rawData[LONGEST_CALL_KEY])
                val maxExistingRegular = regularEntries.values
                    .filter { it.durationSeconds > 0 }
                    .maxByOrNull { it.durationSeconds }

                var bestLongest: CallLogItem? = listOfNotNull(storedLongest, maxExistingRegular)
                    .filter { it.durationSeconds > 0 }
                    .maxByOrNull { it.durationSeconds }

                if (durationSeconds > 0 && (bestLongest == null || durationSeconds > bestLongest.durationSeconds)) {
                    bestLongest = CallLogItem(
                        id = LONGEST_CALL_KEY,
                        timestamp = timestamp,
                        callerCode = callerCode,
                        durationSeconds = durationSeconds
                    )
                }

                val trimmedTop100 = regularEntries.values
                    .sortedByDescending { it.timestamp }
                    .take(MAX_CALL_LOGS)

                val finalDocMap = hashMapOf<String, Any>()
                for (item in trimmedTop100) {
                    finalDocMap[item.timestamp.toString()] = listOf(item.callerCode, item.durationSeconds)
                }
                if (bestLongest != null && bestLongest.durationSeconds > 0) {
                    finalDocMap[LONGEST_CALL_KEY] = listOf(
                        bestLongest.timestamp,
                        bestLongest.callerCode,
                        bestLongest.durationSeconds
                    )
                }

                docRef.set(finalDocMap)
            }
            .addOnFailureListener {
                val fallbackData = hashMapOf<String, Any>(
                    newKey to listOf(callerCode, durationSeconds)
                )
                docRef.set(fallbackData, SetOptions.merge())
            }
    }

    fun observeCallLogs(onLogsUpdated: (List<CallLogItem>) -> Unit): ListenerRegistration {
        return observeCallLogsWithLongest { logs, _ ->
            onLogsUpdated(logs)
        }
    }

    fun observeCallLogsWithLongest(
        onLogsUpdated: (logs: List<CallLogItem>, longestCall: CallLogItem?) -> Unit
    ): ListenerRegistration {
        val docRef = firestore.collection(APP_COLLECTION).document(CALL_LOGS_DOCUMENT)
        return docRef.addSnapshotListener { snapshot, _ ->
            if (snapshot == null || !snapshot.exists()) {
                onLogsUpdated(emptyList(), null)
                return@addSnapshotListener
            }

            val rawData = snapshot.data ?: emptyMap<String, Any>()
            val allParsedLogs = rawData.mapNotNull { (key, value) ->
                if (key == LONGEST_CALL_KEY) return@mapNotNull null
                val ts = key.toLongOrNull() ?: return@mapNotNull null
                val arrayList = value as? List<*> ?: return@mapNotNull null
                val callerCode = (arrayList.getOrNull(0) as? Number)?.toInt() ?: 1
                val duration = (arrayList.getOrNull(1) as? Number)?.toInt() ?: 0

                CallLogItem(
                    id = key,
                    timestamp = ts,
                    callerCode = callerCode,
                    durationSeconds = duration
                )
            }.sortedByDescending { it.timestamp }

            val storedLongest = parseLongestCall(rawData[LONGEST_CALL_KEY])
            val maxInList = allParsedLogs
                .filter { it.durationSeconds > 0 }
                .maxByOrNull { it.durationSeconds }

            val effectiveLongest = listOfNotNull(storedLongest, maxInList)
                .filter { it.durationSeconds > 0 }
                .maxByOrNull { it.durationSeconds }

            if (allParsedLogs.size > MAX_CALL_LOGS) {
                val overflowItems = allParsedLogs.drop(MAX_CALL_LOGS)
                val cleanupUpdates = hashMapOf<String, Any>()
                for (oldItem in overflowItems) {
                    cleanupUpdates[oldItem.id] = FieldValue.delete()
                }
                if (effectiveLongest != null && effectiveLongest.durationSeconds > 0) {
                    cleanupUpdates[LONGEST_CALL_KEY] = listOf(
                        effectiveLongest.timestamp,
                        effectiveLongest.callerCode,
                        effectiveLongest.durationSeconds
                    )
                }
                docRef.update(cleanupUpdates)
            }

            onLogsUpdated(allParsedLogs.take(MAX_CALL_LOGS), effectiveLongest)
        }
    }

    private fun parseLongestCall(rawValue: Any?): CallLogItem? {
        val list = rawValue as? List<*> ?: return null
        return when {
            list.size >= 3 -> {
                val ts = (list.getOrNull(0) as? Number)?.toLong() ?: 0L
                val code = (list.getOrNull(1) as? Number)?.toInt() ?: 1
                val dur = (list.getOrNull(2) as? Number)?.toInt() ?: 0
                if (dur > 0) CallLogItem(id = LONGEST_CALL_KEY, timestamp = ts, callerCode = code, durationSeconds = dur) else null
            }
            list.size == 2 -> {
                val ts = (list.getOrNull(0) as? Number)?.toLong() ?: 0L
                val dur = (list.getOrNull(1) as? Number)?.toInt() ?: 0
                if (dur > 0) CallLogItem(id = LONGEST_CALL_KEY, timestamp = ts, callerCode = 1, durationSeconds = dur) else null
            }
            else -> null
        }
    }
}
