package dev.wattson.dashboard

/**
 * Builds the zero-configuration dashboard from whatever readings are available
 * (design: "v1 ships an auto-generated default dashboard built from whatever
 * devices are connected"). Fixed priority order, headline metrics first; tiles
 * whose readings are absent are skipped, so a Delta-3-only setup still renders.
 */
object DefaultDashboardGenerator {
    private val candidates = listOf(
        numberTile("delta-3-plus:battery_soc"),
        Tile(
            type = "status",
            boundReadingKeys = listOf("alternator-charger:charger_mode"),
            options = buildMap {
                // The design titles this tile by the device, not by the reading.
                put("label", "Alternator charger")
                // valueLabel.<code> options come from the one ChargerMode source so the
                // phone and the car can never drift on what mode 2 or 3 means.
                ChargerMode.entries.forEach { mode -> put("valueLabel.${mode.code}", mode.longLabel) }
            },
        ),
        numberTile("derived:net_power"),
        numberTile("delta-3-plus:input_power"),
        numberTile("delta-3-plus:output_power"),
        numberTile("alternator-charger:dc_power"),
        numberTile("delta-3-plus:charge_remaining_minutes"),
        numberTile("delta-3-plus:discharge_remaining_minutes"),
        numberTile("alternator-charger:car_battery_voltage"),
    )

    fun generate(availableReadingKeys: Set<String>): Dashboard = Dashboard(
        name = "Default",
        tiles = candidates.filter { tile -> tile.boundReadingKeys.all(availableReadingKeys::contains) },
    )

    private fun numberTile(readingKey: String): Tile = Tile(type = "number", boundReadingKeys = listOf(readingKey))
}
