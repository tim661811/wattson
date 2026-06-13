package dev.wattson.dashboard

/**
 * Reading freshness. A device that holds an open link but stops emitting (a frozen
 * reading) is dangerous in the car, where the driver trusts a number that may be
 * minutes old. Both the car cells and the phone hero mark a reading stale once it
 * passes [STALE_THRESHOLD_MILLIS].
 */
object Staleness {
    const val STALE_THRESHOLD_MILLIS = 15_000L

    fun isStale(lastReadingAt: Long?, nowMillis: Long): Boolean {
        if (lastReadingAt == null) return false
        return nowMillis - lastReadingAt > STALE_THRESHOLD_MILLIS
    }

    /** Whole-second age for the "Ns STALE" counter; null when no reading has arrived. */
    fun ageSeconds(lastReadingAt: Long?, nowMillis: Long): Long? {
        if (lastReadingAt == null) return null
        return ((nowMillis - lastReadingAt).coerceAtLeast(0L)) / 1000L
    }
}
