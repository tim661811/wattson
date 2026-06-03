package dev.wattson.handler

/**
 * One decoded, display-ready value from a device heartbeat (L3 output).
 *
 * Kept deliberately small for the Phase 1 spike; the full design carries richer
 * metadata (controllable flag, derived-reading provenance) which arrives with the
 * device-handler registry in Phase 2.
 */
data class Reading(
    val key: String,
    val label: String,
    val unit: String,
    val value: Double,
)
