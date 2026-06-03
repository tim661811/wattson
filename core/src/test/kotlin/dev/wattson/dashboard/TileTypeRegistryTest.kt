package dev.wattson.dashboard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TileTypeRegistryTest {
    @Test
    fun knowsTheBuiltInTypes() {
        assertEquals("Number", TileTypeRegistry.byId("number")?.displayName)
        assertEquals("Status", TileTypeRegistry.byId("status")?.displayName)
        assertNull(TileTypeRegistry.byId("hologram"))
    }

    @Test
    fun aValidDashboardProducesNoProblems() {
        val dashboard = Dashboard(
            name = "Valid",
            tiles = listOf(Tile("number", listOf("delta-3-plus:battery_soc"))),
        )

        assertTrue(TileTypeRegistry.validate(dashboard).isEmpty())
    }

    @Test
    fun reportsUnknownTileTypes() {
        val dashboard = Dashboard(name = "Bad", tiles = listOf(Tile("hologram", listOf("a:b"))))

        val problems = TileTypeRegistry.validate(dashboard)

        assertEquals(1, problems.size)
        assertTrue("hologram" in problems.single())
    }

    @Test
    fun reportsWrongBindingCounts() {
        val dashboard = Dashboard(name = "Bad", tiles = listOf(Tile("number", emptyList())))

        val problems = TileTypeRegistry.validate(dashboard)

        assertEquals(1, problems.size)
        assertEquals("tile 'number' binds 0 readings, expects exactly 1", problems.single())
    }
}
