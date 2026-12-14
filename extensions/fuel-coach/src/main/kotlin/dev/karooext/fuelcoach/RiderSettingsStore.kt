package dev.karooext.fuelcoach

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The rider's settings, kept in SharedPreferences and shared in-process between the
 * Settings screen and the extension service, which applies changes immediately.
 */
object RiderSettingsStore {
    private const val PREFS = "fuel_settings"
    private const val KEY_GUT = "gut_limit_gph"
    private const val KEY_ALERT = "alert_size_g"
    private const val KEY_COUNT = "count_alerts_as_eaten"
    private const val KEY_SHOW = "show_alerts"

    private var appContext: Context? = null
    private val _settings = MutableStateFlow(RiderSettings())
    val settings: StateFlow<RiderSettings> = _settings.asStateFlow()

    @Synchronized
    fun init(context: Context) {
        if (appContext != null) return
        appContext = context.applicationContext
        val p = prefs()
        val d = RiderSettings()
        _settings.value = RiderSettings(
            gutLimitGph = p.getInt(KEY_GUT, d.gutLimitGph),
            alertSizeG = p.getInt(KEY_ALERT, d.alertSizeG),
            showAlerts = p.getBoolean(KEY_SHOW, d.showAlerts),
            countAlertsAsEaten = p.getBoolean(KEY_COUNT, d.countAlertsAsEaten),
        ).sanitized()
    }

    @Synchronized
    fun update(transform: (RiderSettings) -> RiderSettings) {
        val next = transform(_settings.value).sanitized()
        _settings.value = next
        prefs().edit()
            .putInt(KEY_GUT, next.gutLimitGph)
            .putInt(KEY_ALERT, next.alertSizeG)
            .putBoolean(KEY_SHOW, next.showAlerts)
            .putBoolean(KEY_COUNT, next.countAlertsAsEaten)
            .apply()
    }

    private fun prefs() = checkNotNull(appContext) { "RiderSettingsStore.init not called" }
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
