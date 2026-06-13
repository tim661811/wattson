package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ChargerModeTest {
    @Test
    fun `maps device codes to long and short labels`() {
        assertEquals("Idle", ChargerMode.fromCode(0)?.longLabel)
        assertEquals("Idle", ChargerMode.fromCode(0)?.shortLabel)
        assertEquals("Charging", ChargerMode.fromCode(1)?.shortLabel)
        assertEquals("Battery maintenance", ChargerMode.fromCode(2)?.longLabel)
        assertEquals("Maintenance", ChargerMode.fromCode(2)?.shortLabel)
        assertEquals("Reverse charging", ChargerMode.fromCode(3)?.longLabel)
        assertEquals("Reverse", ChargerMode.fromCode(3)?.shortLabel)
    }

    @Test
    fun `unknown code is null`() {
        assertNull(ChargerMode.fromCode(7))
    }

    @Test
    fun `only idle is inactive`() {
        assertEquals(false, ChargerMode.IDLE.isActive)
        assertEquals(true, ChargerMode.CHARGING.isActive)
        assertEquals(true, ChargerMode.BATTERY_MAINTENANCE.isActive)
        assertEquals(true, ChargerMode.REVERSE_CHARGING.isActive)
    }
}
