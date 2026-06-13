package dev.wattson.dashboard

import dev.wattson.handler.Reading
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DerivedReadingsTest {
    @Test
    fun netPowerIsInputMinusOutput() {
        val raw = mapOf(
            "delta-3-plus:input_power" to Reading("input_power", "Input", "W", 250.0),
            "delta-3-plus:output_power" to Reading("output_power", "Output", "W", 80.0),
        )

        val all = DerivedReadingRegistry.applyAll(raw)

        assertEquals(170.0, all.getValue("derived:net_power").value, 0.01)
        assertEquals("W", all.getValue("derived:net_power").unit)
        // The raw readings pass through untouched.
        assertEquals(250.0, all.getValue("delta-3-plus:input_power").value, 0.01)
    }

    @Test
    fun netPowerIsAbsentWhenItsInputsAreMissing() {
        val raw = mapOf(
            "delta-3-plus:input_power" to Reading("input_power", "Input", "W", 250.0),
        )

        assertNull(DerivedReadingRegistry.applyAll(raw)["derived:net_power"])
    }
}
