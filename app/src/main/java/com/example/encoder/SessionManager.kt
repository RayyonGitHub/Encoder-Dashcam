package com.example.encoder

import android.content.Context

class SessionManager(context: Context) {
    private val prefs = context.getSharedPreferences("session_prefs", Context.MODE_PRIVATE)

    fun startRun(runId: String, ttlMs: Long) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putString("run_id", runId)
            .putLong("run_started_at_ms", now)
            .putLong("expires_at_ms", now + ttlMs)
            .apply()
    }

    fun getRunId(): String? = prefs.getString("run_id", null)
    fun getExpiresAtMs(): Long = prefs.getLong("expires_at_ms", 0L)

    fun isExpired(nowMs: Long = System.currentTimeMillis()): Boolean {
        val exp = getExpiresAtMs()
        return exp != 0L && nowMs > exp
    }

    fun clear() {
        prefs.edit().clear().apply()
    }
}
