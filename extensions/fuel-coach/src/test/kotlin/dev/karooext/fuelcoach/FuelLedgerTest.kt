package dev.karooext.fuelcoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelLedgerTest {
    private val testRider = Rider(
        ftpW = 250.0,
        restingHr = 50,
        maxHr = 190,
        weightKg = 75.0,
    )
    // Most tests log intake explicitly; the auto-log behaviour has its own tests below.
    // The model tests were written for a 90 g/h gut limit (the app default is 60).
    private val config = FuelConfig(gutLimitGph = 90.0, logDoseOnAlert = false, fuelFromMs = 0)

    private fun ledger() = FuelLedger(config).apply { setRider(testRider) }

    /** Ticks once per second over [fromS, toS]. Returns (second, alert) for each alert. */
    private fun FuelLedger.ride(fromS: Int, toS: Int, powerW: Double?, hrBpm: Double? = null): List<Pair<Int, FuelAlert>> =
        (fromS..toS).mapNotNull { s -> tick(s * 1000L, powerW, hrBpm)?.let { s to it } }

    @Test
    fun firstTickOnlyAnchors() {
        val l = ledger()
        assertNull(l.tick(5_000, 200.0, null))
        assertEquals(0.0, l.state.burnedG, 0.0)
        assertEquals(5_000L, l.state.elapsedMs)
    }

    @Test
    fun nothingHappensUntilRiderProfileKnown() {
        val l = FuelLedger(config)
        l.ride(0, 100, 200.0)
        assertNull(l.state.elapsedMs)
    }

    @Test
    fun accumulatesBurnAtSteadyPower() {
        val l = ledger()
        l.ride(0, 3600, 200.0)
        val gph = CarbModel.carbGramsPerHour(200.0, 250.0, config.grossEfficiency)
        assertEquals(gph, l.state.burnedG, 0.01)
        // smoothed rate converges on the instantaneous rate (6 time constants)
        assertEquals(gph, l.state.burnRateGph, 0.5)
        // 70% of ~137 g/h exceeds the gut limit, so the target is capped
        assertEquals(90.0, l.targetRateGph(), 1e-9)
    }

    @Test
    fun alertsWhenBehindThenRepeatsEveryTenMinutes() {
        val l = ledger()
        val alerts = l.ride(0, 3600, 200.0)
        assertTrue("expected alerts", alerts.isNotEmpty())
        val (firstS, first) = alerts.first()
        // smoothed rate ramps from zero, so the first alert comes after a grace period
        assertTrue("first alert at ${firstS}s", firstS > 15 * 60)
        assertEquals(30, first.doseG)
        // nothing logged: repeats exactly every realert interval, never sooner
        alerts.zipWithNext().forEach { (a, b) -> assertEquals(600, b.first - a.first) }
        alerts.forEach { (_, alert) ->
            assertTrue(alert.doseG in 30..45)
            assertEquals(0, alert.doseG % 5)
        }
    }

    @Test
    fun eatingClearsDeficitAndDelaysNextAlert() {
        val l = ledger()
        val first = l.ride(0, 3600, 200.0).first().first
        val l2 = ledger()
        l2.ride(0, first, 200.0)
        l2.logIntake(40.0)
        assertTrue(l2.state.deficitG < 0)
        // at 90 g/h, 30 g more deficit takes ~20 min to build again
        val next = l2.ride(first + 1, first + 3600, 200.0).first().first
        assertTrue("next alert ${next - first}s after eating", next - first > 15 * 60)
    }

    @Test
    fun deficitIsCappedWhenAlertsAreIgnored() {
        val l = ledger()
        l.ride(0, 4 * 3600, 300.0)
        assertEquals(config.maxDeficitG, l.state.deficitG, 1e-9)
    }

    @Test
    fun intakeAndUndo() {
        val l = ledger()
        l.ride(0, 10, 200.0)
        val before = l.state.deficitG
        l.logIntake(20.0)
        assertEquals(20.0, l.state.eatenG, 0.0)
        assertEquals(before - 20.0, l.state.deficitG, 1e-9)
        assertEquals(20.0, l.undoLastIntake()!!, 0.0)
        assertEquals(0.0, l.state.eatenG, 0.0)
        assertEquals(before, l.state.deficitG, 1e-9)
        assertNull(l.undoLastIntake())
    }

    @Test
    fun surplusIsCapped() {
        val l = ledger()
        l.logIntake(200.0)
        assertEquals(-config.maxSurplusG, l.state.deficitG, 0.0)
        assertEquals(200.0, l.state.eatenG, 0.0)
    }

    @Test
    fun fallsBackToHeartRateWithoutPower() {
        val l = ledger()
        l.ride(0, 3600, powerW = null, hrBpm = 150.0)
        val equivW = CarbModel.powerEquivalentOfHr(150.0, 50, 190, 250.0, config.hrrAtFtp)!!
        assertEquals(CarbModel.carbGramsPerHour(equivW, 250.0, config.grossEfficiency), l.state.burnedG, 0.01)
    }

    @Test
    fun noSensorsKeepsLastRateButBurnsNothing() {
        val l = ledger()
        l.ride(0, 1200, 200.0)
        val burned = l.state.burnedG
        val rate = l.state.burnRateGph
        val deficit = l.state.deficitG
        l.ride(1201, 1300, null, null)
        assertEquals(burned, l.state.burnedG, 0.0)
        assertEquals(rate, l.state.burnRateGph, 0.0)
        assertTrue(l.state.deficitG > deficit)
    }

    @Test
    fun rideTimeGoingBackwardsStartsANewRide() {
        val l = ledger()
        l.ride(0, 1800, 200.0)
        l.logIntake(20.0)
        l.tick(1_000, 200.0, null)
        assertEquals(0.0, l.state.burnedG, 0.0)
        assertEquals(0.0, l.state.eatenG, 0.0)
        assertEquals(1_000L, l.state.elapsedMs)
    }

    @Test
    fun longGapsAreCapped() {
        val l = ledger()
        l.tick(0, 200.0, null)
        l.tick(60_000, 200.0, null)
        val gph = CarbModel.carbGramsPerHour(200.0, 250.0, config.grossEfficiency)
        assertEquals(gph * FuelLedger.MAX_STEP_MS / 3_600_000.0, l.state.burnedG, 1e-9)
    }

    @Test
    fun restoreResumesSavedRide() {
        val l = ledger()
        l.ride(0, 600, 200.0)
        val saved = l.state
        val restarted = ledger()
        restarted.restore(saved)
        restarted.tick(601_000, 200.0, null)
        assertTrue(restarted.state.burnedG > saved.burnedG)
    }

    @Test
    fun alertDoseCountsAsEatenWhenAutoLogOn() {
        val l = FuelLedger(FuelConfig(gutLimitGph = 90.0, logDoseOnAlert = true, fuelFromMs = 0)).apply { setRider(testRider) }
        val alerts = l.ride(0, 3600, 200.0)
        assertTrue("expected alerts", alerts.size >= 2)
        alerts.forEach { (_, a) -> assertTrue(a.logged) }
        assertEquals(alerts.sumOf { it.second.doseG }.toDouble(), l.state.eatenG, 1e-9)
        assertEquals(alerts.size, l.state.intakes.size)
        // each dose clears the deficit, so the next alert waits until 30 g builds up again,
        // not the 10-minute re-alert
        val gaps = alerts.zipWithNext { a, b -> b.first - a.first }
        gaps.forEach { assertTrue("gap ${it}s", it >= 18 * 60) }
        assertTrue(l.state.deficitG < config.alertAtG)
    }

    @Test
    fun autoLoggedDoseCanBeUndone() {
        val l = FuelLedger(FuelConfig(gutLimitGph = 90.0, logDoseOnAlert = true, fuelFromMs = 0)).apply { setRider(testRider) }
        val (_, first) = l.ride(0, 3600, 200.0).first()
        val eatenBefore = l.state.eatenG
        assertEquals(first.doseG.toDouble(), l.undoLastIntake()!!, 1e-9)
        assertEquals(eatenBefore - first.doseG, l.state.eatenG, 1e-9)
    }

    @Test
    fun tankDrainsWithBurnAndRefillsWithIntake() {
        val l = ledger()
        val full = CarbModel.glycogenStoresG(75.0, 250.0)!!
        assertEquals(full, l.tankG()!!, 1e-9)
        l.ride(0, 3600, 200.0)
        assertEquals(full - l.state.burnedG, l.tankG()!!, 1e-6)
        l.logIntake(40.0)
        assertEquals(full - l.state.burnedG + 40.0, l.tankG()!!, 1e-6)
        // can't overfill
        l.logIntake(2000.0)
        assertEquals(full, l.tankG()!!, 1e-9)
    }

    @Test
    fun tankNeverGoesNegative() {
        val l = ledger()
        // 10 h at threshold burns far more than the tank holds
        (0..36_000).forEach { l.tick(it * 1000L, 250.0, null) }
        assertEquals(0.0, l.tankG()!!, 0.0)
    }

    @Test
    fun tankUnknownWithoutWeight() {
        val l = FuelLedger(config).apply { setRider(testRider.copy(weightKg = 0.0)) }
        assertNull(l.tankG())
    }

    @Test
    fun countdownToNextEat() {
        val l = ledger()
        assertNull("no target before any effort", l.minutesToNextEat())
        l.ride(0, 3600, 200.0)
        l.logIntake(200.0) // deficit to the -60 g floor
        // (30 - -60) g at the capped 90 g/h = 60 min
        assertEquals(60.0, l.minutesToNextEat()!!, 0.5)
        l.ride(3601, 3601 + 45 * 60, 200.0)
        assertEquals(15.0, l.minutesToNextEat()!!, 0.5)
        l.ride(3602 + 45 * 60, 3601 + 62 * 60, 200.0)
        assertEquals(0.0, l.minutesToNextEat()!!, 0.0)
    }

    @Test
    fun shortBurnWindowsFollowEffort() {
        val l = ledger()
        l.ride(0, 600, 150.0)
        l.ride(601, 603, 400.0) // 3 s sprint
        val w = l.shortBurnGph()
        val easy = CarbModel.carbGramsPerHour(150.0, 250.0, config.grossEfficiency)
        val hard = CarbModel.carbGramsPerHour(400.0, 250.0, config.grossEfficiency)
        assertEquals(hard, w[3]!!, 1e-6)
        assertEquals((7 * easy + 3 * hard) / 10, w[10]!!, 1e-6)
        assertEquals((27 * easy + 3 * hard) / 30, w[30]!!, 1e-6)
        // the 10-minute average barely moves
        assertTrue(l.state.burnRateGph < w[30]!!)
    }

    @Test
    fun intakesAreLabelledAndTimed() {
        val l = ledger()
        l.ride(0, 600, 150.0)
        val pastry = l.logIntake(50.0, "Pastry")
        assertEquals("Pastry", pastry.label)
        assertEquals(600_000L, pastry.atMs)
        assertEquals(false, pastry.fromAlert)
        val autoAlert = FuelLedger(FuelConfig(gutLimitGph = 90.0, logDoseOnAlert = true, fuelFromMs = 0)).apply { setRider(testRider) }
        autoAlert.ride(0, 3600, 200.0)
        val first = autoAlert.state.intakes.first()
        assertTrue(first.fromAlert)
        assertEquals(FuelLedger.ALERT_LABEL, first.label)
    }

    @Test
    fun removingAnyEntryUndoesIt() {
        val l = ledger()
        l.ride(0, 1800, 200.0)
        val before = l.state
        val tankBefore = l.tankG()!!
        val gel = l.logIntake(25.0, "Gel")
        l.logIntake(50.0, "Pastry")
        // remove the older entry, not the last one
        assertEquals(gel, l.removeIntake(gel.id))
        assertEquals(listOf("Pastry"), l.state.intakes.map { it.label })
        assertEquals(before.eatenG + 50.0, l.state.eatenG, 1e-9)
        assertEquals(before.deficitG - 50.0, l.state.deficitG, 1e-9)
        assertEquals(minOf(tankBefore + 50.0, CarbModel.glycogenStoresG(75.0, 250.0)!!), l.tankG()!!, 1e-9)
        assertNull("already removed", l.removeIntake(gel.id))
    }

    @Test
    fun removedEntryCanBePutBackAtItsTime() {
        val l = ledger()
        l.ride(0, 600, 150.0)
        val gel = l.logIntake(25.0, "Gel")
        l.ride(601, 1200, 150.0)
        l.removeIntake(gel.id)
        val back = l.logIntake(gel.grams, gel.label, gel.fromAlert, gel.atMs)
        assertEquals(600_000L, back.atMs)
        assertTrue("new id", back.id != gel.id)
        assertEquals(25.0, l.state.eatenG, 1e-9)
    }

    @Test
    fun clearLiveReadingsBlanksShortWindows() {
        val l = ledger()
        l.ride(0, 60, 200.0)
        assertTrue(l.shortBurnGph().values.all { it != null })
        l.clearLiveReadings()
        assertTrue(l.shortBurnGph().values.all { it == null })
        // and they come back with the next samples
        l.ride(61, 64, 200.0)
        assertTrue(l.shortBurnGph()[3] != null)
    }

    @Test
    fun settingsChangeTheCapMidRide() {
        val l = ledger()
        l.ride(0, 1800, 250.0) // at FTP: burn far above any cap
        assertEquals(90.0, l.targetRateGph(), 1e-9)
        l.setConfig(config.with(RiderSettings(gutLimitGph = 60)))
        assertEquals(60.0, l.targetRateGph(), 1e-9)
        // burn and the tank are untouched by the change
        assertTrue(l.state.burnRateGph > 150.0)
    }

    @Test
    fun alertsOffStillCountsDown() {
        val l = FuelLedger(config.copy(alertsEnabled = false, logDoseOnAlert = true)).apply { setRider(testRider) }
        val alerts = l.ride(0, 3600, 200.0)
        assertTrue("no alerts", alerts.isEmpty())
        assertTrue("nothing counted as eaten", l.state.intakes.isEmpty())
        assertEquals("due now", 0.0, l.minutesToNextEat()!!, 0.0)
    }

    @Test
    fun alertSizeSetsTheCadence() {
        // Same ride, same capped target (90 g/h at 200 W): alerts come every
        // alertSize / target hours, so 20 g alerts are 2/3 as far apart as 30 g ones.
        fun gapsS(alertG: Int): List<Int> {
            val l = FuelLedger(config.with(RiderSettings(gutLimitGph = 90, alertSizeG = alertG))).apply { setRider(testRider) }
            val times = l.ride(0, 4 * 3600, 200.0).map { it.first }
            return times.zipWithNext { a, b -> b - a }.drop(1) // after the warm-up ramp
        }
        val gap20 = gapsS(20).average()
        val gap30 = gapsS(30).average()
        assertEquals(20 * 3600 / 90.0, gap20, 30.0) // ~13 min
        assertEquals(30 * 3600 / 90.0, gap30, 30.0) // 20 min
    }

    /** Second of the first alert riding steadily at [powerW] from the start. */
    private fun firstAlertAt(powerW: Double): Int = ledger().ride(0, 3600, powerW).first().first

    @Test
    fun alertWaitsForAHardEffortUpToThreeMinutes() {
        val due = firstAlertAt(200.0)
        val l = ledger()
        assertTrue(l.ride(0, due - 16, 200.0).isEmpty())
        // Over FTP (250 W) from just before the alert is due: it's held...
        assertTrue("held during the effort", l.ride(due - 15, due + 160, 320.0).isEmpty())
        // ...but no longer than 3 minutes.
        val late = l.ride(due + 161, due + 200, 320.0)
        assertEquals(1, late.size)
        assertTrue("shown by ${late.first().first}s", late.first().first <= due + 181)
    }

    @Test
    fun heldAlertShowsSoonAfterEasingOff() {
        val due = firstAlertAt(200.0)
        val l = ledger()
        l.ride(0, due - 16, 200.0)
        assertTrue(l.ride(due - 15, due + 60, 320.0).isEmpty())
        // The 10 s average drops below FTP within a few seconds of easing off.
        val eased = l.ride(due + 61, due + 120, 150.0)
        assertEquals(1, eased.size)
        assertTrue("shown at ${eased.first().first}s", eased.first().first <= due + 72)
    }

    @Test
    fun steadyRidingBelowFtpIsNeverHeld() {
        // Same first alert whether or not hard-effort holding exists: 200 W is under FTP.
        val held = firstAlertAt(200.0)
        val noHold = FuelLedger(config.copy(holdAboveFtpShare = 10.0)).apply { setRider(testRider) }
            .ride(0, 3600, 200.0).first().first
        assertEquals(noHold, held)
    }

    // Fueling start: nothing owed for the first 45 minutes (the default).

    private fun defaultLedger() =
        FuelLedger(FuelConfig(gutLimitGph = 90.0, logDoseOnAlert = false)).apply { setRider(testRider) }

    @Test
    fun noAlertInAnHourLongTempoRide() {
        // 200 W at a 250 W FTP: ~90 g/h target, so the first alert is ~20 min after 45.
        assertTrue(defaultLedger().ride(0, 3600, 200.0).isEmpty())
    }

    @Test
    fun firstAlertComesAfterFuelingStarts() {
        val (at, alert) = defaultLedger().ride(0, 3 * 3600, 200.0).first()
        assertTrue("first alert at $at s", at in 64 * 60..67 * 60)
        assertEquals(30, alert.doseG)
    }

    @Test
    fun countdownIncludesTimeUntilFuelingStarts() {
        val l = defaultLedger()
        l.ride(0, 20 * 60, 200.0)
        // 25 min to the fueling start, plus 30 g at ~85-90 g/h (~20 min).
        val m = l.minutesToNextEat()!!
        assertTrue("countdown $m min", m in 44.0..47.0)
    }

    @Test
    fun foodEatenEarlyPushesTheFirstAlertBack() {
        val plain = defaultLedger().ride(0, 3 * 3600, 200.0).first().first
        val l = defaultLedger()
        l.ride(0, 30 * 60, 200.0)
        l.logIntake(25.0)
        val fed = l.ride(30 * 60 + 1, 3 * 3600, 200.0).first().first
        assertTrue("fed $fed s vs plain $plain s", fed - plain in 15 * 60..19 * 60)
    }

    @Test
    fun heldAlertReportsHowLongItWaited() {
        val l = ledger()
        val due = firstAlertAt(200.0)
        l.ride(0, due - 15, 200.0)
        val (_, alert) = l.ride(due - 14, due + 600, 320.0).first()
        assertTrue("held ${alert.heldMs} ms", alert.heldMs in 170_000L..180_000L)
    }
}
