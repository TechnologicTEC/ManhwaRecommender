package com.manhwarec.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class LastCheck(val at: Long, val message: String, val ok: Boolean)

/** Small settings and status values. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _lastCheck = MutableStateFlow(readLastCheck())
    val lastCheck: StateFlow<LastCheck?> = _lastCheck

    fun recordCheck(at: Long, message: String, ok: Boolean) {
        sp.edit().putLong("check_at", at).putString("check_message", message).putBoolean("check_ok", ok).apply()
        _lastCheck.value = LastCheck(at, message, ok)
    }

    private fun readLastCheck(): LastCheck? {
        val at = sp.getLong("check_at", 0)
        if (at == 0L) return null
        return LastCheck(at, sp.getString("check_message", "") ?: "", sp.getBoolean("check_ok", true))
    }
}
