package dev.karooext.fuelcoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelStateCodecTest {
    @Test
    fun roundTripsFullState() {
        val s = FuelState(
            elapsedMs = 1_234_000,
            burnedG = 101.25,
            eatenG = 60.0,
            deficitG = -12.5,
            burnRateGph = 133.3,
            lastAlertMs = 1_200_000,
            intakes = listOf(
                Intake(1, 20.0, "Gel", 600_000),
                Intake(2, 30.0, "Alert", 1_200_000, fromAlert = true),
                // separators and non-ASCII in a label must survive
                Intake(3, 50.0, "Café: pastry; 1/2, \u00e9", null),
            ),
            nextIntakeId = 4,
            depletionG = 87.5,
        )
        assertEquals(s, FuelStateCodec.decode(FuelStateCodec.encode(s)))
    }

    @Test
    fun roundTripsEmptyState() {
        assertEquals(FuelState(), FuelStateCodec.decode(FuelStateCodec.encode(FuelState())))
    }

    @Test
    fun rejectsGarbage() {
        assertNull(FuelStateCodec.decode(""))
        assertNull(FuelStateCodec.decode("v0;1;2"))
        assertNull(FuelStateCodec.decode("v4;x;y;z;1;2;3;;4;5"))
        assertNull(FuelStateCodec.decode("v4;1;1;0;0;0;;bad-intake;0;1"))
        // saves from the older format (plain gram lists) are ignored
        assertNull(FuelStateCodec.decode("v3;1000;1;0;0;0;;20.0;0"))
        assertNull(FuelStateCodec.decode("v2;1000;1;0;0;0;;"))
        // saves from the older format (with zone times) are ignored
        assertNull(FuelStateCodec.decode("v1;1000;1;0;0;0;;;;"))
    }
}
