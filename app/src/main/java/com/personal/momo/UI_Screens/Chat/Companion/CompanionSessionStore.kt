package com.personal.momo.UI_Screens.Chat.Companion

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CompanionSessionRecord(
    val token: String,
    val guestDeviceHash: String,
    val expiresAt: Long
)

object CompanionSessionStore {
    private const val PREFS_NAME = "momo_companion_session_prefs"
    private const val KEY_GUEST_TOKEN = "guest_session_token"
    private const val KEY_GUEST_EXPIRES_AT = "guest_session_expires_at"
    private const val KEY_HOST_TOKEN = "host_bound_token"
    private const val KEY_HOST_GUEST_HASH = "host_bound_guest_hash"
    private const val KEY_HOST_EXPIRES_AT = "host_bound_expires_at"

    const val SESSION_DURATION_MILLIS: Long = 5L * 24L * 60L * 60L * 1000L

    @Volatile
    var isGuestMode: Boolean = false
        private set

    private val _isGuestModeFlow = MutableStateFlow(false)
    val isGuestModeFlow: StateFlow<Boolean> = _isGuestModeFlow.asStateFlow()

    fun enterGuestMode() {
        isGuestMode = true
        _isGuestModeFlow.value = true
    }

    fun exitGuestMode() {
        isGuestMode = false
        _isGuestModeFlow.value = false
    }

    fun saveGuestSession(context: Context, token: String, expiresAt: Long) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_GUEST_TOKEN, token)
            .putLong(KEY_GUEST_EXPIRES_AT, expiresAt)
            .commit()
    }

    fun getGuestSession(context: Context): Pair<String, Long>? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_GUEST_TOKEN, null)?.trim().orEmpty()
        val expiresAt = prefs.getLong(KEY_GUEST_EXPIRES_AT, 0L)
        if (token.isEmpty() || expiresAt <= System.currentTimeMillis()) {
            if (token.isNotEmpty() || expiresAt > 0L) {
                clearGuestSession(context)
            }
            return null
        }
        return token to expiresAt
    }

    fun hasValidGuestSession(context: Context): Boolean {
        return getGuestSession(context) != null
    }

    fun clearGuestSession(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(KEY_GUEST_TOKEN)
            .remove(KEY_GUEST_EXPIRES_AT)
            .commit()
    }

    fun saveHostSession(context: Context, token: String, guestDeviceHash: String, expiresAt: Long) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_HOST_TOKEN, token)
            .putString(KEY_HOST_GUEST_HASH, guestDeviceHash.lowercase())
            .putLong(KEY_HOST_EXPIRES_AT, expiresAt)
            .commit()
    }

    fun getHostSession(context: Context): CompanionSessionRecord? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_HOST_TOKEN, null)?.trim().orEmpty()
        val hash = prefs.getString(KEY_HOST_GUEST_HASH, null)?.trim()?.lowercase().orEmpty()
        val expiresAt = prefs.getLong(KEY_HOST_EXPIRES_AT, 0L)
        if (token.isEmpty() || hash.isEmpty() || expiresAt <= System.currentTimeMillis()) {
            if (token.isNotEmpty() || hash.isNotEmpty() || expiresAt > 0L) {
                clearHostSession(context)
            }
            return null
        }
        return CompanionSessionRecord(
            token = token,
            guestDeviceHash = hash,
            expiresAt = expiresAt
        )
    }

    fun hasActiveHostSession(context: Context): Boolean {
        return getHostSession(context) != null
    }

    fun clearHostSession(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(KEY_HOST_TOKEN)
            .remove(KEY_HOST_GUEST_HASH)
            .remove(KEY_HOST_EXPIRES_AT)
            .commit()
    }
}
