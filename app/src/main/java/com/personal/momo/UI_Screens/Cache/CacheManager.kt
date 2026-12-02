package com.personal.momo.Cache

import android.content.Context
import android.content.SharedPreferences
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.personal.momo.SecurityConfig
import com.personal.momo.UI_Screens.Calendar.MomoEvent
import com.personal.momo.UI_Screens.Chat.Companion.CompanionSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date
import java.util.Locale

object CacheManager {

    data class UserLocationInfo(
        val name: String = "",
        val latitude: Double? = null,
        val longitude: Double? = null,
        val accuracy: Float? = null,
        val timestamp: Long? = null
    )

    data class TrackerState(
        val partnerInfo: UserLocationInfo = UserLocationInfo(),
        val selfInfo: UserLocationInfo = UserLocationInfo(),
        val distanceMeters: Int? = null
    )

    private const val PREFS_NAME = "momo_local_cache"
    private const val KEY_AVATAR_URL = "cached_avatar_url"
    private const val KEY_PERIOD_DATES = "cached_period_dates"
    private const val KEY_EVENTS = "cached_events"
    private const val KEY_SECURITY_LOCK = "cached_security_lock"
    private const val KEY_FINDER_ENABLED = "cached_finder_enabled"
    private const val KEY_TYM = "cached_tym"
    private const val KEY_APP_USER_ID = "cached_app_user_id"
    private const val KEY_VERIFIED_DEVICE_HASH = "cached_verified_device_hash"

    private var prefs: SharedPreferences? = null
    private var homeConfigListener: ListenerRegistration? = null
    private var rawFinderActiveMap: Map<*, *>? = null

    // [COMPANION] In-memory override for Guest identity (zero disk persistence)
    @Volatile
    private var guestUserIdOverride: String? = null

    private val _avatarUrlFlow = MutableStateFlow<String?>(null)
    val avatarUrlFlow: StateFlow<String?> = _avatarUrlFlow.asStateFlow()

    private val _periodDatesFlow = MutableStateFlow<List<LocalDate>>(emptyList())
    val periodDatesFlow: StateFlow<List<LocalDate>> = _periodDatesFlow.asStateFlow()

    private val _eventsFlow = MutableStateFlow<List<MomoEvent>>(emptyList())
    val eventsFlow: StateFlow<List<MomoEvent>> = _eventsFlow.asStateFlow()

    private val _securityLockFlow = MutableStateFlow(false)
    val securityLockFlow: StateFlow<Boolean> = _securityLockFlow.asStateFlow()

    private val _finderEnabledFlow = MutableStateFlow(true)
    val finderEnabledFlow: StateFlow<Boolean> = _finderEnabledFlow.asStateFlow()

    private val _partnerFinderActiveFlow = MutableStateFlow(true)
    val partnerFinderActiveFlow: StateFlow<Boolean> = _partnerFinderActiveFlow.asStateFlow()

    private val _tymFlow = MutableStateFlow<Long?>(null)
    val tymFlow: StateFlow<Long?> = _tymFlow.asStateFlow()

    private val _appUserIdFlow = MutableStateFlow("Kanu")
    val appUserIdFlow: StateFlow<String> = _appUserIdFlow.asStateFlow()

    private val _trackerStateFlow = MutableStateFlow(TrackerState())
    val trackerStateFlow: StateFlow<TrackerState> = _trackerStateFlow.asStateFlow()

    // [COMPANION] Set or clear Guest user ID in RAM only
    fun setGuestUserIdInMemory(userId: String?) {
        guestUserIdOverride = userId?.takeIf { it.isNotBlank() }
        if (!userId.isNullOrBlank()) {
            _appUserIdFlow.value = userId
        } else if (CompanionSessionStore.isGuestMode) {
            _appUserIdFlow.value = "Kanu"
        }
    }

    fun updateTrackerState(state: TrackerState) {
        _trackerStateFlow.value = state
    }

    fun getVerifiedDeviceHash(context: Context): String? {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        return prefs?.getString(KEY_VERIFIED_DEVICE_HASH, null)
    }

    fun setVerifiedDeviceHash(context: Context, hash: String?) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        if (hash.isNullOrBlank()) {
            prefs?.edit()?.remove(KEY_VERIFIED_DEVICE_HASH)?.commit()
        } else {
            prefs?.edit()?.putString(KEY_VERIFIED_DEVICE_HASH, hash)?.commit()
        }
    }

    fun init(context: Context) {
        // [COMPANION] Guest mode never initializes Firestore sync
        if (CompanionSessionStore.isGuestMode) return
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        loadLocalCache()
        syncFromFirestore()
        startHomeConfigRealtimeSync()
    }

    private fun loadLocalCache() {
        val p = prefs ?: return

        // 1. Instant Synchronous Load: Avatar
        val cachedUrl = p.getString(KEY_AVATAR_URL, null)
        _avatarUrlFlow.value = cachedUrl

        // 2. Instant Synchronous Load: Period Dates
        val cachedDatesString = p.getString(KEY_PERIOD_DATES, null)
        if (!cachedDatesString.isNullOrBlank()) {
            val parsedDates = cachedDatesString.split(",")
                .mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }
                .sorted()
            _periodDatesFlow.value = parsedDates
        }

        // 3. Instant Synchronous Load: Events
        val cachedEventsString = p.getString(KEY_EVENTS, null)
        if (!cachedEventsString.isNullOrBlank()) {
            try {
                val jsonArray = JSONArray(cachedEventsString)
                val list = ArrayList<MomoEvent>(jsonArray.length())
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    list.add(
                        MomoEvent(
                            id = obj.optString("id"),
                            title = obj.optString("title"),
                            description = obj.optString("description"),
                            date = LocalDate.parse(obj.optString("date")),
                            epochMillis = obj.optLong("epochMillis"),
                            isSpecial = obj.optBoolean("isSpecial", false)
                        )
                    )
                }
                _eventsFlow.value = list.sortedBy { it.date }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // 4. Instant Synchronous Load: Security Lock
        _securityLockFlow.value = p.getBoolean(KEY_SECURITY_LOCK, false)

        // 5. Instant Synchronous Load: Finder Enabled (Defaults to true)
        _finderEnabledFlow.value = p.getBoolean(KEY_FINDER_ENABLED, true)

        // 6. Instant Synchronous Load: Dynamic Tym
        if (p.contains(KEY_TYM)) {
            _tymFlow.value = p.getLong(KEY_TYM, 0L)
        }

        // 7. Instant Synchronous Load: App User ID
        _appUserIdFlow.value = p.getString(KEY_APP_USER_ID, "Kanu") ?: "Kanu"
    }

    fun isSecurityLockEnabled(context: Context): Boolean {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        return prefs?.getBoolean(KEY_SECURITY_LOCK, false) ?: false
    }

    fun setSecurityLockEnabled(context: Context, enabled: Boolean) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        prefs?.edit()?.putBoolean(KEY_SECURITY_LOCK, enabled)?.apply()
        _securityLockFlow.value = enabled
    }

    fun isFinderEnabled(context: Context): Boolean {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        return prefs?.getBoolean(KEY_FINDER_ENABLED, true) ?: true
    }

    fun setFinderEnabled(context: Context, enabled: Boolean) {
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        prefs?.edit()?.putBoolean(KEY_FINDER_ENABLED, enabled)?.apply()
        _finderEnabledFlow.value = enabled
        updateMyFinderActiveInFirestore(enabled)
    }

    fun getAppUserId(context: Context): String {
        // [COMPANION] Return in-memory Host identity while in Guest mode
        if (CompanionSessionStore.isGuestMode) {
            return guestUserIdOverride ?: _appUserIdFlow.value
        }
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        val storedUserId = prefs?.getString(KEY_APP_USER_ID, "Kanu") ?: "Kanu"
        if (_appUserIdFlow.value != storedUserId) {
            _appUserIdFlow.value = storedUserId
        }
        return storedUserId
    }

    fun setAppUserId(context: Context, userId: String) {
        if (CompanionSessionStore.isGuestMode) return
        if (prefs == null) {
            prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }
        prefs?.edit()?.putString(KEY_APP_USER_ID, userId)?.apply()
        _appUserIdFlow.value = userId
        updatePartnerFinderStatus()
    }

    fun updateTym(newTym: Long) {
        if (CompanionSessionStore.isGuestMode) return
        saveTym(newTym)

        ensureAuth {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirebaseFirestore.getInstance()
                    val docRef = db.collection("App").document("home_config")

                    docRef.set(
                        mapOf("tym" to newTym),
                        SetOptions.merge()
                    ).addOnSuccessListener {
                        syncFromFirestore()
                    }.addOnFailureListener { e ->
                        e.printStackTrace()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    private fun ensureAuth(onReady: () -> Unit) {
        if (CompanionSessionStore.isGuestMode) return
        val auth = FirebaseAuth.getInstance()
        if (auth.currentUser != null) {
            onReady()
        } else {
            if (SecurityConfig.AUTH_EMAIL.isNotBlank() && SecurityConfig.AUTH_PASS.isNotBlank()) {
                auth.signInWithEmailAndPassword(SecurityConfig.AUTH_EMAIL, SecurityConfig.AUTH_PASS)
                    .addOnSuccessListener {
                        onReady()
                    }
                    .addOnFailureListener { e ->
                        e.printStackTrace()
                    }
            } else {
                onReady()
            }
        }
    }

    fun addPeriodDate(date: LocalDate) {
        if (CompanionSessionStore.isGuestMode) return
        val updatedDates = (_periodDatesFlow.value + date).distinct().sorted()
        savePeriodDates(updatedDates)

        ensureAuth {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirebaseFirestore.getInstance()
                    val yearDocId = date.year.toString()

                    val instant = date.atStartOfDay(ZoneId.systemDefault()).toInstant()
                    val timestamp = Timestamp(Date.from(instant))

                    val docRef = db.collection("ApyBday").document(yearDocId)
                    docRef.set(
                        mapOf("peri_date" to FieldValue.arrayUnion(timestamp)),
                        SetOptions.merge()
                    ).addOnSuccessListener {
                        syncFromFirestore()
                    }.addOnFailureListener { e ->
                        e.printStackTrace()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun addEvent(event: MomoEvent) {
        if (CompanionSessionStore.isGuestMode) return
        val updatedEvents = (_eventsFlow.value.filterNot { it.id == event.id } + event).sortedBy { it.date }
        saveEvents(updatedEvents)

        ensureAuth {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = FirebaseFirestore.getInstance()
                    val yearDocId = event.date.year.toString()
                    val docRef = db.collection("Events").document(yearDocId)

                    docRef.get().addOnSuccessListener { snapshot ->
                        val nextIndex = if (snapshot != null && snapshot.exists()) {
                            val keys = snapshot.data?.keys ?: emptySet()
                            val numericKeys = keys.mapNotNull { it.toIntOrNull() }
                            val maxKey = numericKeys.maxOrNull() ?: 0
                            maxKey + 1
                        } else {
                            1
                        }

                        val fieldKey = String.format(Locale.ENGLISH, "%03d", nextIndex)
                        val instant = event.date.atStartOfDay(ZoneId.systemDefault()).toInstant()
                        val timestamp = Timestamp(Date.from(instant))

                        val eventPayload = listOf(
                            event.title,
                            event.description,
                            timestamp,
                            event.isSpecial
                        )

                        docRef.set(
                            mapOf(fieldKey to eventPayload),
                            SetOptions.merge()
                        ).addOnSuccessListener {
                            syncFromFirestore()
                        }.addOnFailureListener { e ->
                            e.printStackTrace()
                        }
                    }.addOnFailureListener { e ->
                        e.printStackTrace()
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    private fun startHomeConfigRealtimeSync() {
        if (CompanionSessionStore.isGuestMode) return
        if (homeConfigListener != null) return
        ensureAuth {
            val db = FirebaseFirestore.getInstance()
            homeConfigListener = db.collection("App")
                .document("home_config")
                .addSnapshotListener { document, error ->
                    if (error != null || document == null || !document.exists()) return@addSnapshotListener

                    val rawUrl = document.getString("ic_avt")
                    if (!rawUrl.isNullOrBlank()) {
                        val directUrl = resolveDriveUrl(rawUrl)
                        if (directUrl != _avatarUrlFlow.value) {
                            saveAvatarUrl(directUrl)
                        }
                    }

                    val remoteTym = document.getLong("tym")
                    if (remoteTym != null && remoteTym != _tymFlow.value) {
                        saveTym(remoteTym)
                    }

                    val finderMap = document.get("finder_active") as? Map<*, *>
                    if (finderMap != null) {
                        rawFinderActiveMap = finderMap
                        updatePartnerFinderStatus()
                    }
                }
        }
    }

    private fun updatePartnerFinderStatus() {
        val map = rawFinderActiveMap ?: return
        val currentUserId = _appUserIdFlow.value
        val isKanu = currentUserId.equals("Kanu", ignoreCase = true)
        val partnerKey = if (isKanu) "momo" else "kanu"
        val partnerActive = (map[partnerKey] as? Boolean) ?: true
        _partnerFinderActiveFlow.value = partnerActive
    }

    private fun updateMyFinderActiveInFirestore(enabled: Boolean) {
        if (CompanionSessionStore.isGuestMode) return
        ensureAuth {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val currentUserId = _appUserIdFlow.value
                    val userKey = if (currentUserId.equals("Kanu", ignoreCase = true)) "kanu" else "momo"
                    val db = FirebaseFirestore.getInstance()
                    db.collection("App").document("home_config")
                        .update("finder_active.$userKey", enabled)
                        .addOnFailureListener {
                            db.collection("App").document("home_config")
                                .set(
                                    mapOf("finder_active" to mapOf(userKey to enabled)),
                                    SetOptions.merge()
                                )
                        }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    fun syncFromFirestore() {
        if (CompanionSessionStore.isGuestMode) return
        ensureAuth {
            CoroutineScope(Dispatchers.IO).launch {
                val db = FirebaseFirestore.getInstance()

                try {
                    db.collection("ApyBday")
                        .get()
                        .addOnSuccessListener { querySnapshot ->
                            if (querySnapshot != null && !querySnapshot.isEmpty) {
                                val zoneId = ZoneId.systemDefault()
                                val collectedDates = mutableSetOf<LocalDate>()

                                for (document in querySnapshot.documents) {
                                    val rawTimestamps = document.get("peri_date") as? List<*>
                                    rawTimestamps?.forEach { item ->
                                        if (item is Timestamp) {
                                            val localDate = item.toDate()
                                                .toInstant()
                                                .atZone(zoneId)
                                                .toLocalDate()
                                            collectedDates.add(localDate)
                                        }
                                    }
                                }

                                val sortedDates = collectedDates.sorted()
                                if (sortedDates != _periodDatesFlow.value) {
                                    savePeriodDates(sortedDates)
                                }
                            }
                        }
                        .addOnFailureListener {}
                } catch (e: Exception) {}

                try {
                    db.collection("Events")
                        .get()
                        .addOnSuccessListener { querySnapshot ->
                            if (querySnapshot != null && !querySnapshot.isEmpty) {
                                val zoneId = ZoneId.systemDefault()
                                val collectedEvents = mutableListOf<MomoEvent>()

                                for (document in querySnapshot.documents) {
                                    val docId = document.id
                                    val data = document.data ?: continue

                                    for ((key, value) in data) {
                                        val array = value as? List<*> ?: continue
                                        if (array.size >= 3) {
                                            val title = array.getOrNull(0) as? String ?: ""
                                            val description = array.getOrNull(1) as? String ?: ""
                                            val timestamp = array.getOrNull(2) as? Timestamp ?: continue
                                            val isSpecial = (array.getOrNull(3) as? Boolean) ?: false

                                            val localDate = timestamp.toDate()
                                                .toInstant()
                                                .atZone(zoneId)
                                                .toLocalDate()
                                            val epochMillis = timestamp.toDate().time

                                            collectedEvents.add(
                                                MomoEvent(
                                                    id = "${docId}_$key",
                                                    title = title,
                                                    description = description,
                                                    date = localDate,
                                                    epochMillis = epochMillis,
                                                    isSpecial = isSpecial
                                                )
                                            )
                                        }
                                    }
                                }

                                val sortedEvents = collectedEvents.sortedBy { it.date }
                                if (sortedEvents != _eventsFlow.value) {
                                    saveEvents(sortedEvents)
                                }
                            }
                        }
                        .addOnFailureListener {}
                } catch (e: Exception) {}
            }
        }
    }

    private fun saveAvatarUrl(url: String) {
        prefs?.edit()?.putString(KEY_AVATAR_URL, url)?.apply()
        _avatarUrlFlow.value = url
    }

    private fun savePeriodDates(dates: List<LocalDate>) {
        val serializedString = dates.joinToString(",") { it.toString() }
        prefs?.edit()?.putString(KEY_PERIOD_DATES, serializedString)?.apply()
        _periodDatesFlow.value = dates
    }

    private fun saveEvents(events: List<MomoEvent>) {
        try {
            val jsonArray = JSONArray()
            for (event in events) {
                val obj = JSONObject()
                obj.put("id", event.id)
                obj.put("title", event.title)
                obj.put("description", event.description)
                obj.put("date", event.date.toString())
                obj.put("epochMillis", event.epochMillis)
                obj.put("isSpecial", event.isSpecial)
                jsonArray.put(obj)
            }
            prefs?.edit()?.putString(KEY_EVENTS, jsonArray.toString())?.apply()
            _eventsFlow.value = events
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun saveTym(tym: Long) {
        prefs?.edit()?.putLong(KEY_TYM, tym)?.apply()
        _tymFlow.value = tym
    }

    private fun resolveDriveUrl(url: String): String {
        val driveRegex = Regex("drive\\.google\\.com/file/d/([a-zA-Z0-9_-]+)")
        val match = driveRegex.find(url)
        return if (match != null) {
            val fileId = match.groupValues[1]
            "https://lh3.googleusercontent.com/d/$fileId"
        } else {
            url.trim()
        }
    }
}
