package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadingFormatTest {
    @Test
    fun wholeValuesDropTheDecimals() {
        assertEquals("100", ReadingFormat.value(100.0))
    }

    @Test
    fun fractionalValuesUseADotRegardlessOfDeviceLocale() {
        // The Phase 1 spike showed "98,6" on a Dutch device; Locale.ROOT fixes that.
        assertEquals("98.6", ReadingFormat.value(98.6))
    }

    @Test
    fun minutesRenderAsHoursAndMinutes() {
        assertEquals("45 min", ReadingFormat.minutes(45.0))
        assertEquals("3 h 20 min", ReadingFormat.minutes(200.0))
        assertEquals("99+ h", ReadingFormat.minutes(143999.0)) // the device's "not applicable" sentinel range
    }
}
