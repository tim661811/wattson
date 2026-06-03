package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals

class DashboardJsonTest {
    private val dashboard = Dashboard(
        name = "Camper",
        tiles = listOf(
            Tile(type = "number", boundReadingKeys = listOf("delta-3-plus:battery_soc")),
            Tile(
                type = "status",
                boundReadingKeys = listOf("alternator-charger:charger_mode"),
                options = mapOf("valueLabel.0" to "Idle", "valueLabel.1" to "Charging"),
            ),
        ),
    )

    @Test
    fun roundTripsThroughJson() {
        assertEquals(dashboard, DashboardJson.decode(DashboardJson.encode(dashboard)))
    }

    @Test
    fun decodingToleratesUnknownKeysFromNewerVersions() {
        // A shared dashboard exported by a future Wattson must still import here.
        val json = """{"name":"Future","futureField":true,"tiles":[
            {"type":"number","boundReadingKeys":["delta-3-plus:battery_soc"],"newTileField":1}
        ]}"""

        val decoded = DashboardJson.decode(json)

        assertEquals("Future", decoded.name)
        assertEquals(1, decoded.tiles.size)
    }

    @Test
    fun optionsDefaultToEmptyWhenAbsent() {
        val json = """{"name":"Minimal","tiles":[{"type":"number","boundReadingKeys":["a:b"]}]}"""

        assertEquals(emptyMap(), DashboardJson.decode(json).tiles.single().options)
    }
}
