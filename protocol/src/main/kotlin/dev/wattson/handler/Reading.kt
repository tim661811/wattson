package dev.wattson.handler

/**
 * One decoded, display-ready value from a device heartbeat (L3 output).
 *
 * Kept deliberately small: the design's richer metadata (most notably the
 * controllable flag) arrives with control in Phase 4, alongside the command
 * machinery that gives it meaning.
 */
data class Reading(
    val key: String,
    val label: String,
    val unit: String,
    val value: Double,
)
