package dev.karooext.fuelcoach

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Settings: gut limit, alert size and whether alerts count as eaten. Choices apply
 * at once, mid-ride too; defaults are the safe ones for most riders.
 */
class SettingsActivity : Activity() {
    private val scope = MainScope()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        RiderSettingsStore.init(this)

        bindChoices(listOf(R.id.gut_0, R.id.gut_1, R.id.gut_2), RiderSettings.GUT_LIMIT_CHOICES,
            label = { getString(R.string.settings_gph, it) },
            selected = { it.gutLimitGph }, apply = { s, v -> s.copy(gutLimitGph = v) })
        bindChoices(listOf(R.id.show_0, R.id.show_1), listOf(true, false),
            label = { getString(if (it) R.string.settings_on else R.string.settings_off) },
            selected = { it.showAlerts }, apply = { s, v -> s.copy(showAlerts = v) })
        bindChoices(listOf(R.id.alert_0, R.id.alert_1, R.id.alert_2), RiderSettings.ALERT_SIZE_CHOICES,
            label = { getString(R.string.log_grams, it) },
            selected = { it.alertSizeG }, apply = { s, v -> s.copy(alertSizeG = v) })
        bindChoices(listOf(R.id.count_0, R.id.count_1), listOf(true, false),
            label = { getString(if (it) R.string.settings_on else R.string.settings_off) },
            selected = { it.countAlertsAsEaten }, apply = { s, v -> s.copy(countAlertsAsEaten = v) })

        findViewById<Button>(R.id.reset_button).setOnClickListener { RiderSettingsStore.update { RiderSettings() } }
        findViewById<Button>(R.id.done_button).setOnClickListener { finish() }

        val profile = findViewById<TextView>(R.id.profile_text)
        scope.launch {
            val rider = FuelCoachTracker.running?.current?.value?.rider
            profile.text = if (rider == null) {
                getString(R.string.settings_profile_unknown)
            } else {
                getString(
                    R.string.settings_profile_text,
                    getString(R.string.settings_kg, rider.weightKg.roundToInt()),
                    getString(R.string.settings_w, rider.ftpW.roundToInt()),
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** A row of option buttons; the chosen one is shown selected and follows the store. */
    private fun <T> bindChoices(
        ids: List<Int>,
        values: List<T>,
        label: (T) -> String,
        selected: (RiderSettings) -> T,
        apply: (RiderSettings, T) -> RiderSettings,
    ) {
        val buttons = ids.map { findViewById<Button>(it) }
        buttons.zip(values).forEach { (b, v) ->
            b.text = label(v)
            b.setOnClickListener { RiderSettingsStore.update { apply(it, v) } }
        }
        scope.launch {
            RiderSettingsStore.settings.collect { s ->
                buttons.zip(values).forEach { (b, v) -> b.isSelected = selected(s) == v }
                // Alert size and counting only matter while alerts are shown.
                val alertIds = setOf(R.id.alert_0, R.id.alert_1, R.id.alert_2, R.id.count_0, R.id.count_1)
                if (ids.first() in alertIds) {
                    buttons.forEach {
                        it.isEnabled = s.showAlerts
                        it.alpha = if (s.showAlerts) 1f else 0.4f
                    }
                }
            }
        }
    }
}
