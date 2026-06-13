package dev.wattson.state

import dev.wattson.dashboard.Staleness
import dev.wattson.handler.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceFleetStateStoreTimestampTest {
    private fun reading(value: Double) = Reading("battery_soc", "Battery", "%", value)

    @Test
    fun `lastReadingAt is null before any reading and stamped on readings`() {
        var clock = 1_000L
        val store = DeviceFleetStateStore(now = { clock })
        store.onDiscovered("AA:BB:CC:00:00:01", "delta-3-plus", "Delta 3 Plus")
        assertNull(store.devices.value.getValue("AA:BB:CC:00:00:01").lastReadingAt)

        clock = 5_000L
        store.onReadings("AA:BB:CC:00:00:01", listOf(reading(80.0)))
        assertEquals(5_000L, store.devices.value.getValue("AA:BB:CC:00:00:01").lastReadingAt)
    }

    @Test
    fun `staleness compares reading age against the threshold`() {
        val fresh = 10_000L
        assertFalse(Staleness.isStale(lastReadingAt = fresh, nowMillis = fresh + Staleness.STALE_THRESHOLD_MILLIS - 1))
        // Exactly at the threshold is not yet stale (the contract is strictly greater-than).
        assertFalse(Staleness.isStale(lastReadingAt = fresh, nowMillis = fresh + Staleness.STALE_THRESHOLD_MILLIS))
        assertTrue(Staleness.isStale(lastReadingAt = fresh, nowMillis = fresh + Staleness.STALE_THRESHOLD_MILLIS + 1))
        assertFalse(Staleness.isStale(lastReadingAt = null, nowMillis = 99_999L))
    }

    @Test
    fun `ageSeconds floors the age and guards against a future timestamp`() {
        assertNull(Staleness.ageSeconds(lastReadingAt = null, nowMillis = 99_999L))
        assertEquals(0L, Staleness.ageSeconds(lastReadingAt = 1_000L, nowMillis = 1_000L))
        assertEquals(14L, Staleness.ageSeconds(lastReadingAt = 1_000L, nowMillis = 1_000L + 14_900L))
        // Clock skew (reading stamped in the future) must not produce a negative age.
        assertEquals(0L, Staleness.ageSeconds(lastReadingAt = 5_000L, nowMillis = 1_000L))
    }
}
