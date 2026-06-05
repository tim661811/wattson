package dev.wattson.dashboard

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The declarative dashboard document (design L5): an ordered list of tiles,
 * serializable so dashboards can be stored on-device and exported/imported as
 * JSON for community sharing. Phase 2 only auto-generates it
 * ([DefaultDashboardGenerator]); the editing UI is Phase 6, the model is final
 * from day one.
 */
@Serializable
data class Dashboard(
    val name: String,
    val tiles: List<Tile>,
)

/**
 * One dashboard cell: a tile type from the [TileTypeRegistry] bound to reading
 * keys in the namespaced "deviceId:readingKey" space (deviceId, not serial, so
 * exported dashboards carry no account identifiers), plus type-specific options.
 *
 * Option conventions so far:
 * - status tiles: "valueLabel.<n>" maps reading value n to a display label.
 * - any tile: "label" overrides the reading's own label as the tile title.
 */
@Serializable
data class Tile(
    val type: String,
    val boundReadingKeys: List<String>,
    val options: Map<String, String> = emptyMap(),
)

object DashboardJson {
    private val json = Json {
        prettyPrint = true
        // Forward compatibility: dashboards shared by newer versions must still import.
        ignoreUnknownKeys = true
    }

    fun encode(dashboard: Dashboard): String = json.encodeToString(Dashboard.serializer(), dashboard)

    fun decode(text: String): Dashboard = json.decodeFromString(Dashboard.serializer(), text)
}
