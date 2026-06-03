package dev.wattson.state

/**
 * Exponential reconnect backoff: 1s, 2s, 4s, 8s, 16s, then capped at 30s.
 * Reset on a successful authentication. Not thread-safe; each device's
 * coordinator owns one instance and drives it from its own reconnect loop.
 */
class ReconnectBackoff(
    private val initialDelayMillis: Long = 1_000,
    private val maxDelayMillis: Long = 30_000,
) {
    private var attempt = 0

    fun nextDelayMillis(): Long {
        val delayMillis = (initialDelayMillis shl attempt).coerceAtMost(maxDelayMillis)
        // Stop advancing once capped so attempt cannot grow into shl overflow territory.
        if (delayMillis < maxDelayMillis) attempt += 1
        return delayMillis
    }

    fun reset() {
        attempt = 0
    }
}
