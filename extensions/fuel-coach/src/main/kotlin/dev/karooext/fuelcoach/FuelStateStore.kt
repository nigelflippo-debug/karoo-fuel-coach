package dev.karooext.fuelcoach

import android.content.Context

/**
 * Keeps the current ride's fueling state across process restarts. Android can
 * kill the extension mid-ride, and losing the deficit would mean missed alerts.
 *
 * If the restored state belongs to an earlier ride, the ledger detects that when
 * ride time is lower than the saved time and starts fresh. Saves older than
 * [MAX_AGE_MS] are ignored so an old ride never carries over.
 */
class FuelStateStore(context: Context) {
    private val prefs = context.getSharedPreferences("fuel_state", Context.MODE_PRIVATE)

    fun save(state: FuelState, nowMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_STATE, FuelStateCodec.encode(state))
            .putLong(KEY_SAVED_AT, nowMs)
            .apply()
    }

    fun load(nowMs: Long = System.currentTimeMillis()): FuelState? {
        val savedAt = prefs.getLong(KEY_SAVED_AT, 0)
        if (nowMs - savedAt > MAX_AGE_MS) return null
        return prefs.getString(KEY_STATE, null)?.let(FuelStateCodec::decode)
    }

    companion object {
        private const val KEY_STATE = "state"
        private const val KEY_SAVED_AT = "saved_at"
        const val MAX_AGE_MS = 12 * 60 * 60_000L
    }
}
