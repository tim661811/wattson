package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DefaultDashboardGeneratorTest {
    private val allKeys = setOf(
        "delta-3-plus:battery_soc",
        "delta-3-plus:input_power",
        "delta-3-plus:output_power",
        "delta-3-plus:charge_remaining_minutes",
        "delta-3-plus:discharge_remaining_minutes",
        "alternator-charger:charger_mode",
        "alternator-charger:dc_power",
        "alternator-charger:car_battery_voltage",
        "derived:net_power",
    )

    @Test
    fun generatesTheFullDashboardInPriorityOrder() {
        val dashboard = DefaultDashboardGenerator.generate(allKeys)

        assertEquals(
            listOf(
                "delta-3-plus:battery_soc",
                "alternator-charger:charger_mode",
                "derived:net_power",
                "delta-3-plus:input_power",
                "delta-3-plus:output_power",
                "alternator-charger:dc_power",
                "delta-3-plus:charge_remaining_minutes",
                "delta-3-plus:discharge_remaining_minutes",
                "alternator-charger:car_battery_voltage",
            ),
            dashboard.tiles.map { it.boundReadingKeys.single() },
        )
        assertTrue(TileTypeRegistry.validate(dashboard).isEmpty())
    }

    @Test
    fun skipsTilesWhoseReadingsAreAbsent() {
        val deltaOnly = allKeys.filter { it.startsWith("delta-3-plus:") }.toSet()

        val dashboard = DefaultDashboardGenerator.generate(deltaOnly)

        assertTrue(dashboard.tiles.none { tile -> tile.boundReadingKeys.any { it.startsWith("alternator-charger:") } })
        assertTrue(dashboard.tiles.none { tile -> "derived:net_power" in tile.boundReadingKeys })
    }

    @Test
    fun chargerModeBecomesAStatusTileWithAllFourLabels() {
        val tile = DefaultDashboardGenerator.generate(allKeys)
            .tiles.single { "alternator-charger:charger_mode" in it.boundReadingKeys }

        assertEquals("status", tile.type)
        assertEquals("Idle", tile.options["valueLabel.0"])
        assertEquals("Charging", tile.options["valueLabel.1"])
        assertEquals("Battery maintenance", tile.options["valueLabel.2"])
        assertEquals("Reverse charging", tile.options["valueLabel.3"])
    }
}
