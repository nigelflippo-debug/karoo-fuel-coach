package dev.karooext.fuelcoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarbModelTest {
    @Test
    fun carbShareInterpolatesAndClamps() {
        assertEquals(0.25, CarbModel.carbShare(-1.0), 1e-9)
        assertEquals(0.25, CarbModel.carbShare(0.0), 1e-9)
        assertEquals(0.70, CarbModel.carbShare(0.80), 1e-9) // between 0.75 (0.65) and 0.90 (0.80)
        assertEquals(0.90, CarbModel.carbShare(1.00), 1e-9)
        assertEquals(1.00, CarbModel.carbShare(1.50), 1e-9)
    }

    @Test
    fun carbShareIsMonotonic() {
        var prev = 0.0
        for (i in 0..150) {
            val share = CarbModel.carbShare(i / 100.0)
            assertTrue(share >= prev)
            prev = share
        }
    }

    @Test
    fun gramsPerHourFromPower() {
        // 200 W -> 782.2 kcal/h at 22% efficiency; 80% FTP -> 70% carbs -> ~136.9 g/h
        assertEquals(136.9, CarbModel.carbGramsPerHour(200.0, 250.0, 0.22), 0.1)
        assertEquals(0.0, CarbModel.carbGramsPerHour(0.0, 250.0, 0.22), 0.0)
        assertEquals(0.0, CarbModel.carbGramsPerHour(200.0, 0.0, 0.22), 0.0)
    }

    @Test
    fun hrMapsToEquivalentPower() {
        // HRR = (150-50)/(190-50) = 0.714; / 0.87 = 0.821 of FTP -> 205.3 W
        assertEquals(205.3, CarbModel.powerEquivalentOfHr(150.0, 50, 190, 250.0, 0.87)!!, 0.1)
        assertEquals(0.0, CarbModel.powerEquivalentOfHr(40.0, 50, 190, 250.0, 0.87)!!, 0.0)
        assertNull(CarbModel.powerEquivalentOfHr(150.0, 190, 190, 250.0, 0.87))
        assertNull(CarbModel.powerEquivalentOfHr(0.0, 50, 190, 250.0, 0.87))
    }

    @Test
    fun glycogenStoresScaleWithWeightAndFitness() {
        // 75 kg at 250 W = 3.33 W/kg -> 6 + 3 * (1.33 / 3) = 7.33 g/kg -> 550 g
        assertEquals(550.0, CarbModel.glycogenStoresG(75.0, 250.0)!!, 0.5)
        assertEquals(6.0 * 80, CarbModel.glycogenStoresG(80.0, 120.0)!!, 1e-9) // below 2 W/kg
        assertEquals(9.0 * 60, CarbModel.glycogenStoresG(60.0, 360.0)!!, 1e-9) // above 5 W/kg
        assertNull(CarbModel.glycogenStoresG(0.0, 250.0))
        assertNull(CarbModel.glycogenStoresG(75.0, 0.0))
    }
}
