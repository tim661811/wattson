package dev.wattson.dashboard

/**
 * One renderable tile kind. The descriptor is the platform-neutral half (id,
 * binding arity, display name); the Compose renderer for each id lives in :app's
 * TileRenderers. Contributors adding a visualization add a descriptor here and a
 * renderer there.
 */
data class TileTypeDescriptor(
    val id: String,
    val displayName: String,
    val boundReadingCount: IntRange,
)

/**
 * The registered tile types (design L5 extension registry). Phase 2 ships the
 * two the auto-generated default dashboard needs; gauge/sparkline/charge-flow
 * arrive with the dashboard editor work.
 */
object TileTypeRegistry {
    private val types = listOf(
        TileTypeDescriptor(id = "number", displayName = "Number", boundReadingCount = 1..1),
        TileTypeDescriptor(id = "status", displayName = "Status", boundReadingCount = 1..1),
    )

    fun byId(id: String): TileTypeDescriptor? = types.firstOrNull { it.id == id }

    val all: List<TileTypeDescriptor> get() = types

    /** Human-readable problems that would make [dashboard] unrenderable; empty when valid. */
    fun validate(dashboard: Dashboard): List<String> = dashboard.tiles.flatMap { tile ->
        val descriptor = byId(tile.type)
        when {
            descriptor == null -> listOf("unknown tile type '${tile.type}'")
            tile.boundReadingKeys.size !in descriptor.boundReadingCount -> listOf(
                "tile '${tile.type}' binds ${tile.boundReadingKeys.size} readings, " +
                    "expects ${describeExpectedCount(descriptor.boundReadingCount)}",
            )
            else -> emptyList()
        }
    }

    private fun describeExpectedCount(boundReadingCount: IntRange): String =
        if (boundReadingCount.first == boundReadingCount.last) {
            "exactly ${boundReadingCount.first}"
        } else {
            "${boundReadingCount.first} to ${boundReadingCount.last}"
        }
}
