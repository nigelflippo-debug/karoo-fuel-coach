package dev.karooext.fuelcoach

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RollingWindowsTest {
    @Test
    fun averagesEachWindow() {
        val r = RollingWindows(listOf(1, 3, 10))
        // 10 s at 100, then 3 s at 400
        (1..10).forEach { r.add(it * 1000L, 100.0, 1.0) }
        (11..13).forEach { r.add(it * 1000L, 400.0, 1.0) }
        val a = r.averages(13_000)
        assertEquals(400.0, a[1]!!, 1e-9)
        assertEquals(400.0, a[3]!!, 1e-9)
        assertEquals((7 * 100.0 + 3 * 400.0) / 10, a[10]!!, 1e-9)
    }

    @Test
    fun weightsPartialSamples() {
        val r = RollingWindows(listOf(3))
        r.add(5_000, 100.0, 5.0) // covers 0-5 s
        r.add(6_000, 400.0, 1.0) // covers 5-6 s
        // window 3-6 s: 2 s at 100 + 1 s at 400
        assertEquals(200.0, r.averages(6_000)[3]!!, 1e-9)
    }

    @Test
    fun emptyWindowsAreNull() {
        val r = RollingWindows(listOf(1, 30))
        assertNull(r.averages(0)[1])
        r.add(1_000, 100.0, 1.0)
        // no new samples for 5 s: the 1 s window has nothing, the 30 s one still does
        val a = r.averages(6_000)
        assertNull(a[1])
        assertEquals(100.0, a[30]!!, 1e-9)
        r.clear()
        assertNull(r.averages(6_000)[30])
    }
}
