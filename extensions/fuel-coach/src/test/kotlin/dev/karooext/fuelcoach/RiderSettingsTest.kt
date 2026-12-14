package dev.karooext.fuelcoach

import org.junit.Assert.assertEquals
import org.junit.Test

class RiderSettingsTest {
    @Test
    fun defaultsAreTheSafeOnes() {
        val d = RiderSettings()
        assertEquals(60, d.gutLimitGph)
        assertEquals(30, d.alertSizeG)
        assertEquals(true, d.countAlertsAsEaten)
        // a fresh install's model agrees with the settings defaults
        assertEquals(FuelConfig().with(d), FuelConfig())
    }

    @Test
    fun choicesMapOntoTheModel() {
        val c = FuelConfig().with(RiderSettings(gutLimitGph = 120, alertSizeG = 40, countAlertsAsEaten = false))
        assertEquals(120.0, c.gutLimitGph, 0.0)
        assertEquals(40.0, c.alertAtG, 0.0)
        assertEquals(55.0, c.maxDoseG, 0.0)
        assertEquals(false, c.logDoseOnAlert)
        // model constants are untouched
        assertEquals(FuelConfig().replaceShare, c.replaceShare, 0.0)
    }

    @Test
    fun unknownValuesFallBackToDefaults() {
        val s = RiderSettings(gutLimitGph = 75, alertSizeG = 1000).sanitized()
        assertEquals(RiderSettings.DEFAULT_GUT_LIMIT_GPH, s.gutLimitGph)
        assertEquals(RiderSettings.DEFAULT_ALERT_SIZE_G, s.alertSizeG)
    }

    @Test
    fun alertsOffMeansNothingIsCounted() {
        val c = FuelConfig().with(RiderSettings(showAlerts = false, countAlertsAsEaten = true))
        assertEquals(false, c.alertsEnabled)
        assertEquals(false, c.logDoseOnAlert)
    }
}
