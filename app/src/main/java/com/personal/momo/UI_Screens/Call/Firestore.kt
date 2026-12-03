package com.personal.momo.UI_Screens.Call

import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions

data class CallLogItem(
    val id: String = "",
    val timestamp: Long = 0L,
    val callerCode: Int = 1, // 1: Kanu, 2: Momo
    val durationSeconds: Int = 0 // 0 = Missed/Declined
)

/**
 * Hybrid Signaling & Logging Architecture:
 * - Realtime Database (RTDB): Dedicated WebSocket for instant calling state handshakes,
 *   bidirectional WebRTC SDP/ICE renegotiation, and live Voice <-> Video switch negotiation.
 * - Firestore: Document 'App/call_logs' storing call records as timestamp -> [callerCode, durationSeconds].
 */
object FirestoreCallService {
    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val rtdb: FirebaseDatabase by lazy { FirebaseDatabase.getInstance() }

    private val signalRef by lazy { rtdb.getReference("calls/current_call") }
    private var signalListener: ValueEventListener? = null

    private var offerListener: ValueEventListener? = null
    private var answerListener: ValueEventListener? = null
    private var remoteCandidatesListener: ChildEventListener? = null
    private var remoteCandidatesNodeName: String? = null
    private var modeSwitchListener: ValueEventListener? = null

    private var lastSentOfferSdp: String = ""
    private var lastSentAnswerSdp: String = ""

    private const val APP_COLLECTION = "App"
    private const val CALL_LOGS_DOCUMENT = "call_logs"
    private const val STALE_CALL_EXPIRY_MS = 60_000L
    private const val CLOCK_SKEW_TOLERANCE_MS = 120_000L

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
        if (status == "ended") {
            clearWebRtcPayload()
        }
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

                val dedupKey = "$requester\vert{}$targetMode|$status\vert{}$ts"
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
    }

    fun startSignalingListener(
        myUserId: String,
        onIncomingCall: (caller: String, channel: String, timestamp: Long, callType: String) -> Unit,
        onCallAccepted: () -> Unit,
        onCallConnected: () -> Unit,
        onCallEnded: () -> Unit
    ) {
        stopSignalingListener()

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

                when (status) {
                    "calling" -> {
                        val ageMs = System.currentTimeMillis() - timestamp
                        val isFreshCall = timestamp == 0L || ageMs in -CLOCK_SKEW_TOLERANCE_MS..STALE_CALL_EXPIRY_MS
                        if (receiver.equals(myUserId, ignoreCase = true) && isFreshCall) {
                            onIncomingCall(caller, channel, timestamp, callType)
                        }
                    }
                    "accepted" -> {
                        if (caller.equals(myUserId, ignoreCase = true)) {
                            onCallAccepted()
                        }
                    }
                    "connected" -> {
                        onCallConnected()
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
        signalListener?.let {
            signalRef.removeEventListener(it)
            signalListener = null
        }
    }

    fun logCall(timestamp: Long, callerCode: Int, durationSeconds: Int) {
        val key = timestamp.toString()
        val entryData = mapOf(
            key to listOf(callerCode, durationSeconds)
        )

        firestore.collection(APP_COLLECTION)
            .document(CALL_LOGS_DOCUMENT)
            .set(entryData, SetOptions.merge())
    }

    fun observeCallLogs(onLogsUpdated: (List<CallLogItem>) -> Unit): ListenerRegistration {
        return firestore.collection(APP_COLLECTION)
            .document(CALL_LOGS_DOCUMENT)
            .addSnapshotListener { snapshot, _ ->
                if (snapshot == null || !snapshot.exists()) {
                    onLogsUpdated(emptyList())
                    return@addSnapshotListener
                }

                val rawData = snapshot.data ?: emptyMap<String, Any>()
                val parsedLogs = rawData.mapNotNull { (key, value) ->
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

                onLogsUpdated(parsedLogs)
            }
    }
}
